# Phase 9 repair 10, test-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `tests/adversarial/target/p9-repair-10/sbt-check.log` (31 files copied to `../verification/p9-repair-10/`) ends `SBT_CHECK_EXIT=0`; no `==> X` lines; rag 223/223, adversarial 1156/1156, meta-build `VersionLedgerSpec` 93/93 (not services; review round 3 R3-2); "Recorded passing gate" once; marker 2026-11-14 21:15:06 local. **This is the Phase 9 gate run of record.**

STATUS: DONE
OWNER: test-engineer
WORK ORDER: Repair 10, bookkeeping only: update `P9Kit.Rules`, RunTag and R06-0 to rag repair 09's versions and model ID; remove "DEFECT" from R08-4 and R08-5 names without changing assertions; one full `sbt check` with benchmark results and SHA256SUMS under `tests/adversarial/target/p9-repair-10/`.

FILES CREATED: `tests/adversarial/target/p9-repair-10/sbt-check.log` (passing run); `sbt-check-attempt-1-scalafmt.log` (first attempt, failed at the format check; kept); `benchmark-results-v1.jsonl` and the r04-*, r06-*, r08-* raw jsonl files; `SHA256SUMS` (31 entries, 0 non-OK).

FILES MODIFIED (untracked test files):
- `runtime/P9Kit.scala`: `RunTag` "p9-repair-08" → "p9-repair-10"; RunTag and Rules doc comments updated; `Rules` code unchanged (reads `RagVersions.*`, `Prompts.Synthesis.id`); scalafmt rewrapped one comment.
- `runtime/P9Repair06Spec.scala`: R06-0 expectations and name updated, with a repair 10 comment.
- `runtime/P9Repair08Spec.scala`: only the R08-4 and R08-5 names and one R08-4 comment; no assertion changed.
- Pre-existing P8 embedding spec modifications untouched.

Old → new (checked against `SafeText.scala:88`, `QuestionCoverage.scala:83`, `RagSettings.scala:26`, `Prompts.scala:94`, `LocalLanguageModel.scala:80`): RunTag p9-repair-08 → p9-repair-10; `rag-safe-text/1`→`/2`; `rag-question-coverage/3`→`/4`; `rag-workflow/4`→`/5`; `rag-synthesis-prompt-v5`→`-v6`. Unchanged: local-planner-rules/3, local-synthesis-rules/4, rag-identity-resolution/2, rag-claim-verifier/5, rag-claim-render/3, rag-claim-text/3, rag-gap-notes/1, rag-evidence-builder/2, common-words-v1, places-v1, rag-ranking/2, rag-graph-templates/2 (16 entries). Model ID unchanged: `local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4`. R06-0 name → "R06-0: P9Kit names rag repair 09's rule versions, word lists, workflow and prompt (updated in repair 10)".

R08 renames: R08-4 → "R08-4 (P9-F31 closed by rag repair 09): same-script look-alikes of a rendering word ('and' spelled with LATIN SMALL LETTER ALPHA or with Latin small capitals) and every repair 06 bypass are written as the researcher ID, never as the stored name"; R08-5 → "R08-5 (P9-F32 closed by rag repair 09): a researcher name that coverage once left unprobed (a lower-case surname, a run of more than 4 words, a fifth run after four probes, lower-case planted alternatives) is checked against the graph; no such question becomes the window-wide ranking".

COMMANDS RUN:
1. `sbt -batch check` → exit 1 at `adversarial / Test / scalafmtCheck` ("P9Kit.scala isn't formatted properly!"; script edit skipped the format hook); log renamed `sbt-check-attempt-1-scalafmt.log`.
2. `sbt -batch "adversarial/Test/scalafmtOnly tests/adversarial/..."` → exit 1 (wrong path form).
3. `sbt -batch "adversarial/Test/scalafmtOnly src/test/scala/org/scholarchain/adversarial/runtime/P9Kit.scala"` → success (3 comment lines rewrapped).
4. `sbt -batch check` → SBT_CHECK_EXIT=0 (the full run that counts).
5. `shasum -a 256 … > SHA256SUMS`, `shasum -a 256 -c SHA256SUMS` → 0 non-OK.
6. Read-only greps of logs, rag constants, junit XML.

