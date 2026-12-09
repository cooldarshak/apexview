# Combined transport screening in the active player

Layout > Diagnostics > Compare media transports starts or resumes a single screening campaign using both Standard and Progressive Rust pipelines. Keep the recorded replay playing at 1x, with 1, 4 or 8 feeds (4 or 8 to exercise composition), preferably on unmetered Wi-Fi and with overlays off for transport attribution.

- 8 transport arms (Standard control plus 7 explicit protocol/provider arms) × 2 pipelines × 8 balanced blocks = 128 scheduled attempts.
- Each block alternates which pipeline goes first. Each pipeline keeps the existing balanced arm order. Both use the same replay anchor and campaign identity; each attempt has a fresh trial and its own cold/warm/steady evidence.
- The existing checkpoint cursor, seed, workload/network/thermal fingerprint, 20-minute time limit, 512 MiB unmetered / 96 MiB metered data thresholds and safe restoration remain in force. Repeat the same button after a budget pause with matching conditions to resume. No test silently changes the feed list, quality, or network.
- The attempt export and summary identify the actual selected pipeline. Results compare transport arms within the same pipeline only; fallback, unmatched resource cohorts, missing and failed attempts remain unqualified. Progressive-selected direct single-feed playback is not proof of progressive composition.
- Settings retains the original fixed-pipeline and pair-confirmation controls. Run all Plan R playback profiles remains the original independent profile sweep.
- A physical screen is still required to establish actual moving-picture timings, protocol negotiation on a real CDN, and resource improvements. A completed schedule does not imply that every transport succeeded.
