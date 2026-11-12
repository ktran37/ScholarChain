# P7-WO-02b spark-engineer final report (Work-position author-ID invariant)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Evidence copied from `modules/spark/target/p7-wo-02b/` to `verification/p7-wo-02b/` (22 files) and the sample-run manifests to `verification/p7-wo-02b/sample-run-manifests/`.
- `sbt-check.log`: 0 lines starting `[error]`; `[success] Total time: 870 s ... 4:05:06 AM`; one "Recorded passing gate" line; `SBT_CHECK_EXIT=0`; no Scala file newer than `sbt-check.started`.
- Mutation logs: m1 Failed 3 of 12, m2 Failed 2 of 12, matching the report.
- Independent read of `sample-run-manifests/_run-manifest.json`: `invariantFailures []`, runId `run-9e35908d2405e70f02d7e11b7fb56137`.
- This sample run is the input for repair 03 step 3 (storage fixture refresh).

```text
STATUS: DONE
OWNER: spark-engineer
WORK ORDER: P7-WO-02b (repair 03 step 2), modules/spark only. (1) Extend the job-12 MENTION_MAPPING invariant: the works position named by joinMentionId must carry externalIds(source.id) == sourceAuthorId; a violation is an invariant failure with a count. (2) Tests for the producer bug (another LINKED mention of the same researcher) and a correct case, shown by a mutation, reverted with Edit and checked against a sha256 baseline. (3) Re-run the real sample twice and report what differs from the repair-02 step B run. (4) No `works` export and no new table.

FILES CREATED: evidence only, gitignored, under modules/spark/target/p7-wo-02b/ (run-round.sh, check-revert.sh, baseline/, mutation-m1.log, mutation-m2.log, revert-m1.log, revert-m2.log, test-1.log, spark-test-1.log, scalafmt.log, sample-run/, sample-run-2/, sample-run.log, sample-run-2.log, compare_02b.py, explain_02b.py, explain2_02b.py, sample-run-compare.txt, sample-run-explain.txt, sample-run-explain2.txt, sample-run-explain3.txt, sbt-check.started, sbt-check.log). No new source file.

FILES MODIFIED (Edit and Write only; scalafmt through sbt):
- modules/spark/src/main/scala/org/scholarchain/spark/jobs/LoaderEdgesJob.scala: new `authorPositions(works)` (mention ID to (work ID, externalIds) from the works table, keyed as rule 2 keys it); `mentionMappingViolations` takes `positions` and adds a third side, key `<edgeId>|authorId`: for a job 1 state of joinMentionId LINKED to the edge's researcher through joinLinkId, the position (joinMentionId, that state's workId) must have `externalIds(source.id) == sourceAuthorId`; an edge with no such state, or with no source or sourceAuthorId, fails closed; `|mapping` and `|decisions` unchanged; MentionMappingInvariant text gains ", and that Work position carries externalIds(source) == sourceAuthorId"; still feeds `ledger.invariant`.
- modules/spark/src/test/scala/org/scholarchain/spark/LoaderEdgesSpec.scala (10 -> 12 tests): crafted cross-check passes positions (10 old keys kept, 5 `|authorId` added); new crafted test (sibling LINKED mention of the same researcher with its own link L2, ACCEPTED decisions and an AUTHORED row but no author ID; also another value, another work, another source, no source; each gives `|authorId`, the correct edge none); new end-to-end test (fixture b1/b2: real edge names b1 with 0 violations; bug edge naming b2's LINKED mention with b2's link and ACCEPTED decisions gives exactly `{edgeId|authorId}`, as a ledger invariant InvariantFailure(count = 1)).
- modules/spark/README.md: test list, job-12 invariant text, new section "Real-sample run after P7-WO-02b".
- LoaderEdgesRule not bumped (stays spark-loader-edges/2); no output record changes.

COMMANDS RUN (logs in modules/spark/target/p7-wo-02b/):
- sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.LoaderEdgesSpec" (test-1.log): exit 0, 12/12
- sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/scalafmtCheck sparkAnalytics/Test/scalafmtCheck: exit 0 (2 files reformatted)
- cp + shasum -a 256 into baseline/: exit 0
- sh run-round.sh m1 / m2: SBT_EXIT=1 both; revert with Edit; sh check-revert.sh: SHA_CHECK_EXIT=0 both (2 files OK)
- sbt -batch sparkAnalytics/test (spark-test-1.log): exit 0, 88/88
- sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun ..." (same arguments as repair 02 step B) into sample-run and sample-run-2: RUN_EXIT=0 both
- python3 -I compare_02b.py, explain_02b.py, explain2_02b.py and one inline python3 -I -c (read-only): exit 0
- sbt -batch check in the background (sbt-check.log): SBT_CHECK_EXIT=0
- Read-only grep, sed, diff, find, git status: exit 0

TEST RESULTS:
- sbt -batch check: started 2026-11-12T09:50:28Z after the last edit; 1438 lines, 0 [error]:
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 859, Failed 0, Errors 0, Passed 859
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Passed: Total 13, Failed 0, Errors 0, Passed 13
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 68, Failed 0, Errors 0, Passed 68
    [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
    [success] Total time: 870 s (0:14:30.0), completed Nov 12, 2026, 4:05:06 AM
    [info] Passed: Total 83, Failed 0, Errors 0, Passed 83
    [info] Recorded passing gate: .../.claude/.last-test-run
    SBT_CHECK_EXIT=0
  sparkAnalytics 86 -> 88.
- Mutations (each log starts with the mutated hunk's diff): M1 removes the new condition (`.union(notCarried)` dropped): Failed 3 of 12 (crafted cross-check, crafted Work-position test, end-to-end LoaderEdgesSpec.scala:873 `assertEquals(check(Vector(bug)), Set(s"${bug.edgeId}|authorId"))`). M2 drops only the `externalIds(source) == sourceAuthorId` equality: Failed 2 of 12 (crafted Work-position test and :873).

VALIDATION RESULTS:
- Real sample (sample-run-compare.txt): run-9e35908d2405e70f02d7e11b7fb56137, configHash sha256:8cca54b54397b3deb34ce06f2fa4e71bec3982df7e498fa5e0207a985b6764b3 (both equal to repair 02 step B); 109 invariants, invariantFailures []; extended MENTION_MAPPING invariant 0 violations; affiliatedWith/mentionMappingChecked = 27; job 12 counters, drops and ruleVersions equal to the repair-02 run.
- Phase 6: 0 of 32 recordDigests differ from r11 or gate-r4; all 57 recordDigests and all 22 CSV and JSON-lines content hashes equal the repair-02 run.
- Files differing from modules/spark/target/p7-wo-02-r2/sample-run: 430 files each, same names; 248 differ by sha256. 126 are Parquet part files and their .crc (27 tables; record digests equal). _run-manifest.json (new f0fb67b6..., r2 344d718c...): with root masked, 29 leaves differ (invariantsChecked[30].invariant and driverActions[228].purpose, the new invariant name, and 27 PARQUET outputs[i].contentHash). _load-manifest.json (new ddf45938..., r2 50077363...): only `paths` (absolute root) and 49 PARQUET contentHash; counts and order equal. _table-digests.json (new d6da1078..., r2 d22310a7...): only 27 Parquet contentHash. _spark-metrics.json (new 1005e5c2..., r2 a988088b...): 970 stages against 967 (the new shuffle). _lineage/*.txt (57 plus .crc): only RDD IDs and LoaderEdgesJob.scala line numbers; 0 differ after normalizing (sample-run-explain2.txt). 4 top-level ._*.json.crc follow their JSON. Noise baseline: repair 02's own two runs differ in the same four JSON files the same way and have byte-identical lineage.
- Determinism (run 1 vs run 2): equal recordDigests (57) and text content hashes (22); run manifests differ in exactly 30 leaves, all PARQUET outputs[i].contentHash; run 2 has 109 invariants and 0 failures.
- All existing job-12 invariants kept (still 6). scalafmtCheck passes. No works export, no new table (57), no core, build, library or storage change.

ASSUMPTIONS:
1. "The works position named by joinMentionId" is the works table's author position (joinMentionId, m.workId) for a job 1 state m LINKED to the edge's researcher through joinLinkId (same keying as rule 2).
2. An edge whose mapping side already fails also fails `|authorId` (fail closed); one bad edge can count up to 3 keys.
3. LoaderEdgesRule not bumped (outputs unchanged; only the check changed).
4. The invariant is extended in place (one invariant, not a seventh); storage matches on invariantFailures being non-empty.

RISKS:
- Guard blocks: none.
- Expectation correction: more than the run manifest differs from the repair-02 run; all of it is Parquet byte noise, absolute paths, RDD numbering, source line numbers, or stage metrics.
- The step 3 storage fixture refresh should use this run (modules/spark/target/p7-wo-02b/sample-run).

MANUAL ACTION REQUIRED: copy evidence (done by the orchestrator).
BLOCKED-ON OWNER: none. storage-engineer can remove the WITHHELD-for-no-works path.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer review of P7-WO-02b; then repair 03 step 3 (storage-engineer).
```
