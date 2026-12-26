// uBO Lite'ın yayınladığı derlenmiş kuralları (uBlockOrigin/uBOL-home, GPL-3.0) TV'nin belleğe
// açmadan doğrudan okuyabildiği tek dosyaya çevirir: app/src/main/assets/engel/engel.bin
// Kullanım: node kurallar.mjs <uBOL-home/chromium> <çıktı klasörü> (listeleri indirip çalıştıran: kurallar.sh)
// Dosyanın biçimi değişirse sürüm sayısı burada, Engel.kt'de, Paket.kt'de ve paket adında (engel-1.bin) birlikte artar.
import fs from "node:fs";
import path from "node:path";

const [src, out] = process.argv.slice(2);
if (!src || !out) { console.error("kullanım: node kurallar.mjs <chromium klasörü> <çıktı>"); process.exit(2); }
const SETS = ["ublock-filters", "easylist", "easyprivacy", "pgl", "ublock-badware", "tur-0", "annoyances-cookies"];
const R = path.join(src, "rulesets");
const read = (p) => fs.readFileSync(path.join(R, p), "utf8");
const has = (p) => fs.existsSync(path.join(R, p));
const json = (p) => (has(p) ? JSON.parse(read(p)) : null);

// ---------------------------------------------------------------- ikili dosya

const M = 0xffffffffffffffffn, POS = 0x7fffffffffffffffn;
const cache = new Map();
/** FNV-1a 64 bit (işaretsiz üst bit atılır); Engel.kt'deki hash ile aynı olmalı. */
function hash(s) {
  let h = cache.get(s);
  if (h !== undefined) return h;
  h = 0xcbf29ce484222325n;
  for (let i = 0; i < s.length; i++) h = ((h ^ BigInt(s.charCodeAt(i))) * 0x100000001b3n) & M;
  h &= POS;
  cache.set(s, h);
  return h;
}

let buf = Buffer.alloc(1 << 24), pos = 0;
const need = (n) => { if (pos + n > buf.length) buf = Buffer.concat([buf, Buffer.alloc(buf.length)]); };
const i8 = (v) => { need(1); buf[pos++] = v & 255; };
const i16 = (v) => { need(2); buf.writeUInt16LE(v & 0xffff, pos); pos += 2; };
const i32 = (v) => { need(4); buf.writeInt32LE(v | 0, pos); pos += 4; };
const i64 = (v) => { need(8); buf.writeBigInt64LE(v, pos); pos += 8; };
const align = () => { while (pos & 7) i8(0); };

const strs = new Map();
/** Metni bir kez yazar, yerini döndürür. */
function str(s) {
  let p = strs.get(s);
  if (p !== undefined) return p;
  const b = Buffer.from(s, "utf8");
  p = pos;
  i32(b.length);
  need(b.length);
  b.copy(buf, pos);
  pos += b.length;
  strs.set(s, p);
  return p;
}
const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
/** Sıralı özet kümesi. */
function set(names) {
  const a = [...new Set([...names].map(hash))].sort(cmp);
  align();
  const p = pos;
  i32(a.length); i32(0);
  a.forEach(i64);
  return p;
}
/** özet → sayı listesi. */
function index(map) {
  const keys = [...map.keys()].sort(cmp);
  align();
  const p = pos;
  i32(keys.length);
  let n = 0;
  for (const k of keys) n += map.get(k).length;
  i32(n);
  keys.forEach(i64);
  let at = 0;
  for (const k of keys) { i32(at); at += map.get(k).length; }
  i32(at);
  for (const k of keys) map.get(k).forEach(i32);
  return p;
}
const push = (m, k, v) => { const a = m.get(k); if (a) a.push(v); else m.set(k, [v]); };

// ---------------------------------------------------------------- başlık (yerler sonradan doldurulur)

const HEAD = ["psl", "any", "third", "rules", "byToken", "byReq", "byInit", "loose", "cssHost", "cssRegex",
  "genMap", "genHigh", "genExc", "fnTable", "calls", "callHost", "callRegex", "war", "tarih"];
i32(0x31474e45); i32(1);
const headAt = pos;
HEAD.forEach(() => i32(0));
const mark = (name, p) => buf.writeInt32LE(p, headAt + 4 * HEAD.indexOf(name));

// ---------------------------------------------------------------- ağ kuralları

const TYPES = ["main_frame", "sub_frame", "stylesheet", "script", "image", "font", "object", "xmlhttprequest",
  "ping", "media", "websocket", "other"];
const bit = (t) => { const i = TYPES.indexOf(t); return i < 0 ? 1 << 11 : 1 << i; };
const mask = (l) => l.reduce((a, t) => a | bit(t), 0);
const ALL = 0xfff;
const ACT = { block: 0, allow: 1, redirect: 2 };

