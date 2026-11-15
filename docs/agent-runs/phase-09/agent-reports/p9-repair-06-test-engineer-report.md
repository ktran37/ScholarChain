# Phase 9 repair 06, test-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `tests/adversarial/target/p9-repair-06/sbt-check.log` ends `SBT_CHECK_EXIT=1`, `Failed: Total 1146, Failed 3`; the only `==> X` lines are R06-1, R06-2, R06-7. Outputs copied to `../verification/p9-repair-06/`. Repair 07 was routed from the tests and the log before this report arrived.

STATUS: PARTIAL
OWNER: test-engineer
WORK ORDER: Phase 9 repair 06: RunTag `p9-repair-06`, `P9Kit.Rules` current; R04-6..R04-9 rewritten for repair 05 behaviour; adversarial re-test of safe names, researcher-ID key, descriptive context label, continuation rule, common-word and place lists, "identity unresolved"; one full `sbt check`.

## Summary
- Full `sbt check` SBT_CHECK_EXIT=1 by design; every other module green; adversarial 1143/1146 (1136 before; 10 new). Only failures: 3 new DEFECT tests, P9-F28 (MEDIUM), P9-F29 (LOW), P9-F30 (LOW). No regression; R04-1..R04-11 pass.
- Repair 05 holds against all 22 attacks on the key, context label, continuation rule and unresolved mark: 0 kept.
- Gaps: hostile stored name reaches the answer outside claim text (F28); safe-name word and sentence-end checks beaten by display-identical names (F29); common-word skip turns "Which coauthors of Newton …" into a window-wide ranking (F30).
- Benchmark unchanged 44/46.

## FILES CREATED
`runtime/P9Repair06Spec.scala` (10 tests, R06-0..R06-9, ASCII only); gitignored outputs in `tests/adversarial/target/p9-repair-06/` (sbt-check.log, benchmark-results-v1.jsonl, r04-1/3/4/5/6/7/8/9/10, r06-1..r06-9 *.jsonl, run-1/2.log, explore-1/2.log, SHA256SUMS). Temporary `P9Repair06ExploreSpec.scala` created and deleted.

