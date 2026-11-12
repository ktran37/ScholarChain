# Repair R12: adversarial F1 cases under the human's option (b), a collision probe, and R3b byte check (review round 3, findings 2 and 5)

| Field | Value |
|---|---|
| Owner | test-engineer |
| Change | Tests only: `SparkIdentityAdversarialSpec.scala` (cases 1 and 2 rewritten; new case 2b; sha256 `fad2c087…`) and `SparkR3AdversarialSpec.scala` (R3b rewritten to raw-byte sha256 checks with a CRLF source; sha256 `b20015f7…`). Hashes checked by the orchestrator |
| Independence | Values were derived by hand from the stated rule. They match spark-engineer's R11 values (orchestrator comparison: case 1 singletons P1 C1 T2 A2.0 M2 W1, three W1 edges, RESOLUTION_SELF_PAIR 1; case 2 five W1 edges, RESOLUTION_SELF_PAIR 3). As the round-3 reviewer noted, this confirms the arithmetic of the rule, not the design choice, which the human made |
| Validation | `../verification/r12-test-engineer-sbt-check.log` (sha256 `35ea00a1…`, matches the agent's stated hash): EXIT 0; hadoop 682 (1 skipped), Spark 67, core 769, ER 292, adversarial 912, meta-build 83; marker recorded |
| Re-review | round 4 |

Agent report, verbatim:

---

Repair R12 is done, and `sbt -batch check` passes (EXIT=0, gate marker recorded). I re-derived cases 1 and 2 by hand under the human's "Drop and count it" rule. The R11 implementation matches my derivation exactly, so I found no defect. I also added a NODE_ID_COLLISION self-pair probe (case 2b). R3b now compares raw bytes: the copied decision files must have the same sha256 as the resolver files, and the links table must match the non-LINKED lines byte for byte. To make that check bite, one resolver file is rewritten with CRLF line endings, which a line-based copy would not reproduce. Recommended next step: send the two changed spec files to code-reviewer with round-3 findings 2 and 5.

STATUS: DONE
OWNER: test-engineer
WORK ORDER: Repair R12 (Phase 6 review round 3, findings 2 and 5).
- Task 1: re-derive and update P6-07 cases 1 and 2 by hand for option (b). F1 positions stay UNLINKED singletons with their AUTHORED rows and their other pairs; each F1 group's mutual pairs are dropped and counted as POLICY/RESOLUTION_SELF_PAIR. The retired counter `f1RejectedMappingPairs` comes out. Optionally add a NODE_ID_COLLISION probe.
- Task 2: make R3b's "byte-equal" claim true (raw bytes / sha256) or retitle it.
- Tests only.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkIdentityAdversarialSpec.scala: cases 1 and 2 rewritten, new case 2b; nothing else changed. sha256 fad2c087ebaf5d4c7c981d75576db03275a4c0cb84f9b118a72d223055a22c28.
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkR3AdversarialSpec.scala: R3b rewritten and retitled; the unused `dataLines` helper and `CollectionConverters` import removed; R3a and R3c unchanged. sha256 b20015f7ae8034175aabe0db50a949b8149116518d02e5422a47f9a5b7de6cef.

Rule confirmation (read-only):
- `CoauthorGraphJob.perWorkPairs` now tests `wouldBe = rejectedNodeId.orElse(rawNodeId)`. A pair whose two positions would be one node under the resolver's mapping (an F1 group, or a NODE_ID_COLLISION position with the colliding singleton) is dropped as `POLICY/RESOLUTION_SELF_PAIR`.
- `CanonicalTablesJob` keeps such positions as UNLINKED provisional singletons and writes one INTEGRITY row each (key = mention ID; the detail names the rejected ID).
- `f1RejectedMappingPairs` no longer exists under modules/spark/src/main.

COMMANDS RUN:
1. `sbt -batch adversarial/Test/scalafmt "adversarial/testOnly ...SparkIdentityAdversarialSpec ...SparkR3AdversarialSpec"`: exit 0 (8 + 3 = 11/11).
2. `sbt -batch check`, after removing the now-unused import: EXIT=0.
   - Run 2026-11-11T16:07:20Z to 16:19:34Z on HEAD 3321533 plus the uncommitted tree.
   - Raw log: agent scratchpad `r12-sbt-check.log` (sha256 35ea00a14b6002a3606eb7c8cfbbc27678a5c71b5631c5c11902a305b5cebb48; copied to `../verification/r12-test-engineer-sbt-check.log`). Its header lists the sha256 of each test file.

TEST RESULTS:
```
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 67, Failed 0, Errors 0, Passed 67
[info] Passed: Total 769, Failed 0, Errors 0, Passed 769
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 912, Failed 0, Errors 0, Passed 912
[success] Total time: 728 s (0:12:08.0), completed Nov 11, 2026, 10:19:33 AM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[success] Total time: 1 s, completed Nov 11, 2026, 10:19:34 AM
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
- The adversarial project has 912 tests (911 + case 2b), all passing. The two expected failures in the R11 log are fixed.
- The marker was written by the build's gate step, not by me.

Pass/fail table, with the hand-derived values:

| Test | Hand-derived expectation | Observed |
|---|---|---|
| P6-07 case 1 (s1: A,B,A; s2: A,C) | **Nodes:** A, B, C LINKED; S0 = singleton(s1,0) and S2 = singleton(s1,2) UNLINKED (5). **Pairs:** s1: S0-B kept, **S0-S2 dropped**, B-S2 kept; s2: A-C. **W1 edges:** A-C, B-S0, B-S2, each (1, year, year, [work]); no S0-S2 edge and no self-loop. **W1 stats** (P C T A M W): A 1 1 1 1.0 1 1; B 1 2 2 2.0 2 2; C 1 1 1 1.0 1 1; S0 and S2 each **1 1 2 2.0 2 1** (team of 3 still gives T 2). **Counting:** INTEGRITY F1 = 2, keys = the s1#0 and s1#2 mention IDs, detail names A; RESOLUTION_SELF_PAIR = 1, its key containing S0, S2 and the s1 work ID; resolutionSelfPairsDropped = 1; PAIR_ENDPOINT_NOT_AUTHORED = 0; `f1RejectedMappingPairs` absent from every job's counters. **Rows:** 5 AUTHORED, none lost; A's mentions = [s2#0]; no node holds two s1 positions. **Other:** B's uncertainty unlinked 2, share 1.0; no invariant failures | PASS |
| P6-07 case 2 (f: A,A; g: B,C,B,C; h: D,E) | **Precondition:** each F1 position has its own ACCEPTED LINKED link. **Nodes:** D, E LINKED plus 6 UNLINKED singletons; A, B, C get no node. **Rows:** 8 AUTHORED. **Pairs:** f's F0-F1 dropped; g's G0-G2 (B-B) and G1-G3 (C-C) dropped; G0-G1, G0-G3, G1-G2, G2-G3 kept; D-E kept. **W1 edges:** 5, all weight 1. **W1 stats:** F0 and F1 **1 0 1 1.0 1 0**; G0..G3 **1 2 3 3.0 3 2**; D and E 1 1 1 1.0 1 1. **Counting:** F1 INTEGRITY = 6 (keys = the 6 mention IDs); RESOLUTION_SELF_PAIR = 3; resolutionSelfPairsDropped = 3; PAIR_ENDPOINT_NOT_AUTHORED = 0; retired counter absent. **Other:** 3 works; no invariant failures | PASS |
| P6-07 case 2b (new): NODE_ID_COLLISION self-pair (n1: A, n:Q, D; n2: A, B; A's links rewritten to name the singleton S = identityId(n1#1)) | **Nodes:** N0, M0 (A's rejected positions) and S UNLINKED; B, D LINKED. S holds only its own mention, and A's ID is not a node. **Pairs:** n1's N0-S dropped as a self-pair; N0-D and S-D kept; n2's M0-B kept. **W1 stats:** N0 and S 1 1 2 2.0 2 1; D 1 2 2 2.0 2 2; M0 and B 1 1 1 1.0 1 1. **Counting:** INTEGRITY/NODE_ID_COLLISION = 2 (keys n1#0, n2#0); RESOLUTION_SELF_PAIR = 1. **Rows:** 5 AUTHORED. No invariant failures | PASS |
| R3b (retitled): "pass-through data files are raw-byte copies: decision files sha256-equal, links the non-LINKED lines' bytes" | The identity UNRESOLVED decision file is rewritten with CRLF endings before the run. Then, for each task: `resolution-unresolved-decisions/task=T/part-00000` and `resolution-conflict-decisions/task=T/part-00000` have the same sha256 as the resolver's `decisions/task=T/outcome=…/decisions.jsonl`, and the CRLF bytes survive. `resolution-non-linked-links/task=T/part-00000` has the same sha256 as the resolver link file's non-LINKED raw lines with terminators, in file order. Records: links 4, unresolved 2, conflict 1, equal to the manifest counts. No invariant failures | PASS |
| R3a, R3c, and the other 26 Spark adversarial tests | unchanged | PASS |

Mismatches between my hand derivation and the implementation: none.

VALIDATION RESULTS:
- scalafmtCheckAll, scalafmtSbtCheck and Test/compile: [success]. The meta-build test passed (83/83).

ASSUMPTIONS:
1. The human's decision ("Drop and count it", recorded in run-status.md) applies per F1 group: all C(k,2) mutual pairs are dropped and every other pair is kept. This is how I derived case 2: 1 dropped pair on f, 2 on g.
2. The pass-through part-file layout `<table>/task=<TASK>/part-00000`, one file per resolver source file, comes from `PassThrough.write`. A different layout would fail the test with a missing-file error, not pass silently.
3. The NODE_ID_COLLISION self-pair rule (a rejected position's pair with the colliding singleton on one record) comes from the R11 rule and the CanonicalTablesJob scaladoc. Note the rule-sourcing limit the reviewer raised in round 3 finding 2: case 2b's derivation follows that stated rule, so it confirms the arithmetic, not an independently chosen design.

RISKS:
1. No hook or permission block occurred.
2. Provenance: the inputs are fixtures generated inside the tests (JVM temp dirs, not kept). One resolver decision file is deliberately rewritten with CRLF endings inside the test's temp dir. Code is HEAD 3321533 plus the uncommitted tree.

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer round 4 on round-3 findings 2 (option b expectations) and 5 (R3b) for the current tree.
