# Phase 15 batch-task approval: B4 rerun pass 2 (record the Neptune loads)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:15
command-sha256: 17d4d2a7e02afc25bb20f3b958cefc7f93908f4a1a552ab5a0fec908fc434ef6
attempt: 7
max-minutes: 15
estimated-cost-usd: 0.05
max-cost-usd: 3.10

## What this approves

One loader batch task, the same command as rerun pass 1, run directly with `scripts/run-batch-task.sh --deployer-profile scholarchain-tf` on the `c7886db` image (`loader:15`). It runs over B3's Spark run `run-6754312695924b7e3721448d02a21ed1`.

- **Rerun pass 1** (execution `loader-a6-d9efd615…`, 00:16Z to 00:19Z, task exit 5 as expected) resubmitted both Neptune folders with RESUME at `parallelism LOW` on `db.r6g.large`, at 00:18Z. A read-only ledger read shows:
  - `neptune#nodes` and `neptune#relationships`: SUBMITTED, version 9, parallelism LOW;
  - the diagnostic pass's loads were recorded `LOAD_FAILED` (nodes) and `LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED` (relationships), with no error log, consistent with the cancellation by the class change.
- **This pass:** it polls the two loads.
  - If both COMPLETED, it records them LOADED and the run can complete.
  - If one is still running, the pass ends PARTIAL. A further pass is then needed, as a new decision.
  - If one FAILED, its cause is recorded and the **stop rule** applies: B is reported with its Neptune load partial, with no further pass.
- `attempt: 7`, the seventh record for this loader on this run. No vectors are written.

## My checks

- [x] **Cost.** The loader task costs about $0.03. If a load FAILED, the pass resubmits it once more (at most $3.00 of Neptune I/O) before the stop rule applies. Estimate $0.05; maximum $3.10.
- [x] **Timing.** I run it at least 20 minutes after 00:18Z, that is after 00:38Z, so the loads have time to finish. If my AWS session has expired, I run `aws login --profile scholarchain` first.
- [x] **Read-only follow-up.** I allow the orchestrator to read this run's ledger steps and the loader log, read-only.

Approved by:Kim Ngan Tran
Date:2026-11-22
