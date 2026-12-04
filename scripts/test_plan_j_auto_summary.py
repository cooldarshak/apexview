import unittest
from plan_j_auto_summary import audit, EXPECTED
from pathlib import Path

class AutoSummaryTest(unittest.TestCase):
    def fixture(self):
        base={"runId":"test","sourceSha":"a"*40}
        rows=[dict(base,kind="BEGIN")]
        rows.extend(dict(base,kind="STEP_END",profile=p,step=s,saved=True) for p,s in EXPECTED)
        rows.append(dict(base,kind="END"))
        return dict(base,schema=1,expectedSteps=49,status="COMPLETED",saved=49,records=rows)
    def test_exact_complete_inventory(self):
        self.assertEqual(audit(self.fixture())["saved"],49)
    def test_duplicate_and_missing_stages_rejected(self):
        row=self.fixture();row["records"].insert(2,row["records"][1])
        with self.assertRaises(ValueError):audit(row)
        row=self.fixture();row["records"].pop(2)
        with self.assertRaises(ValueError):audit(row)
    def test_partial_is_not_complete(self):
        row=self.fixture();row["records"]=row["records"][:3]+row["records"][-1:]
        row.update(status="STOPPED: User stopped",saved=2)
        self.assertEqual(audit(row)["unrecorded"],47)
    def test_skipped_profile_is_not_saved(self):
        row=self.fixture();base=row["records"][1]
        row["records"][1:8]=[dict(base,kind="PROFILE_SKIPPED",saved=False)]
        row["saved"]=42
        self.assertEqual(audit(row)["failedOrSkipped"],7)
    def test_runtime_uses_production_controls_and_not_concurrent_windows(self):
        root=Path(__file__).resolve().parents[1]/"app/src/main/java/app/apexview"
        s=(root/"PlanJAutoBenchmark.kt").read_text()
        self.assertIn("app.seekTo(target)",s)
        self.assertIn("app.settings.applyPlanJSelection(PlanJSelection(profile.id))",s)
        self.assertIn("DiagnosticLogs.planJWindowOutcome!=null&&!DiagnosticLogs.planJWindowBusy",s)
        self.assertIn("ShizukuDiagnostics.lastTraceOutcome?.mode==mode&&!ShizukuDiagnostics.operationActive",s)
        self.assertIn("app.settings.applyPlanJSelection(original)",s)
        self.assertIn("SAVED_NOT_RANKED",s)

    def test_no_preseek_baseline_and_five_minute_capture(self):
        root=Path(__file__).resolve().parents[1]/"app/src/main/java/app/apexview"
        s=(root/"PlanJAutoBenchmark.kt").read_text()
        self.assertIn("PlanJAutoSchedule.seekCommitted(before,app.benchmarkSeekDispatch,app.benchmarkSeekPending",s)
        self.assertIn("committedSeek(target)\n            val owner",s)
        self.assertIn("PlanJAutoSchedule.progressed(initial,app.castFramePositionMs,initialFrames,frames(owner))",s)
        self.assertIn('ENDURANCE("Battery / endurance",300)',(root/"PlanJAutoSchedule.kt").read_text())
        self.assertIn("setOf(0,30,120,300,600)",(root/"DiagnosticLogs.kt").read_text())
        self.assertIn("requestPlanJWindow(300)",(root/"Viewer.kt").read_text())
        self.assertIn('"ENERGY":300000',(root.parents[5]/"scripts/plan_j_compare.py").read_text())
