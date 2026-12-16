package com.boyraz.tarayici

import android.net.Uri
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** YouTube videosundan MP3 ve video seçeneklerini çıkarır (NewPipe Extractor) ve dosyaları indirir. */
object YtDl {
    const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    /** Kuyruğa girecek iş: ne indirilecek, nereden. */
    data class Job(
        val id: Long,
        val title: String,
        val artist: String,
        val kind: String,            // "mp3", "video" ya da "photo"
        val audioUrl: String?,
        val audioSize: Long,
        val videoUrl: String?,
        val videoSize: Long,
        val merge: Boolean,          // görüntü ve ses ayrı mı geliyor
        val label: String,
    )

    data class Options(val title: String, val artist: String, val jobs: List<Job>)

    fun isVideoPage(url: String): Boolean {
        val u = try { Uri.parse(url) } catch (e: Exception) { return false }
        val h = (u.host ?: return false).lowercase()
        val p = u.path ?: ""
        return when {
            h == "youtu.be" -> p.length > 1
            h == "youtube.com" || h.endsWith(".youtube.com") ->
                (p.startsWith("/watch") && !u.getQueryParameter("v").isNullOrEmpty()) || p.startsWith("/shorts/")
            else -> false
        }
    }

    @Volatile private var ready = false

    private fun init() {
        if (ready) return
        synchronized(this) {
            if (ready) return
            NewPipe.init(Http, Localization("tr", "TR"), ContentCountry("TR"))
            ready = true
        }
    }

    /** İnternetten okur; arayüz iş parçacığında çağırma. */
    fun options(url: String): Options {
        init()
        val info = StreamInfo.getInfo(ServiceList.YouTube, url)
        val dur = info.duration.coerceAtLeast(0)
        fun size(s: Stream, bitrate: Int): Long {
            val n = s.itagItem?.contentLength ?: -1L
            return if (n > 0) n else if (bitrate > 0 && dur > 0) bitrate.toLong() * dur / 8 else -1L
        }
        val progressive = { s: Stream -> s.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && s.isUrl }
        val audios = info.audioStreams.filter(progressive)
        val original = audios.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
            .ifEmpty { audios }
        fun bestAudio(f: MediaFormat): AudioStream? =
            original.filter { it.format == f }.maxByOrNull { maxOf(it.averageBitrate, it.bitrate) }
        val m4a = bestAudio(MediaFormat.M4A)
        val anyAudio = m4a ?: bestAudio(MediaFormat.WEBMA)

        val title = info.name ?: "YouTube"
        val artist = info.uploaderName ?: ""
        val jobs = mutableListOf<Job>()
        val id0 = System.currentTimeMillis()
        if (anyAudio != null) {
            val sz = size(anyAudio, maxOf(anyAudio.averageBitrate, anyAudio.bitrate))
            // MP3 192 kbps boyutu: süreye göre.
            val mp3 = if (dur > 0) 192_000L / 8 * dur else -1L
            jobs.add(Job(id0, title, artist, "mp3", anyAudio.content, sz, null, 0, false,
                "MP3 ses" + mb(mp3)))
        }
        // Görüntü ve sesi birlikte olan hazır dosya (genelde 360p).
        info.videoStreams.filter { progressive(it) && it.format == MediaFormat.MPEG_4 && !it.isVideoOnly }
            .maxByOrNull { it.height }
            ?.let { v ->
                val sz = size(v, v.bitrate)
                jobs.add(Job(id0 + 1, title, artist, "video", null, 0, v.content, sz, false,
                    "Video ${v.height}p" + mb(sz)))
            }
        // Daha yüksek kalite: görüntü ayrı, ses ayrı iner, telefonda birleşir (H.264 + AAC).
        if (m4a != null) {
            val m4aSize = size(m4a, maxOf(m4a.averageBitrate, m4a.bitrate))
            info.videoOnlyStreams
                .filter { progressive(it) && it.format == MediaFormat.MPEG_4 && (it.codec ?: "").startsWith("avc1") }
                .groupBy { it.height }
                .filterKeys { it >= 480 }
                .toSortedMap()
                .forEach { (hgt, list) ->
                    val v: VideoStream = list.maxByOrNull { it.bitrate } ?: return@forEach
                    val vs = size(v, v.bitrate)
                    if (jobs.any { it.kind == "video" && it.label.startsWith("Video ${hgt}p") }) return@forEach
                    val total = if (vs > 0 && m4aSize > 0) vs + m4aSize else -1L
                    jobs.add(Job(id0 + 2 + hgt, title, artist, "video", m4a.content, m4aSize, v.content, vs, true,
                        "Video ${hgt}p" + mb(total)))
                }
        }
        if (jobs.isEmpty()) throw IllegalStateException("Bu video için indirilebilir dosya bulunamadı")
        return Options(title, artist, jobs)
    }

    private fun mb(bytes: Long): String =
        if (bytes <= 0) "" else " · ~" + maxOf(1, (bytes / 1_000_000)).toString() + " MB"

    // ------------------------------------------------------------------ dosya indirme

