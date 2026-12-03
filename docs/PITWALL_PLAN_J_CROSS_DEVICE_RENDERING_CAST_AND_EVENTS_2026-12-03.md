# Plan J — Modular HUD rendering, cross-device profiles and physical acceptance

**Date:** 3 December 2026 (IST)
**Repository:** cooldarshak/apexview
**Branch:** feature/architecture-g-rust-stitching
**Revision:** Replacement Plan J, Android TV section agreed; mobile candidate discussion pending.
**Status:** Planning only. No application code, CI workflow, build dispatch, release or default changes authorized by this document.
**Supersession:** Earlier Plan J was removed by daabbd9cc5dff56ab672c6aaa06583f92a216945. Do not silently restore its previous mobile recommendations.

## 1. Scope and owner priorities

TCL 55C655 Android TV has visible Track Map/Timing Tower lag and video problems even with one feed. With overlays disabled, multiple feeds can play. Prioritize single-feed smooth video AND smooth accurate HUD, then preserve 1–8 supported feeds with OFF/MAP/TOWER/BOTH scopes. Pitwall Cast from S22 Ultra has laggy map motion on TV receiver; investigate timing and rendering separately. TV battery is irrelevant, but RAM, CPU/GPU, thermal throttling, frame consistency and long-race stability matter. Do not silently reduce video quality, motion rate or feature fidelity.

The owner agreed eight selectable TV settings profiles and a common modular foundation. All eight must also be accessible on mobile for cross-device physical testing. Mobile-specific presets and battery-focused selection remain under discussion, not approved defaults. Future one-second overtake popups and other race events must fit this architecture; this TV section defines compatibility and integration contracts, not unconditional authorization to implement future events.

## 2. Preserve existing functionality

- Android 12+, supported ABIs, single and multiple decoder options, Rust HEVC multiview, one player/decoder on the admitted Rust path, Media3, legitimate F1 TV login/entitlement, Widevine and TCL Software DRM ON; no forced decoder/protection route changes. Single-feed passthrough and multifeed Rust are distinct.
- Preserve captions, audio/commentary, qualities, live/replay, seek/pause, existing playback speed options, saved layouts, free/snap, auto-resize, opacity/font/dot size, map/tower move/resize, tower independent height/minimum width 100dp where feasible, phone single-finger map handle, TV DPAD, controls auto-hide and keep-clear behavior.
- Fixed upper-left angled map callout and label relative geometry must remain unchanged. Owner explicitly permits fixed labels/callouts intersecting track lines. No collision avoidance, shifting, rotation, hiding or design changes. Test clipping, presence, diagonal, alignment and motion. Track intersection is informational; correct obsolete research assertions without altering intended UI.
- Preserve protected content restrictions, Google Cast and Pitwall Cast, clear/protected route boundaries and explicit consent. No unauthorized secure capture/readback or DRM bypass. No paid OpenF1. Pit Circle lower priority; preserve, do not rewrite.
- Owner has phone only, no PC. CI builds, phone-run diagnostics; consolidated changes after approval; reuse compatible evidence from 1015 onward. No main merge or release.

## 3. Evidence basis and limitations

Required reading: docs/handovers/PITWALL_POST_1031_COMPLETE_PLAN_I_EVIDENCE_ANALYSIS_AND_DECISION_2026-12-03.md, docs/PITWALL_PERFORMANCE_AUDIT_PLAN.md, docs/PITWALL_BUILD_983_RESEARCH_AND_IMPLEMENTATION_PLAN_2026-11-30.md, docs/PITWALL_B972_R4_CONSOLIDATED_SURFACE_STORAGE_CI_PLAN_2026-12-01.md, docs/PITWALL_ALL_28_INCREMENTAL_CODING_LEDGER_2026-12-01_CHECKPOINT_12.md, app/src/androidTest/assets/plan_i_variants.json and rust_feed_matrix_variants.json, actual source/test harness and raw archives. Research build 1031 run 47108293590; measured APK source e9067408c9ead367da1d2b1702cac7cfa77fa445, recovery tooling 82e9906d766af82839f0d86d2e1bbcbfd1684fa1. Evidence artifact IDs: 1018 decision 15636027087, screen 15629189429, repeat 15633567844, endurance 15635930938, G0/HUD 15629618232; historical 15707823309; broad 1027 summary 15712125269; focus selection 15714565788; 1031 summary 15722037271, repair 15722732224. Reconstruct comparisons from actual matching windows; local analysis ZIPs are not assumed committed.

