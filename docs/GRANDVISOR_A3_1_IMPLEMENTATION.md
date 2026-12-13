# GrandVisor A3.1 implementation and verification

13 December 2026 • native-rust • [Plan](GRANDVISOR_PLAN_A3_1.md) • [Ledger](PLAN_A3_1_CODING_STATUS.json) • [Build 1191 baseline](GRANDVISOR_A3_1_BUILD_1191_AUDIT.md)

**Work is partial.** Media3 remains the playback owner. The Rust NDK player runs in the isolated comparison only. No new default, candidate dispatch, release, physical result or promotion is recorded here.

The [authority manifest](evidence/plan-a3-2026-12-10/authority-manifest.md) distinguishes production owners from optional candidates. The ledger maps all 156 earlier items to 13 checkpoints. Each checkpoint records the exact changes, remaining implementation and device acceptance separately. A targeted host check can pass while other work in the same checkpoint remains open.

## What changed in the app

| Area | Observable behavior | Evidence still needed |
| --- | --- | --- |
| Camera changes | Eligible clear replay prepares a future independent group, preserves explicit quality pins and rechecks ownership. Re-arming an unread group shares the existing deadline and skips the discarded group. Logs distinguish cache hits, provider failure, compatibility and deadline. | One decoder must keep every retained feed, audio and captions advancing while the picture grows or shrinks. Group timing can still delay appearance. Cancellation of the exact speculative OkHttp request is covered separately from Cronet and native transport. |
| Overlay work | The retained map candidate submits leased positions to Rust without a second Kotlin placement buffer for pose-only frames. Stationary HUD geometry is retained. The tower consumes accepted native order. Android still prepares text and rows. | Instrument remaining references per frame and compare incremental CPU, frame timing and memory. The old offscreen regression remains open. |
| Session and media | Eligible scalar controls use the Rust session identity and sequence. Native archive admission can claim a waiting lane atomically. Parsed-only playlist cache hits avoid copying raw bytes. | Validate ordinary route activation and retirement, positive payload reuse and pressure. The platform continues to own effects, network paths and lifecycle. |
| Player comparison | A complete warm primary pair can survive interruption when identities and conditions match. A fresh initial pair still runs. Camera and resize fixtures include the last picture. Separate HTTP tests target exact byte offsets, startup and moving playback. | Two additional pairs jump across real group boundaries and immediately supersede a middle-group request. Check actual switch latency, exact buffered time, final texture, audible seek recovery and real clips on device. |
| Sound | Rust may prefill PCM during video initialization. Its sink waits for a picture. Separate AAC and video events identify extractor failures, timestamps, clock skew and underruns through drain. | Measure real audible output. A successful sink write or EGL submission cannot establish that the user heard sound or saw motion. |
| Automated campaign | The private journal checkpoints every arm. A changed APK cannot skip tests using historic results. Failed selections are recorded and independent cases continue when safe. Heat can pause the run. Successful readback produces a separate publication receipt. | Verify one complete current-APK run in 1,200 s, storage failures, process interruption and resumption. A successful resume cannot establish fresh elapsed time. |

### Programme audio after a seek

The replay comparison automatically adds two audio-only pairs in opposite engine order when the normalized clear AAC sample is 1–6 seconds long. Each arm dispatches an obsolete 85% target immediately followed by a seek to 55%, then a second burst ending at 20%. It records the first accepted PCM timestamp and elapsed time to sink progress for both directions. The private comparison has a separate budget from the 20-minute campaign. In `plan_a31_player.py` read `programmeSeek` separately from `rapidSeek`. Rejected arms and unavailable clips remain visible. This test cannot establish simultaneous picture and sound, live-provider behavior or a reason to change the production player.

## Reading the results

Open **Settings → Diagnostics → View benchmark results** or **Layout → Diagnostics → View benchmark results**. The dialog shows the latest saved app campaign and player comparison. Open the standalone Player Pilot ZIP there to read its synthetic results separately. Importing it cannot modify the real replay journal or authorize resume. The result is read locally. Under **Media3 and Rust NDK**, use **Export saved comparison ZIP** for the latest terminal comparison. It will refuse a stale selection or an active worker. A recovered interrupted report keeps its original reason. A failed storage write does not require a new replay run when the private report is intact.

The first fresh export uses the existing Download/Pitwall/Benchmark/PlanR directory. Keep the JSON receipt next to its ZIP. The receipt records elapsed time through public ZIP publication. Receipt publication, toast and physical return to the catalogue need separate checks. A missing public receipt leaves timing unconfirmed. Use the original ZIP and its separate JSON receipt. The offline verifier compares the SHA-256 of the entire ZIP against the receipt and also requires matching run, source revision and APK. A later export or a report from a previous version cannot independently prove first publication time. The private journal supports another export.

