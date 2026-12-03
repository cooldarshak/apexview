import unittest
import tempfile
from pathlib import Path
import plan_i_functional as f
import plan_i_requirements as req
class FunctionalTests(unittest.TestCase):
    def test_missing_raw_gate_not_accepted(self):
        with tempfile.TemporaryDirectory() as temp:
            x=f.verify(Path(temp),"s","b",{},("g0critical",))
            self.assertFalse(x["complete"])
            self.assertEqual(5,len(x["errors"]))
    def test_class_gate_not_requirement_acceptance(self):
        rows=req.ledger([],functional={"HudPanelParityAndroidTest":[{"profile":"tv31-lowram","raw_sha256":"a"*64}]})
        self.assertEqual("PARTIAL_EXACT_CLASS_EVIDENCE",rows["B972-01"]["functional_status"])
        self.assertEqual("NOT_ESTABLISHED",rows["B972-01"]["acceptance"])
        self.assertEqual("SEPARATE_REQUIREMENT_GATE_NOT_ESTABLISHED_BY_THIS_REPORT",rows["B972-09"]["functional_status"])
