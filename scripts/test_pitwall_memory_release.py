import tempfile
import unittest
import zipfile
from pathlib import Path

from validate_pitwall_memory_release import metadata, extract_bundle, require_matrix


class PhysicalMemoryReleaseTest(unittest.TestCase):
    def test_pinned_evidence_metadata_and_duplicate_rejection(self):
        body = ("Memory baseline debug run: 913\nMemory baseline commit: " + "a"*40 +
                "\nMemory evidence asset ID: 123\nMemory evidence SHA256: " + "b"*64)
        self.assertEqual("913", metadata(body)["baseline_run"])
        for invalid in (body + "\nMemory evidence asset ID: 456", body.replace("123", "https://example.com")):
            with self.assertRaises(ValueError):
                metadata(invalid)

    def test_archive_traversal_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            bundle = root / "evidence.zip"
            with zipfile.ZipFile(bundle, "w") as archive:
                archive.writestr("../outside", "not allowed")
            with self.assertRaises(ValueError):
                extract_bundle(bundle, root / "safe")

    def test_incomplete_matrix_rejected(self):
        with self.assertRaisesRegex(ValueError, "Missing paired route"):
            require_matrix({"routes": []})

    def test_generic_multifeed_does_not_replace_eight_feed(self):
        routes = []
        for delivery in ("PHONE", "ANDROID_TV"):
            for mode in ("SINGLE", "MULTIPLE"):
                for protection in ("CLEAR_HEVC", "WIDEVINE_HEVC"):
                    routes.append({"delivery": delivery, "decoder_mode": mode,
                        "protection": protection, "device": "SM-S908E" if delivery == "PHONE" else "TCL",
                        "feed_count": 4, "overlay": "BOTH", "speed": 1})
        for delivery in ("GOOGLE_CAST", "PITWALL_CAST"):
            for screen in ("ON", "OFF"):
                for count in (1, 4):
                    routes.append({"delivery": delivery, "screen_state": screen,
                        "feed_count": count, "overlay": "BOTH", "protection": "CLEAR_HEVC",
                        "speed": 1})
        with self.assertRaisesRegex(ValueError, "Missing S22 separate paired 8-feed workload"):
            require_matrix({"routes": [{"scenario": r} for r in routes]})
