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
import android.os.IBinder
import android.os.SystemClock
import org.mozilla.geckoview.MediaSession
import java.util.WeakHashMap
import android.media.session.MediaSession as SistemOturumu

/** Ekran kapalıyken / uygulama arka plandayken videonun sesini çalmaya devam ettiren servis. */
class MediaService : Service() {

    companion object {
        private const val CH = "medya"
        private const val ID = 7
        private const val A_PLAY = "play"
        private const val A_PAUSE = "pause"
        private const val A_STOP = "stop"
        private const val A_NEXT = "next"
        private const val A_PREV = "prev"

        var media: MediaSession? = null
        var title: String = ""
        var playing = false
            set(v) {
                if (v == field) return
                // Durunca/başlayınca geçen süre o ana kadar işlenir.
                konum = simdi()
                konumAni = SystemClock.elapsedRealtime()
                field = v
            }

        /** Sayfanın desteklediği komutlar (önceki/sonraki şarkı, sarma). */
        val ozellik = WeakHashMap<MediaSession, Long>()
        private var sanatci = ""
        private var album = ""
        private var kapak: Bitmap? = null
        private var sonParca: MediaSession.Metadata? = null

        // Kilit ekranındaki süre çubuğu (saniye).
        private var konum = 0.0
        private var konumAni = 0L
        private var sure = 0.0
        private var hiz = 1.0

        private var servis: MediaService? = null

        private fun simdi(): Double {
            val k = if (playing) konum + (SystemClock.elapsedRealtime() - konumAni) / 1000.0 * hiz else konum
            return if (sure > 0) k.coerceIn(0.0, sure) else k
        }

        /** Süre bilgisini işler; bildirimin yenilenmesini gerektiren bir değişiklik varsa true. */
        fun konumla(yer: Double, toplam: Double, oran: Double): Boolean {
            val eskiYer = simdi()
            val eskiSure = sure
            val eskiHiz = hiz
            konum = if (yer.isFinite()) yer else 0.0
            konumAni = SystemClock.elapsedRealtime()
            sure = if (toplam.isFinite()) toplam else 0.0
            hiz = if (oran.isFinite() && oran > 0) oran else 1.0
            return kotlin.math.abs(konum - eskiYer) > 1.5 || sure != eskiSure || hiz != eskiHiz
        }

        /** Yeni şarkı/video bilgisi; kapak resmi sonradan iner, gelince [bitti] çağrılır. */
        fun parca(m: MediaSession.Metadata, bitti: () -> Unit) {
            val ad = m.title ?: ""
            if (ad != title || (m.artist ?: "") != sanatci) kapak = null
            title = ad
            sanatci = m.artist ?: ""
            album = m.album ?: ""
            sonParca = m
            try {
                m.artwork?.getBitmap(512)?.accept({ b ->
                    if (b != null && sonParca === m) { kapak = b; bitti() }
                }, { })
            } catch (_: Exception) {}
        }

        fun parcaSil() {
            title = ""
            sanatci = ""
            album = ""
            kapak = null
            sonParca = null
            konumla(0.0, 0.0, 1.0)
        }

        /** Motor çalan medyayı bildirmediyse komut doğrudan sayfaya gider: true = oynat, false = durdur. */
        var sayfaya: ((Boolean) -> Unit)? = null
        var onStopRequested: (() -> Unit)? = null
        /** Kullanıcı bildirimden, kilit ekranından ya da kulaklıktan komut verdi: true = çal, false = durdur. */
        var onKomut: ((Boolean) -> Unit)? = null
        /** Uygulama son uygulamalardan kaydırılıp kapatıldı. */
        var onAppClosed: (() -> Unit)? = null

        fun start(ctx: Context) {
            // Servis zaten açıksa doğrudan güncelle: uygulama arkadayken Android yeni başlatmaya izin vermez.
            servis?.let { it.goster(); return }
            val i = Intent(ctx, MediaService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (e: Exception) {
                // Arka plandan başlatma engellendiyse sessizce geç; ses yine çalar.
            }
        }

        fun refresh(ctx: Context) {
            servis?.goster()
        }

        fun stop(ctx: Context) {
            servis = null
            ctx.stopService(Intent(ctx, MediaService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Android'in medya oturumu: kilit ekranı, bildirim ve kulaklık düğmeleri buradan çalışır. */
    private val oturum by lazy {
        SistemOturumu(this, "Boyraz").apply {
            setCallback(object : SistemOturumu.Callback() {
                override fun onPlay() = komut(A_PLAY)
                override fun onPause() = komut(A_PAUSE)
                override fun onSkipToNext() = komut(A_NEXT)
                override fun onSkipToPrevious() = komut(A_PREV)
                override fun onStop() = komut(A_STOP)
                override fun onCustomAction(action: String, extras: android.os.Bundle?) = komut(action)
                override fun onSeekTo(pos: Long) {
                    try { media?.seekTo(pos / 1000.0, false) } catch (_: Exception) { return }
                    konumla(pos / 1000.0, sure, hiz)
                    goster()
                }
            })
        }
    }

    private fun komut(a: String?) {
        val m = media
        when (a) {
            A_PLAY, A_NEXT, A_PREV -> onKomut?.invoke(true)
            A_PAUSE, A_STOP -> { SesOdagi.vazgec(); onKomut?.invoke(false) }
        }
        when (a) {
            A_PLAY -> { if (m != null) m.play() else sayfaya?.invoke(true); playing = true }
            A_PAUSE -> { if (m != null) m.pause() else sayfaya?.invoke(false); playing = false }
            A_NEXT -> m?.nextTrack()
            A_PREV -> m?.previousTrack()
            A_STOP -> {
                if (m != null) m.pause() else sayfaya?.invoke(false)
                playing = false
                if (Gecko.testExt != "eski") SesOdagi.birak(this, null)
                onStopRequested?.invoke()
                servis = null
                stopSelf()
                return
            }
        }
        if (a != null) goster()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        servis = this
        goster()
        komut(intent?.action)
        return START_NOT_STICKY
    }

    private fun goster() {
        val n = build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(ID, n)
            }
        } catch (_: Exception) {
            // Android izin vermediyse sessizce geç; ses yine çalar.
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Uygulama kapatıldı: video orada dursun, arka planda çalmaya devam etmesin.
        onAppClosed?.invoke()
        media?.pause()
        playing = false
        servis = null
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (servis === this) servis = null
        oturum.release()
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
        val oz = media?.let { ozellik[it] } ?: 0L
        val onceki = oz and MediaSession.Feature.PREVIOUS_TRACK != 0L
        val sonraki = oz and MediaSession.Feature.NEXT_TRACK != 0L
        fun dugme(simge: Int, ad: String, a: String, kod: Int) =
            Notification.Action.Builder(Icon.createWithResource(this, simge), ad, pi(a, kod)).build()
        oturumuYaz(oz, onceki, sonraki)
        return Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title.ifBlank { "Boyraz Tarayıcı" })
            .setContentText(sanatci.ifBlank { if (playing) "Arka planda çalıyor" else "Duraklatıldı" })
            .setLargeIcon(kapak)
            .setContentIntent(open)
            .setOngoing(playing)
            .apply {
                if (media != null || sayfaya != null) {
                    if (onceki) addAction(dugme(R.drawable.ic_prev, "Önceki", A_PREV, 5))
                    addAction(
                        if (playing) dugme(R.drawable.ic_pause, "Duraklat", A_PAUSE, 2)
                        else dugme(R.drawable.ic_play, "Oynat", A_PLAY, 3)
                    )
                    if (sonraki) addAction(dugme(R.drawable.ic_next, "Sonraki", A_NEXT, 6))
                    addAction(dugme(R.drawable.ic_stop, "Kapat", A_STOP, 4))
                    val n = 2 + (if (onceki) 1 else 0) + (if (sonraki) 1 else 0)
                    setStyle(
                        Notification.MediaStyle().setMediaSession(oturum.sessionToken)
                            .setShowActionsInCompactView(*IntArray(minOf(n, 3)) { it })
                    )
                }
            }
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }

    /** Şarkı adı, kapak, süre ve kullanılabilir düğmeler (Android 13+ bildirimi buradan çizer). */
    private fun oturumuYaz(oz: Long, onceki: Boolean, sonraki: Boolean) {
        val m = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title.ifBlank { "Boyraz Tarayıcı" })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, sanatci)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
        if (sure > 0) m.putLong(MediaMetadata.METADATA_KEY_DURATION, (sure * 1000).toLong())
        kapak?.let { m.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        var izin = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (onceki) izin = izin or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (sonraki) izin = izin or PlaybackState.ACTION_SKIP_TO_NEXT
        if (oz and MediaSession.Feature.SEEK_TO != 0L) izin = izin or PlaybackState.ACTION_SEEK_TO
        oturum.setMetadata(m.build())
        oturum.setPlaybackState(
            PlaybackState.Builder()
                .setActions(izin)
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    (simdi() * 1000).toLong(), if (playing) hiz.toFloat() else 0f,
                )
                .addCustomAction(PlaybackState.CustomAction.Builder(A_STOP, "Kapat", R.drawable.ic_stop).build())
                .build()
        )
        oturum.isActive = media != null || sayfaya != null
    }
}