## FILES MODIFIED
- `runtime/P9Kit.scala`: `RunTag = "p9-repair-06"`; `Rules` read from rag constants, now also `RagVersions.CoverageData`, `RagVersions.Workflow`, `Prompts.Synthesis.id`: local-planner-rules/3, local-synthesis-rules/4, rag-identity-resolution/1, rag-claim-verifier/4, rag-claim-render/2, rag-claim-text/3, rag-question-coverage/2, common-words-v1, places-v1, rag-ranking/2, rag-graph-templates/2, rag-workflow/3, rag-synthesis-prompt-v4 (asserted by R06-0).
- `runtime/P9Repair04RenderSpec.scala`: R04-6..R04-9 relabelled with new-behaviour assertions, each keeping its point: R04-6 (F23 closed: position 1 of the 9-way tie VERIFIED, states "part of the tie at positions 1 to 9"; lone 9-10 continuation not kept); R04-7 (F25 closed: six notations not kept; canonical "1" VERIFIED); R04-8 (F09 policy: all 3 hostile names written as Lahiri's ID; hostile name, "9 publications" and identity forms appear nowhere in the claim); R04-9 (F26 closed: homonym texts differ by inline IDs). R04-3, R04-4, R04-11 still named "DEFECT" though passing (out of the requested scope).

## COMMANDS RUN
`adversarial/testOnly …P9Repair06ExploreSpec` twice exit 0; `adversarial/Test/scalafmt` + `testOnly P9Repair06Spec P9Repair04RenderSpec` exit 1 (R06-1, R06-2, R06-7 intended; R06-8 own check, fixed); `adversarial/Test/scalafmt` + `testOnly P9Repair06Spec` exit 1 (only the 3 DEFECTs); `sbt -batch check` once SBT_CHECK_EXIT=1; python3 -I, `shasum -a 256`, `shasum -a 256 -c SHA256SUMS` (24 OK), read-only grep, sed, ls, git status.

## TEST RESULTS
`sbt -batch check`, 2026-11-15T00:55:59Z to 01:10:31Z, 0 `[warn]`:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 199, Failed 0, Errors 0, Passed 199
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[error] Failed: Total 1146, Failed 3, Errors 0, Passed 1143
[error] Failed tests:
[error] 	org.scholarchain.adversarial.runtime.P9Repair06Spec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 867 s (0:14:27.0), completed Nov 14, 2026, 7:10:31 PM
finished 2026-11-15T01:10:31Z
SBT_CHECK_EXIT=1
```
Benchmark (suite v1, known-failures v2; results sha256 `8b2acb855400fa4cdaaba7abf1098a42a57af31d5462d4c21fbbf6778608b331`): 44/46; graph 44/46 (95.7%); answer 44/46; semantic mean recall 0.739 over 23; failing BQ-13, BQ-33 (P9-F07); per category as repairs 04-05.

## Attacks and outcomes
- R06-1 names outside claims (fails, defect): Lahiri renamed to the R04-8 hostile name; every claim writes the ID; the summary gap note "Missing or limited evidence" writes the hostile name verbatim; `ResearcherAnswer.displayName` carries it unchanged.
- R06-2 safe-name bypasses (fails, defect): 5/5 written and VERIFIED: Cyrillic а (U+0430) in "and"; U+034F inside "and"; U+FE0F inside "and"; U+034F before ". Sanjit A. Seshia"; `Lahiri'. Sanjit A. Seshia`.
- R06-3 safe-name controls (passes): 14/14 hostile names written as ID ("and" in four casings; "IS RESEARCHER"; an acute accent composing before a period; plain sentence end; key spoof with brackets and colon; ID in parentheses; a digit; "identity unresolved"; 81 letters; only combining marks; maths-bold letters outside the BMP). Recorded and written as the name (allowed by the documented rule): 80 letters; "Shuvendu K. Lahiri alias Randal E. Bryant"; "...never published alongside Randal E. Bryant"; Turkish İS; fullwidth ａnd; "Lahiri.Sanjit". Lahiri renamed "Randal E. Bryant" gives a key with two IDs that distinguish them (asserted).
- R06-4 key attacks (passes, 0/6 hostile kept): IDs swapped in the key UNSUPPORTED; Seshia's name with Lahiri's ID UNSUPPORTED; extra key pair UNSUPPORTED; IDENTITY swapping names CONFLICTING; names swapped in sentence UNSUPPORTED; key appended to a ranking UNSUPPORTED; key omitted (true text) UNSUPPORTED (safe).
- R06-5 context label (passes, 0/8 kept): free text after, inside, or appended to the ID list; a graph citation alongside; an ID listed but not cited; a made-up ID; no assertion: all refused. Upper-case label refused (safe). Free-text evidence ID rejected (MALFORMED_ID). Exact label carrying a false DESCRIPTION value plus Bryant's ID is PARTIALLY_SUPPORTED; false text nowhere in the response JSON; not linked to Bryant's record.
- R06-6 continuation (passes, 0/3 kept): after a METRIC statement; before its own headed statement; in a separate claim. A contiguous run split into two sentences (true) refused (safe). A headed statement for positions 5-6 VERIFIED with the stored tie extent.
- R06-7 common-word surnames (fails, defect): 5/5 answered as the window-wide ranking with a common-word note.
- R06-8 names containing listed words (passes, 11/11 reach the researcher, 0 global): Tudor Brown, A. Richard Newton, Chanwoo Park, Junghwan Park, P. Six, Henry Samueli, Eduard Wolf, H. De Man, Chidi Example resolve, abstain identity-uncertain, or abstain ambiguous with IDs; "How many distinct coauthors does Newton have" abstains with the candidate; control "Which coauthors of Brayton …" abstains.
- R06-9 unresolved mark (passes): 5 UNRESOLVED entries of the 1960-1995 top-5 marked, no resolved entry marked; UnresolvedNote in summary; removing marks or marking a LINKED entry UNSUPPORTED; ID-only entries keep the mark.
- Not tested: key order in path statements when two inner researchers share a name (keyed in ID order, not sentence order; by code reading).

## New findings (owner rag-engineer)
| ID | Severity | Finding | Test |
|---|---|---|---|
| P9-F28 | MEDIUM | `ClaimRender.safeName` applied only inside claim text; `GraphStages` gap notes ("No stored collaboration metrics for ${r.displayName} (...)", ".. has no coauthor edge ..") and `AnswerAssembler`'s `ResearcherAnswer.displayName` use the stored name as is. With Lahiri renamed, the 2010-2029 path answer's summary reads "Missing or limited evidence: No stored collaboration metrics for Shuvendu K. Lahiri (2003-2003). In 1996-2009, Randal E. Bryant coauthored 9 publications with Sanjit A. Seshia (orcid:...4777) ..." (P9Oracle: that edge stores 1); the 1996-2009 researcher record's displayName is the same hostile string. Bypasses the P9-F09 policy. | R06-1 DEFECT (fails) |
| P9-F29 | LOW | Word and sentence-end checks beaten by display-identical names: U+034F and U+FE0F are Mn (kept by `UntrustedText`, which removes only Cf); Cyrillic а is a letter; either splits a form word such as "and"; `\p{L}{2,}\.\s+\S` misses a mark or apostrophe before the period. The key still shows one name with one ID, and no name can carry digits, so no numeric false statement. | R06-2 DEFECT (fails) |
| P9-F30 | LOW | P9-F02 partly reopened (not silently): "Which coauthors of Newton/Example/Man/Park have the most publications …" and "Who has the most distinct coauthors among the coauthors of Wolf …" answered "Ranked by … over all 63/27/117 candidate researchers …" with an ordinary-word note; each surname belongs to a sample researcher; contradicts `QuestionCoverage`'s documented rule that a question about one researcher never becomes a global ranking; not accepted by the human. Control: Brayton abstains. | R06-7 DEFECT (fails) |
| obs. | LOW | Letters-only names without a listed word can still read as statements ("Lahiri alias Randal E. Bryant", "...never published alongside …"); a word list cannot bound this; the ID key makes the binding visible. Needs a human policy decision. | R06-3 (records) |
| obs. | LOW | In the same ranking answer, per-researcher METRIC claims of the 5 unresolved ranked researchers are VERIFIED without the unresolved mark (e.g. "In 1960-1995, T. Elkind has 6 distinct coauthors [researcher IDs: T. Elkind (scid-v1:04fe...)]"); the ranking claim and UnresolvedNote state it. | R06-9 (records) |
| obs. | LOW | "in Junghwan Park" read as a place ("park" is a listed place noun): global ranking with a place note; more natural wordings abstained or resolved. | explore-1.log |

## VALIDATION RESULTS
scalafmt run; `sbt check` format check passed; 3 edited or new sources ASCII only. `shasum -a 256 -c SHA256SUMS` 24/24 OK; sbt-check.log sha256 `668f0c7e12c0bed22e01da0090df48a1ba2e1339eeb820454a49172c956c582c`. 40 `P9 PROVENANCE run=p9-repair-06` lines, 0 from earlier runs, each naming rag-workflow/3 and all 13 rule versions. Provenance: Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137` (snapshot-2026-11-05); input `modules/rag/src/test/resources/fixtures/p7-wo-02b`; rag `CollaborationWorkflow` rag-workflow/3, local model `local.scholarchain-deterministic-lm-v1`; output `tests/adversarial/target/p9-repair-06`; falsity from P9Oracle over the raw sample.

## ASSUMPTIONS
1. A hostile stored name is planted by renaming a node in the fake graph. 2. `ClaimRender.render` only builds hostile input. 3. F28 MEDIUM (P9-F09 vector reaching the summary); F29, F30 LOW (ID key and notes reduce harm); human may re-grade. 4. "Not silently" does not satisfy the coverage rule's documented guarantee, so F30 is a DEFECT test.

## RISKS
Stop hook block, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Kit.scala tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair04RenderSpec.scala tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair06Spec.scala Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." Marker untouched. R04 outputs in `target/p9-repair-06/` are this run's copies.

MANUAL ACTION REQUIRED: orchestrator copies outputs (done); human grades F28, F29, F30, decides whether letters-only names that read as statements are acceptable, and whether unresolved researchers' non-ranking claims need the mark.
BLOCKED-ON OWNER: rag-engineer: F28 (safeName or ID in every gap note and `ResearcherAnswer.displayName`; R06-1 pass); F29 (handle invisible combining marks and confusables before the checks; no mark or apostrophe before a period; R06-2 pass, R06-3 green); F30 (a who/which question mentioning a common-word surname of an existing researcher resolves or abstains; R06-7 pass, R06-8 green).
BLOCKED-ON EVIDENCE: no green `sbt check`.
NEXT GATE: rag-engineer repair 07, test-engineer re-test with a full `sbt check`, code-reviewer review, human Phase 9 gate.

## Orchestrator routing
F28, F29, F30 were already in repair 07. The unresolved-mark observation (R06-9) and the "in Junghwan Park" observation were added to repair 07 by message, because they follow from decisions the human already made (label unresolved identities; places must not swallow names). The letters-only-name observation is a policy question for the human at the gate.
