package com.aditzmods.norootmanager.fs

import com.aditzmods.norootmanager.adb.AdbHub
import io.github.muntashirakon.adb.AdbStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class FileItem(
    val name: String, val path: String, val isDir: Boolean, val isLink: Boolean,
    val size: Long, val perm: String, val owner: String, val date: String,
    val inArchive: Boolean = false
) {
    val ext get() = name.substringAfterLast('.', "").lowercase()
}

/** Semua operasi file dijalankan sebagai user `shell` lewat ADB (tanpa root). */
object Sh {
    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
    fun join(dir: String, name: String) = if (dir.endsWith("/")) dir + name else "$dir/$name"

    private val LS = Regex(
        """^([\-dlcbps])(\S+)\s+\d+\s+(\S+)\s+(\S+)\s+(\d+)\s+(\d{4}-\d{2}-\d{2}\s\d{2}:\d{2})\s(.+)$"""
    )

    private fun isClosedErr(e: IOException) = e.message?.contains("closed", ignoreCase = true) == true

    /** Reads until the remote side closes; "Stream closed" is treated as normal EOF. */
    private fun readAll(s: AdbStream, out: java.io.OutputStream) {
        val inp = s.openInputStream()
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = try { inp.read(buf) } catch (e: IOException) { if (isClosedErr(e)) -1 else throw e }
            if (n < 0) break
            out.write(buf, 0, n)
        }
    }

    /** Runs a command, returns (exitCode, output). */
    fun run(cmd: String): Pair<Int, String> {
        val s = AdbHub.manager.openStream("exec:$cmd; echo __RC__\$?")
        val bo = ByteArrayOutputStream()
        try { readAll(s, bo) } finally { runCatching { s.close() } }
        val out = bo.toString("UTF-8")
        val i = out.lastIndexOf("__RC__")
        if (i < 0) return -1 to out
        return (out.substring(i + 6).trim().toIntOrNull() ?: -1) to out.substring(0, i)
    }

    fun list(dir: String): List<FileItem> {
        val (rc, out) = run("ls -lA ${q(dir)} 2>&1")
        val items = out.lineSequence().mapNotNull { line ->
            val m = LS.find(line.trimEnd()) ?: return@mapNotNull null
            val (t, p, owner, grp, size, date, rawName) = m.destructured
            val name = if (t == "l") rawName.substringBefore(" -> ") else rawName
            FileItem(
                name, join(dir, name), t == "d", t == "l",
                size.toLongOrNull() ?: 0, t + p, "$owner:$grp", date
            )
        }.toList()
        if (items.isEmpty() && rc != 0) throw IOException(out.trim().ifEmpty { "Failed to open $dir" })
        return items
    }

    fun isDir(path: String) = run("test -d ${q(path)}").first == 0
    fun exists(path: String) = run("test -e ${q(path)}").first == 0

    private fun check(r: Pair<Int, String>) {
        if (r.first != 0) throw IOException(r.second.trim().ifEmpty { "Command failed (${r.first})" })
    }

    fun mkdir(p: String) = check(run("mkdir -p ${q(p)} 2>&1"))
    fun mkdirs(paths: List<String>) {
        for (chunk in paths.chunked(40)) check(run("mkdir -p ${chunk.joinToString(" ") { q(it) }} 2>&1"))
    }
    fun touch(p: String) = check(run("touch ${q(p)} 2>&1"))
    fun delete(p: String) = check(run("rm -rf ${q(p)} 2>&1"))
    fun move(src: String, dst: String) = check(run("mv -f ${q(src)} ${q(dst)} 2>&1"))
    fun copy(src: String, dstDir: String) = check(run("cp -rf ${q(src)} ${q(dstDir)}/ 2>&1"))
    fun chmod(mode: String, p: String) = check(run("chmod $mode ${q(p)} 2>&1"))
    fun stat(p: String) = run("stat ${q(p)} 2>&1; du -sh ${q(p)} 2>&1").second.trim()
    fun df(p: String) = run("df -h ${q(p)} 2>&1").second.trim()
    fun installApk(p: String) = run("pm install -r ${q(p)} 2>&1").second.trim()

    fun search(dir: String, query: String): List<FileItem> {
        val cmd = "find ${q(dir)} -iname ${q("*$query*")} 2>/dev/null | head -300 | " +
            "while IFS= read -r f; do if [ -d \"\$f\" ]; then echo \"d\$f\"; else echo \"f\$f\"; fi; done"
        return run(cmd).second.lines().filter { it.length > 1 }.map {
            val p = it.substring(1)
            FileItem(p.substringAfterLast('/'), p, it[0] == 'd', false, 0, "", "", p.substringBeforeLast('/'))
        }
    }

    // ---- binary transfer (exec: = no PTY, safe for binary data) ----
    fun pull(path: String, out: OutputStream) {
        val s = AdbHub.manager.openStream("exec:cat ${q(path)}")
        try { readAll(s, out) } finally { runCatching { s.close() } }
    }

    fun cat(path: String): ByteArray {
        val bo = ByteArrayOutputStream()
        pull(path, bo)
        return bo.toByteArray()
    }

    fun push(path: String, input: InputStream, size: Long) {
        val s = AdbHub.manager.openStream("exec:cat > ${q(path)}")
        try {
            val out = s.openOutputStream()
            input.copyTo(out)
            out.flush()
        } catch (e: IOException) {
            if (!isClosedErr(e)) throw e
        } finally {
            runCatching { s.close() }
        }
        if (size > 0) { // wait until the destination has the full size
            val end = System.currentTimeMillis() + 15_000 + size / 200_000
            while (System.currentTimeMillis() < end) {
                val cur = run("stat -c %s ${q(path)} 2>/dev/null").second.trim().toLongOrNull()
                if (cur == size) return
                Thread.sleep(150)
            }
            throw IOException("Write failed: destination not writable or transfer incomplete")
        } else Thread.sleep(300)
    }

    fun push(path: String, data: ByteArray) = push(path, data.inputStream(), data.size.toLong())
}
