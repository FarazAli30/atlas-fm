package com.atlas.fm
import android.content.Context
import android.content.Intent
import android.os.StatFs
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class Item(val path: String, val name: String, val dir: Boolean, val size: Long, val mod: Long, val arc: Boolean = false) {
    val file get() = File(path)
    val ext get() = name.substringAfterLast('.', "").lowercase()
}
enum class Srt { Name, Size, Date, Type }

val IMG = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
val VID = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi")
val AUD = setOf("mp3", "m4a", "wav", "ogg", "flac", "aac", "opus")
val TXT = setOf("txt", "md", "json", "xml", "kt", "java", "rs", "py", "js", "ts", "html", "css", "c", "cpp", "h", "sh", "toml", "yml", "yaml", "log", "csv", "gradle", "ini", "conf")

object Fs {
    fun item(f: File) = Item(f.path, f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
    fun list(p: String, hid: Boolean, s: Srt, asc: Boolean): List<Item> {
        val l = File(p).listFiles()?.filter { hid || !it.name.startsWith(".") }?.map { item(it) } ?: emptyList()
        val c: Comparator<Item> = when (s) {
            Srt.Name -> compareBy { it.name.lowercase() }
            Srt.Size -> compareBy { it.size }
            Srt.Date -> compareBy { it.mod }
            Srt.Type -> compareBy { it.ext }
        }
        return l.sortedWith(compareBy<Item> { !it.dir }.then(if (asc) c else c.reversed()))
    }
    fun walk(r: String, q: String, hid: Boolean, skip: Set<String>) = File(r).walkTopDown()
        .onEnter { it.path == r || (it.name != ".AtlasTrash" && (hid || !it.name.startsWith(".")) && it.path !in skip) }
        .filter { it.path != r && it.name.contains(q, true) && (hid || !it.name.startsWith(".")) }.take(300).map { item(it) }.toList()
    fun uniq(d: File, n: String): File {
        var f = File(d, n); var i = 1
        val b = f.nameWithoutExtension; val e = f.extension.let { if (it.isEmpty()) "" else ".$it" }
        while (f.exists()) f = File(d, "$b (${i++})$e")
        return f
    }
    fun copy(a: File, b: File) { if (a.isDirectory) a.copyRecursively(b) else a.copyTo(b) }
    fun zip(l: List<File>, o: File) = ZipOutputStream(o.outputStream().buffered()).use { z ->
        l.forEach { s -> s.walkTopDown().filter { it.isFile }.forEach { f -> z.putNextEntry(ZipEntry(f.relativeTo(s.parentFile!!).path)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() } }
    }
    fun fmt(b: Long): String {
        if (b < 1024) return "$b B"
        var v = b / 1024.0; var i = 0
        while (v >= 1024 && i < 3) { v /= 1024; i++ }
        return "%.1f %cB".format(v, "KMGT"[i])
    }
    fun date(t: Long): String = if (t <= 0) "" else java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(t)
    fun isArc(n: String) = n.lowercase().let { it.endsWith(".zip") || it.endsWith(".jar") || it.endsWith(".apk") || it.endsWith(".tar") || it.endsWith(".tgz") || it.endsWith(".tar.gz") }
    fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
    private fun uri(c: Context, f: File) = FileProvider.getUriForFile(c, c.packageName + ".fp", f)
    fun open(c: Context, f: File) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    fun share(c: Context, l: List<File>) {
        runCatching {
            val u = ArrayList(l.filter { it.isFile }.map { uri(c, it) })
            val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            c.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    fun vols(c: Context): List<Pair<String, String>> = c.getExternalFilesDirs(null).filterNotNull().mapIndexed { i, d -> (if (i == 0) "Internal" else "SD card $i") to d.path.substringBefore("/Android") }
    fun space(p: String): Pair<Long, Long> = runCatching { StatFs(p).let { it.totalBytes to it.availableBytes } }.getOrDefault(0L to 0L)
}
