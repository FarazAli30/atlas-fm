package com.atlas.fm
import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import coil.decode.VideoFrameDecoder

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        val root = android.os.Environment.getExternalStorageDirectory().absolutePath
        java.io.File(filesDir, "atlas").mkdirs()
        Native.sf("") { Native.atlasInit(root, filesDir.path + "/atlas", filesDir.path + "/atlas", cacheDir.path, "$root/.AtlasTrash") }
    }
    override fun newImageLoader() = ImageLoader.Builder(this).components {
        add(VideoFrameDecoder.Factory()); add(SvgDecoder.Factory()); add(Thumb.keyer); add(Thumb.Fac())
    }.crossfade(true).build()
}
