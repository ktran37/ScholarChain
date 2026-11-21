# Phase 15 batch-task approval: Experiment A attempt 5, stage 4 (loader)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:10
command-sha256: b3dff74a6c40e24c5550d899f7da654836f40f1681a26f55b65d6f20d25396ed
attempt: 1
max-minutes: 30
estimated-cost-usd: 0.10
max-cost-usd: 0.25

## What this approves

One loader batch task (`stage_run.py --stage loader` from `experiments/p15-a4-loader-10k-r5/manifest.json`) over A3-r5's Spark run `run-f0ef773361c316dad065439b2b9875f1` (`snapshot-2026-11-20`): Neptune bulk load, DynamoDB writes and S3 Vectors. Values printed by `python3 -I experiments/pipeline/next_record.py --manifest experiments/p15-a4-loader-10k-r5/manifest.json` at HEAD `d2a90e3`. The bound command is `[loader] --snapshot snapshot-2026-11-20 --run-id run-f0ef773361c316dad065439b2b9875f1 --max-vectors 1000 --vector-cap 1000` (plus the appended `--max-seconds`). Task definition `:10` (image `a5be899`). `attempt: 1`: the first loader execution (no earlier A attempt reached stage 4).

- Vector ledger as printed: 603 of 10,000 already counted; this loader's `--vector-cap` 1000 (A's share). A3-r5 produced 28,976 semantic summaries, so the load completes with a deterministic subset of 1,000 and records the 27,976 withheld by the cap (P15-WO-15/18).

## My checks

- [x] Cost: the loader task for at most 30 minutes, Neptune bulk-load I/O and DynamoDB writes for this run, Voyage voyage-4-lite for at most 1,000 summaries. Estimate $0.10; maximum $0.25 (= the manifest's `costBoundUsd`).
- [x] Vectors: at most 1,000 written (the 10,000 cap holds: 603 + 1,000 = 1,603 after this run, B's share then 8,397).
- [x] A failure here means a full attempt-6 restart (condition C3).

Approved by: Kim Ngan Tran
Date:2026-11-21
