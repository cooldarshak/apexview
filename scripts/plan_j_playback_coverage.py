#!/usr/bin/env python3
"""Fail closed on missing/duplicate clear production playback cases.
A capability fallback is explicit, never counts as candidate activation."""
import json
import re
import sys
from pathlib import Path
from plan_j_compare import NAMED,CUSTOM
def audit(feeds,lines):
    profiles=[(p,"named") for p in NAMED]+[("J-MOB-07",v) for v in CUSTOM]
    expected={(i,s) for i in range(len(profiles)) for s in ("OFF","map","tower","map+tower")}
    seen={};complete=[];fixtures=set()
    for line in lines:
        if "PLAN_J_PLAYBACK_CASE " not in line and "PLAN_J_PLAYBACK_MATRIX_COMPLETE " not in line:continue
        fields=dict(re.findall(r"(\w+)=([^\s]+)",line))
        if int(fields["feeds"])!=feeds:raise ValueError("unexpected feed count")
        digest=fields["fixtureSha256"]
        if not re.fullmatch(r"[0-9a-f]{64}",digest):raise ValueError("bad fixture identity")
        fixtures.add(digest)
        if "PLAN_J_PLAYBACK_MATRIX_COMPLETE " in line:
            complete.append(fields);continue
        key=(int(fields["index"]),fields["scope"])
        if key not in expected or key in seen or fields["outcome"] not in ("ACTIVE_OR_OFF","CAPABILITY_FALLBACK"):raise ValueError("unknown, duplicate or invalid case")
        if (fields["profile"],fields["customCase"])!=profiles[key[0]]:raise ValueError("profile or Custom vector mismatch")
        if fields["qualification"]!="CLEAR_ACTUAL_DECODER_NOT_PHYSICAL":raise ValueError("wrong qualification")
        if fields["scope"]=="OFF" and fields["outcome"]!="ACTIVE_OR_OFF":raise ValueError("OFF failed")
        seen[key]=fields
    if set(seen)!=expected or len(fixtures)!=1 or len(complete)!=1 or int(complete[0]["cases"])!=len(expected) or complete[0]["decoderOwners"]!="1":
        raise ValueError("missing case or completion evidence")
    return {"feeds":feeds,"cases":len(seen),"activatedOrOff":sum(x["outcome"]=="ACTIVE_OR_OFF" for x in seen.values()),
            "fallbacks":[x for x in seen.values() if x["outcome"]=="CAPABILITY_FALLBACK"],
            "fixtureSha256":next(iter(fixtures)),"qualification":"CLEAR_ACTUAL_DECODER_NOT_PHYSICAL"}
if __name__=="__main__":
    n,log,out=sys.argv[1:]
    Path(out).write_text(json.dumps(audit(int(n),Path(log).read_text().splitlines()),indent=2))
