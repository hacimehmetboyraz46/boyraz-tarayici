package com.boyraz.tarayici

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.Message
import android.util.Base64
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** TV'nin sayfa motoru: cihazın kendi motoru (WebView) + içe gömülü reklam engeli (Engel). */
class WebMotor(private val act: Activity, private val priv: Boolean, private val ev: Olay) : Motor {

    /** Sayfadan uygulamaya haberler; sor() dışında hepsi ana iş parçacığında gelir. */
    interface Olay {
        /** Adrese gidilmeden önce: true dönerse uygulama kendisi halletti, motor açmasın. */
        fun gidiyor(m: WebMotor, url: String, yonlendirme: Boolean): Boolean
        fun engelKapali(url: String): Boolean
        /** Bu adrese kendimizi hangi cihaz olarak tanıtacağız (YouTube TV); normalde null. */
        fun kimlik(url: String): String?
        fun adres(m: WebMotor, url: String, dokunma: Boolean)
        fun basladi(m: WebMotor, url: String)
        fun ilerledi(m: WebMotor, yuzde: Int)
        fun bitti(m: WebMotor)
        fun baslik(m: WebMotor, ad: String?)
        fun geri(m: WebMotor, var_: Boolean)
        fun tamEkran(m: WebMotor, acik: Boolean)
        fun kaydi(m: WebMotor, y: Int)
        fun engellendi(m: WebMotor)
        fun coktu(m: WebMotor)
        fun dosya(url: String)
        fun kapat(m: WebMotor)
        fun mesaj(m: WebMotor, o: JSONObject)
        /** Hemen yanıt isteyen soru; sayfanın iş parçacığında çalışır. */
        fun sor(m: WebMotor, o: JSONObject): Any?
    }

    companion object {
        private const val KOPRU = "boyrazTV"
        private const val W1 = "W1:"
        private const val DURUM = "WEBVIEW_CHROMIUM_STATE"
        val T0 = 0
        private val main = Handler(Looper.getMainLooper())

        @Volatile private var engel: Engel? = null

        private fun engel(ctx: Context): Engel? {
            engel?.let { return it }
            synchronized(this) {
                engel?.let { return it }
                return Liste.ac(ctx)?.also { engel = it }
            }
        }

        /** Arka planda yeni reklam listesi indi: açılacak sayfalar artık onu kullanır. */
        fun listeDegisti(ctx: Context) {
            val e = Liste.ac(ctx) ?: return
            engel = e
            cssOf.clear()
            scriptOf.clear()
        }

        /** Kullanılan reklam listesinin tarihi ("26 Aralık 2026"); henüz yüklenmediyse boş. */
        fun listeTarihi(): String = engel?.let {
            SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("tr")).format(Date(it.tarih * 60_000L))
        } ?: ""

        private val cssOf = ConcurrentHashMap<String, String>()
        private val scriptOf = ConcurrentHashMap<String, String>()

        private fun <V : Any> ConcurrentHashMap<String, V>.memo(k: String, f: () -> V): V {
            get(k)?.let { return it }
            if (size > 60) clear()
            return f().also { put(k, it) }
        }

        private var worker = false

        @Volatile private var yardimci: String? = null

        private fun asset(ctx: Context, p: String) = ctx.assets.open(p).bufferedReader().use { it.readText() }

        /** Her sayfaya giren yardımcı: TV kumandası, kaldığı yerden devam, reklam gizleme. */
        private fun helper(ctx: Context): String = yardimci ?: asset(ctx, "engel/sayfa.js")
            .replace("/*BG*/", asset(ctx, "bgplay/bg.js"))
            .replace("/*TV*/", asset(ctx, "bgplay/tv.js"))
            .also { yardimci = it }

        /** Kuralları ve yardımcıyı arka planda hazırlar; ilk sayfa beklemesin. */
        fun warmUp(ctx: Context) {
            val c = ctx.applicationContext
            Thread {
                val z = android.os.SystemClock.elapsedRealtime()
                helper(c)
                engel(c)?.let { e ->
                    for (h in listOf("www.google.com", "www.youtube.com", "www.instagram.com")) {
                        cssOf.memo(h) { e.css(h) }
                        scriptOf.memo(h) { e.script(h, "/") }
                    }
                } ?: Gecko.log("KURAL DOSYASI YOK")
                Gecko.log("hazırlık " + (android.os.SystemClock.elapsedRealtime() - z) + " ms")
            }.start()
        }

        /** Siteler, TV'nin menü dili ne olursa olsun Türkçe açılır; motor dili buradan okur. */
        fun turkce() = LocaleList.setDefault(LocaleList.forLanguageTags("tr-TR,en-US"))

