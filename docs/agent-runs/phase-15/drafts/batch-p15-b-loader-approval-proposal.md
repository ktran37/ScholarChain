# Phase 15 batch-task approval: Experiment B stage 4 (loader on the ~50k graph, B attempt 8)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:13
command-sha256: 0be4840eed879781cf7c88b90075aeeec25b4fac16e84eaddb06f81d525df8fe
attempt: 1
max-minutes: 45
estimated-cost-usd: 1.00
max-cost-usd: 4.01

## What this approves

One loader batch task (`stage_run.py --stage loader` from `experiments/p15-b4-loader-50k/manifest.json`, B attempt 8) over B3's Spark run `run-6754312695924b7e3721448d02a21ed1` (`snapshot-2026-11-25`; cluster `j-01483212Y15PT5XRTHL0`). It does a Neptune bulk load, DynamoDB writes and S3 Vectors puts.

- Values printed by `next_record.py` at HEAD `bc93ac0`.
- The bound command is `[loader] --snapshot snapshot-2026-11-25 --run-id run-6754312695924b7e3721448d02a21ed1 --max-vectors 8397 --vector-cap 8397`, plus the `--max-seconds` the script appends.
- Task definition `:13` (image `3bdbe31`; 2 vCPU / 16 GB ARM since P15-WO-39a).
- `attempt: 1`: the first loader execution for B (no earlier B attempt reached stage 4).
- Vector ledger as printed: 1,603 of 10,000 already counted. This loader's `--vector-cap` is 8,397 (B's share), and `--max-vectors` 8,397 per pass.
- B3 produced 164,071 semantic summaries, so the load completes with a deterministic subset of 8,397 and records the 155,674 withheld by the cap (P15-WO-15/18).
- The B3 graph to load: Researcher 86,395, Work 47,757, AUTHORED 120,440, COAUTHORED_WITH 280,150, PUBLISHED_IN 28,066, edge-support 368,768, and the per-researcher DynamoDB tables (86,575 rows each).
- Known from A4: a start-up read of the Voyage key failed once (exit 4, nothing written). The loader can also end PARTIAL while Neptune loads are still pending. Either outcome is a labelled stage result. A resume pass needs an added retry manifest (experiment-engineer, under stage_run's retry rule) and new records, as A4-r5-r1 and A4-r5-r2 did. That is not a B restart.

## My checks

- [x] Cost: the maximum is $4.01 (= the manifest's `costBoundUsd`). It is made up of:
  - the loader task for at most 45 minutes at $0.12672/h ($0.095);
  - Neptune bulk-load I/O, provisional at $3.00 (A's raw output records no Neptune I/O count, so I read the bill afterwards);
  - Voyage voyage-4-lite for at most 8,397 texts (at most $0.344);
  - DynamoDB on-demand writes, at most about 431,000 items ($0.539);
  - S3 Vectors ($0.01) and S3 requests and logs ($0.02).

  Estimate $1.00: the Neptune I/O is the uncertain part.
- [x] Vectors: at most 8,397 written. The 10,000 cap holds: 1,603 + 8,397 = 10,000 after this run, and no later vector work is planned.
- [x] Running cost: the last reading was 1.79 USD. Not yet billed: B1 attempts 7 and 8, B2 attempts 7 and 8, and B3, at most 3.71 together. That gives at most 5.50 before this run. Adding B4 ($4.01) gives at most 9.51 USD, below $17.50 ($25 minus the 30 % reserve).
- [x] B is one experiment: there has been no change outside `docs/agent-runs/` and no apply since B1's git-sha `431a1a1`.

Approved by:Kim Ngan Tran
Date:2026-11-22
