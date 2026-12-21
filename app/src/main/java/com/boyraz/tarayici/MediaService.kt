package com.boyraz.tarayici

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import org.mozilla.geckoview.MediaSession

/** Ekran kapalıyken / uygulama arka plandayken videonun sesini çalmaya devam ettiren servis. */
class MediaService : Service() {

    companion object {
        private const val CH = "medya"
        private const val ID = 7
        private const val A_PLAY = "play"
        private const val A_PAUSE = "pause"
        private const val A_STOP = "stop"

        var media: MediaSession? = null
        var title: String = ""
        var playing = false
        var running = false
            private set
        var onStopRequested: (() -> Unit)? = null
        /** Uygulama son uygulamalardan kaydırılıp kapatıldı. */
        var onAppClosed: (() -> Unit)? = null

        fun start(ctx: Context) {
            val i = Intent(ctx, MediaService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Exception) {
                // Arka plandan başlatma engellendiyse sessizce geç; ses yine çalar.
            }
        }

        fun refresh(ctx: Context) {
            if (running) start(ctx)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MediaService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            A_PLAY -> { media?.play(); if (media != null) playing = true }
            A_PAUSE -> { media?.pause(); if (media != null) playing = false }
            A_STOP -> {
                media?.pause()
                playing = false
                onStopRequested?.invoke()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        running = true
        val n = build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(ID, n)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Uygulama kapatıldı: video orada dursun, arka planda çalmaya devam etmesin.
        onAppClosed?.invoke()
        media?.pause()
        playing = false
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun pi(action: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code, Intent(this, MediaService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun build(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CH, "Arka planda video", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val toggle = if (media == null) null else if (playing) {
            Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_pause), "Duraklat", pi(A_PAUSE, 2)).build()
        } else {
            Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_play), "Oynat", pi(A_PLAY, 3)).build()
        }
        val stop = Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stop), "Kapat", pi(A_STOP, 4)).build()
        return Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title.ifBlank { "Boyraz Tarayıcı" })
            .setContentText(if (playing) "Arka planda çalıyor" else "Duraklatıldı")
            .setContentIntent(open)
            .setOngoing(playing)
            // Sayfa medya bilgisini vermiyorsa düğmeler çalışmaz; o zaman bildirime basınca uygulama açılır.
            .apply {
                if (toggle != null) {
                    addAction(toggle)
                    addAction(stop)
                    setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1))
                }
            }
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }
}
