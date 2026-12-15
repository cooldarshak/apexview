import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from plan_a31_authority import check_source, load_manifest, reconcile
from plan_a31_taps import input_stages, read


class OwnershipManifestTest(unittest.TestCase):
    def setUp(self):
        self.manifest = load_manifest()

    def test_manifest_anchors_and_unexercised_operations(self):
        self.assertEqual(check_source(self.manifest), {"status": "ANCHORS_PRESENT", "findings": []})
        evidence = reconcile(self.manifest, [])
        self.assertEqual(evidence["status"], "UNVERIFIED")
        self.assertTrue(all(row["status"] == "UNEXERCISED" for row in evidence["operations"].values()))

    def test_native_consumption_fallback_and_duplicate_are_distinguishable(self):
        prefix = "A31_OWNER session=fixture operation=selection.begin owner=1 generation=3 ticket=3 "
        native = prefix + "sequence=1 invoked=true accepted=true consumed=true reference=false route=ORDINARY reason=NONE"
        fallback = prefix.replace("ticket=3", "ticket=4") + "sequence=2 invoked=true accepted=false consumed=false reference=true route=ORDINARY reason=NATIVE_REFUSED"
        result = reconcile(self.manifest, [native, fallback])
        self.assertEqual(result["status"], "OBSERVED_RECEIPTS_ONLY")
        self.assertEqual(result["operations"]["selection.begin"]["consumed"], 1)
        self.assertEqual(result["operations"]["selection.begin"]["reference"], 1)
        duplicate = native.replace("reference=false", "reference=true").replace("sequence=1", "sequence=3")
        rejected = reconcile(self.manifest, [duplicate, fallback, fallback])
        self.assertEqual(rejected["status"], "FAIL")
        self.assertEqual(rejected["findings"][0]["findings"],
                         ["DUPLICATE_REFERENCE_WORK", "UNAUTHORIZED_FALLBACK"])
        self.assertEqual(rejected["findings"][1]["findings"], ["DUPLICATE_RECEIPT"])

    def test_input_timeline_keeps_gesture_handler_and_submission_separate(self):
        row = {"tapMonotonicNs": 1_003_000_000, "outputCallbacksAfter": {"monoNs": 2_003_000_000},
               "input": {"source": "ANDROID_POINTER_DISPATCH", "result": "ACCEPTED",
                         "touchDownUptimeMs": 900, "touchUpUptimeMs": 1000,
                         "touchDispatchScope": "ANDROID_POINTER_OR_INJECTED",
                         "touchUpDispatchUptimeMs": 1003, "touchUpDispatchNs": 1_000_000_000, "handlerNs": 1_001_000_000,
                         "feedbackFrameCommitNs": 1_020_000_000,
                         "feedbackScope": "VIEWER_HWUI_FRAME_SUBMITTED_AFTER_PICKER_CLOSED"}}
        stages = input_stages(row)
        self.assertEqual(stages["gestureMs"], 100)
        self.assertEqual(stages["dispatchToHandlerMs"], 1)
        self.assertEqual(stages["dispatchToSubmissionMs"], 20)
        self.assertEqual(stages["completedTapToSubmissionMs"], 23)
        self.assertEqual(stages["physicalPresentation"], "UNVERIFIED")
        row["input"]["feedbackFrameCommitNs"] = 999_000_000
        self.assertEqual(input_stages(row), {"state": "INVALID_SUBMISSION_CLOCK"})

    def test_rejected_picker_input_does_not_become_a_camera_arrival(self):
        with TemporaryDirectory() as directory:
            path = Path(directory) / "diagnostics.log"
            path.write_text('A31_PICKER_INPUT {"result":"REJECTED_NO_CHANGE","handlerNs":12}\n'
                            'A31_PICKER_INPUT {"result":"ACCEPTED"}\n')
            rejected = []
            self.assertEqual(list(read(path, rejected_input=rejected)), [])
            self.assertEqual([row["result"] for row in rejected], ["REJECTED_NO_CHANGE", "INVALID_REJECTION"])


if __name__ == "__main__":
    unittest.main()
