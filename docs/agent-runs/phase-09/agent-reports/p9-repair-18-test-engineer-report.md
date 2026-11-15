# Phase 9 repair 18, test-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15), after docs pass 7 ran (pass 7 records this report as missing, D22). Orchestrator check: `tests/adversarial/target/p9-repair-18/sbt-check.log` (43 files copied with `SHA256SUMS.orchestrator` to `../verification/p9-repair-18/`; working logs copied afterwards to `../verification/p9-repair-18/work/`) starts `2026-11-15T08:18:33Z`, ends `SBT_CHECK_EXIT=0`; no `==> X`; rag 260/260, adversarial 1170/1170, meta-build `VersionLedgerSpec` 93/93; "Recorded passing gate" once. **This is the Phase 9 gate run of record** (it supersedes repair 16).

STATUS: DONE
OWNER: test-engineer
WORK ORDER: Phase 9 repair 18: R06-0 / P9Kit pin to repair 17's versions, RunTag `p9-repair-18`; its own R4-1 and R4-2 cases; R4-3 (assert the person reason in R14-1, R14-4, R16-1); one full `sbt check`.

Summary: one full `sbt check` SBT_CHECK_EXIT=0; adversarial 1170/1170 (repair 17: 1165 with 1 failure); passing gate recorded; no defect; no production, build or `docs/**` edits.

FILES CREATED: `runtime/P9Repair18Spec.scala` (5 tests, R18-1..R18-5); `tests/adversarial/target/p9-repair-18/` (sbt-check.log, benchmark-results-v1.jsonl, r18-1..r18-5 jsonl, earlier r*-jsonl rewritten, SHA256SUMS); `tests/adversarial/target/p9-repair-18-work/` (targeted-1.log, targeted-2.log, scalafmt-check.log, scalafmt-check-2.log).

FILES MODIFIED (Edit only, under `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/`):
- `P9Kit.scala`: RunTag `p9-repair-16`→`p9-repair-18`; doc comment `rag-question-coverage/7`→`/8`, `rag-workflow/8`→`/9` (`Rules` reads rag constants).
- `P9Repair06Spec.scala` (R06-0): RunTag pin `p9-repair-16`→`p9-repair-18`; `rag-question-coverage/7`→`/8`; `rag-workflow/8`→`/9`; test name "rag repair 17 … (updated in repair 18)"; dated change comment; other 14 entries and model ID unchanged.
- `P9Repair14Spec.scala` (R4-3): `refusalProblems` (shared by R14-1, R14-4) fails a case whose abstention reason lacks "refers to one particular person"; R14-1 and R14-4 provenance print a `personReason` count.
- `P9Repair16Spec.scala` (R4-3): the same reason check in R16-1's `refusalProblems`.

Cases in `P9Repair18Spec` (each a ranking plan naming nobody):
- R18-1 (R4-1), 9 cases, each abstains with the person reason and the scope wording for its form; none with a window-wide ranking, "Ranked by", stated claims, a synthesis call, the unread-words note, or a query outside the allowlist. who/which: "Which scientist has the most joint publications with her between 1996 and 2009?"; "Which author has the most joint publications between 1996 and 2009 with her?"; "Which author collaborated with him and has the most distinct coauthors between 2010 and 2029?"; "Who collaborated with them and has the most distinct coauthors between 1996 and 2009?"; "Who wrote the most papers with them between 2010 and 2029?"; "Which researchers have the most joint publications with them between 1996 and 2009?". non-who/which: "Give the scientist with the most joint publications with her between 2010 and 2029."; "Show the author that collaborated with him and has the most distinct coauthors between 1996 and 2009."; "List the researchers with the most papers with them between 2010 and 2029."
- R18-2 (R4-1 controls), 5 cases answered as the window-wide ranking ("Ranked by", claims stated, exactly 1 synthesis call): "Who wrote the most papers with their coauthors between 1996 and 2009?"; "Which scientist has the most joint publications with their coauthors between 2010 and 2029?"; "List the researchers with the most joint publications with their coauthors between 1996 and 2009."; "Which researchers have the most joint publications between them between 2010 and 2029?"; "Who has the most joint publications between them between 1996 and 2009?" ("between" kept out on purpose by rag).
- R18-3 (R4-2), answered as the ranking: "Who are the top 10 by their publication count between 2010 and 2029?"; "Who are the top 5 ranked by their publication count between 1996 and 2009?"
- R18-4 (R4-2 boundary), abstain with the person reason: "Who are their coauthors with the most papers between 1996 and 2009?"; "Who among their coauthors wrote the most papers between 1996 and 2009?"
- R18-5 (R4-3 self-check): "Who has more distinct coauthors between 2010 and 2029, Smith or Taylor?" is a ranking plan naming nobody that abstains with the identity/alternatives reason; the test asserts the refusal check rejects it on its reason, so the new reason check can fail. (Its printed `withProblems=1` is the intended rejection.)

