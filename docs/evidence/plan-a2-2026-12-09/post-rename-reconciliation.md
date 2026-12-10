# A2 post-rename reconciliation — 2026-12-10

Audit source: `e8207c5a673bdccf8219de292fc0f505802e784f`, feature/architecture-g-rust-stitching. Historical comparison: `12f1647cf0584c3697e6ca98040c2fc26d431e16` (Build 1166). Current package/application ID `app.grandvisor`, no suffix. Current JNI symbols use `Java_app_grandvisor_`; stable library remains libpitwall_g0.so. Historical repository URLs, predecessor IDs, evidence and native library names are not assumed to be active old product branding.

The refreshed [tree inventory](post-rename-tree-inventory.tsv) covers 1,348 tracked files. Git blob comparison: 357 byte-identical, 860 identical after mechanical branding normalization, 115 residual changes, 16 new paths. In production scope (Android main/debug, native, web receiver, macrobenchmark main): 555 files; 61 identical, 427 normalized-identical, 67 residual. This is automated comparison, not manual line review. Residual text includes actual log-tag branding, layout/icon assets, package/URL/control identities; non-brand semantic diffs include Android/test cfg guards in Rust and a whitespace-only metadata lint correction. Do not mistake renamed references or historical paths for new runtime behavior. Remap old annex paths from app/apexview to app/grandvisor; confirm current line positions before edits.

