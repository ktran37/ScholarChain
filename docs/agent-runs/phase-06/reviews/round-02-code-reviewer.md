# Phase 6 code review, round 2

Reviewer: `code-reviewer` (fresh, independent, read-only). Tree: HEAD `3321533` plus the uncommitted working tree as identified in `../verification/p6-wo-09-gate-round2.md`. Saved by the orchestrator verbatim on 2026-11-11.

## Orchestrator routing of round-2 findings

| # | Severity | Owner | Handling |
|---|---|---|---|
| 1 | MEDIUM | spark-engineer (code, test); documentation-engineer (doc) | fix (R8, then R10) |
| 2 | LOW | spark-engineer; documentation-engineer | fix (R8, then R10) |
| 3 | LOW | spark-engineer (RepairR3Spec); test-engineer (R3c) | fix (R8, then R9) |
| 4 | LOW | documentation-engineer | fix (R10) |
| 5 | LOW | spark-engineer | fix (R8): the work order's F1 rule rejects the *mapping*, not the mention, so both positions stay UNLINKED singletons with the INTEGRITY row |
| 6 | NIT | spark-engineer | fix (R8) |
| 7 | NIT | orchestrator | R7 script-test log copied to `../verification/r7-infra-engineer-script-test.log` (done); the digest comparison is printed inside the next raw gate log |

---

VERDICT: REQUEST CHANGES

Plain summary: most of the round-1 repairs work in the code. I checked the outputs of the gate replay and the R3 run: all 32 `recordDigest` values are equal, so determinism holds on the current tree. No graph is collected to the driver, module boundaries and ownership hold, and no agent wrote a protected evidence file. I can't approve yet, because the round-1 disclosure defect (finding 3) is only partly fixed and the repairs left four LOW gaps (tests, wording, docs). Recommended next step: route finding 1 to spark-engineer and documentation-engineer, findings 2 to 5 to their owners, then a fresh round 3.

## Findings (most severe first)

**1. MEDIUM. Disclosure 4 (MetricSupport) is still wrong for C_r and every graph-structure metric (round-1 finding 3 is only partly fixed).**
- Where: `modules/spark/src/main/scala/org/scholarchain/spark/RunOutputs.scala:665` (`distinctCoauthorCount` names identity only) and `:683-688` (componentId, communityId, participationCoefficient, sampledBetweenness, coreness, pathDistance name identity only). The test `RepairR3Spec.scala:238` asserts the defect. The same table is in `docs/graph-analytics.md:785`.
- Owner: spark-engineer (code and test); documentation-engineer (doc table).
- Problem: an accepted WORK link decides which record of a merged work is the representative. Positions on the other records get no node (`CanonicalTablesJob.scala:213-247`, `:270`), and their pairs are dropped (`CoauthorGraphJob.scala:366-378`). So C_r, components, communities, paths, bridges and coreness also depend on WORK-link precision. The repair's own rule ("the work partition for everything that counts or sizes works") misses this.
- Failure scenario: a false accepted WORK link merges two different papers. Every author found only on the non-representative paper loses that paper and its coauthors, so C_r drops and a component can split. The manifest still says C_r rests only on the identity partition. (No effect on this sample: `worksMergedAway = 0`.)
- To accept: both partitions are named for C_r and the structural metrics (or the statement explains the WORK dependence), the test is changed to require it, and the doc table matches.

**2. LOW. The pass-through tables are described as "byte for byte" with a "byte-equality invariant", but the check compares parsed JSON, not bytes.**
- Where: `Export.scala:354-358` (scaladoc), `:384-387` and `:397` (`textFile`, then `saveAsTextFile`), `:411-431` (the invariant compares `RecordDigest`, which re-parses and key-sorts each line, `:324-336`), invariant name `:428`; `docs/graph-analytics.md:417-427`; adversarial R3b title.
- Owner: spark-engineer (code and scaladoc); documentation-engineer (doc).
- Problem: line terminators are normalized, blank lines are dropped, and a change that keeps the JSON meaning but changes bytes (key order, number form, whitespace) passes the "unchanged" invariant. The tests compare line multisets, not bytes.
- Failure scenario: a resolver file with CRLF endings, or a future copy that re-serializes the lines, is reported as "byte-equal" when it is not. Phase 7 cannot compare the pass-through `contentHash` with the resolver file hashes.
- To accept: either compare raw bytes of the kept lines (for example a sha256 per line or over the joined lines), or change the wording everywhere to "line-equal, unchanged JSON".

