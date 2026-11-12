# Repair R5: property test pinning resolver member keys (review round 1, finding 10, LOW), plus R3 probes

| Field | Value |
|---|---|
| Owner | test-engineer |
| Change | Two new specs under `tests/adversarial/.../spark/` (`ResolverMemberKeyPropertySpec.scala`, `SparkR3AdversarialSpec.scala`); no production edits; the 23 P6-WO-07 tests are unchanged |
| Validation | `../verification/r5-test-engineer-sbt-check.log` (sha256 `27ff427f466ab160eb0594f00aaaffe0b21d771329900038bcda160f46830092`, matches the agent's stated hash): EXIT 0; core 769, Spark 57, adversarial 911, meta-build 83; marker recorded |
| Re-review | round 2 |

Agent report, verbatim:

---

Repair R5 is done. A new property test pins the core resolver member keys, and Spark's own key helpers, to the entity-resolution module's `MentionIds` functions. It compared 465,080 inputs and found 0 disagreements. A negative control shows the same harness catches 32,365 disagreements when given the old drifted formula, so the property is not vacuous. I also added the three optional R3 probes. All pass, so I found no new defect. `sbt -batch check` passed (EXIT=0) and recorded the gate marker. Recommended next step: send the two new spec files to code-reviewer for finding 10.

STATUS: DONE
OWNER: test-engineer
WORK ORDER: Repair R5 (Phase 6 review round 1, finding 10, LOW). Under tests/** only, add a property test pinning core `StableIds.resolverMemberMentionId` and `StableIds.workId` to entity-resolution `MentionIds.mentionId` / `MentionIds.sourceWorkId` over hostile record IDs and positions for every SourceType. Optionally add adversarial cases for the R3 behaviour. Run the specs and `sbt -batch check`.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/ResolverMemberKeyPropertySpec.scala (sha256 f2a55236ff2ae50e144964436fcc14eebb9cba38e681088909d0e852393cd1ff)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkR3AdversarialSpec.scala (sha256 cb9c588da296693265d2ab46fdc1ecb73ebeabd3013e35b899f8adde94b95526)

FILES MODIFIED: none. The 23 P6-WO-07 tests are unchanged; their hashes match the ones in my earlier report. There are no production edits.

COMMANDS RUN:
1. `sbt -batch "adversarial/testOnly ...ResolverMemberKeyPropertySpec ...SparkR3AdversarialSpec"`: exit 0 (7/7 on the first run).
2. Added the negative control, then ran `sbt -batch adversarial/Test/scalafmt "adversarial/testOnly ...ResolverMemberKeyPropertySpec ...SparkR3AdversarialSpec"`: exit 0 (8/8; scalafmt reformatted the 2 files).
3. `sbt -batch check`: EXIT=0. Ran 2026-11-11T09:32:34Z to 09:42:59Z, on HEAD 3321533 plus the uncommitted tree.
   - Raw log: agent scratchpad `r5-sbt-check.log` (copied to `../verification/r5-test-engineer-sbt-check.log`)
   - Log sha256: 27ff427f466ab160eb0594f00aaaffe0b21d771329900038bcda160f46830092
   - The log header lists the sha256 of every file in the spark adversarial directory.

TEST RESULTS:
`sbt -batch check` real tail:
```
[info] Passed: Total 769, Failed 0, Errors 0, Passed 769
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 57, Failed 0, Errors 0, Passed 57
[info] Passed: Total 911, Failed 0, Errors 0, Passed 911
[success] Total time: 620 s (0:10:20.0), completed Nov 11, 2026, 3:42:58 AM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[success] Total time: 1 s, completed Nov 11, 2026, 3:42:59 AM
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
- The adversarial project now has 911 tests: 903 before, plus these 8.
- The 23 P6-WO-07 tests all pass, unchanged.
- The marker was written by the build's gate step, not by me.

Pass/fail table (package `org.scholarchain.adversarial.spark`):

| Test | Expected | Observed |
|---|---|---|
| R5: core resolverMemberMentionId and Spark Keys agree with resolver MentionIds.mentionId | Equal Right values, or both refuse. Positions <= 0 refuse on both sides | PASS. 10 SourceTypes x 4,228 record IDs x 11 positions = 465,080 comparisons, 233,450 Right on the resolver side, 0 disagreements |
| R5: core workId and Spark Keys agree with resolver MentionIds.sourceWorkId (WORK members) | Same agreement rule, null record ID included | PASS, 0 disagreements |
| R5 control: the same harness detects a drifted key formula | More than 100 disagreements for the old `mentionId("<source>:<raw id>", ordinal)` | PASS, 32,365 disagreements |
| R5: null record ID and null source | Both sides agree; core refuses a null source | PASS |
| R5: hand anchors | Mixed-case and padded OpenAlex URLs map to the bare key; sources never share a key; position 1 and 2 differ; 0 and -1 refuse; ORCID refuses on both sides | PASS |
| R3a: a rejected-link position is the same UNLINKED singleton as one with no link | For no link, LINKED without an ACCEPTED decision, two links, and a source-ref mismatch: identical W1 table (A: P2 C2 T2 W2; B: P1 C1 W1; singleton: P1 C1 W1); singleton UNLINKED, with its AUTHORED row and its A-singleton edge; exactly one INTEGRITY drop with the right reason and recordKind `identity-link` (none when there is no link); 0 PAIR_ENDPOINT_NOT_AUTHORED; Q and C never become nodes | PASS |
| R3b: pass-through tables are byte-equal copies | non-linked links: 4 lines; unresolved decisions: 2; conflict decisions: 1. Data-file lines equal the resolver lines as sorted multisets; manifest counts match; no invariant failures | PASS |
| R3c: changing bridge.randomSeed changes the run ID and config hash | runId and configHash differ; `seeds.bridge.randomSeed` is 42 vs 43 | PASS |

Totals: 8 new tests, 8 passed, 0 failed, 0 ignored.

VALIDATION RESULTS:
- scalafmtCheckAll, scalafmtSbtCheck and Test/compile: [success].
- The meta-build test passed (83/83).
- No Hadoop classpath problem appeared.
- Hostile inputs:
  - Prefixes: mixed-case OpenAlex URL prefixes, a doubled prefix, DOI and ORCID URL prefixes.
  - Whitespace: tab, CR/LF, NBSP, em space, zero-width space, BOM.
  - Characters: percent and already-encoded sequences, reserved characters, quotes and backslashes, control characters, Latin, CJK and emoji.
  - Empty and blank IDs, `null`, and 300- and 5,000-character IDs.
  - 3,000 generated IDs (seed 6007).
  - Positions: 1, 2, 7, 1000, 65536, Int.MaxValue-1, Int.MaxValue, 0, -1, -7, Int.MinValue.

ASSUMPTIONS:
1. "Agreement on refusal" means both sides refuse; the violation codes are not compared. Core reports a bad position as MALFORMED_ID and the resolver as INVALID_VALUE (documented in the spec). A throw on one side only counts as a disagreement.
2. "Every SourceType the resolver handles" is read as all 10 `SourceType` values, since `MentionIds` accepts any of them.
3. The Spark `Keys` helpers are compared on a filler `WorkRecord`, because they read only `source` and `sourceRecordId`. Int.MinValue is skipped for them, because it has no zero-based ordinal.
4. A LINK_POLICY_MISMATCH probe is not included. A second identity policy version in the links file makes the run refuse at input (exactly one version is required), so this rejection cannot be produced on its own through files.

RISKS:
1. The pinning is behavioural. Both functions currently delegate to the same `StableIds.workId` / `StableIds.mentionId`, so the test guards against future drift on either side; it does not give an independent derivation. The hand anchors add a few independent values.
2. No hook or permission block occurred.
3. Provenance: inputs are generated in the test (seed 6007, plus fixture temp dirs, not kept). Configs come from the Spark module's `config/local-sample-application.conf` (graph block replaced; `randomSeed` rewritten for R3c). Code is HEAD 3321533 plus the uncommitted tree. Outputs go to JVM temp dirs only.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer re-review of finding 10 (the R5 tests) on the current tree.
