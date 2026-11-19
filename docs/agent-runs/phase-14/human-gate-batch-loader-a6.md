# Phase 14 batch approval: load the bounded sample run (loader, attempt 6)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:3
command-sha256: 73d67629e3f0d2a3c82930308966a3ebea9ef6750299ffaf290ae1b9f37142d3
attempt: 6
max-minutes: 30
estimated-cost-usd: 0.05
max-cost-usd: 1

## Attempt 1 and the change before attempt 2

Attempt 1 (`human-gate-batch-loader-a1.md`, execution `loader-a1-5f02ce55…`) ran 05:56:44Z-06:24:48Z and ended `TIMEOUT` (exit 7, `--max-seconds 1680` passed). Its summary counters: `portNeptuneLoadsSubmitted 2`, `portItemsWritten 2048`, `portObjectsCreated 94`, `portVectorsPut 0`. The task log shows almost every Voyage `EMBED_DOCUMENT` call refused with HTTP 429 (rate limited; three HTTP attempts per call, one input per request), so no vector was written and the run could not complete. Voyage applies very low rate limits to an account without a payment method. Before this attempt I added a payment method in the Voyage dashboard. The loader resumes: work already done is kept and skipped.

## Attempt 2

Attempt 2 (`human-gate-batch-loader-a2.md`, execution `loader-a2-4c709f5b…`) started 06:30:17Z and was `REFUSED` (exit 6) after 14 s with nothing written: `LOAD_IN_PROGRESS_ELSEWHERE at RunLedger run-9e35908d2405e70f02d7e11b7fb56137`, the run lease was still held by attempt 1's loader until epoch second 1795070217 (2026-11-19T06:36:57Z; the loader's default lease is 900 s, `LoadModel.scala:460`). Attempt 3 (`human-gate-batch-loader-a3.md`, execution `loader-a3-2401c05a…`) was started at 06:34:22Z, before that expiry, and ended the same way (exit 6, REFUSED, summary at 06:35:09Z with the same detail: `LOAD_IN_PROGRESS_ELSEWHERE`, lease held by `batch-loader-31618c36…` until epoch second 1795070217; a refused run writes nothing). Attempt 4 starts after 06:37Z, so the lease has expired and the run resumes.

## Attempt 4 and the change before attempt 5

Attempt 4 (`human-gate-batch-loader-a4.md`, execution `loader-a4-b0861718…`) started 06:38Z and ended 06:50:34Z `INCOMPLETE` (exit 5). Summary counters: 79 entries; 11 `ALREADY_LOADED`, 10 `LOADED`, 1 `FAILED`, 57 `NOT_SELECTED`; `portItemsWritten 37`, `portVectorsPut 0`, 1 rejection object. Voyage calls in the run window: 224 HTTP 200, 871 HTTP 429. The one failed entry is the vector (S3 Vectors) entry: Voyage still throttled most embedding calls, at about the free-tier token rate, so the paid limits were not yet in effect. Before attempt 5 I checked the Voyage dashboard: the rate limits for my account are now increased (paid tier). The loader retries only the failed entry.

## Attempt 5 and the fix before attempt 6

Attempt 5 (`human-gate-batch-loader-a5.md`, execution `loader-a5-ff693c7e…`) ran 07:06-07:09Z and ended `INCOMPLETE` (exit 5): Voyage 49 of 49 calls HTTP 200, but every semantic summary was rejected with `TEXT_STORE_FAILED` "s3.PutObject: AccessDenied (HTTP 403)": the loader task role could not write `semantic-context/` in the rag bucket. Fix P14-WO-01 (commit `5e0242b`, reviewed, `scripts/check.sh` passed) was applied under `human-gate-deploy-fix-0f7a9e8.md` (apply complete 2026-11-19 about 08:00Z; image `0f7a9e8`). The loader task definition is now revision 3 (`scholarchain-course-loader:3`, image `0f7a9e8`; the dry run prints it); the command and its sha256 are unchanged. Attempt 5's lease expires by about 07:24Z at the latest, well before this attempt.

## Why

The full deploy (`human-gate-deploy-full-8758b71.md`) is applied and the API is healthy and ready, but the smoke query abstained: "no active run pointer: no run has completed loading". The Phase 14 gate needs an evidence-backed answer "using bounded fixtures or loaded sample data". This loads one bounded sample run so the active-run pointer is set.

## What is loaded (provenance)

- Spark run `run-9e35908d2405e70f02d7e11b7fb56137`, `snapshot-2026-11-05` (rule `spark-analytics/1`, graph policy `coauthor-v1`, 109 invariants, 0 failures): a real output of the local bounded sample pipeline (Phase 7, P7-WO-02b, spark-engineer), committed byte-for-byte as the storage contract-test fixture `modules/storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137/` (provenance in `fixtures/SOURCE.txt`; about 2.7 MB).
- Its author-enrichment input, Hadoop run `run-b0a79192d40ed5333bdd078e11be8650` (`fixtures/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/enrichment/`, two part files), which the loader checks by hash for the AFFILIATED_WITH edges.
- I upload both with my own credentials before this task runs (no `.crc` files):
  - to `s3://scholarchain-course-dd22322b-graph/graph/spark/snapshot-2026-11-05/run-9e35908d2405e70f02d7e11b7fb56137/`
  - to `s3://scholarchain-course-dd22322b-curated/curated/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/enrichment/`
- This is sample data produced on a laptop by the project's pipeline, not the Phase 15 EMR pipeline on real DBLP at the approved scales; reports must keep that distinction (professor's rule: fixture, local and AWS-real results kept apart).

## What the task does

`scripts/run-batch-task.sh --env course --family loader --args-json '["--snapshot","snapshot-2026-11-05","--run-id","run-9e35908d2405e70f02d7e11b7fb56137"]' --max-minutes 30`: one Fargate task (`scholarchain-course-loader:2`, image `8758b71`, 0.5 vCPU, 2 GB, ARM) runs BatchMain `loader` with `--max-seconds 1680`; the batch-task state machine stops it at 30 minutes at the latest. It writes Neptune (bulk load), the DynamoDB tables and S3 Vectors (Voyage `voyage-4-lite` embeddings of the run's summaries, called synchronously by the loader) and, only when every entry is loaded, sets the active-run pointer. Phase 15 runs must use a snapshot later than `snapshot-2026-11-05` to replace it (run order).

## Cost

Fargate about $0.023/hour for at most 30 minutes; Voyage embeddings of a few hundred short summaries, well under $0.01; Neptune bulk-load I/O, DynamoDB on-demand writes and S3 requests for a 2.7 MB run, cents at most. Estimate $0.05; maximum accepted $1. The stack itself keeps costing about $0.14/hour (deploy records).

## My checks

- [x] `task-definition` and `command-sha256` above are the values the dry run printed.
- [x] I uploaded the two folders above with my own credentials before executing.
- [x] I accept loading this sample run for the Phase 14 smoke test and will report it as sample data, not as the Phase 15 result.
- [x] I run the task myself with my own credentials (`AWS_PROFILE=scholarchain-tf`).

Approved by: Kim Ngan Tran
Date: 2026-11-19
