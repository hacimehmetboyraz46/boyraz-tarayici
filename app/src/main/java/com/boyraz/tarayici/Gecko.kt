package com.boyraz.tarayici

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** Tek Firefox (Gecko) motoru ve içine gömülü uBlock Origin. */
object Gecko {
    const val UBO_ID = "uBlock0@raymondhill.net"
    private const val UBO_XPI =
        "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"

    private var runtime: GeckoRuntime? = null
    var ublock: WebExtension? = null
        private set
    private val waiting = mutableListOf<(WebExtension) -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var installing = false

    var testExt = "all"
    var testEski = false
    fun log(s: String) = android.util.Log.i("BOYRAZ", s)

    fun runtime(ctx: Context): GeckoRuntime {
        runtime?.let { return it }
        log("runtime create ext=$testExt")
        val cb = ContentBlocking.Settings.Builder()
            // Reklam/izleyici engelini uBlock yapıyor. Firefox'un kendi katmanlarını hafif tutuyoruz:
            // böylece her sayfada fazladan iş ve arka planda liste indirmesi olmuyor (daha hızlı açılış).
            .antiTracking(ContentBlocking.AntiTracking.DEFAULT)
            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
            // Google'ın "Güvenli Tarama" denetimi her adreste ağ isteği yapıyordu; kapalı (uBlock zaten koruyor).
            .safeBrowsing(ContentBlocking.SafeBrowsing.NONE)
            .build()
        val settings = GeckoRuntimeSettings.Builder()
            .contentBlocking(cb)
            .locales(arrayOf("tr-TR", "tr", "en-US"))
            .consoleOutput(true)
            .fontSizeFactor(fontFactor(ctx))
            .build()
        appCtx = ctx.applicationContext
        applyDns(settings, dnsChoice(ctx))
        val rt = GeckoRuntime.create(ctx.applicationContext, settings)
        runtime = rt
        if (testExt != "none" && testExt != "bg") setupUblock(rt)
        if (testExt != "none") rt.webExtensionController
            .ensureBuiltIn("resource://android/assets/bgplay/", "bgplay@boyraz.tarayici")
            .accept({ e -> if (e != null) bgReady(e) }, { })
        return rt
    }

    /** Arka planda oynatma yardımcısı (içe gömülü küçük eklenti). */
    var bgplay: WebExtension? = null
        private set
    private val bgWaiting = mutableListOf<(WebExtension) -> Unit>()

    fun whenBgplayReady(cb: (WebExtension) -> Unit) {
        val e = bgplay
        if (e != null) cb(e) else bgWaiting.add(cb)
    }

    /** Eklentiler gizli sekmelerde de çalışsın (reklam engeli gizlide de açık). */
    private fun allowPrivate(e: WebExtension, done: (WebExtension) -> Unit) {
        val c = runtime?.webExtensionController
        if (c == null || e.metaData.allowedInPrivateBrowsing) { done(e); return }
        c.setAllowedInPrivateBrowsing(e, true).accept({ up -> done(up ?: e) }, { done(e) })
    }

    private fun bgReady(e0: WebExtension) = allowPrivate(e0) { e ->
        log("bgplay ready")
        bgplay = e
        val l = bgWaiting.toList()
        bgWaiting.clear()
        l.forEach { it(e) }
    }

    /** uBlock hazır olunca (hemen ya da kurulumdan sonra) çağrılır. */
    fun whenUblockReady(cb: (WebExtension) -> Unit) {
        val e = ublock
        if (e != null) cb(e) else waiting.add(cb)
    }

    /** uBlock kurallarını yükleyip süzmeye başladı mı? Kurulu olması yetmez, açılışta birkaç saniye sürer. */
    private var suzuyor = false
    private val suzmeBekleyen = mutableListOf<() -> Unit>()

    fun whenSuzuyor(cb: () -> Unit) {
        if (suzuyor) cb() else suzmeBekleyen.add(cb)
    }

    /** uBlock sekmenin simgesini ancak süzmeye başlayınca günceller. */
    fun suzmeBasladi() {
        if (suzuyor) return
        suzuyor = true
        log("SUZUYOR")
        val l = suzmeBekleyen.toList()
        suzmeBekleyen.clear()
        l.forEach { it() }
    }

    /** Açma/kapatma sonrası gelen yeni uBlock nesnesini kaydeder. */
    fun replace(e: WebExtension) {
        ublock = e
    }

    private fun ready(e0: WebExtension) = allowPrivate(e0) { e ->
        log("ublock ready " + e.metaData.version)
        ublock = e
        val l = waiting.toList()
        waiting.clear()
        l.forEach { it(e) }
    }

