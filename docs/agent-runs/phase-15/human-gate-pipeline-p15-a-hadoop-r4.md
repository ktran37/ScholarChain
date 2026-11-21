# Phase 15 pipeline approval: Experiment A attempt 4, stage 1 (Hadoop step, fixed capacity)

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

The Hadoop step of Experiment A, attempt 4 (`experiments/p15-a1-hadoop-10k-r4/manifest.json`, `--attempt 4`), on the staged prefix `dblp-2026-11-01-head-496732.xml` (sha256 `8fbededa…c61280`, 4,446,033 bytes), snapshot `snapshot-2026-11-20`. Same bounds as attempts 1-3.

Why attempt 4: A3-r3 (Spark on Apache Spark 3.5.9/2.13) ran on YARN and S3A but failed near the end with `Wrong FS` in `PassThrough.copyFile` (Export.scala:457); the fix (P15-WO-26, `9c58624`, deployed with `human-gate-deploy-repair-9c58624.md`) changes code, so A restarts from A1 (condition C3).

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes, at most $0.39; attempts 1-3 took about 14 minutes each. Estimate $0.25, maximum $0.45.
- [x] Server-side bounds as before (step timeout, idle auto-termination, auto-terminate).
- [x] The staged inputs are in place (checked by this run before start-execution); the three Spark runtime files are staged and checked (step 3a).
- [x] Experiment A's total: attempts 1-3 so far about $1.50 (A1 x3, A2 x3, A3 x2 about $0.20); attempt 4 at most $1.60 more; the reserve covers it (stop rule 1).

Approved by: Kim Ngan Tran
Date:2026-11-21
