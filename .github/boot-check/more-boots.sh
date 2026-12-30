#!/usr/bin/env bash
# Fresh AVDs on the same machine, launched as android-emulator-runner does. Amazon hosts get more boots: they are rare and hit the race most.
set -uo pipefail
extra=1; [ "$CLOUD" = aws ] && extra=6
for n in $(seq 2 $((extra + 1))); do
  echo no | avdmanager create avd --force -n test --package "system-images;android-$API;default;x86_64" --device pixel_5 >/dev/null 2>&1
  echo 'hw.cpu.ncore=2' >> ~/.android/avd/test.avd/config.ini
  "$ANDROID_HOME/emulator/emulator" -port 5554 -avd test -no-snapshot-save -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -memory 2048 >"emulator-$n.log" 2>&1 &
  pid=$!
  for _ in $(seq 150); do
    [ "$(timeout 10 adb -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    sleep 2
  done
  if [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
    timeout 180 bash .github/boot-check/measure.sh "$n"
  else
    echo "RESULT api=$API cloud=$CLOUD boot=$n server_max=never-booted app_max=- prop=- zygote_log=-" | tee -a results.txt
  fi
  adb emu kill >/dev/null 2>&1
  for _ in $(seq 30); do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
  kill -9 "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
done
exit 0
