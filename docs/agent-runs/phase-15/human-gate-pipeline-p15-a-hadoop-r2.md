# Phase 15 pipeline approval: Experiment A attempt 2, stage 1 (Hadoop step, fixed capacity)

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

The Hadoop step of Experiment A, attempt 2 (`experiments/p15-a1-hadoop-10k-r2/manifest.json`, `--attempt 2`), on the staged prefix `dblp-2026-11-01-head-496732.xml` (sha256 `8fbededa…c61280`, 4,446,033 bytes), snapshot `snapshot-2026-11-20`. Same bounds as attempt 1 (`human-gate-pipeline-p15-a-hadoop.md`).

Why attempt 2: A2 attempt 1 failed at start (ER task exit 4, embedding model and provider disagreed); the fix P15-WO-21a (`374e269`) changed the ER task definition, so A restarts from A1 (`experiments/README.md` "Retry procedure"; human decision "Yes, fix and restart"; review condition C3 accepted).

## My checks

- [x] Cost: one EMR execution of at most 2 x m6g.xlarge for at most 60 minutes, at most $0.39; attempt 1 took about 13.5 minutes. Estimate $0.25, maximum $0.45.
- [x] Server-side bounds as in attempt 1 (step timeout, idle auto-termination, auto-terminate).
- [x] The staged inputs from attempt 1 are still in place (attempt 1 recorded their SHA-256 checksums; this run reads them again before start-execution).
- [x] Experiment A's total now: attempt 1 (A1 about $0.40, A2 about $0.01) plus the attempt-2 chain (at most 0.45 + 0.45 + 0.45 + 0.25): at most about $2.05, above the $1.60 planned for A; the budget plan's reserve covers it (S $2.01 + today's ledger well under $25 minus the reserve).

Approved by: Kim Ngan Tran
Date:2026-11-21
