#!/usr/bin/env python3
"""Conservative Plan J phone-log audit, not a physical acceptance decision.

Supply all rotated app log files from one capture. Never treats missing,
unqualified, fallback or different workload observations as a winner.
"""
import argparse
from collections import defaultdict
import hashlib
import json
import math
import re
from pathlib import Path

TOKEN = re.compile(r"\b(captureId|uptimeMs|generation|requested|canonical|status|scope|inactive|feeds|requestedFeeds|decoder|requestedDecoder|requestedQuality|softwareDrm|layout|map|speed)=([^\s]+)")
SOURCES = {"ENERGY_COUNTER": "energyCounter",
           "CHARGE_VOLTAGE_ESTIMATE": "chargeVoltageEstimate",
           "CURRENT_INTEGRATION_ESTIMATE": "currentIntegrationEstimate"}


def audit(lines, minimum_ms=120000):
    samples, summaries, scenes = defaultdict(list), defaultdict(list), defaultdict(list)
    errors = []
    for line in lines:
        try:
            for kind, target in (("SAMPLE", samples), ("SUMMARY", summaries)):
                marker = "PLAN_J_BATTERY_" + kind + " "
                if marker in line:
                    row = json.loads(line.split(marker, 1)[1].strip())
                    if row["schema"] != 1:
                        raise ValueError("unknown battery schema")
                    target[row["captureId"]].append(row)
            if "PLAN_J_SCENE " in line:
                part = line.split("PLAN_J_SCENE ", 1)[1]
                fields = dict(TOKEN.findall(part))
                if "captureId" in fields and "uptimeMs" in fields:
                    # The vector/effective text is retained exactly, separately.
                    fields["raw"] = part.split(" captureId=", 1)[0]
                    scenes[fields["captureId"]].append(fields)
        except (ValueError, KeyError, TypeError) as exc:
            errors.append(str(exc))
    result = []
    for cid in sorted(set(samples) | set(summaries) | set(scenes)):
        raw = sorted(samples[cid], key=lambda x: x["index"])
        proof = sorted(scenes[cid], key=lambda x: int(x["uptimeMs"]))
        issues = []
        if len(summaries[cid]) != 1:
            issues.append("MISSING_OR_DUPLICATE_SEAL")
        seal = summaries[cid][0] if len(summaries[cid]) == 1 else {}
        if len(raw) < 2 or [r["index"] for r in raw] != list(range(len(raw))):
            issues.append("MISSING_OR_DUPLICATE_SAMPLES")
        if seal.get("sampleCount") != len(raw):
            issues.append("SAMPLE_COUNT_MISMATCH")
        duration = raw[-1]["elapsedMs"] - raw[0]["elapsedMs"] if raw else 0
        if duration < minimum_ms or seal.get("durationMs") != duration:
            issues.append("SHORT_OR_MISMATCHED_DURATION")
        if any(not 0 < b["elapsedMs"] - a["elapsedMs"] <= 6000
               for a, b in zip(raw, raw[1:])):
            issues.append("BATTERY_SAMPLE_GAP")
        if any(r.get("plugged") != 0 or r.get("batteryStatus") != 3 for r in raw):
            issues.append("NOT_CONTINUOUS_DISCHARGE")
        if not seal.get("sealed") or seal.get("dropped") != 0 or seal.get("status") != "QUALIFIED_GAUGE_WINDOW":
            issues.append("UNQUALIFIED_GAUGE")
        source = seal.get("selectedSource")
        method = seal.get(SOURCES.get(source, ""), {})
        energy = seal.get("selectedMWh")
        if (not isinstance(energy, (int, float)) or not math.isfinite(energy) or energy <= 0
                or method.get("reason") != "QUALIFIED" or method.get("unit") != "mWh"
                or method.get("validMs") != duration or method.get("value") != energy):
            issues.append("INVALID_ENERGY_METHOD")
        if duration > 0 and isinstance(energy, (int, float)):
            power = seal.get("averageMW")
            if not isinstance(power, (int, float)) or not math.isclose(power, energy * 3600000 / duration, rel_tol=1e-6):
                issues.append("POWER_UNIT_MISMATCH")
        inside = [p for p in proof if raw and raw[0]["elapsedMs"] <= int(p["uptimeMs"]) <= raw[-1]["elapsedMs"]]
        if (not inside or int(inside[0]["uptimeMs"]) - raw[0]["elapsedMs"] > 3000
                or raw[-1]["elapsedMs"] - int(inside[-1]["uptimeMs"]) > 3000
                or any(not 0 < int(b["uptimeMs"]) - int(a["uptimeMs"]) <= 3000
                       for a, b in zip(inside, inside[1:]))):
            issues.append("SCENE_COVERAGE_GAP")
        if any(p.get("status") not in ("ORIGINAL", "ACTIVATED", "NO_ACTIVE_HUD")
               or p.get("inactive") == "true" for p in inside):
            issues.append("RENDERER_NOT_ACTIVATED")
        if inside and len({p["raw"] for p in inside}) != 1:
            issues.append("SCENE_OR_WORKLOAD_CHANGED")
        if any(p.get("speed") not in ("1", "1.0") or p.get("feeds") not in tuple(map(str, range(1, 9)))
               for p in inside):
            issues.append("INVALID_PLAYBACK_WORKLOAD")
        result.append({"captureId": cid, "status": "GAUGE_AND_SCENE_SCREEN_ONLY" if not issues else "INCONCLUSIVE",
                       "issues": issues, "scene": inside[0] if inside else None,
                       "battery": seal, "rawSampleCount": len(raw)})
    return {"schema": 1, "parseErrors": errors, "captures": result,
            "qualification": "NO_WINNER; requires matching APK, actual qualities, physical identity, performance and independent blocks"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs", nargs="+", type=Path)
    parser.add_argument("--minimum-ms", type=int, default=120000)
    args = parser.parse_args()
    def lines():
        for path in args.logs:
            with path.open(encoding="utf-8", errors="replace") as stream:
                yield from stream
    output = audit(lines(), args.minimum_ms)
    output["files"] = [{"file": p.name, "sha256": hashlib.sha256(p.read_bytes()).hexdigest()} for p in args.logs]
    print(json.dumps(output, indent=2, allow_nan=False))
    return 0 if output["captures"] and not output["parseErrors"] and all(
        c["status"] == "GAUGE_AND_SCENE_SCREEN_ONLY" for c in output["captures"]) else 2


if __name__ == "__main__":
    raise SystemExit(main())
