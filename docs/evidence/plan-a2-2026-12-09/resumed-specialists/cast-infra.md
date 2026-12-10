# A2-00 cast / qualification infrastructure parallel re-audit

## Scope and state
Actual manual targeted review at immutable snapshots `4215fae` (initial) and `4bad843225dc9f8c186bf81a881f9550c4727135` (resumed); web/cast source unchanged between snapshots. Parent authorized three narrowly scoped evidence/build-gate changes after findings. No APK dispatch, push, physical test, promotion, official release or production authority change. This does NOT claim exhaustive current coverage of all initially inventoried ~309 assigned paths, and A2-00 remains open unless independent audit coverage closes remaining ranges.

## Confirmed fixes committed locally
* `0ad23931`: Overlay pair review checker previously deduped hashes separately by role and checked scope only within each pair. Single dedupe set across raw/video roles, global six-window tested scope/device comparison, explicit mismatch/incomplete labels and no cross-scope deltas. Test covers duplicate content across roles in both directions and mixed device/scope. `test_plan_a2_review_overlay_pairs.py` passed.
* `9c46d577`: Plan V-focused qualification prepared API36 while compileSdk=37; main workflow explicitly documented stable sdkmanager's previous lack of API37. Focused V now conditionally installs API37 only when listed in stable sdkmanager, otherwise retains known-green AGP resolution with explicit AAR metadata/compile and postbuild platform check. Checks both 35/36 signer tools. Gate/command synchronized: 75 selectors, 73 required JVM classes, four exact named methods; 10 newly selected A2/recent tests and five named JNI tests (25 total instrumentation). Tests exercise missing class/method reports, selector-source identities, SDK and test manifest. All ten `test_plan_v_phone_apk.py` tests passed; YAML and changed shell blocks parsed. Actual build duration and device evidence unverified.
* `fe52a06f`: Plan J worker and final gate formerly checked only a one-test footer/raw coverage, not exact named successful status or abort marker. Both now require exact `PlanJPlaybackMatrixAndroidTest#oneDecoderSurvivesEveryProfileAndScope` via the existing status parser, one footer, no abort/crash/failure. A1 relayout's existing exact named proof and all APK/hash/raw coverage requirements unchanged. Two `test_plan_j_release_gate.py` tests passed, including 844 cases/176 overlaps and missing/wrong/duplicate/aborted status negative fixtures. Worker bash syntax passed. No release eligibility expansion.

## Additional observations (not proven in runtime)
* Receiver `web/cast/receiver.mjs:103–127,151–198` resets epoch/frame serial and listens for loadeddata; CAF adoption and ready-state gating exists, but a preexisting video element event preceding first new epoch frame is a code-based possible stale-picture race. If measured on Cast, add fresh presented-frame proof following CAF adoption, with legacy fallback. No assertion of reproduced bug.
* Receiver `web/cast/timing-receiver.mjs:189–201,227–258,275–324,414–433`: caches projected geometry/path/occupancy but repaints static path and label layout on dirty track-map frames; EDGE map projection scans whole outline for each driver. Measure receiver CPU before considering segment index/split static map. Preserve visual parity, freshness and retirement. This concerns receiver CPU, not evidence of Android CPU reduction; existing owner invalidation clamps map motion and expiry.
* G0 A2 JNI actual test-class counts 4+1 agree with `scripts/emulator_shards.py:54` and `scripts/run_rendernode_instrumentation.sh:238,245`. Existing main workflow SDK36 deliberate stable fallback, not unconfigured target. Official release unchanged.
* A2 control freezer, campaign verifier and pair-review scripts distinguish emulator proof from external physical evidence. Physical acceptance still pending; no checked measurements authorize enabling candidate Rust/rendering routes.

## Actually read ranges
Line numbers refer to immutable snapshots unless noted.
| Snapshot | Path | Manual coverage |
|---|---|---|
| 4215fae | web/cast/receiver.mjs | 1–221 (full) |
| 4215fae | web/cast/cast-scene-controller.mjs | 1–194 (full) |
| 4215fae | web/cast/timing-receiver.mjs | 1–434 (full) |
| 4bad843 | .github/workflows/android-debug-apk.yml | 1–215; 248–280; 574–600; 3030–3134; 3779–3845; 3848–3964; 4082–4110; 4348–4370; 4460–4769 |
| 4bad843 | .github/workflows/official-release.yml | 1–205 (full) |
| 4bad843 | scripts/plan_v_phone_apk.py | 1–458 (full; changed sections reviewed at 9c46d577) |
| 4bad843 | scripts/plan_v_phone_instrumentation.py | 1–82 (full) |
| 4bad843 | scripts/plan_v_phone_instrumentation.sh | 1–11 (full) |
| 4bad843 / 9c46d577 | scripts/plan_v_phone_instrumentation_manifest.json | all before/after |
| 4bad843 / 9c46d577 | scripts/test_plan_v_phone_apk.py | all before, changed after |
| 4bad843 | scripts/plan_a1_gate.py | 1–247 (full) |
| 4bad843 / fe52a06f | scripts/plan_j_release_gate.py | 1–65 (full before, changed after) |
| 4bad843 / fe52a06f | scripts/run_plan_j_playback_matrix.sh | 1–58 (full before, changed after) |
| fe52a06f | scripts/test_plan_j_release_gate.py | all before and after |
| 4bad843 | scripts/plan_a2_qualification.py | 1–104 (full) |
| 4bad843 | scripts/plan_a2_physical_campaign.py | 1–173 (full) |
| 4bad843 / 0ad23931 | scripts/plan_a2_review_overlay_pairs.py and test | all before and after |
| current review | app/src/androidTest/java/app/grandvisor/PlanA2NativeSessionShadowAndroidTest.kt and PlanA2SelectionShadowObserverAndroidTest.kt | method identity/count only |
| 4bad843 | app/src/androidTest/java/app/grandvisor/PlanJPlaybackMatrixAndroidTest.kt | sole @Test identity at line28 |
| historical | docs/evidence/plan-a2-2026-12-09/infra.md, cast.md | infra full, cast 1–115; historical reference only |

