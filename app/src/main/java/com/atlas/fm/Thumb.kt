package com.atlas.fm
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.core.graphics.drawable.toBitmap
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import java.io.File
import java.util.zip.ZipFile

data class ThumbReq(val f: File)

object Thumb {
    val EXT = setOf("apk", "pdf", "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub") + AUD
    fun make(c: Context, f: File): Bitmap? = runCatching {
        when (val e = f.extension.lowercase()) {
            "apk" -> c.packageManager.getPackageArchiveInfo(f.path, 0)?.applicationInfo?.let { a -> a.sourceDir = f.path; a.publicSourceDir = f.path; a.loadIcon(c.packageManager).toBitmap(192, 192) }
            "pdf" -> ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(0).use { p ->
                Bitmap.createBitmap(256, (256f * p.height / p.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } }
            in AUD -> MediaMetadataRetriever().let { m -> try { m.setDataSource(f.path); m.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } } finally { m.release() } }
            else -> ZipFile(f).use { z ->
                val n = z.entries().asSequence().map { it.name }.firstOrNull { it == "docProps/thumbnail.jpeg" || it == "Thumbnails/thumbnail.png" || (e == "epub" && Regex("(?i).*cover.*\\.(jpe?g|png)").matches(it)) }
                n?.let { z.getInputStream(z.getEntry(it)).use { s -> BitmapFactory.decodeStream(s) } }
            }
        }
    }.getOrNull()

    class F(val r: ThumbReq, val o: Options) : Fetcher {
        override suspend fun fetch(): FetchResult? = make(o.context, r.f)?.let { DrawableResult(BitmapDrawable(o.context.resources, it), false, DataSource.DISK) }
    }
    class Fac : Fetcher.Factory<ThumbReq> { override fun create(data: ThumbReq, options: Options, imageLoader: coil.ImageLoader): Fetcher = F(data, options) }
    val keyer = Keyer<ThumbReq> { d, _ -> d.f.path + ":" + d.f.lastModified() }
}
