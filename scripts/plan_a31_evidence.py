#!/usr/bin/env python3
"""Read private campaign exports without extracting logs or publishing identifiers."""
import argparse
import hashlib
import json
from itertools import product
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


def process_inventory(samples):
    """Visible processes at sample times. No inference about workers between samples."""
    if len(samples) < 2:
        return {"status": "INSUFFICIENT_SAMPLES"}
    start = previous = None
    first_time = previous_time = rate = None
    peak = 0
    costs = []
    for s in samples:
        details = s.get("deviceEvidence") or {}
        if number(details.get("inventoryCollectionMs")):
            costs.append(details["inventoryCollectionMs"])
        data = details.get("processInventory") or {}
        rows = data.get("processes") or []
        hz = data.get("ticksPerSecond")
        now = s.get("elapsedMs")
        if not rows or type(hz) is not int or hz <= 0 or not number(now):
            return {"status": "UNAVAILABLE"}
        if rate is not None and (rate != hz or now <= previous_time):
            return {"status": "CLOCK_MISMATCH"}
        if (sum(r.get("self") is True for r in rows) != 1 or
                any(type(r.get("self")) is not bool or type(r.get("cpuTicks")) is not int or r["cpuTicks"] < 0
                    or any(type(r.get(k)) is not int or r[k] <= 0 for k in ("pid","startTicks")) for r in rows)
                or len({r["pid"] for r in rows}) != len(rows)):
            return {"status": "INCOMPLETE_PROCESS_COUNTERS"}
        current = {(r["pid"], r["startTicks"], r["self"]): r["cpuTicks"] for r in rows}
        if start is None:
            first_time, start, rate = now, current, hz
        elif current.keys() != previous.keys():
            return {"status": "PROCESS_SET_CHANGED"}
        elif any(t < previous[k] for k,t in current.items()):
            return {"status": "COUNTER_RESET"}
        previous_time, previous = now, current
        if peak is not None and all(number(r.get("pssKiB")) and r["pssKiB"] for r in rows):
            peak = max(peak, sum(r["pssKiB"] for r in rows)/1024)
        else:
            peak = None
    ticks = sum(previous[k] - start[k] for k in start)
    wall = previous_time - first_time
    return {"status": "SAMPLED_VISIBLE_UID_ONLY", "sampledProcesses": len(start),
            "cpuTicks": ticks, "ticksPerSecond": rate, "elapsedMs": wall,
            "cpuPct": 100_000*ticks/(wall*rate), "sampledPeakPssMiB": peak,
            "collectionMs": intervals(costs)}


