# Phase 15 batch-task approval: Experiment A stage 2 (entity resolution)

approval: batch-task
environment: course
task-definition: scholarchain-course-entity-resolution:6
command-sha256: 3ba04c7e1585cb84efe830ff7146c65c639c3de48695fc34b604e31065e015f7
attempt: 1
max-minutes: 30
estimated-cost-usd: 0.15
max-cost-usd: 0.45

## What this approves

One entity-resolution batch task (`scripts/run-batch-task.sh --family entity-resolution`, run by `experiments/pipeline/stage_run.py --stage er` from the A2 manifest) over A1's Hadoop run `run-f404a3be51ce21883a3b5707f1ea5b05` (`snapshot-2026-11-20`). The values above were printed by `python3 -I experiments/pipeline/next_record.py --manifest experiments/p15-a2-er-10k/manifest.json` at HEAD `8fbff66` (it re-verified A1's raw SHA256SUMS and ran the batch-task dry run; no AWS call). The command bound by `command-sha256` is `[entity-resolution] --snapshot snapshot-2026-11-20 --run-id run-f404a3be51ce21883a3b5707f1ea5b05 --max-pairs 100` (plus the `--max-seconds` the script appends).

## My checks

- [x] Cost: the 1 vCPU / 8 GB ER task (about $0.066/h) for at most 30 minutes, about $0.03, plus at most 100 counted Claude Haiku 5.5 adjudication calls (at most about $0.37). Estimate $0.15; maximum $0.45 (the A2 manifest's `costBoundUsd`).
- [x] Memory risk accepted ("Running A2 as planned", 2026-11-21): A1's ER input is 489 MB, 63% of the task's input limit (about 778 MB); estimated peak heap 4.0-4.5 GB of about 6.2 GB, not measured for this mix. An out-of-memory exit (code 3) is reported as a labelled failed run, never discarded.
- [x] Gold-set firewall: this task adjudicates A1's candidates only; it reads no ER held-out data, and no threshold is changed.
- [x] Attempt 1; a retry needs a new record with a new attempt number.

Approved by: Kim Ngan Tran
Date:2026-11-21
