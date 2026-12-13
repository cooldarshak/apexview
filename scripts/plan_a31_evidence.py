#!/usr/bin/env python3
"""Read private campaign exports without extracting logs or publishing identifiers."""
import argparse
import json
import math
import re
import statistics
import zipfile
from pathlib import Path

PAIRS = {
    "A2_1_SOURCE_TIMELINE_4", "DESCRIPTOR_ONLY_4", "DESCRIPTOR_ONLY_8",
    "ATLAS_4", "INSTANCING_4", "ROW_OFFSCREEN_4", "SELECTION_SHADOW_1",
    "MAP_POSE_1", "SCHEDULER_SHADOW_8", "SELECTION_CANDIDATE_4",
    "A3_METADATA_PAYLOAD_4", "NATIVE_LANE_4", "A3_FUSED_MAP_POSE_4",
    "A3_RUST_RETAINED_HUD_4", "A3_RUST_RETAINED_TOWER_4",
}
HUD = {"AA_FIRST", "AA_SECOND", "HUD_OFF", "MAP_ONLY", "TOWER_ONLY", "HUD_BOTH"}
MATCH = {"MATCHED_SCREENING_ONLY", "MATCHED_TRANSITION_SCREEN_ONLY"}


def read(path):
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as archive:
            if archive.namelist().count("summary.json") != 1:
                raise ValueError("Expected exactly one summary.json")
            if archive.getinfo("summary.json").file_size > 64 * 1024 * 1024:
                raise ValueError("Unexpected report size")
            return json.loads(archive.read("summary.json"))
    return json.loads(Path(path).read_bytes())


def number(x):
    return type(x) in (int, float) and math.isfinite(x) and x >= 0


def intervals(values):
    if not values:
        return {"n": 0}
    ordered = sorted(values)
    return {"n": len(values), "median": statistics.median(values),
            "p95": ordered[math.ceil(.95 * len(values)) - 1],
            "exploratory": len(values) < 20, "max": ordered[-1]}


def arm(row):
    samples = row.get("systemSamples") or []
    cpu, wall = row.get("cpuMs"), row.get("cpuObservationMs")
    pss = [s.get("pssKiB") for s in samples]
    states = [s.get("thermalStatus") for s in samples]
    energy = [s.get("energyNwh") for s in samples]
    power = len(samples) >= 2 and all(number(v) for v in energy) and all(
        (s.get("deviceEvidence") or {}).get("batteryPlugged") == 0 for s in samples
    ) and all(before >= after for before, after in zip(energy, energy[1:]))
    activation = row.get("nativeActivation") or {}
    events = {k: v for k, v in (activation.get("counts") or {}).items() if number(v) and v}
    metrics = activation.get("boundaryMetrics") or {}
    return {
        "result": row.get("result"), "cpuMs": cpu, "wallMs": wall,
        "cpuPct": round(100 * cpu / wall, 3) if number(cpu) and number(wall) and wall else None,
        "peakPssMiB": max(pss) / 1024 if pss and all(number(v) and v for v in pss) else None,
        "thermal": states, "deviceDischargeMWh": (energy[0] - energy[-1]) / 1e6 if power else None,
        "events": events, "activation": row.get("activationEvidence"),
        "fallback": sorted(k for k in events if "FALLBACK" in k or "REJECTED" in k),
        "boundary": {k: v for k, v in metrics.items() if number(v) and v},
        "windowEvents": {k: v for k, v in ((row.get("nativeActivationWindow") or {}).get("counts") or {}).items()
                         if number(v) and v},
    }


def pair_report(report, name):
    rows = [r for r in report.get("cells", []) if r.get("pair") == name]
    comparisons = [c for c in report.get("comparisons", []) if c.get("pair") == name]
    result = {"pair": name, "arms": [arm(row) for row in rows], "screen": "UNVERIFIED"}
    if len(rows) != 2 or sorted(str(r.get("candidate")) for r in rows) != ["False", "True"] or any(
            type(r.get("candidate")) is not bool for r in rows):
        result["reason"] = "MISSING_OR_DUPLICATE_ARMS"
        return result
    result["order"] = "BA" if rows[0]["candidate"] else "AB"
    a, b = sorted(zip(rows, result["arms"]), key=lambda item: item[0]["candidate"])
    control, candidate = a[1], b[1]
    if len(comparisons) != 1 or comparisons[0].get("status") not in MATCH:
        result["reason"] = comparisons[0].get("qualificationReason") if len(comparisons) == 1 else "MISSING_COMPARISON"
    elif report.get("networkRouteStable") is not True or report.get("artifactIdentityVerified") is not True:
        result["reason"] = "IDENTITY_OR_NETWORK"
    elif any(v["result"] != "OBSERVED" or v["cpuPct"] is None or v["wallMs"] < 12000
             for v in (control, candidate)):
        result["reason"] = "WINDOW_INCOMPLETE"
    elif any(v["fallback"] for v in (control, candidate)):
        result["reason"] = "FALLBACK_OBSERVED"
    elif (any(len(v["thermal"]) < 2 for v in (control, candidate)) or
          len(set(control["thermal"] + candidate["thermal"])) != 1 or
          control["thermal"][0] not in (0, 1, 2)):
        result["reason"] = "THERMAL_STRESS_DRIFT_OR_UNKNOWN"
    elif comparisons[0]["status"] == "MATCHED_TRANSITION_SCREEN_ONLY":
        # The timeline test measures a change, never steady-state CPU.
        deltas = [comparisons[0].get(k) for k in ("selectionTransitionElapsedDeltaMs",
                                                 "selectionTransitionCpuDeltaMs")]
        if name == "A2_1_SOURCE_TIMELINE_4" and all(type(v) is int for v in deltas):
            result.update(screen="TRANSITION_ONLY", transitionElapsedDeltaMs=deltas[0],
                          transitionCpuDeltaMs=deltas[1])
        else:
            result["reason"] = "INVALID_TRANSITION"
    elif name == "A2_1_SOURCE_TIMELINE_4":
        result["reason"] = "TIMELINE_REQUIRES_TRANSITION"
    else:
        result["screen"] = "PAIRED_SCREEN_ONLY"
        for key, label in (("cpuPct", "cpuDeltaPoints"), ("peakPssMiB", "peakPssDeltaMiB"),
                           ("deviceDischargeMWh", "deviceDischargeDeltaMWh")):
            if all(v[key] is not None for v in (control, candidate)):
                result[label] = round(candidate[key] - control[key], 4)
    return result


