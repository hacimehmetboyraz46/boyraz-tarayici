package com.boyraz.tarayici

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

data class Visit(val url: String, val title: String, val time: Long)

/** Gezinti geçmişi: en yeni üstte, aynı adres bir kez, en fazla 300 kayıt. */
object History {
    private const val MAX = 300

    // Geçmiş kaydı sayfa yüklenirken ana iş parçacığını meşgul etmesin diye arka planda yazılır.
    private val io = Executors.newSingleThreadExecutor()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("history", Context.MODE_PRIVATE)

    fun load(ctx: Context): MutableList<Visit> {
        val raw = prefs(ctx).getString("list", null) ?: return mutableListOf()
        return try {
            val a = JSONArray(raw)
            MutableList(a.length()) { i ->
                val o = a.getJSONObject(i)
                Visit(o.getString("u"), o.optString("t"), o.optLong("z"))
            }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun save(ctx: Context, list: List<Visit>) {
        val a = JSONArray()
        list.take(MAX).forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("z", it.time)) }
        prefs(ctx).edit().putString("list", a.toString()).apply()
    }

    private fun worth(url: String): Boolean = url.startsWith("http://") || url.startsWith("https://")

    fun add(ctx: Context, url: String, title: String?) {
        if (!worth(url)) return
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        io.execute {
            val list = load(app)
            val old = list.firstOrNull { it.url == url }
            list.removeAll { it.url == url }
            list.add(0, Visit(url, title?.takeIf { it.isNotBlank() } ?: old?.title ?: "", now))
            save(app, list)
        }
    }

    fun setTitle(ctx: Context, url: String, title: String?) {
        if (!worth(url) || title.isNullOrBlank()) return
        val app = ctx.applicationContext
        io.execute {
            val list = load(app)
            val i = list.indexOfFirst { it.url == url }
            if (i < 0) return@execute
            list[i] = list[i].copy(title = title)
            save(app, list)
        }
    }

    fun clear(ctx: Context) = prefs(ctx).edit().remove("list").apply()

    fun remove(ctx: Context, url: String) {
        val list = load(ctx)
        if (list.removeAll { it.url == url }) save(ctx, list)
    }

    /** [since] (ms) sonrasında girilenleri siler; 0 ise tamamını. */
    fun clearSince(ctx: Context, since: Long) {
        if (since <= 0L) return clear(ctx)
        val list = load(ctx)
        if (list.removeAll { it.time >= since }) save(ctx, list)
    }

    /** Başlığın sonundaki " - YouTube" gibi site adını ve "(3) " bildirim sayısını atar. */
    fun cleanTitle(v: Visit): String {
        var t = v.title.trim().replace(Regex("^\\(\\d+\\)\\s*"), "")
        val h = host(v.url).substringBefore('.').lowercase()
        val m = Regex("\\s[-–|·]\\s([^-–|·]{2,30})$").find(t)
        if (m != null && h.length > 2 && m.groupValues[1].lowercase().replace(" ", "").contains(h)) t = t.substring(0, m.range.first)
        return t.ifBlank { host(v.url) }
    }

    fun host(url: String): String =
        (Uri.parse(url).host ?: url).removePrefix("www.").removePrefix("m.")

    /** Ana ekran için: her siteden en son girilen sayfa, en fazla [n] tane. */
    fun recentSites(ctx: Context, n: Int): List<Visit> {
        val seen = HashSet<String>()
        return load(ctx).filter { seen.add(host(it.url)) }.take(n)
    }
}
