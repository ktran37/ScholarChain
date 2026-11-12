# P7-WO-01c (repair 02 step A) domain-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Logs copied from `modules/core/target/p7-wo-01c/` to `verification/p7-wo-01c/` (42 files incl. `superseded-v1/`).
- `sbt-check.log`: 0 `[error]`; `[success] Total time: 852 s ... 12:45:59 AM`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started`.
- Mutations f01..f15 and f12b: all Failed as reported; f12 Passed 56/56 (survived, disclosed), f12b caught.
- sha256 prefixes now: AffiliationModel 16652842, NeptuneCsv 195b2dc7, SparkManifestModel a24d68e9; SchemaVersions ee5f72d0 and StableIds 4a781faa equal to the P7-WO-01b baseline (no ID formula or `all` change).

```text
STATUS: DONE
OWNER: domain-engineer
WORK ORDER: P7-WO-01c / repair 02 step A, modules/core only. (1) Join basis on AffiliationEdge (affiliation-edge-v1 in place) with validator, round-trip, AFFILIATED_WITH CSV layout and cross-field checks. (2) Refuse source `derived` for HAS_TOPIC rows. (3) Reword the `years` scaladoc. (4) Fix the stale layout list in SparkManifestModel.scala:674. SchemaVersions.all and every ID formula unchanged.

