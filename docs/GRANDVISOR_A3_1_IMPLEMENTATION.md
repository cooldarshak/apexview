# GrandVisor A3.1 implementation and verification

13 December 2026 • native-rust • [Plan](GRANDVISOR_PLAN_A3_1.md) • [Ledger](PLAN_A3_1_CODING_STATUS.json) • [Build 1191 baseline](GRANDVISOR_A3_1_BUILD_1191_AUDIT.md)

**Work is partial.** Media3 remains the playback owner. The Rust NDK player runs in the isolated comparison only. No new default, candidate dispatch, release, physical result or promotion is recorded here.

The [authority manifest](evidence/plan-a3-2026-12-10/authority-manifest.md) distinguishes production owners from optional candidates. The ledger maps all 156 earlier items to 13 checkpoints. Each checkpoint records the exact changes, remaining implementation and device acceptance separately. A targeted host check can pass while other work in the same checkpoint remains open.

## What changed in the app

| Area | Observable behavior | Evidence still needed |
| --- | --- | --- |
| Camera changes | Eligible clear replay prepares a future independent group, preserves explicit quality pins and rechecks ownership. Re-arming an unread group shares the existing deadline and skips the discarded group. Logs distinguish cache hits, provider failure, compatibility and deadline. | One decoder must keep every retained feed, audio and captions advancing while the picture grows or shrinks. Group timing can still delay appearance. |
| Overlay work | The retained map candidate submits leased positions to Rust without a second Kotlin placement buffer for pose-only frames. Stationary HUD geometry is retained. The tower consumes accepted native order. Android still prepares text and rows. | Instrument remaining references per frame and compare incremental CPU, frame timing and memory. The old offscreen regression remains open. |
| Session and media | Eligible scalar controls use the Rust session identity and sequence. Native archive admission can claim a waiting lane atomically. Parsed-only playlist cache hits avoid copying raw bytes. | Validate ordinary route activation and retirement, positive payload reuse and pressure. The platform continues to own effects, network paths and lifecycle. |
| Player comparison | A complete warm primary pair can survive interruption when identities and conditions match. A fresh initial pair still runs. Camera and resize fixtures include the last picture. Separate HTTP tests target exact byte offsets, startup and moving playback. | Confirm actual switch latency and recovery, equal buffered time and rapid seek behavior on real clips. |
| Sound | Rust may prefill PCM during video initialization. Its sink waits for a picture. Separate AAC and video events identify extractor failures, timestamps, clock skew and underruns through drain. | Measure real audible output. A successful sink write or EGL submission cannot establish that the user heard sound or saw motion. |
| Automated campaign | The private journal checkpoints every arm. A changed APK cannot skip tests using historic results. Failed selections are recorded and independent cases continue when safe. Heat can pause the run. Successful readback produces a separate publication receipt. | Verify one complete current-APK run in 1,200 s, storage failures, process interruption and resumption. A successful resume cannot establish fresh elapsed time. |

## Reading the results

Open **Settings → Diagnostics → View benchmark results** or **Layout → Diagnostics → View benchmark results**. The dialog shows the latest saved app campaign and player comparison. Open the standalone Player Pilot ZIP there to read its synthetic results separately. Importing it cannot modify the real replay journal or authorize resume. The result is read locally.

The first fresh export uses the existing Download/Pitwall/Benchmark/PlanR directory. Keep the JSON receipt next to its ZIP. The receipt records elapsed time through public ZIP publication. Receipt publication, toast and physical return to the catalogue need separate checks. A missing public receipt leaves timing unconfirmed. The private journal supports another export.

* A **saved pair** is a whole app-recorded comparison. Reviewers can still exclude a pair for incomplete evidence, heat or an observed fallback. A screen with 14 steady comparisons and one timeline transition has covered all 15 pairs. The transition has separate CPU milliseconds and latency.
* A **continuity round** checks the ordered changes, replacement and restoration. Missing motion, changes in owner, extra decoders, wait indicators, unverified audio callbacks or gaps above 100 ms leave the round partial. The EGL correlation records advancing timestamps on a submitted atlas. Identifying moving camera content in each tile needs an independent recording.
* **No final result recorded** identifies an interrupted or still-active journal. A confirmed Android worker exit can identify a crash, memory pressure or timeout. Missing exit evidence stays unclassified.
* Use **Run remaining benchmark tests** on a compatible installation to recover missed work. A fresh full campaign is necessary for the 20-minute claim. Existing Diagnostics entry points run the sequence automatically.

