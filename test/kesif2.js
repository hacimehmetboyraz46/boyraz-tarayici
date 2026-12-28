// 2. keşif: YouTube TV'nin kendi sekme parçaları + klavye açılınca kayma (yalnızca deneme dalı)
const { execSync } = require("child_process"), zlib = require("zlib");
const sh = (c) => { try { return execSync(c, { encoding: "utf8", timeout: 60000, maxBuffer: 64e6 }).replace(/\r/g, ""); } catch (e) { return "HATA " + String(e.message).slice(0, 200); } };
const bekle = (ms) => new Promise((r) => setTimeout(r, ms));
const key = async (...k) => { for (const x of k) { sh("adb shell input keyevent " + x); await bekle(800); } };
const shot = (n) => { sh(`adb exec-out screencap -p > out/${n}.png; convert out/${n}.png -resize 960x -quality 60 out/${n}.jpg`); console.log("##IMG " + n); console.log(sh(`base64 -w 4000 out/${n}.jpg`).trim().split("\n").map((l) => "##B " + l).join("\n")); console.log("##END"); };
const dok = (n, t) => { const b = zlib.gzipSync(t, { level: 9 }).toString("base64"); console.log("##J " + n); for (let i = 0; i < b.length; i += 8000) console.log("##V " + b.slice(i, i + 8000)); console.log("##JEND"); };
const PKG = "com.boyraz.tarayici", JSDOK = process.argv[2] === "js";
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
  await cdp("Runtime.enable");
  console.log("UA " + await ev("return navigator.userAgent"));
  if (JSDOK) {
    const u = JSON.parse(await ev(`return JSON.stringify([...new Set([...document.scripts].map(s=>s.src).concat(performance.getEntriesByType("resource").map(r=>r.name)).filter(x=>/\\.js|\\/_\\/ytlr|kabuki/i.test(x)&&!/doubleclick|google\\./.test(x)))])`));
    console.log("BETIK\n" + u.join("\n"));
    let n = 0; for (const x of u) { try { const s = await (await fetch(x)).text(); console.log("BOY " + s.length + " " + x.slice(-90)); if (s.length > 30000) dok("js" + n++, s); } catch (e) { console.log("BETIK HATA " + e.message); } }
  }
  await ev(komut("uzum bagi")); await bekle(8000); await durum("sonuc"); shot("a0-sonuc"); console.log("AGAC\n" + await ev(AGAC("ytlr-search-container")));
  // ---- klavye
  if (!JSDOK) {
    sh("adb shell settings put secure show_ime_with_hard_keyboard 1"); console.log("IME " + sh("adb shell ime list -s").trim());
    await key(19); await durum("yukari1"); await key(19); await durum("yukari2"); shot("b1-kutu");
    await key(23); await bekle(3000); await durum("kutu-tamam"); shot("b2-klavye"); console.log("AGAC\n" + await ev(AGAC("ytlr-search-container")));
    sh("adb shell input text ciftcilik"); await bekle(1500); await durum("yazi"); shot("b3-yazi");
    await key(66); await bekle(6000); await durum("enter"); shot("b4-enter");
    if (/mInputShown=true/.test(sh("adb shell dumpsys input_method | grep -oE 'mInputShown=[a-z]+'"))) { await key(4); await bekle(1500); await durum("klavye kapandi"); shot("b5-geri"); }
    await key(20); await bekle(1000); await durum("asagi"); shot("b6-asagi");
    process.exit(0);
  }
  // ---- kendi parçalarıyla sekme
  await ev(`const p=JSON.parse;JSON.parse=function(){const o=p.apply(this,arguments);try{if(window.__ek&&o&&o.contents&&o.contents.sectionListRenderer&&o.estimatedResults!==undefined){window.__ek(o,o.contents.sectionListRenderer);window.__n=(window.__n||0)+1}}catch(e){window.__h=e.message}return o};return 1`);
  const Y = `const C=(q)=>["Tümü","Shorts","Videolar"].map((t,i)=>({chipCloudChipRenderer:{text:{simpleText:t},isSelected:!i,style:{styleType:"STYLE_DEFAULT"},navigationEndpoint:{searchEndpoint:{query:q,params:["","EgIQCQ%3D%3D","EgIQAQ%3D%3D"][i]}}}}));const S=["Tümü","Shorts","Videolar"];const E=(i)=>({searchEndpoint:{query:"uzum",params:["","EgIQCQ%3D%3D","EgIQAQ%3D%3D"][i]}});`;
  const D = {
    v1: "s.header={chipCloudRenderer:{chips:C('uzum')}}",
    v2: "s.contents.unshift({chipCloudRenderer:{chips:C('uzum')}})",
    v3: "s.contents[0].shelfRenderer.headerRenderer={chipCloudRenderer:{chips:C('uzum')}}",
    v4: "o.header={searchHeaderRenderer:{chipBar:{chipCloudRenderer:{chips:C('uzum')}}}};s.subMenu={chipCloudRenderer:{chips:C('uzum')}}",
    v5: "s.contents.unshift({shelfRenderer:{content:{horizontalListRenderer:{items:S.map((t,i)=>({buttonRenderer:{text:{simpleText:t},style:'STYLE_DEFAULT',size:'SIZE_DEFAULT',navigationEndpoint:E(i),command:E(i)}})),collapsedItemCount:3,visibleItemCount:3}},tvhtml5Style:{style:'TV_SHELF_STYLE_DEFAULT'}}})",
    v6: "s.contents.unshift({itemSectionRenderer:{contents:[{chipCloudRenderer:{chips:C('uzum')}}]}})",
    v7: "s.contents.unshift({shelfRenderer:{content:{horizontalListRenderer:{items:S.map((t,i)=>({buttonViewModel:{title:t,style:'BUTTON_VIEW_MODEL_STYLE_MONO',type:'BUTTON_VIEW_MODEL_TYPE_TONAL',buttonSize:'BUTTON_VIEW_MODEL_SIZE_DEFAULT',state:'BUTTON_VIEW_MODEL_STATE_ACTIVE',onTap:{innertubeCommand:E(i)}}}))}}}})",
    v8: "s.contents.unshift({horizontalListRenderer:{items:S.map((t,i)=>({chipViewModel:{text:t,selected:!i,tapCommand:{innertubeCommand:E(i)}}}))}},{chipBarViewModel:{chips:S.map((t,i)=>({chipViewModel:{text:t,selected:!i,tapCommand:{innertubeCommand:E(i)}}}))}})",
  };
  let i = 0;
  for (const k in D) {
    await ev(`window.__ek=(o,s)=>{${Y}${D[k]}};window.__h="";return 1`);
    console.log("DENEME " + k + " " + await ev(komut("uzum " + ["bag", "asma", "hasat", "pekmez", "fidan", "asi", "budama", "ilac"][i++]))); await bekle(6000);
    shot("d-" + k); console.log("n/h " + await ev("return (window.__n||0)+' '+(window.__h||'')")); console.log("AGAC " + k + "\n" + (await ev(AGAC("ytlr-search-results"))).split("\n").slice(0, 40).join("\n"));
  }
  process.exit(0);
})().catch((e) => { console.log("HATA", e.stack); process.exit(0); });
