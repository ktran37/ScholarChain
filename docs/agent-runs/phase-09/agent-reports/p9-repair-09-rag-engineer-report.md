# Phase 9 repair 09, rag-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `modules/rag/target/p9-repair-09/sbt-check.log` (copied with `SHA256SUMS` to `../verification/p9-repair-09/`) ends `SBT_CHECK_EXIT=1`; the only `==> X` line is `P9Repair06Spec` R06-0 (version pin); rag 223/223; adversarial 1155/1156. No file written under `docs/agent-runs/**` by the agent.

STATUS: PARTIAL
OWNER: rag-engineer
WORK ORDER: Phase 9 repair 09 in `modules/rag/**` and `prompts/**`: P9-F32 (R08-5, MEDIUM) structurally; P9-F31 (R08-4, LOW) with a letter allowlist; scope addition: the allowlist also covers stored titles, and the incomplete-neighbours gap note cites its actual cause. Failing-before tests; new versions; frozen files unchanged; logs only under `modules/rag/target/p9-repair-09/`.

Outcome: every item implemented and tested. Full `sbt check` SBT_CHECK_EXIT=1 from exactly one test, test-engineer's R06-0 version pin (expected). R08-4 and R08-5 pass. rag 223/223; adversarial 1155/1156.

## Design
**P9-F32, `rag-question-coverage/4`** (`QuestionCoverage.probes`, `QuestionCoverage.check`, called by the workflow):
- Every unread run that is not a checked place is a probe, whatever its case, length or position (`/3` probed only 2-4-word runs or one capitalised word, at most 4).
- A run counts as checked only when resolved as a name through parameterized `researchers-by-name/1` and matching no researcher; for a multi-word run each word is also resolved on its own (catches a surname inside a non-name run, e.g. "park chanwoo").
- At most `MaxLookups` = 8 lookups per question (runs first, then words; word lookups only if no run matched, since a match already abstains with candidates).
- A run not checked within the bound makes the question abstain with `UncheckedReason` (names no unread word); `UnreadNote` ("match no researcher name") appears only when every unread run was checked.
- Human decisions kept: a listed common word that was checked and matches no researcher stays ordinary with its note; alternatives matching no researcher still abstain; a place phrase is resolved as a whole: matching nobody → place, a researcher name → name.
- Rationale: a check on what the graph was actually asked, not another pattern list; fixed graph load; fails closed beyond the bound.

**P9-F31 and titles, `rag-safe-text/2`**: one rule (rule 9, `allowedLetter`, `allowedMark`) for names, query names, titles, labels and filter terms. A letter is allowed only if it is: a Latin letter whose NFKD base is ASCII `A-Z a-z`; a closed documented set `ß ẞ Æ æ Ø ø Œ œ Þ þ Ð ð Đ đ Ł ł Ħ ħ ı Ə ə` and Katakana `ー`; a Greek letter with base in U+0391-03A9, U+03B1-03C9; a basic Cyrillic letter (U+0400-045F, U+0490/0491); or a letter of Han, Hiragana, Katakana, Hangul, Arabic, Hebrew, Devanagari, Bengali, Gurmukhi, Gujarati, Tamil, Telugu, Kannada, Malayalam, Thai. Any other letter makes the text unsafe (ID written): small capitals, IPA (ɑ, ɩ, ɡ), Cherokee, Lisu, Armenian, Coptic, archaic Greek, extended Cyrillic (e.g. U+04BB). Marks: after Latin, Greek or Cyrillic only U+0300-036F; after another allowed script only that script's or Inherited marks. Closed-set look-alikes read as ASCII for form-word checks (ø→o, ð/đ→d, ł→l, ħ→h, ə→e; "øf" = "of"). Rationale: an allowlist fails closed; a look-alike map fails open for every missed letter; a false refusal costs only readability.

**R08-8**: `GraphStages.neighbourCauses` cites the fact's evidence ID plus the actual cause: too many communities → `config GraphStages.MaxNeighbourCommunities`; cut coauthor list → `config limits.maxCoauthors` and the `coauthor-edges` template; missing memberships → `table community-membership` (count already in the note).

