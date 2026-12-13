import sqlite3
import unittest
from plan_a31_scheduling import query, summarize


class Scheduled(unittest.TestCase):
    def setUp(self):
        self.db=sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.row_factory=sqlite3.Row
        self.db.executescript("""
          CREATE TABLE thread(utid,tid,upid);
          CREATE TABLE process(upid,pid,name);
          CREATE TABLE sched(ts,dur,utid);
          CREATE TABLE stats(severity,value);
          CREATE TABLE trace_bounds(start_ts,end_ts);
          INSERT INTO trace_bounds VALUES(0,300);
          INSERT INTO process VALUES(1,10,'app.grandvisor'),(2,42,'app.grandvisor:player'),
              (3,42,'app.grandvisor:other'),(4,50,'audioserver'),(5,61,'app.grandvisor.fake');
          INSERT INTO thread VALUES(1,10,1),(2,42,2),(3,42,3),(4,50,4),(5,61,5);
          INSERT INTO sched VALUES(90,40,1),(160,50,1),(115,10,2),(140,15,3),(105,80,4),(110,30,5);
        """)

    def rows(self):
        return [dict(r) for r in self.db.execute(query(100,200))]

    def test_clip_exact_window_and_count_workers_between_samples_once(self):
        result=summarize(self.rows(),100,200,10)
        self.assertEqual(95,result["appCpuPct"])
        self.assertEqual(25,result["workerCpuNs"])
        self.assertEqual(80,result["sharedServiceCpuNs"])
        self.assertEqual(4,len(result["threads"]))

    def test_missing_bounds_restarts_drops_and_incomplete_slices(self):
        rows=self.rows()
        for invalid in ([], rows+rows, rows+[dict(rows[0],utid=6,upid=7)]):
            with self.assertRaises(ValueError):
                summarize(invalid,100,200,10)
        with self.assertRaises(ValueError):
            summarize(rows,100,200,12)
        for statement in ("INSERT INTO stats VALUES('data_loss',1)",
                          "UPDATE trace_bounds SET end_ts=190","INSERT INTO sched VALUES(170,-1,1)"):
            self.db.execute(statement)
            with self.assertRaises(ValueError):
                summarize(self.rows(),100,200,10)
            self.db.rollback()
