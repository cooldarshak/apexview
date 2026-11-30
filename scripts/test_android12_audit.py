import unittest
from android12_audit import classify, scan_text

class Android12AuditTest(unittest.TestCase):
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

if __name__ == "__main__":
    unittest.main()
