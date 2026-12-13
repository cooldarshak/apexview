from pathlib import Path
import tempfile
import unittest
from plan_a31_parity import inventory, review, digest


class Parity(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.source, self.apk = "a"*40, "b"*64

    def sample(self, i, outcome="OBSERVED"):
        f = self.root/f"{i}.log"
        f.write_text(f"fixture {i}")
        return dict(case="S22_ULTRA/single-8", outcome=outcome, reason="fixture",
                    appSourceSha=self.source, apkSha256=self.apk, physicalDeviceTag="device",
                    artifact=f.name, sha256=digest(f))

    def check(self, *records):
        return review(records,self.root,self.source,self.apk)

    def test_no_credit_for_phone_on_tv_or_for_last_failure(self):
        self.assertEqual(len(inventory()), len(set(inventory())))
        first = self.sample(0)
        report = self.check(first)
        self.assertIn("TCL_G09/single-8",report["remaining"])
        self.assertIn("FOLDABLE/fold-unfold",report["remaining"])
        self.assertNotIn(first["case"],report["remaining"])
        again = self.check(first,self.sample(1,"FAILED"))
        self.assertIn(first["case"],again["remaining"])
        self.assertEqual(["OBSERVED","FAILED"],again["history"][first["case"]])
        self.assertEqual("PENDING",again["physicalAcceptance"])

    def test_device_substitution_stale_duplicate_and_missing_artifacts(self):
        first, other = self.sample(0), self.sample(1)
        for record in (first,dict(other,case="TCL_G09/remote-focus"),dict(other,appSourceSha="e"*40),
                       dict(other,apkSha256="f"*64),dict(other,artifact="missing")):
            with self.assertRaises(ValueError):
                self.check(first,record)
