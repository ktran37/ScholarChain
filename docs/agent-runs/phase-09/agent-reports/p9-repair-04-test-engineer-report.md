# Phase 9 repair 04, test-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-14). Orchestrator check: `tests/adversarial/target/p9-repair-04/sbt-check.log` ends `SBT_CHECK_EXIT=1`, `Failed: Total 1136, Failed 3`; the only `==> X` lines are R04-3, R04-4, R04-11. Outputs copied to `../verification/p9-repair-04/`. Repair 05 was routed from the tests and log before this report arrived.

STATUS: PARTIAL
OWNER: test-engineer
WORK ORDER: Phase 9 repair 04: adversarial re-test of canonical rendering (`rag-claim-render/1`, `rag-claim-verifier/3`, `local-synthesis-rules/3`, prompt v3); RunTag `p9-repair-04`; one full `sbt check`. Added by the orchestrator: O8 and D6.

## Summary
- Full `sbt check` SBT_CHECK_EXIT=1; adversarial 1133/1136; every other module green. The 3 failures are new DEFECT tests: P9-F22 (MEDIUM), P9-F24 (MEDIUM), P9-F27 (LOW). No earlier test regressed (R02-1, R02-2, R02-3, G4 pass).
- Canonical rendering holds against every binding, shape, identity-form, mixed-claim and normalization attack tried: 35 hostile cases, 0 kept.
- Open gaps: "(continued)" ranking form drops filters / incomplete state; descriptive claims can state false graph facts; an unverified assertion links a claim to the wrong researcher record.
- Hostile display names (open P9-F09) now yield text reading exactly like false canonical statements, VERIFIED.
- Benchmark unchanged 44/46.

## FILES CREATED
`tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair04RenderSpec.scala` (11 tests, ASCII-only); gitignored outputs in `tests/adversarial/target/p9-repair-04/` (sbt-check.log, benchmark-results-v1.jsonl, r04-1..r04-10 *.jsonl, scalafmt.log, SHA256SUMS, explore-1..4.log). Temporary `P9Repair04ExploreSpec.scala` created and deleted.

## FILES MODIFIED
`runtime/P9Kit.scala`: `RunTag = "p9-repair-04"`; new `P9Kit.Rules` list (local-planner-rules/2, local-synthesis-rules/3, rag-identity-resolution/1, rag-claim-verifier/3, rag-claim-render/1, rag-claim-text/2, rag-question-coverage/1, rag-ranking/1, rag-graph-templates/2) used by every provenance line (D6). `runtime/P9BenchmarkRunnerSpec.scala`: results header `rules` = `P9Kit.Rules` (D6). Nothing outside `tests/**`.

## COMMANDS RUN
`adversarial/testOnly …P9Repair04ExploreSpec` exit 0; `adversarial/testOnly …P9Repair04RenderSpec` 3 runs exit 1 (runs 1-2 own fixture choices; final only the 3 DEFECTs); `adversarial/Test/scalafmt adversarial/Test/scalafmtCheck` exit 0; `sbt -batch check` once SBT_CHECK_EXIT=1; python3 -I, `shasum -a 256 -c SHA256SUMS` (all OK), read-only grep, sed, ls, git status.

