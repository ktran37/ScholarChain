# Phase 17 redeploy batch approval: load the bounded sample run (loader, attempt 2)

approval: batch-task
environment: course
task-definition: scholarchain-course-loader:16
command-sha256: 73d67629e3f0d2a3c82930308966a3ebea9ef6750299ffaf290ae1b9f37142d3
attempt: 2
max-minutes: 30
estimated-cost-usd: 0.02
max-cost-usd: 0.10

## Attempt 1 and why a second pass

Attempt 1 (`human-gate-batch-loader-p17.md`, execution `loader-a1-e338dca7…`) ran 10:18:03Z to 10:20:09Z (UTC) and ended `TaskFailed: exit code 5` (BatchMain INCOMPLETE). Each loader pass polls the Neptune bulk loads once; a later pass records them as finished and sets the active run (`docs/runbook.md` section 2.7; Experiment A needed three passes). The loader resumes: work already done is kept and skipped. This is attempt 2 with the same task definition and command; it runs only if attempt 1's summary shows no load FAILED.

## Why

The full deploy is applied (`human-gate-deploy-full-188caf2.md`; "Apply complete! Resources: 3 imported, 247 added, 0 changed, 0 destroyed"). The store is empty, so the smoke query and smoke step 4b (a graph node for the first researcher of the answer) need one loaded run. This is the Phase 14 path: one loader task over the committed Phase 7 sample, no EMR.

## What is loaded (provenance)

- Spark run `run-9e35908d2405e70f02d7e11b7fb56137`, `snapshot-2026-11-05` (rule `spark-analytics/1`, graph policy `coauthor-v1`): a real output of the local bounded sample pipeline (Phase 7, P7-WO-02b), committed as `modules/storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137/` (46 files, 2.7 MB; provenance in `fixtures/SOURCE.txt`), plus its enrichment run `run-b0a79192d40ed5333bdd078e11be8650` (2 part files). Unchanged since 2026-11-12; the ORCID input of that pipeline is the three synthetic records (`--sv orcid=SYNTHETIC`), so no real ORCID data goes to AWS.
- I uploaded both with my own credentials on 2026-11-29 (`aws s3 cp --recursive --exclude "*.crc"`, UPLOAD-1-OK and UPLOAD-2-OK) to `s3://scholarchain-course-dd22322b-graph/graph/spark/snapshot-2026-11-05/run-9e35908d2405e70f02d7e11b7fb56137/` and `s3://scholarchain-course-dd22322b-curated/curated/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/enrichment/`.
- This is laptop sample data produced by the project's pipeline, not the Phase 15 EMR runs; reports keep that distinction.

## What the task does

`scripts/run-batch-task.sh --env course --family loader --args-json '["--snapshot","snapshot-2026-11-05","--run-id","run-9e35908d2405e70f02d7e11b7fb56137"]' --max-minutes 30`: one Fargate task (`scholarchain-course-loader:16`, image `188caf2`, 2 vCPU / 16 GB ARM) runs BatchMain `loader` with `--max-seconds 1680` (appended); the batch-task state machine stops it at 30 minutes at the latest. It writes Neptune (bulk load), the DynamoDB tables and S3 Vectors (Voyage `voyage-4-lite` embeddings of the run's summaries) and, only when every entry is loaded, sets the active-run pointer. The dry run (2026-11-29T10:11Z, no AWS call) printed the task definition and command-sha256 above; the command and its sha256 equal Phase 14's attempt 6.

This must run BEFORE the image-only deploy (`human-gate-deploy-image-da9fe95.md`), which replaces the loader task definition (revision 16 would then be inactive).

## Cost

Fargate 2 vCPU / 16 GB ARM $0.12172/h plus public IPv4 $0.005/h (https://aws.amazon.com/fargate/pricing/, https://aws.amazon.com/vpc/pricing/); Phase 14's load took about 2 minutes, bound 30 minutes: at most $0.064. Voyage for a few hundred short summaries, inside the free tokens ($0.02 per million after; https://docs.voyageai.com/docs/pricing). Neptune bulk-load I/O ($0.20 per million), DynamoDB writes ($0.625 per million) and S3 requests for 2.7 MB: cents at most. Estimate $0.02; maximum accepted $0.10.

## My checks

- [x] `task-definition` and `command-sha256` above are the values the dry run printed.
- [x] I uploaded the two folders above with my own credentials before executing.
- [x] I accept loading this sample run for the smoke test and the demonstration, reported as sample data.
- [x] An exit 5 (INCOMPLETE) that waits on Neptune is not a failure; a second pass needs a new record (attempt 2).
- [x] I run the task myself with `AWS_PROFILE=scholarchain-tf` in a terminal without the exported read-only keys.

Approved by: Kim Ngan Tran
Date:2026-11-29
