# Phase 15 experiment approval: p15-a3-spark-10k-r5 (Experiment A attempt 5, stage 3 of 4)

approval: experiment
experiment-id: p15-a3-spark-10k-r5
manifest: experiments/p15-a3-spark-10k-r5/manifest.json
manifest-sha256: 7de4c4b6723cbda7695860e4d1a568713db91c2993e2594332cee03ca6ffbea0
git-sha: a5be8992a76e8ac0f6bd423a55fa2806dfd181c7
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a3-spark-10k-r5/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a3-spark-10k-r5.md --execute`, run by me in the terminal where the three `SC_*_SHA256` values are exported, only after A2-r5 SUCCEEDED.

- Manifest committed in `a5be899` (reviewed, `reviews/P15-WO-32-33-code-reviewer.md`); sha256 recomputed by the orchestrator at HEAD.
- git-sha `a5be899`: the deployed commit; HEAD differs from it only under `docs/agent-runs/`.
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a3-spark-10k-r5/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-a-spark-r5.md` (with the three runtime sha256 values) is committed.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran 
Date:2026-11-21
