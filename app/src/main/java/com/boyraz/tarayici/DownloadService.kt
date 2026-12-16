package com.boyraz.tarayici

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** İndirilenler listesi (uygulama içi kayıt). */
object Downloads {
    data class Item(
        val id: Long, val title: String, val kind: String, val status: String,
        val pct: Int, val uri: String, val mime: String, val err: String,
    )

    private fun prefs(c: Context) = c.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    @Synchronized
    fun load(c: Context): MutableList<Item> = try {
        val a = JSONArray(prefs(c).getString("list", "[]"))
        MutableList(a.length()) {
            val o = a.getJSONObject(it)
            Item(o.getLong("id"), o.optString("t"), o.optString("k"), o.optString("s"),
                o.optInt("p"), o.optString("u"), o.optString("m"), o.optString("e"))
        }
    } catch (e: Exception) {
        mutableListOf()
    }

    @Synchronized
    private fun save(c: Context, list: List<Item>) {
        val a = JSONArray()
        list.take(100).forEach {
            a.put(JSONObject().put("id", it.id).put("t", it.title).put("k", it.kind).put("s", it.status)
                .put("p", it.pct).put("u", it.uri).put("m", it.mime).put("e", it.err))
        }
        prefs(c).edit().putString("list", a.toString()).apply()
    }

    @Synchronized
    fun put(c: Context, item: Item) {
        val l = load(c)
        val i = l.indexOfFirst { it.id == item.id }
        if (i >= 0) l[i] = item else l.add(0, item)
        save(c, l)
    }

    @Synchronized
    fun clearFinished(c: Context) = save(c, load(c).filter { it.status == "wait" || it.status == "run" })
}

/** Arka planda sırayla indirir; ilerleme bildirimde görünür. */
class DownloadService : Service() {
    companion object {
        private const val CH = "indirme"
        private const val CH_DONE = "indirme_bitti"
        private const val NID = 4401
        private val queue = LinkedBlockingQueue<YtDl.Job>()
        @Volatile private var worker: Thread? = null

        fun enqueue(c: Context, job: YtDl.Job) {
            Downloads.put(c, Downloads.Item(job.id, job.title, job.kind, "wait", 0, "", "", ""))
            queue.add(job)
            val i = Intent(c, DownloadService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }

        fun safeName(s: String): String =
            s.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").replace(Regex("\\s+"), " ").trim().take(90)
                .ifEmpty { "Boyraz" }
    }

    private lateinit var nm: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "İndirme durumu", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Biten indirmeler", NotificationManager.IMPORTANCE_DEFAULT))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = progressNote("İndirme hazırlanıyor…", "", -1)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NID, n)
        if (worker?.isAlive != true) {
            worker = Thread { loop() }.also { it.start() }
        }
        return START_NOT_STICKY
    }

    private fun progressNote(title: String, text: String, pct: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .build()
    }