DECISIONS:
- New defaulted fields after `provenance` (Spark's positional constructor still compiles): researcherJoin: Option[String] = None (wire value CANONICAL_ID | MENTION_MAPPING); joinMentionId: Option[String] = None; joinLinkId: Option[String] = None; joinDecisionIds: Vector[String] = Vector.empty.
- New enum ResearcherJoin { CANONICAL_ID, MENTION_MAPPING } with .wire and fromWire; AffiliationEdge.join (typed view); AffiliationEdge.canonicalResearcherId(source, sourceAuthorId): OPENALEX only, `openalex:<id>` when a valid researcher ID (same rule as LoaderEdgesJob.canonicalIdOf).
- researcherJoin is a String, not the enum: the first check failed to compile Spark, RunOutputs.scala:310 "No given instance of type org.scholarchain.spark.SparkType[Option[org.scholarchain.core.ResearcherJoin]]" (SparkType instances live in Export.scala, spark-engineer's). Wire format is string either way.
- Identifiers for a mention mapping (all already output by the resolver and job 1): joinMentionId = graph mention ID (am-v1) = AuthorshipRecord.mentionId = MentionState.mentionId; joinLinkId = CanonicalLink.linkId (cl-v1) = MentionState.linkId; joinDecisionIds = ACCEPTED decision IDs (rd-v1) = MentionState.decisionIds.
- Rules (AffiliationEdge.joinViolations, shared by Contracts and the CSV check): RESEARCHER_RECORD carries no join fields; AUTHOR_ENRICHMENT with no join (TRANSITION) accepted but with no join* field; CANONICAL_ID requires researcherId == canonicalResearcherId(source, sourceAuthorId) and no mention, link or decision; MENTION_MAPPING requires an am-v1 mention, a cl-v1 link, at least one rd-v1 decision strictly ascending; MENTION_MAPPING refused when researcherId is the author's own canonical ID (canonical takes precedence); any other researcherJoin string or Some(null) refused at `researcherJoin`.
- One basis per edge (producer rule, documented): CANONICAL_ID when it holds; otherwise the graph mapping with the smallest joinMentionId.
- Edge ID formula unchanged (the basis says how the endpoint was found, not what the edge states; one enrichment author joins at most one researcher). Literal ge-v1:9f9af33e... still asserted.
- AFFILIATED_WITH header:
  :ID,:START_ID,:END_ID,:TYPE,basis:String,source:String,sourceAuthorId:String,researcherJoin:String,joinMentionId:String,joinLinkId:String,joinDecisionIds:String,inAffiliationHistory:Bool,lastKnown:Bool,firstYear:Int,lastYear:Int,years:String,sourceEvidence:String,policyVersion:String,runId:String
  (four new optional columns; joinDecisionIds comma-joined and quoted when it holds more than one; the CSV check applies the same join rules with :START_ID as the researcher).
- HAS_TOPIC: hasTopicRow refuses a derived link (INVALID_VALUE at provenance.sourceDataset); validateFile refuses source=derived (INVALID_VALUE at record[n].source). WorkTopicLink and hasTopicEdgeId unchanged.
- Docs: `years` = observed years, not an interval; firstYear/lastYear only the list ends; several edges per pair, counts need DISTINCT. SparkManifestModel lists all ten layouts.

FIELDS SPARK-ENGINEER MUST FILL (step B) on every AUTHOR_ENRICHMENT edge:
- researcherJoin = Some(ResearcherJoin.CANONICAL_ID.wire) when AffiliationEdge.canonicalResearcherId(e.source, e.sourceAuthorId) == Some(researcherId); joinMentionId None, joinLinkId None, joinDecisionIds empty.
- Otherwise researcherJoin = Some(ResearcherJoin.MENTION_MAPPING.wire): the job-1 MentionState m with the smallest mentionId among graph-backed mappings (m.nodeId == Some(researcherId), with an AUTHORED edge) carrying the author ID; joinMentionId = Some(m.mentionId), joinLinkId = m.linkId (must be Some), joinDecisionIds = m.decisionIds (non-empty, sorted).
- RESEARCHER_RECORD: leave defaults.
- Optional: replace LoaderEdgesJob.canonicalIdOf with AffiliationEdge.canonicalResearcherId.

FILES CREATED: none in source. Evidence and helper scripts under modules/core/target/p7-wo-01c/ (run-round.sh, check-revert.sh, baselines, pre/, superseded-v1/, mutation logs, run logs, sbt-check.log, sbt-check.started, unchanged-ids.sha256, old-affiliated-block.txt).

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/AffiliationModel.scala
- modules/core/src/main/scala/org/scholarchain/core/NeptuneCsv.scala
- modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala (scaladoc only)
- modules/core/src/test/scala/org/scholarchain/core/GraphEdgeLayoutsSpec.scala
- modules/core/src/test/scala/org/scholarchain/core/NeptuneCsvSpec.scala (header literal)

COMMANDS RUN:
- sbt -batch "core/testOnly GraphEdgeLayoutsSpec NeptuneCsvSpec": exit 0 (56 passed)
- sbt -batch core/scalafmt core/Test/scalafmt core/scalafmtCheck core/Test/scalafmtCheck + specs: exit 0
- sbt -batch check (first, enum-typed version): exit 1, Spark compile error quoted above; fixed
- sbt -batch core/scalafmt core/Test/scalafmt specs Test/compile: exit 0 (Spark main and test compiled)
- Mutation rounds, superseded m01..m14: exit 1 each; revert sha checks exit 0
- Mutation rounds, final f01..f11, f12b, f13..f15: exit 1 each; f12: exit 0 (survived); every revert SHA_CHECK_EXIT=0
- sbt -batch core/test: exit 0
- sbt -batch check (background, final): SBT_CHECK_EXIT=0
- Read-only grep, sed, diff, cmp, shasum, cp to target/: exit 0

TEST RESULTS:
- core/test: "Passed: Total 825, Failed 0, Errors 0, Passed 825" (was 818); GraphEdgeLayoutsSpec 24 tests; with NeptuneCsvSpec 56.
- sbt-check.log, started 2026-11-12T06:31:43Z after the last source edit, 0 [error]:
    [info] Passed: Total 825, Failed 0, Errors 0, Passed 825
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 80, Failed 0, Errors 0, Passed 80
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 852 s (0:14:12.0), completed Nov 12, 2026, 12:45:59 AM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
- Final mutations (Failed of 56): f01 CANONICAL_ID accepts any researcher 3; f02 precedence off 2; f03 empty decision list 2; f04 CANONICAL_ID names mention/link/decision 2; f05 RESEARCHER_RECORD carries a join 2; f06 no-join allows mapping fields 2; f07 mention format 2; f08 link format 2; f09 decision order 2; f10 CSV skips join rules 1; f11 renderer drops joinDecisionIds 2; f12b CSV researcherJoin value unchecked 1; f13 CSV accepts HAS_TOPIC derived 1; f14 hasTopicRow accepts derived 1; f15 unknown join string 1. f12 first survived (record rule reported the same INVALID_VALUE); a RESEARCHER_RECORD "OTHER" case was added and f12b caught it.
- Final sha256: AffiliationModel 16652842..., NeptuneCsv 195b2dc7..., SparkManifestModel a24d68e9..., GraphEdgeLayoutsSpec 4d40295a..., NeptuneCsvSpec 6034adf2....

VALIDATION RESULTS: scalafmtCheckAll passed; SchemaVersions.scala ee5f72d0... and StableIds.scala 4a781faa... identical to the P7-WO-01b baseline (`all` = 23, no ID formula change); no Hadoop, Spark, AWS or new library in core; Spark main and test compile against the new core; items 3 and 4 doc-only.

ASSUMPTIONS:
1. TRANSITION: an AUTHOR_ENRICHMENT edge without researcherJoin is still valid until step B; making it required is a one-rule core follow-up.
2. Canonical-ID rule mirrors Spark (OPENALEX only); widening it is an identity decision.
3. Single-basis precedence and smallest-mention tie-break are the agent's contract decision (a list of all mappings has no length bound).
4. affiliation-edge-v1 and neptune-opencypher-csv-v1 changed in place (unreleased); older records without the new keys still read with no join (tested).

RISKS:
- Contract change (law 12): modules/spark (four more AffiliationEdge columns; 19-column AFFILIATED_WITH header; derived refused); modules/storage and storage-api (new header; the cross-file check that joinMentionId has an AUTHORED row to :START_ID is the loader's job); tests/adversarial compiles; modules/rag may filter on researcherJoin; hadoop and entity-resolution unaffected.
- Until step B and the follow-up, edges may lack a join basis.
- No guard blocks. Stop hook blocked stops while the background check ran ("BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes."); marker untouched; the build recorded the gate.
- Mutation scripts run with `sh` from modules/core/target/; all source mutations and reverts made with Edit only.

MANUAL ACTION REQUIRED: copy the logs into docs/agent-runs/phase-07/ (done by the orchestrator).

BLOCKED-ON OWNER: spark-engineer (step B): fill the four join fields as specified.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer review of P7-WO-01c; repair 02 step B; then a domain-engineer follow-up making researcherJoin required for AUTHOR_ENRICHMENT.
```
