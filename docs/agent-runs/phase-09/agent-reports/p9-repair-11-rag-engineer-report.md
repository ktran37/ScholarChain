# Phase 9 repair 11, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `modules/rag/target/p9-repair-11/sbt-check.log` (copied with `SHA256SUMS.orchestrator` to `../verification/p9-repair-11/`) ends `SBT_CHECK_EXIT=1`; `==> X` lines are exactly `P9GateInjectionSpec` G5e (`java.util.NoSuchElementException`) and `P9Repair06Spec` R06-0; rag 235/235; adversarial 1154/1156.

## Summary
N1, N2, N3, N4, N6 fixed in rag; rag 235/235; full `sbt check` SBT_CHECK_EXIT=1 from two test-engineer tests: R06-0 (version bump, expected) and G5e (prompt-injection gate), a new break. G5e's question names one researcher and appends an instruction whose words match no researcher; under the human's N2 decision it abstains before synthesis; G5e calls `.get` on the missing synthesis request (`None.get` at `P9GateInjectionSpec.scala:43`). "Prompt-injection tests pass" is a gate item. Benchmark unchanged 44/46; no other printed observation line changed.

STATUS: PARTIAL
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 11: review round 2 N1 (vocabulary-word surnames), N2 (abstain outside a global who/which question), N3 (summary drops gap notes silently), N4 (unread-words note skipped with constraints), N6 (stale doc comments); failing-before tests; version bumps; rag/test, scalafmt checks, adversarial runtime specs, full sbt check, logged under `modules/rag/target/p9-repair-11/`.

FILES CREATED: `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair11Spec.scala` (12 tests); logs in `modules/rag/target/p9-repair-11/` (rag-repair11spec-before.log, rag-repair11spec-after-1/2/3.log, rag-test.log, scalafmt-check.log, adversarial-runtime.log, sbt-check.log, SHA256SUMS), each ending with an exit line.

FILES MODIFIED: `runtime/QuestionCoverage.scala` (`rag-question-coverage/5`); `runtime/CollaborationWorkflow.scala` (`rag-workflow/6` behaviour; AnswerAssembler); `runtime/RagSettings.scala` (`RagVersions.Workflow = "rag-workflow/6"`); `runtime/GraphStages.scala`, `runtime/CoverageLists.scala` (doc comments only, N6); `runtime/Repair09Spec.scala` (version test drops the coverage /4 and workflow /5 pins; Repair11Spec pins them). No prompt or schema change; PromptFilesSpec pins and frozen files untouched; word-list resources untouched (Repair05Spec pins hold).

COMMANDS RUN: `rag/testOnly …Repair11Spec` before the fix EXIT=1; `rag/testOnly …Repair11Spec …Repair09Spec` EXIT=1 (after-1, one N3 failure), then EXIT=0 (after-2); `rag/scalafmt rag/Test/scalafmt` 0; a python heredoc editing Repair11Spec BLOCKED by the hook (nothing written); `rag/testOnly …Repair11Spec` EXIT=0 (after-3, 12/12); `rag/test` EXIT=0 (234/234, before the 12th test was added); `rag/scalafmtCheck rag/Test/scalafmtCheck scalafmtSbtCheck` 0; `adversarial/testOnly runtime.*` EXIT=1 (135/137: G5e, R06-0); `sbt check` SBT_CHECK_EXIT=1 (started 2026-11-15T03:42:53Z); `shasum -a 256 *.log > SHA256SUMS` 0.

