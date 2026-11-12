# Repair R11: review round 3 findings 1, 2 (human decision (b)), 3, 4 and 5 (spark part)

| Field | Value |
|---|---|
| Owner | spark-engineer |
| Source | `../reviews/round-03-code-reviewer.md`; human decision "Drop and count it" (`../run-status.md`) |
| Status | PARTIAL: the code is done; `sbt check` is red only on adversarial cases 1 and 2 (test-engineer's; routed as R12) |
| Validation | `../verification/r11-spark-engineer-sbt-check-expected-2-failures.log`: core 769, hadoop 682 (1 skipped), ER 292, Spark 67, all passing; adversarial 911 with 2 failed (cases 1 and 2, checked by the orchestrator with `grep "==> X"`). `../verification/r11-mutations.out`: 6 mutations, each `restored=yes`. Real run: `../verification/r11-real-run.log`; sidecars in `../verification/r11-run-manifests/` |
| Orchestrator checks | No source or test file is newer than the gate log |
| Re-review | round 4 |

Agent report, verbatim:

---

Repair R11 is done in code. `sbt -batch check` exits 1, red only on adversarial cases 1 and 2 (`SparkIdentityAdversarialSpec`), as you expected: they still encode the R8 rule that kept the mutual pair. I did not edit them; the exact failing assertions and new values are below for test-engineer. Every other test passes. All six R11 mutations fail their tests. The real re-run (`target/phase6/spark-r11`) changes no table: same run ID, record counts and digests as R8; only the disclosure and limitation texts changed.

STATUS: PARTIAL

OWNER: spark-engineer

WORK ORDER: Repair R11, code review round 3 findings 1, 2 (human decision option (b), "Drop and count it"), 3, 4 and 5 (my part); re-run the real inputs into target/phase6/spark-r11 and compare with docs/agent-runs/phase-06/verification/r8-run-manifests/; finish with sbt -batch check. Limits: modules/spark/** only, no new library, no build change, no commits.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/src/test/scala/org/scholarchain/spark/RepairR11Spec.scala (3 tests)

FILES MODIFIED (all under /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/):
- src/main/scala/org/scholarchain/spark/jobs/CoauthorGraphJob.scala
- src/main/scala/org/scholarchain/spark/jobs/CanonicalTablesJob.scala
- src/main/scala/org/scholarchain/spark/RunOutputs.scala
- src/main/scala/org/scholarchain/spark/Export.scala
- src/test/scala/org/scholarchain/spark/GraphFixturesSpec.scala
- src/test/scala/org/scholarchain/spark/RepairR8Spec.scala
- README.md

Local output (not source): /Users/ktran/Documents/GitHub/ScholarChain1/target/phase6/spark-r11/run-9e35908d2405e70f02d7e11b7fb56137. Nothing outside modules/spark/** was edited.

COMMANDS RUN (logs in the agent scratchpad):
- `sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/test`: exit 0, 66/66 (`r11-spark1.log`). The finding 4 test was added afterwards.
- `sbt -batch ... "sparkAnalytics/testOnly *RepairR11Spec"`: exit 0, 3/3 (`r11-spark2.log`).
- `r11-mutations.sh`: six mutations, each run against its tests and then restored; every run exited 1 as intended. All sources were restored, confirmed by grep. Output: `r11-mutations.out` (copied to `../verification/r11-mutations.out`).
- LocalRun real-input run into target/phase6/spark-r11 (same flags as R8, local[4]): EXIT=0 (`run-r11.log`, copied to `../verification/r11-real-run.log`).
- python3 comparison against r8-run-manifests: read-only.
- `sbt -batch check`: EXIT=1 (`sbt-check-r11.log`, copied to `../verification/r11-spark-engineer-sbt-check-expected-2-failures.log`).

Fixes per finding. Mutation results are in `r11-mutations.out`, with line numbers from the current files:

| Finding | Fix | Test | Fails when reverted |
|---|---|---|---|
| 2, option (b) | Job 2 computes the node each position WOULD have under the resolver's mapping: the rejected canonical ID (`rejectedNodeId`) for an F1 or NODE_ID_COLLISION position, otherwise the node actually used. A pair whose two would-be nodes are equal is dropped and counted as POLICY/RESOLUTION_SELF_PAIR (`resolutionSelfPairsDropped`). The drop row's detail names the rejected mapping. The positions keep their UNLINKED singletons, AUTHORED rows and pairs with OTHER positions. Collision decision: a rejected LINKED position and the colliding singleton on ONE record would be one node, so that pair is dropped and counted too. Two rejected positions of one record on one ID can't reach the collision check, because F1 catches them first. `f1RejectedMappingPairs` is retired: the dropped count is `resolutionSelfPairsDropped`, and the old C(k,2) count also included pairs never emitted (round 3 finding 6). | GraphFixturesSpec: 2 F1 tests with hand-checked tables. RepairR8Spec: the collision test, plus the case-1 and case-2 shapes. | Yes. "keep-mutual-pairs" fails 5 tests: GraphFixturesSpec.scala:181 and :215, RepairR8Spec.scala:71, :137 and :174. |
| 1 (blocking) | `inheritedUncertainty` now states BOTH directions: an unmerged person's own metrics can be split or understated, and each coauthor of that person sees several nodes for one person, which OVERSTATES the coauthor's C_r and W_r. knownLimitations[1] says the same ("can understate C_r and W_r of one person and OVERSTATE C_r and W_r of that person's coauthors"). Both append a `RejectedMappings` sentence with this run's counts, read from the ledger (no literals): F1 INTEGRITY rows, NODE_ID_COLLISION rows and `resolutionSelfPairsDropped`. | RepairR11Spec: an F1 fixture end to end through AnalyticsRunner asserts both texts and the counts (2 positions, 0 collisions, 1 mutual pair); a fixture without F1 states zero counts. | Yes. "disclosure-one-direction" fails at RepairR11Spec.scala:62; "limitation-one-direction" fails at RepairR11Spec.scala:62 and :72. |
| 3 | I re-ran the pass-through re-serialization mutation against the current RepairR8Spec. | — | Yes. "passthrough-reserialize" fails at RepairR8Spec.scala:244 (end-to-end bytes) and :287 (the PassThrough.check test). |
| 4 | T_r is now "sums the coauthors per paper (team size - 1)" and M_r "maximises the coauthors per paper (team size - 1)"; no metricSupport statement says "team sizes". | RepairR11Spec finding 4 test | Yes. "team-sizes" fails at RepairR11Spec.scala:82. |
| 5 (my part) | The invariant moved into `PassThrough.check`, which `write` uses. It now also compares a keep-all copy against the source file's sha256 read again on the driver (an independent read). The count part is described as a COUNT check in the scaladoc and README. The RepairR8Spec test now calls `PassThrough.check` itself: faithful copies give (0, none); a count mismatch gives (1, none); a re-serialized copy gives (1, "some"); a changed source gives (1, "all"). Its title is now accurate: "PassThrough.check, the invariant write runs, flags a re-serialized copy, a changed source and a count mismatch". | RepairR8Spec | Yes. "check-no-source-read" fails at RepairR8Spec.scala:327. |

VALIDATION RESULTS:
R11 (`spark-r11/run-9e35908d2405e70f02d7e11b7fb56137`) against r8-run-manifests:

| What | R8 | R11 | Reason |
|---|---|---|---|
| runId | run-9e35908d2405e70f02d7e11b7fb56137 | same | no input or configuration change |
| configHash | — | equal | same reason |
| Tables | 32 | 32 | every record count and recordDigest equal (no differences) |
| contentHash | — | differs on the 27 Parquet tables | Parquet footer encoding order varies across JVMs; record digests are equal. The 3 pass-through tables and the 2 empty tables are unchanged. |
| Invariants | 57 | 57, 0 failures | — |
| Driver actions | 298 | 297 | the F1 pair-count reduce ("pairs between positions of one F1 group") was removed |
| Counters | f1RejectedMappingPairs = 0 | absent | retired |
| disclosures.inheritedUncertainty | — | changed | finding 1. Now: "...in BOTH directions... OVERSTATES the coauthor's C_r and W_r... Rejected mappings: 0 position(s)... and 0 because... NODE_ID_COLLISION...; ...and 0 mutual pair(s)... were dropped and counted as POLICY/RESOLUTION_SELF_PAIR, never kept as edges." |
| knownLimitations[1] | — | changed | finding 1, same additions |
| disclosures.metricSupport | — | changed | finding 4, the T_r and M_r wording |
| Other disclosures and knownLimitations | — | unchanged | — |

On the sample there are no F1 or collision rows, so no table changes, as you expected.

TEST RESULTS:
`sbt -batch check`, EXIT=1. Raw log: agent scratchpad `sbt-check-r11.log`

```
[info] Passed: Total 769, Failed 0, Errors 0, Passed 769
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 67, Failed 0, Errors 0, Passed 67          <- sparkAnalytics
[error] Failed: Total 911, Failed 2, Errors 0, Passed 909       <- adversarial
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 725 s (0:12:05.0), completed Nov 11, 2026, 9:57:05 AM
```

There is no "Recorded passing gate" line, so the marker was not updated. The 83-test suite after the adversarial suite did not run, because sbt stopped first. Formatting checks passed.

Adversarial tests that now fail because of option (b). I did not edit them.

Case 1, `SparkIdentityAdversarialSpec` "P6-07 case 1: a would-be resolution self-pair: the mapping is rejected (F1), counted, never merged; positions kept":
- First failing assertion: assertStats in W1, "P,C,T,M,W of" s0 (scid-v1:03f03ed3725730617f2747614c458f12). Obtained (1,1,2,2,1); expected (1,2,2,2,2).
- New values, checked in RepairR8Spec "case 1 shape":

| Researcher | P | C | T | A | M | W |
|---|---|---|---|---|---|---|
| A | 1 | 1 | 1 | 1.0 | 1 | 1 |
| B | 1 | 2 | 2 | 2.0 | 2 | 2 |
| C | 1 | 1 | 1 | 1.0 | 1 | 1 |
| s0 | 1 | 1 | 2 | 2.0 | 2 | 1 |
| s2 | 1 | 1 | 2 | 2.0 | 2 | 1 |

| Assertion | Old | New |
|---|---|---|
| W1 edges | 4 | 3: A-C (2002, s2), B-s0 (2001, s1), B-s2 (2001, s1); the S0-S2 edge is gone |
| POLICY/RESOLUTION_SELF_PAIR | 0 | 1 |
| resolutionSelfPairsDropped | 0 | 1 |
| f1RejectedMappingPairs | 1 | absent (counterValue returns 0) |

- Unchanged: SAME_RECORD_POSITIONS_ONE_RESEARCHER is 2 with the same keys, and each detail names A; PAIR_ENDPOINT_NOT_AUTHORED is 0; authored is 5 (s1: s0, B, s2); A's mentionIds are only s2's position.

Case 2, `SparkIdentityAdversarialSpec` "P6-07 case 2: two positions of one record LINKED (each by its own ACCEPTED link) to one researcher: mapping rejected, both kept as singletons":
- First failing assertion: SparkIdentityAdversarialSpec.scala:159, `e1.keySet == Set(pairKey(fs(0), fs(1)), pairKey(d, e)) ++ gPairs`. Obtained 5 edges: D-E and the 4 g pairs between a B position and a C position (g#0-g#1, g#0-g#3, g#1-g#2, g#2-g#3). The f#0-f#1 edge and the g#0-g#2 and g#1-g#3 edges are gone.
- Other new values, checked in RepairR8Spec "case 2 shape":

| Value | Old | New |
|---|---|---|
| POLICY/RESOLUTION_SELF_PAIR | 0 | 3 (f A-A, g B-B, g C-C) |
| resolutionSelfPairsDropped | 0 | 3 |
| f1RejectedMappingPairs | 3 | absent (0) |

- Unchanged: nodes are D, E and the 6 UNLINKED singletons; AUTHORED rows 8; SAME_RECORD_POSITIONS_ONE_RESEARCHER 6; PAIR_ENDPOINT_NOT_AUTHORED 0; works 3; every edge weight 1.

ASSUMPTIONS:
1. "Would be one node under the resolver's mapping" means the rejected canonical ID for a rejected position, otherwise the node used. That covers F1 groups exactly and the collision self-pair.
2. Retiring f1RejectedMappingPairs is cleaner than keeping a second count that differs from the dropped count only by pairs never emitted (round 3 finding 6).
3. The rejected-mapping counts in the disclosures come from the canonical-tables job's drop counters and the coauthor-graph counter.

RISKS:
1. sbt check is red on exactly the 2 adversarial failures above, so the Stop hook blocks ("BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes"). I cannot clear it without editing tests/**. I have not touched .claude/.last-test-run.
2. The hand-off tool accepts one report per run; earlier reports from this agent were delivered, so this one may be refused. The same report is repeated in plain text.
3. Since R8, the coauthors of F1-rejected positions still get an overstated C_r and W_r (D in the f1 fixture: C = 3, W = 3). This is now disclosed with counts, not removed.
4. No new hook block in R11.

MANUAL ACTION REQUIRED: none from me.

BLOCKED-ON OWNER:
- test-engineer (R12): update SparkIdentityAdversarialSpec cases 1 and 2 to the values above, drop the `f1RejectedMappingPairs` assertions, and retitle R3b.
- documentation-engineer (R13): `docs/graph-analytics.md` needs the two-direction disclosure quotes, the option (b) rule (including the collision self-pair and the retired counter), the T_r and M_r wording, and the pass-through count-check wording.

BLOCKED-ON EVIDENCE: a passing sbt -batch check on this tree; it needs the test-engineer update.

NEXT GATE: R12 test-engineer update, then sbt -batch check EXIT 0 with the "Recorded passing gate" line, then code-reviewer round 4.
