# Plan S: Build 1118 consolidated physical evidence and near-instant playback
Date: 2026-12-07 IST. Branch: feature/architecture-g-rust-stitching. Tested build 1118 (1.0.2236), source 813f5828c09483cc5becec56d1a97e17a6fb4dc0. Prior handover: [Build 1118](handovers/PITWALL_BUILD_1118_PHYSICAL_TEST_REVIEW_AND_PLAN_S_NEAR_INSTANT_PLAYBACK_HANDOVER_2026-12-07.md). Subsequent RF correction 1ea0c9d66fae25f1622daced328af7a4dd1d1e9b: 47 host wiring checks reported passed, not physical verification. User approved starting S-20/25/26/29 first; remaining work follows explicit scope. No new build requested.
## Evidence and limitations
Additional 5 rotated logs (~21.6 MB), PlanR.zip (15 checkpoints and 3 aggregate reports), ~64 MB compressed Perfetto, Galaxy S22 Ultra SM-S908E Android 16. Profile test: four feeds, one decoder, 1080p main plus three 540p, 1920x2176, GLES+HWUI, both overlays, 60 s. Scenario matrix: 1/4/8 feeds, all four overlay states, 51 actions, output 1920x1080 / 2880x2176 / 3840x2176. Distinct workload from profile test. Trace: separate 60 s four-feed observation. All results below are previous review's extracted observations, not newly replicated physical tests. No controlled official-app comparison. Full Perfetto processor unavailable; direct protobuf FrameTimeline attribution only, not full scheduler/GPU/fences. No TV, cast, protected-live or controlled poor-network evidence in attachments. No physical new-frame latency certified.
## Complete profile comparison
Restart and seek readiness milliseconds; PSS MiB. 14/15 completed, 5/15 benchmark-qualified, 0 qualified network-progressive proofs. One observation per profile.
| Profile | Restart | Seek | PSS |
|---|---:|---:|---:|
|Standard|4264|2259|551.6|
|HTTP1|6348|2309|562.7|
|HTTP2|8868|2681|580.4|
|HTTP3 (actual h2)|6805|2565|590.2|
|Rust HTTP1|8330|2723|596.3|
|Rust HTTP2|8362|1831|610.6|
|Rust HTTP3|failed|N/A|N/A|
|No prefetch|8760|2210|613.8|
|No reuse|5670|2678|621.7|
|Source order|4648|1678|629.7|
|Full Rust proof|6458|2093|646.5|
|Progressive native|6572|2280|647.3|
|Range2|6549|2530|646.5|
|Range4|27980|3410|666.7|
|No early inspection|10530|7590|660.5|
Last two cellular confounded. No reuse buffered 813 ms. Standard provisional winner; source order interesting, not proven. No prefetch 105.4% slower, no reuse 33% slower; Rust1/2 95.4/96.1% slower. Standard factory is Media3 DefaultHttpDataSource; actual negotiated protocol unrecorded. HTTP1/2 OkHttp; HTTP3 Cronet; Rust Reqwest. Steady matched requests HTTP1 85, HTTP2 87, Rust1 93, Rust2 90; zero failed steady requests. Cronet h2, not h3. Native H3 9 opened/failed, zero bytes; native unavailable, recovery admission timeout, native timeout; old scene retained. Root cause not established. Cumulative completed transfer first-byte p50 / transfer p50 / p95: Standard 76/591/2294; HTTP1 103/706/2121; HTTP2 503/872/1887; HTTP3 509/892/1801; Rust1 109/637/2507; Rust2 411/864/1819; source order 74/778/2228; progressive 92/612/2019. Do not subtract percentile values. Full Rust 16 exact proofs; progressive 16 exact proofs but no qualifying progressive overlap; 17 unsupported native progressive rejections; range2/4 8/19 declines, zero assemblies. Range4 13 failed startup requests, four native worker pressure events, 610 ms buffer in earlier review. Preserve strict validation.
## Scenario matrix
All 12 windows completed with one decoder, ~3000 outputs per 60 s, zero incremental decoder drops (not physical FPS).
| Overlays | CPU core % 1/4/8 | PSS MiB 1/4/8 | Graphics PSS 1/4/8 | 1→4 ms | 4→8 ms | Seek 1/4/8 ms |
|---|---|---|---|---:|---:|---|
|Both|144.1/163.7/184.4|434.6/708.8/746.2|102.9/333.3/372.2|5079|13909|88/2631/2789|
|Map|135.4/160.1/178.4|342.0/671.1/733.1|73.1/301.9/361.3|3868|5830|552/1856/2242|
|Tower|98.8/135.5/157.0|347.3/662.7/738.4|71.0/301.3/360.9|3715|7131|363/2496/2686|
|Neither|70.5/109.4/148.6|360.3/658.9/716.9|66.0/292.7/350.0|4010|6102|261/1699/2256|
Median multiview creation 3939/6617 ms. Single quality change/restore 1121/645, four 3858/4126, eight 11744/10421; replace silent feed 6013, restore 4705; composition to single 923–1181; layout 52/58; overlay 51–67. All 51 actions READY, not physical proof. Scenario resume 304–315 includes deliberate 300 ms pause; profile resume 0–1 is isPlaying callback only. 40–50 ms poll interval contaminates readiness. Seek tolerance too loose for exact presentation. Map both swap Hz 52.4/56.4/50.6; map only 58.1/59.7/53.4; tower sampling ~2Hz not animation FPS. Temperature 36.8→38.9 C; energy unavailable, device current not app power. Sequential thermal/refresh/network bias. Prior profile memory 551.6→666.7 MiB, peak 710.1; graphics 246.7→331.5; CPU 1.61–1.76 cores; battery 35.8→38.4 C. Final PID 25839 PSS 132.9, PID 7161 175.1, graphics both 0: transient accumulation, not established permanent leak.
## Trace and log results
Trace 39450 packets, 223.1 MB decoded payload, PID 7161, 16889 matched FrameTimeline events. App activity surface 4208 frames: 458 on time (10.9%), 3750 late (89.1%); app deadline missed 1798, buffer stuffing 2214, SF stuffing 316, SF CPU deadline missed 213 (overlap). App duration p50 8.16/p95 24.99 ms. SF frames 3667 on time, 546 late, 17 dropped, total 4230. Not video-layer drop rates. Corresponding observation 59852 ms, advanced 59854, 2993 decoder outputs/0 new drops (5 prior), no buffer, CPU 184.5%, PSS 605.9, graphics 265.0, map swap 49.4 Hz. Across logs 2677 free-slot timeout, 4434 detach messages (lifecycle included), 17 unsupported progressive rejections. Watchdog UI stalls 11:13:22 2001 ms navigation, 12:29:20 1249 ms lazy layout, 12:29:26 1251 ms text. Not system ANRs.
## Startup critical path and root causes
32 correlated timelines: final fragment ready median/min/max 4002/1174/12324 ms; host install→prepared fragment consumption 727/341/2344; fragment→decoder init 56/38/312; init→first codec frame 116/40/284; internal total 4861/1970/14220. Not additive medians. 502 archive operations fetch median/p95/max 1768/3477/8455; compose 53/459/864; verification 0/6/15 (rounded); total 1931/3643/8610. 21/32 cached frozen preparation 2–31 ms, 11/32 misses 731–4170 (median 1920): AppState pauses prior owner BEFORE prepareHandoffAt, which can fetch. Confirmed correctness/perceived performance defect. 418 four-feed groups median 7.70 MB, max per-feed queue wait median 1/max979 ms; 84 eight-feed groups 14.43 MB, queue median968/max1712, 70/84 with four workers, 14 with eight. Existing policy limits low RAM/thermal/JVM headroom. Source-fragment reuse zero hits, not all caches. Progressive waits for declared extents; exact EOF/independent proof before publication, memory reservation 4*input+3*output+3*init+8MiB, no early useful publication. Main bottlenecks ranked: premature freeze; full-group fetching; eight-feed queue; post-install delay (cause not yet isolated); progressive decline; buffer stuffing; HUD CPU; memory churn; H3 failure (cause unknown); range declines; cache eligibility; main-thread stalls; misleading benchmark; poor network/TV/cast unqualified.
## Implementation audit and preservation
Actual tested/current source inspected in AppState, FeedPlayer, ArchiveCompositionStartup, ArchivePreparedHandoff, HevcArchiveVodSession, F1HlsFeedCapture, PlanRMediaTransport, native media_http.rs, ArchiveNetworkParallelism, CmafHttpReader, ProgressiveNetworkCapture, NativeClearArchiveBridge/Job, FiniteArchiveMetadataReuse, ArchiveBufferPolicy, HudMediaClock, SingleDecoderSceneView, PlanROverlayEvidence, PlanRProductionBenchmark. Targeted not exhaustive. Existing compatible Reqwest client, lazy OkHttp clients, Cronet provider, exact certificates, native fragment leases, bounded pinned cache, ahead-fetch, authorized finite metadata cache, concurrent audio/caption work, generation fences, shared HUD clock, GLES/HWUI, decoder ownership and local lease transfer should be extended, not duplicated. Latest RF-B01–10: qualification vs comparability, H3 preflight, failure attribution, range probe budget/reasons, retained bootstrap classification, progressive classification, cap 32→128, tests; committed not physically verified. RF-01–15 and R-01 through R-10W remain obligations: cancellation, native transport, immutable ownership, BufferQueue, startup concurrency, retained handoff, map/tower, native rejection, exact cache, actual progressive, eight-feed seek, reports, EGL recovery, thermal/power. No closure merely from CI.
## Industry rationale
Netflix browsing-time preparation, YouTube QUIC/adaptive buffering, YouTube TV server-side multiview (not our architecture), AWS public F1 synchronized tile bitstream rewriting, Media3 preload and Apple LL-HLS partial delivery. References: https://developer.android.com/media/media3/exoplayer/preloading-media/preloadmanager ; https://developer.apple.com/documentation/http-live-streaming ; https://netflixtechblog.com/ ; https://blog.youtube/ ; https://aws.amazon.com/blogs/media/ ; https://perfetto.dev/docs/data-sources/frametimeline . Public architecture leads, not proof of proprietary app internals. Full-group download floor at 5/10/25/50/100 Mbps: four feeds 12325/6163/2465/1233/616 ms; eight 23092/11546/4618/2309/1155 ms. Prioritize preparation, reuse, independently valid partial units, active playback first. Never silently lower manual quality.
## Complete S-01 through S-38
P0 critical; P1 optimization; P2 conditional. Reuse existing code, test exact media and ownership, report negative evidence.
| ID | Priority | Implementation and acceptance |
|---|---|---|
|S-01|P1|Persistent Rust pools; media_http.rs/PlanRMediaTransport. Compatible mode/origin/network/authorization lifetime; prove handshake/reuse gains, safe retire.|
|S-02|P1|Measured adaptive HTTP1/2/3 policy; strict experiments separate; actual ALPN, fallback and comparable improvement before promotion.|
|S-03|P1|Bounded authorized DNS/TLS/QUIC prewarming; cancel on network changes; measure warm vs cold connection.|
|S-04|P0|Manifest/init preparation via F1HlsFeedCapture/FiniteArchiveMetadataReuse before likely selection; expiry/entitlement/no-store fences.|
|S-05|P0|Predict likely feeds/presets/position, cancel outdated work; foreground and TV memory budgets, useful hit and waste metrics.|
|S-06|P1|Real incoming-prefix Rust stitching via ProgressiveNetworkCapture/native progressive_network; exact proof, explain declines, measurable overlap.|
|S-07|P2|Independent partial delivery only for valid source packaging/random access/timing/encryption; show first playable publication before complete group; otherwise fallback.|
|S-08|P1|Direct native lease to Media3 via NativeClearArchiveJob/ArchiveBufferPolicy; count copies, safe immutable ownership.|
|S-09|P1|Remove redundant copies across CmafHttpReader/JNI/Rust/Media3; allocation and copy counters, no unsafe mutation.|
|S-10|P1|Compatible persistent engine/arenas, bounded capacity and generation/DRM fencing, no concurrent memory overload.|
|S-11|P0|Compatible player/decoder reuse via FeedPlayer/AppState, exactly one decoder, old moving video and correct new generation.|
|S-12|P1|Media3 preload only compatible direct paths; no duplicate archive prefetch/player; measured benefit.|
|S-13|P0|Parallel independent manifest/audio/video/caption preparation; mandatory selected programme/CC preserved; optional work not startup gate.|
|S-14|P0|Deadline-aware source ordering and main/audio priorities; no starvation; compare source order/slow-source-first.|
|S-15|P1|Adaptive buffer based on throughput/RTT/cadence/memory; AUTO only adaptation, preserve manual quality.|
|S-16|P0|Retain current moving valid video during replacement; cosmetic changes no restart; new frame distinct.|
|S-17|P1|Exact certificate/metadata reuse only for matching bytes/geometry/epoch; never skip required validation.|
|S-18|P0|Network recovery, bounded retry and cancel stale work; distinguish auth, unsupported, network; keep healthy owners.|
|S-19|P0|Native/graphics/player resource reuse; reduce overlapping ownership, stable endurance and TV budget.|
|S-20|P0|Actual input→prepare→lease→codec→new presented frame timestamps; separate last old moving frame, freeze/spinner and physical qualification; no callback masquerade.|
|S-21|P0|Buffered/unbuffered seeks, exact target and clock, cancel obsolete work, audio/CC, 1/4/8 feeds.|
|S-22|P0|Separate mobile and low-RAM TV policies, physical frame/memory/thermal qualification.|
|S-23|P0|Legitimate Widevine/auth/entitlement ownership and compatible reuse; no bypass/keys/unsafe trust.|
|S-24|P0|Actual authorized playback under controlled and natural poor networks, compare stalls, throughput, loss/recovery.|
|S-25|P0|Two-phase handoff AppState/ArchiveCompositionStartup/ArchivePreparedHandoff/HevcArchiveVodSession: acquire exact retained lease while old player advances, commit only matching position/generation; no network fetch while intentionally frozen, cache freeze p95 ≤20 ms, compatible handoff 250–500 ms, one decoder, rollback.|
|S-26|P0|FeedPlayer/HevcArchiveVodSession: isolate host→lease 727 ms median/2344 max, optimize manifest/player/loading dispatch without guessing cause; prepared p95 <100 ms proposed.|
|S-27|P0|Incremental feed/quality replacement, retain unaffected exact sources/init/certs/geometry where valid, measure 4/8-feed latency and quality.|
|S-28|P1|Range capability/negative cache by origin/representation/auth, strict 206/content-range/strong ETag, limit probes, require actual benefit.|
|S-29|P0|Correct PlanRProductionBenchmark; event vs polling, exclude 300ms pause, precise seek/new generation, report physical unqualified if no attribution, spinner and freeze separately.|
|S-30|P0|ArchiveNetworkParallelism/ArchiveFetchBatch adaptive lanes; reduce ~968ms median 8-feed queue when capacity exists; no forced TV lanes.|
|S-31|P0|SingleDecoderSceneView/SurfaceTexture/GLES queue/fence attribution; eliminate redundant submission, 60/120Hz; evaluate EGL damage/pacing; ≥95% on-time matched app window target, no video regression.|
|S-32|P0|Investigate navigation/lazy layout/text main thread; safe async preparation/cached measurement; no watchdog and no ≥700ms attributable UI freeze.|
|S-33|P0|HudMediaClock/TrackMap/tower demand-specific cadence, cached track/text, changed rows, hidden/paused idle; ≥25% matched incremental HUD CPU reduction target, no geometry/label/DPAD loss.|
|S-34|P1|Separate metadata/init/source/composed/certificate/handoff cache hit metrics; prove eligible repeat hits and explain declines; no stale reuse.|
|S-35|P0|Optimize native/graphics/allocator/retired lease/parked owners; no persistent trend/orphans, idle graphics returns, ≥15% matched eight-feed PSS reduction target, TV budget.|
|S-36|P0|Coordinate existing foreground/native/network/speculative admission; prioritize playback deadline, optional work yields, prevent pressure starvation.|
|S-37|P0|Bounded actual manifest/init capability mapping: alignment, RAP, representation/range/partial boundaries; safe unsupported fallback.|
|S-38|P0|Physical phone/TV/cast/protected/live/replay and full features, no synthetic-only success; separate software DRM and low-RAM TV.|
## Acceptance targets (aspirational, not achieved)
Layout 16–50ms; overlays 16–100; buffered resume 50–150; buffered seek 100–250; prepared single 100–300, four 200–500, eight 300–800; prepared add/replace/four quality 200–500, eight quality 300–800; unbuffered good network seek 300–1000, cold good network 800–2000. No network fetch after intentional freeze, zero decoder drops target, 50–60Hz motion where supported, no spinner prepared. Compare correct new presentation vs prior continuity, cold vs prepared distinctly. Current median creation 3939/6617ms, worst 13909, replacement 6013, quality 3858/11744; order-of-magnitude objective, not controlled prepared comparison.
## Production tests
Real authorized playback 1/4/8, both/map/tower/neither, cold process/cold content/warm HTTP/fully prepared, cached/uncached seek, resume, feed change/quality/layout, live/replay/protected, single/multiple decoders, casts and saved layouts. Networks 100+/50/25/10/5 Mbps, RTT30/100/250ms, loss1/3%, interruption and switching, unstable bandwidth and unavailable protocol. Do not claim sustained fixed-quality playback if capacity insufficient. Interleaved matched trials ≥20 exploratory critical transitions, more for reliable p95/p99; energy only when supported; exact quality, physical presentation, CPU/PSS/graphics, bytes/waste, thermal, cancellation/release. TV TCL 55C655 software DRM ON, independent budgets. Preserve Android 12+, login/DRM, captions, audio/commentary, all layouts/gestures/tower/map geometry/DPAD, Google Cast/Pitwall Cast.
## Implementation priority and consolidation
1. S-20, S-25, S-26, S-29: approved first consolidated batch. Event evidence and two-phase handoff; isolate post-install delay; correct benchmarks.
2. S-04,05,11,13,16,17,21,27,34: preparation and reuse.
3. S-01,02,03,14,15,18,28,30,36: transport, recovery, scheduling.
4. S-06,07,08,09,10,12,19,35,37: native, progressive, resource.
5. S-22,31,32,33: renderer and device.
6. S-23,24,38 and Plan R/RF gates: regression and real qualification.
Internal workstreams, not per-item builds. Consolidate code, preserve existing functionality, no default changes merely from experiment; reuse compatible CI evidence, target <15 min where feasible without skipping mandatory checks. Keep Architecture G Rust single-decoder default and GLES+HWUI baseline; Standard provisional network default; H3 and progressive unqualified; source order candidate; range conditional; no architecture reset. No build dispatched by this documentation. Coding status/physical status remain separate; no fictional percent.

