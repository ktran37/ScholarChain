# Phase 15 experiment approval: p15-a1-hadoop-10k-r4 (Experiment A attempt 4, stage 1 of 4)

approval: experiment
experiment-id: p15-a1-hadoop-10k-r4
manifest: experiments/p15-a1-hadoop-10k-r4/manifest.json
manifest-sha256: 27ffa263836aca091195641f95b8eea429af4c599f3a035477c07cc310403923
git-sha: 9c586242726213559d146f7994ca82011d401604
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a1-hadoop-10k-r4/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a1-hadoop-10k-r4.md --execute`, run by me after the dry run passes.

- Manifest committed in `9c58624` (reviewed); sha256 recomputed by the orchestrator at HEAD.
- git-sha `9c58624`: the deployed commit; HEAD may differ from it only under `docs/agent-runs/`.
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- From this run until A4-r4 ends: no commit outside `docs/agent-runs/` and no apply. A failure later in this chain means a full attempt-5 restart (condition C3).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a1-hadoop-10k-r4/manifest.json` at HEAD.
- [x] The stack is deployed at `9c58624` and the pipeline record `human-gate-pipeline-p15-a-hadoop-r4.md` is committed.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
