# Plan R: implementation and acceptance inventory

Baseline: Build 1071 (selected Android JVM proof passed), commit af7907ae47b8c2de09b27267716ca89d5132d3b4. The complete scope is R-01 through R-09 and every R-10A through R-10W. Near-instant means only when the actual authorized bytes, media timeline, decoder and output are ready. Never trade away playback correctness, DRM, captions, selected quality, one-decoder ownership, receiver authentication or thermal safety.

## Original requirements

| ID | Source change / remaining acceptance |
|---|---|
| R-01 | Normal-speed decoder and GPU fence fast paths, nonblocking local latch sampling, exact surface rollback, adaptive recovery. Vendor zero-timeout polling is not yet established as dropped physical pictures. Compare matched direct, scene and teardown pressure with Perfetto and actual screen presentation. No forced hidden queue counts. |
| R-02 | Event-driven live rank/hint wake and conservative evidence proof; measure physical-to-popup latency. |
| R-03 | Reduced pair/rank/evidence work; compare matched race CPU. |
| R-04 | Reduced immutable timing and temporary collections; measure native and Java allocations. |
| R-05 | Existing graphics owner lifetime and cache pressure controls retained; measure actual graphics/DMA-BUF peak, retired owners, and native heap. |
| R-06 | Avoid redundant acquire waits and local GL blocking; measure actual 60/120 Hz scanout and no intentional decoder thinning at 1x. |
| R-07 | Lazy tooltip construction removes identified eager UI work; verify cold launch and TV DPAD. |
| R-08 | Opening snapshots do not emit confirmation; actual authorized live SignalR race required. |
| R-09 | Independent TV renderer controls retained; verify every selected backend on physical TCL, single/multi, map/tower, cast. |

## All startup subrequirements

| ID | Implementation and remaining proof |
|---|---|
| R-10A | Rolling measured lead, original protected safety floor until qualified. Measure buffering and startup. |
| R-10B | Completion-order per-feed scheduling, slow-source-first ordering, one ahead group during initial proof, existing bounded ongoing prefetch. Verify actual overlapping groups and exact target ownership. |
| R-10C | Exact authorization-scoped finite replay source copies; direct Media3-to-capture sharing now observes eligible finite clear source requests; protected/live or non-cacheable responses remain on the authorized network path. |
| R-10D | Measured advancing-clock prefetch and stale-work cancellation; prove real cache hit rate. |
| R-10E | Incremental clear CMAF framing, per-feed complete inspection and independent sample/NAL proof overlapping other downloads on admitted devices. True progressive native sample composition before full validated fragment is still unimplemented. |
| R-10F | Exact input proof reuse, no weakened verification. |
| R-10G | Exact retained handoff, no synchronous obsolete warmup, near-boundary wait and single decoder release gate. Existing decoder reuse decisions remain. |
| R-10H | Server-freshness and entitlement-scoped finite metadata, never growing live or protected payload. |
| R-10I | Estimated source transfer order and foreground demand ahead of speculation. |
| R-10J | Adaptive byte, thermal and memory pressure; physical energy/temperature/RAM evidence outstanding. |
| R-10K | Selected JVM proof plus existing Android playback/ownership suites; physical phone/TV matrix outstanding. |
| R-10L | Process-wide speculative reservation and shrinking optional cache; actual in-flight memory and allocator peaks must be measured. |
| R-10M | CDN 429/503 optional suppression, foreground unaffected. |
| R-10N | Exact task cancellation, generation and ownership fencing. |
| R-10O | Isolated native Rust reqwest TLS client experiment. Host evidence is not Android integration or production approval. |
| R-10P | Real negotiated HTTP 1.1/2/3 on same local TLS fixture; no fallback counted as HTTP/3. CDN/mobile device comparison outstanding. |
| R-10Q | Exact strong-ETag, Content-Range, bounded one/two/four-range retrieval and byte digest proof. Never split an authorized media response without a verified compatible server/entity and measured benefit. |
| R-10R | Exact single-decoder replacement clock and cache reuse. Compatible finite local add/remove/replace keeps the previous host through proof; other routes still have an explicit ownership transition. |
| R-10S | Cached finite local seek can bypass the expensive 80 ms coalescer if no existing seek or transition. Other seeks remain exact. |
| R-10T | Reuse of active clear relay and bounded preparation; receiver-controlled startup and protected Cast remain device acceptance. |
| R-10U | Measured probe selection, bounded ahead fetch and exact handoff; prove total and frozen waits separately. |
| R-10V | Physical presentation must come from an actual matched compositor/scanout trace; codec callbacks are not accepted as physical evidence. |
| R-10W | Host latency analyzer reports exact linked codec samples, incomplete generations and percentiles; full physical cross-route regression campaign remains outstanding. |

