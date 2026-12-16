package com.boyraz.tarayici

import android.net.Uri
import org.json.JSONObject

/**
 * Instagram gönderisi / reels indirme. Adresleri sayfanın içindeki yardımcı eklenti
 * (assets/bgplay/ig.js) kullanıcının kendi oturumuyla bulur; burada seçeneklere çevrilir.
 */
object InstaDl {
    private val POST = Regex("^/(?:p|reels?|tv)/([A-Za-z0-9_-]+)")

    fun isPostPage(url: String): Boolean {
        val u = try { Uri.parse(url) } catch (e: Exception) { return false }
        val h = (u.host ?: return false).lowercase()
        if (h != "instagram.com" && !h.endsWith(".instagram.com")) return false
        // Gönderi sayfası, ana akış, reels ve keşfet: ekranda görünen gönderi indirilir.
        val path = u.path ?: "/"
        return POST.containsMatchIn(path) || path == "/" || path.isEmpty() ||
            path.startsWith("/explore") || path.startsWith("/reels")
    }

    /** Eklentiden gelen yanıttan indirme seçenekleri. */
    fun options(res: JSONObject): YtDl.Options {
        if (!res.optBoolean("ok")) throw IllegalStateException(res.optString("err").ifBlank { "Bilinmeyen hata" })
        val user = res.optString("user")
        val caption = res.optString("title").lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(70) ?: ""
        val code = res.optString("code")
        val title = when {
            caption.isNotEmpty() && user.isNotEmpty() -> "$user - $caption"
            caption.isNotEmpty() -> caption
            user.isNotEmpty() -> "$user - Instagram $code".trim()
            else -> "Instagram $code".trim()
        }
        val artist = user.ifEmpty { "Instagram" }
        val a = res.optJSONArray("items")
        val n = a?.length() ?: 0
        val vids = (0 until n).map { a!!.getJSONObject(it) }.filter { it.optBoolean("v") }
        val many = n > 1
        val jobs = mutableListOf<YtDl.Job>()
        val id0 = System.currentTimeMillis()
        for (i in 0 until n) {
            val o = a!!.getJSONObject(i)
            val url = o.optString("url")
            if (!url.startsWith("http")) continue
            val nr = if (many) "${i + 1}. " else ""
            val t = if (many) "$title (${i + 1})" else title
            val q = qual(o.optInt("w"), o.optInt("h"))
            if (o.optBoolean("v")) {
                jobs.add(YtDl.Job(id0 + i * 3, t, artist, "mp3", url, -1, null, 0, false, "${nr}MP3 ses"))
                jobs.add(YtDl.Job(id0 + i * 3 + 1, t, artist, "video", null, 0, url, -1, false, "${nr}Video$q"))
            } else {
                jobs.add(YtDl.Job(id0 + i * 3 + 2, t, artist, "photo", null, 0, url, -1, false, "${nr}Fotoğraf$q"))
            }
        }
        if (jobs.isEmpty()) throw IllegalStateException("Bu gönderide indirilecek bir şey bulunamadı")
        // Videolu gönderide önce videolar gelsin; tek video ise sıra: MP3, video.
        if (vids.isNotEmpty() && many) jobs.sortBy { if (it.kind == "photo") 1 else 0 }
        return YtDl.Options(title, artist, jobs)
    }

    private fun qual(w: Int, h: Int): String {
        if (w <= 0 || h <= 0) return ""
        return " ${minOf(w, h)}p"
    }
}
