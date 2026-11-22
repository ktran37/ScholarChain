# Phase 15 experiment approval: p15-a4-loader-10k-r5-r2 (Experiment A attempt 5, stage 4 of 4, loader resume pass)

approval: experiment
experiment-id: p15-a4-loader-10k-r5-r2
manifest: experiments/p15-a4-loader-10k-r5-r2/manifest.json
manifest-sha256: 407cecd5e3dd3b01b18ac7282a03f6334687863b218b465586280960bc0bdf78
git-sha: bce47d7ca073b1a9babede7dac7c222bec38b9e1
max-cost-usd: 0.25

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a4-loader-10k-r5-r2/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a4-loader-10k-r5-r2.md --execute`, run by me after the batch record `human-gate-batch-p15-a-loader-r5-r2.md` is committed.

- Manifest committed in `bce47d7` (an added retry manifest accepted by `stage_run.py`'s retry rule and attempt check; orchestrator diff checked against `-r5-r1`).
- git-sha `bce47d7` as printed by `next_record.py`; the stack is still deployed at `a5be899`.
- max-cost-usd $0.25 = the manifest's `costBoundUsd`.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a4-loader-10k-r5-r2/manifest.json` at HEAD.
- [x] Running cost before this run + $0.25 stays below $25 minus the 30% reserve.

Approved by:Kim Ngan Tran
Date:2026-11-21
