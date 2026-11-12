# Repair R9: F1 adversarial cases 1 and 2 re-derived, and R3c made sensitive (review round 2, findings 3 and 5)

| Field | Value |
|---|---|
| Owner | test-engineer |
| Change | Tests only: `SparkIdentityAdversarialSpec.scala` (cases 1 and 2; sha256 `5e171cb3…`) and `SparkR3AdversarialSpec.scala` (R3c rewritten, R3b uses the new helpers; sha256 `a5bfff32…`). Both hashes were checked by the orchestrator |
| Independence | test-engineer derived the new case 1 and 2 values by hand from the rule, without being given spark-engineer's values. They match the values in spark-engineer's R8 report exactly (orchestrator comparison of the two reports) |
| Validation | `../verification/r9-test-engineer-sbt-check.log` (sha256 `67a2a2645dfe7e9df911f3ada9d95d7fc085eff4440447902745843d9cc82c6e`, matches): EXIT 0; core 769, Spark 64, hadoop 682 (1 skipped), ER 292, adversarial 911, meta-build 83; marker recorded |
| Re-review | round 3 |

Agent report, verbatim:

---

Repair R9 is done, and `sbt -batch check` passes (EXIT=0, gate marker recorded). For finding 5, I re-derived cases 1 and 2 by hand from the F1 rule, and the R8 implementation matches my derivation exactly, so I found no defect. For finding 3, the R3c test now writes the fixture once, uses one checkpoint directory and byte-identical inputs, and changes only the bridge block. It also includes the converse checks: the same bridge gives the same run ID, and so does a change of `checkpointDir` alone. The old R3c passed vacuously for two reasons, not one. Besides the fresh checkpoint directory, each run rewrote the fixture under a new temp root, which changed the Hadoop and resolver run IDs and so the input digest. Recommended next step: send the two changed spec files to code-reviewer with round-2 findings 3 and 5.

STATUS: DONE
OWNER: test-engineer
WORK ORDER: Repair R9 (Phase 6 review round 2).
- Finding 5 consequence: re-derive by hand and update P6-07 cases 1 and 2 for the R8 rule (the F1 mapping is rejected and counted; positions stay UNLINKED singletons with their AUTHORED rows and pairs).
- Finding 3, test-engineer part: make R3c hold every input except the bridge equal, and add the converse (an equal bridge gives an equal run ID), plus a checkpointDir-only probe.
- Tests only.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkIdentityAdversarialSpec.scala: cases 1 and 2 rewritten; nothing else changed. sha256 5e171cb3924d825f236bfb6412690e4fd6cd46eeb817ea1e6b0e5c5db8799706.
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkR3AdversarialSpec.scala:
  - `runOnce` is replaced by `prepared` (writes the fixture once) and `runWith` (varies only the bridge block and the checkpoint directory).
  - R3c is rewritten.
  - R3b now uses the new helpers; its assertions are unchanged.
  - sha256 a5bfff32b3783981cf708257024a5c417e01a1a45ef8cba4c02ed6f54ed65a6f.

What I read (read-only) to confirm the semantics:
- `CanonicalTablesJob.scala`: F1 group, then `MentionState.unlinked(..., "SAME_RECORD_POSITIONS_ONE_RESEARCHER")` keeps the provisional ID as the node.
  - The INTEGRITY row has record kind `identity-link`, key = mention ID, and a detail naming the rejected ID.
  - The counter `f1RejectedMappingPairs` = C(k,2) per group.
  - NODE_ID_COLLISION is handled the same way.
- README "Rules that remove a position": `RESOLUTION_SELF_PAIR` is now a guard that is 0 on valid input.
- `Pipeline.configDigest`: since R8, `checkpointDir` is replaced by a constant in the digest. `AnalyticsRunner.configExtras` hashes `bridge` and `entityResolution.policyVersion`.

COMMANDS RUN:
1. `sbt -batch adversarial/Test/scalafmt "adversarial/testOnly ...SparkIdentityAdversarialSpec ...SparkR3AdversarialSpec"`: exit 1. Identity 7/7 passed. R3c failed on my own over-strict assertion: the manifest records `spark-checkpoint-dir` as a provenance input, and I had counted it as a data input. The run ID assertions before it had already passed.
2. Same command with only `SparkR3AdversarialSpec`, after excluding that provenance input from the data-input set and asserting it per run: exit 0 (3/3).
3. `sbt -batch check`: EXIT=0.
   - Run 2026-11-11T11:05:54Z to 11:17:45Z on HEAD 3321533 plus the uncommitted tree.
   - Raw log: agent scratchpad `r9-sbt-check.log` (sha256 67a2a2645dfe7e9df911f3ada9d95d7fc085eff4440447902745843d9cc82c6e; copied to `../verification/r9-test-engineer-sbt-check.log`). Its header lists the sha256 of each test file.

