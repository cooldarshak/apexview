# A2 native runtime activation — actual routes, not dormant code

## Shipping architecture boundary

The production Android host stays Media3/MediaCodec + Android UI/platform
services. Settings.nativeRustStitching is true and the default decoder mode is
SINGLE. Existing Rust stitching, verified fragment storage and compact timing
paths are production features; the new A2 candidate modes are independent,
transient diagnostic settings, not a quiet change of default. All actual
video authorization, validation, decoder/surface ownership and platform effects
remain with the established owners. An observed native decision is not a
physical moving-frame witness.

| Candidate | Actual wired path | Activation evidence / scope |
|---|---|---|
| Selection shadow | SelectionTransitionCoordinator publishes actual state and observes native commands; ControlSeekBatch and pure control decisions compared | A2_SELECTION_SHADOW/A2_SEEK_SHADOW/A2_CONTROL_SHADOW authority=SHADOW |
| Selection and seek candidate | SelectionTransitionCoordinator.begin/accept/cancel consume matched native scalar results **before** committing local reducer state; ControlSeekBatch consumes matched native returned/pending target; AppState pre-effect quality/audio/speed/decoder/Cast decisions return native decision | same trace, authority=CANDIDATE, verdict=MATCH; any divergence disables candidate and falls back exactly once. Publication of installed picture remains based on real platform proof. |
| Archive metadata lookup candidate | FiniteArchiveMetadataReuse validated playlist/init lookup uses native op5 exact retained IDs, elapsed prune timestamp, auth/network-safe scope comparison and hit/miss; Kotlin owner retains validated bytes, no-store/freshness rules | INDEX_CANDIDATE_HIT / MISS / FALLBACK in actual cache totals. Attach only at an empty index; re-open replay if needed. |
| Archive group lane candidate | ArchiveWorkAdmission foreground and speculative lane in HevcArchiveVodSession consume Rust FIFO admission/poll/claim/cancel/release decisions against exact current safety state | A2_NATIVE_ARCHIVE_LANE verdict=APPLIED, or explicit FALLBACK/UNAVAILABLE. Enabled when a new archive session constructs lanes. Android lock/condition retains deadline and provider ownership. |
| Archive scheduler shadow | Independent actual group admission/retirement model and metadata callable lane observation | A2_MODEL_TRACE exact scalar transcript; no model claims wire deadline for metadata. Replay with --models. |
| Track map pose candidate | TrackMap retained marker scene uses NativeMapPoseCandidate and NativeHotPath.nativeMapPoseFrame for batched pose/projection | MAP_POSE requested=RUST actual=RUST proof=COMMANDS_ONLY; actual=KOTLIN must count as fallback. Ordinary Canvas/detailed quality modes are not qualified by this receipt. |
| Slint dashboard | Separate synthetic experiment only, not in production dependency graph | Declined for current pinned backend due actual Android lifecycle, accessibility, TV keys/font scale and video-host integration gaps. No production resource/latency claim. |

The candidate integrations are actual callable owner paths. Their scalar
decisions are parity-checked against the existing safe state; this initial
candidate is intended to obtain recorded device parity, not yet a claim that
duplicated Kotlin policy has been removed or that JNI improves CPU. Do not
bypass the current demand/provider deadline safety merely for an architectural
label. Only measured and independently verified results justify promoting an
experimental path.

## First phone test / activation check (one candidate at a time)

Enable diagnostic logs under Settings > Diagnostics. Start a recorded replay
with the same manual quality, speed and network as control. Keep the default
experiment switches off for a short control. Then, with each candidate enabled
independently, open a new replay where needed and verify activation fields
above. Use one, four and eight feeds where capable; test 1→4, add/replace,
4→8, seek, 5→1 with map and tower continuously enabled, and normal stop/reopen.
Keep exact layout/quality/route across paired control and candidate. Note
actual correct moving-picture arrival, retained-picture freeze and any fallback;
export the raw diagnostics. Test Track map candidate only when actual retained
map path is in use. A selected switch without activation evidence is not a
successful experiment. Separately qualify mobile and Wi-Fi; do not infer
one network's negotiated transport from the other. Detailed physical campaign
and accepted thresholds remain in the A2 plan and sealed receipt tools.
