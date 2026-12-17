package com.boyraz.tarayici

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * İsimsiz kullanım sayacı.
 *
 * Gizlilik sözü: Burada KİŞİSEL hiçbir şey toplanmaz. Ne arandığı, hangi
 * siteye girildiği, hangi cihaz olduğu ASLA gönderilmez. Sadece ilk açılışta
 * üretilen rastgele bir numara, son açılış tarihi, uygulama sürümü ve
 * "TV mi telefon mu" bilgisi yazılır. Amaç yalnızca "kaç cihazda aktif"
 * sorusunu cevaplamaktır. Günde en fazla bir kez, tamamen sessiz çalışır.
 */
object Sayac {

    // Firebase projesi (cuzdanim-12c1e). Bu anahtar gizli değildir; istemci
    // uygulamalarında açıkça bulunur. Yazma izni Firestore kuralıyla sınırlıdır.
    private const val PROJE = "cuzdanim-12c1e"
    private const val ANAHTAR = "AIzaSyDC-4NoJrwS4Au9L8-XjhT8y3cPCr-Et8E"
    private const val KOLEKSIYON = "tarayici"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sayac", Context.MODE_PRIVATE)

    private fun cihazId(ctx: Context): String {
        val p = prefs(ctx)
        var id = p.getString("id", null)
        if (id == null) {
            id = UUID.randomUUID().toString()
            p.edit().putString("id", id).apply()
        }
        return id
    }

    /** Açılışta çağrılır. Günde bir kez, arka planda, sessizce ping atar. */
    fun ping(ctx: Context, isTv: Boolean) {
        val p = prefs(ctx)
        val bugun = System.currentTimeMillis() / 86_400_000L
        if (p.getLong("sonGun", -1L) == bugun) return  // bugün zaten yazdık

        val app = ctx.applicationContext
        Thread {
            try {
                val id = cihazId(app)
                val ilkDaha = !p.getBoolean("ilkYazildi", false)
                val now = System.currentTimeMillis()
                val surum = try { Updater.currentCode(app) } catch (_: Throwable) { 0L }
                val tip = if (isTv) "tv" else "tel"

                // Her zaman son/surum/tip güncellenir; "ilk" yalnızca ilk sefer.
                val maske = StringBuilder("updateMask.fieldPaths=son" +
                    "&updateMask.fieldPaths=surum&updateMask.fieldPaths=tip")
                if (ilkDaha) maske.append("&updateMask.fieldPaths=ilk")

                val url = URL(
                    "https://firestore.googleapis.com/v1/projects/$PROJE/databases/(default)" +
                    "/documents/$KOLEKSIYON/$id?$maske&key=$ANAHTAR"
                )

                val govde = buildString {
                    append("{\"fields\":{")
                    append("\"son\":{\"integerValue\":\"$now\"},")
                    append("\"surum\":{\"integerValue\":\"$surum\"},")
                    append("\"tip\":{\"stringValue\":\"$tip\"}")
                    if (ilkDaha) append(",\"ilk\":{\"integerValue\":\"$now\"}")
                    append("}}")
                }

                val c = url.openConnection() as HttpURLConnection
                c.requestMethod = "PATCH"
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(govde.toByteArray()) }
                val kod = c.responseCode
                c.disconnect()

                if (kod in 200..299) {
                    p.edit().putLong("sonGun", bugun).putBoolean("ilkYazildi", true).apply()
                }
            } catch (_: Throwable) {
                // Sessiz: sayaç hiçbir zaman uygulamayı etkilemez.
            }
        }.apply { isDaemon = true }.start()
    }
}
