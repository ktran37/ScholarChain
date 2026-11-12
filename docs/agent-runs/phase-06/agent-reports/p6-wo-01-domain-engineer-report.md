# P6-WO-01 domain-engineer final report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. Raw `sbt check` log: `../verification/p6-wo-01-domain-engineer-sbt-check.log` (copied from the agent's scratchpad; ends `Recorded passing gate`). Orchestrator check: no file under `modules/core` (other than `.DS_Store`) is newer than that log.

---

STATUS: DONE
OWNER: domain-engineer
WORK ORDER: P6-WO-01. Audit modules/core and add only the versioned contracts Phase 6 Spark needs (components, communities, cross-community edges, path evidence, bridge, coreness, researcher resolution status, uncertainty, semantic-summary source, Spark run manifest, load manifest, typed Spark analytics config). Each gets round-trip and validation-failure tests, with no Spark, Hadoop or AWS types and edits only in modules/core.

Summary: `sbt check` passes (exit 0). Every requested contract exists and is tested. Existing contracts keep their schema versions and Hadoop run IDs are unchanged. The one place I departed from the work order is item 9: the Spark config is a separate config document, not a new section of `config-v1` (reason in decision 1). Recommended next step: send the diff to `code-reviewer`.

KEY DECISIONS (for the spark-engineer brief)
1. Spark config is its own document, `spark-analytics-config-v1`, not a section of `config-v1`. Hadoop folds `SchemaVersions.all` (which includes `config-v1`) into its producer versions and run IDs (`PipelineDriver.ProducerVersions`). Adding a required section would mean bumping to `config-v2`, which changes the Hadoop run ID (`run-b0a79192…`) that the Phase 5 and Phase 6 inputs depend on.
   - It uses the same `ConfigResolver`: precedence, `SCHOLARCHAIN_*` overlay, placeholder allowlist, unknown-key rejection, and the HOCON parser seam.
   - I generalized `ConfigResolver` over a `ConfigContract[T]`. Behaviour of `ConfigResolver.resolve` and `ConfigLoader.load` for `config-v1` is unchanged and tested.
   - New entry points: `ConfigResolver.resolveSparkAnalytics`, `ConfigLoader.loadSparkAnalytics`, `ConfigLoader.sparkAnalyticsFromEnvironment`.
   - Environment variables are `SCHOLARCHAIN_SPARK_ANALYTICS_<PATH>`; a test proves they never collide with `config-v1` names.
2. Existing config is reused, not duplicated. Windows and graph policy come from `config-v1` `graph` (`GraphConfig.policyVersion`, `windows`). Betweenness sampling (algorithm, sampleSize, randomSeed, maxIterations) comes from `config-v1` `bridge` (`BridgeConfig`). A test asserts the new schema has no window, betweenness or policyVersion field.
3. Resolution status is a separate record, `ResearcherResolution` (join on `researcherId`), not a field on `CanonicalResearcher`. Adding the field would bump `researcher-v1`, which is in `SchemaVersions.all` and would also change Hadoop run IDs.
   - Mapping from `CanonicalLink.linkStatus`: LINKED→LINKED, SINGLETON or no link→UNLINKED, UNRESOLVED→UNRESOLVED, CONFLICTED→CONFLICT (`ResearcherResolutionStatus.fromLinkStatus`).
   - Enforced: a non-LINKED node has exactly one mention, and `researcherId == StableIds.identityId(mentionId)` (the Hadoop provisional `scid-v1` ID). So an UNRESOLVED link's external `canonicalId` (for example an `openalex:A…` ID in the reference run) can never become a node ID and be merged into a LINKED node.
   - Checked on the regenerated reference run: one link per member, and no non-LINKED canonical ID is shared with another member or with a LINKED canonical ID.
4. New schema versions are kept out of `SchemaVersions.all`, in the same way as Phase 5's `resolution`: new vectors `SchemaVersions.analytics` and `configDocuments`, and `allKnown` extended. A new test freezes the exact `all` list, so Hadoop run IDs stay protected.
5. ID namespaces `comp-v1`, `comm-v1`, `path-v1` and `sum-v1` are reserved in `IdFormat`, as Phase 5 did for `rd-v1` and `cl-v1`.
   - Strictly speaking, `isWorkId` now rejects strings in those four namespaces. Checked on the regenerated Phase 4 outputs: work-ID namespaces are only `doi` (586), `dblp` (18) and `orcid-work` (10), so no real work ID is affected.
