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
    private var alici: BroadcastReceiver? = null
    var media: MediaSession? = null

    private val dinleyici = AudioManager.OnAudioFocusChangeListener { d ->
        when (d) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { // arama, alarm, sesli mesaj
                if (MediaService.playing || media != null) aramaIcinDurdu = true
                try { media?.pause() } catch (_: Exception) {}
            }
            AudioManager.AUDIOFOCUS_LOSS -> { // başka uygulama müzik açtı
                aramaIcinDurdu = false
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

    fun birak(ctx: Context, m: MediaSession?) {
        if (m != null && m !== media) return
        media = null
        aramaIcinDurdu = false
        val am = ctx.getSystemService(AudioManager::class.java)
        istek?.let { try { am?.abandonAudioFocusRequest(it) } catch (_: Exception) {} }
        alici?.let { try { ctx.applicationContext.unregisterReceiver(it) } catch (_: Exception) {} }
        alici = null
    }
}
