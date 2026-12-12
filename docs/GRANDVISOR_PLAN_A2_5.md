# GrandVisor Plan A2.5

Approved for native-rust. Work without special agents, report progress every ten minutes, and dispatch one candidate build only after available checks pass. Provide automated regressions and one-click device coverage. Physical qualification and player promotion are separate.

## Build 1185 evidence
22/30 benchmark arms measured, 8/15 pairs qualified, 5/6 continuity rounds and 6/6 HUD windows completed. Eight arms were budget-skipped yet the budget counter was zero. The run stopped during continuity and exported partial results. Median replacement was 7.43 seconds with a maximum polled codec-progress gap of 2.31 seconds. Two matched replay A/B pairs measured 61.68% Rust versus 66.47% Media3 process CPU and Rust texture startup 7 and 28 ms later. The original source-only candidate timed out. The HUD control recorded one unexpected native event.

## Playback
Correlate admission, construction, source preparation, source install, decoder events, audio lifecycle, and the first correctly identified moving frame per added feed. Keep one video decoder and the incumbent picture and programme audio alive through compatible clear replay changes. Prepare bounded exact media in the background, use validated compatible boundaries, preserve the incumbent on late or incompatible replacement, cancel superseded work, and verify latest seek wins. Distinguish prepared and cold changes, measure resource costs, and test one, two, four, five and eight feeds including 1080p to 540p. Proposed device targets: 100 ms p95 feedback, 500 ms p95 prepared feed appearance, no visible freeze or audible gap. Keep physical presentation and audio evidence explicit.

## Complete benchmark
Keep 30 arms, 15 pairs, six balanced continuity rounds, six HUD windows, and 108 geometry cases. Give formal Source Timeline and previously starved pairs early coverage, remove setup duplication without weakening matched conditions, and verify an end-to-end 20-minute run including export. Use consistent per-case structured dispositions across deadlines, finalization, coverage and export. Preserve compatible verified pairs only. Diagnose source-only timeout and renderer event leakage. Verify stop, catalogue return, toast and export independently. Retain physical geometry and touch tests.

## Expanded player comparison
Keep the exact HEVC decoder screen, balance order across pairs, separate first-process and warm effects, sample thermal state across each arm, record explicit pair rejection reasons, preserve partial results, and automate identical seeks, playback and lifecycle actions. Extend to matched authorized audio, streaming, feed changes, recovery, rendition, and supported DRM and Cast routes. Record unsupported capabilities explicitly. Add representative samples and repeated phone/TV device evidence before default promotion. Media3 remains the production baseline during qualification.

## Remaining A2 evidence
Reconcile individual checkpoints. Verify fresh metadata reuse without relaxing freshness, repeat Native Lane and eight-feed Scheduler Shadow with separate transition and steady CPU, isolate map/tower/HUD A/B with A/A controls, repeat instancing, atlas, descriptor-only and offscreen rows, attribute archive interruptions, verify Pilot terminal stage and resource teardown, and keep endurance and independent promotion review outstanding until qualified.

## Run the automated checks on a device

1. Open a long recorded race and start the main broadcast at 1× using single-decoder playback.
2. Open **Layout → Diagnostics → Run complete Plan A2.5 benchmark (20 min)**. Leave GrandVisor in the foreground. The test manages the feeds, map, timing tower and experimental settings.
3. When the toast appears and playback returns to the catalogue, find the latest `GrandVisor-A22-*.zip` in `Download/Pitwall/Benchmark/PlanR`. If the toast reports an incomplete run, the ZIP contains the observed results. **Export last Plan A2.2 benchmark ZIP** includes the original terminal publication receipt. **Resume incomplete Plan A2.2 benchmark** can reuse qualified pairs when the replay, device, build, settings, and network match.
4. Reopen the race and select **Layout → Diagnostics → Compare Media3 and Rust NDK (video, audio, seeks, and recovery)**. The comparison sets up an additional feed if needed and exports its own `GrandVisor-A23-player-*.zip` in the same directory. Share both ZIPs to qualify the campaign and player screen.

The [coding status](PLAN_A2_5_CODING_STATUS.json) records the remaining implementation and device gates. The archive measures elapsed time through ZIP publication in the terminal receipt. CPU effects are measured per process and percentage values can exceed 100% when work spans cores. The player screen isolates authorized clear programme audio and adjacent replay video groups. The HTTP delay and recovery arms use a private loopback origin. The camera cutover samples two distinct camera sets on one encoded track. Actual provider adaptation, protected playback, and simultaneous audio and video remain separate comparisons.
