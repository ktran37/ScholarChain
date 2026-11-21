# Phase 15 experiment approval: p15-f-failure-recovery (Experiment F, one poison message, retry, DLQ, recovery) — replaces the 9c58624 record

approval: experiment
experiment-id: p15-f-failure-recovery
manifest: experiments/p15-f-failure-recovery/manifest.json
manifest-sha256: 650f7fdcf6fecdbb674fae778c039528a19b29866892506cfd315f0432458ba7
git-sha: a5be8992a76e8ac0f6bd423a55fa2806dfd181c7
max-cost-usd: 0.10

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-f-failure-recovery/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-f-failure-recovery.md --execute`, run by me after C-r3 has finished and the worker has scaled back to 0. `experiments/embedding/failure.py` sends one safe failure (a poison message) and observes retries, the move to the dead-letter queue, idempotency and recovery.

- This replaces the earlier F record (git-sha `9c58624`), which no longer passes the source check: `a5be899` changed `experiments/**` (P15-WO-33: F now reads the real worker run lines and a time-windowed scaling history). The manifest is unchanged (sha256 recomputed at HEAD).
- Vectors: at most 3 (inside the 10,000 cap).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-f-failure-recovery/manifest.json` at HEAD.
- [x] Cost: SQS and a few worker-task minutes; cap $0.10.
- [x] C-r3 has finished and the worker is at 0 before I start F.

Approved by:Kim Ngan Tran
Date:2026-11-21
