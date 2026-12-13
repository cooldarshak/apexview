import unittest
from plan_a31_ownership import audit, arm_work


def sample():
    block = dict(boundaryBusyThreads=0, boundaryDroppedThreadCalls=0,
                 counts={"HUD_RETAINED_POSE_APPLIED": 4, "SELECTION_SHADOW_MATCH": 1},
                 boundaryMetrics={"HUD_LEASED_POSITION_FRAMES": 4},
                 boundaryThreads=[dict(operation="HUD_GL_POSE_JNI", calls=2, accepted=2,
                     declaredInputBytes=64, acceptedOutputBytes=0, wallNs=200)]*2)
    return dict(cell="retained",pair="A3_RUST_RETAINED_HUD_4", candidate=True,
                nativeActivation=block, nativeActivationWindow=dict(block))


class Ownership(unittest.TestCase):
    def test_process_counts_are_not_exclusive_or_shadow_credit(self):
        result = arm_work(sample())
        self.assertEqual([], result["findings"])
        self.assertEqual(4, result["operations"]["arm"]["HUD_GL_POSE_JNI"]["accepted"])
        self.assertEqual("UNVERIFIED",result["frameExclusiveOwnership"])
        self.assertNotIn("SELECTION_SHADOW_MATCH",result["events"])

    def test_stale_missing_and_duplicate(self):
        report = dict(sourceSha="1"*40, apkSha256="2"*64, artifactIdentityVerified=True, cells=[sample()])
        self.assertTrue(audit(report)["identified"])
        report["cells"].append(sample())
        self.assertFalse(audit(report)["identified"])
        report["cells"].pop()
        report["apkSha256"] = "old"
        self.assertFalse(audit(report)["identified"])
        self.assertFalse(audit({})["identified"])

    def test_negative_leases_activation_and_fallback(self):
        row = sample()
        row["nativeActivation"]["boundaryMetrics"] = {}
        row["nativeActivationWindow"]["counts"] = {}
        row["nativeActivation"]["counts"].update(MAP_FALLBACK=1, MAP_FUSED_DRAW=4, MAP_LEGACY_PACKET_DRAW=1)
        result = arm_work(row)
        self.assertIn("DIRECT_POSE_LEASE_UNPROVEN",result["findings"])
        self.assertIn("NO_STEADY_RENDER_EVENT",result["findings"])
        self.assertIn("MAP_FALLBACK",result["findings"])
        self.assertIn("MIXED_MAP_PATHS_REQUIRE_FRAME_ATTRIBUTION",result["findings"])

    def test_bad_counter_and_busy_thread(self):
        row = sample()
        row["nativeActivationWindow"]["boundaryBusyThreads"] = 2
        row["nativeActivation"]["boundaryThreads"][0]["accepted"] = 8
        findings = arm_work(row)["findings"]
        self.assertIn("steady_INCOMPLETE_THREAD_SNAPSHOT",findings)
        self.assertIn("arm_INVALID_COUNTER",findings)