## New versions
`rag-safe-text/1`→`/2`; `rag-question-coverage/3`→`/4`; `rag-workflow/4`→`/5`; `rag-synthesis-prompt-v5`→`-v6` (`prompts/synthesis/answer-synthesis-v6.md`, sha256 `aaf3176c20ee4f6f605c3cf5500cf3a81dcf9084e93b82d5b19e4321c3116dd2`; only rule 5 changes, stating the allowlist). v5 frozen, byte-identical, pinned `740678604a93979e8b4101b31fef9505fd68096b71cac877b916607a1530066f`. Unchanged: `rag-gap-notes/1`, `rag-claim-render/3`, `rag-claim-verifier/5`, local planner and synthesis rules, model ID, schemas, word lists, prompts v1-v5. R06-0 changes for test-engineer: `rag-safe-text/1`→`/2`, `rag-question-coverage/3`→`/4`, `rag-workflow/4`→`/5`, `rag-synthesis-prompt-v5`→`-v6`.

## FILES CREATED
`modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair09Spec.scala` (8 tests); `prompts/synthesis/answer-synthesis-v6.md`; logs in `modules/rag/target/p9-repair-09/` (rag-repair09spec-before.log, rag-scope-addition-before.log, rag-test-1.log, rag-test.log, scalafmt-check.log, adversarial-runtime.log, sbt-check.log, SHA256SUMS; each ends with an exit line).

## FILES MODIFIED
`modules/rag/src/main/scala/org/scholarchain/rag/safety/SafeText.scala`; `runtime/QuestionCoverage.scala`, `CollaborationWorkflow.scala`, `GraphStages.scala`, `RagSettings.scala`, `Prompts.scala`; tests `PromptFilesSpec.scala` (v5 frozen pin, v6 current pin, v6 phrase check), `runtime/CollaborationWorkflowSpec.scala` (audit prompt ID v6). Nothing under `tests/**`, `docs/**`, build files, core or storage-api.

## COMMANDS RUN
`rag/testOnly …Repair09Spec` before the fix: exit 1, 4 of 6 fail (both P9-F32 tests, P9-F31, versions; both controls pass), logged. Scope-addition tests before: exit 1, 2/2 fail; for the title test rule 9 was switched off temporarily (copy saved, restored, checked byte-equal with `cmp`), stated at the top of the log. `rag/scalafmt rag/Test/scalafmt rag/test` exit 1 once (own prompt-ID pin), then 0 twice. `rag/scalafmtCheck rag/Test/scalafmtCheck adversarial/Test/scalafmtCheck scalafmtSbtCheck` exit 0. `adversarial/testOnly runtime.*` exit 1, R06-0 only, 136/137. `sbt -batch check` SBT_CHECK_EXIT=1, R06-0 only. Read-only python3 -I on own files, grep, sed, shasum, cmp, git status.

