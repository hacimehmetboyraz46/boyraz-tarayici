#!/bin/bash
which convert >/dev/null || sudo apt-get install -y -qq imagemagick >/dev/null 2>&1
# $1=senaryo (hiz|kumanda|youtube|telefon)  $2=apk  $3=işlemci kotası (yüzde, 0=sınırsız)
SEN=$1; APK=$2; CPU=$3; PKG=com.boyraz.tarayici; O=out; mkdir -p $O; TV=true; case $SEN in telefon|eski) TV=false;; esac
adb wait-for-device; adb shell cat /proc/meminfo | head -3
adb install -r -g "$APK" || exit 1
adb shell settings put secure immersive_mode_confirmations confirmed; adb logcat -G 16M; adb logcat -c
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
go(){ adb logcat -c; adb shell am start -W -n $PKG/.MainActivity -a android.intent.action.VIEW -d "$1" --ez tv $TV | grep -E 'TotalTime|Error'; }
wait_page(){ for i in $(seq 1 $(( $1 * 2 ))); do sleep 0.5; adb logcat -d -s BOYRAZ:I | tr -d '\r' | sed -n '/\(basladi\|pageStart\) http/,$p' | grep -q 'pageStop ok=true' && break; done; }
visit(){ echo "=== $1 $2 cpu=$CPU"; T0=$(date +%s%N); go "$2"; wait_page $3; echo "süre: $(( ($(date +%s%N) - T0)/100000000 )) x0.1 sn"; sleep ${4:-4}; shot $1; logs ${5:-40}; adb shell cat /proc/meminfo | grep MemAvail; }
step(){ echo "=== $1"; sleep ${2:-3}; shot $1; logs ${3:-30}; adb logcat -c; }
node "$(dirname "$0")/sunucu.js" >/dev/null 2>&1 & trap "kill $!" EXIT; SP=http://10.0.2.2:8000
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
