# Phase 6 code review, round 3

Reviewer: `code-reviewer` (fresh, independent, read-only). Tree: HEAD `3321533` plus the uncommitted working tree as identified in `../verification/p6-wo-09-gate-round3.md`. Saved by the orchestrator verbatim on 2026-11-11.

## Orchestrator routing of round-3 findings

| # | Severity | Owner | Handling |
|---|---|---|---|
| 1 | LOW (blocking) | spark-engineer (code, test); documentation-engineer (doc) | fix after the human decides finding 2 |
| 2 | LOW (human decision) | human; spark-engineer and test-engineer if option (b) | asked of the human on 2026-11-11 |
| 3 | NIT | spark-engineer | re-run the pass-through mutation against the current file (R11) |
| 4 | NIT | spark-engineer | fix (R11) |
| 5 | NIT | spark-engineer, test-engineer, documentation-engineer | fix the wording (R11 to R13) |
| 6 | NIT | documentation-engineer | fix (R13) |
| 7 | NIT | orchestrator | the `.crc` sidecars were removed from the evidence copies (64 files, done); code and rule versions staying `/1` before the first commit is recorded for the human |

---

VERDICT: REQUEST CHANGES

**Summary.** The round-2 repairs are in the code and they work. All 7 round-2 findings are resolved in code, tests and docs, and none of the round-1 resolutions has regressed. I compared the gate replay's `_table-digests.json` with `r8-run-manifests/_table-digests.json` myself: all 32 recordCount and recordDigest values are equal, so determinism holds on the current tree. One small defect blocks APPROVE. The run manifest's uncertainty disclosure only says unmerged identities make metrics "split or understated". It doesn't say they can also *overstate* their coauthors' C_r, and since R8 the F1 change produces exactly that case. One related question needs the human (finding 2).

**Next step.** Ask the human to decide finding 2 first, because that answer changes the finding-1 fix. Then send finding 1 to spark-engineer (the code and its test) and documentation-engineer (the doc), and run round 4.

## Findings (most severe first)

**1. LOW (blocking). Disclosure 3 and knownLimitations[1] give only one direction of the identity-uncertainty bias. R8 makes the other direction concrete.**
- Where:
  - `modules/spark/src/main/scala/org/scholarchain/spark/RunOutputs.scala:652` (`inheritedUncertainty`: "C_r, W_r, components, … can be split or understated").
  - `RunOutputs.scala:714` (knownLimitations[1]: "can understate C_r and W_r of one person").
  - Quoted verbatim in `docs/graph-analytics.md:864-869` and `:945-947`.
- Owner: spark-engineer (code and test); documentation-engineer (doc).
- Problem: when one person is split into several unmerged nodes, each coauthor of that person sees several coauthor nodes, so the coauthor's C_r goes up, not down. Since R8, F1-rejected positions stay as singletons and coauthor with each other. That inflates C_r and W_r of the record's other authors, and adds an edge between two nodes the resolver called one person. `f1RejectedMappingPairs` is a counter, but no disclosure mentions it.
- Concrete failure: `GraphFixturesSpec.scala:207-237` (f1: A A D). D gets C_r = 3 and W_r = 3, but the resolver says D has 1 distinct coauthor. `RepairR8Spec.scala:113-130` (case-1 shape): B gets C = 2 and W = 2 where the merged reading gives 1 and 1. A Phase 9 answer quoting the manifest would say D's breadth "can be understated" when it is overstated.
- To accept:
  - Both statements name the overcount direction for coauthors of unmerged nodes, and the F1 case with this run's `f1RejectedMappingPairs` value.
  - A test asserts the new text.
  - The doc quotes are updated.

