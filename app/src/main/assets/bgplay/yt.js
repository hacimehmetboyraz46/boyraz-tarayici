// Telefon YouTube'u (m.youtube.com) ve YouTube Music: reklam engellenince sunucu video yerine "12 saniye bekle" komutu gönderiyor
// ve video 0:00'da dönüp duruyor. O komut gelince video, reklam planı istemeyen bir istekle yeniden yüklenir.
// Komut gelmezse hiçbir şeye dokunulmaz. (uBlock aynı işi yalnızca www.youtube.com için yapıyor.)
// Sayfanın kendi dünyasında çalışır (manifest: world MAIN); eklenti yetkisi yoktur.
(() => {
  const ISTEK = "eAFgAQ";             // reklam planı içermeyen oynatma isteği
  const ISARET = "byzYtOlmadi";       // yeniden yükleme tutmadı ("kimlik|zaman"): bir süre YouTube'un kendi haline bırak
  const NOBET = "byzYtTakildi";       // başında takılan video için sayfa yenilendi ("kimlik|zaman")
  const TAKILMA = 30000;              // hiç veri gelmeden bu kadar 0:00'da kalan video takılmış sayılır
  const ARA = 600000;                 // tutmadıysa 10 dakika hiçbir videoda deneme, boşuna bekletme
  const EN_AZ = 1500;                 // bundan kısa beklemeler olağan akış denetimidir, karışma
  // YouTube Music tek sayfadır: şarkı her adreste çalar; sayfa yenilenirse çalma sırası kaybolur, o yüzden yenilenmez.
  const MUZIK = location.hostname === "music.youtube.com";
  let bekleBitis = 0;                 // sunucunun istediği bekleme ne zaman bitiyor
  let onarilan = "", onarimZamani = 0, medyaGeldi = true, saat = 0;
  let hizli = null;                   // yeniden yükleme isteği yolda olan videonun kimliği

  const oynatici = () => document.getElementById("movie_player");
  const kimlik = (mp) => { try { return mp.getVideoData().video_id || ""; } catch (e) { return ""; } };
  const oku = (k) => { try { return sessionStorage.getItem(k); } catch (e) { return null; } };
  const yaz = (k, v) => { try { sessionStorage.setItem(k, v); return true; } catch (e) { return false; } };
  const taze = (k) => { const [id, z] = (oku(k) || "|0").split("|"); return Date.now() - z < ARA ? id : ""; };
  const tutmadi = () => taze(ISARET);

  const izleme = () => MUZIK || location.pathname === "/watch";
  // Videoyu YouTube'un kendi yoluyla baştan başlat.
  function bastan(id) {
    if (!MUZIK) return location.reload();
    try { const mp = oynatici(); mp.loadVideoById(id, mp.getCurrentTime() || 0); sirayiTut(); } catch (e) {}
  }

  // Sunucu yanıtı parça parça gelir: [tür][boy][içerik]. 35 = sonraki istek kuralı (4. alan: bekleme, ms), 21 = video.
  function bekleme(b) {
    let i = 0, ms = 0;
    const sayi = () => {
      const x = b[i];
      let r, n;
      if (x < 128) { r = x; n = 1; }
      else if (x < 192) { r = (x & 63) + 64 * b[i + 1]; n = 2; }
      else if (x < 224) { r = (x & 31) + 32 * (b[i + 1] + 256 * b[i + 2]); n = 3; }
      else if (x < 240) { r = (x & 15) + 16 * (b[i + 1] + 256 * (b[i + 2] + 256 * b[i + 3])); n = 4; }
      else { r = b[i + 1] + 256 * (b[i + 2] + 256 * (b[i + 3] + 256 * b[i + 4])); n = 5; }
      i += n;
      return r;
    };
    while (i < b.length) {
      const tur = sayi(), boy = sayi(), son = i + boy;
      if (tur === 21) return -1;
      if (tur === 35) {
        let j = i;
        const v = () => { let r = 0, c = 1, x; do { x = b[j++]; r += (x & 127) * c; c *= 128; } while (x & 128 && j < son); return r; };
        while (j < son) {
          const e = v(), alan = Math.floor(e / 8), bicim = e % 8;
          if (bicim === 0) { const d = v(); if (alan === 4) ms = d; }
          else if (bicim === 2) { const u = v(); j += u; }
          else if (bicim === 5) j += 4;
          else if (bicim === 1) j += 8;
          else break;
        }
      }
      if (!(boy >= 0)) break;
      i = son;
    }
    return ms;
  }

  function medya() {
    medyaGeldi = true;
    bekleBitis = 0;
    hizli = null;
    clearTimeout(saat);
  }

  function olmadi(id) {
    console.log('BYZ olmadi ' + id + ' medya=' + medyaGeldi + ' an ' + Math.round(performance.now()));
    clearTimeout(saat);
    hizli = null;
    // Kullanıcı bu arada başka videoya ya da sayfaya geçtiyse onu bozma.
    if (medyaGeldi || !id || tutmadi() || kimlik(oynatici()) !== id || !izleme()) return;
    // Eski haline dön: sayfa yenilenince karışmayız, video YouTube'un beklemesinden sonra kendisi başlar.
    if (yaz(ISARET, id + "|" + Date.now())) bastan(id);
  }

  function onar() {
    if (Date.now() >= bekleBitis || !izleme() || tutmadi()) return;
    const mp = oynatici(), v = mp && mp.querySelector("video");
    if (!v || typeof mp.loadVideoById !== "function") return;
    // Kullanıcı oynatmadıysa ya da video zaten akıyorsa karışma; engel kapalıysa reklam oynar, ona da dokunma.
    if (v.paused || v.readyState >= 3 || mp.classList.contains("ad-showing")) return;
    const id = kimlik(mp);
    if (!id) return;
    if (id === onarilan && Date.now() - onarimZamani < 60000) return;
    let yer = 0;
    try { if (mp.getVideoData().isLive) return; yer = mp.getCurrentTime() || 0; } catch (e) {}
    onarilan = id;
    onarimZamani = Date.now();
    bekleBitis = 0;
    medyaGeldi = false;
    hizli = id;
    clearTimeout(saat);
    saat = setTimeout(() => olmadi(id), 15000);
    console.log('BYZ onar ' + id + ' ' + yer + ' an ' + Math.round(performance.now()));
    mp.loadVideoById(id, yer);
    sirayiTut();
  }

  // Yeniden yükleme, YouTube Music'in bildirimdeki önceki/sonraki düğmelerini ve şarkı bitince sıradakine geçişini
  // bozabiliyor. Ondan sonra ikisi de sayfanın kendi düğmelerine basılarak yapılır.
  let sirayiTut = () => {};
  if (MUZIK && window.MediaSession) {
    const asil = MediaSession.prototype.setActionHandler;
    const DUGME = { nexttrack: ".next-button", previoustrack: ".previous-button" };
    const bas = (ad) => { const b = document.querySelector("ytmusic-player-bar " + DUGME[ad]); if (b) b.click(); };
    let bizde = false;
    MediaSession.prototype.setActionHandler = function (ad, is) {
      if (bizde && DUGME[ad]) return;
      return asil.call(this, ad, is);
    };
    sirayiTut = () => {
      if (bizde) return;
      bizde = true;
      for (const ad in DUGME) try { asil.call(navigator.mediaSession, ad, () => bas(ad)); } catch (e) {}
      document.addEventListener("ended", (e) => {
        const v = e.target, id = kimlik(oynatici());
        setTimeout(() => { if (v.ended && kimlik(oynatici()) === id) bas("nexttrack"); }, 2000);
      }, true);
    };
  }

  JSON.stringify = new Proxy(JSON.stringify, {
    apply(f, t, a) {
      try {
        const o = a[0];
        if (hizli && o && typeof o === "object" && o.context && o.context.client) {
          const p = o.playerRequest || o;
          if (p.videoId === hizli && p.playbackContext) {
            const y = Object.assign({}, p, { params: ISTEK });
            a = [o.playerRequest ? Object.assign({}, o, { playerRequest: y }) : y].concat(Array.prototype.slice.call(a, 1));
          }
        }
      } catch (e) {}
      return Reflect.apply(f, t, a);
    },
  });

  async function izle(y) {
    // Yalnızca ilk parçalara bakılır; video verisi başlayınca okuma bırakılır.
    const r = y.clone().body.getReader();
    let b = new Uint8Array(0);
    for (;;) {
      const { done, value } = await r.read();
      if (value) { const n = new Uint8Array(b.length + value.length); n.set(b); n.set(value, b.length); b = n; }
      if (done || b.length > 4096) break;
    }
    r.cancel().catch(() => {});
    const ms = b.length > 4096 ? -1 : bekleme(b);
    console.log('BYZ yanit ' + ms + ' boy ' + b.length + ' an ' + Math.round(performance.now()));
    if (ms < 0) return medya();
    if (ms < EN_AZ) return;
    clearTimeout(saat); // yeniden yüklenen video da bekletiliyorsa süresi dolunca kendisi başlar
    bekleBitis = Date.now() + ms;
    onar();
  }

  window.fetch = new Proxy(window.fetch, {
    apply(f, t, a) {
      const s = Reflect.apply(f, t, a);
      try {
        const u = String((a[0] && a[0].url) || a[0]);
        if (/\.googlevideo\.com\/videoplayback/.test(u)) {
          s.then((y) => { if (y.ok && y.body) return izle(y); }).catch(() => {});
        } else if (hizli && /\/youtubei\/v1\/player/.test(u)) {
          const id = hizli;
          s.then(async (y) => {
            const olur = y.ok && /"playabilityStatus"\s*:\s*\{\s*"status"\s*:\s*"OK"/.test(await y.clone().text());
            console.log('BYZ oynatma istegi ' + y.status + ' olur=' + olur); if (!olur && hizli === id) olmadi(id);
          }).catch(() => {});
        }
      } catch (e) {}
      return s;
    },
  });

  // Bekleme komutu, kullanıcı oynata basmadan önce gelmiş olabilir.
  for (const o of ["play", "waiting"]) document.addEventListener(o, () => { if (bekleBitis) setTimeout(onar, 50); }, true);

  // Nöbetçi: oynatılan video hiç veri gelmeden 0:00'da takılı kalırsa sayfayı bir kez yenile; kullanıcı dakikalarca beklemesin.
  let takilan = "", takildi = 0;
  setInterval(() => {
    const mp = izleme() && oynatici(), v = mp && mp.querySelector("video"), id = mp ? kimlik(mp) : "";
    const takili = v && id && !document.hidden && navigator.onLine && !v.paused && v.readyState < 3 && v.currentTime < 1 &&
      !v.buffered.length && !mp.classList.contains("ad-showing");
    if (!takili) { takilan = ""; return; }
    if (takilan !== id) { takilan = id; takildi = Date.now(); return; }
    if (Date.now() - takildi < TAKILMA || taze(NOBET) === id) return;
    console.log('BYZ nobetci yeniledi ' + id); if (yaz(NOBET, id + "|" + Date.now())) bastan(id);
  }, 2000);

  // Sayfayı biz yenilediysek videoyu kullanıcı adına başlat.
  addEventListener("load", () => {
    if (MUZIK) return;
    const id = new URLSearchParams(location.search).get("v");
    if (!id || (id !== tutmadi() && id !== taze(NOBET))) return;
    setTimeout(() => { try { oynatici().playVideo(); } catch (e) {} }, 500);
  });
})();

// Telefon YouTube'unda arama sonuçlarının üstüne, YouTube uygulamasındaki sekmeler.
(() => {
  if (location.hostname !== "m.youtube.com") return;
  // Değerler YouTube'un kendi arama süzgeçleridir (adresteki "sp").
  const SEKMELER = [["Tümü", ""], ["Shorts", "EgIQCQ=="], ["Videolar", "EgIQAQ=="], ["Son yüklenenler", "EgIIAw=="],
    ["Canlı", "EgJAAQ=="], ["Kanallar", "EgIQAg=="], ["Oynatma listeleri", "EgIQAw=="]];
  const STIL = `.byz-sekmeler{display:flex;gap:8px;overflow-x:auto;scrollbar-width:none;padding:8px 12px 12px;
      --zemin:rgba(0,0,0,.05);--yazi:#0f0f0f;--ters:#fff}
    .byz-sekmeler.koyu{--zemin:rgba(255,255,255,.1);--yazi:#f1f1f1;--ters:#0f0f0f}
    .byz-sekmeler button{flex:none;height:32px;margin:0;padding:0 12px;border:0;border-radius:8px;font:500 14px/32px Roboto,Arial,sans-serif;
      background:var(--zemin);color:var(--yazi)}
    .byz-sekmeler button[aria-selected=true]{background:var(--yazi);color:var(--ters)}`;
  let serit = null, adres = "";

  const coz = (s) => { try { return decodeURIComponent(s); } catch (e) { return s; } };

  function kur() {
    const u = new URL(location.href), q = u.searchParams.get("search_query") || u.searchParams.get("q");
    if (u.pathname !== "/results" || !q) { if (serit) serit.remove(); return; }
    const liste = document.querySelector("ytm-search ytm-section-list-renderer") || document.querySelector("ytm-section-list-renderer");
    if (!liste || !liste.parentNode) return;
    // YouTube kendi sekmelerini gösteriyorsa ikincisi eklenmez.
    if (document.querySelector("ytm-search ytm-chip-cloud-renderer, ytm-search ytm-feed-filter-chip-bar-renderer")) { if (serit) serit.remove(); return; }
    if (!serit) {
      const st = document.createElement("style");
      st.textContent = STIL;
      document.head.appendChild(st);
      serit = document.createElement("div");
      serit.className = "byz-sekmeler";
      serit.setAttribute("role", "tablist");
      for (const [ad, sp] of SEKMELER) {
        const b = document.createElement("button");
        b.textContent = ad;
        b.setAttribute("role", "tab");
        b.addEventListener("click", () => {
          if (b.getAttribute("aria-selected") === "true") { scrollTo(0, 0); return; }
          const y = new URL("/results", location.origin), s = new URLSearchParams(location.search);
          y.searchParams.set("search_query", s.get("search_query") || s.get("q"));
          if (sp) y.searchParams.set("sp", encodeURIComponent(sp));   // YouTube bu değeri iki kez kodlanmış bekler
          sec(b);
          location.replace(y);   // geri tuşu sekmeleri değil, aramadan öncesini açsın
        });
        serit.appendChild(b);
      }
      adres = "";
    }
    if (serit.nextSibling !== liste) liste.parentNode.insertBefore(serit, liste);
    // YouTube koyu görünümdeyse arama kutusunun yazısı açık renktir; şerit ona uyar.
    const renk = getComputedStyle(document.querySelector(".search-bar-text") || document.body).color.match(/\d+/g) || [0];
    serit.classList.toggle("koyu", renk[0] > 127);
    if (adres !== location.href) {
      adres = location.href;
      const i = SEKMELER.findIndex((x) => x[1] === coz(u.searchParams.get("sp") || ""));
      sec(serit.children[i]);
    }
  }

  function sec(b) {
    for (const x of serit.children) x.setAttribute("aria-selected", x === b);
    if (b) serit.scrollLeft = b.offsetLeft - (serit.clientWidth - b.offsetWidth) / 2;
  }

  // Şerit sonuçlarla aynı anda çizilsin, liste sonradan aşağı zıplamasın: liste sayfaya girer girmez eklenir.
  // YouTube şeridi durmadan çıkarırsa çekişmemek için adres başına en çok 20 kez; gerisi aralıklı bakışa kalır.
  let kez = 0, son = "";
  new MutationObserver(() => {
    if (location.pathname !== "/results" || (serit && serit.isConnected)) return;
    if (son !== location.href) { son = location.href; kez = 0; }
    if (kez >= 20) return;
    try { kur(); } catch (e) {}
    if (serit && serit.isConnected) kez++;
  }).observe(document, { childList: true, subtree: true });
  setInterval(() => { try { kur(); } catch (e) {} }, 400);
})();

(() => {
  // Deneme: listedeki sıradaki videoya sayfa içinden geç.
  const n = +(new URLSearchParams(location.search).get("ileri") || 0); if (!n) return;
  setTimeout(() => {
    const su = new URLSearchParams(location.search).get("v");
    const a = [...document.querySelectorAll('a[href*="/watch?v="][href*="list="]')].find((x) => new URL(x.href).searchParams.get("v") === "dQw4w9WgXcQ"); if (su !== "dQw4w9WgXcQ") sessionStorage.removeItem("byzYtOlmadi");
    console.log("BYZ ileri " + (a ? a.href.slice(0, 90) : "yok") + " an " + Math.round(performance.now())); if (a) a.click();
  }, n * 1000);
})();

(() => {
  if (location.pathname !== "/results") return;
  const yaz = (b, t) => { for (let i = 0; i < t.length; i += 900) console.log("BYZ " + b + " " + t.slice(i, i + 900)); };
  const dok = (n) => { const o = []; (function g(e, n) { if (o.length > 60 || n > 16) return; for (const c of e.children) { const r = c.getBoundingClientRect(), s = getComputedStyle(c); if (/^(SCRIPT|STYLE|SVG|svg|IMG|path)$/.test(c.tagName)) continue; if (r.top < 420) o.push("-".repeat(n) + c.tagName.toLowerCase() + (c.id ? "#" + c.id : "") + "." + String(c.className).slice(0, 60) + "[" + [r.left, r.top, r.width, r.height].map(Math.round) + "]" + (s.position !== "static" ? s.position : "") + (s.overflow !== "visible" ? " of=" + s.overflow : "") + (s.display === "none" ? "GIZLI" : "")); g(c, n + 1); } })(document.body, 0); yaz(n, o.join(" ~ ")); };
  const oz = (n) => yaz(n, location.search.slice(0, 200) + " serit=" + document.querySelectorAll(".byz-sekmeler").length + " secili=" + ((document.querySelector(".byz-sekmeler [aria-selected=true]") || {}).textContent || "yok") + " ilk=" + [...document.querySelectorAll("ytm-search h3, ytm-search h4, .shortsLockupViewModelHostOutsideMetadataTitle, ytm-section-list-renderer h3")].slice(0, 3).map((x) => x.textContent.trim().slice(0, 40)).join(" | ") + " karanlik=" + document.documentElement.hasAttribute("dark"));
  setTimeout(() => {
    const d = JSON.stringify(window.ytInitialData || {}); yaz("veri", d.length + " " + [...new Set(d.match(/"[a-zA-Z]*[cC]hip[a-zA-Z]*"/g) || [])].join(" ") + " bas=" + JSON.stringify((window.ytInitialData || {}).header || {}).slice(0, 700));
    dok("agac"); oz("ozet");
    if (!/dene=1/.test(location.search)) return;
    history.pushState({}, "", location.href.replace("&dene=1", "&sp=EgIQAQ%253D%253D")); dispatchEvent(new PopStateEvent("popstate", { state: {} }));
    setTimeout(() => oz("popstate"), 5000);
  }, 6500);
})();