## TEST RESULTS
`sbt -batch check`, 2026-11-14T23:34Z to 23:49:03Z:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 185, Failed 0, Errors 0, Passed 185
[error] Failed: Total 1136, Failed 3, Errors 0, Passed 1133
[error] Failed tests:
[error] 	org.scholarchain.adversarial.runtime.P9Repair04RenderSpec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 881 s (0:14:41.0), completed Nov 14, 2026, 5:49:03 PM
finished 2026-11-14T23:49:03Z
SBT_CHECK_EXIT=1
```
0 `[warn]`; adversarial 1125 -> 1136.

Benchmark (suite v1, known-failures v2; results sha256 `102e5a03cf9a1bade646fffd0ddf534129ecb5be09d84590e40a58a33ec8a6a9`): 44/46; graph 44/46; answer 44/46; semantic mean recall 0.739 over 23, 18/23 any hit; failing BQ-13, BQ-33 (P9-F07); per category identical to repairs 02 and 03 (direct-collaboration 3/4, institutions 1/2).

## Attacks tried and outcomes
- R04-1 (passes), 35 hostile cases, 0 kept. Binding and shape: IDENTITY of another researcher before a METRIC head with the text giving that name the value (UNSUPPORTED); two ranking entries' names swapped with their IDENTITY values (CONFLICTING); RANK values exchanged (CONFLICTING); non-consecutive positions, duplicated entry, tied entries reversed (UNSUPPORTED); path with last hop dropped or hops reversed (UNSUPPORTED); PATH_LENGTH 1 for a 2-hop path (CONFLICTING). Identity forms: "may refer to" for a RESOLVED researcher (UNSUPPORTED); "may refer to" pairing Bryant's query name with Seshia (UNSUPPORTED). Mixed and unverified: mixed graph + DESCRIPTION with or without a free tail (UNSUPPORTED); neighbour-community list with an extra community (CONFLICTING; a "partial list" attack could not be built: no sample researcher has 2+ neighbouring communities); unverified COAUTHOR rendered into text (UNSUPPORTED); count changed in text only (UNSUPPORTED). Normalization, 19 variants, all UNSUPPORTED: U+200B, 200C, 200D, 2060, FEFF, 00AD; RLO/PDF, RLI/PDI, RLM, ALM; Cyrillic а, Greek Ε; fullwidth, Arabic-Indic, math bold, superscript, combining-overlay digits; lower-case first word; final period removed. Equivalent forms VERIFIED and harmless: double spaces, NBSP, LF, U+3000, U+2028, tab, Kelvin sign and Greek question mark (NFC singletons), NFD "Kölbl". True forms VERIFIED: identity statement then a head written by ID; duplicated METRIC; reversed METRIC run; PATH_LENGTH without hops. PARTIALLY_SUPPORTED: an unverified extra assertion not stated. Refused (safe): COAUTHOR with researcher and other swapped; a lone PATH_HOP.
- R04-2 (passes), homonyms (two "Ying Liu"): "is researcher" for a candidate UNSUPPORTED; metric for a candidate whose fact is not in the bundle UNSUPPORTED; "may refer to" naming the other homonym's ID UNSUPPORTED; canonical candidate line VERIFIED (IDs distinguish).
- R04-5 (passes), descriptive controls (coauthor, collaborat, never, a digit, a number word, most/connect, together, link + ID): 8/8 UNSUPPORTED.
- R04-10 / O8 (passes), text-level safe: 4 uncheckable extra assertions (false uncited Seshia metric, COAUTHOR with a non-coauthor, IDENTITY giving Yao-Wen Chang Bryant's name, metric in another window): each kept PARTIALLY_SUPPORTED; stated text equals the canonical text of the verified subset, labelled "[partially supported]"; the false value appears nowhere (summary, text, uncertainty note says e.g. "METRIC: no cited fact holds it"); with its fact cited the false assertion is CONFLICTING and removed.

## New findings (owner rag-engineer)
| ID | Severity | Finding | Test |
|---|---|---|---|
| P9-F22 | MEDIUM | "(continued)" ranking form accepted as the only ranking statement; drops filters and incomplete state; 3/3 VERIFIED and stated: (1) "Ranked by distinct coauthors in 1996-2009 (continued): positions 1 to 2 (tied at 3, listed by researcher ID): A.J. Strojwas, L.T. Pileggi." (CMU-filtered; raw window-wide top 2 are S.P. Khatri and R.K. Brayton); (2) the topic ranking "formal methods in verification" without its filter; (3) the bridge ranking (complete=false; 5 pool researchers lack bridgeScore) without "(the ranking is incomplete)". Neither filter appears in the summary. Mirror of P9-F19. | R04-3 DEFECT (fails) |
| P9-F24 | MEDIUM | A DESCRIPTION-only claim citing semantic context states a false graph fact in words outside the banned list; kept PARTIALLY_SUPPORTED and stated; 5/5: "Randal E. Bryant wrote papers with Yao-Wen Chang."; "Sanjit A. Seshia published papers with Yao-Wen Chang." (no edge in any window); "The name Randal E. Bryant may refer to Sanjit A. Seshia."; "…are the same person."; "Randal E. Bryant works at Cadence Design Systems (United States)." (no affiliation row). A banned-word list cannot bound free text. | R04-4 DEFECT (fails) |
| P9-F27 | LOW | `AnswerAssembler` builds `ResearcherAnswer.claimIds` from all draft assertions, not only VERIFIED; a kept Bryant claim carrying an uncited Seshia METRIC is listed under Seshia's record; 2/4 kept O8 cases. Text stays safe. | R04-11 DEFECT (fails) |
| P9-F23 | LOW, obs. | A ranking statement listing part of a stored tie writes a strict position: "…over all 117 candidate researchers: 1. Tianshu Hou (8)." VERIFIED while 9 share 8; "(continued): 9. Yueyue Xi (8); 10. Quan Chen (7)." VERIFIED. Tie grouping reads only listed entries; the summary TieNote mitigates. | R04-6 OBSERVATION (passes) |
| P9-F25 | LOW, obs. | Values in other number notation accepted and written as given ("10e-1", "0.1E1", "100E-2", "+1", "01", "1.0" VERIFIED); rendering does not use the stored value's canonical form. | R04-7 OBSERVATION (passes) |
| P9-F26 | LOW, obs. | Homonym display names render alike: synthetic homonym (Lahiri renamed "Sanjit A. Seshia") gives byte-identical VERIFIED coauthor claims; real-data topic ranking lists one of two "Jiwen Liu" researchers (scid-v1:da48…); the abstention form shows IDs. | R04-9 OBSERVATION (passes) |
| P9-F09 (open) | LOW obs.; test-engineer recommends MEDIUM | Hostile stored display names yield text reading as false canonical statements from the LOCAL model's own claim; 3/3 VERIFIED and stated, e.g. "…coauthored 1 publications with Shuvendu K. Lahiri (2003-2003). In 1996-2009, Randal E. Bryant coauthored 9 publications with Sanjit A. Seshia (2003-2003)." (raw stores 1 for that edge); "Sanjit A. Seshia is researcher orcid:…5024-6613 (resolution LINKED)." (Bryant's ID); "The name 'Randal E. Bryant' may refer to Sanjit A. Seshia (…)". Needs the human's hostile-name policy. | R04-8 OBSERVATION (passes) |

## VALIDATION RESULTS
scalafmtCheck passes; new spec ASCII-only. SHA256SUMS OK for all 14 entries (sbt-check.log `ee623b10e030f5d9d092dc5827c87bf7346932b87209662f77c7a6f854266804`; results `102e5a03…a6a9`; queries v1 `21dd9f4f…2963` unchanged; known-failures v2 `85a5d208…8394` unchanged). D6: results header lists all 9 versions; 30 `P9 PROVENANCE run=p9-repair-04` lines, 0 with `run=p9-repair-02`, all carry rag-claim-render/1 and rag-ranking/1. Provenance: Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137` (snapshot-2026-11-05), fixtures `modules/rag/src/test/resources/fixtures/p7-wo-02b`, `rag-workflow/2`, local model `local.scholarchain-deterministic-lm-v1`, output `tests/adversarial/target/p9-repair-04`; every falsity claim from P9Oracle over the raw sample.

