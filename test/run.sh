#!/bin/bash
which convert >/dev/null || sudo apt-get install -y -qq imagemagick >/dev/null 2>&1
# $1=senaryo (hiz|kumanda|youtube|telefon)  $2=apk  $3=işlemci kotası (yüzde, 0=sınırsız)
SEN=$1; APK=$2; CPU=$3; PKG=com.boyraz.tarayici; O=out; mkdir -p $O; TV=true; case $SEN in telefon|eski|yt|motorlar|yol|guncel|sure|care|ileri|muzik|ytm|yedek|acilis|reklam|mz|kendi|donma|telara) TV=false;; esac; EXT=${EXT:-all}
adb wait-for-device; adb shell cat /proc/meminfo | head -3
adb install -r -g "$APK" || exit 1
adb shell settings put secure immersive_mode_confirmations confirmed; adb logcat -G 16M; adb shell settings put global hide_error_dialogs 1; adb logcat -c
if [ "$CPU" != 0 ]; then
  P=$(pgrep -f qemu-system | head -1)
  sudo mkdir -p /sys/fs/cgroup/tv && echo "$((CPU*1000)) 100000" | sudo tee /sys/fs/cgroup/tv/cpu.max && echo $P | sudo tee /sys/fs/cgroup/tv/cgroup.procs
fi
shot(){ # görüntü günlüğe küçük resim olarak yazılır
  timeout 60 adb exec-out screencap -p > $O/$1.png; convert $O/$1.png -resize 800x -quality 50 $O/$1.jpg
  echo "##IMG $1"; base64 -w 4000 $O/$1.jpg | sed 's/^/##B /'; echo "##END"; }
logs(){ adb logcat -d -v time -s BOYRAZ:I chromium:E AndroidRuntime:E | tr -d '\r' | cut -c1-240 | grep -v 'favicon' | head -${1:-60}
  adb logcat -d -v time | grep -E 'am_kill|Killing .*boyraz|ANR in|Fatal signal' | cut -c1-200 | head -5; }
key(){ for k in "$@"; do adb shell input keyevent $k; sleep 0.7; done; }
go(){ adb logcat -c; adb shell am start -W -n $PKG/.MainActivity -a android.intent.action.VIEW -d "'$1'" --ez tv $TV --es ext $EXT | grep -E 'TotalTime|Error'; }
wait_page(){ for i in $(seq 1 $(( $1 * 2 ))); do sleep 0.5; adb logcat -d -s BOYRAZ:I | tr -d '\r' | sed -n '/\(basladi\|pageStart\) http/,$p' | grep -q 'pageStop ok=true' && break; done; }
visit(){ echo "=== $1 $2 cpu=$CPU"; T0=$(date +%s%N); go "$2"; wait_page $3; echo "süre: $(( ($(date +%s%N) - T0)/100000000 )) x0.1 sn"; sleep ${4:-4}; shot $1; logs ${5:-40}; adb shell cat /proc/meminfo | grep MemAvail; }
step(){ echo "=== $1"; sleep ${2:-3}; shot $1; logs ${3:-30}; adb logcat -c; }
node "$(dirname "$0")/sunucu.js" >/dev/null 2>&1 & SUN=$!; trap "kill $SUN 2>/dev/null; true" EXIT; SP=http://10.0.2.2:8000; for i in $(seq 1 50); do curl -s -o /dev/null $(echo $SP | sed s/10.0.2.2/localhost/)/index.html && break; sleep 0.2; done
case $SEN in
hiz)
  visit 1-ilk-google https://www.google.com 120
  visit 2-vikipedi https://tr.wikipedia.org/wiki/Elektrik 100
  adb shell am force-stop $PKG; sleep 3
  visit 3-yeniden-google https://www.google.com 120
  visit 4-youtube https://m.youtube.com 120 8
  visit 5-haber https://www.hurriyet.com.tr 120 8 90 ;;
kumanda)
  visit 1-reklam-testi https://adblock-tester.com 60 12 10
  key 93 93; step 2-reklam-testi-2 1 5; key 93 93; step 3-reklam-testi-3 1 5; key 93 93; step 4-reklam-testi-4 1 5
  visit 5-vikipedi https://tr.wikipedia.org/wiki/Elektrik 60 2 10
  key 20 20 20 22 23; step 6-tikla 5
  key 4; step 7-geri 3
  key 82; step 8-menu 2; key 4
  key 19 19 19 19 19 19; step 9-arac-cubugu 1
  key 3; sleep 2; adb shell am force-stop $PKG; sleep 2
  adb shell am start -W -n $PKG/.MainActivity --ez tv true | grep TotalTime; step 10-kaldigi-yer 8 ;;
video)
  visit 1-sayfa $SP/index.html 40 4
  key 20 20; step 2-secim 1; key 19 23; step 3-tam-ekran 5
  key 22 22; step 4-ileri 2
  key 4; step 5-tam-ekran-cikis 2
  key 3; step 6-ana-ekranda 8; adb shell dumpsys audio | grep -E 'state:(started|paused)' | tail -2
  adb shell am start -n $PKG/.MainActivity --ez tv true; step 7-donus 3
  key 3; sleep 2; adb shell am force-stop $PKG; sleep 2
  adb shell am start -n $PKG/.MainActivity --ez tv true; step 8-kapat-ac 7
  visit 9-yeniden $SP/index.html 40 3 5
  key 20 20 23; step 10-yeni-pencere 3
  key 4; sleep 2; key 20 20 20 23; step 11-reklam-penceresi 3
  key 20 23; sleep 2; shot 12a-klavye; adb shell input text merhaba; key 66; step 12-yazi 3
  adb shell input keyevent 3; sleep 1; adb shell am start -n $PKG/.MainActivity --ez tv true; key 4 4 4 4; step 13-ana-sayfa 2 ;;
tvara) # youtube.com/tv arama sekmeleri ve ekran kayması
  adb shell pm list features | grep -iE 'leanback$'
  visit 1-ac 'https://www.youtube.com/' 60 10 12
  timeout 1100 node --experimental-websocket "$(dirname "$0")/sekme.js" $ARG; logs 30 ;;
