package com.boyraz.tarayici

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.UiModeManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Yeni sürüm denetimi: GitHub'daki son sürümü okur, bildirir, indirip kurar. */
object Updater {
    private const val API =
        "https://api.github.com/repos/hacimehmetboyraz46/boyraz-tarayici/releases/latest"
    private const val CH = "guncelleme"
    private const val NOTIF_ID = 11
    private const val JOB_ID = 21
    const val ACTION_SHOW = "com.boyraz.tarayici.GUNCELLEME"

    data class Info(val code: Long, val tag: String, val notes: String, val url: String)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)

    fun currentCode(ctx: Context): Long {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        @Suppress("DEPRECATION")
        return if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }

    fun currentName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""

    fun isTv(ctx: Context): Boolean {
        if (System.currentTimeMillis() > 0) return true
        val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        return ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    /** Ağdan okur; ana iş parçacığında çağırma. Yeni sürüm yoksa null. */
    fun fetch(ctx: Context): Info? {
        return try {
            val c = URL(API).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "BoyrazTarayici")
            if (c.responseCode != 200) return null
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = o.optString("tag_name")
            val code = tag.filter { it.isDigit() }.toLongOrNull() ?: return null
            // 64 bit işlemcili cihaza (yeni TV'ler dahil) 64 bit sürüm: belirgin şekilde daha hızlı.
            // TV/telefon farkı uygulama açılınca otomatik anlaşılır, dosya adı önemli değil.
            val is64 = android.os.Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a")
            val want = if (is64) "BoyrazTarayici-Telefon.apk" else "BoyrazTarayici-TV.apk"
            val assets = o.optJSONArray("assets") ?: return null
            var url = ""
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == want) url = a.optString("browser_download_url")
            }
            if (url.isEmpty()) return null
            val notes = o.optString("body").trim().ifEmpty { "Hata düzeltmeleri ve iyileştirmeler." }
            val info = Info(code, tag, notes, url)
            prefs(ctx).edit()
                .putLong("code", code).putString("tag", tag)
                .putString("notes", notes).putString("url", url).apply()
            if (code > currentCode(ctx)) info else null
        } catch (e: Exception) {
            null
        }
    }

    /** Son okunan bilgiden, hâlâ yeniyse. */
    fun cached(ctx: Context): Info? {
        val p = prefs(ctx)
        val code = p.getLong("code", 0)
        if (code <= currentCode(ctx)) return null
        return Info(code, p.getString("tag", "") ?: "", p.getString("notes", "") ?: "", p.getString("url", "") ?: "")
    }

    /** Arka plan denetimi: yeni sürüm varsa her sürüm için bir kez bildirim gösterir. */
    fun checkAndNotify(ctx: Context) {
        val info = fetch(ctx) ?: return
        val p = prefs(ctx)
        if (p.getLong("notified", 0) >= info.code) return
        p.edit().putLong("notified", info.code).apply()
        notify(ctx, info)
    }

    private fun notify(ctx: Context, info: Info) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CH, "Yeni sürüm", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            ctx, 5,
            Intent(ctx, MainActivity::class.java).setAction(ACTION_SHOW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Yeni sürüm mevcut: ${info.tag}")
            .setContentText("Güncellemek için dokun")
            .setStyle(
                Notification.BigTextStyle()
                    .setBigContentTitle("Boyraz Tarayıcı ${info.tag} hazır")
                    .bigText("Bu sürümde güncellenen özellikler:\n${info.notes}")
            )
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIF_ID, n)
        } catch (_: SecurityException) {}
    }

    /** 6 saatte bir (internet varken) arka planda denetle; telefon yeniden başlasa da sürer. */
    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(6 * 60 * 60 * 1000L)
            .setPersisted(true)
            .build()
        try {
            js.schedule(job)
        } catch (_: Exception) {}
    }

    // ------------------------------------------------ indir ve kur

    /** APK'yı indirir. Bilinmeyen kaynak izni yoksa önce o ayarı açar ve false döner. */
    fun download(ctx: Context, info: Info): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val dm = ctx.getSystemService(DownloadManager::class.java)
        val req = DownloadManager.Request(Uri.parse(info.url))
            .setTitle("Boyraz Tarayıcı ${info.tag}")
            .setDescription("Yeni sürüm indiriliyor")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, "BoyrazTarayici-${info.tag}.apk")
        val id = dm.enqueue(req)
        prefs(ctx).edit().putLong("download", id).apply()
        return true
    }

    /** İndirme bitince kurulum ekranını açar. */
    fun onDownloadComplete(ctx: Context, id: Long) {
        if (id != prefs(ctx).getLong("download", -1)) return
        val dm = ctx.getSystemService(DownloadManager::class.java)
        val uri = dm.getUriForDownloadedFile(id) ?: return
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
        } catch (_: Exception) {}
    }
}

class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            Gecko.log("LISTE is basladi")
            if (Updater.isTv(applicationContext)) Liste.yenile(applicationContext)
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
