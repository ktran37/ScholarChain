# Repair 01 domain-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- `verification/repair-01-domain-engineer-sbt-check.log` (copied from the agent's scratchpad): 1406 lines, 0 `[error]` lines, line 1405 `[info] Recorded passing gate: .../.claude/.last-test-run`, line 1406 `SBT_CHECK_EXIT=0`. So the sbt build recorded the marker itself; the agent's RISKS note that the marker "probably does not reflect this passing run" is not borne out by the log.
- `find modules tests project -name '*.scala' -newermt '2026-11-11 21:51:00'`: no file, so no Scala edit after the passing check started.

```text
STATUS: DONE
OWNER: domain-engineer
WORK ORDER: Repair 01 for P7-WO-01. Fix code-review round-1 findings 1, 2 (whitespace quoting), 3, 4, 5, 6 and 9-12 in modules/core/** only. Keep SchemaVersions.all and every existing ID formula unchanged. Prove each behaviour change with a temporary mutation. Findings 7 and 8 and the HAS_TOPIC / AFFILIATED_WITH layouts are out of scope.

FINDINGS, FIX AND TEST (tests in NeptuneCsvSpec.scala unless noted):
- 1 (MEDIUM): new NeptuneCsv.crossFieldViolations, run by validateFile after single-field checks and by the row renderers. Signature change: validateFile(layout, text, graphPolicyVersion); blank policy refused at "graphPolicyVersion".
  COAUTHORED_WITH: :START_ID < :END_ID by PairOrder (no self-loop); window years form a valid TimeWindow; windowLabel equals its label; first <= last collaboration year, both inside the window (AnalyticsCheck.collaborationYears); jointPublicationCount >= 1; representativeWorkIds non-empty, valid work IDs, strictly ascending, at most the joint count (AnalyticsCheck.supportingWorks); :ID == StableIds.coauthorEdgeId(start, end, window, policyVersion); representativeWorkIdsRef == EdgeSupportRecord.pointer(:ID).
  AUTHORED: mentionId equals the mention ID of (:END_ID, authorOrdinal) (Check.mentionId); 0 <= authorOrdinal < teamSize; :ID == StableIds.authoredEdgeId(start, end, mentionId, policyVersion).
  PUBLISHED_IN: sourceEvidence keys non-blank, strictly ascending; :ID == StableIds.graphEdgeId(PUBLISHED_IN, start, end, policyVersion, keys).
  All three: policyVersion must equal the graphPolicyVersion passed to validateFile.
  Tests: "COAUTHORED_WITH rows: ...", "AUTHORED rows: ...", "PUBLISHED_IN rows: ...".
- 2: needsQuotes / hasEdgeWhitespace: a field starting or ending with whitespace (Character.isWhitespace or isSpaceChar) is quoted; validateFile refuses it unquoted (INVALID_VALUE at record[n].<column>). LF kept; docs cite both AWS pages. Test: "a value with leading or trailing whitespace is quoted, and refused unquoted".
- 3: CSV column evidencePointer renamed to representativeWorkIdsRef, the name core already uses (Validator accepts it as the COAUTHORED_WITH GraphEdge property; GraphModel and EdgeSupportRecord.pointer document it); renaming the other way would change which property graph-edge-v1 accepts. Docs updated in GraphModel, AnalyticsTablesModel, Validator. Tests: header literal; paths "record[1].representativeWorkIdsRef".
- 4: decodeUtf8(bytes), strict java.nio decoder (CodingErrorAction.REPORT) with byte offset; overload validateFile(layout, bytes, graphPolicyVersion). Test covers 0xFF, overlong C0 AF, encoded surrogate ED A0 80, lone 0x80, truncated E2 82, BOM, null; shows a replacing decoder would pass the same input.
- 5: a repeated :ID in one file refused at the later record. Test: "a repeated :ID within one file is refused at the later record".
- 6: ManifestCheck.disjointPaths / pathsOverlap. LoadManifest: entries holding different files (any difference in format, schemaVersion, paths, partitionColumns, window, recordCount, contentHash) may not share or nest paths (trailing "/" ignored); entries listing the same files may share (as Phase 6 NEPTUNE and S3 entries do). SparkRunManifest: output paths pairwise distinct, not nested. Tests: "LoadManifest: entries holding other files never share or nest paths (finding 6)", extended "SparkRunManifest: one table may be listed in two formats...". AnalyticsTablesSpec "the load manifest accepts every new table schema version" now gives its two copied entries their own paths.
- 9: blank value refused (MISSING_FIELD required, INVALID_VALUE optional). Test: "a blank value is refused ...".
- 10: checkHeader parses the line and uses validateFile's rule (checkHeaderCells); both refuse quoted names. Test: "checkHeader and validateFile agree on every header, including quoted names".
- 11: private[core] authoredEdgeIdOf keeps each violation's own path; only the policy maps to graphPolicyVersion. Test: "authoredRow and authoredEdgeIdOf report each failure at the argument it concerns".
- 12: "numbers: ..." covers 1.0E-4 and -0.0 accepted, Int 2147483648 and Long 9223372036854775808 refused; AUTHORED and PUBLISHED_IN endpoint negatives in their row tests.

FILES CREATED: none in this repair (NeptuneCsv.scala and NeptuneCsvSpec.scala from P7-WO-01, still untracked, were changed).

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/NeptuneCsv.scala
- modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala
- modules/core/src/main/scala/org/scholarchain/core/GraphModel.scala (doc only)
- modules/core/src/main/scala/org/scholarchain/core/AnalyticsTablesModel.scala (doc only)
- modules/core/src/main/scala/org/scholarchain/core/Validator.scala (doc only)
- modules/core/src/test/scala/org/scholarchain/core/NeptuneCsvSpec.scala
- modules/core/src/test/scala/org/scholarchain/core/AnalyticsTablesSpec.scala
- SchemaVersions.scala and StableIds.scala not touched in this repair.

COMMANDS RUN:
- sbt -batch core/test: exit 0 (801 passed)
- sbt -batch "core/testOnly org.scholarchain.core.NeptuneCsvSpec" in 8 mutation rounds: exit 1 each, as expected
- sbt -batch check, first run (background): exit 1, scalafmtCheck failed on NeptuneCsv, NeptuneCsvSpec, SparkManifestModel
- sbt -batch core/scalafmt core/Test/scalafmt: exit 0 (comment re-wrapping and case alignment only)
- sbt -batch check, second run (background, started 21:51 after the last edit at 21:50:57): exit 0
- jq over the Phase 6 run1 and run2 _load-manifest.json and _run-manifest.json (read-only): exit 0
- git status, git diff --stat, diff against saved copies, cp into the scratchpad, pkill of its own leftover tail process: exit 0

TEST RESULTS:
- Full check log (copied to verification/repair-01-domain-engineer-sbt-check.log): 1406 lines, 0 [error], last line SBT_CHECK_EXIT=0:
    [info] Passed: Total 801, Failed 0, Errors 0, Passed 801
    [info] Passed: Total 67, Failed 0, Errors 0, Passed 67
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 702 s (0:11:42.0), completed Nov 11, 2026, 10:03:04 PM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
  Core 790 -> 801; other module counts unchanged.
- Mutation rounds (logs mutation-r1.log to mutation-r8.log in the agent's scratchpad):
  R1 (Failed 12 of 32): coauthor/authored/published :ID recompute removed; edge-whitespace quoting removed; duplicate check off; strict decoder set to REPLACE; quoted-header refusal off; authoredEdgeIdOf mapping every path; LoadManifest and SparkRunManifest path rules off. Blank-rule mutation masked by the quoting mutation, rerun in R2.
  R2 (Failed 6): pair order; mention binding; source-evidence order; unquoted-whitespace refusal; blank rule; Int overflow guard.
  R3 (Failed 2): support pointer; AUTHORED positions. R4 windowLabel; R5 collaboration years; R6 representative works; R7 window-year validity (each Failed 1). R8 (Failed 3): run-policy equality.
  All reverted with Edit; diff against saved copies NEPTUNE-IDENTICAL and SPARKMANIFEST-IDENTICAL.

VALIDATION RESULTS:
- scalafmtCheck passed in the final check. Core imports only java.nio and scala.collection.mutable.
- SchemaVersions.all unchanged (23 entries, asserted); no ID formula changed.
- Phase 6 load manifests (run1, run2) satisfy the new path rule: 0 shared-path groups with differing file sets, 0 nested pairs, 29 of 29 distinct output paths.
- No module outside core references NeptuneCsv, evidencePointer or validateFile (grep).
- All source edits used Edit and Write; no Bash writes to source.

ASSUMPTIONS:
1. The Neptune loader keeps a quoted value's leading and trailing spaces (AWS text says only that spaces around unquoted values are ignored).
2. Every relationship file's policyVersion equals LoadManifest.graphPolicyVersion (RunOutputs.scala:49, CoauthorGraphJob.scala:92, RunOutputs.scala:343).
3. Two load entries "list the same files" exactly when format, schemaVersion, paths, partitionColumns, window, recordCount and contentHash are all equal.
4. Duplicate :ID is checked within one file only; across part files and earlier loads it is the loader's check.

RISKS:
- Contract changes (law 12): validateFile takes a third argument graphPolicyVersion; column evidencePointer renamed to representativeWorkIdsRef; validateFile refuses more (cross-field, blank, unquoted edge whitespace, quoted headers, duplicate :ID); renderers quote edge-whitespace values; LoadManifest and SparkRunManifest refuse overlapping paths across different file sets. Consumers: modules/spark (P7-WO-02: CSV path disjoint from PARQUET, not root/<name>; render only through NeptuneCsv); modules/storage and storage-api (P7-WO-05: call validateFile, preferably the bytes overload, with LoadManifest.graphPolicyVersion; check duplicate IDs across part files); tests/adversarial (P7-WO-06). hadoop and entity-resolution unaffected.
- Not in this repair: node-file reference columns (Work venueId, Topic parentTopicId) checked only as strings, not as IDs.
- Path overlap ignores a trailing "/" only; "a//b" and "a/./b" not normalized.
- Hook block, about 60 times while the background check ran, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: modules/core/src/main/scala/org/scholarchain/core/AnalyticsTablesModel.scala modules/core/src/main/scala/org/scholarchain/core/GraphModel.scala modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala modules/core/src/main/scala/org/scholarchain/core/Validator.scala modules/core/s Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." Cause given: sbt check takes about 702 s, beyond the 600 s foreground timeout, so it ran in the background. Marker not touched; hook not worked around. No other guard blocks.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: none. Follow-ups: spark-engineer (P7-WO-02) uses a distinct CSV path and the representativeWorkIdsRef name; storage-engineer (P7-WO-05) calls the three-argument or bytes validateFile and checks duplicates across part files.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer re-review of this repair; then P7-WO-02 and P7-WO-05.
```
