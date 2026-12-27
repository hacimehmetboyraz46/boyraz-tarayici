package com.boyraz.tarayici

import java.util.Locale

data class Fav(val title: String, val url: String)

/** Ana ekrandaki kutular. */
object Favorites {
    private val tr = Locale("tr", "TR")
    val home = listOf(
        Fav("YouTube", "https://m.youtube.com"),
        Fav("YouTube Music", "https://music.youtube.com"),
        Fav("Instagram", "https://www.instagram.com"),
        Fav("Google", "https://www.google.com"),
    )

    /** Sesli komutta söylenen ad bir kutuyla eşleşiyorsa onu bulur ("youtube aç" gibi). */
    fun match(spoken: String): Fav? {
        val s = spoken.lowercase(tr).replace(" aç", "").replace("'i", "").replace("'yi", "").trim()
        if (Regex("(youtube|yt) (müzik|müziği|music)").matches(s)) return home.first { it.title == "YouTube Music" }
        return home.firstOrNull { it.title.lowercase(tr) == s }
    }
}
