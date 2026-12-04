"""Validate shell-identity snapshots embedded in the original app log segments.
Never treat absent, truncated or denied identity probes as valid evidence.
"""
import json
import re

def require(ok,message):
    if not ok:raise ValueError(message)

def identity_from_logs(lines,cid):
    records={}
    for line in lines:
        marker="PLAN_J_SHELL_SNAPSHOT "
        if marker not in line:continue
        value=line.split(marker,1)[1].strip()
        if not value.startswith("{"):continue
        row=json.loads(value)
        if row.get("captureId")!=cid:continue
        phase,name=row.get("phase"),row.get("name")
        if phase not in ("START","END"):raise ValueError("wrong shell snapshot phase")
        key=(phase,name)
        require(key not in records or records[key]==row,"conflicting repeated shell snapshot")
        records[key]=row
    expected=("model","fingerprint","sdk","abi","qemu","apk_sha256","meminfo")
    def phase(p):
        rows=[]
        for n in expected:
            r=records.get((p,n))
            require(r is not None and r.get("exit")==0 and r.get("timeout") is False and r.get("truncated") is False and r.get("shellUid")==2000,"missing/unqualified shell snapshot: "+p+":"+n)
            require(isinstance(r.get("text"),str) and isinstance(r.get("pid"),int) and r["pid"]>0 and isinstance(r.get("elapsedMs"),int) and r["elapsedMs"]>=0,"invalid snapshot identity")
            rows.append(r)
        require(len({r["pid"] for r in rows})==len({r["elapsedMs"] for r in rows})==1,"mixed shell snapshot identity")
        props={r["name"]:r["text"].strip() for r in rows}
        require(bool(props["meminfo"]),"missing process memory snapshot")
        match=re.fullmatch(r"([0-9a-f]{64})\s+[^\n]*base\.apk",props["apk_sha256"])
        require(match is not None,"invalid APK hash output")
        props["apk_sha256"]=match[1];del props["meminfo"]
        return rows[0]["pid"],rows[0]["elapsedMs"],props
    pid,lo,a=phase("START");pid2,hi,b=phase("END")
    require(pid==pid2 and lo<hi and a==b,"shell device, process or APK changed")
    require(a["model"].upper().startswith("SM-S908") and a["qemu"] in ("","0") and a["abi"].startswith(("arm64","armeabi")) and a["sdk"].isdigit() and int(a["sdk"])>=31 and bool(a["fingerprint"]),"wrong or incomplete physical device identity")
    meta={"mode":"memory","pid":str(pid),"start_uptime_ms":str(lo),"end_uptime_ms":str(hi),"qualification":"SHIZUKU_SHELL_OBSERVED_NOT_HARDWARE_ATTESTED"}
    shell={"model":a["model"],"fingerprint":a["fingerprint"],"ro.build.version.sdk":a["sdk"],"ro.product.cpu.abi":a["abi"],"ro.kernel.qemu":a["qemu"]}
    return meta,shell,a["apk_sha256"]
