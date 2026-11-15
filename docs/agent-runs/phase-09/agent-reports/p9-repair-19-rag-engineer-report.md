# Phase 9 repair 19, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `modules/rag/target/p9-repair-19/sbt-check.log` (copied with `SHA256SUMS.orchestrator` to `../verification/p9-repair-19/`) ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0 (version pin, expected).

STATUS: PARTIAL (R5-1 and R5-3 fixed and tested; the full check fails only on R06-0)
OWNER: rag-engineer
WORK ORDER: Repair 19: R5-1 option (b) (partitive own phrase extended to the next verb; in a copular phrase a pronoun directly after "of" is own phrase; only adds abstentions vs `/8`); optional R5-3 ("wrote", "write", "written" into `Known`); version bumps; failing-before tests; tests, scalafmt, adversarial runtime, full `sbt check`, logged under `modules/rag/target/p9-repair-19/`.

FILES CREATED: `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair19Spec.scala` (7 tests); logs in `modules/rag/target/p9-repair-19/` (each ends with an exit line): rag-repair19spec-before.log, -before-2.log, -after.log; scalafmt-check.log, -2, -3 (failing, kept), scalafmt-check-4.log (passing); scalafmt-scratch.log, -2, -3, scalafmt-scratch-test.log (formatter on scratch copies); rag-test.log, adversarial-runtime.log, sbt-check.log; SHA256SUMS.rag-engineer.

FILES MODIFIED (`modules/rag/src/`): `main/.../runtime/QuestionCoverage.scala` (`RuleVersion` `rag-question-coverage/9`; `ownPhrase` logic; new sets `ClauseBoundaries`, `Modals`, `PhraseVerbs`; "write", "wrote", "written" added to `Known`; `/9` comment and residuals); `main/.../runtime/RagSettings.scala` (`Workflow` `rag-workflow/10`); `main/.../runtime/CollaborationWorkflow.scala` (comments only: `/10` header, "Changes from `/9`", call-site comment; no code change; N2 reason at l.635 untouched); `test/.../runtime/Repair11Spec.scala`, `Repair13Spec.scala`, `Repair15Spec.scala`, `Repair17Spec.scala` (version pins to `/9` and `/10`).

## Design (`QuestionCoverage.personReferences`, `ownPhrase(j, i)`)
- `ownPhrase` = `direct || partitive || copularOf`.
  - `direct`: `/8`'s rule unchanged.
  - `partitive`: the word after "who" is a partitive ("of", "among", "amongst") and no token between it and the pronoun is a clause boundary or a phrase verb (restores `/7`'s extent). `PersonWords.ClauseBoundaries`: `, ; : . ? !`, and, or, but (`/7`'s set, restored). `PersonWords.PhraseVerbs`: (PersonVerbs ++ Copulas ++ DoSupport ++ Modals) minus RelationNouns (drops "work", "works", "coauthor", nouns in this position).
  - `copularOf`: the word after "who" is a copula, no clause boundary before the pronoun, and some "of" in the phrase is followed by the pronoun, directly or after `/8`'s short gap (one quantifier, optionally "of"). Any "of" (partitive "the most prolific of their" and relation-noun "the coauthors of their coauthors"); the relation-noun case also closes the documented `/8` answered-direction residual (slightly beyond the review's wording; safe direction).
- Only adds abstentions: new cases are OR-ed onto `/8`'s rule; `ownPhrase` is used only to remove "who" as an antecedent, so `/9` can refuse a question `/8` answered but never answer one `/8` refused.
- Still answered: "Who are the top 10 by their …" (no "of"); "Who among the top 10 has the most papers with their coauthors …" (pronoun after the verb); a pronoun after a clause boundary.
- R5-3 done: person slots (`withSlots`, `subjects`) test `PersonVerbs` and never read `Known`, so "wrote with X", "worked with X", "does X write" remain slots; shown at rule level and end to end ("List the researchers that wrote with field …" now abstains with the person reason naming 'field'; before, via N2 on 'wrote').
- Versions: `rag-question-coverage/8`→`/9`; `rag-workflow/9`→`/10`. Unchanged: `rag-synthesis-prompt-v6`, `rag-safe-text/2`, `rag-gap-notes/1`.

## COMMANDS RUN
`rag/testOnly …Repair19Spec` before: exit 1 twice (run 1 Failed 4 of 7; run 2, case set corrected, first log kept: Failed 5 of 7); after: exit 0, 7/7. `rag/scalafmtCheck rag/Test/scalafmtCheck` exit 1 three times (logs kept), then exit 0 (check-4). `rag/scalafmtOnly` / `rag/Test/scalafmtOnly` on scratch copies exit 0 four times (formatter only on scratchpad copies; differences, comment re-wrapping and one interpolation line, applied with Edit). `rag/test` exit 0. `adversarial/testOnly …runtime.*` exit 1 (R06-0 only). `sbt -batch check` SBT_CHECK_EXIT=1 (R06-0 only). Read-only grep, diff, python comparisons vs `verification/p9-repair-18/` exit 0.

