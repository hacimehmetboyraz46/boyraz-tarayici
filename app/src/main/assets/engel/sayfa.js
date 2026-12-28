// Boyraz Tarayıcı — TV motorunda (WebView) her sayfaya, sayfadan önce giren yardımcı.
(function () {
  const K = window.boyrazTV;
  if (!K) return;
  // Sayfanın kendi betikleri bu kapıyı görmesin.
  try { delete window.boyrazTV; } catch (e) {}

  const isTop = window === window.top;
  const host = location.hostname;
  const ytTv = /(^|\.)youtube\.com$/.test(host) && location.pathname.startsWith("/tv");

  // ---------------------------------------------------------------- uygulamayla konuşma
  // Telefondaki eklentiyle aynı betikler kullanılsın diye eklenti arayüzünün küçük bir taklidi.
  const listeners = [];
  const browser = {
    runtime: {
      sendNativeMessage(_, m) {
        try {
          if (m.t === "tvnav" || m.t === "resume") return Promise.resolve(JSON.parse(K.sor(JSON.stringify(m))));
          K.mesaj(JSON.stringify(m));
        } catch (e) {}
        return Promise.resolve(null);
      },
      connectNative() {
        return {
          onMessage: { addListener(f) { listeners.push(f); } },
          postMessage(m) { try { K.mesaj(JSON.stringify(m)); } catch (e) {} },
        };
      },
    },
  };

  // ---------------------------------------------------------------- YouTube reklamları
  // Video bilgisi okunurken reklam yerleri çıkarılır; oynatıcı reklam olduğunu hiç görmez.
  if (/(^|\.)youtube(-nocookie)?\.com$/.test(host) && !K.kapali()) {
    const parse = JSON.parse;
    const isAd = (x) => !!(x && (x.adSlotRenderer || x.tvMastheadRenderer || x.promotedSparklesWebRenderer));
    const shelf = (l) => {
      if (!Array.isArray(l)) return l;
      const r = l.filter((x) => !isAd(x));
      for (const x of r) {
        const h = x && x.shelfRenderer && x.shelfRenderer.content && x.shelfRenderer.content.horizontalListRenderer;
        if (h && Array.isArray(h.items)) h.items = h.items.filter((i) => !isAd(i));
      }
      return r;
    };
    const clean = (o) => {
      if (!o || typeof o !== "object") return o;
      if (o.adPlacements) o.adPlacements = [];
      if (o.playerAds) o.playerAds = [];
      if (o.adSlots) o.adSlots = [];
      if (o.playerResponse) clean(o.playerResponse);
      const c = o.contents;
      const lists = [
        c && c.sectionListRenderer,
        c && c.tvBrowseRenderer && c.tvBrowseRenderer.content && c.tvBrowseRenderer.content.tvSurfaceContentRenderer &&
          c.tvBrowseRenderer.content.tvSurfaceContentRenderer.content &&
          c.tvBrowseRenderer.content.tvSurfaceContentRenderer.content.sectionListRenderer,
        o.continuationContents && o.continuationContents.sectionListContinuation,
      ];
      for (const l of lists) if (l && l.contents) l.contents = shelf(l.contents);
      if (Array.isArray(o.entries)) {
        o.entries = o.entries.filter((e) => {
          const r = e && e.command && e.command.reelWatchEndpoint;
          return !(r && r.adClientParams && r.adClientParams.isAd);
        });
      }
      return o;
    };
    JSON.parse = function (t, r) {
      const o = parse.call(this, t, r);
      try { return clean(o); } catch (e) { return o; }
    };
  }

  // ---------------------------------------------------------------- reklam boşluklarını gizleme
  const sheets = [];
  function addCss(t) {
    if (!t) return;
    try {
      const s = new CSSStyleSheet();
      s.replaceSync(t);
      sheets.push(s);
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, s];
    } catch (e) {
      const el = document.createElement("style");
      el.textContent = t;
      (document.head || document.documentElement || document).appendChild(el);
    }
  }
  if (host && !ytTv) {
    try { addCss(K.stil(host)); } catch (e) {}
    // Sayfada görülen sınıf ve kimlikler için genel gizleme kuralları (özet biçimi uBO Lite ile aynı).
    const seen = new Set();
    let found = [], nodes = [], timer = 0;
    const hash = (type, s) => {
      const len = s.length, step = (len + 7) >>> 3;
      let h = ((type << 5) + type) ^ len;
      for (let i = 0; i < len; i += step) h = ((h << 5) + h) ^ s.charCodeAt(i);
      return h & 0xffff;
    };
    const add = (type, s) => {
      const h = hash(type, s);
      if (!seen.has(h)) { seen.add(h); found.push(h); }
    };
    const read = (el) => {
      if (typeof el.id === "string" && el.id) add(0x23, el.id.trim());
      const c = el.getAttribute && el.getAttribute("class");
      if (c) for (const t of c.split(/\s+/)) if (t) add(0x2e, t);
    };
    const flush = () => {
      timer = 0;
      const l = nodes;
      nodes = [];
      let n = 0;
      for (const el of l) {
        read(el);
        if (!el.firstElementChild) continue;
        for (const x of el.querySelectorAll("[id],[class]")) { read(x); if (++n > 6000) break; }
      }
      if (found.length) {
        const f = found;
        found = [];
        try { addCss(K.genel(host, JSON.stringify(f))); } catch (e) {}
      }
    };
    const later = () => { if (!timer) timer = setTimeout(flush, 200); };
    const start = () => {
      if (!document.documentElement) return;
      const lost = sheets.filter((s) => !document.adoptedStyleSheets.includes(s));
      if (lost.length) document.adoptedStyleSheets = [...document.adoptedStyleSheets, ...lost];
      nodes.push(document.documentElement);
      flush();
      new MutationObserver((ms) => {
        for (const m of ms) {
          if (m.type === "childList") { for (const a of m.addedNodes) if (a.nodeType === 1) nodes.push(a); }
          else read(m.target);
        }
        if (nodes.length || found.length) later();
      }).observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ["class", "id"] });
    };
    if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start, { once: true });
    else start();
  }

  // ---------------------------------------------------------------- YouTube'un TV sayfası
  let eski = false; try { eski = !!localStorage.getItem("byzEski"); } catch (e) {}
  if (ytTv && !eski) {
    // YouTube bazı parçalarına odağı "kaydırma" demeden veriyor. Tarayıcı da odağı alan parça görünsün diye bütün
    // çerçeveyi yukarı itiyor; YouTube bunu geri almadığından üst kısım ekranın dışında kalıyordu.
    const odak = HTMLElement.prototype.focus;
    HTMLElement.prototype.focus = function () { return odak.call(this, { preventScroll: true }); };
    // Başka bir yoldan itilirse de yerine döner. YouTube listelerini kendi yürütür; ekranı kaplayan çerçeveler hiç kaymaz.
    addEventListener("scroll", (e) => {
      const x = e.target === document ? document.scrollingElement : e.target;
      if (!x || (!x.scrollTop && !x.scrollLeft)) return;
      const r = x.getBoundingClientRect();
      if (e.target === document || x.id === "container" || (r.width >= innerWidth - 2 && r.height >= innerHeight - 2)) x.scrollTop = x.scrollLeft = 0;
    }, true);

    // Arama sonuçlarının üstünde, telefondaki YouTube'da olan sekmeler. Şeridi YouTube'un kendisi çizer ve gezdirir;
    // burada yalnızca sunucunun yanıtına eklenir. Süzgeçler YouTube'un kendi arama süzgeçleridir.
    // TUMU ve IZLENMEYEN süzmez; aramanın sekmeden mi geldiğini ve hangi sekme olduğunu ayırt etmeye yarar.
    const TUMU = "CAA=", IZLENMEYEN = "EgA=";
    const SEKMELER = [
      ["Tümü", TUMU], ["Shorts", "EgIQCQ=="], ["İzlenmeyenler", IZLENMEYEN], ["Videolar", "EgIQAQ=="],
      ["Son yüklenenler", "EgIIAw=="], ["Canlı", "EgJAAQ=="], ["Kanallar", "EgIQAg=="], ["Oynatma listeleri", "EgIQAw=="],
    ];
    const parse = JSON.parse, yaz = JSON.stringify;
    let aramalar = [];        // son aramalar, en yenisi başta
    let izlenmeyen = false;   // ekrandaki sonuçlar "İzlenmeyenler" sekmesinin mi

    JSON.stringify = function (o) {
      try {
        if (o && typeof o.query === "string" && o.query && o.context && o.context.client) {
          aramalar = [{ q: o.query, p: decodeURIComponent(o.params || "") }, ...aramalar].slice(0, 12);
        }
      } catch (e) {}
      return yaz.apply(this, arguments);
    };

    const izlendi = (x) => /"(percentDurationWatched|startPercent)":[1-9]/.test(yaz(x));
    const ayikla = (l) => { if (izlenmeyen && l && Array.isArray(l.items)) l.items = l.items.filter((x) => !izlendi(x)); };

    const sekmeler = (o) => {
      const s = o.contents && o.contents.sectionListRenderer;
      if (!s || !Array.isArray(s.contents) || o.estimatedResults === undefined || !aramalar.length) return;
      // YouTube bir gün kendi sekmelerini koyarsa ikincisi eklenmesin.
      if (s.contents.some((x) => x.chipCloudRenderer || (x.shelfRenderer && (x.shelfRenderer.headerRenderer || {}).chipCloudRenderer))) return;
      const raf = (s.contents.find((x) => x.shelfRenderer) || {}).shelfRenderer;
      // Yazarken birkaç arama birden yolda olabilir: yanıt, başlığında adı geçen aramanındır.
      const baslik = raf ? yaz(raf.headerRenderer || "").toLowerCase() : "";
      const a = aramalar.filter((x) => baslik.includes(x.q.toLowerCase())).sort((x, y) => y.q.length - x.q.length)[0] || aramalar[0];
      const secili = SEKMELER.findIndex((x) => x[1] === a.p);
      const serit = {
        chipCloudRenderer: {
          selectedIndex: Math.max(0, secili),
          chips: SEKMELER.map(([ad, p], i) => ({
            chipCloudChipRenderer: {
              text: { simpleText: ad },
              style: { styleType: "STYLE_DEFAULT" },
              isSelected: i === Math.max(0, secili),
              navigationEndpoint: { searchEndpoint: { query: a.q, params: encodeURIComponent(p) } },
            },
          })),
        },
      };
      izlenmeyen = a.p === IZLENMEYEN;
      // Yeni aramada seçim ilk videoda başlar, sekmeler bir yukarıdadır; sekme değiştirilince seçim sekmede kalır.
      if (raf && raf.content) {
        ayikla(raf.content.horizontalListRenderer);
        raf.headerRenderer = serit;
        raf.focusContent = secili < 0;
      } else {
        s.contents.unshift(serit);
        s.selectedIndex = secili < 0 && s.contents.length > 1 ? 1 : 0;
      }
    };

    JSON.parse = function () {
      const o = parse.apply(this, arguments);
      try {
        if (o && o.contents) sekmeler(o);
        else if (o && o.continuationContents) ayikla(o.continuationContents.horizontalListContinuation);
      } catch (e) {}
      return o;
    };
  }

  // ---------------------------------------------------------------- uyku ve sponsor atlama
  let paused = [], asleep = false;
  function sleep(on) {
    if (on === asleep) return;
    asleep = on;
    if (on) {
      paused = [...document.querySelectorAll("video,audio")].filter((v) => !v.paused && !v.ended);
      paused.forEach((v) => v.pause());
    } else {
      paused.forEach((v) => v.play().catch(() => {}));
      paused = [];
    }
    for (const f of document.querySelectorAll("iframe")) {
      try { f.contentWindow.postMessage({ boyrazUyku: on }, "*"); } catch (e) {}
    }
  }
  addEventListener("message", (e) => {
    if (e.source === window.parent && !isTop && e.data && typeof e.data.boyrazUyku === "boolean") sleep(e.data.boyrazUyku);
  });

  let skip = null;
  document.addEventListener("timeupdate", (e) => {
    const v = e.target;
    if (!skip || v.tagName !== "VIDEO" || !location.href.includes(skip.v)) return;
    for (const s of skip.s) {
      if (!s.done && v.currentTime >= s.a && v.currentTime < s.b - 0.5 && (!s.d || Math.abs(v.duration - s.d) < 5)) {
        s.done = true;
        v.currentTime = s.b;
        browser.runtime.sendNativeMessage("", { t: "atlandi" });
      }
    }
  }, true);

  document.addEventListener("boyraz-komut", (e) => {
    const m = e.detail || {};
    if (m.t === "uyu") sleep(true);
    else if (m.t === "uyan") sleep(false);
    else if (m.t === "atla") skip = { v: m.v, s: m.s };
    else listeners.forEach((f) => f(m));
  });

  /*BG*/

  /*TV*/
})();
