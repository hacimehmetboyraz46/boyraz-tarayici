package com.boyraz.tarayici

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.PublicKey
import java.security.Signature
import java.util.zip.GZIPInputStream

/**
 * İnternetten gelen reklam listesi paketi (araclar/paketle.sh üretir):
 * [imza boyu: 4 bayt][imza][gzip ile sıkıştırılmış engel.bin]
 * Liste sayfalara betik de eklediği için yalnızca uygulamanın kendi anahtarıyla imzalanmışsa açılır.
 */
object Paket {
    private const val BICIM = "boyraz-engel-1\n"
    private const val EN_COK = 40_000_000L

    /** İmzayı doğrular, listeyi hedefe açıp diske kesin yazar. Sorun varsa hata fırlatır. */
    fun coz(p: ByteArray, key: PublicKey, hedef: File) {
        val n = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
        require(n in 1..4096 && p.size > 4 + n) { "paket bozuk" }
        val s = Signature.getInstance(if (key.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA")
        s.initVerify(key)
        s.update(BICIM.toByteArray())
        s.update(p, 4 + n, p.size - 4 - n)
        check(s.verify(p, 4, n)) { "imza tutmuyor" }
        GZIPInputStream(ByteArrayInputStream(p, 4 + n, p.size - 4 - n)).use { g ->
            FileOutputStream(hedef).use { o ->
                val b = ByteArray(1 shl 16)
                var top = 0L
                while (true) {
                    val r = g.read(b)
                    if (r < 0) break
                    top += r
                    check(top <= EN_COK) { "liste çok büyük" }
                    o.write(b, 0, r)
                }
                o.fd.sync() // TV'nin fişi çekilse de yarım dosya kalmasın
            }
        }
    }

    /** Liste gerçekten iş görüyor mu: reklamı kesiyor, siteleri ve videoyu bırakıyor mu? */
    fun saglam(e: Engel): Boolean {
        val yt = listOf("www.youtube.com")
        return e.check("https://securepubads.g.doubleclick.net/tag/js/gpt.js", Engel.SCRIPT, listOf("www.hurriyet.com.tr")) != Engel.ALLOW &&
            e.check("https://www.google.com/", Engel.MAIN, emptyList()) == Engel.ALLOW &&
            e.check("https://www.youtube.com/s/player/0/player_ias.vflset/tr_TR/base.js", Engel.SCRIPT, yt) == Engel.ALLOW &&
            e.check("https://rr1---sn-u0g3uxax3-xncz.googlevideo.com/videoplayback?expire=1", Engel.XHR, yt) == Engel.ALLOW &&
            e.script("www.youtube.com", "/").length > 1000 &&
            e.css("www.hurriyet.com.tr").isNotEmpty()
    }
}
