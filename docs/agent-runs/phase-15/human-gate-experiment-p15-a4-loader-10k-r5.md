# Phase 15 experiment approval: p15-a4-loader-10k-r5 (Experiment A attempt 5, stage 4 of 4, loader)

approval: experiment
experiment-id: p15-a4-loader-10k-r5
manifest: experiments/p15-a4-loader-10k-r5/manifest.json
manifest-sha256: 35cb380e9c97d922dd5cf71da131590cd7ae70202bf40886a74ec8d95c5fa01e
git-sha: a5be8992a76e8ac0f6bd423a55fa2806dfd181c7
max-cost-usd: 0.25

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a4-loader-10k-r5/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a4-loader-10k-r5.md --execute`, run by me only after A3-r5 SUCCEEDED and the loader batch record `human-gate-batch-p15-a-loader-r5.md` (its command-sha256 depends on the A3-r5 run IDs, printed by `next_record.py` then) is committed.

- Manifest committed in `a5be899` (reviewed); vector cap 1,000 (A's share of the 10,000 cap).
- git-sha `a5be899`: the deployed commit; HEAD differs from it only under `docs/agent-runs/`.
- max-cost-usd $0.25 = the manifest's `costBoundUsd`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a4-loader-10k-r5/manifest.json` at HEAD.
- [x] Running cost before this run + $0.25 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran 
Date:2026-11-21
