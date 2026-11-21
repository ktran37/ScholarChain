# Phase 15 experiment approval: p15-a1-hadoop-10k-r5 (Experiment A attempt 5, stage 1 of 4)

approval: experiment
experiment-id: p15-a1-hadoop-10k-r5
manifest: experiments/p15-a1-hadoop-10k-r5/manifest.json
manifest-sha256: 30bd362d6f2b0d89b67c40b32c8b3e017627d0ec3f2a241777a1c095cae5e15d
git-sha: 6bc7731701b6acf867102348f88b85242af1a9ab
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a1-hadoop-10k-r5/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a1-hadoop-10k-r5.md --execute`, run by me after the dry run passes.

- Manifest committed in `a5be899` (reviewed, `reviews/P15-WO-32-33-code-reviewer.md`); sha256 recomputed by the orchestrator at HEAD.
- git-sha `6bc7731` as printed by `next_record.py`; it differs from the deployed `a5be899` only under `docs/agent-runs/` (checked).
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- From this run until A4-r5 ends: no commit outside `docs/agent-runs/` and no apply. A failure later in this chain means a full attempt-6 restart (condition C3).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a1-hadoop-10k-r5/manifest.json` at HEAD.
- [x] The stack is deployed at `a5be899` and the pipeline record `human-gate-pipeline-p15-a-hadoop-r5.md` is committed.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
