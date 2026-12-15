package com.atlas.fm
import com.github.junrar.Archive
import java.io.File

object Rar {
    private fun <T> a(p: String, d: T, f: (Archive) -> T): T = runCatching { Archive(File(p)).use(f) }.getOrDefault(d)
    private fun safe(n: String) = n.replace('\\', '/').let { s -> s.split('/').none { it == ".." } && !s.startsWith("/") }
    fun list(p: String) = a(p, "") { z -> z.fileHeaders.joinToString("") { h -> "${h.fileName.replace('\\', '/')}\t${h.fullUnpackSize}\t${if (h.isDirectory) 1 else 0}\n" } }
    fun extract(p: String, d: String) = a(p, false) { z ->
        val hs = z.fileHeaders
        if (hs.size > 100_000 || hs.sumOf { it.fullUnpackSize } > (8L shl 30) || hs.any { !safe(it.fileName) }) return@a false
        hs.forEach { h ->
            val o = File(d, h.fileName.replace('\\', '/'))
            if (h.isDirectory) o.mkdirs() else { o.parentFile?.mkdirs(); o.outputStream().use { z.extractFile(h, it) } }
        }
        true
    }
    fun one(p: String, n: String, o: String) = a(p, false) { z ->
        val h = z.fileHeaders.firstOrNull { it.fileName.replace('\\', '/') == n && !it.isDirectory } ?: return@a false
        File(o).outputStream().use { z.extractFile(h, it) }; true
    }
}
