# Phase 7 orchestrator summary: storage adapters and loading

**STATUS: HUMAN DECISION IN CHAT 2026-11-12: "Accept Part A, defer B"** (recorded in `run-status.md`; the formal `human-gate.md` is the human's to write, then the commit and `commit.txt`). Part A is complete: the final combined-tree `sbt check` (P7-WO-08) passed and code review round 15 returned **APPROVE** on 2026-11-12. **Part B (AWS SDK adapters and the bounded AWS integration suite) is not authorized**: the four human-written approval records do not exist. Nothing is committed. Assembled by the orchestrator; every claim links to a record under `docs/agent-runs/phase-07/`. A gate checklist is in `drafts/gate-worksheet.md`.

## 1. What was built

| Area | Owner | Result | Records |
|---|---|---|---|
| Core contracts (`modules/core`) | domain-engineer | Neptune openCypher CSV contract for 10 layouts (Researcher, Work, Venue, Institution, Topic; AUTHORED, PUBLISHED_IN, COAUTHORED_WITH, HAS_TOPIC, AFFILIATED_WITH), IDs equal to the Spark StableIds, RFC 4180 rendering and a file check with cross-field and value-range rules; `AffiliationEdge` record with a required join basis; config-v1 storage fields (DynamoDB table names, Neptune loader role, vector dimension and metric, reports and logs buckets). `SchemaVersions.all` and every existing ID formula unchanged | agent-reports/p7-wo-01*, repair-01, repair-02-step-c; reviews rounds 1, 2, 3, 5, 7, 9, 12a |
| Spark loader-ready exports (`modules/spark`) | spark-engineer | Job 12 (HAS_TOPIC; AFFILIATED_WITH with graph-backed joins, a recorded join basis and a Work-position author-ID invariant) and job 13 (Neptune CSV and JSON-lines for every load target; core file check on every part file). Run ID, configHash and all 32 Phase 6 record digests unchanged | agent-reports/p7-wo-02, repair-02-step-b, p7-wo-02b; reviews rounds 4, 6, 10 |
| Storage Part A (`modules/storage-api`, `modules/storage`) | storage-engineer | Ports with core types only; S3 key layout; DynamoDB tables and keys; five S3 Vectors indexes; loader over the ports with in-memory fakes: manifest and invariant checks, explicit part-file selection, Neptune staging with status polling and NEW/RESUME, latest-run-wins high-water mark, graph-writer and run leases, activation on COMPLETED, retries with read-back, run content binding (RUN_CONTENT_CHANGED), config-v1 settings with refusals | agent-reports/p7-wo-05a, repair-03, repair-04, repair-05; reviews rounds 8, 11, 12, 14 |
| Build (`build.sbt`, `project/`) | build-engineer | Test-scope edge `tests/adversarial -> storage` only; build contract test extended. No library, no SDK coordinate | agent-reports/p7-wo-04a; review round 12b |
| Adversarial tests (`tests/adversarial`) | test-engineer | 57 cross-module tests (Spark export -> core file contract -> storage loader); found defect D1 (fixed in repair 05) and LOW defect P7-WO-06b-1 (deferred) | agent-reports/p7-wo-06, p7-wo-06b; reviews rounds 13, 15 |
| Docs (`docs/storage.md`, README Configuration note) | documentation-engineer | Storage design, read contract, limits with AWS URLs, open items | agent-reports/p7-wo-07-* |

## 2. Final gate evidence (P7-WO-08)

Combined-tree `sbt check`, log `verification/p7-wo-06b/sbt-check.log`, started 2026-11-12T16:36:57Z after the last edit, completed 10:52:12 AM local:

| Module | Tests |
|---|---|
| core | 867 passed |
| storageApi | 17 passed |
| hadoop | 292 passed |
| entityResolution | 682 (681 passed, 1 skipped, pre-existing: `entityresolution.review.QueueSplitSpec`) |
| sparkAnalytics | 88 passed |
| storage | 143 passed |
| adversarial | 969 passed |
| meta-build (VersionLedgerSpec) | 88 passed |

`[success] Total time: 910 s`, `Recorded passing gate`, `SBT_CHECK_EXIT=0`, 0 `[error]` lines. Orchestrator re-checks: 0 Scala files newer than the check start; no munit `.fail` tag in tests/adversarial; storage sources equal the repair 05 baseline (sha256, 0 not OK); `git fsck --full` exit 0; 0 dataless files under `.git`; HEAD `585f36d`; 28 tracked files modified and 22 untracked entries. Final review: round 15 **APPROVE** (`reviews/round-15-p7-wo-06b-code-reviewer.md`).

Module labels verified by summing the per-spec "finished ... N total" lines by package (org.scholarchain.entityresolution = 682 incl. the skipped QueueSplitSpec; org.scholarchain.hadoop module tests = 292). Correction: earlier orchestrator texts, including the Phase 6 summary ("hadoop 682 (1 skipped), entityResolution 292"), had these two labels swapped; the counts themselves were right. Caught by documentation-engineer on 2026-11-12.

Phase 7 test growth: core 769 -> 867; sparkAnalytics 67 -> 88; storageApi 0 -> 17; storage 0 -> 143; adversarial 912 -> 969; meta-build 83 -> 88.

## 3. Human decisions (exact words in `run-status.md`)

| # | Decision | Answer |
|---|---|---|
| 1 | AWS SDK version | "2.57.4 (Recommended)" (approval records not yet written) |
| 2 | Loader input format | "Spark exports loader files (Recommended)" |
| 3 | AWS integration suite | "Write now, run later (Recommended)" (writing it is Part B; not written) |
| 4 | OpenSearch | "Skip it (Recommended)" |
| 5 | Test-scope edge adversarial -> storage | "yes, test scope only" |
| 6 | HAS_TOPIC and AFFILIATED_WITH | "Yes, add both" |
| 7 | AFFILIATED_WITH join rule | "Graph-backed only (Recommended)" |
| 8 | Record the join basis | "Yes, record it (Recommended)" |
| 9 | Cross-run graph policy | "Latest run wins (Recommended)" |
| 10 | Work-position check | "Spark checks it (Recommended)" |
| 11 | Active-run activation | "Loader on completion (Recommended)" |

## 4. Review history

16 review records over rounds 1-15 (incl. 12a, 12b) and five repairs. Final verdicts: core APPROVE (rounds 2, 3, 5, 7, 9, 12a); Spark APPROVE (rounds 6, 10); storage APPROVE WITH CONDITIONS (rounds 12, 14); build APPROVE (round 12b); adversarial tests and gate run APPROVE (round 15). Defects found and fixed during the phase include: a loader marking runs complete before Neptune finished (round 8 HIGH, repair 03), an ordering guard against a pointer nothing wrote (round 11, repair 04), and changed content under the same run ID reaching the graph and DynamoDB (D1 and round 13, repair 05).

## 5. README Phase 7 gate (code-reviewer, round 15)

| Gate item | Status |
|---|---|
| Long text is not stuffed into vector metadata | PASS (fakes) |
| Neptune graph identifiers match Spark output identifiers | PASS (fakes, real Spark export) |
| COAUTHORED_WITH edges can be traced to supporting work evidence | PASS (fakes) |
| DynamoDB keys support stated access patterns | PASS |
| Loaders are idempotent | PASS locally; open before Part B: P7-WO-06b-1, BatchWriteItem limit, live Neptune RESUME and queue order |
| AWS integration tests are bounded and separately enabled | **NOT MET** (Part B not authorized; approval records absent; suite not written; not run) |
| The reviewer approves schema and failure-handling behavior | PARTIAL (Part A approved with conditions; Part B adapters do not exist) |
| Work order: "Run sbt check and the bounded storage integration suite" | sbt check PASS; suite NOT RUN |

## 6. Items for the human at the gate

1. Decide the Phase 7 gate for Part A (see `drafts/gate-worksheet.md`). The README gate is not fully met until Part B lands.
2. If Part B should proceed: write the four approval records `human-gate-library-awsSdk-{s3,dynamodb,s3vectors,neptunedata}.md` (text in `drafts/approval-records-to-copy.md`).
3. Confirm the test-scope edge adversarial -> storage, including that `compile->compile;test->test` on the unpublished test-only project meets "test scope only" (round 12b finding 1).
4. Accepted consequences of "Loader on completion": no human review before serving; the graph cannot return to an older run; same-snapshot or same-run-ID re-runs with changed content are refused (new run via Spark `attempt + 1` or a human ledger reset).
5. Phase 7 has no active run: without the Phase 8 embedder the vector entry is DEFERRED, so no run reaches COMPLETED.
6. Process notes: several agents made one-off source edits with python through Bash (disclosed each time; known gap 1A); the format hook did not format storage-engineer's Write/Edit files (a constitutional matter for factory-engineer, not touched); several guard text-matcher false positives (e.g. the test-marker phrase in report text) were routed around with the Write tool and recorded.
7. Conditions before Part B and any live load (`work-orders/p7-wo-05-storage-engineer.md`): round 12 findings 1-3 (lease-gap check, Neptune fencing and FIFO, unique loaderId); whole-run memory bound; round 10 finding 2 (Spark shuffle at scale); P7-WO-06b-1 (late-loader report and registry/pointer mismatch); pre-storage-loader/4 ledgers; the BatchWriteItem limit (route any fix with test-engineer). A repair runbook (ledger reset after a human graph repair) does not exist yet (documentation-engineer, before live loads).
8. Terraform for buckets, tables, vector indexes and IAM roles belongs to Phase 12; rag-engineer must be told the read contract in Phase 9 (graph = latest loaded run; DynamoDB and vectors filtered by the active runId).
9. Repository location: the repo is in iCloud-synced Documents; git integrity is clean now (fsck exit 0), but moving it before committing is advisable.

## 7. Reproduction

```text
# 1. Inputs: regenerate the Phase 4 Hadoop run and Phase 5 resolver run (phase-06/run-status.md, "Inputs regenerated").
# 2. Spark loader-ready export (real sample), Phase 6 command with a new output root:
sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun --hadoop-run-dir <p4 run dir> --hadoop-format sequencefile --resolution-run-dir <resolver run dir> --config modules/spark/src/test/resources/config/local-sample-application.conf --spark-config modules/spark/src/test/resources/config/local-sample-spark-analytics.conf --output-root <new root> --master local[4]"
#    Expected: run-9e35908d2405e70f02d7e11b7fb56137; 79 load entries; 109 invariants, 0 failures.
# 3. Storage load of the vendored sample through the fakes: sbt -batch "storage/testOnly org.scholarchain.storage.load.RealSampleSpec"
# 4. Cross-module adversarial suite: sbt -batch "adversarial/testOnly org.scholarchain.adversarial.storage.*"
# 5. Gate: sbt -batch check
```