6. Community IDs hash the window, the algorithm and the smallest member ID, so they are never equal across windows (the "not comparable unless matched" rule holds by construction).
7. "Uncertain edges": a consolidated window graph has one edge per coauthor, so the edge count equals the coauthor count. The uncertainty record therefore stores coauthor counts plus the joint-publication weight on those edges.
   - Shares are `Option[Double]` in [0,1], `None` when the denominator is 0.
   - There is no ratio type in core: `Percent` is the ID percent-encoder, not a ratio.

AUDIT OF EXISTING CONTRACTS (no semantic change)
- `ResearcherMetrics` already has `maximumTeamWorkIds` and `componentSize`. It has no field naming whether A_r and M_r count coauthors or authors.
- The existing validator already forces the coauthor convention (`teamSize-1`): it requires `M_r <= T_r` and `A_r <= M_r`, which a single-author paper counted by authors breaks.
- I documented this in the scaladoc, added the constant `ResearcherMetrics.TeamSizeConvention = "coauthors"`, and added a test showing the validator rejects author counting. No schema bump; naming the convention on the wire would need `researcher-metrics-v2`.
- Gaps left as they are, because tightening them would reject records that are valid today (recommendations for spark-engineer):
  - `maximumTeamWorkIds` is not required to be sorted, distinct or non-empty.
  - `componentId` and `communityId` only have to be non-blank. Emit the `comp-v1` and `comm-v1` IDs there.
  - `ResearcherMetrics` has no graph `policyVersion` field.
- `CoauthorEdge`, `PairOrder` and the existing `StableIds` functions are unchanged. All changes are additive.

NEW OR CHANGED TYPES
| Type | Schema version | File |
|---|---|---|
| ResearcherResolutionStatus (enum LINKED/UNLINKED/UNRESOLVED/CONFLICT) | — | modules/core/src/main/scala/org/scholarchain/core/AnalyticsModel.scala |
| PathStatus (enum FOUND/NO_PATH/BEYOND_DEPTH_BOUND/ENDPOINT_NOT_IN_GRAPH) | — | AnalyticsModel.scala |
| AlgorithmParameters (value: name, seed, sampleSize, maxIterations, iterationsRun, converged) | — | AnalyticsModel.scala |
| ResearcherResolution | researcher-resolution-v1 | AnalyticsModel.scala |
| ComponentMembership | component-membership-v1 | AnalyticsModel.scala |
| ComponentRecord (edgeCount within [n-1, n(n-1)/2]; must have converged) | component-v1 | AnalyticsModel.scala |
| CommunityMembership | community-membership-v1 | AnalyticsModel.scala |
| CommunityRecord (convergence must be recorded; non-converged is allowed and visible) | community-v1 | AnalyticsModel.scala |
| CrossCommunityEdge | cross-community-edge-v1 | AnalyticsModel.scala |
| PathHop (value) / PathEvidence (simple chained path, hops ≤ depthBound, distance = hops.size) | path-evidence-v1 | AnalyticsModel.scala |
| BridgeRecord (PC ≤ 1−1/n, crossCommunityDegree, otherCommunitiesTouched, optional sampledBetweenness needing seed and sampleSize) | bridge-v1 | AnalyticsModel.scala |
| CorenessRecord (0 ≤ coreness ≤ degree; must have converged) | coreness-v1 | AnalyticsModel.scala |
| ResearcherUncertainty | researcher-uncertainty-v1 | AnalyticsModel.scala |
| SummaryKind, FactValueType (enums), SummaryFact (value) | — | modules/core/src/main/scala/org/scholarchain/core/SemanticSummaryModel.scala |
| SemanticSummary (no LLM fields; every non-ID fact value must appear in the text as a whole token; textHash checked) | semantic-summary-v1 | SemanticSummaryModel.scala |
| OutputFormat, LoadTarget (NEPTUNE/DYNAMODB/S3_VECTORS/S3), DriverActionKind (COUNT/TAKE) enums; ContentHash.ofFiles | — | modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala |
| RunInput, OutputTable, JobCounters, InvariantFailure (≤20 sample keys), AlgorithmRun, DriverAction, ResolutionRate, MetricSupport, RunDisclosures (values) | — | SparkManifestModel.scala |
| SparkRunManifest (four disclosures required; both resolution tasks required) | spark-run-manifest-v1 | SparkManifestModel.scala |
| LoadEntry (value) / LoadManifest (all four targets required) | load-manifest-v1 | SparkManifestModel.scala |
| ResearcherPair, SparkIterationLimits, SparkSampling, SparkPathConfig, SparkPartitionConfig, SparkAnalyticsSettings, SparkAnalyticsConfig, SparkAnalyticsConfigSchema, SparkAnalyticsConfigValidator, ConfigContract | spark-analytics-config-v1 (document) | modules/core/src/main/scala/org/scholarchain/core/config/SparkAnalyticsConfig.scala |
| FieldKind.ResearcherPairs (added case) | — | config/ConfigSchema.scala |
| StableIds.componentId / communityId / pathEvidenceId / semanticSummaryId (added) | comp-v1 / comm-v1 / path-v1 / sum-v1 | StableIds.scala; formats in IdFormat.scala |
| ResearcherMetrics (scaladoc plus TeamSizeConvention constant only) | researcher-metrics-v1 (unchanged) | CollaborationModel.scala |