## Required physical scenario matrix

Run each applicable scenario at 1x on S22 Ultra and TCL 55C655, with the selected mobile/TV renderers, clear finite replay and protected replay/live as supported. Use one/four/eight feeds where applicable, map+tower, map only, tower only, neither. Record exact build SHA, device, renderer, DRM/decoder route, requested and actual quality, network, cache state, feed identity, temperature, refresh and brightness. No protected pixel capture or licence inspection.

| Scenario | Target under healthy conditions |
|---|---|
| Cold launch / warm resume app | Usable UI <1 s |
| Single clear/protected replay and live start | First actual picture <1 s when playable bytes available |
| Cold composed startup, one to four / eight | <2 s where bytes available |
| Add/remove/replace and quality switch | <1 s where compatible; exact playhead |
| Saved layout, map/tower geometry | <200 / <100 ms without source change |
| Cached / uncached exact seek | <500 ms / <2 s |
| Buffered pause/resume | <200 ms |
| Composed to single | <500 ms |
| Pitwall Cast / Google Cast | <2 s where possible / fastest receiver-supported |
| Network disconnect/reconnect and rebuffer recovery | Immediate when valid playable bytes return |
| Repeated/rapid transitions | Latest intent wins; no stale output, decoder overlap or resource growth |

For each matched workload retain all completed, failed, cancelled and incomplete trials; report p50/p95/p99 without pooling unlike devices/routes/cache states. At least 100 observations per cell for an empirical p99, and substantially more for a stable tail estimate. One successful start does not close a requirement. Include startup-to-codec versus startup-to-physical presentation, frozen wait, rebuffer count/duration, rendered/dropped frames, actual overlay FPS, CPU/GPU, graphics PSS/DMA-BUF, Java/native memory, thermal/current/power/energy and resource retirement. Verify audio, subtitles, secure playback, remote DPAD, no autoplay/seek clock changes, no quality downgrade and no entitlement bypass.

## Experiments

`plan-r-transport-proof.yml` uses reqwest 0.12.28's explicitly experimental HTTP/3, Hypercorn 0.17.3 local TCP/QUIC server, a generated trusted test CA and identical 4 MiB payload. No F1 credentials or production network change. All HTTP versions are checked, range responses must have strong entity identity and exact bounds, and assembled digest must match. Both shared and per-stream bandwidth fixtures, cold and warm client, rotating range order, raw timing and generated dependency lock are retained. Results are host synthetic only, not device/production throughput or battery claims. Run the existing Android proof separately. Do not certify an unexecuted protocol or an unimplemented feature.

References: https://docs.rs/crate/reqwest/0.12.28/features and https://hypercorn.readthedocs.io/en/latest/how_to_guides/configuring.html.

No GPL source or dependency from Maglev is integrated. The plan remains open until all implementation gaps and required physical/CI gates are closed.


### Consolidated follow-through after green Build 1072

R-10C: the ordinary direct Media3 source now optionally captures only exact clear finite HLS initialization/fragment requests from the actual primary playlist. It never substitutes bytes for direct playback. Exact requested URI/range, original response identity and explicit freshness, same authorization scope, clear init and fragment proof, bounded headroom and a single two-entry proof queue are required. Composition still validates all media. Cache reuse may miss when the direct manifest/initialization is not observed or the CDN disallows caching; no speculative extra request is made. R-10R: a rendered finite host is retained during compatible local feed additions and non-host, non-audible removal/replacement. An absent source rectangle is not presented under a new driver label. Host/audible replacement, composed-to-single, protected/live and incompatible routes retain the existing explicit decoder transition. R-10T: independent alternate-audio and caption capture overlap on a two-permit initial protected Cast path when device memory permits; mandatory primary audio and stable receiver inventory remain unchanged. R-10O/P/Q: the registered Android workflow now runs the isolated transport proof in a separate job on the exact selected unit-only Plan R dispatch, avoiding the standalone workflow default-branch registration blocker. No transport is deployed by the benchmark.

