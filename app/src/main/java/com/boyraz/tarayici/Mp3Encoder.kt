package com.boyraz.tarayici

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Ses dosyasını MP3'e çevirir (LAME) ve görüntü ile sesi tek MP4'te birleştirir. */
object Mp3Encoder {
    init {
        System.loadLibrary("boyrazmp3")
    }

    @JvmStatic private external fun nativeInit(sampleRate: Int, channels: Int, kbps: Int): Long
    @JvmStatic private external fun nativeEncode(h: Long, pcm: ShortArray, frames: Int, channels: Int, out: ByteArray): Int
    @JvmStatic private external fun nativeFlush(h: Long, out: ByteArray): Int
    @JvmStatic private external fun nativeClose(h: Long)

    /** [input] (m4a/webm) → [output] (192 kbps MP3, Türkçe harfli başlık etiketiyle). */
    fun transcode(input: File, output: File, title: String, artist: String, progress: (Int) -> Unit) {
        val ex = MediaExtractor()
        ex.setDataSource(input.path)
        val ti = (0 until ex.trackCount).firstOrNull {
            ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: throw IllegalStateException("Dosyada ses yok")
        ex.selectTrack(ti)
        val fmt = ex.getTrackFormat(ti)
        val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        dec.configure(fmt, null, null, 0)
        dec.start()

        var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        var h = 0L
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var last = -1
        val out = BufferedOutputStream(FileOutputStream(output), 1 shl 16)
        try {
            out.write(id3(title, artist))
            while (true) {
                if (!inputDone) {
                    val ii = dec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = dec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = dec.outputFormat
                    sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    if (info.size > 0) {
                        val ob = dec.getOutputBuffer(oi)!!
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        ob.order(ByteOrder.LITTLE_ENDIAN)
                        val raw: ShortArray = if (floatPcm) {
                            val fb = ob.asFloatBuffer()
                            ShortArray(fb.remaining()) { (fb.get(it).coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                        } else {
                            val sb = ob.asShortBuffer()
                            ShortArray(sb.remaining()).also { sb.get(it) }
                        }
                        // LAME en fazla 2 kanal alır: fazlası varsa ilk ikisini kullan.
                        val useCh = if (ch >= 2) 2 else 1
                        val frames = raw.size / ch
                        val pcm = if (ch <= 2) raw else ShortArray(frames * 2) { raw[(it / 2) * ch + it % 2] }
                        if (h == 0L) {
                            h = nativeInit(sr, useCh, 192)
                            if (h == 0L) throw IllegalStateException("MP3 kodlayıcı açılamadı")
                        }
                        val mp3 = ByteArray((frames * 1.25 + 7200).toInt())
                        val n = nativeEncode(h, pcm, frames, useCh, mp3)
                        if (n > 0) out.write(mp3, 0, n)
                        if (durUs > 0) {
                            val p = (info.presentationTimeUs * 100 / durUs).toInt().coerceIn(0, 100)
                            if (p != last) { last = p; progress(p) }
                        }
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            if (h != 0L) {
                val tail = ByteArray(7200)
                val n = nativeFlush(h, tail)
                if (n > 0) out.write(tail, 0, n)
            }
        } finally {
            if (h != 0L) nativeClose(h)
            out.close()
            try { dec.stop() } catch (_: Exception) {}
            dec.release()
            ex.release()
        }
    }

    /** ID3v2.3 etiketi: başlık ve sanatçı, UTF-16 (Türkçe harfler bozulmasın). */
    private fun id3(title: String, artist: String): ByteArray {
        fun frame(id: String, text: String): ByteArray {
            if (text.isBlank()) return ByteArray(0)
            val body = ByteArrayOutputStream()
            body.write(1) // UTF-16, BOM'lu
            body.write(text.toByteArray(Charsets.UTF_16))
            body.write(0); body.write(0)
            val b = body.toByteArray()
            val f = ByteArrayOutputStream()
            f.write(id.toByteArray(Charsets.US_ASCII))
            f.write(ByteBuffer.allocate(4).putInt(b.size).array())
            f.write(0); f.write(0)
            f.write(b)
            return f.toByteArray()
        }
        val frames = frame("TIT2", title) + frame("TPE1", artist)
        val n = frames.size
        val head = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0,
            ((n shr 21) and 0x7f).toByte(), ((n shr 14) and 0x7f).toByte(),
            ((n shr 7) and 0x7f).toByte(), (n and 0x7f).toByte(),
        )
        return head + frames
    }

    /** Ayrı inen görüntü (MP4) ile sesi (M4A) tek MP4 dosyasında birleştirir. */
    fun merge(video: File, audio: File, output: File) {
        val vex = MediaExtractor().apply { setDataSource(video.path) }
        val aex = MediaExtractor().apply { setDataSource(audio.path) }
        val mux = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            fun pick(ex: MediaExtractor, prefix: String): Int {
                val t = (0 until ex.trackCount).firstOrNull {
                    ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(prefix) == true
                } ?: throw IllegalStateException("Parça bulunamadı: $prefix")
                ex.selectTrack(t)
                return t
            }
            val vt = pick(vex, "video/")
            val at = pick(aex, "audio/")
            val vIdx = mux.addTrack(vex.getTrackFormat(vt))
            val aIdx = mux.addTrack(aex.getTrackFormat(at))
            mux.start()
            val buf = ByteBuffer.allocate(4 shl 20)
            val info = MediaCodec.BufferInfo()
            var vDone = false
            var aDone = false
            while (!vDone || !aDone) {
                // Zamanı önde olanı yaz: görüntü ve ses iç içe dizilsin.
                val useVideo = !vDone && (aDone || vex.sampleTime <= aex.sampleTime)
                val ex = if (useVideo) vex else aex
                val n = ex.readSampleData(buf, 0)
                if (n < 0) {
                    if (useVideo) vDone = true else aDone = true
                    continue
                }
                val key = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, n, ex.sampleTime, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                mux.writeSampleData(if (useVideo) vIdx else aIdx, buf, info)
                ex.advance()
            }
            mux.stop()
        } finally {
            mux.release()
            vex.release()
            aex.release()
        }
    }
}
