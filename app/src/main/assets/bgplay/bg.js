// Boyraz Tarayıcı: uygulama arka plandayken videolar durmasın.
(function () {
  // Instagram arka planda çalmasın: orada hiçbir şeye karışma, Instagram gizlenince kendisi dursun.
  if (/(^|\.)instagram\.com$/.test(location.hostname)) return;
  // 1) Sayfaya "ekran hâlâ görünür" de: bazı oynatıcılar sekme gizlenince kendini durdurur.
  try {
    const d = document.wrappedJSObject;
    const f = (fn) => exportFunction(fn, window);
    const def = (name, val) =>
      Object.defineProperty(d, name, { get: f(() => val), configurable: true });
    def("hidden", false);
    def("webkitHidden", false);
    def("visibilityState", "visible");
    def("webkitVisibilityState", "visible");
  } catch (e) {}
  const stop = (e) => e.stopImmediatePropagation();
  window.addEventListener("visibilitychange", stop, true);
  window.addEventListener("webkitvisibilitychange", stop, true);
  window.addEventListener("blur", (e) => { if (e.target === window) stop(e); }, true);

  // YouTube sayfası uBlock daha hazır olmadan gelmişse (uygulamanın ilk açılışında olabiliyor) uBlock'un kancası
  // sayfaya hiç girmez ve reklam çıkar. Uygulamaya haber verilir; sayfayı engel hazırken bir kez yeniler.
  if (top === self && document.wrappedJSObject && /^(www|m|music)\.youtube\.com$/.test(location.hostname)) {
    const kancali = () => {
      const d = Object.getOwnPropertyDescriptor(window.wrappedJSObject, "ytInitialPlayerResponse");
      return !!(d && d.get);
    };
    const bak = (sonra) => setTimeout(() => { if (!kancali()) sonra(); }, 500);
    bak(() => bak(() => sendNative({ t: "kanca" })));
  }

  // 2) Bir şey çalınca / durunca uygulamaya haber ver (arka plan servisi için).
  function anyPlaying() {
    try {
      for (const m of document.querySelectorAll("video,audio")) {
        if (!m.paused && !m.ended) return true;
      }
    } catch (e) {}
    return false;
  }
  function send(t) {
    try {
      browser.runtime.sendNativeMessage("boyraz", { t: t, title: (top === self ? document.title : "") });
    } catch (e) {}
  }
  // Uygulama arkadayken (ve çıkarken bir şey çalmıyorsa) yüklenmesi yeni biten şarkı kendiliğinden başlamasın.
  let sus = false;
  document.addEventListener("play", (e) => { if (sus && e.target.pause) e.target.pause(); }, true);
  let sonCalan = null;
  document.addEventListener("playing", (e) => { sonCalan = e.target; send("play"); }, true);
  const onStop = () => setTimeout(() => { if (!anyPlaying()) send("pause"); }, 300);
  document.addEventListener("pause", onStop, true);
  document.addEventListener("ended", onStop, true);
  window.addEventListener("pagehide", () => send("pause"), true);

  // Kaldığı yerden devam: oynayan videonun saniyesini uygulamaya bildir; açılışta istenirse oraya sar.
  // 60 sn'den kısa videolar (reklam, kısa klip) hesaba katılmaz.
  const longVideo = (v) => v && v.tagName === "VIDEO" && isFinite(v.duration) && v.duration > 60;
  function sendNative(m) {
    try { return browser.runtime.sendNativeMessage("boyraz", m).catch(() => 0); }
    catch (e) { return Promise.resolve(0); }
  }
  let lastPos = 0;
  document.addEventListener("timeupdate", (e) => {
    const v = e.target;
    if (!longVideo(v) || v.paused || Date.now() - lastPos < 5000) return;
    lastPos = Date.now();
    sendNative({ t: "pos", cur: v.currentTime, dur: v.duration });
  }, true);
  document.addEventListener("pause", (e) => {
    const v = e.target;
    if (longVideo(v)) sendNative({ t: "pos", cur: v.currentTime, dur: v.duration });
  }, true);
  function askResume(e) {
    const v = e.target;
    if (!longVideo(v)) return;
    sendNative({ t: "resume", dur: v.duration }).then((r) => {
      if (!r || !(r.at > 0)) return;
      if (Math.abs(v.currentTime - r.at) > 5) v.currentTime = r.at;
      // Kapatırken oynuyorsa sürsün, duraklatılmışsa duraklatılmış kalsın.
      if (r.play) { if (v.paused) v.play().catch(() => {}); }
      else v.pause();
    });
  }
  document.addEventListener("loadedmetadata", askResume, true);
  document.addEventListener("playing", askResume, true);

  // 3) TV kumandası: sayfadaki videoyu ileri/geri sar, durdur/oynat.
  function pickVideo() {
    let best = null, bestA = 0;
    for (const v of document.querySelectorAll("video")) {
      const r = v.getBoundingClientRect();
      const a = Math.max(0, r.width) * Math.max(0, r.height);
      const score = a * (v.paused ? 1 : 4);
      if (score > bestA) { bestA = score; best = v; }
    }
    return best;
  }
  // Kalkan penceresi için: video takıldıysa nerede takıldığını söyle.
  function vidDurum(port) {
    const v = pickVideo();
    let parca = 0;
    try {
      for (const r of performance.getEntriesByType("resource")) {
        if (/\.googlevideo\.com\/videoplayback/.test(r.name)) parca++;
      }
    } catch (e) {}
    const cevap = { t: "durum", var: !!v };
    if (v) {
      Object.assign(cevap, {
        cur: v.currentTime, dur: isFinite(v.duration) ? v.duration : -1,
        bekliyor: !v.paused && !v.ended && v.readyState < 3,
        hazir: v.readyState, ag: v.networkState, hata: v.error ? v.error.code : 0, parca: parca,
      });
    }
    try { port.postMessage(cevap); } catch (e) {}
  }
  function vidCmd(msg, port) {
    if (msg.a === "durum") return vidDurum(port);
    // Uyku zamanlayıcısı ve bildirim düğmeleri: yalnız ses çalan sayfada da çalışır.
    if (msg.a === "dur") {
      for (const m of document.querySelectorAll("video,audio")) if (!m.paused) m.pause();
      return;
    }
    if (msg.a === "cal") {
      const m = sonCalan && sonCalan.isConnected ? sonCalan : pickVideo();
      if (m) m.play().catch(() => {});
      return;
    }
    const v = pickVideo();
    if (!v) { try { port.postMessage({ t: "vidres", ok: false }); } catch (e) {} return; }
    try {
      if (msg.a === "seek") {
        const d = isFinite(v.duration) ? v.duration : Infinity;
        v.currentTime = Math.max(0, Math.min(d - 0.5, v.currentTime + (msg.s || 0)));
      } else if (msg.a === "toggle") {
        if (v.paused) v.play(); else v.pause();
      }
    } catch (e) {}
    setTimeout(() => {
      try {
        port.postMessage({ t: "vidres", ok: true, a: msg.a, s: msg.s || 0,
          cur: v.currentTime, dur: isFinite(v.duration) ? v.duration : -1, paused: v.paused });
      } catch (e) {}
    }, 120);
  }

  // 4) YouTube Music: geri ve ev tuşu uygulamadaki gibi adım adım döner.
  // Açık menü → "Sıradaki" listesi → şarkı ekranı (alta küçülür, müzik sürer) → önceki sayfa → Music ana sayfası.
  const muzik = (() => {
    const bul = (s) => document.querySelector(s);
    const gor = (e) => {
      const r = e.getBoundingClientRect(), c = getComputedStyle(e);
      return r.width > 1 && r.height > 1 && r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth &&
        c.visibility !== "hidden" && c.display !== "none";
    };
    const ham = (e) => e.wrappedJSObject || e; // sayfanın kendi nesnesi (kapatma işlevi orada)
    const hal = () => { const l = bul("ytmusic-app-layout"); return (l && l.getAttribute("player-ui-state")) || ""; };
    const anaSayfa = () => location.pathname === "/";
    const ACIK = /^(PLAYER_PAGE_OPEN|MINIPLAYER_IN_PLAYER_PAGE|FULLSCREEN)$/; // şarkı ekranı açık
    const kapanmayan = new WeakSet();
    let adim = 0;
    let bozuk = false; // şarkı ekranı küçülmüyor (YouTube sayfayı değiştirmiş olabilir)
    // Adım bu sürede gerçekleşmediyse "olmazsa" çalışır.
    const bekle = (oldu, sure, olmazsa) => {
      const bas = Date.now(), buAdim = adim;
      const s = setInterval(() => {
        if (oldu() || adim !== buAdim) clearInterval(s);
        else if (Date.now() - bas > sure) { clearInterval(s); olmazsa(); }
      }, 100);
    };

    function ustKat() {
      const l = document.querySelectorAll("tp-yt-iron-dropdown, tp-yt-paper-dialog, ytmusic-dialog, tp-yt-app-drawer[opened]:not([persistent])");
      const e = [...l].filter((x) => gor(x) && !kapanmayan.has(x)).pop();
      if (!e) return false;
      bekle(() => !gor(e), 1500, () => kapanmayan.add(e)); // kapanmıyorsa geri tuşu onda takılı kalmasın
      try { ham(e).close(); } catch (x) {
        document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", keyCode: 27, bubbles: true }));
      }
      return true;
    }
    function listeyiKapat() {
      const e = bul("ytmusic-player-page #top-player-bar .middle-controls");
      if (e) e.click();
      // Dokunuş işe yaramadıysa çaları küçült; yavaş telefonda acele edip iki adım birden atlama.
      bekle(() => hal() !== "MINIPLAYER_IN_PLAYER_PAGE", 2500, kucult);
    }
    function kucult() {
      const l = document.querySelectorAll("ytmusic-player-page #collapse-button button, ytmusic-player-page #collapse-button, ytmusic-player-bar .toggle-player-page-button");
      const e = [...l].find(gor) || l[0];
      if (!e || bozuk) return false;
      e.click();
      bekle(() => !ACIK.test(hal()), 2500, () => { bozuk = true; });
      return true;
    }
    // Şarkı ekranı geçmişte ayrı adım olarak durur; ona dönmek çaları yeniden açardı, o yüzden atlanır.
    function onceki() {
      const n = window.navigation;
      if (!n || !n.entries || !n.currentEntry) return 0;
      const l = n.entries(), i = n.currentEntry.index;
      for (let k = i - 1; k >= 0; k--) {
        const u = new URL(l[k].url || "about:blank");
        if (u.pathname !== "/watch" && u.href !== location.href) return k - i;
      }
      return 0;
    }
    function anaSayfayaGit() {
      const e = bul('ytmusic-nav-bar a[href="/"], ytmusic-nav-bar .left-content a, ytmusic-pivot-bar-item-renderer');
      if (e) e.click(); else location.assign("/");
    }

    /** Bir adım geri; ev=true ise doğrudan Music ana sayfası. Gidecek yer kalmadıysa false. */
    return (ev) => {
      adim++;
      const acik = ACIK.test(hal());
      if (!acik) bozuk = false;
      if (ustKat() && !ev) return true;
      if (ev) {
        if (!acik && anaSayfa()) return false;
        if (acik && !kucult()) return false;
        setTimeout(() => { if (!anaSayfa()) anaSayfayaGit(); }, acik ? 400 : 0);
        return true;
      }
      if (hal() === "MINIPLAYER_IN_PLAYER_PAGE" && !bozuk) { listeyiKapat(); return true; }
      if (acik) return kucult();
      if (anaSayfa()) return false;
      const n = onceki();
      if (n) history.go(n); else anaSayfayaGit();
      return true;
    };
  })();

  if (top === self) {
    try {
      const port = browser.runtime.connectNative("boyraz");
      port.onMessage.addListener((msg) => {
        if (msg && msg.t === "vid") vidCmd(msg, port);
        if (msg && msg.t === "sus") {
          sus = !!msg.on;
          if (sus) for (const v of document.querySelectorAll("video,audio")) if (!v.paused) v.pause();
        }
        if (msg && msg.t === "muzik") {
          let ok = false;
          try { ok = muzik(msg.ev); } catch (e) {}
          port.postMessage({ t: "muzik", no: msg.no, ok: ok });
        }
      });
    } catch (e) {}
  }
})();