oynatici) # gömülü oynatıcının düğmeleri kumandayla
  olay(){ echo "=== $1"; sleep ${2:-2}; shot $1; adb logcat -d -v time -s chromium:I AndroidRuntime:E | tr -d '\r' | grep -oE 'OLAY [^"]*|FATAL.*' | tail -12; adb logcat -c; }
  adb logcat -c; adb shell am start -W -n $PKG/.MainActivity -a android.intent.action.VIEW -d "'$SP/dizi.html?$ARG'" --ez tv true | grep TotalTime; sleep 14; olay 1-sayfa 1
  key 20 23; olay 2-girdi 1
  key 20 22; olay 3-ileri-secili 1; key 23; olay 4-ileri-basildi 2
  key 22 23; olay 5-ayar-acildi 1; key 23 22; olay 6-tamekran-secili 1
  key 23; olay 7-TAM-EKRAN 4; key 23; olay 8-durdu 2; key 23 22; olay 9-ileri-sardi 2
  key 4; olay 10-geri-kucuk 3; sleep 4; key 23; olay 11-gizliyken-tam 4; key 4; olay 12-geri 2
  key 21; olay 13-sol 1; key 19; olay 14-disari 1; key 20 23; olay 15-yeniden 1 ;;
imlec) # fare imleci kumandayla
  olay(){ echo "=== $1"; sleep ${2:-1}; shot $1; adb logcat -d -v time -s chromium:I AndroidRuntime:E | tr -d '\r' | grep -oE 'OLAY [^"]*|FATAL.*' | tail -8; adb logcat -c; }
  tut(){ case $1 in KEY_RIGHT) K=22;; KEY_DOWN) K=20;; KEY_UP) K=19;; KEY_F1) K=131;; esac; MS=$(echo "$2*1000/1" | bc); adb shell am start -n $PKG/.MainActivity --ei tut $K --el sure $MS >/dev/null; sleep $2; sleep 2.2; echo "BASILI $1 $2"; adb logcat -d -s BOYRAZ:I | grep TUT | tail -3; }
  ac(){ adb logcat -c; adb shell am start -W -n $PKG/.MainActivity -a android.intent.action.VIEW -d "'$1'" --ez tv true | grep TotalTime; sleep ${2:-9}; }
  if [ "$ARG" = site ]; then
    ac https://www.hurriyet.com.tr 16; olay 1-haber; key 20 20; olay 2-iki-asagi; key 22 22; olay 3-iki-sag; tut KEY_DOWN 2.5; olay 4-kaydi; key 20; olay 5-asagi; key 23; olay 6-tik 8; key 4; olay 7-geri 5
    ac https://tr.wikipedia.org/wiki/Elektrik 10; key 20 20 20; olay 8-viki; key 23; olay 9-viki-tik 6
    ac https://www.google.com 8; key 20; olay 10-google; adb shell input keyevent 3; sleep 2; adb shell am start -n $PKG/.MainActivity --ez tv true; olay 11-donus 3
  else
    tekrar(){ for q in $(seq 1 $2); do printf "$1 "; done; }; N=$ARG
    ac "$SP/izgara.html" 12; olay 1-acildi; key 20; olay 2-asagi; key 22; olay 3-sag; adb shell input keyevent 21 21 21; olay 4-hizli-uc-sol
    tut KEY_RIGHT 0.6; olay 5-basili-sag; tut KEY_DOWN 2; olay 6-basili-asagi; tut KEY_UP 3; olay 7-basili-yukari; key 19; olay 8-cubuk; key 20; olay 9-sayfa; key 20 20; key 23; olay 10-tik
    adb shell am force-stop $PKG; sleep 2; ac "$SP/dizi.html?$ARG" 14; adb shell input keyevent $(tekrar 20 10); sleep 1; adb shell input keyevent $(tekrar 22 12); sleep 1; adb logcat -c; tut KEY_F1 0.1; Y=$(adb logcat -d -s BOYRAZ:I | tr -d '\r' | grep 'TUT son' | tail -1 | sed 's/.*sayfa=//'); N=$(( (514 - (554 - Y / 2) + 13) / 26 )); echo "SAYFA $Y YUKARI $N"; adb shell input keyevent $(tekrar 19 $N); olay 11-ileri; key 23; olay 12-ileri-basildi; key 22 22 22 22; olay 13-tam-ustunde; key 23; olay 14-TAM 3
    key 22; olay 15-sardi; key 23; olay 16-durdu; key 20; olay 17-imlec-geri; key 4; olay 18-kucuk; tut KEY_UP 2; key 19; olay 19-cubuk
  fi ;;
telara) # telefonda arama sekmeleri
  adb shell wm size 720x1600; adb shell wm density 320; sleep 3
  U='https://m.youtube.com/results?search_query=%C3%A7ift%C3%A7ilik%20%C3%BCz%C3%BCm'; con(){ adb logcat -d -v time | tr -d '\r' | grep -oE 'BYZ (veri|agac|ozet|popstate) .*' | cut -c1-1000 | head -${1:-12}; }
  visit 1-tumu "$U" 60 10 5; con
  # sekmelere dokun: kaç saniyede açılıyor, doğru sekme seçili mi, sonuç var mı (şerit y=200)
  dokun(){ adb logcat -c; adb shell input tap $2 200; for i in 1 2 3 4; do sleep 1; shot $1-$i; done; sleep 6; shot $1; echo "DOKUN $1"; con 40 | grep ozet | tail -1; }
  dokun 2-shorts 230; dokun 3-videolar 390; dokun 3b-son 620; dokun 3d-canli 564; dokun 3e-kanal 533; dokun 3f-liste 600
  adb shell input keyevent 4; sleep 6; shot 3c-geri
  adb shell cmd uimode night yes; sleep 2; visit 4-koyu "$U&sp=EgIQAQ%253D%253D" 60 10 5; con 40 | grep ozet
  adb shell input swipe 600 200 100 200 300; sleep 1; shot 5-yana
  visit 6-dene "$U&dene=1" 60 14 5; con 40 | grep -E 'ozet|popstate'; shot 7-popstate
  adb shell input keyevent 4; sleep 5; shot 8-geri ;;
youtube)
  # Hesap seçme ekranının düzeni değişken: aşağı + 3 sağ her düzende "misafir"e gider.
  visit 1-dogrudan 'https://www.youtube.com/watch?v=aqz-KE-bpKQ' 60 12 40
  key 20 20 20 22 22 22; step 2-secim 1; key 23; step 3-sonra 14 60
  visit 4-tekrar 'https://www.youtube.com/watch?v=aqz-KE-bpKQ' 3 12 40
  key 20 22 22 22; step 5-secim2 1; key 23; step 6-video 16 60
  key 22 22; step 7-ileri 1; key 23; step 7b-tamam 6 60
  key 3; step 8-cikis 5; adb logcat -c; adb shell am start -n $PKG/.MainActivity --ez tv true; step 9-donus 6 60
  key 3; sleep 2; adb shell am force-stop $PKG; sleep 2
  adb shell am start -n $PKG/.MainActivity --ez tv true; step 10-kapat-ac 16 60
  key 20 22 22 22 23; step 11-kapat-ac-misafir 16 60 ;;
