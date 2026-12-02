import unittest
from collections import Counter
from pathlib import Path
import tempfile
import json
import rust_feed_benchmark as b

class RustFeedBenchmarkTest(unittest.TestCase):
    def test_exact_cartesian_screen_inventory(self):
        jobs=b.matrix()["include"]
        self.assertLessEqual(len(jobs),256)
        self.assertEqual(len(jobs),len({j["id"] for j in jobs}))
        screens=[j for j in jobs if j["kind"]=="screen"]
        self.assertEqual(128,len(screens))
        self.assertEqual({(p,f,n,s) for p in b.PROOF_PROFILES for f in (25,50) for n in range(1,9) for s in b.SCOPES},
                         {(j["profile_id"],j["fps"],j["feeds"],j["scope"]) for j in screens})
        for j in screens:
            self.assertEqual({v["id"] for v in b.SPEC["variants"] if j["scope"] in v["scopes"]},{c["variant"] for c in b.cases(j)})
    def test_scope_and_compatible_feature_pairs(self):
        for v in b.VARIANTS.values():
            self.assertFalse(v.get("damage") and v.get("swappy"))
            if v.get("combinedRaw"):self.assertEqual(["BOTH"],v["scopes"])
            if v.get("fullRaw"):self.assertEqual("TRACK",v.get("map","TRACK"))
            if v.get("instancing"):self.assertTrue(v.get("atlas"))
        for prefix in ("engine","engine_raw_markers","engine_raw_full","engine_raw_combined"):
            for suffix in ("","_adpf","_damage","_damage_adpf","_swappy","_swappy_adpf"):
                self.assertIn(prefix+suffix,b.VARIANTS)
        self.assertEqual(6,len([v for v in b.VARIANTS if v.startswith("hybrid_")]))
    def test_counterbalanced_repeats_and_8_feed_soaks(self):
        jobs=b.matrix()["include"]
        repeat=[j for j in jobs if j["kind"]=="repeat"]
        self.assertEqual(36,len(repeat))
        for j in repeat:
            cases=b.cases(j)
            self.assertEqual(12,len(cases))
            for block in range(1,7):
                self.assertEqual(["native","engine"] if block%2 else ["engine","native"],[c["variant"] for c in cases if c["block"]==block])
        soak=[j for j in jobs if j["kind"]=="endurance"]
        self.assertEqual(16,len(soak))
        self.assertTrue(all(j["feeds"]==8 and all(c["runKind"]=="endurance" for c in b.cases(j)) for j in soak))
    def test_no_unsupported_candidate_promotion(self):
        v=b.VARIANTS["engine_swappy"]
        row=dict(overlaySwaps="100",atlasFrames="100",atlasFallbackFrames="0",instancedFrames="100",damagedFrames="0",swappyFrames="50",hintedFrames="0",fineFrames="40",coordinatedTicks="100",sharedTicks="50")
        state,issues=b.activation(row,v,"BOTH")
        self.assertEqual("PARTIAL_OR_UNSUPPORTED",state)
        self.assertIn("SWAPPY_PARTIAL_OR_UNSUPPORTED",issues)
        row["swappyFrames"]="100"
        self.assertEqual("ACTIVE_COMBINATION",b.activation(row,v,"BOTH")[0])
    def test_missing_matrix_is_reported_not_passed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp);out=root/"summary"
            self.assertFalse(b.report(root,"source",out))
            result=json.loads((out/"summary.json").read_text())
            self.assertEqual(result["planned_cases"],result["counts"]["MISSING"])
            self.assertEqual(len(b.matrix()["include"]),result["planned_shards"])
    def test_actual_device_path_and_guard_not_precomposed(self):
        root=b.ROOT
        fixture=(root/"app/src/androidTest/java/app/apexview/RustFeedBenchmarkFixture.kt").read_text()
        bench=(root/"app/src/androidTest/java/app/apexview/OverlayProductionComparisonAndroidTest.kt").read_text()
        self.assertIn("HevcArchiveVodSession(CmafHttpReader(FileDataSource.Factory()),inputs",fixture)
        self.assertIn("session.enableColdProbe",fixture)
        self.assertIn("session.nativeStitchingDecision.actual==NativeStitchingSelection.Route.RUST",fixture)
        self.assertIn("DashMediaSource.Factory(archive.dataSourceFactory())",fixture)
        self.assertIn("check(!created)",fixture)
        self.assertIn("Parallel decoders forbidden",bench)
        self.assertIn("if(!feedProof||scope!=OverlayScope.OFF)Fixture",bench)
        self.assertIn("if (historyProof && scope.tower)",bench)
        self.assertIn("assertEquals(100,seeks)",bench)
        self.assertIn('"endurance"->300_000L',bench)
        self.assertIn("swappyActivity=swappyActivity", (root/"app/src/main/java/app/apexview/OverlayRawMarkerView.kt").read_text())
