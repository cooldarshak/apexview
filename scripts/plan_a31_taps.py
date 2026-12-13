"""Summarize manual tap logs in session order, including superseded actions."""
import argparse
from collections import Counter
import json
import math
from pathlib import Path
import zipfile

from plan_a31_routes import output_callbacks


def valid(value):
    return type(value) in (float,int) and math.isfinite(value) and value >= 0


def tap(row):
    action, stamp = row.get("id"), row.get("tapMonotonicNs")
    sources = row.get("requestedSources") or []
    out = dict(id=action, outcome=row.get("outcome"), feeds=len(sources), callbacks=output_callbacks(row),
               motionMs=None, installMs=None, preparedToCodecMs=None, codecMs=None, boundaryGroup=None,
               physicalPresentation="UNVERIFIED")
    stages = row.get("actionStages") or {}
    if (type(action) is not int or type(stamp) is not int or stamp < 0 or
            stages.get("action") != action or stages.get("startMonotonicNs") != stamp):
        return dict(out, reason="UNMATCHED_ACTION")
    end = (row.get("outputCallbacksAfter") or {}).get("monoNs")
    if type(end) is not int or end <= stamp:
        return dict(out,reason="MISSING_END_CLOCK")
    duration = (end-stamp)/1e6
    out["durationMs"] = duration
    for key,name in (("nextUiFrameCallbackMs","feedbackMs"),("longestObservedEglGapWithinInteractionMs","eglGapMs")):
        value = row.get(key)
        out[name] = value if valid(value) and value <= duration else None
    for kind,field in (("INSTALL","installMs"),("CODEC","codecMs")):
        spans = [s for s in stages.get("spans",[]) if s.get("stage")==kind and s.get("result")=="COMPLETE"]
        if len(spans)!=1:
            continue
        start,stop = (spans[0].get(k) for k in ("beginNs","endNs"))
        if valid(start) and valid(stop) and start <= stop <= end-stamp:
            out[field] = stop/1e6
    attempts = row.get("cameraPreparation") or []
    if attempts and attempts[-1].get("outcome")=="READY":
        lease=attempts[-1]
        start,elapsed = lease.get("beginFromIntentUs"),lease.get("elapsedUs")
        if valid(start) and valid(elapsed) and out["codecMs"] is not None:
            ready=(start+elapsed)/1000
            if ready <= out["codecMs"]:
                out.update(preparedToCodecMs=out["codecMs"]-ready, boundaryGroup=lease.get("group"),
                           readyMs=ready, retained=lease.get("retainedCacheHit"))
    queue = row.get("cameraQueue") or {}
    if out["boundaryGroup"] is not None and queue.get("group") == out["boundaryGroup"]:
        clocks = [queue.get(k+"FromTapNs") for k in ("armed","claim","opened","submitted")]
        if (all(type(t) is int and t>=0 for t in clocks) and clocks==sorted(clocks) and
                out["readyMs"] <= clocks[0]/1e6 and clocks[-1]/1e6 <= out["codecMs"]):
            out["queueMs"] = dict(zip(("armToClaim","claimToOpen","openToSubmission"),
                                       [(b-a)/1e6 for a,b in zip(clocks,clocks[1:])]))
        else:
            out["queueIssue"]="BAD_CLOCK"
    motion = row.get("firstMovingRequestedAtlasEglMs")
    per_feed = row.get("firstMovingFrameByFeed") or {}
    times = [(per_feed.get(k) or {}).get("tapToEglMs") for k in sources]
    if (sources and len(set(sources)) == len(sources) and row.get("hasMovingRequestedEglEdge") is True and
            all(valid(t) and t <= duration for t in [motion,*times])):
        out["motionMs"]=max(motion,*times)
    return out


def audit(rows):
    counts=Counter((r.get("id"),r.get("tapMonotonicNs")) for r in rows)
    results=[]
    for row in rows:
        if counts[row.get("id"),row.get("tapMonotonicNs")]!=1:
            results.append(dict(id=row.get("id"),reason="DUPLICATE_ACTION"))
        else:
            results.append(tap(row))
    return dict(total=len(results), withCodec=sum(r.get("codecMs") is not None for r in results),
                withMotion=sum(r.get("motionMs") is not None for r in results),
                outcomes=Counter(r.get("outcome","INVALID") for r in results), actions=results)


def read(path):
    def parse(lines):
        for line in lines:
            if line.startswith(b"SELECTION_RESULT "):
                yield json.loads(line.split(b" ",1)[1])
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as archive:
            for member in archive.infolist():
                if member.filename.lower().endswith((".log",".txt")):
                    with archive.open(member) as lines:
                        yield from parse(lines)
    else:
        with path.open("rb") as lines:
            yield from parse(lines)


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs",type=Path,nargs="+")
    print(json.dumps(audit([row for path in parser.parse_args().logs for row in read(path)]),
                     indent=2,allow_nan=False))
