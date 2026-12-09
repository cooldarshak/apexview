#!/usr/bin/env bash
set -euo pipefail
report="${1:?Specify the Android result path}"
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
cases="app.pitlane.SingleFeedRelayoutAndroidTest"
cases+=",app.pitlane.tiled.ArchiveStartupPlaybackAndroidTest#visibleFallbackHandoffAndCancellationRestoreRealMedia3Decoder"
cases+=",app.pitlane.scene.BakedCastCaptureAndroidTest#productionViewerLayersReuseMatchesFreshClearCapture"
adb shell am instrument -w -r -e class "$cases" app.pitlane_custom.test/app.pitlane.tiled.MinifiedNativeProofRunner | tee "$report"
grep -Eq '^OK \(4 tests\)[[:space:]]*$' "$report"
