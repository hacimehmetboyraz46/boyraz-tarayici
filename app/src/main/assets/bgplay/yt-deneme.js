// YALNIZ DENEME: m.youtube.com sayfa dünyasında çalışır. İstekleri değiştirir (bv=...) ve sunucunun "bekle" komutunu günlüğe yazar.
(() => {
  const bv = new URLSearchParams(location.search).get("bv") || "yok";
  const L = (s) => console.log("BYZ " + s);
  L("basla " + bv);
  const S = JSON.stringify;
  const cfg = {
    channel: (p, c) => { c.clientScreen = "CHANNEL"; },
    oaeb: (p) => { p.params = "oAEBogYBLg"; },
    eafg: (p) => { p.params = "eAFgAQ"; },
    noad: (p) => { p.playbackContext.contentPlaybackContext.isInlinePlaybackNoAd = true; },
    adunit: (p, c) => { c.clientScreen = "ADUNIT"; },
    sade: () => {},
    yok: null,
  }[bv];
  let n = 0, acik = false, yuklendi = 0;
  // Sunucu video yerine "bekle" derse videoyu seçilen aday istekle bir kez yeniden yükle.
  function bekleGeldi(ms) {
    L("BEKLE " + ms + " ms, zaman " + Math.round(performance.now()));
    if (!cfg || yuklendi) return;
    yuklendi++; acik = true;
    const mp = document.getElementById("movie_player");
    if (!mp || !mp.loadVideoById) { L("oynatici yok " + !!mp); return; }
    const id = mp.getVideoData && mp.getVideoData().video_id, t = mp.getCurrentTime && mp.getCurrentTime();
    L("yeniden yukle " + id + " " + t);
    try { mp.loadVideoById(id, t || 0); } catch (e) { L("yukleme HATA " + e); }
  }
  JSON.stringify = new Proxy(S, { apply(f, t, a) {
    try {
      const o = a[0];
      if (o && typeof o === "object" && o.context && o.context.client) {
        const p = o.playerRequest || o;
        if (p.playbackContext && p.playbackContext.contentPlaybackContext) {
          if (n++ < 6) L("istek " + (o.playerRequest ? "watch" : "player") + " " + o.context.client.clientName + " ekran=" + o.context.client.clientScreen + " params=" + p.params +
            " attest=" + !!(p.attestationRequest || o.attestationRequest) + " ust=" + Object.keys(o).join(",") + " ic=" + Object.keys(p).join(",") + " cpc=" + Object.keys(p.playbackContext.contentPlaybackContext).join(","));
          if (cfg && acik) cfg(p, o.context.client);
        }
      }
    } catch (e) { L("hata " + e); }
    return Reflect.apply(f, t, a);
  } });
  // Video sunucusunun yanıtındaki parça türleri (35 = sonraki istek kuralı, 44 = hata, 58 = koruma durumu)
  function oku(ab) {
    const b = new Uint8Array(ab); let i = 0, bek = 0, medya = false; const out = [];
    const vi = () => {
      const x = b[i];
      if (x < 128) { i += 1; return x; }
      if (x < 192) { const r = (x & 63) + 64 * b[i + 1]; i += 2; return r; }
      if (x < 224) { const r = (x & 31) + 32 * (b[i + 1] + 256 * b[i + 2]); i += 3; return r; }
      if (x < 240) { const r = (x & 15) + 16 * (b[i + 1] + 256 * (b[i + 2] + 256 * b[i + 3])); i += 4; return r; }
      const r = b[i + 1] + 256 * (b[i + 2] + 256 * (b[i + 3] + 256 * b[i + 4])); i += 5; return r;
    };
    while (i < b.length && out.length < 40) {
      const tip = vi(), boy = vi();
      let ek = "";
      if (tip === 35 || tip === 44 || tip === 58) ek = "[" + Array.from(b.slice(i, i + 24)).map((x) => x.toString(16).padStart(2, "0")).join("") + "]";
      if (tip === 35 && boy && b[i] === 0x20) { let v = 0, c = 0, j = i + 1; do { v += (b[j] & 127) * 2 ** c; c += 7; } while (b[j++] & 128); bek = v; }
      if (tip === 21) medya = true;
      out.push(tip + ":" + boy + ek); i += boy;
    }
    if (bek > 1000 && !medya) bekleGeldi(bek);
    return out.join(" ");
  }
  let g = 0;
  const F0 = window.fetch;
  addEventListener("load", () => { const mp = document.getElementById("movie_player"); L("oynatici " + !!mp + " load=" + !!(mp && mp.loadVideoById) + " cue=" + !!(mp && mp.cueVideoById)); });
  const F = window.fetch;
  window.fetch = new Proxy(F, { apply(f, t, a) {
    const u = String((a[0] && a[0].url) || a[0]);
    const r = Reflect.apply(f, t, a);
    if (/youtubei\/v1\/(player|get_watch)/.test(u)) r.then((y) => { L("api " + u.replace(/.*v1\//, "").slice(0, 20) + " " + y.status); y.clone().text().then((x) => L("api yanit " + (x.match(/"playabilityStatus":\s*\{\s*"status":\s*"[A-Z_]+"/) || [""])[0].slice(-20) + " reklam=" + /adPlacements|adSlots/.test(x) + " noads=" + /no_ads/.test(x))); }).catch(() => 0);
    if (/googlevideo\.com\/videoplayback/.test(u) && g++ < 14) {
      const t0 = performance.now(), k = g;
      L("parca" + k + " istendi " + Math.round(t0) + " sabr=" + /sabr=1/.test(u));
      r.then((y) => y.clone().arrayBuffer().then((ab) => L("parca" + k + " bitti " + Math.round(performance.now()) + " durum=" + y.status + " boy=" + ab.byteLength + " " + oku(ab).slice(0, 330))), (e) => L("parca" + k + " HATA " + e)).catch((e) => L("parca" + k + " okunamadi " + e));
    }
    return r;
  } });
  const X = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (m, u) {
    if (/googlevideo\.com\/videoplayback/.test(String(u)) && g++ < 14) {
      const k = g; L("xhr" + k + " istendi " + Math.round(performance.now()) + " sabr=" + /sabr=1/.test(u));
      this.addEventListener("loadend", () => { let e = ""; try { if (this.response instanceof ArrayBuffer) e = "boy=" + this.response.byteLength + " " + oku(this.response).slice(0, 330); } catch (x) {} L("xhr" + k + " bitti " + Math.round(performance.now()) + " durum=" + this.status + " " + e); });
    }
    return X.apply(this, arguments);
  };
})();