## Reproducing the local audit

Run these from the repository root with private exports outside the checkout. The new tools use Python 3.11 or later. They read the existing files without a network connection. Keep generated reports private.

```sh
python3 -B scripts/plan_a31_status.py
python3 -B scripts/plan_a31_evidence.py "$campaign" --receipt "$receipt"
python3 -B scripts/plan_a31_ownership.py "$campaign"
python3 -B scripts/plan_a31_player.py "$comparison"
python3 -B scripts/plan_a31_confirmation.py "$sealed_campaign" "$receipts" "$raw_root"
python3 -B scripts/plan_a31_parity.py
python3 -B scripts/plan_a31_parity.py --receipts "$parity" --source "$source_sha" --apk "$apk_sha256"
```

* Use a single campaign ZIP as `campaign`. Omit the receipt option on older runs. The report preserves missing observations, feed direction, separate transition costs and p95 sample counts. Tails with fewer than 20 samples are exploratory. `cameraPreparation` records an exact retained cache hit separately from picker metadata consumption. A cache miss can use in-flight work. The checker reports it as load required.
* The ownership tool checks declared operation counts, thread samples, direct map leases, candidate activation and shadow events. Missing or dropped counters stay unresolved. A mixture of paths in one arm calls for frame-level investigation. It cannot by itself establish that both paths ran on the same frame.
* Use one in-app replay comparison ZIP as `comparison`. The player checker rejects a synthetic Pilot file and separates the initial pair, warm pairs, seeks and each streaming phase. It preserves partial arms and missing sink measurements. A texture or submitted picture gives internal timing only.
* Use the existing `plan_a2_physical_campaign.py` seal and receipt workflow for physical comparisons. Include a hash-bound file ending in `-a31-metrics.json` in each steady arm's artifacts. Copy the arm's cell, pair, arm, scopeSha256, apkSha256, startMonotonicNs, endMonotonicNs, physicalDeviceTag and bootEpochTag. Include independently checked booleans `actualOwnerVerified` and `cadenceStable`, measured `observerNoisePoints` from A/A and the samples. Each sample carries elapsedMs, cumulative processCpuMs, pssKiB and thermalStatus. Start at zero elapsed time. Match sampling instants and include the end. If available, record batteryPlugged, energyNwh, renderedFrames and batteryTemperatureDeciC. Energy is device-wide. The reported PSS peak is a sampled peak. No energy inference is allowed from CPU alone.
* Use the same `overlayBaseSha256` in the metrics for matched overlay-off and overlay-on arms. Hash the same device, boot, replay, channels, anchor, cadence, resolution, network, display, brightness, power state and workload settings excluding the overlay factor and implementation. Mismatched data receives no incremental comparison. The script subtracts each implementation's own overlay-off CPU before comparing increments. A/A noise, balanced AB/BA and confidence intervals remain mandatory.
* Running the parity tool alone lists 92 cases additional to the inherited physical campaign. Each subsequent JSON receipt in the ordered list contains case, appSourceSha, apkSha256, physicalDeviceTag, outcome, artifact and sha256. Store each distinct raw capture relative to the receipt file. Use OBSERVED, FAILED, UNAVAILABLE or CANCELLED and give a reason for each non-observation. A later failure reopens a case. No tool can grant independent physical acceptance or promote a route.

## Post-claim recovery

An unclaimed request can be cancelled without releasing the incumbent. A decoder that already took new bytes changes the safe recovery options. On failed publication, the current capture must still own the graph and the candidate must match the claimed source. Retire that mapping, reject late timestamps and seek reuse, invalidate its atlas, and retain the leases until graph close. Restore through the existing authorized recovery path and report an interruption. A stale callback cannot retire a successor. Deferred descriptor restoration, obsolete capture cancellation and actual decoder recovery need device fault injection.
