# Build 1197 device audit

14 December 2026 · native-rust · 5da0af1a

The Samsung Android 16 export identifies the same APK in the campaign and the player comparison. The Quick Share download hash matched. All 7 nested ZIPs passed CRC checks. The audit parsed 94 JSON files and scanned 31 text logs including embedded copies. The two exports of run 432864464 represent one attempt. Rotating logs overlap. Counts below use unique timestamped log lines or one summary per run.

## Benchmark

| Run | Elapsed through ZIP | Prior + new matched pairs | Stop |
|---|---:|---:|---|
| 431790845 | 246.87 s | 0 + 3 | First replacement |
| 432069111 | 238.68 s | 3 + 3 | First replacement |
| 432318625 | 255.01 s | 6 + 3 | First replacement |
| 432583014 | 270.15 s | 9 + 0 | First replacement |
| 432864464 | 18.00 s | 9 + 0 | Playback closed in metadata warm reuse control |

The last run has no conclusive initiator for closure. No fatal exception or ANR marker appeared in the supplied logs. The deadline was 1,200 seconds per attempt. Each run restored transient flags and wrote a partial result. Map automation recorded 108 positions. Physical placement still needs confirmation. Zero of six continuity arms finished. Zero of six HUD windows finished. The exact rendition transition did not run.

All four longer attempts reached A22_REPLACE_0 after eleven ready actions each. The 44 actions had a median readiness time of 5.725 seconds and a maximum of 11.553 seconds. These include reset and selection actions. They do not measure first visible motion. All four failed replacements recorded audio sink disruption with zero explicit underruns. The audio evidence cannot measure an audible gap in milliseconds.

At 08:55:31.390, 09:00:01.112, 09:04:25.942 and 09:09:05.422 the claimed output failed 81, 91, 89 and 90 ms after hardware decoder initialization. Each failure ended with the same combined publication check. FeedPlayer clears first-frame readiness on codec initialization. The prior callback checked the original archive format even when another representation was staged. The code now recognizes the installed or staged identity and can restore readiness through the exact submitted frame on the active surface after reset. The log grouped multiple checks into one error so the failing predicate is inferred. Reproduce codec recreation on the phone before closing this defect.

At 09:11:01.335 an adaptive change was armed after a second preparation. At 09:11:03.495 a removal requested one feed. The player buffered for 1.816 s and recorded a direct frame. At 09:11:13.470 the next addition froze playback and released the decoder. The buffering interval was 948 ms. A direct removal could bypass the pending camera publication wait. The removal now uses the batch wait when pending and the separate add path checks the same fence before changing ownership. Ordinary direct starts, incompatible formats, route changes and codec recreation can still interrupt playback. An uninterrupted session across every transition remains open.

## Rust evidence and CPU

| Operation | Device evidence | Limit |
|---|---|---|
| Clear HEVC | 644 verified Rust stitching records | Records can refer to the same session |
| Map | Rust circuit, fused pose and map GLES records | Android rendering also present |
| Tower | Rust retained order with Kotlin rank state disabled | No tower GLES receipt in these logs |
| Selection and control | 61 authoritative session records, six authoritative controls, nine platform fallbacks | Kotlin still owns UI, player effects and route orchestration |
| Archive | 401 applied Rust lane operations | Lane activity missed the paired window |
| Cache | Native TTL/LRU index matches | No qualified warm payload reuse |
| Player | Media3 owns normal playback | NDK runs in the diagnostic |

The logs include benchmarks, fallback and ordinary viewing. They cannot prove universal ownership with diagnostics off or absence of duplicate work across all eligible routes. Kotlin still performs Android lifecycle, UI, text, authentication, DRM, casting and Media3 effects by design.

| Comparison | Control CPU % | Candidate CPU % | Difference in points |
|---|---:|---:|---:|
| Descriptor 8 | 187.2 | 185.2 | −2.0 |
| Atlas 4 | 189.3 | 186.5 | −2.8 |
| Instancing 4 | 175.7 | 163.3 | −12.4 |
| Offscreen rows 4 | 181.7 | 207.4 | +25.7 |
| Selection shadow 1 | 143.9 | 140.2 | −3.7 |
| Map pose 1 | 135.7 | 137.1 | +1.4 |
| Scheduler shadow 8 | 183.3 | 183.1 | −0.2 |
| Selection candidate 4 | 184.7 | 182.4 | −2.3 |

One CPU core equals 100%. The ninth matched pair measured source timeline transitions. Each row is a short screen. Whole-app CPU, power and thermal improvement remain unproven. Remaining comparisons include metadata payload, native lane, fused map pose, retained HUD, retained tower and descriptor 4. The first three lacked cacheable input, in-window activity and confirmed activation respectively. The last three were pending at termination.

## Media3 and Rust NDK

Run 433512198 retired its output and released the surface after 521.697 seconds. All 17 principal pairs were saved including the separate initial pair. Ten of sixteen scored pairs matched. The six unverified pairs involved normal seeks, rapid seeks and a moving HTTP interruption. Texture timestamps were unmatched or obsolete. The HTTP interruption reached Media3 at 100 ms of codec progress and Rust at 480 ms. Matching those results would violate the existing tolerance.

Across the four matched warm pairs, Media3 averaged 106.8 ms to the first texture update and 63.4% process CPU. Rust averaged 91.2 ms and 70.6%. Average post-arm PSS was 281.2 and 283.3 MiB respectively in a shared process. Audio-only and local programme A/V screens matched. HTTP A/V, synchronized seeking and clocked delivery remain unverified. The camera test lacked a common rendition and the adaptive test lacked aligned groups.

Clocked replay first updates took 377 ms twice with Media3 and 4,873 and 4,867 ms with Rust. Rust rounded trailing metadata reads back to a 1 MiB boundary. This can request unpublished video and block startup. The repair uses exact offsets for distant misses and the native range source for the clocked probe. The host regression checks a trailing metadata read and truncated response recovery. Device retesting is required to measure the effect.

## Acceptance still required

Exercise a real replay from one feed, repeated add/remove while a previous boundary is armed, same-size camera replacement with codec recreation and a return to one feed. Verify new and retained camera motion, measured audio progress, decoder lifecycle, payload dimensions and time to first visible change. Repeat the full and resumed campaign, retain failed checks, and verify all six continuity and HUD windows. Resolve seek timestamp provenance and matched HTTP injection before any player decision. Keep Media3 in production. Check phone and TV separately.
