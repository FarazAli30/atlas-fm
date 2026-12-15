package com.atlas.fm
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.*
import android.text.Html
import androidx.media3.common.*
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.util.zip.ZipFile
import kotlin.coroutines.*

/** Offline conversion using only Android APIs and Media3. */
object Convert {
    fun targets(i: Item): List<String> = (own(i) + Exts.targets(i)).distinct()
    private fun own(i: Item): List<String> = when {
        i.dir || i.arc -> emptyList()
        i.ext in IMG -> listOf("jpg", "png", "webp", "pdf") - i.ext
        i.ext in VID -> listOf("mp4", "m4a")
        i.ext in AUD -> listOf("m4a") - i.ext
        i.ext == "pdf" -> listOf("png", "jpg")
        i.ext in setOf("txt", "md") -> listOf("pdf")
        i.ext in setOf("html", "docx", "odt") -> listOf("txt", "pdf")
        i.ext == "csv" -> listOf("tsv", "json")
        i.ext == "tsv" -> listOf("csv", "json")
        i.ext == "srt" -> listOf("vtt")
        i.ext == "vtt" -> listOf("srt")
        i.ext in setOf("tar", "tgz") || i.name.endsWith(".tar.gz", true) -> listOf("zip")
        else -> emptyList()
    }

    suspend fun run(c: Context, src: File, to: String): File = withContext(Dispatchers.IO) {
        val e = src.extension.lowercase()
        val base = src.nameWithoutExtension.removeSuffix(".tar")
        val dir = src.parentFile!!
        if (e == "pdf") return@withContext pages(src, Fs.uniq(dir, "$base pages"), to)
        val out = Fs.uniq(dir, "$base.$to")
        try {
            val item = Fs.item(src)
            if (to !in own(item)) {
                val x = Exts.active().firstOrNull { to in it.targets(item) } ?: error("Unsupported conversion")
                check(x.convert(c, item, src, to, out)) { "Conversion failed" }
                return@withContext out
            }
            when {
                e in VID || e in AUD -> media(c, src, out, to == "m4a")
                e in IMG -> image(src, out, to)
                to == "zip" -> repack(c, src, out)
                e == "srt" -> out.writeText("WEBVTT\n\n" + src.readText().replace(Regex("(\\d\\d:\\d\\d:\\d\\d),(\\d{3})"), "$1.$2"))
                e == "vtt" -> out.writeText(src.readText().substringAfter("\n\n").replace(Regex("(\\d\\d:\\d\\d)\\.(\\d{3})"), "$1,$2"))
                e == "csv" || e == "tsv" -> table(src, out, if (e == "csv") ',' else '\t', to)
                else -> {
                    val t = text(src, e)
                    if (to == "pdf") pdf(t, out) else out.writeText(t)
                }
            }
        } catch (x: Throwable) { out.delete(); throw x }
        out
    }

    private fun bitmap(f: File): Bitmap =
        if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        else BitmapFactory.decodeFile(f.path) ?: error("Cannot read image")

    private fun save(b: Bitmap, out: File, to: String) {
        val f = when (to) { "png" -> Bitmap.CompressFormat.PNG; "webp" -> Bitmap.CompressFormat.WEBP; else -> Bitmap.CompressFormat.JPEG }
        out.outputStream().use { check(b.compress(f, 92, it)) { "Encode failed" } }
    }

    private fun image(src: File, out: File, to: String) {
        val b = bitmap(src)
        if (to != "pdf") return save(b, out, to)
        val d = PdfDocument()
        val p = d.startPage(PdfDocument.PageInfo.Builder(b.width, b.height, 1).create())
        p.canvas.drawBitmap(b, 0f, 0f, null)
        d.finishPage(p); out.outputStream().use(d::writeTo); d.close()
    }

