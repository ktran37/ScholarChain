# Phase 15 experiment approval: p15-a4-loader-10k-r5-r1 (Experiment A attempt 5, stage 4 of 4, loader retry)

approval: experiment
experiment-id: p15-a4-loader-10k-r5-r1
manifest: experiments/p15-a4-loader-10k-r5-r1/manifest.json
manifest-sha256: 13899a1d785820b856fa6549d1d0fefd31395983062660a477a95282049d7d01
git-sha: b605024be834c08ad3542f21429940ad18c1dc8c
max-cost-usd: 0.25

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a4-loader-10k-r5-r1/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a4-loader-10k-r5-r1.md --execute`, run by me after the batch record `human-gate-batch-p15-a-loader-r5-r1.md` is committed.

- Manifest committed in `b605024` (the only change outside `docs/agent-runs/` since A3-r5, an added retry manifest accepted by `stage_run.py`'s retry rule and attempt check; orchestrator diff checked against `-r5`).
- git-sha `b605024` as printed by `next_record.py`; the stack is still deployed at `a5be899` (the retry changes no code, configuration or Terraform output).
- max-cost-usd $0.25 = the manifest's `costBoundUsd`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a4-loader-10k-r5-r1/manifest.json` at HEAD.
- [x] Running cost before this run + $0.25 stays below $25 minus the 30% reserve.

Approved by:Kim Ngan Tran
Date:2026-11-21
