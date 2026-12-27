package com.boyraz.tarayici

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Uyku zamanlayıcısı: seçilen süre dolunca çalan müziği / videoyu durdurur. */
object Uyku {
    val SURELER = listOf(0, 15, 30, 45, 60, 90) // dakika; 0 = kapalı
    private const val ARALIK = 30_000L

    private val el = Handler(Looper.getMainLooper())
    private var bitis = 0L

    /** Kalan dakika (yukarı yuvarlanır); kurulu değilse 0. */
    val kalan: Int
        get() {
            val ms = bitis - SystemClock.elapsedRealtime()
            return if (bitis == 0L || ms < -ARALIK) 0 else ((ms + 59_999) / 60_000).toInt().coerceAtLeast(1)
        }

    fun kur(dakika: Int, dolunca: () -> Unit) {
        kapat()
        if (dakika <= 0) return
        bitis = SystemClock.elapsedRealtime() + dakika * 60_000L
        bekle(dolunca)
    }

    private fun bekle(dolunca: () -> Unit) {
        val ms = bitis - SystemClock.elapsedRealtime()
        if (ms > 0) { el.postDelayed({ bekle(dolunca) }, ms.coerceAtMost(ARALIK)); return }
        bitis = 0L
        // Müzik zaten durmuş, telefon uykuya dalmış ve süre çoktan geçmişse
        // sonradan açılan müziğe dokunma.
        if (ms > -2 * ARALIK) dolunca()
    }

    fun kapat() {
        el.removeCallbacksAndMessages(null)
        bitis = 0L
    }
}