kiyas)
  # Aynı video başka tarayıcılarda: düz Chrome ve uygulamanın eski sürümü (v46).
  echo "chrome --disable-fre --no-default-browser-check --no-first-run" > /tmp/cc; adb push /tmp/cc /data/local/tmp/chrome-command-line; adb shell am set-debug-app --persistent com.android.chrome
  adb shell am start -W -p com.android.chrome -a android.intent.action.VIEW -d 'https://www.youtube.com/watch?v=aqz-KE-bpKQ'; step 1-chrome 20 5; step 2-chrome 12 5
  adb shell am force-stop com.android.chrome
  go 'https://www.youtube.com/watch?v=aqz-KE-bpKQ'; step 3-v46 30 20
  key 20 20 20 22 22 22; step 4-v46-secim 1 5; key 23; step 5-v46-misafir 20 20 ;;
motorsuz)
  for p in com.google.android.webview com.android.webview com.android.chrome; do adb shell pm disable-user --user 0 $p; done; adb shell dumpsys webviewupdate | head -4
  visit 1-google https://www.google.com 60 8
  key 3; sleep 2; adb shell am force-stop $PKG; sleep 2
  adb shell am start -W -n $PKG/.MainActivity --ez tv true | grep TotalTime; step 2-yeniden 10 40 ;;
liste)
  KOTU=0
  dur(){ adb shell am force-stop $PKG; sleep 2; }
  oldur(){ sleep 4; adb shell am kill $PKG; sleep 2; [ -n "$(adb shell pidof $PKG)" ] && adb shell "run-as $PKG kill -9 \$(pidof $PKG)"; sleep 1; echo "kapatma sonrası pid: [$(adb shell pidof $PKG)]"; }
  sifirla(){ adb shell "run-as $PKG sed -i -e /son/d -e /deneme/d shared_prefs/liste.xml"; }
  kayit(){ K=$(adb logcat -d -s BOYRAZ:I | tr -d '\r' | grep LISTE | cut -c1-220); echo "$K"; adb shell run-as $PKG ls -l files/ | grep engel; adb shell run-as $PKG cat shared_prefs/liste.xml | grep long; adb logcat -d | grep -E "fdsan|FATAL EXC|$PKG.*A resource failed" | head -5; }
  bekle(){ for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -qE "LISTE ($1)" && break; done; sleep 1; }
  ac(){ adb logcat -c; adb shell am start -W -n $PKG/.MainActivity --ez tv true | grep TotalTime; }
  olmali(){ if echo "$K" | grep -qE "$2"; then echo "DOGRU: $1"; else echo "YANLIS: $1"; KOTU=1; fi; }
  olmasin(){ if echo "$K" | grep -qE "$2"; then echo "YANLIS: $1"; KOTU=1; else echo "DOGRU: $1"; fi; }
  echo "=== A ilk açılış"; ac; bekle 'tamam|REDD'; kayit; olmali "eski listeyle başladı" 'ac ic=29000000 inen=false'; olmali "yenisi indi" 'tamam'; olmali "hemen kullanıldı" 'inen kullaniliyor'
  visit 1-reklam-testi https://adblock-tester.com 60 12 10
  echo "=== B yeniden açılış"; dur; ac; sleep 14; kayit; olmali "inen liste kullanıldı" 'inen kullaniliyor'; olmasin "haftası dolmadan inmedi" 'indiriliyor'
  visit 2-haber https://www.hurriyet.com.tr 60 6 10
  echo "=== B2 iki dakika açık kalma"; P1=$(adb shell pidof $PKG); for u in https://tr.wikipedia.org/wiki/Elektrik https://www.google.com https://www.hurriyet.com.tr https://adblock-tester.com; do go $u; sleep 25; echo "pid $(adb shell pidof $PKG) (ilk $P1)"; adb logcat -b all -d | grep -E 'Killing|am_kill|am_proc_died|Fatal signal|force.?stop' | grep -i boyraz | cut -c1-240 | head -5; done
  echo "=== C kurcalanmış liste"; touch /tmp/bozuk; dur; sifirla; ac; bekle 'tamam|REDD'; kayit; olmali "reddetti" 'REDDEDILDI.*imza'; olmali "eldeki yeni liste sürdü" 'inen kullaniliyor'; rm -f /tmp/bozuk
  echo "=== D diskte yarım dosya"; dur; adb shell "run-as $PKG truncate -s 100000 files/engel.bin"; ac; sleep 5; kayit; olmasin "yarım dosyayı kullanmadı" 'inen kullaniliyor'
  visit 3-yarimdan-sonra https://www.hurriyet.com.tr 60 6 10
  echo "=== E uygulama kapalıyken arka plan işi"; key 3; sleep 2; oldur; sifirla; adb logcat -c; adb shell cmd jobscheduler run -f $PKG 21; bekle 'tamam|REDD'; kayit; olmali "arka planda indi" 'tamam'
  echo "=== F sunucuya ulaşılamıyor"; dur; sifirla; kill $SUN; sleep 1; ac; bekle 'tamam|REDD'; kayit; olmali "sessizce vazgeçti" 'REDDEDILDI.*(Connect|connect)'; olmali "eldeki liste sürdü" 'inen kullaniliyor'
  visit 4-sunucusuz https://adblock-tester.com 60 12 10
  echo "=== NEDEN KAPANDI"; adb shell dumpsys activity exit-info $PKG | tr -d '\r' | grep -E 'timestamp|reason|description|process=' | cut -c1-260 | head -80
  adb logcat -b crash -d | cut -c1-220 | head -40; adb shell ls -la /data/tombstones 2>&1 | head -5
  exit $KOTU ;;
eskitv)
  adb shell dumpsys package com.google.android.webview | grep -m2 version; adb shell dumpsys package com.android.webview | grep -m1 versionName
  tum(){ adb logcat -d -v time | grep -E 'chromium|cr_|BOYRAZ|GLES|OpenGL|libEGL' | grep -v ENGEL | cut -c1-240 | tail -${1:-25}; }
  for u in https://www.hurriyet.com.tr https://adblock-tester.com https://www.sabah.com.tr; do n=$(echo $u | sed 's/https*:..//' | tr -cd 'a-z' | cut -c1-14)
    go $u; sleep 20; echo "=== biz-$n"; shot biz-$n; tum
    adb logcat -c; adb shell am start -n org.chromium.webview_shell/.WebViewBrowserActivity -a android.intent.action.VIEW -d $u | tail -1; sleep 20; echo "=== duz-$n"; shot duz-$n; tum 8
  done ;;
