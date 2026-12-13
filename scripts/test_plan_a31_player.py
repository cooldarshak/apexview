import unittest
from plan_a31_player import audit, compare, evaluate, faults


def pair():
    return [dict(arm=k, result="OBSERVED", elapsedMs=1000, processCpuMs=cpu,
                 codecActual="hevc", thermalStart=1, thermalEnd=1, thermalChangedDuringArm=False)
            for k,cpu in (("RUST_NDK",500),("MEDIA3",600))]


MATCH = dict(firstEngine="RUST_NDK",status="MATCHED_SCREEN_ONLY")


class Player(unittest.TestCase):
    def test_warm_only_and_signed_delta(self):
        result = compare(dict(arms=pair()+pair(), pairs=[MATCH]*2),"")
        self.assertAlmostEqual(-10,result["medianRustMinusMedia3Points"])
        self.assertEqual(1,len(result["matched"]))
        self.assertEqual(1,result["excluded"]["INITIAL_PAIR"])
        self.assertEqual(3,result["excluded"]["MISSING_OR_DUPLICATE_ENGINE"])

    def test_independent_arm_rejection(self):
        for patch in (dict(thermalEnd=3),dict(arm="MEDIA3"),dict(codecActual="avc"),dict(processCpuMs=-1)):
            rows = pair()
            rows[0].update(patch)
            self.assertIsNotNone(evaluate(rows,MATCH,""))
        self.assertEqual("ENGINE_ORDER_MISMATCH",evaluate(pair()[::-1],MATCH,""))

    def test_seek_and_fault_phases(self):
        rows = pair()
        for r in rows:
            r.update(httpPausePlacement="DURING_TEXTURE_OUTPUT", httpFaultMode="DURING_OUTPUT",
                     httpInterruptionAtBytes=10000,httpPacedBandwidthBps=32000,httpOriginErrors=0,
                     seekSteps=[dict(targetVerified=True,targetUs=i,firstSubmittedPtsUs=i,dispatchToSubmissionMs=1)
                                for i in (100,50)])
        self.assertIsNone(evaluate(rows,MATCH,"seek"))
        self.assertIsNone(evaluate(rows,MATCH,"httpMoving"))
        rows[1]["seekSteps"][0]["targetUs"] = 1000
        rows[1]["httpInterruptionAtBytes"] = 11001
        self.assertEqual("SEEK_TARGET_MISMATCH",evaluate(rows,MATCH,"seek"))
        self.assertEqual("UNMATCHED_READ_AHEAD",evaluate(rows,MATCH,"httpMoving"))

    def test_incomplete_player_and_synthetic_are_never_promoted(self):
        with self.assertRaises(ValueError):
            audit(dict(scope="SYNTHETIC"))
        data = audit(dict(scope="AUTHORIZED_CLEAR_REPLAY_VIDEO_AUDIO_AND_HTTP",
                          adaptiveRendition=dict(decoderTransitions="SEQUENTIAL_VIDEO_REOPEN")))
        self.assertEqual("MEDIA3",data["defaultPlayer"])
        self.assertEqual({},data["comparisons"])
        self.assertEqual("MISSING",data["continuousResize"])
        self.assertEqual("NONE",data["promotion"])

    def test_failed_audio_is_not_zero_underruns(self):
        data = faults(dict(arms=[dict(arm="RUST_NDK",nativeStatus=-33,sinkUnderruns=-1)]))["RUST_NDK"]
        self.assertEqual([-33],data["nativeFailures"])
        self.assertEqual(1,data["unmeasuredUnderruns"])
        self.assertIsNone(data["maxSkewUs"])
