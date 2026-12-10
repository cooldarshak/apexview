#!/usr/bin/env python3
"""Explicit-device startup/PSS screen for ONLY the A2 synthetic dashboard apps.

Requires both test APKs already installed and their exact package receipts.
No production app launch, media, account data, permissions, or install action.
Actual focus, IME, accessibility, gestures and hardware video surface require
separate operator/physical review; this script cannot qualify them.
"""
import argparse
import hashlib
import json
import re
import statistics
import subprocess
import time
from pathlib import Path
from plan_a2_physical_campaign import schedule

PACKAGES={"CONTROL":("app.grandvisor.a2.compose",".DashboardActivity"),
          "CANDIDATE":("app.grandvisor.a2.slint","android.app.NativeActivity")}

def startup_fields(text):
    if not re.search(r"^Status: ok\s*$",text,re.M):
        raise ValueError("activity did not start successfully")
    def field(key):
        match=re.search(r"^"+key+r":\s+(\d+)\s*$",text,re.M)
        return int(match.group(1)) if match else None
    result={k:field(k) for k in ("TotalTime","WaitTime","ThisTime")}
    if result["TotalTime"] is None:
        raise ValueError("actual activity launch time missing")
    return result

def meminfo_fields(text,pid,package):
    if not re.search(rf"\*\* MEMINFO in pid {pid} \[{re.escape(package)}\] \*\*",text):
        raise ValueError("memory report owner mismatch")
    pss=re.search(r"TOTAL PSS:\s*(\d+)",text)
    rss=re.search(r"TOTAL RSS:\s*(\d+)",text)
    if not pss:raise ValueError("PSS unavailable")
    return {"pssKiB":int(pss.group(1)),"rssKiB":int(rss.group(1)) if rss else None}

def collect(adb,serial,receipt,seed):
    def run(*args,binary=False):
        return subprocess.check_output([adb,"-s",serial,*args],timeout=40,text=not binary)
    def shell(*args):return run("shell",*args)
    identity={arm:receipt["apk"][name] for arm,name in (("CONTROL","compose"),("CANDIDATE","slint"))}
    for arm,(package,_) in PACKAGES.items():
        lines=shell("pm","path",package).strip().splitlines()
        if len(lines)!=1 or not lines[0].startswith("package:"):
            raise ValueError(f"exact standalone APK not installed: {package}")
        actual=hashlib.sha256(run("exec-out","cat",lines[0][len("package:"):],binary=True)).hexdigest()
        if identity[arm]["applicationId"]!=package or identity[arm]["sha256"]!=actual:
            raise ValueError(f"installed APK differs from receipt: {package}")
    def environment():
        thermal=re.search(r"(?im)^\s*Thermal Status:\s*(\d+)",shell("dumpsys","thermalservice"))
        return {"thermalStatus":int(thermal.group(1)) if thermal else None,
                "brightnessSetting":shell("settings","get","system","screen_brightness").strip(),
                "peakRefreshSetting":shell("settings","get","system","peak_refresh_rate").strip(),
                "fingerprint":shell("getprop","ro.build.fingerprint").strip(),
                "model":shell("getprop","ro.product.model").strip(),
                "size":shell("wm","size").strip(),"density":shell("wm","density").strip(),
                "fontScale":shell("settings","get","system","font_scale").strip()}
    base=environment()
    rows=[]
    for pair,arm in schedule(seed,3):
        package,activity=PACKAGES[arm]
        row={"pair":pair,"arm":arm,"package":package,"apkSha256":identity[arm]["sha256"],"result":"INCOMPLETE"}
        rows.append(row)
        try:
            if environment()!=base:raise ValueError("display/device scope changed")
            for own,_ in PACKAGES.values():shell("am","force-stop",own)
            row["startup"]=startup_fields(shell("am","start","-W","-n",package+"/"+activity))
            pid=shell("pidof",package).strip()
            if not re.fullmatch(r"\d+",pid):raise ValueError("single exact process unavailable")
            row["pid"]=int(pid);time.sleep(2)
            samples=[]
            for _ in range(3):
                if shell("pidof",package).strip()!=pid:raise ValueError("process changed")
                activities=shell("dumpsys","activity","activities")
                if not any(package+"/" in line and ("ResumedActivity" in line or "topResumedActivity" in line) for line in activities.splitlines()):
                    raise ValueError("synthetic app not foreground")
                samples.append(meminfo_fields(shell("dumpsys","meminfo",pid),int(pid),package))
                time.sleep(1)
            row["memory"]=samples
            row["medianPssKiB"]=statistics.median(s["pssKiB"] for s in samples)
            row["result"]="OBSERVED_STARTUP_PSS_ONLY" if environment()==base and base["thermalStatus"] is not None else "SCOPE_UNVERIFIED"
        except (ValueError,subprocess.SubprocessError) as error:
            row["result"]="FAILED_OR_UNAVAILABLE";row["reason"]=type(error).__name__
        finally:
            try:
                shell("am","force-stop",package)
                row["cleanup"]="REQUESTED_NOT_PROCESS_EXIT_PROOF"
            except subprocess.SubprocessError:
                row["cleanup"]="UNVERIFIED"
    return {"schema":1,"seed":seed,"scope":"SYNTHETIC_DEBUG_STARTUP_PSS_ONLY","device":base,
            "rows":rows,"physicalUiParity":"UNKNOWN","hardwareVideoSurface":"NOT_TESTED","promotion":"NOT_AUTHORIZED"}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--adb",default="adb");p.add_argument("--serial",required=True)
    p.add_argument("--receipt",required=True,type=Path);p.add_argument("--seed",type=int,default=2151)
    args=p.parse_args()
    print(json.dumps(collect(args.adb,args.serial,json.loads(args.receipt.read_text()),args.seed),indent=2))
if __name__=="__main__":main()
