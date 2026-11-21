# Phase 15 experiment approval: p15-a2-er-10k-r2 (Experiment A attempt 2, stage 2 of 4)

approval: experiment
experiment-id: p15-a2-er-10k-r2
manifest: experiments/p15-a2-er-10k-r2/manifest.json
manifest-sha256: 34aaac6ff4b5766c404701face2aea0160f871e798db453ff77d41709517c26d
git-sha: db8c3c03b63b2a47eaa5baf49a82b754269f8d31
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a2-er-10k-r2/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a2-er-10k-r2.md --execute`, run by me after the dry run passes.

- Values printed by `next_record.py` at HEAD `db8c3c0` (differs from the deployed `374e269` only under `docs/agent-runs/`).
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- The previous stage A1-r2 SUCCEEDED (`target/experiments/p15-a1-hadoop-10k-r2/20261121T155056Z/run-record.json`; redacted evidence committed in `db8c3c0`); no change outside `docs/agent-runs/` since A1-r2 and no apply (stage rule, review condition C2).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a2-er-10k-r2/manifest.json` at HEAD.
- [x] The batch record `human-gate-batch-p15-a-er-r2.md` is committed with the task definition and command-sha256 printed by `next_record.py`.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.
- [x] Gold-set firewall: no held-out ER data is read.

Approved by: Kim Ngan Tran
Date:2026-11-21
