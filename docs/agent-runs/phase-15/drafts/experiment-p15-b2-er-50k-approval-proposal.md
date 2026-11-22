# Phase 15 experiment approval: p15-b2-er-50k (Experiment B, stage 2 of 4, attempt 7)

approval: experiment
experiment-id: p15-b2-er-50k
manifest: experiments/p15-b2-er-50k/manifest.json
manifest-sha256: c8301900f17cff0dae36e353d134875aa2ddddca38b87ec7e0a10702ba8fc63d
git-sha: b69537d8044015fe2a8a7b44dfb82366cf803382
max-cost-usd: 0.60

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-b2-er-50k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-b2-er-50k.md --execute`, run by me after the dry run passes.

- Values printed by `next_record.py` at HEAD `b69537d` (differs from the deployed `a64c4ac` only under `docs/agent-runs/`).
- max-cost-usd $0.60 = the manifest's `costBoundUsd`.
- The previous stage B1 SUCCEEDED (`target/experiments/p15-b1-hadoop-50k/20261122T063838Z/run-record.json`, outputDir `raw-run-03`; redacted evidence committed in `b69537d`); no change outside `docs/agent-runs/` and no apply since B1.

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-b2-er-50k/manifest.json` at HEAD.
- [x] The batch record `human-gate-batch-p15-b-er.md` is committed with the task definition and command-sha256 printed by `next_record.py`.
- [x] Running cost before this run + $0.60 stays below $25 minus the 30 % reserve.
- [x] Gold-set firewall: no held-out ER data is read.

Approved by:Kim Ngan Tran
Date:2026-11-22
