#!/usr/bin/env python3
"""Replay the owner-reviewed physical memory bundle before official signing.

The closed labelled issue pins the baseline run and repository asset digest.
The workflow independently downloads both successful debug APK artifacts.
This is an additional gate, never a replacement for the existing 16 gates.
"""
import argparse
import hashlib
import json
import re
import stat
import sys
import tempfile
import zipfile
from pathlib import Path, PurePosixPath

from pitwall_memory_gate import evaluate, require, SHA, DIGEST, artifact, read_samples

MAX_BUNDLE_BYTES = 512 * 1024 * 1024
MAX_FILES = 4096


def metadata(body):
    def field(label, pattern):
        rows = re.findall(r"^" + re.escape(label) + r":\s*([^\r\n]+)$", body, re.M)
        require(len(rows) == 1 and re.fullmatch(pattern, rows[0].strip()),
                "Missing or invalid " + label)
        return rows[0].strip()
    return {
        "baseline_run": field("Memory baseline debug run", r"[1-9][0-9]*"),
        "baseline_commit": field("Memory baseline commit", r"[0-9a-f]{40}"),
        "asset_id": field("Memory evidence asset ID", r"[1-9][0-9]*"),
        "bundle_sha256": field("Memory evidence SHA256", r"[0-9a-f]{64}"),
    }


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def apk_digest(folder):
    apks = list(folder.rglob("*.apk"))
    require(len(apks) == 1 and apks[0].is_file(), "Expected one exact debug APK")
    return digest(apks[0])


def extract_bundle(bundle, root):
    require(0 < bundle.stat().st_size <= MAX_BUNDLE_BYTES, "Invalid compressed evidence size")
    with zipfile.ZipFile(bundle) as archive:
        infos = archive.infolist()
        require(0 < len(infos) <= MAX_FILES and
                sum(i.file_size for i in infos) <= MAX_BUNDLE_BYTES,
                "Evidence bundle exceeds bounded extraction budget")
        names = set()
        for item in infos:
            path = PurePosixPath(item.filename)
            mode = item.external_attr >> 16
            require(not path.is_absolute() and ".." not in path.parts and
                    "\\" not in item.filename and path.parts and
                    not stat.S_ISLNK(mode) and not item.flag_bits & 1,
                    "Unsafe evidence archive member")
            name = str(path)
            require(name not in names, "Duplicate evidence member")
            names.add(name)
            dest = root.joinpath(*path.parts)
            if item.is_dir():
                dest.mkdir(parents=True, exist_ok=True)
            else:
                dest.parent.mkdir(parents=True, exist_ok=True)
                with archive.open(item) as source, dest.open("xb") as target:
                    while chunk := source.read(1024 * 1024):
                        target.write(chunk)


