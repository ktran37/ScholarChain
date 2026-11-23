# Phase 15 batch-task approval: B4 rerun pass 1 (storage-loader/14 on Neptune db.r6g.large)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:15
command-sha256: 17d4d2a7e02afc25bb20f3b958cefc7f93908f4a1a552ab5a0fec908fc434ef6
attempt: 6
max-minutes: 15
estimated-cost-usd: 0.50
max-cost-usd: 3.10

## What this approves

One loader batch task, run directly with `scripts/run-batch-task.sh --deployer-profile scholarchain-tf`, on the `c7886db` image. It runs over B3's Spark run `run-6754312695924b7e3721448d02a21ed1` (`snapshot-2026-11-25`).

- This follows the human's "Commit, direct task", a recorded departure from the chain rule (`run-status.md`).
- The command is the same as the diagnostic pass's, so the command-sha256 is the same, provided the dry run prints the same value:
  `["loader","--snapshot","snapshot-2026-11-25","--run-id","run-6754312695924b7e3721448d02a21ed1","--max-vectors","8397","--vector-cap","8397","--max-seconds","780"]`
  The server bound is 900 s.
- The task definition is `scholarchain-course-loader:15`, from the Terraform output after the `c7886db` deploy.
- `attempt: 6` is the sixth record for this loader on this run (B4 1, r1 2, r2 3, r3 4, diagnostic 5).
- **What this pass does:**
  - The Neptune class change cancelled the loads that the diagnostic pass resubmitted. This pass polls them, finds them not completed, and writes a create-only `neptune-failure#` record.
  - It then resubmits both folders once with RESUME, now at `parallelism LOW` on the 16 GiB `db.r6g.large` writer.
  - It polls once and ends PARTIAL (task exit 5) while Neptune loads. That ending is expected.
- **Pass 2** is a separate record and execution, run about 20 to 40 minutes later. It polls the loads and records them LOADED, which completes the run. If a load FAILED again, its cause is recorded and the stop rule applies.
- It writes no vectors: the cap of 8,397 is pinned and reached.

## My checks

- [x] **Cost:**
  - The loader task: at most 15 minutes, about $0.03.
  - One Neptune bulk-load I/O for the remaining files: at most $3.00. RESUME skips files that are already loaded.
  - The Neptune instance hours on r6g.large are covered by the deploy record.
  - Estimate $0.50; maximum $3.10.
- [x] **Before `--execute`:** I run the dry run and check that it prints `scholarchain-course-loader:15` and the command-sha256 above. If my AWS session has expired, I run `aws login --profile scholarchain`.
- [x] **Read-only follow-up:** I allow the orchestrator to read this run's ledger steps (`neptune#`, `neptune-failure#`, `run`) and the loader log, read-only.
- [x] **Stop rule:** if pass 2 finds a load FAILED again, I stop and report B with its Neptune load partial. There is no third pass without a new decision.

Approved by: Kim Ngan Tran
Date:2026-11-22
