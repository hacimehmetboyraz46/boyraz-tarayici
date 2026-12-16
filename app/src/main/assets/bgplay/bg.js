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
  document.addEventListener("playing", () => send("play"), true);
  const onStop = () => setTimeout(() => { if (!anyPlaying()) send("pause"); }, 300);
  document.addEventListener("pause", onStop, true);
  document.addEventListener("ended", onStop, true);
  window.addEventListener("pagehide", () => send("pause"), true);
})();