        val gizliDestek: Boolean
            get() = try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (_: Throwable) { false }

        private fun feature(f: String) = try { WebViewFeature.isFeatureSupported(f) } catch (_: Throwable) { false }
    }

    /** WebView ancak ilk sayfa açılırken kurulur; o zamana kadar yerinde boş kutu durur. */
    private var w: WebView? = null
    private val empty by lazy { View(act).apply { isFocusable = true; isFocusableInTouchMode = true } }
    private var box: ViewGroup? = null
    private var full: View? = null
    private var fullCb: WebChromeClient.CustomViewCallback? = null
    private var uaPlain = ""
    private var early = false
    private var helperOn = false
    private var active = true
    @Volatile private var top = ""
    @Volatile private var off = false
    private val hostScripts = LinkedHashMap<String, ScriptHandler?>()

    override val view: View get() = full ?: w ?: empty
    override var isOpen = false
        private set

    override var ua: String? = null
        set(v) {
            if (field == v) return
            field = v
            w?.settings?.userAgentString = v ?: uaPlain
        }

    override fun open() { isOpen = true }

    override fun close() {
        isOpen = false
        full?.let { (it.parent as? ViewGroup)?.removeView(it) }
        full = null
        val v = w ?: return
        w = null
        (v.parent as? ViewGroup)?.removeView(v)
        v.stopLoading()
        v.destroy()
        if (priv) clearPrivate()
    }

    private fun clearPrivate() {
        if (!gizliDestek) return
        try {
            val p = ProfileStore.getInstance().getProfile("gizli") ?: return
            p.cookieManager.removeAllCookies(null)
            p.webStorage.deleteAllData()
        } catch (_: Throwable) {}
    }

    override fun show(box: ViewGroup) {
        this.box = box
        val v = w ?: empty
        if (v.parent === box) return
        (v.parent as? ViewGroup)?.removeView(v)
        box.addView(v, 0, ViewGroup.LayoutParams(-1, -1))
    }

    override fun hide(box: ViewGroup) {
        if (full != null) exitFullScreen()
        box.removeView(w ?: empty)
        this.box = null
    }

    // ------------------------------------------------ kurulum

    @SuppressLint("SetJavaScriptEnabled")
    private fun web(): WebView {
        w?.let { return it }
        turkce()
        val v = WebView(act)
        w = v
        if (priv && gizliDestek) try {
            ProfileStore.getInstance().getOrCreateProfile("gizli")
            WebViewCompat.setProfile(v, "gizli")
        } catch (_: Throwable) {}
        uaPlain = v.settings.userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
        v.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Her adresi Google'a soran denetim kapalı (zararlı siteleri kural listesi engelliyor).
            safeBrowsingEnabled = false
            textZoom = (Gecko.fontFactor(act) * 100).toInt()
            userAgentString = ua ?: uaPlain
        }
        v.isFocusable = true
        v.isFocusableInTouchMode = true
        v.webViewClient = client
        v.webChromeClient = chrome
        v.setOnScrollChangeListener { _, _, y, _, _ -> ev.kaydi(this, y) }
        v.setDownloadListener { url, _, _, _, _ -> ev.dosya(url) }
        v.addJavascriptInterface(Bridge(), KOPRU)
        early = feature(WebViewFeature.DOCUMENT_START_SCRIPT)
        WebView.setWebContentsDebuggingEnabled(true)
        Gecko.log("webview kuruldu early=$early profil=$gizliDestek " + WebView.getCurrentWebViewPackage()?.versionName)
        // Sitelere uygulamanın adını bildiren başlık gönderilmesin.
        if (feature(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) try {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(v.settings, emptySet())
        } catch (_: Throwable) {}
        serviceWorkers()
        box?.let { b ->
            val focus = empty.hasFocus()
            b.removeView(empty)
            b.addView(v, 0, ViewGroup.LayoutParams(-1, -1))
            if (focus) v.requestFocus()
        }
        if (!active) v.onPause()
        return v
    }

    /** Ana ekran dururken motoru hazırlar; ilk site motorun kurulmasını beklemesin. */
    fun hazirla() { try { web() } catch (_: Exception) {} }

    /** Sitelerin arka plan işçilerinden (service worker) çıkan istekler de süzülür. */
    private fun serviceWorkers() {
        if (worker) return
        worker = true
        try {
            ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(r: WebResourceRequest): WebResourceResponse? {
                    val site = r.requestHeaders["Referer"] ?: r.requestHeaders["Origin"] ?: return null
                    return filter(r, Engel.hostOf(site), ev.engelKapali(site))
                }
            })
        } catch (_: Throwable) {}
    }

    /** İstek reklam/takipse yerine geçecek yanıt; değilse null. */
    private fun filter(r: WebResourceRequest, page: String, open: Boolean): WebResourceResponse? {
        val u = r.url.toString()
        if (open || !u.startsWith("http") || u.contains(".googlevideo.com/videoplayback")) return null
        val e = engel(act) ?: return null
        val h = r.requestHeaders
        val types = typeOf(r)
        val from = Engel.hostOf(h["Referer"] ?: h["Origin"] ?: "")
        val n = try { e.check(u, types, listOf(from, page), r.method) } catch (_: Exception) { Engel.ALLOW }
        if (n == Engel.ALLOW) return null
        val cors = mapOf("Access-Control-Allow-Origin" to (h["Origin"] ?: "*"), "Access-Control-Allow-Credentials" to "true")
        if (n == Engel.BLOCK) return WebResourceResponse(
            "text/plain", "utf-8", 403, "Engellendi", cors, ByteArrayInputStream(ByteArray(0))
        )
        val (mime, body) = e.substitute(n)
        return WebResourceResponse(mime, "utf-8", 200, "OK", cors, ByteArrayInputStream(body))
    }

    fun fontChanged() { w?.settings?.textZoom = (Gecko.fontFactor(act) * 100).toInt() }

    /** Sayfa açılmadan önce o siteye ait engel ayarını ve betikleri yerine koyar. */
    private fun prepare(url: String) {
        val h = Engel.hostOf(url)
        if (h.isEmpty()) return
        top = h
        off = ev.engelKapali(url)
        if (!early) return
        val v = w ?: return
        if (!helperOn) {
            helperOn = true
            try { WebViewCompat.addDocumentStartJavaScript(v, helper(act), setOf("*")) } catch (_: Throwable) { early = false }
        }
        if (off) {
            hostScripts.values.forEach { it?.remove() }
            hostScripts.clear()
        } else siteScript(h)
    }

    private fun siteScript(h: String) {
        val v = w ?: return
        if (!early || h in hostScripts) return
        val s = scriptOf.memo(h) { engel(act)?.script(h, "/") ?: "" }
        val on = if (s.isEmpty()) null else try {
            WebViewCompat.addDocumentStartJavaScript(v, guarded(h, s), setOf("*"))
        } catch (_: Throwable) { null }
        hostScripts[h] = on
        if (hostScripts.size > 10) {
            val old = hostScripts.keys.first()
            hostScripts.remove(old)?.remove()
        }
    }

    private fun guarded(h: String, s: String) = "if(location.hostname===" + JSONObject.quote(h) +
        // YouTube'un TV arayüzünün reklamını yardımcı betik kesiyor; ağır betikler orada gereksiz.
        (if (h.endsWith("youtube.com")) "&&!location.pathname.startsWith('/tv')" else "") + "){" + s + "}"

    // ------------------------------------------------ gezinme

    override fun loadUri(u: String) {
        if (ev.gidiyor(this, u, false)) return
        val v = web()
        ua = ev.kimlik(u)
        prepare(u)
        v.loadUrl(u)
    }

    override fun reload() {
        val v = w ?: return
        prepare(v.url ?: return)
        v.reload()
    }

    override fun goBack() {
        val v = w ?: return
        val l = v.copyBackForwardList()
        l.getItemAtIndex(l.currentIndex - 1)?.url?.let { step(it) }
        v.goBack()
    }

    override fun goForward() {
        val v = w ?: return
        val l = v.copyBackForwardList()
        l.getItemAtIndex(l.currentIndex + 1)?.url?.let { step(it) }
        v.goForward()
    }

    /** Geri/ileri giderken de siteye uygun kimlik ve betikler hazır olsun. */
    private fun step(u: String) {
        ua = ev.kimlik(u)
        prepare(u)
    }

    override fun state(): String? {
        val v = w ?: return null
        val b = Bundle()
        if (v.saveState(b) == null) return null
        // Çok büyüyen geçmiş kaydı tutulmaz; o zaman sayfanın adresi yeter.
        return b.getByteArray(DURUM)?.takeIf { it.size < 400_000 }?.let { W1 + Base64.encodeToString(it, Base64.NO_WRAP) }
    }

    override fun restore(state: String, url: String): Boolean {
        if (!state.startsWith(W1)) return false
        return try {
            val v = web()
            prepare(url)
            val b = Bundle().apply { putByteArray(DURUM, Base64.decode(state.substring(3), Base64.NO_WRAP)) }
            v.restoreState(b)?.currentItem != null
        } catch (_: Exception) { false }
    }

    override fun setActive(on: Boolean) {
        if (active == on) return
        active = on
        val v = w ?: return
        if (on) {
            v.onResume()
            v.resumeTimers()
            post(JSONObject().put("t", "uyan"))
        } else {
            post(JSONObject().put("t", "uyu"))
            v.onPause()
            CookieManager.getInstance().flush()
        }
    }

    // ------------------------------------------------ dokunma, kaydırma, komut

    override fun scrollBy(dx: Float, dy: Float) {
        val d = act.resources.displayMetrics.density
        w?.evaluateJavascript("window.scrollBy(${(dx / d).toInt()},${(dy / d).toInt()})", null)
    }

    /** Kumandanın OK tuşu parmakla dokunuş gibi gider. */
    override fun touch(ev: MotionEvent) {
        val e = MotionEvent.obtain(ev.downTime, ev.eventTime, ev.action, ev.x, ev.y, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        view.dispatchTouchEvent(e)
        e.recycle()
    }
    override fun hover(ev: MotionEvent) { view.dispatchGenericMotionEvent(ev) }

    override fun post(o: JSONObject): Boolean {
        val v = w ?: return false
        v.evaluateJavascript("document.dispatchEvent(new CustomEvent('boyraz-komut',{detail:$o}))", null)
        return true
    }

    override fun exitFullScreen() {
        val cb = fullCb
        fullCb = null
        cb?.onCustomViewHidden()
        leaveFull()
    }

    private fun leaveFull() {
        val f = full ?: return
        full = null
        fullCb = null
        (f.parent as? ViewGroup)?.removeView(f)
        w?.visibility = View.VISIBLE
        w?.requestFocus()
        ev.tamEkran(this, false)
    }

    /** Sayfadaki yardımcının uygulamayla konuştuğu kapı (yardımcı onu aldıktan sonra sayfadan siler). */
    private inner class Bridge {
        @JavascriptInterface
        fun mesaj(s: String) {
            val o = try { JSONObject(s) } catch (_: Exception) { return }
            main.post { if (w != null) ev.mesaj(this@WebMotor, o) }
        }

        @JavascriptInterface
        fun sor(s: String): String = try {
            (ev.sor(this@WebMotor, JSONObject(s)) ?: JSONObject.NULL).toString()
        } catch (_: Exception) { "null" }

        @JavascriptInterface
        fun stil(host: String): String {
            if (off) return ""
            val e = engel(act) ?: return ""
            return cssOf.memo(host) { e.css(host) }
        }

        @JavascriptInterface
        fun genel(host: String, ozetler: String): String {
            if (off) return ""
            val e = engel(act) ?: return ""
            return try {
                val a = JSONArray(ozetler)
                e.generic(host, IntArray(a.length()) { a.getInt(it) })
            } catch (_: Exception) { "" }
        }

        @JavascriptInterface
        fun kapali(): Boolean = off
    }

    // ------------------------------------------------ motorun haberleri

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val u = r.url.toString()
            if (!r.isForMainFrame) return !u.startsWith("http") && !u.startsWith("about:")
            if (ev.gidiyor(this@WebMotor, u, r.isRedirect)) return true
            if (!r.isRedirect && u.startsWith("http") && ev.kimlik(u) != ua) {
                loadUri(u)
                return true
            }
            prepare(u)
            return false
        }

        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            val u = r.url.toString()
            if (!u.startsWith("http")) return null
            if (r.isForMainFrame) {
                top = Engel.hostOf(u)
                return null
            }
            val hit = filter(r, top, off)
            if (hit == null) {
                if (!off && typeOf(r) == Engel.FRAME) frameScript(Engel.hostOf(u))
                return null
            }
            main.post { ev.engellendi(this@WebMotor) }
            Gecko.log("ENGEL " + u.take(110))
            return hit
        }

        override fun onPageStarted(v: WebView, u: String, f: Bitmap?) {
            // Eski motorda "sayfadan önce çalış" özelliği yok: yardımcı en erken burada girer.
            if (!early) {
                prepare(u)
                val h = Engel.hostOf(u)
                if (h.isNotEmpty()) {
                    if (!off) scriptOf.memo(h) { engel(act)?.script(h, "/") ?: "" }.let {
                        if (it.isNotEmpty()) v.evaluateJavascript(guarded(h, it), null)
                    }
                    v.evaluateJavascript(helper(act), null)
                }
            }
            ev.basladi(this@WebMotor, u)
        }

        override fun doUpdateVisitedHistory(v: WebView, u: String, tekrar: Boolean) {
            ev.adres(this@WebMotor, u, false)
            ev.geri(this@WebMotor, v.canGoBack())
        }

        override fun onPageFinished(v: WebView, u: String) {
            ev.geri(this@WebMotor, v.canGoBack())
            ev.bitti(this@WebMotor)
        }

        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            ev.coktu(this@WebMotor)
            return true
        }
    }

    /** Çerçevenin betikleri, sayfası gelmeden yerine konur (gömülü video oynatıcılar için). */
    private fun frameScript(h: String) {
        if (!early || h.isEmpty() || h == top) return
        val s = scriptOf.memo(h) { engel(act)?.script(h, "/") ?: "" }
        if (s.isEmpty()) return
        val l = CountDownLatch(1)
        main.post { siteScript(h); l.countDown() }
        try { l.await(150, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
    }

    private fun typeOf(r: WebResourceRequest): Int {
        val h = r.requestHeaders
        when (h["Sec-Fetch-Dest"]) {
            "iframe", "frame" -> return Engel.FRAME
            "script", "worker" -> return Engel.SCRIPT
            "image" -> return Engel.IMAGE
            "style" -> return Engel.CSS
            "font" -> return Engel.FONT
            "video", "audio", "track" -> return Engel.MEDIA
            "empty" -> return Engel.XHR
        }
        val a = h["Accept"] ?: ""
        if (a.startsWith("text/html")) return Engel.FRAME
        if (a.startsWith("text/css")) return Engel.CSS
        if (a.startsWith("image/")) return Engel.IMAGE
        val p = (r.url.path ?: "").lowercase()
        return when (p.substringAfterLast('/').substringAfterLast('.', "")) {
            "js", "mjs" -> Engel.SCRIPT
            "css" -> Engel.CSS
            "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif" -> Engel.IMAGE
            "woff", "woff2", "ttf", "otf" -> Engel.FONT
            "mp4", "webm", "mp3", "m4a", "ogg" -> Engel.MEDIA
            "m3u8", "mpd", "json", "ts", "m4s" -> Engel.XHR
            else -> if (r.method == "POST" || h.containsKey("Origin") && a == "*/*" || a.startsWith("application/json")) Engel.XHR
            else Engel.SCRIPT or Engel.XHR or Engel.OTHER
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onProgressChanged(v: WebView, p: Int) = ev.ilerledi(this@WebMotor, p)
        override fun onReceivedTitle(v: WebView, t: String?) = ev.baslik(this@WebMotor, t)
        override fun onCloseWindow(v: WebView) = ev.kapat(this@WebMotor)
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        override fun onPermissionRequest(r: PermissionRequest) {
            val ok = r.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
            if (ok.isEmpty()) r.deny() else r.grant(ok.toTypedArray())
        }

        override fun onShowCustomView(v: View, cb: CustomViewCallback) {
            val b = box
            if (b == null || full != null) { cb.onCustomViewHidden(); return }
            full = v
            fullCb = cb
            v.setBackgroundColor(0xFF000000.toInt())
            b.addView(v, ViewGroup.LayoutParams(-1, -1))
            w?.visibility = View.INVISIBLE
            // Odak dış kutuya değil içindeki oynatıcıya: kumandanın sarma ve durdurma tuşları oraya gider.
            v.requestFocus()
            ev.tamEkran(this@WebMotor, true)
        }

        override fun onHideCustomView() = leaveFull()

        /** Yeni pencere açılmaz: gerçek bağlantı aynı sekmede açılır, reklam penceresi yok sayılır. */
        override fun onCreateWindow(v: WebView, dialog: Boolean, dokunma: Boolean, msg: Message): Boolean {
            if (!dokunma) return false
            val tmp = WebView(act)
            var done = false
            fun go(u: String) {
                if (done || !u.startsWith("http")) return
                done = true
                main.post { tmp.destroy() }
                val ad = !off && (engel(act)?.check(u, Engel.FRAME or Engel.OTHER, listOf(top)) ?: Engel.ALLOW) != Engel.ALLOW
                if (ad) ev.engellendi(this@WebMotor) else loadUri(u)
            }
            tmp.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(x: WebView, r: WebResourceRequest): Boolean {
                    go(r.url.toString())
                    return true
                }
                override fun onPageStarted(x: WebView, u: String, f: Bitmap?) {
                    if (!u.startsWith("http")) return
                    x.stopLoading()
                    go(u)
                }
            }
            (msg.obj as WebView.WebViewTransport).webView = tmp
            msg.sendToTarget()
            main.postDelayed({ if (!done) { done = true; tmp.destroy() } }, 15_000)
            return true
        }
    }
}
