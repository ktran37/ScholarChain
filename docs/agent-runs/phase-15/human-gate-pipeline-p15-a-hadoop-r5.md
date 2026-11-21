# Phase 15 pipeline approval: Experiment A attempt 5, stage 1 (Hadoop step, fixed capacity)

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

The Hadoop step of Experiment A, attempt 5 (`experiments/p15-a1-hadoop-10k-r5/manifest.json`, `--attempt 5`), on the staged prefix `dblp-2026-11-01-head-496732.xml` (sha256 `8fbededa…c61280`, 4,446,033 bytes), snapshot `snapshot-2026-11-20`. Same bounds as attempts 1-4. Values printed by `next_record.py` at HEAD `6bc7731`; instance type from the Terraform output `emr_bounds.instance_type`.

Why attempt 5: A3-r4 ran every Spark analytics job, then failed on the first loader export write (`ClassNotFoundException: org.apache.hadoop.mapred.DirectFileOutputCommitter`, EMR's committer named by EMR's `mapred-site.xml`); the fix (P15-WO-32, with the P15-WO-33 collector fixes, `a5be899`, deployed with `human-gate-deploy-repair-a5be899.md`) changes the pipeline, so A restarts from A1 (condition C3). Spark jar restaged after the deploy (OK; same sha256 `2497e6ca…79e3`).

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes, at most $0.39; attempts 1-4 took about 13-14 minutes each. Estimate $0.25, maximum $0.45.
- [x] Server-side bounds as before (step timeout, idle auto-termination, auto-terminate).
- [x] The staged inputs are in place (checked by this run before start-execution); the three Spark runtime files are staged and checked.
- [x] Experiment A's spend so far plus attempt 5 (at most $1.60) stays inside the reserve (stop rule 1).

Approved by: Kim Ngan Tran
Date:2026-11-21