Build 1072 proved the previous exact selected JVM suite, not this source change or physical acceptance. Native partial-sample composition, uninterrupted host replacement across every route, real vendor queue causality and physical device/receiver evidence remain open.

Additional implementation: first-group independent sample/NAL prevalidation moves onto bounded feed workers when device headroom permits, with a one-use proof bound to exact immutable media identities, initialization digest and source index. The initialization backing is never retained outside its read lease. Cross-feed timing, geometry, protection and Rust/JVM comparison gates are unchanged. The existing real HEVC fixture test compares pipelined output byte-for-byte. Local EGL contention retries are bounded to two vsyncs and preserve pending image demand without busy-spinning on a broken surface. The startup analyzer now includes exact direct-player created-to-codec and seek-discontinuity acknowledgements. Actual partial-mdat native composition and physical display verification are not established by these changes.


### Build 1073 follow-through

Android selected JVM suite passed. Native synthetic transport compiled and completed 60 HTTP/1.1 and HTTP/2 shared-bandwidth observations before HTTP/3 failed the actual negotiated-version gate. Request.version is now explicit (the reqwest 0.12.28 h3 example requires it); the response must also carry the server-observed fixture protocol. No fallback is counted. Native progressive clear CMAF experiment shares the same run-table and picture rewrite logic with complete-fragment processing. It validates the complete moof plus final declared mdat extent, then rewrites each picture as soon as all matching feed sample bytes arrive. Append-only input, exact timing and dependency checks, aggregate bounds and complete-source validation before output. The real encoded grid/tiled/mixed fixture compares to the JVM byte reference and tests truncated-input atomic rejection. This experiment has bounded staging copies and is NOT wired to Android/JNI or decoder publication; do not claim production progressive startup or memory gains without integration and evidence. Registered native unit/compile gate runs in parallel with transport and JVM proof. Reference: https://docs.rs/crate/reqwest/0.12.28/source/examples/h3_simple.rs.

R-01 application-side producer-drain fix: when a newer decoder image is waiting on the previous image's GPU sampling fence, local draws cannot repeatedly replace that old fence. The old front buffer stays visible; the latch gains priority to retire the old image and acquire the newer one. Fence retry delay is bounded at 1/2/4 ms and resets on completion/discard. Every sampled image retains its existing release/acquire synchronization. This removes an application-owned starvation mechanism, not just logs, but actual Qualcomm producer zero-timeout polling and physical TV/mobile effects still need matched device evidence. The shared Rust run-table parser maps directly into existing complete-fragment samples without an intermediate extent vector.

Rolling protected replay: retain the already rendered, audible ordinary source as the sole fallback decoder while first-window capture runs, only on the exact local single-decoder route. Freeze at the actual ownership boundary and recheck validated coverage against that clock; do not hand off stale video. A failed preflight can resume this eligible fallback. Cold/unrendered, remote, and incompatible routes retain their previous safety policy. This is not a guarantee of uninterrupted composed-to-composed replacement.

### Build 1074 evidence and subsequent readiness correction

Build 1074 (43f9057a6961d55f7bad4ba78f6e624378356086): three selected jobs passed; 127 native unit tests passed. The encoded-picture progressive comparison executable was compiled, not executed. Android JVM proof passed. No APK or physical playback was tested. Rust TLS host fixture: 180 observations, 36 cells, five each. Median warm shared-bandwidth single-range latency: 176/193/261 ms (HTTP/1.1/2/3). Independent per-stream bandwidth warm 1/2/4-range medians: 176/110/76 ms (HTTP/1.1), 193/123/79 ms (HTTP/2), 264/276/285 ms (HTTP/3). Shared bandwidth showed no meaningful range benefit. One cold four-range HTTP/3 trial reached 1351 ms. Retain OkHttp; no production transport migration or qualified Android/CDN/energy evidence.

