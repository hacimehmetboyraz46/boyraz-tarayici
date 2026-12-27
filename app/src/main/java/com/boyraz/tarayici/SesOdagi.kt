package com.boyraz.tarayici

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import org.mozilla.geckoview.MediaSession

/**
 * Android ses odağı: telefon çalınca / aramadayken video durur, arama bitince
 * kaldığı yerden devam eder. Kulaklık çıkarılınca da durur.
 */
object SesOdagi {
    private var istek: AudioFocusRequest? = null
    private var aramaIcinDurdu = false
    private var caliyor = false
    private var alici: BroadcastReceiver? = null
    var media: MediaSession? = null

    private val dinleyici = AudioManager.OnAudioFocusChangeListener { d ->
        Gecko.log("ODAK $d caliyor=$caliyor")
        when (d) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { // arama, alarm, sesli mesaj
                // Yalnızca o an gerçekten çalan şey aramadan sonra sürer; zaten duraklatılmış şarkı kendiliğinden başlamaz.
                if (caliyor || Gecko.testExt == "eski") aramaIcinDurdu = true
                try { media?.pause() } catch (_: Exception) {}
            }
            AudioManager.AUDIOFOCUS_LOSS -> { // başka uygulama müzik açtı
                aramaIcinDurdu = false
                MediaService.onKomut?.invoke(false)
                try { media?.pause() } catch (_: Exception) {}
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (aramaIcinDurdu) try { media?.play() } catch (_: Exception) {}
                aramaIcinDurdu = false
            }
        }
    }

    fun al(ctx: Context, m: MediaSession) {
        media = m
        caliyor = true
        aramaIcinDurdu = false
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        if (istek == null) {
            istek = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(dinleyici)
                .build()
        }
        try { am.requestAudioFocus(istek!!) } catch (_: Exception) {}
        if (alici == null) {
            alici = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    vazgec()
                    MediaService.onKomut?.invoke(false)
                    try { media?.pause() } catch (_: Exception) {}
                }
            }
            try {
                ctx.applicationContext.registerReceiver(
                    alici, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                )
            } catch (_: Exception) {}
        }
    }

    /** Çalan şey durdu (kim durdurursa durdursun). */
    fun durdu(m: MediaSession) {
        if (m === media) caliyor = false
    }

    /** Kullanıcı kendisi durdurdu: arama bitince yeniden başlatma. */
    fun vazgec() {
        aramaIcinDurdu = false
    }

    fun birak(ctx: Context, m: MediaSession?) {
        if (m != null && m !== media) return
        media = null
        caliyor = false
        aramaIcinDurdu = false
        val am = ctx.getSystemService(AudioManager::class.java)
        istek?.let { try { am?.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        alici?.let { try { ctx.applicationContext.unregisterReceiver(it) } catch (_: Exception) {} }
        alici = null
    }
}
