"""Plan I warm-session screen runner.

One source geometry owns exactly one player/decoder while HUD windows switch.
One raw instrumentation result/trace is sealed per session. Logical cases
may reference one common control observation; unique observations are counted
separately. Cold/repeat/endurance gates remain isolated.
"""
import collections
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time
import rust_feed_benchmark as rust
import ci_resume

MAX_WINDOWS=24
require=rust.require

def eligible(job):
    return job["kind"]=="screen" and job["feeds"]>0

def state(job,case):
    return (job["scope"],case["variant"])

def source_key(job):
    return tuple(job[k] for k in ("profile_id","quality","fps","feeds"))

def sessions(jobs):
    grouped=collections.defaultdict(list)
    for j in jobs:
        if eligible(j):grouped[source_key(j)].append(j)
    out=[]
    for key,group in sorted(grouped.items()):
        # Pack matched logical groups intact. Controls are only shared within
        # this exact source/guest/player session, never across different jobs.
        current=[];states=set()
        for j in group:
            needed={state(j,c) for c in rust.cases(j)}
            if current and len(states|needed)>MAX_WINDOWS:
                out.append(make_session(current));current=[];states=set()
            current.append(j);states|=needed
        if current:out.append(make_session(current))
    return out

def make_session(jobs):
    require(jobs and all(eligible(j) and source_key(j)==source_key(jobs[0]) for j in jobs),"incompatible session")
    ordered=list(dict.fromkeys(state(j,c) for j in jobs for c in rust.cases(j)))
    require(len(ordered)<=MAX_WINDOWS,"session window budget")
    # Deterministically counterbalance groups as already ordered by cases().
    ident=hashlib.sha256("|".join(j["id"] for j in jobs).encode()).hexdigest()[:20]
    return dict(id="continuous-"+ident,jobs=[j["id"] for j in jobs],
                source=list(source_key(jobs[0])),protocol=jobs[0].get("protocol"),windows=[list(x) for x in ordered])