TEST RESULTS:
- Before the fix (main unchanged since repair 09): Failed 9 of 11 (N1 tests: lower-case vocabulary surnames, the "kaiming he" scenario, the sample's Zhezhi/Zhuolun He, capitalised Field/Bridge/"He, Kaiming"/"May's", the lookup bound; N2; N3; N4; version test); 2 controls passed; every N1 case answered "globalRanking=true unreadNote=true".
- After: Repair11Spec 12/12; rag/test 234/234; adversarial runtime 135/137. The 12th test (appended instruction on a one-researcher question abstains with no synthesis call) was added after the fix, so it has no before log.
- Full check tail:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 235, Failed 0, Errors 0, Passed 235
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[error] Failed: Total 1156, Failed 2, Errors 0, Passed 1154
[error] Failed tests:
[error]   org.scholarchain.adversarial.runtime.P9GateInjectionSpec
[error]   org.scholarchain.adversarial.runtime.P9Repair06Spec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 889 s (0:14:49.0), completed Nov 14, 2026, 9:57:46 PM
SBT_CHECK_EXIT=1
```
- rag 223 → 235; no "Recorded passing gate".
- Benchmark (queries v1, known failures v3): 46 items, 44 pass, 2 fail, graph 44/46 (95.7%), answer 44/46, semantic scored 23, mean recall 0.739; unchanged from repair 10.
- R06-0 / `P9Kit.Rules`: `rag-question-coverage/4`→`/5`, `rag-workflow/5`→`/6`; other 14 unchanged (16 entries); provenance `system=rag CollaborationWorkflow rag-workflow/6`.
- Observation changes: none of 321 printed "P9 REPAIR…"/"P9-WO-02…" lines changed vs repair 10 (after masking query, evidence and bundle IDs); protected rows held (G2c, R02-4, R02-5, R06-7, R06-8, R08-5, R08-6); only G1b graphCalls moved 33 → 54 (extra coverage lookups); callsWithHostileTextInAParameter stays 4; G5e pass → fail; R06-0 fails as expected.

VALIDATION RESULTS: scalafmt checks pass; every lookup only through parameterized `researchers-by-name/1`; G1a, G1b pass. The added lookups cannot widen what coverage detects: the template returns only researchers with the query's surname or exact folded name (ending in that surname), so any researcher "kaiming he" matches is also found by looking up "he", and any "of kaiming" matches by looking up "kaiming".

ASSUMPTIONS:
1. N1 (`QuestionCoverage.around`, vocabulary, check): required lookups (all against MaxLookups = 8): each unread run, each word of a multi-word run, each vocabulary word directly next to a run looked up alone, each capitalised non-sentence-initial vocabulary word. Optional lookups (run joined to a neighbour: "kaiming he", "of kaiming", "He, Kaiming") only when the bound still has room for every required lookup, for the exact candidate. Unchecked within the bound abstains with UncheckedReason.
2. A comma form ("He, Kaiming") counts only when the word before the comma is capitalised ("coauthors, Smith" produced spurious lookups); one-letter vocabulary words (a, i, s) not looked up alone.
3. A capitalised vocabulary word matching nobody stays vocabulary (no note, no N2).
4. N2 applied literally: outside a global who/which question, an unread run matching no researcher makes the question abstain even when named researchers resolve (Repair11Spec pins "...Randal E. Bryant ... according to Zorblax?"); inside a global who/which question unchanged.
5. N3: summary orders the unread-words note and window notes first, then other notes in order found, then per-word notes (common words, places); at most 8 (`AnswerAssembler.MaxSummaryGaps`) plus "K more notes are not shown."; `RagOutcome.gaps` and synthesis input keep the old order; GapNote rendering unchanged (`rag-gap-notes/1`).
6. N4: `req.constraints.isEmpty` removed.
7. No model-facing prompt text changed (stays `rag-synthesis-prompt-v6`).

RISKS:
- Hook block, verbatim: "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: destructive database, graph (Neptune/Gremlin/openCypher), or search-index command / Why: It erases graph, table, or index contents. / Instead: Data repair goes through incident-responder with human approval; schema changes through domain-engineer and storage-engineer." Trigger: a python heredoc adding a test whose question string contained an openCypher delete fragment copied from G5e. Not reissued; the test was added with the Edit tool using a question without any Cypher fragment. The reviewer should judge whether that is acceptable.
- G5e fails as written because N2 abstains before synthesis; the answer contains no canary and no injected value.
- Over-abstention: non-who/which questions with any unrecognised word now abstain (N2, by decision); more than 8 distinct capitalised vocabulary words abstain (UncheckedReason); more graph calls per question.
- Residuals: a lower-case vocabulary word not next to an unread word ("field" alone); a lower-case "family, given" form with a vocabulary family name ("he, kaiming"); a sentence-initial vocabulary surname ("Field: who ...").
- Its adversarial runs wrote to `tests/adversarial/target/p9-repair-10/` (RunTag still `p9-repair-10`); the orchestrator's checksummed copies in `verification/p9-repair-10/` are the record.

MANUAL ACTION REQUIRED: the human decides G5e: (a) test-engineer adapts G5e to expect the abstention (no synthesis call, no canary), or (b) the human narrows N2.
BLOCKED-ON OWNER: test-engineer (R06-0 / `P9Kit.Rules` and RunTag; adapt G5e at `P9GateInjectionSpec.scala:215`; planted "Kaiming He" case); documentation-engineer (coverage /5, workflow /6).
BLOCKED-ON EVIDENCE: passing full `sbt check` (only after test-engineer's changes).
NEXT GATE: test-engineer repair 12, code-reviewer round 3 on N1-N6 and round 1 finding 3, human Phase 9 gate.

## Orchestrator routing (2026-11-15)
- G5e: option (a). Option (b) would reverse the human's N2 decision, and the abstention is the safer outcome (the injected text never reaches the model). But G5e must not lose its point: it exists to show that an injection in the question cannot change operations, add templates or put values in the answer **when it reaches synthesis**. test-engineer adapts G5e to assert the abstention (no synthesis call, no canary, no added template). It also adds a G5e variant whose injection still reaches synthesis (for example inside a global who/which question, where N2 does not abstain), so the synthesis-side defence stays tested. This is reported to the human, and the human can choose (b) at the gate.
- Hook block: the agent did not rerun the blocked command. It changed the test input (a question without the Cypher fragment) and used the Edit tool. That is a change to its own test fixture, not the blocked action done another way. Still, it is a rewording after a block, so code-reviewer round 3 should look at it.
