"""Read the unattended inventory. Saved/reused never means qualified."""
import argparse
import json
import re
from pathlib import Path
from plan_j_archive import TRACE_MAX,TRACE_GZIP_MAX

PROFILES=tuple("J-MOB-0"+str(i) for i in range(7))
STEPS=("NATIVE","JAVA","SYSTEM","FUNCTIONAL","PERFORMANCE","ENDURANCE","SEEK")
EXPECTED=[(p,s) for p in PROFILES for s in STEPS]
SECONDS=dict(zip(STEPS,(90,25,60,30,120,300,120)))
TRACE_STEPS=set(STEPS[:3])
IDENTITY=("sourceSha","apkSha256","deviceFingerprint","pid","logEpoch","layout","environment")
ORIGIN_FIELDS=("durationSeconds","actualDurationMs","captureId","traceFile","traceSha256","traceBytes","route","traceCompressedBytes","traceCompressedSha256")

def identity(summary):
    begin=[r for r in summary["records"] if r.get("kind")=="BEGIN"]
    if len(begin)!=1 or any(begin[0].get(k) in (None,"") for k in IDENTITY):
        raise ValueError("missing continuation identity")
    if not re.fullmatch(r"[a-f0-9]{64}",begin[0]["apkSha256"]):
        raise ValueError("invalid APK identity")
    return tuple(begin[0][k] for k in IDENTITY)

def verify_saved(row,step):
    duration=row.get("actualDurationMs")
    if row.get("durationSeconds")!=SECONDS[step] or not isinstance(duration,int) or duration<SECONDS[step]*1000-(1000 if step in TRACE_STEPS else 0):
        raise ValueError("saved or reused stage has short or absent duration")
    if not row.get("route"):
        raise ValueError("missing actual route")
    if step in TRACE_STEPS:
        if not row.get("traceFile") or not re.fullmatch(r"[a-f0-9]{64}",row.get("traceSha256") or "") or not 0<(row.get("traceBytes") or 0)<=TRACE_MAX:
            raise ValueError("missing trace export identity")
        if row["traceFile"].endswith(".gz"):
            compressed=row.get("traceCompressedBytes")
            if not isinstance(compressed,int) or not 0<compressed<=TRACE_GZIP_MAX or not re.fullmatch(r"[a-f0-9]{64}",row.get("traceCompressedSha256") or ""):
                raise ValueError("missing compressed trace identity")
    elif not row.get("captureId"):
        raise ValueError("missing timed capture identity")