Prior audit reported 3589 accepted logical measurement references, 3330 distinct passing keys, 206 focused matched comparisons and 55 full-function qualifying comparisons after excluding permitted label intersection ONLY. These include passthrough, Rust multi and HUD-only; references not all independent. Missing/inactive/unsupported is not zero cost or measured failure. Warm-session peak PSS has starting-state confounds. No emulator proof of actual physical scanout or full GPU/codec attribution.

Prior discussion's TV single-feed BOTH median contrasts across SD576/HD704/FHD1088 50fps (verify original records before using as acceptance baseline):
| Candidate | Peak PSS | CPU | Video throughput | Max gap reduction |
|---|---:|---:|---:|---:|
| GLES + HWUI | +3.1% | -6.3% | +7.3% | +18.3% |
| GLES + Atlas + Instancing + Native | +6.1% | +0.3% | +13.5% | +31.9% |
| Engine + HWUI | +7.3% | -6.1% | +12.6% | +15.3% |
| Native + HWUI | +3.6% | -14.4% | +1.5% | -2.1% |

These are medians across three qualities, not independent repeats. Engine/HWUI regressed at FHD1088. Selective atlas/instancing/Native had high FHD CPU cost; historical 8-feed endurance of hybrid_gles_native reported +22.8% peak PSS, +16.3% ending PSS, -2.6% throughput. Plain GLES + Native (plan_pair_gles_native) is distinct and must not be confused with hybrid_gles_native. No proven universal winner or measured score for new granular hybrid.

## 4. J-TV-A — One modular architecture

Common foundation, NOT an additional settings option. Existing authorized playback/Rust engine -> shared media clock and normalized timing state -> independent map/tower/event consumers -> supported display composition. Reuse existing Kotlin/Android renderers and Rust processing, no new game engine, player, decoder or subscription per overlay. Legacy profile must preserve behavior, including bypassing new scheduling where necessary.

- Retain static circuit/background until actual visual geometry/style/layout changes.
- Moving markers use chosen backend, reusable labels/assets, bounded latest-frame mailbox, common media snapshot; no obsolete-frame backlog.
- Tower retains backgrounds/rows and updates changed regions where supported. Independent surface or Native path as specified.
- Inactive panels do not start or retain unnecessary workers, textures, surfaces, timers or buffers. Shared state stays only for active consumers.
- Shared scheduling and stationary suppression must still react to seeks, flags, layout and live data changes. Preserve visual cadence and fixed callout.
- Composition must preserve clipping, alpha, z-order, controls, captions and future popup visibility; avoid duplicated scene passes and unsafe secure readback.

Audit actual production call sites before coding: TrackMap.kt has static graphics layer/retained foreground; OverlaySpriteRenderer.kt native nodes and GL worker; TvTowerRow.kt dirty-region RenderNodes; HudPanelSurface.kt separate SurfaceControlViewHost. Follow OverlayGlSprites, HudCombinedRawSurface, OverlayHudScheduler, HudMediaClock, PlanIHudResearch, Viewer, Laptop, AppState and receiver routes. Some experimental wiring is test-only. Reuse existing implementation, trace activation, avoid copying instrumentation host into production.

## 5. J-TV-B — Eight settings profiles (agreed order)

