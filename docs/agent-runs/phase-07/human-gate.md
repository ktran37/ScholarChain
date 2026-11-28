# Phase 7 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-12

## Decision
- [x] ACCEPT WITH CONDITIONS (Part A). Part B deferred.

## Scope accepted (Part A)
- Core: Neptune openCypher CSV contract (10 layouts), AffiliationEdge with a required join basis, config-v1 storage fields.
- Spark: job 12 (HAS_TOPIC; graph-backed AFFILIATED_WITH with join basis and Work-position invariant) and job 13 (Neptune CSV and JSON-lines exports). Phase 6 run ID and record digests unchanged.
- Storage Part A: storage-api ports, S3 layout, DynamoDB tables, five S3 Vectors indexes, loader over in-memory fakes.
- Build: test-scope edge tests/adversarial -> storage.
- Tests: 57 cross-module adversarial tests. Docs: docs/storage.md.
- Gate evidence: combined-tree sbt check passed (verification/p7-wo-06b/sbt-check.log, SBT_CHECK_EXIT=0); code review round 15 APPROVE.

## Confirmations
- [x] Phase 7 authorized in chat on 2026-11-12 (no human-gate-authorize.md); I confirm it.
- [x] My 11 decisions in run-status.md are as I meant them.
- [x] Test-scope edge tests/adversarial -> storage approved; `compile->compile;test->test` on the unpublished, test-only project meets "test scope only".
- [x] "Loader on completion" and "Latest run wins": I accept no human review before a run is served, no rollback of the graph to an older run, and refusal of changed content under the same run ID (re-run with Spark attempt + 1 or a human ledger reset).
- [x] Phase 7 ends with no active run: vectors stay DEFERRED until the Phase 8 embedder.

## Deferred
- Part B: AWS SDK adapters and the bounded AWS integration suite (not written, not run). Starts only after I write the four records human-gate-library-awsSdk-{s3,dynamodb,s3vectors,neptunedata}.md. README gate item "AWS integration tests are bounded and separately enabled" stays NOT MET until then.

## Conditions
1. Part B must close the conditions in work-orders/p7-wo-05-storage-engineer.md ("Conditions before Part B and any live load") before any live load.
2. A repair runbook (ledger reset after a human graph repair; pre-storage-loader/4 ledgers) must exist before any live load.
3. Phase 9: rag-engineer is told the read contract (graph = latest loaded run; DynamoDB and vectors filtered by the active runId).
4. Full-scale runs need the memory and shuffle fixes first (loader whole-run memory; Spark job-12 author-position shuffle).

## Decisions on process findings
- One-off source edits made with python through Bash by several agents (disclosed): accepted; known gap 1A noted.
- Format hook did not format storage-engineer's Write/Edit files: noted for factory-engineer; no change in this phase.
- Optional build-fence hardening (review round 12b findings 2-4): deferred.

## Accepted residual risks
Storage behaviour is proven only against in-memory fakes (live Neptune RESUME and queue order, DynamoDB conditions and S3 Vectors unverified until Part B); the loader holds a whole run in memory; the sample is small, as in Phase 6.

Accepted commit: `6ca2361` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
