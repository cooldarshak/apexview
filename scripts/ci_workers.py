"""Duration-balanced emulator workers. Keep logical shard IDs and raw evidence."""
import collections
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import emulator_shards as g0
import rust_feed_benchmark as rust

G0_WORKERS_PER_PROFILE = 10
CRITICAL_MODES={"integration","minified","route-soak","tls-only"}

def weight(kind, row):
    if kind == "rust":
        return 15 + sum(720 if c["runKind"] == "endurance" else (rust.phase_ms(row,c)*2/1000+35)
                        for c in rust.cases(row))
    mode = row["mode"]
    if mode == "minified": return 300
    if mode == "route-soak": return 750
    if mode in ("integration", "tls-only"): return 480
    if mode == "smoke25": return 45 + 8 * len(g0.expected_trials(mode))
    return 45 + 90 * len(g0.expected_trials(mode))

def logical(kind, layout, proof, tier="exhaustive"):
    if kind=="rust":return rust.matrix(tier)["include"]
    if kind not in ("g0","g0critical","g0perf"):raise ValueError(kind)
    rows=g0.matrix(layout,proof)["include"]
    if kind=="g0critical":return [r for r in rows if r["mode"] in CRITICAL_MODES]
    if kind=="g0perf":return [r for r in rows if r["mode"] not in CRITICAL_MODES]
    return rows

def row_id(kind, row):
    return row["id"] if kind == "rust" else row["artifact_id"]

def plan(kind, layout="parallel", proof=True, tier="exhaustive"):
    rows = logical(kind, layout, proof,tier)
    workers = []
    for profile in dict.fromkeys(r["profile_id"] for r in rows):
        group = [r for r in rows if r["profile_id"] == profile]
        # Keep full diagnostic runs independent of split proof jobs.
        full = [r for r in group if kind != "rust" and r["mode"] == "full"]
        group = [r for r in group if r not in full]
        # Pack by a wall-clock target, not a fixed worker count. Existing
        # indivisible exhaustive shards may exceed the target; report that.
        cap=1200 if kind=="rust" else 900
        bins=[]
        for row in sorted(group,key=lambda r:(-weight(kind,r),row_id(kind,r))):
            seconds=weight(kind,row)
            compatible=[b for b in bins if b["seconds"]+seconds<=cap]
            if kind=="g0critical":compatible=[] # integration, soak, minified in parallel
            slot=max(compatible,key=lambda b:b["seconds"]) if compatible else None
            if slot is None:
                slot={"rows":[],"seconds":0};bins.append(slot)
            slot["rows"].append(row);slot["seconds"]+=seconds
        bins.extend({"rows":[r],"seconds":weight(kind,r)} for r in full)
        for i,b in enumerate(bins):
            first=b["rows"][0]
            workers.append(dict(id=f"{profile}-{kind}-w{i+1:02}",profile_id=profile,
                **{k:first[k] for k in ("api","target","arch","device","ram")},
                logical_ids=[row_id(kind,r) for r in b["rows"]],
                estimated_seconds=b["seconds"]))
    workers.sort(key=lambda r:(-r["estimated_seconds"],r["id"]))
    expected=collections.Counter(row_id(kind,r) for r in rows)
    actual=collections.Counter(x for w in workers for x in w["logical_ids"])
    if expected!=actual or any(n!=1 for n in actual.values()):
        raise ValueError("worker plan lost or duplicated a logical shard")
    if len(workers)>256:raise ValueError("Actions matrix exceeds 256 jobs")
    if any(w["estimated_seconds"]>5*3600 for w in workers):
        raise ValueError("worker estimate exceeds 5h safety budget")
    return {"include":workers}

def run_g0(row,dest,source,bundle,proof,index):
    # Retain signed upgrade proof, with clean packages for every logical shard.
    if index:
        for pkg in ("app.apexview_custom.test","app.apexview_custom"):
            rust.adb("shell","am","force-stop",pkg,check=False)
            if "package:" in rust.adb("shell","pm","path",pkg,check=False):
                if rust.adb("uninstall",pkg,timeout=120)!="Success":
                    raise RuntimeError("package reset failed: "+pkg)
    env=dict(os.environ,RUNNER_TEMP=str(dest),PITWALL_GATE_LEDGER=str(dest/"pitwall-gate-ledger.txt"),
        PITWALL_TEST_PROFILE=row["profile_id"],PITWALL_MINIFIED_NATIVE_PROOF=str(int(proof)))
    ok=subprocess.run(["bash","scripts/run_rendernode_instrumentation.sh",row["mode"]],env=env).returncode==0
    if ok: g0.seal(dest,row["profile_id"],row["mode"],proof,source,bundle)
    return ok

