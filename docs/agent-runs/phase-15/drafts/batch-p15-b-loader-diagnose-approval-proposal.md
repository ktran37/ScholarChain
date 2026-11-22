# Phase 15 batch-task approval: B4 diagnostic loader pass (storage-loader/13)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:14
command-sha256: 17d4d2a7e02afc25bb20f3b958cefc7f93908f4a1a552ab5a0fec908fc434ef6
attempt: 5
max-minutes: 15
estimated-cost-usd: 0.10
max-cost-usd: 3.10

## What this approves

One loader batch task, run directly with `scripts/run-batch-task.sh` (not through stage_run; B attempt 8 is closed), on the `0e4f441` image. It runs over B3's Spark run `run-6754312695924b7e3721448d02a21ed1` (`snapshot-2026-11-25`).

- Command, as printed by the dry run: `["loader","--snapshot","snapshot-2026-11-25","--run-id","run-6754312695924b7e3721448d02a21ed1","--max-vectors","8397","--vector-cap","8397","--max-seconds","780"]`, with server-side bound `maxSeconds` 900.
- The command-sha256 differs from B4's `0be4840e…` only because the 15-minute bound gives a different appended `--max-seconds`. The loader arguments are the same.
- `attempt: 5` is the fifth record for this loader command on this run (B4 1, r1 2, r2 3, r3 4). The execution name is unique in any case.
- **Purpose: step 3 of the B4 fix plan, the diagnosis.**
  - The pass polls the two Neptune loads that r3 resubmitted.
  - If they FAILED, storage-loader/13 writes their bounded Neptune error detail to a create-only RunLedger step `neptune-failure#<kind>#<loadId>` and logs a `neptune_load_failed` event, before it resubmits them once with RESUME.
  - If they COMPLETED, it records them LOADED, and the run can complete.
- It writes no vectors: the 8,397 cap is pinned and reached, and the ledger stays at 10,000.
- **After the run,** the orchestrator reads the `neptune-failure#` steps read-only (DynamoDB Query on the run ID, profile `scholarchain-readonly`) and the loader's CloudWatch stream. It reports the cause, with the account number and the e-mail redacted.

## My checks

- [x] **Cost.**
  - The loader task: at most 15 minutes, about $0.03.
  - If the loads are found FAILED, there is one more Neptune bulk-load I/O, at most $3.00. RESUME skips files already loaded.
  - No vectors and no Voyage calls.
  - Estimate $0.10; maximum $3.10.
- [x] **AWS session.** I run `aws login --profile scholarchain` right before `--execute` if the session may have expired.
- [x] **Read-only follow-up.** I allow the orchestrator to read the run ledger's `neptune-failure#` steps and the loader log for this run, read-only.

Approved by:Kim Ngan Tran
Date:2026-11-22
