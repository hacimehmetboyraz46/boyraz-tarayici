package com.boyraz.tarayici

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Uyku zamanlayıcısı: seçilen süre dolunca çalan müziği / videoyu durdurur. */
object Uyku {
    val SURELER = listOf(0, 15, 30, 45, 60, 90) // dakika; 0 = kapalı

    private val el = Handler(Looper.getMainLooper())
    private var bitis = 0L

    /** Kalan dakika (yukarı yuvarlanır); kurulu değilse 0. */
    val kalan: Int
        get() = if (bitis == 0L) 0
        else ((bitis - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1)

    fun kur(dakika: Int, dolunca: () -> Unit) {
        kapat()
        if (dakika <= 0) return
        val ms = dakika * 60_000L
        bitis = SystemClock.elapsedRealtime() + ms
        // Müzik çalarken telefon derin uykuya geçmediği için bekleme arka planda da işler.
        el.postDelayed({ bitis = 0L; dolunca() }, ms)
    }

    fun kapat() {
        el.removeCallbacksAndMessages(null)
        bitis = 0L
    }
}
