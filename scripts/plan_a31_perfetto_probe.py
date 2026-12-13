#!/usr/bin/env python3
"""Exercise the same scheduler query used for physical receipts on synthetic Perfetto traces.

Run with the optional perfetto Python package and matching trace_processor_shell.
No Android app or device measurement is made.
"""
import argparse
import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory

from plan_a31_scheduling import capture


def fixture(lost):
    from perfetto.protos.perfetto.trace.perfetto_trace_pb2 import Trace
    trace = Trace()
    tree = trace.packet.add(timestamp=1_000_000).process_tree
    for pid, name in [(123, "app.grandvisor"), (234, "app.grandvisor:worker"),
                      (345, "audioserver"), (456, "app.grandvisor.test")]:
        p = tree.processes.add(pid=pid, ppid=1)
        p.cmdline.append(name)
        tree.threads.add(tid=pid, tgid=pid, name=name)
    bundle = trace.packet.add().ftrace_events
    bundle.cpu = 0
    bundle.lost_events = lost
    # The selected interval clips the outer two slices. The unrelated test
    # package and audio service must not appear in the app CPU numerator.
    order = (0, 123, 234, 345, 456, 123, 0, 1)
    for i, (old, new) in enumerate(zip(order, order[1:])):
        switch = bundle.event.add(timestamp=(i+2)*1_000_000, pid=old).sched_switch
        switch.prev_pid, switch.next_pid = old, new
        switch.prev_comm, switch.next_comm = "thread", "worker"
        switch.prev_state, switch.prev_prio, switch.next_prio = 1, 120, 120
    return trace.SerializeToString()


def probe(root, processor):
    path = root/"synthetic.pftrace"

    def run(lost=False, pid=123, end=6_500_000):
        data = fixture(lost)
        path.write_bytes(data)
        record = dict(schedulerTrace=dict(file=path.name, clock="BOOTTIME", mainPid=pid))
        arm = dict(artifacts={path.name: hashlib.sha256(data).hexdigest()},
                   startMonotonicNs=2_500_000, endMonotonicNs=end)
        return capture(root, arm, record, processor)

    result = run()
    if ((result["wallNs"], result["appCpuNs"], result["workerCpuNs"], result["sharedServiceCpuNs"])
            != (4_000_000, 2_000_000, 1_000_000, 1_000_000)):
        raise AssertionError("Wrong scheduler attribution")
    for args in (dict(lost=True), dict(pid=234), dict(end=12_000_000)):
        try:
            run(**args)
        except ValueError:
            continue
        raise AssertionError("Accepted lost, substituted or incomplete trace")
    return dict(scope="SYNTHETIC_TRACE_ONLY", rejectedInvalid=3, **result)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("processor", type=Path)
    with TemporaryDirectory() as directory:
        print(json.dumps(probe(Path(directory), parser.parse_args().processor.resolve())))
