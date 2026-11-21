# Phase 15 experiment approval: p15-a2-er-10k (Experiment A, stage 2 of 4)

approval: experiment
experiment-id: p15-a2-er-10k
manifest: experiments/p15-a2-er-10k/manifest.json
manifest-sha256: 354bbc9fc3bb0b74fb1db5b14db78606affcde4deb9ee0b7d0d8d0f8b1a7d7ea
git-sha: 8fbff66a3d333ec8e6f389bc9aaac1ab5c7f957a
max-cost-usd: 0.45

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-a2-er-10k/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-a2-er-10k.md --execute`, run by me in my own terminal, after the dry run of the same command passes.

- Values printed by `experiments/pipeline/next_record.py` at HEAD `8fbff66` (manifest sha256 of the committed manifest; git-sha = that HEAD, which differs from the deployed `f7c5517` only under `docs/agent-runs/`).
- max-cost-usd $0.45 = the manifest's `costBoundUsd` (one ER task). Experiment A as a whole stays within $1.60 (A1 0.45 + A2 0.45 + A3 0.45 + A4 0.25).
- The previous stage A1 SUCCEEDED (`target/experiments/p15-a1-hadoop-10k/20261121T145124Z/run-record.json`; redacted evidence committed in `8fbff66`); no code or configuration changed since A1 (stage rule).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-a2-er-10k/manifest.json` at HEAD.
- [x] The batch record `human-gate-batch-p15-a-er.md` is committed with the task definition and command-sha256 printed by `next_record.py`.
- [x] Running cost before this run (S + today's ledger) + $0.45 stays below $25 minus the 30% reserve.
- [x] Gold-set firewall: no held-out ER data is read.

Approved by: Kim Ngan Tran
Date:2026-11-21
