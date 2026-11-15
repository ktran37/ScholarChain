# Phase 9 repair 07, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `modules/rag/target/p9-repair-07/sbt-check.log` (copied to `../verification/p9-repair-07/` with `SHA256SUMS` by the orchestrator) ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0 (the version-list pin); rag 215/215; adversarial 1145/1146. Per the process correction after review finding 10, the agent wrote no file under `docs/agent-runs/**`.

STATUS: PARTIAL
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 07 in `modules/rag/**` and `prompts/**`: review round 1 findings 1, 2, 4, 5, 6, 7, 9, 11; P9-F28, F29, F30; scope additions (unresolved mark on every claim; a place phrase must not swallow a known researcher name); failing-before tests; new versions where behaviour changes; frozen files unchanged; logs only under `modules/rag/target/p9-repair-07/`.

Outcome: every item implemented and tested. Full `sbt check` SBT_CHECK_EXIT=1 from exactly one test, R06-0 (test-engineer's hard-coded list of repair 05 rule versions; the work order required new versions). R06-1, R06-2, R06-7 now pass; R06-8 and every other R06 test pass. rag 215/215. Benchmark unchanged.

## Per-item status (tests in `Repair07Spec` unless noted)
1. Finding 1, stored titles: DONE. New `rag-safe-text/1`: no digit, no rendering word (`DomainWords`), no sentence end before the last character, no quotes, brackets or parentheses. An unsafe title renders `Publication WORK, year Y, N authors (stored title not shown: not safe text).` Function words ("and", "of", "the") allowed (every canonical form needs a digit, an identifier or a rendering word). Cost: many real titles shown by work ID only.
2. Finding 2 and P9-F30: DONE as `rag-question-coverage/3` (human: "Only exempt non-researchers"). Every probe resolved through parameterized `researchers-by-name/1`; a listed common word is ordinary (with its note) only when no researcher matches. Words the question presents as alternatives (`A or B`, `versus`, `vs`) that match no researcher make it abstain, so "Who has more distinct coauthors, Smith or Taylor?" abstains whether or not such researchers exist (without this rule the decision alone would give a global ranking, since the sample has no Smith or Taylor). Trailing possessive (`Park's`) removed before resolving.
3. Finding 4 and P9-F28: DONE. Gap notes in `GraphStages` and `EvidenceBuilder` write `NAME (ID)` or the ID alone; `ResearcherAnswer.displayName` is the safe name or the ID; candidate lines write `name (institutionId)` or the institution ID; ranking filter terms shown only when safe text, otherwise "a term of the question (not shown)" (claims and gap notes); query names in abstention reasons shown only when safe, otherwise "a name of the question"; model-written values appear in verifier reasons only when they look like numbers; identifiers written only in their own format; stored topic labels never reach the response or audit (only the user's folded topic term, covered above).
4. P9-F29: DONE. New `safety/SafeText.scala`: NFKC stability; rejection of default-ignorable code points; letters of a single script (Han+Hiragana/Katakana or Han+Hangul count as one); combining marks only after a letter, at most 2; full stop only at the end or after an initial; apostrophes only between letters; form-word check on a skeleton (NFKD, marks removed, lower case, Cyrillic and Greek look-alikes mapped to Latin). Rationale: the full Unicode confusables table is not in the JDK and no new library is approved; a false refusal only costs readability (ID shown).
5. Finding 5: DONE. "May refer to" quotes the query name only when safe, else "A name of the question may refer to NAME (ID)."; `NameFold.compatible` allows at most 4 query given-name tokens, at most one more than the candidate, no digits (`rag-identity-resolution/2`; `rag-name-fold/1` unchanged).
6. Finding 6: DONE. Fact carries `neighborsComplete` and `coauthorsComplete`; an incomplete list renders `... are in these communities (incomplete: REASONS): ...` with reasons from the fact, plus a gap note citing the fact's evidence ID.
7. Finding 7: DONE. `LocalLanguageModel.ModelId` = `local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4` (built from constants); audit `ruleVersions` lists both rule versions when the local model answered.
8. Finding 11 and P9-F10: DONE (human: "Cite evidence IDs in notes"). Gap notes are a structured `GapNote` with sources (`rag-gap-notes/1`); a note stating a number (identifiers excluded) ends `[source: <evidence IDs>; plan ...; config ...; table ...; graph template ...]` within 300 chars; removed-claims count lists claim IDs. `PromptFilesSpec` pins every current prompt and schema file by sha256 and ties schema pins to `RagVersions.schemas`. The D2 in-place title edit of `rag-query-audit-v1` stays and is pinned in that state.
9. Finding 9: DONE. `ClaimVerifierSpec` asserts `checks.map(_.outcome) == Vector("UNVERIFIED")` for the other-window and non-existent PATH_HOP checks (strengthened tests; passed before and after).
10. Scope addition 1 (R06-9): DONE. Coauthor edges and path hops carry stored identity status; any written researcher whose status in a cited fact is not LINKED/UNLINKED is marked `(ID, identity unresolved)` in the key (also when only the ID is written); "may refer to" statements marked the same; the verifier rejects (UNSUPPORTED) a claim naming such a researcher without citing a fact that states the status (guard test).
11. Scope addition 2 ("in Junghwan Park"): DONE. Each place phrase resolved through the parameterized template; a phrase matching any researcher is probed, not a place; that question now abstains with Junghwan Park as a candidate; "Hong Kong", "New York", "Research Park" stay places.

## New versions
Rules: `rag-claim-render/3`, `rag-claim-verifier/5`, `rag-question-coverage/3`, `rag-workflow/4`, `rag-identity-resolution/2`, `rag-evidence-builder/2`; new `rag-safe-text/1`, `rag-gap-notes/1`. Model ID `-v2` as above. Prompt `rag-synthesis-prompt-v5` (sha256 `740678604a93979e8b4101b31fef9505fd68096b71cac877b916607a1530066f`). Schemas `rag-evidence-fact-v3` (`05519dca…936a`), `rag-synthesis-input-v3` (`5fdd6eba…ba6d`). Frozen and pinned: prompt v4 `2dad0761643ff548…5e9d`, `rag-evidence-fact-v2` `228767ea…3618`, `rag-synthesis-input-v2` `3222cefe…05f`. Unchanged: `local-planner-rules/3`, `local-synthesis-rules/4`, `rag-claim-text/3`, `rag-ranking/2`, `rag-graph-templates/2`, `common-words-v1`, `places-v1`, `rag-name-fold/1`. Prompts v1-v3, `semantic-context-v1` and schema v1 files still match their pins.

## FILES CREATED
`modules/rag/src/main/scala/org/scholarchain/rag/safety/SafeText.scala`; `runtime/GapNotes.scala`; `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair07Spec.scala` (15 tests); `prompts/synthesis/answer-synthesis-v5.md`; `prompts/schemas/rag-evidence-fact-v3.schema.json`; `prompts/schemas/rag-synthesis-input-v3.schema.json`; logs in `modules/rag/target/p9-repair-07/` (rag-repair07spec-before.log, rag-test.log, scalafmt-check.log, adversarial-runtime.log, sbt-check.log, SHA256SUMS).

## FILES MODIFIED
Production under `modules/rag/src/main/scala/org/scholarchain/rag/`: `runtime/` ClaimRender.scala, ClaimVerifier.scala, CollaborationWorkflow.scala, GraphStages.scala, EvidenceBuilder.scala, EvidenceFacts.scala, QuestionCoverage.scala, CoverageLists.scala, NameFold.scala, RagSettings.scala, Prompts.scala; `llm/LocalLanguageModel.scala`. Tests under `modules/rag/src/test/scala/org/scholarchain/rag/`: PromptFilesSpec.scala; `runtime/` ClaimVerifierSpec.scala, Repair03Spec.scala, Repair05Spec.scala, CollaborationWorkflowSpec.scala, GraphTemplatesSpec.scala. Nothing outside `modules/rag/**` and `prompts/**`; nothing under `docs/agent-runs/**`.

## COMMANDS RUN
`rag/testOnly Repair07Spec PromptFilesSpec ClaimVerifierSpec` before any fix: exit 1, 14 failures (13 Repair07Spec + pin test), logged; `rag/compile` exit 1 once (shadowed val), then 0; `rag/Test/compile` exit 1 once (fixtures needed new fields), then 0; `rag/test` exit 1 once (18 failures from its own version-string constants, the topic filter with digits, a gap note cut too short, the F20 test for the old rule; all fixed), then 0 twice; `rag/testOnly Repair07Spec` 0; `rag/scalafmt rag/Test/scalafmt` 0; `rag/scalafmtCheck rag/Test/scalafmtCheck adversarial/Test/scalafmtCheck` 0; `adversarial/testOnly runtime.*` exit 1 (R06-0 only); `sbt -batch check` SBT_CHECK_EXIT=1 (R06-0 only); python3 -I on its own files, shasum, read-only grep, sed, git status, od.

## TEST RESULTS
rag/test 215/215; adversarial runtime.* failed 1 of 127 (R06-0). Full `sbt -batch check`, 2026-11-15T01:38:59Z to 01:54:06Z:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 215, Failed 0, Errors 0, Passed 215
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[error] Failed: Total 1146, Failed 1, Errors 0, Passed 1145
[error] 	org.scholarchain.adversarial.runtime.P9Repair06Spec
[error] Total time: 903 s (0:15:03.0), completed Nov 14, 2026, 7:54:06 PM
finished 2026-11-15T01:54:06Z
SBT_CHECK_EXIT=1
```
R06-0 diff (expected → obtained): `rag-identity-resolution/1`→`/2`, `rag-claim-verifier/4`→`/5`, `rag-claim-render/2`→`/3`, `rag-question-coverage/2`→`/3`, `rag-workflow/3`→`/4`, `rag-synthesis-prompt-v4`→`-v5`. No services total in this log (repair 05 showed 93), most likely not run after the adversarial failure. Benchmark (suite v1, known-failures v2): 44/46; graph 44/46 (95.7%); answer 44/46; semantic mean recall 0.739 over 23; failing BQ-13, BQ-33 (P9-F07); results sha256 `0054db7a588b4aa62229942368afb4ebac37d33479b521bee06149e6fb89b97f`; `sbt-check.log` `0929b643…cd881`.

Observation tests that changed (still pass): R02-5 5/8 surname-word questions now abstain via coverage, 3 answered (was 8/8 answered), per the human's decision; R06-3 4/7 recorded names still written (Turkish İS, fullwidth `ａnd`, `Lahiri.Sanjit` now shown as ID); R06-7 0/5 answered as a global ranking (was 5/5); R06-9 unmarked metric statements 5 → 0; all other R04/R06 counters unchanged.

## VALIDATION RESULTS
Format check passed; `PromptFilesSpec` passes (v5 block byte-equal to the text sent; frozen v1-v4 and schema v1/v2 match pins; every current file pinned; schema fields match codecs including new fields); every local-model claim equals `ClaimRender.canonical` and is VERIFIED (`Repair03Spec` local check green); R06-2 / P9-F29 cases: 0 hostile names written.

## ASSUMPTIONS
1. Abstaining when a named alternative matches no researcher is stricter than the human's decision (safe direction). 2. Titles may contain function words; filter terms may contain digits (user's folded quoted text; no canonical statement without a rendering word). 3. `local-synthesis-rules/4` unchanged, so it keeps its version though its output follows `rag-claim-render/3`. 4. A researcher with no stored resolution record counts as unresolved and is marked. 5. R06-0 left failing rather than versions kept.

## RISKS
- Stop hook block, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala modules/rag/src/main/scala/org/scholarchain/rag/llm/LocalLanguageModel.scala modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimRender.scala modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimVerifier.scala mo ... Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." Marker untouched.
- Its adversarial runs wrote into `tests/adversarial/target/p9-repair-06/` (RunTag still `p9-repair-06`); the orchestrator's copies in `verification/p9-repair-06/` unaffected.
- Possible extra abstentions: a one-word place that is also a researcher surname is probed (abstains); many real titles shown by work ID only; topic terms containing rendering words ("community detection") hidden in the claim.
- Letters-only names that read like statements ("Lahiri alias Randal E. Bryant") remain possible; human policy decision.
- Top-coauthor names in abstention candidate lines are not marked unresolved (context, not claims).
- Evidence IDs change for coauthor-edge, path and neighbour facts (facts gained fields).
- Measured only against in-memory fakes and the local model; prompt v5 not tested with a live model.

MANUAL ACTION REQUIRED: human reviews abstaining on alternatives that match no researcher, titles shown by work ID only, places matched by surname; human decides the letters-only-name policy.
BLOCKED-ON OWNER: test-engineer (update R06-0 and `P9Kit.Rules`/RunTag to the new versions; re-test findings 8 and 9, hostile-title case; full `sbt check`); documentation-engineer (finding 3: `docs/runtime-agents.md` for the new versions, model ID, v5, v3 schemas, safe text, gap-note sources).
BLOCKED-ON EVIDENCE: no green full `sbt check` until R06-0 is updated.
NEXT GATE: test-engineer re-test with a green full `sbt check`, code-reviewer round 2 on findings 1-11 and both scope additions, human Phase 9 gate.
