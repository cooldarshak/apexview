#!/usr/bin/env python3
"""Compare device metrics from already sealed A2 physical campaign receipts."""
import argparse
from collections import Counter, defaultdict
import json
from pathlib import Path
import random
from statistics import median

from plan_a2_physical_campaign import review
from plan_a31_evidence import number


def paired_metrics(control, candidate):
    """Require observed stable conditions and matching independent captures."""
    controls = []
    for record in (control, candidate):
        rows = record.get("samples", [])
        if len(rows) < 3 or not all(number(r.get("elapsedMs")) for r in rows):
            return {"reason": "INSUFFICIENT_SAMPLES"}
        times = [r["elapsedMs"] for r in rows]
        if times[0] != 0 or times[-1] < 60000 or any(b <= a for a, b in zip(times, times[1:])):
            return {"reason": "INVALID_WINDOW"}
        if not all(number(r.get("thermalStatus")) and r["thermalStatus"] < 3 for r in rows):
            return {"reason": "THERMAL_STRESS_OR_UNKNOWN"}
        if any(not number(r.get("processCpuMs")) or not number(r.get("pssKiB")) or not r["pssKiB"]
               for r in rows):
            return {"reason": "INVALID_METRIC"}
        if any(b["processCpuMs"] < a["processCpuMs"] for a, b in zip(rows, rows[1:])):
            return {"reason": "COUNTER_RESET"}
        if record.get("cadenceStable") is not True or record.get("actualOwnerVerified") is not True:
            return {"reason": "CADENCE_OR_OWNER_UNKNOWN"}
        noise = record.get("observerNoisePoints")
        if not number(noise):
            return {"reason": "MISSING_AA_NOISE"}
        joules = [r.get("energyNwh") for r in rows]
        discharge = all(number(v) for v in joules) and all(r.get("batteryPlugged") == 0 for r in rows) and all(
            a >= b for a, b in zip(joules, joules[1:])) and joules[0] > joules[-1]
        cpu = rows[-1]["processCpuMs"] - rows[0]["processCpuMs"]
        controls.append(dict(cpuMs=cpu, wallMs=times[-1], cpuPct=100*cpu/times[-1],
                             medianPssMiB=median(r["pssKiB"] for r in rows)/1024,
                             peakPssMiB=max(r["pssKiB"] for r in rows)/1024,
                             meanDeviceMw=(joules[0]-joules[-1])*3.6/times[-1] if discharge else None,
                             thermal=[r["thermalStatus"] for r in rows], noise=noise))
    a, b = controls
    if [s["elapsedMs"] for s in control["samples"]] != [s["elapsedMs"] for s in candidate["samples"]]:
        return {"reason": "SAMPLING_MISMATCH"}
    if len(set(a["thermal"] + b["thermal"])) != 1:
        return {"reason": "THERMAL_DRIFT"}
    if not a["cpuPct"] or not b["cpuPct"]:
        return {"reason": "EMPTY_CPU"}
    return {"control": a, "candidate": b,
            "cpuPoints": b["cpuPct"] - a["cpuPct"],
            "cpuRelativePct": 100*(b["cpuPct"]/a["cpuPct"]-1),
            "peakPssRelativePct": 100*(b["peakPssMiB"]/a["peakPssMiB"]-1),
            "powerDeltaMw": None if None in (a["meanDeviceMw"], b["meanDeviceMw"])
                            else b["meanDeviceMw"]-a["meanDeviceMw"]}


def estimate(rows, key):
    # Stratify by order so bootstrapping does not resample AB as BA.
    rng = random.Random(3101)
    by_order = [[r[key] for r in rows if r["order"] == order and r[key] is not None]
                for order in ("AB", "BA")]
    if min(map(len, by_order)) < 3:
        return {"counts": list(map(len, by_order)), "status": "INSUFFICIENT_BALANCED_PAIRS"}
    values = sum(by_order, [])
    centre = median(values)
    draws = sorted(median(sum((rng.choices(group, k=len(group)) for group in by_order), []))
                   for _ in range(2000))
    return {"n": len(values), "median": centre,
            "mad": median(abs(x-centre) for x in values), "bootstrap95": [draws[49], draws[1949]]}


def analyze(seal, receipts, root):
    checked = review(seal, receipts, root)
    indexed = {(r["cell"], r["pair"], r["arm"]): r for r in receipts}
    cells = {cell["id"]: cell for cell in seal["inventory"] if cell["kind"] == "STEADY"}
    rejected = Counter()
    valid = defaultdict(list)
    for pair in checked["pairs"]:
        cell, index = pair["cell"], pair["pair"]
        if cell not in cells:
            continue
        if pair["status"] != "RAW_CAPTURE_PAIR_READY_FOR_INDEPENDENT_REVIEW":
            rejected[pair["status"]] += 1
            continue
        arms = [indexed[cell, index, name] for name in ("CONTROL", "CANDIDATE")]
        metrics = []
        for arm in arms:
            paths = [root / path for path in arm["artifacts"] if path.endswith("-a31-metrics.json")]
            if len(paths) != 1:
                break
            record = json.loads(paths[0].read_text())
            if any(record.get(key) != arm[key] for key in ("cell", "pair", "arm", "scopeSha256", "apkSha256",
                    "startMonotonicNs", "endMonotonicNs", "physicalDeviceTag", "bootEpochTag")):
                break
            duration = (arm["endMonotonicNs"] - arm["startMonotonicNs"]) / 1e6
            series = record.get("samples") or []
            if not series or series[-1].get("elapsedMs") != duration:
                break
            metrics.append(record)
        if len(metrics) != 2:
            rejected["MISSING_OR_MISMATCHED_METRIC_ARTIFACT"] += 1
            continue
        pair_result = paired_metrics(*metrics)
        if "reason" in pair_result:
            rejected[pair_result["reason"]] += 1
            continue
        pair_result.update(pair=index, order="AB" if arms[0]["captureOrdinal"] < arms[1]["captureOrdinal"] else "BA")
        valid[cell].append(pair_result)
    rows = {}
    for cell, trials in valid.items():
        stats = {key: estimate(trials, key) for key in
                 ("cpuPoints", "cpuRelativePct", "peakPssRelativePct", "powerDeltaMw")}
        noise = max(max(r["control"]["noise"], r["candidate"]["noise"]) for r in trials)
        cpu_clear = all("bootstrap95" in stats[k] for k in stats) and (
            stats["cpuPoints"]["bootstrap95"][1] < -noise and
            stats["cpuRelativePct"]["bootstrap95"][1] <= -10 and
            stats["peakPssRelativePct"]["bootstrap95"][1] <= 5 and
            stats["powerDeltaMw"]["bootstrap95"][1] <= 0)
        rows[cell] = {"pairs": trials, "statistics": stats, "observerNoisePoints": noise,
                      "cpuResourceThresholds": cpu_clear}
    return {"steadyCells": rows, "excludedPairs": dict(rejected), "physicalAcceptance": "PENDING",
            "promotion": "NONE", "scope": "STEADY_PAIRED_RESOURCES_ONLY"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("campaign", "receipts", "root"):
        parser.add_argument(name, type=Path)
    args = parser.parse_args()
    print(json.dumps(analyze(json.loads(args.campaign.read_text()), json.loads(args.receipts.read_text()),
                             args.root), indent=2, allow_nan=False))
