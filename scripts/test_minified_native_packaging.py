import tempfile
import struct
import unittest
import zipfile
from pathlib import Path
from verify_minified_native_packaging import ABIS, compare

class MinifiedNativePackagingTest(unittest.TestCase):
    def apk(self, path, abis=ABIS, suffix=b""):
        with zipfile.ZipFile(path, "w") as archive:
            for abi in abis:
                header = bytearray(64)
                header[:7] = b"\x7fELF" + bytes((2 if abi in ("arm64-v8a", "x86_64") else 1, 1, 1))
                struct.pack_into("<HH", header, 16, 3, {"arm64-v8a":183,"armeabi-v7a":40,"x86":3,"x86_64":62}[abi])
                archive.writestr(f"lib/{abi}/libpitwall_g0.so", header + abi.encode() + suffix)

    def test_a2_shadow_abi_requires_all_three_symbols(self):
        from verify_minified_native_packaging import required_jni_symbols
        symbols=required_jni_symbols()
        self.assertTrue({f"Java_app_grandvisor_NativeSessionShadow_{m}" for m in ("nativeOpen","nativeCommand","nativeClose")} <= symbols)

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