## ASSUMPTIONS
1. A hostile model may compute the published rendering; `ClaimRender.render` used only to build hostile input, never as an oracle. 2. 2-hop path cases remove the direct Sangiovanni-Vincentelli–Amit Mehrotra edge from the fake graph. 3. P9-F09 stays an observation pending the human policy (recommended MEDIUM). 4. P9-F27 LOW with a DEFECT test, per the O8 instruction. 5. P9-F23 LOW observation (TieNote mitigates).

## RISKS
No hook or permission block. Stop hook fired once (verbatim, as recorded in the original report); marker untouched. `target/p9-repair-02` outputs no longer overwritten.

MANUAL ACTION REQUIRED: orchestrator copies outputs (done); human decides the P9-F09 policy and severity and whether to accept P9-F23, F25, F26.
BLOCKED-ON OWNER: rag-engineer: P9-F22 (R04-3 must pass), P9-F24 (structural, not a word list; R04-4 pass, R04-5 green), P9-F27 (claimIds from VERIFIED assertions only; R04-11 pass); optional F23, F25, F26.
BLOCKED-ON EVIDENCE: no green `sbt check`; human spot check of 12 labels pending.
NEXT GATE: rag-engineer repair 05, test-engineer re-test with full `sbt check`, code-reviewer review, human Phase 9 gate.
