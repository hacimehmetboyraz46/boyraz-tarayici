package com.boyraz.tarayici

import android.Manifest
import android.content.pm.ActivityInfo
import android.app.Dialog
import android.content.res.ColorStateList
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ComponentName
import android.content.IntentFilter
import android.app.SearchManager
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebResponse
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** youtube.com/tv yalnızca televizyon tarayıcılarına açılır. */
private const val TV_UA = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) " +
    "76.0.3809.146/6.0 TV Safari/537.36"

class MainActivity : Activity() {

    private lateinit var home: View
    private lateinit var browser: LinearLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var webFrame: ViewGroup
    /** Telefonda bütün sekmelerin paylaştığı Firefox görünümü. */
    private val geckoView by lazy { GeckoView(this) }
    /** Açık sekmenin sayfa görünümü (telefonda Firefox, TV'de cihazın kendi motoru). */
    private val page: View get() = cur.m.view
    private lateinit var progress: ProgressBar
    private lateinit var urlBar: EditText
    private lateinit var shield: ImageButton
    private lateinit var cursor: CursorView
    private lateinit var homeSearch: EditText
    private lateinit var grid: GridLayout
    private lateinit var nowPlaying: TextView
    private lateinit var updateBanner: TextView

    private lateinit var tabCount: TextView
    private lateinit var hTabs: TextView
    private lateinit var btnDownload: ImageButton
    private lateinit var recent: LinearLayout
    private lateinit var recentTitle: View
    private lateinit var privBanner: View

    /** Bir sekme: kendi sayfa motoru ve sayfa durumu. */
    private class Tab(val m: Motor, val priv: Boolean = false) {
        /** Telefondaki Firefox oturumu; TV'de yok. */
        val s: GeckoSession? get() = (m as? GeckoMotor)?.s
        var url = ""
        var title: String? = null
        var canGoBack = false
        var scrollY = 0
        var pageBlocked = 0
        var badge = 0
        var pending: String? = null
        // Kaldığı yerden devam: sayfa geçmişi/kaydırma durumu ve videonun saniyesi.
        var state: String? = null
        var savedState: String? = null
        var vidCur = 0.0
        var vidDur = 0.0
        var resumeAt = 0.0
        var resumeDur = 0.0
        var resumeUntil = 0L
        var resumePlay = false
        /** Sayfaya en son verilen saniye: sayfa hemen yenilenirse yine oradan başlasın. */
        var resumeSon = 0.0
    }

    private val tabs = mutableListOf<Tab>()
    private lateinit var cur: Tab
    private val motor: Motor get() = cur.m
    private var canGoBack: Boolean
        get() = cur.canGoBack
        set(v) { cur.canGoBack = v }
    private var scrollY: Int
        get() = cur.scrollY
        set(v) { cur.scrollY = v }
    private var currentUrl: String
        get() = cur.url
        set(v) { cur.url = v }
    private val currentTitle: String? get() = cur.title
    private var pageBlocked: Int
        get() = cur.pageBlocked
        set(v) { cur.pageBlocked = v }
    private var playingTab: Tab? = null
    private var isTv = false
    private var fullScreen = false
    /** TV'de fare imleci (varsayılan); kapatılırsa ok tuşları çerçeveyle düğmeden düğmeye gider. */
    private var cursorMode = true
    private var backLong: Runnable? = null
    private var backWasLong = false
    private var ytTvBlockedUntil = 0L
    private var ytTvLast = 0L
    private var ytHintShown = false
    private var videoYonuBelli = false
    /** Adres kutusunda en son uygulamanın gösterdiği yazı (kullanıcı değiştirdi mi anlamak için). */
    private var shownUrl = ""
    private val tr = Locale("tr", "TR")
    private val d by lazy { resources.displayMetrics.density }

    companion object {
        private const val REQ_VOICE = 7
        private const val REQ_NOTIF = 9
        private const val REQ_STORAGE = 11
        private const val REQ_HISTORY = 12
        private const val MUZIK_SIMGE = "com.boyraz.tarayici.MuzikSimgesi"
    }

