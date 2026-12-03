"""Plan I 1x physical acceptance capture inventory and evidence verification.

Never launches entitled playback, changes refresh/DRM settings or reads
protected pixels. Owner uses existing phone-compatible aShell capture scripts.
A physical device result cannot be substituted with emulator data.
"""
import argparse
import hashlib
import json
import re
from pathlib import Path
import check_pitwall_diagnostic_bundle as diag

DEVICES={"S22_ULTRA":("SM-S908",("60_FIXED","120_ADAPTIVE")),
         "TCL_55C655":("55C655",("50_OR_60_SUPPORTED",))}
SCOPES=("OFF","MAP","TOWER","BOTH")
FEEDS=(1,4,8)
def scenarios():
    result=[]
    for device,(_,modes) in DEVICES.items():
        for mode in modes:
            for n in FEEDS:
                for scope in SCOPES:
                    result.append(dict(id=f"{device}-{mode}-{n}-{scope}",device=device,display_policy=mode,feeds=n,scope=scope,
                        speed=1,minimum_seconds=120,software_drm=device=="TCL_55C655",delivery="LOCAL",
                        protection="OWNER_AUTHORIZED_WIDEVINE",renderer="OWNER_SELECTED_MATCHED_REFERENCE_OR_CANDIDATE"))
    return result
def safe_path(root,value):
    p=(root/value).resolve()
    if not p.is_relative_to(root.resolve()):raise ValueError("capture outside evidence directory")
    return p
def verify(root,manifest,processor=None):
    data=json.loads(Path(manifest).read_text())
    rows={r["id"]:r for r in scenarios()}
    seen=set();out=[]
    for item in data["captures"]:
        ident=item["scenario"]
        if ident not in rows or ident in seen:raise ValueError("unknown/duplicate scenario")
        seen.add(ident);expected=rows[ident]
        # Do not accept user-provided metadata as proof of device identity.
        bundle=safe_path(root,item["bundle"]);meta=diag.manifest(bundle/"manifest.txt")
        if meta.get("package")!=diag.PACKAGE:raise ValueError("wrong package")
        if int(meta["end_epoch"])-int(meta["start_epoch"])<expected["minimum_seconds"]:raise ValueError("short physical capture")
        for key in ("device_model","sdk","qemu","display_policy"):
            if not item.get(key):raise ValueError("missing "+key)
        if item["qemu"]!="0" or int(item["sdk"])<31:raise ValueError("not qualified physical Android")
        # Existing capture tooling may not supply immutable device metadata.
        # Until it does, this remains operator-reported, not device proof.
        if expected["device"]=="S22_ULTRA" and not item["device_model"].upper().startswith("SM-S908"):
            raise ValueError("wrong phone model")
        if item["display_policy"]!=expected["display_policy"]:raise ValueError("display policy mismatch")
        if item.get("speed")!=1 or item.get("feeds")!=expected["feeds"] or item.get("scope")!=expected["scope"]:
            raise ValueError("workload mismatch")
        if expected["software_drm"] and item.get("software_drm") is not True:raise ValueError("TV software DRM setting not reported")
        qualification=diag.verify(bundle,processor)
        out.append(dict(scenario=ident,metadata_status="OPERATOR_REPORTED_NOT_ATTESTED",
            capture_status=qualification,apk_sha256=diag.hash_record(bundle/"apk-start.sha256"),
            physical_acceptance="OWNER_AND_MATCHED_ACTUAL_METRICS_REQUIRED"))
    return dict(scenarios=len(rows),captures=out,outstanding=sorted(set(rows)-seen),physical_acceptance="NOT_ESTABLISHED",
                long_duration_thermal="DISTINCT_INHERITED_GATE_NOT_REPLACED",protected_readback=False)
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("command",choices=("inventory","verify"))
    p.add_argument("--root",type=Path);p.add_argument("--manifest",type=Path);p.add_argument("--trace-processor",type=Path)
    a=p.parse_args()
    if a.command=="inventory":result=dict(scenarios=scenarios(),physical_acceptance="NOT_ESTABLISHED")
    else:
        if a.root is None or a.manifest is None:p.error("verify requires root and manifest")
        result=verify(a.root,a.manifest,a.trace_processor)
    print(json.dumps(result,indent=2))
if __name__=="__main__":main()
