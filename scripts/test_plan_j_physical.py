import json
import unittest
from plan_j_physical import audit


class PhysicalLogTest(unittest.TestCase):
    def fixture(self, fallback=False, missing=False):
        lines = []
        for i, t in enumerate(range(0, 120001, 2000)):
            if missing and i == 3:
                continue
            lines.append("PLAN_J_BATTERY_SAMPLE " + json.dumps(dict(
                schema=1, captureId="run", index=i, elapsedMs=t, plugged=0, batteryStatus=3)))
        for t in range(0, 120001, 1000):
            status = "FALLBACK_OR_INCONCLUSIVE" if fallback and t == 60000 else "ACTIVATED"
            lines.append(f"PLAN_J_SCENE generation=1 requested=J-MOB-02 status={status} scope=map feeds=1 speed=1.0 captureId=run uptimeMs={t}")
        lines.append("PLAN_J_BATTERY_SUMMARY " + json.dumps(dict(
            schema=1, captureId="run", durationMs=120000, sampleCount=61, sealed=True,
            dropped=0, status="QUALIFIED_GAUGE_WINDOW", selectedSource="ENERGY_COUNTER",
            selectedMWh=100.0, averageMW=3000.0,
            energyCounter=dict(value=100.0, unit="mWh", validMs=120000, reason="QUALIFIED"))))
        return lines

    def test_good_is_screen_only(self):
        self.assertEqual(audit(self.fixture())["captures"][0]["status"], "GAUGE_AND_SCENE_SCREEN_ONLY")

    def test_fallback_rejected(self):
        self.assertIn("RENDERER_NOT_ACTIVATED", audit(self.fixture(fallback=True))["captures"][0]["issues"])

    def test_missing_sample_rejected(self):
        self.assertIn("MISSING_OR_DUPLICATE_SAMPLES", audit(self.fixture(missing=True))["captures"][0]["issues"])

    def test_no_seal_rejected(self):
        self.assertIn("MISSING_OR_DUPLICATE_SEAL", audit(self.fixture()[:-1])["captures"][0]["issues"])


if __name__ == "__main__":
    unittest.main()
