import unittest
from plan_j_playback_coverage import audit
from plan_j_compare import NAMED,CUSTOM
class PlaybackCoverageTest(unittest.TestCase):
    def fixture(self):
        rows=[]
        for i,(p,c) in enumerate([(p,"named") for p in NAMED]+[("J-MOB-07",v) for v in CUSTOM]):
            for scope in ("OFF","map","tower","map+tower"):
                outcome="CAPABILITY_FALLBACK" if scope=="tower" and i==3 else "ACTIVE_OR_OFF"
                rows.append(f"PLAN_J_PLAYBACK_CASE feeds=8 index={i} profile={p} customCase={c} scope={scope} outcome={outcome} fixtureSha256={'a'*64} qualification=CLEAR_ACTUAL_DECODER_NOT_PHYSICAL")
        rows.append(f"PLAN_J_PLAYBACK_MATRIX_COMPLETE feeds=8 cases={len(rows)} fixtureSha256={'a'*64} decoderOwners=1")
        return rows
    def test_all_cases_retained_and_fallback_not_active(self):
        x=audit(8,self.fixture())
        self.assertEqual(x["cases"],4*(len(NAMED)+len(CUSTOM)))
        self.assertEqual(x["activatedOrOff"],x["cases"]-1)
        self.assertEqual(len(x["fallbacks"]),1)
    def test_missing_duplicate_and_wrong_vector_rejected(self):
        rows=self.fixture()
        for bad in (rows[1:],rows+[rows[0]], [rows[0].replace("profile=J-MOB-00","profile=J-MOB-01")]+rows[1:]):
            with self.assertRaises(ValueError):audit(8,bad)
