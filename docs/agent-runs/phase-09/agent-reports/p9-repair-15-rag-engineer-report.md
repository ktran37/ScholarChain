# Phase 9 repair 15, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `modules/rag/target/p9-repair-15/sbt-check.log` (copied with `SHA256SUMS.orchestrator` to `../verification/p9-repair-15/`) ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0 (version pin, expected).

STATUS: PARTIAL (rule extended and tested; over-refusal controls pass; full check fails only on R06-0)
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 15. Human decision "Extend the rule": a ranking plan that resolves no researcher also abstains inside a who/which question when the question has an unresolved third-person singular pronoun or possessive, or a person-slot filler that resolved to nobody; the interrogative "who" counts as an antecedent for a following "their"; over-refusal controls stay answered; earlier who/which decisions unchanged.

## Design (`rag-question-coverage/7`, `rag-workflow/8`)
- One rule: the workflow no longer skips the person-reference rule for global who/which questions; any ranking plan that resolved no researcher abstains when `QuestionCoverage.personReferences` finds a word, at the same point as before (after identity, bound and needs-a-researcher checks; before any window, graph-ranking or synthesis call).
- Interrogative antecedent: "who"/"whom" (`PersonWords.Interrogatives`) is an antecedent of a later third-person plural form (they, them, their, theirs, themselves), covering plural "their" and singular "they".
- Own-phrase exception: "who" is not an antecedent when the pronoun is inside the phrase the question asks to identify: a copula directly after "who" (`PersonWords.Copulas`: "Who are their coauthors …", "Who is their …", "Who are they?"); a partitive directly after "who" (`PersonWords.Partitives`: "Who among their coauthors …", "Who of them …"). The phrase ends at a clause boundary (`PersonWords.ClauseBoundaries`: `, ; : . ? !`, and, or, but); a partitive phrase also ends at the next verb.
- "which" is an antecedent only through its population noun ("Which researchers … their"), as in `/6`.
- Singular pronouns (he, she, him, her, his) still need an earlier singular population noun, so "Which of her coauthors …" and "Who are her coauthors …" abstain.
- Slots: the `/6` slot rule ("coauthors of X", "X's", "worked with X", "does X have") applies in who/which questions too; a filler matching a researcher abstains earlier through the identity rule with candidates.
- Four new closed sets in `QuestionCoverage.PersonWords`, versioned with `/7`.
- Reason text: in a global who/which question `personReason(refs, whoWhich = true)` says "…the who/which question is about that person, not about all researchers…"; the `/6` wording is byte-identical, including "it is not a who/which question over all researchers".
- Unchanged in who/which questions: an unread word outside a person slot that matches nobody stays an ordinary word with its note ("Smith and Taylor", "…, Baker?", "among zebra wranglers"); alternatives ("Smith or Taylor") abstain; places stay places.

## Versions
`rag-question-coverage/6`→`/7`; `rag-workflow/7`→`/8`. Unchanged: `rag-synthesis-prompt-v6`, `rag-safe-text/2`, `rag-gap-notes/1`, local model and planner/synthesis rules, word lists; `prompts/**` untouched. R06-0's diff is exactly these two strings.

## FILES CREATED
`modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair15Spec.scala`; `modules/rag/target/p9-repair-15/` (rag-repair15spec-before.log, rag-repair15spec-after-1.log, rag-repair15spec-after-2.log, scalafmt-check.log, scalafmt-format.log, rag-test.log, adversarial-runtime.log, sbt-check.log, SHA256SUMS.rag-engineer).