| ID | Display name | Map | Tower | Exact preset or contract |
|---|---|---|---|---|
| J-TV-00 | Current / Original | Existing production | Existing production | Exact pre-Plan-J behavior and existing choices |
| J-TV-01 | Preferred Granular Hybrid | Retained static circuit, dedicated GLES moving markers, reusable assets | Independent HWUI with retained/dirty updates | Proposed integrated combination; not exact measured preset |
| J-TV-02 | GLES + HWUI | Dedicated GLES | Independently hosted Compose/HWUI | plan_pair_gles_hwui; panelStrategy=4 |
| J-TV-03 | GLES + Atlas + Instancing + Native | GLES + atlas + instancing | Native View/RenderNode | hybrid_gles_native; atlas=true, instancing=true, coordinated=false, fineTower=false |
| J-TV-04 | Optimized Game Engine + HWUI | GLES + atlas + instancing + coordinated scheduling | Independently hosted Compose/HWUI | plan_pair_engine_hwui; panelStrategy=4, fineTower=true requested as tested |
| J-TV-05 | Native + HWUI | Native View/RenderNode | Independently hosted Compose/HWUI | plan_pair_native_hwui; panelStrategy=4 |
| J-TV-06 | Standard Compose | Compose FULL | Standard Compose tower | Explicit compose benchmark reference |
| J-TV-07 | Custom Configuration | User-selected supported techniques | User-selected supported techniques | Versioned configuration vector |

J-TV-00 stays default until physical signoff and explicit owner approval. Audit and freeze actual production resolution rules and user settings before changes. If identical to Standard Compose for a particular workload, document that equivalence; never manufacture a difference. If exact legacy cannot be preserved, retain old APK as external reference, disclose differences, never falsely label changed behavior original.

J-TV-01 is a proposed distinct granular integration, initially atlas/instancing off unless exact manifest approved otherwise. Use existing static layer/cache and independently paced moving foreground with shared clock and dirty tower. Do not force Android RenderNode into GL or double-compose static layers. Define exact effective flags and distinguish it from J-TV-02 before implementation. If existing GLES/HWUI already implements all proposed techniques, acknowledge equivalence or identify meaningful distinct optimization; do not claim an unmeasured improvement or invent a duplicate engine. Native tower alternative available in Custom. This design detail remains a checkpoint, not an agreed measured winner.

J-TV-02 primary validation candidate for consistent single-feed results, not default. J-TV-03 serious performance challenger with sustained memory concern, preserve exact measured flags. J-TV-04 selective game-engine techniques, not raw game-engine tower; fineTower may be inactive/not applicable with HWUI, report actual activation. J-TV-05 lower CPU fallback, not guaranteed best. J-TV-06 separate benchmark-style control.

panelStrategy=4 tower only; 1 each enabled panel independently; 2 combined; 3 map only. HWUI here is SurfaceControlViewHost-backed Compose, not a Native tower or proof of GPU-only work. Map-only/tower-only/off profiles must resolve active components independently; do not allocate a disabled panel merely to match preset name.

## 6. J-TV-C — Settings and cross-device policy

Settings > Advanced > Android TV Rendering, eight named choices in order above, exclusive radio/dropdown. Show requested and actual effective configuration/flags, description, unavailable capability, fallback reason. Apply, Cancel, Restore Original and Restore Last Working Configuration. Optional Reset to Recommended explicitly selects J-TV-02; never automatically promote. Store stable IDs, versioned preferences, atomic migration, unknown-ID recovery. Preserve prior user settings, independent of decoder/quality/layout. No reinstall/rebuild to compare.

All eight also selectable on phone; future mobile presets also accessible on TV after separately agreed. Receiver selection independent of sender. Clear device recommendation without forcing device-based exclusions. Actual API/graphics/DRM/layout capability restrictions visible. Touch/DPAD, accessible text, focus, back and remote behavior. Same APK.

