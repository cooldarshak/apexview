"""Account for every scheduled app worker in an exact Perfetto BOOTTIME interval."""
import csv
import io
import subprocess
from collections import Counter

from plan_a2_review_overlay_pairs import artifact

COLUMNS = ("owner","upid","pid","utid","tid","cpu_ns","slices","unfinished","loss","covered")


def query(start, end):
    if not all(type(v) is int for v in (start,end)) or not 0 <= start < end < 2**63:
        raise ValueError("Invalid trace window")
    # Perfetto upid and utid are lifetime identities. A new process reusing
    # a numeric PID must not inherit its predecessor's counters.
    return f"""
    WITH targets AS (
      SELECT p.upid,p.pid,t.utid,t.tid,
        CASE WHEN p.name='app.grandvisor' THEN 'MAIN'
             WHEN p.name GLOB 'app.grandvisor:*' THEN 'WORKER'
             WHEN p.name IN ('audioserver','mediaserver','media.codec','media.swcodec',
                              'media.extractor','media.metrics','surfaceflinger')
                  OR p.name GLOB '*android.hardware.media.c2*'
                  OR p.name GLOB '*android.hardware.media.omx*' THEN 'SHARED'
             ELSE NULL END AS owner
      FROM thread t JOIN process p ON t.upid=p.upid
    )
    SELECT t.owner,t.upid,t.pid,t.utid,t.tid,
        SUM(CASE WHEN s.dur>0 THEN MIN(s.ts+s.dur,{end})-MAX(s.ts,{start}) ELSE 0 END) AS cpu_ns,
        COUNT(*) AS slices, SUM(CASE WHEN s.dur<0 THEN 1 ELSE 0 END) AS unfinished,
        (SELECT COUNT(*) FROM stats WHERE severity IN ('error','data_loss') AND value>0) AS loss,
        (SELECT COUNT(*) FROM trace_bounds WHERE start_ts<={start} AND end_ts>={end}) AS covered
    FROM sched s JOIN targets t USING(utid)
    WHERE t.owner IS NOT NULL AND s.ts<{end} AND
          ((s.dur>0 AND s.ts+s.dur>{start}) OR s.dur<0)
    GROUP BY t.owner,t.upid,t.pid,t.utid,t.tid ORDER BY t.upid,t.utid
    """


def summarize(rows, start, end, pid):
    query(start,end)
    totals=Counter()
    seen=set()
    main=set()
    detail=[]
    for item in rows:
        if set(item)!=set(COLUMNS) or item["owner"] not in {"MAIN","WORKER","SHARED"}:
            raise ValueError("Invalid trace row")
        row={k:int(item[k]) for k in COLUMNS[1:]}
        if (any(row[k]<=0 for k in ("upid","pid","utid","tid","slices")) or
                row["unfinished"] or row["loss"] or row["covered"]!=1 or
                row["utid"] in seen or not 0 < row["cpu_ns"] <= end-start):
            raise ValueError("Incomplete trace, repeated thread or invalid CPU")
        if item["owner"]=="MAIN":
            main.add((row["upid"],row["pid"]))
        seen.add(row["utid"])
        totals[item["owner"]]+=row["cpu_ns"]
        detail.append(dict(owner=item["owner"],**row))
    if len(main)!=1 or next(iter(main))[1]!=pid:
        raise ValueError("Missing, restarted or mismatched main process")
    app=totals["MAIN"]+totals["WORKER"]
    return dict(threads=detail, wallNs=end-start, appCpuNs=app, appCpuPct=100*app/(end-start),
                workerCpuNs=totals["WORKER"], sharedServiceCpuNs=totals.get("SHARED"),
                sharedScope="SYSTEM_WIDE_EXCLUDED_FROM_APP_CPU")


def capture(root, arm, record, processor):
    data=record["schedulerTrace"]
    name=data["file"]
    if data["clock"]!="BOOTTIME" or type(data["mainPid"]) is not int:
        raise ValueError("Scheduling trace lacks an exact process clock")
    trace=artifact(root,name,arm["artifacts"][name])
    start,end=arm["startMonotonicNs"],arm["endMonotonicNs"]
    result=subprocess.run([str(processor),"-Q",query(start,end),str(trace)], timeout=120, check=True,
                          text=True,capture_output=True)
    return summarize(csv.DictReader(io.StringIO(result.stdout)), start,end,data["mainPid"])