def arm(row):
    samples = row.get("systemSamples") or []
    cpu, wall = row.get("cpuMs"), row.get("cpuObservationMs")
    pss = [s.get("pssKiB") for s in samples]
    states = [s.get("thermalStatus") for s in samples]
    energy = [s.get("energyNwh") for s in samples]
    power = len(samples) >= 2 and all(number(v) for v in energy) and all(
        (s.get("deviceEvidence") or {}).get("batteryPlugged") == 0 for s in samples
    ) and all(before >= after for before, after in zip(energy, energy[1:])) and energy[0] > energy[-1]
    times = [s.get("elapsedMs") for s in samples]
    valid_time = len(times) >= 2 and all(number(t) for t in times) and all(a < b for a,b in zip(times,times[1:]))
    duration = times[-1] - times[0] if valid_time else None
    thermals = [s.get("batteryTemperatureTenthsC") for s in samples]
    rise = (thermals[-1] - thermals[0])/10 if len(thermals) >= 2 and all(number(t) for t in thermals) else None
    activation = row.get("nativeActivation") or {}
    events = {k: v for k, v in (activation.get("counts") or {}).items() if number(v) and v}
    metrics = activation.get("boundaryMetrics") or {}
    return {
        "result": row.get("result"), "cpuMs": cpu, "wallMs": wall,
        "cpuPct": round(100 * cpu / wall, 3) if number(cpu) and number(wall) and wall else None,
        "peakPssMiB": max(pss) / 1024 if pss and all(number(v) and v for v in pss) else None,
        "thermal": states, "deviceDischargeMWh": (energy[0] - energy[-1]) / 1e6 if power else None,
        "processInventory": process_inventory(samples),
        "inventoryMs": duration, "batteryRiseC": rise,
        "inventoryDeviceJoulesPerMinute": (energy[0]-energy[-1])*216/duration if power and duration else None,
        "inventoryStartBeforeWindowMs": row.get("inventoryStartBeforeWindowMs"),
        "inventoryEndAfterWindowMs": row.get("inventoryEndAfterWindowMs"),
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


def latency_groups(report):
    """Keep unknown cache state and failed requests in the appropriate denominator."""
    groups = {}
    seen = set()
    for row in report.get("actions", []):
        name = row.get("action") or ""
        change = re.fullmatch(r"A22_CONTINUITY_[0-5]_TO_([1-8])", name)
        replacement = name.startswith(("A22_REPLACE_", "A22_RESTORE_AFTER_REPLACE_"))
        if not change and not replacement:
            continue
        before, after = row.get("before") or {}, row.get("after") or {}
        old = before.get("feedCount")
        new = int(change[1]) if change else 4
        trace = after.get("latestFeedSelection") or {}
        serial = trace.get("id")
        if (serial is None or serial in seen or
                serial == (before.get("latestFeedSelection") or {}).get("id")):
            trace = {}
        seen.add(serial)
        attempts = trace.get("cameraPreparation") or []
        last = attempts[-1] if attempts else {}
        cache = "UNKNOWN"
        if last.get("outcome") == "READY":
            if last.get("retainedCacheHit") is True:
                cache = "EXACT_CACHE_HIT" if len(attempts) == 1 else "HIT_AFTER_RETRY"
            elif last.get("retainedCacheHit") is False:
                cache = "LOAD_REQUIRED"
        kind = "REPLACE" if replacement else "CHANGE"
        key = f"{kind}_{old}_TO_{new}_{cache}"
        entry = groups.setdefault(key,dict(attempts=0,ready=0,feedback=[],appearance=[],gaps=[],
            pickerFragmentConsumers=0,over100ms=0,missingMotion=0,rearms=0,missedBoundaries=0,
            appearanceTargetMs=500 if cache == "EXACT_CACHE_HIT" else
                1500 if replacement else {(1,4):2000,(1,8):2500,(4,8):2500}.get((old,new))))
        entry["attempts"] += 1
        entry["ready"] += row.get("result") == "READY"
        entry["rearms"] += sum(a.get("unclaimedRearm") is True for a in attempts)
        entry["missedBoundaries"] += sum(a.get("outcome") == "BOUNDARY_MOVED" for a in attempts)
        entry["pickerFragmentConsumers"] += (trace.get("warmedMetadataConsumption") or {}).get("fragments",0) > 0
        callback, gap = trace.get("nextUiFrameCallbackMs"), trace.get("longestObservedEglGapWithinInteractionMs")
        if number(callback):
            entry["feedback"].append(callback)
        if number(gap):
            entry["gaps"].append(gap)
            entry["over100ms"] += gap > 100
        requested = trace.get("requestedSources") or []
        windows = trace.get("firstMovingFrameByFeed") or {}
        moving = trace.get("firstMovingRequestedAtlasEglMs")
        if (row.get("result") == "READY" and after.get("feedCount") == new and
                number(moving) and trace.get("hasMovingRequestedEglEdge") is True and
                len(set(requested)) == len(requested) == new and
                all(number((windows.get(source) or {}).get("tapToEglMs")) for source in requested)):
            entry["appearance"].append(max(moving, *(windows[s]["tapToEglMs"] for s in requested)))
        else:
            entry["missingMotion"] += 1
    for entry in groups.values():
        for metric in ("feedback","appearance","gaps"):
            entry[metric] = intervals(entry[metric])
            entry[metric]["missing"] = entry["attempts"] - entry[metric]["n"]
    return {"network":(report.get("networkAtStart") or {}).get("transport"),
            "networkStable":report.get("networkRouteStable"),"speed":(report.get("resumeScope") or {}).get("speed"),
            "feedbackTargetMs":100, "units":"ms", "scope":"PER_RUN_INTERNAL_EGL_ONLY", "groups":groups}


def hud_costs(report):
    """One campaign, one overlay workload. Check eligibility before comparing costs."""
    raw = report.get("baselineWindows") or []
    rows = {x.get("name"):x for x in raw}
    results = {"scope":"WITHIN_CAMPAIGN_PROCESS_SCREEN", "qualified":False,
               "arms":{k:arm(v) for k,v in rows.items() if k in HUD}}
    def reject(reason):
        return dict(results, reason=reason)
    if len(raw) != len(HUD) or set(rows) != HUD:
        return reject("MISSING_OR_DUPLICATE_WINDOW")
    if report.get("networkRouteStable") is not True or report.get("artifactIdentityVerified") is not True:
        return reject("IDENTITY_OR_NETWORK")
    reference = rows["HUD_OFF"]
    feeds = reference.get("feeds")
    if feeds not in (1,4):
        return reject("UNEXPECTED_FEED_COUNT")
    workload = ("feeds","targetMeasurementStartMs","playbackSpeed","detailedObserver")
    route = ("route","decoderMode","codedWidth","codedHeight","displayWidth","displayHeight","activeSourceHeights")
    route_ref = reference.get("start") or {}
    observed_thermal = set()
    for key,row in rows.items():
        metrics = results["arms"][key]
        if (metrics["result"] != "OBSERVED" or not metrics["cpuPct"] or metrics["wallMs"] < 12000
                or not number(row.get("renderedBuffers")) or row["renderedBuffers"] <= 0):
            return reject("WINDOW_INCOMPLETE")
        if (row.get("map") is not (key not in ("HUD_OFF","TOWER_ONLY")) or
                row.get("tower") is not (key not in ("HUD_OFF","MAP_ONLY")) or
                any(row.get(k) is None or row[k] != reference.get(k) for k in workload)):
            return reject("WORKLOAD_MISMATCH")
        if len(metrics["thermal"]) < 2 or not all(type(t) is int and 0 <= t < 3 for t in metrics["thermal"]):
            return reject("THERMAL_STRESS_OR_UNKNOWN")
        observed_thermal.update(metrics["thermal"])
        for endpoint in ("start","end"):
            actual = row.get(endpoint) or {}
            if (actual.get("localActiveVideoDecoders") != 1 or
                    any(actual.get(k) is None or actual[k] != route_ref.get(k) for k in route)):
                return reject("OUTPUT_CHANGED_OR_UNKNOWN")
        metrics["cpuMsPerBuffer"] = metrics["cpuMs"]/row["renderedBuffers"]
    if len(observed_thermal) != 1:
        return reject("THERMAL_DRIFT")
    deltas = {}
    for key in ("AA_DRIFT","MAP_ONLY","TOWER_ONLY","HUD_BOTH"):
        a,b = ("AA_FIRST","AA_SECOND") if key == "AA_DRIFT" else ("HUD_OFF",key)
        app = (report.get("hudCpuEffects") or {}).get(key) or {}
        left,right = results["arms"][a], results["arms"][b]
        points = 100*(right["cpuMs"]/right["wallMs"] - left["cpuMs"]/left["wallMs"])
        claimed = app.get("cpuPercentagePointDelta")
        if (app.get("matched") is not True or type(claimed) not in (int,float)
                or not math.isclose(claimed,points,abs_tol=.001)):
            return reject("APP_EVIDENCE_MISMATCH")
        deltas[key] = dict(cpuPoints=points, cpuMsPerBuffer=right["cpuMsPerBuffer"]-left["cpuMsPerBuffer"],
            sampledPeakPssDeltaMiB=right["peakPssMiB"]-left["peakPssMiB"]
            if None not in (left["peakPssMiB"],right["peakPssMiB"]) else None)
    return dict(results,qualified=True,feeds=feeds,thermal=next(iter(observed_thermal)),deltas=deltas,
                rawAaDriftPoints=abs(deltas["AA_DRIFT"]["cpuPoints"]),
                scope="EXPLORATORY_OVERLAY_SCREEN_NOT_OBSERVER_CALIBRATION")


def geometry_complete(report):
    rows = report.get("positions") or []
    if (report.get("result") != "PASS_INTERNAL_GEOMETRY" or report.get("lockPreserved") is not True
            or report.get("snapshotRoundTrip") is not True or len(rows) != 108):
        return False
    expected = set(product((0,.5,1), (0,.5,1), (.5,1,1.5), (0,45,90,180)))
    for row in rows:
        position = tuple(row.get(k) for k in ("x","y","scale","turn"))
        if (not all(number(v) for v in position) or position not in expected
                or row.get("result") != "GEOMETRY_PASS" or row.get("inside") is not True
                or row.get("edgeReached") is not True):
            return False
        expected.remove(position)
    return not expected


def restored_canvases_complete(report):
    section=report.get("referenceCanvases") or {}
    short,long_side=section.get("shortPx"),section.get("longPx")
    rows=section.get("positions") or []
    if (section.get("scope")!="SIMULATED_CANVAS_AND_LAYOUT_RESTORE" or
            not number(short) or not number(long_side) or not 0<short<long_side or len(rows)!=108):
        return False
    expected=product(("PORTRAIT","LANDSCAPE"),(.5,1,1.5),(0,90),(0,.5,1),(0,.5,1))
    for row,pose in zip(rows,expected):
        if not isinstance(row,dict):
            return False
        values=tuple(row.get(k) for k in ("orientation","scale","turn","y","x"))
        if (values!=pose or not all(number(n) for n in values[1:]) or
                row.get("inside") is not True or row.get("restored") is not True or
                any(type(row.get(k)) not in (int,float) or not -1<=row[k]<=1
                    for k in ("errorXPx","errorYPx"))):
            return False
    return True


def adaptive_canvas_complete(report):
    counts=[2,1,2,3,4,3,4,8,1,8]
    rows=report.get("actions") or []
    if (report.get("result")!="OBSERVED_INTERNAL_ONLY" or report.get("plannedCounts")!=[1]+counts
            or len(rows)!=len(counts)):
        return False
    for i,(row,n) in enumerate(zip(rows,counts)):
        heights=row.get("activeSourceHeights") or []
        if (row.get("graphAndOutputsRetained") is not True or row.get("failure") is not None
                or row.get("feeds")!=n or row.get("decodedSources")!=n
                or row.get("exact1080And540Requested") is not (i<3)
                or any(type(row.get(k)) is not int or row[k]<=0 for k in ("codedWidth","codedHeight"))
                or len(heights)!=n or any(type(h) is not int or h<=0 for h in heights)
                or i<3 and heights!=[1080]+[540]*(n-1)):
            return False
    return True


def changes(index):
    """The complete eight-feed campaign includes an adaptive first round."""
    counts = ([2,1,2,3,4,3,4,8,1,8,4,2,4,5,1] if index == 0 else [4,2,4,8,4,1,2,4,5,1])
    for i, count in enumerate(counts):
        yield f"A22_CONTINUITY_{index}_TO_{count}", count
        if i == (10 if index == 0 else 0):
            yield f"A22_REPLACE_{index}", 4
            yield f"A22_RESTORE_AFTER_REPLACE_{index}", 4


TRANSIENT_FLAGS = {"selectionShadow","selectionCandidate","schedulerShadow","metadataIndex",
                   "nativeLane","descriptorOnly","mapPose","sourceTimeline"}


def observed_retirement(report):
    snapshot=report.get("afterStop")
    frame=report.get("catalogueFrameMs")
    if not isinstance(snapshot,dict) or type(frame) is not int or frame<0:
        return False
    return (snapshot.get("scope")=="PROCESS_MEDIA_AND_HUD_AFTER_OWNED_STOP" and
            snapshot.get("result")=="ZERO_OBSERVED" and
            report.get("terminalDisposition")=="OWNED_REPLAY_STOPPED" and
            report.get("terminalViewerSelectionCleared") is True and
            type(snapshot.get("observedAtMs")) is int and snapshot["observedAtMs"]>=frame and
            type(snapshot.get("attempts")) is int and snapshot["attempts"]>0 and
            number(snapshot.get("fragmentIdleBytes")) and
            all(snapshot.get(key) is False for key in ("engineActive","engineLiveExtents","hudLiveExtents")) and
            all(type(snapshot.get(key)) is int and snapshot[key]==0 for key in
                ("videoDecoders","fragmentLiveBytes","hudOwners","media3Allocators","media3InUseBytes")))


def rollback(report):
    original = report.get("originalTransientFlags")
    final = report.get("finalTransientFlags")
    valid = all(isinstance(f,dict) and set(f)==TRANSIENT_FLAGS and all(
        type(x) is bool for x in f.values()) and not (f["selectionShadow"] and f["selectionCandidate"])
        for f in (original,final))
    # Restore requests establish preference state only. The physical campaign
    # still has to show a new control frame with the previous owner.
    return dict(flags=valid and original==final and report.get("transientFlagsRestored") is True,
                changed=sorted(k for k in TRANSIENT_FLAGS if original[k]!=final[k]) if valid else None,
                renderer=report.get("rendererRequestRestored") is True and
                    report.get("rendererLeaseRetired") is True,
                terminalStop=report.get("terminalDisposition")=="OWNED_REPLAY_STOPPED" and
                    report.get("terminalViewerSelectionCleared") is True,
                observedZeroAfterStop=observed_retirement(report),activation="UNVERIFIED")


def terminal_actions(report, receipt):
    """A published ZIP cannot contain proof of its own later notification."""
    stages = ("cleanupStartedMs","cleanupFinishedMs","catalogueFrameMs",
              "elapsedThroughZipPublicationMs","elapsedThroughReceiptAttemptMs","elapsedThroughNotificationMs")
    times = [receipt.get(k) for k in stages]
    return (isinstance(report.get("terminalAttempt"),str) and bool(report["terminalAttempt"]) and
            report["terminalAttempt"] == receipt.get("terminalAttempt") and
            report.get("terminalProtocol") == 1 and report.get("terminalViewerSelectionCleared") is True and
            all(report.get(k) == receipt.get(k) for k in stages[:3]) and
            all(type(t) is int and 0 <= t <= 1_200_000 for t in times) and
            all(a <= b for a,b in zip(times,times[1:])) and
            receipt.get("terminalPhase") == "FINISHED" and receipt.get("budgetMs") == 1_200_000 and
            all(receipt.get(k) is True for k in ("notificationDispatched","terminalWithinBudget","publicReceiptSaved")))


def bind_completion(source, completion):
    final = completion.get("terminalArchiveReceipt",completion)
    public = source.get("terminalArchiveReceipt") or {}
    if (not isinstance(final,dict) or final.get("terminalPhase")!="FINISHED" or
            any(public.get(k) is None or public[k] != final.get(k)
                for k in ("terminalAttempt","apkSha256","archiveSha256","sourceSha","run","elapsedThroughZipPublicationMs",
                          "budgetMs","checkpointSaved","terminalReceiptSaved","archiveReadbackVerified","zipPublished",
                          "withinBudget","measurementResult"))):
        raise ValueError("Completion does not match the original publication")
    source["terminalArchiveReceipt"] = final


WAIT_ROLES = {"BUFFERING_RING", "PREPARING_COMPOSED_VIDEO", "PREPARING_SINGLE_DECODER_SCENE",
              "UPDATING_SELECTED_FEEDS_CENTER", "LOCAL_VIDEO_WAIT_BADGE"}


def retained_proof(rows, expected):
    if any(type(row.get("retained")) is not bool or
           (not row["retained"] and "retainedSwitchGapUs" in row) for row in rows):
        return False
    kept = [row for row in rows if row["retained"]]
    keys = ("previousTile", "previousSource", "preCommandSwapUs", "previousSwapUs", "previousPtsUs",
            "firstPtsUs", "firstSwapUs", "retainedSwitchGapUs", "maxAdvancingGapUs")
    if len(kept) != expected or not all(type(row.get(key)) is int for row in kept for key in keys):
        return False
    return (len({row["previousTile"] for row in kept}) == expected and
            len({row["previousSource"] for row in kept}) == expected and all(
                row["previousSource"] >= 0 and row["preCommandSwapUs"] <= min(0, row["previousSwapUs"]) and
                row.get("retainedPtsAdvanced") is True and 0 <= row["previousPtsUs"] < row["firstPtsUs"] and
                0 < row["retainedSwitchGapUs"] <= row["maxAdvancingGapUs"] <= 100_000 and
                abs(row["firstSwapUs"] - row["previousSwapUs"] - row["retainedSwitchGapUs"]) <= 1
                for row in kept))


def switch_screen(action, expected, count, kept):
    """Diagnose one scheduled change without conflating an absent measurement with zero."""
    probe=action.get("motionEvidence") or {}
    evidence=probe.get("eglWindowEvidence") or {}
    rows=evidence.get("windows") or []
    ui=action.get("uiVisibilityDurationMs")
    issues=[]
    if action.get("action")!=expected:
        issues.append("OUT_OF_ORDER_OR_MISSING")
    if action.get("result")!="READY":
        issues.append("SELECTION_NOT_READY")
    if probe.get("peakActiveVideoDecoders")!=1 or probe.get("ownerChanges")!=0:
        issues.append("OWNER_OR_DECODER_UNVERIFIED")
    if (action.get("programmeAudioContinuity") or {}).get("result")!="NO_AUDIO_DISRUPTION_EVENT_OBSERVED":
        issues.append("AUDIO_CHANGED_OR_UNVERIFIED")
    if not isinstance(ui,dict) or not WAIT_ROLES.issubset(ui) or any(not number(v) for v in ui.values()):
        issues.append("MISSING_WAIT_TIMINGS")
    waits={k:ui[k] for k in WAIT_ROLES if isinstance(ui,dict) and number(ui.get(k)) and ui[k]>0}
    if waits:
        issues.append("VISIBLE_WAIT")
    if not retained_proof(rows,kept):
        issues.append("RETAINED_CAMERAS_UNVERIFIED")
    matched=(evidence.get("result")=="ADVANCING_SUBMISSIONS" and
             type(evidence.get("sourceRevision")) is int and evidence["sourceRevision"]>0 and
             evidence["sourceRevision"]==evidence.get("expectedRevision") and len(rows)==count and
             all(type(r.get("tile")) is int and type(r.get("source")) is int and
                 r["source"]>=0 and r["source"]==r.get("expectedSource") and
                 type(r.get("submittedFrames")) is int and r["submittedFrames"]>=2 and
                 number(r.get("firstPtsUs")) and number(r.get("secondPtsUs")) and
                 r["secondPtsUs"]>r["firstPtsUs"] and
                 number(r.get("firstSwapUs")) and number(r.get("secondSwapUs")) and
                 r["secondSwapUs"]>r["firstSwapUs"] and number(r.get("maxAdvancingGapUs")) and
                 r["secondSwapUs"]-r["firstSwapUs"]<=r["maxAdvancingGapUs"]+1 for r in rows) and
             len({r["tile"] for r in rows})==len({r["source"] for r in rows})==count)
    if not matched:
        issues.append("SOURCE_OR_MOTION_UNVERIFIED")
    gaps=[r["maxAdvancingGapUs"] for r in rows if number(r.get("maxAdvancingGapUs"))]
    if any(gap>100_000 for gap in gaps):
        issues.append("VIDEO_GAP_OVER_100_MS")
    new=[r for r in rows if r.get("retained") is False]
    timely=(matched and action.get("action")==expected and action.get("result")=="READY" and
            len(new)==count-kept)
    motion=max((r["secondSwapUs"] for r in new),default=None) if timely else None
    return dict(expected=expected,actual=action.get("action"),issues=issues,waitMs=waits,
                expectedRetained=kept,expectedAdded=count-kept,
                addedFirstSwapsUs=[r["firstSwapUs"] for r in new] if timely else [],
                lastAddedSecondSwapMs=None if motion is None else motion/1000,
                peakObservedGapMs=max(gaps)/1000 if gaps else None)


def audit(report, *, archive_sha256=None):
    pairs = [pair_report(report, name) for name in sorted(PAIRS)]
    continuity = report.get("continuity", [])
    hud = hud_costs(report)
    geometry = report.get("mapGeometry") or {}
    receipt = report.get("terminalArchiveReceipt") or {}
    successful = [r["pair"] for r in pairs if r["screen"] == "PAIRED_SCREEN_ONLY"]
    transitions = [r["pair"] for r in pairs if r["screen"] == "TRANSITION_ONLY"]
    screens = []
    expected = [pair for index in range(6) for pair in changes(index)]
    actions = [a for a in report.get("actions", []) if (a.get("action") or "").startswith(
        ("A22_CONTINUITY_", "A22_REPLACE_", "A22_RESTORE_AFTER_REPLACE_"))]
    ordered = [a["action"] for a in actions] == [name for name,_ in expected]
    previous = 1
    for index,(name,count) in enumerate(expected):
        kept = min(previous, count) if name.startswith("A22_CONTINUITY_") else 3
        previous = count
        action=actions[index] if index<len(actions) else {}
        screens.append(switch_screen(action,name,count,kept))
    switch_summary=dict(scope="SELECTION_DISPATCH_TO_MATCHED_EGL_ONLY",planned=len(expected),
        observed=len(actions),verified=sum(not row["issues"] for row in screens),
        unscheduled=max(0,len(actions)-len(expected)),rows=screens)
    gates = {
        "fullCurrentCampaign": report.get("campaignMode") == "COMPLETE" and not report.get("originalRun"),
        "allCurrentPairs": len(successful) + len(transitions) == 15 and len(report.get("cells", [])) == 30,
        "allRounds": len(continuity) == 6 and all(
            r.get("index") == i and r.get("candidate") is enabled and r.get("result") == "OBSERVED_INTERNAL_ONLY"
            and r.get("adaptiveStartReady") is True and (r.get("rapidSupersession") or {}).get("seekDispatchObserved") is True
            for i,(r,enabled) in enumerate(zip(continuity,(False,True,True,False,False,True)))),
        "hud": hud["qualified"] and hud.get("feeds") == 4,
        "geometry": geometry_complete(geometry),
        "restoredCanvases": restored_canvases_complete(geometry),
        "canvas": adaptive_canvas_complete(report.get("adaptiveCanvasSelection") or {}),
        "quality": (report.get("exactRenditionTransition") or {}).get("result") == "READY",
        "advancingWindows": ordered and switch_summary["verified"]==len(expected),
        "publication": bool(re.fullmatch("[0-9a-f]{64}", archive_sha256 or "")) and
            receipt.get("archiveSha256") == archive_sha256 and
            all(re.fullmatch("[0-9a-f]{%d}" % length, report.get(k) or "") and receipt.get(k) == report[k]
                for k,length in (("sourceSha",40),("apkSha256",64))) and
            number(report.get("run")) and receipt.get("run") == report.get("run") and
            all(receipt.get(k) is True for k in ("checkpointSaved", "terminalReceiptSaved", "zipPublished",
                                                 "archiveReadbackVerified", "withinBudget")) and
            number(receipt.get("elapsedThroughZipPublicationMs")) and receipt["elapsedThroughZipPublicationMs"] <= 1200000,
        "stopped": report.get("terminalViewerSelectionCleared") is True,
    }
    restored=rollback(report)
    gates["retirementSnapshot"] = restored["observedZeroAfterStop"]
    gates["rollbackRequests"] = all(restored[k] for k in ("flags","renderer","terminalStop"))
    gates["cleanupReturnAndNotification"] = gates["publication"] and terminal_actions(report,receipt)
    return {"run": report.get("run"), "switches":switch_summary, "rollback":restored, "latency": latency_groups(report), "hud": hud, "gates": gates, "pairs": pairs, "pairedScreens": len(successful),
            "steadyTargets": {key: {"cpuPct": cpu, "pssMiB": memory} for key, cpu, memory
                              in [(1, 110, 400), (4, 130, 475), (8, 130, 575)]},
            "transitionScreens": transitions,
            "openPairs": sorted(PAIRS - set(successful) - set(transitions)), "physical": "REQUIRES_INDEPENDENT_WITNESS",
            "promotion": "NONE", "addedWindowFirstSwapUs": intervals([
                stamp for row in screens if not row["issues"] for stamp in row["addedFirstSwapsUs"]])}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("campaign", help="GrandVisor campaign ZIP or summary JSON")
    parser.add_argument("--receipt", help="Independent publication receipt for the same run")
    parser.add_argument("--completion", help="Final receipt or later re-export of the same run")
    args = parser.parse_args()
    source = read(args.campaign)
    digest = None
    if args.receipt:
        source["terminalArchiveReceipt"] = read(args.receipt)
        if zipfile.is_zipfile(args.campaign):
            with open(args.campaign, "rb") as stream:
                digest = hashlib.file_digest(stream, "sha256").hexdigest()
    if args.completion:
        bind_completion(source,read(args.completion))
    print(json.dumps(audit(source, archive_sha256=digest), indent=2, allow_nan=False))
