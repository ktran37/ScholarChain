# Phase 15 experiment approval: p15-b4-loader-50k (Experiment B, stage 4 of 4, attempt 8)

approval: experiment
experiment-id: p15-b4-loader-50k
manifest: experiments/p15-b4-loader-50k/manifest.json
manifest-sha256: 9c78b9e7ea62d58de98eb444647b0561babedb76b6f021cd702a03d3aa6b84f2
git-sha: bc93ac07c5cfcde7888bb83e504729ef45b83be4
max-cost-usd: 4.01

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b4-loader-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b4-loader-50k.md --execute`, run by me after the dry run passes.

- Values printed by `next_record.py` at HEAD `bc93ac0`. HEAD differs from the deployed `3bdbe31` only under `docs/agent-runs/`.
- The manifest is the attempt-8 one committed in `a630a3f` (P15-WO-44). `--previous` points at B3's `raw-run-01`; outputDir `raw-run-01` (no B4 output exists yet).
- max-cost-usd $4.01 = the manifest's `costBoundUsd`.
- The previous stage, B3 attempt 8, SUCCEEDED (`target/experiments/p15-b3-spark-50k/20261122T144340Z/run-record.json`, outputDir `raw-run-01`; redacted evidence committed in `bc93ac0`). There has been no change outside `docs/agent-runs/` and no apply since B1's git-sha `431a1a1`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b4-loader-50k/manifest.json` at HEAD.
- [x] The batch record `human-gate-batch-p15-b-loader.md` is committed with the task definition (`:13`), the command-sha256 printed by `next_record.py`, and the vector cap 8,397.
- [x] Running cost before this run + $4.01 stays below $25 minus the 30 % reserve.

Approved by:Kim Ngan Tran
Date:2026-11-22
