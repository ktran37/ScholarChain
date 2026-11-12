# Repair 02 step B spark-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Logs copied from `modules/spark/target/p7-wo-02-r2/` to `verification/p7-wo-02-r2/` (35 files); sample-run manifests to `verification/p7-wo-02-r2/sample-run-manifests/`.
- `sbt-check.log`: 0 lines starting `[error]`; `[success] Total time: 858 s ... 1:33:47 AM`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started`.
- Mutation logs r1..r11: Failed 3, 5, 4, 4, 5, 3, 2, 2, 4, 2, 2 of 10, matching the report.
- Independent count of `neptune/AFFILIATED_WITH/part-00000.csv` (Python csv module): 1 header, 50 rows, researcherJoin MENTION_MAPPING 27, CANONICAL_ID 23, matching the report.
- Orchestrator observation routed to P7-WO-05: each `neptune/<layout>/` directory also holds `_SUCCESS`, `._SUCCESS.crc` and `.part-*.crc`.
- This run replaces the superseded `verification/p7-wo-02/` for the gate.

```text
STATUS: DONE
OWNER: spark-engineer
WORK ORDER: Repair 02 step B for P7-WO-02, modules/spark only. (1) Graph-backed only: AFFILIATED_WITH rule 2 uses only job 1's mention mappings plus rule 1 (canonical ID via core AffiliationEdge.canonicalResearcherId); all-source-works path removed; ambiguous authors dropped and counted. (2) Record it: researcherJoin, joinMentionId, joinLinkId, joinDecisionIds on every AUTHOR_ENRICHMENT edge per the P7-WO-01c report. Round 4 findings 1, 3, 9, 7, 10, 11 (12 optional), 8. Round 5 additions: finding 1 (LINKED with ACCEPTED decisions only), finding 3 (cross-file MENTION_MAPPING invariant with counter), finding 5 (one canonical-ID definition). Re-run real sample and determinism double run.

FILES CREATED:
- modules/spark/target/p7-wo-02-r2/ (gitignored evidence): run-round.sh, check-revert.sh, compare_r2.py, baseline/ (copies and baseline.sha256), mutation-r1..r11.log, revert-r1..r11.log, test-1.log, spark-test-1.log, scalafmt.log, sample-run.log, sample-run-2.log, sample-run/, sample-run-2/, sample-run-compare.txt, sbt-check.started, sbt-check.log
- No new source file.

FILES MODIFIED (Edit or Write only; scalafmt through sbt):
- modules/spark/src/main/scala/org/scholarchain/spark/jobs/LoaderEdgesJob.scala
- modules/spark/src/main/scala/org/scholarchain/spark/SparkSupport.scala (LoaderEdgesRule spark-loader-edges/1 -> /2; not part of the run ID)
- modules/spark/src/main/scala/org/scholarchain/spark/RunOutputs.scala (loaderEdgesLimitation)
- modules/spark/src/test/scala/org/scholarchain/spark/LoaderEdgesSpec.scala (rewritten, 10 tests)
- modules/spark/src/test/scala/org/scholarchain/spark/LoaderExportSpec.scala (CSV join columns)
- modules/spark/src/test/scala/org/scholarchain/spark/ExportSpec.scala (invariant count; job 12 now 6)
- modules/spark/README.md
- CanonicalTablesJob.scala: changed only during mutation round 8 and reverted; sha256 equals the baseline.

COMMANDS RUN (logs in modules/spark/target/p7-wo-02-r2/):
- sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.LoaderEdgesSpec" (test-1.log): exit 0, 10/10, 0 warnings
- sbt -batch sparkAnalytics/test (spark-test-1.log): exit 0, 86/86
- sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/scalafmtCheck sparkAnalytics/Test/scalafmtCheck: exit 0
- shasum -a 256 and cp into baseline/: exit 0
- sh run-round.sh r1..r11: SBT_EXIT=1 each; revert with Edit and sh check-revert.sh: SHA_CHECK_EXIT=0 each (7 files OK); final cmp of all 7 files identical
- LocalRun twice into sample-run and sample-run-2: exit 0 both
- python3 -I compare_r2.py (read-only; one wrong CSV column name fixed and re-run): exit 0
- sbt -batch check, background (sbt-check.log): SBT_CHECK_EXIT=0
- Read-only git status, grep, sed, diff, find: exit 0

TEST RESULTS:
- sbt -batch check: started 2026-11-12T07:19:24Z after the last edit; 1412 lines, 0 lines starting [error]:
    [info] Passed: Total 825, Failed 0, Errors 0, Passed 825
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 86, Failed 0, Errors 0, Passed 86
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 858 s (0:14:18.0), completed Nov 12, 2026, 1:33:47 AM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
  sparkAnalytics 80 -> 86.
