import unittest

from analyze_pitwall_overlay_ab import Window, percentages, validate_windows, overlap_sql
import sqlite3


class OverlayABTest(unittest.TestCase):
    def test_scheduler_intervals_are_clipped_at_both_boundaries(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("CREATE TABLE sched(ts INTEGER, dur INTEGER)")
            db.executemany("INSERT INTO sched VALUES(?, ?)",
                           [(0, 5), (5, 10), (10, 10), (25, 10), (40, 1)])
            expr = overlap_sql("ts", "dur", 10, 30)
            self.assertEqual([0, 5, 10, 5, 0],
                             [x[0] for x in db.execute("SELECT " + expr + " FROM sched")])
            self.assertEqual(20, db.execute("SELECT SUM(" + expr + ") FROM sched").fetchone()[0])

    def test_accepts_valid_windows_and_rejects_unsafe_or_reversed_intervals(self):
        self.assertEqual(Window("MAP", 20.0, 40.0), Window.parse("map:20:40"))
        for value in ("MAP:20:20", "OFF:40:20", "BAD:0:10", "MAP:1", "MAP:-1:20"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                Window.parse(value)

    def test_ab_windows_require_matching_duration_and_no_overlap(self):
        validate_windows([Window.parse("OFF:0:60"), Window.parse("MAP:65:125"),
                          Window.parse("TOWER:130:190"), Window.parse("BOTH:195:255")])
        with self.assertRaisesRegex(ValueError, "overlap"):
            validate_windows([Window.parse("OFF:0:60"), Window.parse("MAP:50:110")])
        with self.assertRaisesRegex(ValueError, "unmatched durations"):
            validate_windows([Window.parse("OFF:0:60"), Window.parse("BOTH:65:105")])
        with self.assertRaisesRegex(ValueError, "once"):
            validate_windows([Window.parse("MAP:0:60"), Window.parse("MAP:65:125")])

    def test_deadline_percentage_is_not_video_drop_percentage(self):
        result = percentages({"frames": 100, "missed": 52, "late": 3, "dropped": 0})
        self.assertEqual(52.0, result["missed"])
        self.assertEqual(3.0, result["late"])
        self.assertEqual(0.0, result["dropped"])

    def test_missing_frame_timeline_has_no_fabricated_percentages(self):
        self.assertIsNone(percentages({"frames": 0, "missed": 0,
                                      "late": 0, "dropped": 0})["missed"])


if __name__ == "__main__":
    unittest.main()
