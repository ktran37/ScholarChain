# Phase 15 experiment approval: p15-a1-hadoop-10k-r3 (Experiment A attempt 3, stage 1 of 4)

approval: experiment
experiment-id: p15-a1-hadoop-10k-r3
manifest: experiments/p15-a1-hadoop-10k-r3/manifest.json
manifest-sha256: 1cf747fe800811d513d6713bdc38bdaded73daa19af3c05948f972437aafb4de
git-sha: e11f9a9ce8df50f1a051ef84901a939a39a66d60
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a1-hadoop-10k-r3/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a1-hadoop-10k-r3.md --execute`, run by me after the dry run passes.

- Manifest committed in `e11f9a9` (reviewed); sha256 recomputed by the orchestrator at HEAD.
- git-sha `e11f9a9`: the deployed commit; HEAD may differ from it only under `docs/agent-runs/`.
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- From this run until A4-r3 ends: no commit outside `docs/agent-runs/` and no apply. A failure later in this chain means a full attempt-4 restart (condition C3). Time box (human, 2026-11-21): if A3-r3 fails on YARN or S3 wiring, stop Spark-on-EMR for today, run C and F, tear down.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a1-hadoop-10k-r3/manifest.json` at HEAD.
- [x] The stack is deployed at `e11f9a9` and the pipeline record `human-gate-pipeline-p15-a-hadoop-r3.md` is committed.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
