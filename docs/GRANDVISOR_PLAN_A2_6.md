# GrandVisor A2.6 — seamless replay and A2 follow-up

Start at 9fa8aea9 on native-rust. Preserve existing controls, programme audio, captions, authorization and manual quality. Use one continuing player, decoder and Surface. The reference is uninterrupted visible playback when adding Hadjar to Main, Verstappen and Hamilton and shrinking a 1080p main plus 540p Verstappen to main alone, then expanding again.

## Playback
1. Use a persistent Media3 video period and sample stream with per-layout CMAF initialization. Admit only compatible hardware adaptive HEVC changes within the configured codec envelope.
2. Compose the active inputs through the existing Rust pipeline. Use direct single-feed passthrough. Check coded and cropped output dimensions, mapping and discarded input retirement separately from maximum codec buffer capacity.
3. Keep compressed media preparation ahead of the decoder-facing queue. Reserve an upcoming common random-access group, re-evaluate if late, and preserve playback while fetching. Fence cancellation, network changes, owner retirement, stale selections and seeks.
4. Switch the image mapping on the correct frame. Require uninterrupted retained pictures and audio, no spinner, black or stale frame, no decoder restart. Track acknowledgments and prepared appearance at p95 100 and 500 ms respectively. Cold targets on capable routes are 2 s for 1→4 and 2.5 s for 4→8. Record unavailable or failed transitions individually.

## Automatic tests
Keep 30 arms in 15 matched pairs, all 12-second windows, six balanced continuity rounds, six HUD baselines and 108 map geometry cases. Include 3→4→3 and 2→1→2, growth to eight, 5→1, replace, seek, cold and warm cases. Match actual resolution and activation. Reserve 60 of 1200 seconds for terminal processing. Save whole matched receipts and allow exact remaining-work resume. Keep previous APK results historical. Export, stop owned playback, return to catalogue and toast on every outcome.

Compare Media3 and Rust sequentially on identical local and HTTP media. Measure actual transfer bursts, high-low-high recovery, missing-byte restart, matching fault placement, forward/backward seek, audio sink progress, underruns, skew and camera cutover. Reopens cannot establish adaptive continuity. Cover watchdog termination and partial export for both comparison and standalone Pilot.

## Older obligations and qualification
Keep every older plan and evidence record. Recheck native selection, metadata freshness, lane ownership, scheduler, descriptors, source timeline, mapped pixels and tower upload demand. Compare matched process CPU, PSS, allocations, thermal and cadence. Target 25% lower incremental map CPU, 10% lower total CPU or measured latency benefit, at most 5% additional PSS. Preserve the A2 conditional decisions on provider authority, extra copies, alternate graphics, timing, profile-guided optimization and UI prototypes.

Run the available Rust, JNI, JVM, Python, receiver, ABI, lint, Android and packaging checks before one candidate dispatch. Physical gates include the A1 inventory and the A2 physical campaign on phone and TV, marked motion and acoustic capture, all feed directions and overlays, map save/rotate/reopen/remote input, Wi-Fi/mobile, 1× and 1.5×, endurance and recovery. Keep live, protected, PiP, Cast and independent promotion review open until proven. Media3 remains the production player.
