// youtube.com/tv keşfi: arama isteği, sonuç yapısı, ekran kayması (yalnızca deneme dalı)
const { execSync } = require("child_process"), zlib = require("zlib");
const sh = (c) => { try { return execSync(c, { encoding: "utf8", timeout: 60000, maxBuffer: 64e6 }).replace(/\r/g, ""); } catch (e) { return "HATA " + String(e.message).slice(0, 200); } };
const bekle = (ms) => new Promise((r) => setTimeout(r, ms));
const key = async (...k) => { for (const x of k) { sh("adb shell input keyevent " + x); await bekle(700); } };
const shot = (n) => { sh(`adb exec-out screencap -p > out/${n}.png; convert out/${n}.png -resize 960x -quality 60 out/${n}.jpg`); console.log("##IMG " + n); console.log(sh(`base64 -w 4000 out/${n}.jpg`).trim().split("\n").map((l) => "##B " + l).join("\n")); console.log("##END"); };
const json = (n, o) => { const b = zlib.gzipSync(typeof o === "string" ? o : JSON.stringify(o)).toString("base64"); console.log("##J " + n); for (let i = 0; i < b.length; i += 4000) console.log("##V " + b.slice(i, i + 4000)); console.log("##JEND"); };
const PKG = "com.boyraz.tarayici", Q = "çiftçilik üzüm";
let ws, no = 0, bek = new Map(), istek = new Map(), aramalar = [];
const cdp = (method, params = {}) => new Promise((r) => { const id = ++no; bek.set(id, r); ws.send(JSON.stringify({ id, method, params })); setTimeout(() => { if (bek.delete(id)) r({ error: "zaman" }); }, 20000); });
const ev = async (x) => { const r = await cdp("Runtime.evaluate", { expression: `(async()=>{${x}})()`, awaitPromise: true, returnByValue: true }); return r.result && r.result.result ? r.result.result.value : JSON.stringify(r).slice(0, 400); };
const DURUM = `const e=document.scrollingElement,v=visualViewport,l=[];for(const x of document.querySelectorAll("*"))if(x.scrollTop>0||x.scrollLeft>0)l.push(x.tagName+"."+x.className+":"+x.scrollTop+","+x.scrollLeft);
 const a=document.activeElement;return JSON.stringify({href:location.href,ic:innerWidth+"x"+innerHeight,dpr:devicePixelRatio,sy:scrollY,st:e&&e.scrollTop,sh:e&&e.scrollHeight,ch:e&&e.clientHeight,vv:v&&[v.offsetTop,v.pageTop,v.height,v.scale],kayan:l.slice(0,8),etkin:a&&a.tagName+"."+a.className,odak:[...document.querySelectorAll('[class*="focus"]')].slice(0,12).map(x=>x.tagName.toLowerCase()+"."+x.className).join(" > ").slice(0,900)})`;
