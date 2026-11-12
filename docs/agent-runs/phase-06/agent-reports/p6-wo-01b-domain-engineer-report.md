# P6-WO-01b domain-engineer final report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. Evidence: `../verification/p6-wo-01b-domain-engineer-sbt-check.log` (agent) and `../verification/p6-wo-01b-orchestrator-sbt-check.log` (orchestrator, 2026-11-11T05:17:07Z to 05:23:00Z, EXIT 0, core 765 and Spark 34 tests, gate marker recorded).

---

STATUS: DONE
OWNER: domain-engineer
WORK ORDER: P6-WO-01b. In modules/core only and additive only: (1) a StableIds helper for the resolver's member key; (2) versioned contracts for the Spark rows to be exported (WorkResolution, EdgeSupport, DroppedRecord, CollaborationStats, ComponentSummary, DistanceEstimate, TemporalChange, CommunityMatch, WindowSummary); (3) the load-manifest and run-manifest gaps the export will hit. SchemaVersions.all and Hadoop run IDs stay unchanged; round-trip and negative tests; sbt check.

Summary: all three parts are done and `sbt check` passes (exit 0). The resolver formula is exactly what the work order stated. One point to brief spark-engineer on: the new core types have different names from the Spark rows (for example `EdgeSupportRecord`, not `EdgeSupport`), because identical names would have broken the Spark build (decision 2).

KEY DECISIONS
1. The resolver formula is confirmed from source:
   - entity-resolution `MentionIds.mentionId` in `model/Views.scala` lines 19-28 computes `StableIds.mentionId(StableIds.workId(source.id, recordId), AuthorPosition.toOrdinal(position))`.
   - `position` is ONE-BASED.
   - The link `memberId` is that view ID (`Resolver.scala:640-647`, `StableIds.canonicalLinkId(t, canonical, v.id, …)`).
   - New helper `StableIds.resolverMemberMentionId(source: SourceType, sourceRecordId: String, position: Int)`, where position is one-based. It calls the same functions in the same order.
   - Error codes differ slightly from the resolver: position < 1 is reported as `MALFORMED_ID` (the resolver returns `INVALID_VALUE`). The ID values are identical.
2. The new types do not reuse the Spark row names. modules/spark already defines `WorkResolution`, `EdgeSupport`, `DroppedRecord`, `CollaborationStats`, `ComponentSummary`, `DistanceEstimate`, `TemporalChange`, `CommunityMatch`, `WindowSummary` and `WindowFeatures`, and those files import `org.scholarchain.core.*` by wildcard. Under Scala 3, core types with the same names would make the Spark references ambiguous and break the Spark build, which I may not edit.
   - So the core contracts are `*Record` (and `DropRecord`, `WindowFeatureValues`).
   - spark-engineer can switch to them in P6-WO-04 and delete its own row classes.
   - I grep-checked that none of the new names is used in modules/spark. The Spark tests (34) still compile and pass in `sbt check`.
3. Every new record adds `provenance` and, when it is window-scoped, the graph `policyVersion`. This is the core rule and also lets `EdgeSupportRecord.edgeId` be recomputed.
4. String-typed Spark fields become enums in the durable contracts:
   - `WorkResolution.source: String` becomes `SourceType`.
   - `workLinkStatus: String` becomes `LinkStatus`.
   - `DroppedRecord.category: String` becomes `DropCategory` (`INTEGRITY` | `POLICY`).
5. Fields renamed from the Spark rows:
   - DroppedRecord: `job` becomes `stage`, `reason` becomes `reasonCode` (upper snake case, no `/`), `inputPath` becomes `sourceRef`.
   - The Ledger's dropped-counter keys `"<category>/<reason>"` remain fine as `JobCounters` keys, but are not valid `reasonCode` values.
