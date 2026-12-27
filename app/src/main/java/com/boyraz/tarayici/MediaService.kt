package com.boyraz.tarayici

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import org.mozilla.geckoview.MediaSession
import java.util.WeakHashMap
import android.media.session.MediaSession as AndroidOturum

/**
 * Ekran kapalıyken / uygulama arka plandayken sesi çalmaya devam ettiren servis.
 * Çalan şarkıyı Android'e de tanıtır: bildirimde ve kilit ekranında kapak, şarkıcı, önceki/sonraki
 * ve ilerleme çubuğu çıkar; Bluetooth kulaklık ve araba tuşları çalışır.
 */
class MediaService : Service() {

    /** Çalan şarkının bilgileri; her sekmenin kendi kaydı var. */
    class Bilgi {
        var ad = ""
        var kim = ""
        var resim: Bitmap? = null
        var ozellik = 0L
        var sure = -1.0          // saniye; canlı yayında -1
        private var yer = 0.0
        private var hiz = 1.0
        private var an = SystemClock.elapsedRealtime()

        fun simdi(caliyor: Boolean): Double {
            val gecen = if (caliyor) (SystemClock.elapsedRealtime() - an) / 1000.0 * hiz else 0.0
            val s = yer + gecen
            return if (sure > 0) s.coerceIn(0.0, sure) else s.coerceAtLeast(0.0)
        }

        fun yaz(yeni: Double, h: Double = hiz) {
            yer = if (yeni.isFinite()) yeni.coerceAtLeast(0.0) else 0.0
            hiz = if (h.isFinite() && h > 0) h else 1.0
            an = SystemClock.elapsedRealtime()
        }

        fun hizi() = hiz
    }

