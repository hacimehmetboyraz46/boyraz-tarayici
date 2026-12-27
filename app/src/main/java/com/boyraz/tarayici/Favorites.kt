package com.boyraz.tarayici

import java.util.Locale

data class Fav(val title: String, val url: String)

/** Ana ekrandaki kutular. */
object Favorites {
    private val tr = Locale("tr", "TR")
    /** YouTube Music. */
    val muzik = Fav("Müzik", "https://music.youtube.com")
    private val muzikAdlari = setOf("müzik", "youtube müzik", "youtube music", "yt müzik", "yt music")

    val home = listOf(
        Fav("YouTube", "https://m.youtube.com"),
        muzik,
        Fav("Instagram", "https://www.instagram.com"),
        Fav("Google", "https://www.google.com"),
    )

    /** Sesli komutta söylenen ad bir kutuyla eşleşiyorsa onu bulur ("youtube aç" gibi). */
    fun match(spoken: String): Fav? {
        val s = spoken.lowercase(tr).replace(" aç", "").replace("'i", "").replace("'yi", "").trim()
        if (s in muzikAdlari) return muzik
        return home.firstOrNull { it.title.lowercase(tr) == s }
    }
}
