#!/usr/bin/env python3
"""Reconstruct observed runtime work, flag gaps, and keep dispatch counts separate from qualification."""
from collections import Counter
import argparse
import json
import re

from plan_a31_evidence import read


def counts(block, field):
    return Counter({k: v for k, v in (block.get(field) or {}).items() if type(v) is int and v > 0})


def arm_work(row):
    active = row.get("nativeActivation") or {}
    window = row.get("nativeActivationWindow") or {}
    campaign = counts(active, "counts")
    during = counts(window, "counts")
    metrics = counts(active, "boundaryMetrics")
    flags = []
    steady = counts(window, "metrics")
    if "metrics" in window:
        if any(steady[k] > metrics[k] for k in steady):
            flags.append("INCONSISTENT_STEADY_METRICS")
        if any(type(x) is not int or x < 0 for x in (window.get("metrics") or {}).values()):
            flags.append("INVALID_STEADY_METRIC")
    transferred = {}
    for scope, values in (("arm", metrics), ("steady", steady)):
        total = sum(values[f"HUD_{key}_UPLOAD_BYTES"] for key in ("ATLAS", "NATIVE", "STANDALONE"))
        tower = sum(values[f"TOWER_{key}_UPLOAD_BYTES"] for key in ("BASE", "SECTOR", "TYRE"))
        if tower > total:
            flags.append(scope + "_TOWER_BYTES_EXCEED_TOTAL")
        transferred[scope] = dict(uploadedBytes=total, towerSubsetBytes=tower,
                                  measured="HUD_NATIVE_UPLOAD_BYTES" in
                                  ((window.get("metrics") if scope=="steady" else active.get("boundaryMetrics")) or {}))
    ops = {}
    for scope, block in (("arm", active), ("steady", window)):
        if not block or block.get("boundaryBusyThreads") != 0 or block.get("boundaryDroppedThreadCalls") != 0:
            flags.append(scope + "_INCOMPLETE_THREAD_SNAPSHOT")
        totals = {}
        for event in block.get("boundaryThreads", []):
            op = event.get("operation")
            counters = ("calls", "accepted", "declaredInputBytes", "acceptedOutputBytes", "wallNs")
            if (not op or not all(type(event.get(k)) is int and event[k] >= 0 for k in counters)
                    or event["accepted"] > event["calls"]):
                flags.append(scope + "_INVALID_COUNTER")
                continue
            totals.setdefault(op, Counter()).update({k: event[k] for k in counters})
        ops[scope] = totals
    if any(during[k] > campaign[k] for k in during):
        flags.append("INCONSISTENT_EVENT_WINDOWS")
    pair = row.get("pair", "")
    for key in campaign:
        if "FALLBACK" in key or "REJECTED" in key:
            flags.append(key)
    if campaign["MAP_FUSED_DRAW"] and campaign["MAP_LEGACY_PACKET_DRAW"]:
        flags.append("MIXED_MAP_PATHS_REQUIRE_FRAME_ATTRIBUTION")
    if campaign["HUD_RETAINED_POSE_APPLIED"]:
        accepted = ops["arm"].get("HUD_GL_POSE_JNI", {}).get("accepted")
        if accepted != campaign["HUD_RETAINED_POSE_APPLIED"] or accepted != metrics["HUD_LEASED_POSITION_FRAMES"]:
            flags.append("DIRECT_POSE_LEASE_UNPROVEN")
    if campaign["INDEX_CANDIDATE_MISS"] and not campaign["METADATA_NATIVE_PAYLOAD_READ"]:
        flags.append("NO_PAYLOAD_REUSE_OBSERVED")
    if row.get("candidate") is True:
        required = {"A3_RUST_RETAINED_HUD_4": "HUD_RETAINED_POSE_APPLIED",
                    "A3_RUST_RETAINED_TOWER_4": "TOWER_ORDER_APPLIED",
                    "A3_FUSED_MAP_POSE_4": "MAP_FUSED_DRAW", "MAP_POSE_1": "MAP_FUSED_DRAW"}
        if pair in required and not during[required[pair]]:
            flags.append("NO_STEADY_RENDER_EVENT")
    shadow = {k:v for k,v in campaign.items() if "SHADOW" in k or k in ("ARCHIVE_GROUP_MATCH","ARCHIVE_METADATA_MATCH")}
    return dict(cell=row.get("cell"), candidate=row.get("candidate"), result=row.get("result"),
                shadowOnlyEvents=shadow, events=campaign - Counter(shadow), steadyEvents=during,
                declaredBoundaryMetrics=metrics, steadyMetrics=steady, uploads=transferred, operations=ops, findings=sorted(set(flags)),
                frameExclusiveOwnership="UNVERIFIED")


def audit(report):
    rows = [arm_work(cell) for cell in report.get("cells", [])]
    identities = [r["cell"] for r in rows]
    identified = (all(isinstance(k, str) and k for k in identities) and len(set(identities)) == len(rows)
                  and bool(rows) and report.get("artifactIdentityVerified") is True and
                  all(re.fullmatch("[0-9a-f]{%d}" % n, report.get(k) or "") for k,n in
                      (("sourceSha",40), ("apkSha256",64))))
    return dict(run=report.get("run"), identified=identified, source=report.get("sourceSha"),
                apk=report.get("apkSha256"), arms=rows, findings=Counter(k for r in rows for k in r["findings"]),
                scope="PROCESS_COUNTERS_ONLY", duplicateWorkClosure="UNVERIFIED", promotion="NONE")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("campaign")
    print(json.dumps(audit(read(parser.parse_args().campaign)), indent=2))
