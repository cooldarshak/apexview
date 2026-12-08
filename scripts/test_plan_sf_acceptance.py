import unittest
from plan_sf_acceptance import evaluate, metric_comparison


def complete():
    return {
        "kind": "REAL_PROGRESSIVE_PLAYBACK_SUITE", "schema": 4, "result": "COMPLETE",
        "restoredOriginalSelectionAndVisualMode": True, "sourceSha": "a"*40,
        "networkCumulative": {"nativeFallbacks": 0},
        "actions": [{"action": f"TRANSITION_{a}_TO_{b}", "actionReadinessVerdict": "PASS",
                     "geometryVerdict": "PASS"} for a in range(1,9) for b in range(1,9) if a != b]
                   + [{"action": f"EQUAL_COUNT_{kind}_{n}", "actionReadinessVerdict": "PASS",
                       "geometryVerdict": "PASS"} for n in range(2,9) for kind in ("REPLACE","RESTORE")]
                   + [{"action": f"QUALITY_{kind}_{n}", "actionReadinessVerdict": "PASS",
                       "geometryVerdict": "PASS"} for n in range(1,9) for kind in ("CHANGE","RESTORE")],
        "cells": [{"feeds": n, "result": "OBSERVED", "geometryVerdict": "PASS"} for n in (1,4,8)],
        "progressiveEvidence": {"renderBeforeParent": 1, "fault": {
            "thrown": True, "earlyRead": True, "retryVerified": True}},
        "networkRouteStable": True,
        "networkAtStart": {"transport": "WIFI", "validated": True},
        "networkAtEnd": {"transport": "WIFI", "validated": True},
    }


class PlanSfAcceptanceTest(unittest.TestCase):
    def test_internal_pass_never_claims_release_or_physical(self):
        result = evaluate(complete())
        self.assertEqual("PASS", result["internalCorrectness"])
        self.assertEqual(56, result["directedTransitionsWithInternalProof"])
        self.assertFalse(result["releaseQualified"])

    def test_complete_is_not_enough(self):
        report = complete()
        report["actions"].pop()
        report["progressiveEvidence"]["renderBeforeParent"] = 0
        self.assertEqual("UNVERIFIED", evaluate(report)["internalCorrectness"])

    def test_missing_equal_count_and_route_continuity(self):
        report = complete()
        report["actions"] = [a for a in report["actions"] if a["action"] != "QUALITY_RESTORE_8"]
        self.assertEqual("UNVERIFIED", evaluate(report)["internalCorrectness"])
        report["networkRouteStable"] = False
        self.assertEqual("FAIL", evaluate(report)["internalCorrectness"])

    def test_wrong_geometry_and_native_fallback_fail(self):
        report = complete()
        report["actions"][0]["geometryVerdict"] = "FAIL"
        report["networkCumulative"]["nativeFallbacks"] = 1
        self.assertEqual("FAIL", evaluate(report)["internalCorrectness"])

    def test_workload_requires_explicit_provenance(self):
        self.assertEqual("UNVERIFIED_WORKLOAD_MISMATCH", metric_comparison(complete(),complete())["status"])

    def test_paired_metrics_preserve_zero_baseline_and_reject_unmeasured(self):
        old, new = complete(), complete()
        for report in (old,new):
            report.update(device="fixture",tv=False,profile="PROGRESSIVE_NATIVE",
                contentId=42,matchedConfiguration="fixed",layout="GRID",mapMode="TRACK",
                tower=True,windowMs=60000)
            cell = report["cells"][0]
            cell.update(cpuMs=100,systemSamples=[
                {"pssKiB":100,"deviceEvidence":{"artCumulative":{"gc-count":20}}},
                {"pssKiB":200,"deviceEvidence":{"artCumulative":{"gc-count":20}}}])
        new["cells"][0]["systemSamples"][-1]["deviceEvidence"]["artCumulative"]["gc-count"]=21
        comparison = metric_comparison(old,new)
        self.assertEqual("DECLARED_WORKLOAD_MATCH_NOT_PHYSICAL_QUALIFICATION",comparison["status"])
        gc = next(m for m in comparison["metrics"] if m["metric"]=="artDelta.gc-count")
        self.assertEqual(0,gc["baseline"])
        self.assertEqual(1,gc["delta"])
        self.assertIsNone(gc["deltaPercent"])
        self.assertFalse(any(m["metric"]=="artDelta.gc-time" for m in comparison["metrics"]))


if __name__ == "__main__":
    unittest.main()
