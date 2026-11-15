# Phase 9 repair 16, test-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-15). Orchestrator check: `tests/adversarial/target/p9-repair-16/sbt-check.log` (copied with `SHA256SUMS.orchestrator` to `../verification/p9-repair-16/`; working logs in `../verification/p9-repair-16/work/`) starts `p9-repair-16 sbt -batch check started 2026-11-15T06:39:35Z`, ends `SBT_CHECK_EXIT=0`; no `==> X`; rag 251/251, adversarial 1165/1165, meta-build `VersionLedgerSpec` 93/93 (services has no tests); "Recorded passing gate" once. **This is the Phase 9 gate run of record** (it supersedes repair 14).

STATUS: DONE
OWNER: test-engineer
WORK ORDER: Phase 9 repair 16: R06-0 pin and RunTag to repair 15's versions; R14-4 becomes an asserting abstention test plus its own who/which person-reference cases; its own over-refusal controls; one full `sbt check`.

Summary: full `sbt check` exit 0; adversarial 1165/1165; R14-4 asserts and passes; 6 abstention cases and 6 controls pass; no defect found.

FILES CREATED: `runtime/P9Repair16Spec.scala` (R16-1, R16-2); `tests/adversarial/target/p9-repair-16/` (sbt-check.log, benchmark-results-v1.jsonl, r14-1..r14-4 and r16-1, r16-2 jsonl, SHA256SUMS, regenerated spec outputs); `tests/adversarial/target/p9-repair-16-work/targeted-1/2/3.log`.

FILES MODIFIED:
- `runtime/P9Repair06Spec.scala`: R06-0 `"rag-question-coverage/6"`→`"/7"`, `"rag-workflow/7"`→`"/8"`, RunTag assertion `"p9-repair-14"`→`"p9-repair-16"`; title names rag repair 15 / repair 16; other 14 entries and model ID unchanged.
- `runtime/P9Kit.scala`: `RunTag` `"p9-repair-14"`→`"p9-repair-16"`; `Rules` scaladoc names `/7` and `/8` (`Rules` reads `RagVersions`).
- `runtime/P9Repair14Spec.scala`: R14-4 now asserts the refusal invariant (`refusalProblems`) on both of the human's questions: ranking plan naming nobody; abstains; no window-wide ranking in the bundle; no "Ranked by"; 0 stated claims; 0 SYNTHESIZE_ANSWER calls; no unread-words note; only allowlisted templates.
- No production, build, `docs/**` or constitutional edits; edits with Write/Edit; `adversarial/Test/scalafmt` reformatted; logs written by shell redirect under `tests/adversarial/target/` (as in repair 14).

COMMANDS RUN: read-only cat, grep, sed, pgrep, ls, git diff --stat, git status (exit 0; one `ls` exit 1 before the directory existed); `adversarial/Test/scalafmt` + `testOnly P9Repair16Spec P9Repair14Spec P9Repair06Spec` → targeted-1.log EXIT=1 ("Failed: Total 16, Failed 2, Passed 14"; both its own first-draft wordings); exploration → targeted-2.log EXIT=1 (temporary probe wordings); `adversarial/Test/scalafmt adversarial/Test/scalafmtCheck` + `testOnly P9Repair16Spec P9Repair14Spec P9Repair06Spec` → targeted-3.log EXIT=0, 16/16; `sbt -batch check` SBT_CHECK_EXIT=0 (started 2026-11-15T06:39:35Z, after its last edit); python3 -I benchmark comparisons; `shasum -a 256` and `-c SHA256SUMS` (0 not OK); wait loops on the log; one read-only extraction blocked (RISKS), re-run without the marker path.