def units(jobs):
    return ([dict(session=s,jobs=s["jobs"],seconds=(10 if s["protocol"]=="short-v1" else 60)*len(s["windows"])+10*len(s["windows"])+60)
             for s in sessions(jobs)] +
            [dict(jobs=[j["id"]],seconds=sum(len(rust.speeds(j))*rust.phase_ms(j,c)//1000+45 for c in rust.cases(j)))
             for j in jobs if not eligible(j)])

def parse_session(directory,session,lookup):
    directory=Path(directory)
    result=(directory/"session.txt").read_text(errors="replace")
    require(result.splitlines().count("OK (1 test)")==1 and not re.search(
        "FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed|WATCHDOG_TIMEOUT|PROCESS_RETURN_CODE",result),
        "continuous instrumentation failure or missing exact footer")
    lines=(directory/"session.log").read_text(errors="replace").splitlines()
    windows=[];active=None
    for line in lines:
        if "PLAN_I_WINDOW_BEGIN " in line:
            f=rust.fields(line)
            require(active is None and int(f["index"])==len(windows),"wrong window begin/order")
            active=(f,[])
        elif "PLAN_I_WINDOW_END " in line:
            f=rust.fields(line)
            require(active is not None and f==active[0],"wrong window end")
            windows.append(active);active=None
        elif active is not None:active[1].append(line)
    require(active is None and [[f["scope"],f["variant"]] for f,_ in windows]==session["windows"],"window inventory mismatch")
    mapping={}
    for index,(f,window) in enumerate(windows):
        barrier=rust.one(window,"PLAN_I_TRANSITION_READY ")
        require(barrier["index"]==str(index) and barrier["scope"]==f["scope"] and
                barrier["variant"]==f["variant"] and barrier["activeDecoders"]=="1",
                "missing verified HUD transition")
    for jid in session["jobs"]:
        j=lookup[jid]
        require(source_key(j)==tuple(session["source"]),"session workload drift")
        for c in rust.cases(j):
            k=state(j,c)
            if k in mapping:continue
            index=session["windows"].index(list(k))
            measured=rust.parse_playback_lines(windows[index][1],j,c,True,session=lines)
            measured["observation_id"]=session["id"]+":"+str(index)
            mapping[k]=measured
    require(len(mapping)==len(windows),"unused or missing window")
    return mapping

def file_hashes(path):
    return {ext:rust.digest(path/("session."+ext)) for ext in ("txt","log")}

def install():
    rust.adb("wait-for-device",timeout=120)
    rust.adb("install","-r","-t",str(rust.APK),timeout=300)
    rust.adb("install","-r","-t",str(rust.TEST_APK),timeout=300)

def guest_identity(profile):
    rust.adb("wait-for-device",timeout=120)
    require(rust.adb("shell","getprop","ro.kernel.qemu")=="1","not an emulator")
    return [profile,rust.adb("shell","getprop","ro.build.version.sdk"),
        rust.adb("shell","getprop","ro.product.cpu.abi"),
        rust.adb("shell","cat","/sys/devices/system/cpu/online"),
        re.search(r"MemTotal:\s+(\d+)",rust.adb("shell","cat","/proc/meminfo")).group(1)]

def run_session(session,lookup,out,source,bundle,apks):
    out=Path(out);directory=out/session["id"];directory.mkdir(parents=True,exist_ok=True)
    guest=guest_identity(session["source"][0])
    seal=dict(schema=1,source=source,bundle=rust.digest(bundle),apks=apks,guest=guest,session=session)
    manifest=directory/"session.json"
    measured=None
    if manifest.is_file():
        try:
            old=ci_resume.read(manifest)
            require(all(old.get(k)==v for k,v in seal.items()) and old["raw"]==file_hashes(directory),"checkpoint identity mismatch")
            measured=parse_session(directory,session,lookup)
            print("REUSED VERIFIED",session["id"],flush=True)
        except (ValueError,KeyError,OSError,TypeError):
            history=directory/"previous-attempts"/str(time.time_ns())
            history.mkdir(parents=True)
            for f in directory.iterdir():
                if f.is_file():f.rename(history/f.name)
    if measured is None:
        for pkg in ("app.apexview_custom","app.apexview_custom.test"):
            rust.adb("shell","am","force-stop",pkg,check=False)
            require(rust.adb("shell","pm","clear",pkg)=="Success","session reset failed")
        rust.adb("logcat","-G","32M",check=False);rust.adb("logcat","-c")
        _,quality,fps,feeds=session["source"]
        first_scope,first_variant=session["windows"][0]
        command=["adb","shell","am","instrument","-w","-e","class",rust.CLASS+"#pairedProductionMapAndTowerTrialsWithClearVideo",
            "-e","overlayScope",first_scope,"-e","overlayProof",f"feeds{fps}","-e","overlayRunKind","screen",
            "-e","feedCount",str(feeds),"-e","feedQuality",quality,"-e","feedCase",first_variant,
            "-e","planIHudMetrics","true","-e","pitwallClearEmulatorCodecProof","true",
            "-e","planISequence",",".join(":".join(x) for x in session["windows"]),rust.RUNNER]
        if session["protocol"]=="short-v1":command[-1:-1]=["-e","planIShortProtocol","true"]
        print("START",session["id"],session["source"],len(session["windows"]),flush=True)
        with (directory/"session.log").open("w") as log:
            logger=subprocess.Popen(["adb","logcat","-v","threadtime","-s","PitwallFeedBench:I","PitwallOverlayTrial:I",
                "ApexviewSingleDecoder:I","PitwallOverlayPerf:I","PitwallPlanI:I","PitwallHudPresent:I","AndroidRuntime:E","*:S"],
                stdout=log,stderr=subprocess.STDOUT)
            try:
                with (directory/"session.txt").open("w") as result:
                    try:
                        proc=subprocess.run(command,stdout=result,stderr=subprocess.STDOUT,timeout=180+(55 if session["protocol"]=="short-v1" else 95)*len(session["windows"]))
                        if proc.returncode:result.write(f"\nPROCESS_RETURN_CODE={proc.returncode}\n")
                    except subprocess.TimeoutExpired:result.write("\nWATCHDOG_TIMEOUT\n")
            finally:
                time.sleep(.5);logger.terminate()
                try:logger.wait(5)
                except subprocess.TimeoutExpired:logger.kill();logger.wait()
        measured=parse_session(directory,session,lookup)
        ci_resume.dump(manifest,dict(seal,raw=file_hashes(directory)))
    # Only a fully sealed session may produce logical shard records. A shared
    # control is a reference to the same observation, not a new measurement.
    for jid in session["jobs"]:
        j=lookup[jid];dest=out/("rust-feed-"+jid);dest.mkdir(parents=True,exist_ok=True)
        (dest/"pitwall-guest-identity.txt").write_text("|".join(guest)+"\n")
        require(rust.validate_guest(dest,j["profile_id"])==guest,"guest identity mismatch")
        cases=rust.cases(j)
        records=[dict(case=c,**measured[state(j,c)]) for c in cases]
        ci_resume.dump(dest/"shard.json",dict(schema=2,source=source,bundle=seal["bundle"],apks=apks,
            guest=guest,emulator=True,job=j,expected=cases,records=records,continuous=session["id"]))
    return True
