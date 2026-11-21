# Phase 15 experiment approval: p15-f-failure-recovery (Experiment F, one poison message, retry, DLQ, recovery)

approval: experiment
experiment-id: p15-f-failure-recovery
manifest: experiments/p15-f-failure-recovery/manifest.json
manifest-sha256: 650f7fdcf6fecdbb674fae778c039528a19b29866892506cfd315f0432458ba7
git-sha: 9c586242726213559d146f7994ca82011d401604
max-cost-usd: 0.10

## What this approves

`scripts/run-experiment.sh --manifest experiments/p15-f-failure-recovery/manifest.json --approval-record docs/agent-runs/phase-15/human-gate-experiment-p15-f-failure-recovery.md --execute`, run by me after C-r2 has finished and the worker has scaled back to 0, after the dry run passes. `experiments/embedding/failure.py` sends one safe failure (a poison message) and observes retries, the move to the dead-letter queue, idempotency and recovery.

- Manifest committed in `694e129` and unchanged since (sha256 recomputed at HEAD); the shared sender was fixed in P15-WO-27 (`9c58624`), so git-sha is `9c58624`.
- Vectors: at most 3 (inside the 10,000 cap).

## My checks

- [x] The manifest sha256 above equals `shasum -a 256 experiments/p15-f-failure-recovery/manifest.json` at HEAD.
- [x] Cost: SQS and a few worker-task minutes; cap $0.10.
- [x] C-r2 has finished and the worker is at 0 before I start F.

Approved by: Kim Ngan Tran
Date:2026-11-21
