#!/usr/bin/env python3
"""Conservative Plan SF focused-report gate. Internal observations are not physical pixels.

Exit 0 only for the internal correctness sweep; release acceptance is deliberately
separate and requires physical device/trace evidence which this JSON cannot prove.
"""
from __future__ import annotations

import argparse
import json
import re
from pathlib import Path


def evaluate(report: dict) -> dict:
    failures: list[str] = []
    unverified: list[str] = []
    if report.get("kind") != "REAL_PROGRESSIVE_PLAYBACK_SUITE" or report.get("schema", 0) < 4:
        unverified.append("report lacks current focused-suite evidence schema")
    if report.get("result") != "COMPLETE":
        failures.append("suite did not complete")
    if report.get("restoredOriginalSelectionAndVisualMode") is not True:
        failures.append("original selection or visuals not restored")
    if not isinstance(report.get("sourceSha"), str) or not re.fullmatch(r"[0-9a-f]{40}", report["sourceSha"]):
        unverified.append("source identity unavailable")
    network = report.get("networkCumulative", {})
    native_fallbacks = network.get("nativeFallbacks")
    if native_fallbacks != 0:
        (failures if isinstance(native_fallbacks, int) and native_fallbacks > 0 else unverified).append(
            "native fallback absence not established")
    actions = report.get("actions", [])
    expected = {
        f"TRANSITION_{a}_TO_{b}"
        for a in range(1, 9) for b in range(1, 9) if a != b
    }
    completed = set()
    for action in actions:
        name = action.get("action", "UNKNOWN")
        if action.get("actionReadinessVerdict") == "FAIL" or action.get("geometryVerdict") == "FAIL":
            failures.append(f"{name}: readiness or geometry failed")
        if name in expected:
            if name in completed:
                failures.append(f"{name}: duplicate directed transition")
            if action.get("actionReadinessVerdict") == "PASS" and action.get("geometryVerdict") == "PASS":
                completed.add(name)
            else:
                unverified.append(f"{name}: missing readiness or geometry proof")
    if expected - completed:
        unverified.append(f"{len(expected-completed)}/56 directed transitions lack internal proof")
    required_equal = ({f"EQUAL_COUNT_{kind}_{n}" for n in range(2, 9) for kind in ("REPLACE", "RESTORE")}
                      | {f"QUALITY_{kind}_{n}" for n in range(1, 9) for kind in ("CHANGE", "RESTORE")})
    equal_passed = set()
    for name in sorted(required_equal):
        matches = [a for a in actions if a.get("action") == name]
        if len(matches) == 1 and matches[0].get("actionReadinessVerdict") == "PASS" and matches[0].get("geometryVerdict") == "PASS":
            equal_passed.add(name)
        elif len(matches) > 1:
            failures.append(f"{name}: duplicate equal-count action")
        else:
            unverified.append(f"{name}: missing equal-count readiness or geometry proof")
    cells = report.get("cells", [])
    for count in (1,4,8):
        relevant = [c for c in cells if c.get("feeds") == count]
        if len(relevant) != 1 or relevant[0].get("result") != "OBSERVED" or relevant[0].get("geometryVerdict") != "PASS":
            unverified.append(f"{count}-feed steady window missing or unqualified")
    evidence = report.get("progressiveEvidence", {})
    if evidence.get("renderBeforeParent", 0) <= 0:
        unverified.append("no qualified Media3 render callback before upstream parent receipt")
    fault = evidence.get("fault", {})
    if not all(fault.get(key) is True for key in ("thrown", "earlyRead", "retryVerified")):
        unverified.append("controlled interruption with exact early-read retry not established")
    if report.get("networkRouteStable") is not True:
        (failures if report.get("networkRouteStable") is False else unverified).append(
            "exact default-network continuity not established")
    if report.get("networkAtStart") != report.get("networkAtEnd"):
        failures.append("network transport or validation changed")
    if (report.get("networkAtStart") or {}).get("validated") is not True:
        unverified.append("network validation unavailable")
    return {
        "internalCorrectness": "FAIL" if failures else "UNVERIFIED" if unverified else "PASS",
        "directedTransitionsWithInternalProof": len(completed),
        "directedTransitionsRequired": len(expected),
        "equalCountActionsWithInternalProof": len(equal_passed),
        "equalCountActionsRequired": len(required_equal),
        "failures": failures,
        "unverified": unverified,
        "physicalAcceptance": "UNVERIFIED_REQUIRES_DEVICE_TRACE_AND_VISUAL_EVIDENCE",
        "releaseQualified": False,
    }


