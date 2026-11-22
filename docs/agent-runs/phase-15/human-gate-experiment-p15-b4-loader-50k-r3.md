# Phase 15 experiment approval: p15-b4-loader-50k-r3 (Experiment B attempt 8, stage 4 of 4, loader resume pass)

approval: experiment
experiment-id: p15-b4-loader-50k-r3
manifest: experiments/p15-b4-loader-50k-r3/manifest.json
manifest-sha256: d36c9cfebbba41104b74f41ba95f1db872987d6b33f9ff2b56abdefe642b2668
git-sha: 0dc8b942ff6ad0f8fc3f19eb0ee0fb68d2197914
max-cost-usd: 4.01

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b4-loader-50k-r3/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b4-loader-50k-r3.md --execute`, run by me after the batch record `human-gate-batch-p15-b-loader-r3.md` is committed and the dry run passes.

- **Manifest.**
  - Committed in `0dc8b94` (P15-WO-47). It is an added retry manifest, approved with conditions by code-reviewer.
  - It differs from r2 only in `id`, the record path, `outputDir` / `metricLocations[0]` (`p15-b4-loader-50k-r3/raw-run-01`) and `retryReason`.
  - `retryOf` stays `p15-b4-loader-50k`, and `--previous` is still B3's `raw-run-01`.
- **git-sha** `0dc8b94`, as printed by `next_record.py`.
  - Since B3's `3ef9398`, the only changes outside `docs/agent-runs/` are the added r1, r2 and r3 manifests.
  - The WO-45 to WO-47 test files and the `mutants.py` change are parked in a stash, so the tree is clean.
- **max-cost-usd** $4.01, equal to the manifest's `costBoundUsd`.
  - It is carried over unchanged from B4, because a retry may not change it.
  - The batch record bounds this pass's own spend at $3.10.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b4-loader-50k-r3/manifest.json` at HEAD.
- [ ] **Running cost before this run + $4.01 stays below $25 minus the 30 % reserve ($17.50).** The orchestrator could not tick this box. On conservative bounds it does not hold, so I tick it only after reading the bill.
  - Last reading: $2.55 (AWS 1.92, Anthropic 0.63, Voyage 0).
  - Not yet billed, at most: B1 to B4 $7.72, plus r2 $3.50 (task $0.50 and one more Neptune I/O allowance of $3.00), for $13.77 before this run.
  - $13.77 + $4.01 = $17.78, which is over $17.50.
  - $13.77 + the batch bound of $3.10 = $16.87, which is under.
  - These are bounds, not spend. A fresh reading (Neptune I/O in particular) is lower if the Neptune allowances were not used in full.

Approved by:Kim Ngan Tran
Date:2026-11-22