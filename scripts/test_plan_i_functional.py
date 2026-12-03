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

    def test_junit_individual_case_status_and_duplicate_rejection(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp)
            xml='<testsuite><testcase classname="app.apexview.MapTest" name="works"/><testcase classname="app.apexview.MapTest" name="skip"><skipped/></testcase></testsuite>'
            (root/"TEST-Map.xml").write_text(xml)
            rows=f.unit_classes(root,{"run":123})["MapTest"]
            self.assertEqual(["PASS","SKIPPED"],[r["status"] for r in rows])
            self.assertEqual(123,rows[0]["origin"]["run"])
            (root/"TEST-Duplicate.xml").write_text(xml)
            with self.assertRaises(ValueError):f.unit_classes(root,{})
