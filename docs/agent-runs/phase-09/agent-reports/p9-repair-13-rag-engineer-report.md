# Phase 9 repair 13, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `modules/rag/target/p9-repair-13/sbt-check.log` (copied with `SHA256SUMS.orchestrator` to `../verification/p9-repair-13/`) ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0 (version pin, expected).

STATUS: PARTIAL (all three fixes done and tested; the full check fails only on test-engineer's R06-0 pin)
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 13: (1) R3-1 narrowed: outside a global who/which question, a ranking plan that resolves no researcher abstains when the question points at one particular person; stop the false `UnreadNote` for lower-case "he, kaiming". (2) R3-5 singular note. (3) D8 remainder comments. Failing-before rag tests; logs under `modules/rag/target/p9-repair-13/`; full `sbt check`.

## Design
- R3-1 is a rule on what the plan resolved versus what the question refers to. `QuestionCoverage.personReferences(question, plan)` examines the question with the plan's text (names, topics, institutions, IDs) removed and returns words referring to one particular person: (a) a third-person pronoun or possessive with no antecedent (an earlier noun for the researchers a ranking covers, "researchers", "authors", "people", … whose number fits; "coauthor" and "collaborator" never count as antecedents), so "Rank researchers by their …" is answered and "How many coauthors does he have" / "do they have" abstain; (b) the filler of a person slot: possessor of 's ("May's", "field's"), "<relation noun> of X", "<person verb> with X", "do/does/did X <person verb>"; a filler counts as general when it is a determiner, quantifier, non-person pronoun or negation, a population or relation noun, a pronoun (rule (a) decides), a number or punctuation, or text the plan read.
- The workflow checks this after its identity, bound and needs-a-researcher checks: if `ranking && !probing.global` and any reference is found, it abstains with `QuestionCoverage.personReason` before any window, graph-ranking or synthesis call; the reason names a word only if it passes the safe-text check, else "a word of the question".
- Word sets are closed classes (English third-person pronouns; relation words that make a slot's filler the researcher the relation is about) in `QuestionCoverage.PersonWords`, part of `rag-question-coverage/6` (any change is a new version); not added to the audit's word-list versions (audit vector length unchanged).
- "he, kaiming": in `around`, the word before the comma is a neighbour when capitalised (as in /5) or when both it and the run's first word are lower case ("Family, Given" in one case style); "he" is looked up within `MaxLookups`; unchecked still abstains (`UncheckedReason`); mixed case ("coauthors, Smith") unchanged (keeps N3 and R08-6 behaviour).
- R3-5: `omittedGapsNote(1)` returns "1 more note is not shown."; function-word neighbour lookups kept, with a comment (safe direction) in the `around` doc.
- D8: `LanguageModel.scala:15`, `LocalLanguageModel.scala:27`, and also `AnswerSynthesis.scala:102` now name `rag-synthesis-input-v3`.

## Versions
`rag-question-coverage/5`→`/6`; `rag-workflow/6`→`/7`. Unchanged: `rag-synthesis-prompt-v6`, `rag-safe-text/2`, `rag-gap-notes/1`, local model ID, planner and synthesis rules. R06-0's diff shows exactly those two changes.

## FILES CREATED
`modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair13Spec.scala`; logs in `modules/rag/target/p9-repair-13/` (rag-repair13spec-before.log, rag-repair13spec-after-1.log, scalafmt-check.log, scalafmt-format.log, rag-test.log, adversarial-runtime.log, sbt-check.log, SHA256SUMS.rag-engineer).

## FILES MODIFIED
`runtime/QuestionCoverage.scala` (/6 doc, `PersonWords`, `personReferences`, `personReason`, lower-case comma form, R3-5 comment); `runtime/CollaborationWorkflow.scala` (new abstention, /7 doc, `omittedGapsNote`); `runtime/RagSettings.scala` (`Workflow` = "rag-workflow/7"); `runtime/AnswerSynthesis.scala`, `llm/LanguageModel.scala`, `llm/LocalLanguageModel.scala` (comments); `runtime/Repair11Spec.scala` (version test to /6 and /7; N3 assertion uses `omittedGapsNote`). Nothing outside `modules/rag/**`; `prompts/**` unchanged.

## COMMANDS RUN
1. `rag/testOnly …Repair13Spec` before (first attempt): exit 1, compile error in its own test (log overwritten). 2. Before, rerun: EXIT=1, "Failed: Total 9, Failed 6, Passed 3". 3. `rag/testOnly …Repair13Spec …Repair11Spec` after: EXIT=0, 21/21. 4. `rag/scalafmtCheck rag/Test/scalafmtCheck`: EXIT=1 (4 main files). 5. `rag/scalafmt rag/Test/scalafmt`: EXIT=0. 6. Format check rerun: EXIT=0. 7. `rag/test`: EXIT=0. 8. `adversarial/testOnly …runtime.*`: EXIT=1, only R06-0. 9. `sbt check`: SBT_CHECK_EXIT=1, only R06-0. 10. Read-only greps, diffs, shasum, python3 -I comparisons.

## TEST RESULTS
- Before: 6/9 failed; all 13 R3-1 cases (he, she, him, her, his, their, they, May's, field's, does May have, does field have, coauthors of field, worked with bridge) became the window-wide ranking; planted "he, kaiming" gave a global ranking with `unreadNote=true`; R3-5, D8, versions test failed; 3 controls passed.
- After: 9/9; Repair11Spec 21/21. Controls answered as the window-wide ranking: "List the top 10 researchers by distinct coauthors between 2010 and 2029", "Show the most prolific authors", "Rank researchers by their number of distinct coauthors …", "Rank each researcher by their …", "Show the most prolific authors and their coauthors …", "List the coauthors of the most prolific researchers …", "How many distinct coauthors do researchers have …", "What does betweenness measure? Rank researchers …". "Rank researchers by publications in 1996-2009" still abstains for a pre-existing reason ("planner: no allowlisted operation matches the question"), not the new rule.
- `rag/test` 244/244 (from 235); adversarial runtime 139/140 (R06-0).
- Full check tail:
```
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 244, Failed 0, Errors 0, Passed 244
[error] Failed: Total 1159, Failed 1, Errors 0, Passed 1158
[error] Failed tests:
[error] 	org.scholarchain.adversarial.runtime.P9Repair06Spec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 887 s (0:14:47.0), completed Nov 14, 2026, 11:21:21 PM
SBT_CHECK_EXIT=1
```
Other modules pass (867, 682 with 1 skipped, 292, 88, 25, 168); no "Recorded passing gate"; marker untouched.
- Benchmark: 46 items, 44 pass, 2 fail; graph 44/46 (95.7%); answer 44/46; semantic scored 23, mean recall 0.739; BQ-13 and BQ-33 in their recorded modes (known-failures entries unchanged). Results sha256 `6c5b0a56a60b2917c723f669ab9d8c9a11540420863307d03e405149a33564e0` (repair 12: `f6d94074…`); the difference is only version strings and every `answerHash` (answer provenance carries `RagVersions.Workflow`); normalised, all 48 lines identical.

## VALIDATION RESULTS
No observation counter changed: all 53 provenance lines match the repair 12 gate log after normalising version strings (R02-4 answerableAbstainedByCoverage=0, abstainedThroughCoverage=1 (BQ-40); R06-7 answeredAsGlobalRanking=0; R06-8 reached=11/11, global=0; R08-5 answeredAsGlobalRanking=0, withFalseUnreadNote=0; R08-6 answered=0, silent=0; R12-1 abstained, plantedReached=true, synthesisCalls=0; R12-2 withProblems=0; G5e abstained, modelTasks=PLAN_QUERY; G5e2[0]/[1] synthesisCalls=1, stated=11, removedReasonsQuotingInjectedText=2; G3a problems=0; G3b answersWithUntracedSummaryNumbers=2). R06-0 prints no counter (fails first). Every log ends with an exit-code line and is hashed in `SHA256SUMS.rag-engineer` (sbt-check.log `a08d705c…`).

## ASSUMPTIONS
1. The rule covers ranking plans only; a non-ranking plan naming nobody ("What does he work on?") is a documented residual. 2. Definite descriptions ("the researcher", "this author"), first- and second-person forms ("my coauthors"), and the subject of is/has/was ("Is May a broker?") are not person references (documented /6 residuals). 3. Word sets inside rule /6 count as versioned.

## RISKS
No hook or permission block. Stop hook blocked twice during the check and stays blocked (R06-0); marker untouched. The before-log note calls the overwritten first attempt "2026-11-15T07:01Z"; it should be 05:01Z (the log's own "started 2026-11-15T05:01…Z" line is correct; log not edited). The rule can refuse more than intended ("worked with bridge" abstains even if meant otherwise; safe direction). The PostToolUse format hook did not reformat its edits, so it ran `rag/scalafmt` via sbt.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: test-engineer repair 14 (R06-0: `rag-question-coverage/5`→`/6`, `rag-workflow/6`→`/7`; R3-1 cases incl. "List the top 10 …" control; full `sbt check`); documentation-engineer (R3-1 text in 7.4 and 18.2 for coverage /6, workflow /7).
BLOCKED-ON EVIDENCE: a passing full `sbt check`.
NEXT GATE: test-engineer repair 14, code-reviewer round 4 (R3-1, R3-3, docs), human Phase 9 gate.