**2. LOW (human decision, or fix). After R8, the would-be resolution self-pair is kept as a coauthor edge, so "drop self-pairs created by resolution (count them)" is now met only vacuously.**
- Where:
  - `CanonicalTablesJob.scala:334-367`, and `CoauthorGraphJob.scala:436-442` (`RESOLUTION_SELF_PAIR` is now structurally 0).
  - Spec: README Phase 6 job 2 ("Drop self-pairs created by identity resolution"); `work-orders/prompt.md:35` and the verification list at `:65` ("a self-pair produced by resolution").
- Owner: the human (decision); spark-engineer if a code change is chosen.
- Problem: F1 rejects the mapping, so the pair (S0, S2) becomes an ordinary edge. That follows logically from F1, but it reverses the README's "drop" rule.
- Also, test-engineer's "independent" derivation in R9 followed a work order that already said the positions keep "their AUTHORED rows and pairs" (`repairs/repair-09`, WORK ORDER). So it confirms the arithmetic, not this design choice.
- Two options:
  - (a) The human records at the gate that the F1 mutual pairs are kept.
  - (b) Keep the positions and their other pairs, but drop and count each F1 group's mutual pairs as `RESOLUTION_SELF_PAIR`. This changes the expected values in GraphFixturesSpec, RepairR8Spec and adversarial cases 1 and 2.
- On the sample the count is 0.

**3. NIT. The mutation evidence for RepairR8Spec came from an earlier revision of the file.**
- `verification/r8-mutations.out:11-12` cites `RepairR8Spec.scala:139` and `:181`. In the current file, line 139 is inside the F1 case-1 test and line 181 is scaladoc. The pass-through assertions are now at `:227-243` and `:272`.
- The case-shape tests (`:88-177`) were inserted after the mutation run; the offset of 91 lines fits.
- Read by hand, the current byte tests would still fail under re-serialization. Owner: orchestrator or spark-engineer: note it, or re-run that one mutation.

**4. NIT. Two metric descriptions in the run manifest contradict the coauthor convention.**
- `RunOutputs.scala:997` says "T_r sums team sizes" and `:999` says "M_r maximises team sizes". The code uses `n - 1` (`CollaborationStatsJob`; docs section 3).
- These strings end up in every manifest's `metricSupport` statements. Owner: spark-engineer.

**5. NIT. The pass-through check wording overclaims in three places.**
- `docs/graph-analytics.md:472` says "the lines read back equal the kept records". The code checks only the count (`Export.scala:552`, `count == records`).
- The `RepairR8Spec.scala:264` title says "the byte invariant fails", but the test never runs the invariant in `PassThrough.write`. Note also that the invariant hashes the written file against bytes hashed from the same stream, so real byte fidelity rests on the end-to-end byte test (`:213-262`).
- The R3b title (`SparkR3AdversarialSpec.scala:177`) says "byte-equal" but compares sorted line multisets (`:211`).
- Owners: documentation-engineer, spark-engineer, test-engineer.

**6. NIT. Two statements in `docs/graph-analytics.md` are out of date.**
- `:666-667` and `:1165-1172` say no R8 double run is recorded yet. The round-3 gate now records it (log line 1422, `DIGESTS_EQUAL_IGNORING_CONTENTHASH True`).
- `:192-193` says each F1 pair "is now an ordinary edge". But `f1RejectedMappingPairs` counts C(k,2) would-be pairs, including pairs never emitted (team above maxTeamSize, or no year).
- Owner: documentation-engineer.

**7. NIT. Evidence housekeeping.**
- Hadoop `.crc` sidecars were copied into `verification/p6-wo-09-gate-r3-run-manifests/_lineage/` and `r3-run-manifests/_lineage/`.
- `SparkVersions.CodeVersion` and the rule versions stay `/1` although R3 and R8 changed behaviour. That is acceptable before the first commit, but the human should know `/1` means the committed tree.
- Owner: orchestrator / spark-engineer.

## Round-2 findings

