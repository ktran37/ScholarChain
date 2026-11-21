# Phase 15 batch-task approval: Experiment A attempt 5, stage 2 (entity resolution)

approval: batch-task
environment: course
task-definition: scholarchain-course-entity-resolution:10
command-sha256: b7cee7d8aebd131dc29831e65c4ded181d14e2211d76598e3ddeff6b4d002a59
attempt: 5
max-minutes: 30
estimated-cost-usd: 0.15
max-cost-usd: 0.45

## What this approves

One entity-resolution batch task (`stage_run.py --stage er` from `experiments/p15-a2-er-10k-r5/manifest.json`) over A1-r5's Hadoop run `run-ffb7ec3c87d530292ca763cd9bc0b418` (`snapshot-2026-11-20`). Values printed by `python3 -I experiments/pipeline/next_record.py --manifest experiments/p15-a2-er-10k-r5/manifest.json` at HEAD `5ecbfde`. The bound command is `[entity-resolution] --snapshot snapshot-2026-11-20 --run-id run-ffb7ec3c87d530292ca763cd9bc0b418 --max-pairs 100` (plus the appended `--max-seconds`). Task definition `:10` (image `a5be899`) has the same ER code and environment as `:9`; only the image tag changed. `attempt: 5` is this record's own execution attempt (the fifth ER execution of the day).

## My checks

- [x] Cost: the 1 vCPU / 8 GB ER task for at most 30 minutes (about $0.03) plus at most 100 counted Claude Haiku 5.5 adjudication calls (at most about $0.37). Estimate $0.15; maximum $0.45.
- [x] Memory: A2-r3 and A2-r4 on the same 10,500-work input finished OK (input 489 MB of the 805 MB limit); a failure here means a full attempt-6 restart (accepted).
- [x] Gold-set firewall: A1-r5's candidates only; no held-out ER data; no threshold change.

Approved by: Kim Ngan Tran
Date:2026-11-21
