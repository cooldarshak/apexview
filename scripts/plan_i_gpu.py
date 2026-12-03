"""Actual per-EGL-owner feature evidence for Plan I trace schema 4.

Negative capability is not a successful renderer comparison. EGL presentation
timestamps qualify only the independently owned clear HUD surface, never video
or protected scanout. Legacy measurement schemas remain unchanged.
"""
import collections
import rust_feed_benchmark as rust
require=rust.require
SUM={"swaps":"overlaySwaps","atlas":"atlasFrames","atlasFallback":"atlasFallbackFrames",
     "instances":"instancedFrames","damage":"damagedFrames","hints":"hintedFrames",
     "swappy":"swappyFrames","fine":"fineFrames","coordinated":"coordinatedTicks",
     "shared":"sharedTicks","drawCalls":"overlayDrawCalls","uploads":"overlayUploads",
     "incrementalUploads":"incrementalUploads","fenceCompleted":"gpuFenceCompleted",
     "fenceSkipped":"gpuFenceSkipped","fenceFailed":"gpuFenceFailed","presentRequested":"hudPresentRequested",
     "presentCompleted":"hudPresentCompleted","presentInvalid":"hudPresentInvalid","presentQueryFailed":"hudPresentQueryFailed",
     "presentExpired":"hudPresentExpired","presentIdFailed":"hudPresentIdFailed"}
MAX={"textureBytes":"maxWorkerTextureBytes","scratchBytes":"maxWorkerUploadScratchBytes",
     "fenceSupported":"gpuFenceSupported","fenceMaxNs":"maxGpuFenceObservationNs",
     "presentSupported":"hudPresentSupported","presentMaxNs":"hudPresentMaxDelayNs"}
FLAGS={"atlas":"atlasRequested","instancing":"instancingRequested","damage":"damageRequested",
       "coordinated":"coordinatedRequested","hints":"hints","raw":"rawRequested",
       "swappy":"swappyRequested","fullRaw":"fullRawRequested","combinedRaw":"combinedRaw"}
OFF={"atlas":("atlas","atlasFallback"),"instancing":("instances",),"damage":("damage",),
     "hints":("hints",),"swappy":("swappy",),"coordinated":("coordinated","shared"),
     "fineTower":("fine",)}
FRAME_COUNTS=("atlas","atlasFallback","instances","damage","hints","swappy","fine")
def expected_hosts(v,scope):
    return int(scope in ("MAP","BOTH") and v["mapBackend"]=="GLES")+int(scope in ("TOWER","BOTH") and v["towerBackend"]=="GLES")