def verify_capture_binding(run, root):
    """Require actual shell capture files in addition to operator manifest.
    This is integrity/provenance validation, not cryptographic device attestation.
    An unprofiled interval cannot prove physical frame identity by itself.
    """
    binding = run.get("capture_binding")
    require(isinstance(binding, dict) and binding.get("version") == 1,
            "Missing versioned raw Android capture binding")
    def read(name):
        return artifact(root, binding[name]).read_text(encoding="utf-8")
    manifest = read("shell_manifest")
    fields = {}
    for line in manifest.splitlines():
        key, sep, value = line.partition("=")
        require(sep and key and key not in fields, "Malformed or duplicate shell capture field")
        fields[key] = value
    pid = str(run["pid"])
    required = {"mode": "memory", "package": "app.apexview_custom",
                "pid": pid, "end_pid": pid, "start_status": "UNPROFILED",
                "stop_status": "UNPROFILED", "export_status": "0"}
    require(all(fields.get(k) == v for k, v in required.items()),
            "Capture is not a successful same-process unprofiled export")
    label = fields.get("label", "")
    require(re.fullmatch(r"[a-zA-Z0-9_-]+", label) and fields.get("key") == f"pitwall-{label}-{pid}",
            "Invalid shell capture identity")
    def uint(key):
        value = fields.get(key, "")
        require(re.fullmatch(r"[0-9]+", value), "Missing raw capture clock: " + key)
        return int(value)
    begin, end = uint("start_uptime_ms"), uint("end_uptime_ms")
    require(uint("end_epoch") >= uint("start_epoch") and begin < end,
            "Invalid capture clock interval")
    # Verify the actual raw /proc/uptime files rather than trust a typed integer.
    def uptime(name, expected):
        raw = read(name).split()
        require(len(raw) == 2 and all(re.fullmatch(r"[0-9]+\.[0-9]+", x) for x in raw),
                "Invalid raw uptime observation")
        from decimal import Decimal
        require(abs(Decimal(raw[0])*1000 - expected) <= 1,
                "Raw uptime does not match capture manifest")
    uptime("uptime_start", begin)
    uptime("uptime_end", end)
    require(begin <= run["idle_ms"][0] < run["active_ms"][0] and
            run["terminal_stop_ms"] + 150000 <= end,
            "Measured intervals are outside the actual capture")
    require(read("firmware").strip() == run["scenario"]["firmware"] and
            read("device_model").strip() == run["scenario"]["device"],
            "Capture hardware/firmware mismatch")
    def apk(name):
        value = read(name).strip()
        match = re.fullmatch(r"([0-9a-f]{64})[ \t]+(\S+)", value)
        require(match is not None, "Missing installed APK hash")
        return match.groups()
    first, last = apk("apk_start"), apk("apk_end")
    require(first == last and first[0] == run["apk_sha256"],
            "Installed APK differs from measured build or changed during capture")
    rows = read_samples(artifact(root, run["memory_log"]), run["pid"])
    # App exports may contain earlier history; require actual observed rows
    # inside this shell capture, not a PID-only claim or synthetic sample count.
    inside = [r for r in rows if begin <= r["uptimeMs"] <= end]
    require(inside and inside[0]["uptimeMs"] <= run["idle_ms"][0] + 10000 and
            inside[-1]["uptimeMs"] >= run["terminal_stop_ms"] + 140000,
            "Raw app memory samples do not cover capture interval")
    return binding["shell_manifest"]["sha256"]


def require_capture_bindings(manifest, root):
    seen = set()
    for pair in manifest["pairs"]:
        for run in (pair["baseline"], pair["candidate"]):
            identity = verify_capture_binding(run, root)
            require(identity not in seen, "Reused raw capture manifest")
            seen.add(identity)


