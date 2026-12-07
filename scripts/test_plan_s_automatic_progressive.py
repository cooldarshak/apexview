"""Dedicated automatic progressive suite, scope and isolation checks."""
import unittest
from pathlib import Path
R=Path(__file__).resolve().parents[1]/"app/src/main/java/app/apexview"
def src(p): return (R/p).read_text()
class TestAutomaticProgressive(unittest.TestCase):
    def test_real_runner_and_ui(self):
        b=src("PlanRProductionBenchmark.kt")
        for token in ('startProgressiveScenarios','runProgressiveMatrix','COLD_COMPOSITION_','COLD_SINGLE_RESTART',
                      'SEEK_FORWARD_','SEEK_BACKWARD_','REMOVE_TO_FOUR','REMOVE_TO_ONE',
                      'PlanRProductionProfile.PROGRESSIVE_NATIVE','observeScenarioWindow(',
                      'NOT_EXERCISED_NO_ELIGIBLE_PREFIX','REAL_PROGRESSIVE_PLAYBACK_SUITE'):
            self.assertIn(token,b)
        self.assertIn('PlanRProductionBenchmark.startProgressiveScenarios(app)',src('Sheets.kt'))
    def test_fault_only_after_admitted_native_prefix(self):
        capture=src('tiled/ProgressiveNetworkCapture.kt')
        self.assertIn('run.fault.claim(scope,deliveryOrdinal>0)',capture)
        self.assertIn('PlanRProduction.current===trial && isCurrent()',capture)
        self.assertIn('SocketTimeoutException("Plan S diagnostic media interruption")',capture)
        self.assertIn('progressive?.beforeRead()',src('tiled/CmafHttpReader.kt'))
        self.assertIn('if(read.recovering)diagnosticRun?.fault?.noteRetryVerified(faultScope)',src('tiled/HevcArchiveVodSession.kt'))
    def test_no_radio_or_privilege_changes(self):
        n=src('PlanSProgressiveNetwork.kt')
        for t in ('TRANSPORT_WIFI','TRANSPORT_CELLULAR','NET_CAPABILITY_VALIDATED','activeNetwork'):
            self.assertIn(t,n)
        for t in ('setWifiEnabled','setDataEnabled','bindProcessToNetwork','Runtime.getRuntime().exec','Shizuku.newProcess'):
            self.assertNotIn(t,n)
        self.assertIn('fault.disarm()',src('PlanRProductionBenchmark.kt'))
if __name__=='__main__': unittest.main()