def audit(report):
    pairs = [pair_report(report, name) for name in sorted(PAIRS)]
    continuity = report.get("continuity", [])
    hud = report.get("baselineWindows", [])
    geometry = report.get("mapGeometry") or {}
    receipt = report.get("terminalArchiveReceipt") or {}
    successful = [r["pair"] for r in pairs if r["screen"] == "PAIRED_SCREEN_ONLY"]
    transitions = [r["pair"] for r in pairs if r["screen"] == "TRANSITION_ONLY"]
    hooks, rounds = [], set()
    for action in report.get("actions", []):
        match = re.fullmatch(r"A22_CONTINUITY_([0-5])_TO_([1-8])", action.get("action", ""))
        if not match:
            continue
        ordinal, count = map(int, match.groups())
        rounds.add(ordinal)
        evidence = (action.get("motionEvidence") or {}).get("eglWindowEvidence") or {}
        rows = evidence.get("windows", [])
        if (action.get("result") != "READY" or evidence.get("result") != "ADVANCING_SUBMISSIONS"
                or len(rows) != count or len({r.get("tile") for r in rows}) != count
                or not all(type(r.get("tile")) is int and number(r.get("submittedFrames"))
                           and r["submittedFrames"] >= 2 and number(r.get("firstSwapUs"))
                           and number(r.get("secondSwapUs")) and r["secondSwapUs"] >= r["firstSwapUs"]
                           for r in rows)):
            evidence = {}
        hooks.append(evidence)
    gates = {
        "fullCurrentCampaign": report.get("campaignMode") == "COMPLETE" and not report.get("originalRun"),
        "allCurrentPairs": len(successful) + len(transitions) == 15 and len(report.get("cells", [])) == 30,
        "allRounds": len(continuity) == 6 and {r.get("index") for r in continuity
                      if r.get("result") == "OBSERVED_INTERNAL_ONLY"} == set(range(6)),
        "hud": len(hud) == 6 and {r.get("name") for r in hud if r.get("result") == "OBSERVED"} == HUD,
        "geometry": geometry.get("result") == "PASS_INTERNAL_GEOMETRY" and len(geometry.get("positions", [])) == 108,
        "canvas": (report.get("adaptiveCanvasSelection") or {}).get("result") == "OBSERVED_INTERNAL_ONLY",
        "quality": (report.get("exactRenditionTransition") or {}).get("result") == "READY",
        "advancingWindows": len(rounds) == 6 and all(h.get("result") == "ADVANCING_SUBMISSIONS" for h in hooks),
        "publication": number(report.get("run")) and receipt.get("run") == report.get("run") and
            all(receipt.get(k) is True for k in ("checkpointSaved", "terminalReceiptSaved", "zipPublished",
                                                 "archiveReadbackVerified", "withinBudget")) and
            number(receipt.get("elapsedThroughZipPublicationMs")) and receipt["elapsedThroughZipPublicationMs"] <= 1200000,
        "stopped": report.get("terminalViewerSelectionCleared") is True,
    }
    return {"run": report.get("run"), "gates": gates, "pairs": pairs, "pairedScreens": len(successful),
            "steadyTargets": {key: {"cpuPct": cpu, "pssMiB": memory} for key, cpu, memory
                              in [(1, 110, 400), (4, 130, 475), (8, 130, 575)]},
            "transitionScreens": transitions,
            "openPairs": sorted(PAIRS - set(successful) - set(transitions)), "physical": "REQUIRES_INDEPENDENT_WITNESS",
            "promotion": "NONE", "addedWindowFirstSwapUs": intervals([
                w["firstSwapUs"] for h in hooks for w in h.get("windows", [])
                if w.get("retained") is False and number(w.get("firstSwapUs"))])}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("campaign", help="GrandVisor campaign ZIP or summary JSON")
    parser.add_argument("--receipt", help="Independent publication receipt for the same run")
    args = parser.parse_args()
    source = read(args.campaign)
    if args.receipt:
        source["terminalArchiveReceipt"] = read(args.receipt)
    print(json.dumps(audit(source), indent=2, allow_nan=False))
