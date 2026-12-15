package com.boyraz.tarayici

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.app.SearchManager
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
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
import org.mozilla.geckoview.ScreenLength
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebResponse
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.min

class MainActivity : Activity() {

    private lateinit var home: View
    private lateinit var browser: LinearLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var gecko: GeckoView
    private lateinit var progress: ProgressBar
    private lateinit var urlBar: EditText
    private lateinit var shield: TextView
    private lateinit var cursor: CursorView
    private lateinit var homeSearch: EditText
    private lateinit var grid: GridLayout
    private lateinit var bars: LinearLayout
    private lateinit var todayCount: TextView
    private lateinit var allCount: TextView
    private lateinit var nowPlaying: TextView
    private lateinit var updateBanner: TextView

    private lateinit var session: GeckoSession
    private var isTv = false
    private var canGoBack = false
    private var scrollY = 0
    private var currentUrl = ""
    private var currentTitle: String? = null
    private var pageBlocked = 0
    private var badge = 0
    private var fullScreen = false
    private val tr = Locale("tr", "TR")
    private val d by lazy { resources.displayMetrics.density }

    companion object {
        private const val REQ_VOICE = 7
        private const val REQ_NOTIF = 9
    }

    // ---------------------------------------------------------------- yaşam döngüsü

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Stats.init(this)
        val ui = getSystemService(UI_MODE_SERVICE) as UiModeManager
        isTv = ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContentView(R.layout.activity_main)

        home = findViewById(R.id.home)
        browser = findViewById(R.id.browser)
        toolbar = findViewById(R.id.toolbar)
        gecko = findViewById(R.id.gecko)
        progress = findViewById(R.id.progress)
        urlBar = findViewById(R.id.urlBar)
        shield = findViewById(R.id.shield)
        cursor = findViewById(R.id.cursor)
        homeSearch = findViewById(R.id.homeSearch)
        grid = findViewById(R.id.grid)
        bars = findViewById(R.id.bars)
        todayCount = findViewById(R.id.todayCount)
        allCount = findViewById(R.id.allCount)
        nowPlaying = findViewById(R.id.nowPlaying)
        updateBanner = findViewById(R.id.updateBanner)

        // Telefonda araç çubuğu altta (başparmağa yakın), TV'de üstte.
        if (!isTv) {
            browser.removeView(toolbar)
            browser.addView(toolbar)
        }

        setupSession()
        setupToolbar()
        setupHome()
        Stats.onChange = {
            if (home.visibility == View.VISIBLE) renderStats()
        }
        MediaService.onStopRequested = { runOnUiThread { renderNowPlaying() } }

        if (!handleIntent(intent)) showHome()

