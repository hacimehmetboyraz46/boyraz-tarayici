package com.boyraz.tarayici

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

/** "Bağlantı testi": TV/telefonun saati, DNS ve internet hızı. Arayüz iş parçacığında çağırma. */
object NetTest {
    fun run(): String {
        val out = StringBuilder()
        // 1) DNS
        for (h in listOf("www.google.com", "www.youtube.com")) {
            val t0 = System.nanoTime()
            val r = try {
                val a = InetAddress.getAllByName(h)
                val v6 = a.any { it.address.size == 16 }
                "${ms(t0)} ms" + if (v6) " (IPv6 var)" else ""
            } catch (e: Exception) { "ÇÖZÜLEMEDİ (${e.javaClass.simpleName})" }
            out.append("DNS $h: $r\n")
        }
        // 2) Bağlantı ve saat
        var skew: Long? = null
        for (u in listOf("https://www.google.com/generate_204", "https://www.youtube.com/", "http://connectivitycheck.gstatic.com/generate_204")) {
            val t0 = System.nanoTime()
            val r = try {
                val c = URL(u).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000
                c.readTimeout = 15_000
                c.instanceFollowRedirects = false
                val code = c.responseCode
                val n = try { c.inputStream.use { it.readBytes().size } } catch (_: Exception) { 0 }
                if (skew == null && c.date > 0) skew = (System.currentTimeMillis() - c.date) / 1000
                c.disconnect()
                "$code, ${ms(t0)} ms" + if (n > 0) ", ${n / 1024} KB" else ""
            } catch (e: Exception) {
                "HATA: ${e.javaClass.simpleName} ${e.message?.take(60) ?: ""} (${ms(t0)} ms)"
            }
            out.append("${URL(u).host}: $r\n")
        }
        // 3) Saat
        val now = SimpleDateFormat("d MMMM yyyy HH:mm", Locale("tr")).format(System.currentTimeMillis())
        out.append("\nCihaz saati: $now\n")
        val s = skew
        out.append(
            when {
                s == null -> "Saat kontrol edilemedi (sunucuya ulaşılamadı)"
                abs(s) > 300 -> "⚠ CİHAZ SAATİ YANLIŞ: ${abs(s) / 60} dakika " + (if (s > 0) "ileride" else "geride") +
                    ". Güvenli siteler bu yüzden açılmaz. Ayarlar → Sistem → Tarih ve saat → Otomatik"
                else -> "Saat doğru ✓"
            }
        )
        return out.toString()
    }

    private fun ms(t0: Long) = (System.nanoTime() - t0) / 1_000_000
}
