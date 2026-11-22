# Phase 15 experiment approval: p15-b2-er-50k (Experiment B, stage 2 of 4, attempt 8)

approval: experiment
experiment-id: p15-b2-er-50k
manifest: experiments/p15-b2-er-50k/manifest.json
manifest-sha256: 39cafde3492bd9d2fef4b9e5eb603159a4171b41356f07cdd067f78ade009cb6
git-sha: 800ad95feb7e5cdce3ef818e0e19cb0c2d71be6e
max-cost-usd: 0.60

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b2-er-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b2-er-50k.md --execute`, run by me after the dry run passes.

- Values printed by `next_record.py` at HEAD `800ad95`. HEAD differs from the deployed `3bdbe31` only under `docs/agent-runs/`.
- The manifest is the attempt-8 one committed in `a630a3f` (P15-WO-44). Its outputDir is `raw-run-02`, and `--previous` points at B1's `raw-run-04`.
- The attempt-7 output `raw-run-01` (refused, exit 6) is kept and labelled FAILED.
- max-cost-usd $0.60 = the manifest's `costBoundUsd`.
- The previous stage, B1 attempt 8, SUCCEEDED (`target/experiments/p15-b1-hadoop-50k/20261122T084139Z/run-record.json`, outputDir `raw-run-04`; redacted evidence committed in `800ad95`). There has been no change outside `docs/agent-runs/` and no apply since B1's git-sha `431a1a1`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b2-er-50k/manifest.json` at HEAD (checked: `39cafde3…09cb6`).
- [x] The batch record `human-gate-batch-p15-b-er.md` is committed with the task definition (`:13`) and the command-sha256 printed by `next_record.py`.
- [x] Running cost before this run + $0.60 stays below $25 minus the 30 % reserve.
- [x] Gold-set firewall: no held-out ER data is read.

Approved by:Kim Ngan Tran
Date:2026-11-22