| # | Status | Basis |
|---|---|---|
| 1 MEDIUM, MetricSupport | RESOLVED | `MetricPartitions.Metrics` has 18 entries, each naming both partitions (`RunOutputs.scala:675-684, 989-1013`); `RepairR3Spec.scala:297-339` requires exactly those 18; mutation "metric-identity-only" fails at `:332` (matches the current file); doc table at `:871-914` |
| 2 LOW, byte-level pass-through | RESOLVED | raw-byte `copyFile` through the Hadoop FS API (`Export.scala:435-478`); whole-file copies for decisions; invariant renamed; byte tests in `RepairR8Spec`; doc 14.4 sha256 check. Wording nits are finding 5 |
| 3 LOW, configExtras test gap | RESOLVED | end-to-end through `AnalyticsRunner.execute` with one checkpointDir (`RepairR3Spec.scala:138-157`); mutation "configExtras-no-bridge" fails; R3c rewritten with a single fixture, converse checks and a checkpoint-only probe (`SparkR3AdversarialSpec.scala:218-270`); checkpointDir left out of `configDigest` (`Pipeline.scala:38-52`) and recorded as `spark-checkpoint-dir` (`RunOutputs.scala:464-480`); "checkpoint-hashed" mutation fails at `:167` |
| 4 LOW, stale docs and position-removal claim | RESOLVED | gate pointer, R3 replay and counts corrected. I checked the removal table (`docs:213-228`) against `CanonicalTablesJob` and it is exact. Small forward-reference staleness is finding 6 |
| 5 LOW, F1/collision delete positions | RESOLVED in code and tests | positions stay UNLINKED singletons and the INTEGRITY row carries `rejectedNodeId` (`CanonicalTablesJob.scala:357-394`); collision test in `RepairR8Spec.scala:42-86`; adversarial cases 1 and 2 match my own hand derivation. Consequences are findings 1 and 2 |
| 6 NIT, SparkSessions scaladoc | RESOLVED | `SparkSupport.scala:77-84` |
| 7 NIT, evidence copies | RESOLVED | `r7-infra-engineer-script-test.log` is present; digest comparison printed in the raw gate log (lines 1418-1422) |

**Round-1 regressions:** none.
- Finding 1: still wired, and now tested end to end.
- Finding 2: no sample literal in `RunOutputs`.
- Findings 4, 5, 9, 11: tests still present and green.
- Finding 12: 32 lineage files in the gate-r3 copy.
- Finding 14: script comments name `SparkAnalyticsMain`.
- Findings 7 and 13 remain human decisions, unchanged.

## What I verified
- **Identity logic read line by line:** F1 grouping, collision after F1, AUTHORED cogroup, node grouping, and the job-2 self-pair and endpoint branches. `RESOLUTION_SELF_PAIR` and `PAIR_ENDPOINT_NOT_AUTHORED` are 0 on valid F1 input.
- **Hand derivation:** I re-derived adversarial cases 1 and 2 and the GraphFixtures F1 tables by hand; they are correct under the R8 rule.
- **Pass-through copy:** CRLF and blank-line handling, UTF-8 safety of the `\n` split, one bounded `takeOrdered`, and `overwrite=false` (a retry fails rather than writes twice; disclosed).
- **Config digest:** what it covers and what it leaves out; the run ID stays independent of checkpointDir.
- **Gate log:** tree identity is identical before and after (lines 3-6 and 1424-1427); `EXIT(sbt check) 0` at line 1404, with core 769, Spark 64, ER 292, hadoop 682 (1 skipped), adversarial 911 and meta 83; replay EXIT 0; same run ID and configHash as R8.
- **Determinism:** compared all 32 digests myself; equal. Only the Parquet contentHash differs; the pass-through contentHash is equal.
- **Boundaries:** no change to constitutional files, README, other modules, `project/Versions.scala` or Dependencies. The build and spec diffs add only the approved test-scope edge, with no new coordinate. `validate-agent-files.sh --all`: VALIDATION PASSED.
- **Protected evidence:** no `human-gate*`, `ratification*` or `commit.txt` under phase-06.
- **Secrets and scripts:** the sample config holds placeholders only. The script is dry-run by default and fail-closed.
- **Timing:** all Spark source mtimes (latest RepairR8Spec, 04:44:59 local) are before the gate start (05:21:52 local, 11:21:52Z).