    private fun loop() {
        while (true) {
            val job = queue.poll(3, TimeUnit.SECONDS) ?: break
            run(job)
        }
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun run(job: YtDl.Job) {
        val tmp = File(externalCacheDir ?: cacheDir, "indirme").apply { mkdirs() }
        val files = mutableListOf<File>()
        var lastPct = -1
        fun report(stage: String, pct: Int) {
            if (pct == lastPct) return
            lastPct = pct
            Downloads.put(this, Downloads.Item(job.id, job.title, job.kind, "run", pct, "", "", ""))
            nm.notify(NID, progressNote(job.title, "$stage · %$pct", pct))
        }
        try {
            val name = safeName(job.title)
            val result: File
            val mime: String
            var size = 0L
            if (job.kind == "mp3") {
                val a = File(tmp, "${job.id}.audio").also { files.add(it) }
                size = job.audioSize
                YtDl.fetch(job.audioUrl!!, a, job.audioSize, { false }, { size = it }) { got ->
                    if (size > 0) report("İndiriliyor", (got * 70 / size).toInt().coerceIn(0, 70))
                }
                report("MP3'e çevriliyor", 70)
                result = File(tmp, "${job.id}.mp3").also { files.add(it) }
                Mp3Encoder.transcode(a, result, job.title, job.artist) { p -> report("MP3'e çevriliyor", 70 + p * 29 / 100) }
                mime = "audio/mpeg"
            } else if (!job.merge) {
                val photo = job.kind == "photo"
                result = File(tmp, "${job.id}." + if (photo) "jpg" else "mp4").also { files.add(it) }
                size = job.videoSize
                YtDl.fetch(job.videoUrl!!, result, job.videoSize, { false }, { size = it }) { got ->
                    if (size > 0) report("İndiriliyor", (got * 99 / size).toInt().coerceIn(0, 99))
                }
                mime = if (photo) "image/jpeg" else "video/mp4"
            } else {
                val total = (job.videoSize + job.audioSize).coerceAtLeast(1)
                val v = File(tmp, "${job.id}.video").also { files.add(it) }
                val a = File(tmp, "${job.id}.audio").also { files.add(it) }
                YtDl.fetch(job.videoUrl!!, v, job.videoSize, { false }) { got ->
                    report("Görüntü iniyor", (got * 92 / total).toInt().coerceIn(0, 92))
                }
                YtDl.fetch(job.audioUrl!!, a, job.audioSize, { false }) { got ->
                    report("Ses iniyor", ((job.videoSize + got) * 92 / total).toInt().coerceIn(0, 92))
                }
                report("Birleştiriliyor", 94)
                result = File(tmp, "${job.id}.mp4").also { files.add(it) }
                Mp3Encoder.merge(v, a, result)
                mime = "video/mp4"
            }
            val ext = when (mime) { "audio/mpeg" -> "mp3"; "image/jpeg" -> "jpg"; else -> "mp4" }
            val uri = store(result, "$name.$ext", mime)
            Downloads.put(this, Downloads.Item(job.id, job.title, job.kind, "ok", 100, uri.toString(), mime, ""))
            doneNote(job, uri, mime)
        } catch (e: Throwable) {
            val msg = e.message ?: e.javaClass.simpleName
            Downloads.put(this, Downloads.Item(job.id, job.title, job.kind, "err", 0, "", "", msg))
            nm.notify(job.id.toInt(), Notification.Builder(this, CH_DONE)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("İndirilemedi: ${job.title}")
                .setContentText(msg)
                .setAutoCancel(true)
                .build())
        } finally {
            files.forEach { it.delete() }
        }
    }

    /** Dosyayı Müzik/Boyraz ya da Filmler/Boyraz klasörüne koyar; açılabilir adresini verir. */
    private fun store(f: File, name: String, mime: String): Uri {
        val audio = mime.startsWith("audio/")
        val image = mime.startsWith("image/")
        val dirName = when {
            audio -> Environment.DIRECTORY_MUSIC
            image -> Environment.DIRECTORY_PICTURES
            else -> Environment.DIRECTORY_MOVIES
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val vol = MediaStore.VOLUME_EXTERNAL_PRIMARY
            val coll = when {
                audio -> MediaStore.Audio.Media.getContentUri(vol)
                image -> MediaStore.Images.Media.getContentUri(vol)
                else -> MediaStore.Video.Media.getContentUri(vol)
            }
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dirName/Boyraz")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(coll, v) ?: throw IllegalStateException("Dosya kaydedilemedi")
            contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) } }
            v.clear()
            v.put(MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(uri, v, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(dirName),
            "Boyraz",
        ).apply { mkdirs() }
        var out = File(dir, name)
        var i = 2
        while (out.exists()) out = File(dir, name.substringBeforeLast('.') + " ($i)." + name.substringAfterLast('.')).also { i++ }
        f.copyTo(out)
        val latch = CountDownLatch(1)
        var result: Uri? = null
        MediaScannerConnection.scanFile(this, arrayOf(out.path), arrayOf(mime)) { _, u -> result = u; latch.countDown() }
        latch.await(15, TimeUnit.SECONDS)
        return result ?: throw IllegalStateException("Dosya kaydedildi ama açılamıyor: ${out.path}")
    }

    private fun doneNote(job: YtDl.Job, uri: Uri, mime: String) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, job.id.toInt(), view, PendingIntent.FLAG_IMMUTABLE)
        val where = when {
            mime.startsWith("audio/") -> "Müzik/Boyraz"
            mime.startsWith("image/") -> "Resimler/Boyraz"
            else -> "Filmler/Boyraz"
        }
        nm.notify(job.id.toInt(), Notification.Builder(this, CH_DONE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("İndirildi: ${job.title}")
            .setContentText("$where klasöründe · açmak için dokun")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build())
    }
}
