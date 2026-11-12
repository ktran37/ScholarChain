# Repair 02 step C domain-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Evidence copied from `modules/core/target/p7-wo-01d/` to `verification/p7-wo-01d/` (20 files).
- `sbt-check.log`: 0 lines starting `[error]`; `[success] Total time: 935 s ... 2:02:04 AM`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started` (07:46:21Z; last core edit 01:46:12 local, before the start).
- Mutations t00 and g01..g07: Failed 6, 6, 2, 1, 1, 1, 6, 5 of 60, matching the report.
- `after-change.log`: `VALIDATE_FILE Right(50)`, `RESEARCHER_JOIN CANONICAL_ID=23 MENTION_MAPPING=27`, `AUTHOR_ENRICHMENT_WITHOUT_BASIS 0`.
- SchemaVersions.scala sha256 ee5f72d0..., StableIds.scala 4a781faa... (unchanged).

```text
STATUS: DONE
OWNER: domain-engineer
WORK ORDER: Repair 02 step C, modules/core only. Remove the TRANSITION rule so researcherJoin is required on every AUTHOR_ENRICHMENT AffiliationEdge, with review round 5 finding 2 (a)-(f); check the step B real-sample AFFILIATED_WITH file under the stricter rule; optional NIT 6; round 6 NIT 3 scaladoc. SchemaVersions.all and every ID formula unchanged.

DECISIONS:
- AUTHOR_ENRICHMENT with researcherJoin None: MISSING_FIELD at researcherJoin ("is required for AUTHOR_ENRICHMENT: the join basis (CANONICAL_ID or MENTION_MAPPING)"); Some(null) MISSING_FIELD; unknown string INVALID_VALUE. The CSV check uses the same joinViolations: empty cell gives MISSING_FIELD at record[n].researcherJoin; affiliatedWithRow refuses.
- NIT 6: with researcherJoin absent, null or unknown, present join fields are still format-checked (mention, link, decision IDs, ascending); no presence/absence rule without a basis.
- Hardening disclosed: decision-order check skipped when the list holds a null (already MALFORMED_ID at joinDecisionIds[i]); without it a direct validator call threw a NullPointerException (mutation g05). Contracts already safe (NullScan first).
- RESEARCHER_RECORD unchanged. Edge ID formula, SchemaVersions, StableIds, wire format and CSV header unchanged.

