# Phase 15 experiment approval: p15-a2-er-10k-r4 (Experiment A attempt 4, stage 2 of 4)

approval: experiment
experiment-id: p15-a2-er-10k-r4
manifest: experiments/p15-a2-er-10k-r4/manifest.json
manifest-sha256: f49fc2b33118cb8f4bcacf264ab4d73c51098bcb8395046e4559578f0ab0cbf1
git-sha: f1b62c2c45c1aa116ce153ab748b207698fce958
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a2-er-10k-r4/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a2-er-10k-r4.md --execute`, run by me after the dry run passes.

- Values printed by `next_record.py` at HEAD `f1b62c2` (differs from the deployed `9c58624` only under `docs/agent-runs/`, checked).
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- The previous stage A1-r4 SUCCEEDED (`target/experiments/p15-a1-hadoop-10k-r4/20261121T202454Z/run-record.json`; redacted evidence committed in `f1b62c2`); no change outside `docs/agent-runs/` since A1-r4 and no apply (stage rule).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a2-er-10k-r4/manifest.json` at HEAD.
- [x] The batch record `human-gate-batch-p15-a-er-r4.md` is committed with the task definition and command-sha256 printed by `next_record.py`.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.
- [x] Gold-set firewall: no held-out ER data is read.

Approved by: Kim Ngan Tran
Date:2026-11-21
