# Phase 15 batch-task approval: Experiment B stage 2 (entity resolution on the capped ~50k input, B attempt 8)

approval: batch-task
environment: course
task-definition: scholarchain-course-entity-resolution:13
command-sha256: 6f8c0eedc6b20c2f8d93b0cde1b27bcc87bb8ece9c390ffb9a046a2108e9e743
attempt: 1
max-minutes: 45
estimated-cost-usd: 0.30
max-cost-usd: 0.60

## What this approves

One entity-resolution batch task (`stage_run.py --stage er` from `experiments/p15-b2-er-50k/manifest.json`, B attempt 8). It runs over B1's attempt-8 Hadoop run `run-fb73e366d857909a7316b4b8b876963d` (`snapshot-2026-11-25`; cluster `j-0744500PEJZB105IG3T`; 47,757 selected works; 774,173 capped candidate lines; ER input about 1.25 GB).

- Values printed by `next_record.py` at HEAD `800ad95`.
- The bound command is `[entity-resolution] --snapshot snapshot-2026-11-25 --run-id run-fb73e366d857909a7316b4b8b876963d --max-pairs 100`, plus the `--max-seconds` the script appends.
- Task definition `:13` runs image `3bdbe31`, which carries the P15-WO-43 fix: chunked UTF-8 encoding and hashing in `LargeText`. Sizing is unchanged from `:12`: 4 vCPU / 30 GB, heap 23,040 MiB, and an input limit at the 2,147,483,639-byte ceiling. B's input is about 58 % of that limit.
- `attempt: 1`: this command (with the new run ID) has not run before.
- The attempt-7 record (`:12`, command-sha256 `c62ada59…`, run `run-7a83e0da…`) started one task. That task refused with `NegativeArraySizeException` (exit 6). This record replaces it.

## My checks

- [x] Cost: the 4 vCPU / 30 GB ER task costs $0.24132/h (including public IPv4). For at most 45 minutes that is $0.181. Add at most 100 counted Claude Haiku 5.5 adjudication calls (at most about $0.37), plus logs and S3. Estimate $0.30; maximum $0.60 (= the manifest's `costBoundUsd`).
- [x] Memory: the input is about 1.25 GB, against a 2.1 GB limit and a 22.5 GiB heap. The `getBytes` overflow at 715,827,882 characters that stopped attempt 7 is fixed and tested in `3bdbe31`. An out-of-memory exit is a labelled failed run.
- [x] Gold-set firewall: B1's candidates only; no held-out ER data; no threshold change.
- [x] Running cost: the last reading was 1.79 USD. Not yet billed: B1 attempt 7 plus B2 attempt 7 (at most 1.36) and B1 attempt 8 (at most 0.76). That gives at most 3.91 before this run. Adding B2 to B4 ($5.60) gives at most 9.51 USD, below $17.50 ($25 minus the 30 % reserve).

Approved by:Kim Ngan Tran
Date:2026-11-22
