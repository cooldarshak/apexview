"""Focused physical candidate from current source; no reused application Rust binaries.

Only independently decoded marked fixture inputs and unchanged canonical Swappy
bytes may be carried from a successful same-branch full regression. The current
Rust crate is compiled for all four Android ABIs and host-tested independently.
"""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

import ci_resume as ci
import architecture_g0_stage as stage
from architecture_g0_stage import digest
from architecture_g0_build_id import build_id
from plan_s_layout_diagnostic import APK, certificates, require, version
from plan_t_phone_apk import native_inventory, test_count, validate_run
from stage_hud_swappy_jni import EXPECTED as HUD, fingerprint, SYMBOLS
from verify_minified_native_packaging import ABIS, verify_elf, inventory, swappy_inventory, shared_runtime_inventory, swappy_notices

RUST_ROOT = "native/architecture-g"
RUST_LIB = "libpitwall_g0.so"
SWAPPY_INPUTS = ("app/src/main/cpp/hud", "app/src/hudSwappyProof", "app/src/main/jniLibs",
                 "app/build.gradle.kts", "build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle",
                 "scripts/prepare_hud_swappy_attribution.py", "scripts/stage_hud_swappy_jni.py")
FIXTURE_INPUTS = ("tools/generate_hevc_fixtures.py", "tools/generate_hevc_tile_fixtures.py",
                  "tools/generate_hevc_tile_2x2_fixtures.py", "tools/validate_hevc_tizen_grid_composer.py",
                  "tools/validate_hevc_cmaf_grid.py", "tools/validate_hevc_output_parameters.py")
REQUIRED_CLASSES = {
    "app.apexview.SelectionPresentationTraceTest", "app.apexview.HudPresentationProbeTest",
    "app.apexview.PlanROverlayEvidenceTest", "app.apexview.PlanVOverlayComparisonTest","app.apexview.OverlayPerformanceProbeTest",
    "app.apexview.ViewerOutputTest", "app.apexview.PlanVTransportComparisonTest",
    "app.apexview.scene.ClearSceneOwnerReusePolicyTest", "app.apexview.scene.SceneAtlasFrameFenceTest",
    "app.apexview.scene.SceneCodecTimestampCorrelationTest", "app.apexview.tiled.NativePlanVGeometryTest",
    "app.apexview.cast.CastSidecarMetadataTest", "app.apexview.cast.BakedCastSegmentQueueTest",
    "app.apexview.tiled.PreparedArchivePlaylistStoreTest", "app.apexview.MediaMemoryAccountingTest",
}


def checkout():
    head = ci.git("rev-parse", "HEAD")
    require(head == os.environ["GITHUB_SHA"] and os.environ["GITHUB_REF"] == "refs/heads/" + ci.BRANCH,
            "Unexpected source or branch")
    return head


def unchanged(base, head, paths):
    require(not ci.git("diff", "--name-only", "--no-renames", base, head, "--", *paths),
            "Reused inputs changed; use full regression build: " + ", ".join(paths))


def unique(root, name):
    paths = list(root.rglob(name))
    require(len(paths) == 1 and paths[0].is_file(), "Missing or ambiguous input: " + name)
    return paths[0]


def fixture_hash(data):
    return hashlib.sha256(data).hexdigest()