6. Fields kept out of durable contracts. These Spark-internal rows get no core contract and should not be exported as durable tables:
   - `MentionState` carries raw and normalized author names plus intermediate `rawNodeId`. Its durable content is already in `ResearcherResolution` plus `AuthorshipRecord`.
   - `RemappedPair`, `EdgeAggregate`, `AuthorshipAggregate`, `DegreeAggregate`, `IterationOutcome`, `MetricExtras`.
   - Every field of the nine requested rows is kept.
7. `CollaborationStats` is not covered by `ResearcherMetrics`, which lacks:
   - the resolution status;
   - `maximumTeamWorkCount` (the count behind the bounded `maximumTeamWorkIds`);
   - an integral `W_r` and a `TimeWindow`;
   - and it requires `componentId`.
   So it gets its own contract, `CollaborationStatsRecord`. Its validator checks `A_r = T_r/P_r` exactly (1e-9), plus `C≤T`, `M≤T`, `A≤M` and `W≥C`. Gap noted, not changed: `ResearcherMetrics` has no count of works at `M_r`.
8. Manifest gaps, additive. Both contracts were created in P6-WO-01, are uncommitted, and have no producer or stored file yet, so the change is made within v1. A JSON without the new key still reads (tested).
   - `LoadEntry.partitionColumns: Vector[String] = Vector.empty`: distinct and non-blank.
   - `SparkRunManifest.invariantsChecked: Vector[InvariantCheck] = Vector.empty` holds every check, including those with 0 violations. The Spark `Ledger.invariantsChecked` already collects them. When the list is non-empty, failures must match the checks that have violations, with the same `(job, invariant, count)`.
   - `MetricSupport` was already per metric, so no change.
   - `EdgeSupportRecord.pointer(edgeId) = "edge-support/<edgeId>"` is added, equal to Spark `Keys.supportPointer`.

