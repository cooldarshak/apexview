"""Read sealed trial logs; isolate like-for-like candidate comparisons.

This reports submission rates, not display FPS or physical acceptance.
Never rank an unsupported, mixed/fallback or unmeasured candidate as a win.
One screening pair cannot establish causality or sustained performance.
"""
import argparse
import json
import re
from pathlib import Path
from emulator_shards import verify

LABELS = {
    "atlas50": {1:"individual GLES textures",2:"atlas",3:"atlas + ES3 instancing",
                4:"atlas + partial damage",5:"atlas + ADPF"},
    "coord50": {1:"independent atlas tickers",2:"coordinated atlas tickers"},
}
COUNTER = {("atlas50",2):"atlasFrames",("atlas50",3):"instancedFrames",
           ("atlas50",4):"damagedFrames",("atlas50",5):"hintedFrames",
           ("coord50",2):"coordinatedTicks"}

def number(row,key):
    return int(row[key])

def stats(row):
    result={}
    for phase in ("1x","15x"):
        elapsed=number(row,"videoPhase"+phase+"Ms")
        if elapsed<=0: raise ValueError("nonpositive measurement")
        result["submitted_"+phase+"_per_s"]=round(number(row,"videoSubmitted"+phase)*1000/elapsed,3)
        result["codec_"+phase+"_per_s"]=round(number(row,"videoCodecCallbacks"+phase)*1000/elapsed,3)
    result["cpu_core_pct"]=round(number(row,"cpuMs")*100/number(row,"elapsedMs"),2)
    result["pss_before_mib"]=round(number(row,"pssBeforeKiB")/1024,2)
    result["pss_after_mib"]=round(number(row,"pssAfterKiB")/1024,2)
    result["window_p95_ms"]=round(number(row,"p95Ns")/1e6,3)
    result["window_gpu_p95_ms"]=None if number(row,"gpuP95Ns")<0 else round(number(row,"gpuP95Ns")/1e6,3)
    swaps=number(row,"overlaySwaps")
    if swaps<=0: raise ValueError("missing overlay swap evidence")
    result["draw_calls_per_swap"]=round(number(row,"overlayDrawCalls")/swaps,3)
    result["uploads_per_swap"]=round(number(row,"overlayUploads")/swaps,3)
    result["atlas_fraction"]=round(number(row,"atlasFrames")/swaps,4)
    result["overlay_swaps"]=swaps
    return result

def activation(row,proof,trial):
    swaps=number(row,"overlaySwaps")
    if trial==1: return "CONTROL"
    count=number(row,COUNTER[proof,trial])
    if count<=0: return "NOT_ACTIVE"
    # A partial update is expected only on frames with a small changed region.
    # Even then, report duty cycle; no inference from presence alone.
    if trial==4 and proof=="atlas50": return "ACTIVE_DAMAGE"
    if number(row,"atlasFallbackFrames")>0: return "MIXED_ATLAS_FALLBACK"
    if proof=="coord50": return "ACTIVE_COORDINATOR"
    return "ACTIVE" if count==swaps else "MIXED_ACTIVATION"

def compare(rows):
    indexed={}
    for row in rows:
        proof=row.get("proof")
        if proof not in LABELS: continue
        key=(proof,row["scope"],int(row["trial"]))
        if key in indexed: raise ValueError("duplicate trial "+str(key))
        indexed[key]=row
    result=[]
    for (proof,scope,trial),row in sorted(indexed.items()):
        if trial==1: continue
        baseline=1 if proof=="coord50" or trial==2 else 2
        control=indexed[proof,scope,baseline]
        a,b=stats(control),stats(row)
        status=activation(row,proof,trial)
        control_status=activation(control,proof,baseline)
        if control_status not in ("CONTROL","ACTIVE"):
            status="CONTROL_NOT_FULLY_ACTIVE"
        delta={key:round(b[key]-a[key],3) for key in a if a[key] is not None and b[key] is not None}
        result.append(dict(proof=proof,scope=scope,candidate=LABELS[proof][trial],
            control=LABELS[proof][baseline],activation=status,control_activation=control_status,
            candidate_metrics=b,control_metrics=a,delta=delta,
            candidate_active_count=number(row,COUNTER[proof,trial]),
            conclusion="SCREENING_ONLY_NO_ACCEPTANCE"))
    return result

def read_rows(directory):
    for p in sorted(directory.glob("pitwall-overlay-production-*.txt")):
        for line in p.read_text().splitlines():
            if "PitwallOverlayTrial" in line and " fixture=" in line:
                yield dict(re.findall(r"(\w+)=([^\s]+)",line))

def report(root,layout,proof,source):
    verify(root,layout,proof,source)
    out=[]
    for p in sorted(Path(root).glob("*/pitwall-shard-manifest.json")):
        manifest=json.loads(p.read_text())
        mode=manifest["mode"]
        if mode not in ("full","hud50"): continue
        rows=compare(read_rows(p.parent))
        if len(rows)!=9: raise ValueError("incomplete HUD comparison inventory")
        out.append(dict(profile=manifest["profile"],mode=mode,source=source,comparisons=rows))
    return dict(note="Emulator clear synthetic video submissions; not display FPS. One pair per candidate and profile; no physical or sustained acceptance.",runs=out)

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("root");p.add_argument("layout")
    p.add_argument("proof",choices=["0","1"]);p.add_argument("source");p.add_argument("output")
    a=p.parse_args()
    Path(a.output).write_text(json.dumps(report(a.root,a.layout,a.proof=="1",a.source),indent=2)+"\n")
