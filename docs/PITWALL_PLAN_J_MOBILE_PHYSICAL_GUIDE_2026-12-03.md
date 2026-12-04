# Physical S22 protocol (no PC)
Use actual authorized replay, 1x, same source qualities, audio, layout and manually matched brightness. Switch rendering from Layout > Rendering or Settings > Advanced. Leave the phone unplugged, cool and use wireless shell (aShell/Bugjaeger). Do not compare charging or reduced-quality runs. Enable diagnostic logging. Start the existing shell capture with a unique label:
```sh
sh /sdcard/Download/Pitwall-start-v2.sh J01 memory
```
From Layout > Diagnostics choose the 2-minute screen or 10-minute energy/endurance test. Close controls; do not change configuration while measuring. After the window reports sealed:
```sh
sh /sdcard/Download/Pitwall-export-v2.sh J01
```
Export every rotated app diagnostic file from Download/Pitwall and the entire Pitwall-evidence-J01 folder. Repeat with unique labels. These commands reuse existing scripts; shell execution on the physical phone is not yet verified. Memory mode is intentional for comparable energy windows; separate system tracing can add overhead.
For functional coverage, use Layout > Diagnostics > Start 30-second functional check; the analyzer inventory is `python3 scripts/plan_j_compare.py --functional-inventory` (phase FUNCTIONAL). It includes every canonical named profile, 12 representative Custom vectors, all eight feed counts, four scopes and both refresh policies. The log identifies the actual exact representative Custom vector; a name supplied in a manifest cannot substitute for it. No requirement to manually measure every long energy permutation.\nRun `python3 scripts/plan_j_compare.py --inventory` for the exact named workload grid, using supported routes/qualities only. Initial 4/8 BOTH screens first; 1 and isolated OFF/MAP/TOWER screens, intermediate 2/3/5/6/7 functional coverage. Three independent matched AB/BA blocks for shortlisted candidates; 600s energy, not 120s power proxy. Do not conflate 60 fixed and 120 adaptive.
Comparison manifest example (each block requires two rows with original and candidate; actual captureId comes from log):
```json
{"captures":[{"bundle":"Pitwall-evidence-J01","logs":["J01-log.txt"],"captureId":"1234-5678-J1","profile":"J-MOB-00","candidate":"J-MOB-02","block":"B1","phase":"SCREEN","feeds":4,"scope":"BOTH","displayPolicy":"60_FIXED","sourceSha":"<40-character CI source SHA>","apkSha256":"<64-character APK digest>","observations":"PASS"}]}
```
Obtain the exact source SHA and APK SHA-256 from the successful CI artifact provenance, not from a later branch head. Every manifest row must match the app-embedded source SHA and start/end APK hash.\nRun `python3 scripts/plan_j_compare.py --root evidence --manifest evidence/manifest.json`. Reports exact APK and app/shell identity, independently recomputed battery method, matched replay/source/geometry/display, CPU and memory, decoder/UI proxies and owner visual pass/fail, with rejected reasons. Nonoverlapping power observations are not a universal performance verdict; actual physical scanout and full matrix acceptance remain separate. Thresholds in code are screening rules, not owner-approved release targets. No auto promotion.