## TEST RESULTS
rag/test 223/223; adversarial runtime 136/137 (R06-0). Full `sbt -batch check`, 2026-11-15T02:42:04Z to 02:57:07Z:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 223, Failed 0, Errors 0, Passed 223
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[error] Failed: Total 1156, Failed 1, Errors 0, Passed 1155
[error] Failed tests:
[error] 	org.scholarchain.adversarial.runtime.P9Repair06Spec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 898 s (0:14:58.0), completed Nov 14, 2026, 8:57:06 PM
finished 2026-11-15T02:57:07Z
SBT_CHECK_EXIT=1
```
sbt-check.log sha256 `6281a80c44797b926a16c1dbccf6ad1b5e04bf868b14ed33a8194f415c29494b`.

Observation tests changed (vs repair 08 log): R08-5 5/5 global with false note → 0/5 (`withFalseUnreadNote` 5→0), passes; R08-4 bypasses written 2→0, recorded cases written 3→1 (Latin iota and Cherokee now ID; "Lahiri I. Sanjit ..." ASCII initial still written), passes; R08-8 `notesCitingMaxCoauthors` 2→0; G1b `graphCalls` 26→33 (more unread words looked up), `callsWithHostileTextInAParameter` unchanged at 4. Unchanged: R08-6 (11 must-abstain, 0 answered; 3 ordinary still rankings with notes), R06-2 (0 written), R06-3 (4/7 recorded written), R06-7 (0/5), R06-8 (11/11, 0 global), R02-4 (0 answerable abstained by coverage), R02-5 (5 abstain, 3 answered), G2a, G2c, all R04 counters.

Benchmark (queries v1, known failures v3): 44/46; graph 44/46; answer 44/46; semantic mean recall 0.739 over 23; failing BQ-13, BQ-33 (P9-F07); per-item pass outcomes identical to repair 08; every answer hash changed (query run ID derives from `rag-workflow/5`).

## VALIDATION RESULTS
Format check passes; PromptFilesSpec passes (v6 block byte-equal to the text sent; frozen v1-v5 match pins; every current file pinned); v5 sha256 unchanged. Controls green: safe names (accented Latin, closed Latin set, Greek, Cyrillic incl. Ukrainian, Han, Hangul, kana with `ー`, Arabic, Hebrew, Devanagari, Thai, Vietnamese); titles ("Interval scheduling", one with a colon, "Über die Zerlegung", a Han title); coverage ("zebra wranglers", "Smith and Taylor", "Baker" answered with notes; "Smith or Taylor" abstains; "in Hong Kong" place; "in Junghwan Park" abstains).

## ASSUMPTIONS
1. A researcher name in an unread run contains its surname as a word, so resolving each word as a surname finds any researcher the graph would match (given names alone match nobody). 2. 8 lookups suffice for real questions (benchmark: 1 item with unread runs, outcome unchanged); more abstains. 3. `GapSource.Config` names a runtime bound, so `GraphStages.MaxNeighbourCommunities` is cited through it; `rag-gap-notes/1` unchanged. 4. Prompt v6 needed because v5 rule 5 under-describes `rag-safe-text/2`. 5. Words in the fixed question vocabulary (`Known`) are still read and not probed.

## RISKS
- Stop hook block, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala modules/rag/src/main/scala/org/scholarchain/rag/llm/LocalLanguageModel.scala modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimRender.scala modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimVerifier.scala mo ... Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." Marker untouched.
- More abstentions on the full DBLP graph: a lower-case word that is any researcher's surname ("young", "long", "white") makes the question abstain, as do questions with more than 8 unread lookups.
- Residual P9-F02 variant, not fixed: a vocabulary word that is also a surname ("Field", "Bridge", "Core", "Link", "Chain", "Mean") is read as vocabulary and never probed, so "Which coauthors of Field ..." can still become a global ranking. A fix would probe capitalised vocabulary words; decision for the human or test-engineer.
- Names and titles in scripts not on the list (Armenian, Georgian, Ethiopic, Sinhala, others), extended Cyrillic (Kazakh, Tatar) and IPA letters are shown by ID only.
- Letters-only text that reads as words ("Lahiri I. Sanjit A. Seshia", "Lahiri alias ...", "Quan Chen has many distinct collaborators") still allowed; human policy.
- Its adversarial runs wrote into `tests/adversarial/target/p9-repair-08/` (RunTag still `p9-repair-08`); the orchestrator's copies in `verification/p9-repair-08/` were only read.
- Measured only against in-memory fakes and the local model; prompt v6 untested with a live model.

MANUAL ACTION REQUIRED: human reviews abstention on unchecked or over-bound unread words and lower-case surname words; the script and letter allowlist and its readability cost; the residual vocabulary-word gap; the letters-only policy.
BLOCKED-ON OWNER: test-engineer (R06-0 / `P9Kit.Rules` four changes and RunTag; re-test P9-F31 and P9-F32; full `sbt check`); documentation-engineer (`docs/runtime-agents.md` for rag-safe-text/2, rag-question-coverage/4 with MaxLookups and UncheckedReason, rag-workflow/5, prompt v6, neighbour gap-note sources).
BLOCKED-ON EVIDENCE: no green full `sbt check` until R06-0 is updated.
NEXT GATE: test-engineer green full `sbt check`, code-reviewer review of repair 09, human Phase 9 gate.