donma) # çaları küçült / aç döngüsü; ekran çizici takılırsa kimin nerede beklediğini yazar
  adb root >/dev/null; sleep 4; adb wait-for-device
  adb shell wm size 720x1600; adb shell wm density 320; sleep 3
  adb shell am start -W -n $PKG/.MainActivity --ez tv false --es ext all | grep TotalTime; for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 15
  P1=$(adb shell pidof system_server | tr -d '\r'); SF=$(adb shell pidof surfaceflinger | tr -d '\r'); echo "system_server $P1 surfaceflinger $SF"; adb shell getprop ro.hardware.egl; adb logcat -d | grep -m3 -iE 'GL_RENDERER|OpenGL ES|GLES:' | cut -c1-200
  EXT2=$EXT; EXT=all; go "https://music.youtube.com/watch?v=dQw4w9WgXcQ"; sleep 22; adb logcat -c
  for i in $(seq 1 20); do
    if [ $EXT2 = geri ]; then timeout 20 adb shell input keyevent 4; else timeout 20 adb shell input tap 88 114; fi; sleep 3.5
    timeout 20 adb shell input tap 304 1272; sleep 3.5
    N=$(timeout 10 adb shell dumpsys SurfaceFlinger --list 2>/dev/null | wc -l); B=$(timeout 10 adb shell pidof $PKG | tr -d '\r'); echo "=== $i $(date +%T) katman=$N boyraz=$B"
    [ "$N" -gt 0 ] || { echo "!!! EKRAN TAKILDI"; timeout 40 adb shell debuggerd -b $SF > out/sf.txt 2>&1; grep -cE '^"' out/sf.txt; grep -A14 -E '^"(surfaceflinger|RenderEngine|binder:|HwcAsync|app|TransactionTh)' out/sf.txt | cut -c1-170 | head -110
      echo "--- uygulama"; timeout 40 adb shell debuggerd -b $B > out/app.txt 2>&1; grep -B2 -A12 -iE 'eglSwap|gralloc|fence|gfxstream|qemu_pipe|goldfish|dequeueBuffer' out/app.txt | cut -c1-170 | head -80
      echo "--- kayit"; timeout 30 adb logcat -b all -d -v time | tr -d '\r' | grep -iE 'surfaceflinger|hwcomposer|gfxstream|goldfish|RanchuHwc|gralloc|fence' | cut -c1-200 | tail -25
      echo "--- ana makine"; ps -eo pid,stat,pcpu,wchan:20,comm --sort=-pcpu | head -6; break; }
  done; [ "$N" -gt 0 ] && echo "TAKILMADI"; shot son; adb logcat -d -s BOYRAZ:I | tr -d '\r' | grep -oE '"y":"https[^"]*"|sayfa https[^ ]*' | tail -1 ;;