FILES CREATED:
- modules/core/src/test/scala/org/scholarchain/core/AffiliatedWithFileReport.scala (test-scope read-only runMain: validateFile with the run's graphPolicyVersion; prints file sha256, run ID, rows, counts per basis and researcherJoin, rows without a basis; fails if any)
- Evidence under modules/core/target/p7-wo-01d/ (scripts, baselines, diffs, mutation-t00 and g01..g07 logs, after-change.log, sbt-check.started, sbt-check.log)

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/AffiliationModel.scala (rule change, NIT 6, TRANSITION text removed from scaladoc and code comment, @param researcherJoin "required for AUTHOR_ENRICHMENT", NIT 3 canonicalResearcherId scaladoc "Spark job 12 calls this function for its canonical-ID rule")
- modules/core/src/main/scala/org/scholarchain/core/NeptuneCsv.scala (scaladoc only)
- modules/core/src/test/scala/org/scholarchain/core/GraphEdgeLayoutsSpec.scala (tests)

COMMANDS RUN:
- shasum, cp, cmp, diff, grep, find for baselines and checks: exit 0 (`shasum -c` against pre-all.sha256 FAILED for the three intended files only)
- sh run-round.sh t00-tests-before: SBT_EXIT=1, 6 of 60 failed, as intended
- sbt -batch core/scalafmt core/Test/scalafmt core/scalafmtCheck core/Test/scalafmtCheck "core/testOnly GraphEdgeLayoutsSpec NeptuneCsvSpec" "core/Test/runMain org.scholarchain.core.AffiliatedWithFileReport <part-00000.csv> <_load-manifest.json>" (after-change.log): exit 0
- sh run-round.sh g01..g07: SBT_EXIT=1 each; reverted with Edit; check-revert.sh SHA_CHECK_EXIT=0 each (6 files OK)
- sbt -batch check, background (sbt-check.log): SBT_CHECK_EXIT=0

TEST RESULTS:
- Specs: "Passed: Total 60, Failed 0" (was 56).
- sbt-check.log, started 2026-11-12T07:46:21Z after the last source edit, 1415 lines, 0 [error]:
    [info] Passed: Total 829, Failed 0, Errors 0, Passed 829
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 86, Failed 0, Errors 0, Passed 86
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [success] Total time: 935 s (0:15:35.0), completed Nov 12, 2026, 2:02:04 AM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
  core 825 -> 829; sparkAnalytics 86/86 (Spark fills a basis on every edge in its fixtures: (f)).
- Finding 2 coverage: (a) "researcherJoin is required for AUTHOR_ENRICHMENT (step C)" (validator, Contracts.write, Contracts.read at one path; legacy JSON refused by Contracts.read while Contracts.parse still gives the no-join record; ORCID valid only with MENTION_MAPPING); (b) "AFFILIATED_WITH: an AUTHOR_ENRICHMENT edge with no join basis is refused (step C)" (affiliatedWithRow refused; file check exactly [(MISSING_FIELD, record[1].researcherJoin)], record[2] in a two-row file; mention row with join columns emptied refused); (c) "RESEARCHER_RECORD with no join stays valid"; (d) acceptance tests flipped (listed), no TRANSITION text left in main sources; NIT 6 test "with no usable researcherJoin the join fields are still checked".
- Mutations (failed of 60): t00 tests before change 6; g01 TRANSITION restored verbatim (e) 6; g02 NIT 6 off for absent join 2; g03 for null join 1; g04 for unknown join 1; g05 null guard removed 1 (NullPointerException); g06 RESEARCHER_RECORD over-tightened (c) 6; g07 CSV reads empty cell as CANONICAL_ID 5. After the last revert all four changed files byte-identical to baseline/; one later doc-only edit restored a lost space (diff shown). Final sha256: AffiliationModel 27ba364f..., NeptuneCsv 7949f682..., GraphEdgeLayoutsSpec 2f39233a..., AffiliatedWithFileReport 563e17a3....

VALIDATION RESULTS:
- Real sample (after-change.log): FILE .../p7-wo-02-r2/sample-run/run-9e35908d2405e70f02d7e11b7fb56137/neptune/AFFILIATED_WITH/part-00000.csv; FILE_SHA256 5a6d5a1f3913fc563b12512d9b25f242d91e83b6b4c7fe59c880bea832adcb0b; graphPolicyVersion=coauthor-v1; HEADER_EQUALS_LAYOUT true; VALIDATE_FILE Right(50); ROWS 50; BASIS AUTHOR_ENRICHMENT=50; RESEARCHER_JOIN CANONICAL_ID=23 MENTION_MAPPING=27; AUTHOR_ENRICHMENT_WITHOUT_BASIS 0.
- SchemaVersions.scala ee5f72d0... and StableIds.scala 4a781faa... identical to the P7-WO-01b/01c baseline; ge-v1 literals still asserted. scalafmtCheck passed. No Hadoop, Spark, AWS or new library in core. modules/spark not edited.

ASSUMPTIONS:
1. With no usable researcherJoin, only format of present join fields is reported.
2. The null-safe order check is part of NIT 6 and changes no accepted record.
3. AffiliatedWithFileReport stays in the core test tree as a reusable read-only tool (compiles in adversarial via core test->test).

RISKS:
- Contract tightening (law 12), wire format unchanged: spark (an edge without a basis would become an AFFILIATION_EDGE_INVALID drop; fixtures 86/86, sample 0 such edges); storage (files without a basis refused by validateFile); rag can rely on researcherJoin on AUTHOR_ENRICHMENT edges; adversarial compiles and passes; hadoop and entity-resolution unaffected.
- Older AFFILIATED_WITH evidence (first P7-WO-02 run) already fails validateFile because of the header change.
- No guard blocks. Stop hook (verbatim): "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes." Marker untouched; the build recorded the gate.
- Scripts run with `sh` from modules/core/target/; all source changes and reverts with Edit or Write.

MANUAL ACTION REQUIRED: copy evidence (done by the orchestrator).
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer review of step C; then P7-WO-05 and the Phase 7 human gate.
```