ID formulas (documented on StableIds):
- `comp-v1:hash32("component/v1", window.label, policy, minMemberId)`
- `comm-v1:hash32("community/v1", window.label, policy, algorithm, minMemberId)`
- `path-v1:hash32("path-evidence/v1", source, target, window.label, policy, depthBound)`. This is an ordered query and is not canonicalized.
- `sum-v1:hash32("semantic-summary/v1", kind, templateId, templateVersion, policy, window|"-", n, sorted subjects)`. The rendered text is not hashed.
- Spark run ID: use the existing `StableIds.runId`.

Spark analytics config fields (all required, no defaults), under `sparkAnalytics`:
- `iterations.{components, labelPropagation, kCore, bfs}`: each ≥1
- `sampling.{distanceSampleSize ≥1, distanceSeed ±2^53}`
- `paths.depthBound`: ≥1 and ≤ `iterations.bfs`
- `paths.benchmarkPairs`: ≥1 pair; valid researcher IDs; no self pair; no repeat in either order
- `partitions.{graph, output, shuffle}`: each ≥1
- `checkpointDir`: no whitespace, ≤2048 characters
- `maxRepresentativeWorkIds`: ≥1
- `maxTeamSize`: ≥2
- `driverRowLimit`: ≥1

FILES CREATED:
- modules/core/src/main/scala/org/scholarchain/core/AnalyticsModel.scala
- modules/core/src/main/scala/org/scholarchain/core/SemanticSummaryModel.scala
- modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala
- modules/core/src/main/scala/org/scholarchain/core/config/SparkAnalyticsConfig.scala
- modules/core/src/test/scala/org/scholarchain/core/AnalyticsFixtures.scala
- modules/core/src/test/scala/org/scholarchain/core/AnalyticsContractsSpec.scala
- modules/core/src/test/scala/org/scholarchain/core/config/SparkAnalyticsConfigSpec.scala

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/{CollaborationModel.scala (docs plus constant only), IdFormat.scala, SchemaVersions.scala, StableIds.scala}
- modules/core/src/main/scala/org/scholarchain/core/config/{ConfigLoader.scala, ConfigResolver.scala, ConfigSchema.scala}

COMMANDS RUN:
- `sbt -batch core/compile`: exit 0 (twice)
- `sbt -batch "core/testOnly org.scholarchain.core.AnalyticsContractsSpec"`: 1st run compile error (fixed); 2nd run 1 failure (a real weakness: fact "7" matched inside "0097"; fixed with whole-token matching); 3rd run exit 0, 65/65 passed
- `sbt -batch "core/testOnly org.scholarchain.core.config.*"`: exit 0, 137/137 passed
- `sbt -batch core/scalafmt core/Test/scalafmt core/test`: exit 0, core 730/730 passed
- `sbt -batch check` (output saved to the agent scratchpad `sbt-check.log`): EXIT=0
- Read-only Python checks on target/phase6 (link statuses, work-ID namespaces) and an independent Python script computing golden hashes (scratchpad `goldens.py`; it reproduces the existing fixture `coedge-v1:0f6040a2…`)
- grep for forbidden imports in core: 0 matches

