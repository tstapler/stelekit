#!/usr/bin/env bash
# measure.sh <boot number>: print the heap this boot's zygote gave its processes. Needs API and CLOUD in the environment.
# SIGQUIT makes ART write "Max memory" for a live process, so this reads the real limit, not the property.
set -uo pipefail
boot=$1
prop() { adb shell getprop "$1" | tr -d '\r'; }

adb root >/dev/null 2>&1; adb wait-for-device
for _ in $(seq 20); do [ "$(adb shell id -u 2>/dev/null | tr -d '\r')" = 0 ] && break; sleep 1; done

max_memory() { # process name -> e.g. 512MB
  local pid file
  pid=$(adb shell pidof -s "$1" | tr -d '\r'); [ -n "$pid" ] || { echo no-process; return; }
  adb shell kill -3 "$pid"
  for _ in $(seq 30); do
    file=$(adb shell "grep -l 'pid $pid at' /data/anr/* 2>/dev/null" | tr -d '\r' | tail -1)
    if [ -n "$file" ]; then
      local max; max=$(adb shell "grep -m1 'Max memory' $file" | tr -d '\r' | awk '{print $NF}')
      [ -n "$max" ] && { echo "$max"; return; }
    fi
    sleep 1
  done
  echo unreadable
}

if [ "$boot" = 1 ]; then
  echo "== where this image sets the heap (trigger, then line)"
  for f in $(adb shell "grep -rl dalvik.vm.heapsize /vendor/etc/init /system/etc/init /odm/etc/init 2>/dev/null" | tr -d '\r'); do
    adb exec-out cat "$f" | awk -v f="$f" '/^on /{t=$0} /dalvik.vm.heapsize/{print "RC " f " | " t " | " $0}'
  done
  echo "FINGERPRINT $(prop ro.build.fingerprint)"
fi
server=$(max_memory system_server); app=$(max_memory com.android.phone)
xmx=$(adb logcat -d -b all -e 'option.*-Xmx' | grep -o -- '-Xmx[0-9]*[a-z]*' | paste -sd,)
line="RESULT api=$API cloud=$CLOUD boot=$boot server_max=$server app_max=$app prop=$(prop dalvik.vm.heapsize) zygote_log=${xmx:-none}"
echo "$line" | tee -a results.txt