* A **saved pair** is a whole app-recorded comparison. Reviewers can still exclude a pair for incomplete evidence, heat or an observed fallback. A screen with 14 steady comparisons and one timeline transition has covered all 15 pairs. The transition has separate CPU milliseconds and latency.
* A **continuity round** checks the ordered changes, replacement and restoration. Missing motion, changes in owner, extra decoders, wait indicators, unverified audio callbacks or gaps above 100 ms leave the round partial. The EGL correlation records advancing timestamps on a submitted atlas. Identifying moving camera content in each tile needs an independent recording.
* On a full eight-feed run the offline checker verifies 77 ordered add, remove, replace and restore changes over six rounds, including the longer first round. A missing action, second decoder, stalled submission, audio event or wait indicator leaves continuity unverified. Additional seek and quality actions retain their own results.
* The in-app map diagnostic records 108 cases on one active canvas with four angles. The host placement test separately checks 108 combinations of two canvas shapes, two angles, three scales and nine positions. It restores the serialized panel and checks the circuit and controls on offset canvases. Both sets remain distinct from real activity rotation, physical dragging, D-pad use and restarting the app.
* **No final result recorded** identifies an interrupted or still-active journal. A confirmed Android worker exit can identify a crash, memory pressure or timeout. Missing exit evidence stays unclassified.
* Use **Run remaining benchmark tests** on a compatible installation to recover missed work. A fresh full campaign is necessary for the 20-minute claim. Existing Diagnostics entry points run the sequence automatically.

## Reproducing the local audit

Run these from the repository root with private exports outside the checkout. The new tools use Python 3.11 or later. They read the existing files without a network connection. Keep generated reports private.

```sh
python3 -B scripts/plan_a31_status.py
python3 -B scripts/plan_a31_evidence.py "$campaign" --receipt "$receipt" --completion "$completion"
python3 -B scripts/plan_a31_ownership.py "$campaign"
python3 -B scripts/plan_a31_player.py "$comparison"
python3 -B scripts/plan_a31_confirmation.py "$sealed_campaign" "$receipts" "$raw_root" --trace-processor "$trace_processor"
python3 -B scripts/plan_a31_parity.py
python3 -B scripts/plan_a31_parity.py --receipts "$parity" --source "$source_sha" --apk "$apk_sha256"
```

* Use a single campaign ZIP as `campaign`. For a new run keep the original ZIP, its `-receipt.json` and its `-completion.json` together. The first receipt binds the hash of the published archive. The second records notification dispatch after a resumed catalogue frame. Its attempt ID must match both earlier files. If the completion file is missing, use a later private re-export of that same attempt as `completion`. Omit unavailable options on older runs. A successful notification call cannot prove the user saw the toast. The report preserves missing observations, feed direction, separate transition costs and p95 sample counts. Tails with fewer than 20 samples are exploratory. `cameraPreparation` records an exact retained cache hit separately from picker metadata consumption. A cache miss can use in-flight work. The checker reports it as load required.
* Each arm reports the steady playback process separately from the sampled inventory. The visible Android UID group uses cumulative CPU ticks over its own interval, in which 100% represents one core. The verifier excludes changing process identities, clock changes and counter resets. Android may restrict or cache peer PSS. Do not add the two CPU readings or count external codec services as sampled. Short-lived workers can fall between samples.
* Record inventory endpoint offsets from the playback window and battery counter resolution. Zero observed discharge, charging, missing readings and increases anywhere in the sample series yield no energy estimate. A/A observer cost and external power measurements still matter.
* The ownership tool checks declared operation counts, thread samples, direct map leases, candidate activation and shadow events. Missing or dropped counters stay unresolved. A mixture of paths in one arm calls for frame-level investigation. It cannot by itself establish that both paths ran on the same frame.
* Use one in-app replay comparison ZIP as `comparison`. The `rapidSeek` section is separate from the within-group seek. The test takes the actual three-part high/low/high timeline, issues two commands without waiting for the first and then reverses direction. It records the first submitted picture after dispatch, rejects a wrong target or extra decoder initialization, and compares the same fixture identity and boundaries. This measures video submission only. The player checker rejects a synthetic Pilot file and separates the initial pair, warm pairs, seeks and each streaming phase. It preserves partial arms and missing sink measurements. A texture or submitted picture gives internal timing only.
* Use the existing `plan_a2_physical_campaign.py` seal and receipt workflow for physical comparisons. Include a hash-bound file ending in `-a31-metrics.json` in each steady arm's artifacts. Copy the arm's cell, pair, arm, scopeSha256, apkSha256, startMonotonicNs, endMonotonicNs, physicalDeviceTag and bootEpochTag. Include independently checked booleans `actualOwnerVerified` and `cadenceStable`, measured `observerNoisePoints` from A/A and the samples. Each sample carries elapsedMs, cumulative processCpuMs, pssKiB and thermalStatus. Start at zero elapsed time. Match sampling instants and include the end. If available, record batteryPlugged, energyNwh, renderedFrames and batteryTemperatureDeciC. Energy is device-wide. The reported PSS peak is a sampled peak. No energy inference is allowed from CPU alone.
* Use the same `overlayBaseSha256` in the metrics for matched overlay-off and overlay-on arms. Hash the same device, boot, replay, channels, anchor, cadence, resolution, network, display, brightness, power state and workload settings excluding the overlay factor and implementation. Mismatched data receives no incremental comparison. The script subtracts each implementation's own overlay-off CPU before comparing increments. A/A noise, balanced AB/BA and confidence intervals remain mandatory.
* Running the parity tool alone lists 92 cases additional to the inherited physical campaign. Each subsequent JSON receipt in the ordered list contains case, appSourceSha, apkSha256, physicalDeviceTag, outcome, artifact and sha256. Store each distinct raw capture relative to the receipt file. Use OBSERVED, FAILED, UNAVAILABLE or CANCELLED and give a reason for each non-observation. A later failure reopens a case. No tool can grant independent physical acceptance or promote a route.