- Mutations (LoaderEdgesSpec, 10 tests per round):
  R1 3/10: G1 reject-reason check removed; V1 cross-check ignores the AUTHORED row; P5 HAS_TOPIC links not moved.
  R2 5/10: G2 status check removed (also "non-LINKED as job 1 writes it" and authorMentions/NOT_LINKED 4 -> 0); V2 ignores joinLinkId; P6 de-duplication by JSON only.
  R3 4/10: G3 link-issue (F1) check removed; V3 ignores status; C2 largest mention instead of smallest.
  R4 4/10: G4 ACCEPTED-decision equality removed; V4 ignores the node; C1 canonical precedence removed.
  R5 5/10: G5 AUTHORED check removed; V5 decision subset instead of equality; C3 ambiguous author takes the first researcher.
  R6 3/10: G6 LINKED-target check removed; P1 rule 1 without the researcher-node check.
  R7 2/10: P2 IDs from the all-source works stream (removed path); copy-only author A5000000004 joins again.
  R8 2/10: P3 job 1 F1 off (> 1 -> > 99).
  R9 4/10: P4 status, ACCEPTED and target checks removed; u:X joins its UNRESOLVED singleton (round 5 finding 1 case).
  R10 2/10: producer writes the joinLinkId of B's other mention; in-run invariant "AFFILIATED_WITH MENTION_MAPPING: ..." count = 2.
  R11 2/10: researcherJoin not filled.
  Not mutated: graphMapping NoGraphNode and NoLink branches (no value to return without them; unit cases exist).

VALIDATION RESULTS:
- Real sample: run-9e35908d2405e70f02d7e11b7fb56137, configHash sha256:8cca54b5... (unchanged); 57 tables; 79 load entries; 109 invariants, 0 failures.
- Phase 6: 0 of 32 recordDigests differ from r11 or gate-r4; published-in msum-v1:68:49bb7c5a91a224f29e6cefac7ef46223. Against the first P7-WO-02 run only affiliation-edges, jsonl/affiliation-edges, neptune/AFFILIATED_WITH and loader-drop-records differ.
- HAS_TOPIC: 120 read, 120 exported, hasTopic/moved 0 (worksMergedAway 0 on the sample); CSV content hash unchanged (sha256:4e0fe4e3663b495b).
- Job 12 join counters: enrichmentAuthors 30; authorMentions 8 (MAPPED 6, NOT_LINKED 2); authorsJoined 8 (basis CANONICAL_ID 4, MENTION_MAPPING 4; rules canonical 2, canonical+mentionMapping 2, mentionMapping 4); 22 POLICY/ENRICHMENT_AUTHOR_UNMATCHED; 0 ambiguous.
- Edge counters: institutionReferences 50, all direct; affiliatedWith 50 (join CANONICAL_ID 23, MENTION_MAPPING 27; 8 researchers, 39 institutions); mentionMappingChecked 27, 0 violations.
- AFFILIATED_WITH load entries: NEPTUNE CSV 50, NEPTUNE PARQUET 50, DYNAMODB PARQUET 50 and JSON_LINES 50, S3 PARQUET 50; loader-drop-records 22.
- Versus version 1: 19 -> 8 authors, 142 -> 50 edges; the 11 lost authors are exactly those joined only through non-selected records; the 8 kept reach the same researchers with the same 50 edge IDs.
- Independent Python checks: every MENTION_MAPPING row has an AUTHORED row (mentionId, :START_ID), a LINKED resolver link to :START_ID, and joinDecisionIds equal to that link's ACCEPTED decisions; every CANONICAL_ID row has :START_ID = openalex:<sourceAuthorId> and no join fields (0 failing rows); JSON-lines join fields equal the CSV; one researcher, basis and mention per author; HAS_TOPIC rows equal work-topic-links.
- Determinism: equal recordDigests for all 57 tables and equal content hashes for all 22 CSV and JSON-lines tables; with the root masked, run manifests differ in exactly 30 leaf fields, all outputs[i].contentHash of PARQUET tables (finding 11; sample-run-compare.txt).
- scalafmtCheck passes; no build, library, AWS or storage change; modules/core untouched.