Custom controls: map Compose/retained Compose/Native/GLES/game-engine; tower Compose/independent HWUI/Native/supported GLES; map/tower/both-independent/combined surface strategies; individual retained circuit/marker/tower regions; texture atlas; instancing; coordinated scheduler; dirty rows/offscreen row; supported research extras (raw markers/full raw/combined raw, Swappy, ADPF, EGL damage, fine tower). Validate applicability/dependencies. Experimental extras off unless explicitly selected/exact preset; static-only/dots-only/sample-only diagnostics not production. Shared essential media clock cannot be disabled. Save Custom separately, don't mutate named presets. Support previously measured plain GLES+Native, retained Compose+Native, retained Compose+HWUI, native/native, combined HWUI and mobile alternatives without creating unapproved defaults. No unsupported state masquerading as active.

## 7. J-TV-D — Routing, switching and ownership

Use immutable resolved config per scene/receiver generation; no uncontrolled process-wide experiment globals. Thread choices through real production map/tower and receiver. Switching: validate, retain current video clock/player/feeds/quality/layout/DRM, retire old owners, create new generation and wait for valid first draw within bounded timeout; stale callbacks ignored, rollback on failure. If hot switch unsafe, explicit viewer reopen with restored position and notice. No silent decoder/protection change, extra player, leaked worker, duplicate surface, stuck retirement or invisible fallback. Verify playing/paused/seek, overlay toggles, resize, layout, restart, orientation, DPAD, reconnect. Fallback is not candidate PASS.

Retain and audit existing compact HEVC, native arenas, JNI buffers, async storage leases, active-buffer protection, free-only allocator trim, shared scheduling, stationary suppression and dirty rows. Do not count existing M66/M75 savings again. Audit Media3MemoryOwners, SteadyArchiveFreeTrimPolicy, OverlayRasterOwnership, native/relay and graphics owners. Distinguish PSS/RSS, Java/native/graphics, allocator active/free, reserves, external codec/GPU UNKNOWN; no double counting. Preserve startup, seek and buffering targets. Avoid unbounded assets/workers/timers. Fix demonstrated integration gaps rather than duplicate implementation.

## 8. J-TV-E — Pitwall Cast

Native receiver owns profile and effective settings; same eight choices, optional receiver override independent of TV local and phone sender. Control-only phone should retire unnecessary local playback/rendering without disturbing required transport; preserve screen-off control and no unintended background local play. Version/capability negotiate any receiver control changes; older receiver graceful fallback. Preserve authorized protected and clear routes, existing baked capture safety and Google Cast video-only consent. No unauthorized secure capture or receiver deployment.

Separate video timing and rendering. Existing publisher position interval 200ms, tower normally 500ms, full refresh 5s; receiver prediction horizon 600/1200ms, freshness checks. Prior clock displacement ~10.56s exceeds horizon. Recheck sender/receiver media-clock mapping, clock probes, epoch/seek/playback identity, packet age/jitter/order, stale intervals, prediction saturation, actual local draw/presentation. Do not simply increase extrapolation or refresh frequency. Bounded prediction and recovery/full refresh, no fabricated future movement. Keep transport and storage leases bounded. Test S22->TCL, one feed BOTH first, all profiles where supported, MAP/TOWER/OFF, seek/pause/reconnect/controller screen off and targeted 4/8 multifeed route regression. Receiver profile can differ from local TV winner. A smoother renderer cannot fix stale coordinates alone.

## 9. J-TV-F — Future feature compatibility

Reserve independent event overlay layer using normalized existing SignalR timing and shared media clock. No duplicate subscription, new decoder or permanent polling/drawing thread. First proposed overtake popup visible one second, auto-dismiss; explicit event if available, otherwise conservative inference with pit/retirement/lap/penalty/timing correction false-positive guards; do not label rank change as confirmed pass without proof. Bounded queue/dedup by session/epoch, stale expiration, deterministic replay/seek/pause, popup above HUD without covering CC/controls, lightweight Compose or compatible isolated layer, no whole-map/tower invalidation. Event toggle and receiver timestamped optional delivery with backward compatibility. Future fastest laps, pit stops, race control etc can reuse contract. UX/event semantics and full feature implementation approval pending; TV renderer design must accommodate these. Test disabled overhead and enabled burst workload where feature implemented.

