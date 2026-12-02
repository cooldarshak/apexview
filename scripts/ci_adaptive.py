"""Escalate matched, active screening candidates to full-duration paired trials."""
import json,sys,math
from pathlib import Path
import rust_feed_benchmark as rust

def validate_summary(summary,source,tier,jobs):
    rust.require(summary["source"]==source and summary["research_tier"]==tier,"wrong evidence source or tier")
    planned={(j["id"],c["id"]):(j,c) for j in jobs for c in rust.cases(j)}
    rust.require(not summary["errors"] and summary["counts"].get("PASS")==len(planned)==summary["planned_cases"],"incomplete screen or repeat")
    rust.require(summary["bundle"] and summary["apks"],"unsealed screen identity")
    observed=set()
    for row in summary["results"]:
        ident=(row["job"]["id"],row["case"]["id"])
        rust.require(ident in planned and ident not in observed and planned[ident]==(row["job"],row["case"]) and row["status"]=="PASS","wrong summary inventory")
        observed.add(ident)
    rust.require(observed==set(planned),"missing summary inventory")

def select(summary,source):
    rust.require(summary["research_tier"] in ("focused","quick","screen"),"wrong screening tier")
    validate_summary(summary,source,summary["research_tier"],rust.matrix(summary["research_tier"])["include"])
    groups={}
    for row in summary["results"]:
        j=row["job"]
        if j["kind"]!="screen" or j["scope"]=="OFF" or j["feeds"] not in (1,4,8):continue
        if row["status"]!="PASS" or row["activation"]=="PARTIAL_OR_UNSUPPORTED":continue
        k=(j["profile_id"],j["fps"],j["feeds"],j["scope"])
        groups.setdefault(k,[]).append(row)
    jobs=[];decisions=[]
    control_name="compose" if summary["research_tier"]=="focused" else "native"
    for base in rust.matrix()["include"]:
        if base["kind"]!="repeat":continue
        if summary["research_tier"]=="focused" and not (
            (base["fps"]==50 and (base["scope"]=="BOTH" or base["feeds"]==8))
            or (base["fps"]==25 and base["feeds"]==8 and base["scope"]=="BOTH")
        ):continue
        k=(base["profile_id"],base["fps"],base["feeds"],base["scope"])
        eligible=groups.get(k,[])
        control=next((r for r in eligible if r["case"]["variant"]==control_name),None)
        if control is None:
            raise ValueError("No active "+control_name+" control for required adaptive group "+str(k))
        def vector(r):
            m=r["metrics"]
            return (float(m["submitted_1x_per_s"]),float(m["submitted_15x_per_s"]),float(m["peak_pss_mib"]),float(m["cpu_core_pct"]))
        n=vector(control)
        def score(r):
            a=vector(r)
            rust.require(all(math.isfinite(v) and v>=0 for v in a+n),"invalid screening metric")
            return min(a[0]/max(.001,n[0]),a[1]/max(.001,n[1]))-0.5*a[2]/max(.001,n[2])-0.25*a[3]/max(.001,n[3])
        candidates=[r for r in eligible if r is not control and r["fixtureSha256"]==control["fixtureSha256"]]
        if not candidates:
            jobs.append(dict(base,tier="adaptive",control_variant=control_name,selected_variant=None))
            decisions.append(dict(group=k,control=control_name,reason="CONTROL_ONLY_NO_MATCHED_ACTIVE_CANDIDATE"));continue
        winner=max(candidates,key=lambda r:(score(r),r["case"]["variant"]))
        v=winner["case"]["variant"]
        j=dict(base,tier="adaptive",control_variant=control_name,selected_variant=v)
        jobs.append(j);decisions.append(dict(group=k,control=control_name,candidate=v,score=score(winner),reason="FULL_DURATION_REPEAT_REQUIRED"))
    return dict(schema=1,source=source,bundle=summary["bundle"],apks=summary["apks"],jobs=jobs,decisions=decisions,screening_tier=summary["research_tier"])

def select_endurance(summary,repeat_selection,source):
    rust.require(repeat_selection["source"]==source and repeat_selection["bundle"]==summary["bundle"] and repeat_selection["apks"]==summary["apks"],"repeat identity mismatch")
    validate_summary(summary,source,"adaptive",repeat_selection["jobs"])
    valid={}
    for row in summary["repeat_statistics"]:
        group=row["group"]
        if row["complete_six_blocks"] and row["blocks"]==6:
            valid[(group[0],group[2],group[3],group[4])]=row["variant"]
    jobs=[];decisions=[]
    for base in rust.matrix()["include"]:
        if base["kind"]!="endurance":continue
        if repeat_selection.get("screening_tier")=="focused" and base["fps"]==25 and base["scope"]!="BOTH":continue
        k=(base["profile_id"],base["fps"],base["feeds"],base["scope"])
        variant=valid.get(k)
        control_name="compose" if repeat_selection.get("screening_tier")=="focused" else "native"
        jobs.append(dict(base,tier="adaptive",control_variant=control_name,selected_variant=variant))
        decisions.append(dict(group=k,control="off" if base["scope"]=="OFF" else control_name,candidate=variant,reason="VIDEO_ONLY_CONTROL" if base["scope"]=="OFF" else "SIX_ACTIVE_PAIRS" if variant else "CONTROL_ONLY_NO_FULLY_ACTIVE_REPEAT"))
    return dict(schema=1,source=source,bundle=summary["bundle"],apks=summary["apks"],jobs=jobs,decisions=decisions)

def main():
    action,*args=sys.argv[1:]
    if action=="select":
        summary,source,out=args
        result=select(json.loads(Path(summary).read_text()),source)
        Path(out).write_text(json.dumps(result,indent=2)+"\n")
        print(json.dumps({"include":result["jobs"]},separators=(",",":")))
    elif action=="select-endurance":
        summary,selection,source,out=args
        result=select_endurance(json.loads(Path(summary).read_text()),json.loads(Path(selection).read_text()),source)
        Path(out).write_text(json.dumps(result,indent=2)+"\n")
        print(json.dumps({"include":result["jobs"]},separators=(",",":")))
    elif action=="run":
        selection,jid,out,source,bundle=args
        data=json.loads(Path(selection).read_text())
        rust.require(data["source"]==source and data["bundle"]==rust.digest(bundle),"wrong adaptive bundle")
        job=next(j for j in data["jobs"] if j["id"]==jid)
        sys.exit(0 if rust.run_job(job,out,source,bundle) else 1)
    else:raise ValueError(action)
if __name__=="__main__":main()
