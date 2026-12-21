// Boyraz Tarayıcı — TV kumandası: imleç yok, ok tuşlarıyla düğmeden düğmeye gezilir.
(function () {
  // YouTube'un TV arayüzü (youtube.com/tv) tuşları kendisi yönetir.
  if (/(^|\.)youtube\.com$/.test(location.hostname) && location.pathname.startsWith("/tv")) return;

  let on = false;
  function ask(n) {
    browser.runtime.sendNativeMessage("boyraz", { t: "tvnav" }).then(
      (r) => { on = r === true; },
      () => { if (n < 6) setTimeout(() => ask(n + 1), 700); });
  }
  ask(0);

  const toApp = (m) => { try { browser.runtime.sendNativeMessage("boyraz", m).catch(() => {}); } catch (e) {} };
  const isTop = window === window.top;

  const SEL = 'a[href],button,input:not([type=hidden]),select,textarea,summary,video,iframe,' +
    '[role=button],[role=link],[role=tab],[role=menuitem],[role=option],[role=checkbox],[role=switch],[role=radio],' +
    '[onclick],[tabindex]:not([tabindex="-1"]),[contenteditable=""],[contenteditable="true"]';

  let cur = null, ring = null, timer = 0, idle = 0;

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
    if (!cur || !cur.isConnected) { ring.style.display = "none"; return; }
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
      el.scrollIntoView({ block: "center", inline: "nearest" });
    }
  }

  function focusOn(el) {
    cur = el;
    ensureVisible(el);
    // Fareyle üzerine gelinince açılan menüler için.
    try {
      el.dispatchEvent(new MouseEvent("mouseover", { bubbles: true }));
      el.dispatchEvent(new MouseEvent("mouseenter", { bubbles: false }));
    } catch (e) {}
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
    if (isTop) {
      // Gerçek tıklama: uygulama seçili düğmenin ortasına basar.
      const r = cur.getBoundingClientRect(), vv = window.visualViewport;
      const k = (vv ? vv.scale : 1) * devicePixelRatio;
      toApp({
        t: "tap",
        x: (r.left + r.width / 2 - (vv ? vv.offsetLeft : 0)) * k,
        y: (r.top + r.height / 2 - (vv ? vv.offsetTop : 0)) * k,
      });
    } else {
      cur.click();
    }
  }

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
    if (!dir) { if (!e.repeat) activate(); return; }
    const v = watching();
    if (v && (dir === "left" || dir === "right")) { seek(v, dir === "right" ? 10 : -10); return; }
    if (v && document.fullscreenElement) return;
    if (v && !cur) cur = v;
    move(dir);
  }
  addEventListener("keydown", onKey, true);
  addEventListener("keyup", onKey, true);
  addEventListener("keypress", onKey, true);

  // Gömülü oynatıcıdan (iframe) "dışarı çık" isteği.
  addEventListener("message", (e) => {
    if (!on || !e.data || !e.data.boyrazLeave) return;
    for (const f of document.querySelectorAll("iframe")) {
      if (f.contentWindow === e.source) { window.focus(); f.blur(); cur = f; move(e.data.boyrazLeave); return; }
    }
  });
})();
