package com.boyraz.tarayici

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Engellenen reklam / izleyici sayaçları: bugünün ve tüm zamanların toplamı. */
object Stats {
    const val AD = "ad"
    const val TRACK = "track"
    const val OTHER = "other"
    val KINDS = listOf(AD, TRACK, OTHER)

    private lateinit var prefs: SharedPreferences
    var onChange: (() -> Unit)? = null

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) prefs = ctx.getSharedPreferences("stats", Context.MODE_PRIVATE)
    }

    private fun day(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    fun add(kind: String, n: Int) {
        if (n <= 0 || !::prefs.isInitialized) return
        val d = day()
        prefs.edit()
            .putInt("$d.$kind", today(kind) + n)
            .putLong("all", all() + n)
            .apply()
        onChange?.invoke()
    }

    fun today(kind: String): Int = prefs.getInt("${day()}.$kind", 0)
    fun todayTotal(): Int = KINDS.sumOf { today(it) }
    fun all(): Long = prefs.getLong("all", 0L)

    fun fmt(n: Long): String = String.format(Locale("tr", "TR"), "%,d", n)
}
