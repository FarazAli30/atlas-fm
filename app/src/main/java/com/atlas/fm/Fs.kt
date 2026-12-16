package com.atlas.fm
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.StatFs
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class Item(val path: String, val name: String, val dir: Boolean, val size: Long, val mod: Long, val arc: Boolean = false, val vault: Boolean = false) {
    val file get() = File(path)
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val rem get() = path.startsWith("rem://")
}
enum class Srt { Name, Size, Date, Type }

val IMG = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
val VID = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi")
val AUD = setOf("mp3", "m4a", "wav", "ogg", "flac", "aac", "opus")
val MD = setOf("md", "markdown")
val TXT = setOf("txt", "md", "markdown", "json", "xml", "kt", "java", "rs", "py", "js", "ts", "html", "css", "c", "cpp", "h", "sh", "toml", "yml", "yaml", "log", "csv", "tsv", "gradle", "ini", "conf", "srt", "vtt", "sql", "go", "rb", "php", "swift", "kts", "properties")

object Fs {
    fun item(f: File) = Item(f.path, f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
    fun sorted(l: List<Item>, s: Srt, asc: Boolean): List<Item> {
        val c: Comparator<Item> = when (s) {
            Srt.Name -> Comparator { a, b -> natural(a.name, b.name) }
            Srt.Size -> compareBy { it.size }
            Srt.Date -> compareBy { it.mod }
            Srt.Type -> compareBy { it.ext }
        }
        return l.sortedWith(compareBy<Item> { !it.dir }.then(if (asc) c else c.reversed()))
    }
    /** Natural order: file2 < file10 (translated from Atlas). */
    fun natural(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                var x = i; while (x < a.length && a[x].isDigit()) x++
                var y = j; while (y < b.length && b[y].isDigit()) y++
                val da = a.substring(i, x).trimStart('0'); val db = b.substring(j, y).trimStart('0')
                if (da.length != db.length) return da.length - db.length
                val c = da.compareTo(db); if (c != 0) return c
                i = x; j = y
            } else {
                val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar()); if (c != 0) return c
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
    var profile = ""
    fun list(p: String, hid: Boolean, s: Srt, asc: Boolean) = sorted(File(p).listFiles()?.mapNotNull { f ->
        if (f.name.startsWith(".atlas-vault-")) { if (f.isDirectory) Item(f.path, Native.sf("") { Native.vaultName(f.path, profile) }.ifEmpty { "Private vault" }, true, 0, f.lastModified(), false, true) else null }
        else if (hid || !f.name.startsWith(".")) item(f) else null
    } ?: emptyList(), s, asc)
    fun walk(r: String, q: String, hid: Boolean, skip: Set<String>) = File(r).walkTopDown()
        .onEnter { it.path == r || (it.name != ".AtlasTrash" && (hid || !it.name.startsWith(".")) && it.path !in skip) }
        .filter { it.path != r && it.name.contains(q, true) && (hid || !it.name.startsWith(".")) }.take(300).map { item(it) }.toList()
    fun uniq(d: File, n: String): File {
        var f = File(d, n); var i = 1
        val b = f.nameWithoutExtension; val e = f.extension.let { if (it.isEmpty()) "" else ".$it" }
        while (f.exists()) f = File(d, "$b (${i++})$e")
        return f
    }
    fun uniqName(taken: Set<String>, n: String): String {
        if (n !in taken) return n
        val b = n.substringBeforeLast('.', n); val e = if (n.contains('.')) "." + n.substringAfterLast('.') else ""
        var i = 1; while ("$b (${i})$e" in taken) i++
        return "$b ($i)$e"
    }
    private fun cp(a: File, b: File, tick: (Long) -> Unit) {
        a.inputStream().use { i -> b.outputStream().use { o -> val buf = ByteArray(256 * 1024); while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); tick(n.toLong()) } } }
        b.setLastModified(a.lastModified())
    }
    suspend fun pcopy(a: File, b: File, tick: (Long) -> Unit) = withContext(Dispatchers.IO) {
        if (!a.isDirectory) return@withContext cp(a, b, tick)
        val ps = mutableListOf<Pair<File, File>>()
        fun w(s: File, d: File) { d.mkdirs(); s.listFiles()?.forEach { if (it.isDirectory) w(it, File(d, it.name)) else ps.add(it to File(d, it.name)) } }
        w(a, b)
        val sem = Semaphore(4)
        coroutineScope { ps.map { (s, d) -> async { sem.withPermit { cp(s, d, tick) } } }.awaitAll() }
        Unit
    }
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
    private val ARCS = listOf(".zip", ".jar", ".apk", ".tar", ".tgz", ".tar.gz", ".tar.bz2", ".tbz2", ".tar.xz", ".txz", ".tar.zst", ".tzst", ".7z", ".rar", ".iso", ".cbz")
    fun isArc(n: String) = n.lowercase().let { l -> ARCS.any { l.endsWith(it) } }
    fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
    fun uri(c: Context, f: File) = FileProvider.getUriForFile(c, c.packageName + ".fp", f)
    private fun nt(i: Intent) = i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun open(c: Context, f: File, chooser: Boolean = false) {
        runCatching {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            c.startActivity(nt(if (chooser) Intent.createChooser(i, null) else i))
        }
    }
    fun share(c: Context, l: List<File>) {
        runCatching {
            val u = ArrayList(l.filter { it.isFile }.map { uri(c, it) })
            val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            c.startActivity(nt(Intent.createChooser(i, null)))
        }
    }
    fun useAs(c: Context, f: File) {
        runCatching { c.startActivity(nt(Intent.createChooser(Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(uri(c, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("mimeType", mime(f)), null))) }
    }
    fun print(c: Context, f: File) {
        runCatching {
            if (f.extension.lowercase() in IMG) androidx.print.PrintHelper(c).apply { scaleMode = androidx.print.PrintHelper.SCALE_MODE_FIT }.printBitmap(f.name, android.net.Uri.fromFile(f))
            else c.startActivity(nt(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, f), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)))
        }
    }
    fun sysClip(c: Context, l: List<File>) {
        val u = l.filter { it.isFile }.map { uri(c, it) }
        if (u.isEmpty()) return
        val cd = ClipData.newUri(c.contentResolver, "files", u[0]); u.drop(1).forEach { cd.addItem(ClipData.Item(it)) }
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(cd)
    }
    fun vols(c: Context): List<Pair<String, String>> = c.getExternalFilesDirs(null).filterNotNull().mapIndexed { i, d -> (if (i == 0) "Internal" else "SD card $i") to d.path.substringBefore("/Android") }
    fun space(p: String): Pair<Long, Long> = runCatching { StatFs(p).let { it.totalBytes to it.availableBytes } }.getOrDefault(0L to 0L)
}
