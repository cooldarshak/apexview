# Pitlane TV identity migration

Approved scope: replace Apex/ApexView branding and identifiers, **including the Android application ID**, and rename the visible Pitwall TV name to Pitlane TV. The owner explicitly accepted a separate app installation. This is a rename-only change on `feature/architecture-g-rust-stitching`; the previously merged main branch is not changed by this work. Plan A2 implementation is not authorized by this rename.

## Active name mapping

| Item | New |
|---|---|
| Display name / TV banner | Pitlane TV |
| Android namespace, Kotlin and Java packages | `app.pitlane` |
| Android application ID | `app.pitlane_custom` |
| Instrumentation application ID | `app.pitlane_custom.test` |
| Macrobenchmark namespace / target | `app.pitlane.macrobenchmark` / `app.pitlane_custom` |
| Source package directories | `app/pitlane` across main, debug, Android tests, JVM tests and macrobenchmark |
| Native JNI symbols | `Java_app_pitlane_*` (Rust and C++) |
| Diagnostic tags previously using the old name | Pitlane-prefixed |
| Active build artifacts previously using old name | `pitlane-*` |
| Official release APK asset | `pitlane-tv-<version>.apk` |
| Fixture environment variables previously using old name | `PITLANE_*` |
| Synthetic local manifest host | `pitlane.invalid` |

The already-existing internal Pitwall protocol identifiers, logical native library filenames, diagnostic folders, wire keys, signing setup and persisted-format field names remain stable unless they contained the old Apex identifier or were visible product branding. No authorization, TLS, playback, quality, or codec behavior is changed by the rename. This avoids gratuitously changing interoperability schemas and physical acceptance tooling.

## Intentional remaining historical/external references

- The remote really is `cooldarshak/apexview`. Repository URLs, the updater repository and explicit CI repository identity must continue to address it. Renaming a GitHub repository or changing a hosted receiver/identity provider is a separate external action.
- Historic release artifact names, pre-rename package IDs in the explicit first-install isolation test, immutable baseline links and evidence/ledger contents refer to the builds that actually existed. The original legal attribution also stays intact. These are not active app branding, JNI paths or application namespace. Plans referring to old revisions use the file paths valid at their pinned revisions. Literal camel-case `MapExposes` is an unrelated word boundary and was not rewritten.
- Old APKs are not compatible in-place upgrades. Android stores the two packages separately. Do not copy private account data or silently migrate authentication. Sign in again, re-pair receivers and configure layouts; explicit supported layout export/import may be used.
- First renamed build requires a normal full current-source build. Prior APK and fixture provenance must remain correct; old native/surface-harness binaries cannot be reused under the renamed JNI namespace. The candidate-only reuse lanes fail closed until a new, qualified same-identity baseline exists. CI validates signed APK identity, native libraries, metadata, and installation isolation against old baseline separately from the existing same-package upgrade assertion. It does not label migration an upgrade.

## Verification scope

The rename checks cover tracked paths/text, Android namespace/manifest, JNI symbols and checks, test scripts, physical diagnostic configs, receiver assets, updater asset filtering and launcher artwork. The TV banner was regenerated from the existing original icon geometry and is reproducible with `make_icon.py` (Pillow and DejaVu Sans Bold). APK compilation, actual Android separate-install proof, four-ABI link and runtime loading, minified/build instrumentation and physical playback have not been performed in this turn. No build is dispatched. Existing acceptance gates do not become PASS because of a text rename.

Final host regression: `python -m unittest discover -s scripts -p "test_*.py"` — 599 passed in 70.588s, exit 0, after fixing the rename-related mock. Static JNI declaration check matched all 40 required NativeHotPath methods to renamed Rust export tokens; 88 distinct renamed Rust JNI export tokens and the C++ Swappy JNI names were observed. XML parse and staged whitespace checks passed. All 16 tracked launcher PNGs were visually checked (the TV banner was the only old-brand artwork). These are host/static evidence, not Android linking or device execution.
