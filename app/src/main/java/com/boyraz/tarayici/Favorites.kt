package com.boyraz.tarayici

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class Fav(val title: String, val url: String)

/** Ana ekrandaki "Sık açtıkların" kutuları. */
object Favorites {
    private val tr = Locale("tr", "TR")
    private val defaults = listOf(
        Fav("YouTube", "https://m.youtube.com"),
        Fav("Google", "https://www.google.com"),
        Fav("Haberler", "https://news.google.com/?hl=tr&gl=TR&ceid=TR:tr"),
        Fav("Hava Durumu", "https://www.mgm.gov.tr"),
        Fav("Vikipedi", "https://tr.wikipedia.org"),
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("favs", Context.MODE_PRIVATE)

    fun load(ctx: Context): MutableList<Fav> {
        val raw = prefs(ctx).getString("list", null) ?: return defaults.toMutableList()
        return try {
            val a = JSONArray(raw)
            MutableList(a.length()) { i ->
                val o = a.getJSONObject(i)
                Fav(o.getString("t"), o.getString("u"))
            }
        } catch (e: Exception) {
            defaults.toMutableList()
        }
    }

    fun save(ctx: Context, list: List<Fav>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("t", it.title).put("u", it.url)) }
        prefs(ctx).edit().putString("list", a.toString()).apply()
    }

    fun add(ctx: Context, fav: Fav) {
        val l = load(ctx)
        l.removeAll { it.url == fav.url }
        l.add(fav)
        save(ctx, l)
    }

    fun remove(ctx: Context, fav: Fav) {
        val l = load(ctx)
        l.removeAll { it.url == fav.url }
        save(ctx, l)
    }

    /** Sesli komutta söylenen ad bir kutuyla eşleşiyorsa onu bulur ("youtube aç" gibi). */
    fun match(ctx: Context, spoken: String): Fav? {
        val s = spoken.lowercase(tr).replace(" aç", "").replace("'i", "").replace("'yi", "").trim()
        return load(ctx).firstOrNull { it.title.lowercase(tr) == s }
    }

    fun titleFor(url: String, pageTitle: String?): String {
        if (!pageTitle.isNullOrBlank()) return pageTitle.take(24)
        val host = Uri.parse(url).host ?: url
        return host.removePrefix("www.").removePrefix("m.").substringBefore('.')
            .replaceFirstChar { it.titlecase(tr) }
    }
}
