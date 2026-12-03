import unittest
from pathlib import Path
import tempfile
import plan_i_physical as p
class PhysicalTests(unittest.TestCase):
    def test_inventory_all_local_1x(self):
        rows=p.scenarios()
        self.assertEqual(36,len(rows))
        self.assertEqual(36,len({r["id"] for r in rows}))
        self.assertEqual({1},{r["speed"] for r in rows})
        self.assertEqual({1,4,8},{r["feeds"] for r in rows})
        self.assertEqual({120},{r["minimum_seconds"] for r in rows})
        self.assertTrue(all(r["software_drm"] for r in rows if r["device"]=="TCL_55C655"))
    def test_escape_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            with self.assertRaises(ValueError):p.safe_path(Path(temp),"../other")
