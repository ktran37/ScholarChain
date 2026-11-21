# Phase 15 batch-task approval: Experiment A attempt 5, stage 4 retry (loader, r5-r1)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:10
command-sha256: b3dff74a6c40e24c5550d899f7da654836f40f1681a26f55b65d6f20d25396ed
attempt: 2
max-minutes: 30
estimated-cost-usd: 0.10
max-cost-usd: 0.25

## What this approves

One loader batch task (`stage_run.py --stage loader` from `experiments/p15-a4-loader-10k-r5-r1/manifest.json`) over A3-r5's Spark run `run-f0ef773361c316dad065439b2b9875f1` (`snapshot-2026-11-20`): the same bound command as A4-r5 (`[loader] --snapshot snapshot-2026-11-20 --run-id run-f0ef773361c316dad065439b2b9875f1 --max-vectors 1000 --vector-cap 1000`, plus the appended `--max-seconds`; same command-sha256). Values printed by `next_record.py` at HEAD `b605024`. `attempt: 2`: the second loader execution of this command (A4-r5 was attempt 1 and exited 4 at start-up, nothing written).

- Why a retry: A4-r5's loader could not read the Voyage key at start-up (exit 4, DEPENDENCY, `SdkClientException`; counters {}). P15-WO-34 (infra-engineer): LIKELY INTERMITTENT, no configuration difference, no fix needed for a retry. I chose the `r5-r1` retry form knowingly (it departs from the documented canonical-ID retry rule; noted for the final report).
- Vector ledger as printed: 603 of 10,000 already counted outside this Spark run; `--vector-cap` 1000, pinned by the earlier pass of the same Spark run; total stays 1,603 (the failed pass already counts 1,000).

## My checks

- [x] Cost: the loader task for at most 30 minutes, Neptune bulk-load I/O and DynamoDB writes for this run, Voyage voyage-4-lite for at most 1,000 summaries. Estimate $0.10; maximum $0.25.
- [x] If this retry also fails at start-up, A stops here and I decide between hardening plus a full restart and reporting A without its loader stage.

Approved by: Kim Ngan Tran
Date:2026-11-21