    companion object {
        private const val CH = "medya"
        private const val ID = 7
        private const val A_PLAY = "play"
        private const val A_PAUSE = "pause"
        private const val A_STOP = "stop"
        private const val A_NEXT = "next"
        private const val A_PREV = "prev"

        private var ben: MediaService? = null
        private val bilgiler = WeakHashMap<MediaSession, Bilgi>()
        private val sayfaBilgisi = Bilgi() // sayfa medya bilgisi vermiyorsa

        var media: MediaSession? = null
        val running get() = ben != null
        var onStopRequested: (() -> Unit)? = null
        /** Uygulama son uygulamalardan kaydırılıp kapatıldı. */
        var onAppClosed: (() -> Unit)? = null

        fun bilgi(m: MediaSession?): Bilgi =
            if (m == null) sayfaBilgisi else bilgiler.getOrPut(m) { Bilgi() }

        fun unut(m: MediaSession) { bilgiler.remove(m) }

        var title: String
            get() = bilgi(media).ad
            set(v) { bilgi(media).ad = v }

        var playing = false
            set(v) {
                if (field != v) bilgi(media).let { it.yaz(it.simdi(field)) }
                field = v
            }

        /** Şarkının neresinde olduğumuz; [m] çalan sekme değilse yalnızca kaydedilir. */
        fun konum(m: MediaSession?, saniye: Double, sure: Double, hiz: Double? = null) {
            val b = bilgi(m)
            val s = if (sure.isFinite() && sure > 0) sure else -1.0
            val yeniSure = kotlin.math.abs(s - b.sure) > 0.5
            b.sure = s
            b.yaz(saniye, hiz ?: b.hizi())
            if (m === media) ben?.let { if (yeniSure) it.yenile() else it.durumYaz() }
        }

        fun start(ctx: Context) {
            val s = ben
            if (s != null) { s.yenile(); return }
            try {
                ctx.startForegroundService(Intent(ctx, MediaService::class.java))
            } catch (e: Exception) {
                // Arka plandan başlatma engellendiyse sessizce geç; ses yine çalar.
            }
        }

        fun refresh() { ben?.yenile() }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MediaService::class.java))
        }
    }

    private lateinit var oturum: AndroidOturum
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm.createNotificationChannel(
            NotificationChannel(CH, "Müzik ve video", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
        )
        oturum = AndroidOturum(this, "Boyraz").apply {
            setCallback(tuslar, Handler(Looper.getMainLooper()))
            setSessionActivity(uygulama())
        }
        ben = this
    }

    /** Bildirim, kilit ekranı, kulaklık ve araba düğmeleri buraya gelir. */
    private val tuslar = object : AndroidOturum.Callback() {
        override fun onPlay() = yap(A_PLAY)
        override fun onPause() = yap(A_PAUSE)
        override fun onStop() = yap(A_STOP)
        override fun onSkipToNext() = yap(A_NEXT)
        override fun onSkipToPrevious() = yap(A_PREV)
        override fun onFastForward() { media?.seekForward() }
        override fun onRewind() { media?.seekBackward() }
        override fun onSeekTo(pos: Long) {
            val m = media ?: return
            val s = pos / 1000.0
            m.seekTo(s, false)
            bilgi(m).yaz(s)
            durumYaz()
        }
        override fun onCustomAction(action: String, extras: Bundle?) { if (action == A_STOP) yap(A_STOP) }
    }

    private fun yap(a: String?) {
        val m = media
        when (a) {
            A_PLAY -> if (m != null) { m.play(); playing = true; yenile() }
            A_PAUSE -> if (m != null) { m.pause(); playing = false; yenile() }
            A_NEXT -> m?.nextTrack()
            A_PREV -> m?.previousTrack()
            A_STOP -> kapat()
        }
    }

    private fun kapat() {
        media?.pause()
        playing = false
        onStopRequested?.invoke()
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == null) {
            oturum.isActive = true
            durumYaz()
            val n = build()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(ID, n)
            }
            bilgiYaz()
        } else yap(intent.action)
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
        ben = null
        oturum.isActive = false
        oturum.release()
        super.onDestroy()
    }

    // ------------------------------------------------ Android'e tanıtma

    private fun yenile() {
        bilgiYaz()
        durumYaz()
        try { nm.notify(ID, build()) } catch (_: Exception) {}
    }

    private fun bilgiYaz() {
        val b = bilgi(media)
        oturum.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, b.ad.ifBlank { "Boyraz Tarayıcı" })
                .putString(MediaMetadata.METADATA_KEY_ARTIST, b.kim)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (b.sure > 0) (b.sure * 1000).toLong() else -1L)
                .apply { b.resim?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                .build()
        )
    }

    private fun var_(o: Long) = media != null && bilgi(media).ozellik and o != 0L

    private fun durumYaz() {
        val b = bilgi(media)
        var a = 0L
        if (media != null) {
            a = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
            if (var_(MediaSession.Feature.NEXT_TRACK)) a = a or PlaybackState.ACTION_SKIP_TO_NEXT
            if (var_(MediaSession.Feature.PREVIOUS_TRACK)) a = a or PlaybackState.ACTION_SKIP_TO_PREVIOUS
            if (b.sure > 0) a = a or PlaybackState.ACTION_SEEK_TO
        }
        oturum.setPlaybackState(
            PlaybackState.Builder()
                .setActions(a)
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    (b.simdi(playing) * 1000).toLong(), if (playing) b.hizi().toFloat() else 0f,
                )
                // Yeni Android'de bildirim düğmeleri buradan okunur.
                .addCustomAction(PlaybackState.CustomAction.Builder(A_STOP, "Kapat", R.drawable.ic_stop).build())
                .build()
        )
    }

    private fun uygulama(): PendingIntent = PendingIntent.getActivity(
        this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun pi(action: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code, Intent(this, MediaService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun dugme(resim: Int, ad: String, action: String, code: Int) =
        Notification.Action.Builder(Icon.createWithResource(this, resim), ad, pi(action, code)).build()

    private fun build(): Notification {
        val b = bilgi(media)
        val n = Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(b.ad.ifBlank { "Boyraz Tarayıcı" })
            .setContentText(b.kim.ifBlank { if (playing) "Arka planda çalıyor" else "Duraklatıldı" })
            .setContentIntent(uygulama())
            .setDeleteIntent(pi(A_STOP, 4))
            .setOngoing(playing)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        b.resim?.let { n.setLargeIcon(it) }
        // Sayfa medya bilgisini vermiyorsa düğmeler çalışmaz; o zaman bildirime basınca uygulama açılır.
        if (media != null) {
            val onceki = var_(MediaSession.Feature.PREVIOUS_TRACK)
            val sonraki = var_(MediaSession.Feature.NEXT_TRACK)
            if (onceki) n.addAction(dugme(R.drawable.ic_prev, "Önceki", A_PREV, 5))
            n.addAction(
                if (playing) dugme(R.drawable.ic_pause, "Duraklat", A_PAUSE, 2)
                else dugme(R.drawable.ic_play, "Oynat", A_PLAY, 3)
            )
            if (sonraki) n.addAction(dugme(R.drawable.ic_next, "Sonraki", A_NEXT, 6))
            n.addAction(dugme(R.drawable.ic_stop, "Kapat", A_STOP, 4))
            val stil = Notification.MediaStyle().setMediaSession(oturum.sessionToken)
            if (onceki && sonraki) stil.setShowActionsInCompactView(0, 1, 2) else stil.setShowActionsInCompactView(0, 1)
            n.setStyle(stil)
        }
        return n.build()
    }
}
