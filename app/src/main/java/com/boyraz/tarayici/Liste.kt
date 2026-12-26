package com.boyraz.tarayici

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.channels.FileChannel
import java.security.PublicKey
import java.security.cert.CertificateFactory
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * TV'nin reklam listesi. Uygulamayla gelen listenin yanında, GitHub'da her gün derlenen
 * (.github/workflows/liste.yml) güncel listeyi haftada bir sessizce indirir; hangisi yeniyse o çalışır.
 */
object Liste {
    private const val ADRES =
        "http://10.0.2.2:8000/engel-1.bin"
    private const val HAFTA = 7 * 24 * 60 * 60 * 1000L
    private const val ARA = 3 * 60 * 60 * 1000L
    private const val EN_COK = 15_000_000
    private val iniyor = AtomicBoolean(false)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("liste", Context.MODE_PRIVATE)
    private fun dosya(ctx: Context) = File(ctx.filesDir, "engel.bin")

    /** Dosya belleğe açılmaz, diskten okunduğu gibi kullanılır. */
    private fun oku(f: File) = FileInputStream(f).channel.use { Engel(it.map(FileChannel.MapMode.READ_ONLY, 0, f.length())) }

    /** Eldeki en yeni liste. İnen dosya eksik, bozuk ya da eskiyse uygulamayla gelen kullanılır. */
    @Synchronized
    fun ac(ctx: Context): Engel? {
        val ic = try {
            ctx.assets.openFd("engel/engel.bin").use { fd ->
                FileInputStream(fd.fileDescriptor).channel.use {
                    Engel(it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength))
                }
            }
        } catch (_: Exception) { null }
        val f = dosya(ctx)
        Gecko.log("LISTE ac ic=${ic?.tarih} inen=${f.exists()}")
        if (!f.exists()) return ic
        val yeni = try {
            if (f.length() == prefs(ctx).getLong("boy", -1)) oku(f) else null
        } catch (_: Exception) { null }
        if (yeni != null && yeni.tarih > (ic?.tarih ?: 0)) return yeni.also { Gecko.log("LISTE inen kullaniliyor ${it.tarih}") }
        f.delete()
        return ic
    }

    /**
     * Haftası dolduysa yeni listeyi indirir; ana iş parçacığında çağırma.
     * İnternet yoksa ya da indirilen dosya sağlam değilse eldeki listeye dokunmaz, sonra yeniden dener.
     */
    fun yenile(ctx: Context) {
        // İnerken kilit tutulmaz: o sırada açılan sayfa eldeki listeyi beklemeden kullanır.
        if (!iniyor.compareAndSet(false, true)) return
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) // açılan sayfayı yavaşlatmasın
        try { yenileSimdi(ctx) } finally { iniyor.set(false) }
    }

    private fun yenileSimdi(ctx: Context) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        // Saat ileri geri oynamış olabilir (TV açılışta saatini geç alıyor): mutlak farka bakılır.
        if (abs(now - p.getLong("son", 0)) < HAFTA || abs(now - p.getLong("deneme", 0)) < ARA) return
        val tmp = File(ctx.filesDir, "engel.yeni")
        Gecko.log("LISTE indiriliyor")
        val z = android.os.SystemClock.elapsedRealtime()
        try {
            val paket = indir()
            // Ara verme yalnızca inen paket işe yaramazsa: internet geç gelirse sonraki açılışta hemen denenir.
            p.edit().putLong("deneme", now).apply()
            val pk = paket; val an = anahtar(ctx)
            fun oz(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).take(8).joinToString("") { "%02x".format(it) }
            Gecko.log("LISTE paket=${pk.size} ozet=${oz(pk)} anahtar=${an.algorithm} ${oz(an.encoded)}")
            Paket.coz(pk, an, tmp)
            val e = oku(tmp)
            check(Paket.saglam(e)) { "liste iş görmüyor" }
            if (e.tarih > (ac(ctx)?.tarih ?: 0)) {
                synchronized(this) {
                    val boy = tmp.length()
                    check(tmp.renameTo(dosya(ctx))) { "dosya yerine konamadı" }
                    p.edit().putLong("boy", boy).commit()
                }
                WebMotor.listeDegisti(ctx)
            }
            p.edit().putLong("son", now).apply()
            Gecko.log("LISTE tamam " + (android.os.SystemClock.elapsedRealtime() - z) + " ms")
        } catch (e: Exception) {
            Gecko.log("LISTE REDDEDILDI $e")
        } finally {
            tmp.delete()
        }
    }

    private fun indir(): ByteArray {
        val c = URL(ADRES).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "BoyrazTarayici")
        try {
            check(c.responseCode == 200) { "yanıt ${c.responseCode}" }
            val out = ByteArrayOutputStream(1 shl 21)
            c.inputStream.use { i ->
                val b = ByteArray(1 shl 16)
                while (true) {
                    val r = i.read(b)
                    if (r < 0) break
                    out.write(b, 0, r)
                    check(out.size() <= EN_COK) { "paket çok büyük" }
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    /** Uygulamanın kendi imza anahtarı: liste de aynı anahtarla imzalanır. */
    @Suppress("DEPRECATION")
    private fun anahtar(ctx: Context): PublicKey {
        val pm = ctx.packageManager
        val s = if (Build.VERSION.SDK_INT >= 28)
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0]
        else pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures!![0]
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(s.toByteArray())).publicKey
    }
}
