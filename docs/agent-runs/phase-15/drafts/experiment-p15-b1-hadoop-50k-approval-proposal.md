# Phase 15 experiment approval: p15-b1-hadoop-50k (Experiment B, stage 1 of 4)

approval: experiment
experiment-id: p15-b1-hadoop-50k
manifest: experiments/p15-b1-hadoop-50k/manifest.json
manifest-sha256: 04a8f4157f4f725abd5cb5f6f082994805fb498c0105e1e80aa253ddff86811b
git-sha: 8fa068fdcf9548419d652430fdf6db7acdff590e
max-cost-usd: 0.76

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b1-hadoop-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b1-hadoop-50k.md --execute`, run by me after the dry run passes.

- Manifest committed in `7adf538` (reviewed, `reviews/P15-WO-38-39-40-code-reviewer.md`); sha256 recomputed by the orchestrator at HEAD.
- git-sha `8fa068f` as printed by `next_record.py`; it differs from the deployed `7adf538` only under `docs/agent-runs/` (checked).
- max-cost-usd $0.76 = the manifest's `costBoundUsd`. B's total bound over B1-B4 is $6.36.
- The K=5 candidate cap is the policy deviation stated and accepted in `human-gate-pipeline-p15-b-hadoop.md`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b1-hadoop-50k/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-b-hadoop.md` (with `hadoop-max-candidates-per-member: 5`) is committed.
- [x] Running cost before this run + $0.76 stays below $25 minus the 30 % reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