## FILES MODIFIED
`runtime/QuestionCoverage.scala` (`/7` doc, `RuleVersion`, four new `PersonWords` sets, `personReferences` antecedent logic, `personReason(refs, whoWhich)`); `runtime/CollaborationWorkflow.scala` (rule applies whenever `ranking`; `/8` doc); `runtime/RagSettings.scala` (`Workflow = "rag-workflow/8"`); `runtime/Repair11Spec.scala`, `runtime/Repair13Spec.scala` (version tests to /7 and /8; two of its own earlier controls deliberately reworded: "Which coauthors of kaiming mean …" → "Who has the most publications between 2010 and 2029 among kaiming mean?"; "Which coauthors of mean, kaiming …" → "… among mean, kaiming?"; the old wordings are person slots whose filler resolves to nobody and must now abstain, asserted in Repair15Spec; the new wordings keep the controls' purpose). Nothing outside `modules/rag/**`.

## COMMANDS RUN
1. `rag/testOnly …Repair15Spec` before: EXIT=1, "Failed: Total 7, Failed 4, Passed 3" (all 13 abstain cases answered as the window-wide ranking; the unit test got `their`/`they`/`their` for the three interrogative-antecedent cases, so un-skipping `/6` alone would over-refuse them; versions test failed). 2. `rag/testOnly Repair15Spec Repair13Spec Repair11Spec` after: EXIT=1, 27/28 (Repair11Spec version test, then updated). 3. Rerun: EXIT=0, 28/28. 4. `rag/scalafmtCheck rag/Test/scalafmtCheck`: EXIT=1 (2 main files). 5. `rag/scalafmt rag/Test/scalafmt` + both checks: EXIT=0 (comment wrapping only). 6. `rag/test`: EXIT=0, 251/251. 7. `adversarial/testOnly …runtime.*`: EXIT=1, 143/144 (R06-0). 8. `sbt -batch check`: SBT_CHECK_EXIT=1 (started 2026-11-15T06:18:31Z = 00:18:31 local; last source edit 00:17:04 local). 9. Read-only grep, sed, stat, git diff; python3 -I scratchpad comparisons; shasum (exit 0).

## TEST RESULTS
Repair15Spec 7 tests pass after the fix:
- R14-4, 13 abstain cases (each a ranking plan naming no researcher; abstains with "refers to one particular person"; no SYNTHESIZE_ANSWER call; no claims; no UnreadNote; not the window-wide ranking): the human's three examples plus "which of his", "among her coauthors", "which of their", "who are their", "who among their", "coauthors of field", "coauthors of Gorp", "coauthors of mean, kaiming", "coauthors of kaiming mean", "among May's coauthors".
- Who/which reason names 'her' and does not say "not a who/which question"; `/6` wording unchanged for "does he have".
- A planted Theresa May reached as a candidate.
- Over-refusal controls answered as the window-wide ranking: the human's four ("Who has the most distinct coauthors between 2010 and 2029?", "Which researchers have the most publications and what are their topics?", "Who has the most coauthors and what are their topics?", "Which authors and their coauthors …") plus five more ("…, and how many do they have?", "…, and who are they?", "Who are the researchers with …", "Which researcher … what are her topics?", "Who published the most papers … with their coauthors?").
- Earlier decisions: "Smith and Taylor", ", Smith?", ", Baker?" answered with common-word notes; "zebra wranglers" with UnreadNote; "Smith or Taylor" abstains for a reason other than the person rule.
- Unit test of `personReferences`: 16 cases. Versions test.

Full check:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 251, Failed 0, Errors 0, Passed 251
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[error] Failed: Total 1163, Failed 1, Errors 0, Passed 1162
[error] Failed tests:
[error] 	org.scholarchain.adversarial.runtime.P9Repair06Spec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 867 s (0:14:27.0), completed Nov 15, 2026, 12:33:02 AM
SBT_CHECK_EXIT=1
```
Only `==> X` R06-0 (diff `- "rag-question-coverage/6" + "rag-question-coverage/7"`, `- "rag-workflow/7" + "rag-workflow/8"`); rag 244 → 251; no "Recorded passing gate"; marker untouched.

Benchmark (`benchmark-queries-v1`, vs `verification/p9-repair-14/benchmark-results-v1.jsonl`): 44/46; graph 44/46; answer 44/46; semantic 23 scored, mean recall 0.739; BQ-13, BQ-33 `knownFailure: true`, fields identical to repair 14. Results sha256 `c0409326b48c91cfbd08ff695e78f51015c2bd6c72e160cecb39734530f6cb09` (repair 14 `6c5b0a56…`); only `observed.answerHash` (46 items), `rules[]` and `system` differ (workflow version).

## VALIDATION RESULTS
All P9 provenance lines, version strings normalised, vs repair 14 gate log: only two lines differ: R06-0 (fails before printing) and **R14-4: before `cases=2 answered=2 windowWideRanking=2 unreadNote=0`, after `cases=2 answered=0 windowWideRanking=0 unreadNote=0`**. Unchanged: R02-4 (answerableAbstainedByCoverage=0; abstainedThroughCoverage=1 BQ-40), R02-5 (controlsAbstained=0), R06-7 (answeredAsGlobalRanking=0), R06-8 (reached=11, global=0), R08-5 (answeredAsGlobalRanking=0, withFalseUnreadNote=0), R08-6 (answered=0, ordinaryAnsweredAsRanking=3, silent=0), R12-1 (abstained, plantedReached=true, synthesisCalls=0), R12-2 (withProblems=0, abstained=4), R14-1 (9/9 abstained, synthesisCalls=0), R14-2 (2/2, plantedReached=2), R14-3 (answered=2, windowWideRanking=2), G5e (abstained), G5e2[0]/[1] (problems=0, plantedCaught=4/4), G2c. Provenance: Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137` (snapshot-2026-11-05); input `modules/rag/src/test/resources/fixtures/p7-wo-02b`; `rag-question-coverage/7`, `rag-workflow/8`; output `modules/rag/target/p9-repair-15/`. rag scalafmt checks pass. Every log ends with an exit-code line; `SHA256SUMS.rag-engineer` (sbt-check.log `c1c196701a25b0c66b8dfa5486482b3ef090e643c5f309fbff1f78d5939f25a9`).

## ASSUMPTIONS
1. "Plural or singular 'their'" means they/them/their/theirs/themselves; the interrogative is not an antecedent for he/she/his/her/him. 2. Only "who"/"whom" are interrogative antecedents; "which" counts through its population noun. 3. "A person-slot filler that resolved to nobody" covers every `/6` slot (of, 's, with, do-support), including unread words in those slots ("coauthors of Gorp"); unread words outside slots keep the ordinary-word behaviour. 4. The two reworded controls are intended consequences of the decision.

## RISKS
- No hook or permission block. Stop hook blocked once (verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. … Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run."); stays blocked (R06-0); marker untouched.
- `/7` residuals (in the rule comment): abstains (safe direction): "Who has the most coauthors and what are his topics?" (singular pronoun after "who" alone) and "Which one has … their" (no population noun), a possible over-refusal; answered: "Who are the coauthors with the most papers, and what are their topics?" ("who" becomes the antecedent after the clause boundary; it names nobody either way).
- When a common word in a person slot abstains in a who/which question ("coauthors of Baker"), in-process `RagOutcome.gaps` still holds that word's common-word note; the public abstention summary does not include it.
- Its adversarial runs regenerated test-engineer's outputs under `tests/adversarial/target/p9-repair-14/` (RunTag still `p9-repair-14`); the orchestrator's copies in `verification/p9-repair-14/` keep the originals.
- The format hook did not reformat its edits; it ran `rag/scalafmt` via sbt (whitespace and comment wrapping only).
- Fakes and the local model only.

MANUAL ACTION REQUIRED: orchestrator copies logs (done); the human may decide whether the "his after who" residual is acceptable.
BLOCKED-ON OWNER: test-engineer repair 16 (R06-0 `rag-question-coverage/6`→`/7`, `rag-workflow/7`→`/8`; R14-4 becomes asserting; own over-refusal controls; RunTag; full `sbt check`); documentation-engineer (coverage `/7`, workflow `/8` in the R3-1 text).
BLOCKED-ON EVIDENCE: a passing full `sbt check`.
NEXT GATE: test-engineer repair 16, code-reviewer round 4, human Phase 9 gate.