## What I could not verify
- Running sbt, Spark, mutations, `shasum`, or reading Parquet: all outside my allowlist.
- The tree digest: not recomputed.
- The run manifest JSON: it is one ~38k-token line, too large to read, so the manifest text rests on the code. Disclosures and knownLimitations are generated by `RunOutputs`.
- The Grep tool is unavailable, so I couldn't search untracked files.
- The core contracts and scripts are unchanged since round 2, per the gate record; I spot-checked them only.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Phase 6 code review round 3 of the full uncommitted tree against HEAD 3321533: verdict, findings, round-2 resolution table, round-1 regression check.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git diff --stat` (0)
- `git status --porcelain --untracked-files=all` (0)
- `git show HEAD:README.md | grep -n -e "^#"` (0)
- `git diff HEAD -- docs/entity-resolution.md` (0)
- `git show HEAD:docs/entity-resolution.md | grep -n -i "canonicalId"` (0)
- `ls -laTR .../modules/spark/src` (0)
- `ls -laT .../docs/agent-runs/phase-06/verification` (0)
- `.claude/hooks/validate-agent-files.sh --all` (0, VALIDATION PASSED)
- `git diff HEAD -- build.sbt project/src/test/scala/VersionLedgerSpec.scala` (0)
- `git status --porcelain -- <constitutional, README, other modules, infra, project ledger files>` (0, empty)
- 2 blocked (see RISKS)
TEST RESULTS: not run (sbt is outside my allowlist). I relied on `verification/p6-wo-09-orchestrator-gate-round3.log`: EXIT(sbt check) 0 (line 1404); Passed 769 / 64 / 292 / 682 (1 skipped) / 911 / 83; replay EXIT 0; DIGESTS_EQUAL_IGNORING_CONTENTHASH True (line 1422).
VALIDATION RESULTS: validate-agent-files PASSED; I compared the 32 recordDigest and recordCount values of the R8 and gate-r3 sidecars myself (equal); manual invariant, metric and identity checks as listed.
ASSUMPTIONS:
1. File mtimes reflect the real edit order.
2. The run manifest text equals what `RunOutputs` builds; the JSON was too large to read.
3. The chat authorizations quoted in run-status.md are accurate.
RISKS: hook blocks, verbatim:
1. `git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff --stat`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff --stat".
2. `grep -n "MetricPartitions\|metricSupport\|…" .../RunOutputs.scala`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer".

After each block I used the plain allowlisted form or the Read tool; I didn't rephrase any command to get around the guard.
MANUAL ACTION REQUIRED:
- The human decides finding 2 (keep or drop F1 mutual pairs).
- Existing human-decision items, unchanged: round-1 findings 7 and 13; gate conditions (a) to (d), including the missing `human-gate-authorize.md` (authorized in chat), EMR NOT RUN, Scala 2.12 vs 2.13; documentation-engineer's disclosed Bash scratchpad writes (repair-10, RISKS 1).
BLOCKED-ON OWNER:
- spark-engineer: finding 1 (disclosure text and test); finding 2 if the human picks option (b); finding 4; finding 5 (test title).
- documentation-engineer: finding 1 doc quotes; findings 5 and 6.
- test-engineer: finding 5 (R3b title); case 1 and 2 expectations if option (b) is chosen.
- orchestrator: findings 3 and 7.
BLOCKED-ON EVIDENCE: none for this verdict. For acceptance: the new disclosure test output, a new `sbt check` with tree identity, and a replay digest comparison.
NEXT GATE: human decision on finding 2, owner repairs, orchestrator gate (`sbt check` plus tree digest plus replay), then a fresh code-reviewer round 4. The schedule guard in prompt.md applies at round 4.
