# Phase 15 pipeline approval: Experiment A stage 1 (Hadoop step, fixed capacity)

approval: bounded-pipeline-run
environment: course
engine: workflow
capacity: fixed
max-instances: 2
max-minutes: 60
instance-type: m6g.xlarge
estimated-cost-usd: 0.25
max-cost-usd: 0.45

## What this approves

The Hadoop step of Experiment A, run by `experiments/pipeline/stage_run.py --stage hadoop` through `scripts/run-bounded-pipeline.sh --engine workflow` (the A1 manifest's `command`), on the staged prefix `dblp-2026-11-01-head-496732.xml` (sha256 `8fbededa…c61280`, 4,446,033 bytes), snapshot label `snapshot-2026-11-20`, attempt 1. The keys above are those `run-bounded-pipeline.sh` checks (`check_approval_record`, `check_workflow_record`); they equal the A1 manifest's `--capacity fixed`, `--max-instances 2`, `--pipeline-max-minutes 60` and `emrInstanceType`.

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes, 2 x $0.193/h = $0.386, below the stage bound of $0.45 (A1 manifest `costBoundUsd`, `stageCostBoundScope`). Typical run well under an hour: estimate $0.25.
- [x] Server-side bounds: step timeout plus `ActionOnFailure=TERMINATE_CLUSTER`, idle auto-termination, `--auto-terminate` (`run-bounded-pipeline.sh` header, "Runtime bounds").
- [x] Staging steps 0-6 and 8 are done and their read-only checks pass (`scripts/README.md`, "Staging before Experiment A"); step 7 (Spark configuration) is needed only before A3.
- [x] This record is signed for stage 1 only; the ER, Spark and loader stages each get their own record after the previous stage finishes.

Approved by: Kim Ngan Tran
Date:2026-11-21
