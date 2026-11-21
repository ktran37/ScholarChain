# Phase 15 experiment approval: p15-a3-spark-10k-r3 (Experiment A attempt 3, stage 3 of 4)

approval: experiment
experiment-id: p15-a3-spark-10k-r3
manifest: experiments/p15-a3-spark-10k-r3/manifest.json
manifest-sha256: 689343a0a0ab733f7d921181e7cec2c015a1c2462d6e2b3ccf39e5c0732914d6
git-sha: e11f9a9ce8df50f1a051ef84901a939a39a66d60
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a3-spark-10k-r3/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a3-spark-10k-r3.md --execute`, run by me in the terminal where the three `SC_*_SHA256` values are exported, after the dry run passes.

- Manifest committed in `e11f9a9` (reviewed; it states the Spark runtime deviation in `resourceLimits.sparkRuntime`); sha256 recomputed by the orchestrator at HEAD.
- git-sha `e11f9a9`: the deployed commit; HEAD differs only under `docs/agent-runs/`.
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- The previous stage A2-r3 SUCCEEDED (`target/experiments/p15-a2-er-10k-r3/20261121T182904Z/run-record.json`; ER run `run-e06d31b7…`); no change outside `docs/agent-runs/` and no apply since A1-r3.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a3-spark-10k-r3/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-a-spark-r3.md` (with the three runtime sha256 values) is committed.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
