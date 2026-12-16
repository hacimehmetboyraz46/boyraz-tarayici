package com.boyraz.tarayici

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/** Başka uygulamalardaki "Paylaş" listesinde "TV'de aç": paylaşılan adresi evdeki TV'ye yollar. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = Cast.extractUrl(intent?.getStringExtra(Intent.EXTRA_TEXT))
        if (url == null) {
            toast("Paylaşılan şeyde web adresi yok")
            finish()
            return
        }
        toast("TV aranıyor…")
        Cast.findTvs(this) { list ->
            when (list.size) {
                0 -> AlertDialog.Builder(this, R.style.Dialog_Boyraz)
                    .setTitle("TV bulunamadı")
                    .setMessage("TV'de Boyraz Tarayıcı açık olmalı ve telefonla aynı Wi-Fi ağına bağlı olmalı.")
                    .setPositiveButton("Telefonda aç") { _, _ ->
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url), this, MainActivity::class.java))
                        finish()
                    }
                    .setNegativeButton("Kapat") { _, _ -> finish() }
                    .setOnCancelListener { finish() }
                    .show()
                1 -> send(list[0], url)
                else -> AlertDialog.Builder(this, R.style.Dialog_Boyraz)
                    .setTitle("Hangi TV?")
                    .setItems(list.map { it.name }.toTypedArray()) { _, i -> send(list[i], url) }
                    .setOnCancelListener { finish() }
                    .show()
            }
        }
    }

    private fun send(tv: Cast.Tv, url: String) {
        Cast.send(tv, url) { ok ->
            toast(if (ok) "TV'de açıldı" else "TV'ye gönderilemedi")
            finish()
        }
    }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()
}