NEW TYPES (file: modules/core/src/main/scala/org/scholarchain/core/AnalyticsTablesModel.scala unless noted)
| Type | Schema version | Fields |
|---|---|---|
| StableIds.resolverMemberMentionId | (am-v1 ID) | (source: SourceType, sourceRecordId: String, position: Int one-based) → Either[Violation, String]; in StableIds.scala |
| DropCategory (enum) | — | INTEGRITY, POLICY |
| DropRecord | drop-record-v1 | stage, category: DropCategory, reasonCode `[A-Z][A-Z0-9_]{0,63}`, recordKind, recordKey, sourceRef, detail (≤ `DropRecord.MaxDetail` = 300, may be empty), provenance |
| WorkResolutionRecord | work-resolution-v1 | workId, source: SourceType, sourceRecordId, year: Option[Int], teamSize ≥0, canonicalWorkId, workLinkId: Option[cl-v1], workLinkStatus: Option[LinkStatus] (both or neither), included (⇔ representativeWorkId == workId), representativeWorkId, provenance. canonicalWorkId == workId unless LINKED |
| EdgeSupportRecord | edge-support-v1 | edgeId (recomputed), researcherA < researcherB, window, policyVersion, workId, year (inside the window), provenance; plus `pointer(edgeId)` |
| CollaborationStatsRecord | collaboration-stats-v1 | researcherId, window, policyVersion, status: ResearcherResolutionStatus, publicationCount ≥1, distinctCoauthorCount, totalCoauthorOccurrences, averageCoauthorsPerPaper (= T/P), maximumCoauthorsOnOnePaper, maximumTeamWorkIds (≥1, strictly ascending, ≤ count), maximumTeamWorkCount ∈ [1, P], weightedDegree: Long ≥ C, metricVersion, provenance |
| ComponentSummaryRecord | component-summary-v1 | window, policyVersion, researchers, components, singletons, largestComponentSize, largestComponentFraction: Option[Double] (= largest/researchers; None iff researchers = 0), algorithm: AlgorithmParameters (convergence recorded), provenance |
| DistanceEstimateRecord | distance-estimate-v1 | window, policyVersion, componentId (comp-v1), componentSize ≥2, sampledSources ∈ [1, min(size, algorithm.sampleSize)], exact (⇔ sampledSources == size), reachedPairs ∈ [1, sources·(size−1)], averagePathLength ∈ [1, maxObserved], effectiveDiameter (90%, Int) ∈ [1, maxObserved], maxObservedDistance ≤ size−1 and ≤ algorithm.maxIterations, algorithm (seed and sampleSize required), provenance |
| WindowFeatureValues (value) | — | publicationCount, distinctCoauthorCount, weightedDegree, averageCoauthorsPerPaper, maximumCoauthorsOnOnePaper, componentSize?, inLargestComponent?, communityId? (comm-v1), participationCoefficient? [0,1], crossCommunityDegree?, coreness? |
| TemporalChangeRecord | temporal-change-v1 | researcherId, fromWindow ≠ toWindow, policyVersion, from?, to? (at least one), deltaDistinctCoauthorCount?, deltaWeightedDegree?, deltaAverageCoauthorsPerPaper?, deltaMaximumCoauthorsOnOnePaper?, deltaComponentSize?, deltaParticipationCoefficient?, deltaCoreness? (each = to − from, present exactly when both sides have it), communityContinued? (present exactly when both sides have a community), changeVersion, provenance |
| CommunityMatchRecord | community-match-v1 | fromWindow ≠ toWindow, policyVersion, fromCommunityId, toCommunityId, shared ∈ [1, min sizes], fromSize, toSize, jaccard (= shared/(from+to−shared)), provenance |
| WindowSummaryRecord | window-summary-v1 | window, policyVersion, researchers, edges ≤ n(n−1)/2, components ≤ n, singletons ≤ components, largestComponentFraction? (None iff n = 0), communities ≤ n, communityConverged, communityIterations ≥0, meanDistinctCoauthorCount?, meanAverageCoauthorsPerPaper?, meanMaximumCoauthorsOnOnePaper?, meanParticipationCoefficient? [0,1], researchersWithCrossCommunityCoauthor ≤ n, maxCoreness?, provenance |
| InvariantCheck (value) | — | job, invariant, violations ≥0; in SparkManifestModel.scala |
| SparkRunManifest (changed) | spark-run-manifest-v1 | + invariantsChecked: Vector[InvariantCheck] = empty |
| LoadEntry (changed) | load-manifest-v1 | + partitionColumns: Vector[String] = empty |

Mapping for spark-engineer: replace each Spark row with its core record, add `policyVersion` and `provenance`, and write through `Contracts.write`.
- `WindowFeatures` → `WindowFeatureValues`
- `DroppedRecord` → `DropRecord` (map category string → enum, job → stage, reason → reasonCode, inputPath → sourceRef)
- `WorkResolution.source` → `SourceType`, `workLinkStatus` → `LinkStatus`
- `Keys.resolverMentionId(w, ordinal)` → `StableIds.resolverMemberMentionId(w.source, w.sourceRecordId, ordinal + 1)`

FILES CREATED:
- modules/core/src/main/scala/org/scholarchain/core/AnalyticsTablesModel.scala
- modules/core/src/test/scala/org/scholarchain/core/AnalyticsTablesSpec.scala

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/StableIds.scala (added `resolverMemberMentionId`)
- modules/core/src/main/scala/org/scholarchain/core/SchemaVersions.scala (9 versions added to `analytics`; `all` untouched)
- modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala (`InvariantCheck`, `invariantsChecked`, `LoadEntry.partitionColumns`)
- modules/core/src/test/scala/org/scholarchain/core/AnalyticsContractsSpec.scala (analytics count 13 → 22)

COMMANDS RUN:
- Read-only reads of modules/spark, modules/entity-resolution and the agent reports: exit 0
- `python3 -I` golden check on target/phase6/resolve/run-0109b636…/links: both member IDs reproduced; sources present are crossref, openalex and dblp
- `sbt -batch core/compile`: exit 0
- `sbt -batch "core/testOnly …AnalyticsTablesSpec …AnalyticsContractsSpec"`: exit 0, 100/100 passed
- `sbt -batch core/scalafmt core/Test/scalafmt`: exit 0
- `sbt -batch check` (log: agent scratchpad `sbt-check-01b.log`, copied to `../verification/p6-wo-01b-domain-engineer-sbt-check.log`): EXIT=0