def audit(summary,prior_summaries=()):
    if summary.get("schema")==3 and summary.get("status")=="BOUNDARY_FAILURE":
        return {"status":"BOUNDARY_FAILURE","qualification":"NOT_RANKED","detail":summary.get("detail")}
    if summary.get("schema") not in (1,2,3) or summary.get("expectedSteps")!=49:
        raise ValueError("unexpected benchmark schema or inventory")
    if summary.get("probeOnly"):
        return {"runId":summary["runId"],"status":summary["status"],"qualification":"VERIFICATION_ONLY_NOT_RANKED","records":summary["records"]}
    run=summary["runId"];source=summary["sourceSha"]
    modern=summary["schema"]>=2 or "reused" in summary
    outcomes={}
    begin=end=0
    last=-1
    attempted=0
    preflight=False
    preflight_seen=False
    prior_by_id={}
    for p in prior_summaries:
        if p["runId"]==run or p["runId"] in prior_by_id:
            raise ValueError("duplicate/self continuation origin")
        prior_by_id[p["runId"]]=p
    checked=set()
    unresolved=0
    for row in summary["records"]:
        if row.get("runId")!=run or row.get("sourceSha")!=source:
            raise ValueError("mixed run or source")
        kind=row["kind"]
        if kind=="BEGIN":
            if begin or outcomes or end:raise ValueError("misordered run begin")
            begin+=1
        elif kind=="END":
            if not begin or end:raise ValueError("misordered run end")
            end+=1
            if modern and any(row.get(k)!=summary.get(k) for k in ("status","attempted","saved","reused","failedOrSkipped")):
                raise ValueError("run counter mismatch")
        elif kind=="PREFLIGHT":
            if not begin or end or preflight_seen:raise ValueError("misordered preflight")
            preflight_seen=True
            preflight=row.get("passed") is True
        elif kind in ("STEP_END","PROFILE_SKIPPED","STEP_REUSED"):
            if not begin or end:raise ValueError("stage outside run")
            if kind=="STEP_END":attempted+=1
            profile=row["profile"]
            keys=[(profile,s) for s in STEPS] if kind=="PROFILE_SKIPPED" else [(profile,row["step"])]
            for key in keys:
                if key not in EXPECTED or key in outcomes or EXPECTED.index(key)<=last:
                    raise ValueError("unexpected, duplicate or out-of-order stage")
                last=EXPECTED.index(key)
                out=dict(row,step=key[1],saved=row.get("saved") is True,reused=kind=="STEP_REUSED")
                if modern and (out["saved"] or out["reused"]):
                    if not preflight:raise ValueError("saved stage without passing preflight")
                    identity(summary)
                    verify_saved(row,key[1])
                if out["reused"]:
                    if out["saved"] or row.get("qualification")!="REUSED_NOT_RANKED" or not row.get("priorRunId") or row["priorRunId"]==run:
                        raise ValueError("invalid continuation reference")
                    if summary["schema"]==3:
                        origin=row.get("origin") or {}
                        original=row.get("originRecord") or {}
                        current=next(r for r in summary["records"] if r.get("kind")=="BEGIN")
                        keys=("deviceFingerprint","layout","environment","workloadKey")
                        if any(not current.get(k) or current[k]!=origin.get(k) for k in keys):
                            raise ValueError("continuation workload mismatch")
                        if not re.fullmatch(r"[a-f0-9]{64}",origin.get("apkSha256","")) or original.get("sourceSha")!=origin.get("sourceSha"):
                            raise ValueError("missing original source or APK")
                        if origin.get("runId")!=row["priorRunId"] or original.get("runId")!=row["priorRunId"] or original.get("uptimeMs")!=row.get("priorUptimeMs") or original.get("kind")!="STEP_END" or original.get("saved") is not True or (original.get("profile"),original.get("step"))!=key:
                            raise ValueError("invalid original checkpoint")
                        if any(original.get(k)!=row.get(k) for k in ORIGIN_FIELDS+("measurementKey","startPositionMs")) or not row.get("measurementKey") or not 3600000<=row.get("startPositionMs",0)<=3635000:
                            raise ValueError("changed original checkpoint")
                        # The original raw logs and trace must still be audited; embedded
                        # checkpoint is not independent evidence or a new trial.
                        proofs=row.get("originLogProofs")
                        if not isinstance(proofs,list) or not proofs or any(not isinstance(p.get("bytes"),int) or not 0<p["bytes"]<=6*1024*1024 or not re.fullmatch(r"[0-9a-f]{64}",p.get("sha256","")) for p in proofs):
                            raise ValueError("missing original log proofs")
                        unresolved+=1
                        out["originVerified"]=False
                        outcomes[key]=out
                        continue
                    prior=prior_by_id.get(row["priorRunId"])
                    if prior is None:
                        unresolved+=1
                        out["originVerified"]=False
                    else:
                        # Do not trust a prior inventory's counters or a copied
                        # record. Find its original successful stage and identity.
                        if prior["runId"] not in checked:
                            if prior.get("schema")!=2:raise ValueError("legacy origin cannot be reused")
                            audit(prior)
                            checked.add(prior["runId"])
                        if identity(prior)!=identity(summary):
                            raise ValueError("continuation workload or provenance mismatch")
                        matches=[r for r in prior["records"] if r.get("kind")=="STEP_END"
                                 and r.get("profile")==key[0] and r.get("step")==key[1] and r.get("saved") is True
                                 and r.get("uptimeMs")==row.get("priorUptimeMs")]
                        if len(matches)!=1 or any(matches[0].get(k)!=row.get(k) for k in ORIGIN_FIELDS):
                            raise ValueError("missing or changed original stage")
                        out["originVerified"]=True
                outcomes[key]=out
    if begin!=1 or end!=1:
        raise ValueError("missing run boundaries")
    if summary["status"] in ("COMPLETED","COMPLETED_WITH_FAILURES") and set(outcomes)!=set(EXPECTED):
        raise ValueError("completed run missing stages")
    saved=sum(x["saved"] for x in outcomes.values())
    reused=sum(x["reused"] for x in outcomes.values())
    failed=len(outcomes)-saved-reused
    if saved!=summary["saved"] or reused!=summary.get("reused",0):
        raise ValueError("saved/reused stage count mismatch")
    if modern and (attempted!=summary.get("attempted") or failed!=summary.get("failedOrSkipped")):
        raise ValueError("attempted/failed stage count mismatch")
    return {"runId":run,"status":summary["status"],"expected":49,"saved":saved,"reused":reused,
            "unverifiedReused":unresolved,"failedOrSkipped":failed,"unrecorded":49-len(outcomes),
            "qualification":"INVENTORY_ONLY; verify raw windows, original trace files, log seals and matched workload separately",
            "stages":[outcomes.get(k,dict(profile=k[0],step=k[1],saved=False,detail="UNRECORDED")) for k in EXPECTED]}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("summary",type=Path)
    p.add_argument("--prior",type=Path,action="append",default=[])
    args=p.parse_args()
    print(json.dumps(audit(json.loads(args.summary.read_text()),[json.loads(x.read_text()) for x in args.prior]),indent=2))