COMMANDS RUN: 1. `adversarial/testOnly …P9Repair18Spec …P9Repair14Spec …P9Repair16Spec …P9Repair06Spec` EXIT=0, 20/20 (targeted-1.log). 2. R18 and R14 after adding R18-5: EXIT=0, 9/9 (targeted-2.log). 3. `adversarial/Test/scalafmtCheck` EXIT=1 ("2 files must be formatted": P9Repair18Spec, P9Repair14Spec). 4. `adversarial/Test/scalafmtOnly <scratch copies>` on copies in the session scratchpad EXIT=0; diff (comment wrapping only) applied by hand with Edit. 5. `adversarial/Test/scalafmtCheck` + `testOnly …P9Repair18Spec` EXIT=0, 5/5. 6. `{ date -u; sbt -batch check; echo SBT_CHECK_EXIT=$?; } > sbt-check.log.tmp; mv … sbt-check.log` SBT_CHECK_EXIT=0. 7. `shasum -a 256` for SHA256SUMS; `-c` 0 non-OK. 8. Read-only grep, sed, ls, pgrep, wait loops (one zsh `echo ====` failed harmlessly).

TEST RESULTS (2232 lines, 0 `==> X`):
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 260, Failed 0, Errors 0, Passed 260
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 1170, Failed 0, Errors 0, Passed 1170
[success] Total time: 906 s (0:15:06.0), completed Nov 15, 2026, 2:33:43 AM
...
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total 0.158s
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
[success] Total time: 1 s, completed Nov 15, 2026, 2:33:44 AM
...
[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
SBT_CHECK_EXIT=0
```
Adversarial 1165 → 1170 (+5); rag 260. Counters: R06-0 rules=16; R18-1 cases=9 whoWhich=6 abstained=9 personReason=9 rankingPlans=9 windowWideRanking=0 rankedInSummary=0 stated=0 synthesisCalls=0 unreadNote=0 withProblems=0; R18-2 cases=5 abstained=0 windowWideRanking=5 rankedInSummary=5 stated=55 synthesisCalls=5 unreadNote=1 withProblems=0; R18-3 cases=2 abstained=0 windowWideRanking=2 rankedInSummary=2 stated=17 synthesisCalls=2 withProblems=0; R18-4 cases=2 abstained=2 personReason=2 withProblems=0; R18-5 withProblems=1 (intended); R14-1 9/9 personReason=9 withProblems=0; R14-4 2/2 personReason=2 withProblems=0; R16-1 6/6 personReason=6 withProblems=0; R16-2 answered=6 withProblems=0; R14-2 (plantedReached=2) and R14-3 (answered=2) unchanged. Benchmark: 46 items, 44 pass, 2 fail (BQ-13, BQ-33); graph 44/46 (95.7%); answer 44/46; semantic (separate) mean recall 0.739 over 23; same as repairs 16 and 17.

VALIDATION RESULTS: `adversarial/Test/scalafmtCheck` passes (also inside the full check); edited test sources mtime ≤ 08:18:18Z, before the gate start 08:18:33Z; marker 02:33:44 local equals the log end; SHA256SUMS 0 non-OK (sbt-check.log `d973c3f7…`, benchmark-results-v1.jsonl `d147f01f…`, SHA256SUMS `7d3c07bc…`); every printed result carries a P9 PROVENANCE line (run=p9-repair-18, Phase 7 sample run and snapshot, input fixture, rag-workflow/9, model ID, 16 rules, output path, counters).

ASSUMPTIONS: 1. Failing-before evidence for R4-1 and R4-2 is rag's `rag-repair17spec-before.log` and `-before-2.log` (Failed 7 of 9); its own wordings were written after rag's fix (the `/7` source is untracked and unavailable); their `/7` outcome is stated by code reading in each case label. 2. "between them" is a control (rag kept "between" out on purpose). 3. The R18 scope-wording check follows rag's R4-4 design (`asksForResearchers`), beyond the work order; every case passes. 4. Formatting scratch copies with `scalafmtOnly` and applying the diff with Edit meets "Write/Edit only" (as rag in repair 17).

RISKS: observation: R18-2's "Who wrote the most papers with their coauthors between 1996 and 2009?" is answered correctly but carries the unread-words note ("Some words of the question were not read by the planner and match no researcher name; …"); accurate (no filter taken), not asserted either way (as R16-2); triggering word not determined. The scalafmt PostToolUse hook did not reformat two edited files (caught by the check; fixed as in command 4); scratch-copy formatting written through Bash outside the repo (known gap 1A); repo files changed only with Edit. The Stop hook blocked twice during the check ("BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. … Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run."); marker untouched; the check recorded the gate. Fakes and the local model only.

MANUAL ACTION REQUIRED: none beyond routing (orchestrator copies outputs: done).
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: docs pass 7, code-reviewer round 5, human Phase 9 gate.
