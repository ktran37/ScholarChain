# Phase 9 repair 05, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `verification/p9-repair-05/sbt-check.log` ends `SBT_CHECK_EXIT=0`; no `==> X` lines; rag 199/199, adversarial 1136/1136; "Recorded passing gate" once.

STATUS: DONE
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 05 in `modules/rag/**` and `prompts/**`: repair 04 findings P9-F22, P9-F24, P9-F27/O8, D5, D7, plus the human's chat decisions P9-F09/F26, P9-F17, P9-F23, P9-F25, P9-F20/F21; a failing-before test per fix; new versions where behaviour changed; frozen versions byte-identical; logs and a full `sbt check`.

Summary: full `sbt check` passes (SBT_CHECK_EXIT=0, 0 `[warn]`, "Recorded passing gate"). rag 199/199 (185 before); adversarial 1136/1136. Every R04-* test passes, including R04-3, R04-4, R04-11. Benchmark unchanged 44/46.

## Design per fix
- **P9-F22:** the continuation form is admissible only directly after the statement it continues, in the same claim, for the same ranking and the next position; otherwise no canonical rendering. The local model gives every ranking chunk its scope (candidate count, filters, completeness). Check lives in new `ClaimRender.canonical` (verifier and local model); `ClaimRender.render` still returns the form because R04-3/R04-6 build hostile claims with it. In practice every ranking statement states its scope.
- **P9-F24:** "not stated, only labelled context": a descriptive claim writes no words of its own; its only admissible text is `ClaimRender.contextLabel(citedIds)`: "Semantic context (retrieved summaries, descriptive only, not checked against graph facts): E1, E2." Verbatim excerpts rejected because the sample's COLLABORATION_PATH summaries can themselves state paths or coauthorships and excerpts are untrusted (G5a). Banned-word rule retired; each R04-4 text passes `descriptiveProblems` (empty) yet is rejected with "rag-claim-render/2 … descriptive" (structural).
- **O8 / P9-F27:** a claim listing any UNVERIFIED or SEMANTIC_ONLY assertion is UNSUPPORTED even if its text is the rendering of its verified part; `ResearcherAnswer.claimIds` built from verified assertions only (second guard). Rationale: an unverified assertion is an unevidenced statement; the model can state the verified part as its own claim; no local claim affected.
- **P9-F09 / P9-F26:** a name is written only if safe: ≤ 80 chars, only letters, marks, spaces, `. - '`, no digit, no form word (`RenderPhrases`), no sentence end followed by more text; otherwise the researcher ID. Every name paired with its ID as `NAME (ID)`: inline in ranking entries; elsewhere as a statement-end key `[researcher IDs: NAME (ID)]` (split forced by R04-1/7/10/11 prefix searches and R02-1's one-name-per-entry check). Only the 3 sample names with a "0001" suffix are replaced. Abstention candidate lines sanitized too.
- **P9-F17:** ranking entries carry stored `identityStatus`; non-LINKED/UNLINKED render as `NAME (ID, identity unresolved)`; summary adds `AnswerAssembler.UnresolvedNote`.
- **P9-F23:** tie extent read from the cited fact; a partial tie renders `… (part of the tie at positions C to D)`; a single listed entry `K. NAME (ID) (V, part of the tie …)`. Number checking skipped for canonical texts (tie extent from the fact).
- **P9-F25:** a value is VERIFIED only in the stored value's canonical form (`ClaimRender.number`); a differently written equal value is UNVERIFIED (claim removed); `canonical` refuses non-canonical syntax.
- **P9-F20/F21:** two hand-curated, versioned, sha256-pinned data files `common-words-v1.txt` and `places-v1.txt`. A place after "in"/"at" is never a topic (local planner; the workflow strips it from a live planner's plan) and never a name probe; a place note is added. A common-word probe is skipped only in a global who/which question naming no researcher, with a note. P9-F02 stays closed: G2c green, BQ-40 still abstains via coverage, "How many distinct coauthors does Brown have" still abstains.
- **D5:** comments now name `coauthor-context/2` and the `/2` ranking templates.
- **D7:** the verbatim `/1` bytes are unrecoverable (Phase 9 uncommitted, `target/` rebuilt, no report quotes them). `prompts/graph-templates/rag-graph-templates-v1.md` holds the four texts **reconstructed**, labelled so, with provenance and uncertainties, sha256-pinned; a test checks each `/2` text equals the `/1` text plus repair 01's documented additions. `GraphTemplates` comment corrected.

## New versions
Rules: `rag-claim-verifier/4`, `rag-claim-render/2`, `rag-claim-text/3` (number masking only), `local-synthesis-rules/4`, `local-planner-rules/3`, `rag-question-coverage/2` (+ `common-words-v1`, `places-v1`), `rag-ranking/2`, `rag-workflow/3`. Schemas: `rag-evidence-fact-v2`, `rag-synthesis-input-v2`. Prompt: `rag-synthesis-prompt-v4` (`answer-synthesis-v4.md`, sha256 `2dad0761…5e9d`). Frozen and pinned: prompt v1 `588b648d…0f00`, v2 `dd2c8424…53dc`, v3 `af71df65…2df4`; schema `rag-evidence-fact-v1` `60aa458f…8c96`; `rag-synthesis-input-v1` `d1d5949f…80c3`.

## R04-* status
Pass: R04-1 (35 refused, 0 kept; 16 true forms: 12 VERIFIED, 4 UNSUPPORTED, safe direction), R04-2, R04-3 (3/3 UNSUPPORTED), R04-4 (5/5 not kept), R04-5 (8/8 UNSUPPORTED), R04-10 (5 cases, 0 kept), R04-11 (0 kept, 0 linked). Observations changed (still pass): R04-6 first-of-9 VERIFIED and states "part of the tie at positions 1 to 9", lone 9-10 continuation UNSUPPORTED; R04-7 all six notations UNSUPPORTED (were VERIFIED); R04-8 still VERIFIED and stated but Lahiri written as his ID and the text is true; R04-9 homonym texts differ. Other: R02-5 8/8 surname-word and place questions answered (0 abstained by coverage), 2/2 place-only answered, controls 2/2; R02-4 0 answerable items abstained, BQ-40 caught; G2h all 5 UNRESOLVED entries marked; G3a 284 stated claims, 0 problems.

## FILES CREATED
`runtime/CoverageLists.scala`; `modules/rag/src/main/resources/org/scholarchain/rag/coverage/common-words-v1.txt` (sha `da7bb067…8d1b`); `.../places-v1.txt` (sha `04b43089…349b`); `runtime/Repair05Spec.scala` (12 tests); `prompts/synthesis/answer-synthesis-v4.md`; `prompts/schemas/rag-evidence-fact-v2.schema.json`; `prompts/schemas/rag-synthesis-input-v2.schema.json`; `prompts/graph-templates/rag-graph-templates-v1.md` (sha `8b2d72da…a063`); `docs/agent-runs/phase-09/verification/p9-repair-05/` (rag-repair05spec-before.log, rag-test.log, scalafmt-check.log, adversarial-runtime.log, sbt-check.log, benchmark-results-v1.jsonl, r04-*.jsonl, SHA256SUMS).

## FILES MODIFIED
`runtime/`: ClaimRender.scala (rewritten), ClaimVerifier.scala, ClaimText.scala, EvidenceFacts.scala, GraphStages.scala, GraphTemplates.scala (comment), ResearcherResolver.scala (comment), QuestionCoverage.scala, CollaborationWorkflow.scala, RagSettings.scala, Prompts.scala, AnswerSynthesis.scala (comment); `llm/`: LocalLanguageModel.scala, LanguageModel.scala (comment); tests: PromptFilesSpec.scala, runtime/Repair03Spec.scala, runtime/ClaimVerifierSpec.scala, runtime/CollaborationWorkflowSpec.scala. Nothing under `tests/**`, core, storage-api, build files, or `docs/**` outside the log folder.

## COMMANDS RUN
`rag/testOnly …Repair05Spec` before the fix: exit 1, 12/12 failed at intended assertions (logged); `rag/compile` exit 0; `rag/test` exit 1 three times (own fixture texts; a tie-extent number-coverage bug), then exit 0 twice; `rag/scalafmt rag/Test/scalafmt` exit 0; `rag/scalafmtCheck rag/Test/scalafmtCheck adversarial/Test/scalafmtCheck` exit 0; `adversarial/testOnly …runtime.*` exit 1 once (R02-1, R04-1, R04-6 on 5-entry chunks and duplicated names; fixed by inline-ID and 15-entry chunks), then exit 0 (117/117); `sbt -batch check` SBT_CHECK_EXIT=0; python3 -I on own files, shasum, cp into the log folder, read-only grep/sed/git.

## TEST RESULTS
`sbt -batch check`, 2026-11-15T00:24:31Z to 00:39:22Z:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 199, Failed 0, Errors 0, Passed 199
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 1136, Failed 0, Errors 0, Passed 1136
[success] Total time: 886 s (0:14:46.0), completed Nov 14, 2026, 6:39:21 PM
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
finished 2026-11-15T00:39:22Z
SBT_CHECK_EXIT=0
```
Benchmark (suite v1, known-failures v2): 44/46; graph 44/46; answer 44/46; semantic mean recall 0.739 over 23; failing BQ-13, BQ-33 (P9-F07). Results sha `0fb7d148…48ae`.

## VALIDATION RESULTS
scalafmtCheck passes; PromptFilesSpec: v4 block byte-equal to the text sent; v1-v3 and both v1 schemas pinned and unchanged; schema files equal current plus frozen; RankEntry fields match the v2 schema; every local graph claim equals `ClaimRender.canonical` (13 questions, >50 claims) and is VERIFIED; D7 consistency check passes.

## ASSUMPTIONS
1. Rendering phrases are an in-code list tied to the forms; only the coverage lists are data files. 2. Data lists hand-curated, not exhaustive. 3. Partial tie measured within the cited fact's entries; ties beyond the cut keep the gap note. 4. Claims with a missing citation stay PARTIALLY_SUPPORTED. 5. Rewritten fixture texts in its own ClaimVerifierSpec and Repair03Spec keep each test's point.

## RISKS
- Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: writing the test marker .claude/.last-test-run directly / Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook. / Instead: Run `sbt check` and let the PostToolUse hook record it." Triggered by a read-only `ls` of the marker path; not retried; marker not touched.
- Stop hook fired several times during the background check; resolved by the green check.
- D7 texts are a reconstruction, not the original bytes.
- Prompt v4 ~8.7 KB (v3 ~5.5 KB); budget tests pass.
- test-engineer's RunTag still `p9-repair-04`, so this check overwrote gitignored `tests/adversarial/target/p9-repair-04/`; the orchestrator's copies in `verification/p9-repair-04/` are intact.
- Evidence-fact format changed, so evidence IDs differ from earlier runs.
- The coverage exemption can answer globally when a common-word name is mentioned in a who/which question (with a gap note).

MANUAL ACTION REQUIRED: if the original pre-repair-01 `GraphTemplates.scala` exists anywhere (editor local history, backup), compare with the D7 record; the human reviews the two word lists.
BLOCKED-ON OWNER: test-engineer (adversarial re-test of `rag-claim-render/2` and `rag-claim-verifier/4`; update R04-6..R04-9 observation labels; RunTag `p9-repair-05`; `P9Kit.Rules` new versions); documentation-engineer (docs naming old versions, prompt v3, schema v1).
BLOCKED-ON EVIDENCE: none.
NEXT GATE: test-engineer re-test with full `sbt check`, code-reviewer review, human Phase 9 gate.
