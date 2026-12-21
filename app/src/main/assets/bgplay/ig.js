// Boyraz Tarayıcı: Instagram gönderisindeki video/fotoğraf adreslerini uygulamaya verir (indirme için).
(function () {
  if (top !== self) return;
  let port;
  try { port = browser.runtime.connectNative("boyraz"); } catch (e) { return; }

  const ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
  // Gönderi kodu: /p/KOD, /reel/KOD … ("/reels/audio/…" gibi ses bağlantıları gönderi değil).
  const CODE_RE = /\/(?:p|reels?|tv)\/([A-Za-z0-9_-]{6,})/;
  const CODE = { exec: (h) => { const m = CODE_RE.exec(h || ""); return m && !/^(audio|explore|tags?)$/i.test(m[1]) && !/\/audio\//.test(h) ? m : null; } };
  // Ekranda en çok görünen öğe (akışta o an izlenen gönderi).
  function mostVisible(els) {
    let bestEl = null, bestArea = 0;
    const vh = innerHeight, vw = innerWidth;
    for (const el of els) {
      const r = el.getBoundingClientRect();
      const w = Math.max(0, Math.min(r.right, vw) - Math.max(r.left, 0));
      const h = Math.max(0, Math.min(r.bottom, vh) - Math.max(r.top, 0));
      if (w * h > bestArea) { bestArea = w * h; bestEl = el; }
    }
    return bestEl;
  }
  // Öğeye en yakın gönderi bağlantısı: içinden yukarı çıkarak ilk bağlantı bulunan kapta,
  // ekrandaki konumu öğeye en yakın olanı seç (başka gönderinin bağlantısını almamak için).
  function codeNear(el) {
    const er = el.getBoundingClientRect();
    const cy = (er.top + er.bottom) / 2;
    const sel = 'a[href*="/p/"],a[href*="/reel/"],a[href*="/reels/"],a[href*="/tv/"]';
    for (let n = el, i = 0; n && i < 30; n = n.parentElement, i++) {
      if (!n.querySelectorAll) continue;
      let best = null, bestD = Infinity;
      for (const a of n.querySelectorAll(sel)) {
        const m = CODE.exec(a.getAttribute("href") || "");
        if (!m) continue;
        const r = a.getBoundingClientRect();
        // Bağlantı gizli olabilir (0 boyut): o zaman öğenin kendisi kabul et.
        const ay = r.height ? (r.top + r.bottom) / 2 : cy;
        const dist = Math.abs(ay - cy);
        if (dist < bestD) { bestD = dist; best = m[1]; }
      }
      if (best) return best;
    }
    return null;
  }
  const shortcode = () => {
    const m = CODE.exec(location.pathname);
    if (m) return m[1];
    // Ana akış / keşfet: ekranda görünen gönderinin bağlantısını bul.
    // Önce görünen video, yoksa görünen gönderi kutusu / resim.
    const v = mostVisible(document.querySelectorAll("video"));
    const el = v || mostVisible(document.querySelectorAll("article")) || mostVisible(document.querySelectorAll("main img"));
    return el ? codeNear(el) : null;
  };
  const mediaId = (c) => {
    let id = 0n;
    for (const ch of c.slice(0, 11)) id = id * 64n + BigInt(ALPHA.indexOf(ch));
    return id.toString();
  };
  const cookie = (n) => {
    const m = document.cookie.match(new RegExp("(?:^|; )" + n + "=([^;]*)"));
    return m ? decodeURIComponent(m[1]) : "";
  };
  // Sayfanın kendi oturumuyla (giriş çerezleriyle) istek at.
  const get = async (url, headers) => {
    const f = typeof content !== "undefined" && content.fetch ? content.fetch : fetch;
    const r = await f(url, { credentials: "include", headers: headers || {} });
    if (!r.ok) throw new Error("Instagram " + r.status + " yanıtı verdi");
    return await r.text();
  };
  const best = (list) =>
    (list || []).slice().sort((a, b) => (b.width || 0) * (b.height || 0) - (a.width || 0) * (a.height || 0))[0];

  function fromApiItem(m, out) {
    if (m.carousel_media && m.carousel_media.length) {
      m.carousel_media.forEach((c) => fromApiItem(c, out));
      return;
    }
    const v = best(m.video_versions);
    if (v && v.url) {
      out.push({ v: true, url: v.url, w: v.width || 0, h: v.height || 0 });
      return;
    }
    const i = best(m.image_versions2 && m.image_versions2.candidates);
    if (i && i.url) out.push({ v: false, url: i.url, w: i.width || 0, h: i.height || 0 });
  }

  async function viaApi(code) {
    // Telefon sitesi ve masaüstü sitesi farklı uygulama kimliği kullanıyor: ikisini de dene.
    let txt = null, err = null;
    for (const app of ["1217981644879628", "936619743392459"]) {
      try {
        txt = await get("/api/v1/media/" + mediaId(code) + "/info/", {
          "X-IG-App-ID": app,
          "X-Requested-With": "XMLHttpRequest",
          "X-CSRFToken": cookie("csrftoken"),
          "X-ASBD-ID": "129477",
        });
        break;
      } catch (e) { err = e; }
    }
    if (txt === null) throw err;
    const j = JSON.parse(txt);
    const m = j.items && j.items[0];
    if (!m) throw new Error("Gönderi bulunamadı");
    const items = [];
    fromApiItem(m, items);
    return {
      title: (m.caption && m.caption.text) || "",
      user: (m.user && m.user.username) || "",
      items: items,
    };
  }

  const unq = (s) => { try { return JSON.parse('"' + s + '"'); } catch (e) { return s; } };

  async function viaEmbed(code) {
    const html = await get("/p/" + code + "/embed/captioned/");
    const items = [];
    let m = html.match(/"video_url":"((?:[^"\\]|\\.)*)"/);
    if (m) items.push({ v: true, url: unq(m[1]), w: 0, h: 0 });
    if (!items.length) {
      m = html.match(/\\"video_url\\":\\"((?:[^"\\]|\\\\.)*?)\\"/);
      if (m) items.push({ v: true, url: unq(unq(m[1])), w: 0, h: 0 });
    }
    if (!items.length) {
      m = html.match(/class="EmbeddedMediaImage"[^>]*src="([^"]+)"/);
      if (m) items.push({ v: false, url: m[1].replace(/&amp;/g, "&"), w: 0, h: 0 });
    }
    const u = html.match(/class="UsernameText"[^>]*>([^<]+)</);
    return { title: "", user: u ? u[1] : "", items: items };
  }

  function fromPage() {
    const items = [];
    const vis = mostVisible(document.querySelectorAll("video"));
    for (const v of vis ? [vis] : []) {
      const s = v.currentSrc || v.src;
      if (s && s.startsWith("http")) items.push({ v: true, url: s, w: v.videoWidth || 0, h: v.videoHeight || 0 });
    }
    const og = document.querySelector('meta[property="og:video"],meta[property="og:video:secure_url"]');
    if (!items.length && og && og.content) items.push({ v: true, url: og.content, w: 0, h: 0 });
    return { title: "", user: "", items: items };
  }

  let lastCode = "";
  async function info() {
    const code = shortcode();
    if (!code) {
      const r = fromPage();
      if (r.items.length) return r;
      throw new Error("Ekrandaki gönderi bulunamadı. Gönderinin sağ üstündeki ••• menüsünden \"Gönderiye git\"e dokun, sonra tekrar indir");
    }
    lastCode = code;
    const errs = [];
    for (const f of [viaApi, viaEmbed]) {
      try {
        const r = await f(code);
        if (r.items.length) return r;
      } catch (e) { errs.push(String(e && e.message || e)); }
    }
    const r = fromPage();
    if (r.items.length) return r;
    throw new Error(errs[0] || "Bu gönderide indirilecek bir şey bulunamadı");
  }

  // ---- Videoya dokununca tam ekran oynatıcı (Instagram uygulamasındaki gibi):
  // oynat/durdur, ileri-geri sarma çubuğu ve ses. Instagram sitesinde dokunmak sadece durduruyordu.
  function videoAt(x, y, target) {
    // Dokunulan yerin altındaki video (üstünde Instagram'ın saydam katmanı olabilir).
    for (let n = target, i = 0; n && i < 12; n = n.parentElement, i++) {
      const vids = n.querySelectorAll ? n.querySelectorAll("video") : [];
      for (const v of vids) {
        const r = v.getBoundingClientRect();
        if (x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) return v;
      }
      if (n.tagName === "VIDEO") return n;
    }
    return null;
  }
  const fsEl = () => document.fullscreenElement || document.mozFullScreenElement;
  // Yalnızca ana akıştaki gönderi videolarında. Hikâyeler, Reels, mesajlar vb. Instagram'ın kendi
  // dokunma mantığıyla çalışsın (hikâyede dokunmak = sonraki hikâye).
  const inFeed = () => location.pathname === "/" || location.pathname === "";
  document.addEventListener("click", (e) => {
    if (fsEl() || !inFeed()) return;
    if (document.querySelector('section [role="dialog"], div[role="dialog"]')) return;
    const v = videoAt(e.clientX, e.clientY, e.target);
    if (!v || !v.closest("article")) return;
    // Küçük düğmelere (ses, etiket) dokunuş Instagram'da kalsın; videonun üstünü kaplayan katman sayılmaz.
    const ctl = e.target.closest && e.target.closest('button,a,[role="button"],[role="link"],svg');
    if (ctl) {
      const c = ctl.getBoundingClientRect(), r = v.getBoundingClientRect();
      if (c.width * c.height < 0.4 * r.width * r.height) return;
    }
    e.preventDefault();
    e.stopImmediatePropagation();
    try {
      v.controls = true;
      v.muted = false;
      const p = v.requestFullscreen ? v.requestFullscreen() : v.mozRequestFullScreen();
      if (p && p.catch) p.catch(() => { v.controls = false; });
      if (v.paused) v.play();
    } catch (err) {
      v.controls = false;
    }
  }, true);
  document.addEventListener("fullscreenchange", () => {
    if (fsEl()) return;
    for (const v of document.querySelectorAll("video[controls]")) v.controls = false;
  }, true);

  // ---- Ev simgesi Instagram uygulamasındaki gibi:
  // akıştayken ilk basış en üste kaydırır (yenilemez), en üstteyken basış yeniler.
  // Başka sayfadan ev simgesiyle dönünce akışta bakılan yer korunur.
  let feedY = 0;
  setInterval(() => { if (inFeed() && !fsEl()) feedY = scrollY; }, 500);
  function homeLink(t) {
    const a = t.closest && t.closest("a[href]");
    if (!a) return null;
    const h = a.getAttribute("href");
    return h === "/" || h === "https://www.instagram.com/" ? a : null;
  }
  document.addEventListener("click", (e) => {
    if (!homeLink(e.target)) return;
    if (inFeed()) {
      if (scrollY > 120) {
        e.preventDefault();
        e.stopImmediatePropagation();
        scrollTo({ top: 0, behavior: "smooth" });
      }
      return; // en üstteyse Instagram yenilesin
    }
    // Başka sayfadan akışa dönüş: akış hâlâ geçmişte bir önceki sayfaysa geri git (yenileme olmaz).
    if (sessionStorage.getItem("boyrazFrom") === "/" && history.length > 1 && feedY > 0) {
      e.preventDefault();
      e.stopImmediatePropagation();
      history.back();
      return;
    }
    // Değilse Instagram yüklesin, sonra eski yere kaydır.
    const want = feedY;
    let n = 0;
    const t = setInterval(() => {
      if (++n > 30) return clearInterval(t);
      if (inFeed() && document.body.scrollHeight > want + innerHeight) {
        scrollTo(0, want);
        clearInterval(t);
      }
    }, 200);
  }, true);
  // Akıştan hangi sayfaya geçildiğini hatırla (yalnızca bir adım: akış → profil/gönderi).
  let lastPath = location.pathname;
  setInterval(() => {
    if (location.pathname !== lastPath) {
      sessionStorage.setItem("boyrazFrom", lastPath === "/" ? "/" : "x");
      lastPath = location.pathname;
    }
  }, 300);

  // ---- Uygulama gibi: "uygulamayı kullan" şeritleri gizli, aşağı çekince yenile.
  const NAG = /^(Uygulamayı kullan|Uygulamada aç|Instagram uygulamasında aç|Use the app|Open in app|Open Instagram|Uygulamayı aç)$/i;
  function clean() {
    try {
      // "Uygulamayı kullan" şeritleri: yazının en yakın sabit (fixed/sticky) kabını gizle.
      for (const el of document.querySelectorAll("a,button,div[role='button']")) {
        if (el.childElementCount > 1 || !NAG.test((el.textContent || "").trim())) continue;
        let n = el;
        for (let i = 0; n && i < 8; n = n.parentElement, i++) {
          const pos = getComputedStyle(n).position;
          if (pos !== "fixed") continue;
          // Yalnızca küçük şerit: sayfanın büyük kısmını kaplayan kaba asla dokunma.
          const r = n.getBoundingClientRect();
          if (r.height > 0 && r.height < innerHeight * 0.25 && !n.querySelector("article,video,main")) {
            n.style.setProperty("display", "none", "important");
          }
          break;
        }
      }
    } catch (e) {}
  }
  let cleanT = 0;
  new MutationObserver(() => {
    if (cleanT) return;
    cleanT = setTimeout(() => { cleanT = 0; clean(); }, 400);
  }).observe(document.documentElement, { childList: true, subtree: true });
  clean();

  // Aşağı çekip yenileme (yalnızca akışın en üstünde).
  let pullY = -1, pullD = 0, pullTip = null;
  addEventListener("touchstart", (e) => {
    pullY = inFeed() && scrollY <= 0 && e.touches.length === 1 ? e.touches[0].clientY : -1;
    pullD = 0;
  }, { passive: true, capture: true });
  addEventListener("touchmove", (e) => {
    if (pullY < 0) return;
    pullD = e.touches[0].clientY - pullY;
    if (pullD > 30) {
      if (!pullTip) {
        pullTip = document.createElement("div");
        pullTip.style.cssText = "position:fixed;top:12px;left:50%;transform:translateX(-50%);z-index:2147483647;" +
          "background:#5B6CFF;color:#fff;font:600 14px sans-serif;padding:8px 16px;border-radius:999px;" +
          "box-shadow:0 4px 16px rgba(0,0,0,.35);transition:opacity .2s";
        document.documentElement.appendChild(pullTip);
      }
      pullTip.textContent = pullD > 110 ? "Bırak, yenilensin" : "Yenilemek için çek";
      pullTip.style.opacity = String(Math.min(1, pullD / 110));
    }
  }, { passive: true, capture: true });
  addEventListener("touchend", () => {
    const go = pullY >= 0 && pullD > 110 && scrollY <= 0;
    pullY = -1;
    if (pullTip) {
      if (go) pullTip.textContent = "Yenileniyor…";
      else { pullTip.remove(); pullTip = null; }
    }
    if (go) location.reload();
  }, { passive: true, capture: true });

  port.onMessage.addListener(async (msg) => {
    if (msg && msg.t === "vid") { vidCmd(msg, port); return; }
    // Uygulama arka plana geçince / ana ekrana dönünce: her şeyi durdur.
    if (msg && msg.t === "pause") {
      for (const m of document.querySelectorAll("video,audio")) { try { m.pause(); } catch (e) {} }
      return;
    }
    if (!msg || msg.t !== "ig") return;
    let res;
    try {
      const r = await info();
      res = { t: "igres", ok: true, title: r.title, user: r.user, items: r.items, code: lastCode };
    } catch (e) {
      res = { t: "igres", ok: false, err: String((e && e.message) || e) };
    }
    try { port.postMessage(res); } catch (e) {}
  });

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
  function vidCmd(msg, port) {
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
})();
