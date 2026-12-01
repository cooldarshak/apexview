import unittest
from analyze_hud_candidates import compare

def row(trial,**kw):
    r=dict(proof="atlas50",scope="MAP",trial=str(trial),overlaySwaps="100",
      atlasFrames="100",atlasFallbackFrames="0",instancedFrames="0",damagedFrames="0",
      hintedFrames="0",coordinatedTicks="0",overlayDrawCalls="200",overlayUploads="20",
      cpuMs="15000",elapsedMs="60000",pssBeforeKiB="102400",pssAfterKiB="112640",
      p95Ns="20000000",gpuP95Ns="-1",videoPhase1xMs="30000",videoPhase15xMs="30000",
      videoSubmitted1x="600",videoSubmitted15x="300",videoCodecCallbacks1x="650",
      videoCodecCallbacks15x="400")
    r.update(kw)
    return r

class HudAnalysisTest(unittest.TestCase):
    def test_delta_and_explicit_unsupported(self):
        a,b=compare([row(1,atlasFrames="0"),row(2,videoSubmitted15x="330"),
                     row(3,instancedFrames="0",videoSubmitted15x="600")])
        self.assertEqual(a["delta"]["submitted_15x_per_s"],1)
        self.assertEqual(b["activation"],"NOT_ACTIVE")
        self.assertEqual(b["conclusion"],"SCREENING_ONLY_NO_ACCEPTANCE")
        self.assertIsNone(a["candidate_metrics"]["window_gpu_p95_ms"])
    def test_control_fallback_blocks_comparison(self):
        a,b=compare([row(1,atlasFrames="0"),row(2,atlasFrames="90",atlasFallbackFrames="10"),
                     row(3,instancedFrames="100")])
        self.assertEqual(a["activation"],"MIXED_ATLAS_FALLBACK")
        self.assertEqual(b["activation"],"CONTROL_NOT_FULLY_ACTIVE")
    def test_duplicate_rejected(self):
        with self.assertRaises(ValueError): compare([row(1),row(1)])
