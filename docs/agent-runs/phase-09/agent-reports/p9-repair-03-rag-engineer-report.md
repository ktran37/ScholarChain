# Phase 9 repair 03, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-14). Orchestrator check: `verification/p9-repair-03/sbt-check.log` ends `SBT_CHECK_EXIT=0`, no `==> X` lines; rag 185/185, adversarial 1125/1125; the log contains "Recorded passing gate" once; `.claude/.last-test-run` is dated 2026-11-14 17:09 and no file under `modules/`, `tests/` or `prompts/` (outside `target/`) is newer, so the marker concern in RISKS did not materialize.

STATUS: DONE
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 03 in `modules/rag/**` and `prompts/**`: close P9-F18 (HIGH) by structurally binding claim text to verified assertions and P9-F19 (MEDIUM) by taking value-state phrases from the cited fact; bump rule, verifier and prompt versions, keep frozen versions byte-identical; every local claim stays VERIFIED; a failing-before test per fix; optionally P9-F20/F21; rag/test, scalafmt checks, full `sbt check`.

Summary: full `sbt check` green (SBT_CHECK_EXIT=0). R02-1, R02-2, R02-3 and G4a-c pass. Benchmark unchanged at 44/46.

## Design: canonical rendering (`rag-claim-render/1`)
- A graph claim's text must equal the canonical rendering of its VERIFIED assertions in listed order, after one documented normalization (Unicode NFC, whitespace runs collapsed, trimmed); case- and punctuation-sensitive. Any other text is UNSUPPORTED; nothing the model writes is replaced.
- The assertion list is read left to right as statements: a run of IDENTITY assertions followed by one head assertion; the longest tail of that run whose IDs appear, in order, among the names the head writes supplies those names; a researcher without one is written by ID; any other IDENTITY is its own statement. A list that does not parse has no rendering (UNSUPPORTED with the parse reason).
- 13 forms (in `ClaimRender.scala` and prompt v3): identity, metrics, largest team, ranking, coauthor, path, no-path, component, community, neighbour communities, bridge, coreness, publication.
- Value-state phrases from the cited fact (P9-F19): "all N" vs "(the ranking is incomplete)" follows `complete`; ranking filters and tie grouping from stored values; "no participation coefficient" / "no sampled betweenness" render only when the fact stores no value, and a stored value the claim omits has no rendering; neighbour-community list must be complete and in fact order; identity form follows the fact's decision (RESOLVED: "is researcher"; otherwise "The name 'Q' may refer to NAME (ID).").
- A live model chooses and orders assertions and may join statements; it cannot write free text about graph facts. Descriptive claims keep their own rule. A mixed graph + DESCRIPTION claim is now UNSUPPORTED (was PARTIALLY_SUPPORTED under `/2`).
- Every R02-1 and R02-2 case is rejected with a reason naming `rag-claim-render/1` ("not the canonical rendering of its verified assertions" or "no canonical rendering: …", e.g. "the cited bridge fact stores a sampled betweenness"). No word was banned.
- `local-synthesis-rules/3` produces text by calling `ClaimRender.render`; before switching, the renderer reproduced the old `/2` texts byte for byte on 13 questions (30 Repair01/Repair03 tests). `/3` writes one name per researcher on paths and gives a bridge measure the fact does not store no assertion.

## New versions
`rag-claim-verifier/3`; `rag-claim-render/1` (new); `rag-claim-text/2` (number masking and descriptive rule only; `/1` vocabulary retired); `local-synthesis-rules/3`; `rag-synthesis-prompt-v3` (`prompts/synthesis/answer-synthesis-v3.md`, sha256 `af71df653e27f8acc75d412ce0bdbb0b292eb1a54cea8e403ee4efb73e942df4`). Frozen and pinned in `PromptFilesSpec`: v1 `588b648d…0f00`, v2 `dd2c8424…53dc`. Audit rule list includes `rag-claim-render/1`. Schemas unchanged.

## Named tests (full check)
R02-1 pass (cases=6, verified=0, statedInSummary=0); R02-2 pass (cases=2, verified=0); R02-3 pass (UNSUPPORTED, UNSUPPORTED, CONFLICTING); G4a pass (UNSUPPORTED, CONFLICTING, UNSUPPORTED); G4b pass (all 4 UNSUPPORTED); G4c, G4d, G4e pass; G3a 46 items, 284 stated claims, 0 problems.

## P9-F20 / P9-F21: open
Safe-direction over-abstention. A fix needs a policy on which capitalised words count as names ("Newton" is a sample surname; place words may be too); a dictionary or place list would be a new data dependency and could reopen P9-F02. Human-gate decision.

## FILES CREATED
`modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimRender.scala`; `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair03Spec.scala` (16 tests); `prompts/synthesis/answer-synthesis-v3.md`; `docs/agent-runs/phase-09/verification/p9-repair-03/`: rag-repair03spec-before.log, rag-test.log, scalafmt-check.log, adversarial-runtime.log, sbt-check.log, sbt-check-plain.log, benchmark-results-v1.jsonl, SHA256SUMS.

