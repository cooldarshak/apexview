# GrandVisor TV identity migration

Date: 2026-12-10. Branch: `feature/architecture-g-rust-stitching`.
Source before this rename: `0e86ca833c640635a5d21557970771318c939853`.
Owner requested a full rebrand from the previous names to GrandVisor; the already-approved separate-install application-ID policy remains applicable. Plan A2 is still planning only.

## Active identity

| Item | New value |
|---|---|
| App display name / TV banner | GrandVisor TV |
| Android namespace, Kotlin and Java packages | `app.grandvisor` |
| Android application ID | `app.grandvisor_custom` |
| Instrumentation application ID | `app.grandvisor_custom.test` |
| Macrobenchmark namespace / target | `app.grandvisor.macrobenchmark` / `app.grandvisor_custom` |
| Source package paths | `app/grandvisor` across main, debug, Android tests, JVM tests and macrobenchmark |
| Native JNI exports and symbol verifiers | `Java_app_grandvisor_*` |
| Current brand-specific diagnostic tags | GrandVisor-prefixed |
| Current build artifacts | `grandvisor-*` |
| Official release APK | `grandvisor-tv-<version>.apk` |
| Fixture environment variables | `GRANDVISOR_*` |
| Synthetic local manifest host | `grandvisor.invalid` |

Both historical Android IDs are separate packages. The GrandVisor APK will install separately; sign in again, re-pair receivers and import layouts using the existing supported export/import mechanism. No automatic transfer of private data. The current build must compile the new JNI namespace and cannot reuse prior app or JNI/Swappy binaries. New build tools verify signed current-identity upgrade or explicit historical-package isolation; an old-package comparison must never be reported as an upgrade.

The existing internal Pitwall wire protocol, crate/library names, diagnostics directory and format contracts are not among the requested old brand names and remain stable. No change to authorization, DRM, network, quality, playback or rendering algorithms was made.

## Explicit historical and external identity exceptions

- The GitHub repository is still `cooldarshak/apexview`. Preserve the actual remote address, updater endpoint, pinned evidence URLs and exact repository identity checks; the repository itself was not renamed.
- Retain the real package IDs `app.apexview_custom` and `app.pitlane_custom` only in historical APK classification/isolation checks, negative namespace tests, and immutable evidence. The historical Build 843/972 artifact names remain exact.
- Original copyright and historical audit/benchmark records keep their original names, source paths, tags, hashes, and identity. A2 annexes use source names at their pinned review revision. The previous migration report is available at its [original pinned commit](https://github.com/cooldarshak/apexview/blob/058a1b3a/docs/PITLANE_RENAME_2026-12-09.md).
- The unrelated substring in `SubsampleMapExposes` is not a brand name and is not rewritten.

This is a current-source rename, not a rewrite of Git history, historical evidence, other repositories, or external provider configuration. No build dispatched.

## Verification

- Full tracked-tree scan before the final report update: 1,343 files, 1,323 UTF-8 text files and 245,646 lines, 20 binaries. Automated search classified every old-name match (including the broader substring scan); no tracked path contains the old names and no active branding remains. Historical/external identifiers and the unrelated camel-case test name are explicit exceptions. This is an exhaustive rename scan, not a claim of a fresh semantic manual audit of every source statement.
- Three independent specialist passes reviewed app/manifest/updater/receiver integration, native/JNI/test/browser/fixture code, and workflow/packaging identity contracts.
- All 91 Java/Kotlin JNI declarations match the source exports: 88 Rust and 3 C++. This establishes static naming parity, not linked ABI runtime proof. 381 test/debug/macrobenchmark Java/Kotlin package-to-path checks passed.
- Full Python host regression suite: 601/601 passed in 57.343 seconds. Historical separate-install checks exercise both predecessor IDs, marker and UID isolation failures and unexpected package rejection; incompatible namespace reuse is refused.
- All three browser test scripts and receiver packaging smoke passed. The M75 historical planner probe now reads its real original source path and verifies its exact Git blob before relocating the package in the generated comparison source. Prior rename had incorrectly changed the pinned path.
- TV banner regenerated from the reproducible icon generator with width-fitted GrandVisor TV text; visually checked. All other binary assets retained. Staged whitespace checks passed.
- Android assembly, fresh four-ABI link, physical device installation, playback and performance remain unverified. No APK build or workflow dispatched; Plan A2 implementation remains not started.
