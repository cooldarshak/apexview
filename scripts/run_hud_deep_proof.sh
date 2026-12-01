#!/usr/bin/env bash
set -euo pipefail
out="${RUNNER_TEMP:?}/hud-deep"
mkdir -p "$out"
adb wait-for-device
for i in $(seq 1 45); do
  if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] && adb shell pm path android >/dev/null; then break; fi
  sleep 2
done
sdk="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
abi="$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
cpu="$(adb shell cat /sys/devices/system/cpu/online | tr -d '\r')"
mem="$(adb shell cat /proc/meminfo | awk '/^MemTotal:/ {print $2; exit}' | tr -d '\r')"
printf '%s|%s|%s|%s|%s\n' "${HUD_PROFILE:?}" "$sdk" "$abi" "$cpu" "$mem" > "$out/pitwall-guest-identity.txt"
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
blocks=0
if [[ "$HUD_KIND" == repeat ]]; then blocks="$(seq 1 6)"; elif [[ "$HUD_KIND" == thermal ]]; then blocks="1 2"; fi
for block in $blocks; do
  adb shell am force-stop app.apexview_custom
  adb logcat -c
  adb shell am instrument -w -e class app.apexview.OverlayProductionComparisonAndroidTest \
    -e overlayScope "$HUD_SCOPE" -e overlayProof "$HUD_FAMILY" -e overlayRunKind "$HUD_KIND" \
    -e overlayCandidate "$HUD_CHOSEN" -e overlayBlock "$block" \
    app.apexview_custom.test/androidx.test.runner.AndroidJUnitRunner > "$out/block-$block.txt"
  adb logcat -d -s PitwallOverlayTrial:I '*:S' > "$out/block-$block.log"
  cat "$out/block-$block.txt"
  grep -Fx 'OK (1 test)' "$out/block-$block.txt" | grep -q .
done