TEST RESULTS (`sbt -batch check`; the agent's report gave the header as "started 2026-11-15T02:59:11Z", which is the header of the failed first attempt. Orchestrator correction, from docs pass 3 finding D12: the passing log's first line reads `started 2026-11-15T02:59:40Z cmd='sbt -batch check' head=fd8271c`):
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 223, Failed 0, Errors 0, Passed 223
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 1156, Failed 0, Errors 0, Passed 1156
[success] Total time: 917 s (0:15:17.0), completed Nov 14, 2026, 9:15:04 PM
...
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total 0.157s
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
[success] Total time: 1 s, completed Nov 14, 2026, 9:15:05 PM
...
[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
finished 2026-11-15T03:15:06Z
SBT_CHECK_EXIT=0
```
P9Repair06Spec 0/10 failed; P9Repair08Spec 0/9; P9BenchmarkRunnerSpec 0/46; junit XML shows 0 `<failure` for P9Repair06Spec and P9Repair08Spec with the new names.

Benchmark (`benchmark-results-v1.jsonl`, run=p9-repair-10, suite `benchmark-queries-v1` sha256 `21dd9f4f…`, known failures `benchmark-known-failures-v3` sha256 `c8e65212…`): 46 items, 44 pass, 2 fail (BQ-13, BQ-33, both listed known failures); graphRetrievalPass 44/46; answerPass 44/46; semantic (separate) scored 23, mean recall 0.7391304347826086, any hit 18. Weak semantic categories: topics recall 0 (3 scored), temporal-change 0.25 (2), communities 0.75, direct-collaboration 0.75. Graph failures: direct-collaboration 3/4 (BQ-13 abstained, "planner: no allowlisted operation matches the question"), institutions 1/2 (BQ-33 abstained, "'Cadence Design Systems' is NOT_FOUND"). Totals identical to repair 08. Provenance: every P9 PROVENANCE line reads run=p9-repair-10, rag-workflow/5, the versioned model ID, the rules above, Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137` (snapshot-2026-11-05), input `modules/rag/src/test/resources/fixtures/p7-wo-02b`, output `tests/adversarial/target/p9-repair-10`.

VALIDATION RESULTS: scalafmtCheck passes in the passing run (attempt 1 failed it); SHA256SUMS 31/31 OK (benchmark-results-v1.jsonl `c5d681ace5e52d4f8d8ebb4cf996ece04a12927a966afe015388434dfcd77df6`; sbt-check.log `198969fdb100701c6d175bd2561a668914a69e8c978f85d67acbc8a630f90467`; attempt-1 log `c1e231a277e0e1042ac3af56a753aedda5154d6b8979f0e47bc8a88de5f9282d`); R08-4 and R08-5 assertions byte-identical.

ASSUMPTIONS: 1. Attempt 1 stopped at the format check before compiling or running tests, so the second invocation is the "run once" full check; both logs kept. 2. "p9-repair-08:" seed strings in P9Repair08Spec (lines 78, 1009, 1023) are test data, left unchanged. 3. `observedUnder: "rag-workflow/4"` in known-failures v3 is a frozen record; the runner does not compare it; not versioned.

RISKS:
- Hook block, verbatim (command combined `shasum … > SHA256SUMS` with `ls -la …/.claude/.last-test-run`): "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: writing the test marker .claude/.last-test-run directly / Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook. / Instead: Run `sbt check` and let the PostToolUse hook record it." It dropped the marker reference and ran the checksum command without it; it never inspected or wrote the marker.
- Stop hook fired twice during the run; the passing run recorded the gate.
- Other specs still carry "DEFECT" in their names (G4b, G4c, G5f, G2c, G7e, R02-1, R02-2); outside this order.
- P9Repair08Spec header comment (lines 14-15) still describes repair 07's versions (accurate history).

MANUAL ACTION REQUIRED: none. BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer review of the repair 10 test diff, Phase 9 human gate.
