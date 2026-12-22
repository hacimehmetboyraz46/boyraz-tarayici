package com.boyraz.tarayici

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient

/** Karşılaştırma: aynı adresler sistemin kendi motoruyla. */
class WvTest : Activity() {
    private lateinit var w: WebView
    private fun log(s: String) { Log.i("BOYRAZ", s) }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        log("onCreate webview")
        w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(v: WebView, u: String, f: Bitmap?) = log("pageStart $u")
            override fun onPageCommitVisible(v: WebView, u: String) = log("visible $u")
            override fun onPageFinished(v: WebView, u: String) = log("pageStop ok=true $u")
        }
        setContentView(w)
        go(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); go(i) }
    private fun go(i: Intent) {
        var u = i.dataString ?: return
        if (u.contains("m.youtube.com")) {
            u = "https://www.youtube.com/tv"
            w.settings.userAgentString = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 76.0.3809.146/6.0 TV Safari/537.36"
        }
        log("loadRequest $u ua=${w.settings.userAgentString}")
        w.loadUrl(u)
    }
}
