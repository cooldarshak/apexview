import unittest
from pathlib import Path
from android12_audit import classify, scan_text, review_guards, REVIEWED_GUARDS, MAIN_PREFIX

class Android12AuditTest(unittest.TestCase):
    def test_hud_surface_hosts_use_public_api31_compatible_calls(self):
        root = Path(__file__).resolve().parents[1] / MAIN_PREFIX
        for name, layer in (("HudPanelSurface.kt", "child"), ("OverlayRawMarkerView.kt", "layer")):
            source = (root / name).read_text()
            self.assertIn("actual.setView(view,width,height)", source, name)
            self.assertNotIn("actual.setView(view,params)", source, name)
            self.assertNotIn("SurfaceControlViewHost.LayoutParams(", source, name)
            self.assertNotRegex(source, r"\bit\.(?:show|hide)\(")
            self.assertIn("it.setVisibility(" + layer + ",false).reparent(" + layer + ",null).apply()", source)
            self.assertIn("setChildSurfacePackage(pkg)", source)
            self.assertIn("it.setVisibility(" + layer + ",true).apply()", source)
        raw = (root / "OverlayRawMarkerView.kt").read_text()
        self.assertIn("isFocusableInTouchMode=false", raw)
        self.assertIn("isClickable=false", raw)
        self.assertIn("interactive->HudRawIneligibility.INTERACTIVE", (root / "HudPanelEligibility.kt").read_text())

    def test_reviewed_production_paths_have_no_obsolete_guards(self):
        root = Path(__file__).resolve().parents[1] / "app/src/main/java/app/apexview"
        for name in ("MainActivity.kt", "Reminders.kt", "scene/SingleDecoderSceneView.kt",
                     "scene/ProtectedDecoderSceneView.kt", "LiveRecorder.kt", "Viewer.kt", "ComposedCodecBufferFactory.kt"):
            source = (root / name).read_text()
            guards = [h for h in scan_text(name, source) if h["category"] == "api_guard"]
            self.assertTrue(all(h["classification"] == "supported-version-dependent" for h in guards), name)
        self.assertIn("alarms.canScheduleExactAlarms()", (root / "Reminders.kt").read_text())
        for name in ("scene/SingleDecoderSceneView.kt", "scene/ProtectedDecoderSceneView.kt"):
            self.assertIn("Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS", (root / name).read_text())

    def test_exact_nine_reviewed_production_guards(self):
        root = Path(__file__).resolve().parents[1]
        records = []
        for name in REVIEWED_GUARDS:
            path = MAIN_PREFIX + name
            records += scan_text(path, (root / path).read_text())
        result = review_guards(records)
        self.assertTrue(result["complete"], result)
        self.assertEqual(9,result["reviewed"])
        extra = scan_text(MAIN_PREFIX + "New.kt", "if (Build.VERSION.SDK_INT >= 35) newer()")
        self.assertFalse(review_guards(records + extra)["complete"])
        self.assertFalse(review_guards([h for h in records if h["path"]!=MAIN_PREFIX+"FeedPlayer.kt"])["complete"])

    def test_classifies_only_supported_sdk_domain(self):
        self.assertEqual("always-true-on-supported-os", classify(">=", 31))
        self.assertEqual("always-false-on-supported-os", classify("<", 31))
        self.assertEqual("always-true-on-supported-os", classify(">", 30))
        self.assertEqual("supported-version-dependent", classify(">", 31))
        self.assertEqual("supported-version-dependent", classify(">=", 36))
        self.assertEqual("manual-review", classify(">=", None))

    def test_inventory_retains_vendor_and_jni_candidates_without_deleting(self):
        source = '\n'.join([
            'if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {',
            'if (Build.VERSION.SDK_INT >= 36) {',
            '// if (Build.VERSION.SDK_INT < 31) comment only',
            'if (vendorSupportsSecureSurface) player.setVideoSurface(surface)',
            'System.loadLibrary("stitch")',
            'val session = PerformanceHintManager::class.java',
            'minSdk = 31',
        ])
        hits = scan_text("app/Example.kt", source)
        guards = [hit for hit in hits if hit["category"] == "api_guard"]
        self.assertEqual([1, 2], [hit["line"] for hit in guards])
        self.assertEqual("always-true-on-supported-os", guards[0]["classification"])
        self.assertEqual("supported-version-dependent", guards[1]["classification"])
        categories = {hit["category"] for hit in hits}
        self.assertTrue({"surface", "jni_reflection_r8", "performance", "dependency"} <= categories)

    def test_inventory_normalizes_sdk_guard_with_version_on_left(self):
        source = '\n'.join([
            'if (31 <= Build.VERSION.SDK_INT) {',
            'if (30 >= android.os.Build.VERSION.SDK_INT) {',
            'if (Build.VERSION_CODES.TIRAMISU <= Build.VERSION.SDK_INT) {',
            'if (Build.VERSION_CODES.FUTURE_RELEASE != Build.VERSION.SDK_INT) {',
        ])
        guards = [h for h in scan_text("app/Example.kt", source) if h["category"] == "api_guard"]
        self.assertEqual([1, 2, 3, 4], [h["line"] for h in guards])
        self.assertEqual([">=", "<=", ">=", "!="], [h["operator"] for h in guards])
        self.assertEqual(["always-true-on-supported-os", "always-false-on-supported-os",
                          "supported-version-dependent", "manual-review"],
                         [h["classification"] for h in guards])

if __name__ == "__main__":
    unittest.main()
