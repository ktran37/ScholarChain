# Phase 15 pipeline approval: Experiment A attempt 3, stage 1 (Hadoop step, fixed capacity)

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

The Hadoop step of Experiment A, attempt 3 (`experiments/p15-a1-hadoop-10k-r3/manifest.json`, `--attempt 3`), on the staged prefix `dblp-2026-11-01-head-496732.xml` (sha256 `8fbededa…c61280`, 4,446,033 bytes), snapshot `snapshot-2026-11-20`. Same bounds as attempts 1 and 2.

Why attempt 3: A3-r2 (Spark) failed because EMR 7.12's Spark is Scala 2.12 and our jar needs 2.13; the fix (P15-WO-24/24a/25, `e11f9a9`, deployed with `human-gate-deploy-repair-e11f9a9.md`) changed the Spark step and the stage checks, so A restarts from A1 (review condition C3, accepted; human decision "Fix Spark today").

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes, at most $0.39; attempts 1 and 2 took about 14 minutes each. Estimate $0.25, maximum $0.45.
- [x] Server-side bounds as before (step timeout, idle auto-termination, auto-terminate).
- [x] The staged inputs are in place (checked by this run before start-execution); the three Spark runtime files are staged and checked (step 3a).
- [x] Experiment A's total: attempts 1 and 2 so far (about $0.95: A1 x2, A2 x2, A3-r2 about $0.10) plus the attempt-3 chain (at most 0.45 + 0.45 + 0.45 + 0.25): at most about $2.55, above the $1.60 planned; the reserve covers it (stop rule 1).

Approved by: Kim Ngan Tran
Date:2026-11-21