const anyDom = new Set(), thirdDom = new Set(), rules = [], war = [];
let skipped = 0;
for (const name of SETS) for (const dir of ["main", "regex"]) {
  for (const r of json(`${dir}/${name}.json`) ?? []) {
    const c = r.condition, a = r.action;
    const red = a.redirect?.extensionPath;
    if (!(a.type in ACT) || (a.type === "redirect" && !red) || c.responseHeaders || c.topDomains || c.excludedTopDomains) {
      skipped++; continue;
    }
    const keys = Object.keys(c);
    if (a.type === "block" && c.requestDomains && keys.every((k) => k === "requestDomains" || k === "domainType") &&
      c.domainType !== "firstParty" && (r.priority ?? 1) <= 10) {
      const s = c.domainType ? thirdDom : anyDom;
      c.requestDomains.forEach((d) => s.add(d));
      continue;
    }
    let warId = 0;
    if (red) {
      const f = path.basename(red);
      warId = war.indexOf(f);
      if (warId < 0) warId = war.push(f) - 1;
    }
    const types = c.resourceTypes ? mask(c.resourceTypes)
      : c.excludedResourceTypes ? ALL & ~mask(c.excludedResourceTypes) : ALL & ~1;
    rules.push({
      act: ACT[a.type], pr: r.priority ?? 1, types, war: warId, c,
      party: c.domainType === "firstParty" ? 1 : c.domainType === "thirdParty" ? 2 : 0,
      met: (c.requestMethods ?? []).reduce((x, m) => x | (m === "get" ? 1 : m === "post" ? 2 : 4), 0),
    });
  }
}

/** Kuralın adreste mutlaka bütün olarak geçecek parçaları. */
function tokens(f) {
  const res = [];
  const s = f.toLowerCase(), re = /[a-z0-9%]+/g;
  let m;
  while ((m = re.exec(s))) {
    const l = m.index, r = l + m[0].length;
    if (l === 0 || s[l - 1] === "*") continue;
    if (r === s.length || s[r] === "*") continue;
    res.push(m[0]);
  }
  return res;
}
const freq = new Map();
for (const r of rules) if (r.c.urlFilter) for (const t of tokens(r.c.urlFilter)) freq.set(t, (freq.get(t) ?? 0) + 1);
for (const t of ["https", "http", "www", "com", "js", "net", "org", "html", "php", "css", "png", "jpg", "gif", "tr", "co"]) {
  freq.set(t, 1e6);
}

align();
const lists = new Map();
function list(names) {
  if (!names?.length) return 0;
  const key = names.join();
  let p = lists.get(key);
  if (p) return p;
  p = set(names);
  lists.set(key, p);
  return p;
}
const byToken = new Map(), byReq = new Map(), byInit = new Map(), loose = [];
const recs = rules.map((r, i) => {
  const c = r.c;
  let f = c.urlFilter ?? c.regexFilter ?? "", fl = 0;
  if (c.regexFilter) fl |= 8;
  if (c.isUrlFilterCaseSensitive) fl |= 16;
  const best = c.urlFilter ? tokens(f).sort((a, b) => freq.get(a) - freq.get(b))[0] : undefined;
  if (c.urlFilter) {
    if (f.startsWith("||")) { fl |= 1; f = f.slice(2); }
    else if (f.startsWith("|")) { fl |= 2; f = f.slice(1); }
    if (f.endsWith("|")) { fl |= 4; f = f.slice(0, -1); }
    if (!(fl & 3)) f = f.replace(/^\*+/, "");
    if (!(fl & 4)) f = f.replace(/\*+$/, "");
    if (!(fl & 16)) f = f.toLowerCase();
  }
  if (f) fl |= 32;
  if (c.requestDomains) c.requestDomains.forEach((d) => push(byReq, hash(d), i));
  else if (best && freq.get(best) < 1e6) push(byToken, hash(best), i);
  else if (c.initiatorDomains) c.initiatorDomains.forEach((d) => push(byInit, hash(d), i));
  else if (best) push(byToken, hash(best), i);
  else loose.push(i);
  return { ...r, fl, pat: f ? str(f) : 0 };
});
const lst = recs.map((r) => [list(r.c.initiatorDomains), list(r.c.excludedInitiatorDomains),
  list(r.c.requestDomains), list(r.c.excludedRequestDomains)]);
align();
mark("rules", pos);
i32(recs.length); i32(0);
recs.forEach((r, i) => {
  i8(r.act); i8(r.pr); i16(r.types); i8(r.party); i8(r.fl); i8(r.met); i8(0);
  i32(r.war); i32(r.pat);
  lst[i].forEach(i32);
});
mark("any", set(anyDom));
mark("third", set(thirdDom));
mark("byToken", index(byToken));
mark("byReq", index(byReq));
mark("byInit", index(byInit));
align(); mark("loose", pos);
i32(loose.length); loose.forEach(i32);

