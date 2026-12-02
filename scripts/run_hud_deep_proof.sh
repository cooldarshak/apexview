#!/usr/bin/env bash
set -euo pipefail
out="${RUNNER_TEMP:?}/hud-deep"
mkdir -p "$out"
timeout 120s adb wait-for-device
adb logcat -G 16M >/dev/null 2>&1 || true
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
  adb logcat -v brief -s PitwallOverlayTrial:I '*:S' > "$out/block-$block.log" 2>&1 &
  logger=$!
  trap 'kill "$logger" 2>/dev/null || true; wait "$logger" 2>/dev/null || true' EXIT
  limit=300
  if [[ "$HUD_KIND" == thermal ]]; then limit=1500; elif [[ "$HUD_KIND" == endurance ]]; then limit=1200; fi
  rc=0
  timeout --signal=TERM --kill-after=15s "${limit}s" adb shell am instrument -w -e class app.apexview.OverlayProductionComparisonAndroidTest \
    -e overlayScope "$HUD_SCOPE" -e overlayProof "$HUD_FAMILY" -e overlayRunKind "$HUD_KIND" \
    -e overlayCandidate "$HUD_CHOSEN" -e overlayBlock "$block" \
    app.apexview_custom.test/app.apexview.tiled.MinifiedNativeProofRunner > "$out/block-$block.txt" 2>&1 || rc=$?
  kill "$logger" 2>/dev/null || true
  wait "$logger" 2>/dev/null || true
  trap - EXIT
  cat "$out/block-$block.txt"
  [[ "$rc" == 0 ]]
  [[ "$(tr -d '\r' < "$out/block-$block.txt" | grep -Fxc 'OK (1 test)' || true)" == 1 ]]
  ! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed' "$out/block-$block.txt"
done
