#!/usr/bin/env bash
set -euo pipefail
report="${1:?Specify Android result path}"
sha256sum app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk > "$(dirname "$report")/phone-apk-identities.sha256"
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
cases="app.apexview.SingleFeedRelayoutAndroidTest"
cases+=",app.apexview.tiled.ArchiveStartupPlaybackAndroidTest#visibleFallbackHandoffAndCancellationRestoreRealMedia3Decoder"
cases+=",app.apexview.scene.BakedCastCaptureAndroidTest#productionViewerLayersReuseMatchesFreshClearCapture"
cases+=",app.apexview.scene.SingleDecoderSceneInstrumentationTest#movesAndOverlapsCameraPixelsWithoutStartingAnotherVideoDecoder"
cases+=",app.apexview.scene.SurfaceDecoderSceneInstrumentationTest#oneDecoderSurfaceLayerMaintainsCameraIdentityAcrossLayoutReconfiguration"
cases+=",app.apexview.tiled.ArchitectureG0AndroidTest#libraryLoadsAndRejectsInvalidBuffers"
cases+=",app.apexview.tiled.NativePlanVTimingAndroidTest"
cases+=",app.apexview.tiled.NativePlanVPrefixDigestAndroidTest"
cases+=",app.apexview.OverlaySpriteRendererAndroidTest#poseSlotsNeverOverwritePendingFramesOrDeltaAndReleaseOnTrim"
cases+=",app.apexview.OverlaySpriteRendererAndroidTest#orderedTopologySurvivesTranslationButChangesOnReorderAndRetirement"
cases+=",app.apexview.OverlaySpriteRendererAndroidTest#imperativeMotionOnlyBecomesObservableWhenCanvasRequestsIt"
cases+=",app.apexview.OverlaySpriteRendererAndroidTest#parkedMapWakesOnceOnDemandAndRetiredProducerDoesNotResume"
cases+=",app.apexview.OverlaySpriteRendererAndroidTest#translationExperimentUploadsOnlyMovedPositionsAndMatchesLegacyOnRouteChanges"
cases+=",app.apexview.HudPanelParityAndroidTest#splitTowerHwuiCommandsMatchUnsplitAtTheSameMediaTime"
cases+=",app.apexview.cast.local.PitwallTlsAndroidTest#realAndroidKeyStoreMutualTlsAndPinnedMediaOnBothVersions"
adb shell am instrument -w -r -e class "$cases" app.apexview_custom.test/app.apexview.tiled.MinifiedNativeProofRunner | tee "$report"
grep -Eq '^OK \(17 tests\)[[:space:]]*$' "$report"
! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed' "$report"