def metric_comparison(baseline: dict, candidate: dict) -> dict:
    """Report paired deltas, not a physical-performance or release verdict."""
    keys = ("device", "tv", "profile", "contentId", "matchedConfiguration",
            "layout", "mapMode", "tower", "windowMs", "networkAtStart")
    mismatch = [key for key in keys if key not in baseline or key not in candidate
                or baseline[key] is None or baseline[key] != candidate[key]]
    if mismatch:
        return {"status": "UNVERIFIED_WORKLOAD_MISMATCH", "fields": mismatch}
    if baseline.get("result") != "COMPLETE" or candidate.get("result") != "COMPLETE":
        return {"status": "UNVERIFIED_INCOMPLETE_RUN"}
    # A matched declaration cannot establish unchanged Wi-Fi/cellular conditions,
    # thermal state, rendition, or actual screen presentation.
    metrics = []
    def valid(value):
        return isinstance(value, (int, float)) and not isinstance(value, bool) and value >= 0

    def delta(first, last):
        return last-first if valid(first) and valid(last) and last >= first else None

    def compare(name, old, new, **identity):
        if valid(old) and valid(new):
            metrics.append({**identity, "metric": name, "baseline": old, "candidate": new,
                            "delta": new-old, "deltaPercent": 100*(new-old)/old if old else None})

    def cell_stats(cell):
        samples = cell.get("systemSamples", [])
        pss = [s["pssKiB"] for s in samples if valid(s.get("pssKiB")) and s["pssKiB"] > 0]
        graphics = [s["deviceEvidence"]["graphicsPssKiB"] for s in samples
                    if valid(s.get("deviceEvidence", {}).get("graphicsPssKiB"))]
        thermal = [s["thermalStatus"] for s in samples if valid(s.get("thermalStatus"))]
        result = {"cpuMs": cell.get("cpuMs"), "peakPssKiB": max(pss, default=None),
                  "peakGraphicsPssKiB": max(graphics, default=None),
                  "peakThermalStatus": max(thermal, default=None),
                  "advancedMs": cell.get("advancedMs"), "renderedBuffers": cell.get("renderedBuffers")}
        if len(samples) >= 2:
            first = samples[0].get("deviceEvidence", {}).get("artCumulative", {})
            last = samples[-1].get("deviceEvidence", {}).get("artCumulative", {})
            for key in ("gc-count", "gc-time", "bytes-allocated", "bytes-freed",
                        "blocking-gc-count", "blocking-gc-time"):
                result["artDelta."+key] = delta(first.get(key),last.get(key))
            result["pssEndMinusStartKiB"] = (samples[-1]["pssKiB"]-samples[0]["pssKiB"]
                if valid(samples[-1].get("pssKiB")) and valid(samples[0].get("pssKiB")) else None)
        start, end = cell.get("start", {}), cell.get("end", {})
        result["codecDroppedBuffers"] = delta(start.get("localDroppedBuffers"),end.get("localDroppedBuffers"))
        overlay = cell.get("overlayWork", {})
        windows = overlay.get("windowFrameMetrics", [])
        if windows and overlay.get("omittedFrameReports", 0) == 0:
            result["appWindowFrozen700ms"] = sum(w.get("frozen700ms",0) for w in windows)
            maximum = [w["frameDuration"]["maxMs"] for w in windows
                       if valid(w.get("frameDuration",{}).get("maxMs"))]
            result["appWindowMaxFrameMs"] = max(maximum,default=None)
        return result

    for count in (1,4,8):
        a = next((c for c in baseline.get("cells", []) if c.get("feeds") == count), None)
        b = next((c for c in candidate.get("cells", []) if c.get("feeds") == count), None)
        if not a or not b or a.get("result") != "OBSERVED" or b.get("result") != "OBSERVED":
            continue
        sa, sb = cell_stats(a), cell_stats(b)
        for name, old in sa.items():
            compare(name,old,sb.get(name),feeds=count)
    def action_map(report):
        all_actions = report.get("actions", [])
        return {a["action"]: a for a in all_actions if a.get("action") and
                a.get("actionReadinessVerdict") == "PASS" and
                sum(b.get("action")==a["action"] for b in all_actions) == 1}
    old_actions,new_actions=action_map(baseline),action_map(candidate)
    for name in sorted(old_actions.keys() & new_actions.keys()):
        for key in ("elapsedMs", "newCodecCallbackLatencyMs", "seekDispatchToObservationMs",
                    "intentToObservedEglPresentationMs"):
            compare(key,old_actions[name].get(key),new_actions[name].get(key),action=name)
    return {"status": "DECLARED_WORKLOAD_MATCH_NOT_PHYSICAL_QUALIFICATION", "metrics": metrics}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--baseline", type=Path)
    args = parser.parse_args()
    candidate = json.loads(args.candidate.read_text())
    result = evaluate(candidate)
    if args.baseline:
        result["comparison"] = metric_comparison(json.loads(args.baseline.read_text()), candidate)
    print(json.dumps(result, indent=2))
    return 0 if result["internalCorrectness"] == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