    private fun setupUblock(rt: GeckoRuntime) {
        val c = rt.webExtensionController
        c.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse>? =
                GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, true, false))

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<String>,
                newOrigins: Array<String>,
                newDataCollectionPermissions: Array<String>,
            ): GeckoResult<AllowOrDeny>? = GeckoResult.fromValue(AllowOrDeny.ALLOW)
        })
        c.list().accept({ list ->
            val e = list?.firstOrNull { it.id == UBO_ID }
            if (e != null) {
                ready(e)
                // Güncelleme denetimi günde bir: her açılışta yapınca açılış yavaşlıyordu.
                if (updateDue(rt)) { log("ublock guncelleme basladi ${e.metaData.version}"); c.update(e).accept({ up -> log("ublock guncelleme bitti ${up?.metaData?.version}"); if (up != null) ready(up) }, { log("ublock guncelleme HATA $it") }) }
            } else {
                install(c, 0)
            }
            setupExtras(c, list ?: emptyList())
        }, { install(c, 0); setupExtras(c, emptyList()) })
    }

    // ------------------------------------------------ ek eklentiler

    /** Mozilla eklenti mağazasındaki adı → işi. */
    private val EXTRAS = listOf(
        "istilldontcareaboutcookies", // "Çerezleri kabul et" pencerelerini gizler
        "sponsorblock",               // YouTube videolarındaki sponsor/tanıtım kısımlarını atlar
    )
    private lateinit var appCtx: Context

    private fun extPrefs() = appCtx.getSharedPreferences("ext", Context.MODE_PRIVATE)

    private var extrasDue = false

    /** Eklenti güncellemesi en fazla günde bir kez denetlenir. */
    private fun updateDue(@Suppress("UNUSED_PARAMETER") rt: GeckoRuntime): Boolean {
        val p = extPrefs()
        val now = System.currentTimeMillis()
        val due = now - p.getLong("lastUpdate", 0L) > 24 * 3600 * 1000L
        if (due) p.edit().putLong("lastUpdate", now).apply()
        extrasDue = due
        return due
    }

    private fun setupExtras(c: WebExtensionController, list: List<WebExtension>) {
        if (testExt != "all") return
        EXTRAS.forEach { slug ->
            val id = extPrefs().getString(slug, null)
            val e = list.firstOrNull { it.id == id }
            if (e != null) {
                allowPrivate(e) { }
                if (extrasDue) c.update(e).accept({ }, { })
            } else {
                installExtra(c, slug, 0)
            }
        }
    }

    private fun installExtra(c: WebExtensionController, slug: String, attempt: Int) {
        if (attempt > 6) return
        c.install("https://addons.mozilla.org/firefox/downloads/latest/$slug/latest.xpi").accept({ e ->
            log("extra installed $slug")
            if (e != null) {
                extPrefs().edit().putString(slug, e.id).apply()
                allowPrivate(e) { }
            }
        }, {
            main.postDelayed({ installExtra(c, slug, attempt + 1) }, 10_000L * (attempt + 1))
        })
    }

    // ------------------------------------------------ güvenli DNS

    /** Ad → şifreli DNS (DoH) sunucusu. İlki kapalı. */
    val DNS = listOf(
        "Kapalı (internet sağlayıcının DNS'i)" to "",
        "Cloudflare" to "https://mozilla.cloudflare-dns.com/dns-query",
        "Google" to "https://dns.google/dns-query",
        "Quad9" to "https://dns.quad9.net/dns-query",
        "AdGuard (reklamları da keser)" to "https://dns.adguard-dns.com/dns-query",
    )

    fun dnsChoice(ctx: Context): Int =
        ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getInt("dns", 0).coerceIn(0, DNS.size - 1)

    private fun applyDns(s: GeckoRuntimeSettings, i: Int) {
        val uri = DNS[i].second
        if (uri.isEmpty()) {
            s.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_OFF)
        } else {
            s.setTrustedRecursiveResolverUri(uri)
            s.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_FIRST)
        }
    }

    fun setDns(ctx: Context, i: Int) {
        ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putInt("dns", i).apply()
        runtime?.settings?.let { applyDns(it, i) }
    }

    // ------------------------------------------------ yazı boyutu

    val FONT_STEPS = floatArrayOf(0.9f, 1f, 1.15f, 1.3f, 1.5f, 1.75f)

    fun fontFactor(ctx: Context): Float =
        ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getFloat("font", 1f)

    fun setFontFactor(ctx: Context, f: Float) {
        ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putFloat("font", f).apply()
        runtime?.settings?.setFontSizeFactor(f)
    }

    /** İlk açılışta uBlock Origin'i Mozilla eklenti mağazasından kurar; internet yoksa tekrar dener. */
    private fun install(c: WebExtensionController, attempt: Int) {
        if (installing) return
        installing = true
        log("ubo install start")
        c.install(if (testEski) "https://addons.mozilla.org/firefox/downloads/file/5316374/ublock_origin-1.77.4.xpi" else UBO_XPI).accept({ e ->
            log("ubo install done")
            installing = false
            if (e != null) ready(e)
        }, {
            log("ubo install FAIL $it")
            installing = false
            val wait = (5_000L * (attempt + 1)).coerceAtMost(60_000L)
            main.postDelayed({ install(c, attempt + 1) }, wait)
        })
    }
}
