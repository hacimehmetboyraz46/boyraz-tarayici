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

  if (top === self && /^(www|m|music)\.youtube\.com$/.test(location.hostname)) for (const ms of [300, 4000]) setTimeout(() => {
    const w = window.wrappedJSObject, n = performance.getEntriesByType("navigation")[0] || {}, d = Object.getOwnPropertyDescriptor(w, "ytInitialPlayerResponse");
    sendNative({ t: "tuzak", ms: ms, var: !!(d && d.get), tur: n.type, bekle: Math.round((n.responseStart || 0) - (n.fetchStart || 0)), an: Math.round(performance.now()) });
  }, ms);
  function sonda(k) {
    const yaz = (b, s) => { s = String(s); for (let i = 0; i < s.length; i += 1500) sendNative({ t: "sonda", b: b, s: s.slice(i, i + 1500) }); };
    try {
      const [is, sec, sira] = k.split("|"), W = innerWidth, H = innerHeight;
      const gor = (e) => { const r = e.getBoundingClientRect(), c = getComputedStyle(e); return r.width > 1 && r.height > 1 && r.bottom > 0 && r.top < H && r.right > 0 && r.left < W && c.visibility !== "hidden" && c.opacity !== "0"; };
      const nit = (e) => e ? [...e.attributes].filter((a) => !/^(style|d|src|href|class|id)$/.test(a.name)).map((a) => a.name + (a.value ? "=" + a.value.slice(0, 40) : "")).join(" ") : "YOK";
      const kutu = (e) => { const r = e.getBoundingClientRect(); return [r.left, r.top, r.width, r.height].map(Math.round).join(","); };
      const ad = (e) => e.tagName.toLowerCase() + (e.id ? "#" + e.id : "") + "." + String(e.getAttribute("class") || "").split(/\s+/).filter((c) => !/^(style-scope|ytmusic-|yt-spec|tp-yt)/.test(c) || /button|sheet|panel|player/.test(c)).slice(0, 5).join(".");
      if (is === "tikla") { const l = [...document.querySelectorAll(sec)].filter(gor); yaz("tikla", sec + " bulunan=" + l.length + (l[+sira || 0] ? " " + ad(l[+sira || 0]) : "")); if (l[+sira || 0]) l[+sira || 0].click(); return; }
      if (is === "yer") { const e = [...document.querySelectorAll(sec)].filter(gor)[+sira || 0]; if (!e) return yaz("YER", "yok"); const r = e.getBoundingClientRect(), d = devicePixelRatio; return yaz("YER", Math.round((r.left + r.width / 2) * d) + " " + Math.round((r.top + r.height / 2) * d) + " " + ad(e)); }
      if (is === "isim") { const e = document.querySelector(sec); if (!e) return yaz("isim", sec + " yok"); const w = e.wrappedJSObject || e, l = new Set(); for (let o = w, n = 0; o && n < 8; o = Object.getPrototypeOf(o), n++) for (const k of Object.getOwnPropertyNames(o)) if (/coll|mini|expan|tab|page|swip|bar|toggle|close|open|home|navig|dispatch|store/i.test(k)) l.add(k); return yaz("isim", sec + ": " + [...l].join(" ")); }
      if (is === "bag") return yaz("bag", [...document.querySelectorAll("ytmusic-nav-bar a, ytmusic-pivot-bar-item-renderer, ytmusic-logo a")].map((e) => e.tagName + " " + e.getAttribute("href") + " " + (e.getAttribute("aria-label") || e.title || e.textContent.trim().slice(0, 20)) + " gor=" + gor(e)).join(" | "));
      if (is === "gecmis") { const n = window.navigation; return yaz("gecmis", n && n.entries ? n.currentEntry.index + " / " + [...n.entries()].map((x) => x.url.replace("https://music.youtube.com", "").slice(0, 40)).join(" , ") : "navigation YOK"); }
      const v = document.querySelector("video"), L = document.querySelector("ytmusic-app-layout"), P = document.querySelector("ytmusic-player-page"), B = document.querySelector("ytmusic-player-bar"), N = document.querySelector("ytmusic-pivot-bar-renderer");
      yaz("genel", sec + " " + location.href + " gecmis=" + history.length + " durum=" + JSON.stringify(history.state || 0).slice(0, 300) + " kay=" + scrollY + " ekran=" + W + "x" + H + " v=" + (v ? v.paused + "/" + v.currentTime.toFixed(1) : "yok"));
      yaz("duzen", nit(L)); if (P) yaz("calar", kutu(P) + " gor=" + gor(P) + " " + nit(P)); if (B) yaz("cubuk", kutu(B) + " gor=" + gor(B) + " " + nit(B));
      if (N) yaz("altmenu", kutu(N) + " gor=" + gor(N) + " " + nit(N) + " :: " + [...N.children].map((e) => ad(e) + "[" + nit(e) + "]" + e.textContent.trim().slice(0, 20)).join(" ; "));
      if (sira === "kisa") return;
      const ust = (e) => { const r = e.getBoundingClientRect(), x = document.elementFromPoint(Math.min(W - 1, Math.max(0, r.left + r.width / 2)), Math.min(H - 1, Math.max(0, r.top + r.height / 2))); return x && (e.contains(x) || x.contains(e)); };
      yaz("dugme", [...document.querySelectorAll('button,a,[role="button"],[role="tab"],tp-yt-paper-icon-button,yt-icon-button')].filter((e) => gor(e) && ust(e)).slice(0, 40).map((e) => ad(e) + "{" + (e.getAttribute("aria-label") || e.getAttribute("title") || e.textContent.trim()).slice(0, 24) + (e.getAttribute("aria-selected") ? " sec=" + e.getAttribute("aria-selected") : "") + "}" + kutu(e)).join(" | "));
      yaz("ustkat", [...document.querySelectorAll('tp-yt-iron-dropdown,tp-yt-paper-dialog,tp-yt-iron-overlay-backdrop,ytmusic-dialog,[role="dialog"],[role="menu"],[opened],ytmusic-popup-container > *')].filter(gor).map((e) => ad(e) + "[" + nit(e) + "]" + kutu(e)).join(" | "));
      if (P && gor(P)) { const l = []; (function gez(e, d) { if (d > 6 || l.length > 60) return; for (const c of e.children) if (gor(c) && c.getBoundingClientRect().height > 40) { l.push("-".repeat(d) + ad(c) + "[" + nit(c).slice(0, 160) + "]" + kutu(c)); if (!/queue-item|list-item|video|img/i.test(c.tagName)) gez(c, d + 1); } })(P, 0); yaz("agac", l.join("\n")); }
    } catch (e) { yaz("HATA", e.message); }
  }
  const cizelge = () => performance.getEntriesByType("resource")
    .filter((r) => /googlevideo\.com\/|youtubei\/v1\/(player|get_watch)/.test(r.name))
    .map((r) => (/googlevideo/.test(r.name) ? (/initplayback/.test(r.name) ? "I" : "G") : /get_watch/.test(r.name) ? "W" : "P") + Math.round(r.startTime / 100) / 10 + "-" + Math.round(r.responseEnd / 100) / 10).slice(0, 12).join(" ");
  if (top === self) for (const o of ["play", "playing", "waiting", "loadedmetadata", "error"]) document.addEventListener(o, (e) => {
    if (e.target.tagName === "VIDEO") sendNative({ t: "olay", o: o, ms: Math.round(performance.now()), ct: +e.target.currentTime.toFixed(1), dur: Math.round(e.target.duration || 0), rek: !!document.querySelector(".ad-showing,.ad-interrupting,ytm-promoted-video-renderer,.ytp-ad-player-overlay"), ist: cizelge() });
  }, true);
  if (top === self) setInterval(() => {
    const v = document.querySelector("video");
    const gv = performance.getEntriesByType("resource").filter((r) => /googlevideo\.com\/videoplayback/.test(r.name));
    const e = document.querySelector("ytm-player-error-message-renderer,.player-error-message-container,.ytp-error,ytm-mealbar-promo-renderer");
    sendNative({ t: "olcum", y: location.href.slice(0, 60), v: !!v, ct: v && +v.currentTime.toFixed(1), dur: v && isFinite(v.duration) ? Math.round(v.duration) : -1, p: v && v.paused,
      rs: v && v.readyState, ns: v && v.networkState, err: v && v.error && v.error.message, buf: v && v.buffered.length ? +v.buffered.end(v.buffered.length - 1).toFixed(1) : 0,
      gv: gv.length, h: document.hidden, hata: e ? e.innerText.replace(/\s+/g, " ").slice(0, 120) : "" });
  }, 5000);
  if (top === self) {
    try {
      const port = browser.runtime.connectNative("boyraz");
      port.onMessage.addListener((msg) => {
        if (msg && msg.t === "sonda") sonda(msg.k);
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