    /**
     * YouTube dosyasını parça parça indirir (yavaşlatılmamak için NewPipe'ın yaptığı gibi
     * "range" ve "rn" parametreleriyle, POST isteğiyle).
     */
    fun fetch(
        url: String, out: File, expected: Long, cancel: () -> Boolean,
        onSize: (Long) -> Unit = {}, progress: (Long) -> Unit,
    ) {
        if (Uri.parse(url).path?.startsWith("/videoplayback") != true) return plainFetch(url, out, onSize, progress)
        val chunk = 2L * 1024 * 1024
        var pos = 0L
        var rn = 1
        FileOutputStream(out).use { fos ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                if (cancel()) throw InterruptedException("İptal edildi")
                var got = 0L
                var tries = 0
                while (true) {
                    try {
                        val end = pos + chunk - 1
                        val c = open(url, "&rn=${rn++}&range=$pos-$end")
                        val code = c.responseCode
                        if (code == 416) { c.disconnect(); break } // dosyanın sonu
                        if (code !in 200..299) throw java.io.IOException("YouTube $code yanıtı verdi")
                        c.inputStream.use { ins ->
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                fos.write(buf, 0, n)
                                got += n
                                progress(pos + got)
                            }
                        }
                        c.disconnect()
                        break
                    } catch (e: Exception) {
                        if (e is InterruptedException) throw e
                        if (++tries >= 4 || got > 0) throw e
                        Thread.sleep(1500L * tries)
                    }
                }
                pos += got
                if (got < chunk || (expected > 0 && pos >= expected)) break
            }
        }
        if (pos == 0L) throw java.io.IOException("Boş dosya geldi")
    }

    /** Sıradan dosya (ör. Instagram): tek GET isteğiyle, kopan bağlantıda baştan dener. */
    private fun plainFetch(url: String, out: File, onSize: (Long) -> Unit, progress: (Long) -> Unit) {
        var tries = 0
        while (true) {
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.instanceFollowRedirects = true
                c.setRequestProperty("User-Agent", UA)
                c.setRequestProperty("Referer", "https://www.instagram.com/")
                c.setRequestProperty("Accept-Encoding", "identity")
                val code = c.responseCode
                if (code !in 200..299) throw java.io.IOException("Sunucu $code yanıtı verdi")
                val len = c.contentLengthLong
                if (len > 0) onSize(len)
                var got = 0L
                FileOutputStream(out).use { fos ->
                    c.inputStream.use { ins ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            fos.write(buf, 0, n)
                            got += n
                            progress(got)
                        }
                    }
                }
                c.disconnect()
                if (got == 0L) throw java.io.IOException("Boş dosya geldi")
                if (len > 0 && got < len) throw java.io.IOException("İndirme yarıda kesildi")
                return
            } catch (e: Exception) {
                if (++tries >= 3) throw e
                Thread.sleep(1500L * tries)
            }
        }
    }

    private fun open(url: String, extra: String): HttpURLConnection {
        val full = if (Uri.parse(url).path?.startsWith("/videoplayback") == true) url + extra else url
        val c = URL(full).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        val ua = if (YoutubeParsingHelper.isVisionOsStreamingUrl(full)) YoutubeParsingHelper.getVisionOsUserAgent(null) else UA
        c.setRequestProperty("User-Agent", ua)
        if (YoutubeParsingHelper.isWebStreamingUrl(full)) {
            c.setRequestProperty("Origin", "https://www.youtube.com")
            c.setRequestProperty("Referer", "https://www.youtube.com/")
            c.setRequestProperty("Sec-Fetch-Dest", "empty")
            c.setRequestProperty("Sec-Fetch-Mode", "cors")
            c.setRequestProperty("Sec-Fetch-Site", "cross-site")
        }
        c.setRequestProperty("Accept-Encoding", "identity")
        c.requestMethod = "POST"
        c.doOutput = true
        val body = byteArrayOf(0x78, 0)
        c.setFixedLengthStreamingMode(body.size)
        c.outputStream.use { it.write(body) }
        return c
    }

    // ------------------------------------------------------------------ NewPipe için HTTP

    private object Http : Downloader() {
        override fun execute(request: Request): Response {
            val c = URL(request.url()).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = true
            c.requestMethod = request.httpMethod()
            c.setRequestProperty("User-Agent", UA)
            request.headers().forEach { (k, vs) ->
                vs.forEachIndexed { i, v -> if (i == 0) c.setRequestProperty(k, v) else c.addRequestProperty(k, v) }
            }
            request.dataToSend()?.let { data ->
                c.doOutput = true
                c.outputStream.use { it.write(data) }
            }
            val code = c.responseCode
            if (code == 429) {
                c.disconnect()
                throw ReCaptchaException("reCaptcha Challenge requested", request.url())
            }
            val stream: InputStream? = try { c.inputStream } catch (e: Exception) { c.errorStream }
            val body = stream?.let { s ->
                val ins = if ("gzip".equals(c.contentEncoding, true)) GZIPInputStream(s) else s
                ins.use { it.readBytes().toString(Charsets.UTF_8) }
            } ?: ""
            val headers = c.headerFields.filterKeys { it != null }.mapKeys { it.key!! }
            val r = Response(code, c.responseMessage ?: "", headers, body, c.url.toString())
            c.disconnect()
            return r
        }
    }
}
