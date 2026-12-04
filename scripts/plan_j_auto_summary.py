"""Read the in-app unattended run inventory. Saved does not mean qualified."""
import argparse
import json
from pathlib import Path

PROFILES=tuple("J-MOB-0"+str(i) for i in range(7))
STEPS=("NATIVE","JAVA","SYSTEM","FUNCTIONAL","PERFORMANCE","ENDURANCE","SEEK")
EXPECTED=[(p,s) for p in PROFILES for s in STEPS]

def audit(summary):
    if summary.get("schema")!=1 or summary.get("expectedSteps")!=49:
        raise ValueError("unexpected benchmark schema or inventory")
    run=summary["runId"];source=summary["sourceSha"]
    outcomes={}
    begin=end=0
    last=-1
    for row in summary["records"]:
        if row.get("runId")!=run or row.get("sourceSha")!=source:
            raise ValueError("mixed run or source")
        kind=row["kind"]
        if kind=="BEGIN":begin+=1
        elif kind=="END":end+=1
        elif kind in ("STEP_END","PROFILE_SKIPPED"):
            profile=row["profile"]
            keys=[(profile,s) for s in STEPS] if kind=="PROFILE_SKIPPED" else [(profile,row["step"])]
            for key in keys:
                if key not in EXPECTED or key in outcomes or EXPECTED.index(key)<=last:
                    raise ValueError("unexpected, duplicate or out-of-order stage")
                last=EXPECTED.index(key)
                outcomes[key]=dict(row,step=key[1],saved=row.get("saved") is True)
    if begin!=1 or end!=1:
        raise ValueError("missing run boundaries")
    if summary["status"]=="COMPLETED" and set(outcomes)!=set(EXPECTED):
        raise ValueError("completed run missing stages")
    saved=sum(x["saved"] for x in outcomes.values())
    if saved!=summary["saved"]:
        raise ValueError("saved stage count mismatch")
    return {"runId":run,"status":summary["status"],"expected":49,"saved":saved,
            "failedOrSkipped":len(outcomes)-saved,"unrecorded":49-len(outcomes),
            "qualification":"INVENTORY_ONLY; audit trace, raw windows and matched workload separately",
            "stages":[outcomes.get(k,dict(profile=k[0],step=k[1],saved=False,detail="UNRECORDED")) for k in EXPECTED]}

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("summary",type=Path)
    args=p.parse_args()
    print(json.dumps(audit(json.loads(args.summary.read_text())),indent=2))
