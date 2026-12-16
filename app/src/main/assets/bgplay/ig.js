// Boyraz Tarayıcı: Instagram gönderisindeki video/fotoğraf adreslerini uygulamaya verir (indirme için).
(function () {
  if (top !== self) return;
  let port;
  try { port = browser.runtime.connectNative("boyraz"); } catch (e) { return; }

  const ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
  const shortcode = () => {
    const m = location.pathname.match(/\/(?:p|reels?|tv)\/([A-Za-z0-9_-]+)/);
    return m ? m[1] : null;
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
    const txt = await get("/api/v1/media/" + mediaId(code) + "/info/", {
      "X-IG-App-ID": "936619743392459",
      "X-Requested-With": "XMLHttpRequest",
      "X-CSRFToken": cookie("csrftoken"),
      "X-ASBD-ID": "129477",
    });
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
    for (const v of document.querySelectorAll("video")) {
      const s = v.currentSrc || v.src;
      if (s && s.startsWith("http")) items.push({ v: true, url: s, w: v.videoWidth || 0, h: v.videoHeight || 0 });
    }
    const og = document.querySelector('meta[property="og:video"],meta[property="og:video:secure_url"]');
    if (!items.length && og && og.content) items.push({ v: true, url: og.content, w: 0, h: 0 });
    return { title: "", user: "", items: items };
  }

  async function info() {
    const code = shortcode();
    if (!code) throw new Error("Önce bir gönderiyi ya da reels videosunu aç");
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

  port.onMessage.addListener(async (msg) => {
    if (!msg || msg.t !== "ig") return;
    let res;
    try {
      const r = await info();
      res = { t: "igres", ok: true, title: r.title, user: r.user, items: r.items, code: shortcode() || "" };
    } catch (e) {
      res = { t: "igres", ok: false, err: String((e && e.message) || e) };
    }
    try { port.postMessage(res); } catch (e) {}
  });
})();
