import tempfile
import unittest
import zipfile
from pathlib import Path
from verify_minified_native_packaging import ABIS, compare

class MinifiedNativePackagingTest(unittest.TestCase):
    def apk(self, path, abis=ABIS, suffix=b""):
        with zipfile.ZipFile(path, "w") as archive:
            for abi in abis:
                archive.writestr(f"lib/{abi}/libpitwall_g0.so", b"\x7fELF" + abi.encode() + suffix)

    def test_complete_matching_package_and_negative_coverage(self):
        with tempfile.TemporaryDirectory() as tmp:
            a, b = Path(tmp) / "debug.apk", Path(tmp) / "benchmark.apk"
            self.apk(a)
            self.apk(b)
            self.assertEqual(compare(a, b)["runtimeJni"], "NOT_TESTED")
            self.apk(b, ABIS[:-1])
            with self.assertRaises(ValueError):
                compare(a, b)
            self.apk(b, suffix=b"changed")
            with self.assertRaises(ValueError):
                compare(a, b)

if __name__ == "__main__":
    unittest.main()
