import tempfile
import unittest
import zipfile
import struct
from pathlib import Path
from verify_minified_native_packaging import swappy_inventory, swappy_notices, ABIS
from prepare_hud_swappy_attribution import verify_blob, blob_id, BLOBS, PREFIX

class HudSwappyPackagingTest(unittest.TestCase):
    def test_generated_assets_use_agp_variant_task_outputs(self):
        root = Path(__file__).resolve().parents[1]
        gradle = (root / "app/build.gradle.kts").read_text()
        self.assertIn("abstract class PrepareHudSwappyAttribution : Exec()", gradle)
        self.assertIn("@get:org.gradle.api.tasks.OutputDirectory", gradle)
        self.assertIn("abstract val generatedAssets: org.gradle.api.file.DirectoryProperty", gradle)
        self.assertIn("onVariants { variant ->", gradle)
        self.assertIn('generated/hudSwappyAssets/${variant.name}', gradle)
        self.assertIn("addGeneratedSourceDirectory(", gradle)
        self.assertIn("producer, PrepareHudSwappyAttribution::generatedAssets", gradle)
        self.assertIn("inputs.files(aar)", gradle)
        self.assertNotIn('assets.srcDir(hudSwappyAssets)', gradle)
        self.assertNotIn('android.sourceset.disallowProvider=false', (root / "gradle.properties").read_text())
        self.assertIn('if (hudSwappyProof)', gradle)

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

    def test_exact_upstream_notice_is_required(self):
        from unittest.mock import patch
        with tempfile.TemporaryDirectory() as root:
            path=Path(root)/"notice.apk"
            fixture={name: ("fixture "+name).encode() for name in BLOBS}
            with patch.dict(BLOBS, {name:blob_id(data) for name,data in fixture.items()}, clear=True):
                with zipfile.ZipFile(path,"w") as apk:
                    for name,data in fixture.items():
                        apk.writestr("assets/"+PREFIX+name+".txt",data)
                    apk.writestr("assets/"+PREFIX+"NOTICE.txt",b"attribution")
                self.assertEqual(swappy_notices(path),BLOBS)
                with self.assertRaisesRegex(ValueError,"digest mismatch"):
                    verify_blob("LICENSE",b"tampered")
                with zipfile.ZipFile(path,"w") as apk:
                    apk.writestr("assets/"+PREFIX+"LICENSE.txt",fixture["LICENSE"])
                with self.assertRaisesRegex(ValueError,"Missing or duplicate"):
                    swappy_notices(path)
