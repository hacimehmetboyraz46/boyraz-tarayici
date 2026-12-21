package com.boyraz.tarayici

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Engellenen reklam / izleyici sayaçları.
 *
 * Önemli: Bir sayfa açılırken yüzlerce reklam engellenir. Eskiden her biri ayrı ayrı
 * diske yazılıyordu ve bu, sayfa yüklenmesini yavaşlatıyordu (özellikle TV'de). Artık
 * sayılar bellekte biriktirilir ve en fazla birkaç saniyede bir diske yazılır.
 */
object Stats {
    const val AD = "ad"
    const val TRACK = "track"
    const val OTHER = "other"
    val KINDS = listOf(AD, TRACK, OTHER)

    private lateinit var prefs: SharedPreferences
    var onChange: (() -> Unit)? = null

    private val pending = HashMap<String, Int>()
    private var allDelta = 0L
    private val main = Handler(Looper.getMainLooper())
    private var flushQueued = false
    private val flusher = Runnable { flush() }

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) prefs = ctx.getSharedPreferences("stats", Context.MODE_PRIVATE)
    }

    private fun day(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    /** Çok ucuz: sadece bellekte sayar; diske yazmayı seyrek yapar. */
    fun add(kind: String, n: Int) {
        if (n <= 0 || !::prefs.isInitialized) return
        synchronized(pending) {
            pending[kind] = (pending[kind] ?: 0) + n
            allDelta += n
        }
        if (!flushQueued) {
            flushQueued = true
            main.postDelayed(flusher, 4000)
        }
    }

    private fun flush() {
        flushQueued = false
        val snap: Map<String, Int>
        val add: Long
        synchronized(pending) {
            if (pending.isEmpty() && allDelta == 0L) return
            snap = HashMap(pending)
            add = allDelta
            pending.clear()
            allDelta = 0L
        }
        val d = day()
        val e = prefs.edit()
        for ((k, v) in snap) e.putInt("$d.$k", prefs.getInt("$d.$k", 0) + v)
        e.putLong("all", prefs.getLong("all", 0L) + add)
        e.apply()
        onChange?.invoke()
    }

    /** Uygulama arka plana geçerken çağrılır: bekleyen sayıları hemen yazar. */
    fun flushNow() {
        main.removeCallbacks(flusher)
        flush()
    }

    fun today(kind: String): Int =
        if (::prefs.isInitialized) prefs.getInt("${day()}.$kind", 0) else 0

    fun todayTotal(): Int = KINDS.sumOf { today(it) }
    fun all(): Long = if (::prefs.isInitialized) prefs.getLong("all", 0L) else 0L
    fun fmt(n: Long): String = String.format(Locale("tr", "TR"), "%,d", n)
}
