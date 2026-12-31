// Boyraz Tarayıcı — TV kumandası: ya fare imleci (düğmelere kendiliğinden oturur) ya da düğmeden düğmeye gezinme.
(function () {
  // YouTube'un TV arayüzü (youtube.com/tv) tuşları kendisi yönetir.
  if (/(^|\.)youtube\.com$/.test(location.hostname) && location.pathname.startsWith("/tv")) return;

  let on = false;      // düğmeden düğmeye gezinme
  let imlec = false;   // fare imleci
  function ask(n) {
    browser.runtime.sendNativeMessage("boyraz", { t: "tvnav" }).then(
      (r) => {
        on = r === true;
        imlec = !!(r && r.imlec);
        if (imlec && !isTop) parent.postMessage({ boyrazVarim: true }, "*");
      },
      () => { if (n < 6) setTimeout(() => ask(n + 1), 700); });
  }
  ask(0);

  const toApp = (m) => { try { browser.runtime.sendNativeMessage("boyraz", m).catch(() => {}); } catch (e) {} };
  const isTop = window === window.top;

  const SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,video,iframe,' +
    '[role=button],[role=link],[role=tab],[role=menuitem],[role=option],[role=checkbox],[role=switch],[role=radio],' +
    '[onclick],[tabindex]:not([tabindex="-1"]),[contenteditable=""],[contenteditable="true"]';

  let cur = null, ring = null, timer = 0, idle = 0;
  let ustTam = false;   // bu gömülü oynatıcıyı üst sayfa tam ekran yaptı
  let icerde = true;    // kumanda bu pencerenin içinde
  let giren = null;     // kumandanın içine girdiği gömülü oynatıcı (iframe)

  // ---------------------------------------------------------------- aday düğmeler

  function usable(el, r) {
    if (r.width < 8 || r.height < 8) return false;
    if (r.bottom < -innerHeight || r.top > 2 * innerHeight) return false;
    if (r.right < -innerWidth / 2 || r.left > 1.5 * innerWidth) return false;
    const s = getComputedStyle(el);
    if (s.visibility === "hidden" || s.display === "none" || s.pointerEvents === "none") return false;
    if (+s.opacity === 0 && el.tagName !== "INPUT") return false;
    // Açık bir pencere (çerez, giriş vb.) altında kalanları atla.
    const x = r.left + r.width / 2, y = r.top + r.height / 2;
    if (el.tagName !== "VIDEO" && x >= 0 && y >= 0 && x < innerWidth && y < innerHeight) {
      const top = document.elementFromPoint(x, y);
      if (top && top !== el && !el.contains(top) && !top.contains(el)) {
        const t = top.getBoundingClientRect();
        if (t.width * t.height > innerWidth * innerHeight * 0.55) return false;
      }
    }
    return true;
  }

  function candidates() {
    if (!document.body) return [];
    const set = new Set(document.querySelectorAll(SEL));
    // Düğme gibi davranan ama düğme olarak işaretlenmemiş kutular (imleci "el" olanlar).
    let n = 0;
    for (const el of document.body.getElementsByTagName("*")) {
      if (++n > 3500) break;
      if (set.has(el)) continue;
      const r = el.getBoundingClientRect();
      if (r.width < 8 || r.height < 8 || r.bottom < 0 || r.top > 1.6 * innerHeight) continue;
      if (getComputedStyle(el).cursor !== "pointer") continue;
      const p = el.parentElement;
      if (p && getComputedStyle(p).cursor === "pointer") continue;
      if (el.closest(SEL) || el.querySelector(SEL)) continue;
      set.add(el);
    }
    let list = [];
    for (const el of set) {
      const r = el.getBoundingClientRect();
      if (usable(el, r)) list.push({ el, r, a: r.width * r.height });
    }
    // İç içe olanlarda içtekini tut (ör. kartın içindeki bağlantı).
    list = list.filter((c) => !list.some((d) => d !== c && c.el.contains(d.el) && d.a > c.a * 0.6));
    return list;
  }

  function inView(el) {
    const r = el.getBoundingClientRect();
    return r.width > 0 && r.bottom > 0 && r.top < innerHeight && r.right > 0 && r.left < innerWidth;
  }

  function first() {
    let best = null, bs = Infinity;
    for (const c of candidates()) {
      const r = c.r;
      if (r.top < 0 || r.top > innerHeight || r.left < 0 || r.left > innerWidth) continue;
      // Sol üste en yakın; küçücük simgeler yerine içerik düğmeleri öncelikli.
      const s = r.top + r.left * 0.3 + (r.height < 40 ? 120 : 0);
      if (s < bs) { bs = s; best = c.el; }
    }
    return best;
  }

  function pick(dir, f, list) {
    const fx = (f.left + f.right) / 2, fy = (f.top + f.bottom) / 2;
    let best = null, bs = Infinity;
    for (const c of list) {
      if (c.el === cur) continue;
      const r = c.r;
      const x = (r.left + r.right) / 2, y = (r.top + r.bottom) / 2;
      let main, cross, off;
      if (dir === "down" || dir === "up") {
        if (dir === "down" && !(y > fy + 4 && r.top >= f.top + f.height * 0.5)) continue;
        if (dir === "up" && !(y < fy - 4 && r.bottom <= f.top + f.height * 0.5)) continue;
        main = dir === "down" ? Math.max(0, r.top - f.bottom) : Math.max(0, f.top - r.bottom);
        cross = Math.max(0, r.left - f.right, f.left - r.right);
        off = Math.abs(x - fx);
      } else {
        if (dir === "right" && !(x > fx + 4 && r.left >= f.left + f.width * 0.5)) continue;
        if (dir === "left" && !(x < fx - 4 && r.right <= f.left + f.width * 0.5)) continue;
        main = dir === "right" ? Math.max(0, r.left - f.right) : Math.max(0, f.left - r.right);
        cross = Math.max(0, r.top - f.bottom, f.top - r.bottom);
        if (cross > Math.max(f.height, 90)) continue;
        off = Math.abs(y - fy);
      }
      const score = main + cross * 4 + off * 0.2 + (cross > 0 ? 40 : 0);
      if (score < bs) { bs = score; best = c; }
    }
    return best;
  }

  // ---------------------------------------------------------------- seçim çerçevesi

  function draw() {
    if (!ring) return;
    // Tuşlar gömülü oynatıcının içindeyse çerçeveyi yalnızca o gösterir; tam ekranda hiç gösterilmez.
    const baskasinda = (cur && cur.tagName === "IFRAME" && (giren === cur || document.activeElement === cur)) || (!isTop && (!icerde || !document.hasFocus()));
    if (!cur || !cur.isConnected || baskasinda || ustTam || document.fullscreenElement) { ring.style.display = "none"; return; }
    const r = cur.getBoundingClientRect();
    ring.style.display = "block";
    ring.style.left = (r.left - 4) + "px";
    ring.style.top = (r.top - 4) + "px";
    ring.style.width = (r.width + 8) + "px";
    ring.style.height = (r.height + 8) + "px";
  }

  function show() {
    if (!ring) {
      ring = document.createElement("div");
      ring.style.cssText = "position:fixed!important;pointer-events:none!important;z-index:2147483647!important;" +
        "border:3px solid #fff!important;border-radius:10px!important;box-sizing:border-box!important;margin:0!important;" +
        "box-shadow:0 0 0 3px #5B6CFF,0 0 18px 5px rgba(91,108,255,.65)!important;background:transparent!important";
    }
    const host = document.fullscreenElement && document.fullscreenElement.tagName !== "VIDEO"
      ? document.fullscreenElement : document.documentElement;
    if (ring.parentNode !== host) host.appendChild(ring);
    ring.style.opacity = "1";
    draw();
    clearInterval(timer);
    timer = setInterval(draw, 250);
    // Video oynarken çerçeve birkaç saniye sonra kaybolur.
    clearTimeout(idle);
    idle = setTimeout(() => {
      if (ring && watching()) ring.style.opacity = "0";
    }, 3500);
  }
  addEventListener("scroll", draw, true);

  function ensureVisible(el) {
    const r = el.getBoundingClientRect();
    if (r.top < innerHeight * 0.1 || r.bottom > innerHeight * 0.9 || r.left < 0 || r.right > innerWidth) {
      // Gömülü oynatıcıda üst sayfa da kayar; video ekranda dururken yerinden oynamasın.
      el.scrollIntoView({ block: isTop ? "center" : "nearest", inline: "nearest" });
    }
  }

  const fare = (el, ad, kabarcik, nereye = null) => {
    const r = el.getBoundingClientRect(), o = { bubbles: kabarcik, relatedTarget: nereye, clientX: r.left + r.width / 2, clientY: r.top + r.height / 2 };
    try {
      el.dispatchEvent(new PointerEvent(ad.replace("mouse", "pointer"), { pointerType: "mouse", ...o }));
      el.dispatchEvent(new MouseEvent(ad, o));
    } catch (e) {}
  };

  /** Seçim düğmeden ayrıldı: üzerine gelince açılan etiketi kapansın. Aynı menünün içinde gezerken menü açık kalır. */
  function leave(el, nereye = null) {
    if (!el || !el.isConnected) return;
    fare(el, "mouseout", true, nereye);
    for (let e = el; e && !(nereye && e.contains(nereye)); e = e.parentElement) fare(e, "mouseleave", false, nereye);
  }

  /** Kendini gizleyen oynatıcı düğmeleri fare kımıldamış gibi geri gelsin. */
  let wokeAt = -9999;
  function wake() {
    wokeAt = performance.now();
    const el = cur && cur.isConnected && cur.tagName !== "IFRAME" ? cur : bigVideo();
    if (el) fare(el, "mousemove", true);
  }

  function focusOn(el) {
    if (cur !== el) leave(cur, el);
    cur = el;
    ensureVisible(el);
    // Fareyle üzerine gelinince açılan menüler için.
    fare(el, "mouseover", true);
    fare(el, "mouseenter", false);
    show();
  }

  // ---------------------------------------------------------------- video

  function bigVideo() {
    let best = null, bestA = 0;
    for (const v of document.querySelectorAll("video")) {
      const r = v.getBoundingClientRect();
      const a = r.width * r.height;
      if (a > bestA) { bestA = a; best = v; }
    }
    return best && bestA > innerWidth * innerHeight * 0.3 ? best : null;
  }

  /** Şu an video izleniyor mu (tam ekran, seçili video ya da oynayan büyük video)? */
  function watching() {
    const fs = document.fullscreenElement;
    if (fs) return fs.tagName === "VIDEO" ? fs : fs.querySelector("video");
    if (ustTam) return bigVideo();
    if (cur && cur.isConnected && inView(cur)) return cur.tagName === "VIDEO" ? cur : null;
    const v = bigVideo();
    return v && !v.paused ? v : null;
  }

  function report(v, a, s) {
    setTimeout(() => toApp({
      t: "vidres", ok: true, a: a, s: s, cur: v.currentTime,
      dur: isFinite(v.duration) ? v.duration : -1, paused: v.paused,
    }), 120);
  }

  function seek(v, s) {
    const d = isFinite(v.duration) ? v.duration : Infinity;
    v.currentTime = Math.max(0, Math.min(d - 0.5, v.currentTime + s));
    report(v, "seek", s);
  }

  function toggle(v) {
    if (v.paused) v.play().catch(() => {}); else v.pause();
    report(v, "toggle", 0);
  }

  // ---------------------------------------------------------------- tuşlar

  function move(dir) {
    if (!cur || !cur.isConnected || !inView(cur)) {
      const f = first();
      if (f) { focusOn(f); return; }
      cur = null;
    } else {
      const best = pick(dir, cur.getBoundingClientRect(), candidates());
      if (best) {
        const far = (dir === "down" && best.r.top > innerHeight * 1.2) ||
          (dir === "up" && best.r.bottom < -innerHeight * 0.2);
        if (!far) { focusOn(best.el); return; }
      }
    }
    // Bu yönde düğme yok: sayfayı kaydır; en üstteyken yukarı = araç çubuğu.
    if (dir === "up" || dir === "down") {
      const before = scrollY;
      scrollBy(0, (dir === "down" ? 0.5 : -0.5) * innerHeight);
      if (dir === "up" && before <= 1) {
        if (isTop) { if (ring) ring.style.display = "none"; clearInterval(timer); cur = null; toApp({ t: "toolbar" }); }
        else parent.postMessage({ boyrazLeave: "up" }, "*");
      } else if (!isTop && scrollY === before) {
        parent.postMessage({ boyrazLeave: dir }, "*");
      }
      draw();
    } else if (!isTop) {
      parent.postMessage({ boyrazLeave: dir }, "*");
    }
  }

  function typing(el) {
    if (!el) return false;
    if (el.isContentEditable || el.tagName === "TEXTAREA") return true;
    return el.tagName === "INPUT" &&
      !/^(button|submit|checkbox|radio|reset|image|range|file|color)$/i.test(el.type);
  }

  function activate() {
    const v = watching();
    if (v) { toggle(v); return; }
    if (!cur || !cur.isConnected || !inView(cur)) { move("down"); return; }
    if (typing(cur)) { cur.focus(); cur.click(); return; }
    if (cur.tagName === "VIDEO") { toggle(cur); return; }
    if (cur.tagName === "IFRAME") enter(cur);
    const el = cur, tam = isFull(el);
    wake();
    const go = () => {
      if (!el.isConnected) return;
      if (!reachable(el)) fakeTap(el);
      else {
        const [x, y] = center(el);
        press(x, y);
      }
      if (tam) ensureFull(el);
    };
    if (reachable(el)) go(); else setTimeout(go, 120);
  }

  /**
   * Sonraki tuşlar gömülü oynatıcıya gitsin. Oynatıcı iç içe iki pencerenin içindeyse en içteki alır.
   * Tuşlar ancak içerideki yardımcı "hazırım" deyince verilir; yoksa kumanda orada takılıp kalırdı (eski motorlar).
   */
  function enter(f) {
    // İçeride yardımcı yoksa dokunuş odağı oraya kaptırmasın; kumanda bu sayfada kalsın.
    setTimeout(() => { if (giren !== f && document.activeElement === f) { window.focus(); f.blur(); draw(); } }, 700);
    try { f.contentWindow.postMessage({ boyrazGir: true }, "*"); } catch (e) {}
  }

  // ---------------------------------------------------------------- düğmeye basma

  function center(el) {
    const orta = (r) => [r.left + r.width / 2, r.top + r.height / 2];
    const p = orta(el.getBoundingClientRect());
    const vurur = ([x, y]) => { const t = document.elementFromPoint(x, y); return t && el.contains(t); };
    // İki satıra bölünmüş bağlantının ortası boşluğa denk gelebilir.
    return vurur(p) ? p : [...el.getClientRects()].map(orta).find(vurur) || p;
  }

  /**
   * Gerçek dokunuş: uygulama o noktaya parmakla basar. Birçok oynatıcı (JW Player gibi) yalnızca bunu dinler,
   * click() onlara hiç ulaşmaz. Gömülü oynatıcı ekrandaki yerini bilmez; noktayı üst sayfa tamamlar.
   */
  function press(x, y) {
    if (!isTop) { parent.postMessage({ boyrazBas: [x, y] }, "*"); return; }
    const vv = window.visualViewport, k = (vv ? vv.scale : 1) * devicePixelRatio;
    toApp({ t: "tap", x: (x - (vv ? vv.offsetLeft : 0)) * k, y: (y - (vv ? vv.offsetTop : 0)) * k });
  }

  /** Parmak bu düğmeye değer mi? Oynatıcı çubuğu gizlenmişse ya da üstünü görünmez bir örtü kapatmışsa değmez. */
  function reachable(el) {
    if (el.tagName === "IFRAME") return true;
    if (getComputedStyle(el).visibility === "hidden") return false;
    const t = document.elementFromPoint(...center(el));
    return !t || el.contains(t) || t.contains(el);
  }

  /** Parmağın değmediği düğme: dokunuşun olayları doğrudan düğmeye verilir. */
  function fakeTap(el) {
    const [x, y] = center(el), o = { bubbles: true, cancelable: true, clientX: x, clientY: y };
    try {
      const t = new Touch({ identifier: 1, target: el, clientX: x, clientY: y });
      el.dispatchEvent(new TouchEvent("touchstart", { ...o, touches: [t], targetTouches: [t], changedTouches: [t] }));
      if (!el.dispatchEvent(new TouchEvent("touchend", { ...o, changedTouches: [t] }))) return;
    } catch (e) {}
    try {
      el.dispatchEvent(new PointerEvent("pointerdown", { ...o, isPrimary: true, pointerType: "mouse" }));
      el.dispatchEvent(new MouseEvent("mousedown", o));
      el.dispatchEvent(new PointerEvent("pointerup", { ...o, isPrimary: true, pointerType: "mouse" }));
      el.dispatchEvent(new MouseEvent("mouseup", o));
    } catch (e) {}
    el.click();
  }

  // ---------------------------------------------------------------- tam ekran

  function isFull(el) {
    const c = el.className;
    return /full.?screen|tam.?ekran/i.test([el.id, typeof c === "string" ? c : "", el.title, el.getAttribute("aria-label"),
      el.getAttribute("data-plyr"), el.getAttribute("data-title"), (el.textContent || "").trim().slice(0, 40)].join(" "));
  }

  /** Tam ekran düğmesine basıldı ama ekran büyümediyse (ör. site gömülü oynatıcıya izin vermemiş) biz büyütürüz. */
  function ensureFull(el) {
    if (document.fullscreenElement || ustTam) return;   // basış tam ekrandan çıkmak içindi
    setTimeout(() => {
      if (document.fullscreenElement || ustTam) return;
      const v = bigVideo() || document.querySelector("video");
      let kap = v;
      while (kap && kap !== document.body && !kap.contains(el)) kap = kap.parentElement;
      fullOrParent(kap && kap !== document.body ? kap : v);
    }, 700);
  }

  function fullOrParent(el) {
    const ust = () => { if (!isTop) parent.postMessage({ boyrazTam: true }, "*"); };
    if (!el || !document.fullscreenEnabled) { ust(); return; }
    try { Promise.resolve(el.requestFullscreen()).catch(ust); } catch (e) { ust(); }
  }

  document.addEventListener("fullscreenchange", () => {
    const fs = document.fullscreenElement;
    if (fs) leave(cur);
    draw();
    for (const f of document.querySelectorAll("iframe")) {
      try { f.contentWindow.postMessage({ boyrazTamDurum: fs === f }, "*"); } catch (e) {}
    }
  });

  // ---------------------------------------------------------------- fare imleci
  // İmleci uygulama çizer ve gezdirir; "bu yönde basılacak ne var" sorusunu sayfa yanıtlar.
  // Nokta gömülü oynatıcının içindeyse soru oraya iletilir, yanıt o pencerenin yeriyle toplanıp yukarı döner.

  let kayit = null;                 // son bulunan düğmeler (art arda basışta sayfa yeniden taranmasın)
  const sessiz = new WeakMap();     // yardımcının giremediği gömülü pencereler (eski motorlar)
  const varim = new WeakSet();      // içinde yardımcı olduğunu bildirenler; yavaş cihazda yanıtları beklenir
  const bekleyen = new Map();
  let soruNo = 0;
  let imlecte = null;               // imlecin içinde durduğu gömülü pencere

  function adaylar() {
    const t = performance.now();
    if (!kayit || t - kayit.t > 400 || kayit.x !== scrollX || kayit.y !== scrollY) {
      kayit = { t, x: scrollX, y: scrollY, l: candidates().filter((c) => c.el.tagName !== "IFRAME" || (c.r.width > 120 && c.r.height > 60)) };
    }
    return kayit.l;
  }

  /** Gömülü pencerenin içindeki (0,0) noktasının bu sayfadaki yeri ve ölçeği. */
  function yeri(f) {
    const r = f.getBoundingClientRect(), s = getComputedStyle(f);
    const kx = r.width / f.offsetWidth || 1, ky = r.height / f.offsetHeight || 1;
    return { r, kx, ky, x: r.left + (f.clientLeft + parseFloat(s.paddingLeft)) * kx, y: r.top + (f.clientTop + parseFloat(s.paddingTop)) * ky };
  }

  const altinda = (x, y) => document.elementFromPoint(Math.max(0, Math.min(innerWidth - 1, x)), Math.max(0, Math.min(innerHeight - 1, y)));

  /** Soruyu gömülü pencereye iletir; içeride yardımcı yoksa "serbest" döner: imleç orada kendi başına gezer. */
  function ilet(f, soru, bitti) {
    const tanidik = varim.has(f.contentWindow);
    if (!tanidik && performance.now() - (sessiz.get(f) ?? -1e9) < 5000) { bitti({ serbest: true }); return; }
    const no = ++soruNo;
    const sus = setTimeout(() => { sessiz.set(f, performance.now()); bekleyen.delete(no); bitti({ serbest: true }); }, tanidik ? 1000 : 150);
    bekleyen.set(no, { f, sus, bitti });
    try { f.contentWindow.postMessage({ boyrazSoru: { ...soru, no } }, "*"); } catch (e) {}
  }

  function kaydirilan(el, dikey, yon) {
    for (let e = el; e && e !== document.body && e !== document.documentElement; e = e.parentElement) {
      const bos = dikey ? e.scrollHeight - e.clientHeight : e.scrollWidth - e.clientWidth;
      if (bos < 8 || !/auto|scroll|overlay/.test(getComputedStyle(e)[dikey ? "overflowY" : "overflowX"])) continue;
      const p = dikey ? e.scrollTop : e.scrollLeft;
      if (yon > 0 ? p < bos - 1 : p > 1) return e;
    }
    return document.scrollingElement || document.documentElement;
  }

  const uzak = (r, x, y) => Math.hypot(Math.max(r.left - x, 0, x - r.right), Math.max(r.top - y, 0, y - r.bottom));

  /** Noktanın üstünde durduğu düğme (iç içeyse en küçüğü); video gibi büyük alanlar sayılmaz. */
  function ustunde(x, y) {
    let b = null;
    for (const c of adaylar()) if (uzak(c.r, x, y) === 0 && c.a < innerWidth * innerHeight * 0.3 && (!b || c.a < b.a)) b = c;
    return b;
  }

  /** En yakın düğmeye oturur: imleç bırakıldığında tam üstüne gelsin. */
  function yakin(x, y, r) {
    let b = ustunde(x, y), bu = r;
    if (!b) for (const c of adaylar()) {
      const u = uzak(c.r, x, y);
      if (u > 0 && u < bu && c.el.tagName !== "IFRAME" && c.el.tagName !== "VIDEO") { bu = u; b = c; }
    }
    if (!b) return {};
    const [hx, hy] = center(b.el);
    return hx >= 0 && hy >= 0 && hx < innerWidth && hy < innerHeight ? { x: hx, y: hy } : {};
  }

  /** Düğme ekranın kenarındaysa sayfa yalnızca gerektiği kadar kayar. */
  function gorunsun(el) {
    const ust = innerHeight * 0.12, alt = innerHeight * 0.88;
    let r = el.getBoundingClientRect();
    const fark = r.bottom > alt ? Math.min(r.bottom - alt, Math.max(0, r.top - ust)) : r.top < ust ? r.top - ust : 0;
    if (fark) kaydirilan(el.parentElement, true, fark).scrollTop += fark;
    r = el.getBoundingClientRect();
    if (!isTop) el.scrollIntoView({ block: "nearest", inline: "nearest" });
    else if (r.top < 0 || r.bottom > innerHeight || r.left < 0 || r.right > innerWidth) el.scrollIntoView({ block: "nearest", inline: "nearest" });
  }

  function buradaBul(s, cerceve, bitti) {
    const { x, y, dir } = s;
    if (!dir) { bitti(yakin(x, y, s.r)); return; }
    const alt = cerceve ? null : ustunde(x, y);
    const f = cerceve ? cerceve.getBoundingClientRect() : alt ? alt.el.getBoundingClientRect()
      : { left: x - 1, right: x + 1, top: y - 1, bottom: y + 1, width: 2, height: 2 };
    const dik = dir === "up" || dir === "down", yon = dir === "down" || dir === "right" ? 1 : -1;
    const el = altinda(x, y);
    // Yana giderken yalnızca aynı sıradakiler: sıra bitince imleç başka yere sıçramasın.
    const sirada = (r) => dik || (r.top < f.bottom + 20 && r.bottom > f.top - 20 && (dir === "right" ? r.left >= f.right - 6 : r.right <= f.left + 6));
    const en = pick(dir, f, adaylar().filter((c) => c.el !== cerceve && sirada(c.r) && (!alt || c.el !== alt.el) && !(c.el.tagName === "IFRAME" && c.el === el)));
    if (en) {
      const r = en.r;
      const ara = dir === "down" ? r.top - f.bottom : dir === "up" ? f.top - r.bottom : dir === "right" ? r.left - f.right : f.left - r.right;
      if (ara < (dik ? innerHeight * 0.55 : innerWidth * 0.4)) {
        gorunsun(en.el);
        const [hx, hy] = center(en.el);
        if (hx >= 0 && hy >= 0 && hx < innerWidth && hy < innerHeight) { bitti({ x: hx, y: hy }); return; }
      }
    }
    if (dik) {
      const k = kaydirilan(el, true, yon), once = k.scrollTop;
      k.scrollTop += yon * 0.45 * Math.min(k.clientHeight, innerHeight);
      if (k.scrollTop !== once) { kayit = null; bitti({ ...yakin(x, y, 90), kaydi: true }); return; }
      if (isTop && yon < 0 && y < innerHeight * 0.25) { bitti({ cubuk: true }); return; }
    }
    // Yakında düğme yok: imleç o yöne bir adım kayar. Gömülü pencerede yanıtı üst sayfa arar.
    bitti(isTop ? { serbest: true } : { yok: true });
  }

  function hedef(s, bitti) {
    const f = altinda(s.x, s.y);
    imlecte = f && f.tagName === "IFRAME" ? f : null;
    if (imlecte) {
      const k = yeri(f);
      ilet(f, { ...s, x: (s.x - k.x) / k.kx, y: (s.y - k.y) / k.ky }, (c) => {
        if (c.yok && s.dir) { buradaBul(s, f, bitti); return; }
        if (c.serbest) {
          // İçeriyi göremiyoruz (eski motor): küçük adım; ekranın kenarındaysa sayfa kayar.
          const yon = s.dir === "down" && s.y > innerHeight - 40 ? 1 : s.dir === "up" && s.y < 40 ? -1 : 0;
          const k = document.scrollingElement, once = k.scrollTop;
          if (yon) k.scrollTop += yon * innerHeight * 0.3;
          c = k.scrollTop !== once ? { kaydi: true } : { serbest: true, ince: true };
        }
        if (typeof c.x === "number") {
          const n = yeri(f);
          c = { ...c, x: n.x + c.x * n.kx, y: n.y + c.y * n.ky };
          if (!(c.x > n.r.left && c.x < n.r.right && c.y > n.r.top && c.y < n.r.bottom)) c = {};
        }
        bitti(c);
      });
      return;
    }
    // Oynatıcının düğmeleri gizlenmişse önce geri gelsinler.
    if (performance.now() - wokeAt > 1500 && bigVideo()) {
      wake(); kayit = null;
      setTimeout(() => buradaBul(s, null, (c) => {
        if (!c.yok && !c.serbest) { bitti(c); return; }
        // Yavaş cihazda çubuk daha belirmemiş olabilir: bir kez daha bakılır.
        wake(); kayit = null;
        setTimeout(() => buradaBul(s, null, bitti), 280);
      }), 140);
    }
    else { wake(); buradaBul(s, null, bitti); }
  }

  /** Tam ekranda sarma ve durdurma: video hangi penceredeyse orada yapılır. */
  function videoya(s, bitti) {
    const v = watching() || bigVideo();
    if (v) { if (s.a === "seek") seek(v, s.s); else toggle(v); bitti({ tamam: true }); return; }
    const f = [...document.querySelectorAll("iframe")].map((el) => ({ el, r: el.getBoundingClientRect() }))
      .filter((c) => c.r.width * c.r.height > innerWidth * innerHeight * 0.3).sort((a, b) => b.r.width * b.r.height - a.r.width * a.r.height)[0];
    if (f) ilet(f.el, s, bitti); else bitti({});
  }

  const soruyuYap = (s, bitti) => (s.is === "video" ? videoya : hedef)(s, bitti);

  // Basılı tutunca sayfa kenarında akıcı kaydırma; uygulama sürdürmezse kendiliğinden durur.
  let kay = null;
  function kaydir(m) {
    const calisiyor = kay;
    if (!m.vx && !m.vy) { kay = null; return; }
    const dik = !!m.vy, yon = Math.sign(m.vx || m.vy);
    kay = { el: calisiyor && calisiyor.yon === yon && calisiyor.dik === dik ? calisiyor.el : kaydirilan(altinda(m.x, m.y), dik, yon), dik, yon, hiz: m.vx || m.vy, son: performance.now() };
    if (calisiyor) return;
    let t = performance.now(), kalan = 0;
    const adim = (n) => {
      if (!kay || performance.now() - kay.son > 500) { kay = null; return; }
      kalan += kay.hiz * Math.min(50, Math.max(0, n - t)) / 1000; t = n;
      const p = Math.trunc(kalan); kalan -= p;
      if (p) kay.el.scrollBy({ [kay.dik ? "top" : "left"]: p, behavior: "instant" });
      requestAnimationFrame(adim);
    };
    requestAnimationFrame(adim);
  }

  if (isTop && browser.komut) browser.komut((m) => {
    if (!imlec || !/^(hedef|kaydir|imvid)$/.test(m.t)) return;
    const vv = window.visualViewport, k = (vv ? vv.scale : 1) * devicePixelRatio;
    const ox = vv ? vv.offsetLeft : 0, oy = vv ? vv.offsetTop : 0;
    const x = m.x / k + ox, y = m.y / k + oy;
    if (m.t === "imvid") { videoya({ is: "video", a: m.a, s: m.s }, (c) => { if (!c.tamam) toApp({ t: "vidyok", a: m.a, s: m.s }); }); return; }
    if (m.t === "kaydir") { kaydir({ x, y, vx: m.vx / k, vy: m.vy / k }); return; }
    hedef({ is: "hedef", x, y, dir: m.dir || "", r: m.r / k }, (c) => {
      const o = { t: "hedef", no: m.no };
      if (typeof c.x === "number") { o.x = (c.x - ox) * k; o.y = (c.y - oy) * k; }
      for (const a of ["serbest", "ince", "cubuk", "kaydi"]) if (c[a]) o[a] = true;
      toApp(o);
    });
  });

  addEventListener("message", (e) => {
    const m = e.data;
    if (!imlec || !m || typeof m !== "object") return;
    if (m.boyrazVarim) { try { varim.add(e.source); } catch (x) {} return; }
    if (m.boyrazSoru && !isTop && e.source === parent) {
      const no = m.boyrazSoru.no;
      parent.postMessage({ boyrazAldim: no }, "*");
      soruyuYap(m.boyrazSoru, (c) => parent.postMessage({ boyrazYanit: { ...c, no } }, "*"));
      return;
    }
    const no = m.boyrazAldim || (m.boyrazYanit && m.boyrazYanit.no), b = bekleyen.get(no);
    if (!b || b.f.contentWindow !== e.source) return;
    clearTimeout(b.sus);
    if (m.boyrazYanit) { bekleyen.delete(no); b.bitti(m.boyrazYanit); }
    else b.sus = setTimeout(() => { bekleyen.delete(no); b.bitti({ serbest: true }); }, 1000);
  });

  // Araç çubuğundan sayfaya dönünce motor ilk bağlantıyı çerçeveliyor; imleç varken gereksiz.
  let odakAni = -9999;
  addEventListener("focus", (e) => {
    if (!imlec) return;
    if (e.target === window) { odakAni = performance.now(); return; }
    if (performance.now() - odakAni < 300 && e.target.matches && e.target.matches("a,button,[role=button]")) e.target.blur();
  }, true);

  // İmleçle tam ekran düğmesine basıldı ama site izin vermiyorsa ekranı biz büyütürüz.
  addEventListener("pointerdown", (e) => {
    if (!imlec || !e.isTrusted) return;
    let el = e.target;
    for (let n = 0; n < 4 && el && el.getAttribute; n++, el = el.parentElement) {
      const r = el.getBoundingClientRect();
      if (r.width > 160 || r.height > 120) return;
      if (isFull(el)) { ensureFull(el); return; }
    }
  }, true);

  // ---------------------------------------------------------------- kumanda tuşları

  const DIR = { ArrowUp: "up", ArrowDown: "down", ArrowLeft: "left", ArrowRight: "right" };

  function onKey(e) {
    if (!on) return;
    const dir = DIR[e.key];
    if (!dir && e.key !== "Enter") return;
    // Yazı yazarken sol/sağ/Enter kutuya kalsın.
    if (typing(document.activeElement)) {
      if (dir === "up" || dir === "down") { if (e.type === "keydown") document.activeElement.blur(); }
      else return;
    }
    e.preventDefault();
    e.stopImmediatePropagation();
    if (e.type !== "keydown") return;
    tusla(e.key, e.repeat);
  }

  function tusla(tus, tekrar) {
    const dir = DIR[tus];
    icerde = true;
    // Tam ekrana girip çıkarken motor odağı üst sayfaya alabiliyor: tuş yine oynatıcının.
    if (giren && giren === cur && giren.isConnected) {
      giren.focus();
      try { giren.contentWindow.postMessage({ boyrazTus: tus, tekrar }, "*"); } catch (e) {}
      return;
    }
    if (!dir) { if (!tekrar) activate(); return; }
    const v = watching();
    if (v && (dir === "left" || dir === "right")) { seek(v, dir === "right" ? 10 : -10); return; }
    if (v && (document.fullscreenElement || ustTam)) return;
    // Oynatıcının düğmeleri gizlenmişse önce geri gelsinler, sonra aralarında gezilsin.
    const asleep = performance.now() - wokeAt > 1500 && bigVideo();
    wake();
    const go = () => { if (v && !cur) cur = v; move(dir); };
    if (asleep) setTimeout(go, 120); else go();
  }
  addEventListener("keydown", onKey, true);
  addEventListener("keyup", onKey, true);
  addEventListener("keypress", onKey, true);

  // Kumanda oynatıcıdan çıktı: son düğmenin etiketi açık, çerçevesi üstünde kalmasın.
  if (!isTop) addEventListener("blur", () => { icerde = false; leave(cur); draw(); });

  // Gömülü oynatıcıyla (iframe) konuşma.
  addEventListener("message", (e) => {
    const m = e.data;
    if (!m || typeof m !== "object" || !(on || (imlec && (m.boyrazTam || "boyrazTamDurum" in m)))) return;
    if (!isTop && e.source === parent && typeof m.boyrazTamDurum === "boolean") {
      if (ustTam !== m.boyrazTamDurum) { ustTam = m.boyrazTamDurum; if (ustTam) leave(cur); draw(); }
      return;
    }
    if (!isTop && e.source === parent && m.boyrazTus) {
      if (DIR[m.boyrazTus] || m.boyrazTus === "Enter") tusla(m.boyrazTus, !!m.tekrar);
      return;
    }
    if (!isTop && e.source === parent && m.boyrazGir) {
      icerde = true;
      parent.postMessage({ boyrazHazir: true }, "*");
      if (bigVideo()) return;
      const ic = [...document.querySelectorAll("iframe")].find((x) => {
        const r = x.getBoundingClientRect();
        return r.width * r.height > innerWidth * innerHeight * 0.5 && getComputedStyle(x).visibility !== "hidden";
      });
      if (ic) { cur = ic; enter(ic); }
      return;
    }
    if (!isTop && e.source === parent && m.boyrazCikti) { icerde = false; leave(cur); draw(); return; }
    if (!m.boyrazLeave && !m.boyrazBas && !m.boyrazTam && !m.boyrazHazir) return;
    const f = [...document.querySelectorAll("iframe")].find((x) => x.contentWindow === e.source);
    if (!f) return;
    if (m.boyrazHazir) { if (cur === f) { giren = f; f.focus(); f.addEventListener("load", () => { if (giren === f) giren = null; }, { once: true }); draw(); } return; }
    if (m.boyrazLeave) {
      // Yanda gidecek yer yoksa seçim oynatıcıda kalır.
      const yan = m.boyrazLeave === "left" || m.boyrazLeave === "right", once = cur;
      cur = f;
      if (yan && !pick(m.boyrazLeave, f.getBoundingClientRect(), candidates())) {
        cur = once;
        if (!isTop) parent.postMessage({ boyrazLeave: m.boyrazLeave }, "*");
        return;
      }
      giren = null;
      window.focus();
      f.blur();
      e.source.postMessage({ boyrazCikti: true }, "*");
      move(m.boyrazLeave);
      return;
    }
    // Yalnızca kumandanın içinde olduğu oynatıcı bastırabilir ya da büyüyebilir.
    if (giren !== f && imlecte !== f && document.activeElement !== f) return;
    if (m.boyrazTam) { fullOrParent(f); return; }
    const r = f.getBoundingClientRect(), s = getComputedStyle(f);
    const kx = r.width / f.offsetWidth || 1, ky = r.height / f.offsetHeight || 1;
    const x = r.left + (f.clientLeft + parseFloat(s.paddingLeft) + +m.boyrazBas[0]) * kx;
    const y = r.top + (f.clientTop + parseFloat(s.paddingTop) + +m.boyrazBas[1]) * ky;
    if (x > r.left && x < r.right && y > r.top && y < r.bottom) press(x, y);
  });
})();