R-10G/R/U: mandatory clear archive programme readiness now precedes decoder ownership transition. Failed or superseded preparation does not unnecessarily trigger decoder rollback; selection fencing runs again after readiness. Two regression cases added. R-10E/J: experimental progressive staging uses bounded geometric output growth, with a capacity/prefix integrity test. This is not production JNI integration. Full encoded-fixture execution, release verification, production progressive path, remaining route transitions and physical acceptance remain open. No vendor codec parameter changes or requirement closure claims.

### Build 1076 and real network-prefix follow-through

Build 1076 passed the selected Android JVM and native correctness gates. The real device diagnostic workflow replaces host transport timing as the decision basis. R-10E/F/J: progressive clear composition can now receive actual exact-length HTTP read prefixes after the same-epoch geometry and initialization have been independently verified. It is opt-in, bounded, clear-only, cancels on stale work or cache hits, and publishes only after complete proof plus independent byte parity. The first proof and unsupported/pressure cases still use complete input; no cold-start or protected progressive claim. R-10P/Q: two/four simultaneous remainder ranges after a separate probe, strict 206 plus ETag and extent validation, no authorization-error retry. R-10V/W: report only accepted native publications and actual observed early-picture overlap separately from complete-input results. R-01: yield local redraws to queued decoder image demand even before the first worker fence poll. Retain previous safety floors and all DRM/quality gates. Native Rust HTTP client, cold progressive geometry discovery, remaining transitions and device/receiver/scanout acceptance are still open. This new source has not yet been compiled or run on device.

### Native media transport and cold progressive candidate

R-10O/P: opt-in Rust reqwest/Tokio HTTP/1.1, 2 and 3 candidates use Android system CA trust roots, hostname verification, HTTPS same-origin redirects, bounded response sessions, and real protocol evidence. No API/login/licence transport changes. Candidate lock merges exact checksummed versions from the earlier transport artifact and original native lock; Cargo --locked and Android cross-compilation are required before acceptance. R-10E: a cold clear candidate can be derived from source initialization, actual advertised rate and admitted output geometry; source timing plus exact initialization AND media byte parity remain mandatory, including fallback on mismatch. This is not a guarantee of progressive cold work on missing-rate, unknown-length, protected or memory-constrained input. R-10N: stop borrowing network prefixes before wiping failed read arrays. R-10K: retain JNI names for minified builds. The vendor/device and cross-route acceptance gates are still open. No near-instant startup or physical performance claim.

Additional ownership correction: real network-prefix output does not open a redundant complete-input engine when full independent parity succeeds. Its exact byte reservation follows the returned result through cache publication or wipe; failed/cancelled source arrays retire the reader before zeroing. R-01/R-10G decoder release callbacks now wake handoff without waiting for the next fixed polling interval. R-10R removal/replacement avoids eagerly restoring the source that is about to be released. The real benchmark records a failed stage and attempts standard-route recovery before continuing, without overriding a changed workload. The existing Shizuku system trace includes SurfaceFlinger FrameTimeline; exact device layer correlation and physical results remain required. Cross-route host/audible changes and protected/live/Cast ownership transitions are not yet fully optimized. No full Plan R completion or APK promotion asserted.

### Protected handoff preparation and ownership

R-10G/R/U: protected DASH packaging and resource publication now happen in an explicitly owned decoder-free prepared source before the old decoder is released. Installation on the main looper uses the already published source, exact current replay clock, and the same DRM manager. Mandatory clear programme readiness is captured once and rechecked at the ownership boundary. The active release gate prevents layout/thermal refresh and periodic playback sync from restarting the source while decoder retirement is pending. Compatible rolling replay replacements retain the same rendered host and audio master while bounded old media is available; incompatible host/audio/route changes still use explicit handoff. These are source changes, not physical latency or vendor-causality proof.

R-10T: native protected replay Cast preparation now validates that the newly published window still covers the actual receiver clock immediately before PLAY. Explicit seek targets stay fixed; ordinary replacement resamples the clock rather than reverting to the initial position. Preparation never speculatively jumps 12 seconds ahead. R-10G/R: direct protected live source prepublication and concurrent release acknowledgements are fenced by actual feed identity and quality; no installation occurs until all observed video decoders have retired. The source changes do not prove device first-frame or receiver timing. Incompatible protected/clear and receiver-specific transitions still require physical acceptance.

