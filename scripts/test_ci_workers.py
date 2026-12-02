import tempfile
import unittest
from collections import Counter
from pathlib import Path
from unittest.mock import patch
import ci_workers as c

class WorkerTests(unittest.TestCase):
    def test_identical_inventory(self):
        for kind in ("g0","rust"):
            for layout,proof in (("parallel",True),("parallel",False),("serial",True),("equivalence",True)):
                plan=c.plan(kind,layout,proof)["include"]
                rows=c.logical(kind,layout,proof)
                self.assertEqual(Counter(c.row_id(kind,r) for r in rows),Counter(i for w in plan for i in w["logical_ids"]))
                for w in plan:
                    self.assertTrue(all(next(r for r in rows if c.row_id(kind,r)==i)["profile_id"]==w["profile_id"] for i in w["logical_ids"]))
                    self.assertLessEqual(w["estimated_seconds"],18000)
                self.assertLessEqual(len(plan),256)

    def test_progressive_tiers(self):
        for tier,count in (("focused",562),("quick",568),("screen",3256),("exhaustive",3716)):
            rows=c.logical("rust","parallel",True,tier)
            plan=c.plan("rust",tier=tier)["include"]
            self.assertEqual(count,sum(len(c.rust.cases(j)) for j in rows))
            self.assertEqual(Counter(j["id"] for j in rows),Counter(i for w in plan for i in w["logical_ids"]))
            if tier=="quick":self.assertLessEqual(max(w["estimated_seconds"] for w in plan),1200)
            if tier=="focused":self.assertLessEqual(max(w["estimated_seconds"] for w in plan),1800)
        for layout in ("parallel","serial","equivalence"):
            critical=c.logical("g0critical",layout,True)
            soak=c.logical("g0soak",layout,True)
            rest=c.logical("g0perf",layout,True)
            self.assertEqual(Counter(r["artifact_id"] for r in c.logical("g0",layout,True)),Counter(r["artifact_id"] for r in critical+soak+rest))
            self.assertTrue(all(r["mode"] in c.CRITICAL_MODES and r["mode"]!="route-soak" for r in critical))
            self.assertTrue(all(r["mode"]=="route-soak" for r in soak))
    def test_measured_g0_plan_fits_twenty_slots(self):
        workers=c.plan("g0perf","parallel",True)["include"]
        self.assertEqual(20,len(workers))
        self.assertLess(max(w["estimated_seconds"] for w in workers),1300)
        focused=c.plan("rust",tier="focused")["include"]
        self.assertEqual(20,len(focused))
        self.assertLess(max(w["estimated_seconds"] for w in focused),1800)

    def test_flatten_keeps_evidence_and_rejects_duplicates(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp);w=root/"rust-worker-1";s=w/"rust-feed-a";s.mkdir(parents=True)
            (s/"shard.json").write_text("exact")
            c.flatten(root)
            self.assertEqual("exact",(root/"rust-feed-a/shard.json").read_text())
            s.mkdir()
            with self.assertRaisesRegex(ValueError,"duplicate"):c.flatten(root)

    def test_every_trial_retained(self):
        rows=c.logical("rust","parallel",True)
        self.assertEqual(228,len(rows))
        self.assertEqual(3716,sum(len(c.rust.cases(r)) for r in rows))
        self.assertEqual(28,sum(t["runKind"]=="endurance" for r in rows for t in c.rust.cases(r)))
        self.assertEqual(390, sum(len(c.g0.expected_trials(r["mode"])) for r in c.logical("g0","parallel",True)))

    def test_failed_shard_does_not_abort_worker(self):
        worker=next(w for w in c.plan("rust",tier="quick")["include"] if len(w["logical_ids"])>2)
        seen=[]
        def run(row,dest,*args):
            seen.append(row["id"])
            (dest/"shard.json").write_text("test")
            return len(seen)!=1
        with tempfile.TemporaryDirectory() as tmp, patch.object(c,"run_rust",side_effect=run):
            self.assertFalse(c.run("rust",worker["id"],tmp,"source","bundle","parallel",True,"quick"))
            self.assertEqual(worker["logical_ids"],seen)

    def test_transport_recovery_exhaustion_stops_unattempted_shards(self):
        worker=next(w for w in c.plan("rust",tier="quick")["include"] if len(w["logical_ids"])>2)
        with tempfile.TemporaryDirectory() as tmp,patch.object(c,"run_rust",side_effect=c.rust.EmulatorRecoveryExhausted("dead")) as run:
            self.assertFalse(c.run("rust",worker["id"],tmp,"source","bundle","parallel",True,"quick"))
            run.assert_called_once()
            progress=c.json.loads((Path(tmp)/"worker-progress.json").read_text())
            self.assertEqual(worker["logical_ids"],progress["planned"])
            self.assertEqual(1,progress["attempted"])
            self.assertEqual(worker["logical_ids"][:1],progress["failed"])

if __name__=="__main__":unittest.main()
