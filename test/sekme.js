// YouTube TV arama sekmeleri + ekran kayması denemesi (yalnızca deneme dalı)
const { execSync } = require("child_process"), zlib = require("zlib");
const sh = (c) => { try { return execSync(c, { encoding: "utf8", timeout: 60000, maxBuffer: 64e6 }).replace(/\r/g, ""); } catch (e) { return "HATA " + String(e.message).slice(0, 200); } };
const bekle = (ms) => new Promise((r) => setTimeout(r, ms));
const key = async (...k) => { for (const x of k) { sh("adb shell input keyevent " + x); await bekle(800); } };
const shot = (n) => { sh(`adb exec-out screencap -p > out/${n}.png; convert out/${n}.png -resize 960x -quality 60 out/${n}.jpg`); console.log("##IMG " + n); console.log(sh(`base64 -w 4000 out/${n}.jpg`).trim().split("\n").map((l) => "##B " + l).join("\n")); console.log("##END"); };
const dok = (n, t) => { const b = zlib.gzipSync(t, { level: 9 }).toString("base64"); console.log("##J " + n); for (let i = 0; i < b.length; i += 8000) console.log("##V " + b.slice(i, i + 8000)); console.log("##JEND"); };
const PKG = "com.boyraz.tarayici";
let ws, no = 0; const bek = new Map();
const cdp = (method, params = {}) => new Promise((r) => { const id = ++no; bek.set(id, r); ws.send(JSON.stringify({ id, method, params })); setTimeout(() => { if (bek.delete(id)) r({ error: "zaman" }); }, 30000); });
const ev = async (x) => { const r = await cdp("Runtime.evaluate", { expression: `(async()=>{${x}})()`, awaitPromise: true, returnByValue: true }); return r.result && r.result.result && !r.result.exceptionDetails ? r.result.result.value : JSON.stringify(r).slice(0, 600); };
const DURUM = `const e=document.scrollingElement,v=visualViewport,l=[];for(const x of document.querySelectorAll("*"))if(x.scrollTop||x.scrollLeft)l.push(x.tagName+"#"+x.id+":"+x.scrollTop+","+x.scrollLeft+"/"+x.scrollHeight+"-"+x.clientHeight);
 const a=document.activeElement,k=(s)=>{const x=document.querySelector(s);if(!x)return s+" yok";const r=x.getBoundingClientRect();return s+" "+[r.left,r.top,r.width,r.height].map(Math.round)};
 return JSON.stringify({h:location.hash,ic:innerWidth+"x"+innerHeight,ek:screen.width+"x"+screen.height,sy:scrollY,vv:v&&[v.offsetTop,v.pageTop,v.width,v.height,v.scale].map(x=>+x.toFixed(2)),kayan:l.slice(0,8),etkin:a&&a.tagName+"."+String(a.className).slice(0,60)+(a.tagName==="INPUT"?" v="+a.value+" "+JSON.stringify(a.getBoundingClientRect()):""),kutu:[k("html"),k("body"),k("#container"),k("ytlr-app"),k("ytlr-search-container"),k("ytlr-search-results")]})`;