def run_rust(row,dest,source,bundle,prepared):
    for pkg in ("app.apexview_custom.test","app.apexview_custom"):
        if "package:" in rust.adb("shell","pm","path",pkg,check=False):
            rust.adb("shell","am","force-stop",pkg)
            if rust.adb("shell","pm","clear",pkg)!="Success":
                raise RuntimeError("app state reset failed: "+pkg)
    return rust.run_job(row,dest,source,bundle,prepared=prepared)

def run(kind, worker, output, source, bundle, layout, proof,tier="exhaustive"):
    output=Path(output).resolve()
    output.mkdir(parents=True,exist_ok=True)
    bundle=str(Path(bundle).resolve())
    rows={row_id(kind,r):r for r in logical(kind,layout,proof,tier)}
    selected=next(w for w in plan(kind,layout,proof,tier)["include"] if w["id"]==worker)
    failures=[]
    start=time.monotonic()
    prepared=False
    for index,key in enumerate(selected["logical_ids"]):
        row=rows[key]
        name=("rust-feed-"+key if kind=="rust" else f'g0-instrumentation-api-{row["api"]}-{key}')
        dest=output/name
        dest.mkdir(exist_ok=False)
        print(f"WORKER {worker} START {key}",flush=True)
        try:
            if kind=="rust":
                ok=run_rust(row,dest,source,bundle,prepared)
                prepared=(dest/"shard.json").is_file()
            else:
                ok=run_g0(row,dest,source,bundle,proof,index)
            if not ok: failures.append(key)
        except Exception as exc:
            (dest/"worker-error.txt").write_text(str(exc)+"\n")
            failures.append(key)
            if kind=="rust": prepared=False
        print(f"WORKER {worker} END {key} failed={key in failures}",flush=True)
        (output/"worker-progress.json").write_text(json.dumps(dict(worker=worker,source=source,
             planned=selected["logical_ids"],attempted=index+1,failed=failures,
             elapsed_seconds=round(time.monotonic()-start)))+"\n")
    return not failures

def flatten(root):
    """Restore original artifact layout, rejecting duplicate logical IDs."""
    root=Path(root)
    for worker in sorted(root.glob("*-worker-*")):
        if not worker.is_dir(): continue
        for shard in sorted(worker.iterdir()):
            if not shard.is_dir(): continue
            if not re.fullmatch(r"(?:g0-instrumentation-api-|rust-feed-)[A-Za-z0-9_-]+",shard.name):
                raise ValueError("unexpected worker artifact path "+str(shard))
            dest=root/shard.name
            if dest.exists(): raise ValueError("duplicate logical shard "+shard.name)
            shard.rename(dest)

def main():
    action,*args=sys.argv[1:]
    if action=="plan":
        kind,layout,proof,*tier=args
        print(json.dumps(plan(kind,layout,proof=="1",*(tier or ["exhaustive"])),separators=(",",":")))
    elif action=="run":
        kind,worker,out,source,bundle,layout,proof,*tier=args
        sys.exit(0 if run(kind,worker,out,source,bundle,layout,proof=="1",*(tier or ["exhaustive"])) else 1)
    elif action=="estimate":
        tier=args[0];workers=plan("rust",tier=tier)["include"];rows=logical("rust","parallel",True,tier)
        print(f"Research tier: {tier}; {sum(len(rust.cases(r)) for r in rows)} cases; {len(workers)} workers; longest estimated workload {max(w['estimated_seconds'] for w in workers)/60:.1f} min; aggregate estimated runner hours {sum(w['estimated_seconds'] for w in workers)/3600:.1f}. Not a wall-clock guarantee.")
    elif action=="flatten": flatten(args[0])
    else: raise ValueError(action)
if __name__=="__main__":main()
