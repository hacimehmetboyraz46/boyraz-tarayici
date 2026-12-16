package com.boyraz.tarayici

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Kaydettiğim sayfalar: kullanıcının sakladığı sayfalar, en yeni üstte. */
object Saved {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("saved", Context.MODE_PRIVATE)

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
        list.take(1000).forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("z", it.time)) }
        prefs(ctx).edit().putString("list", a.toString()).apply()
    }

    fun has(ctx: Context, url: String) = load(ctx).any { it.url == url }

    fun add(ctx: Context, url: String, title: String?) {
        if (!url.startsWith("http")) return
        val list = load(ctx)
        list.removeAll { it.url == url }
        list.add(0, Visit(url, title?.takeIf { it.isNotBlank() } ?: "", System.currentTimeMillis()))
        save(ctx, list)
    }

    fun remove(ctx: Context, url: String) {
        val list = load(ctx)
        if (list.removeAll { it.url == url }) save(ctx, list)
    }
}
