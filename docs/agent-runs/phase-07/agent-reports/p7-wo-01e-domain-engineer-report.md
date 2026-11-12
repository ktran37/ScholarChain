# P7-WO-01e domain-engineer final report (config-v1 storage fields)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Evidence copied from `modules/core/target/p7-wo-01e/` to `verification/p7-wo-01e/` (13 files).
- `sbt-check.log`: 0 lines starting `[error]`; `[success] Total time: 890 s ... 3:34:44 AM`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started` (09:19:50Z; last core edit 03:19:23 local).
- Mutation rounds A and B: Failed 6 and 5 of 167, matching the report.
- SchemaVersions.scala ee5f72d0..., StableIds.scala 4a781faa... (unchanged).
- Assumption 1 (cosine only): AWS docs say S3 Vectors supports cosine or euclidean (`verification/p7-wo-00-service-limits.md` addendum 4); cosine-only is stricter and acceptable.
- Orchestrator guard event: the orchestrator's first attempt to save this file with a Bash heredoc was blocked by `guard-dangerous.sh` ("What: writing the test marker .claude/.last-test-run directly"), a text-match false positive on the quoted log line below. Nothing was written; the marker was not touched. This file and addendum 4 were then written with the Write and Edit tools.

The agent's report follows, as returned.

STATUS: DONE
OWNER: domain-engineer
WORK ORDER: P7-WO-01e. Add to core config-v1: (a) DynamoDbConfig with 16 physical table names, (b) neptune.loaderRoleArn, (c) s3Vectors.dimension and distanceMetric, (d) optional storage.reportsBucket and logsBucket; decide in-place vs new version; run IDs and SchemaVersions unchanged; positive, negative, round-trip tests; mutations; core/test and check; tell storage how to switch from LoadSettings.

FILES CREATED: modules/core/src/test/scala/org/scholarchain/core/config/StorageLoadConfigSpec.scala (26 tests); evidence (gitignored) modules/core/target/p7-wo-01e/.

FILES MODIFIED (9 files, +470/-24, plus the new spec): config/ConfigModel.scala, ConfigSchema.scala, ConfigResolver.scala, ConfigValidator.scala, ConfigLoader.scala (doc comment only); test config/ConfigFixtures.scala, ConfigLoaderSpec.scala, ConfigResolverSpec.scala, ConfigSchemaSpec.scala. Baseline-0 vs baseline-1: only these files changed; SchemaVersions.scala and earlier-modified core files untouched. No HOCON loader change needed. Core owns no example or sample config files; the only config document outside core (modules/spark/src/test/resources/config/local-sample-application.conf, spark-engineer's) is unchanged and still loads.

WHAT CHANGED:
- StorageConfig: reportsBucket, logsBucket: Option[String] = None (same bucket naming rule).
- NeptuneConfig: loaderRoleArn: Option[String] = None; format check `^arn:aws(?:-[a-z]+)*:iam::[0-9]{12}:role/(?:[A-Za-z0-9+=,.@_-]+/)*[A-Za-z0-9+=,.@_-]{1,64}$`, at most 2048 chars; in `neptune`, not `secrets` (`secrets.loaderRoleArn` rejected as UNKNOWN_CONFIG_KEY, tested).
- S3VectorsConfig: dimension: Option[Int] = None (1..4096); distanceMetric: Option[String] = None, only `S3VectorsConfig.SupportedDistanceMetrics == Vector("cosine")`; both set or both unset, else INCONSISTENT_RECORD at "s3Vectors".
- New DynamoDbConfig, 16 String fields (runLedger, entityLinkCache, querySession, evidenceBundle, artifactRegistry, researcherMetrics, researcherResolution, researcherUncertainty, componentMembership, communityMembership, bridges, coreness, pathEvidence, edgeSupport, affiliationEdges, workTopicLinks); each 3-255 chars of [A-Za-z0-9_.-]; all distinct, else INCONSISTENT_RECORD at "dynamoDb"; `DynamoDbConfig.Tables` maps config keys to logical IDs ("RunLedger", ..., "researcher-metrics" ... "work-topic-links"); LogicalTableIds, ControlTableIds, LoaderTableIds, byFieldName, byLogicalId, physicalByLogicalId.
- ScholarChainConfig: last parameter dynamoDb: Option[DynamoDbConfig] = None.
- FieldSpec: last parameter requiredWithSection: Option[Vector[String]] = None (require: proper prefix of an optional field's path); resolver reports MISSING_FIELD (naming the env variable) when the section is present; `dynamoDb` all or nothing (`dynamoDb {}` gives 16 MISSING_FIELD).
- Env variables follow existing naming (SCHOLARCHAIN_DYNAMO_DB_RUN_LEDGER, SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN, SCHOLARCHAIN_S3_VECTORS_DIMENSION, SCHOLARCHAIN_S3_VECTORS_DISTANCE_METRIC, SCHOLARCHAIN_STORAGE_REPORTS_BUCKET); no new placeholder allowlist names.
- New fields are last parameters with defaults; existing positional calls in storage and storage-api still compile.

VERSION DECISION: in-place additive change to config-v1. config-v1 is released (Phase 3; Spark LocalRun loads it; Spark run manifests record its text; Spark local sample and adversarial kit hold config-v1 documents; frozen wire tests). Required fields would break spark-engineer's and test-engineer's documents; config-v2 would change SchemaVersions.Config (forbidden; feeds Hadoop run IDs). All additions optional; absent means not configured, never a default. Proof: earlier sample resolves unchanged with None for new fields (`resolve(sampleTree) == sample`, `ScholarPickler.read(sampleJson) == sample`); pre-change HOCON sample still loads; spark sample conf loads in spark tests.

RUN ID EFFECT: none. Spark run ID = StableIds.runId("spark-analytics", CodeVersion, inputDigest, configDigest, attempt); Pipeline.configDigest hashes ScholarPickler.write(GraphConfig), Spark settings (minus checkpointDir) and extras (bridge, entityResolution.policyVersion); none of those types changed (test pins exact JSON of graph and bridge). Hadoop and entity-resolution do not read config-v1. SchemaVersions and StableIds unchanged.

COMMANDS RUN: shasum baseline-0 (67 sources): exit 0; sbt -batch core/scalafmt core/Test/scalafmt core/test: exit 0 (859); sbt -batch storageApi/compile storage/compile storage/Test/compile spark/compile: exit 1 ("Not a valid command: spark", project ID typo); sbt -batch storageApi/Test/compile storage/Test/compile sparkAnalytics/Test/compile adversarial/Test/compile: exit 0, 0 warnings; shasum baseline-1 (68): exit 0; mutation rounds A and B ("core/testOnly org.scholarchain.core.config.*"): SBT_EXIT=1 each; reverts with Edit; shasum -c baseline-1: SHA_CHECK_EXIT=0 (68 OK) each; sbt -batch core/test (final): exit 0; sbt -batch check (background from 2026-11-12T09:19:50Z): SBT_CHECK_EXIT=0; read-only grep, sed, find, git status, git diff.

TEST RESULTS: sbt-check.log 1439 lines, 0 [error]; no core Scala file newer than sbt-check.started; sources match baseline-1.
    [info] Passed: Total 859, Failed 0, Errors 0, Passed 859
    [info] Passed: Total 13, Failed 0, Errors 0, Passed 13
    [info] Passed: Total 86, Failed 0, Errors 0, Passed 86
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 68, Failed 0, Errors 0, Passed 68
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 890 s (0:14:50.0), completed Nov 12, 2026, 3:34:44 AM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: <repo>/.claude/.last-test-run
    SBT_CHECK_EXIT=0
  Core 829 -> 859 (StorageLoadConfigSpec 26, ConfigSchemaSpec +2, ConfigLoaderSpec +1, ConfigResolverSpec +1); other counts unchanged.
  Mutations: round A 6 of 167 (M1 resolver section-required check off; M3 distinct-name check off; M5 "euclidean" added; M8 reportsBucket rule off; the "empty section" test still passed because the decoder reports the same missing keys). Round B 5 of 167 (M2 min length 3 -> 2; M4 MaxDimension 4097; M6 role ARN check always passes; M7 together rule off).

VALIDATION RESULTS: scalafmtCheck passes; no new imports or dependencies; violation messages never echo a rejected value (sentinel test); schema and typed-config leaf sets match (frozen full wire example); env variable names unique; storage, storage-api, spark, adversarial test sources compile with 0 warnings.

ASSUMPTIONS:
1. Only "cosine" accepted (agent could not check AWS docs; storage-api DistanceMetric lists EUCLIDEAN; adding euclidean later is one line plus a test). [Orchestrator: AWS docs support cosine or euclidean; addendum 4.]
2. DynamoDB naming rule 3-255 [A-Za-z0-9_.-] from the work order, matches storage-api TableNames.
3. Role ARN check is format only (no account equality, role chaining can cross accounts); IAM path limit 512 not enforced separately (whole ARN capped at 2048); storage's LoadSettings regex is stricter (fails closed).
4. When reportsBucket or logsBucket is None, the consumer chooses (storage uses curatedBucket); core sets no default.
5. Logical table IDs copy storage-api Tables.all IDs and load-manifest-v1 DYNAMODB names; core cannot test equality (cannot depend on storage-api).

RISKS:
- Additive wire change: ScholarPickler.write(ScholarChainConfig) now writes 6 more keys as null when unset (storage.reportsBucket, storage.logsBucket, neptune.loaderRoleArn, s3Vectors.dimension, s3Vectors.distanceMetric, dynamoDb); pinned by a test; nothing hashes or persists the encoded whole config (Spark records document text).
- An older core build rejects documents using the new keys (UNKNOWN_CONFIG_KEY); only matters for mixed-version deployments.
- FieldSpec `require` throws for an invalid combination (tested).
- Consumers: storage-api (S3Layout, VectorIndexes), storage (LoadModel, RunLoader, TestKit), sparkAnalytics (LocalRun, Pipeline read graph, bridge, entityResolution only), adversarial, rag and services (no use). All compile and pass unchanged.
- No guard block. Stop hook blocked about 40 times during the background gate ("BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes."); marker untouched; the build recorded the gate.

MANUAL ACTION REQUIRED: none (optional euclidean evidence; recorded by the orchestrator).

BLOCKED-ON OWNER:
- storage-engineer switch-over: build LoadSettings from cfg.dynamoDb (refuse if absent), cfg.neptune.loaderRoleArn, cfg.s3Vectors.dimension and distanceMetric, TableNames.of(dyn.physicalByLogicalId); map "cosine" to DistanceMetric.COSINE in place of the hard-coded value (RunLoader line 363); S3Layout uses reportsBucket/logsBucket getOrElse curatedBucket; add a storage-api test DynamoDbConfig.LogicalTableIds.toSet == Tables.all.map(_.id).toSet; update "no config-v1 field yet" doc comments in LoadModel, S3Layout, VectorIndexes; LoadSettings.check may keep its own checks.
- documentation-engineer: describe the new optional config-v1 keys (README "Configuration", modules/spark/README.md if relevant).
- infra-engineer: Terraform outputs and variables for the 16 table names, loader role ARN, reports and logs buckets, index dimension and metric.

BLOCKED-ON EVIDENCE: euclidean support (since recorded by the orchestrator).

NEXT GATE: code-reviewer verdict on P7-WO-01e; storage-engineer switch-over; Phase 7 human gate.