const durum = async (n) => console.log("DURUM " + n + " " + await ev(DURUM) + " | " + sh("adb shell dumpsys input_method | grep -oE 'mInputShown=[a-z]+' | head -1").trim() + " | " + sh("adb shell dumpsys activity top | grep -E 'WebView\\{|DecorView|LinearLayout\\{' | tail -8").trim().replace(/\s+/g, " ").slice(0, 700));
const AGAC = (kok) => `const o=[];const g=(e,d)=>{if(o.length>150||d>34)return;for(const c of e.children){const r=c.getBoundingClientRect(),t=c.tagName.toLowerCase();if(/^(svg|path|style|script)$/.test(t))continue;const s=getComputedStyle(c);if(r.width>1&&r.height>1&&r.top<innerHeight&&r.bottom>0&&r.left<innerWidth*1.1)o.push("-".repeat(d)+t+(c.id?"#"+c.id:"")+"."+String(c.className).slice(0,90)+" ["+[r.left,r.top,r.width,r.height].map(Math.round)+"]"+(s.position!=="static"?" "+s.position:"")+(s.transform!=="none"?" T="+s.transform.slice(0,40):"")+(c.children.length?"":" «"+c.textContent.trim().slice(0,40)+"» "+s.fontSize+" "+s.color));g(c,d+1)}};const k=document.querySelector(${JSON.stringify(kok)});if(!k)return "kok yok";g(k,0);return o.join("\\n")`;
const komut = (q, p) => `const o=window._yttv||{};for(const k in o){const i=o[k]&&o[k].instance;if(i&&typeof i.resolveCommand==="function"){i.resolveCommand({searchEndpoint:{query:${JSON.stringify(q)}${p ? ',params:"' + p + '"' : ""}}});return "gitti "+k}}return "yok"`;
(async () => {
  const pid = sh(`adb shell pidof ${PKG}`).trim().split(" ")[0];
  sh(`adb forward tcp:9222 localabstract:webview_devtools_remote_${pid}`);
  let l = []; for (let i = 0; i < 20 && !l.length; i++) { try { l = await (await fetch("http://127.0.0.1:9222/json")).json(); } catch (e) { await bekle(1000); } }
  const t = l.find((x) => /youtube\.com\/tv/.test(x.url)) || l[0]; console.log("SAYFA " + (t && t.url));
  ws = new WebSocket(t.webSocketDebuggerUrl); await new Promise((r) => (ws.onopen = r));
  ws.onmessage = (m) => { const d = JSON.parse(m.data); if (d.id && bek.has(d.id)) { bek.get(d.id)(d); bek.delete(d.id); } else if (d.method === "Runtime.exceptionThrown") console.log("SAYFA HATASI " + JSON.stringify(d.params.exceptionDetails).slice(0, 300)); };
  await cdp("Runtime.enable"); await cdp("Page.enable");
  const K = { yukari: 19, asagi: 20, sol: 21, sag: 22, tamam: 23, geri: 4 };
  const OZ = `const f=[...document.querySelectorAll(".zylon-focus")].pop(),e=document.scrollingElement,c=[...document.querySelectorAll("ytlr-chip-certified")],r=document.querySelector("ytlr-search-results"),v=document.querySelector("video");
   const ek=(x)=>{const b=x.getBoundingClientRect();return b.width>1&&b.bottom>0&&b.top<innerHeight&&b.left<innerWidth&&b.right>0};
   const tasan=[...document.querySelectorAll("body *")].map(x=>[x,x.getBoundingClientRect()]).filter(([x,b])=>b.height>0&&b.bottom>innerHeight+30).slice(0,3).map(([x,b])=>x.tagName.toLowerCase()+"."+String(x.className).slice(0,20)+":"+Math.round(b.bottom));
   return "kay="+Math.round(scrollY)+" boy="+(e&&e.scrollHeight)+"/"+innerHeight+" "+location.hash.slice(0,60)+" ODAK="+(f?f.tagName.toLowerCase()+" «"+f.textContent.trim().slice(0,40)+"»":"yok")+" SEKME="+c.filter(ek).map(x=>(x.getAttribute("aria-pressed")==="true"?"*":"")+x.textContent.trim()).join(",")+" @"+(c[0]?Math.round(c[0].getBoundingClientRect().top):"-")+" KART="+(r?[...r.querySelectorAll("yt-lockup-view-model,ytlr-tile-renderer")].filter(ek).slice(0,3).map(x=>x.textContent.trim().replace(/\\s+/g," ").slice(0,60)).join(" | "):"")+" video="+(v?v.paused+"/"+v.currentTime.toFixed(0):"-")+" tasan="+tasan.join(" ")`;
  let n = 0;
  const adim = async (ad, ...t) => { await key(...t.map((x) => K[x])); await bekle(/tamam|geri/.test(t[t.length - 1] || "") ? 5000 : 900); const g = `s${String(++n).padStart(2, "0")}-${ad}`; console.log(`ADIM ${g} [${t.join(" ")}] ` + await ev(OZ)); shot(g); };
  const ara = async (q, p) => { console.log("ARA " + q + " " + await ev(komut(q, p))); await bekle(7000); };
  const uzat = `const d=document.createElement("div");d.style.cssText="position:absolute;left:0;top:0;width:1px;height:"+(innerHeight+60)+"px";document.body.appendChild(d);return document.scrollingElement.scrollHeight`;
  const ac = async (eski) => { await ev(eski ? `localStorage.setItem("byzEski","1")` : `localStorage.removeItem("byzEski")`); await cdp("Page.reload"); await bekle(12000); console.log("AC eski=" + eski + " " + await ev("return location.href+' '+document.title")); };
  const HANGI = process.argv[2];
  if (HANGI !== "sekme") {
    for (const eski of [true, false]) {
      await ac(eski); await ara("ciftcilik uzum"); await adim((eski ? "eski" : "yeni") + "-sonuc");
      await adim("klavye", "yukari", "yukari"); await adim("klavyeden-asagi", "asagi", "asagi", "asagi", "asagi"); await adim("saga", "sag"); await adim("bosa-asagi", "asagi", "asagi");
      await adim("video", "tamam"); await adim("videodan-geri", "geri"); await adim("videodan-geri2", "geri");
      await ara("ciftcilik uzum"); console.log("UZAT " + await ev(uzat)); await adim((eski ? "eski" : "yeni") + "-tasan-sayfada-asagi", "asagi", "asagi");
    }
    process.exit(0);
  }
  await ac(false); await ara("çiftçilik üzüm"); await adim("sonuc"); await adim("yukari", "yukari");
  await adim("shorts-uzeri", "sag"); await adim("shorts", "tamam"); await adim("shorts-asagi", "asagi"); await adim("shorts-video", "tamam"); await adim("shorts-video-geri", "geri");
  await adim("tekrar-yukari", "yukari"); await adim("izlenmeyen", "sag", "tamam"); await adim("videolar", "sag", "tamam"); await adim("son", "sag", "tamam"); await adim("canli", "sag", "tamam"); await adim("kanal", "sag", "tamam"); await adim("liste", "sag", "tamam");
  await adim("tumune-don", "sol", "sol", "sol", "sol", "sol", "sol", "sol", "tamam"); await adim("geri1", "geri"); await adim("geri2", "geri"); await adim("geri3", "geri");
  await ara("asma budama"); await adim("yeni-arama"); await adim("klavye", "yukari", "yukari"); await adim("harf", "tamam"); await adim("ara", "asagi", "asagi", "asagi", "asagi", "asagi");
  await ara("zxqvkjw qpzmxw vbnqx", "EgJAAQ%3D%3D"); await adim("sonucsuz");
  process.exit(0);
})().catch((e) => { console.log("HATA", e.stack); process.exit(0); });
