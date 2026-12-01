import tempfile
import unittest
from pathlib import Path
from hud_deep_proof import rows_for

class DeepProofTest(unittest.TestCase):
    def test_missing_blocks_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(ValueError,"block inventory"):
                rows_for(Path(tmp),dict(kind="repeat"))
    def test_missing_footer_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            (root/"block-0.txt").write_text("FAIL")
            (root/"block-0.log").write_text("")
            with self.assertRaisesRegex(ValueError,"footer"):
                rows_for(root,dict(kind="endurance"))
