package com.aditzmods.norootmanager.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aditzmods.norootmanager.adb.AdbHub
import com.aditzmods.norootmanager.adb.ConnState
import com.aditzmods.norootmanager.fs.Arc
import com.aditzmods.norootmanager.fs.FileItem
import com.aditzmods.norootmanager.fs.Fs
import com.aditzmods.norootmanager.fs.Sh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FilesVM(app: Application) : AndroidViewModel(app) {
    var path by mutableStateOf("/storage/emulated/0"); private set
    var items by mutableStateOf(listOf<FileItem>()); private set
    var loading by mutableStateOf(false); private set
    var progress by mutableStateOf<String?>(null); private set
    var selected by mutableStateOf(setOf<String>())
    var clip by mutableStateOf(listOf<String>())
    var clipCut by mutableStateOf(false)
    var showHidden by mutableStateOf(Prefs.hidden(app)); private set
    var sort by mutableStateOf(Prefs.sort(app)); private set // 0 name, 1 size, 2 date
    var msg by mutableStateOf<String?>(null)
    var offline by mutableStateOf(false) // mode tanpa ADB (hanya penyimpanan bersama)

    // pencarian
    var searching by mutableStateOf(false); private set
    var query by mutableStateOf(""); private set
    var results by mutableStateOf<List<FileItem>?>(null); private set
    var deepBusy by mutableStateOf(false); private set

    // editor / viewer / terminal
    var editPath by mutableStateOf("")
    var editText by mutableStateOf("")
    var editReadOnly by mutableStateOf(false)
    var termLog by mutableStateOf("Terminal (shell, no root). Working directory follows the current folder.\n")
    var image by mutableStateOf<Bitmap?>(null)
    var info by mutableStateOf<String?>(null)
    var exportSrc: String? = null

    // arsip
    var arc by mutableStateOf<Arc?>(null); private set
    var arcDir by mutableStateOf(""); private set
    var arcName by mutableStateOf(""); private set

    private var navJob: Job? = null
    private var searchJob: Job? = null

    /** Cache listing folder -> kembali/masuk folder terasa instan (di-refresh di belakang layar). */
    private val cache = object : LinkedHashMap<String, List<FileItem>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<FileItem>>?): Boolean = size > 40
    }
    private fun cached(p: String): List<FileItem>? = synchronized(cache) { cache[p] }
    private fun store(p: String, l: List<FileItem>) { synchronized(cache) { cache[p] = l } }
    private fun dropCache() { synchronized(cache) { cache.clear() } }

    val visible: List<FileItem> by derivedStateOf {
        val deep = results
        val src = deep ?: items
        val q = query.trim()
        val base = if (deep != null) src else src.filter { f ->
            (showHidden || !f.name.startsWith(".")) && (q.isEmpty() || f.name.contains(q, ignoreCase = true))
        }
        val cmp: Comparator<FileItem> = when (sort) {
            1 -> compareByDescending { it.size }
            2 -> compareByDescending { it.date }
            else -> Comparator { a, b -> a.name.compareTo(b.name, ignoreCase = true) }
        }
        base.sortedWith(compareByDescending<FileItem> { it.isDir }.then(cmp))
    }

    // ------------------------------------------------------------------ helpers
    private fun fail(e: Exception) {
        msg = e.message ?: e.toString()
        if (!offline && !AdbHub.alive()) AdbHub.set(ConnState.DISCONNECTED, "Connection lost")
    }

    private fun io(busy: Boolean = true, refresh: Boolean = false, block: suspend () -> Unit): Job =
        viewModelScope.launch(Dispatchers.IO) {
            if (busy) loading = true
            try {
                block()
                if (refresh && arc == null) {
                    dropCache()
                    val l = Fs.list(path)
                    store(path, l)
                    items = l
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
            loading = false
            progress = null
        }

    private fun resetSearch() {
        searchJob?.cancel()
        deepBusy = false; results = null; query = ""; searching = false
    }

    // ------------------------------------------------------------------ navigation
    fun open(p: String) {
        dropArchive()
        navJob?.cancel()
        val hit = cached(p)
        if (hit != null) {
            path = p; items = hit; selected = emptySet(); resetSearch()
        }
        navJob = viewModelScope.launch(Dispatchers.IO) {
            if (hit == null) loading = true
            try {
                val l = Fs.list(p)
                ensureActive()
                store(p, l)
                path = p; items = l
                if (hit == null) { selected = emptySet(); resetSearch() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
            loading = false
        }
    }

    fun reload() {
        if (arc != null) return
        io { dropCache(); val l = Fs.list(path); store(path, l); items = l }
    }

    fun up() {
        if (arc != null) return arcUp()
        val parent = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
        open(parent)
    }

    fun tap(item: FileItem, onFile: (FileItem) -> Unit) {
        if (arc != null) { if (item.isDir) arcGo(item.path) else onFile(item); return }
        if (item.isDir) return open(item.path)
        if (item.isLink) io(false) { if (Fs.isDir(item.path)) open(item.path) else onFile(item) }
        else onFile(item)
    }

    fun toggle(p: String) { selected = if (p in selected) selected - p else selected + p }
    fun copyOrCut(cut: Boolean) { clip = selected.toList(); clipCut = cut; selected = emptySet() }

    fun changeSort(i: Int) { sort = i; Prefs.setSort(getApplication<Application>(), i) }
    fun toggleHidden() { showHidden = !showHidden; Prefs.setHidden(getApplication<Application>(), showHidden) }

    // ------------------------------------------------------------------ search
    fun openSearch() { searching = true }
    fun closeSearch() { resetSearch() }

    /** Filter instan pada folder yang sedang dibuka. */
    fun onQuery(q: String) {
        query = q
        if (results != null) { searchJob?.cancel(); deepBusy = false; results = null }
    }

    /** Cari di semua subfolder (paralel jika akses langsung). */
    fun deepSearch() {
        val q = query.trim()
        if (q.isEmpty() || arc != null) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            deepBusy = true
            results = emptyList()
            try {
                Fs.search(path, q) { results = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
            deepBusy = false
        }
    }

    // ------------------------------------------------------------------ file ops
    fun paste() = io(refresh = true) {
        val list = clip
        list.forEachIndexed { i, src ->
            progress = "${if (clipCut) "Moving" else "Copying"} ${i + 1}/${list.size}"
            if (clipCut) Fs.move(src, Sh.join(path, src.substringAfterLast('/'))) else Fs.copy(src, path)
        }
        if (clipCut) clip = emptyList()
        msg = "Done"
    }

    fun delete(paths: List<String>) = io(refresh = true) {
        paths.forEachIndexed { i, p -> progress = "Deleting ${i + 1}/${paths.size}"; Fs.delete(p) }
        selected = emptySet()
    }

    fun rename(item: FileItem, newName: String) = io(refresh = true) {
        val dst = Sh.join(item.path.substringBeforeLast('/'), newName)
        if (dst != item.path && Fs.exists(dst)) throw IllegalStateException("\"$newName\" already exists")
        Fs.move(item.path, dst)
        selected = emptySet()
    }

    fun mkdir(name: String) = io(refresh = true) { Fs.mkdir(Sh.join(path, name)) }
    fun newFile(name: String) = io(refresh = true) { Fs.touch(Sh.join(path, name)) }
    fun chmod(item: FileItem, mode: String) = io(refresh = true) { Fs.chmod(mode, item.path); selected = emptySet() }
    fun props(p: String) = io { info = Fs.stat(p) }
    fun storage() = io(false) { info = Fs.storageInfo() }
    fun install(item: FileItem) = io { info = Fs.install(item.path) }

    fun compress(paths: List<String>, name: String) = io(refresh = true) {
        progress = "Compressing…"
        val out = Sh.join(path, if (name.contains('.')) name else "$name.zip")
        Fs.zipTo(paths, out)
        selected = emptySet()
        msg = "Created ${out.substringAfterLast('/')}"
    }

    // ------------------------------------------------------------------ viewers
    private fun decode(b: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 2600 || bounds.outHeight / sample > 2600) sample *= 2
        return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("Invalid image")
    }

    fun viewImage(item: FileItem) = io { image = decode(Fs.read(item.path)) }

    fun edit(item: FileItem, onReady: () -> Unit) = io {
        if (item.size > 3_000_000) throw IllegalStateException("File is too large for the editor (>3 MB)")
        editText = Fs.read(item.path).toString(Charsets.UTF_8)
        editPath = item.path
        editReadOnly = false
        withContext(Dispatchers.Main) { onReady() }
    }

    fun save() = io {
        if (editReadOnly) return@io
        Fs.write(editPath, editText.toByteArray())
        msg = "Saved"
    }

    fun export(uri: Uri) = io {
        val src = exportSrc ?: return@io
        getApplication<Application>().contentResolver.openOutputStream(uri)?.use { Fs.pull(src, it) }
        msg = "Exported"
    }

    fun import(uris: List<Uri>) = io(refresh = true) {
        val cr = getApplication<Application>().contentResolver
        uris.forEachIndexed { i, u ->
            var name = "file_${System.currentTimeMillis()}"
            var size = 0L
            cr.query(u, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
            progress = "Importing ${i + 1}/${uris.size}: $name"
            cr.openInputStream(u)?.use { Fs.push(Sh.join(path, name), it, size) }
        }
        msg = "Imported"
    }

    fun term(cmd: String) = io(false) {
        termLog += "$ $cmd\n"
        termLog += Fs.shell("cd ${Sh.q(path)} && $cmd 2>&1") + "\n"
    }

    // ------------------------------------------------------------------ archives
    fun openArchive(item: FileItem) {
        viewModelScope.launch(Dispatchers.IO) {
            loading = true
            progress = "Reading archive…"
            try {
                arc?.let { runCatching { it.close() } }
                val a = Fs.openArchive(item.path, getApplication<Application>().cacheDir)
                arcName = item.name
                arc = a
                resetSearch()
                arcGo("")
            } catch (e: Exception) {
                fail(e)
            }
            loading = false
            progress = null
        }
    }

    fun arcGo(dir: String) {
        val a = arc ?: return
        arcDir = dir
        items = a.children(dir).map { e ->
            FileItem(
                e.path.substringAfterLast('/'), e.path, e.isDir, false, e.size, "", "",
                if (e.time > 0) Fs.fmtTime(e.time) else "", inArchive = true
            )
        }
        selected = emptySet()
        resetSearch()
    }

    fun arcUp() {
        if (arcDir.isEmpty()) closeArchive() else arcGo(arcDir.substringBeforeLast('/', ""))
    }

    private fun dropArchive() {
        val a = arc ?: return
        arc = null; arcDir = ""
        viewModelScope.launch(Dispatchers.IO) { runCatching { a.close() } }
    }

    fun closeArchive() {
        if (arc == null) return
        dropArchive()
        selected = emptySet()
        resetSearch()
        items = cached(path) ?: emptyList()
        reload()
    }

    /** Ekstrak [paths] (null = semua isi arsip) ke folder [dest]. */
    fun extract(paths: List<String>?, dest: String) {
        val a = arc ?: return
        val sel = paths ?: a.children("").map { it.path }
        io {
            progress = "Extracting…"
            val n = Fs.extract(a, sel, dest) { d, t -> progress = "Extracting $d/$t" }
            dropCache()
            selected = emptySet()
            msg = "Extracted $n item(s) to $dest"
        }
    }

    fun viewEntry(item: FileItem, asImage: Boolean, onReady: () -> Unit) = io {
        val a = arc ?: return@io
        val e = a.index[item.path] ?: throw IllegalStateException("Entry not found")
        if (asImage) {
            if (e.size > 60_000_000) throw IllegalStateException("Image is too large")
            image = decode(a.open(e).use { it.readBytes() })
        } else {
            if (e.size > 3_000_000) throw IllegalStateException("File is too large for the viewer (>3 MB)")
            editText = a.open(e).use { it.readBytes() }.toString(Charsets.UTF_8)
            editPath = "$arcName!/${e.path}"
            editReadOnly = true
            withContext(Dispatchers.Main) { onReady() }
        }
    }

    override fun onCleared() {
        arc?.let { runCatching { it.close() } }
        super.onCleared()
    }
}