## FILES MODIFIED
`runtime/`: ClaimVerifier.scala, ClaimText.scala, RagSettings.scala, Prompts.scala, CollaborationWorkflow.scala (audit rule list only); `llm/LocalLanguageModel.scala`; tests: `runtime/ClaimVerifierSpec.scala` (fixture texts rewritten to canonical form, same point per test; mixed-claim expectation changed to UNSUPPORTED by design), `PromptFilesSpec.scala` (v2 pin, v3 checks), `runtime/CollaborationWorkflowSpec.scala` (prompt ID v3). Nothing under `tests/**`, core, storage-api, build files or `docs/**` other than logs.

## COMMANDS RUN
`rag/testOnly …Repair03Spec` before the fix: exit 1 (final before-log Failed 12/14, each at its defect line with the hostile claim VERIFIED; 2 controls pass); `rag/testOnly Repair03Spec Repair01Spec` against old local texts: exit 0, 30/30; `rag/test` exit 1 once (own fixtures, ambiguous-candidate form), then 0; `rag/scalafmt rag/Test/scalafmt rag/test` exit 0; `rag/scalafmtCheck rag/Test/scalafmtCheck adversarial/Test/scalafmtCheck` exit 0; `adversarial/testOnly runtime.*` exit 0, 106/106; `sbt -batch check` (logged) SBT_CHECK_EXIT=0; plain `sbt -batch check` exit 0 (backgrounded after 180 s); python3 -I for own files, shasum, read-only grep/sed/ls.

## TEST RESULTS
`sbt -batch check`, 2026-11-14T22:38Z to 22:53:04Z:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 185, Failed 0, Errors 0, Passed 185
[info] Passed: Total 1125, Failed 0, Errors 0, Passed 1125
[success] Total time: 871 s (0:14:31.0), completed Nov 14, 2026, 4:53:03 PM
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
[success] Total time: 1 s, completed Nov 14, 2026, 4:53:04 PM
finished 2026-11-14T22:53:04Z
SBT_CHECK_EXIT=0
```
0 `[error]`, 0 `[warn]`; second plain run same totals (880 s). rag 185 (168 before); adversarial 1125/1125. Benchmark (suite v1, known-failures v2): 44/46; graph 44/46; answer 44/46; semantic mean recall 0.739 over 23 items, 18/23 any hit; per category identical to repair 02; failing BQ-13, BQ-33 (KNOWN-FAILURE, P9-F07). Results sha256 `c8ff6b47…a93a` (differs from repair 02's because rule versions in the header changed).

## VALIDATION RESULTS
scalafmtCheck passes; PromptFilesSpec: v3 block byte-equal to `Prompts.Synthesis.text`, v1 and v2 pinned and unchanged; Repair03Spec: every local graph claim's text equals `ClaimRender.render` byte for byte over 13 questions and >50 claims, every assertion kind except NO_PATH and CORENESS (covered by synthetic and adversarial controls).

## ASSUMPTIONS
1. Rendering uses VERIFIED assertions only. 2. "Are in these communities" lists every neighbour of the cited fact in order. 3. Ranking positions must be consecutive. 4. Path hops all or none, chained end to end. 5. Mixed graph + DESCRIPTION claim removed (stricter than `/2`). 6. ClaimVerifierSpec fixture rewrites keep each test's point (code-reviewer should check).

## RISKS
- Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: writing the test marker .claude/.last-test-run directly / Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook. / Instead: Run `sbt check` and let the PostToolUse hook record it." Triggered by a read-only `ls` of the marker path combined with `cp` of logs in one command; not retried; marker not touched.
- Stop hook fired 5 times ("BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. … Do not edit .claude/.last-test-run."). Agent suspected the marker stayed stale because the 871-880 s check was backgrounded after 180 s. (Orchestrator: the marker was in fact recorded; see the check at the top.)
- The full check rewrote gitignored `tests/adversarial/target/p9-repair-02/benchmark-results-v1.jsonl`, so its `SHA256SUMS` entry no longer matches there; the orchestrator's copy in `verification/p9-repair-02/` is intact.
- Prompt v3 is ~5.5 KB of rules (~600 tokens of the context budget); budget tests pass.
- Rendering writes display names, so homonyms read alike (IDs are in the assertions).
- P9-F09 (hostile display names) open.

MANUAL ACTION REQUIRED: marker refresh (resolved, see top); human decides P9-F20 and P9-F21.
BLOCKED-ON OWNER: documentation-engineer (update docs naming `rag-claim-verifier/2`, `rag-claim-text/1`, `local-synthesis-rules/2`, `rag-synthesis-prompt-v2`); test-engineer (adversarial re-test of `rag-claim-render/1`; P9Kit RunTag still writes to `p9-repair-02`).
BLOCKED-ON EVIDENCE: human spot check of 12 remaining labels.
NEXT GATE: test-engineer re-test and full `sbt check`, code-reviewer review, human Phase 9 gate.