// Çok parçalı alan adı uzantıları (com.tr, co.uk …): "aynı site mi" sorusu için.
const psl = [];
const pslFile = [path.join(src, "../assets/thirdparties/publicsuffix.org/list/effective_tld_names.dat"),
  process.env.PSL ?? ""].find((p) => p && fs.existsSync(p));
if (pslFile) {
  for (const l of fs.readFileSync(pslFile, "utf8").split("\n")) {
    const s = l.trim();
    if (!s || s.startsWith("//") || s.startsWith("!")) continue;
    if (s.startsWith("*.")) psl.push(s.slice(2) + "/*"); else if (s.includes(".")) psl.push(s);
  }
}
for (const s of ["com.tr", "gov.tr", "edu.tr", "org.tr", "net.tr", "gen.tr", "web.tr", "bel.tr", "k12.tr", "av.tr", "dr.tr",
  "info.tr", "biz.tr", "name.tr", "tv.tr", "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "co.jp", "com.br", "co.in",
  "com.az", "co.kr", "com.cn", "com.mx", "com.ua", "co.za", "github.io", "blogspot.com", "pages.dev", "workers.dev",
  "web.app", "vercel.app", "netlify.app", "herokuapp.com"]) psl.push(s);
mark("psl", set(psl));

// ---------------------------------------------------------------- görünüm (reklam boşluklarını gizleme)

/** uBO'nun kuralını düz CSS'e çevirir; çevrilemeyen (betik isteyen) kural atlanır. */
function toCss(sel) {
  if (sel[0] !== "{") return sel;
  const o = JSON.parse(sel);
  const [act, arg] = o.action ?? [];
  if (o.tasks?.length) return null;
  if (act === "style") return "\u0001" + o.selector + "{" + arg + "}";
  if (act === "remove" || act === undefined) return o.selector;
  return null;
}
const cssHost = new Map(), cssRegex = [];
for (const name of SETS) {
  const s = json(`scripting/specific/${name}.json`);
  if (!s) continue;
  const css = s.selectors.map(toCss);
  const refs = (i) => JSON.parse(`[${s.selectorLists[i]}]`).map((n) => {
    const t = css[n >= 0 ? n : ~n];
    return t === null ? 0 : n >= 0 ? str(t) : -str(t);
  }).filter((n) => n !== 0);
  s.hostnames.forEach((h, i) => refs(s.selectorListRefs[i]).forEach((n) => push(cssHost, hash(h), n)));
  for (let i = 0; i < s.regexes.length; i += 3) {
    const l = refs(s.regexes[i + 2]);
    if (l.length) cssRegex.push([str(s.regexes[i]), str(s.regexes[i + 1]), l]);
  }
}
mark("cssHost", index(cssHost));
align(); mark("cssRegex", pos);
i32(cssRegex.length);
cssRegex.forEach(([a, b, l]) => { i32(a); i32(b); i32(l.length); l.forEach(i32); });

const genMap = new Map(), genHigh = [], genExc = new Map();
for (const name of SETS) {
  const p = `scripting/generic/${name}.js`;
  if (!has(p)) continue;
  const self = {};
  new Function("self", read(p))(self);
  for (const m of self.genericSelectorMaps ?? []) for (const [h, sel] of m) push(genMap, BigInt(h), str(sel));
  for (const g of self.genericDetails ?? []) {
    if (g.highlyGeneric) genHigh.push(str(g.highlyGeneric));
    g.hostnames.forEach((h, i) => push(genExc, hash(h), str(g.exceptions[i])));
  }
}
mark("genMap", index(genMap));
mark("genExc", index(genExc));
align(); mark("genHigh", pos);
i32(genHigh.length); genHigh.forEach(i32);

// ---------------------------------------------------------------- siteye özel betikler (YouTube reklamı vb.)