    // ---------------------------------------------------------------- yaşam döngüsü

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Stats.init(this)
        val ui = getSystemService(UI_MODE_SERVICE) as UiModeManager
        isTv = ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) || intent.getBooleanExtra("tv", false)
        Gecko.testExt = intent.getStringExtra("ext") ?: "all"
        Gecko.testEski = intent.getBooleanExtra("eski", false)
        Gecko.log("onCreate tv=$isTv")
        setContentView(R.layout.activity_main)
        cursorMode = getSharedPreferences("app", MODE_PRIVATE).getBoolean("imlec", true)

        home = findViewById(R.id.home)
        browser = findViewById(R.id.browser)
        toolbar = findViewById(R.id.toolbar)
        // Araç çubuğunun düğmeleri cihaza göre: TV'de tek sıra, telefonda adres hapı + alt sıra.
        layoutInflater.inflate(if (isTv) R.layout.toolbar_tv else R.layout.toolbar_phone, toolbar, true)
        if (isTv) {
            toolbar.orientation = LinearLayout.HORIZONTAL
            val p = (8 * d).toInt()
            toolbar.setPadding(p * 2, p, p * 2, p)
        }
        webFrame = findViewById(R.id.webFrame)
        progress = findViewById(R.id.progress)
        urlBar = findViewById(R.id.urlBar)
        shield = findViewById(R.id.shield)
        cursor = findViewById(R.id.cursor)
        homeSearch = findViewById(R.id.homeSearch)
        grid = findViewById(R.id.grid)
        nowPlaying = findViewById(R.id.nowPlaying)
        updateBanner = findViewById(R.id.updateBanner)
        tabCount = findViewById(R.id.btnTabs)
        hTabs = findViewById(R.id.hTabs)
        btnDownload = findViewById(R.id.btnDownload)
        recent = findViewById(R.id.recent)
        recentTitle = findViewById(R.id.recentTitle)
        privBanner = findViewById(R.id.privBanner)

        // Telefonda araç çubuğu altta (başparmağa yakın), TV'de üstte.
        if (!isTv) {
            browser.removeView(toolbar)
            browser.addView(toolbar)
        }

        val resume = restoreTabs()
        setupToolbar()
        setupHome()
        MediaService.onStopRequested = { runOnUiThread { renderNowPlaying() } }
        MediaService.onAppClosed = { closeAll() }
        MediaService.sayfaya = sayfaya
        MediaService.onKomut = arkaKomut

        kullaniciIstedi = handleIntent(intent)
        if (!kullaniciIstedi) {
            if (resume) showBrowser() else showHome()
        }
        // TV: reklam kuralları arka planda hazırlansın, ilk sayfa beklemesin.
        if (isTv) {
            WebMotor.warmUp(this)
            home.postDelayed({ if (!stopped && !closed) (cur.m as? WebMotor)?.hazirla() }, 1500)
            // Haftası dolduysa yeni reklam listesi iner; açılışı yavaşlatmasın diye bir dakika sonra.
            val c = applicationContext
            home.postDelayed({ Thread { Liste.yenile(c) }.start() }, 8_000)
        }

        // TV: telefondan gönderilen adresleri dinle.
        if (isTv) Cast.startServer(this) { url -> openFromPhone(url) }

        // İsimsiz kullanım sayacı: günde bir kez, sessizce (kişisel veri yok).
        // Deneme sürümü kullanım sayacına yazmaz.

        // Yeni sürüm denetimi: arka planda 6 saatte bir + her açılışta.
        Updater.schedule(this)
        updateBanner.setOnClickListener { Updater.cached(this)?.let { showUpdateWall(it, force = true) } }
        val f = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadDone, f, RECEIVER_EXPORTED)
        else registerReceiver(downloadDone, f)
    }

    private val downloadDone = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            Updater.onDownloadComplete(c, i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1))
        }
    }

    private fun checkUpdate() {
        Thread {
            val info = Updater.fetch(applicationContext)
            runOnUiThread { renderUpdate(info) }
        }.start()
    }

    private fun renderUpdate(info: Updater.Info?) {
        if (info == null) {
            updateBanner.visibility = View.GONE
            if (updateWall != null) closeUpdateWall()
            return
        }
        updateBanner.text = "Yeni sürüm ${info.tag} mevcut · Neler yeni, güncelle →"
        updateBanner.visibility = View.VISIBLE
        showUpdateWall(info)
    }

    /** Yeni sürüm penceresi: üstte yenilikler, altta "Güncelle" ve "Sonra". */
    private var updateWall: View? = null
    private var wallTag = ""
    /** "Sonra" denen sürüm; uygulama yeniden açılana kadar tekrar sorulmaz. */
    private var wallLater = ""

    private fun closeUpdateWall() {
        updateWall?.let { (window.decorView as ViewGroup).removeView(it) }
        updateWall = null
        (home as ViewGroup).descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        browser.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        if (isTv && home.visibility == View.VISIBLE) grid.post { grid.getChildAt(0)?.requestFocus() }
        imlecGoster()
    }

    private fun showUpdateWall(info: Updater.Info, force: Boolean = false) {
        if (!force && wallLater == info.tag) return
        // Aynı sürüm için zaten açıksa dokunma (indirme durumu yazısı kaybolmasın).
        if (updateWall != null && wallTag == info.tag) return
        updateWall?.let { (window.decorView as ViewGroup).removeView(it) }
        wallTag = info.tag
        val p = (24 * d).toInt()
        val overlay = android.widget.FrameLayout(this).apply {
            setBackgroundColor(0x99141623.toInt())
            isClickable = true
            isFocusable = false
            fitsSystemWindows = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.glass_card)
            backgroundTintList = null
            setPadding(p + p / 3, p + p / 3, p + p / 3, p)
        }
        // Başlık: simge + "Yeni sürüm geldi"
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_download)
            setBackgroundResource(R.drawable.icon_circle)
            imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            scaleType = android.widget.ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams((52 * d).toInt(), (52 * d).toInt()))
        head.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), 0, 0, 0)
            addView(TextView(this@MainActivity).apply {
                text = "Yeni sürüm geldi: ${info.tag}"
                typeface = resources.getFont(R.font.inter_xbold)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            })
            addView(TextView(this@MainActivity).apply {
                text = "Şu an kullandığın: v${Updater.currentCode(this@MainActivity)}"
                setTextColor(getColor(R.color.muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)
        // Yenilikler
        card.addView(TextView(this).apply {
            text = "YENİLİKLER"
            typeface = resources.getFont(R.font.inter_xbold)
            letterSpacing = 0.08f
            setTextColor(getColor(R.color.accent_soft))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = p })
        val notes = info.notes.lines().map { it.trim().removePrefix("- ").removePrefix("* ") }
            .filter { it.isNotBlank() }.joinToString("\n") { "•  $it" }
        val scroll = android.widget.ScrollView(this).apply {
            addView(TextView(this@MainActivity).apply {
                text = notes
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setLineSpacing((6 * d), 1f)
            })
        }
        card.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).toInt() })
        fun button(label: String, main: Boolean, click: () -> Unit) = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            typeface = resources.getFont(R.font.inter_xbold)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            if (main) setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(if (main) R.drawable.btn_yellow else R.drawable.btn_plain)
            isFocusable = true
            isClickable = true
            setOnClickListener { click() }
        }
        val later = button("Sonra", false) {
            wallLater = info.tag
            closeUpdateWall()
        }
        val update = button("Güncelle", true) {
            // Pencere kapanır; indirme arkada sürer, bitince kurulum ekranı açılır.
            wallLater = info.tag
            closeUpdateWall()
            if (Updater.download(this@MainActivity, info))
                toast("Yeni sürüm indiriliyor… Bitince kurulum ekranı açılacak")
            else toast("\"Bu kaynaktan izin ver\"i aç, sonra ana sayfadaki güncelleme şeridine dokun")
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val bh = (54 * d).toInt()
        row.addView(later, LinearLayout.LayoutParams(0, bh, 1f))
        row.addView(update, LinearLayout.LayoutParams(0, bh, 1.618f).apply { marginStart = (12 * d).toInt() })
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = p })
        val w = min(resources.displayMetrics.widthPixels - 2 * p, (560 * d).toInt())
        overlay.addView(card, android.widget.FrameLayout.LayoutParams(w, -2, Gravity.CENTER))
        // Yenilikler çok uzunsa liste kaydırılır, düğmeler hep görünür.
        val maxNotes = (resources.displayMetrics.heightPixels * 0.4f).toInt()
        scroll.post { if (scroll.height > maxNotes) scroll.layoutParams = scroll.layoutParams.apply { height = maxNotes } }
        (window.decorView as ViewGroup).addView(overlay, ViewGroup.LayoutParams(-1, -1))
        updateWall = overlay
        (home as ViewGroup).descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        browser.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        cursor.visibility = View.GONE
        hideKeyboard()
        update.requestFocus()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tut = intent.getIntExtra("tut", 0)
        if (tut != 0) {
            window.decorView.postDelayed({
                val t = SystemClock.uptimeMillis()
                android.util.Log.i("BOYRAZ", "TUT basla ${cursor.cx},${cursor.cy} sayfa=$scrollY")
                dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, tut, 0))
                window.decorView.postDelayed({
                    android.util.Log.i("BOYRAZ", "TUT birak ${cursor.cx},${cursor.cy} sayfa=$scrollY")
                    dispatchKeyEvent(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, tut, 0))
                    window.decorView.postDelayed({ android.util.Log.i("BOYRAZ", "TUT son ${cursor.cx},${cursor.cy} sayfa=$scrollY") }, 700)
                }, intent.getLongExtra("sure", 500))
            }, 700)
            return
        }
        intent.getStringExtra("sonda")?.let { k -> cur.m.post(JSONObject().put("t", "sonda").put("k", String(android.util.Base64.decode(k, 0)))); Gecko.log("EKRAN " + if (browser.visibility == View.VISIBLE) "sayfa" else "BOYRAZ-ANA"); return }
        if (handleIntent(intent)) kullaniciIstedi = true
    }

    override fun onPause() {
        cikisAni = SystemClock.elapsedRealtime()
        saveTabs()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        val back = stopped
        stopped = false
        if (back && !isTv) {
            home.removeCallbacks(arkaSustur)
            if (!arkadaCalabilir) sustur(false)
            arkadaCalabilir = true
        }
        motor.setActive(true)
        if (isTv && back) tvWake()
        renderNowPlaying()
        renderUpdate(Updater.cached(this))
        checkUpdate()
    }

    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        if (isTv) WebMotor.turkce() // sistem ayarı değişince dil seçimi sıfırlanıyor
        super.onConfigurationChanged(c)
    }

    override fun onStop() {
        super.onStop()
        stopped = true
        Stats.flushNow()
        saveTabs()
        // Instagram arka planda çalmaz.
        tabs.forEach { quiet(it) }
        // TV'de uygulamadan çıkınca video durur. Telefonda ses arka planda devam eder (Instagram hariç).
        if (isTv) tvSleep()
        else {
            if (noBgPlay(cur.url) || (!MediaService.playing && !pagePlaying)) motor.setActive(false)
            arkayaGecti()
        }
    }

    // ---- Telefon: uygulama arkadayken hiçbir şey kendiliğinden çalmaya başlamasın.

    /** Çıkarken çalıyordu ya da kullanıcı bildirimden/kulaklıktan başlattı: arkada ses serbest. */
    private var arkadaCalabilir = true
    private var sayfayaDokundu = 0L
    private var calmaBasi = 0L // sessizlikten sonra çalmaya başladığı an
    private var calmaSonu = 0L
    private var cikisAni = 0L // onStop geç gelebilir; çıkış anı onPause'da tutulur

    private var kullaniciIstedi = false // açılıştan beri ekrana dokundu ya da bağlantı açtı

    /** Uygulama açılınca kendiliğinden süren şarkı daha yeni başlamış; kullanıcı dinlemeden çıkıyor. */
    private fun yeniKendiBasladi() = !kullaniciIstedi && cikisAni - calmaBasi < 5_000

    private val arkaSustur = Runnable {
        if (stopped && !MediaService.playing && !pagePlaying) {
            arkadaCalabilir = false
            sustur(true)
        }
    }

    private fun arkayaGecti() {
        arkadaCalabilir = true
        home.removeCallbacks(arkaSustur)
        Gecko.log("SUSTUR? ms=${MediaService.playing} sayfa=$pagePlaying cikis-basi=${cikisAni - calmaBasi} istedi=$kullaniciIstedi gecikme=${SystemClock.elapsedRealtime() - cikisAni}")
        if (MediaService.playing || pagePlaying) {
            if (yeniKendiBasladi()) {
                arkadaCalabilir = false
                sustur(true)
                try { MediaService.media?.pause() } catch (_: Exception) {}
            }
            return
        }
        // Az önce bir şarkıya basıp çıktıysa başlamasına kısa bir süre tanınır.
        if (SystemClock.elapsedRealtime() - sayfayaDokundu < 10_000) home.postDelayed(arkaSustur, 5_000)
        else arkaSustur.run()
    }

    private fun sustur(on: Boolean) = if (Gecko.testExt == "eski") Unit else tabs.forEach {
        Gecko.log("SUSTUR $on")
        if (it.m.isOpen) it.m.post(JSONObject().put("t", "sus").put("on", on))
    }

    private fun arkadaYasak() = Gecko.testExt != "eski" && !isTv && stopped && !arkadaCalabilir

    private val arkaKomut: (Boolean) -> Unit = { cal ->
        if (!isTv && stopped && cal != arkadaCalabilir) {
            home.removeCallbacks(arkaSustur)
            arkadaCalabilir = cal
            sustur(!cal)
            // Motorun oynat komutu, susturma kalkmadan sayfaya varmış olabilir.
            if (cal) home.postDelayed({ if (stopped && arkadaCalabilir && !pagePlaying) sayfaCal(true) }, 500)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Kaydırarak çıkma hareketi UP değil CANCEL ile biter; o, sayfaya dokunmak sayılmaz.
        if (ev.actionMasked == MotionEvent.ACTION_UP) kullaniciIstedi = true
        if (!isTv && ev.actionMasked == MotionEvent.ACTION_UP && browser.visibility == View.VISIBLE) {
            val r = Rect()
            if (webFrame.getGlobalVisibleRect(r) && r.contains(ev.x.toInt(), ev.y.toInt())) {
                sayfayaDokundu = SystemClock.elapsedRealtime()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /**
     * TV: bütün sayfalar uyutulur; oynayan video olduğu yerde durur
     * ve sayfa uyanınca kaldığı yerden sürer.
     */
    private fun tvSleep() {
        tabs.forEach { if (it.m.isOpen) it.m.setActive(false) }
        keepScreenOn(false)
    }

    /** TV: uygulamaya dönüldü; çıkarken oynayan video devam eder. */
    private fun tvWake() {
        playingTab?.let { if (it !== cur && it.m.isOpen) it.m.setActive(true) }
        if (pagePlaying) keepScreenOn(true)
    }

    /** TV'de uygulama arkadayken hiçbir sayfa uyandırılmaz (video kendiliğinden çalmasın). */
    private fun wake(t: Tab) = t.m.setActive(!(isTv && stopped))

    /** Arka planda çalmaması gereken siteler (Instagram). */
    private fun noBgPlay(url: String): Boolean {
        val h = try { Uri.parse(url).host?.lowercase() } catch (_: Exception) { null } ?: return false
        return h == "instagram.com" || h.endsWith(".instagram.com")
    }

    /** Sekme Instagram'daysa içindeki video/sesi durdurur. */
    private fun quiet(t: Tab) {
        if (!noBgPlay(t.url)) return
        t.m.post(JSONObject().put("t", if (t.m is WebMotor) "uyu" else "pause"))
        if (playingTab === t) try { MediaService.media?.pause() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        try { unregisterReceiver(downloadDone) } catch (_: Exception) {}
        Stats.onChange = null
        MediaService.onStopRequested = null
        if (MediaService.sayfaya === sayfaya) MediaService.sayfaya = null
        if (MediaService.onKomut === arkaKomut) MediaService.onKomut = null
        home.removeCallbacks(arkaSustur)
        if (isTv) Cast.stopServer(this)
        if (isFinishing) {
            closeAll()
            MediaService.stop(this)
        } else if (isTv) closeAll() // ekran yeniden kurulurken eski sayfalar arkada kalmasın
        super.onDestroy()
    }

    private var stopped = false
    private var closed = false

    /** Uygulama kapatılıyor: yeri kaydet, sonra bütün sayfaları (ve seslerini) durdur. */
    private fun closeAll() {
        if (closed || !::cur.isInitialized) return
        saveTabs()
        closed = true
        Uyku.kapat()
        SesOdagi.birak(this, null)
        pagePlaying = false
        playingTab = null
        MediaService.media = null
        MediaService.playing = false
        try { cur.m.hide(webFrame) } catch (_: Exception) {}
        tabs.forEach { try { if (it.m.isOpen) it.m.close() } catch (_: Exception) {} }
    }

    private fun handleIntent(i: Intent?): Boolean {
        if (i == null) return false
        return when (i.action) {
            Updater.ACTION_SHOW -> {
                showHome()
                Updater.cached(this)?.let { showUpdateWall(it, force = true) }
                true
            }
            Intent.ACTION_MAIN -> {
                // "Boyraz Müzik" simgesi. Son uygulamalardan dönüşte kaldığı sayfa kalsın.
                if (i.component?.className != MUZIK_SIMGE ||
                    i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
                ) return false
                openMusic(); true
            }
            Intent.ACTION_VIEW -> {
                val u = i.dataString ?: return false
                load(u); true
            }
            Intent.ACTION_WEB_SEARCH -> {
                val q = i.getStringExtra(SearchManager.QUERY) ?: return false
                openInput(q); true
            }
            else -> false
        }
    }

    // ---------------------------------------------------------------- tarayıcı motoru

    private fun tabOf(s: GeckoSession?): Tab? = tabs.firstOrNull { it.s === s }

    /** Cihazın kendi motoru (Android System WebView) kapatılmış TV'lerde uygulama Firefox ile açılır. */
    private val webVar by lazy { android.webkit.WebView.getCurrentWebViewPackage() != null }

    private fun newMotor(priv: Boolean): Motor =
        if (isTv && webVar) WebMotor(this, priv, webOlay).also { it.open() } else GeckoMotor(newSession(priv), geckoView) { Gecko.runtime(this) }

    private fun newSession(priv: Boolean = false): GeckoSession {
        Gecko.runtime(this)
        val s = GeckoSession(
            GeckoSessionSettings.Builder()
                .usePrivateMode(priv)
                .useTrackingProtection(true)
                .build()
        )
        s.setNavigationDelegate(nav)
        s.setProgressDelegate(progressDelegate)
        s.setContentDelegate(contentDelegate)
        s.setScrollDelegate(object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                tabOf(session)?.scrollY = scrollY
            }
        })
        s.setContentBlockingDelegate(object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                val c = event.antiTrackingCategory
                if (c == 0) return
                val kind = when {
                    c and ContentBlocking.AntiTracking.AD != 0 -> Stats.AD
                    c and ContentBlocking.AntiTracking.ANALYTIC != 0 -> Stats.TRACK
                    else -> Stats.OTHER
                }
                tabOf(session)?.let { it.pageBlocked++ }
                Stats.add(kind, 1)
            }
        })
        s.setPermissionDelegate(permissions)
        s.setPromptDelegate(Prompts(this))
        if (!intent.getBooleanExtra("medyasiz", false)) s.setMediaSessionDelegate(media)
        // s.open() burada çağrılmaz: oturum ancak sekmeye geçilince açılır (hafıza tasarrufu).
        Gecko.whenUblockReady { ext -> s.webExtensionController.setActionDelegate(Gecko.ublock ?: ext, ublockBadge) }
        Gecko.whenBgplayReady { ext ->
            ext.setMessageDelegate(pageMedia, "boyraz")
            s.webExtensionController.setMessageDelegate(ext, pageMedia, "boyraz")
        }
        return s
    }

    private fun addTab(url: String?, priv: Boolean = false): Tab {
        val t = Tab(newMotor(priv), priv)
        if (url != null && url.startsWith("http")) {
            t.pending = url
            t.url = url
        }
        tabs.add(t)
        renderTabCount()
        return t
    }

    private fun switchTo(t: Tab) {
        if (::cur.isInitialized && cur !== t) {
            quiet(cur)
            // Arkada video/müzik çalan sekmeyi uyutma (Instagram hariç).
            if (playingTab !== cur || noBgPlay(cur.url)) cur.m.setActive(false)
            if (cur in tabs) cur.m.hide(webFrame)
        }
        cur = t
        ensureOpen(t)
        t.m.show(webFrame)
        wake(t)
        urlBar.setText(displayUrl(t.url))
        shownUrl = urlBar.text.toString()
        if (browser.visibility == View.VISIBLE) loadPending()
        renderShield()
        renderTabCount()
        renderDownloadBtn()
        renderPrivate()
        renderTvChrome()
    }

    /** Gizli sekmedeyken: sekme kutusu dolu renk, ana ekranda uyarı, son girilenler gizli. */
    private fun renderPrivate() {
        if (!::cur.isInitialized) return
        val p = cur.priv
        val box = if (p) R.drawable.tab_box_priv else R.drawable.tab_box
        tabCount.setBackgroundResource(box)
        hTabs.setBackgroundResource(box)
        urlBar.hint = if (p) "Gizli sekme · ara veya adres yaz" else "Ara veya adres yaz"
        homeSearch.hint = if (p) "Gizli ara veya adres yaz" else "Ara veya adres yaz"
        privBanner.visibility = if (p) View.VISIBLE else View.GONE
        if (home.visibility == View.VISIBLE) { buildRecent(); renderHomeBar() }
    }

    /** Alt çubukta geri/ileri: dönülecek açık sayfa yoksa soluk. */
    private fun renderHomeBar() {
        val a = if (cur.url.startsWith("http")) 1f else 0.35f
        findViewById<View>(R.id.hBack).alpha = a
        findViewById<View>(R.id.hForward).alpha = a
    }

    private fun newTab(priv: Boolean = false) {
        addTab(null, priv)
        switchTo(tabs.last())
        showHome()
        if (priv) toast(
            if (isTv && webVar && !WebMotor.gizliDestek) "Gizli sekme: geçmişe yazılmaz, ama bu TV'de site girişleri silinmez"
            else "Gizli sekme açıldı"
        )
    }

    /** YouTube TV arayüzü tam ekran görünsün: araç çubuğu gizlenir. */
    private fun renderTvChrome() {
        if (!isTv || fullScreen) return
        val hide = isYoutubeTv(cur.url)
        if (hide && toolbar.visibility == View.VISIBLE) {
            toolbar.visibility = View.GONE
            page.requestFocus()
            if (!ytHintShown) { ytHintShown = true; toast("Ana ekran için Geri tuşunu basılı tut") }
        } else if (!hide) toolbar.visibility = View.VISIBLE
        imlecGoster()
    }

    private fun renderDownloadBtn() {
        if (::btnDownload.isInitialized) {
            btnDownload.visibility = if (canDownload(cur.url)) View.VISIBLE else View.GONE
        }
    }

    /** Sekmenin motor oturumunu, gerçekten gösterileceği an açar. */
    private fun ensureOpen(t: Tab) {
        if (!t.m.isOpen) try { t.m.open() } catch (_: Exception) {}
    }

    private fun loadPending() {
        val t = cur
        val p = t.pending ?: return
        t.pending = null
        val state = t.state
        t.state = null
        if (isTv) t.savedState = null // artık canlı sayfanın kendi geçmişi kaydedilir
        if (t.resumeAt > 0) t.resumeUntil = SystemClock.elapsedRealtime() + 300_000
        val go = {
            if (isTv) t.m.ua = if (isYoutubeTv(p)) TV_UA else null
            if (state == null || !t.m.restore(state, p)) t.m.loadUri(p)
        }
        if (needsSwitch(p)) applyExemption(p) { go() } else go()
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        tabs.removeAt(i)
        if (t === cur) {
            if (tabs.isEmpty()) {
                addTab(null)
                switchTo(tabs[0])
                showHome()
            } else {
                switchTo(tabs[min(i, tabs.size - 1)])
            }
        }
        if (playingTab === t) {
            playingTab = null
            pagePlaying = false
            MediaService.media = null
            MediaService.playing = false
            MediaService.parcaSil()
            MediaService.stop(this)
            renderNowPlaying()
        }
        t.m.hide(webFrame)
        if (cur.m !== t.m) cur.m.show(webFrame)
        try { if (t.m.isOpen) t.m.close() } catch (_: Exception) {}
        renderTabCount()
        if (home.visibility == View.VISIBLE) buildRecent()
    }

    private fun restartTab(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        val wasCur = t === cur
        if (wasCur) t.m.hide(webFrame)
        try { if (t.m.isOpen) t.m.close() } catch (_: Exception) {}
        val nt = Tab(newMotor(t.priv), t.priv)
        nt.url = t.url
        nt.title = t.title
        tabs[i] = nt
        if (wasCur) {
            cur = nt
            ensureOpen(nt)
            nt.m.show(webFrame)
            wake(nt)
            if (nt.url.startsWith("http")) nt.m.loadUri(nt.url)
        } else if (nt.url.startsWith("http")) {
            nt.pending = nt.url
        }
    }

    /** Açık sekmeleri, ekranı ve video saniyesini kaydeder; uygulama kaldığı yerden açılır. */
    private fun saveTabs() {
        savePending = false
        home.removeCallbacks(saveRun)
        if (closed) return
        val a = org.json.JSONArray()
        // Gizli sekmeler hiçbir yere kaydedilmez.
        val keep = tabs.filter { !it.priv }
        keep.forEach {
            // Kayıtlı yere henüz sarılmadıysa o kayıt korunur.
            val waiting = it.resumeAt > 0
            val o = JSONObject()
                .put("u", it.pending ?: it.url)
                .put("t", it.title ?: "")
                .put("c", if (waiting) it.resumeAt + 3 else it.vidCur)
                .put("d", if (waiting) it.resumeDur else it.vidDur)
                .put("p", if (waiting) it.resumePlay else pagePlaying && playingTab === it)
            val state = it.m.state() ?: it.savedState
            if (state != null && state.length < 150_000) o.put("s", state)
            a.put(o)
        }
        val inBrowser = browser.visibility == View.VISIBLE && !cur.priv && cur.url.startsWith("http")
        getSharedPreferences("oturum", MODE_PRIVATE).edit()
            .putString("tabs", a.toString())
            .putInt("tabCur", keep.indexOf(cur).coerceAtLeast(0))
            .putBoolean("browser", inBrowser)
            .apply()
    }

    private var savePending = false
    private val saveRun = Runnable { saveTabs() }

    /** Sık gelen değişiklikleri (video saniyesi, kaydırma) en geç 10 sn içinde bir kez yazar. */
    private fun scheduleSave() {
        if (savePending) return
        savePending = true
        home.postDelayed(saveRun, 10_000)
    }

    /** Sekmeleri geri getirir; uygulama en son bir sayfadayken kapatıldıysa true döner. */
    private fun restoreTabs(): Boolean {
        var p = getSharedPreferences("oturum", MODE_PRIVATE)
        // Eski sürümün yalnızca adres tutan kaydı.
        if (!p.contains("tabs")) p = getSharedPreferences("app", MODE_PRIVATE)
        try {
            val a = org.json.JSONArray(p.getString("tabs", "[]"))
            for (i in 0 until min(a.length(), 20)) {
                val o = a.optJSONObject(i)
                if (o == null) {
                    addTab(a.optString(i))
                    continue
                }
                val t = addTab(o.optString("u"))
                t.title = o.optString("t").ifEmpty { null }
                t.vidCur = o.optDouble("c", 0.0)
                t.vidDur = o.optDouble("d", 0.0)
                val state = o.optString("s")
                if (state.isNotEmpty() && t.pending != null) {
                    t.savedState = state
                    t.state = state
                }
                // Videonun ortasında kalındıysa birkaç saniye geriden devam et.
                if (t.vidCur > 10 && t.vidCur < t.vidDur - 15) {
                    t.resumeAt = t.vidCur - 3
                    t.resumeDur = t.vidDur
                    t.resumePlay = o.optBoolean("p")
                }
            }
        } catch (_: Exception) {}
        if (tabs.isEmpty()) addTab(null)
        switchTo(tabs[p.getInt("tabCur", 0).coerceIn(0, tabs.size - 1)])
        return p.getBoolean("browser", false) && cur.url.startsWith("http")
    }

    private fun renderTabCount() {
        val n = if (tabs.size > 99) "∞" else tabs.size.toString()
        if (::tabCount.isInitialized) tabCount.text = n
        if (::hTabs.isInitialized) hTabs.text = n
    }

    /** Sayfadaki video/ses oynayınca ya da durunca yardımcı eklentiden gelen haber. */
    private var pagePlaying = false

    /** Açık kalkan penceresi: sayfadaki takılan videonun durumu gelince yazısına eklenir. */
    private var kalkanDurum: ((String) -> Unit)? = null

    /** Video takıldıysa sebebini aramaya yarayan kısa satır; sorun yoksa boş. */
    private fun videoDurumu(o: JSONObject): String {
        if (!o.optBoolean("var") || (!o.optBoolean("bekliyor") && o.optInt("hata") == 0)) return ""
        return "Video bekliyor: " + clock(o.optDouble("cur")) + " / " + clock(o.optDouble("dur")) +
            " (kod ${o.optInt("hazir")}-${o.optInt("ag")}-${o.optInt("hata")}-${o.optInt("parca")})"
    }

    /** Instagram sayfasındaki yardımcıdan gelen yanıtı bekleyen iş. */
    private var igWaiting: ((JSONObject) -> Unit)? = null

    private val igPortDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            val o = message as? JSONObject ?: return
            if (o.optString("t") == "vidres") { onVideoResult(o); return }
            if (o.optString("t") == "muzik") {
                muzikYanit(tabs.firstOrNull { (it.m as? GeckoMotor)?.port === port }, o)
                return
            }
            if (o.optString("t") == "durum") { kalkanDurum?.invoke(videoDurumu(o)); return }
            if (o.optString("t") != "igres") return
            val cb = igWaiting ?: return
            igWaiting = null
            cb(o)
        }

        override fun onDisconnect(port: WebExtension.Port) {
            tabs.forEach { t -> (t.m as? GeckoMotor)?.let { if (it.port === port) it.port = null } }
        }
    }

    private val pageMedia = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            val t = tabOf(port.sender.session) ?: return
            (t.m as? GeckoMotor)?.port = port
            port.setDelegate(igPortDelegate)
        }

        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender,
        ): GeckoResult<Any>? {
            val o = message as? JSONObject ?: return null
            val t = tabOf(sender.session)
            val r = pageAsk(t, o)
            if (r != null) return GeckoResult.fromValue<Any>(r)
            pageMessage(t, o)
            return null
        }
    }

    private var kancaYenileme = 0

    /** YouTube sayfası uBlock hazır olmadan açılmış: reklam çıkmasın diye engel süzmeye başlayınca yenilenir (açılış başına en çok 2). */
    private fun kancaYok(t: Tab) {
        if (t.s == null || kancaYenileme >= 2 || isExempt(t.url) || uboIsOff()) return
        kancaYenileme++
        var bitti = false
        val yenile = {
            if (!bitti && !closed && t in tabs && hostOf(t.url).endsWith("youtube.com")) {
                if (t.resumeAt == 0.0) t.resumeAt = t.resumeSon
                Gecko.log("YENILE")
                t.m.reload()
            }
            bitti = true
        }
        Gecko.whenSuzuyor(yenile)
        window.decorView.postDelayed(yenile, 8_000) // işaret gelmezse
    }

    /** Sayfadaki yardımcının hemen yanıt beklediği sorular; soru değilse null. */
    private fun pageAsk(t: Tab?, o: JSONObject): Any? = when (o.optString("t")) {
        "tvnav" -> if (isTv && cursorMode) JSONObject().put("imlec", true) else isTv
        "resume" -> if (t == null) null else {
            val match = t.resumeAt > 0 && SystemClock.elapsedRealtime() < t.resumeUntil &&
                kotlin.math.abs(o.optDouble("dur") - t.resumeDur) < 3
            val answer = JSONObject().put("at", if (match) t.resumeAt else 0.0).put("play", t.resumePlay)
            if (match) { t.resumeSon = t.resumeAt; t.resumeAt = 0.0 }
            answer
        }
        else -> null
    }

    /** Sayfadaki yardımcıdan gelen haberler: video oynadı/durdu, kaçıncı saniyede, kumanda istekleri. */
    private fun pageMessage(t: Tab?, o: JSONObject) {
        Gecko.log("mesaj $o")
        val title = o.optString("title")
        if (title.isNotBlank() && MediaService.title.isBlank()) MediaService.title = title
        val shown = t === cur && browser.visibility == View.VISIBLE
        when (o.optString("t")) {
            // Sayfa kendi kendine bastıramaz: dokunuş yalnızca kumandada OK'a yeni basıldıysa yapılır.
            "tap" -> if (shown && SystemClock.elapsedRealtime() - okAt < 5000) tap(o.optDouble("x").toFloat(), o.optDouble("y").toFloat())
            "toolbar" -> if (shown) findViewById<View>(R.id.btnHome).requestFocus()
            "hedef" -> if (shown) hedefGeldi(o)
            "vidyok" -> if (shown) videoYok(o)
            "vidres" -> onVideoResult(o)
            "igres" -> igWaiting?.let { igWaiting = null; it(o) }
            "atlandi" -> toast("Sponsor kısmı atlandı")
            "kanca" -> t?.let { kancaYok(it) }
            "muzik" -> muzikYanit(t, o)
            "pos" -> t?.let {
                if (it === playingTab && MediaService.media == null &&
                    MediaService.konumla(o.optDouble("cur", 0.0), o.optDouble("dur", 0.0), 1.0)
                ) MediaService.refresh(this)
                // Açılışta henüz sarılmadıysa aynı videonun baştaki saniyeleri kaydı ezmesin.
                if (it.resumeAt > 0 && SystemClock.elapsedRealtime() < it.resumeUntil &&
                    kotlin.math.abs(o.optDouble("dur") - it.resumeDur) < 3
                ) return
                it.vidCur = o.optDouble("cur", 0.0)
                it.vidDur = o.optDouble("dur", 0.0)
                // Uygulamadan çıkarken duran videonun tam saniyesi hemen yazılır.
                if (isTv && stopped) saveTabs() else scheduleSave()
            }
            "play" -> if (arkadaYasak()) {
                t?.let { playingTab = it }
                sustur(true)
            } else if (!pagePlaying) {
                pagePlaying = true
                val simdi = SystemClock.elapsedRealtime()
                if (simdi - calmaSonu > 15_000) calmaBasi = simdi // şarkıdan şarkıya geçiş sayılmaz
                t?.let { playingTab = it }
                keepScreenOn(true)
                if (!isTv) {
                    MediaService.playing = true
                    askNotificationPermission()
                    MediaService.start(this)
                }
                renderNowPlaying()
            }
            // TV'de uygulama arkadayken durdurulan video "oynuyordu" diye hatırlanır.
            "pause" -> if (pagePlaying && !(isTv && stopped)) {
                pagePlaying = false
                calmaSonu = SystemClock.elapsedRealtime()
                if (MediaService.media == null) MediaService.playing = false
                MediaService.refresh(this)
                keepScreenOn(MediaService.playing)
                renderNowPlaying()
            }
        }
    }

    // ------------------------------------------------ TV motorunun haberleri

    private fun tabOf(m: Motor): Tab? = tabs.firstOrNull { it.m === m }

    private val webOlay = object : WebMotor.Olay {
        override fun gidiyor(m: WebMotor, url: String, yonlendirme: Boolean) =
            tabOf(m)?.let { intercept(it, url, yonlendirme, false) } ?: false

        override fun engelKapali(url: String) = isExempt(url)
        override fun kimlik(url: String) = if (isYoutubeTv(url)) TV_UA else null
        override fun adres(m: WebMotor, url: String, dokunma: Boolean) { tabOf(m)?.let { onUrl(it, url, dokunma) } }
        override fun basladi(m: WebMotor, url: String) { Gecko.log("basladi $url"); tabOf(m)?.let { onStartPage(it) } }
        override fun ilerledi(m: WebMotor, yuzde: Int) { tabOf(m)?.let { onProgress(it, yuzde) } }
        override fun bitti(m: WebMotor) { Gecko.log("pageStop ok=true ${cur.url}"); if (cur.m === m) progress.visibility = View.GONE; scheduleSave() }
        override fun baslik(m: WebMotor, ad: String?) { tabOf(m)?.let { onTitle(it, ad) } }
        override fun geri(m: WebMotor, var_: Boolean) { tabOf(m)?.canGoBack = var_ }
        override fun tamEkran(m: WebMotor, acik: Boolean) { Gecko.log("tamEkran $acik"); if (cur.m === m) onFull(acik) }
        override fun kaydi(m: WebMotor, y: Int) { tabOf(m)?.scrollY = y }
        override fun engellendi(m: WebMotor) { tabOf(m)?.let { it.pageBlocked++ }; Stats.add(Stats.AD, 1) }
        override fun coktu(m: WebMotor) { Gecko.log("COKTU"); tabOf(m)?.let { restartTab(it) } }
        override fun dosya(url: String) = openExternal(url)
        override fun kapat(m: WebMotor) { tabOf(m)?.let { closeTab(it) } }
        override fun mesaj(m: WebMotor, o: JSONObject) = pageMessage(tabOf(m), o)
        override fun sor(m: WebMotor, o: JSONObject): Any? = pageAsk(tabOf(m), o)
    }

    private var sponsorVideo = ""

    /** TV'de YouTube videosu açılınca sponsor kısımlarını öğrenir ve sayfaya bildirir. */
    private fun sponsor(t: Tab) {
        if (!isTv || !isYoutubeTv(t.url)) return
        val v = Regex("[?&]v=([\\w-]{11})").find(t.url)?.groupValues?.get(1) ?: return
        if (v == sponsorVideo) return
        sponsorVideo = v
        Thread {
            Gecko.log("sponsor soruluyor $v")
            val s = Sponsor.of(v) ?: return@Thread
            Gecko.log("sponsor $s")
            runOnUiThread { if (v in t.url) t.m.post(JSONObject().put("t", "atla").put("v", v).put("s", s)) }
        }.start()
    }

    /** uBlock Origin'in simgesindeki sayı = bu sayfada engellediği reklam sayısı. */
    private val ublockBadge = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            if (session != null && action.title?.contains('(') == true) Gecko.suzmeBasladi()
            val t = tabOf(session) ?: return
            val n = parseBadge(action.badgeText)
            val add = if (n >= t.badge) n - t.badge else n
            t.badge = n
            if (add > 0) {
                t.pageBlocked += add
                Stats.add(Stats.AD, add)
            }
        }
    }

    // ------------------------------------------------ sitede engeli kapat (istisna listesi)

    private var uboOff: Boolean? = null

    private fun hostOf(u: String): String =
        (Uri.parse(u).host ?: "").lowercase(tr).removePrefix("www.").removePrefix("m.")

    private fun exempt(): MutableSet<String> =
        getSharedPreferences("app", MODE_PRIVATE).getStringSet("exempt", emptySet())!!.toMutableSet()

    private fun isExempt(u: String): Boolean = hostOf(u).let { it.isNotEmpty() && it in exempt() }

    private fun uboIsOff(): Boolean = uboOff ?: (Gecko.ublock?.metaData?.enabled == false)

    private fun needsSwitch(u: String): Boolean {
        val s = cur.s ?: return false // TV motoru engeli sayfaya giderken kendisi ayarlar
        return Gecko.ublock != null && isExempt(u) != uboIsOff() || s.settings.useTrackingProtection == isExempt(u)
    }

    /** Site istisna listesindeyse uBlock ve izleyici korumasını kapatır, değilse açar. */
    private fun applyExemption(u: String, then: () -> Unit) {
        val off = isExempt(u)
        val s = cur.s
        if (s == null) {
            then(); return
        }
        s.settings.setUseTrackingProtection(!off)
        val e = Gecko.ublock
        if (e == null || off == uboIsOff()) {
            then(); return
        }
        uboOff = off
        val c = Gecko.runtime(this).webExtensionController
        val r = if (off) c.disable(e, WebExtensionController.EnableSource.USER)
        else c.enable(e, WebExtensionController.EnableSource.USER)
        r.accept({ ne ->
            if (ne != null) {
                Gecko.replace(ne)
                tabs.forEach { it.s?.webExtensionController?.setActionDelegate(ne, ublockBadge) }
            }
            then()
        }, { then() })
    }

    private fun toggleExemption() {
        val h = hostOf(currentUrl)
        if (h.isEmpty()) return
        val set = exempt()
        val nowOff = if (h in set) { set.remove(h); false } else { set.add(h); true }
        getSharedPreferences("app", MODE_PRIVATE).edit().putStringSet("exempt", set).apply()
        toast(if (nowOff) "$h için reklam engeli kapatıldı" else "$h için reklam engeli açıldı")
        applyExemption(currentUrl) { motor.reload() }
    }

    private fun parseBadge(s: String?): Int {
        val t = s?.trim()?.lowercase(tr) ?: return 0
        if (t.isEmpty()) return 0
        if (t.endsWith("k")) {
            val v = t.dropLast(1).replace(',', '.').toDoubleOrNull() ?: return 0
            return (v * 1000).toInt()
        }
        return t.filter { it.isDigit() }.toIntOrNull() ?: 0
    }

    private fun onUrl(t: Tab, url: String?, gesture: Boolean) {
        if (t.url != (url ?: "")) {
            t.vidCur = 0.0
            t.vidDur = 0.0
            if (gesture) t.resumeAt = 0.0
        }
        t.url = url ?: ""
        scheduleSave()
        sponsor(t)
        if (!t.priv && !(isTv && isYoutubeTv(t.url) && t.url.contains("#/watch"))) {
            History.add(this, t.url, null)
        }
        if (t === cur) {
            renderTvChrome()
            // TV'de odak adres kutusunda kalabiliyor: kullanıcı yazmıyorsa yine de güncelle.
            if (!urlBar.hasFocus() || urlBar.text.toString() == shownUrl) urlBar.setText(displayUrl(t.url))
            shownUrl = urlBar.text.toString()
            renderShield()
            renderDownloadBtn()
        }
    }

    /** Sayfaya gidilmeden önce: true dönerse gidiş durdurulur (gerekirse başka adres açılmıştır). */
    private fun intercept(t: Tab, u: String, redirect: Boolean, newWindow: Boolean): Boolean {
        Gecko.log("intercept $u redirect=$redirect new=$newWindow")
        val scheme = Uri.parse(u).scheme?.lowercase(tr) ?: ""
        if (isTv && (scheme == "http" || scheme == "https") && !newWindow) {
            val now = SystemClock.elapsedRealtime()
            val tvUrl = youtubeTvUrl(u)
            if (tvUrl != null && now > ytTvBlockedUntil) {
                if (redirect || now - ytTvLast < 2500) {
                    // YouTube TV arayüzünü vermedi: döngüye girmeden normal siteyi aç.
                    if (now - ytTvLast < 15_000) {
                        ytTvBlockedUntil = now + 600_000
                        t.m.loadUri(u)
                        return true
                    }
                } else {
                    ytTvLast = now
                    t.m.loadUri(tvUrl)
                    return true
                }
            }
        }
        if (scheme in setOf("http", "https", "about", "data", "blob", "javascript", "moz-extension", "file", "resource")) {
            if (newWindow) {
                // Yeni pencere yerine aynı sekmede aç (açılır reklam pencereleri zaten engelli).
                t.m.loadUri(u)
                return true
            }
            if ((scheme == "http" || scheme == "https") && needsSwitch(u)) {
                // Engel durumu bu site için değişiyor: önce uBlock'u aç/kapat, sonra sayfayı yükle.
                applyExemption(u) { t.m.loadUri(u) }
                return true
            }
            return false
        }
        if (scheme == "intent") {
            // "Uygulamada aç" yönlendirmeleri reklamlı uygulamalara götürmesin; varsa web adresini aç.
            try {
                val i = Intent.parseUri(u, Intent.URI_INTENT_SCHEME)
                i.getStringExtra("browser_fallback_url")?.let { t.m.loadUri(it) }
            } catch (_: Exception) {}
            return true
        }
        // tel:, mailto:, whatsapp: gibi adresleri ilgili uygulamaya ver.
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
        } catch (_: Exception) {}
        return true
    }

    private fun onStartPage(t: Tab) {
        Gecko.log("pageStart ${t.url}")
        t.pageBlocked = 0
        t.badge = 0
        sponsorVideo = ""
        if (t !== cur) return
        renderShield()
        progress.progress = 5
        progress.visibility = View.VISIBLE
    }

    private fun onProgress(t: Tab, p: Int) {
        if (t !== cur) return
        progress.progress = p
        if (p >= 100) progress.visibility = View.GONE
    }

    private fun onTitle(t: Tab, title: String?) {
        t.title = title
        if (!t.priv) History.setTitle(this, t.url, title)
    }

    private fun onFull(on: Boolean) {
        fullScreen = on
        toolbar.visibility = if (on) View.GONE else View.VISIBLE
        setFullscreenUi(on)
        renderTvChrome()
        // Tam ekranda imleç hemen çekilir ki sağ/sol videoyu sarsın; küçülünce geri gelir.
        if (isTv && cursorMode) {
            imlecDur()
            if (on) cursor.gizle() else { cursor.uyusun = false; cursor.wake(); imlecGoster() }
        }
        if (isTv) return
        if (on) {
            // Video boyutu bildirilmezse (bazı siteler) varsayılan: yatay.
            videoYonuBelli = false
            page.postDelayed({
                if (fullScreen && !videoYonuBelli) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }, 350)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /** İndirilecek dosyaları cihazın indirme uygulamasına bırakır. */
    private fun openExternal(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            toast("İndirme başka uygulamada açılıyor")
        } catch (_: Exception) {
            toast("Bu dosya indirilemiyor")
        }
    }

    private val nav = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            tabOf(session)?.let { onUrl(it, url, hasUserGesture) }
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            tabOf(session)?.canGoBack = canGoBack
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val t = tabOf(session) ?: return null
            val deny = intercept(
                t, request.uri, request.isRedirect,
                request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW,
            )
            return if (deny) GeckoResult.fromValue(AllowOrDeny.DENY) else null
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            session.loadUri(uri)
            return null
        }
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            tabOf(session)?.let { onStartPage(it) }
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            tabOf(session)?.let { onProgress(it, progress) }
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            Gecko.log("pageStop ok=$success")
            if (session === cur.s) progress.visibility = View.GONE
        }

        override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
            val t = tabOf(session) ?: return
            (t.m as? GeckoMotor)?.last = sessionState.toString()
            if (stopped) saveTabs() else scheduleSave()
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            tabOf(session)?.let { onTitle(it, title) }
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            if (session === cur.s) onFull(fullScreen)
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            openExternal(response.uri)
        }

        override fun onCloseRequest(session: GeckoSession) {
            tabOf(session)?.let { closeTab(it) }
        }

        override fun onCrash(session: GeckoSession) {
            tabOf(session)?.let { restartTab(it) }
        }

        override fun onKill(session: GeckoSession) {
            tabOf(session)?.let { restartTab(it) }
        }
    }

    private val permissions = object : PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: PermissionDelegate.ContentPermission,
        ): GeckoResult<Int>? {
            val ok = perm.permission == PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ||
                perm.permission == PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ||
                perm.permission == PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS
            return GeckoResult.fromValue(
                if (ok) PermissionDelegate.ContentPermission.VALUE_ALLOW
                else PermissionDelegate.ContentPermission.VALUE_DENY
            )
        }
    }

    /** Videonun oynat/duraklat durumu: arka planda çalma ve bildirimdeki düğmeler buradan beslenir. */
    private val media = object : MediaSession.Delegate {
        override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
            MediaService.media = mediaSession
            android.util.Log.i("BOYRAZ", "GMS acildi")
        }

        override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) {
            MediaService.ozellik[mediaSession] = features
            android.util.Log.i("BOYRAZ", "GMS ozellik $features")
            if (MediaService.media === mediaSession) MediaService.refresh(this@MainActivity)
        }

        override fun onPositionState(
            session: GeckoSession,
            mediaSession: MediaSession,
            state: MediaSession.PositionState,
        ) {
            if (MediaService.media !== mediaSession) return
            if (MediaService.konumla(state.position, state.duration, state.playbackRate)) {
                MediaService.refresh(this@MainActivity)
            }
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            android.util.Log.i("BOYRAZ", "GMS kapandi")
            SesOdagi.birak(this@MainActivity, mediaSession)
            if (MediaService.media === mediaSession) {
                MediaService.media = null
                MediaService.playing = false
                MediaService.parcaSil()
                // Ekran kapalıyken şarkı değişiyor olabilir: servis hemen kapanırsa Android yenisini başlattırmaz.
                if (stopped && !isTv) home.postDelayed({
                    if (MediaService.media == null && !MediaService.playing) MediaService.stop(this@MainActivity)
                }, 20_000)
                else MediaService.stop(this@MainActivity)
            }
            keepScreenOn(false)
            renderNowPlaying()
        }

        override fun onMetadata(
            session: GeckoSession,
            mediaSession: MediaSession,
            meta: MediaSession.Metadata,
        ) {
            MediaService.parca(meta) { MediaService.refresh(this@MainActivity) }
            if (!(isTv && stopped)) MediaService.refresh(this@MainActivity)
            renderNowPlaying()
        }

        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            val t = tabOf(session)
            playingTab = t
            MediaService.media = mediaSession
            if (arkadaYasak()) {
                try { mediaSession.pause() } catch (_: Exception) {}
                sustur(true)
                return
            }
            android.util.Log.i("BOYRAZ", "GMS caliyor")
            SesOdagi.al(this@MainActivity, mediaSession)
            // Instagram: bildirim/arka plan oynatıcısı yok; ana ekrandaysak hemen durdur.
            if (t != null && noBgPlay(t.url)) {
                if (t !== cur || home.visibility == View.VISIBLE) quiet(t)
                else keepScreenOn(true) // video izlerken ekran kararmasın
                return
            }
            MediaService.playing = true
            askNotificationPermission()
            MediaService.start(this@MainActivity)
            keepScreenOn(true)
            renderNowPlaying()
        }

        override fun onFullscreen(
            session: GeckoSession,
            mediaSession: MediaSession,
            enabled: Boolean,
            meta: MediaSession.ElementMetadata?,
        ) {
            if (isTv || session !== cur.s) return
            if (enabled) {
                videoYonuBelli = true
                val dikey = meta != null && meta.height > meta.width
                requestedOrientation = if (dikey) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }

        /** Çalan şey bitti ya da açılamadı: bildirim "çalıyor"da takılı kalmasın. */
        override fun onStop(session: GeckoSession, mediaSession: MediaSession) = onPause(session, mediaSession)

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
            SesOdagi.durdu(mediaSession)
            MediaService.playing = false
            if (!(isTv && stopped)) MediaService.refresh(this@MainActivity)
            keepScreenOn(false)
            renderNowPlaying()
        }
    }

    // ---------------------------------------------------------------- ekranlar

    private fun showHome() {
        hideKeyboard()
        if (::cur.isInitialized && noBgPlay(cur.url)) {
            quiet(cur)
            cur.m.setActive(false)
        }
        browser.visibility = View.GONE
        cursor.visibility = View.GONE
        home.visibility = View.VISIBLE
        renderNowPlaying()
        buildGrid()
        buildRecent()
        if (::cur.isInitialized) renderHomeBar()
        scheduleSave()
        if (isTv) grid.post { grid.getChildAt(0)?.requestFocus() }
    }

    private fun showBrowser() {
        if (::cur.isInitialized) wake(cur)
        home.visibility = View.GONE
        browser.visibility = View.VISIBLE
        loadPending()
        renderTvChrome()
        scheduleSave()
        page.requestFocus()
        imlecGoster()
    }

    /**
     * Site zaten bir sekmede açıksa yeniden yüklemeden oraya döner (ör. Instagram akışı yenilenmesin);
     * açık değilse sayfayı yükler.
     */
    private fun openSite(url: String) {
        val h = History.host(url)
        fun same(t: Tab) = t.url.startsWith("http") && History.host(t.url) == h
        val t = when {
            same(cur) -> cur
            else -> tabs.firstOrNull { !it.priv && same(it) } ?: tabs.firstOrNull { same(it) }
        }
        if (t == null) {
            load(url)
            return
        }
        if (t !== cur) switchTo(t)
        showBrowser()
    }

    /** YouTube Music kendi sekmesinde açılır: açık sayfanın üstüne yazmaz, çalan müzik yenilenmez. */
    private fun openMusic() {
        val t = tabs.firstOrNull { !it.priv && History.host(it.url) == "music.youtube.com" }
        if (t != null) {
            if (t !== cur) switchTo(t)
            showBrowser()
        } else {
            if (cur.priv || cur.url.startsWith("http")) {
                addTab(null)
                switchTo(tabs.last())
            }
            load(Favorites.muzik.url)
        }
        val p = getSharedPreferences("app", MODE_PRIVATE)
        // Ayrı simge yalnız telefonda sorulur; TV'de ana ekrandaki kutu yeter.
        if (!isTv && !p.getBoolean("muzikSoruldu", false)) {
            p.edit().putBoolean("muzikSoruldu", true).apply()
            if (!muzikSimgesiVar()) dialog()
                .setTitle("Boyraz Müzik simgesi")
                .setMessage("Telefonunun ana ekranına doğrudan müziği açan ayrı bir simge eklensin mi? Menüden istediğin zaman kaldırabilirsin.")
                .setPositiveButton("Ekle") { _, _ -> muzikSimgesi(true) }
                .setNegativeButton("Hayır", null)
                .show()
        }
    }

    private fun muzikSimgesiVar() = packageManager.getComponentEnabledSetting(ComponentName(this, MUZIK_SIMGE)) ==
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun muzikSimgesi(on: Boolean) {
        packageManager.setComponentEnabledSetting(
            ComponentName(this, MUZIK_SIMGE),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )
        toast(if (on) "Boyraz Müzik simgesi eklendi" else "Boyraz Müzik simgesi kaldırıldı")
    }

    private fun load(url: String) {
        hideKeyboard()
        cur.pending = null
        cur.state = null
        cur.resumeAt = 0.0
        cur.url = url
        showBrowser()
        urlBar.setText(displayUrl(url))
        shownUrl = urlBar.text.toString()
        motor.loadUri(url)
    }

    /** Yazılan ya da söylenen şeyi adrese çevirir: kutu adı, site adresi veya Google araması. */
    private fun openInput(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val fav = Favorites.match(t)
        if (fav === Favorites.muzik) { openMusic(); return }
        val url = when {
            fav != null -> fav.url
            Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(t) -> t
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> "https://www.google.com/search?q=" + URLEncoder.encode(t, "UTF-8")
        }
        load(url)
    }

    private fun displayUrl(u: String): String =
        u.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    private fun setupToolbar() {
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            if (!muzikAdimi(false)) sayfaGeri()
        }
        findViewById<ImageButton>(R.id.btnForward).setOnClickListener { motor.goForward() }
        findViewById<ImageButton>(R.id.btnHome).apply {
            setOnClickListener { if (!muzikAdimi(true)) showHome() }
            setOnLongClickListener { showHome(); true }
        }
        findViewById<ImageButton>(R.id.btnReload).setOnClickListener { motor.reload() }
        findViewById<ImageButton>(R.id.btnMic).setOnClickListener { voice() }
        tabCount.setOnClickListener { tabsDialog() }
        btnDownload.setOnClickListener { downloadDialog(currentUrl) }
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener { menuDialog() }
        shield.setOnClickListener {
            val h = hostOf(currentUrl)
            val off = isExempt(currentUrl)
            val b = AlertDialog.Builder(this, R.style.Dialog_Boyraz)
                .setTitle(if (off) "Bu sitede engel kapalı" else "Reklam engeli açık")
                .setMessage(
                    (if (off) "$h için reklam engeli kapalı. Açmak için aşağıdaki düğmeye bas.\n\n"
                    else if (isTv) "Reklamlar ve takip kodları uBlock listeleriyle engelleniyor." +
                        WebMotor.listeTarihi().let { if (it.isEmpty()) "" else " Liste tarihi: $it." } + "\n\n" +
                        "Bir sitede video ya da sayfa düzgün açılmazsa engeli sadece o site için kapatabilirsin."
                    else "uBlock Origin reklamları, Firefox izleyici koruması da takip kodlarını engelliyor.\n\n" +
                        "Bir sitede video ya da sayfa düzgün açılmazsa engeli sadece o site için kapatabilirsin.")
                )
                .setPositiveButton("Tamam", null)
            if (h.isNotEmpty()) {
                b.setNeutralButton(if (off) "Bu sitede engeli aç" else "Bu sitede engeli kapat") { _, _ ->
                    toggleExemption()
                }
            }
            val d = b.show()
            if (!isTv) {
                val yazi = d.findViewById<TextView>(android.R.id.message)
                val surum = "Motor: Firefox " + org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION.substringBefore('.') +
                    (Gecko.ublock?.metaData?.version?.let { ", uBlock $it" } ?: ", uBlock henüz kurulmadı")
                yazi?.append("\n\n" + surum)
                kalkanDurum = { if (it.isNotEmpty()) yazi?.append("\n" + it) }
                d.setOnDismissListener { kalkanDurum = null }
                motor.post(JSONObject().put("t", "vid").put("a", "durum"))
            }
        }
        urlBar.setOnEditorActionListener { v, id, ev ->
            if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                openInput(v.text.toString())
                page.requestFocus()
                true
            } else false
        }
        urlBar.setOnFocusChangeListener { _, has ->
            if (!has) urlBar.setText(displayUrl(currentUrl))
        }
    }

    private fun setupHome() {
        homeSearch.setOnEditorActionListener { v, id, ev ->
            if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                val t = v.text.toString()
                v.text = ""
                openInput(t)
                true
            } else false
        }
        findViewById<ImageButton>(R.id.homeMic).setOnClickListener { voice() }
        findViewById<ImageButton>(R.id.homePrivate).setOnClickListener { newTab(true) }
        findViewById<ImageButton>(R.id.homeMenu).setOnClickListener { menuDialog() }
        // Alt çubuk (telefonda): açık sayfaya yenilemeden dön, kaydedilenler, sekmeler, menü.
        findViewById<ImageButton>(R.id.hBack).setOnClickListener {
            if (cur.url.startsWith("http")) showBrowser()
        }
        findViewById<ImageButton>(R.id.hForward).setOnClickListener {
            if (cur.url.startsWith("http")) { showBrowser(); motor.goForward() }
        }
        findViewById<ImageButton>(R.id.hSaved).setOnClickListener { savedPages() }
        hTabs.setOnClickListener { tabsDialog() }
        findViewById<ImageButton>(R.id.hMenu).setOnClickListener { menuDialog() }
        if (isTv) layoutHomeForTv()
        nowPlaying.setOnClickListener {
            playingTab?.let { if (it !== cur && it in tabs) switchTo(it) }
            showBrowser()
        }
    }

    /** TV ana ekranı: alt çubuk yok; mikrofon, gizli sekme ve menü arama satırında. */
    private fun layoutHomeForTv() {
        findViewById<View>(R.id.homeBar).visibility = View.GONE
        findViewById<View>(R.id.homeMenu).visibility = View.VISIBLE
        val row = findViewById<LinearLayout>(R.id.searchRow)
        val box = findViewById<ViewGroup>(R.id.searchBox)
        val mic = findViewById<ImageButton>(R.id.homeMic)
        box.removeView(mic)
        mic.setBackgroundResource(R.drawable.search_bg)
        row.addView(mic, row.indexOfChild(box) + 1, LinearLayout.LayoutParams(px(48), px(48)).apply { marginStart = px(8) })
        homeSearch.setPadding(px(13), 0, px(13), 0)
        findViewById<View>(R.id.homeContent).setPadding(px(48), px(28), px(48), px(90))
        findViewById<View>(R.id.homeBottom).setPadding(px(48), 0, px(48), px(13))
        grid.setPadding(px(64), 0, px(64), 0)
    }

    private fun px(dp: Int) = (dp * d).toInt()

    private fun buildGrid() {
        grid.removeAllViews()
        val favs = Favorites.home
        grid.columnCount = favs.size
        val gap = px(if (isTv) 10 else 3)
        favs.forEachIndexed { i, f ->
            val lp = GridLayout.LayoutParams(GridLayout.spec(0), GridLayout.spec(i, 1f)).apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                setMargins(gap, gap, gap, gap)
            }
            grid.addView(tile(f), lp)
        }
    }

    private fun savedPages() {
        @Suppress("DEPRECATION")
        startActivityForResult(
            Intent(this, HistoryActivity::class.java).putExtra(HistoryActivity.EXTRA_SAVED, true),
            REQ_HISTORY,
        )
    }

    private fun toggleSaved() {
        val u = currentUrl
        if (!u.startsWith("http")) {
            toast("Önce bir sayfa aç")
            return
        }
        if (Saved.has(this, u)) {
            Saved.remove(this, u)
            toast("Kaydettiğim sayfalardan çıkarıldı")
        } else {
            Saved.add(this, u, currentTitle)
            toast("Kaydettiğim sayfalara eklendi")
        }
    }

    /** Marka renginde yuvarlak köşeli simge; telefonda altında adı, TV'de büyük kart. */
    private fun tile(f: Fav): View {
        val site = History.host(f.url)
        val google = site.startsWith("google")
        val muzik = f === Favorites.muzik
        val bg = when {
            muzik && isTv -> gradient(GradientDrawable.Orientation.TOP_BOTTOM, 0xFF7A6BFF.toInt(), 0xFF4330D6.toInt())
            muzik -> LayerDrawable(arrayOf(
                gradient(GradientDrawable.Orientation.TOP_BOTTOM, 0xFF7A6BFF.toInt(), 0xFF4330D6.toInt()),
                getDrawable(R.drawable.ic_muzik)!!.mutate().apply { setTint(0xFFFFFFFF.toInt()) },
            )).apply { setLayerInset(1, px(15), px(15), px(15), px(15)) }
            site.startsWith("youtube") -> gradient(
                GradientDrawable.Orientation.TOP_BOTTOM, 0xFFFF5A50.toInt(), 0xFFE0142B.toInt()
            )
            site.startsWith("instagram") -> if (isTv) gradient(
                GradientDrawable.Orientation.BL_TR, 0xFFC2620A.toInt(), 0xFFC4266B.toInt(), 0xFF6D33BE.toInt()
            ) else gradient(
                GradientDrawable.Orientation.BL_TR, 0xFFF59A23.toInt(), 0xFFD9307A.toInt(), 0xFF7B3FD1.toInt()
            )
            else -> gradient(GradientDrawable.Orientation.TOP_BOTTOM, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt())
        }
        val icon = TextView(this).apply {
            text = when {
                isTv -> f.title
                muzik -> ""
                site.startsWith("instagram") -> "In"
                else -> f.title.take(1)
            }
            gravity = Gravity.CENTER
            typeface = resources.getFont(R.font.inter_xbold)
            includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isTv) 26f else 28f)
            setTextColor(if (google) 0xFF1A66E8.toInt() else 0xFFFFFFFF.toInt())
            background = bg
            elevation = 4 * d
            // Parmakla basınca simge hafif koyulaşsın.
            isDuplicateParentStateEnabled = true
            foreground = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                    cornerRadius = 16 * d
                    setColor(0x26000000)
                })
                addState(intArrayOf(), ColorDrawable(0))
            }
        }
        val name = TextView(this).apply {
            text = f.title
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isTv) 15f else 13f)
            maxLines = 1
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, px(4), 0, px(4))
            isFocusable = true
            isClickable = true
            contentDescription = f.title
            setOnClickListener { if (muzik) openMusic() else openSite(f.url) }
        }
        box.addView(icon, if (isTv) LinearLayout.LayoutParams(-1, px(100)) else LinearLayout.LayoutParams(px(64), px(64)))
        box.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (isTv) 16 else 8) })
        // Sistemin gri seçim gölgesi kapalı; seçili kutunun kendi çerçevesi var.
        box.defaultFocusHighlightEnabled = false
        if (isTv) box.setOnFocusChangeListener { v, has ->
            // Kumandayla üstüne gelinen kart büyür, mavi-beyaz çerçeve alır.
            v.animate().scaleX(if (has) 1.08f else 1f).scaleY(if (has) 1.08f else 1f).setDuration(120).start()
            icon.foreground = if (has) focusRing() else null
            name.typeface = resources.getFont(if (has) R.font.inter_xbold else R.font.inter_medium)
        }
        return box
    }

    private fun gradient(dir: GradientDrawable.Orientation, vararg colors: Int) =
        GradientDrawable(dir, colors).apply { cornerRadius = 16 * d }

    private fun focusRing(): LayerDrawable {
        val blue = getColor(R.color.accent)
        val outer = GradientDrawable().apply { cornerRadius = 16 * d; setStroke(px(4), blue) }
        val inner = GradientDrawable().apply { cornerRadius = 12 * d; setStroke(px(3), 0xFFFFFFFF.toInt()) }
        return LayerDrawable(arrayOf(outer, inner)).apply { setLayerInset(1, px(4), px(4), px(4), px(4)) }
    }

    // ---------------------------------------------------------------- sayaçlar

    private fun renderShield() {
        shield.alpha = if (isExempt(currentUrl)) 0.35f else 1f
    }

    private fun renderNowPlaying() {
        val on = MediaService.playing || pagePlaying
        nowPlaying.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            val t = MediaService.title
            // İki satır: üstte videonun adı, altta durum.
            val name = if (t.length > 34) t.take(33).trimEnd() + "…" else t
            nowPlaying.text = if (name.isBlank()) "Arka planda çalıyor" else "$name\nArka planda çalıyor"
        }
    }

    // ---------------------------------------------------------------- menü ve sekmeler

    private fun dialog() = AlertDialog.Builder(this, R.style.Dialog_Boyraz)

    private class MenuRow(val icon: Int, val label: String, val value: String?, val click: () -> Unit)

    /** Menü: telefonda alttan açılan kart, TV'de sağdan açılan panel. */
    private fun menuDialog() {
        val dlg = Dialog(this, R.style.Sheet_Boyraz)
        fun pick(click: () -> Unit) { dlg.dismiss(); click() }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(16), px(16), px(16))
        }
        content.addView(TextView(this).apply {
            text = "Boyraz Tarayıcı · sürüm v" + Updater.currentCode(this@MainActivity)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(getColor(R.color.muted))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(13) })

        // Üstte dört büyük düğme.
        val saved = currentUrl.startsWith("http") && Saved.has(this, currentUrl)
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(icon: Int, label: String, click: () -> Unit) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(2), px(11), px(2), px(9))
                setBackgroundResource(R.drawable.tile_bg)
                isFocusable = true
                isClickable = true
                setOnClickListener { pick(click) }
            }
            cell.addView(iconView(icon, R.color.accent), LinearLayout.LayoutParams(px(24), px(24)))
            cell.addView(TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                maxLines = 2
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
            val first = quick.childCount == 0
            quick.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply { if (!first) marginStart = px(8) })
        }
        action(R.drawable.ic_plus, "Yeni sekme") { newTab() }
        action(R.drawable.ic_mask, "Gizli sekme") { newTab(true) }
        if (isTv) action(R.drawable.ic_tv, if (cursorMode) "Kumanda: imleç" else "Kumanda: düğme") { toggleCursorMode() }
        else action(R.drawable.ic_tv, "TV'de aç") { castToTv(currentUrl) }
        action(R.drawable.ic_bookmark, if (saved) "Kayıtlı ✓" else "Kaydet") { toggleSaved() }
        content.addView(quick, LinearLayout.LayoutParams(-1, -2))

        fun group(rows: List<MenuRow>) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.group_bg)
            }
            rows.forEachIndexed { i, r ->
                if (i > 0) box.addView(hairline(), LinearLayout.LayoutParams(-1, 1).apply { marginStart = px(48) })
                box.addView(menuRow(r) { pick(r.click) }, LinearLayout.LayoutParams(-1, px(48)))
            }
            content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(13) })
        }
        val dns = Gecko.dnsChoice(this)
        val main = mutableListOf(
            MenuRow(R.drawable.ic_tabs, "Sekmeler", tabs.size.toString()) { tabsDialog() },
            MenuRow(R.drawable.ic_reload, "Yenile", null) { motor.reload() },
            MenuRow(R.drawable.ic_mic, "Sesli ara", null) { voice() },
            MenuRow(R.drawable.ic_clock, "Geçmiş", null) { historyDialog() },
            MenuRow(R.drawable.ic_book, "Kaydettiğim sayfalar", null) { savedPages() },
            MenuRow(R.drawable.ic_folder, "İndirilenler", null) { downloadsDialog() },
        )
        if (canDownload(currentUrl)) main.add(0, MenuRow(R.drawable.ic_download, "Bunu indir (MP3 / video)", null) {
            downloadDialog(currentUrl)
        })
        group(main)
        group(
            listOfNotNull(
                MenuRow(R.drawable.ic_moon, "Uyku zamanlayıcısı",
                    if (Uyku.kalan > 0) "${Uyku.kalan} dk" else "Kapalı") { uykuDialog() },
                MenuRow(R.drawable.ic_text, "Yazı boyutu", "%" + (Gecko.fontFactor(this) * 100).toInt()) { fontDialog() },
                // TV motorunda DNS cihazın ayarından gelir.
                if (isTv) null else MenuRow(R.drawable.ic_lock, "Güvenli DNS",
                    if (dns == 0) "Kapalı" else Gecko.DNS[dns].first.substringBefore(" (")) { dnsDialog() },
                if (isTv) null else muzikSimgesiVar().let { v ->
                    MenuRow(R.drawable.ic_muzik, "Boyraz Müzik simgesi", if (v) "Açık" else "Kapalı") { muzikSimgesi(!v) }
                },
            )
        )
        group(
            listOf(
                MenuRow(R.drawable.ic_search, "Bağlantı testi", null) { netTest() },
                MenuRow(R.drawable.ic_star, "Tanıtım: neler yapabilirim?", null) { showIntro() },
            )
        )
        content.addView(TextView(this).apply {
            text = "Vazgeç"
            gravity = Gravity.CENTER
            typeface = resources.getFont(R.font.inter_xbold)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(getColor(R.color.accent))
            setBackgroundResource(R.drawable.tile_bg)
            isFocusable = true
            isClickable = true
            setOnClickListener { dlg.dismiss() }
        }, LinearLayout.LayoutParams(-1, px(48)).apply { topMargin = px(13) })

        dlg.setContentView(android.widget.ScrollView(this).apply {
            setBackgroundResource(if (isTv) R.drawable.sheet_side_bg else R.drawable.sheet_bg)
            isVerticalScrollBarEnabled = false
            addView(content)
        })
        dlg.show()
        dlg.window?.let { w ->
            if (isTv) {
                w.setGravity(Gravity.END)
                w.setLayout(px(360), ViewGroup.LayoutParams.MATCH_PARENT)
            } else {
                w.setGravity(Gravity.BOTTOM)
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                w.setWindowAnimations(android.R.style.Animation_InputMethod)
            }
        }
        if (isTv) quick.getChildAt(0)?.requestFocus()
    }

    private fun iconView(icon: Int, color: Int) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(getColor(color))
    }

    private fun hairline() = View(this).apply { setBackgroundColor(getColor(R.color.hairline)) }

    private fun menuRow(r: MenuRow, click: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(14), 0, px(10), 0)
        setBackgroundResource(R.drawable.row_bg)
        isFocusable = true
        isClickable = true
        setOnClickListener { click() }
        addView(iconView(r.icon, R.color.accent), LinearLayout.LayoutParams(px(22), px(22)))
        addView(TextView(this@MainActivity).apply {
            text = r.label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(12) })
        if (r.value != null) addView(TextView(this@MainActivity).apply {
            text = r.value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(getColor(R.color.muted))
        })
        addView(iconView(R.drawable.ic_chevron, R.color.muted), LinearLayout.LayoutParams(px(18), px(18)).apply { marginStart = px(4) })
    }

    private fun toggleCursorMode() {
        cursorMode = !cursorMode
        getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("imlec", cursorMode).apply()
        imlecGoster()
        motor.reload()
        toast(if (cursorMode) "İmleç açık: ok tuşlarına bas, düğmelere kendi gider; basılı tutunca kayar" else "Düğme modu: ok tuşlarıyla gez, OK ile seç")
    }

    private fun tabsDialog() {
        val p = (8 * d).toInt()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p * 2, p, p * 2, 0)
        }
        val dlg = dialog()
            .setTitle("Açık sekmeler")
            .setView(android.widget.ScrollView(this).apply { addView(list) })
            .setPositiveButton("Yeni sekme") { _, _ -> newTab() }
            .setNeutralButton("Gizli sekme") { _, _ -> newTab(true) }
            .setNegativeButton("Kapat", null)
            .create()
        fun fill() {
            list.removeAllViews()
            tabs.forEach { t ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val here = t === cur
                val name = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(p * 2, p + p / 2, p * 2, p + p / 2)
                    // Şu an açık olan sekme dolu mavi kutu, diğerleri cam.
                    setBackgroundResource(if (here) R.drawable.tile_bg_accent else R.drawable.tile_bg)
                    isFocusable = true
                    isClickable = true
                    setOnClickListener {
                        dlg.dismiss()
                        switchTo(t)
                        if (t.url.startsWith("http")) showBrowser() else showHome()
                    }
                }
                val tags = listOfNotNull(if (here) "● ŞU AN BURADASIN" else null, if (t.priv) "🕶 GİZLİ" else null)
                if (tags.isNotEmpty()) name.addView(TextView(this).apply {
                    text = tags.joinToString("  ·  ")
                    typeface = resources.getFont(R.font.inter_xbold)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    letterSpacing = 0.06f
                    setTextColor(if (here) 0xFFFFFFFF.toInt() else getColor(R.color.accent_soft))
                    setPadding(0, 0, 0, p / 2)
                })
                name.addView(TextView(this).apply {
                    text = t.title?.takeIf { it.isNotBlank() }
                        ?: if (t.url.startsWith("http")) History.host(t.url) else "Boş sekme"
                    if (here) {
                        typeface = resources.getFont(R.font.inter_xbold)
                        setTextColor(0xFFFFFFFF.toInt())
                    }
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                if (t.url.startsWith("http")) name.addView(TextView(this).apply {
                    text = History.host(t.url)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(if (here) 0xDDFFFFFF.toInt() else getColor(R.color.muted))
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, p / 4, 0, 0)
                })
                val close = TextView(this).apply {
                    text = "✕"
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    setBackgroundResource(R.drawable.btn_plain)
                    contentDescription = "Sekmeyi kapat"
                    isFocusable = true
                    isClickable = true
                    setOnClickListener {
                        closeTab(t)
                        fill()
                    }
                }
                row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(close, LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
                    marginStart = p
                })
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = p })
            }
        }
        fill()
        dlg.show()
        // Açık sekmeye kaydır ve (TV'de) odağı ona ver.
        list.post {
            val row = list.getChildAt(tabs.indexOf(cur)) as? ViewGroup ?: return@post
            (list.parent as? android.widget.ScrollView)?.smoothScrollTo(0, row.top)
            if (isTv) row.getChildAt(0)?.requestFocus()
        }
    }

    private fun historyDialog() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(this, HistoryActivity::class.java), REQ_HISTORY)
    }

    private fun netTest() {
        val wait = dialog().setTitle("Bağlantı testi").setMessage("Test ediliyor… (en fazla 1 dakika)")
            .setNegativeButton("Kapat", null).show()
        Thread {
            val r = try { NetTest.run() } catch (e: Throwable) { "Test çalışmadı: ${e.message}" }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                wait.dismiss()
                dialog().setTitle("Bağlantı testi sonucu")
                    .setMessage(r + (if (isTv) "" else "\n\nGüvenli DNS: " + Gecko.DNS[Gecko.dnsChoice(this)].first) +
                        "\nSürüm: v" + Updater.currentCode(this))
                    .setPositiveButton("Tamam", null).show()
            }
        }.start()
    }

    private fun dnsDialog() {
        dialog()
            .setTitle("Güvenli DNS")
            .setSingleChoiceItems(Gecko.DNS.map { it.first }.toTypedArray(), Gecko.dnsChoice(this)) { dlg, i ->
                Gecko.setDns(this, i)
                dlg.dismiss()
                toast(if (i == 0) "Güvenli DNS kapatıldı" else "Güvenli DNS açıldı: " + Gecko.DNS[i].first)
                if (currentUrl.startsWith("http")) motor.reload()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun fontDialog() {
        val steps = Gecko.FONT_STEPS
        val now = Gecko.fontFactor(this)
        val sel = steps.indexOfFirst { kotlin.math.abs(it - now) < 0.01f }
        val labels = steps.map { "%" + (it * 100).toInt() + if (it == 1f) " (normal)" else "" }.toTypedArray()
        dialog()
            .setTitle("Sayfa yazı boyutu")
            .setSingleChoiceItems(labels, sel) { dlg, i ->
                Gecko.setFontFactor(this, steps[i])
                tabs.forEach { (it.m as? WebMotor)?.fontChanged() }
                if (!isTv && currentUrl.startsWith("http")) motor.reload()
                dlg.dismiss()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    /** Ana ekrandaki "Son girdiklerin": telefonda gruplu liste, TV'de yan yana üç kart. */
    private fun buildRecent() {
        recent.removeAllViews()
        // Gizli sekmede eski gezintiler gösterilmez.
        val sites = if (::cur.isInitialized && cur.priv) emptyList()
        else History.recentSites(this, if (isTv) 3 else 5)
        val show = if (sites.isEmpty()) View.GONE else View.VISIBLE
        recentTitle.visibility = show
        recent.visibility = show
        if (sites.isEmpty()) return
        if (isTv) {
            recent.orientation = LinearLayout.HORIZONTAL
            recent.background = null
            for (i in 0 until 3) {
                val v = sites.getOrNull(i)
                val card = if (v == null) View(this) else recentRow(v).apply {
                    setBackgroundResource(R.drawable.tile_bg)
                }
                recent.addView(card, LinearLayout.LayoutParams(0, px(64), 1f).apply { if (i > 0) marginStart = px(16) })
            }
            return
        }
        recent.orientation = LinearLayout.VERTICAL
        recent.setBackgroundResource(R.drawable.group_bg)
        sites.forEach { v ->
            recent.addView(recentRow(v), LinearLayout.LayoutParams(-1, px(56)))
            recent.addView(hairline(), LinearLayout.LayoutParams(-1, 1).apply { marginStart = px(60) })
        }
        recent.addView(TextView(this).apply {
            text = "Tüm geçmiş"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(getColor(R.color.accent))
            setBackgroundResource(R.drawable.row_bg)
            isFocusable = true
            isClickable = true
            setOnClickListener { historyDialog() }
        }, LinearLayout.LayoutParams(-1, px(48)))
    }

    private fun recentRow(v: Visit): View {
        val site = History.host(v.url)
        val palette = intArrayOf(
            0xFF5B6CFF.toInt(), 0xFFE5487A.toInt(), 0xFF22B59A.toInt(),
            0xFFF2A33A.toInt(), 0xFF8E5BFF.toInt(), 0xFF2F9BEA.toInt(),
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14), 0, px(10), 0)
            setBackgroundResource(R.drawable.row_bg)
            isFocusable = true
            isClickable = true
            setOnClickListener { openSite(v.url) }
        }
        row.addView(TextView(this).apply {
            text = site.take(1).uppercase(tr)
            gravity = Gravity.CENTER
            typeface = resources.getFont(R.font.inter_xbold)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply {
                cornerRadius = 9 * d
                setColor(palette[Math.floorMod(site.hashCode(), palette.size)])
            }
        }, LinearLayout.LayoutParams(px(34), px(34)))
        val text = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        text.addView(TextView(this).apply {
            this.text = History.cleanTitle(v)
            typeface = resources.getFont(R.font.inter_xbold)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        text.addView(TextView(this).apply {
            this.text = site
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(getColor(R.color.muted))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(12) })
        if (!isTv) row.addView(iconView(R.drawable.ic_chevron, R.color.muted), LinearLayout.LayoutParams(px(18), px(18)))
        return row
    }

    // ---------------------------------------------------------------- YouTube indirme

    private var pendingJob: YtDl.Job? = null

    private fun canDownload(url: String) = YtDl.isVideoPage(url) || InstaDl.isPostPage(url)

    private fun downloadDialog(url: String) {
        if (!canDownload(url)) {
            toast("Önce bir YouTube videosu ya da Instagram gönderisi aç")
            return
        }
        val wait = dialog()
            .setTitle("İndir")
            .setMessage("Video bilgileri alınıyor…")
            .setNegativeButton("Vazgeç", null)
            .show()
        if (InstaDl.isPostPage(url)) {
            if (isTv) {
                wait.dismiss()
                toast("Instagram'dan indirme telefonda çalışır")
                return
            }
            if ((cur.m as? GeckoMotor)?.port == null) {
                wait.dismiss()
                toast("Sayfa daha yükleniyor, birazdan tekrar dene")
                return
            }
            val done = { o: JSONObject ->
                val r = try { Result.success(InstaDl.options(o)) } catch (e: Throwable) { Result.failure(e) }
                showOptions(wait, r, false)
            }
            igWaiting = done
            page.postDelayed({
                if (igWaiting === done) {
                    igWaiting = null
                    showOptions(wait, Result.failure(IllegalStateException("Instagram yanıt vermedi")), false)
                }
            }, 25_000)
            if (!cur.m.post(JSONObject().put("t", "ig"))) {
                igWaiting = null
                showOptions(wait, Result.failure(IllegalStateException("Instagram yanıt vermedi")), false)
            }
            return
        }
        Thread {
            val r = try { Result.success(YtDl.options(url)) } catch (e: Throwable) { Result.failure(e) }
            runOnUiThread { showOptions(wait, r, true) }
        }.start()
    }

    private fun showOptions(wait: AlertDialog, r: Result<YtDl.Options>, yt: Boolean) {
        if (!wait.isShowing || isFinishing) return
        wait.dismiss()
        r.onSuccess { o ->
            dialog()
                .setTitle(o.title)
                .setItems(o.jobs.map { it.label }.toTypedArray()) { _, i -> startDownload(o.jobs[i]) }
                .setNegativeButton("Vazgeç", null)
                .show()
        }.onFailure { e ->
            val why = if (yt) "YouTube sistemini değiştirmiş olabilir; uygulama güncellenince düzelir."
            else "Instagram'a giriş yapmış olman gerekebilir. Gönderiyi açıp sayfa tam yüklenince tekrar dene."
            dialog()
                .setTitle("İndirilemiyor")
                .setMessage((e.message ?: e.javaClass.simpleName) + "\n\n" + why)
                .setPositiveButton("Tamam", null)
                .show()
        }
    }

    private fun startDownload(job: YtDl.Job) {
        if (Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingJob = job
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE)
            return
        }
        askNotificationPermission()
        DownloadService.enqueue(this, job)
        toast("İndirme başladı · bildirimden takip edebilirsin")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) {
            val j = pendingJob
            pendingJob = null
            if (j != null && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startDownload(j)
            else if (j != null) toast("Kaydetmek için depolama izni gerekiyor")
        }
    }

    private fun downloadsDialog() {
        val list = Downloads.load(this)
        if (list.isEmpty()) {
            toast("Henüz indirilen bir şey yok")
            return
        }
        val labels = list.map {
            val k = when (it.kind) { "mp3" -> "MP3"; "photo" -> "Fotoğraf"; else -> "Video" }
            when (it.status) {
                "ok" -> "✓ ${it.title}\n$k · açmak için dokun"
                "run" -> "↓ ${it.title}\n$k · %${it.pct}"
                "wait" -> "… ${it.title}\n$k · sırada"
                else -> "✕ ${it.title}\n$k · ${it.err.take(80)}"
            }
        }.toTypedArray()
        dialog()
            .setTitle("İndirilenler")
            .setItems(labels) { _, i ->
                val it = list[i]
                if (it.status == "ok" && it.uri.isNotEmpty()) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(it.uri), it.mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (e: Exception) {
                        toast("Bu dosyayı açacak uygulama yok")
                    }
                }
            }
            .setNeutralButton("Listeyi temizle") { _, _ -> Downloads.clearFinished(this) }
            .setNegativeButton("Kapat", null)
            .show()
    }

    // ---------------------------------------------------------------- telefondan TV'ye

    /** Telefonda: bu sayfayı evdeki TV'de açar. */
    private fun castToTv(url: String) {
        if (!url.startsWith("http")) {
            toast("Önce bir sayfa aç")
            return
        }
        toast("TV aranıyor…")
        Cast.findTvs(this) { list ->
            when (list.size) {
                0 -> dialog()
                    .setTitle("TV bulunamadı")
                    .setMessage("TV'de Boyraz Tarayıcı açık olmalı ve telefonla aynı Wi-Fi ağına bağlı olmalı.")
                    .setPositiveButton("Tamam", null)
                    .show()
                1 -> sendToTv(list[0], url)
                else -> dialog()
                    .setTitle("Hangi TV?")
                    .setItems(list.map { it.name }.toTypedArray()) { _, i -> sendToTv(list[i], url) }
                    .show()
            }
        }
    }

    private fun sendToTv(tv: Cast.Tv, url: String) {
        Cast.send(tv, url) { ok -> toast(if (ok) "TV'de açıldı" else "TV'ye gönderilemedi, tekrar dene") }
    }

    /** TV'de: telefondan gelen adresi yeni sekmede açar. */
    private fun openFromPhone(url: String) {
        val t = addTab(null)
        switchTo(t)
        load(url)
        toast("Telefondan geldi")
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- tanıtım

    private var closeIntro: (() -> Unit)? = null

    private data class Slide(val icon: Int, val title: String, val text: String)

    private fun showIntro() {
        val slides = listOf(
            Slide(R.drawable.ic_shield, "Reklamsız internet",
                "Boyraz Tarayıcı, " + (if (isTv) "uBlock listeleriyle" else "Firefox motoru ve içindeki uBlock Origin ile") +
                    " reklamları, açılır pencereleri " +
                    "ve sizi takip eden kodları sayfa açılmadan engeller. \"Çerezleri kabul et\" pencereleri de çıkmaz."),
            Slide(R.drawable.ic_play, if (isTv) "Video kaldığı yerde bekler" else "Video ve müzik arkada çalsın",
                (if (isTv) "Uygulamadan çıkınca video durur, dönünce kaldığı yerden devam eder. "
                else "Uygulamadan çıksanız da ekran kapansa da ses devam eder. Bildirimden durdurup başlatabilirsiniz. ") +
                    "YouTube'daki sponsor kısımları atlanır; videoyu adres çubuğundaki İndir düğmesiyle MP3 ya da video olarak kaydedebilirsiniz."),
            Slide(R.drawable.ic_mic, "Konuşarak arayın",
                "Mikrofon düğmesine basıp ne açmak istediğinizi söyleyin: \"YouTube\", \"hava durumu\" ya da " +
                    "herhangi bir soru. TV'de kumandanın mikrofon tuşu da çalışır."),
            Slide(R.drawable.ic_home, if (isTv) "Telefondan TV'ye" else "Sekmeler, geçmiş, TV'ye gönder",
                (if (isTv) "Telefonda bulduğunuz videoyu, telefondaki Boyraz Tarayıcı'dan ya da YouTube'un \"Paylaş\" " +
                    "düğmesinden \"TV'de aç\"ı seçerek bu TV'de açabilirsiniz. "
                else "Menüden \"TV'de aç\" ile sayfayı evdeki TV'ye gönderin; YouTube'un \"Paylaş\" listesinde de vardır. ") +
                    "Birden çok sekme açık kalır, geçmiş ana ekranda durur, yazı boyutunu menüden büyütebilirsiniz."),
        )
        val root = window.decorView as ViewGroup
        val p = (24 * d).toInt()
        val overlay = android.widget.FrameLayout(this).apply {
            setBackgroundResource(R.drawable.home_bg)
            isClickable = true
            isFocusable = false
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.glass_card)
            setPadding(p + p / 3, p + p / 3, p + p / 3, p)
        }
        val icon = android.widget.ImageView(this).apply {
            setBackgroundResource(R.drawable.icon_circle)
            val ip = (16 * d).toInt()
            setPadding(ip, ip, ip, ip)
        }
        val title = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = resources.getFont(R.font.inter_xbold)
        }
        val body = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setLineSpacing(0f, 1.3f)
            setTextColor(getColor(R.color.muted))
        }
        val dots = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(getColor(R.color.accent_soft))
            letterSpacing = 0.3f
        }
        val skip = TextView(this).apply {
            text = "Atla"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(getColor(R.color.muted))
            setBackgroundResource(R.drawable.btn_plain)
            setPadding(p, (12 * d).toInt(), p, (12 * d).toInt())
            isFocusable = true
            isClickable = true
        }
        val next = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = resources.getFont(R.font.inter_xbold)
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.btn_yellow)
            setPadding(p + p / 2, (13 * d).toInt(), p + p / 2, (13 * d).toInt())
            isFocusable = true
            isClickable = true
        }
        var i = 0
        fun close() {
            getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("introSeen", true).apply()
            root.removeView(overlay)
            closeIntro = null
            (home as ViewGroup).descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            browser.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            if (isTv && home.visibility == View.VISIBLE) grid.post { grid.getChildAt(0)?.requestFocus() }
            imlecGoster()
        }
        fun render() {
            val sl = slides[i]
            icon.setImageResource(sl.icon)
            icon.imageTintList = if (sl.icon == R.drawable.ic_shield) null else ColorStateList.valueOf(0xFFFFFFFF.toInt())
            title.text = sl.title
            body.text = sl.text
            dots.text = slides.indices.joinToString(" ") { if (it == i) "●" else "○" }
            next.text = if (i == slides.size - 1) "Başla" else "İleri"
        }
        next.setOnClickListener { if (i < slides.size - 1) { i++; render() } else close() }
        skip.setOnClickListener { close() }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bottom.addView(dots, LinearLayout.LayoutParams(0, -2, 1f))
        bottom.addView(skip)
        bottom.addView(next, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (10 * d).toInt() })
        val iconSize = (76 * d).toInt()
        card.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize))
        card.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = p })
        card.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (12 * d).toInt() })
        card.addView(bottom, LinearLayout.LayoutParams(-1, -2).apply { topMargin = p + p / 2 })
        val w = min(resources.displayMetrics.widthPixels - 2 * p, (560 * d).toInt())
        overlay.addView(card, android.widget.FrameLayout.LayoutParams(w, -2, Gravity.CENTER))
        if (closeIntro != null) return
        root.addView(overlay, ViewGroup.LayoutParams(-1, -1))
        closeIntro = { close() }
        // Arkadaki ekrana kumandayla odak kaçmasın.
        (home as ViewGroup).descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        browser.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        cursor.visibility = View.GONE
        render()
        next.requestFocus()
    }

    // ---------------------------------------------------------------- sesli arama

    private fun voice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Ne açmak istersin?")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_VOICE)
        } catch (e: ActivityNotFoundException) {
            toast("Bu cihazda sesli arama yok (Google uygulaması gerekli)")
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_HISTORY) {
            if (resultCode == RESULT_OK) {
                val url = data?.getStringExtra(HistoryActivity.EXTRA_URL) ?: return
                val mode = data!!.getStringExtra(HistoryActivity.EXTRA_MODE)
                when (mode) {
                    "new", "priv" -> {
                        addTab(null, mode == "priv")
                        switchTo(tabs.last())
                        load(url)
                    }
                    else -> load(url)
                }
            }
            if (home.visibility == View.VISIBLE) buildRecent()
            return
        }
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) openInput(text)
        }
    }

    // ---------------------------------------------------------------- TV kumandası

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        updateWall?.let { wall ->
            // Odak arkadaki sayfada kaldıysa tuşlar oraya gitmesin, pencerenin düğmelerine gelsin.
            if (down && k != KeyEvent.KEYCODE_BACK && wall.findFocus() == null && wall.requestFocus()) return true
            // Geri tuşu "Sonra" gibi: pencereyi kapatır.
            if (k == KeyEvent.KEYCODE_BACK) {
                if (e.action == KeyEvent.ACTION_UP) {
                    wallLater = wallTag
                    closeUpdateWall()
                }
                return true
            }
            return super.dispatchKeyEvent(e)
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            if (isTv && closeIntro == null && browser.visibility == View.VISIBLE) {
                if (down) {
                    if (e.repeatCount == 0) {
                        backWasLong = false
                        val r = Runnable { backWasLong = true; showHome() }
                        backLong = r
                        home.postDelayed(r, 700)
                    }
                    return true
                }
                backLong?.let { home.removeCallbacks(it) }
                backLong = null
                if (backWasLong) { backWasLong = false; return true }
                if (e.isCanceled) return true
                if (isYoutubeTv(currentUrl) && !fullScreen && !toolbar.hasFocus()) {
                    pageKey(KeyEvent.KEYCODE_ESCAPE)
                } else onBack()
                return true
            }
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) {
                if (backWasLong) { backWasLong = false; return true }
                val c = closeIntro
                if (c != null) c() else onBack()
            }
            return true
        }
        if (closeIntro != null) return super.dispatchKeyEvent(e)
        if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY ||
            k == KeyEvent.KEYCODE_MEDIA_PAUSE
        ) {
            if (down && e.repeatCount == 0) {
                val m = MediaService.media
                when {
                    m == null -> when {
                        isTv -> toggleVideo()
                        k == KeyEvent.KEYCODE_MEDIA_PLAY -> sayfaCal(true)
                        k == KeyEvent.KEYCODE_MEDIA_PAUSE -> sayfaCal(false)
                        else -> sayfaCal(!pagePlaying)
                    }
                    k == KeyEvent.KEYCODE_MEDIA_PLAY -> m.play()
                    k == KeyEvent.KEYCODE_MEDIA_PAUSE -> m.pause()
                    MediaService.playing -> m.pause()
                    else -> m.play()
                }
            }
            return true
        }
        if (isTv && browser.visibility == View.VISIBLE) {
            if (toolbar.hasFocus()) {
                if (k == KeyEvent.KEYCODE_DPAD_DOWN && (!urlBar.hasFocus() || !imeShown())) {
                    if (down) { hideKeyboard(); page.requestFocus(); imlecGoster() }
                    return true
                }
                return super.dispatchKeyEvent(e)
            }
            // Düğme gezinmesi (varsayılan) ve YouTube TV: tuşlar doğrudan sayfaya gider.
            val leanback = isYoutubeTv(currentUrl)
            if (leanback || !cursorMode) {
                when (k) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        sendToPage(e, k)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                        sendToPage(e, KeyEvent.KEYCODE_ENTER)
                        return true
                    }
                }
            }
            // Kumandadaki ileri/geri sar tuşları her zaman videoyu sarar.
            when (k) {
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
                KeyEvent.KEYCODE_MEDIA_NEXT -> { if (down) seekVideo(10); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (down) seekVideo(-10); return true }
            }
            // Tam ekranda imleç gizliyken: sol/sağ = geri/ileri sar, OK = durdur/oynat, yukarı/aşağı = imleç geri gelir.
            if (fullScreen && cursor.faded()) {
                when (k) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (down && e.repeatCount % 4 == 0) {
                            seekVideo(if (k == KeyEvent.KEYCODE_DPAD_RIGHT) 10 else -10)
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                        if (down && e.repeatCount == 0) okBasildi = false
                        if (e.action == KeyEvent.ACTION_UP) toggleVideo()
                        return true
                    }
                }
            }
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) { if (e.repeatCount == 0) imlecBasla(k) } else imlecBirak(k)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                    if (down && e.repeatCount == 0) { okBasildi = true; cursor.setPressed2(true) }
                    // Basış başka ekranda başladıysa (ör. ana ekrandaki kutu) bırakılışı sayfaya tıklama sayılmaz.
                    if (e.action == KeyEvent.ACTION_UP) {
                        cursor.setPressed2(false)
                        if (okBasildi) clickAtCursor()
                        okBasildi = false
                    }
                    return true
                }
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (down) scrollPage(1)
                    return true
                }
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (down) scrollPage(-1)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    /** Kumanda tuşunu sayfaya (web'e) iletir. */
    private var okAt = -5000L // kumandada OK'a son basış

    private fun sendToPage(e: KeyEvent, code: Int) {
        if (code == KeyEvent.KEYCODE_ENTER) okAt = SystemClock.elapsedRealtime()
        val v = page
        if (!v.hasFocus()) v.requestFocus()
        v.dispatchKeyEvent(
            KeyEvent(e.downTime, e.eventTime, e.action, code, e.repeatCount, e.metaState)
        )
    }

    private fun pageKey(code: Int) {
        val t = SystemClock.uptimeMillis()
        sendToPage(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0), code)
        sendToPage(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0), code)
    }

    // ---------------------------------------------------------------- YouTube TV arayüzü

    private fun isYoutubeTv(url: String): Boolean {
        val u = try { Uri.parse(url) } catch (_: Exception) { return false }
        val h = u.host?.lowercase() ?: return false
        return (h == "youtube.com" || h == "www.youtube.com") && (u.path ?: "").startsWith("/tv")
    }

    /** TV'de normal YouTube adresini, kumandayla kullanılan TV arayüzündeki karşılığına çevirir. */
    private fun youtubeTvUrl(url: String): String? {
        val u = try { Uri.parse(url) } catch (_: Exception) { return null }
        val h = u.host?.lowercase() ?: return null
        val base = "https://www.youtube.com/tv"
        if (h == "youtu.be") return u.lastPathSegment?.let { "$base#/watch?v=" + Uri.encode(it) } ?: base
        if (h != "youtube.com" && h != "www.youtube.com" && h != "m.youtube.com") return null
        val path = u.path ?: ""
        if (path.startsWith("/tv")) return null
        val v = when {
            path == "/watch" -> u.getQueryParameter("v")
            path.startsWith("/shorts/") || path.startsWith("/live/") -> u.pathSegments.getOrNull(1)
            else -> null
        }
        return if (v != null) "$base#/watch?v=" + Uri.encode(v) else base
    }

    private fun onBack() {
        when {
            fullScreen -> motor.exitFullScreen()
            browser.visibility == View.VISIBLE && toolbar.hasFocus() -> {
                hideKeyboard()
                urlBar.setText(displayUrl(currentUrl))
                page.requestFocus()
                imlecGoster()
            }
            browser.visibility == View.VISIBLE -> if (!muzikAdimi(false)) sayfaGeri()
            // Ana ekrandayken geri: açık sayfaya (yenilemeden) dön.
            cur.url.startsWith("http") -> showBrowser()
            // Kapatmak yerine arkaya al: video sesi çalmaya devam edebilsin.
            else -> moveTaskToBack(true)
        }
    }

    private fun sayfaGeri() {
        if (canGoBack) motor.goBack() else showHome()
    }

    private var muzikNo = 0
    private var muzikBekleyen: Runnable? = null

    /**
     * YouTube Music'te geri/ev tuşu: sayfadaki yardımcı bir adım döner (menü → liste → şarkı ekranı → önceki sayfa → ana sayfa).
     * Music'in ana sayfasındaysa [muzikYanit] Boyraz'ın ana ekranını açar. Sayfa yanıt vermezse eski davranış sürer.
     */
    private fun muzikAdimi(ev: Boolean): Boolean {
        if (hostOf(cur.url) != "music.youtube.com") return false
        muzikBekleyen?.let { window.decorView.removeCallbacks(it) }
        muzikBekleyen = null
        if (!cur.m.post(JSONObject().put("t", "muzik").put("ev", ev).put("no", ++muzikNo))) return false
        val t = cur
        val yanitYok = Runnable {
            muzikBekleyen = null
            if (t === cur && browser.visibility == View.VISIBLE) { if (ev) showHome() else sayfaGeri() }
        }
        muzikBekleyen = yanitYok
        window.decorView.postDelayed(yanitYok, if (isTv) 1500L else 800L)
        return true
    }

    private fun muzikYanit(t: Tab?, o: JSONObject) {
        val b = muzikBekleyen
        if (b == null || o.optInt("no") != muzikNo) return
        window.decorView.removeCallbacks(b)
        muzikBekleyen = null
        if (!o.optBoolean("ok") && t === cur && browser.visibility == View.VISIBLE) showHome()
    }

    /** Sayfanın imleç katmanına göre konumu. */
    private fun pageRect(): Rect {
        val v = page
        val a = IntArray(2)
        val b = IntArray(2)
        v.getLocationInWindow(a)
        cursor.getLocationInWindow(b)
        val l = a[0] - b[0]
        val t = a[1] - b[1]
        return Rect(l, t, l + v.width, t + v.height)
    }

    // Kısa basış: o yöndeki en yakın düğmenin üstüne atlar (yeri sayfa söyler).
    // Basılı tutma: imleç giderek hızlanarak kayar, bırakınca en yakın düğmeye oturur; kenarda sayfa kayar.
    private var okBasildi = false
    private var yonTusu = 0
    private var kayiyor = false
    private var kayBasi = 0L
    private var kayAni = 0L
    private var hoverAni = 0L
    private var kaydirmaAni = 0L
    private var hedefNo = 0
    private var hedefBekle: Runnable? = null

    private fun imlecGoster() {
        val acik = isTv && cursorMode && browser.visibility == View.VISIBLE && !isYoutubeTv(currentUrl) &&
            !toolbar.hasFocus() && closeIntro == null
        if (!acik) { imlecDur(); cursor.visibility = View.GONE; return }
        if (cursor.visibility == View.VISIBLE) return
        cursor.visibility = View.VISIBLE
        cursor.post { cursor.centerIfUnset(); cursor.wake() }
    }

    private fun imlecBasla(k: Int) {
        cursor.visibility = View.VISIBLE
        cursor.centerIfUnset()
        cursor.wake()
        yonTusu = k
        kayiyor = false
        cursor.removeCallbacks(kayBaslat)
        cursor.postDelayed(kayBaslat, 230)
        hedefSor(k)
    }

    private fun imlecBirak(k: Int) {
        if (k != yonTusu) return
        val kaydi = kayiyor
        imlecDur()
        if (kaydi) hedefSor(0)
    }

    private fun imlecDur() {
        yonTusu = 0
        cursor.removeCallbacks(kayBaslat)
        cursor.removeCallbacks(kayKare)
        if (kayiyor) sayfaKaydir(0f, 0f, true)
        kayiyor = false
    }

    /** Sayfaya sorar: bu yönde (0 = çevrede) basılacak ne var? Yanıt [hedefGeldi]'ye gelir. */
    private fun hedefSor(k: Int) {
        // Hızlı art arda basış: önceki yanıt gelmeden basılan tuş kaybolmaz, sıraya girer.
        if (k != 0 && hedefBekle != null) { siradaki = k; return }
        siradaki = 0
        hedefBekle?.let { cursor.removeCallbacks(it) }
        hedefBekle = null
        val r = pageRect()
        val no = ++hedefNo
        val o = JSONObject().put("t", "hedef").put("no", no)
            .put("x", (cursor.hx - r.left).toDouble()).put("y", (cursor.hy - r.top).toDouble()).put("r", (56 * d).toDouble())
            .put("dir", when (k) {
                KeyEvent.KEYCODE_DPAD_UP -> "up"
                KeyEvent.KEYCODE_DPAD_DOWN -> "down"
                KeyEvent.KEYCODE_DPAD_LEFT -> "left"
                KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
                else -> ""
            })
        val soruldu = cur.s == null && motor.post(o)
        if (k == 0) return
        // Sayfa yanıt vermezse (açılıyor, donmuş) imleç yine de kımıldar.
        val b = Runnable { hedefBekle = null; hedefNo++; adimAt(k); sonrakiAdim() }
        hedefTusu = k
        hedefBekle = b
        cursor.postDelayed(b, if (soruldu) 1300L else 0L)
    }

    private var hedefTusu = 0
    private var siradaki = 0

    private fun sonrakiAdim() {
        val k = siradaki
        siradaki = 0
        if (k != 0 && !kayiyor && cursor.visibility == View.VISIBLE) hedefSor(k)
    }

    private fun hedefGeldi(o: JSONObject) {
        if (o.optInt("no") != hedefNo || !cursorMode) return
        val soru = hedefBekle
        soru?.let { cursor.removeCallbacks(it) }
        hedefBekle = null
        hedefNo++
        if (kayiyor) return
        when {
            o.optBoolean("cubuk") -> {
                imlecDur()
                if (toolbar.visibility == View.VISIBLE) {
                    findViewById<View>(R.id.btnHome).requestFocus()
                    imlecGoster()
                }
            }
            o.has("x") -> {
                val r = pageRect()
                imlecGit(r.left + o.optDouble("x").toFloat(), r.top + o.optDouble("y").toFloat())
            }
            o.optBoolean("serbest") && soru != null -> adimAt(hedefTusu, if (o.optBoolean("ince")) 34f else 90f)
            else -> hoverAtCursor()
        }
        sonrakiAdim()
    }

    private fun adimAt(k: Int, adim: Float = 90f) {
        if (kayiyor) return
        val a = adim * d
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> imlecGit(cursor.hx, cursor.hy - a)
            KeyEvent.KEYCODE_DPAD_DOWN -> imlecGit(cursor.hx, cursor.hy + a)
            KeyEvent.KEYCODE_DPAD_LEFT -> imlecGit(cursor.hx - a, cursor.hy)
            KeyEvent.KEYCODE_DPAD_RIGHT -> imlecGit(cursor.hx + a, cursor.hy)
        }
    }

    private fun imlecGit(x: Float, y: Float) {
        val r = pageRect()
        cursor.glide(
            x.coerceIn(r.left + 1f, max(r.left + 1f, r.right - 2f)),
            y.coerceIn(r.top + 1f, max(r.top + 1f, r.bottom - 2f)),
        ) { hoverAtCursor() }
    }

    private val kayBaslat = Runnable {
        if (yonTusu == 0) return@Runnable
        hedefBekle?.let { cursor.removeCallbacks(it) }
        hedefBekle = null
        siradaki = 0
        kayiyor = true
        kayBasi = SystemClock.uptimeMillis()
        kayAni = kayBasi
        kaydirmaAni = 0L
        cursor.durdur()
        cursor.postOnAnimation(kayKare)
    }

    private val kayKare = object : Runnable {
        override fun run() {
            if (!kayiyor || yonTusu == 0) return
            if (!hasWindowFocus() || cursor.visibility != View.VISIBLE) { imlecDur(); return }
            val t = SystemClock.uptimeMillis()
            // Saniyede 550'den 1700 birime: ekranın bir ucundan ötekine bir saniyeden kısa.
            val hiz = (550f + 1150f * min(1f, (t - kayBasi) / 600f)) * d
            val a = hiz * min(50L, t - kayAni) / 1000f
            kayAni = t
            val r = pageRect()
            val dx = when (yonTusu) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0 }
            val dy = when (yonTusu) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
            val sag = r.right - 2f
            val alt = r.bottom - 2f
            val x = cursor.cx + dx * a
            val y = cursor.cy + dy * a
            val kenar = (dx < 0 && x <= r.left + 1) || (dx > 0 && x >= sag) || (dy < 0 && y <= r.top + 1) || (dy > 0 && y >= alt)
            cursor.place(x.coerceIn(r.left + 1f, max(r.left + 1f, sag)), y.coerceIn(r.top + 1f, max(r.top + 1f, alt)))
            if (kenar) sayfaKaydir(dx * hiz * 0.9f, dy * hiz * 0.9f, false)
            if (t - hoverAni > 60) { hoverAni = t; hoverAtCursor() }
            cursor.postOnAnimation(this)
        }
    }

    /** Kenardayken sayfayı akıtır; sayfa hareketi kendisi sürdürür, burada yalnızca tazelenir. */
    private fun sayfaKaydir(vx: Float, vy: Float, dur: Boolean) {
        val t = SystemClock.uptimeMillis()
        if (cur.s != null) {
            if (!dur) scrollBy(vx / 60f, vy / 60f)
            return
        }
        if (dur && kaydirmaAni == 0L || !dur && t - kaydirmaAni < 150) return
        kaydirmaAni = if (dur) 0L else t
        val r = pageRect()
        motor.post(
            JSONObject().put("t", "kaydir").put("vx", vx.toDouble()).put("vy", vy.toDouble())
                .put("x", (cursor.cx - r.left).toDouble()).put("y", (cursor.cy - r.top).toDouble())
        )
    }

    /** İmlecin altındaki şeye fareyle gelinmiş gibi: menüler açılır, video düğmeleri görünür. */
    private fun hoverAtCursor() {
        val r = pageRect()
        val x = cursor.cx
        val y = cursor.cy
        if (!r.contains(x.toInt(), y.toInt())) return
        val ev = mouseEvent(MotionEvent.ACTION_HOVER_MOVE, x - r.left, y - r.top, 0, SystemClock.uptimeMillis())
        try { motor.hover(ev) } catch (_: Exception) {}
        ev.recycle()
    }

    private fun mouseEvent(action: Int, x: Float, y: Float, buttons: Int, downTime: Long): MotionEvent {
        val pp = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val pc = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }
        return MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, 1, arrayOf(pp), arrayOf(pc),
            0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
    }

    // ---------------------------------------------------------------- video kumandası

    private var osd: TextView? = null
    private val osdHide = Runnable { osd?.animate()?.alpha(0f)?.setDuration(300)?.start() }

    /** Ekranın ortasında kısa bilgi: "⏩ 1:25 / 10:04". */
    private fun showOsd(text: String) {
        val v = osd ?: TextView(this).also { tv ->
            tv.setTextColor(0xFFFFFFFF.toInt())
            tv.textSize = 22f
            tv.setPadding((22 * d).toInt(), (12 * d).toInt(), (22 * d).toInt(), (12 * d).toInt())
            tv.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 18 * d
                setColor(0xCC0B1026.toInt())
            }
            (cursor.parent as ViewGroup).addView(
                tv,
                android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.CENTER,
                ),
            )
            osd = tv
        }
        v.text = text
        v.animate().cancel()
        v.alpha = 1f
        v.removeCallbacks(osdHide)
        v.postDelayed(osdHide, 1200)
    }

    private fun clock(sec: Double): String {
        if (sec.isNaN() || sec.isInfinite() || sec < 0) return "--:--"
        val t = sec.toLong()
        val h = t / 3600
        val m = (t % 3600) / 60
        val s = t % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** İmleç açıkken video gömülü bir oynatıcının içinde olabilir: soruyu sayfa oraya iletir. */
    private fun sayfaVideosu(a: String, sec: Int) = isTv && cursorMode && cur.s == null && !isYoutubeTv(currentUrl) &&
        motor.post(JSONObject().put("t", "imvid").put("a", a).put("s", sec))

    /** Oynatıcının içine yardımcı giremedi (eski motor): tam ekranda oynatıcının kendi tuşları denenir. */
    private fun videoYok(o: JSONObject) {
        if (!fullScreen) { showOsd("Video bulunamadı"); return }
        if (o.optString("a") == "toggle") tap(page.width / 2f, page.height / 2f)
        else pageKey(if (o.optInt("s") > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
    }

    private fun seekVideo(sec: Int) {
        if (sayfaVideosu("seek", sec)) return
        if (motor.post(JSONObject().put("t", "vid").put("a", "seek").put("s", sec))) return
        val m = MediaService.media ?: return
        try { if (sec > 0) m.seekForward() else m.seekBackward() } catch (_: Exception) {}
        showOsd(if (sec > 0) "⏩ +$sec sn" else "⏪ ${-sec} sn")
    }

    private fun toggleVideo() {
        if (sayfaVideosu("toggle", 0)) return
        if (motor.post(JSONObject().put("t", "vid").put("a", "toggle"))) return
        val m = MediaService.media ?: return
        try { if (MediaService.playing) m.pause() else m.play() } catch (_: Exception) {}
    }

    private fun onVideoResult(o: JSONObject) {
        if (!o.optBoolean("ok")) { showOsd("Video bulunamadı"); return }
        val pos = clock(o.optDouble("cur")) + " / " + clock(o.optDouble("dur"))
        showOsd(
            when (o.optString("a")) {
                "toggle" -> (if (o.optBoolean("paused")) "⏸ " else "▶ ") + pos
                else -> (if (o.optInt("s") > 0) "⏩ " else "⏪ ") + pos
            }
        )
    }

    private fun scrollBy(dx: Float, dy: Float) = motor.scrollBy(dx, dy)

    private fun scrollPage(dir: Int) {
        scrollBy(0f, dir * page.height * 0.8f)
    }

    private fun clickAtCursor() {
        cursor.centerIfUnset()
        cursor.var_()
        val x = cursor.cx
        val y = cursor.cy
        val r = pageRect()
        if (r.contains(x.toInt(), y.toInt())) {
            tap(x - r.left, y - r.top)
            return
        }
        // İmleç araç çubuğunun üstünde: altındaki düğmeye bas.
        val target = viewAt(toolbar, x, y) ?: return
        if (target === urlBar) {
            urlBar.requestFocus()
            urlBar.selectAll()
            showKeyboard(urlBar)
        } else {
            target.performClick()
        }
    }

    private fun viewAt(group: ViewGroup, x: Float, y: Float): View? {
        val b = IntArray(2)
        cursor.getLocationInWindow(b)
        for (i in 0 until group.childCount) {
            val v = group.getChildAt(i)
            if (v.visibility != View.VISIBLE) continue
            val a = IntArray(2)
            v.getLocationInWindow(a)
            val l = a[0] - b[0]
            val t = a[1] - b[1]
            if (x >= l && x < l + v.width && y >= t && y < t + v.height) return v
        }
        return null
    }

    /** Kumandanın OK tuşunu parmakla dokunuşa çevirir. */
    private fun tap(x: Float, y: Float) {
        val v = page
        val m = motor
        // Odak zaten sayfadaysa yeniden istenmez: motor seçimi sayfanın ilk bağlantısına atıyor, gömülü oynatıcıdan çıkarıyordu.
        if (!v.hasFocus()) v.requestFocus()
        val t = SystemClock.uptimeMillis()
        val downEv = mouseEvent(MotionEvent.ACTION_DOWN, x, y, MotionEvent.BUTTON_PRIMARY, t)
        try { m.touch(downEv) } catch (_: Exception) {}
        downEv.recycle()
        v.postDelayed({
            val upEv = mouseEvent(MotionEvent.ACTION_UP, x, y, 0, t)
            try { m.touch(upEv) } catch (_: Exception) {}
            upEv.recycle()
        }, 40)
    }

    // ---------------------------------------------------------------- yardımcılar

    private fun imeShown(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return getSystemService(InputMethodManager::class.java).isAcceptingText
        return window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) ?: false
    }

    private fun showKeyboard(v: View) {
        val imm = getSystemService(InputMethodManager::class.java)
        v.post { imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm.hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    private fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun setFullscreenUi(on: Boolean) {
        if (Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (on) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else 0
            return
        }
        val c = window.insetsController ?: return
        if (on) {
            c.hide(WindowInsets.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            c.show(WindowInsets.Type.systemBars())
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val p = getSharedPreferences("app", MODE_PRIVATE)
        if (p.getBoolean("notifAsked", false)) return
        p.edit().putBoolean("notifAsked", true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
    }

    private val sayfaya: (Boolean) -> Unit = { sayfaCal(it) }

    /** Çalan sekmenin sayfasına doğrudan oynat / durdur der. */
    private fun sayfaCal(on: Boolean) {
        playingTab?.m?.post(JSONObject().put("t", "vid").put("a", if (on) "cal" else "dur"))
    }

    private fun uykuDialog() {
        val adlar = Uyku.SURELER.map { if (it == 0) "Kapalı" else "$it dakika sonra" }.toTypedArray()
        val kalan = Uyku.kalan
        dialog()
            .setTitle(if (kalan > 0) "Uyku zamanlayıcısı · $kalan dk kaldı" else "Uyku zamanlayıcısı")
            .setSingleChoiceItems(adlar, if (kalan > 0) -1 else 0) { dlg, i ->
                val dk = Uyku.SURELER[i]
                Uyku.kur(dk) { uykuVakti() }
                toast(if (dk == 0) "Uyku zamanlayıcısı kapalı" else "Müzik ve video $dk dakika sonra duracak")
                dlg.dismiss()
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    /** Süre doldu: çalan her şey durur, ekran kapanabilir. */
    private fun uykuVakti() {
        if (closed) return
        sayfaCal(false)
        try { MediaService.media?.pause() } catch (_: Exception) {}
        SesOdagi.birak(this, null)
        arkaKomut(false)
        MediaService.playing = false
        MediaService.stop(this)
        keepScreenOn(false)
        renderNowPlaying()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
