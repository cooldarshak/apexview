# Plan A1 fixture inventory — 2026-12-09

This inventories local files observed in the coding workspace. It is not a test result, a signed release receipt, a marked-picture witness, or proof that any environment variable was configured during a test. Fixtures and controls must be rehashed in the actual execution environment.

| Item | Observed identity | Scope |
| --- | --- | --- |
| `/workspace/apexview-fixtures/tiles/source_tiled_2x2.hevc` | SHA-256 `ab30204be50804d8deafb9549f66e931faeb32d8901cb51a6d68349a86618bc8` | Local synthetic HEVC tile input; selected tests look under `APEXVIEW_HEVC_TILE_FIXTURE_DIR`. |
| `/workspace/apexview-fixtures/tiles/tile_fixture_2x2_manifest.json` | SHA-256 `e0b905853373f905e4f46979f0e1369c3de6bebd776edb2e2089ca1895e281ce` | Local fixture manifest; not a physical display oracle. |
| `/workspace/apexview-fixtures/g0` | 414 files; SHA-256 `17431563df8bb5acbed0382952ec6e22c5d273270252f7acaf879ae431e9e4ca` of sorted relative-path `sha256sum` lines | Inventory of this local tree, not a declaration that each file was used. Reproduce with `(cd /workspace/apexview-fixtures/g0 && rg --files -0 | sort -z | xargs -0 sha256sum | sha256sum)`. |
| `/workspace/apexview-phone-test/apk/app-debug.apk` | SHA-256 `b34ff52b087e1f4a2b827760f67558f1868787b93ba6185322dce8324e44847b`; package version `1.0.2266`, code `102266` | Not the requested Build 1162 control; do not use it as that baseline. |

Build 1162's exact APK hash, signing certificate, ABI set, and harness provenance remain **UNKNOWN** until independently obtained and verified. A synthetic marked-camera/slow-source fixture and its negative controls also remain **OPEN**. Fixture-gated tests that skip when an environment variable is absent are not passes; record executed and skipped cases independently.