Current regression control: [Build 1174](https://github.com/cooldarshak/apexview/actions/runs/48487756770) SUCCESS, new GrandVisor logo, application ID app.grandvisor. Production bytes from Build 1170 (source f8399bd0347de370d91f711028a837a3f558171b); instrumentation/tooling source e8207c5a673bdccf8219de292fc0f505802e784f. Downloaded published APK SHA256 e8f01931f37b8081f082ecb27a2ff97b80ec4b3c244d77a3ff88d4974aa8ef02, exact receipt match. 844 clear actual playback cases, 176 overlap cases, A1 5→1 picture proof on phone and TV. Some profiles have explicit capability fallback; this is not a claim of all experimental profiles activated or physical playback acceptance. A1/U/V physical dispositions remain unqualified; older 1166 metrics are historical, not directly comparable with the new app namespace. Independent APK reuse is verified for instrumentation-only changes; actual A2 production/native changes invalidate it. Do not relabel old device evidence.

## Scoped manual read receipt for first implementation tranche
- A2-01: current Plan A2 full document (172 lines), current publication validator scripts/plan_j_release_gate.py (entire earlier implementation including provenance addition), report from Build 1174 including both APK identities and all 11 fixture cells; actual downloaded APK digest checked. Prior physical control remains separate.
- A2-03/04: OriginRecoveryGate.kt (164 lines), OriginRecoveryDataSource.kt (141 lines), NetworkRetryBudget.kt (136 lines), OriginRecoveryGateTest.kt (159 lines) read in full; OriginRecoveryDataSourceTest.kt first 150 lines examined plus remainder before changes. The gate currently emits generic ConnectException for no-wire admission; NetworkRetryBudget treats these as transient transport errors. Origin admission uses 25ms polling; body progress and close have distinct semantics. Need preserve single probe, cancellation, HTTP response and close-failure ownership. No claim the original physical mobile failure is solely application-caused.
- A2-02 current PlanRBenchmarkQualification and prior A2 infra annex read for existing result qualifications; additional Plan R/V integration review still needed. No promotion of experimental optimization absent matched physical A/A and candidate evidence.

A2-00 remains OPEN globally: all unreviewed lines in the baseline annexes must receive scoped manual review before migration. This reconciled inventory establishes current work denominator; it does not assert full manual audit. Carry A2 checkpoint states separately and do not publish a partially implemented engine as complete.

## Later residual review

Rechecked all non-mechanical textual hunk categories of the historical
production-tree comparison. Visible product labels/log tags and assets are
branding-only. PitWindow lane-estimate type/function and all references were
renamed together; the body is unchanged. Updater asset matching agrees with
official-release workflow's new grandvisor-tv filename. Rust cfg guards in
clear_atlas/engine are Android-or-test only; fresh actual four-ABI links and
full host suite pass. Current producer/consumer log tag names agree. Found
one host evidence regression: historical exported header and atlas tags
were no longer accepted after rename, making prior benchmarks unparseable.
Restore exact historical aliases in host analysis only, preserve individual
version boundaries and all physical gates. No prior app/package branding
is restored in the Android or native production tree. This is residual
semantic reconciliation, not a fresh complete manual line read of all 555
production files; A2-00 remains open.

## Scoped manual receipt — later implementation work

At the later `70b11936` production tree, reviewed the following exact owner boundaries while implementing A2. These are scoped read receipts, not a claim that all remaining tree lines were reviewed.

- Selection/rolling: SelectionTransitionCoordinator.kt (all 78 lines), InstalledClearTileBinding.kt (all 27), NativeSelectionShadowObserver.kt (all 114), ControlSeekBatch.kt (all 38), PlaybackControlEffectPolicy.kt (all 32); AppState.kt installed binding and publication around 120–260, deferred route restore around 2550–2750, batch/finite/rolling/live publication around 4770–5085, 5580–5665, 6260–6505, 6597–6875, add/switch/remove around 7110–7395, 8279–8410, 10805–10915; Viewer.kt retained chrome around 700–790 and scene adoption around 1480–1510. Identified exact rolling cross-swap gap and changed to shared immutable tile/camera ownership; no decoder authorization change.
- Memory: NativeFragmentLease.kt (all public build/adopt/read/retain/close paths, 232 lines), fragment_storage.rs allocation/adoption/publication/release/snapshot and test boundaries (1–145, 268–390, 405–440 and added regression). No speculative ownership change; fixed slot age and actual successful copy receipts only.
- Renderer: PlanJProfileRegistry.kt vectors and validation (1–140), PlanVOverlayComparison.kt schedule, raw summary, matching and renderer qualification (1–288), PlanJRenderScope.kt actual evidence publication around 130–209, OverlaySpriteRenderer.kt surface-generation and actual swap proof around 630–670, 845–916, 985–1087; found literal backend/detail colon mismatch in comparison parser. Added actual per-role proof and independent row/fine pairs.
- Native scheduler and shadow: demand_scheduler.rs scheduler admission/dispatch/epoch and JNI shadow registry; F1HlsFeedCapture.kt source manifest/init, validated cache and reset boundaries (35–125, 1040–1058, 1108–1158, 1294–1318 before insertions); CmafHttpReader.kt 1–120 bounded authorization/extent path. Read actual metadata scope key in PlanRMediaTransport.kt 85–110. Metadata shadow only has actual callable lane evidence; no exact provider deadline/close or native cache claim.
- Timing/Cast: TimingWorkCoordinator.kt ownership, retry and speed request boundaries (1–181), CatalogueGenerationOwner.kt (1–81), OvertakeLiveHistory.kt (1–94), OvertakeSampling.kt (1–202), NativeCircuitProjection.kt (all), TimingOverlayKey.kt (all), CastTimingPublisher.kt around 100–160, 215–290, CastOvertakeWire.kt sample/clear around 35–95, ComposedCaptionOverlay.kt (all), CaptionSupport.kt (all). Existing bounded incremental dirty rows, exact packed Rust histories, shared weak immutable geometry packets and event-driven caption owners already exist. No measured case justifies generic Rust rewrite of them. Found current Cast timing owner guard reused a stale captured snapshot during same-session live-to-replay handoff; compare current published key at worker completion instead. Further caption/overtake allocation optimization requires A2-22 actual stack attribution rather than guesswork.

The remaining module-by-module global manual review stays open; automated normalized-tree evidence and these scoped reads are not a full read receipt.
