# Phase 15 experiment approval: p15-b4-loader-50k-r1 (Experiment B attempt 8, stage 4 of 4, loader resume pass)

approval: experiment
experiment-id: p15-b4-loader-50k-r1
manifest: experiments/p15-b4-loader-50k-r1/manifest.json
manifest-sha256: 10d001cb0429d38e79d9f71aa69bc78286c69c455a3c5e9c40f85f311853ff6e
git-sha: 2fc9483d6074fbf1b4af150959b8b2bdf645bc83
max-cost-usd: 4.01

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b4-loader-50k-r1/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b4-loader-50k-r1.md --execute`, run by me after the batch record `human-gate-batch-p15-b-loader-r1.md` is committed and the dry run passes.

- **Manifest.**
  - Committed in `2fc9483` (P15-WO-45). It is an added retry manifest, and code-reviewer approved it with conditions.
  - It differs from B4 only in `id`, the record path, `outputDir` / `metricLocations[0]` (`raw-run-01`), `retryOf` and `retryReason`.
  - `--previous` is still B3's `raw-run-01`.
- **git-sha** `2fc9483` as printed by `next_record.py`. Since B3's `3ef9398`, the only change outside `docs/agent-runs/` is the added r1 manifest.
  - The WO-45 test file and `mutants.py` change are parked in a stash, so the tree is clean. They are committed after B's loader run completes.
- **max-cost-usd** $4.01 = the manifest's `costBoundUsd`.
  - It is carried over unchanged from B4, because stage_run's retry rule does not allow a retry to change `costBoundUsd`.
  - The batch record bounds this pass's own spend at $0.50.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b4-loader-50k-r1/manifest.json` at HEAD.
- [x] Running cost before this run + $4.01 stays below $25 minus the 30 % reserve.
  - The last reading was 1.79 USD. Not yet billed: B1 to B4, at most 7.72 together.
  - That gives at most 9.51 before this run, and at most 13.52 with it. Both are below $17.50.

Approved by: Kim Ngan Tran
Date:2026-11-22
