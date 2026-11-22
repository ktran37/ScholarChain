# Phase 15 batch-task approval: Experiment B attempt 8, stage 4 resume pass (loader, r2)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:13
command-sha256: 0be4840eed879781cf7c88b90075aeeec25b4fac16e84eaddb06f81d525df8fe
attempt: 3
max-minutes: 45
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

One loader batch task (`stage_run.py --stage loader` from `experiments/p15-b4-loader-50k-r2/manifest.json`) over B3's Spark run `run-6754312695924b7e3721448d02a21ed1` (`snapshot-2026-11-25`).

- It uses the same bound command as B4 and r1, so the command-sha256 is the same: `[loader] --snapshot snapshot-2026-11-25 --run-id run-6754312695924b7e3721448d02a21ed1 --max-vectors 8397 --vector-cap 8397`, plus the `--max-seconds` the script appends.
- Values printed by `next_record.py` at HEAD `e10a978`.
- `attempt: 3`: the third record for this command.
  - B4's record (`attempt: 1`) ran, and its pass ended PARTIAL.
  - r1's record (`attempt: 2`) started no execution. r1 was refused at the input-checksum check because the AWS session had expired.
  - This follows one attempt number per record (the A4-r5-r2 precedent; code-reviewer P15-WO-46 finding 6).
- **Why a resume pass:** at the end of B4 (runner dir `20261122T154808Z`), the entries were LOADED 12, SUBMITTED 10 and NOT_SELECTED 57, with 10 Neptune loads still pending. Per `LoadModel.scala:517`, the next pass asks again. A4-r5-r2 completed the same shape in 113 s, with 0 vectors and 13 DynamoDB items.
- **Vector ledger as printed:** 1,603 of 10,000 already counted by the other runs. This loader's `--vector-cap` of 8,397 was pinned by the earlier pass. The cap is reached, so this pass writes no new vectors, and the total stays at 10,000.

## My checks

- [x] **Cost.** This is the loader task for at most 45 minutes ($0.095 at $0.12672/h), mostly Neptune status polls. It writes no new vectors and makes no Voyage calls, and it should write only a few DynamoDB items and S3 objects. Estimate $0.10; maximum $0.50.
- [x] **AWS session.** I run `aws login --profile scholarchain` immediately before `--execute`, so the session lasts the whole pass (r1 failed on an expired session).
- [x] **`target/experiments/**`.** It is kept: no `sbt clean` before B completes, because the vector ledger reads B4's count from `target/` (code-reviewer P15-WO-46 finding 3).
- [x] **If this pass ends PARTIAL again,** I decide whether to run one more pass (r3, with new records) or report B with its loader stage partial.

Approved by: Kim Ngan Tran
Date:2026-11-22
