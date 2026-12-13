import unittest
from plan_a31_taps import audit, tap


class ManualActions(unittest.TestCase):
    def test_superseded_and_stale_never_disappear_or_imply_motion(self):
        row=dict(id=5,tapMonotonicNs=10,outcome="SUPERSEDED",requestedSources=["one","two"],
                 outputCallbacksAfter=dict(monoNs=20000000),
                 actionStages=dict(action=5,startMonotonicNs=10,spans=[
                     dict(stage="CODEC",result="COMPLETE",beginNs=10,endNs=10000000)]),
                 cameraPreparation=[dict(beginFromIntentUs=2000,elapsedUs=1000,outcome="READY")])
        self.assertEqual(7,tap(row)["preparedToCodecMs"])
        row["cameraPreparation"][0]["group"]=42
        row["cameraQueue"]=dict(group=42,armedFromTapNs=4000000,claimFromTapNs=5000000,
                                openedFromTapNs=6000000,submittedFromTapNs=9000000)
        self.assertEqual(3,tap(row)["queueMs"]["openToSubmission"])
        row["cameraQueue"]["openedFromTapNs"]=3000000
        self.assertEqual("BAD_CLOCK",tap(row)["queueIssue"])
        self.assertIsNone(tap(row)["motionMs"])
        self.assertIsNone(tap(dict(row,id=9))["codecMs"])
        self.assertIsNone(tap(dict(row,outputCallbacksAfter=dict(monoNs=9)))["codecMs"])
        duplicate=audit([row,row])
        self.assertEqual((2,0),(duplicate["total"],duplicate["withCodec"]))
        row.update(hasMovingRequestedEglEdge=True,firstMovingRequestedAtlasEglMs=13,
                   firstMovingFrameByFeed={"one":dict(tapToEglMs=11)})
        self.assertIsNone(tap(row)["motionMs"])
        row["firstMovingFrameByFeed"]["two"]=dict(tapToEglMs=14)
        self.assertEqual(14,tap(row)["motionMs"])
