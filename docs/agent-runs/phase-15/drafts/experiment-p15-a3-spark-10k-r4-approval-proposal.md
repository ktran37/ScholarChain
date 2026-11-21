# Phase 15 experiment approval: p15-a3-spark-10k-r4 (Experiment A attempt 4, stage 3 of 4)

approval: experiment
experiment-id: p15-a3-spark-10k-r4
manifest: experiments/p15-a3-spark-10k-r4/manifest.json
manifest-sha256: b25d8d29c4b2b2d4fe5dd8ae25c68b17d6f23fc7e477e37d69cf39a33b0f7d29
git-sha: 0150e59e92075ab83dfa7605a1a70fce76d6beac
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a3-spark-10k-r4/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a3-spark-10k-r4.md --execute`, run by me in the terminal where the three `SC_*_SHA256` values are exported, after the dry run passes.

- Values printed by `next_record.py` at HEAD `0150e59` (differs from the deployed `9c58624` only under `docs/agent-runs/`).
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- The previous stage A2-r4 SUCCEEDED (`target/experiments/p15-a2-er-10k-r4/20261121T205127Z/run-record.json`; ER run `run-53dbf126…`; redacted evidence committed in `0150e59`); no change outside `docs/agent-runs/` and no apply since A1-r4.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a3-spark-10k-r4/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-a-spark-r4.md` (with the three runtime sha256 values) is committed.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by:Kim Ngan Tran
Date:2026-11-21
