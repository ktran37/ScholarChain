# Phase 9 repair 01, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-14). Orchestrator check: `verification/p9-repair-01/rag-test.log` "Passed: Total 168, Failed 0"; `adversarial-runtime-embedding.log` "Failed: Total 146, Failed 4" (only the four KNOWN-FAILURE flips BQ-19, BQ-30, BQ-32, BQ-40); `def retrieve(` no longer in `modules/rag/src/main`; `GraphTemplates.scala` has 9 `AS runId(s)` columns, 5 templates at /1 and 4 at /2; `prompts/synthesis/answer-synthesis-v1.md` sha256 still `588b648d…`.

STATUS: DONE
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 01 in `modules/rag/**` and `prompts/**` only: P9-F01, F06/O1, F02, F08, F12, F03, F04, D1, D2, O4, plus F05 and F14 (scope update after the human label-rule decisions); remove deprecated `SemanticRetriever.retrieve`; small safe LOW items; a rag test failing before and passing after each fix; rag/test, scalafmt checks, adversarial runtime and embedding suites, logs saved.

## Per-finding status
- **P9-F01 (HIGH): fixed.** `rag-claim-verifier/2` plus closed-vocabulary rule `rag-claim-text/1` (`runtime/ClaimText.scala`). Only the claim's VERIFIED assertions license what its text may contain: literal spans (IDs, names, titles, component and community IDs, the cited identity fact's status and quoted query name, a cited ranking's filter strings) and the fixed phrases of their kind and metric; the only other words allowed are `in the a and of is are has`. Any other word, an identifier no assertion carries, a number word, or a name without an IDENTITY assertion makes the claim UNSUPPORTED. Digits are read after licensed spans are masked (`1-99`, `4:` counted). Chosen over regenerating text (G4b expects a mismatched claim to be non-VERIFIED; regenerating would restate it as VERIFIED) and over per-shape template matching (would make a live model a pure selector). The answer-synthesis prompt v2 tells a live model the rule. Known limit: word order is not parsed; licensed words and names can be recombined into a false sentence (recorded in code).
- **P9-F06 / O1: fixed.** A claim with no assertions is UNSUPPORTED. A DESCRIPTION-only claim must cite semantic context and pass a banned-word list (relation, structure, superlative, negation, quantifier and number words, identifiers, digits). A mixed claim (graph plus DESCRIPTION) is never VERIFIED.
- **P9-F02: fixed.** Workflow-side `QuestionCoverage` (`rag-question-coverage/1`), independent of the planning model: finds words no part of the plan accounts for; resolves short runs (2-4 words, or one capitalised word) as names, at most 4; if one matches any researcher, the workflow abstains and lists candidates.
- **P9-F08: fixed.** A cited ranking's filter strings are masked as licensed spans; a number added next to the filter is still UNSUPPORTED (tested).
- **P9-F12: fixed by splitting.** A ranking is written as several claims of at most 15 entries (46 assertions); `MaxAssertionsPerClaim` stays 48; output schema unchanged. Default `synthesisOutputTokens` raised 6000 -> 16000 (cap 32000): a top-20 bridge ranking needs 50554 bytes (~12.6k tokens) and failed OUTPUT_TOO_LARGE at 6000 (tested).
- **P9-F03: fixed.** Local planner reads a lower-case topic after "in", "on" or "about" for global rankings; any still-unread words in a global ranking produce a gap note ("not read ... not filtered").
- **P9-F04: fixed.** "connected component" no longer selects SHORTEST_PATH.
- **P9-F05: fixed.** `institution-researchers/2` returns affiliation firstYear, lastYear and runId; an affiliation counts only when its years overlap the window; one missing either year is excluded and counted in a gap note.
- **P9-F14: fixed.** Ties written as `positions A to B (tied at V, listed by researcher ID)`, verified against the ranking fact (a false tie is CONFLICTING); the summary adds a tie note when listed values tie; a gap note says when the top-N cut splits a tie. `bridgeScore` unchanged.
- **D1: fixed.** coauthor-context, window-researchers, topic-researchers, institution-researchers versioned to /2 and return runId (runIds for the aggregate); `BoundedGraph` records every returned run; audit `graphElementRunIds` includes them. Set is `rag-graph-templates/2`; `/1` frozen and unused; the other five keep /1 text; 9 templates.
- **D2: fixed, title only.** `rag-query-audit-v1.schema.json` title now says the record holds the cleaned question in the plan and cleaned query names in abstentionReason; a `$comment` states the format is unchanged, `$id` stays v1.
- **O4: fixed.** Bundle written first; on failure the fault is recorded in `storeFaults` and the audit is still written; `auditStored` is Left if either write failed.
- **Deprecated `retrieve`: removed.** Grep of modules and tests found only its own legacy test as a caller; removed; a reflection test checks the method is gone.
- LOW: P9-F15 fixed (abstain without a model call when no evidence fits the context budget). Open: P9-F09 (digits in a verified hostile display name treated as licensed; needs a policy on hostile names in graph data), P9-F10 (gap-note numbers; wording change left out), P9-F17 (whether rankings may list UNRESOLVED identities: policy decision). Not in scope: P9-F07, F11, F13, F16.

DEFECT tests G4b, G4c, G2c, G5f, G7e: all pass.

Known-failure items: now pass BQ-19 (F04), BQ-30 (F03), BQ-32 (F05), BQ-40 (F02); still fail BQ-13, BQ-33 (P9-F07, out of scope).

