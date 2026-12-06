package com.aditzmods.norootmanager.fs

import android.os.Environment
import android.os.StatFs
import com.aditzmods.norootmanager.adb.AdbHub
import com.aditzmods.norootmanager.adb.ConnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

fun fmtSize(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.1f KB".format(b / 1024.0)
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1048576.0)
    else -> "%.2f GB".format(b / 1073741824.0)
}

/**
 * Lapisan file hybrid.
 *  - Jika izin "Kelola semua file" aktif dan path ada di penyimpanan bersama -> pakai java.io.File (sangat cepat).
 *  - Selain itu (Android/data, Android/obb, /data/local/tmp, / ...) -> pakai ADB (user shell).
 */
object Fs {
    private const val BUF = 1 shl 18

    fun hasAll(): Boolean = Environment.isExternalStorageManager()

    private val restricted = Regex("^/(sdcard|storage/[^/]+/\\d+|storage/self/primary|storage/[^/]+)/Android/(data|obb)(/.*)?$")

    private fun isShared(p: String) = p == "/sdcard" || p.startsWith("/sdcard/") || p.startsWith("/storage/")

    fun direct(p: String): Boolean = isShared(p) && !restricted.matches(p) && hasAll()

    fun adbUp(): Boolean = AdbHub.state.value == ConnState.CONNECTED

    fun needAdb() {
        if (!adbUp()) throw IOException("This location needs ADB. Connect Wireless debugging first.")
    }

    private val timeFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    fun fmtTime(ms: Long): String = timeFmt.format(Instant.ofEpochMilli(ms))