        // Yeni sürüm denetimi: arka planda 6 saatte bir + her açılışta.
        Updater.schedule(this)
        updateBanner.setOnClickListener { Updater.cached(this)?.let { showUpdateDialog(it) } }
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
            return
        }
        updateBanner.text = "Yeni sürüm ${info.tag} mevcut · Neler yeni, güncelle →"
        updateBanner.visibility = View.VISIBLE
    }

    private fun showUpdateDialog(info: Updater.Info) {
        AlertDialog.Builder(this, R.style.Dialog_Boyraz)
            .setTitle("Yeni sürüm mevcut: ${info.tag}")
            .setMessage("Bu sürümde güncellenen özellikler:\n\n${info.notes}")
            .setPositiveButton("Güncelle") { _, _ ->
                if (Updater.download(this, info)) {
                    toast("İndiriliyor… Bitince kurulum ekranı açılacak")
                } else {
                    toast("\"Bu kaynaktan izin ver\"i aç, sonra tekrar Güncelle'ye bas")
                }
            }
            .setNegativeButton("Sonra", null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        session.setActive(true)
        renderNowPlaying()
        renderUpdate(Updater.cached(this))
        checkUpdate()
    }

    override fun onStop() {
        super.onStop()
        // Video/müzik çalıyorsa sayfayı uyutma: ses arka planda devam etsin.
        if (!MediaService.playing && !pagePlaying) session.setActive(false)
    }

    override fun onDestroy() {
        try { unregisterReceiver(downloadDone) } catch (_: Exception) {}
        Stats.onChange = null
        MediaService.onStopRequested = null
        if (isFinishing) MediaService.stop(this)
        super.onDestroy()
    }

    private fun handleIntent(i: Intent?): Boolean {
        if (i == null) return false
        return when (i.action) {
            Updater.ACTION_SHOW -> {
                showHome()
                Updater.cached(this)?.let { showUpdateDialog(it) }
                true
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

    private fun setupSession() {
        val rt = Gecko.runtime(this)
        session = GeckoSession(
            GeckoSessionSettings.Builder()
                .useTrackingProtection(true)
                .suspendMediaWhenInactive(false)
                .build()
        )
        session.setNavigationDelegate(nav)
        session.setProgressDelegate(progressDelegate)
        session.setContentDelegate(contentDelegate)
        session.setScrollDelegate(object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                this@MainActivity.scrollY = scrollY
            }
        })
        session.setContentBlockingDelegate(object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                val c = event.antiTrackingCategory
                if (c == 0) return
                val kind = when {
                    c and ContentBlocking.AntiTracking.AD != 0 -> Stats.AD
                    c and ContentBlocking.AntiTracking.ANALYTIC != 0 -> Stats.TRACK
                    else -> Stats.OTHER
                }
                pageBlocked++
                Stats.add(kind, 1)
                renderShield()
            }
        })
        session.setPermissionDelegate(permissions)
        session.setPromptDelegate(Prompts(this))
        session.setMediaSessionDelegate(media)
        session.open(rt)
        gecko.setSession(session)
        val s = session
        Gecko.whenUblockReady { ext -> s.webExtensionController.setActionDelegate(ext, ublockBadge) }
        Gecko.whenBgplayReady { ext ->
            ext.setMessageDelegate(pageMedia, "boyraz")
            s.webExtensionController.setMessageDelegate(ext, pageMedia, "boyraz")
        }
    }

    private fun restartSession() {
        try { gecko.releaseSession() } catch (_: Exception) {}
        try { session.close() } catch (_: Exception) {}
        setupSession()
        if (currentUrl.startsWith("http")) session.loadUri(currentUrl)
    }

    /** Sayfadaki video/ses oynayınca ya da durunca yardımcı eklentiden gelen haber. */
    private var pagePlaying = false

    private val pageMedia = object : WebExtension.MessageDelegate {
        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender,
        ): GeckoResult<Any>? {
            val o = message as? JSONObject ?: return null
            val title = o.optString("title")
            if (title.isNotBlank() && MediaService.title.isBlank()) MediaService.title = title
            when (o.optString("t")) {
                "play" -> if (!pagePlaying) {
                    pagePlaying = true
                    MediaService.playing = true
                    askNotificationPermission()
                    MediaService.start(this@MainActivity)
                    keepScreenOn(true)
                    renderNowPlaying()
                }
                "pause" -> if (pagePlaying) {
                    pagePlaying = false
                    if (MediaService.media == null) MediaService.playing = false
                    MediaService.refresh(this@MainActivity)
                    keepScreenOn(MediaService.playing)
                    renderNowPlaying()
                }
            }
            return null
        }
    }

    /** uBlock Origin'in simgesindeki sayı = bu sayfada engellediği reklam sayısı. */
    private val ublockBadge = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            val n = parseBadge(action.badgeText)
            val add = if (n >= badge) n - badge else n
            badge = n
            if (add > 0) {
                pageBlocked += add
                Stats.add(Stats.AD, add)
                renderShield()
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

    private fun needsSwitch(u: String): Boolean =
        Gecko.ublock != null && isExempt(u) != uboIsOff() ||
            session.settings.useTrackingProtection == isExempt(u)

    /** Site istisna listesindeyse uBlock ve izleyici korumasını kapatır, değilse açar. */
    private fun applyExemption(u: String, then: () -> Unit) {
        val off = isExempt(u)
        session.settings.setUseTrackingProtection(!off)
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
                session.webExtensionController.setActionDelegate(ne, ublockBadge)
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
        applyExemption(currentUrl) { session.reload() }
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

    private val nav = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            currentUrl = url ?: ""
            if (!urlBar.hasFocus()) urlBar.setText(displayUrl(currentUrl))
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@MainActivity.canGoBack = canGoBack
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val u = request.uri
            val scheme = Uri.parse(u).scheme?.lowercase(tr) ?: ""
            if (scheme in setOf("http", "https", "about", "data", "blob", "javascript", "moz-extension", "file", "resource")) {
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    // Yeni pencere yerine aynı sekmede aç (açılır reklam pencereleri zaten engelli).
                    session.loadUri(u)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                if ((scheme == "http" || scheme == "https") && needsSwitch(u)) {
                    // Engel durumu bu site için değişiyor: önce uBlock'u aç/kapat, sonra sayfayı yükle.
                    applyExemption(u) { session.loadUri(u) }
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return null
            }
            if (scheme == "intent") {
                // "Uygulamada aç" yönlendirmeleri reklamlı uygulamalara götürmesin; varsa web adresini aç.
                try {
                    val i = Intent.parseUri(u, Intent.URI_INTENT_SCHEME)
                    i.getStringExtra("browser_fallback_url")?.let { session.loadUri(it) }
                } catch (_: Exception) {}
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
            // tel:, mailto:, whatsapp: gibi adresleri ilgili uygulamaya ver.
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
            } catch (_: Exception) {}
            return GeckoResult.fromValue(AllowOrDeny.DENY)
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            this@MainActivity.session.loadUri(uri)
            return null
        }
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            pageBlocked = 0
            badge = 0
            renderShield()
            progress.progress = 5
            progress.visibility = View.VISIBLE
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            this@MainActivity.progress.progress = progress
            if (progress >= 100) this@MainActivity.progress.visibility = View.GONE
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            progress.visibility = View.GONE
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            currentTitle = title
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            this@MainActivity.fullScreen = fullScreen
            toolbar.visibility = if (fullScreen) View.GONE else View.VISIBLE
            setFullscreenUi(fullScreen)
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            // İndirilecek dosyaları cihazın indirme uygulamasına bırak.
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(response.uri)))
                toast("İndirme başka uygulamada açılıyor")
            } catch (_: Exception) {
                toast("Bu dosya indirilemiyor")
            }
        }

        override fun onCloseRequest(session: GeckoSession) {
            showHome()
        }

        override fun onCrash(session: GeckoSession) {
            restartSession()
        }

        override fun onKill(session: GeckoSession) {
            restartSession()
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
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            if (MediaService.media === mediaSession) {
                MediaService.media = null
                MediaService.playing = false
                MediaService.stop(this@MainActivity)
            }
            keepScreenOn(false)
            renderNowPlaying()
        }

        override fun onMetadata(
            session: GeckoSession,
            mediaSession: MediaSession,
            meta: MediaSession.Metadata,
        ) {
            MediaService.title = meta.title ?: ""
            MediaService.refresh(this@MainActivity)
            renderNowPlaying()
        }

        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            MediaService.media = mediaSession
            MediaService.playing = true
            askNotificationPermission()
            MediaService.start(this@MainActivity)
            keepScreenOn(true)
            renderNowPlaying()
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
            MediaService.playing = false
            MediaService.refresh(this@MainActivity)
            keepScreenOn(false)
            renderNowPlaying()
        }
    }

    // ---------------------------------------------------------------- ekranlar

    private fun showHome() {
        hideKeyboard()
        browser.visibility = View.GONE
        cursor.visibility = View.GONE
        home.visibility = View.VISIBLE
        renderStats()
        renderNowPlaying()
        buildGrid()
        if (isTv) grid.post { grid.getChildAt(0)?.requestFocus() }
    }

    private fun showBrowser() {
        home.visibility = View.GONE
        browser.visibility = View.VISIBLE
        if (isTv) {
            cursor.visibility = View.VISIBLE
            cursor.post { cursor.centerIfUnset() }
        }
        gecko.requestFocus()
    }

    private fun load(url: String) {
        hideKeyboard()
        showBrowser()
        urlBar.setText(displayUrl(url))
        session.loadUri(url)
    }

    /** Yazılan ya da söylenen şeyi adrese çevirir: kutu adı, site adresi veya Google araması. */
    private fun openInput(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val fav = Favorites.match(this, t)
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
            if (canGoBack) session.goBack() else showHome()
        }
        findViewById<ImageButton>(R.id.btnHome).setOnClickListener { showHome() }
        findViewById<ImageButton>(R.id.btnReload).setOnClickListener { session.reload() }
        findViewById<ImageButton>(R.id.btnMic).setOnClickListener { voice() }
        findViewById<ImageButton>(R.id.btnStar).setOnClickListener {
            addFavoriteDialog(currentUrl, currentTitle)
        }
        shield.setOnClickListener {
            val h = hostOf(currentUrl)
            val off = isExempt(currentUrl)
            val b = AlertDialog.Builder(this, R.style.Dialog_Boyraz)
                .setTitle(if (off) "Bu sitede engel kapalı" else "Bu sayfada ${pageBlocked} engellendi")
                .setMessage(
                    (if (off) "$h için reklam engeli kapalı. Açmak için aşağıdaki düğmeye bas.\n\n"
                    else "uBlock Origin reklamları, Firefox izleyici koruması da takip kodlarını engelliyor.\n\n" +
                        "Bir sitede video ya da sayfa düzgün açılmazsa engeli sadece o site için kapatabilirsin.\n\n") +
                        "Bugün toplam: ${Stats.fmt(Stats.todayTotal().toLong())}"
                )
                .setPositiveButton("Tamam", null)
            if (h.isNotEmpty()) {
                b.setNeutralButton(if (off) "Bu sitede engeli aç" else "Bu sitede engeli kapat") { _, _ ->
                    toggleExemption()
                }
            }
            b.show()
        }
        urlBar.setOnEditorActionListener { v, id, ev ->
            if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
                openInput(v.text.toString())
                gecko.requestFocus()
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
        nowPlaying.setOnClickListener { showBrowser() }
        findViewById<TextView>(R.id.hint).text =
            (if (isTv) "Kumanda: ◀ ▶ gez · OK aç · Geri tuşu geri gider · OK'a basılı tut: kutuyu kaldır"
            else "Bir kutuyu kaldırmak için üstüne basılı tut") + "\nSürüm v" + Updater.currentCode(this)
    }

    private fun buildGrid() {
        grid.removeAllViews()
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val cols = if (land) 3 else 2
        grid.columnCount = cols
        val items: List<Fav?> = Favorites.load(this) + listOf(null)
        val gap = (6 * d).toInt()
        items.forEachIndexed { i, f ->
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(i / cols),
                GridLayout.spec(i % cols, 1f),
            ).apply {
                width = 0
                height = (96 * d).toInt()
                setMargins(gap, gap, gap, gap)
            }
            grid.addView(tile(f, i == 0), lp)
        }
    }

    private fun tile(f: Fav?, accent: Boolean): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(if (accent) R.drawable.tile_bg_accent else R.drawable.tile_bg)
            val p = (16 * d).toInt()
            setPadding(p, (12 * d).toInt(), p, (12 * d).toInt())
            isFocusable = true
            isClickable = true
            contentDescription = f?.title ?: "Kutu ekle"
        }
        val letter = TextView(this).apply {
            text = f?.title?.firstOrNull()?.uppercase(tr) ?: "+"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = resources.getFont(R.font.inter_xbold)
            includeFontPadding = false
        }
        val name = TextView(this).apply {
            text = f?.title ?: "Ekle"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        box.addView(letter, LinearLayout.LayoutParams(-2, -2))
        box.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        box.addView(name, LinearLayout.LayoutParams(-1, -2))
        box.setOnClickListener {
            if (f == null) addFavoriteDialog("", null) else load(f.url)
        }
        box.setOnLongClickListener {
            if (f != null) {
                AlertDialog.Builder(this, R.style.Dialog_Boyraz)
                    .setTitle("\"${f.title}\" kaldırılsın mı?")
                    .setPositiveButton("Kaldır") { _, _ ->
                        Favorites.remove(this, f); buildGrid()
                    }
                    .setNegativeButton("Vazgeç", null)
                    .show()
            }
            true
        }
        return box
    }

    private fun addFavoriteDialog(url: String, title: String?) {
        val p = (20 * d).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, p / 2, p, 0)
        }
        val name = EditText(this).apply {
            hint = "Ad (ör. Sahibinden)"
            setSingleLine()
            if (url.startsWith("http")) setText(Favorites.titleFor(url, title))
        }
        val addr = EditText(this).apply {
            hint = "Adres (ör. sahibinden.com)"
            setSingleLine()
            inputType = InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_CLASS_TEXT
            setText(url)
        }
        box.addView(name)
        box.addView(addr)
        AlertDialog.Builder(this, R.style.Dialog_Boyraz)
            .setTitle("Sık açtıklarına ekle")
            .setView(box)
            .setPositiveButton("Ekle") { _, _ ->
                var u = addr.text.toString().trim()
                if (u.isEmpty()) return@setPositiveButton
                if (!u.contains("://")) u = "https://$u"
                val n = name.text.toString().trim().ifEmpty { Favorites.titleFor(u, null) }
                Favorites.add(this, Fav(n, u))
                if (home.visibility == View.VISIBLE) buildGrid()
                toast("\"$n\" eklendi")
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    // ---------------------------------------------------------------- sayaçlar

    private fun renderShield() {
        shield.text = if (isExempt(currentUrl)) "–" else Stats.fmt(pageBlocked.toLong())
    }

    private fun renderStats() {
        todayCount.text = Stats.fmt(Stats.todayTotal().toLong())
        allCount.text = "Toplam ${Stats.fmt(Stats.all())} reklam ve izleyici engellendi"
        bars.removeAllViews()
        val rows = listOf(
            "Reklamlar" to Stats.today(Stats.AD),
            "İzleyiciler" to Stats.today(Stats.TRACK),
            "Diğer (sosyal, gizli madenci)" to Stats.today(Stats.OTHER),
        )
        val max = rows.maxOf { it.second }.coerceAtLeast(1)
        rows.forEach { (label, v) -> bars.addView(barRow(label, v, max)) }
    }

    private fun barRow(label: String, v: Int, max: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, (12 * d).toInt())
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        head.addView(TextView(this).apply {
            text = label
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(TextView(this).apply {
            text = Stats.fmt(v.toLong())
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.END
        })
        val track = LinearLayout(this).apply {
            setBackgroundResource(R.drawable.bar_track)
            weightSum = max.toFloat()
        }
        track.addView(View(this).apply { setBackgroundResource(R.drawable.bar_fill) },
            LinearLayout.LayoutParams(0, -1, v.toFloat()))
        row.addView(head)
        row.addView(track, LinearLayout.LayoutParams(-1, (8 * d).toInt()).apply {
            topMargin = (6 * d).toInt()
        })
        return row
    }

    private fun renderNowPlaying() {
        val on = MediaService.playing || pagePlaying
        nowPlaying.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            val t = MediaService.title
            nowPlaying.text = if (t.isBlank()) "Arka planda çalıyor" else "Arka planda çalıyor · $t"
        }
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
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) openInput(text)
        }
    }

    // ---------------------------------------------------------------- TV kumandası

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) onBack()
            return true
        }
        if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY ||
            k == KeyEvent.KEYCODE_MEDIA_PAUSE
        ) {
            if (down && e.repeatCount == 0) {
                val m = MediaService.media
                when {
                    m == null -> {}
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
                    if (down) { hideKeyboard(); gecko.requestFocus() }
                    return true
                }
                return super.dispatchKeyEvent(e)
            }
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) moveCursor(k, e.repeatCount)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                    if (down && e.repeatCount == 0) cursor.setPressed2(true)
                    if (e.action == KeyEvent.ACTION_UP) {
                        cursor.setPressed2(false)
                        clickAtCursor()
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

    private fun onBack() {
        when {
            fullScreen -> session.exitFullScreen()
            browser.visibility == View.VISIBLE && toolbar.hasFocus() -> {
                hideKeyboard()
                urlBar.setText(displayUrl(currentUrl))
                gecko.requestFocus()
            }
            browser.visibility == View.VISIBLE && canGoBack -> session.goBack()
            browser.visibility == View.VISIBLE -> showHome()
            // Kapatmak yerine arkaya al: video sesi çalmaya devam edebilsin.
            else -> moveTaskToBack(true)
        }
    }

    /** GeckoView'in imleç katmanına göre konumu. */
    private fun geckoRect(): Rect {
        val a = IntArray(2)
        val b = IntArray(2)
        gecko.getLocationInWindow(a)
        cursor.getLocationInWindow(b)
        val l = a[0] - b[0]
        val t = a[1] - b[1]
        return Rect(l, t, l + gecko.width, t + gecko.height)
    }

    private fun moveCursor(k: Int, repeat: Int) {
        cursor.visibility = View.VISIBLE
        cursor.centerIfUnset()
        val step = (7f + min(repeat, 25) * 1.6f) * d
        val r = geckoRect()
        var x = cursor.cx
        var y = cursor.cy
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (y >= r.top && y - step < r.top && scrollY > 0) {
                    scrollBy(0f, -step * 3); y = r.top.toFloat()
                } else y -= step
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (y + step > r.bottom - 2) {
                    scrollBy(0f, step * 3); y = r.bottom - 2f
                } else y += step
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (x - step < r.left && y >= r.top) scrollBy(-step * 3, 0f)
                x -= step
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (x + step > r.right - 2 && y >= r.top) scrollBy(step * 3, 0f)
                x += step
            }
        }
        cursor.place(x, y)
    }

    private fun scrollBy(dx: Float, dy: Float) {
        session.panZoomController.scrollBy(
            ScreenLength.fromPixels(dx.toDouble()), ScreenLength.fromPixels(dy.toDouble())
        )
    }

    private fun scrollPage(dir: Int) {
        scrollBy(0f, dir * gecko.height * 0.8f)
    }

    private fun clickAtCursor() {
        cursor.centerIfUnset()
        val x = cursor.cx
        val y = cursor.cy
        val r = geckoRect()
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
        gecko.requestFocus()
        val t = SystemClock.uptimeMillis()
        val downEv = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        downEv.source = InputDevice.SOURCE_TOUCHSCREEN
        gecko.onTouchEvent(downEv)
        downEv.recycle()
        gecko.postDelayed({
            val upEv = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
            upEv.source = InputDevice.SOURCE_TOUCHSCREEN
            gecko.onTouchEvent(upEv)
            upEv.recycle()
        }, 60)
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

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
