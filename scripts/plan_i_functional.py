"""Revalidate exact Android instrumentation gates for requirement evidence."""
from pathlib import Path
import collections
import ci_workers
import ci_resume
import emulator_shards
import plan_i_reuse
import rust_feed_benchmark as rust

def verify(root,source,bundle,apks,kinds):
    root=Path(root);errors=[];records=collections.defaultdict(list)
    expected={}
    for kind in kinds:
        for worker in ci_workers.plan(kind,"parallel",True)["include"]:
            expected[worker["id"]]=kind
    for worker,kind in expected.items():
        name="g0-worker-"+worker;folder=root/name
        try:
            rust.require(plan_i_reuse.g0_worker_ok(folder,kind,worker,source,bundle,apks),"invalid exact gate")
            for p in sorted(folder.glob("*/pitwall-shard-manifest.json")):
                data=ci_resume.read(p)
                for gate in data["gates"]:
                    name,scope,proof,footer=gate.split("|")
                    filename=f"{name}-{scope or 'none'}-{proof or 'none'}.txt"
                    records[name].append(dict(test_class=name,profile=data["profile"],mode=data["mode"],
                        scope=scope,proof=proof,footer=footer,raw_sha256=data["gate_reports"][filename],
                        source=source,bundle=bundle,worker=worker,qualification="EXACT_RAW_TEST_CLASS_PASS_NOT_REQUIREMENT_SIGNOFF"))
        except (ValueError,KeyError,OSError,TypeError,StopIteration) as exc:
            errors.append(dict(worker=worker,reason=str(exc)))
    return dict(classes=dict(records),errors=errors,expected_workers=len(expected),
        complete=not errors and bool(expected),physical="NOT_ESTABLISHED")

def main():
    import sys
    root,source,bundle,out=sys.argv[1:]
    result=verify(root,source,bundle,ci_resume.actual_apks(),("g0critical","g0perf","g0soak"))
    ci_resume.dump(Path(out),result)
    return 0 if result["complete"] else 1
if __name__=="__main__":
    import sys
    sys.exit(main())
