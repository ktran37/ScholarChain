# Phase 15 experiment approval: p15-b4-loader-50k-r2 (Experiment B attempt 8, stage 4 of 4, loader resume pass)

approval: experiment
experiment-id: p15-b4-loader-50k-r2
manifest: experiments/p15-b4-loader-50k-r2/manifest.json
manifest-sha256: f25a11e1a44dc9c1bcfc42165f80b420cb25a8f17b6d12afeda49806cb1a7917
git-sha: e10a9782d2570428fcd79b1fe98487e881bfd1f8
max-cost-usd: 4.01

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b4-loader-50k-r2/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b4-loader-50k-r2.md --execute`, run by me after the batch record `human-gate-batch-p15-b-loader-r2.md` is committed and the dry run passes.

- **Manifest.**
  - Committed in `e10a978` (P15-WO-46). It is an added retry manifest, and code-reviewer approved it with conditions.
  - It differs from r1 only in `id`, the record path, `outputDir` / `metricLocations[0]` (`p15-b4-loader-50k-r2/raw-run-01`) and `retryReason`.
  - `retryOf` stays `p15-b4-loader-50k`, and `--previous` is still B3's `raw-run-01`.
- **git-sha** `e10a978` as printed by `next_record.py`. Since B3's `3ef9398`, the only changes outside `docs/agent-runs/` are the added r1 and r2 manifests.
  - The WO-45 and WO-46 test files and the `mutants.py` change are parked in a stash, so the tree is clean. They are committed after B's loader run completes.
- **max-cost-usd** $4.01 = the manifest's `costBoundUsd`.
  - It is carried over unchanged from B4, because stage_run's retry rule does not allow a retry to change `costBoundUsd`.
  - The batch record bounds this pass's own spend at $0.50.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b4-loader-50k-r2/manifest.json` at HEAD.
- [x] Running cost before this run + $4.01 stays below $25 minus the 30 % reserve.
  - The last reading was 2.55 USD (AWS 1.92, Anthropic 0.63, Voyage 0). B1 to B4 may not be fully billed yet (at most 7.72 together), and r1 ran nothing.
  - That gives at most 10.27 before this run, and at most 14.28 with it. Both are below $17.50.

Approved by: Kim Ngan Tran
Date:2026-11-22
