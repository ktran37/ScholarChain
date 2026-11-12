# Repair R8: review round 2 Spark findings 1, 2, 3 (spark part), 5 and 6

| Field | Value |
|---|---|
| Owner | spark-engineer |
| Source | `../reviews/round-02-code-reviewer.md` |
| Status | PARTIAL: the code is done; `sbt check` is red only on adversarial cases 1 and 2, which encode the old F1 rule and belong to test-engineer (routed as R9) |
| Validation | `../verification/r8-spark-engineer-sbt-check-expected-2-failures.log`: core 769, hadoop 682 (1 skipped), ER 292, Spark 64, all passing; adversarial 911 with 2 failed (case 1 and case 2 in `SparkIdentityAdversarialSpec`, checked by the orchestrator with `grep "==> X"`). Mutation evidence: `../verification/r8-mutations.out` (six mutations, each `sbt exit 1; restored=yes`). Real run: `../verification/r8-real-run.log`; sidecars in `../verification/r8-run-manifests/` |
| Orchestrator checks | No source file is newer than the gate log. The scratchpad mutation-backup directory is empty, so no mutated source was left in place |
| Re-review | round 3 |

Agent report (the resent copy; the first hand-back was refused by the harness), verbatim:

---

Repair R8 is done in code, but `sbt -batch check` is red: EXIT=1, with exactly two failures. They are adversarial cases 1 and 2 in SparkIdentityAdversarialSpec, which still encode the old F1 rule (the positions were dropped). I did not edit them; their exact new values are below for test-engineer. Every other test passes. All six fixes failed their tests when reverted, and the real re-run changes no table content. I have made no code changes since the coordinator's resend request.

STATUS: PARTIAL

OWNER: spark-engineer