TEST RESULTS: `sbt -batch check`, tree = HEAD 3321533f1be6d77ea619df1e6882357c5c7ab836 plus the uncommitted Phase 6 working tree. Finished 2026-11-11T05:16:27Z, EXIT=0. Real tail:
```
[info] Passed: Total 765, Failed 0, Errors 0, Passed 765
[info] Passed: Total 34, Failed 0, Errors 0, Passed 34
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
(Core is 765, up from 730. Spark's 34 tests compile and pass. The marker was written by the build's `markTestRun`.)

VALIDATION RESULTS:
- Golden member IDs against two real reference-run links: `dblp:conf/dac/JiangWFYL25#5` → `am-v1:001deb2b40532574ac229ccf7b137467` and `openalex:W2049389210#5` → `am-v1:07330f3878ff643305918779a791e962`, both computed independently in Python.
- Normalization test: an `https://`/`http://openalex.org/` prefix and surrounding whitespace give the same ID, while the raw `mentionId("openalex:<raw>", …)` is a `Left` (no match). A space is percent-encoded (`A B` → `A%20B`).
- The position base is tested (position 5 = ordinal 4; position 0 → violation). The ORCID source (a reserved namespace) and null inputs are violations, not exceptions.
- Every new record has a byte-identical round-trip test plus negative tests for each invariant.
- The table schema versions are frozen, kept out of `all` (whose size stays 23), and accepted by the load manifest.
- Old manifests without the new keys still read.
- Nothing in core imports Spark, Hadoop or AWS, and no new library was added.

ASSUMPTIONS:
1. `WindowSummary` means are over researchers with `P_r ≥ 1`, so `researchers` bounds `edges`, `communities` and the cross-community count.
2. DistanceEstimate rows exist only for components of size ≥2 with ≥1 reached pair, as in `SampledBfs` (`sizes.filter(_._2 >= 2)`, histogram join).
3. I did not check across tables that communities are at least components. Spark counts researchers per table differently, so that check could reject valid output.
4. Changing `LoadEntry` and `SparkRunManifest` within v1 is acceptable because neither has a producer or stored file yet.

RISKS:
- No hook or permission block this run.
- Contract surface: all changes are additive.
  - Consumers: modules/spark (P6-WO-04 must switch to the `*Record` contracts and the new helper; until then its own rows remain).
  - modules/storage and storage-api (Phase 7: LoadEntry.partitionColumns and the new table versions).
  - modules/rag (EdgeSupportRecord.pointer).
  - modules/hadoop and entity-resolution are unaffected (`all` unchanged).
- The helper must stay in step with entity-resolution `MentionIds.mentionId`, which I may not edit. A future change there is a contract change. Recommend entity-resolution-engineer call `StableIds.resolverMemberMentionId` (BLOCKED-ON OWNER below, non-blocking).
- Spark's current `Keys.resolverMentionId` agrees with the helper on all 464 reference links, but diverges, returning `None`, whenever `workId` normalizes the record ID.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none blocking. Recommendations to route:
- spark-engineer (P6-WO-04): replace `Keys.resolverMentionId` with `StableIds.resolverMemberMentionId(source, sourceRecordId, ordinal + 1)`; adopt the `*Record` contracts; fill `invariantsChecked` and `partitionColumns`.
- entity-resolution-engineer (optional): have `MentionIds.mentionId` delegate to `StableIds.resolverMemberMentionId`, so there is one definition.

BLOCKED-ON EVIDENCE: none

NEXT GATE: Contract tests and `sbt check` (passed above), then the `code-reviewer` verdict on the P6-WO-01 plus 01b core diff. Then P6-WO-04 (spark-engineer).