R-10V/W: an explicit 60-second real-session observation mode supports local live, replay and Cast, including normal user transitions. It records workload changes rather than pooling unlike routes, actual protocol counters, receiver acknowledgement identity, local codec counters, timing/owner generations, CPU/PSS/energy/temperature, and optional existing Shizuku system FrameTimeline capture. The separate trace requires matching the actual layer and timestamps, and sender counters are not receiver scanout. No playback restart, live rewind, synthetic fixture or automatic permission grant is involved. Fixed replay comparison uses the actual composed video owner for rolling routes, not its separate audio-clock player. Source implementation and physical acceptance remain distinct.

R-01/R-06: baked clear Cast sampling also yields to pending decoder images, with a bounded 80 ms request retry and no blank buffer submission. R-10V: authorized clear TextureView scene now records optional EGL compositor-reported presentation timestamps with per-owner/per-epoch IDs and explicit invalid/expired counts. This is not external panel scanout or a protected-pixel measurement. All source changes are committed as candidates; physical S22/TCL/receiver acceptance and exact vendor-level diagnosis require the actual device build and traces.

### Consolidated final integration and acceptance boundary

The current source incorporates the preceding production profiles and real network-prefix composition. R-10N: the opt-in native HTTP worker observes the Media3/loader thread interruption during asynchronous response and body waits (20 ms check cadence while pending, not a claim of instantaneous OS socket retirement). R-10S: a forward protected replay seek can reuse the existing buffered ordinary clock and composed video window; seeks outside that exact intersection retain the existing validated rebuild. R-10T: explicit native Cast seeks/live-edge requests are last-intent-wins while preparation/retirement is pending; the loaded relay is retained, and incompatible or unconfirmed ownership remains an explicit safe transition. R-10G: restore cannot re-enable a removed or soon-to-be-replaced protected decoder when single-decoder ownership is required. R-10W: the in-app report retains NOT_RUN rows for every requested profile interrupted by a failure or user stop.

This is not an assertion that all 32 acceptance gates passed. The previous green 1076 proof predates the later native networking, progressive input, and transition changes; the exact current source must pass locked Cargo, Android cross-build, app regression and APK publication checks. The known application-side fence starvation mechanisms have actual source fixes, but the vendor's BufferQueue cause and physical device results cannot be determined without matched device traces. A second decoder, DRM bypass or unverified media is not an acceptable way to meet latency targets. Host removal and incompatible codecs/DRM/routes still have necessary single-decoder ownership boundaries, and no guarantee of zero interruption is asserted. Live SignalR/TV/receiver and all requested physical scenario results remain open. No synthetic transport timing is used to select defaults.

Build 1077 failed the coordinated change contract, native Clippy/host suite, and host JVM reference compilation. Repairs preserve existing release gates and real independent reference compilation; no device result or all-requirement pass inferred. Recheck the exact next build before promoting its APK.

### Build 1078 host follow-through

Build 1078 reported 496/497 host regression tests passing, with the remaining failure caused by a combined prefetch guard no longer matching its existing source contract. M66 and M75 jobs passed; the Android APK job was still running when this repair was prepared. Split the guard without weakening cancellation, epoch, limit or profile checks, and require the additional profile guard before delivery. R-10M/N: preserve the actual HTTP rejection status when native close clears metadata; serialize native provider prepare/retire and record failed closes exactly once while retaining explicitly unretired native ownership for retry. R-10W: distinguish cumulative network snapshots at the first codec frame and the end of the steady window; completion deltas report in-flight requests at both boundaries and are not independent per-request steady timing. No synthetic transport timing or physical performance claim. The new source and regression wiring still require CI, actual device evidence, and the remaining route/vendor acceptance gates.

### Direct preview and programme-clock ownership

