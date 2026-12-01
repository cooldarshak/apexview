import tempfile
import unittest
import zipfile
import struct
from pathlib import Path
from verify_minified_native_packaging import swappy_inventory, ABIS

class HudSwappyPackagingTest(unittest.TestCase):
    def test_four_abis_and_wrong_architecture(self):
        machines={"arm64-v8a":183,"armeabi-v7a":40,"x86":3,"x86_64":62}
        symbols=b"\0".join(b"Java_app_apexview_HudSwappy_native"+s for s in (b"Open",b"Swap",b"Close"))+b"\0"
        with tempfile.TemporaryDirectory() as root:
            path=Path(root)/"proof.apk"
            for wrong in (False,True):
                with zipfile.ZipFile(path,"w") as apk:
                    for abi in ABIS:
                        data=bytearray(64)
                        data[:4]=b"\x7fELF";data[4]=2 if abi in ("arm64-v8a","x86_64") else 1;data[5]=1;data[6]=1
                        struct.pack_into("<H",data,16,3)
                        struct.pack_into("<H",data,18,3 if wrong and abi=="arm64-v8a" else machines[abi])
                        apk.writestr(f"lib/{abi}/libpitwall_hud_swappy.so",bytes(data)+symbols)
                if wrong:
                    with self.assertRaisesRegex(ValueError,"Invalid shared ELF ABI"):
                        swappy_inventory(path)
                else:
                    self.assertEqual(set(swappy_inventory(path)),set(ABIS))