**3. LOW. No test would fail if `bridge` were removed from the production config digest (round-1 finding 1: the code is fixed, the tests don't cover the wiring).**
- Where: `RepairR3Spec.scala:23-38` builds its own `extras` map and calls `Pipeline.run`, so it never runs `AnalyticsRunner.configExtras` (`LocalRun.scala:56-60`, used at `:108-109`). `SparkR3AdversarialSpec.scala:146-150` and `:203-212` (R3c) give each run a fresh `tempDir("r3-checkpoints")` (`SparkSuite.scala:30`). `checkpointDir` is part of the hashed settings (`Pipeline.scala:38-40`), so R3c's run IDs and config hashes differ whatever the seed.
- Owner: spark-engineer (RepairR3Spec); test-engineer (R3c).
- Failure scenario: a refactor drops `"bridge"` from `configExtras`. All tests still pass, and two runs that differ only in `bridge.sampleSize` again share a run ID (the original finding 1).
- To accept: an end-to-end test with the same `checkpointDir` in both runs, where only the bridge seed or size changes. It must fail with `bridge` removed from `configExtras` (mutation shown).
- Side note (NIT, design): `checkpointDir` is a scratch path, but it is in the run ID, so the same inputs and logical config get different run IDs when only the scratch location changes. Record it as a decision or leave it out of the digest.

**4. LOW. `docs/graph-analytics.md` is stale against the final gate, and one identity claim is wrong.**
- Where and what (owner: documentation-engineer):
  - `:3-11` and `:38`: the "current gate log" is `r3-spark-engineer-sbt-check.log`. The current gate is `verification/p6-wo-09-orchestrator-gate-round2.log`.
  - `:583-586` ("No R3 double run is recorded") and `:1025-1028` ("R3 tree: not replayed"): the round-2 gate did replay R3 (`p6-wo-09-gate-round2.md`; log lines 1402-1414).
  - `:912-914`: adversarial 903. The current gate shows 911 (log line 1385).
  - `:175` says "Only the F1 case and missing or inconsistent authorships remove a position". That is wrong: `MERGED_WORK_NON_REPRESENTATIVE_RECORD`, `NODE_ID_COLLISION` and `RESEARCHER_INVALID` remove positions too (`CanonicalTablesJob.scala:270`, `:359-364`, `:514-525`).
- Failure scenario: a reader or the human gate cites superseded evidence and a wrong identity rule.
- To accept: a doc pass against the round-2 gate evidence.

**5. LOW (fix, or explicit human acceptance). F1 and node-ID-collision rejections still delete the position, unlike the finding-5 cases.**
- Where: `CanonicalTablesJob.scala:327-364`; doc `:201-204`. Owner: spark-engineer, or the human.
- Problem: since R3, a position whose link cannot be used stays its UNLINKED singleton. A position rejected under F1 (`SAME_RECORD_POSITIONS_ONE_RESEARCHER`) or `NODE_ID_COLLISION` gets no node and no AUTHORED row, and its pairs become `PAIR_ENDPOINT_NOT_AUTHORED`. The handoff says "Must not force a merge"; the prompt says a mention without a usable accepted link "is never merged, dropped".
- Failure scenario: two same-record positions that share an ORCID are both removed, which lowers P_r, C_r and W_r of all their coauthors. (0 on the sample.)
- To accept: keep both as UNLINKED singletons plus the INTEGRITY row, with a fixture test; or the human records that dropping is intended.

**6. NIT. Stale scaladoc.** `SparkSupport.scala:77-78` still says `spark.default.parallelism` is "set from the configuration". `LocalRun.scala:246` passes a fixed 4. Owner: spark-engineer.

**7. NIT. Evidence copies.**
- The R7 script-test log (58/58) exists only in the agent scratchpad (`repair-07`, line 43).
- The gate record's digest comparison ("`True`") is not in the raw gate log. I checked it myself (below), so it does not block.
- Owner: orchestrator.

## Round-1 findings

| # | Status | Note |
|---|---|---|
| 1 | RESOLVED in code | `Pipeline.configDigest` plus `configExtras`; the test gap is finding 3 |
| 2 | RESOLVED | thresholds and policies from the resolver manifest; limitations built from `RunFacts`; no DOI, path or threshold literal left in `RunOutputs` |
| 3 | PARTIAL / NOT RESOLVED | P, T, A, M, W and joint count fixed; C_r and structural metrics still wrong (finding 1) |
| 4 | RESOLVED | 3 tables, in run and load manifests; wording issue is finding 2 |
| 5 | RESOLVED | the four link problems become UNLINKED singletons plus an INTEGRITY row; F1 and collision handled differently (finding 5) |
| 6 | RESOLVED against R3; newly stale | finding 4 |
| 7 | HUMAN DECISION | unchanged |
| 8 | RESOLVED | `AnalyticsModel.scala:701-708` |
| 9 | RESOLVED | three counters, test expects 1/1/2 |
| 10 | RESOLVED | `ResolverMemberKeyPropertySpec` (465,080 comparisons plus a negative control) |
| 11 | RESOLVED | README and docs corrected, `outputFiles`; leftover scaladoc is finding 6 |
| 12 | RESOLVED | tree digest before and after in the gate log; 32 lineage files copied |
| 13 | HUMAN DECISION | unchanged |
| 14 | RESOLVED | script comments name `SparkAnalyticsMain` |

Gate conditions (a) to (d) are unchanged: `human-gate-authorize.md` is still absent and Phase 6 was authorized in chat; EMR is NOT RUN; the Scala 2.12 versus 2.13 question is open; empty input completes.

## What I verified
- **Gate items:**
  - real RDD transformations;
  - no driver collection: I read Pipeline, LocalRun, SparkSupport (Ledger count-then-take, bucketed counters), RunOutputs (Preflight, PassThrough, RunFacts), Export, Inputs, SparkMetrics and every job file except SemanticSummariesJob;
  - every bounded action is within `driverRowLimit` (the manifest's maxRows are 1, 2 or 1000);
  - checkpointing of every iterative job;
  - windows are explicit in records;
  - bridge definitions and limitations agree across the code, core and docs.
- **Metric math:** P/C/T/A/M/W, edge aggregation and window expansion re-read on the R3 code paths.
- **noDecisions:** the validator and producer agree (true exactly when the denominator is 0).
- **Determinism:** I compared `r3-run-manifests/_table-digests.json` with `p6-wo-09-gate-r2-run-manifests/_table-digests.json` line by line. All 32 `recordDigest` values and counts are equal; only `contentHash` differs (disclosed).
- **Gate log:** EXIT(sbt check) 0 with core 769, hadoop 682 (1 skipped), Spark 57, ER 292, adversarial 911, meta 83; replay EXIT 0; tree identity equal before and after.
- **Timing:** every source file's mtime is before the gate start (09:45:25Z; latest source 09:33:49Z). I counted 71 untracked source files, matching the record.
- **Boundaries:** `git status` shows no change to other modules, constitutional files or README. `validate-agent-files.sh --all` PASSED. The build and spec diffs add only the approved test-scope edge, with no new coordinate.
- **Protected evidence:** `docs/agent-runs/phase-06/` has no `human-gate*`, `ratification*` or `commit.txt`.
- **Secrets:** the sample configs hold placeholders only (round 1); I saw no new credential material.

## What I could not verify
- I did not recompute the tree digest: `shasum` and `git ls-files` are outside my allowlist.
- I could not run sbt or Spark, or read Parquet.
- The `_run-manifest.json` read was cut off at 46.6k characters, so I did not read `disclosures` or `knownLimitations` in the file. Those rest on the code and on the doc's verbatim quotes.
- The Grep tool is not available to me, so I could not search untracked files.
- I did not fully read `modules/spark/README.md` (past line 80), `SemanticSummariesJob`, `InputFixture`, `GraphFixturesSpec` or the core config diffs (round 1 reviewed these).
- I did not re-run the script tests or check the mutation claims.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Phase 6 code review round 2 of the full uncommitted tree against HEAD 3321533; verdict, findings, round-1 resolution table.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain --untracked-files=all` (0)
- several `ls -laT` / `ls -laTR` / `ls` (0)
- `git show HEAD:README.md | grep -n -e "^#"` (0)
- `git show HEAD:.../Views.scala | grep ...` (twice, 0)
- `git show HEAD:docs/agent-runs/phase-05/handoff-phase6.md | grep ...` (twice, 0)
- `git diff HEAD -- <StableIds, SchemaVersions, scripts/emr/README.md, build.sbt, VersionLedgerSpec, docs/entity-resolution.md>` (0)
- `git diff HEAD --stat` (0)
- `git status --porcelain -- <constitutional and other module paths>` (0, empty)
- `.claude/hooks/validate-agent-files.sh --all` (0, VALIDATION PASSED)
- 3 blocked commands (see RISKS)
TEST RESULTS: not run (sbt is outside my allowlist). I relied on `verification/p6-wo-09-orchestrator-gate-round2.log`: EXIT(sbt check) 0; Passed 769 / 682 (1 skipped) / 57 / 292 / 911 / 83; replay EXIT 0.
VALIDATION RESULTS: validate-agent-files PASSED; digest equality checked by reading both sidecars; manual invariant and metric checks as listed.
ASSUMPTIONS:
1. File mtimes reflect the real edit order.
2. The truncated part of the run manifest matches what `RunOutputs.runManifest` builds.
3. The chat authorizations quoted in run-status.md are accurate.
RISKS: hook blocks, verbatim:
1. `git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --porcelain --untracked-files=all`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist".
2. `wc -l .../p6-wo-09-orchestrator-gate-round2.log`: same message.
3. `head -40 .../p6-wo-09-orchestrator-gate-round2.log`: same message.

After each block I used the plain allowlisted form or the Read tool; I did not rephrase any command to get around the guard.
MANUAL ACTION REQUIRED: human decisions on round-1 findings 7 and 13, gate conditions (a) to (d), and finding 5 here if the human prefers to accept the current F1 behaviour.
BLOCKED-ON OWNER:
- spark-engineer: finding 1 (code and test), 2 (code and scaladoc), 3 (RepairR3Spec), 5, 6.
- documentation-engineer: finding 1 (doc table), 2 (doc wording), 4.
- test-engineer: finding 3 (R3c).
- orchestrator: finding 7.
BLOCKED-ON EVIDENCE: none for this verdict. For acceptance: the tests and mutation evidence named under each finding, then a new `sbt check` with tree identity.
NEXT GATE: owner repairs, a new orchestrator gate (`sbt check` plus tree digest), then a fresh code-reviewer round 3. APPROVE is needed before the Phase 6 human gate.
