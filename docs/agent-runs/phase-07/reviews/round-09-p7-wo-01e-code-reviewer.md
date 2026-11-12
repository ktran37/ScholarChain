# Code review round 9: P7-WO-01e (domain-engineer config-v1 storage fields)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** Nothing blocks P7-WO-01e. In-place config-v1 change is safe: existing documents load, no Spark or Hadoop run ID can change, new rules fail closed. 4 LOW, 1 NIT, 3 INFO.

## Validation (file:line)

1. config-v1 kept, correct: released in Phase 3 (6e6a5d3); Spark records the document text (LocalRun.scala HEAD :130); `SchemaVersions.Config` in `all` (SchemaVersions.scala HEAD :88, :118; :91 Hadoop run IDs depend on it); additions are last parameters with `None` defaults (ConfigModel.scala hunks :37-38, :59, :171-172, :309); old documents load (StorageLoadConfigSpec.scala:106-119, :174); six null keys pinned (ConfigResolverSpec); nothing hashes the encoded whole config.
2. No run ID change: Spark run ID from manifest hashes plus `configDigest` (Pipeline.scala HEAD :76-80); `configDigest` covers `graph` and Spark settings (:45-46) plus `bridge` and `entityResolution.policyVersion` (LocalRun.scala HEAD :56-60); none changed; JSON pinned (StorageLoadConfigSpec.scala:130-141); spark's working-tree diff does not touch these lines; Hadoop and entity-resolution never reference `ScholarChainConfig`.
3. Rules: DynamoDB names (ConfigValidator.scala:25, :80-87), distinct (:88-91); role ARN regex (:31-32), 2048 cap (:42), lives in `neptune`, `secrets.loaderRoleArn` rejected (StorageLoadConfigSpec.scala:367-377); dimension (:48-56), metric allow-list (:57-64), together (:65-72); buckets (:34-35, :294-295). All tested.
4. `requiredWithSection`: presence after env overlay (ConfigResolver.scala:91-95); null counts as absent (:177-183; test StorageLoadConfigSpec.scala:265-274); `require` (ConfigSchema.scala:45-48), four illegal cases tested.
5. No secrets or real endpoints (`example-*`, `123456789012`, `neptune.example.invalid`).
6. Messages never echo rejected values (ConfigValidator.scala:94-103, ConfigResolver.scala:270-283; sentinel test :439-460).
7. All 8 mutations killed; M1 survivor explanation accurate (mutation-round-A.log:12, :24, :30); reverts OK.
8. Switch-over correct: 16 logical IDs equal storage-api `Tables.all` (Tables.scala:151-152, :176-262); `TableNames.of` refuses unknown keys (:285-286); RunLoader.scala:363 hard-codes COSINE; stale comments at LoadModel.scala:189-190, VectorIndexes.scala:60-61. Incomplete: finding 2.

Evidence: sbt-check.log:1417-1439 all passed, `SBT_CHECK_EXIT=0`; live config diff 32332 bytes equals `config.diff`; spec 19107 bytes equals its copy; mtimes before the check start; downstream-compile.log SBT_EXIT=0; mutation rounds A 6/167, B 5/167.

## Findings (none blocking)

1. **LOW.** Stale comment ConfigModel.scala:182-185 ("euclidean ... not verified"); addendum 4 now records cosine or euclidean (from a search summary; re-read the page before adding euclidean). Owner: domain-engineer, next core pass.
2. **LOW.** Switch-over instructions incomplete: `neptune.loaderRoleArn`, `s3Vectors.dimension`, `s3Vectors.distanceMetric` as `None` must each be a CONFIGURATION refusal, never a fallback (ConfigModel.scala:309-314); metric mapping must fail closed for unknown values. Owner: orchestrator into repair-03 step 3. **Routed.**
3. **LOW.** Report claim that storage's role regex is "stricter" is inaccurate: LoadModel.scala:215 accepts `role/a//b`, `role/x/` (core rejects) and rejects over 512 chars after `role/` (core accepts). Combined effect fail-closed; no defect. Owner: storage-engineer (optional alignment). **Routed as optional.**
4. **LOW.** Step 1 "validate against `models.embeddingModel`" has no stated outcome; core has no model-to-dimension mapping; the runtime check is RunLoader.scala:367 (`embedder.dimension == settings.vectorDimension`). Owner: domain-engineer (report only). **Recorded here.**
5. **NIT.** StorageLoadConfigSpec.scala:253-259 checks only (code, path); asserting the "section dynamoDb" message would kill M1 alone. ConfigModel.scala:164-165 splits a page name across lines. Owner: domain-engineer, next core pass.
6. **INFO.** An older core build rejects a re-encoded tree with the six null keys (ConfigResolver.scala:141-160); upgrade readers first.
7. **INFO.** This gate predates P7-WO-02b and repair 03; P7-WO-08 needs a fresh `sbt check` on the combined tree.
8. **INFO.** `DynamoDbConfig.byFieldName` uses `asInstanceOf[String]`; safe now, tied by tests (StorageLoadConfigSpec.scala:178-181, :209-212).

## Blocks (verbatim; not retried)

- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: grep -n "P7-WO-01e" .../assignments.md / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all."
- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff --stat -- modules/core/.../config modules/core/.../config"
- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: git grep -n "configDigest" -- modules"
- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: compound, substituting, redirecting, or escaping command for code-reviewer / Why: ..." (twice)
