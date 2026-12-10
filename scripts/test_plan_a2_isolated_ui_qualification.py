import unittest
from plan_a2_isolated_ui_qualification import startup_fields,meminfo_fields
class IsolatedUiTests(unittest.TestCase):
    def test_startup_and_actual_process_scope(self):
        self.assertEqual(45,startup_fields("Status: ok\nTotalTime: 45\nWaitTime: 60\n")["TotalTime"])
        report="** MEMINFO in pid 123 [app.grandvisor.a2.compose] **\nTOTAL PSS: 80100 TOTAL RSS: 140000"
        self.assertEqual(80100,meminfo_fields(report,123,"app.grandvisor.a2.compose")["pssKiB"])
        for bad in ("Status: timeout\nTotalTime: 1", "Status: ok\n"):
            with self.assertRaises(ValueError):startup_fields(bad)
        with self.assertRaises(ValueError):meminfo_fields(report,124,"app.grandvisor.a2.compose")
        with self.assertRaises(ValueError):meminfo_fields(report,123,"app.grandvisor.a2.slint")