kendi)
  bas(){ for n in 1 2 3; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb shell cat /sdcard/u.xml 2>/dev/null | tr '>' '\n' | grep -m1 -E "(text|content-desc|resource-id)=\"[^\"]*$1" | grep -oE 'bounds="[^"]*"' | tr -c '0-9' ' '); [ -n "$XY" ] && break; sleep 1; done
    read a b c e <<< "$XY"; [ -z "$e" ] && { echo "   bulunamadi: $1"; return 1; }; adb shell input tap $((a+(c-a)*${2:-50}/100)) $(((b+e)/2)); echo "   basildi: $1 ($a $b $c $e)"; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H surum=$EXT"
  UIDN=$(adb shell dumpsys package $PKG | grep -m1 -oE '(userId|appId|uid)=[0-9]+' | cut -d= -f2); echo "uid $UIDN"
  ses(){ adb shell dumpsys audio | tr -d '\r' | grep 'AudioPlaybackConfiguration' | grep 'state:started' | grep -c "u/pid:$UIDN/"; }
  izle(){ # $1 ad, $2 saniye: arkada her 2 sn'de bir çalan ses var mı
    L=""; for i in $(seq 1 $(($2/2))); do L="$L$(ses)"; sleep 1.6; done; echo "=== $1 ses: $L"
    adb logcat -d -v time -s BOYRAZ:I | tr -d '\r' | grep -E '"t":"(play|pause)"|ODAK|SUSTUR|"o":"(playing|pause)"' | sed 's/^[0-9-]* //; s/I.BOYRAZ *([ 0-9]*)//' | cut -c1-150 | tail -${3:-14}; }
  arama(){ adb emu gsm call 5551234 >/dev/null; sleep 6; adb emu gsm cancel 5551234 >/dev/null; sleep 1; }
  ac(){ adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 3; }
  caldir(){ go "https://music.youtube.com/watch?v=dQw4w9WgXcQ&n=$1" >/dev/null; for i in $(seq 1 30); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q '"t":"play"' && break; done; sleep 4; echo "   caliyor mu: $(ses) (bekleme $i sn)"; }
  adb shell am start -W -n $PKG/.MainActivity --ez tv false --es ext $EXT | grep TotalTime; for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 18
  for g in 1 2 3 4 5; do go "https://music.youtube.com/watch?v=dQw4w9WgXcQ&k=$g" >/dev/null; sleep $g; key 3; izle "yuklenirken cikis $g sn" 36; ac; sleep 2; done
  caldir 11; key 3; izle "calarken cikis (surmeli)" 16
  adb logcat -c; adb shell cmd media_session dispatch pause; sleep 3; echo "   duraklatildi: $(ses)"; arama; izle "duraklatilmisken arama (susmali)" 16
  adb logcat -c; adb shell cmd media_session dispatch play; sleep 3; echo "   yeniden oynat: $(ses)"; adb logcat -c; arama; izle "calarken arama (surmeli)" 14; shot 1-arama
  ac; caldir 12; key 3; sleep 2; adb logcat -c; adb shell cmd media_session dispatch stop; sleep 2; echo "   kapatildi: $(ses)"; arama; izle "Kapat sonrasi arama (susmali)" 24
  ac; caldir 13; adb shell cmd media_session dispatch pause; sleep 2; key 3; sleep 2; adb logcat -c; adb shell cmd media_session dispatch play; izle "durmusken cikis, kulakliktan oynat (calmali)" 10
  ac; caldir 14; adb logcat -c; ID=$(adb shell am stack list 2>/dev/null | tr -d '\r' | grep -oE 'taskId=[0-9]+: com.boyraz[^ ]*' | grep -oE '[0-9]+' | head -1); echo "   gorev $ID"; adb shell am stack remove $ID; izle "calarken son uygulamalardan silme (susmali)" 36
  for v in "4 susmali" "6 susmali" "8 susmali" "25 surmeli"; do read SN BK <<< "$v"; adb logcat -c; adb shell am start -W -n $PKG/.MainActivity --es ext $EXT | grep TotalTime
    if [ $BK = susmali ]; then for q in $(seq 1 40); do adb logcat -d -s BOYRAZ:I | grep -q '"t":"play"' && break; sleep 0.5; done; sleep $((SN/4-1)); else sleep $SN; fi
    echo "   cikis $(adb shell date +%T | tr -d '\r')"; key 3; izle "yeni acilis, cikis $SN ($BK)" 30
    ID=$(adb shell am stack list 2>/dev/null | tr -d '\r' | grep -oE 'taskId=[0-9]+: com.boyraz[^ ]*' | grep -oE '[0-9]+' | head -1); adb shell am stack remove $ID; sleep 4; done
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
mz|mztv)
  [ $SEN = mz ] && { adb shell wm size 720x1600; adb shell wm density 320; sleep 3; }
  bas(){ for n in 1 2 3; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb shell cat /sdcard/u.xml 2>/dev/null | tr '>' '\n' | grep -m1 -E "(text|content-desc|resource-id)=\"[^\"]*$1" | grep -oE 'bounds="[^"]*"' | tr -c '0-9' ' '); [ -n "$XY" ] && break; sleep 1; done
    read a b c e <<< "$XY"; [ -z "$e" ] && { echo "   bulunamadi: $1"; return 1; }; adb shell input tap $((a+(c-a)*${2:-50}/100)) $(((b+e)/2)); echo "   basildi: $1 ($a $b $c $e)"; }
  s(){ adb logcat -c; adb shell am start -n $PKG/.MainActivity --es sonda "$(printf %s "$1" | base64 -w0)" >/dev/null 2>&1; sleep ${2:-3}; adb logcat -d -s BOYRAZ:I | tr -d '\r' | grep '"sonda"\|EKRAN' | sed 's/^.*mesaj //; s/^.*EKRAN/EKRAN/' | cut -c1-1900; }
  kisa(){ s "dok|$1|kisa" 2 | sed 's/\\\//\//g' | grep -oE 'EKRAN .*|https://music[^ ]*|v=(true|false)/[0-9.]*|player-ui-state=[A-Z_]*' | sort -u | tr '\n' ' '; echo; }
  dokun(){ XY=$(s "yer|$1|$2" 2 | grep -o '"s":"[0-9]* [0-9]* [^"]*' | cut -c6-); echo "   dokun $1 -> $XY"; read x y z <<< "$XY"; [ -n "$y" ] && adb shell input tap $x $((y+UST)); sleep ${3:-4}; }
  geri(){ adb logcat -c; adb shell input keyevent 4; sleep 2.5; shot "$1"; echo "=== GERI $1 (beklenen: $2)"; kisa $1; }
  bak(){ shot "$1"; echo "=== $1"; kisa $1; }
  UST=48; [ $SEN = mztv ] && UST=88; SEKME='ytmusic-player-page tp-yt-paper-tab, ytmusic-player-page [role=tab]'; KUTU='ytmusic-two-row-item-renderer a.image-wrapper, ytmusic-two-row-item-renderer a'; CUBUK='ytmusic-player-bar .middle-controls'
  adb shell am start -W -n $PKG/.MainActivity --ez tv $TV --es ext $EXT | grep TotalTime; [ $SEN = mz ] && for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 15
  go "https://music.youtube.com/watch?v=dQw4w9WgXcQ"; sleep 24; bak 01-sarki
  dokun "$SEKME" 0; bak 02-liste
  if [ "$EXT" = dene ]; then
    for d in 'ytmusic-player-page #top-player-bar .middle-controls' 'ytmusic-player-page #top-player-bar' 'ytmusic-player-page #top-player-bar .mweb-thumbnail-image-wrapper' 'ytmusic-player-page tp-yt-paper-tab.iron-selected' 'ytmusic-player-page #collapse-button button' 'ytmusic-player-page #collapse-button'; do
      echo "--- tikla: $d"; s "tikla|$d|0" 2 | grep tikla; kisa x; dokun "$SEKME" 0; kisa x; done
    echo "--- gercek dokunma"; dokun "$CUBUK" 0; kisa x; dokun "$SEKME" 0; echo "--- kaydirma"; adb shell input swipe 200 90 200 900 250; sleep 2; kisa x; shot 03-kaydirma
  fi
  geri 03-geri "sarki ekrani"; geri 04-geri "kucuk calar + /"; dokun "$KUTU" 0 7; bak 05-liste; geri 06-geri "/"
  dokun "$KUTU" 1 7; bak 07-liste; dokun "$CUBUK" 0; bak 08-calar; geri 09-geri "liste + kucuk calar"; s gecmis; geri 10-geri "/"; s gecmis
  dokun 'ytmusic-two-row-item-renderer ytmusic-menu-renderer button, ytmusic-responsive-list-item-renderer ytmusic-menu-renderer button' 0 3; bak 11-menu; geri 12-geri "menu kapali, /"; geri 13-geri "BOYRAZ-ANA"
  adb shell input keyevent 4; sleep 3; bak 14-donus; dokun "$KUTU" 0 7; dokun "$CUBUK" 0; bak 15-calar
  bas btnHome; sleep 4; bak 16-ev; bas btnHome; sleep 3; bak 17-ev2
  adb shell input keyevent 4; sleep 3; dokun "$CUBUK" 0; dokun "$SEKME" 0; bak 18-liste; adb shell input keyevent 4; sleep 1; geri 19-hizli "iki basis arka arkaya: /"; geri 20-geri "BOYRAZ-ANA"
  adb logcat -b events -d | grep -E 'am_(kill|proc_died|crash|anr)' | grep boyraz | cut -c1-200
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
muzik|ytm|tvm|yedek|acilis|reklam)
  ms(){ adb shell dumpsys media_session | tr -d '\r' | grep -A24 'boyraz.tarayici/Boyraz' | grep -E 'active=|state=P|metadata:' | sed 's/^ *//' | cut -c1-260 | sed 's/^/   ms /'; }
  bas(){ for n in 1 2 3; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb shell cat /sdcard/u.xml 2>/dev/null | tr '>' '\n' | grep -m1 -E "(text|content-desc|resource-id)=\"[^\"]*$1" | grep -oE 'bounds="[^"]*"' | tr -c '0-9' ' '); [ -n "$XY" ] && break; sleep 1; done
    read a b c e <<< "$XY"; [ -z "$e" ] && { echo "   bulunamadi: $1"; return 1; }; adb shell input tap $((a+(c-a)*${2:-50}/100)) $(((b+e)/2)); echo "   basildi: $1 ($a $b $c $e)"; }
  tus(){ adb shell cmd media_session dispatch $1; sleep ${2:-3}; echo "=== tus $1"; ms; }
  byz(){ adb logcat -d -v time | tr -d '\r' | grep -E 'BYZ |"olay"' | sed 's/^[0-9-]* //; s/^\([0-9:.]*\) [A-Z]\/[A-Za-z ]* *([ 0-9]*)/\1/' | cut -c1-260 | head -${1:-14}; }
  hazir(){ for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; }
  adb shell am start -W -n $PKG/.MainActivity --ez tv $TV --es ext $EXT | grep TotalTime; sleep 7; shot 0-ana
  gms(){ adb logcat -d -v time -s BOYRAZ:I | tr -d '\r' | grep -E 'GMS |"t":"(play|pause)"' | sed 's/^[0-9-]* //' | cut -c1-140 | tail -${1:-12}; }
  if [ $SEN = yedek ]; then
    hazir; sleep 4; adb shell am force-stop $PKG; sleep 1; adb shell am start -W -n $PKG/.MainActivity --ez tv false --es ext $EXT --ez medyasiz true | grep TotalTime; sleep 8
    go $SP/muzik.html; sleep 12; echo "=== 1 caliyor"; ms; gms; key 3; sleep 2; adb shell cmd statusbar expand-notifications; sleep 3; shot 1-bildirim; adb shell cmd statusbar collapse
    tus pause 4; gms 3; tus play 4; gms 3; adb shell input keyevent 79; sleep 4; echo "=== kulaklik durdur"; ms; gms 2; adb shell input keyevent 79; sleep 4; echo "=== kulaklik oynat"; ms; gms 2
    adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4; adb shell input tap 277 614; sleep 3; bas "Uyku zaman" || adb shell input tap 146 499; sleep 3; shot 2-secenek; bas "30 dakika" || adb shell input tap 160 308; sleep 2; key 3; echo "=== zamanlayici kuruldu"; ms; sleep 34; echo "=== sure doldu"; ms; gms 3; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4; shot 3-doldu
  elif [ $SEN = reklam ]; then
    V=dQw4w9WgXcQ
    for i in $(seq 1 17); do U="https://music.youtube.com/watch?v=$V&n=$i"; [ $((i%3)) = 0 ] && U="https://m.youtube.com/watch?v=$V&n=$i"
      adb shell pm clear $PKG >/dev/null; adb logcat -c; adb shell am start -W -n $PKG/.MainActivity --ez tv false --es ext all >/dev/null; hazir; sleep 4; adb shell am force-stop $PKG; sleep 1; go "$U" >/dev/null; sleep 24
      L=$(adb logcat -d -v time -s BOYRAZ:I | tr -d '\r'); K=$(echo "$L" | grep -c '"t":"kanca"')
      echo "=== SONUC $i $(echo $U | cut -c9-13) kanca=$K tuzak=$(echo "$L" | grep '"tuzak"' | grep -oE '"(ms|var|tur|bekle)":[^,}]*' | sed 's/"[a-z]*"://; s/"//g' | paste -sd' ') | calan=$(echo "$L" | grep '"o":"playing"' | grep -oE '"rek":[a-z]*' | sed 's/.*://' | paste -sd' ') bot=$(echo "$L" | grep -cE 'Bot olmad|google.com.{1,3}sorry') yenile=$(echo "$L" | grep -c YENILE) suzuyor=$(echo "$L" | grep SUZUYOR | cut -c7-18) acilis=$(echo "$L" | grep -m1 "runtime create" | cut -c7-18)"
      [ $K != 0 ] && { shot k-$i; echo "$L" | grep -E '"kanca"|"tuzak"|"playing"|GMS acildi|SUZUYOR|YENILE|runtime create' | cut -c7-200; }; done
  elif [ $SEN = acilis ]; then
    hazir; sleep 4
    for i in 1 2 3 4; do U="https://music.youtube.com/watch?v=dQw4w9WgXcQ&n=$i"; [ $i = 3 ] && U="https://music.youtube.com/watch?v=lYBUbBu4W08"; [ $i = 4 ] && U="https://music.youtube.com/watch?v=dQw4w9WgXcQ&n=4"
      adb shell am force-stop $PKG; sleep 2; echo "=== $i $U"; go "$U"; sleep 22; shot $i-a; gms 6; byz 24; adb logcat -d -s BOYRAZ:I | grep olcum | tail -1 | cut -c1-330
      adb logcat -d -s BOYRAZ:I | grep -q '"playing"' || { echo "   calmadi, dokunuluyor"; adb logcat -c; adb shell input tap 160 392; sleep 15; shot $i-b; byz 24; adb logcat -d -s BOYRAZ:I | grep olcum | tail -1 | cut -c1-330; }; done
  elif [ $SEN = muzik ]; then
    hazir; sleep 5; go $SP/muzik.html; sleep 12; echo "=== 1"; ms; shot 1-sayfa
    key 3; sleep 2; adb shell cmd statusbar expand-notifications; sleep 3; shot 2-bildirim; echo "=== 2 sarma"; bas media_progress_bar 70 || bas progress 70; sleep 3; ms; adb shell cmd statusbar collapse; sleep 1
    tus next 5; tus next 5; tus previous 5; tus pause; tus play
    adb shell input keyevent 79; sleep 3; echo "=== kulaklik tek basis"; ms; adb shell input keyevent 79; sleep 0.2; adb shell input keyevent 79; sleep 4; echo "=== kulaklik cift basis"; ms
    adb shell cmd media_session dispatch play; sleep 2; adb shell cmd statusbar expand-notifications; sleep 3; shot 3-bildirim-2; adb shell cmd statusbar collapse
    key 26; sleep 3; key 224; sleep 4; shot 4-kilit; adb shell wm dismiss-keyguard; sleep 1
    adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4; echo "=== 5 zamanlayici"; bas Menü; sleep 2; shot 5-menu; bas "Uyku zaman"; sleep 2; shot 6-secenekler; bas "30 dakika"; sleep 2; bas Menü; sleep 2; shot 7-kurulu; key 4; key 3; ms; sleep 27; echo "=== 6 sure doldu"; ms; adb shell dumpsys notification --noredact | grep -c 'pkg=com.boyraz' ; shot 8-doldu
    adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4; shot 9-geri; logs 60 | grep -vE 'olcum' | tail -30
  elif [ $SEN = ytm ]; then
    read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"; hazir; sleep 18
    bas Müzik; sleep 4; shot 1-soru; bas "HAYIR" || bas "Hayır"; sleep 12; shot 2-muzik-ana
    for k in 1 2; do
      go "https://music.youtube.com/watch?v=dQw4w9WgXcQ&n=$k"; sleep 12; adb logcat -d -s BOYRAZ:I | grep -q '"playing"' || adb shell input tap $((W/2)) $((H*400/1000)); sleep 14; echo "=== music $k"; ms; adb logcat -d -s BOYRAZ:I | grep olcum | tail -1 | cut -c1-240; byz; shot $((k+2))-sarki
    done
    key 3; sleep 2; adb shell cmd statusbar expand-notifications; sleep 3; shot 5-bildirim; adb shell cmd statusbar collapse; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 3
    bas Menü; sleep 2; shot 6-menu; bas "Uyku zaman"; sleep 2; bas "30 dakika"; sleep 2; key 3; echo "=== kuruldu"; ms; sleep 34; echo "=== sure doldu"; ms; adb logcat -d -s BOYRAZ:I | grep olcum | tail -2 | cut -c1-240; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4; shot 7-doldu
  else
    key 20; sleep 1; key 20; sleep 1; key 22; sleep 1; shot 1-odak; key 23; sleep 25; shot 2-muzik; logs 20
    for k in 1 2 3 4 5 6; do key 20; done; sleep 1; shot 3-asagi; key 22 22; sleep 1; shot 4-sag; key 23; sleep 12; shot 5-sec; logs 12
    go "https://music.youtube.com/watch?v=dQw4w9WgXcQ"; sleep 25; shot 6-sarki; logs 12
    ses(){ adb shell dumpsys audio | tr -d '\r' | grep -E 'AudioPlaybackConfiguration.*state:started' | grep -c "u/pid:$(adb shell dumpsys package $PKG | grep -m1 -oE 'userId=[0-9]+' | cut -d= -f2)/"; }
    echo "=== calan ses: $(ses)"; bas "Menü"; sleep 2; shot 7-menu; bas "Uyku zaman"; sleep 2; shot 8-secenek; bas "30 dakika"; sleep 2; echo "=== kuruldu, calan ses: $(ses)"; sleep 33; echo "=== sure doldu, calan ses: $(ses)"; shot 9-doldu
  fi
  adb logcat -b crash -d | cut -c1-200 | head -30 ;;