### Matching the device measurements

* `observerCalibration` in a metrics file names `report`, `reportSha256` and six `witnesses`. Supply the A/A lean and detailed windows before the workload, matched by boot, phone or TV, thermal state, overlay choices and playback settings. Missing calibration prevents a calibrated result.
* For a Perfetto capture, put the file and its SHA-256 in the existing arm artifact list. In `schedulerTrace` include `file`, `clock` set to `BOOTTIME` and `mainPid`. Set `trace_processor` to the local Perfetto trace processor executable. The query counts short-lived app workers and keeps shared services separate. Omit the option when traces are unavailable. The all-process result then remains unverified.
* For each endurance capture, retain a hash-bound `-a31-metrics.json` file with the matching receipt metadata including `appSourceSha`. Keep cumulative rendered frames and the same time, thermal, battery and power fields as the steady windows. Record interrupted trials. A severe reading is reported at its first sampled time. Missing or plugged-in energy readings cannot establish a discharge benefit. The slowest interval is a sampled average, so individual pauses still need frame traces.
* The two historic identifiers `TCL_55C655` and `TCL_G09` denote the model and device name of the same target TV. Check the physical device tag in both reports. Another TV, an emulator or a phone cannot qualify it.

### Measuring a TV or a powered device

Use a calibrated external power meter for the whole device when a battery counter is absent. Put the meter file in the arm's sealed artifact list. Add `externalPower` to the corresponding metrics with `file`, `calibration` and `calibrationSha256`. The calibration file must identify the meter and reference using `meterTag` and `referenceTag`. Record `meterMilliJoules` and `referenceMilliJoules` for the same calibration interval. The meter file must identify the same meter and match the source, APK, device, boot, workload, arm, cell and pair. Use `scope` of `WHOLE_DEVICE` and aligned `BOOTTIME` as the `clock`. Each element of `readings` contains `monotonicNs` and cumulative `milliJoules`. The first and last readings must span the exact capture. Keep clock alignment and reference calibration evidence available for independent review.

The checker scales the measured energy difference by the reference-to-meter ratio. It rejects resets and mixed meter calibrations. A TV result measures total wall energy including the screen. It cannot isolate app power or establish phone battery life.

## Post-claim recovery

An unclaimed request can be cancelled without releasing the incumbent. A decoder that already took new bytes changes the safe recovery options. On failed publication, the current capture must still own the graph and the candidate must match the claimed source. Retire that mapping, reject late timestamps and seek reuse, invalidate its atlas, and retain the leases until graph close. Restore through the existing authorized recovery path and report an interruption. A stale callback cannot retire a successor. Deferred descriptor restoration, obsolete capture cancellation and actual decoder recovery need device fault injection.

## Local verification on 13 December 2026