## 10. J-TV-G — Validation coverage and CI

All eight profiles usable with 1–8 feeds where actual route/source admitted, all scopes OFF/MAP/TOWER/BOTH; not claim 8 x 8 x 4 measured winners. Coverage grid explicitly record PASS/FAIL/UNSUPPORTED/INACTIVE/INCONCLUSIVE, reason and provenance. Custom is a vector, test valid representative combos and dependency boundaries rather than infinite Cartesian matrix. OFF shared equivalent paths may reuse evidence only after proving identical activation/owners/route, not blindly duplicate long playback. Single-feed passthrough vs multifeed Rust separate. Preserve multiple-decoder correctness without conflating performance measurements.

| Phase | Required coverage |
|---|---|
| Functional / activation | All named profiles and representative Custom; 1–8 counts and four scopes, short route/lifecycle checks, both phone and TV test guests |
| Single-feed decision priority | Original and Compose reference, all fixed contenders, BOTH then MAP/TOWER/OFF; SD576/HD704/FHD1088 as supported, 50fps, 1x |
| Multifeed | 4 and 8 feeds BOTH, MAP/TOWER/OFF where supported; cover 2,3,5,6,7 via functional screen and targeted comparable perf windows, identify missing exact evidence rather than infer winner |
| Switching and retirement | Every preset, switch and back, toggles, layout, seek/pause, failure/rollback, no stale owners |
| Repeats and stress | Narrow strongest qualified contrasts, independent alternating/reversed blocks, 120s screen; targeted 10min stress and memory stability |
| Cast | Receiver profile activation, clock/freshness, one-feed BOTH priority, map/tower/off and targeted multifeed; protocol/security regressions |
| Features | Existing functionality, popup compatibility when implemented, no silent DRM/quality/layout regressions |

Use exact source/APK/fixture/guest/harness dependency IDs. Reuse compatible green 1015+ evidence, no pooling cross-epoch observations, no skipping changed dependent tests; build once per exact required signed bundle. Keep native/JNI/host, unit, minified runtime, critical instrumentation, receiver/security/ownership gates. Benchmark 1x only; preserve other playback speeds. Two-minute screening; no blanket 30-min stress or 1.5x benchmark, 10min targeted stress. Group compatible cases into continuous sessions, independent blocks for decision; avoid repeating previous thousands of trials. CI target under 30min where feasible, owner waiting limit one hour: preflight estimate, worker budget and staged continuation if required, disclose remaining scope; do not waive critical gates or fake runtime. Reuse sealed completed units, repair failed/dependent only. Do not trigger until consolidated coding/audit and approval.

## 11. J-TV-H — Physical testing and diagnostics

Same installable APK on TCL and S22. On TV first test original/standard and all fixed candidates at one feed BOTH. Matched same source, position, quality/fps, layout, software DRM, display/refresh, network, temperature and duration. Test same profile OFF/MAP/TOWER/BOTH. Then 4/8 and intermediate 2,3,5,6,7 as supported; screen first, narrow contenders to avoid huge manual workload. Compare top contenders and original in independent alternating/reversed blocks (propose three, 120s each), targeted 10min stress. Add specific longer evidence only if necessary. For local and Cast independent choices. On phone cross-device compare TV profiles alongside pending agreed mobile options; battery testing to be specified separately. Live smoke and reproducible archive testing, actual authorized protected playback, no forced unsupported route. DPAD, layouts, seek, pause, playback controls and quality check. Keep current/original for recovery.