    // ------------------------------------------------------------------ list
    private fun item(f: File): FileItem {
        var dir = false
        var size = 0L
        var t = 0L
        try {
            val a = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java)
            dir = a.isDirectory; size = a.size(); t = a.lastModifiedTime().toMillis()
        } catch (e: Exception) {
            dir = f.isDirectory; size = f.length(); t = f.lastModified()
        }
        return FileItem(f.name, f.path, dir, false, if (dir) 0 else size, "", "", fmtTime(t))
    }

    fun list(dir: String): List<FileItem> {
        if (direct(dir)) {
            val arr = File(dir).listFiles()
            if (arr != null) return arr.map { item(it) }
            if (!adbUp()) throw IOException("Cannot open $dir")
        } else needAdb()
        return Sh.list(dir)
    }

    fun isDir(p: String): Boolean = if (direct(p)) File(p).isDirectory else { needAdb(); Sh.isDir(p) }
    fun exists(p: String): Boolean = if (direct(p)) File(p).exists() else { needAdb(); Sh.exists(p) }

    // ------------------------------------------------------------------ mutate
    fun mkdir(p: String) {
        if (direct(p)) {
            val f = File(p)
            if (!f.mkdirs() && !f.isDirectory) throw IOException("Failed to create folder")
        } else { needAdb(); Sh.mkdir(p) }
    }

    fun touch(p: String) {
        if (direct(p)) {
            File(p).parentFile?.mkdirs()
            File(p).createNewFile()
        } else { needAdb(); Sh.touch(p) }
    }

    private fun rmTree(f: File) {
        val p = f.toPath()
        if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) f.listFiles()?.forEach { rmTree(it) }
        Files.deleteIfExists(p)
    }

    fun delete(p: String) {
        if (direct(p)) rmTree(File(p)) else { needAdb(); Sh.delete(p) }
    }

    private fun copyTree(s: File, d: File) {
        if (Files.isDirectory(s.toPath())) {
            d.mkdirs()
            s.listFiles()?.forEach { copyTree(it, File(d, it.name)) }
        } else {
            d.parentFile?.mkdirs()
            Files.copy(s.toPath(), d.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** Pindah / ganti nama. [dst] adalah path tujuan lengkap. */
    fun move(src: String, dst: String) {
        val sd = direct(src)
        val dd = direct(dst)
        when {
            sd && dd -> {
                val s = File(src)
                val d = File(dst)
                if (s.canonicalPath == d.canonicalPath) return
                if (d.exists() && (d.isDirectory || s.isDirectory)) throw IOException("\"${d.name}\" already exists")
                d.parentFile?.mkdirs()
                try {
                    Files.move(s.toPath(), d.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (e: IOException) {
                    copyTree(s, d); rmTree(s)
                }
            }
            !sd && !dd -> { needAdb(); Sh.move(src, dst) }
            else -> { copyMixed(src, dst); delete(src) }
        }
    }

    private fun uniqueName(dir: File, name: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (true) {
            val n = if (i == 1) "$stem (copy)$ext" else "$stem (copy $i)$ext"
            if (!File(dir, n).exists()) return n
            i++
        }
    }

    fun copy(src: String, dstDir: String) {
        val sd = direct(src)
        val dd = direct(dstDir)
        val name = src.substringAfterLast('/')
        when {
            sd && dd -> {
                val s = File(src)
                val dir = File(dstDir)
                if (s.isDirectory && (dir.canonicalPath + "/").startsWith(s.canonicalPath + "/"))
                    throw IOException("Cannot copy a folder into itself")
                val target = if (s.parentFile?.canonicalPath == dir.canonicalPath) uniqueName(dir, name) else name
                copyTree(s, File(dir, target))
            }
            !sd && !dd -> { needAdb(); Sh.copy(src, dstDir) }
            else -> copyMixed(src, Sh.join(dstDir, name))
        }
    }

    /** Salin lintas dunia (langsung <-> ADB). */
    private fun copyMixed(src: String, dst: String) {
        if (isDir(src)) {
            mkdir(dst)
            for (c in list(src)) copyMixed(c.path, Sh.join(dst, c.name))
        } else if (direct(src)) {
            val f = File(src)
            f.inputStream().use { Sh.push(dst, it, f.length()) }
        } else {
            File(dst).parentFile?.mkdirs()
            File(dst).outputStream().buffered(BUF).use { Sh.pull(src, it) }
        }
    }

    fun chmod(mode: String, p: String) { needAdb(); Sh.chmod(mode, p) }
    fun install(p: String): String { needAdb(); return Sh.installApk(p) }
    fun shell(cmd: String): String { needAdb(); return Sh.run(cmd).second }

    // ------------------------------------------------------------------ read / write
    fun read(p: String): ByteArray = if (direct(p)) File(p).readBytes() else { needAdb(); Sh.cat(p) }

    fun write(p: String, data: ByteArray) {
        if (direct(p)) File(p).writeBytes(data) else { needAdb(); Sh.push(p, data) }
    }

    fun pull(p: String, out: OutputStream) {
        if (direct(p)) File(p).inputStream().use { it.copyTo(out, BUF) } else { needAdb(); Sh.pull(p, out) }
    }

    fun push(p: String, input: InputStream, size: Long) {
        if (direct(p)) {
            File(p).parentFile?.mkdirs()
            File(p).outputStream().buffered(BUF).use { input.copyTo(it, BUF) }
        } else { needAdb(); Sh.push(p, input, size) }
    }

    // ------------------------------------------------------------------ info
    fun stat(p: String): String {
        if (!direct(p)) { needAdb(); return Sh.stat(p) }
        val f = File(p)
        if (!f.exists()) throw IOException("Not found: $p")
        val sb = StringBuilder()
        sb.append("Name: ").append(f.name.ifEmpty { "/" }).append('\n')
        sb.append("Path: ").append(p).append('\n')
        if (f.isDirectory) {
            var files = 0L
            var dirs = 0L
            var size = 0L
            f.walkTopDown().forEach {
                if (it.isDirectory) dirs++ else { files++; size += it.length() }
            }
            sb.append("Type: Folder\n")
            sb.append("Contains: $files files, ${maxOf(0L, dirs - 1)} folders\n")
            sb.append("Size: ").append(fmtSize(size)).append('\n')
        } else {
            sb.append("Type: File\n")
            sb.append("Size: ").append(fmtSize(f.length())).append(" (").append(f.length()).append(" bytes)\n")
        }
        sb.append("Modified: ").append(fmtTime(f.lastModified())).append('\n')
        sb.append("Readable: ").append(f.canRead()).append("  Writable: ").append(f.canWrite())
        return sb.toString()
    }

    fun storageInfo(): String {
        fun one(label: String, p: String): String = try {
            val s = StatFs(p)
            val total = s.totalBytes
            val free = s.availableBytes
            "$label\n  Used: ${fmtSize(total - free)} / ${fmtSize(total)}\n  Free: ${fmtSize(free)}"
        } catch (e: Exception) {
            "$label\n  unavailable"
        }
        return one("Internal storage", Environment.getExternalStorageDirectory().path) +
            "\n\n" + one("System (/data)", Environment.getDataDirectory().path)
    }

    // ------------------------------------------------------------------ search
    /** Cari rekursif. Jalur langsung memakai banyak thread paralel dan melapor hasil bertahap. */
    suspend fun search(dir: String, query: String, limit: Int = 500, onHits: (List<FileItem>) -> Unit): List<FileItem> {
        if (direct(dir)) return searchDirect(File(dir), query, limit, onHits)
        needAdb()
        val r = withContext(Dispatchers.IO) { Sh.search(dir, query) }
        onHits(r)
        return r
    }

    private suspend fun searchDirect(root: File, q: String, limit: Int, onHits: (List<FileItem>) -> Unit): List<FileItem> =
        coroutineScope {
            val found = AtomicInteger(0)
            val lock = Any()
            val acc = ArrayList<FileItem>()
            var lastPush = 0L

            fun check(k: File) {
                if (found.get() >= limit) return
                if (!k.name.contains(q, ignoreCase = true)) return
                if (found.incrementAndGet() > limit) return
                val fi = item(k)
                synchronized(lock) {
                    acc.add(fi)
                    val now = System.currentTimeMillis()
                    if (now - lastPush > 200) { lastPush = now; onHits(acc.toList()) }
                }
            }

            fun walk(d: File) {
                if (!isActive || found.get() >= limit) return
                val kids = d.listFiles() ?: return
                for (k in kids) {
                    if (!isActive || found.get() >= limit) return
                    check(k)
                    if (k.isDirectory && !Files.isSymbolicLink(k.toPath())) walk(k)
                }
            }

            val jobs = ArrayList<kotlinx.coroutines.Deferred<Unit>>()
            for (k in root.listFiles() ?: emptyArray()) {
                check(k)
                if (k.isDirectory && !Files.isSymbolicLink(k.toPath())) jobs.add(async(Dispatchers.IO) { walk(k) })
            }
            jobs.awaitAll()
            val out = synchronized(lock) { acc.toList() }
            onHits(out)
            out
        }

    // ------------------------------------------------------------------ archives
    fun openArchive(path: String, cache: File): Arc {
        if (direct(path)) return Arc(File(path), path, false)
        needAdb()
        cache.listFiles { f -> f.name.startsWith("arc_") }?.forEach { it.delete() }
        val tmp = File(cache, "arc_${System.nanoTime()}.zip")
        try {
            tmp.outputStream().buffered(1 shl 20).use { Sh.pull(path, it) }
            return Arc(tmp, path, true)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /**
     * Ekstrak [selected] (path di dalam arsip; folder ikut seluruh isinya) ke [destDir].
     * Mengembalikan jumlah item yang diproses.
     */
    suspend fun extract(arc: Arc, selected: Collection<String>, destDir: String, progress: (Int, Int) -> Unit): Int {
        val jobs = ArrayList<Pair<ArcEntry, String>>()
        for (s in selected) {
            val base = s.substringBeforeLast('/', "")
            val tmp = ArrayList<ArcEntry>()
            arc.collect(s, tmp)
            for (e in tmp) jobs.add(e to (if (base.isEmpty()) e.path else e.path.substring(base.length + 1)))
        }
        val dd = direct(destDir)
        if (dd) File(destDir).mkdirs() else { needAdb(); Sh.mkdir(destDir) }
        val dirs = jobs.filter { it.first.isDir }.map { Sh.join(destDir, it.second) }
        if (dd) dirs.forEach { File(it).mkdirs() } else Sh.mkdirs(dirs)

        var done = 0
        for ((e, rel) in jobs) {
            currentCoroutineContext().ensureActive()
            if (!e.isDir) {
                val out = Sh.join(destDir, rel)
                if (dd) {
                    val f = File(out)
                    f.parentFile?.mkdirs()
                    arc.open(e).use { i -> f.outputStream().buffered(BUF).use { o -> i.copyTo(o, BUF) } }
                    if (e.time > 0) f.setLastModified(e.time)
                } else if (e.size == 0L) {
                    Sh.touch(out)
                } else {
                    arc.open(e).use { Sh.push(out, it, e.size) }
                }
            }
            done++
            progress(done, jobs.size)
        }
        return jobs.size
    }

    /** Buat ZIP (juga untuk .mcpack / .mcaddon / dll — cukup ganti ekstensi). Hanya untuk penyimpanan bersama. */
    fun zipTo(paths: List<String>, dest: String) {
        if (!direct(dest) || paths.any { !direct(it) })
            throw IOException("Compressing needs \"All files access\" and a normal storage folder (not Android/data)")
        ZipOutputStream(File(dest).outputStream().buffered(BUF)).use { z ->
            z.setLevel(6)
            for (p in paths) {
                val f = File(p)
                addZip(z, f, f.name, File(dest).canonicalPath)
            }
        }
    }

    private fun addZip(z: ZipOutputStream, f: File, name: String, skip: String) {
        if (f.canonicalPath == skip) return
        if (f.isDirectory) {
            z.putNextEntry(ZipEntry("$name/").apply { time = f.lastModified() })
            z.closeEntry()
            f.listFiles()?.forEach { addZip(z, it, "$name/${it.name}", skip) }
        } else {
            z.putNextEntry(ZipEntry(name).apply { time = f.lastModified() })
            f.inputStream().use { it.copyTo(z, BUF) }
            z.closeEntry()
        }
    }
}