TEST RESULTS: `sbt -batch check`, tree = HEAD 3321533f1be6d77ea619df1e6882357c5c7ab836 plus the uncommitted modules/core changes listed above. Finished 2026-11-11T03:34:56Z, EXIT=0. Real tail:
```
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 730, Failed 0, Errors 0, Passed 730
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[success] Total time: 306 s (0:05:06.0), completed Nov 10, 2026, 9:34:55 PM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[success] Total time: 1 s, completed Nov 10, 2026, 9:34:55 PM
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```
(730 is the core module. The gate marker was written by the build's `markTestRun`, not by me.)

VALIDATION RESULTS:
- Every new record has a round-trip test (byte-identical rewrite, schema version on the wire) and negative tests for each invariant.
- Golden IDs come from the independent Python implementation.
- Enum wire values are frozen.
- `SchemaVersions.all` is frozen (protects Hadoop run IDs); all new versions are unique and in `allKnown`.
- The new namespaces are not work, researcher or node IDs.
- The `config-v1` resolver output is unchanged (existing config specs pass, and the new section is rejected in a `config-v1` document).
- Core has no Spark, Hadoop, AWS or other-module imports (grep, 0 matches).
- scalafmt check is part of `sbt check` and passed.

ASSUMPTIONS:
1. Researcher identity has one CanonicalLink per mention per policy version (true in run-0109b636…); more than one is an integrity violation for Spark to count.
2. Non-LINKED nodes keep the Hadoop provisional ID `StableIds.identityId(mentionId)`.
3. Component and community anchors are the smallest member researcher ID in PairOrder order.
4. Path queries are ordered (source→target); config rejects the same pair in both orders.
5. Betweenness parameters stay in `config-v1` `bridge`, and windows and policy in `config-v1` `graph`.
6. The LoadManifest must include all four targets; whether a format suits a target is decided by storage-engineer.
7. The participation-coefficient formula (weighted or unweighted) is spark-engineer's to define and document under `measureVersion`. Core checks only the bounds that hold for both.
8. `SemanticSummary.MaxRenderedTextLength` = 8192 and `InvariantFailure.MaxSampleKeys` = 20 are my chosen bounds.

RISKS:
- Hook block, verbatim, from a read-only status command whose text contained the marker path together with a `==>` pattern. Nothing was written; I removed the path and did not retry it:
  "BLOCKED by .claude/hooks/guard-dangerous.sh / What: writing the test marker .claude/.last-test-run directly / Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook. / Instead: Run `sbt check` and let the PostToolUse hook record it."
- Contract change surface: everything is additive. The only stricter predicate is `IdFormat.isWorkId` / `isNamespacedId`, which now reject the `comp-v1`, `comm-v1`, `path-v1` and `sum-v1` namespaces.
  - Consumers: modules/spark (new consumer of every new contract); modules/storage and modules/storage-api (Phase 7: LoadManifest and the record contracts); modules/rag (Phase 8: SemanticSummary, PathEvidence); modules/services (config loader API).
  - modules/hadoop and modules/entity-resolution: unchanged versions and run IDs; they use `isWorkId`, and every namespace in their outputs is unaffected (checked on the Phase 4 outputs).
  - tests/adversarial: compiles and passes.
- `ConfigResolver` was refactored internally; its public signatures are unchanged.
- The whole-token text check in SemanticSummary will reject a template that renders a value differently from its fact string. That is intentional.

MANUAL ACTION REQUIRED: none. Please note for the human: the Spark config is a separate document rather than a `config-v1` section (decision 1), and this departs from the work order's "like the other config sections".

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: Contract tests and `sbt check` (passed above), then the `code-reviewer` verdict on this diff. Then P6-WO-02 (spark-engineer) consumes these contracts. Consumers to brief: modules/spark now; modules/storage and storage-api (Phase 7), modules/rag (Phase 8), modules/services (config loader).