def parse(lines,aggregate,variant,scope):
    for key,field in FLAGS.items():require(aggregate[field]==rust.truth(variant.get(key)),"wrong requested feature "+key)
    require(aggregate["fineTower"]==rust.truth(variant.get("fineTower") and scope in ("TOWER","BOTH")),"wrong fine feature")
    owners=[]
    for l in lines:
        if "PLAN_I_GPU_OWNER " not in l:continue
        raw=rust.fields(l)
        require(raw["host"] in ("RAW_SURFACE","TEXTURE") and raw["role"],"invalid GPU owner")
        x={k:int(raw[k]) for k in (*SUM,*MAX)}
        require(all(v>=0 for v in x.values()),"negative GPU counter")
        require(all(x[k]<=x["swaps"] for k in FRAME_COUNTS) and x["atlas"]+x["atlasFallback"]<=x["swaps"],"invalid per-owner frame counters")
        require(x["fenceSupported"] in (0,1) and x["presentSupported"] in (0,1),"invalid capability bits")
        require(x["incrementalUploads"]<=x["uploads"],"incremental uploads exceed uploads")
        require(raw["host"]=="RAW_SURFACE" or x["presentRequested"]==x["presentCompleted"]==0,"texture cannot claim actual present")
        if not x["fenceSupported"]:require(not any(x[k] for k in ("fenceCompleted","fenceSkipped","fenceFailed","fenceMaxNs")),"unsupported fence has observations")
        if not x["presentSupported"]:require(not any(x[k] for k in ("presentRequested","presentCompleted","presentInvalid","presentQueryFailed","presentExpired","presentIdFailed","presentMaxNs")),"unsupported present has observations")
        # Asynchronous polls may complete a previous submission just after the
        # phase baseline. Do not falsely equate their counts to this window's FPS.
        for flag,counters in OFF.items():
            if not variant.get(flag) or (flag=="fineTower" and scope=="MAP"):require(all(x[k]==0 for k in counters),"feature active when OFF: "+flag)
        if variant.get("atlas"):require(x["atlas"]+x["atlasFallback"]==x["swaps"],"atlas owner accounting")
        owners.append(dict(role=raw["role"],host=raw["host"],**x))
    expected=expected_hosts(variant,scope)
    if variant.get("combinedRaw") and expected==2:expected=1
    require(len(owners)==expected and len({(x["role"],x["host"]) for x in owners})==len(owners),"missing or duplicate GPU owner")
    for k,a in SUM.items():
        if a in aggregate:require(sum(x[k] for x in owners)==int(aggregate[a]),"GPU sum mismatch "+a)
    for k,a in MAX.items():
        if a in aggregate:require(max((x[k] for x in owners),default=0)==int(aggregate[a]),"GPU max mismatch "+a)
    issues=[]
    for x in owners:
        role=x["role"];n=x["swaps"]
        if not n:issues.append(role+":NO_SWAPS")
        if x["host"]!="RAW_SURFACE" and variant.get("raw"):issues.append(role+":RAW_HOST_FALLBACK")
        if x["host"]=="RAW_SURFACE" and not variant.get("raw"):raise ValueError("unexpected raw owner")
        for flag,k in (("atlas","atlas"),("instancing","instances"),("hints","hints"),("swappy","swappy")):
            if variant.get(flag) and x[k]!=n:issues.append(role+":"+flag.upper()+"_PARTIAL")
        if variant.get("damage") and x["damage"]==0:issues.append(role+":DAMAGE_NOT_OBSERVED")
        if variant.get("fineTower") and ("tower" in role.lower() or variant.get("combinedRaw")) and x["fine"]==0:issues.append(role+":FINE_TOWER_INACTIVE")
        x["gpu_completion_qualification"]="FENCE_POLL_UPPER_BOUND" if x["fenceCompleted"] else "UNAVAILABLE"
        x["hud_present_qualification"]="EGL_CLEAR_HUD_TIMESTAMP_NOT_VIDEO_SCANOUT" if x["host"]=="RAW_SURFACE" and x["presentCompleted"] else "UNAVAILABLE"
    return dict(owners=owners,issues=sorted(set(issues)),qualification="PER_EGL_OWNER_CLEAR_RESEARCH_CUMULATIVE_LIFETIME")

FEATURES=("atlas","instancing","damage","hints","swappy","coordinated","fineTower","raw","fullRaw","combinedRaw")
def effective(v,scope):
    d={k:bool(v.get(k)) for k in FEATURES}
    d.update({k:v.get(k,default) for k,default in dict(map="TRACK",foreground="FULL",rowOffscreen=True,
        plainMap=False,plainTower=False,fullTowerRedraw=False,panelStrategy=0).items()})
    d["mapBackend"]=v["mapBackend"] if scope in ("MAP","BOTH") else "NOT_APPLICABLE"
    d["towerBackend"]=v["towerBackend"] if scope in ("TOWER","BOTH") else "NOT_APPLICABLE"
    if scope=="MAP":d.update(fineTower=False,plainTower=False,rowOffscreen=True,fullTowerRedraw=False)
    if scope=="TOWER":d.update(plainMap=False,foreground="FULL")
    return d