TEST RESULTS:
```
[info] Passed: Total 769, Failed 0, Errors 0, Passed 769
[info] Passed: Total 64, Failed 0, Errors 0, Passed 64
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 911, Failed 0, Errors 0, Passed 911
[success] Total time: 707 s (0:11:47.0), completed Nov 11, 2026, 5:17:44 AM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[success] Total time: 1 s, completed Nov 11, 2026, 5:17:45 AM
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
- The adversarial project has 911 tests, all passing. The two expected failures in the R8 log are fixed.
- The marker was written by the build's gate step, not by me.

Pass/fail table, with the new hand-derived values:

| Test | Hand-derived expectation | Observed |
|---|---|---|
| P6-07 case 1 (s1: A,B,A; s2: A,C) | **Nodes:** A, B, C LINKED; S0 = singleton(s1,0) and S2 = singleton(s1,2) UNLINKED (5 nodes). **W1 edges:** A-C, B-S0, B-S2, S0-S2, each (1, year, year, [work]). **W1 stats** (P C T A M W): A 1 1 1 1.0 1 1; B 1 2 2 2.0 2 2; C 1 1 1 1.0 1 1; S0 and S2 each 1 2 2 2.0 2 2. **Counting:** INTEGRITY SAME_RECORD_POSITIONS_ONE_RESEARCHER = 2, keys = the s1#0 and s1#2 mention IDs, each detail naming A's ID; f1RejectedMappingPairs = 1; RESOLUTION_SELF_PAIR = 0; resolutionSelfPairsDropped = 0; PAIR_ENDPOINT_NOT_AUTHORED = 0. **Rows:** 5 AUTHORED (s1 → {S0, B, S2}); A's mentions = [s2#0]. **No merge:** no node holds two s1 positions. **Other:** B's uncertainty unlinked = 2, share 1.0; no self-loop; no invariant failures | PASS |
| P6-07 case 2 (f: A,A; g: B,C,B,C; h: D,E) | **Precondition:** each F1 position has its own ACCEPTED LINKED link (unchanged). **Nodes:** D, E LINKED plus 6 UNLINKED singletons (f#0, f#1, g#0..g#3); A, B and C get no node. **Rows:** 8 AUTHORED. **W1 edges:** F0-F1, the C(4,2) = 6 pairs among G0..G3, and D-E, all weight 1 (8 edges). **W1 stats:** F0 and F1 1 1 1 1.0 1 1; G0..G3 1 3 3 3.0 3 3; D and E 1 1 1 1.0 1 1. **Counting:** F1 INTEGRITY rows = 6, keys = the 6 mention IDs; f1RejectedMappingPairs = 3; RESOLUTION_SELF_PAIR = 0; PAIR_ENDPOINT_NOT_AUTHORED = 0. **Other:** 3 works; no invariant failures | PASS |
| R3c: only the bridge block changes the run ID; equal bridge and any checkpointDir keep it | Five runs on one written fixture and one checkpoint directory C (byte-identical Spark config). Rerun with the same bridge: runId and configHash equal. Different checkpointDir only: equal. Seed 43: different. sampleSize 32: different, and different from seed 43. Data inputs (name, path, hash) equal in all runs. The Spark config document hash is equal except in the other-checkpoint run. `spark-checkpoint-dir` is recorded per run as provenance. `bridge.randomSeed` is 42 vs 43 | PASS |
| R3a and R3b, and the other 24 Spark adversarial tests | unchanged expectations | PASS |

Mismatches between my hand derivation and the implementation: none.

VALIDATION RESULTS:
- scalafmtCheckAll, scalafmtSbtCheck and Test/compile: [success]. The meta-build test passed (83/83).
- R3c sensitivity: the two equality probes show that every input except the bridge block is identical. So the seed and size inequalities can only come from `bridge` being in the digest. If `bridge` were dropped from `configExtras`, the seed-43 run would get the base run ID and the test would fail. I did not run that mutation, because a mutation needs a production edit; spark-engineer's RepairR3Spec part of finding 3 covers it.

ASSUMPTIONS:
1. Key and detail of the F1 INTEGRITY row: the work order's rule only requires the row and the count, so I took the key (mention ID) and the "names the rejected canonical ID" detail from the README's R8 rule.
2. `f1RejectedMappingPairs` = C(k,2) per F1 group, as in the README. I derived 1 for case 1 and 3 for case 2.
3. Recording `spark-checkpoint-dir` in the manifest inputs while leaving it out of the run ID is intended provenance, not a defect.

RISKS:
1. During development I wrote two vacuous assertions (`|| true` in case 1, `>= 0, true` in R3c). I removed or replaced both before the gate; neither is in the final tree.
2. No hook or permission block occurred.
3. Provenance: the inputs are fixtures generated inside the tests (JVM temp dirs, not kept). Configs are the Spark module's `config/local-sample-application.conf` with its graph and bridge lines replaced. Code is HEAD 3321533 plus the uncommitted tree.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none. For information: the production-mutation evidence for finding 3 (removing `bridge` from `configExtras` must fail a test) belongs to spark-engineer's part (RepairR3Spec).

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer round 3 on findings 3 and 5 for the current tree.
