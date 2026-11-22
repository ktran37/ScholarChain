# Phase 15 batch-task approval: Experiment A attempt 5, stage 4 resume pass (loader, r5-r2)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:10
command-sha256: b3dff74a6c40e24c5550d899f7da654836f40f1681a26f55b65d6f20d25396ed
attempt: 3
max-minutes: 30
estimated-cost-usd: 0.05
max-cost-usd: 0.25

## What this approves

One loader batch task (`stage_run.py --stage loader` from `experiments/p15-a4-loader-10k-r5-r2/manifest.json`) over A3-r5's Spark run `run-f0ef773361c316dad065439b2b9875f1`: the same bound command as A4-r5 and r5-r1 (same command-sha256). Values printed by `next_record.py` at HEAD `bce47d7`. `attempt: 3`: the third loader execution of this command (A4-r5 exited 4 at start-up; r5-r1 ended PARTIAL).

- Why a resume pass: r5-r1 wrote 1,000 vectors (the cap), 86,196 DynamoDB items and 1,976 S3 objects and submitted 2 Neptune bulk loads, but 10 entries were still SUBMITTED (loads pending) after its status polls, so the run is PARTIAL; per `LoadModel.scala:511` the next pass asks again. Same standing decision as r5-r1.
- Vector ledger as printed: `--vector-cap` 1000 pinned by the earlier pass; the cap is reached, so this pass writes no new vectors; total stays 1,603.

## My checks

- [x] Cost: the loader task for at most 30 minutes, mostly Neptune status polls; no new vectors. Estimate $0.05; maximum $0.25.
- [x] If this pass ends PARTIAL again, I decide whether to run one more pass or report A with its loader stage partial.

Approved by:Kim Ngan Tran
Date:2026-11-21