def prepare(root, run_id):
    head = checkout()
    staging_secret=os.environ.pop("STAGING_KEY_MATERIAL","")
    require(bool(re.fullmatch(r"[1-9][0-9]*", run_id)), "Expected numeric full regression run ID")
    repo = os.environ["GITHUB_REPOSITORY"]
    run = ci.api(f"repos/{repo}/actions/runs/{run_id}")
    validate_run(run, repo)
    base = run["head_sha"]
    subprocess.run(["git", "merge-base", "--is-ancestor", base, head], check=True)
    unchanged(base, head, SWAPPY_INPUTS)
    unchanged(base, head, FIXTURE_INPUTS)
    artifacts = ci.artifact_catalog(ci.list_all(repo, run_id, "artifacts"))
    root.mkdir(parents=True, exist_ok=False)
    evidence = {}
    for name, folder in (("apexview-hevc-output-parameter-validation", "media"),
                         ("plan-j-release-provenance", "release"),
                         ("apexview-custom-debug-apk", "prior"),
                         ("pitwall-apk-footprint-audit", "footprint")):
        evidence[name] = ci.download(repo, artifacts[name], root / folder)
    proof = ci.read(unique(root / "release", "plan-j-release.json"))
    prior = unique(root / "prior", "app-debug.apk")
    require(proof["sourceSha"] == base and proof["apkSha256"] == digest(prior)
            and proof["qualification"] == "CLEAR_DECODER_REGRESSION_NOT_PHYSICAL_ACCEPTANCE",
            "Baseline app and test APKs must match the successful full regression")
    # Exact canonical Swappy source/ABI proof, not inherited application Rust.
    manifest = ci.read(unique(root / "footprint", "swappy-staged-jni.json"))
    require(manifest["sourceSha"] == base and set(manifest["native"]) == HUD,
            "Missing exact Swappy provenance")
    swappy_inventory(prior)
    shared_runtime_inventory(prior)
    swappy_notices(prior)
    with zipfile.ZipFile(prior) as apk:
        for name in sorted(HUD):
            data = apk.read("lib/" + name)
            verify_elf(data, name.split("/")[0], name)
            require(manifest["native"][name] == fingerprint(data), "Swappy canonical bytes mismatch")
            if name.endswith("libpitwall_hud_swappy.so"):
                require(all(symbol in data for symbol in SYMBOLS), "Missing Swappy JNI symbols")
            file = root / "hud-jni" / name
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(data)
    # The prior marked video fixture must equal the bytes in its tested APK.
    # Re-decode both fixture types independently; these remain test inputs,
    # never evidence that the new Rust compositor already passed.
    video = unique(root / "media", "hevc_tizen_cmaf_grid.mp4")
    elementary = unique(root / "media", "tizen_grid_composed_2x1.hevc")
    # Feature branch publication retains the harness only inside the
    # encrypted exact-source stage, not a public instrument APK artefact.
    stage_name = f"g0-encrypted-stage-{run_id}-{run['run_attempt']}"
    with tempfile.TemporaryDirectory(prefix="plan-v-prior-harness-") as tmp:
        temp=Path(tmp)
        evidence[stage_name]=ci.download(repo,artifacts[stage_name],temp/"encrypted")
        bundle=unique(temp/"encrypted","g0-stage.gpg")
        require(digest(bundle)==proof["bundleSha256"],"Prior stage differs from tested regression bundle")
        decrypted=temp/"stage.tar"
        stage.crypt("unpack",bundle,decrypted,stage.derive(staging_secret,stage_name),temp/"gpg")
        stage.unpack(temp/"unpacked",decrypted)
        prior_test=unique(temp/"unpacked","app-debug-androidTest.apk")
        prior_test_sha=digest(prior_test)
        require(prior_test_sha==proof["testApkSha256"],"Baseline regression test APK differs from sealed harness")
        with zipfile.ZipFile(prior_test) as apk:
            require(fixture_hash(apk.read("assets/hevc_tizen_cmaf_grid.mp4")) == digest(video),
                    "Marked fixture differs from previously exercised asset")
    for path in (video, elementary):
        subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-xerror", "-threads", "2",
                        "-i", str(path), "-map", "0:v:0", "-f", "null", "-"], check=True, timeout=90)
    (root / "metadata-test").mkdir()
    (root / "phone-test-assets").mkdir()
    shutil.copy2(video, root / "phone-test-assets" / video.name)
    for name in ("feed_a.hevc", "feed_b.hevc"):
        os.link(elementary, root / "metadata-test" / name)
    ci.dump(root / "candidate.json", dict(sourceSha=head, fixtureSourceSha=base, fixtureSourceRun=run_id,
             priorApkSha256=digest(prior), priorTestApkSha256=prior_test_sha,
             fixtureSha256={video.name: digest(video), elementary.name: digest(elementary)},
             swappySourceSha=base, swappyBytes=manifest["native"], reusedArtifacts=evidence,
             qualification="UNBUILT_PHYSICAL_CANDIDATE", fullReleaseMatrix="NOT_RUN", physicalAcceptance="PENDING"))
    require(not (root / "jni").exists(), "Unexpected prior application Rust staging")


def native_manifest(root):
    head = checkout()
    require(not ci.git("status", "--porcelain", "--untracked-files=all", "--", RUST_ROOT),
            "Native source differs from exact checkout")
    proof = {}
    for abi in ABIS:
        path = root / "abi" / abi / RUST_LIB
        data = path.read_bytes()
        verify_elf(data, abi, str(path))
        elf = subprocess.check_output(["readelf", "-h", "-l", "-n", str(path)], text=True)
        identifier = build_id(elf)
        # ELF LOAD page alignment (64-bit Android 16KiB page-size support).
        if abi in ("arm64-v8a", "x86_64"):
            lines = elf.splitlines()
            align = [lines[i+1].split()[-1] for i, row in enumerate(lines) if row.strip().startswith("LOAD")]
            require(bool(align) and all(int(value, 16) >= 16384 for value in align), "Native ELF alignment below 16KiB")
        proof[abi] = dict(unstrippedSha256=digest(path), buildId=identifier)
    ci.dump(root / "native.json", dict(sourceSha=head, nativeTree=ci.git("rev-parse", f"{head}:{RUST_ROOT}"),
            toolchain="1.91.1", ndk="28.2.13676358", platform=29, abis=proof, freshRootCrate=True))