def require_matrix(report):
    routes = [r["scenario"] for r in report["routes"]]
    for delivery in ("PHONE", "ANDROID_TV"):
        for mode in ("SINGLE", "MULTIPLE"):
            for protection in ("CLEAR_HEVC", "WIDEVINE_HEVC"):
                require(any(r["delivery"] == delivery and r["decoder_mode"] == mode
                            and r["protection"] == protection for r in routes),
                        f"Missing paired route {delivery}/{mode}/{protection}")
    for delivery in ("GOOGLE_CAST", "PITWALL_CAST"):
        for screen in ("ON", "OFF"):
            for multiple in (False, True):
                require(any(r["delivery"] == delivery and r["screen_state"] == screen
                            and (r["feed_count"] > 1) == multiple and r["overlay"] == "BOTH"
                            and r["protection"] == "CLEAR_HEVC" and r["speed"] == 1
                            for r in routes), f"Missing paired clear overlay Cast route {delivery}/{screen}/multi={multiple}")
    # Four-feed and eight-feed runs are distinct memory workloads. Do not
    # substitute a generic multi-feed route or apply the four-feed absolute
    # target to eight feeds. Each route must already pass its own paired gate.
    for feeds in (4, 8):
        require(any(r["delivery"] == "PHONE" and r["device"] == "SM-S908E" and
                    r["feed_count"] == feeds and r["decoder_mode"] == "SINGLE" and
                    r["protection"] == "CLEAR_HEVC" and r["overlay"] == "BOTH" and
                    r["speed"] == 1 for r in routes),
                f"Missing S22 separate paired {feeds}-feed workload")
    # Protected pixels never need to enter an unprotected baked encoder.
    require(any(r["delivery"] == "PITWALL_CAST" and r["protection"] == "WIDEVINE_HEVC"
                and r["overlay"] == "BOTH" for r in routes), "Missing protected native Pitwall Cast evidence")
    for delivery in ("PHONE", "ANDROID_TV"):
        for multiple in (False, True):
            for overlay in ("OFF", "BOTH"):
                require(any(r["delivery"] == delivery and (r["feed_count"] > 1) == multiple
                            and r["overlay"] == overlay and r["speed"] == 1 for r in routes),
                        f"Missing paired local route {delivery}/{overlay}/multi={multiple}")
    # Require the complete local TCL Software DRM ON cross-combinations,
    # not disjoint rows that individually satisfy a dimension of the matrix.
    for mode in ("SINGLE", "MULTIPLE"):
        for protection in ("CLEAR_HEVC", "WIDEVINE_HEVC"):
            for multiple in (False, True):
                for overlay in ("OFF", "MAP", "TOWER", "BOTH"):
                    require(any(r["delivery"] == "ANDROID_TV" and r["software_drm"] is True and
                                r["decoder_mode"] == mode and r["protection"] == protection and
                                (r["feed_count"] > 1) == multiple and r["overlay"] == overlay and
                                r["speed"] == 1 for r in routes),
                            f"Missing paired TV Software DRM ON {mode}/{protection}/multi={multiple}/{overlay}")
    for speed in (1, 1.5):
        for overlay in ("OFF", "MAP", "TOWER", "BOTH"):
            require(any(r["delivery"] == "PHONE" and r["device"] == "SM-S908E" and
                        r["speed"] == speed and r["overlay"] == overlay for r in routes),
                    f"Missing S22 paired speed/overlay {speed}/{overlay}")


def verify(meta, bundle, baseline_dir, candidate_dir, candidate_commit):
    require(SHA.fullmatch(candidate_commit) and SHA.fullmatch(meta["baseline_commit"]) and
            DIGEST.fullmatch(meta["bundle_sha256"]), "Invalid pinned evidence identity")
    require(digest(bundle) == meta["bundle_sha256"], "Evidence archive digest mismatch")
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        extract_bundle(bundle, root)
        manifest = json.loads((root / "manifest.json").read_text(encoding="utf-8"))
        require(manifest["baseline_commit"] == meta["baseline_commit"] and
                manifest["candidate_commit"] == candidate_commit, "Wrong measured source commit")
        require(manifest["baseline_apk_sha256"] == apk_digest(baseline_dir) and
                manifest["candidate_apk_sha256"] == apk_digest(candidate_dir),
                "Measured APK does not match workflow artifact")
        report = evaluate(manifest, root)
        require_capture_bindings(manifest, root)
        require(report["issues"] == 0, "Paired physical memory regression or target failure")
        require_matrix(report)
        return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("metadata")
    check = sub.add_parser("verify")
    for name in ("metadata", "bundle", "baseline-dir", "candidate-dir"):
        check.add_argument("--" + name, type=Path, required=True)
    check.add_argument("--candidate-commit", required=True)
    args = parser.parse_args()
    try:
        if args.command == "metadata":
            result = metadata(json.load(sys.stdin).get("body") or "")
        else:
            result = verify(json.loads(args.metadata.read_text()), args.bundle,
                            args.baseline_dir, args.candidate_dir, args.candidate_commit)
    except (ValueError, TypeError, KeyError, OSError, zipfile.BadZipFile) as error:
        parser.error(str(error))
    print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
