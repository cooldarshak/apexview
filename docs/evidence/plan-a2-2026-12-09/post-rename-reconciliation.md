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
