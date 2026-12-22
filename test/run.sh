#!/bin/bash
which convert >/dev/null || sudo apt-get install -y -qq imagemagick >/dev/null 2>&1
# $1=senaryo (hiz|kumanda|youtube|telefon)  $2=apk  $3=işlemci kotası (yüzde, 0=sınırsız)
SEN=$1; APK=$2; CPU=$3; PKG=com.boyraz.tarayici; O=out; mkdir -p $O; TV=true; [ $SEN = telefon ] && TV=false
adb wait-for-device; adb shell cat /proc/meminfo | head -3
adb install -r -g "$APK" || exit 1
adb logcat -G 16M; adb logcat -c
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
case $SEN in
hiz)
  visit 1-ilk-google https://www.google.com 120
  visit 2-vikipedi https://tr.wikipedia.org/wiki/Elektrik 100
  adb shell am force-stop $PKG; sleep 3
  visit 3-yeniden-google https://www.google.com 120
  visit 4-youtube https://m.youtube.com 120 8
  visit 5-haber https://www.hurriyet.com.tr 120 8 90
  adb shell dumpsys meminfo 2>/dev/null | grep -iE "boyraz|webview" | head -8 ;;
kumanda)
  visit 1-vikipedi https://tr.wikipedia.org/wiki/Elektrik 60
  key 20 20 20 22; step 2-asagi 1
  key 23; step 3-tikla 6
  key 4; step 4-geri 4
  visit 5-reklam-testi https://adblock-tester.com 60 15 120
  visit 6-reklam-testi2 https://d3ward.github.io/toolz/adblock.html 60 15 150
  visit 7-video https://www.w3schools.com/html/html5_video.asp 60 6 80
  key 20 20 20 20 20 20; step 8-video-secim 1
  key 3; step 9-ana-ekran-tusu 4
  adb shell am force-stop $PKG; sleep 2; adb logcat -c
  adb shell am start -W -n $PKG/.MainActivity --ez tv true | grep TotalTime; step 10-kaldigi-yer 8
  key 82; step 11-menu 2; key 4
  adb shell input keyevent --longpress 4; step 12-ana-sayfa 2 ;;
youtube)
  visit 1-youtube https://m.youtube.com 60 12
  key 20 22; step 2-gezinme 2
  key 23; step 3-video 25 60
  key 23; step 4-duraklat 2
  visit 5-dogrudan 'https://www.youtube.com/watch?v=aqz-KE-bpKQ' 60 25 60
  key 22 22; step 6-ileri 2
  key 3; step 7-cikis 6; adb shell dumpsys audio | grep -E 'state:(started|paused)' | tail -3
  adb logcat -c; adb shell am start -n $PKG/.MainActivity --ez tv true; step 8-donus 6
  adb shell dumpsys audio | grep -E 'state:(started|paused)' | tail -3
  key 3; sleep 2; adb shell am force-stop $PKG; sleep 2
  adb shell am start -n $PKG/.MainActivity --ez tv true; step 9-kapat-ac 25 60 ;;
telefon)
  visit 1-google https://www.google.com 120
  visit 2-vikipedi https://tr.wikipedia.org/wiki/Elektrik 100
  key 4; step 3-geri 4
  visit 4-youtube https://m.youtube.com 100 8
  key 3; step 5-ana-ekran 2
  adb shell am force-stop $PKG; sleep 2
  adb shell am start -W -n $PKG/.MainActivity | grep TotalTime; step 6-kaldigi-yer 12 ;;
esac
