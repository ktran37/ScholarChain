# Phase 15 experiment approval: p15-a2-er-10k-r3 (Experiment A attempt 3, stage 2 of 4)

approval: experiment
experiment-id: p15-a2-er-10k-r3
manifest: experiments/p15-a2-er-10k-r3/manifest.json
manifest-sha256: fda83cd9e9a7a5c8920e2e86b196c2ccd022e8ce7b026ee6bede7ad3037b8f2f
git-sha: 81334be3a24a61d9e2b1203a2cf39eb58dc4d4eb
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a2-er-10k-r3/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a2-er-10k-r3.md --execute`, run by me after the dry run passes.

- Values printed by `next_record.py` at HEAD `81334be` (differs from the deployed `e11f9a9` only under `docs/agent-runs/`).
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- The previous stage A1-r3 SUCCEEDED (`target/experiments/p15-a1-hadoop-10k-r3/20261121T175731Z/run-record.json`; redacted evidence committed in `81334be`); no change outside `docs/agent-runs/` since A1-r3 and no apply (stage rule, review condition C2).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a2-er-10k-r3/manifest.json` at HEAD.
- [x] The batch record `human-gate-batch-p15-a-er-r3.md` is committed with the task definition and command-sha256 printed by `next_record.py`.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.
- [x] Gold-set firewall: no held-out ER data is read.

Approved by: Kim Ngan Tran
Date:2026-11-21