    private fun pages(src: File, dir: File, to: String): File {
        check(dir.mkdirs()) { "Cannot create folder" }
        ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                for (n in 0 until r.pageCount) r.openPage(n).use { p ->
                    val b = Bitmap.createBitmap(p.width * 2, p.height * 2, Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    save(b, File(dir, "page ${n + 1}.$to"), to); b.recycle()
                }
            }
        }
        return dir
    }

    private fun text(f: File, e: String): String {
        fun html(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()
        if (e == "html") return html(f.readText())
        if (e != "docx" && e != "odt") return f.readText()
        return ZipFile(f).use { z ->
            val x = z.getInputStream(z.getEntry(if (e == "docx") "word/document.xml" else "content.xml")).reader().readText()
            x.replace(Regex("</(w:p|text:p|text:h)>"), "\n").replace(Regex("<[^>]+>"), "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
        }
    }

    private fun pdf(t: String, out: File) {
        val paint = Paint().apply { textSize = 11f; isAntiAlias = true }
        val lines = t.lines().flatMap { l ->
            var s = l; val r = mutableListOf<String>()
            do { val n = paint.breakText(s, true, 515f, null).coerceAtLeast(minOf(1, s.length)); r.add(s.take(n)); s = s.drop(n) } while (s.isNotEmpty())
            r
        }
        val d = PdfDocument()
        lines.chunked(50).forEachIndexed { n, chunk ->
            val p = d.startPage(PdfDocument.PageInfo.Builder(595, 842, n + 1).create())
            chunk.forEachIndexed { i, s -> p.canvas.drawText(s, 40f, 52f + i * 15f, paint) }
            d.finishPage(p)
        }
        out.outputStream().use(d::writeTo); d.close()
    }

    private fun table(src: File, out: File, sep: Char, to: String) {
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder()
        var quoted = false; var i = 0; val s = src.readText().removePrefix("\uFEFF")
        fun end() { row.add(cell.toString()); cell.clear() }
        while (i < s.length) {
            val ch = s[i]
            if (ch == '"' && quoted && s.getOrNull(i + 1) == '"') { cell.append('"'); i++ }
            else if (ch == '"' && (quoted || cell.isEmpty())) quoted = !quoted
            else if (ch == sep && !quoted) end()
            else if (ch == '\n' && !quoted) { end(); rows.add(row); row = mutableListOf() }
            else if (ch != '\r' || quoted) cell.append(ch)
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { end(); rows.add(row) }
        if (to == "json") {
            val head = rows.firstOrNull() ?: emptyList()
            val a = JSONArray()
            rows.drop(1).forEach { r -> a.put(JSONObject().also { o -> head.forEachIndexed { n, h -> o.put(h, r.getOrElse(n) { "" }) } }) }
            out.writeText(a.toString(2))
        } else {
            val d = if (to == "csv") "," else "\t"
            out.writeText(rows.joinToString("\n") { r -> r.joinToString(d) { v -> if (v.contains(d) || v.contains('"') || v.contains('\n')) "\"" + v.replace("\"", "\"\"") + "\"" else v } })
        }
    }

    private fun repack(c: Context, src: File, out: File) {
        val tmp = File(c.cacheDir, "repack-${System.nanoTime()}").apply { mkdirs() }
        try {
            check(Native.aext(src.path, tmp.path)) { "Cannot read archive" }
            Fs.zip(tmp.listFiles()!!.toList(), out)
        } finally { tmp.deleteRecursively() }
    }

    private suspend fun media(c: Context, src: File, out: File, audioOnly: Boolean) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { k ->
            val t = Transformer.Builder(c).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .apply { if (!audioOnly) setVideoMimeType(MimeTypes.VIDEO_H264) }
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(x: Composition, r: ExportResult) { k.resume(Unit) }
                    override fun onError(x: Composition, r: ExportResult, e: ExportException) { k.resumeWithException(e) }
                }).build()
            k.invokeOnCancellation { Handler(Looper.getMainLooper()).post { t.cancel() } }
            t.start(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(src))).setRemoveVideo(audioOnly).build(), out.path)
        }
    }
}
