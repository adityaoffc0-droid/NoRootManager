package com.aditzmods.norootmanager.fs

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/** Ekstensi berbasis ZIP yang bisa dibuka seperti folder. */
val ARC_EXT = setOf(
    "zip", "mcpack", "mcaddon", "mcworld", "mctemplate", "mcproject",
    "apk", "apks", "xapk", "apkm", "jar", "aar", "war",
    "epub", "docx", "xlsx", "pptx", "odt", "ods", "odp",
    "cbz", "mrpack", "3mf", "kmz", "xpi", "crx", "vsix", "nupkg", "whl"
)

class ArcEntry(
    val path: String,      // path dalam arsip, tanpa "/" di awal/akhir
    val isDir: Boolean,
    val size: Long,
    val csize: Long,
    val time: Long,
    val raw: String?       // nama asli entry di ZIP (null = folder implisit)
)

/**
 * Indeks arsip ZIP. Central directory dibaca sekali, lalu folder/isi
 * ditampilkan dari memori sehingga berpindah folder di dalam arsip instan.
 */
class Arc(val file: File, val srcPath: String, private val temp: Boolean) : Closeable {
    private val zip: ZipFile = try {
        ZipFile(file)
    } catch (e: Exception) {
        try { ZipFile(file, Charsets.ISO_8859_1) } catch (e2: Exception) {
            throw IOException("Not a valid ZIP-based archive")
        }
    }

    private val tree = HashMap<String, LinkedHashMap<String, ArcEntry>>()
    val index = HashMap<String, ArcEntry>()
    var fileCount = 0; private set

    init {
        val en = zip.entries()
        while (en.hasMoreElements()) {
            val z = en.nextElement()
            val segs = z.name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
            if (segs.isEmpty() || ".." in segs) continue          // cegah zip-slip
            val clean = segs.joinToString("/")
            if (z.isDirectory || z.name.endsWith("\\")) {
                ensureDir(clean)
            } else {
                val parent = clean.substringBeforeLast('/', "")
                if (parent.isNotEmpty()) ensureDir(parent)
                val e = ArcEntry(clean, false, z.size, z.compressedSize, z.time, z.name)
                tree.getOrPut(parent) { LinkedHashMap() }[segs.last()] = e
                index[clean] = e
                fileCount++
            }
        }
    }

    private fun ensureDir(path: String) {
        var cur = ""
        for (seg in path.split('/')) {
            val full = if (cur.isEmpty()) seg else "$cur/$seg"
            val kids = tree.getOrPut(cur) { LinkedHashMap() }
            if (!kids.containsKey(seg)) {
                val d = ArcEntry(full, true, 0, 0, 0, null)
                kids[seg] = d
                index[full] = d
            }
            cur = full
        }
    }

    fun children(dir: String): List<ArcEntry> = tree[dir]?.values?.toList() ?: emptyList()

    fun open(e: ArcEntry): InputStream {
        val z = zip.getEntry(e.raw ?: e.path) ?: throw IOException("Entry not found: ${e.path}")
        return zip.getInputStream(z)
    }

    /** Kumpulkan entry beserta seluruh isinya (jika folder). */
    fun collect(path: String, out: MutableList<ArcEntry>) {
        val e = index[path] ?: return
        out.add(e)
        if (e.isDir) for (c in children(path)) collect(c.path, out)
    }

    override fun close() {
        runCatching { zip.close() }
        if (temp) runCatching { file.delete() }
    }
}
