# Phase 15 experiment approval: p15-b3-spark-50k (Experiment B, stage 3 of 4, attempt 8)

approval: experiment
experiment-id: p15-b3-spark-50k
manifest: experiments/p15-b3-spark-50k/manifest.json
manifest-sha256: 1210b501c369045969768f58b4078f2ced732685c28e70363c20d6492a2093e5
git-sha: 42ac30d5e4fefcc2e48bc575ddf6258e51377e54
max-cost-usd: 0.99

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b3-spark-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b3-spark-50k.md --execute`, run by me after the dry run passes. I run it in the terminal where the three `SC_*_SHA256` values are exported, right after a fresh `aws login --profile scholarchain`.

- Values printed by `next_record.py` at HEAD `42ac30d`. HEAD differs from the deployed `3bdbe31` only under `docs/agent-runs/`.
- The manifest is the attempt-8 one committed in `a630a3f` (P15-WO-44). `--previous` points at B2's `raw-run-02`; outputDir `raw-run-01` (no B3 output exists yet).
- max-cost-usd $0.99 = the manifest's `costBoundUsd`.
- The previous stage, B2 attempt 8, SUCCEEDED (`target/experiments/p15-b2-er-50k/20261122T125750Z/run-record.json`, outputDir `raw-run-02`; redacted evidence committed in `42ac30d`). There has been no change outside `docs/agent-runs/` and no apply since B1's git-sha `431a1a1`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b3-spark-50k/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-b-spark.md` (with the three runtime sha256 values and `max-minutes: 150`) is committed.
- [x] Running cost before this run + $0.99 stays below $25 minus the 30 % reserve.

Approved by:Kim Ngan Tran
Date:2026-11-22
