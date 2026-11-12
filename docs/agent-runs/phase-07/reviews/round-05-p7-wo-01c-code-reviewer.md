# Code review round 5: P7-WO-01c (repair 02 step A, core join basis)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE WITH CONDITIONS** (APPROVE in two-way terms: modules/core needs no further edit). Conditions are for downstream orders. No HIGH.

## Checks

1. Join-basis contract: four defaulted fields after `provenance` (AffiliationModel.scala:133-136). Identifiers match producers: `joinMentionId` = `MentionState.mentionId` feeding `AuthorshipRecord` (HEAD CanonicalTablesJob.scala:36, ~:431); `joinLinkId` = `MentionState.linkId` (:46, :323); `joinDecisionIds` = ACCEPTED decision IDs of a LINKED mapping (:316-324). Enough to audit and cite. Validator rules AffiliationModel.scala:204-301 (wired :425-435), correct and complete for one record. CSV: four optional columns (NeptuneCsv.scala:322-325), renderer (:641-644), value check (:737-739), cross-field reuses `joinViolations` (:899-909). Round-trip byte for byte (GraphEdgeLayoutsSpec.scala:130-136, :293-297); wire tails (:277-292); legacy read (:315-325).
2. TRANSITION acceptable temporarily; fail-safe (no mapping fields without a join, :237, mutation f06). Follow-up not scheduled (finding 2).
3. Design: String `researcherJoin` justified (RunOutputs.scala:310 compile error; same wire format; scaladoc :34-37). Single basis with canonical precedence (:265-273) and smallest-mention tie-break sound. Edge ID unchanged correct (scaladoc :93-97; test :298-312).
4. HAS_TOPIC derived refused in renderer (NeptuneCsv.scala:605-609) and file check (:729-730); WorkTopicLink still valid (test :645-662). `years` wording fixed (AffiliationModel.scala:68-69, :102-105; NeptuneCsv.scala:305-312). Layout list fixed.
5. SchemaVersions and StableIds sha256 equal the P7-WO-01b baseline; mtimes before the first P7-WO-01c edit; five ID literals (GraphEdgeLayoutsSpec.scala:19-23) equal the independent computation; `all.size == 23` (:453).
6. Mutation logs f02, f12, f12b, f15 match; f12 survival disclosed honestly (mutation-f12.log:26), f12b caught (:805; mutation-f12b.log:11). Last revert 06:31:17Z, check started 06:31:43Z, `SBT_CHECK_EXIT=0`.

## Findings

1. **MEDIUM (condition on step B).** Step-B guidance selects `m.nodeId == Some(researcherId)` and `joinDecisionIds = m.decisionIds` without requiring `m.status == LINKED`. For a non-LINKED link job 1 keeps `linkId`, copies decisionIds unfiltered, points to the provisional singleton, and still writes an AUTHORED row (HEAD CanonicalTablesJob.scala:326-332, :427). A CANDIDATE or AMBIGUOUS position could join a singleton with non-ACCEPTED decision IDs, passing every core rule. Fix: step B requires status LINKED (ACCEPTED only). Owner: orchestrator, spark-engineer. **Routed by the orchestrator to the running step B on 2026-11-12.**
2. **LOW (condition: schedule step C).** TRANSITION accepts an AUTHOR_ENRICHMENT edge with no join (AffiliationModel.scala:236-237). The follow-up must test: (a) record `researcherJoin = None` gives MISSING_FIELD at `researcherJoin` via validator, `Contracts.write` and `Contracts.read`; legacy-JSON test reversed for AUTHOR_ENRICHMENT; ORCID enrichment valid only with MENTION_MAPPING; (b) CSV empty `researcherJoin` gives MISSING_FIELD at `record[1].researcherJoin`, `affiliatedWithRow` refuses; (c) RESEARCHER_RECORD with no join stays valid; (d) every acceptance test flipped, TRANSITION text removed (:85-87, :236); (e) a mutation restoring TRANSITION fails tests; (f) full `sbt check` passes and the step-B real-sample AFFILIATED_WITH files pass `validateFile` under the stricter rule (0 edges without a basis, counts per basis). Must land before P7-WO-05 loads and before the Phase 7 gate. Owner: orchestrator schedules; domain-engineer after step B. **Scheduled as repair 02 step C.**
3. **LOW.** Cross-file join checks unrouted (joinMentionId has an AUTHORED row from `:START_ID`, link equals `joinLinkId`, decisions ACCEPTED). Fix: job-12 invariant (spark-engineer) and/or loader check (storage-engineer). **Routed: job-12 invariant to the running step B; loader re-check to P7-WO-05.**
4. **LOW.** `neptune-opencypher-csv-v1` changed in place (AFFILIATED_WITH 15 -> 19 columns); P7-WO-02 sample-run evidence no longer passes `validateFile`. Nothing loaded. **Orchestrator: recorded as superseded in run-status.md; step B regenerates it.**
5. **NIT.** Canonical-ID rule exists twice (AffiliationModel.scala:192-197 and LoaderEdgesJob.canonicalIdOf); fails closed. **Routed to step B: call the core function.**
6. **NIT.** Unknown or null `researcherJoin` returns before the join-field checks (:238-245); diagnostics only. Owner: domain-engineer (optional, step C).
7. **NIT.** f12 effectively an equivalent mutant (value check only sets the diagnostic code); disclosure honest, coverage sufficient. No action.
8. **NIT.** String-typed `researcherJoin` enforced only by validation; a Parquet write bypassing `Contracts` could store an invalid string. Optional later: SparkType for `ResearcherJoin` and a typed field.

## Blocks (verbatim; not rephrased)

- "command not on the code-reviewer read-only allowlist: grep -n "AFFILIATED_WITH join rule" -A 60 .../run-status.md"
- "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 show HEAD:modules/spark/src/main/scala/org/scholarchain/spark/jobs/CanonicalTablesJob.scala"
- "piped command not allowed for code-reviewer: sed -n 1p"
- "compound, substituting, redirecting, or escaping command for code-reviewer"
- "command not on the code-reviewer read-only allowlist: grep -n -A6 "def canonicalIdOf" .../LoaderEdgesJob.scala"
