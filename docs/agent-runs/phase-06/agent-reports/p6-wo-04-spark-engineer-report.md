# P6-WO-04 spark-engineer final report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. Evidence copied to `../verification/`: `p6-wo-04-spark-engineer-sbt-check.log`, `p6-wo-04-real-run1.log`, `p6-wo-04-real-run2.log`, and the run sidecars `p6-wo-04-run1-manifests/` and `p6-wo-04-run2-manifests/` (`_run-manifest.json`, `_load-manifest.json`, `_table-digests.json`, `_spark-metrics.json`).

Orchestrator checks (2026-11-11):
- Independent `sbt -batch check`, 06:22Z onwards, EXIT 0, Spark 40 tests, gate marker recorded (`../verification/p6-wo-04-orchestrator-sbt-check.log`).
- `_table-digests.json` of run1 and run2 are equal once `contentHash` is ignored (`python3 -I` comparison by the orchestrator: `True`).

---

P6-WO-04 is done: jobs 10 and 11, the load and run manifests, both entry points and the double run all work. All 40 Spark tests pass, both real-input runs exit 0, and `sbt check` passes (EXIT=0).

One thing to know: Parquet file bytes are not identical across JVMs. The data pages are the same, but parquet-mr writes each column chunk's list of encodings in an order that varies between JVMs. So the per-table `contentHash` (core `ContentHash.ofFiles`, defined over file bytes) differs between two separate runs. I kept the hash as the contract defines it and added an order-independent record digest per table, which is equal across runs and JVMs. Recommended next step: send the modules/spark diff to `code-reviewer`.

STATUS: DONE
OWNER: spark-engineer
WORK ORDER: P6-WO-04. Jobs 10 (fact-only semantic summaries) and 11 (partitioned Parquet export, load manifests), the core run manifest, local and cluster entry points, stage and shuffle metrics, the sample-config adjustment, and a real-input determinism double run. Includes the switch to `StableIds.resolverMemberMentionId` and the core `*Record` contracts, a README update and `sbt check`.

KEY DECISIONS
1. Resolver keys use the core helpers.
   - Mentions: `Keys.resolverMentionId = StableIds.resolverMemberMentionId(source, sourceRecordId, ordinal + 1)`.
   - WORK links: the member key is now `StableIds.workId(source, sourceRecordId)` (`Keys.resolverWorkMemberId`). Resolver source (`MentionIds.sourceWorkId`) shows WORK members are normalized the same way, which the domain report did not mention.
   - `sourceQualifiedIds` stays the raw record ID, as the resolver writes it (`Views.sourceQualified`).
   - Test: an OpenAlex record with an `https://openalex.org/` prefix, plus one with surrounding whitespace, stay LINKED. The old formula gives `Left` for them.
2. Every exported row is now a core contract written through `Contracts.write`.
   - Spark rows deleted: `DroppedRecord`, `WorkResolution`, `EdgeSupport`, `CollaborationStats`, `ComponentSummary`, `DistanceEstimate`, `WindowFeatures`, `TemporalChange`, `CommunityMatch`, `WindowSummary`.
   - Drops are built by `Drops(runId, snapshot)`. The Spark run ID is now computed before inputs are parsed (it depends only on the manifests and the configuration).
   - Rows the domain report lists as non-durable (`MentionState`, `RemappedPair`, aggregates) are not exported.
   - `ComponentSummaryRecord` is now computed from all labels. A non-converged window still reports, and its `algorithm.converged` flag is set.
3. Job 10: four versioned templates, all fact-only, with no LLM. Every value is a `SummaryFact` with its origin field, and every record passes the core validator; a failing one is an `INTEGRITY/SUMMARY_INVALID` drop.
   - `researcher-profile/1`, `community/1`, `collaboration-path/1`, `paper-or-topic/1` (works only).
   - Exact texts are in the README and checked in a test.