ileri)
  olc(){ adb logcat -d -v time | tr -d '\r' | grep -E 'BYZ |"olay"' | sed 's/^[0-9-]* //; s/^\([0-9:.]*\) [A-Z]\/[A-Za-z ]* *([ 0-9]*)/\1/' | cut -c1-330 | head -${1:-40}; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"
  dok(){ adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
  adb shell am start -W -n $PKG/.MainActivity --es ext $EXT | grep TotalTime; for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 18
  for k in 1 2 3 4; do
    go "https://m.youtube.com/watch?v=yPYZpwSpKmA&list=RDdQw4w9WgXcQ&ileri=20&n=$k"; sleep 9; adb logcat -d -s BOYRAZ:I | grep olcum | tail -1 | grep -q '"p":false' || dok 500 252
    sleep 8; shot $k-ilk; sleep 28; shot $k-siradaki; echo "=== $k"; olc 46
  done
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
care)
  olc(){ adb logcat -d -v time | tr -d '\r' | grep -E 'BYZ |olay.*(playing|error)' | sed 's/^[0-9-]* //; s/^\([0-9:.]*\) [A-Z]\/[A-Za-z]* *([ 0-9]*)/\1/' | cut -c1-560 | head -${1:-26}; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"
  dok(){ adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
  adb shell am start -W -n $PKG/.MainActivity --es ext $EXT | grep TotalTime
  if [ $EXT = bg ]; then sleep 8; else for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 20; fi
  k=0; for v in $SIRA; do k=$((k+1))
    go "https://m.youtube.com/watch?v=dQw4w9WgXcQ&bv=$v&n=$k"; sleep 8; adb logcat -d -s BOYRAZ:I | grep olcum | tail -1 | grep -q '"p":false' || dok 500 252
    T0=$(date +%s%N); for i in $(seq 1 40); do sleep 0.7; adb logcat -d -s BOYRAZ:I | grep -q '"playing"' && break; done; echo "=== $k $v $EXT bekleme=$(( ($(date +%s%N)-T0)/100000000 ))"; [ $k = 2 ] && shot $k-$v; sleep 1; olc 26
  done
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
sure)
  olc(){ adb logcat -d -v time -s BOYRAZ:I | tr -d '\r' | grep -E 'olay|ublock' | sed 's/^[0-9-]* //; s/\.[0-9]* I.BOYRAZ *([ 0-9]*)//' | cut -c1-520 | head -${1:-12}; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"
  dok(){ adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
  U="https://m.youtube.com/watch?v=dQw4w9WgXcQ"
  adb shell am start -W -n $PKG/.MainActivity --es ext $EXT | grep TotalTime
  if [ $EXT = bg ]; then sleep 8; else for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 20; fi
  for k in 1 2 3 4 5 6; do
    [ $k = 4 ] && { adb shell am force-stop $PKG; sleep 2; }
    go "$U"; sleep 9; adb logcat -d -s BOYRAZ:I | grep olcum | tail -1 | grep -q '"p":false' || dok 500 252
    for i in $(seq 1 45); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q '"playing"' && break; done; echo "=== $k $EXT bekleme~$i"; [ $k = 1 -o $k = 3 -o $k = 6 -o $i -gt 8 ] && shot $k-$EXT; sleep 3; olc 14; adb logcat -d -v time | grep 'BYZ ' | cut -c7-200
  done
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
guncel)
  olc(){ adb logcat -d -v time -s BOYRAZ:I | tr -d '\r' | grep -E 'olcum|ublock|extra inst|pageStart|pageStop' | sed 's/^[0-9-]* //; s/\.[0-9]* I.BOYRAZ *([ 0-9]*)//' | cut -c1-420 | tail -${1:-12}; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"
  dok(){ adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
  oynat(){ adb logcat -d -s BOYRAZ:I | grep olcum | tail -1 | grep -q '"p":false' || dok 500 252; }
  bak(){ echo "=== $1"; shot $1; olc ${2:-14}; }
  U="https://m.youtube.com/watch?v=dQw4w9WgXcQ"
  adb shell am start -W -n $PKG/.MainActivity --es ext all --ez eski true | grep TotalTime; for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 20; echo "=== 0"; olc 6
  go "$U"; sleep 11; oynat; sleep 16; bak 1-eski-ublock
  adb shell am force-stop $PKG; sleep 2; go "$U"; sleep 12; shot 2-guncellenirken-0; oynat; sleep 26; bak 2-guncellenirken 20
  go "$U"; sleep 11; oynat; sleep 16; bak 3-sonra
  adb shell am force-stop $PKG; sleep 2; go "$U"; sleep 12; oynat; sleep 18; bak 4-yeniden-acilis
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
yol)
  olc(){ adb logcat -d -v time -s BOYRAZ:I | tr -d '\r' | grep -E 'olcum|basladi|pageStart|pageStop|"play"|"pause"' | sed 's/^[0-9-]* //; s/\.[0-9]* I.BOYRAZ *([ 0-9]*)//' | cut -c1-420 | tail -${1:-8}; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"
  dok(){ adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
  son(){ adb logcat -d -s BOYRAZ:I | grep olcum | tail -1; }
  oynat(){ son | grep -q '"p":false' || dok 500 252; }
  bak(){ echo "=== $1"; shot $1; olc ${2:-8}; }
  ac(){ adb shell am start -W -n $PKG/.MainActivity --es ext all | grep TotalTime; }
  V=dQw4w9WgXcQ; ac; for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 18
  case $EXT in
  liste) EXT=all
    go "https://m.youtube.com/watch?v=$V&list=RD$V&start_radio=1"; sleep 10; oynat; sleep 20; bak 1-mix
    go "https://m.youtube.com/results?search_query=rick+astley+never+gonna+give+you+up+official+video"; sleep 12; shot 2-arama; echo "=== 2-arama"; olc 4; adb logcat -c; dok 500 300; sleep 12; shot 3-aramadan-0; son | grep -q '"p":false' || dok 500 252; sleep 18; bak 3-aramadan
    key 4; sleep 5; adb logcat -c; dok 500 300; sleep 20; bak 4-geri-yeniden ;;
  cikis) EXT=all
    go "https://m.youtube.com/watch?v=$V"; sleep 2; key 3; sleep 8; ac; sleep 8; oynat; sleep 18; bak 1-yuklenirken-cikis
    key 3; sleep 6; adb shell am force-stop $PKG; sleep 2; adb logcat -c; ac; sleep 14; shot 2-kapat-ac-0; oynat; sleep 18; bak 2-kapat-ac
    key 26; sleep 8; key 224; adb shell wm dismiss-keyguard; sleep 3; oynat; sleep 12; bak 3-ekran-kapat-ac
    adb shell svc wifi disable; adb shell svc data disable; adb shell am force-stop $PKG; sleep 1; adb logcat -c; ac; sleep 8; adb shell svc data enable; adb shell svc wifi enable; sleep 10; shot 4-internetsiz-0; dok 910 881; sleep 14; oynat; sleep 16; bak 4-internet-gidip-gelme ;;
  esac
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
motorlar)
  olc(){ adb logcat -d -v time -s BOYRAZ:I | tr -d '\r' | grep -E 'olcum' | sed 's/^[0-9-]* //; s/\.[0-9]* I.BOYRAZ *([ 0-9]*)//' | cut -c1-420 | tail -${1:-8}; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"
  dok(){ adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
  kapak(){ adb exec-out screencap -p > /tmp/k.png; p=$(convert /tmp/k.png -format "%[fx:int(255*p{$((W*60/1000)),$((H*100/1000))}.r)]" info:); echo "kapak $p"; [ "${p:-0}" -gt 200 ]; }
  curl -s -m 5 https://api.ipify.org | cut -d. -f1,2; echo
  n=0; for c in $EXT; do m=${c%-*}; EXT=${c#*-}; n=$((n+1))
    adb uninstall $PKG >/dev/null 2>&1; adb install -g "$(ls apk/apk-$m/*x86_64*.apk)" | tail -1; adb logcat -c
    adb shell am start -W -n $PKG/.MainActivity --es ext $EXT | grep TotalTime
    if [ $EXT = all ]; then for i in $(seq 1 40); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; adb logcat -d -s BOYRAZ:I | grep -o 'ublock ready.*'; sleep 18; else sleep 6; fi
    for id in dQw4w9WgXcQ JGwWNGJdvx8; do
      go "https://m.youtube.com/watch?v=$id"; sleep 10; dok 500 252; sleep 3; if kapak; then dok 903 105; sleep 2; dok 500 252; fi
      sleep 22; echo "=== $n-$m-$EXT-$id"; shot $n-$m-$EXT-$id; olc 7
    done
  done
  adb logcat -b crash -d | cut -c1-200 | head -20 ;;
yt)
  olc(){ adb logcat -d -v time -s BOYRAZ:I | tr -d '\r' | grep -E 'mesaj|ublock|extra|runtime' | sed 's/^[0-9-]* //; s/\.[0-9]* I.BOYRAZ *([ 0-9]*)//' | cut -c1-420 | tail -${1:-20}; }
  read W H < <(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.*: //; s/x/ /'); echo "ekran $W x $H"
  dok(){ adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
  if [ $EXT = all ]; then adb logcat -c; adb shell am start -W -n $PKG/.MainActivity --es ext $EXT | grep TotalTime; for i in $(seq 1 60); do sleep 1; adb logcat -d -s BOYRAZ:I | grep -q 'ublock ready' && break; done; sleep 20; echo "=== 0 eklentiler"; olc 12; fi
  go "$SP/index.html"; sleep 7; dok 270 215; sleep 6; echo "=== 0b yerel video"; shot 0-yerel; olc 6
  n=1; for id in dQw4w9WgXcQ kJQP7kiw5Fk 9bZkp7q19f0 JGwWNGJdvx8 fJ9rUzIMcZQ RgKAFK5djSk; do go "https://m.youtube.com/watch?v=$id"; sleep 12; dok 500 252; sleep 22; echo "=== $n-$id"; shot $n-$id; olc 9; n=$((n+1)); done
  dok 112 881; sleep 3; echo "=== 9 kalkan"; shot 9-kalkan
  adb logcat -b crash -d | cut -c1-200 | head -30 ;;
telefon|eski)
  oldu(){ adb logcat -b all -d -v time | grep -E 'Fatal signal|F DEBUG|Watchdog|FATAL|surfaceflinger.*(died|crash)|lowmemorykiller.*[Kk]ill' | cut -c1-220 | head -${1:-25}; }
  visit 1-google https://www.google.com 60 8
  visit 2-vikipedi https://tr.wikipedia.org/wiki/Elektrik 60 6
  adb shell input tap 400 300; step 3-dokunma 5
  key 4; step 4-geri 4
  visit 5-video $SP/index.html 40 4; key 3; step 6-ana-ekran 3
  adb shell am force-stop $PKG; sleep 2
  adb shell am start -W -n $PKG/.MainActivity | grep TotalTime; step 7-kaldigi-yer 10
  oldu 5
  visit 8-youtube https://m.youtube.com 60 10; oldu 40 ;;
esac
