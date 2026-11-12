# Code review round 6: repair 02 step B (spark-engineer)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE WITH CONDITIONS** (APPROVE in two-way terms: modules/spark needs no further edit for step B). Nothing HIGH or MEDIUM. Condition: the full `sbt check` and `validateFile` re-run that step C already requires.

## Routed items (all CLOSED)

- **Human "graph-backed only":** `in.allSourceWorks` gone from LoaderEdgesJob.scala; rule 2 (:476-518) uses `t.works` with job 1's `t.mentions` and `t.authored`; `graphMapping` (:185-208) requires a node, no reject reason, status LINKED (:195), no link issue, a link, decisions equal to `AcceptedLinks.perLink` (:201-202), an AUTHORED row to the node (:203), a LINKED target (:204); rule 1 calls core `canonicalResearcherId` (:469-474). Mutation R7 fails 2 tests (mutation-r7.log:11, :31).
- **Round 4 finding 1 (blocking):** each case tested and mutated: no job 1 mapping (LoaderEdgesSpec.scala:177-215, :286-289), non-LINKED target (:528-536; G6), ambiguous (:279, :291-293; C3), F1 (:198; R8), canonical match (P1), join basis (:346-397; C1, C2, R11). `graphMapping` 15 cases (:461-541); non-LINKED as job 1 writes it (:543-564); R9 makes u:X join its UNRESOLVED singleton and fails (mutation-r9.log:18, :38, :52-104). Job 1's own link checks end as UNLINKED plus a link issue (CanonicalTablesJob.scala:293-307, :59-66).
- **Round 4 finding 2:** fields set at :656-659; precedence and smallest mention :226-235 (matches AffiliationModel.scala:82-84, :265-273); invariant :850-856; real sample CANONICAL_ID 23, MENTION_MAPPING 27.
- **Round 4 finding 3:** labels :744-804; test asserts no "selected"/"other" (:323-331).
- **Round 4 findings 7, 10, 11, 12:** README memory note; test renamed (:405-414); 30 differing fields all Parquet `contentHash` (sample-run-compare.txt:61-93); categories unchanged and explained (optional).
- **Round 4 finding 8:** closed on the report's word; the one guard block (compare_r2.py Write) was not retried.
- **Round 4 finding 9:** move to `representativeWorkId` (:343-363); tie-break `(moved, json)` (:399, :411; L11 vs L12); drop records name the original work (:422, :429); counters (:720-738); invariant (:819-826) meaningful (CanonicalTablesJob.scala:228); provenance kept (test :106-109); P5, P6. Fixture-only (0 merged works on the sample).
- **Round 5 finding 1:** status :195, ACCEPTED equality :202; G2, G4, R9.
- **Round 5 finding 3:** `mentionMappingViolations` (:252-281), counter (:862-874); test 9 failing and 1 correct (:619-708); R10 invariant fires with count 2 (mutation-r10.log:15-24); real sample 27 checked, 0 violations.
- **Round 5 finding 5:** `canonicalIdOf` removed; core function called (:471).

## Phase 6 compatibility and evidence

Run ID and configHash equal the first P7-WO-02 run; 0 of 32 Phase 6 recordDigests differ; `published-in` unchanged (sample-run-compare.txt:3-5); determinism equal for 57 digests and 22 text hashes; check started 07:19:24Z after the last mutation, `SBT_CHECK_EXIT=0`, spark 86/86 (sbt-check.log:1392-1412); revert logs all OK; mutation logs r7-r10 read in full.

## Findings

1. **LOW.** The cross-check does not confirm the named mention carries the author ID (LoaderEdgesJob.scala:259-273; compare_r2.py:135-145): a producer bug naming another LINKED mention of the same researcher would pass. Guarded today by end-to-end tests (C2). Owner: spark-engineer (optional) or storage-engineer. **Routed to P7-WO-05 loader re-check.**
2. **NIT.** Rule 1 does not check target status (:469-474); safe today (`openalex:` nodes come only from LINKED canonical IDs). Optional LINKED filter. Owner: spark-engineer (optional; recorded, not routed).
3. **NIT.** AffiliationModel.scala:189 scaladoc still names the deleted `canonicalIdOf`. Owner: domain-engineer. **Sent to the running step C.**
4. **NIT (process).** Mutation logs hold sbt output only, not the mutated code; mutation contents rest on the report text.

## Blocks (verbatim; Read used instead)

- "command not on the code-reviewer read-only allowlist: grep -n -e "AFFILIATED_WITH join rule" -e "Superseded evidence" -e "^## " .../run-status.md"
- "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --short -- modules/spark"
- "command not on the code-reviewer read-only allowlist: grep -h -e "MUTATION" -e "==== " -e "Failed:" -e "Passed:" -e "SBT_EXIT" -e "^==" .../mutation-r1.log"
- "command not on the code-reviewer read-only allowlist: grep -n -e "researcherJoin" ... .../LoaderExportSpec.scala"