R-10G/R/U: keep the sole already-rendered audible ordinary source through new-feed creation and the intermediate video-budget update, when local ownership and its exact decoder count are confirmed. New feeds still start without video; no decoder is resurrected after a TV offer replacement. R-10R/S: use the composed programme clock, rather than a relative rolling atlas or stale parked player, for replacement positions. During rolling preflight, user play/pause controls both the retained host and programme clock, respecting the buffering and actual ownership boundary. Protected live installation uses the latest requested play state, resumes the selected ordinary audio clock, and records its host generation. Added source wiring regression assertions; no device results or incompatible transition guarantee inferred.

### Native Cast clock and matched benchmark closure fixes

Build 1078 Android APK assembly passed; final publication failed on its mandatory host regression and raw-gate checks. R-10T/R/S/N: explicit seek/live-edge now supersedes the initial uninstalled native Cast candidate, not just an already loaded relay. Recheck exact selected player identity, quality and connection; if layout readiness consumes the prepared replay window, continue acquisition within the same bounded preparation deadline while retaining the existing relay. Require the current selected commentary before LOAD, never silently pair a stale audio selection with a different licence request. R-10K/V/W: distinguish unknown decoder counters from zero, require the same actual route/codec format as the standard stage with no observed format change, report final buffering and sample duration, and distinguish startup-only network/native/range proof from observed steady-window completions. No physical scanout or performance acceptance inferred; these are uncompiled source candidates with source-wiring assertions.

### Build 1079 and cosmetic layout / actual workload evidence

Build 1079 passed Android JVM boundary verification and native progressive clear-CMAF proof on 0c0b585. R-10R/S/U: choosing a normal visual arrangement during initial composition no longer cancels its capture or strands the preparation state. Explicit tile inspection still retires preflight. A failed rolling media handoff does not overwrite a newer visual layout. Single-decoder preference changes for same-session live/growing feeds now enter the same verified backend selection as ordinary feed additions rather than rejecting solely by live status. R-05/R-09/R-10J/K/W: report actual per-source rendition identity, commentary owner, visual layout and captions when comparing replay; unknown rendition cannot qualify a matched comparison. Collect bounded per-instance overlay work and fresh media samples in actual playback windows, off-main device PSS/heap/refresh/network/brightness/charging/power observations, and endpoint ownership inventories. These are actual work counters, not GPU execution, panel FPS or attributed app energy. Keep existing physical trace, single-decoder, DRM and quality gates. The new source still requires compilation and the full regression gate.

### Consolidated picker transaction and programme controls

R-07/R-10G/N/R/U: one picker action now resolves all required offers under the existing authorization mutex, stages video-disabled replacements, checks the exact selection identity, and rebuilds the final selected set only once. Previously successive switchFeed jobs cancelled one another and removal initiated redundant composition. Preserve compatible rendered host and audio, retire obsolete players before enabling replacement video, retain tile identity/geometry on swaps, and release all uninstalled staged players. TCL shared/standalone offer compatibility retained. R-10S/T: normal rolling resume respects the buffer and producer holds immediately; go-live seeks the actual programme timeline rather than a window-relative composed host, or the reported receiver duration. Pure transaction-plan tests and source contracts are included. Incompatible route ownership and physical performance still require verification; this does not claim vendor BufferQueue resolution or full cross-device acceptance.

### Build 1080 and actual window frame evidence

Build 1080 passed selected Android JVM/native checks on 30e86f6. The newly added picker regression was not selected by that dispatch; explicitly include it, native transport profile and prepared cast clock tests in the selected Android suite. R-07/R-10N: abandoned content picker requests cannot auto-start a newer selection. R-03/R-04/R-06/R-09: reuse per-window due-list scratch and honor cancellation even during a coordinated overlay callback. Tag actual tower/map samples with their source clock. R-10J/V/W: attach real Android app-window FrameMetrics (GPU/draw/total, deadline misses, first draw, frozen, missing/invalid) to each actual production observation, reject stale/duplicate intended-vsync timestamps, and seal decoder, position and network counters before slow endpoint ownership sampling. This measures actual app-window rendering, not physical video or panel scanout; absent GPU data remains explicitly unavailable. No synthetic performance experiment or vendor configuration change. The new exact source remains unverified until CI; protected progressive publication and cross-route physical acceptance remain limited by existing correctness and ownership gates.
