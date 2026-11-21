# Phase 15 experiment approval: p15-a2-er-10k-r5 (Experiment A attempt 5, stage 2 of 4)

approval: experiment
experiment-id: p15-a2-er-10k-r5
manifest: experiments/p15-a2-er-10k-r5/manifest.json
manifest-sha256: 9866863618c1aaafdd8acc40b418f063a60dd19d0a3631e9441b7b2218d36f00
git-sha: 5ecbfdea3b1dc7169c8b4b8da20a690ae4b43ef7
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a2-er-10k-r5/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a2-er-10k-r5.md --execute`, run by me after the dry run passes.

- Values printed by `next_record.py` at HEAD `5ecbfde` (differs from the deployed `a5be899` only under `docs/agent-runs/`, checked).
- max-cost-usd $0.45 = the manifest's `costBoundUsd`.
- The previous stage A1-r5 SUCCEEDED (`target/experiments/p15-a1-hadoop-10k-r5/20261121T224450Z/run-record.json`; redacted evidence committed in `5ecbfde`); no change outside `docs/agent-runs/` since A1-r5 and no apply (stage rule).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a2-er-10k-r5/manifest.json` at HEAD.
- [x] The batch record `human-gate-batch-p15-a-er-r5.md` is committed with the task definition and command-sha256 printed by `next_record.py`.
- [x] Running cost before this run + $0.45 stays below $25 minus the 30% reserve.
- [x] Gold-set firewall: no held-out ER data is read.

Approved by:Kim Ngan Tran
Date:2026-11-21