| Check | Local observation | Limit |
| --- | --- | --- |
| Application at [0ea61ef3](https://github.com/cooldarshak/apexview/commit/0ea61ef3fcf18c3254ea377041adb058dec7351a) | 2,149 JVM tests passed, zero skipped. Lint completed with zero errors, 234 warnings and 10 hints. Android test sources and app and macrobenchmark variants compiled. | No installed build or connected instrumentation run. |
| Rust at [bc930805](https://github.com/cooldarshak/apexview/commit/bc9308050e7508622b8090a6cca51907c3bc25d2) | 200 tests passed, zero ignored. Strict host Clippy passed. Fresh release libraries linked for ARMv7, ARM64, x86 and x86-64. All 157 required app Java bindings resolved before and after stripping. Build IDs survived and LOAD alignment met 16 KiB on 64-bit and 4 KiB on 32-bit. Removing the rapid seek export made verification fail. | The three additional probe and standalone Pilot exports have separate consumers. Packaged symbols, alignment inside the ZIP, signing and upgrade are pending. |
| Inspection tools at [4f26a435](https://github.com/cooldarshak/apexview/commit/4f26a435f0d176d29aa12567051cb7bd8b3c91b7) | 700 Python tests passed. All three Node receiver programs passed. The standalone Pilot passed verification with all four native targets. | The Pilot is a synthetic fixture. Its results cannot authorize playback replacement. |
| Host JNI and media | 4,000 archive demand cases and 4,000 foreground-worker cases accepted. Mesa checked 16,384 glyph pixels, held and retired allocations, and texture reuse. HTTP/1.1, HTTP/2 and HTTP/3 each returned 4,194,304 expected bytes on controlled origins. The HEVC fixture yielded 150 frames at widths 256 → 512 → 256 with exactly matching retained luma. | No provider hit-rate, display timing, audio output or device power conclusion. Host profile comparisons use synthetic input. |
| Failure injection | Three picker cancellation cases passed over 50 repetitions. The integrated suite includes five storage and receipt tests. The checker accepted the exact fixture archive with its matching public receipt and rejected mismatched identities. | Real Android low-storage behavior, thermal interruption, worker death and terminal cleanup latency remain open. |
| Cloud test isolation | One instrumentation runner test previously left 69 orphaned `tr` children. The shell now waits on the full pipeline. The same test left zero, and the full suite produced no further orphaned `tr` processes. | Already exited processes remain owned by the environment's PID 1. The shell fix prevents new leaks from this operation. |

The hashes above identify the last changes to the respective source sets. The status ledger distinguishes each scoped result from complete checkpoint verification. No percentage of CPU, RAM, energy or thermal improvement is claimed for the new code. The offline overlay review recomputes the Build 1191 deltas against the raw measured process times. That comparison is useful for prioritizing the map and cannot qualify a later revision.

### Reproduction

Use the project Android SDK, NDK, JDK and Rust toolchains, the same authorized local test fixtures and the four native ABI libraries. The application checks used Gradle 9.3.1 with two workers and the Kotlin compiler in process. The media test requires the files emitted into `GRANDVISOR_HEVC_OUTPUT_PARAMETER_DIR` during the unit tests. The native checks use the lockfile and already available dependencies.

```sh
(cd native/architecture-g && cargo test --offline --locked && cargo clippy --offline --locked --all-targets -- -D warnings)
gradle --offline --no-daemon --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process \
  testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin :app:compileBenchmarkKotlin \
  :macrobenchmark:compileDebugKotlin :macrobenchmark:compileBenchmarkKotlin --continue
python3 -B scripts/plan_a26_adaptive_hevc_probe.py "$GRANDVISOR_HEVC_OUTPUT_PARAMETER_DIR" --sources "$GRANDVISOR_HEVC_TILE_FIXTURE_DIR"
bash scripts/plan_a2_native_profile_probe.sh --media
python3 -B -m unittest discover -s scripts -p 'test_*.py'
for test in tools/test_*receiver.mjs; do node "$test" || exit 1; done
(cd experiments/plan-a21-native-player && bash verify-and-package.sh --verify-only)
```

### What still prevents closure

* **Production ownership and duplication** remain open for untraced calls, per-frame reference work, map labels and geometry, tower dirty text and uploads, layout effects and recovery, and byte lifetimes across transport and cache boundaries.
* **Playback and tests** require actual sample consumption, uninterrupted audio and captions, exact buffering at matched network faults, stale texture checks, rapid seek audio, lifecycle and terminal fault coverage. The automatic campaign and the isolated player comparison have separate budgets. Passing the checker on a fixture does not show that a real 1,200-second run succeeded.
* **Physical proof** requires the installed candidate, observed owners, externally synchronized picture and sound, balanced resource trials with calibrated observer cost, sustained energy and thermal traces, parity and rollback on the actual devices. Independent review and any production change remain separate decisions.