TEST RESULTS:
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 251, Failed 0, Errors 0, Passed 251
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 1165, Failed 0, Errors 0, Passed 1165
[success] Total time: 865 s (0:14:25.0), completed Nov 15, 2026, 12:54:04 AM
...
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total 0.153s
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
[success] Total time: 1 s, completed Nov 15, 2026, 12:54:05 AM
...
[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
SBT_CHECK_EXIT=0
```
0 `==> X`; adversarial 1163 → 1165 (R16-1, R16-2; R14-4 stays one test, now asserting); rag 251/251.

Counters: R06-0 rules=16, passes. R14-4 cases=2 abstained=2 answered=0 windowWideRanking=0 rankedInSummary=0 stated=0 synthesisCalls=0 unreadNote=0 withProblems=0 (failing before: repair 14 gate log `cases=2 answered=2 windowWideRanking=2`). R16-1 cases=6 abstained=6 rankingPlans=6 personReason=6 windowWideRanking=0 rankedInSummary=0 stated=0 synthesisCalls=0 unreadNote=0 withProblems=0: "Which of them has the most publications between 2010 and 2029?"; "Which researchers among his coauthors have the most publications between 1996 and 2009?"; "Who is her most prolific coauthor between 2010 and 2029?"; "Which researchers who worked with him have the most publications between 1996 and 2009?"; "Which researchers collaborated with her and have the most distinct coauthors between 2010 and 2029?"; "Who among the collaborators of Quillfeather has the most distinct coauthors between 1996 and 2009?". R16-2 cases=6 answered=6 windowWideRanking=6 rankedInSummary=6 stated=66 synthesisCalls=6 withProblems=0 (each: no abstention, window-wide ranking, "Ranked by", ≥1 stated claim, exactly 1 synthesis call, allowlisted templates): "Which researchers have the most distinct coauthors between 1996 and 2009, and what are their names?"; "Which authors published the most papers between 2010 and 2029 and who are their coauthors?"; "Who wrote the most publications between 1996 and 2009 and what are their coauthor counts?"; "Who has the most publications between 1996 and 2009 and what are their research areas?" (plan also holds SEMANTIC_EXPLANATION); "Who are the most prolific authors between 2010 and 2029 and how many papers did they write?"; "Which scientist has the most distinct coauthors between 1996 and 2009, and what is his publication count?". Unchanged: R14-1 (9/9 abstained, withProblems=0), R14-2 (abstained=2, plantedReached=2, windowWideRanking=0, unreadNoteFalse=0), R14-3 (answered=2, windowWideRanking=2, rankedInSummary=2).

Benchmark (`benchmark-queries-v1`): 46 items, 44 pass, 2 fail; graph 44/46 (95.7%); answer 44/46; semantic (separate) 23 scored, mean recall 0.739 (bridge 3 scored 1.0; coauthor-breadth 1, 1.0; communities 2, 0.75; components 2, 1.0; direct-collaboration 4, 0.75; evidence 1, 1.0; max-team-size 2, 1.0; shortest-path 3, 1.0; temporal-change 2, 0.25; topics 3, 0.0). Failures BQ-13 (planner: no allowlisted operation), BQ-33 ('Cadence Design Systems' NOT_FOUND), both `knownFailure: true`. Results sha256 `c0409326b48c91cfbd08ff695e78f51015c2bd6c72e160cecb39734530f6cb09` (byte-identical to repair 15's run); vs `verification/p9-repair-14/benchmark-results-v1.jsonl` (`6c5b0a56…`) only header `system`, `rules` and `observed.answerHash` (46 items) differ.

VALIDATION RESULTS: `adversarial/Test/scalafmtCheck` passed (targeted-3 EXIT=0; full check format step passed); `shasum -a 256 -c` every line OK (sbt-check.log, benchmark results, r14-*/r16-* jsonl, three targeted logs, four spec sources; sbt-check.log `e4cb7eb9c5a45685bbfcd06582a5c06bb9cc5723ef6404a99086badcd1c9e509`; P9Repair16Spec.scala `6ff6b70e…`); provenance on every printed line (Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137`, snapshot-2026-11-05; input `modules/rag/src/test/resources/fixtures/p7-wo-02b`; `rag-workflow/8`; model `local.scholarchain-deterministic-lm-v2+local-planner-rules/3+local-synthesis-rules/4`; 16 rules; output `tests/adversarial/target/p9-repair-16`).

ASSUMPTIONS: 1. "No stated claims" = no VERIFIED or PARTIALLY_SUPPORTED claim (`P9Kit.stated`); R14-4 and R16-1 also require a ranking plan naming nobody. 2. Controls may carry existing common-word or unread-word notes (controls 1, 3, 5 do). 3. Three first-draft wordings replaced because they never reach the person rule (recorded in scaladoc and targeted-2.log, not asserted): "Which researchers worked with him the most between 1996 and 2009?" (planner, no allowlisted operation); "Who has the highest number of publications between 1996 and 2009?" (planner, no allowlisted operation, even without a pronoun); "Who has the highest number of publications between 1996 and 2009 and what are their research areas?" (plan SEMANTIC_EXPLANATION only; abstains for no semantic context): planner coverage, not DEFECT tests. 4. Every question differs from rag's `Repair15Spec`, its unit list and `P9Repair14Spec`.

RISKS:
- Guard block on a read-only extraction command containing `stat -f "%Sm" .claude/.last-test-run`, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: writing the test marker .claude/.last-test-run directly / Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook. / Instead: Run `sbt check` and let the PostToolUse hook record it." Path dropped; not retried in any form; marker never touched (recorded by the hook).
- Stop hook blocked twice during the check (verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. … Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run."); the check has since passed.
- Observation: for "Who is her most prolific coauthor …" the plan is RESEARCHER_RANKING+SEMANTIC_EXPLANATION, so `Probing.global` is false and the abstention uses the `/6` wording "it is not a who/which question over all researchers" instead of the who/which wording; correct abstention, other reason-text variant.
- Leftover watcher shell processes from earlier sessions (tail -f, log waiters) were present; none a JVM; no other sbt during its runs.
- Fakes and the local model only.

MANUAL ACTION REQUIRED: orchestrator copies outputs and work logs (done); the human may decide whether the reason-wording variant matters.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer round 4, human Phase 9 gate.
