package com.atlas.fm
import android.media.*
import android.os.Build
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Offline audio transcoding to WAV / FLAC / Opus using platform codecs. */
object Audio {
    fun targets(src: String): List<String> = buildList { add("wav"); add("flac"); if (Build.VERSION.SDK_INT >= 29) add("opus") }.filter { it != src }

    private class Pcm(val f: File, val sr: Int, val ch: Int)

    private fun decode(src: File, tmp: File): Pcm {
        val ex = MediaExtractor().apply { setDataSource(src.path) }
        try {
            val ti = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: error("No audio track")
            ex.selectTrack(ti)
            val f = ex.getTrackFormat(ti)
            val dc = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            dc.configure(f, null, null, 0); dc.start()
            var sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo(); var inDone = false; var outDone = false
            tmp.outputStream().buffered().use { o ->
                while (!outDone) {
                    if (!inDone) {
                        val i = dc.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val b = dc.getInputBuffer(i)!!; val n = ex.readSampleData(b, 0)
                            if (n < 0) { dc.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                            else { dc.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                        }
                    }
                    val x = dc.dequeueOutputBuffer(info, 10_000)
                    if (x == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val nf = dc.outputFormat; sr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                    else if (x >= 0) {
                        val b = dc.getOutputBuffer(x)!!; val a = ByteArray(info.size); b.position(info.offset); b.get(a); o.write(a)
                        dc.releaseOutputBuffer(x, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    }
                }
            }
            dc.stop(); dc.release()
            return Pcm(tmp, sr, ch)
        } finally { ex.release() }
    }

    private fun fit(p: Pcm, rate: Int?, out: File): Pcm {
        val ch = p.ch.coerceAtMost(2)
        if (rate == null || rate == p.sr) { if (ch == p.ch) return p }
        val inb = ByteBuffer.wrap(p.f.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frames = inb.limit() / p.ch; val r = rate ?: p.sr; val nf = (frames.toLong() * r / p.sr).toInt()
        val o = ByteBuffer.allocate(nf * ch * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (k in 0 until nf) {
            val pos = k.toDouble() * p.sr / r; val i = pos.toInt().coerceAtMost(frames - 1); val j = (i + 1).coerceAtMost(frames - 1); val t = pos - i
            for (c in 0 until ch) { val a = inb.get(i * p.ch + c).toInt(); val b = inb.get(j * p.ch + c).toInt(); o.putShort((a + (b - a) * t).toInt().toShort()) }
        }
        out.writeBytes(o.array())
        return Pcm(out, r, ch)
    }

    private fun wav(p: Pcm, out: File) {
        out.outputStream().buffered().use { o ->
            val n = p.f.length(); val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt((36 + n).toInt()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(p.ch.toShort()).putInt(p.sr).putInt(p.sr * p.ch * 2).putShort((p.ch * 2).toShort()).putShort(16).put("data".toByteArray()).putInt(n.toInt())
            o.write(h.array()); p.f.inputStream().use { it.copyTo(o) }
        }
    }

    private fun enc(p: Pcm, mime: String, out: File, opus: Boolean) {
        val fmt = MediaFormat.createAudioFormat(mime, p.sr, p.ch)
        if (opus) fmt.setInteger(MediaFormat.KEY_BIT_RATE, 96_000) else fmt.setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
        val ec = MediaCodec.createEncoderByType(mime)
        ec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); ec.start()
        val mux = if (opus && Build.VERSION.SDK_INT >= 29) MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG) else null
        val fo = if (mux == null) out.outputStream().buffered() else null
        var track = -1; val info = MediaCodec.BufferInfo(); var inDone = false; var outDone = false; var pts = 0L
        val frame = 4096 * p.ch * 2; val buf = ByteArray(frame)
        try {
            p.f.inputStream().buffered().use { ins ->
                while (!outDone) {
                    if (!inDone) {
                        val i = ec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val b = ec.getInputBuffer(i)!!; val n = ins.read(buf, 0, minOf(frame, b.capacity()))
                            if (n <= 0) { ec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                            else { b.clear(); b.put(buf, 0, n); ec.queueInputBuffer(i, 0, n, pts, 0); pts += n.toLong() * 1_000_000 / (p.sr * p.ch * 2) }
                        }
                    }
                    val x = ec.dequeueOutputBuffer(info, 10_000)
                    if (x == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { if (mux != null) { track = mux.addTrack(ec.outputFormat); mux.start() } }
                    else if (x >= 0) {
                        val b = ec.getOutputBuffer(x)!!
                        b.position(info.offset); b.limit(info.offset + info.size)
                        val cfg = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (mux != null) { if (!cfg && info.size > 0 && track >= 0) mux.writeSampleData(track, b, info) }
                        else if (info.size > 0) { val a = ByteArray(info.size); b.get(a); if (cfg && !(a.size > 3 && String(a, 0, 4) == "fLaC")) fo!!.write("fLaC".toByteArray()); fo!!.write(a) }
                        ec.releaseOutputBuffer(x, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                    }
                }
            }
        } finally {
            runCatching { ec.stop() }; ec.release(); fo?.close(); runCatching { mux?.stop() }; mux?.release()
        }
    }

    fun convert(c: android.content.Context, src: File, to: String, out: File) {
        val t1 = File(c.cacheDir, "a1-${System.nanoTime()}.pcm"); val t2 = File(c.cacheDir, "a2-${System.nanoTime()}.pcm")
        try {
            val d = decode(src, t1)
            when (to) {
                "wav" -> wav(d, out)
                "flac" -> enc(fit(d, null, t2), "audio/flac", out, false)
                "opus" -> enc(fit(d, if (d.sr in listOf(8000, 12000, 16000, 24000, 48000)) d.sr else 48000, t2), "audio/opus", out, true)
                else -> error("Unsupported format")
            }
        } catch (e: Throwable) { out.delete(); throw if (e is IllegalStateException || e is IllegalArgumentException || e is java.io.IOException) Exception("This device cannot encode ${to.uppercase()}") else e }
        finally { t1.delete(); t2.delete() }
    }
}