## TEST RESULTS
- Before (before-2.log): "Failed: Total 7, Failed 5, Errors 0, Passed 2": all 6 R5-1 questions answered under `/8` with `globalRanking=true` (incl. both work-order questions); rule test 9 mismatches; R5-3 test failed ("'wrote' is not in Known"); slot test failed (reason was the N2 identity reason, not the person reason); version test failed.
- After: "Passed: Total 7, Failed 0"; all 6 R5-1 questions abstain with the who/which person reason naming 'their' or 'them', `tasks=PLAN_QUERY` (no synthesis call); R18-3 and its variant still answered (`globalRanking=true`).
- rag/test "Passed: Total 267, Failed 0" (260 before). Adversarial runtime "Failed: Total 151, Failed 1" (R06-0: `-"rag-question-coverage/8" +"rag-question-coverage/9"`, `-"rag-workflow/9" +"rag-workflow/10"`).
- Full check (started 2026-11-15T09:28:25Z):
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 267, Failed 0, Errors 0, Passed 267
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[error] Failed: Total 1170, Failed 1, Errors 0, Passed 1169
[error] Failed tests:
[error] 	org.scholarchain.adversarial.runtime.P9Repair06Spec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 888 s (0:14:48.0), completed Nov 15, 2026, 3:43:17 AM
SBT_CHECK_EXIT=1
```
- Every named suite passes (R06-7, R06-8, R08-5, R08-6, R12-1, R12-2, R14-1..R14-4, R16-1, R16-2, R18-1..R18-5, R02-4, R02-5, G2c, G5e, G5e2; P9GateInjectionSpec 7/7).
- Benchmark: `items=46 pass=44 fail=2 graph=44/46 (95.7%) answer=44/46 semanticScored=23 semanticMeanRecall=0.739`; known failures v3 (BQ-13, BQ-33) 11/11 as expected; labels sha256 `21dd9f4f…`; vs repair 18 only `answerHash` (46 rows), `rules`, `system` differ; every outcome identical.

## VALIDATION RESULTS (changed counters vs the repair 18 gate log, 64 provenance lines)
- P9Repair18Spec.R18-2: `unreadNote=1` → `unreadNote=0` (other counters same, `withProblems=0`); the row "Who wrote the most papers with their coauthors between 1996 and 2009?" lost its unread note (R5-3).
- P9Repair16Spec.R16-2: aggregate counters unchanged; two rows `unreadNote` true → false (R5-3): "Who wrote the most publications … what are their coauthor counts?" and "… how many papers did they write?"; the "what are their names?" row keeps its note ("names" still unread).
- P9Repair14Spec.R14-2 row "Which researchers wrote the most joint publications with he, kaiming …": counters unchanged, still passes; reason was "identity: the planner did not read 'he' … (AMBIGUOUS: only partial name matches exist)", now "… did not read 'he, kaiming' … (IDENTITY_UNCERTAIN: … NO_RUN_SCOPED_RECORD)"; `reached` narrowed from three candidates to the planted `scid-v1:f424cc01…` ("wrote" no longer uses up lookups, so the exact extended lookup fits within `MaxLookups`).
- R06-0 printed no provenance line (fails first). No other counter or jsonl outcome changed. The N2 reason text in `CollaborationWorkflow.scala` unchanged (one exact match; code untouched), so G5e is unaffected.

## ASSUMPTIONS
1. `/7`'s exact verb set unavailable (source untracked; reports say "the next verb"); `PhraseVerbs` is its definition; an unlisted verb lets the phrase run on (only adds abstentions). 2. The copular rule takes any "of", incl. a relation-noun "of" (closes the `/8` "coauthors of their coauthors" residual, safe direction). 3. `rag-workflow/10` bumped because workflow outcomes change through coverage `/9` (as in earlier bumps); workflow code unchanged. 4. Updating version pins in its own Repair11/13/15/17 specs is within its module.

## RISKS
No hook or permission block. New safe-direction residuals (in the `/9` comment): a partitive with an unlisted verb before the pronoun ("Who among the top 10 ranked by their publication count …") abstains; a copular "of" inside a relative clause ("Who are the ones that published most of their papers …") abstains; a population noun inside the own phrase is still an antecedent ("Who among the researchers of their group …" answered, names nobody; unchanged from `/6`). The adversarial runs rewrote `tests/adversarial/target/p9-repair-18/` (RunTag still p9-repair-18); the orchestrator's copies in `verification/p9-repair-18/` only read. The meta-build `VersionLedgerSpec` step did not run (check stopped at the adversarial failure). Fakes and the local model only.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: test-engineer repair 20 (R06-0 pin `rag-question-coverage/8`→`/9`, `rag-workflow/9`→`/10`; failing-before adversarial cases for R5-1; full `sbt check`); documentation-engineer (R5-1, R5-3 in 18.2, `/8` residual closure, Known size, R5-4).
BLOCKED-ON EVIDENCE: a green full `sbt check`.
NEXT GATE: test-engineer repair 20, code-reviewer round 6, human Phase 9 gate.