4. Job 11: explicit schemas and a checked round trip.
   - Schemas come from a `SparkType` typeclass derived from the case-class fields, with explicit instances for every nested record and enum. A plain inline derivation hit Scala 3's limit of 32 inlines; raising it would be a build change, so I did not.
   - JSON is turned into rows with `spark.read.schema(...).option("mode","FAILFAST")`.
   - Every write checks its own round trip: the record digest before writing must equal the digest after reading back, as an invariant per table.
   - Partitioning:
     - `window_label` for window-scoped tables;
     - `window_pair` for temporal tables;
     - `summary_kind` then `window_label` for summaries;
     - `drop_category` for drop records;
     - none for node tables and the AUTHORED and PUBLISHED_IN edges.
   - Writes use `ErrorIfExists`. Spark's job UUID is stripped from part names inside this run's own new directory, so names are stable.
   - PUBLISHED_IN edges are emitted as core `GraphEdge` records.
5. Load manifest: all four targets, each entry with partition columns, counts, content hashes and schema versions.
   - NEPTUNE: 5 vertex labels and 3 edge labels.
   - DYNAMODB: 9 lookup tables.
   - S3_VECTORS: semantic summaries.
   - S3: all 29 tables.
   - The reasons are in the README; storage-engineer may refine them.
6. Run manifest `_run-manifest.json`: `runId` and `provenance.runId` equal the directory name. It carries:
   - inputs with content hashes and record counts, the config hash, code, rule and template versions, windows and seeds;
   - the outputs, job counters, algorithm runs, every invariant checked and every failure, and every driver action;
   - the four disclosures:
     - threshold sensitivity;
     - unresolved and conflict rates with denominators for both tasks, taken three ways: the resolver manifest counters, the decisions read, and the graph's positions (on the minimized fixture, whose manifest has no counters, the second still supplies WORK);
     - inherited uncertainty;
     - MetricSupport per metric, naming the CALIBRATION partition of `entity-work-grouped-split/6`;
   - the known limitations you listed.
   To satisfy the `JobCounters` rule that drops cannot exceed inputs, every job that drops now records its inputs.
7. Entry points.
   - `SparkAnalyticsMain` lives in src/main, uses the same flags as `LocalRun` without `--master`, and hard-codes no master.
   - Config documents are read through the Hadoop file system, so a URI also works.
   - The jar targets Spark 3.5 on Scala 2.13; the README says so. The EMR Scala 2.12 question is not touched.
   - `LocalRun` sets `spark.sql.shuffle.partitions` from the configuration.
8. Metrics and plans.
   - Every pipeline job runs under its own Spark job group.
   - A `SparkListener` writes `_spark-metrics.json`: per group and per stage, tasks, input records and shuffle read/write bytes and records. It waits until it has seen every job end, records `complete=true`, and holds no data.
   - `_lineage/<table>.txt` holds the RDD lineage of each table.
