# Phase 15 experiment approval: p15-a3-spark-10k-r2 (Experiment A attempt 2, stage 3 of 4)

approval: experiment
experiment-id: p15-a3-spark-10k-r2
manifest: experiments/p15-a3-spark-10k-r2/manifest.json
manifest-sha256: 941af30388dc400148fe55b54ec629e8cc121975741289a74c510b0b47d8a457
git-sha: fa4017d282253bbadd3ed9ec6ad8f210a35cca9c
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a3-spark-10k-r2/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a3-spark-10k-r2.md --execute`, run by me after the dry run passes.

- Manifest sha256 recomputed by the orchestrator at HEAD (committed in `374e269`, reviewed).
- git-sha: HEAD when drafted (differs from the deployed `374e269` only under `docs/agent-runs/`).
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- The previous stage A2-r2 SUCCEEDED (`target/experiments/p15-a2-er-10k-r2/20261121T161028Z/run-record.json`; redacted evidence committed in `fa4017d`); no change outside `docs/agent-runs/` and no apply since A1-r2.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a3-spark-10k-r2/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-a-spark-r2.md` is committed, and staging step 7 is done.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
