# Phase 15 batch-task approval: Experiment A attempt 4, stage 2 (entity resolution)

approval: batch-task
environment: course
task-definition: scholarchain-course-entity-resolution:9
command-sha256: 46807fd4b01cbf360edd853e2cddebe51bef36f9de903876f27806b256ad7731
attempt: 4
max-minutes: 30
estimated-cost-usd: 0.15
max-cost-usd: 0.45

## What this approves

One entity-resolution batch task (`stage_run.py --stage er` from `experiments/p15-a2-er-10k-r4/manifest.json`) over A1-r4's Hadoop run `run-d45e79bbbbc141029d204a77133d9e61` (`snapshot-2026-11-20`). Values printed by `python3 -I experiments/pipeline/next_record.py --manifest experiments/p15-a2-er-10k-r4/manifest.json` at HEAD `f1b62c2`. The bound command is `[entity-resolution] --snapshot snapshot-2026-11-20 --run-id run-d45e79bbbbc141029d204a77133d9e61 --max-pairs 100` (plus the appended `--max-seconds`). Task definition `:9` (image `9c58624`) has the same ER code and environment as `:8`; only the image tag changed. `attempt: 4` is this record's own execution attempt (the fourth ER execution of the day).

## My checks

- [x] Cost: the 1 vCPU / 8 GB ER task for at most 30 minutes (about $0.03) plus at most 100 counted Claude Haiku 5.5 adjudication calls (at most about $0.37). Estimate $0.15; maximum $0.45.
- [x] Memory: A2-r3 on the same 10,500-work input finished OK (input 489 MB of the 805 MB limit, 6.4 GB max heap); a failure here means a full attempt-5 restart (accepted).
- [x] Gold-set firewall: A1-r4's candidates only; no held-out ER data; no threshold change.

Approved by: Kim Ngan Tran
Date:2026-11-21
