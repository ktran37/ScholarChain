# Phase 15 experiment approval: p15-a1-hadoop-10k (Experiment A, stage 1 of 4)

approval: experiment
experiment-id: p15-a1-hadoop-10k
manifest: experiments/p15-a1-hadoop-10k/manifest.json
manifest-sha256: 0b8cd6c28e600f48800378e808a7a67fd65ba7faa2276ab53c3266b94a857be5
git-sha: 777183d9820b6d98e507e55bebf5fed0f2c1c128
max-cost-usd: 1.60

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a1-hadoop-10k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a1-hadoop-10k.md --execute`, run by me in my own terminal, after the dry run of the same command passes (staging step 10).

- Manifest sha256 recomputed by the orchestrator on 2026-11-21 at HEAD `777183d` (`shasum -a 256` of the working file and of `git show HEAD:...`, both equal); the manifest is unchanged since `694e129`, where it was committed.
- git-sha `777183d`: HEAD when this record was drafted. `run-experiment.sh` accepts it when HEAD is that commit or a descendant that differs only under `docs/agent-runs/` (my record commits). Any commit outside `docs/agent-runs/` after it needs a new record.
- max-cost-usd $1.60 is the whole of Experiment A (A1-A4, `resourceLimits.experimentCostBoundUsd`, `drafts/budget-plan.md`). The A1 manifest's own `costBoundUsd` is $0.45 (one EMR execution); the runner requires `costBoundUsd <= max-cost-usd`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a1-hadoop-10k/manifest.json` at HEAD.
- [x] The stack is deployed from the full deploy record and the smoke test passed (the image carries BatchMain `--vector-cap`).
- [x] Staging records `human-gate-stage-p15-a.md` and `human-gate-pipeline-p15-a-hadoop.md` are committed, and the staging read-only checks pass.
- [x] Running cost before this run (S + the Phase 15 ledger) + $1.60 stays below $25 minus the 30% reserve (budget plan, stop rule 1).
- [x] Gold-set firewall: this stage reads no ER held-out data.

Approved by:
Date:
