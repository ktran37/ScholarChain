# P7-WO-01b domain-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Logs copied from `modules/core/target/p7-wo-01b/` (gitignored; the guard blocked the agent's write to the session scratchpad as outside its territory) to `verification/p7-wo-01b/`.
- `sbt-check.log`: 0 `[error]` lines; `[success] Total time: 731 s ... 10:42:35 PM`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; no Scala file newer than the log.
- Mutation logs r1 to r8: Failed 6, 5, 3, 5, 3, 3, 2, 3 of 49, matching the report.
- Orchestrator note on ASSUMPTION 1: the work order said Work `authorCount >= 1`, taken from review round 2 finding 1. Finding 1 asked for "the same value ranges as the record validators"; the agent reports the WorkRecord validator allows an empty author list, so `>= 0` matches the intent. Sent to code-reviewer to confirm; no human decision unless the reviewer disagrees.

```text
STATUS: DONE
OWNER: domain-engineer
WORK ORDER: P7-WO-01b. In modules/core only: Neptune openCypher CSV layouts for HAS_TOPIC (from WorkTopicLink) and AFFILIATED_WITH (with a new versioned core edge record, stable ID, validator, Contracts round-trip); review round 2 finding 1 (validateFile enforces the record validators' ranges) and finding 2 (chars <= U+0020 at a value's edge force quoting). SchemaVersions.all and every existing ID formula unchanged. Prove each change with mutations.

DECISIONS:
- Record AffiliationEdge, schema version affiliation-edge-v1, in new SchemaVersions.graphEdges (part of allKnown); not in `all` (still 23) and not in `analytics` (still 22), following how Phase 6 kept `analytics` apart.
- Fields: edgeId, researcherId, institutionId, basis (AUTHOR_ENRICHMENT | RESEARCHER_RECORD), source, sourceAuthorId, inAffiliationHistory, lastKnown, years, policyVersion, provenance. years = source AuthorAffiliation.years unchanged; no window invented; firstYear/lastYear are the list ends. RESEARCHER_RECORD carries no source, flags or years (CanonicalResearcher.affiliationIds has none).
- Source-evidence pointer: author-enrichment/<source id>/<Percent.encode(sourceAuthorId)> or researcher/<researcherId>. One edge per asserting record and institution.
- New StableIds (added, none changed): affiliatedWithEdgeId = graphEdgeId(AFFILIATED_WITH, researcherId, institutionId, policy, [pointer]); hasTopicEdgeId = graphEdgeId(HAS_TOPIC, workId, topicId, policy, [workId, source.id]) (source included because the WorkTopicLink key is (workId, topicId, sourceDataset)). Policy = run graph policy.
- Headers:
  HAS_TOPIC: :ID,:START_ID,:END_ID,:TYPE,score:Double,rank:Int,source:String,policyVersion:String,runId:String
  AFFILIATED_WITH: :ID,:START_ID,:END_ID,:TYPE,basis:String,source:String,sourceAuthorId:String,inAffiliationHistory:Bool,lastKnown:Bool,firstYear:Int,lastYear:Int,years:String,sourceEvidence:String,policyVersion:String,runId:String
- New API: NeptuneCsv.HasTopicEdges, AffiliatedWithEdges, hasTopicRow(link, graphPolicyVersion), affiliatedWithRow(edge). NeptuneCsv.layouts now 10 entries (two appended).
- Cross-field checks: HAS_TOPIC (:ID recomputed, run policy, endpoint kinds work -> topic, source id); AFFILIATED_WITH (endpoint kinds researcher -> institution, basis rules, years Ints in range strictly ascending, firstYear/lastYear equal list ends or empty, sourceEvidence equals pointer, :ID recomputed, run policy); duplicate :ID refused for both.
- Finding 1, private valueViolations: runId is a run ID; confidence in [0, 1] (Researcher identityConfidence, AUTHORED resolutionConfidence, HAS_TOPIC score); year 1000..9999 (Work and AUTHORED year, AFFILIATED_WITH firstYear/lastYear); not negative (Work authorCount, HAS_TOPIC rank); source a SourceType id; basis an AffiliationBasis name; format of Work venueId, doi, arxivId, Institution countryCode, Topic parentTopicId. Validator.ArxivRe and CountryRe changed from private to private[core].
- Finding 2: edgeSpace also treats any char <= U+0020 as edge whitespace; U+007F and inner control chars stay bare.

UPSTREAM FIELDS SPARK-ENGINEER MUST READ (P7-WO-02):
- HAS_TOPIC: Hadoop export <hadoopRun>/work-topic-links/part-* (core WorkTopicLink, work-topic-link-v1, Contracts.read): workId, topicId, score, rank, provenance.sourceDataset, provenance.runId; plus the existing topics export and exported Work nodes to drop links with an unexported endpoint. WorkTopicLink.workId is the Hadoop work ID; links on a non-representative merged work need a drop record or an explicit re-key decision.
- AFFILIATED_WITH, AUTHOR_ENRICHMENT: Hadoop export <hadoopRun>/enrichment/part-* (core AuthorEnrichment, author-enrichment-v1): source, sourceAuthorId, affiliations[].institutionId, affiliations[].years, institutionIds (last known), orcid only if used for the join. Join to Spark's researcher table (CanonicalResearcher: researcherId, externalIds("openalex")); the join rule is spark's identity decision. Plus the existing institutions export.
- AFFILIATED_WITH, RESEARCHER_RECORD: CanonicalResearcher.affiliationIds; CanonicalTablesJob.scala:515 always writes Vector.empty today, so 0 rows.
- Every edge row: policyVersion = LoadManifest.graphPolicyVersion; provenance with SchemaVersions.AffiliationEdge.

FILES CREATED:
- modules/core/src/main/scala/org/scholarchain/core/AffiliationModel.scala
- modules/core/src/test/scala/org/scholarchain/core/GraphEdgeLayoutsSpec.scala

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/NeptuneCsv.scala
- modules/core/src/main/scala/org/scholarchain/core/SchemaVersions.scala
- modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
- modules/core/src/main/scala/org/scholarchain/core/Validator.scala
- modules/core/src/test/scala/org/scholarchain/core/NeptuneCsvSpec.scala (header and name literals; the "no layout" example is now RESOLVES_TO)

COMMANDS RUN:
- sbt -batch core/compile: exit 0
- python3 -I -c (inline independent hash32 and graphEdgeId; reproduced the existing AUTHORED literal ge-v1:cc7a0ed6...; independent-ge-v1-literals.log): exit 0
- sbt -batch "core/testOnly ...GraphEdgeLayoutsSpec ...NeptuneCsvSpec": exit 0, 49 passed
- sbt -batch core/test: exit 0, 818 passed
- sbt -batch core/scalafmt core/Test/scalafmt: exit 0
- 8 mutation rounds of the two specs: exit 1 each, as intended
- sbt -batch core/test after the reverts: exit 0, 818 passed
- sbt -batch check (background): SBT_CHECK_EXIT=0
- Read-only grep, git status/diff, cp to baseline/, cmp, shasum: exit 0

TEST RESULTS:
- sbt-check.log: 1407 lines, 0 [error], started 2026-11-12T04:30:20Z; last source edit 04:29:49Z; no Scala file newer than the log.
    [info] Passed: Total 818, Failed 0, Errors 0, Passed 818
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 67, Failed 0, Errors 0, Passed 67
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 731 s (0:12:11.0), completed Nov 11, 2026, 10:42:35 PM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
  Core 801 -> 818; other counts unchanged.
- Mutations: R1 Failed 6 (control-char rule off; HAS_TOPIC :ID recompute off; AFFILIATED_WITH :END_ID accepts a researcher; RESEARCHER_RECORD lastKnown rule off). R2 Failed 5 (confidence range; firstYear/lastYear consistency; record edgeId recompute). R3 Failed 3 (HAS_TOPIC run policy; sourceEvidence pointer; affiliation-edge-v1 left out of allKnown). R4 Failed 5 (year range; source dropped from hasTopicEdgeId). R5 Failed 3 (authorCount and rank; basis value). R6 Failed 3 (Work venueId format; years ascending). R7 Failed 2 (countryCode; HAS_TOPIC :END_ID accepts an institution). R8 Failed 3 (Topic parentTopicId; DERIVED-source rule).
- Reverts with Edit; each round log ends "NeptuneCsv/AffiliationModel/SchemaVersions/StableIds IDENTICAL"; final sha256 equal to baseline.sha256 (NeptuneCsv 0ab1afe9..., AffiliationModel 87fc1922..., SchemaVersions ee5f72d0..., StableIds 4a781faa...).

VALIDATION RESULTS: scalafmtCheckAll passed; SchemaVersions.all unchanged (23, asserted); no existing ID formula changed; no Hadoop, Spark, AWS or new library in core; no module outside core references the new API (grep exit 1); GraphEdgeLayoutsSpec.scala has 17 tests.

ASSUMPTIONS:
1. DEVIATION from item 3: Work authorCount enforced as >= 0, not >= 1, because the WorkRecord validator allows an empty author list and the Hadoop EMPTY_TEAM counter exists. >= 1 would be a work-v1 record-contract change.
2. neptune-opencypher-csv-v1 kept with layouts added, because it has never been committed or released; v2 if treated as released.
3. Neptune accepts Bool as "true"/"false" and a comma-joined years String (not verified against the service).
4. HAS_TOPIC rows carry the link's own provenance.runId (the Hadoop run).

RISKS:
- Contract change (law 12): modules/spark exports 10 layouts using hasTopicRow, affiliatedWithRow and AffiliationEdge; validateFile is stricter; field() quotes values with edge control chars. modules/storage and storage-api see 10 layout names; affiliation-edge-v1 is a known manifest schema. tests/adversarial. hadoop and entity-resolution unaffected.
- The enrichment-to-researcher join is unspecified in core; a wrong join gives wrong edges that still validate.
- RESEARCHER_RECORD gives zero rows until Spark fills affiliationIds.
- Guard block (verbatim): "BLOCKED by .claude/hooks/guard-dangerous.sh / What: domain-engineer may not write /private/tmp/claude-501/-Users-ktran--claude-spares-spare-zp4tmC/46022004-9fa2-41b0-a696-d35a14152817/scratchpad/ids.py (outside its owned territory) / Why: One artifact class has exactly one owning agent; domain-engineer owns only: ^modules/core/ / Instead: Decline, report BLOCKED-ON OWNER ...". Not recreated; literals computed with an inline python3 -I -c that writes no file. Logs written by shell redirection under modules/core/target/p7-wo-01b/.
- Stop hook blocked stops while the background check ran (expected); marker not touched; the build recorded it.

MANUAL ACTION REQUIRED: copy the logs into docs/agent-runs/phase-07/ (done by the orchestrator); decide ASSUMPTION 1.

BLOCKED-ON OWNER: none. Follow-up: spark-engineer (P7-WO-02) builds the HAS_TOPIC and AFFILIATED_WITH tables from the inputs above.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer review of P7-WO-01b; then P7-WO-02.
```
