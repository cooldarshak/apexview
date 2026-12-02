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
                if layout=="parallel" and proof:self.assertEqual(32 if kind=="rust" else 11,len(plan))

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
        worker=next(w for w in c.plan("rust")["include"] if len(w["logical_ids"])>2)
        seen=[]
        def run(row,dest,*args):
            seen.append(row["id"])
            (dest/"shard.json").write_text("test")
            return len(seen)!=1
        with tempfile.TemporaryDirectory() as tmp, patch.object(c,"run_rust",side_effect=run):
            self.assertFalse(c.run("rust",worker["id"],tmp,"source","bundle","parallel",True))
            self.assertEqual(worker["logical_ids"],seen)

if __name__=="__main__":unittest.main()