## Approved revision: F1 TV comparative investigation and evidence-led execution (2026-12-07)
User approved recommended implementation direction after latest APK comparison (d42f96a23f5f85736a0aef1544cc34128b42b1f8). This supersedes sequencing above, not the S-01–38 requirements or acceptance gates. Plan is a living ledger; update in branch with each investigation/coding batch, with source provenance, impact, status, outstanding risks, and tests. No proprietary code or SDK incorporation. No assumption that APK capability is active on the authorized service. No manual build dispatch unless requested.
### S-37 promoted to P0 discovery
Both attached APK native cores rechecked against original archive bytes, SHA256 older b5b277ad22a2751b10bfc96aaa961b5023b10bfdc4f86936d309ae80ee89c6dd, latest acb1c3362d879413a1c7604b0388942fee2f9660c19a6847c1fc2ed7df7552a8. Both include alternative-IDR init preparation, timeline reuse, playout buffer management, decoder partitions and partial response processing. Latest adds explicit hlsSubStream part counters and time association. See [latest static investigation](PITWALL_PLAN_S_F1_TV_R55_1_1_APK_COMPARATIVE_INVESTIGATION_2026-12-07.md). These are capabilities, not runtime results.
S-37A: capture actual selected authorized playlist capabilities (segment parts, independent/gap/preload flags, timing, byte ranges, init maps, DRM presence, discontinuities, live controls) from the existing parser and selected rendition; no extra PLAY or probe, no URIs, tokens, raw playlists, key IDs or signed URLs in diagnostics. Bound rolling scan and log rate. Distinguish no parts observed from unsupported service. S-37B: map exact actual init/fragment RAP and HEVC reference compatibility, cross-feed part time/discontinuity, alternative RAP only if explicitly authorized and advertised; no inferred proprietary URI patterns. S-37C: qualify playable units, protection and exact match to full reference; source packaging unavailable => safe full-segment fallback. Report clear/protected/live/replay separately. No new feature activation based merely on tags.
### Approved revised order
1. Complete and verify S-20/25/26/29: first coding commit f471e1fcce4c7bb6f027752fef6621cce45dc2d8, not compiled or physically verified. Generation/position-specific presentation evidence, continuity gap, spinner, correct seek/resume, static MPD sideload verification and bounded exact handoff.
2. S-37A/B/C early capability discovery (safe passive evidence collection may land alongside first batch); assess actual backend packaging before committing progressive delivery architecture.
3. S-04/05/13/16/17/21/34: bounded predictive preparation, compatible alternate feed/init/RAP and exact cache reuse.
4. S-06/07/08/09/12/37: true validated progressive output where compatible; separately measure input overlap, complete proof, partial publication and first correct frame. No weakened checks.
5. S-10/11/25/27: persistent playback state and decoder, scheduled incremental transition, preserve unchanged feeds where exact; never introduce extra video decoder in single mode.
6. S-01/02/03/14/15/18/28/30/36: shared transport knowledge, protocol qualification, adaptive admission/deadlines, separate startup/steady buffering, safe cancellation.
7. S-19/22/31/32/33/35: resource and rendering efficiency with device-specific budgets.
8. S-23/24/38 plus RF and Plan R regression: authorized protected/live/replay, poor network, phone and TV, casts and all feature parity. Test gates apply to each preceding batch, not deferred wholesale.
### Investigation backlog and decision rules
Compare actual APK wrapper-to-SDK configuration and native capability changes; confirm declared HLS/DASH packaging using Pitwall's own legitimately authorized offers. No inspection of private session credentials or interception of protected data. Distinguish static symbols, actual invocation, authorized media evidence, measured behavior, and independent implementation. HTTP/2 supported; actual H3 and F1 runtime latency unverified. Do not change Go/Rust or Media3 architecture merely from APK observations. Prefer smallest safe change to existing code. On unsupported/unknown evidence retain current fallback. Keep all manual qualities, captions, audio, DRM, maps/tower, layouts, TV/casts.
