package com.boyraz.tarayici

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** TV'de YouTube videolarındaki sponsor kısımları (SponsorBlock topluluk verisi). */
object Sponsor {
    /**
     * Videonun atlanacak aralıkları; yoksa null. Ağdan okur, ana iş parçacığında çağırma.
     * Sunucuya videonun kendisi değil, özetinin ilk 4 harfi gider.
     */
    fun of(video: String): JSONArray? {
        return try {
            val sha = MessageDigest.getInstance("SHA-256").digest(video.toByteArray())
                .joinToString("") { "%02x".format(it) }
            val c = URL("https://sponsor.ajay.app/api/skipSegments/${sha.take(4)}?category=sponsor&actionType=skip")
                .openConnection() as HttpURLConnection
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            if (c.responseCode != 200) return null
            val all = JSONArray(c.inputStream.bufferedReader().use { it.readText() })
            val out = JSONArray()
            for (i in 0 until all.length()) {
                val o = all.getJSONObject(i)
                if (o.optString("videoID") != video) continue
                val l = o.getJSONArray("segments")
                for (k in 0 until l.length()) {
                    val s = l.getJSONObject(k)
                    val t = s.getJSONArray("segment")
                    out.put(
                        JSONObject().put("a", t.getDouble(0)).put("b", t.getDouble(1))
                            .put("d", s.optDouble("videoDuration", 0.0))
                    )
                }
            }
            if (out.length() == 0) null else out
        } catch (_: Exception) { null }
    }
}