WORK ORDER: Repair R8, code review round 2 Spark findings 1, 2, 3 (the RepairR3Spec part), 5 and 6. Then re-run the real inputs into target/phase6/spark-r8 and compare with docs/agent-runs/phase-06/verification/r3-run-manifests/. Finish with sbt -batch check. Limits: modules/spark/** only, no new library, no build change, no commits.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/src/test/scala/org/scholarchain/spark/RepairR8Spec.scala (5 tests)

FILES MODIFIED (all under /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/):
- src/main/scala/org/scholarchain/spark/RunOutputs.scala
- src/main/scala/org/scholarchain/spark/Export.scala
- src/main/scala/org/scholarchain/spark/Pipeline.scala
- src/main/scala/org/scholarchain/spark/SparkSupport.scala
- src/main/scala/org/scholarchain/spark/jobs/CanonicalTablesJob.scala
- src/test/scala/org/scholarchain/spark/RepairR3Spec.scala
- src/test/scala/org/scholarchain/spark/GraphFixturesSpec.scala
- README.md
- Local output (not source): /Users/ktran/Documents/GitHub/ScholarChain1/target/phase6/spark-r8/run-9e35908d2405e70f02d7e11b7fb56137

Nothing outside modules/spark/** was edited.

COMMANDS RUN (logs are in the agent scratchpad):
- `sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/Test/compile`: exit 0.
- `sbt -batch ... sparkAnalytics/test`: exit 1. Only the two old F1 expectations in GraphFixturesSpec failed; I rewrote them.
- `sbt -batch ... "sparkAnalytics/testOnly *RepairR8Spec *GraphFixturesSpec *RepairR3Spec"`, three runs:
  - exit 1: three bugs in my own tests. A closure captured the suite, a relabel helper split on the "-" inside scid-v1 IDs, and the 30 s munit timeout was too short.
  - exit 1: a test compile error (wrong field name).
  - exit 0: 29/29 passed.
- `r8-mutations.sh`: six mutations, each run against its test and then restored; every run exited 1 as intended. All sources were restored, confirmed with grep. Output: `r8-mutations.out` (copied to `../verification/r8-mutations.out`).
- `sbt -batch "sparkAnalytics/testOnly *RepairR8Spec"`: exit 0, 5/5 passed.
- LocalRun real-input run into target/phase6/spark-r8 (same flags as R3, local[4]): EXIT=0. Log: `run-r8.log` (copied to `../verification/r8-real-run.log`).
- Read-only comparisons: a python3 manifest diff, a pyarrow row diff with the run ID masked (`rowdiff.py`), and `shasum -a 256` of each resolver file against its copy.
- `sbt -batch check`, twice: EXIT=1 both times. The final tree's log is `sbt-check-r8-final.log` (copied to `../verification/r8-spark-engineer-sbt-check-expected-2-failures.log`).

Per-finding fixes, tests and mutation evidence:

| Finding | Fix | Test | Fails when reverted |
|---|---|---|---|
| 1 (MEDIUM) | Every MetricSupport entry now names "CALIBRATION / RESEARCHER_IDENTITY; CALIBRATION / WORK". The list comes from the new `MetricPartitions.Metrics`: 18 metrics, previously 13. New entries: componentSize, communitySize, crossCommunityDegree, distanceEstimate, temporalChange. Each statement says why WORK matters: accepted WORK links pick the representative record, so positions on the other records get no node and lose their pairs. | RepairR3Spec finding 3 test (replaces the old line-238 assertion). It requires both partitions for an explicit list of 18 metrics, no extra metric, and the WORK wording. | Yes. "metric-identity-only" fails at RepairR3Spec.scala:332. |
| 2 (LOW) | Pass-through copies now keep raw bytes. One executor task per resolver file copies it through the Hadoop FileSystem API, splitting at `\n` and keeping each line's own ending. The decision tables keep the whole file, so each copy has its resolver file's sha256. The links table keeps the non-blank non-LINKED lines byte for byte. The invariant is renamed "pass-through <t> files are byte copies of the kept source lines (sha256)". It checks three things: each written file's sha256 equals the kept source bytes, a keep-all copy equals its source file, and the lines read back equal the kept records. New counters: `passThrough/<t>/task=<T>/sourceLines` and `keptRecords`. | RepairR8Spec: one test copies a CRLF file with a blank line, reversed key order and extra spaces, and expects equal bytes; a second calls `copyFile` directly and shows a re-serialized copy gets a different sha256. | Yes. "passthrough-reserialize" fails both byte tests (RepairR8Spec.scala:139 and :181). |
| 3 (LOW, my part) | (a) An end-to-end test through `AnalyticsRunner.execute`, the production path that uses configExtras. All runs share ONE checkpointDir; only bridge.randomSeed (42 to 43) or sampleSize (64 to 8) changes. (b) Design decision: checkpointDir is now left out of `configDigest`, replaced by a fixed placeholder. The run manifest still records it as input `spark-checkpoint-dir` (path, plus a hash of the path text), and it stays inside the hashed config document input. | RepairR3Spec "finding 1 end to end (AnalyticsRunner.configExtras)" and "checkpointDir is a scratch path: runs differing only in it share the run ID and configHash". | Yes, both. "configExtras-no-bridge" (removing bridge from configExtras) fails the first; "checkpoint-hashed" fails the second at RepairR3Spec.scala:167. |
| 5 (LOW) | F1 and NODE_ID_COLLISION now reject the mapping, not the position. Each position stays its own UNLINKED singleton `identityId(mentionId)` (via `MentionState.unlinked`) and keeps its AUTHORED row and pairs. It still gets the INTEGRITY row, which now names the rejected canonical ID (new internal field `rejectedNodeId`). The collision check now runs after F1. RESOLUTION_SELF_PAIR keeps its meaning (both positions resolve to one node under the mapping actually used), so it is 0 on valid input. The former F1 self-pairs are counted by the new counter `f1RejectedMappingPairs`, C(k,2) per group. The README now lists exactly which rules remove a position: MERGED_WORK_NON_REPRESENTATIVE_RECORD; DUPLICATE_SELECTED_WORK_ID; POSITION_WITHOUT_AUTHORSHIP, DUPLICATE_AUTHORSHIP and AUTHORSHIP_INCONSISTENT_WITH_WORK; RESEARCHER_INVALID (then AUTHORED_DANGLING_RESEARCHER); AUTHORED_DANGLING_WORK. | GraphFixturesSpec: two F1 tests rewritten with full stats and edge tables. RepairR8Spec: a node-ID collision test, plus two tests with the shapes of adversarial cases 1 and 2. | Yes. "f1-drops-position" fails both GraphFixtures F1 tests; "collision-drops-position" fails at RepairR8Spec.scala:68. |
| 6 (NIT) | The SparkSessions.local scaladoc now says both properties are set to the `shufflePartitions` argument, not from configuration. LocalRun passes 4, then resets only `spark.sql.shuffle.partitions`. README wording tightened to match. | n/a | n/a |

Real re-run, R8 (`spark-r8/run-9e35908d2405e70f02d7e11b7fb56137`) against r3-run-manifests:

| What | R3 | R8 | Reason |
|---|---|---|---|
| runId | run-faea26b8bc1d943913f12e6e6811c99e | run-9e35908d2405e70f02d7e11b7fb56137 | checkpointDir no longer hashed (finding 3) |
| configHash | sha256:24df3187… | sha256:8cca54b54397b3deb34ce06f2fa4e71bec3982df7e498fa5e0207a985b6764b3 | same reason |
| Tables | 32 | 32 | all record counts equal |
| recordDigest | — | 23 differ | Only the run ID in provenance. With the run ID masked, every table is row-equal to the R3 run (no tables differ). Unchanged digests: works, venues, topics, institutions, cross-community-edges, drop-records and the 3 pass-through tables. |
| contentHash of works, venues, topics, institutions | — | differ; digests equal | Parquet footer encoding order varies by JVM (known) |
| Pass-through contentHash | — | equal to R3 | The real resolver files use `\n` and have no blank lines. All 4 decision copies have their resolver file's sha256 (checked with shasum). |
| Invariants | 57 | 57, 0 failures | the 3 pass-through invariants are renamed |
| Driver actions | 297 | 298 | one bounded takeOrdered collects the copy results |
| Manifest inputs | — | adds `spark-checkpoint-dir` | finding 3 |
| New counters | — | f1RejectedMappingPairs = 0; pass-through counters | identity links: 57 kept of 464 lines; work links: 18 of 130; decisions: 5/25 CONFLICT and 123/3 UNRESOLVED (identity/work) |
| metricSupport | 13 entries | 18 entries, each naming both partitions | finding 1 |
| knownLimitations | — | unchanged | — |

Finding 5 changes nothing on the sample: there are no F1 or collision rows. The scalafmt checks passed inside sbt check.

TEST RESULTS:
`sbt -batch check` tail. EXIT=1. Raw log: agent scratchpad `sbt-check-r8-final.log`

```
[info] Passed: Total 769, Failed 0, Errors 0, Passed 769
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 64, Failed 0, Errors 0, Passed 64          <- sparkAnalytics
[error] Failed: Total 911, Failed 2, Errors 0, Passed 909       <- adversarial
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 681 s (0:11:21.0), completed Nov 11, 2026, 4:56:54 AM
```

- There is no "Recorded passing gate" line, so the marker was not updated.
- The 83-test suite that ran last in R3 did not run, because the failure stopped sbt first.
- The other adversarial Spark suites pass: SparkEndToEnd 8/8, SparkGraph 4/4, SparkR3 3/3 (R3b and R3c included), SparkWindowTeam 4/4, ResolverMemberKeyProperty 5/5.

Adversarial tests that now fail because of the F1 change. I did not edit them.

Case 1, `SparkIdentityAdversarialSpec` "P6-07 case 1: a self-pair created by resolution is an F1 integrity violation, never merged":
- Fails at SparkIdentityAdversarialSpec.scala:44 (assertStats on the W1 researcher set): two new researchers appear.
- The full new values below are confirmed by the module test RepairR8Spec "adversarial case 1 shape". x0 is `f.singleton("s1",0)` and x2 is `f.singleton("s1",2)`.

| Researcher | P | C | T | A | M | W |
|---|---|---|---|---|---|---|
| A | 1 | 1 | 1 | 1.0 | 1 | 1 |
| B (old: C 0, W 0) | 1 | 2 | 2 | 2.0 | 2 | 2 |
| C | 1 | 1 | 1 | 1.0 | 1 | 1 |
| x0 | 1 | 2 | 2 | 2.0 | 2 | 2 |
| x2 | 1 | 2 | 2 | 2.0 | 2 | 2 |

- W1 edges: {A-C, B-x0, B-x2, x0-x2}.

| Value | Old | New |
|---|---|---|
| INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER | 2 | 2 (unchanged; same record keys, category INTEGRITY) |
| POLICY/RESOLUTION_SELF_PAIR | 1 | 0 (absent) |
| counter resolutionSelfPairsDropped | 1 | 0 |
| INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED | 2 | 0 (absent) |
| counter canonical-tables f1RejectedMappingPairs | — | 1 |
| AUTHORED rows on s1 | {B} | {B, x0, x2} |
| AUTHORED total | 3 | 5 |

- Unchanged: A's mentionIds are still only the s2 position, and the no-self-loop check is still 0.

Case 2, `SparkIdentityAdversarialSpec` "P6-07 case 2: two positions of one record LINKED (each by its own ACCEPTED link) to one researcher are both rejected":
- Fails at SparkIdentityAdversarialSpec.scala:103.
- New values, confirmed by RepairR8Spec "adversarial case 2 shape":

| Value | Old | New |
|---|---|---|
| Nodes | {D, E} | {D, E} plus 6 UNLINKED singletons (f#0, f#1, g#0..g#3) |
| AUTHORED rows | 2 | 8 |
| SAME_RECORD_POSITIONS_ONE_RESEARCHER | 6 | 6 (unchanged) |
| RESOLUTION_SELF_PAIR | 3 | 0 |
| PAIR_ENDPOINT_NOT_AUTHORED | 4 | 0 |
| f1RejectedMappingPairs | — | 3 |
| Works | 3 | 3 |
| W1 edges | D-E only | 8, each weight 1: D-E, f#0-f#1, and the 6 pairs among g#0..g#3 |

- The test's precondition part (links and accepted decisions) is not affected.

VALIDATION RESULTS: as in the R8 against R3 comparison above. 57 invariants with 0 failures on the real run; the masked row diff shows no differing tables; the pass-through sha256 values match their resolver files.

ASSUMPTIONS:
1. Every metric computed from the coauthor graph or from the set of included works depends on both partitions, as the reviewer's rule says.
2. Excluding checkpointDir from the digest is right because it changes no output. I recorded it as a manifest input entry because the core manifest has no field for scratch settings.
3. The pair between two F1-rejected positions becomes an ordinary edge between two distinct singletons. This follows from rejecting the mapping while never dropping a mention. It is counted by f1RejectedMappingPairs, not as RESOLUTION_SELF_PAIR.
4. The F1 and collision INTEGRITY rows now use record kind `identity-link` (previously `position`), the same as the R3 finding-5 cases. Adversarial case 1 checks only category and record keys.
5. In a filtered pass-through table, blank lines are not records and are not kept; a keep-all copy keeps them.

RISKS:
1. sbt check is red on exactly the 2 adversarial failures above. The Stop hook keeps blocking with: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes." I cannot clear it without editing tests/**, which this work order forbids. I have not touched .claude/.last-test-run.
2. My first R8 hand-back was refused with "Nothing was sent: an earlier report of yours was already delivered". This report is the resend.
3. Pass-through files are created with overwrite=false. If a Spark task is retried after a partial write, the run fails instead of overwriting.
4. The collision check runs once, after F1. A cascade, where a newly unlinked position's own ID equals another LINKED canonical ID, is caught by RESEARCHER_INVALID rather than handled specially. The README documents this.
5. No new hook block this round. Earlier history stands: the P6-WO-02 Write workaround (round-1 finding 7, the human's decision) and the blocked `.claude/` ls.

MANUAL ACTION REQUIRED: none from me.

BLOCKED-ON OWNER:
- test-engineer: update SparkIdentityAdversarialSpec cases 1 and 2 to the R8 values above. The F1 integrity counts stay; the positions become UNLINKED singletons with AUTHORED rows and pairs. R3c may now share one checkpointDir.
- documentation-engineer: docs/graph-analytics.md needs the MetricSupport table (18 metrics, both partitions), the byte-level pass-through wording, the checkpointDir decision, and the F1, collision and position-removal rules.

BLOCKED-ON EVIDENCE: a passing sbt -batch check on this tree, which needs the test-engineer change above.

NEXT GATE: the test-engineer expectation update, then sbt -batch check EXIT 0 with the "Recorded passing gate" line, then code-reviewer round 3.
