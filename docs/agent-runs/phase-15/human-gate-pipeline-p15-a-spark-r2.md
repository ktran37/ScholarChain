# Phase 15 pipeline approval: Experiment A attempt 2, stage 3 (Spark step, fixed capacity)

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

The Spark step of Experiment A, attempt 2 (`experiments/p15-a3-spark-10k-r2/manifest.json`: `--no-hadoop --run-spark`, `--attempt 2`), on A1-r2's Hadoop run `run-f197cbee329d611f8214b59bdc32dba8` and A2-r2's ER run `run-0265d6c02d2312b11583d8645b1998e7` (`snapshot-2026-11-20`), with the staged Spark jar (`jars/scholarchain-spark-assembly.jar`, sha256 `0b922964…84dde`), the rendered `config/application.conf` (rule `cloud-config-render/1`, from the committed template sha256 `0feae3aa…3de0f`) and `config/spark-analytics.conf` (committed, sha256 `81e11a01…6ed6d`).

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes, at most $0.39 (Spark step timeout 840 s server-side). Estimate $0.25, maximum $0.45.
- [x] Staging step 7 is done: the rendered `application.conf` and `spark-analytics.conf` are uploaded with SHA-256 checksums and the read-only checks pass; the rendered file stays under gitignored `target/` (it holds the account ID) and is never committed.
- [x] A failure here means a full attempt-3 restart (condition C3, accepted).

Approved by: Kim Ngan Tran
Date:2026-11-21
