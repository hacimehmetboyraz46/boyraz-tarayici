// Deneme sayfası sunucusu (videoda sarma için parça parça yanıt verir).
const http=require("http"),fs=require("fs"),path=require("path");
const isle=((q,r)=>{const f=path.join(__dirname,"sayfa",path.basename(q.url.split("?")[0])||"index.html");
 if(q.url=="/engel-1.bin"){if(!fs.existsSync("engel-1.bin")){r.writeHead(404);return r.end()}const b=fs.readFileSync("engel-1.bin");if(fs.existsSync("/tmp/bozuk"))b[b.length>>1]^=1;r.writeHead(200,{"content-length":b.length});return r.end(b)}
 if(!fs.existsSync(f)){r.writeHead(404);return r.end()}
 const n=fs.statSync(f).size,t=f.endsWith(".mp4")?"video/mp4":f.endsWith(".png")?"image/png":"text/html;charset=utf-8",m=/bytes=(\d+)-(\d*)/.exec(q.headers.range||"");
 if(m){const a=+m[1],b=m[2]?+m[2]:n-1;r.writeHead(206,{"content-type":t,"accept-ranges":"bytes","content-range":`bytes ${a}-${b}/${n}`,"content-length":b-a+1});fs.createReadStream(f,{start:a,end:b}).pipe(r)}
 else{r.writeHead(200,{"content-type":t,"accept-ranges":"bytes","content-length":n});fs.createReadStream(f).pipe(r)}});
for(const p of [8000,8001,8002])http.createServer(isle).listen(p);
