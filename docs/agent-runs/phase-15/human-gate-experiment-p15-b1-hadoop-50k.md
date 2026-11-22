# Phase 15 experiment approval: p15-b1-hadoop-50k (Experiment B, stage 1 of 4, attempt 6)

approval: experiment
experiment-id: p15-b1-hadoop-50k
manifest: experiments/p15-b1-hadoop-50k/manifest.json
manifest-sha256: eb98164615a4dab0299b61d98c5dc1c573bc3cc7a9420784447b8a2a81dffbb4
git-sha: 2b3487bb59c2d52db9c14bf21d8e508c3db665bb
max-cost-usd: 0.76

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b1-hadoop-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b1-hadoop-50k.md --execute`, run by me after the dry run passes.

- Manifest updated in place and committed in `2b3487b` (P15-WO-40b: `--attempt 6`, outputDir `raw-run-02`; reviewed, `reviews/P15-WO-40b-code-reviewer.md`). Attempt 1 was refused before any AWS write because the attempt-keyed Hadoop output root `out/attempt-1/` was already used by Experiment A (raw output kept at `target/experiments/p15-b1-hadoop-50k/raw-run-01`). `next_record.py` reports no local use of `out/attempt-6/`.
- git-sha `2b3487b` as printed by `next_record.py`; the deployed code is `7adf538`, and `2b3487b` differs from it only under `experiments/**` (no deploy needed) and `docs/agent-runs/`.
- max-cost-usd $0.76 = the manifest's `costBoundUsd`. B's total bound over B1-B4 is $6.36.
- The K=5 candidate cap is the policy deviation stated and accepted in `human-gate-pipeline-p15-b-hadoop.md`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b1-hadoop-50k/manifest.json` at HEAD.
- [x] The pipeline record `human-gate-pipeline-p15-b-hadoop.md` (with `hadoop-max-candidates-per-member: 5`, `--attempt 6` in its text) is committed.
- [x] Running cost before this run + $0.76 stays below $25 minus the 30 % reserve.

Approved by: Kim Ngan Tran
Date:2026-11-21