Capture via phone-run start/stop or guided sequence, wireless ADB/aShell/Bugjaeger; no PC. Bounded duration, stale capture cleanup, no hanging stop. Export manifest/raw hashes, profile requested/effective, APK/source/device/ABI, codec/DRM, route and feed count/qualities/fps, scope, refresh/temp, timings, PSS/RSS, Java/native/graphics/allocator, owner lifetimes, CPU/GC, thermal, video callbacks/latches/unique submits/drops, frame timeline/presentation where accessible, startup/seek/buffer, map freshness/motion/draw/swap, tower update/draw, Cast age/clock/prediction and popup counters. Physical scanout/codec/GPU metrics UNKNOWN where unavailable, not zero. No protected capture bypass. Owner's observed map/tower and video smoothness required in report. Compare baseline, median/P95/end/peak and growth, separate starting memory and cache conditions. Do not call all stage timings physical FPS.

## 12. J-TV-I — Frozen acceptance and promotion

Mandatory: correct requested/effective activation, full features and accurate labels, secure route/quality, no extra decoder on single-decoder path, no crashes/ANRs/blank HUD, no unresolved ownership, no stale/corrupt timing, no regression. Evaluate TV single-feed map/tower motion AND video continuity first; then multifeed scaling, sustained memory, CPU/GC/GPU/thermal and long-race stability. Battery excluded for TV. Cast clock freshness and movement separately. Proposed original Plan I diagnostic guardrails peak PSS <=+5%, video throughput >=-5%, max gap <=+10%, growth <=+10MiB, buffering <=+250ms against matched control; not universal physical release limits, preserve applicable master physical targets. Freeze exact practical thresholds before collecting new evidence, report variance and starting PSS; do not silently waive or change criteria. If candidate does not qualify, retain original. Meaningful repeated gains, no mandatory failure, owner approval before per-device/per-route default change. No fixed untested feed-count auto switching, manual choices always available. All measured and proposed configurations remain distinguished.

## 13. Consolidated work packages and signoff

| Work | Description | Status |
|---|---|---|
| J-TV-A | Source/requirements traceability and modular architecture | Planned |
| J-TV-B | Exact eight profiles and legacy reference | Planned |
| J-TV-C | Settings, custom toggles, cross-device/receiver persistence | Planned |
| J-TV-D | Production routing, safe switching, memory and HUD ownership | Planned |
| J-TV-E | Cast receiver profiles and timing investigation | Planned |
| J-TV-F | Future popup compatibility contract | Planned |
| J-TV-G | CI optimization, activation and regression coverage | Planned |
| J-TV-H | Physical cross-device matrix and diagnostics | Planned |
| J-TV-I | Decision and signoff rules | Defined; evidence pending |

Audit all 28 HUD/B972/R4 obligations with actual sources/tests, preserve all previous functions. Work in substantial consolidated batches after approval, no isolated repeated builds. Coding completion separate from CI and physical signoff. Exact granular profile vector needs design/source audit, not presumed independent measured candidate.

## 14. Mobile section — discussion pending, not approved implementation

Owner asked whether mobile investigation included multifeed and four overlay scopes. It did: accepted logical video references across 1–8 feeds OFF/MAP/TOWER/BOTH; not all exact candidate vectors tested at each count. Candidate discussion includes granular hybrid, retained Compose, GLES/HWUI, game-engine/HWUI, Compose/HWUI, GLES+atlas+plain Native tower (plan_pair_atlas_plain: atlas=true, plainTower=true, no instancing). This last differs from TV hybrid_gles_native. These are provisional discussion options only; do not lock or silently restore prior mobile ranking. Require actual battery measurement (no verified energy winner), sustained memory, CPU/thermal and smoothness non-regression; all TV profiles selectable on mobile as agreed. Complete mobile list and battery protocol after owner confirms. Keep current/original default.

End of replacement Plan J (TV scope).
