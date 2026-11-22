# Phase 15 batch-task approval: Experiment B attempt 8, stage 4 resume pass (loader, r1)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:13
command-sha256: 0be4840eed879781cf7c88b90075aeeec25b4fac16e84eaddb06f81d525df8fe
attempt: 2
max-minutes: 45
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

One loader batch task (`stage_run.py --stage loader` from `experiments/p15-b4-loader-50k-r1/manifest.json`) over B3's Spark run `run-6754312695924b7e3721448d02a21ed1` (`snapshot-2026-11-25`).

- It uses the same bound command as B4, so the command-sha256 is the same: `[loader] --snapshot snapshot-2026-11-25 --run-id run-6754312695924b7e3721448d02a21ed1 --max-vectors 8397 --vector-cap 8397`, plus the `--max-seconds` the script appends.
- Values printed by `next_record.py` at HEAD `2fc9483`.
- `attempt: 2`: the second loader execution of this command (B4 ended PARTIAL). This follows the A4-r5-r2 precedent (`attempt: 3` for the third run of one command).
- **Why a resume pass:**
  - B4 (runner dir `20261122T154808Z`) wrote 8,397 vectors (the cap), 975,287 DynamoDB items and 15,407 S3 objects, and submitted 2 Neptune bulk loads.
  - At its end, the entries were LOADED 12, SUBMITTED 10 and NOT_SELECTED 57. The 10 SUBMITTED loads were still pending, so the run is PARTIAL.
  - Per `LoadModel.scala:511`, the next pass asks again.
  - This has the same shape as A4-r5-r1, which A4-r5-r2 completed in 113 s (Neptune loads submitted 0, vectors 0, DynamoDB items 13, objects 1).
- **Vector ledger as printed:** 1,603 of 10,000 already counted by the other runs. This loader's `--vector-cap` of 8,397 was pinned by the earlier pass. The cap is reached, so this pass writes no new vectors, and the total stays at 10,000.

## My checks

- [x] **Cost.** This is the loader task for at most 45 minutes ($0.095 at $0.12672/h), mostly Neptune status polls. It writes no new vectors and makes no Voyage calls. Like A4-r5-r2, it should write only a few DynamoDB items and S3 objects. Estimate $0.10; maximum $0.50.
- [x] **If this pass ends PARTIAL again,** I decide whether to run one more pass (r2, with new records) or report B with its loader stage partial.

Approved by: Kim Ngan Tran
Date:2026-11-22
