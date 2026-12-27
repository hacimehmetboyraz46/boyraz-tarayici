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

  if (top === self && /^(www|m|music)\.youtube\.com$/.test(location.hostname)) for (const ms of [300, 4000]) setTimeout(() => {
    const w = window.wrappedJSObject, n = performance.getEntriesByType("navigation")[0] || {}, d = Object.getOwnPropertyDescriptor(w, "ytInitialPlayerResponse");
    sendNative({ t: "tuzak", ms: ms, var: !!(d && d.get), tur: n.type, bekle: Math.round((n.responseStart || 0) - (n.fetchStart || 0)), an: Math.round(performance.now()) });
  }, ms);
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
      port.onMessage.addListener((msg) => { if (msg && msg.t === "vid") vidCmd(msg, port); });
    } catch (e) {}
  }
})();
