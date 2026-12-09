import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

import plan_v_phone_apk as v
import plan_v_phone_instrumentation as instrumentation


class PlanVPhoneApkTest(unittest.TestCase):
    def test_named_instrumentation_manifest_requires_each_exact_status_once(self):
        selected=instrumentation.cases()
        self.assertEqual(20,len(selected))
        def report(rows,footer=None):
            footer=len(selected) if footer is None else footer
            out=[]
            for case,code in rows:
                cls,method=case.split("#")
                out += [f"INSTRUMENTATION_STATUS: class={cls}",f"INSTRUMENTATION_STATUS: test={method}",
                        "INSTRUMENTATION_STATUS_CODE: 1",f"INSTRUMENTATION_STATUS: class={cls}",
                        f"INSTRUMENTATION_STATUS: test={method}",f"INSTRUMENTATION_STATUS_CODE: {code}"]
            out.append(f"OK ({footer} tests)")
            return "\n".join(out)
        self.assertEqual(20,instrumentation.verify(report([(x,"0") for x in selected])))
        invalid=(selected[:-1],selected+[selected[0]])
        for rows in invalid:
            with self.assertRaises(ValueError):instrumentation.verify(report([(x,"0") for x in rows]))
        failed=[(x,"0") for x in selected];failed[-1]=(failed[-1][0],"-3")
        with self.assertRaises(ValueError):instrumentation.verify(report(failed))
        wrong_footer=report([(x,"0") for x in selected],16)
        with self.assertRaises(ValueError):instrumentation.verify(wrong_footer)

    def test_native_manifest_requires_current_exact_source_and_all_bytes(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            for abi in v.ABIS:
                binary = root / "abi" / abi / v.RUST_LIB
                binary.parent.mkdir(parents=True)
                binary.write_bytes(abi.encode())
            proof = dict(sourceSha="a"*40, nativeTree="b"*40, freshRootCrate=True,
                         toolchain="1.91.1", ndk="28.2.13676358", platform=29,
                         abis={abi:dict(unstrippedSha256=v.digest(root/"abi"/abi/v.RUST_LIB))
                               for abi in v.ABIS})
            v.ci.dump(root/"native.json", proof)
            with patch.object(v, "checkout", return_value="a"*40), patch.object(v.ci, "git", return_value="b"*40):
                self.assertEqual(proof, v.checked_native(root))
                (root/"abi"/v.ABIS[0]/v.RUST_LIB).write_bytes(b"stale")
                with self.assertRaisesRegex(ValueError, "bytes changed"):
                    v.checked_native(root)
                proof["sourceSha"]="c"*40
                v.ci.dump(root/"native.json", proof)
                with self.assertRaisesRegex(ValueError, "source"):
                    v.checked_native(root)

    def test_no_reuse_if_any_fixture_or_swappy_build_input_changed(self):
        with patch.object(v.ci, "git", return_value=""):
            v.unchanged("a", "b", v.SWAPPY_INPUTS)
        with patch.object(v.ci, "git", return_value="app/src/main/cpp/hud/CMakeLists.txt"):
            with self.assertRaisesRegex(ValueError, "Reused inputs changed"):
                v.unchanged("a", "b", v.SWAPPY_INPUTS)

    def test_retry_requires_exact_explicit_pair_and_unchanged_native_recipe(self):
        self.assertEqual(("12", "34"), v.split_runs("12:34"))
        self.assertEqual(("12", ""), v.split_runs("12"))
        for invalid in ("12:12", "12:", ":34", "12:34:56", "a2345"):
            with self.assertRaises(ValueError):
                v.split_runs(invalid)
        workflow = (Path(__file__).resolve().parents[1] / v.ci.WORKFLOW).read_text()
        self.assertIn("cargo +1.91.1 ndk --platform 29", v.compile_recipe(workflow))
        self.assertNotEqual(v.compile_recipe(workflow), v.compile_recipe(workflow.replace("--platform 29", "--platform 28")))
        self.assertIn('retry-native "$RUNNER_TEMP/plan-v-native"', workflow)
        self.assertIn('retry-inputs "$RUNNER_TEMP/plan-v-candidate"', workflow)

    def test_explicit_dispatch_parallel_prerequisites_and_no_release_claim(self):
        root = Path(__file__).resolve().parents[1]
        workflow = (root / v.ci.WORKFLOW).read_text()
        new = workflow.split("\n  plan_v_native:\n")[1]
        self.assertIn("cargo +1.91.1 clean --release --package pitwall_g0", new)
        self.assertIn("-t armeabi-v7a -t arm64-v8a -t x86 -t x86_64", new)
        self.assertIn("needs: [plan_v_native, plan_v_host_regression, plan_v_inputs]", new)
        self.assertIn("inputs.plan_i_phase == 'plan-v-phone-apk'", new)
        self.assertNotIn("plan_t_phone_apk.py prepare", new)
        self.assertLess(new.index("scripts/plan_v_phone_instrumentation.sh"),new.index("pitwall-plan-u-v-phone-candidate-NOT-RELEASE"))
        instrument = (root / "scripts/plan_v_phone_instrumentation.sh").read_text()
        self.assertIn("plan_v_phone_instrumentation.py --list", instrument)
        self.assertIn("plan_v_phone_instrumentation.py --verify", instrument)
        manifest=(root/"scripts/plan_v_phone_instrumentation_manifest.json").read_text()
        self.assertIn("SingleDecoderSceneInstrumentationTest", manifest)
        self.assertIn("SurfaceDecoderSceneInstrumentationTest", manifest)
        self.assertIn("NativePlanVTimingAndroidTest", manifest)
        self.assertIn("phone-apk-identities.sha256", instrument)
