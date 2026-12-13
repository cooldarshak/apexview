import json
import tempfile
import unittest
import zipfile
from pathlib import Path

import plan_a31_evidence as screen


def fixture():
    def row(candidate):
        return {"candidate": candidate, "pair": "MAP_POSE_1", "result": "OBSERVED",
                "cpuObservationMs": 12000, "cpuMs": 15000 if candidate else 17000,
                "systemSamples": [{"thermalStatus": 1, "pssKiB": 245760, "energyNwh": v,
                                   "deviceEvidence": {"batteryPlugged": 0}} for v in (2000000, 1500000)]}
    return {"cells": [row(True), row(False)], "networkRouteStable": True, "artifactIdentityVerified": True,
            "comparisons": [{"pair": "MAP_POSE_1", "status": "MATCHED_SCREENING_ONLY"}]}


class Audit(unittest.TestCase):
    def test_raw_matched_numerators_are_preserved_in_either_order(self):
        data = fixture()
        for order in ["BA", "AB"]:
            result = screen.pair_report(data, "MAP_POSE_1")
            self.assertEqual(order, result["order"])
            self.assertAlmostEqual(-16.667, result["cpuDeltaPoints"])
            self.assertEqual(240, result["arms"][0]["peakPssMiB"])
            self.assertEqual(.5, result["arms"][1]["deviceDischargeMWh"])
            data["cells"].reverse()

    def test_hot_short_rejected_and_duplicate_trials(self):
        data = fixture()
        for row in data["cells"]:
            for sample in row["systemSamples"]:
                sample["thermalStatus"] = 3
        self.assertEqual("THERMAL_STRESS_DRIFT_OR_UNKNOWN", screen.pair_report(data, "MAP_POSE_1")["reason"])
        data["cells"][0]["cpuObservationMs"] = 11999
        self.assertEqual("WINDOW_INCOMPLETE", screen.pair_report(data, "MAP_POSE_1")["reason"])
        data["cells"].append(data["cells"][0])
        self.assertEqual("MISSING_OR_DUPLICATE_ARMS", screen.pair_report(data, "MAP_POSE_1")["reason"])

    def test_cpu_can_be_observed_without_energy_and_without_qualification(self):
        data = fixture()
        data["cells"][1]["systemSamples"][0]["deviceEvidence"]["batteryPlugged"] = 1
        pair = screen.pair_report(data, "MAP_POSE_1")
        self.assertNotIn("deviceDischargeDeltaMWh", pair)
        data["cells"][0]["nativeActivation"] = {"counts": {"MAP_FALLBACK": 1}}
        result = screen.audit(data)
        self.assertEqual(0, result["pairedScreens"])
        self.assertEqual(15, len(result["openPairs"]))
        self.assertEqual("NONE", result["promotion"])

    def test_transition_only_does_not_score_steady_cpu(self):
        data = fixture()
        data["comparisons"][0]["status"] = "MATCHED_TRANSITION_SCREEN_ONLY"
        self.assertNotIn("cpuDeltaPoints", screen.pair_report(data, "MAP_POSE_1"))

    def test_one_timeline_and_fourteen_steady_screens_can_finish(self):
        data = fixture()
        data["cells"], data["comparisons"] = [], []
        for name in screen.PAIRS:
            data["cells"].extend(dict(row, pair=name) for row in fixture()["cells"])
            status = "MATCHED_TRANSITION_SCREEN_ONLY" if name.startswith("A2_1") else "MATCHED_SCREENING_ONLY"
            data["comparisons"].append(dict(pair=name, status=status,
                selectionTransitionCpuDeltaMs=-5, selectionTransitionElapsedDeltaMs=1))
        result = screen.audit(data)
        self.assertTrue(result["gates"]["allCurrentPairs"])
        self.assertEqual(14, result["pairedScreens"])
        self.assertEqual(["A2_1_SOURCE_TIMELINE_4"], result["transitionScreens"])
        self.assertEqual([], result["openPairs"])
        for c in data["comparisons"]:
            c.pop("selectionTransitionCpuDeltaMs")
        self.assertFalse(screen.audit(data)["gates"]["allCurrentPairs"])

    def test_missing_motion_cannot_be_hidden_by_another_round(self):
        actions = [dict(result="READY", action=f"A22_CONTINUITY_{i}_TO_1",
                   motionEvidence=dict(eglWindowEvidence=dict(result="ADVANCING_SUBMISSIONS",
                       windows=[dict(tile=i, firstSwapUs=30, secondSwapUs=34, submittedFrames=2)])))
                   for i in range(6)]
        self.assertTrue(screen.audit(dict(actions=actions))["gates"]["advancingWindows"])
        self.assertFalse(screen.audit(dict(actions=actions[1:]))["gates"]["advancingWindows"])
        actions[0]["action"] = "A22_CONTINUITY_0_TO_3"
        self.assertFalse(screen.audit(dict(actions=actions))["gates"]["advancingWindows"])

    def test_publication_must_be_independent_and_for_exact_run(self):
        data = fixture()
        data.update(run=12, terminalArchiveReceipt=dict(run=13, terminalReceiptSaved=True,
            checkpointSaved=True, zipPublished=True, withinBudget=True, archiveReadbackVerified=True,
            elapsedThroughZipPublicationMs=1199999))
        self.assertFalse(screen.audit(data)["gates"]["publication"])
        data["terminalArchiveReceipt"]["run"] = 12
        self.assertTrue(screen.audit(data)["gates"]["publication"])
        data["terminalArchiveReceipt"]["elapsedThroughZipPublicationMs"] = 1200001
        self.assertFalse(screen.audit(data)["gates"]["publication"])

    def test_read_only_summary_in_archive_and_exploratory_tail(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "benchmark.zip"
            with zipfile.ZipFile(path, "w") as archive:
                archive.writestr("summary.json", json.dumps(fixture()))
                archive.writestr("ignored.log", "not valid JSON")
            self.assertEqual(fixture(), screen.read(path))
        self.assertTrue(screen.intervals([1, 4])["exploratory"])
        self.assertEqual(19, screen.intervals(range(1, 21))["p95"])

class CameraLatencies(unittest.TestCase):
    def test_only_measured_group_hits_establish_preparation(self):
        trace = dict(id=10,requestedSources=["main"],hasMovingRequestedEglEdge=True,
                     firstMovingRequestedAtlasEglMs=90,firstMovingFrameByFeed={"main":{"tapToEglMs":105}},
                     warmedMetadataConsumption=dict(fragments=1),longestObservedEglGapWithinInteractionMs=101)
        action = dict(action="A22_CONTINUITY_0_TO_1",result="READY",before=dict(feedCount=4),
                      after=dict(feedCount=1,latestFeedSelection=trace))
        def groups():
            return screen.latency_groups(dict(actions=[action,action]))["groups"]
        unknown = groups()["CHANGE_4_TO_1_UNKNOWN"]
        self.assertEqual(1,unknown["appearance"]["missing"])
        self.assertEqual(105,unknown["appearance"]["median"])
        self.assertEqual(1,unknown["over100ms"])
        trace["cameraPreparation"] = [dict(outcome="READY",retainedCacheHit=True)]
        self.assertEqual(500,groups()["CHANGE_4_TO_1_EXACT_CACHE_HIT"]["appearanceTargetMs"])
        trace["cameraPreparation"].insert(0,dict(outcome="BOUNDARY_MOVED"))
        self.assertEqual(1,groups()["CHANGE_4_TO_1_HIT_AFTER_RETRY"]["missedBoundaries"])

    def test_failed_change_still_belongs_to_requested_feed_count(self):
        report = dict(actions=[dict(action="A22_CONTINUITY_2_TO_8",result="FAILED",
                                  before={"feedCount":4},after={"feedCount":4})])
        row = screen.latency_groups(report)["groups"]["CHANGE_4_TO_8_UNKNOWN"]
        self.assertEqual(1,row["missingMotion"])
        self.assertEqual(0,row["appearance"]["n"])
        self.assertEqual(2500,row["appearanceTargetMs"])