| Measure | Before (P9-WO-02) | After |
|---|---|---|
| Items passing | 40/46 | 44/46 |
| Deterministic graph retrieval | 40/46 | 44/46 |
| End-to-end answer | 42/46 | 44/46 |
| Semantic mean recall (23 labelled items) | 0.696 | 0.739 |

New versions: prompt `rag-synthesis-prompt-v2` (`prompts/synthesis/answer-synthesis-v2.md`, sha256 `dd2c8424…53dc`; v1 frozen, pinned `588b648d…0f00`). Schemas: no format change (audit v1 title only). Rules: `rag-workflow/2`, `local-planner-rules/2`, `local-synthesis-rules/2`, `rag-claim-verifier/2`, `rag-graph-templates/2`; new `rag-claim-text/1`, `rag-question-coverage/1`, `rag-ranking/1` (first named version of ranking rules previously inside `rag-workflow/1`).

## FILES CREATED
`modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimText.scala`, `QuestionCoverage.scala`; `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair01Spec.scala` (17 tests); `prompts/synthesis/answer-synthesis-v2.md`; logs in `docs/agent-runs/phase-09/verification/p9-repair-01/` (rag-repair01spec-before.log, rag-repair01spec-before-f12budget-f15.log, rag-test.log, scalafmt-check.log, adversarial-runtime-embedding.log, services-test.log).

## FILES MODIFIED
`modules/rag/.../runtime/`: ClaimVerifier.scala, CollaborationWorkflow.scala, GraphStages.scala, GraphTemplates.scala, Prompts.scala, QueryAudit.scala, RagSettings.scala; `llm/LocalLanguageModel.scala`; `context/SemanticRetriever.scala` (deprecated method removed); `prompts/schemas/rag-query-audit-v1.schema.json` (title and `$comment`); tests: `runtime/ClaimVerifierSpec.scala`, `CollaborationWorkflowSpec.scala`, `QueryPlannerSpec.scala`, `RuntimeFakes.scala`, `PromptFilesSpec.scala`, `context/SemanticContextV2Spec.scala`. Nothing under `tests/**`, core, storage-api, build files or `docs/**` (other than logs).

## COMMANDS RUN
`rag/testOnly …Repair01Spec` before the fix: exit 1, 13/13 failed (logged); `rag/Test/compile` exit 0; `rag/test` exit 1 twice (own regressions), then 0; temporary debug spec runs exit 0 (deleted); before-run of F12-budget and F15 tests with fix reverted: exit 1, 2/2 failed (logged), fix restored and checked by grep; `rag/scalafmt rag/Test/scalafmt` exit 0; `rag/scalafmtCheck rag/Test/scalafmtCheck adversarial/Test/scalafmtCheck` exit 0; `rag/clean rag/test` exit 0; `adversarial/testOnly runtime.* embedding.*` exit 1 (4 expected flips only); `services/test` exit 0; read-only grep, sed, cat, git status, shasum; python3 -I for own files.

## TEST RESULTS
rag-test.log `Passed: Total 168, Failed 0, Errors 0, Passed 168`, EXIT=0, 0 `[warn]`. (rag: 70 at Phase 8, 148 after P9-WO-01, 168 now.) adversarial-runtime-embedding.log `Failed: Total 146, Failed 4, Errors 0, Passed 142`, EXIT=1; only `==> X` lines are BQ-19/30/32/40 KNOWN-FAILURE "now passes; update benchmark-known-failures-v1 deliberately". Full `sbt check` not run (would fail on the same 4 flips).

## VALIDATION RESULTS
scalafmtCheck passes (rag main, rag test, adversarial test); every template passes `ParameterizedQuery.of`, returns runId, set size 9 (G1a passes); PromptFilesSpec passes; audit schema JSON parses; G3a 284 stated claims, 0 problems; G3c tieNoted=true.

## ASSUMPTIONS
1. "Do not weaken the verifier" = nothing rejected before is now accepted, and every local-rules claim stays VERIFIED. ClaimVerifierSpec fixtures written as free text ("avg 4.6", "w 11.0", "Alice has 8 coauthors", a path sentence with unasserted names) are now UNSUPPORTED; their texts were rewritten keeping what each test checks.
2. An affiliation counts only when both years are present.
3. An unread name resolving to exactly one researcher abstains and lists it rather than re-planning.
4. The higher output-token default is a budget change inside the existing cap.

## RISKS
No hook or permission block. Claim-text binding checks words, not order. QuestionCoverage over-abstains on ordinary words that are also surnames (safe direction). The descriptive banned-word list can reject harmless text ("community detection"). P9-F09 remains. Its adversarial run rewrote gitignored outputs in `tests/adversarial/target/p9-wo-02/`. G7a at budget 1000 now abstains without a model call; the test allows this.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: test-engineer updates `benchmark-known-failures-v1` (remove BQ-19, BQ-30, BQ-32, BQ-40; keep BQ-13, BQ-33; re-pin sha256).
BLOCKED-ON EVIDENCE: no green `sbt check` yet.
NEXT GATE: known-failure list update, full `sbt check`, code-reviewer review, human Phase 9 gate.

## Orchestrator note
The repair edited test fixtures in `ClaimVerifierSpec` (assumption 1). Those are rag's own module tests, so they are in its territory, but code-reviewer should check that no test lost its point. Open policy items for the human gate: P9-F09, P9-F17.
