# Phase 15 batch-task approval: Experiment B stage 2 (entity resolution on the capped ~50k input)

approval: batch-task
environment: course
task-definition: scholarchain-course-entity-resolution:12
command-sha256: c62ada590dc2b7158b4d47c8246c74114788a1413c58e2114d89c29a7df7d49a
attempt: 1
max-minutes: 45
estimated-cost-usd: 0.30
max-cost-usd: 0.60

## What this approves

One entity-resolution batch task (`stage_run.py --stage er` from `experiments/p15-b2-er-50k/manifest.json`, B attempt 7) over B1's Hadoop run `run-7a83e0dad331461d1d7c784e9f91b3b4` (`snapshot-2026-11-25`; 47,757 selected works, 774,173 capped candidate lines, ER input about 1.25 GB). Values printed by `next_record.py` at HEAD `b69537d`. The bound command is `[entity-resolution] --snapshot snapshot-2026-11-25 --run-id run-7a83e0dad331461d1d7c784e9f91b3b4 --max-pairs 100` (plus the appended `--max-seconds`). Task definition `:12` (image `a64c4ac`; 4 vCPU / 30 GB since P15-WO-39; heap 23,040 MiB, input limit the 2,147,483,639-byte ceiling, B's input about 58 % of it). `attempt: 1`: the first ER execution of this command.

## My checks

- [x] Cost: the 4 vCPU / 30 GB ER task at $0.24132/h (incl. public IPv4) for at most 45 minutes ($0.181) plus at most 100 counted Claude Haiku 5.5 adjudication calls (at most about $0.37) plus logs and S3. Estimate $0.30; maximum $0.60 (= the manifest's `costBoundUsd`).
- [x] Memory: input about 1.25 GB against a 2.1 GB limit and a 22.5 GiB heap; an out-of-memory exit is a labelled failed run.
- [x] Gold-set firewall: B1's candidates only; no held-out ER data; no threshold change.
- [x] The Fargate vCPU quota for a 4-vCPU task was not checked in advance; a refusal at task start is a labelled failed run with no work done.

Approved by:Kim Ngan Tran
Date:2026-11-22
