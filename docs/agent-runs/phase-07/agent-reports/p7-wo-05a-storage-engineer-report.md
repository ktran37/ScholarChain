# P7-WO-05 Part A storage-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Evidence copied from `modules/storage/target/p7-wo-05a/` to `verification/p7-wo-05a/` (30 files).
- `sbt-check.log`: 0 lines starting `[error]`; `[success] Total time: 873 s ... 3:02:43 AM`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started` (08:48:07Z; last storage edit 02:47:43 local).
- Mutation logs: storage-api R1 Failed 1/13; storage R1 32/67, R2 5/67, R3 6/67, R4 5/67, R5 1/68, matching the report.
- Vendored test fixtures `modules/storage/src/test/resources/fixtures/`: 2.7 MB.
- The DynamoDB Constraints and TTL values marked UNVERIFIED-HERE are confirmed in `verification/p7-wo-00-service-limits.md` addendum 3.
- Orchestrator note for the human (not routed; constitutional): the agent reports the PostToolUse format hook did not format its Write/Edit files (scalafmtCheck failed on 9 files until it ran scalafmt through sbt).
- Agent-disclosed stray read-only file `/tmp/claude-src.sha` outside the repository (a checksum list); left in place.

```text
STATUS: PARTIAL
OWNER: storage-engineer
WORK ORDER: P7-WO-05 Part A plus the "Additions from reviews" items doable without the AWS SDK: storage-api ports with core types only; S3, DynamoDB and vector-index schemas; a loader over the ports (manifests, invariant refusal, selection by target and format, explicit part-file lists, strict UTF-8 core file check, duplicate :ID across files, AFFILIATED_WITH cross-file re-check including the Work position, Neptune requests, batching, bounded retry, rejected records with provenance); in-memory fakes; contract tests including a real-sample load. Only modules/storage-api/** and modules/storage/**. Part B (SDK adapters, AWS integration suite) not authorized and not started.

FILES CREATED:
- modules/storage-api/src/main/scala/org/scholarchain/storage/api/: StorageError.scala, ServiceLimits.scala, ObjectStore.scala, KeyValueStore.scala, Graph.scala, VectorIndex.scala, schema/S3Layout.scala, schema/Tables.scala, schema/VectorIndexes.scala
- modules/storage-api/src/test/scala/org/scholarchain/storage/api/StorageApiSpec.scala (13 tests)
- modules/storage/src/main/scala/org/scholarchain/storage/load/: Retry.scala, LoadModel.scala, RunFiles.scala, ManifestReader.scala, LoaderItems.scala, TableWriter.scala, NeptuneLoad.scala, VectorLoad.scala, CuratedEnrichment.scala, RunLedger.scala, RunLoader.scala
- modules/storage/src/test/scala/org/scholarchain/storage/fake/: InMemoryObjectStore.scala, InMemoryKeyValueStore.scala, InMemoryVectorIndex.scala (also RecordingGraphBulkLoader, InMemoryGraphQuery)
- modules/storage/src/test/scala/org/scholarchain/storage/load/: TestKit.scala, RealSampleSpec.scala (12), RefusalSpec.scala (21), DynamoLoadSpec.scala (11), VectorLoadSpec.scala (11), PortContractSpec.scala (9), SerializationSpec.scala (4)
- modules/storage/src/test/resources/fixtures/SOURCE.txt (provenance and sha256 of every fixture)
- modules/storage/src/test/resources/fixtures/p7-wo-02-r2/run-9e35908d2405e70f02d7e11b7fb56137/ (46 files: both manifests, 22 part files, 22 _SUCCESS; 2.7 MB)
- modules/storage/src/test/resources/fixtures/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/enrichment/ (2 SequenceFile parts)
- Evidence (gitignored): modules/storage/target/p7-wo-05a/

FILES MODIFIED: none outside the new files (.gitkeep files stay; no build file, project/, or docs/agent-runs/** touched).

COMMANDS RUN:
- sbt -batch storageApi/compile, storage/compile: exit 0 (no warnings)
- sbt -batch "storage/testOnly ...RealSampleSpec": exit 0 (11/11)
- sbt -batch storageApi/test storage/test: exit 1 twice, fixed (a real bug: S3Layout double-encoded summary IDs `sum-v1%253A`, fixed in semanticContext and loadRejections; a test fixture WorkRecord lacked its `doi`); then exit 0
- sbt scalafmtCheck: exit 1, 9 files unformatted (format hook did not format Write/Edit files); sbt scalafmt then scalafmtCheck: exit 0
- cp -p of the real sample into test resources, shasum -a 256 -c: 46/46 OK (Bash byte copy of data fixtures, not source)
- Mutation rounds R1-R5: SBT_EXIT=1 each; reverts with Edit, checked with shasum -c, SHA_CHECK_EXIT=0
- Final storageApi and storage scalafmtCheck plus tests: exit 0 (13 and 68 passed)
- sbt -batch check, background (started 2026-11-12T08:48:07Z): SBT_CHECK_EXIT=0
- Read-only grep, jq, ls, du, find, git status

TEST RESULTS:
sbt-check.log: 1434 lines, 0 [error]; no storage Scala file newer than sbt-check.started; sources equal baseline-3.sha256.
    [info] Passed: Total 829, Failed 0, Errors 0, Passed 829
    [info] Passed: Total 13, Failed 0, Errors 0, Passed 13
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 68, Failed 0, Errors 0, Passed 68
    [info] Passed: Total 86, Failed 0, Errors 0, Passed 86
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 873 s (0:14:33.0), completed Nov 12, 2026, 3:02:43 AM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
storageApi 0 -> 13, storage 0 -> 68; other counts unchanged.
Mutations: R1 storage-api 1/13, storage 32/67 (M1 markers counted as data; M7 different existing item overwritten; M8 long-text rule off; M14 permanent errors retried). R2 5/67 (M2 invariantFailures unchecked; M3 per-table duplicate :ID off; M6 support count check off, hardened with `sup.isEmpty`; M10 identical items rewritten). R3 6/67 (M4 MENTION_MAPPING :START_ID off; M5 position externalIds off; M11 userProvidedEdgeIds FALSE; M12 non-part files accepted; M16 content hash not verified). R4 5/67 (M13 HAS_TOPIC key from a copied rule; M17 Neptune-ID / DynamoDB-key equality off; M9 different duplicate vector folded; M15 COMPLETED ledger step accepts another hash). R5 1/68 (curated-copy verification skipped). R3 revert proven byte-exact against baseline 1 (one deliberate hardening edit briefly undone and reapplied).

VALIDATION RESULTS:
- scalafmtCheck passes for all four storage source sets. storage-api imports only java.* and org.scholarchain.core.*; no AWS, Spark, Hadoop or new library; rag still sees only storageApi.
- No endpoint, bucket, table, index or role literal in main sources (core StorageConfig, S3VectorsConfig, ApplicationConfig, or LoadSettings from the composition root; test names "test-*").
- Real sample run-9e35908d...: 79 entries; 22 selected by target and format; 57 NOT_SELECTED (PARQUET, S3). Each selected entry read 1 part file, leaving out 3 markers. 9 Neptune layouts staged at graph/neptune-load/<run>/{nodes,relationships}/ (part-00000.csv only); 2 requests, relationships depends on load-0001. DynamoDB 10 tables, items equal recordCount (1,946): researcher-metrics 207, researcher-resolution 205, researcher-uncertainty 207, component-membership 207, community-membership 207, bridges 207, coreness 207, path-evidence 9, edge-support 370, work-topic-links 120. Vectors 368 (207 / 66 / 86 / 9 / 0 across the five indexes) plus 368 semantic-context objects. HAS_TOPIC :IDs equal work-topic-links keys (120). Each of 360 COAUTHORED_WITH edges has exactly jointPublicationCount edge-support items. Second load: 0 mutations. Variant with only the 23 CANONICAL_ID rows: COMPLETED, then ALREADY_LOADED with 0 mutations; curated enrichment copy sha256:38221ffe0b72f9e1227559a787b230791c8e505bb4a15f388aa2473c6ea89ffa equals run input "hadoop-enrichment".

README REPORT FIELDS:
- Schemas (S3; buckets from config-v1 StorageConfig): raw/<source>/<sourceVersion>/<path> (rawBucket); curated/hadoop/<snapshot>/<hadoopRun>/<table>/<part> (curatedBucket; keeps the enrichment export, round 4 finding 5); graph/spark/<snapshot>/<sparkRun>/<run-relative path> and graph/neptune-load/<run>/<nodes|relationships>/<layout>/<file> (graphBucket); semantic-context/<indexId>/<run>/<summaryId>.json (ragBucket); reports/load-rejections/<run>/<target>/<name>.<format>.<sha16>.jsonl, reports/load-reports/<run>/load-report.json, logs/<component>/<run>/<name> (curatedBucket; config-v1 has no reports or logs bucket). Key segments percent-encoded outside [A-Za-z0-9._=-]; every key carries a snapshot or source version and a run ID.
- Keys (DynamoDB): RunLedger runId/step, no TTL, IfAbsent then IfVersion(version+1), COMPLETED terminal; EntityLinkCache sourceRef/policyVersion, TTL expiresAt, IfAbsentOrEqual(contentHash); QuerySession sessionId/queryId, TTL expiresAt, IfAbsent; EvidenceBundle bundleId, no TTL, IfAbsentOrEqual; ArtifactRegistry artifactType/artifactId, no TTL, records IfAbsentOrEqual, active pointer IfVersion; Spark loader tables partition key below, sort key runKey, no TTL, BatchGet then write absent items only, a different existing item rejected, never overwritten. Loader partition keys: researcherId (researcher-metrics, -resolution, -uncertainty, component-membership, community-membership, bridges, coreness); pathId (path-evidence); edgeId (edge-support, affiliation-edges = AFFILIATED_WITH :ID, work-topic-links = StableIds.hasTopicEdgeId = HAS_TOPIC :ID). runKey <run>, <run>#<window> or <run>#<workId>. ResearcherMetricCache not defined (researcher-metrics answers with one GetItem).
- Indexes (VectorIndexes.definitions(dimension, COSINE)): researcher-profile-v1 RESEARCHER_PROFILE; collaboration-community-v1 COMMUNITY; paper-abstract-v1 PAPER_OR_TOPIC with a work subject; collaboration-path-v1 COLLABORATION_PATH; topic-institution-summary-v1 PAPER_OR_TOPIC with a topic subject (none in the sample; core has no institution summary kind). Vector key <run>/<summaryId>. Dimension a parameter (1..4096); tests use 8.
- Metadata: filterable documentType, runId, windowStart, windowEnd, researcherId / researcherIds, communityId, componentId, workId, year, source, venueId, topicId, institutionId, pathId, pathStatus; non-filterable (4 per index) summaryId, textRef, textHash, schemaVersion; every string at most 256 bytes and within its key bound; undeclared keys refused; text stays in semantic-context/.
- Batch sizes: DynamoDB BatchGetItem 100, BatchWriteItem 25; S3 Vectors GetVectors 100, PutVectors 500 and at most 20 MiB per call; Neptune 2 queued requests per run (64-job queue limit); S3 listing 1,000 keys per page, at most 10,000 pages; in-memory validation files up to 256 MiB (configurable).
- Retry: RetryPolicy.Default 5 attempts, 100 ms doubling, capped at 5 s (at most 1.5 s total waits); transient errors only; unprocessed items or keys retried on the same schedule, then rejected (UNPROCESSED_AFTER_RETRIES); a permanent error rejects the batch (WRITE_FAILED); deterministic delays.
- Idempotency: (1) RunLedger run step COMPLETED with the same load-manifest sha256 returns ALREADY_LOADED with no writes; (2) entry step COMPLETED with the same contentHash skipped; (3) Neptune step SUBMITTED with the same staged-set hash not resubmitted; (4) items and vectors read first, absent written, identical unchanged, different rejected; (5) objects create-only (If-None-Match), rejection files content-addressed; (6) Neptune user-provided :IDs, mode AUTO, failOnError TRUE, parallelism MEDIUM, updateSingleCardinalityProperties TRUE; (7) unchanged ledger state writes nothing.
- Service limits with URLs: s3-vectors-limitations, s3-vectors-metadata-filtering, API_BatchWriteItem, ServiceQuotas, load-api-reference-load, bulk-load-tutorial-format-opencypher; Constraints.html not fetchable by the agent (values marked UNVERIFIED-HERE in code; now confirmed by the orchestrator, addendum 3).
- Cleanup (none run; each human-approved, via infra-engineer scripts or incident-responder): remove graph/neptune-load/<run>/ after load IDs complete; remove an old run's loader items (scan on runId plus BatchWriteItem deletes); remove an old run's vectors (ListVectors and DeleteVectors, at most 500, keys starting <run>/); remove semantic-context/<index>/<run>/; reports/ and logs/ retention via Terraform lifecycle rules; QuerySession and EntityLinkCache expire by TTL; removing stale Neptune elements is destructive repair, human only.

ASSUMPTIONS:
1. Real sample vendored into test resources (cp -p, byte-identical); hidden .crc markers added in the fake store (sbt does not copy hidden resources).
2. Manifest paths rebased on the path segment equal to the run ID.
3. AFFILIATED_WITH position check fails closed; the sample has no works JSON-lines entry, so AFFILIATED_WITH and affiliation-edges are WITHHELD and the run is PARTIAL; all other entries load.
4. A failed run-wide check refuses the whole run before any write; item-level problems become rejected records.
5. Fakes live in the storage test tree (reachable through the approved adversarial -> storage test edge, not from rag).
6. The vector Embedder is Phase 8; without it vectors are DEFERRED; tests use a SHA-256 stand-in that is not a real embedding.
7. Reports and logs share the curated bucket until config-v1 has buckets for them.

RISKS:
- Guard block 1 (verbatim): "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command references secret material: .key / Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context. / Instead: Use AWS Secrets Manager references, or an approved local placeholder such as config/local.conf.example. Report BLOCKED-ON OWNER or MANUAL ACTION REQUIRED if you need a human to supply a value." Trigger: a jq `map(.key)` (false positive). Not retried in that form.
- Guard block 2 (verbatim): "BLOCKED by .claude/hooks/guard-dangerous.sh / What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) / Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. / Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need." Trigger: a read-only `cat .claude/hooks/format-scala.sh` with redirected output. Not retried.
- Format hook did not format Write/Edit files; formatted through sbt.
- Stop hook blocked about 30 times during the background gate (verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes."); marker untouched; the build recorded the gate.
- Stray read-only checksum list /tmp/claude-src.sha outside the scratchpad; not deleted.
- Validation reads whole files into memory (256 MiB bound); full scale needs streaming in Part B.
- Unverified: S3 Vectors key character rules; whether Neptune AUTO mode picks up files added to an already-loaded folder; DynamoDB constraint values (since confirmed by the orchestrator).

MANUAL ACTION REQUIRED: copy evidence (done); re-check DynamoDB constraint values (done, addendum 3); write the four human-gate-library-awsSdk-*.md records before Part B.

BLOCKED-ON OWNER:
- domain-engineer: config-v1 additions (taken as LoadSettings parameters until they exist): (a) DynamoDbConfig with one physical name per logical table (RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry and the 11 loader tables); (b) NeptuneConfig.loaderRoleArn: String (role ARN, not a secret); (c) S3VectorsConfig.dimension: Int (1..4096) and distanceMetric "cosine"; (d) optional StorageConfig.reportsBucket and logsBucket.
- spark-engineer: a JSON_LINES work-v1 `works` load entry (target S3) so the AFFILIATED_WITH Work-position re-check can run (the loader already reads it, NeptuneLoad.positionsFrom).
- infra-engineer: Terraform for the buckets, DynamoDB tables (keys and TTL per Tables), S3 Vectors bucket and 5 indexes (COSINE; non-filterable summaryId, textRef, textHash, schemaVersion), the Neptune loader role (S3 read on graph/neptune-load/) and the read-only runtime graph role.
- build-engineer (P7-WO-04): SDK coordinates for Part B and the adversarial -> storage test edge.

BLOCKED-ON EVIDENCE: bounded load test not run (no approved AWS environment, no cost approval); AWS integration suite is Part B (not authorized, not written); DynamoDB Constraints page not fetchable by the agent (since confirmed).

NEXT GATE: code-reviewer review of schemas and failure handling; then the bounded load test once Part B and an approved environment exist; then the Phase 7 human gate.
```
