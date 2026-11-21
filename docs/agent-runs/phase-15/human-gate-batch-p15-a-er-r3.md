# Phase 15 batch-task approval: Experiment A attempt 3, stage 2 (entity resolution)

approval: batch-task
environment: course
task-definition: scholarchain-course-entity-resolution:8
command-sha256: 196f91bfa6eee568718b7fd94888070fab473a8288d1e1786846c773e26df7db
attempt: 3
max-minutes: 30
estimated-cost-usd: 0.15
max-cost-usd: 0.45

## What this approves

One entity-resolution batch task (`stage_run.py --stage er` from `experiments/p15-a2-er-10k-r3/manifest.json`) over A1-r3's Hadoop run `run-f206576961cfa2f0fbbafc426157d10e` (`snapshot-2026-11-20`). Values printed by `python3 -I experiments/pipeline/next_record.py --manifest experiments/p15-a2-er-10k-r3/manifest.json` at HEAD `81334be`. The bound command is `[entity-resolution] --snapshot snapshot-2026-11-20 --run-id run-f206576961cfa2f0fbbafc426157d10e --max-pairs 100` (plus the appended `--max-seconds`). Task definition `:8` (image `e11f9a9`) carries the P15-WO-21a fix (local embedding model; still no Voyage key). `attempt: 3` is this record's own execution attempt (the third ER execution of the day).

## My checks

- [x] Cost: the 1 vCPU / 8 GB ER task for at most 30 minutes (about $0.03) plus at most 100 counted Claude Haiku 5.5 adjudication calls (at most about $0.37). Estimate $0.15; maximum $0.45.
- [x] Memory risk accepted earlier ("Running A2 as planned"): input 489 MB, 63% of the input limit; estimated peak 4.0-4.5 GB of about 6.2 GB, unmeasured; an out-of-memory exit is a labelled failed run, and a failure here means a full attempt-4 restart (condition C3, accepted).
- [x] Gold-set firewall: A1-r3's candidates only; no held-out ER data; no threshold change.

Approved by: Kim Ngan Tran
Date:2026-11-21
