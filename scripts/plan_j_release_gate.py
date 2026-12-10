"""Final publication checks: raw playback inventory and exact tested bytes."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import plan_j_playback_coverage as coverage
from plan_v_phone_instrumentation import parse_statuses
DEBUG="app/build/outputs/apk/debug/app-debug.apk"
TESTS="app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
def require(ok,why):
    if not ok:raise ValueError(why)
def digest(path):
    with Path(path).open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def verify_a1_relayout(text):
    expected=("app.grandvisor.A1ComposedRelayoutAndroidTest",
              "fiveToOneKeepsMapAndTowerAndRestoresCorrectDirectPicture","0")
    require(parse_statuses(text)==[expected],"missing/failed/duplicate A1 composed relayout")
    require(len(re.findall(r"(?m)^OK \(1 test\)\s*$",text))==1 and
            not re.search(r"FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed",text),
            "invalid A1 composed relayout footer")

def verify(root,source,bundle,apk_root=Path(".")):
    require(re.fullmatch(r"[0-9a-f]{40}",source),"invalid source")
    require(re.fullmatch(r"[0-9a-f]{64}",bundle),"invalid bundle hash")
    root=Path(root);apk_root=Path(apk_root)
    identities={name:digest(apk_root/name) for name in (DEBUG,TESTS)}
    inventory=[("phone",n,f"plan-j-playback-{n}") for n in range(1,9)]+[("tv",n,f"plan-j-playback-tv-{n}") for n in (1,4,8)]
    require({p.name for p in root.iterdir()}=={name for _,_,name in inventory},"missing or unexpected feed shards")
    results=[]
    relayout=[]
    for device,n,name in inventory:
        folder=root/name
        observed={}
        for row in (folder/"apk-identities.sha256").read_text().splitlines():
            sha,name=row.split("  ",1)
            require(name not in observed,"duplicate APK identity");observed[name]=sha
        require(observed==identities,"playback tested a different APK")
        footer=(folder/"instrumentation.txt").read_text()
        require(len(re.findall(r"(?m)^OK \(1 test\)\s*$",footer))==1 and not re.search(r"FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed",footer),"invalid instrumentation footer")
        parsed=coverage.audit(n,(folder/"plan-j-playback.log").read_text().splitlines(),device)
        require(parsed==json.loads((folder/"coverage.json").read_text()),"reported coverage differs from raw")
        results.append(parsed)
        if (device,n) in {("phone",5),("tv",4)}:
            path=folder/"a1-composed-relayout.txt"
            require(path.is_file(),"missing A1 composed relayout proof")
            verify_a1_relayout(path.read_text(errors="replace"))
            relayout.append(device)
    return {"sourceSha":source,"bundleSha256":bundle,"apkSha256":identities[DEBUG],"testApkSha256":identities[TESTS],"cases":sum(x["cases"] for x in results),"overlapCases":sum(x["overlapCases"] for x in results),"feedResults":results,"a1ComposedRelayoutDevices":relayout,"qualification":"CLEAR_DECODER_REGRESSION_NOT_PHYSICAL_ACCEPTANCE","physical":"PENDING"}
def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument("root",type=Path);p.add_argument("source");p.add_argument("bundle");p.add_argument("output",type=Path)
    a=p.parse_args();result=verify(a.root,a.source,a.bundle);a.output.write_text(json.dumps(result,indent=2)+"\n")
    print(f"Verified {result['cases']} Plan J playback cases, exact APK {result['apkSha256']}")
if __name__=="__main__":main()