def contrasts(scope):
    """Deduplicate only mathematically identical effective configuration keys.
    Keep all named variants in the original screen inventory."""
    import itertools
    unique={}
    for name,v in rust.ALL_VARIANTS.items():
        if scope in v["scopes"]:
            spec=effective(v,scope);unique.setdefault(tuple(sorted(spec.items())),(name,spec))
    out=[]
    for (a,x),(b,y) in itertools.combinations(unique.values(),2):
        diff=[k for k in x if x[k]!=y[k]]
        if len(diff)==1 and diff[0] in FEATURES:
            feature=diff[0]
            out.append((feature,b,a) if x[feature] else (feature,a,b))
    return sorted(out)

def same_session_pairs(sessions):
    return {(tuple(s["source"]),scope,a,b) for s in sessions for scope in ("MAP","TOWER","BOTH")
        for a in [w[1] for w in s["windows"] if w[0]==scope]
        for b in [w[1] for w in s["windows"] if w[0]==scope] if a!=b}

def additional_groups(jobs):
    import plan_i,plan_i_continuous as cont
    # Independent GPU effects are explicitly matched on the two priority
    # devices at both source rates, without rerunning a pair already in
    # the same continuous session. Each added group keeps the Compose control.
    existing=same_session_pairs(cont.sessions(jobs))
    out=[]
    for profile in rust.PROOF_PROFILES:
        for fps in (25,50):
            for scope in ("MAP","TOWER","BOTH"):
                source=(profile,"sd576",fps,1)
                for feature,off,on in contrasts(scope):
                    if (source,scope,off,on) in existing:continue
                    style=rust.ALL_VARIANTS[off].get("map","TRACK")
                    control=plan_i.CONTROL[style]
                    variants=list(dict.fromkeys((control,off,on)))
                    j=plan_i.make_job(profile,"sd576",fps,1,scope,"screen",
                        "feature-"+feature+"-"+off+"-"+on,control_variant=control,plan_i_variants=variants)
                    j.update(id="v2-"+j["id"],tier="plan_i_v2",protocol="short-v1",feature_contrast=[feature,off,on])
                    out.append(j)
    return out

def comparison_ledger(jobs,results):
    import plan_i_evidence as evidence
    groups=collections.defaultdict(list)
    required=set()
    for j in jobs:
        if j["kind"]=="screen" and j["feeds"]>0 and j["scope"]!="OFF":
            required.add((j["profile_id"],j["quality"],j["fps"],j["feeds"],j["scope"]))
    for r in results:
        j=r["job"]
        if j["kind"]=="screen" and j["feeds"]>0 and j["scope"]!="OFF":
            groups[(j["profile_id"],j["quality"],j["fps"],j["feeds"],j["scope"])].append(r)
    report=[]
    for workload in sorted(required):
        rows=groups[workload];scope=workload[-1]
        by_session=collections.defaultdict(dict)
        for r in rows:
            if not evidence.active(r) or not r.get("observation_id"):continue
            key=r["observation_id"].rsplit(":",1)[0]
            # Same run/artifact/raw identity, not just a reused session name.
            origin=r.get("origin",{})
            key=(key,evidence.seal(origin),evidence.seal(r.get("raw_digest",{})),evidence.seal(r.get("measurement_identity")))
            by_session[key][r["case"]["variant"]]=r
        for feature,off,on in contrasts(scope):
            pairs=[]
            for observed in by_session.values():
                if off not in observed or on not in observed:continue
                a,b=observed[on],observed[off]
                if (a.get("fixtureSha256"),a.get("route"),a["metrics"].get("displayHz")) != (
                    b.get("fixtureSha256"),b.get("route"),b["metrics"].get("displayHz")):continue
                pairs.append(dict(on=a["observation_key"],off=b["observation_key"],
                    deltas={k:evidence.metric_delta(a["metrics"],b["metrics"],k,rule[0])
                        for k,rule in evidence.METRICS.items()},
                    on_owners=a.get("gpu_owners",{}),off_owners=b.get("gpu_owners",{})))
            report.append(dict(workload=list(workload),feature=feature,on=on,off=off,pairs=pairs,
                status="MATCHED_WARM_SCREEN_ONLY" if pairs else "UNMATCHED_OR_INACTIVE",
                independent_repeats=False,promotion=False))
    return report
