# Phase 15 experiment approval: p15-a1-hadoop-10k-r2 (Experiment A attempt 2, stage 1 of 4)

approval: experiment
experiment-id: p15-a1-hadoop-10k-r2
manifest: experiments/p15-a1-hadoop-10k-r2/manifest.json
manifest-sha256: a7743ff87de4a3fe3e62bc8da08da1cdceee7265ed520610b75f305329854c59
git-sha: 374e2697f2b6b5a0a2ff6cb9b78159191e8b415d
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a1-hadoop-10k-r2/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a1-hadoop-10k-r2.md --execute`, run by me in my own terminal after the dry run passes.

- Manifest sha256 recomputed by the orchestrator at HEAD (the manifest was committed in `374e269`; reviewed, `reviews/P15-WO-21a-22-code-reviewer.md`).
- git-sha `374e269`: the commit of the deployed stack (`human-gate-deploy-repair-374e269.md`); HEAD may differ from it only under `docs/agent-runs/`.
- max-cost-usd $0.45 = the manifest's `costBoundUsd` (one EMR execution).
- From this run until A4-r2 ends: no commit outside `docs/agent-runs/` and no apply (review condition C2). A failure later in this chain means a full attempt-3 restart (condition C3, accepted).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a1-hadoop-10k-r2/manifest.json` at HEAD.
- [x] The stack is deployed at `374e269` (ER task `entity-resolution:7` with the local embedding model) and the post-deploy smoke checks passed (redirect, healthz, readyz; the query step abstains on the empty stack, as expected).
- [x] The pipeline record `human-gate-pipeline-p15-a-hadoop-r2.md` is committed.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
