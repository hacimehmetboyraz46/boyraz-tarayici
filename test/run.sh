#!/bin/bash
# $1=ext modu (all|ubo|none)  $2=apk  $3=işlemci kotası (yüzde, 0=sınırsız)
EXT=$1; APK=$2; CPU=$3; PKG=com.boyraz.tarayici; ACT=.MainActivity; [ $1 = webview ] && ACT=.WvTest; O=out; mkdir -p $O
adb wait-for-device; adb shell getprop ro.product.cpu.abilist; adb shell cat /proc/meminfo | head -3
adb install -r -g "$APK" || exit 1
adb logcat -G 16M; adb logcat -c
if [ "$CPU" != 0 ]; then
  P=$(pgrep -f qemu-system | head -1)
  sudo mkdir -p /sys/fs/cgroup/tv && echo "$((CPU*1000)) 100000" | sudo tee /sys/fs/cgroup/tv/cpu.max && echo $P | sudo tee /sys/fs/cgroup/tv/cgroup.procs
fi
shot(){ timeout 60 adb exec-out screencap -p > $O/$1.png; }
visit(){ # ad url bekleme
  echo "=== $1 $2 ext=$EXT cpu=$CPU"; adb logcat -c
  T0=$(date +%s)
  adb shell am start -W -n $PKG/$ACT -a android.intent.action.VIEW -d "$2" --ez tv true --es ext $EXT | grep -E 'TotalTime|Status'
  for i in $(seq 1 $(( $3 / 2 ))); do sleep 2; adb logcat -d -s BOYRAZ:I | tr -d '\r' | sed -n '/pageStart http/,$p' | grep -q 'pageStop ok=true' && break; done
  echo "süre: $(( $(date +%s) - T0 )) sn"; sleep 5; shot "$1"
  adb logcat -d -v time -s BOYRAZ:I GeckoConsole:E GeckoConsole:W | tr -d '\r' | cut -c1-260 | grep -v 'progress' | head -70
  adb logcat -d -v time | grep -E 'lowmemorykiller|am_kill|Killing .*boyraz|FATAL|ANR in|Fatal signal' | cut -c1-200 | head
  adb logcat -d -v time > $O/$1.log
  adb shell dumpsys meminfo 2>/dev/null | grep -E "boyraz" | head -8; adb shell cat /proc/meminfo | grep -E 'MemAvail|SwapFree'
}
visit 1-ilk-google https://www.google.com 150
visit 2-ayni-oturum-vikipedi https://tr.wikipedia.org/wiki/Elektrik 100
adb shell am force-stop $PKG; sleep 3
visit 3-yeniden-acilis-google https://www.google.com 150
visit 4-youtube https://m.youtube.com 150
