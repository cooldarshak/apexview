#!/usr/bin/env python3
"""List remaining product routes alongside the A2 physical campaign. No pass or promotion inference."""
import argparse
from collections import Counter
import json
from pathlib import Path
from plan_a2_qualification import digest, hex_id, require

COMMON = (
    "catalogue", "auth-refresh", "entitlement-denial", "live-timing", "replay", "live",
    "direct", "multiple-decoder", "protected-playback", "programme-audio", "captions", "radio",
    "background-return", "bluetooth", "cast", "relay", "network-change", "source-removal",
    "packet-loss", "low-storage", "restart", "long-race", "accessibility", "text-scaling",
    "presets", "backup-restore", "cold-start", "input-latency", "record-replay-clip",
    "hidden-player-retirement", "trim-pressure", "repeat-entry", "upper-feed-limit",
)
DEVICES = {
    "S22_ULTRA": ("touch", "rotation", "pip", "external-display", "cast-sender", "wifi-mobile"),
    "TCL_G09": ("remote-focus", "amlogic-codec-recreation", "cast-receiver", "tv-cadence"),
    "FOLDABLE": ("fold-unfold", "surface-resize"),
}


def inventory():
    return [f"{device}/{case}" for device, specific in DEVICES.items()
            for case in (specific if device == "FOLDABLE" else
                         COMMON + specific + tuple(f"single-{n}" for n in (1,2,3,4,5,7,8)))]


def review(records, root, source, apk):
    require(hex_id(source,40) and hex_id(apk,64), "expected exact source and APK")
    pending = set(inventory())
    history, tags, artifacts = {}, {}, set()
    for r in records:
        case = r["case"]
        require(case in pending or case in history, "unknown case")
        device = case.split("/")[0]
        require(r.get("appSourceSha") == source and r.get("apkSha256") == apk, "stale source or APK")
        tag = r["physicalDeviceTag"]
        require(isinstance(tag,str) and tag.strip() and tags.setdefault(device,tag) == tag
                and list(tags.values()).count(tag) == 1, "device changed or substituted")
        outcome = r["outcome"]
        require(outcome in ("OBSERVED", "FAILED", "UNAVAILABLE", "CANCELLED"), "invalid outcome")
        require(outcome == "OBSERVED" or str(r.get("reason") or "").strip(), "missing reason")
        file = (root/r["artifact"]).resolve()
        require(file.is_relative_to(root.resolve()) and file.is_file() and file.stat().st_size > 0
                and digest(file) == r["sha256"] and r["sha256"] not in artifacts, "missing, changed or reused capture")
        artifacts.add(r["sha256"])
        history.setdefault(case, []).append(outcome)
        if outcome == "OBSERVED":
            pending.discard(case)
        else:
            pending.add(case)
    return dict(cases=len(inventory()), latest=Counter(v[-1] for v in history.values()),
                history=history, remaining=sorted(pending), physicalAcceptance="PENDING",
                scope="RECEIPT_COVERAGE_ONLY", promotion="NONE")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--receipts", type=Path)
    parser.add_argument("--source")
    parser.add_argument("--apk")
    args = parser.parse_args()
    if args.receipts:
        result = review(json.loads(args.receipts.read_text()),args.receipts.parent,args.source,args.apk)
    else:
        result = inventory()
    print(json.dumps(result,indent=2))