FINDING MAP:
- Graph-backed only: rule 2 reads job 1's CanonicalTables.mentions (MentionState), authored, resolutions, and the author IDs on the works table. graphMapping requires a node, no reject reason, status LINKED, no link issue, a link, decisions equal to the link's ACCEPTED decisions, an AUTHORED row to the node, and a LINKED target. Rule 1 calls AffiliationEdge.canonicalResearcherId. in.allSourceWorks path removed. Tests: end-to-end, graphMapping; mutation R7.
- Record it (round 4 finding 2): chooseJoin (canonical precedence; else smallest mentionId); four fields filled; invariant that every AUTHOR_ENRICHMENT edge has a basis. Mutations R3/C2, R4/C1, R11.
- Round 4 finding 1: end-to-end fixture with copy-only mention, merged-away record, u:X, r:, n:, F1, two kinds of ambiguity, canonical-only, canonical+mention, smallest mention; graphMapping 15 crafted cases. Mutations G1-G6, P1-P4, C1-C3.
- Round 4 finding 3: labels authorMentions/<outcome>, authorsJoined/<canonical|mentionMapping>, authorsJoined/basis/*, affiliatedWith/join/*; "selected"/"other" removed (test asserts absence); limitation sentence rewritten.
- Round 4 finding 9: HAS_TOPIC link on a non-representative record moves to representativeWorkId keeping provenance and sourceDataset; de-duplication by :ID after the move (own link wins, then smallest JSON); drop record names the original work; counters hasTopic/moved, movedExported, movedDuplicates; invariant "HAS_TOPIC work is the representative record of its work". Mutations R1/P5, R2/P6.
- Round 4 finding 7: README memory note (3 full reads per CSV part file, 4 for COAUTHORED_WITH, streamed driver sha256).
- Round 4 finding 10: test renamed "canonical researcher ID rule (core AffiliationEdge.canonicalResearcherId): OpenAlex author IDs only".
- Round 4 finding 11: run-manifest difference listed.
- Round 4 finding 12: not changed; README explains.
- Round 4 finding 8: Edit and Write only.

ROUND 5 FINDING 1: graphMapping requires status LINKED; decision IDs must equal AcceptedLinks.perLink for the link, recomputed in job 12. Tests: "a non-LINKED position as job 1 writes it"; crafted UNRESOLVED/UNLINKED and non-ACCEPTED/partial decision cases; end-to-end u:X unmatched. Mutations R2/G2, R4/G4, R9.

ROUND 5 FINDING 3: LoaderEdgesJob.mentionMappingViolations, invariant MentionMappingInvariant, counter affiliatedWith/mentionMappingChecked: joinMentionId has an AUTHORED row from :START_ID; job 1 state LINKED to that researcher through joinLinkId; joinDecisionIds exactly that link's ACCEPTED decisions. Real sample 27 checked, 0 violations. Test "MENTION_MAPPING cross-check" (9 failing, 1 correct). Mutations V1-V5; R10 shows the in-run invariant firing.

ROUND 5 FINDING 5: LoaderEdgesJob.canonicalIdOf deleted; rule 1 and the test call AffiliationEdge.canonicalResearcherId.

ASSUMPTIONS:
1. A position's author IDs come from the graph's own Work record (works table, selected record), keyed by (mentionId, workId); R7 shows the all-source stream would give a copy's mention the selected mention's ID.
2. A canonical-ID match only needs the researcher to be a node; any openalex: node is LINKED by job 1's singleton invariant.
3. LoaderEdgesRule version 2 records the changed rule; not part of the run ID.
4. "Own link before a moved link, then smallest JSON" is the agent's tie-break reading.
5. The HAS_TOPIC move is covered by fixtures only (0 merged works on the sample).

RISKS:
- Guard block (verbatim): "BLOCKED by .claude/hooks/guard-dangerous.sh / What: spark-engineer may not write /private/tmp/claude-501/-Users-ktran--claude-spares-spare-zp4tmC/46022004-9fa2-41b0-a696-d35a14152817/scratchpad/compare_r2.py (outside its owned territory) / Why: One artifact class has exactly one owning agent; spark-engineer owns only: ^modules/spark/ / Instead: Decline, report BLOCKED-ON OWNER ...". Not retried; script placed in modules/spark/target/p7-wo-02-r2/.
- Stop hook (verbatim, 5 times, expected): "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes." Marker untouched; the build recorded the gate.
- Job 12's checks overlap on real output; each is shown separately only on crafted inputs.
- AFFILIATED_WITH on the sample is 50 edges (was 142); storage and rag should expect the new join columns.
- Core still accepts AUTHOR_ENRICHMENT edges with no basis (step A transition); Spark always fills it now (invariant), so step C can proceed.

MANUAL ACTION REQUIRED: copy logs (done by the orchestrator).

BLOCKED-ON OWNER: none. domain-engineer: step C. storage-engineer (P7-WO-05): four join columns; Spark already runs the cross-file check.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer review of repair 02 step B; then the orchestrator and human gate.
```