def checked_native(root):
    head = checkout()
    proof = ci.read(root / "native.json")
    require(proof["sourceSha"] == head and proof["nativeTree"] == ci.git("rev-parse", f"{head}:{RUST_ROOT}")
            and proof["freshRootCrate"] is True and proof["toolchain"] == "1.91.1"
            and proof["ndk"] == "28.2.13676358" and proof["platform"] == 29 and set(proof["abis"]) == set(ABIS),
            "Native artefact source or ABI inventory mismatch")
    for abi in ABIS:
        path = root / "abi" / abi / RUST_LIB
        require(digest(path) == proof["abis"][abi]["unstrippedSha256"], "Native artifact bytes changed")
    return proof


def verify(root, native):
    head = checkout()
    proof = ci.read(root / "candidate.json")
    require(proof["sourceSha"] == head, "Candidate source mismatch")
    native_proof = checked_native(native)
    prior = unique(root / "prior", "app-debug.apk")
    require(digest(prior) == proof["priorApkSha256"], "Baseline bytes changed")
    # Existing full debug verifier covers signer, upgrade, 16KiB ZIP alignment,
    # ABI/build-ID match, all NativeHotPath JNI entry points and symbolication.
    subprocess.run(["bash", "scripts/verify_architecture_g0_apk.sh", str(APK), str(prior), str(native)], check=True)
    rust = inventory(APK, require_symbols=True)
    swappy_inventory(APK)
    shared_runtime_inventory(APK)
    swappy_notices(APK)
    with zipfile.ZipFile(APK) as apk:
        for name, expected in proof["swappyBytes"].items():
            require(fingerprint(apk.read("lib/" + name)) == expected, "Reused Swappy bytes drifted")
    package, code = version(APK)
    old_package, old_code = version(prior)
    require(certificates(APK) == certificates(prior) and package == old_package == "app.apexview_custom"
            and code > old_code and code == 100000 + 2 * int(os.environ["GITHUB_RUN_NUMBER"]),
            "Invalid signed upgrade")
    test_apk = Path("app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk")
    observed = {}
    for line in (root / "phone-apk-identities.sha256").read_text().splitlines():
        sha, name = line.split("  ", 1)
        require(name not in observed, "Duplicate instrumentation APK identity")
        observed[name] = sha
    require(observed == {str(APK): digest(APK), str(test_apk): digest(test_apk)},
            "Candidate APK differed from emulator-tested bytes")
    with zipfile.ZipFile(test_apk) as apk:
        require(fixture_hash(apk.read("assets/hevc_tizen_cmaf_grid.mp4")) ==
                proof["fixtureSha256"]["hevc_tizen_cmaf_grid.mp4"], "Candidate harness used different marked fixture")
    reports = Path("app/build/test-results/testDebugUnitTest")
    from xml.etree import ElementTree
    classes = {case.get("classname") for p in reports.glob("TEST-*.xml")
               for case in ElementTree.parse(p).getroot().findall("testcase")}
    require(REQUIRED_CLASSES <= classes, "Required Plan V/U regression classes missing: " + str(REQUIRED_CLASSES-classes))
    count = test_count(reports)
    report = (root / "phone-tests.txt").read_text()
    require(len(re.findall(r"(?m)^OK \(16 tests\)\s*$", report)) == 1 and
            not re.search(r"FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed", report),
            "Marked one-decoder Android regression incomplete")
    proof.update(apkSha256=digest(APK), versionCode=code, nativeSourceSha=head,
                 nativeSourceRun=os.environ["GITHUB_RUN_ID"], testApkSha256=digest(test_apk),
                 rustNativeProof=native_proof, rustPackaged=rust, nativeLibraries=native_inventory(APK),
                 qualification="PLAN_U_V_PHONE_TEST_CANDIDATE_NOT_RELEASE", focusedJvmTestsPassed=count,
                 markedEmulatorTests=16, nativeHostRegression="PASSED", physicalAcceptance="PENDING")
    ci.dump(root / "candidate.json", proof)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("prepare", "native", "check-native", "verify"))
    parser.add_argument("directory", type=Path)
    parser.add_argument("native", type=Path, nargs="?")
    args = parser.parse_args()
    if args.action == "prepare":
        prepare(args.directory, os.environ["BASELINE_RUN"])
    elif args.action == "native":
        native_manifest(args.directory)
    elif args.action == "check-native":
        checked_native(args.directory)
    else:
        verify(args.directory, args.native)
