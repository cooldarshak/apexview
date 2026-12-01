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
                4:"atlas + partial damage",5:"atlas + ADPF",6:"atlas + independent raw marker surface",
                7:"atlas + Swappy",8:"atlas + fine tower regions"},
    "coord50": {1:"independent atlas tickers",2:"coordinated atlas tickers"},
    "surface50": {1:"complete panel window control",2:"independent complete panel SurfacePackage",3:"combined complete panel SurfacePackage"},
    "raw50": {1:"window GLES markers and Compose panel control",2:"complete independent raw panels",3:"one combined raw GLES panel"},
}
COUNTER = {("atlas50",2):"atlasFrames",("atlas50",3):"instancedFrames",
           ("atlas50",4):"damagedFrames",("atlas50",5):"hintedFrames",
           ("coord50",2):"coordinatedTicks",("atlas50",6):"rawViews",
           ("atlas50",7):"swappyFrames",("atlas50",8):"fineFrames",
           ("surface50",2):"panelDraws",("surface50",3):"panelDraws",("raw50",2):"fullRawViews",("raw50",3):"fullRawViews"}

for _family in ("atlas","coord","surface","raw"):
    LABELS[_family+"25"]=dict(LABELS[_family+"50"])
for (_proof,_trial),_counter in list(COUNTER.items()):
    COUNTER[_proof.replace("50","25"),_trial]=_counter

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
    result["window_p95_ms"]=None if number(row,"p95Ns")<0 else round(number(row,"p95Ns")/1e6,3)
    result["window_gpu_p95_ms"]=None if number(row,"gpuP95Ns")<0 else round(number(row,"gpuP95Ns")/1e6,3)
    swaps=number(row,"overlaySwaps")
    if swaps<=0 and row["proof"] not in ("surface50","surface25"): raise ValueError("missing overlay swap evidence")
    result["draw_calls_per_swap"]=round(number(row,"overlayDrawCalls")/swaps,3) if swaps else None
    result["uploads_per_swap"]=round(number(row,"overlayUploads")/swaps,3) if swaps else None
    result["atlas_fraction"]=round(number(row,"atlasFrames")/swaps,4) if swaps else None
    result["overlay_swaps"]=swaps
    return result

def activation(row,proof,trial):
    swaps=number(row,"overlaySwaps")
    if trial==1:
        if row.get("atlasRequested")=="true" and (swaps<=0 or number(row,"atlasFallbackFrames")!=0 or number(row,"atlasFrames")!=swaps):
            return "MIXED_ATLAS_FALLBACK"
        return "CONTROL"
    count=number(row,COUNTER[proof,trial])
    if proof in ("surface50","surface25","raw50","raw25"):
        # Match the instrumentation's complete-panel owner inventory. A
        # positive draw count from only one panel is not a BOTH activation.
        scope=row["scope"]
        if scope not in ("MAP","TOWER","BOTH"):
            raise ValueError("invalid panel scope")
        if trial==3 and scope!="BOTH":
            raise ValueError("combined panel requires BOTH scope")
        expected=2 if scope=="BOTH" and trial==2 else 1
        if count<=0: return "NOT_ACTIVE"
        if proof.startswith("surface"):
            owners=number(row,"panelActive")
            return "ACTIVE_EMBEDDED_PANEL" if owners==expected and number(row,"panelArea")>0 else "MIXED_ACTIVATION"
        return "ACTIVE_COMPLETE_RAW" if count==expected and swaps>0 else "MIXED_ACTIVATION"
    if count<=0: return "NOT_ACTIVE"
    # A partial update is expected only on frames with a small changed region.
    # Even then, report duty cycle; no inference from presence alone.
    if number(row,"atlasFallbackFrames")>0: return "MIXED_ATLAS_FALLBACK"
    if trial==4 and proof in ("atlas50","atlas25"): return "ACTIVE_DAMAGE"
    if trial==6 and proof in ("atlas50","atlas25"): return "ACTIVE_RAW_MARKERS"
    if trial==8 and proof in ("atlas50","atlas25"): return "ACTIVE_FINE_REGIONS" if count==swaps else "MIXED_ACTIVATION"
    if proof in ("coord50","coord25"): return "ACTIVE_COORDINATOR"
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
        baseline=1 if proof in ("coord50","surface50","coord25","surface25","raw50","raw25") or trial==2 else 2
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
        expected_by_mode={"full":44,"raw50":4,"raw25":4,"hud50":14,"surface50":4,"hud-map50":6,"hud-tower50":7,"hud-combined50":5,
                          "hud-map25":6,"hud-tower25":7,"hud-combined25":5}
        if mode not in expected_by_mode: continue
        rows=compare(read_rows(p.parent))
        expected=expected_by_mode[mode]
        if len(rows)!=expected: raise ValueError(f"incomplete HUD comparison inventory {mode}: {len(rows)} != {expected}")
        out.append(dict(profile=manifest["profile"],mode=mode,source=source,comparisons=rows))
    return dict(note="Emulator clear synthetic video submissions; not display FPS. One pair per candidate and profile; no physical or sustained acceptance.",runs=out)

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("root");p.add_argument("layout")
    p.add_argument("proof",choices=["0","1"]);p.add_argument("source");p.add_argument("output")
    a=p.parse_args()
    Path(a.output).write_text(json.dumps(report(a.root,a.layout,a.proof=="1",a.source),indent=2)+"\n")
