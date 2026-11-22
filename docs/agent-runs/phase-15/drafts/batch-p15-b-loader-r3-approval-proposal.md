# Phase 15 batch-task approval: Experiment B attempt 8, stage 4 resume pass (loader, r3)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:13
command-sha256: 0be4840eed879781cf7c88b90075aeeec25b4fac16e84eaddb06f81d525df8fe
attempt: 4
max-minutes: 45
estimated-cost-usd: 0.30
max-cost-usd: 3.10

## What this approves

One loader batch task (`stage_run.py --stage loader` from `experiments/p15-b4-loader-50k-r3/manifest.json`) over B3's Spark run `run-6754312695924b7e3721448d02a21ed1` (`snapshot-2026-11-25`).

- It uses the same bound command as B4, r1 and r2, so the command-sha256 is the same: `[loader] --snapshot snapshot-2026-11-25 --run-id run-6754312695924b7e3721448d02a21ed1 --max-vectors 8397 --vector-cap 8397`, plus the `--max-seconds` the script appends.
- Values printed by `next_record.py` at HEAD `0dc8b94`.
- `attempt: 4`, the fourth record for this command (one number per record):
  - B4 (`attempt: 1`) ran and ended PARTIAL.
  - r1 (`attempt: 2`) started no execution.
  - r2 (`attempt: 3`) ran and ended PARTIAL.
- **Why a third resume pass:**
  - By the run ledger and code reading, both B4 Neptune loads FAILED. r2 resubmitted them with RESUME at 19:32:41Z, and they are pending.
  - This pass polls them once (`statusPolls` 1).
  - If they COMPLETED, it records them LOADED, and the run can complete.
  - If they FAILED again, it resubmits them once more, repeating Neptune I/O, and the failure text is still not kept.
  - The outcome is unknown until the pass runs.
- **Vector ledger as printed:** 1,603 of 10,000 already counted by the other runs. This loader's `--vector-cap` of 8,397 was pinned by an earlier pass. The cap is reached, so this pass writes no new vectors, and the total stays at 10,000.

## My checks

- [x] **Cost.**
  - The loader task runs for at most 45 minutes, which costs $0.095.
  - If the loads are found FAILED, there is one more Neptune bulk-load I/O, at most $3.00. That is the same provisional allowance as B4's full load; RESUME skips files already loaded.
  - It writes no vectors and makes no Voyage calls.
  - Estimate $0.30; maximum $3.10.
- [x] **AWS session.** I run `aws login --profile scholarchain` immediately before `--execute`.
- [x] **`target/experiments/**`.** It is kept: no `sbt clean` before B completes.
- [x] **Stop rule.** If this pass finds the loads FAILED again, I stop resuming and report B with its loader stage partial (Neptune not loaded). I do not run an r4.

Approved by: Kim Ngan Tran
Date:2026-11-22