9. Sample config (item 9).
   - Windows are now 1960-1995, 1996-2009 and 2010-2029, inclusive and not overlapping. On the sample only two researchers publish in more than one year (1995 and 1997; 2000 and 2025), and these boundaries put each of them in two consecutive windows.
   - Benchmark pairs:
     - a distance-2 pair (the sample's largest distance is 2, and every distance-2 pair joins two unmerged singleton nodes);
     - the old distance-1 pair;
     - Borriello to Chang.

REAL INPUTS, DOUBLE RUN (`local[4]`, `spark.sql.shuffle.partitions` 4)
- Command, run from the repository root with R set to it, once with X=run1 and once with X=run2:
  `sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun --hadoop-run-dir $R/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 --hadoop-format sequencefile --resolution-run-dir $R/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 --config $R/modules/spark/src/test/resources/config/local-sample-application.conf --spark-config $R/modules/spark/src/test/resources/config/local-sample-spark-analytics.conf --output-root $R/target/phase6/spark-p6-wo-04-$X --master local[4]"`
- Both exit 0, run ID `run-7a0477f66d182b620ea0bbb8ce822db3`.
- Outputs:
  - /Users/ktran/Documents/GitHub/ScholarChain1/target/phase6/spark-p6-wo-04-run1/run-7a0477f66d182b620ea0bbb8ce822db3/
  - /Users/ktran/Documents/GitHub/ScholarChain1/target/phase6/spark-p6-wo-04-run2/run-7a0477f66d182b620ea0bbb8ce822db3/
- Logs: agent scratchpad `run-wo04-run1.log` and `run-wo04-run2.log` (copied to `../verification/`).
- The earlier `spark-p6-wo-04-a` and `-b` roots came from an intermediate build and are superseded. I did not delete them.

| Result | Value |
|---|---|
| Tables | 29 |
| Selected counts | researchers 205, AUTHORED 220, coauthor edges 360, metrics 207, components 66, communities 66, cross-community edges 0, distance estimates 48, temporal changes 268, community matches 2, drop records 0 |
| Summaries | 368: 207 RESEARCHER_PROFILE, 66 COMMUNITY, 9 COLLABORATION_PATH, 86 PAPER_OR_TOPIC |
| Paths (1996-2009) | distance-2 pair FOUND at 2; ORCID pair FOUND at 1; Borriello to Chang NO_PATH; the other 6 queries ENDPOINT_NOT_IN_GRAPH |
| Temporal | one researcher spans each window pair; 2 community matches, both continued |
| Invariants | 54 checked, 0 failures |
| Driver actions | 229 bounded (126 COUNT, 103 TAKE) |
| Resolution rates | identity 123/516 unresolved, 5/516 conflict; work 3/135 unresolved, 25/135 conflict; graph positions 33/220 unresolved |

Comparison of the two runs (262 files each, same names):
- 118 files are byte-identical.
- Every table's record count and `recordDigest` are equal (29 of 29).
- `_run-manifest.json` and `_load-manifest.json` are equal once the output root and the file content hashes are masked.
- Parquet data files differ only in the footer encoding order, as above; `contentHash` matches only for the 2 empty tables.
- `_spark-metrics.json` group totals (stages, tasks, shuffle bytes and records) are equal. Stage IDs and order differ because the scheduler submits independent stages concurrently.
- `_table-digests.json` differs only in `contentHash`.
- Within one JVM (the `ExportSpec` double run), file bytes and content hashes are identical too.

FILES CREATED (all under /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/)
- src/main/scala/org/scholarchain/spark/{Export.scala, RunOutputs.scala, SparkMetrics.scala}
- src/main/scala/org/scholarchain/spark/jobs/SemanticSummariesJob.scala
- src/test/scala/org/scholarchain/spark/{ExportSpec.scala, TableDump.scala}

FILES MODIFIED (all under modules/spark/)
- src/main/scala/org/scholarchain/spark/:
  - SparkSupport.scala: `Drops`, `Keys`, `Ledger.reduceOne`
  - Inputs.scala, Pipeline.scala: job groups, read counts, run ID first
  - LocalRun.scala: now `AnalyticsRunner`, `LocalRun` and `SparkAnalyticsMain`
  - jobs/CanonicalTablesJob.scala, jobs/CoauthorGraphJob.scala, jobs/CollaborationStatsJob.scala, jobs/ComponentsJob.scala, jobs/SampledBfs.scala, jobs/TemporalJob.scala: core records
- src/test/scala/org/scholarchain/spark/:
  - InputFixture.scala: resolver keys via the core helpers, `openalexWork`, title text restored to "Fixture work"
  - GraphFixturesSpec.scala, AnalyticsFixturesSpec.scala: run ID masked in determinism snapshots
  - InputsSpec.scala: new windows
  - MinimizedFixtureTool.scala
- src/test/resources/config/local-sample-application.conf and local-sample-spark-analytics.conf: windows and benchmark pairs
- README.md
- Nothing outside modules/spark/**. The `build.sbt`, `project/`, modules/core, docs/ and scripts/ changes in git status belong to other agents.

COMMANDS RUN
- `sbt -batch sparkAnalytics/compile`: several fix rounds, then exit 0. The fixes were the inline-depth limit, which led to the typeclass rewrite, and test-call updates.
- `sbt -batch "sparkAnalytics/testOnly …ExportSpec"`: several rounds, then 6/6. Real defects found and fixed along the way:
  - an empty table cannot be read back;
  - the `kind` partition column collided with a record field (renamed `summary_kind`);
  - the minimized resolver manifest has no counters (decision-based rates added);
  - Spark writes both `-c000` and `.c000` part names.
  Wrong expectations on my side: an invariant count, and fixture title text broken by my earlier class rename.
- `sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/test`: exit 0, 40/40.
- The two LocalRun commands above: exit 0 each. The earlier `-a` and `-b` runs also exited 0 and are superseded.
- `sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.TableDump …"`: twice, exit 0 (path evidence and summaries read back).
- `python3 -I` read-only scripts (scratchpad): window and pair selection, run comparison, footer byte diff, manifest masking. All exit 0.
- `sbt -batch check`: EXIT=0.

TEST RESULTS
`sbt -batch check` on tree HEAD 3321533f1be6d77ea619df1e6882357c5c7ab836 plus the uncommitted Phase 6 working tree. Started 2026-11-11T06:16:02Z, finished 06:22:32Z, EXIT=0. Raw log: agent scratchpad `sbt-check-wo04.log` (copied to `../verification/p6-wo-04-spark-engineer-sbt-check.log`). Tail:
```
[info] Passed: Total 765, Failed 0, Errors 0, Passed 765
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 40, Failed 0, Errors 0, Passed 40
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[success] Total time: 384 s (0:06:24.0), completed Nov 11, 2026, 12:22:31 AM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
The 40 are the Spark module. No modules/spark source is newer than the log.

The new ExportSpec cases:
- the normalized record ID case;
- schema against JSON keys;
- a Parquet round trip of every table back into the same records, plus partition directories and part names;
- summaries with exact expected texts;
- end to end on the minimized real copy, run twice: both manifests valid, all four targets, recomputed content hashes, identical outputs and digests, a metrics sidecar with every job group, and an existing directory refused;
- strict cluster flags.

All P6-WO-02 and 03 tests still pass.

VALIDATION RESULTS
- Every exported record is checked by `Contracts.write` when written, and every table passes its Parquet round-trip invariant.
- Both manifests validate with `Contracts.read`: four targets present, failures matching the checks, driver actions within `driverRowLimit`, both tasks' rates present.
- On the real run: 54 invariants checked, 0 failures, 0 drop records.
- The SparkSchema derivation's field names and order equal the JSON keys (tested).

ASSUMPTIONS
1. Footer-only byte differences across JVMs are a legitimate difference. Logical identity is shown by record counts and `recordDigest` (msum-v1, a checksum, not a cryptographic commitment).
2. Load-target mapping is my proposal; storage-engineer may refine it.
3. `ResearcherMetrics.bridgeScore` is the participation coefficient (unchanged from P6-WO-03).
4. The non-overlapping windows suit the sample. The overlapping-window limitation is still stated generally.
5. Sidecars (`_table-digests.json`, `_spark-metrics.json`, `_lineage/`) are not core contracts.

RISKS
1. No hook or permission block in this order. The P6-WO-02 block 1b question is still open for you.
2. `contentHash` is not reproducible across JVMs; Phase 7 consumers comparing runs should use `recordDigest`. A core field for it would be a domain-engineer change; I am not requesting one now.
3. The only distance-2 benchmark pairs on the sample join unmerged singleton nodes.
4. Template wording says "1 joint publications" for a count of one. Fixing it needs `collaboration-path/2`.
5. Scale is unverified (local only). The EMR run is not done.

MANUAL ACTION REQUIRED: none. The open question on P6-WO-02 block 1b still stands.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: none. The bounded EMR Spark run is still NOT RUN, deferred.

NEXT GATE: `code-reviewer` verdict on the full Phase 6 modules/spark diff (Spark tests, sample run, output invariants); then P6-WO-07 (test-engineer) and P6-WO-09.