const durum = async (n) => console.log("DURUM " + n + " " + await ev(DURUM) + " pencere=" + sh(`adb shell dumpsys window | grep -m1 -oE 'mInputMethodTarget=.*|imeInsets.*'`).trim().slice(0, 100) + " ime=" + sh("adb shell dumpsys input_method | grep -m1 -oE 'mInputShown=[a-z]+'").trim());
const AGAC = `const o=[];const g=(e,d)=>{if(o.length>260||d>26)return;for(const c of e.children){const r=c.getBoundingClientRect();if(r.width<2||r.height<2||r.bottom<-200||r.top>innerHeight+400)continue;const t=c.tagName.toLowerCase();if(/^(svg|path|img|style|script)$/.test(t))continue;const s=getComputedStyle(c);o.push("-".repeat(d)+t+(c.id?"#"+c.id:"")+"."+String(c.className).slice(0,110)+" ["+[r.left,r.top,r.width,r.height].map(Math.round)+"]"+(s.transform!=="none"?" T="+s.transform.slice(0,50):"")+(c.children.length?"":" «"+c.textContent.trim().slice(0,50)+"»"));g(c,d+1)}};g(document.body,0);return o.join("\\n")`;
(async () => {
  const pid = sh(`adb shell pidof ${PKG}`).trim().split(" ")[0];
  console.log("PID", pid, sh("adb shell cat /proc/net/unix | grep -o 'webview_devtools_remote.*' | sort -u").trim());
  sh(`adb forward tcp:9222 localabstract:webview_devtools_remote_${pid}`);
  const l = await (await fetch("http://127.0.0.1:9222/json")).json();
  console.log(l.map((x) => x.type + " " + x.url).join("\n"));
  const t = l.find((x) => /youtube\.com\/tv/.test(x.url)) || l[0];
  ws = new WebSocket(t.webSocketDebuggerUrl); await new Promise((r) => (ws.onopen = r));
  ws.onmessage = async (m) => {
    const d = JSON.parse(m.data);
    if (d.id && bek.has(d.id)) { bek.get(d.id)(d); bek.delete(d.id); return; }
    if (d.method === "Network.requestWillBeSent" && /youtubei\/v1\/(search|browse|guide)/.test(d.params.request.url)) istek.set(d.params.requestId, d.params.request);
    if (d.method === "Network.loadingFinished" && istek.has(d.params.requestId)) {
      const q = istek.get(d.params.requestId); istek.delete(d.params.requestId);
      const b = await cdp("Network.getResponseBody", { requestId: d.params.requestId }), t = b.result ? (b.result.base64Encoded ? Buffer.from(b.result.body, "base64").toString() : b.result.body) : "";
      const p = q.postData || ""; aramalar.push({ url: q.url, p, t, h: q.headers });
      console.log("ISTEK", q.url.slice(0, 120), "gövde=" + p.length, "yanıt=" + t.length, "chip=" + (t.match(/[a-zA-Z]*[cC]hip[a-zA-Z]*Renderer/g) || []).filter((x, i, a) => a.indexOf(x) === i).join(","), p.replace(/"context":\{.*?\},"(?=query|params|browseId|continuation|webSearch|suggest|racy)/, '"').slice(0, 300));
    }
  };
  await cdp("Network.enable", { maxTotalBufferSize: 5e7, maxResourceBufferSize: 2e7, maxPostDataSize: 1e6 });
  await cdp("Runtime.enable");
  shot("k0-acilis"); await durum("acilis");
  await key(20, 20, 20, 22, 22, 22, 23); await bekle(9000); shot("k1-misafir"); await durum("misafir");
  console.log("AGAC ana\n" + await ev(AGAC));
  console.log("YTTV " + await ev(`const o=window._yttv||{};return Object.keys(o).map(k=>k+":"+(o[k]&&o[k].instance?Object.keys(o[k].instance).length+(typeof o[k].instance.resolveCommand==="function"?"*COZ*":""):"")).join(" ").slice(0,1500)`));
  // gerçek yol: soldan aramaya, uygulamanın/klavyenin tuşlarıyla
  sh("adb shell settings put secure show_ime_with_hard_keyboard 1");
  await key(21, 21, 19, 19, 19, 19, 19); await durum("sol menü"); shot("k2-solmenu");
  await key(23); await bekle(4000); shot("k3-arama"); await durum("arama");
  console.log("AGAC arama\n" + await ev(AGAC));
  await key(19); await durum("yukari"); await key(23); await bekle(2500); shot("k4-kutu"); await durum("kutu tamam");
  sh("adb shell input text uzum"); await bekle(2500); shot("k5-yazi"); await durum("yazi");
  await key(66); await bekle(6000); shot("k6-sonuc"); await durum("sonuc");
  await key(4); await bekle(1500); shot("k7-geri"); await durum("geri");
  // komutla arama
  const komut = (p) => `const o=window._yttv||{};for(const k in o){const i=o[k]&&o[k].instance;if(i&&typeof i.resolveCommand==="function"){i.resolveCommand({searchEndpoint:{query:${JSON.stringify(Q)}${p ? ',params:"' + p + '"' : ""}}});return "gitti "+k}}return "yok"`;
  console.log("KOMUT", await ev(komut(""))); await bekle(7000); shot("k8-komut"); await durum("komut"); console.log("AGAC sonuc\n" + await ev(AGAC));
  await key(20); shot("k9-asagi"); await durum("asagi"); await key(20); await bekle(1500); shot("k10-asagi2"); await durum("asagi2");
  console.log("KOMUT shorts", await ev(komut("EgIQCQ%3D%3D"))); await bekle(7000); shot("k11-shorts"); await durum("shorts");
  await ev(`location.hash="#/search?q="+encodeURIComponent("bag budama")`); await bekle(7000); shot("k12-hash"); await durum("hash");
  const s = aramalar.filter((x) => /v1\/search/.test(x.url));
  console.log("ARAMA SAYISI", s.length);
  s.slice(0, 3).forEach((x, i) => { json("istek" + i, { url: x.url, p: x.p, h: x.h }); json("yanit" + i, x.t); });
  const b = aramalar.find((x) => /v1\/browse/.test(x.url)); if (b) json("ana", b.t);
  if (s.length) {
    // her süzgeç gerçekten ne getiriyor?
    const F = { tumu: "", video: "EgIQAQ%3D%3D", shorts: "EgIQCQ%3D%3D", kanal: "EgIQAg%3D%3D", liste: "EgIQAw%3D%3D", film: "EgIQBA%3D%3D", canli: "EgJAAQ%3D%3D", tarih: "CAISAhAB", tarih2: "CAI%3D", izlenme: "CAMSAhAB", bugun: "EgIIAg%3D%3D", hafta: "EgIIAw%3D%3D", hafta_v: "EgQIAxAB", ay: "EgIIBA%3D%3D", kisa: "EgIYAQ%3D%3D", uzun: "EgIYAg%3D%3D" };
    console.log("SUZGEC\n" + await ev(`const u=${JSON.stringify(s[0].url)},p=JSON.parse(${JSON.stringify(s[0].p)}),h=${JSON.stringify(s[0].h)},F=${JSON.stringify(F)},o=[];
      for(const k of ["User-Agent","Referer","sec-ch-ua","sec-ch-ua-mobile","sec-ch-ua-platform"])delete h[k];
      for(const k in F){const g={...p,query:${JSON.stringify(Q)}};delete g.params;if(F[k])g.params=F[k];try{const r=await(await fetch(u,{method:"POST",headers:h,body:JSON.stringify(g)})).json();const t=JSON.stringify(r);
      const n=(x)=>(t.match(new RegExp('"'+x+'"',"g"))||[]).length;const bas=[];(function g2(x){if(!x||typeof x!=="object"||bas.length>40)return;if(x.tileRenderer){const m=x.tileRenderer;const md=m.metadata&&m.metadata.tileMetadataRenderer;bas.push((m.contentType||"").replace("TILE_CONTENT_TYPE_","")+":"+((md&&md.title&&(md.title.simpleText||(md.title.runs||[]).map(q=>q.text).join("")))||"").slice(0,30));return}for(const q in x)g2(x[q])})(r.contents||{});
      o.push(k+" "+F[k]+" uzunluk="+t.length+" tile="+n("tileRenderer")+" raf="+n("shelfRenderer")+" reel="+n("reelWatchEndpoint")+" :: "+bas.slice(0,6).join(" | ")+" ... "+bas.slice(-3).join(" | "))}catch(e){o.push(k+" HATA "+e.message)}}return o.join("\\n")`));
  }
  process.exit(0);
})().catch((e) => { console.log("HATA", e.stack); process.exit(0); });