Unreviewed: workflow gaps outside ranges; other workflow jobs; Android Cast package files not listed; receiver HTML/CSS/other modules and tests; remaining packaging and qualification scripts, macrobenchmark and general tools. Prior audit may cover particular one-time targeted ranges, but not a substitute for actually reread work. No broad exhaustive completion claim.

### Additional packaging and independent-reuse reads
At 4bad843, read full `scripts/verify_minified_native_packaging.py:1–116`, `scripts/verify_architecture_g0_apk.sh:1–91`, and `scripts/plan_j_apk_reuse.py:1–275`. Main independent reuse checks source ancestry and exact production paths/build recipe, source test-assets digests, originally completed job/steps, original app bytes, signatures, package and harness target, and exact staged receipts. Current A2 changes include production source/native paths, so **must not** use independent APK reuse to claim current A2 build identity. Reusable exact prerequisite caches may still be used by their existing guards. No further blocker evidenced in these read paths. Packaging checks actual dynamic NativeHotPath + NativeSessionShadow (three methods) exports on all 4 ABIs, original build IDs and alignment; other Java JNI declarations checked by symbol-string inventory and runtime instrumentation, not necessarily actual dynamic table by the string inventory alone.

### Follow-on receiver and root workflow review
At 4bad843, fully read `app/src/main/java/app/grandvisor/cast/BakedCastSegmentQueue.kt:1–209`, `RelayResourceStore.kt:1–246`, `CastTimingPublisher.kt:1–328`, `cast/local/PitwallReceiverActivity.kt:1–1564`, and `cast/local/FcastConnection.kt:1–169` (paths relative to cast package). Reviewed bounded queue ownership/in-flight accounting; retirement leases/backpressure; off-main timing worker/epoch fences; retained-load clear relay preflight, pending authorization vs old presentation, Media3 and surface owner, stop/destroy and Fcast queue/cancellation. No verified additional blocking regression in these ranges. Receiver timeline prepare is not substitute for physical presentation.
At 4bad843, extended root workflow actual read to all lines 1–1410 (earlier ranges plus 216–247,281–573,600–1410), covering entire primary build through debug upload/minimum API device test and pinned signed predecessor. Remaining workflow section 1411+ outside earlier cited ranges still under review. Old predecessor is deliberately exact, hash sealed; future artifact retention expiry is a maintenance risk (not an observed current failure). No relaxation of signing/identity or test gate.
Additional parent-authorized commit `568a3524`: focused V gate adds ArchiveLaneCandidateTest, ControllerAttachmentTest, CmafHttpReaderTest (78 selectors, 76 classes, four exact methods). All ten focused gate Python tests passed. ControllerAttachmentTest was in parallel owner's work tree during validation; parent must include that source in final build commit.

At 4bad843 fully read additional cast files: `ComposedCmafRelay.kt:1–209`, `SceneCastRelay.kt:1–362`, `BakedCastLiveSession.kt:1–291`, `BakedCastHlsSession.kt:1–204`, `BakedCastDiskStore.kt:1–133`, `BakedCastDiskDirectory.kt:1–142`, `local/CastConnectionService.kt:1–172`, `CastResourceCoordinator.kt:1–160`. Existing relay has bounded workers, socket/lease retirement, protected/public scope; baked publisher already uses conflated queue wakeup, timed audio polling, bounded disk leases and parent pressure. No additional verified blocking defect in these reads. Also extended workflow actual reading 1411–1630 (critical and soak worker setup, staging, exact reuse, artifact identity).

### Completed full root workflow read
At immutable 4bad843, completed actual manual reading of all remaining `.github/workflows/android-debug-apk.yml` ranges 1631–3029, 3135–3778, 3846–3847, 3965–4081, 4111–4347, 4371–4459. Together with prior exact ranges, **all 4,769 lines of that snapshot read**. Reviewed G0 worker/soak, optional adaptive/endurance and HUD campaigns, legacy continuation/reuse and exact source scope, Plan I priorities/breadth/repair, all raw/report gates, historical Plan S diagnostic paths, focused Plan T and current V. The known primary build uses current-source clean Rust compiler root, full JVM suite/lint, fixture generation and exact signed APK bytes; official release remains separate. No additional current A2 build blocker from these remaining workflow lines. Historical hard-coded repair jobs are deliberately tied to old artifacts; those do not qualify current A2 code. Changed focused V hunks reread and tested at 9c46d577 and 568a3524.
Commit `cb2ba805`: static production wiring test updated to assert named Plan J instrumentation gate (exact successful status, footer, abort marker, worker helper) after 51c8fff1/b1254a52 shared changes. Affected test passed. No source authority or release change.

### Final qualification inventory receipt
Commit `a11b5859`: MetadataIndexCandidateTest added; ProgressiveReuseGateTest was already selected/required and now explicitly asserted. Verified the 12 changed/new JVM files between `a87c3551` and `0c8b2748` each map to an exact required class, with no AndroidTest changes in that range. Final V gate 79 selectors / 77 required classes / four explicit methods and 25 exact emulator cases. All 10 focused-gate tests passed after final change. No build/dispatch/push. Current coding proof is local script/test correctness only; CI, real phone and release remain separate. The root workflow and official release workflow of 4bad843 are fully read; broader assigned files not listed above remain unread by this agent and must not inflate A2-00 completion.