const fns = [], calls = [], callHost = new Map(), callRegex = [];
const grab = (code, name) => {
  const m = new RegExp(`const ${name} = (?:/\\*.*?\\*/ )?(\\[.*\\]);$`, "m").exec(code);
  return m ? JSON.parse(m[1]) : [];
};
["main", "isolated"].forEach((world, w) => {
  const lib = read(`scripting/scriptlet/${world}/scriptlet-begin.js`);
  // Kitaplıktaki her işlev: kaynağı ve kullandığı diğer işlevler.
  const re = /^(?:async function|function|class) ([\w$]+)/gm, at = [];
  let m;
  while ((m = re.exec(lib))) at.push([m[1], m.index]);
  const ids = new Map(), base = fns.length;
  at.forEach(([n], i) => ids.set(n, base + i));
  at.forEach(([n, p], i) => {
    let body = lib.slice(p, at[i + 1]?.[1] ?? lib.length);
    // Üst düzey tanım, satır başındaki "}" ile biter; ardından gelen "Ad.x = …" ekleri de alınır.
    const end = /^\}\n/m.exec(body);
    const cut = end.index + 2;
    const rest = body.slice(cut);
    const extra = i === at.length - 1 ? rest.split(/^\/\*{20}|^const |^scriptletGlobals\./m)[0] : rest;
    body = body.slice(0, cut) + extra;
    const deps = [...new Set(body.match(/[A-Za-z_$][\w$]*/g))].filter((x) => x !== n && ids.has(x)).map((x) => ids.get(x));
    fns.push([str(body), w, deps]);
  });
  const refNames = /functionRefs = (?:\/\*.*?\*\/ )?\[(.*)\]/.exec(lib)[1].split(",").map((s) => s.trim());
  for (const name of SETS) {
    const p = `scripting/scriptlet/${world}/${name}.js`;
    if (!has(p)) continue;
    const code = read(p);
    const hosts = grab(code, "scriptletHostnames"), refs = grab(code, "arglistRefs");
    const regs = grab(code, "scriptletFromRegexes"), argl = grab(code, "arglists"), args = grab(code, "args");
    const first = calls.length + 1; // 0 = yok; ref 0 = "bu sitede hiç betik çalıştırma"
    argl.forEach((a) => {
      const l = a ? JSON.parse(`[${a}]`) : [];
      const fn = l.length ? ids.get(refNames[l[0]]) : -1;
      if (fn === undefined) throw new Error(`bilinmeyen betik: ${refNames[l[0]]}`);
      calls.push([fn, l.length ? str(l.slice(1).map((x) => JSON.stringify(args[x])).join(",")) : 0]);
    });
    const ref = (s) => JSON.parse(`[${s}]`).map((n) => (n >= 0 ? first + n : -(first + ~n)));
    hosts.forEach((h, i) => { if (!h.endsWith(">>")) ref(refs[i]).forEach((n) => push(callHost, hash(h), n)); });
    for (let i = 0; i < regs.length; i += 2) {
      const { needle, hn, pn } = regs[i];
      callRegex.push([str(needle), str(hn), pn ? str(pn) : 0, ref(regs[i + 1])]);
    }
  }
});
align(); mark("fnTable", pos);
i32(fns.length);
{
  // Önce sabit boylu tablo, ardından bağımlılık listeleri.
  let d = 0;
  fns.forEach(([s, w, deps]) => { i32(s); i32(w); i32(d); i32(deps.length); d += deps.length; });
  fns.forEach(([, , deps]) => deps.forEach(i32));
}
align(); mark("calls", pos);
i32(calls.length); calls.forEach(([f, a]) => { i32(f); i32(a); });
mark("callHost", index(callHost));
align(); mark("callRegex", pos);
i32(callRegex.length);
callRegex.forEach(([a, b, c, l]) => { i32(a); i32(b); i32(c); i32(l.length); l.forEach(i32); });

// ---------------------------------------------------------------- engellenen betiğin yerine konan boş dosyalar

fs.mkdirSync(out, { recursive: true });
const MIME = { js: "text/javascript", css: "text/css", html: "text/html", json: "application/json", txt: "text/plain",
  xml: "text/xml", gif: "image/gif", png: "image/png", mp3: "audio/mpeg", mp4: "video/mp4" };
const warRows = war.map((f) => {
  const b = fs.readFileSync(path.join(src, "web_accessible_resources", f));
  return [str(MIME[f.split(".").pop()] ?? "text/plain"), str(b.toString("latin1"))];
});
align(); mark("war", pos);
i32(warRows.length); warRows.forEach((r) => r.forEach(i32));

mark("tarih", Math.floor(Date.now() / 60000));

// Listelerin biçimi değişirse engelsiz sürüm çıkmasın: derleme burada dursun.
if (recs.length < 5000 || anyDom.size + thirdDom.size < 30000 || cssHost.size < 10000 || fns.length < 50 || psl.length < 5000)
  throw new Error("Kural sayısı beklenenden az; uBOL listelerinin biçimi değişmiş olabilir");
fs.writeFileSync(path.join(out, "engel.bin"), buf.subarray(0, pos));
console.log(JSON.stringify({ bayt: pos, kural: recs.length, atlanan: skipped, alanAdi: anyDom.size + thirdDom.size,
  genel: loose.length, cssSite: cssHost.size, genelCss: genMap.size, betikIslev: fns.length, betikSite: callHost.size,
  uzanti: psl.length, yedekDosya: war }, null, 1));
