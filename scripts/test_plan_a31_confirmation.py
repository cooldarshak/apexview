import unittest
from plan_a31_confirmation import estimate, paired_metrics


def capture(cpu):
    return dict(cadenceStable=True, actualOwnerVerified=True, observerNoisePoints=1.5, samples=[
        dict(processCpuMs=i*cpu, elapsedMs=i*60000, thermalStatus=1, pssKiB=409600,
             batteryPlugged=0, energyNwh=8000000-i*50000) for i in range(3)])


class Confirmation(unittest.TestCase):
    def test_power_units_and_missing_energy(self):
        a, b = capture(60000), capture(48000)
        result = paired_metrics(a, b)
        self.assertAlmostEqual(-20, result["cpuRelativePct"])
        self.assertEqual(400, result["control"]["peakPssMiB"])
        self.assertEqual(3, result["candidate"]["meanDeviceMw"])
        a["samples"][1]["batteryPlugged"] = 1
        self.assertIsNone(paired_metrics(a, b)["powerDeltaMw"])

    def test_drift_thermal_and_timing(self):
        a, b = capture(60000), capture(48000)
        for key, value, reason in [("thermalStatus", 2, "THERMAL_DRIFT"), ("thermalStatus", 3, "THERMAL_STRESS_OR_UNKNOWN"),
                                   ("processCpuMs", 9999999, "COUNTER_RESET"), ("elapsedMs", 59000, "SAMPLING_MISMATCH")]:
            b = capture(48000)
            b["samples"][1][key] = value
            self.assertEqual(reason, paired_metrics(a, b)["reason"])

    def test_both_orders_needed_and_bootstrap_repeatable(self):
        rows = [dict(order=order, x=delta) for order in ("AB","BA") for delta in (-10,-11,-12)]
        self.assertNotIn("median", estimate(rows[:-1], "x"))
        self.assertEqual(estimate(rows, "x"), estimate(rows, "x"))
        self.assertEqual(-11, estimate(rows, "x")["median"])
        rows[-1]["x"] = None
        self.assertNotIn("median", estimate(rows, "x"))

    def test_attached_signed_scope_requires_all_six_pairs_and_unique_raw_artifacts(self):
        import json
        import tempfile
        from pathlib import Path
        from plan_a2_physical_campaign import seal
        from plan_a2_qualification import digest
        from plan_a31_confirmation import analyze

        campaign = seal(dict(appSourceSha="a"*40, apkSha256="b"*64),
                        dict(appSourceSha="c"*40, apkSha256="d"*64), 11, 6)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            receipts = []
            for i, entry in enumerate(campaign["schedule"][:12]):
                file = root / f"sample-{i}-a31-metrics.json"
                row = dict(entry, **campaign[entry["arm"].lower()], scopeSha256="e"*64,
                           outcome="OBSERVED", captureOrdinal=i, physicalDeviceTag="test-phone",
                           bootEpochTag="boot", startMonotonicNs=i*121_000_000_000,
                           endMonotonicNs=i*121_000_000_000+120_000_000_000)
                file.write_text(json.dumps({**row, **capture(60000 if entry["arm"] == "CONTROL" else 48000)}))
                receipts.append(dict(row, artifacts={file.name: digest(file)}))
            report = analyze(campaign, receipts, root)
            cell = receipts[0]["cell"]
            self.assertTrue(report["steadyCells"][cell]["cpuResourceThresholds"])
            self.assertEqual("PENDING", report["physicalAcceptance"])
            partial = analyze(campaign, receipts[:-1], root)
            self.assertFalse(partial["steadyCells"][cell]["cpuResourceThresholds"])
            file.write_text("{}")
            with self.assertRaises(ValueError):
                analyze(campaign, receipts, root)
