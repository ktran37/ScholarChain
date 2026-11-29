# P17-LATE-01 to 03 code-reviewer, round 1 (assembled by the orchestrator, 2026-11-28)

Scope: uncommitted P17-LATE-01 (munitTimeout in five spark suites), P17-LATE-02 (dataset manifest line 1 and status), P17-LATE-03 (README D05) on `deduction-fixes` against `e021ac2`.

## Verdict: APPROVE WITH CONDITIONS

The three changes stay inside their owners' paths and are correct in substance. Conditions before commit: C1 `sbt check` passes with real totals pasted (`../verification/p17-late/sbt-check.log`); C2 fix finding 1; C3 fix finding 2.

## Findings

1. MEDIUM. `datasets/dataset-manifest.yaml:20` says "status line rewritten on 2026-11-28 under work order P17-LATE-02; nothing else changed" and item (4) "Apart from this status line the file is unchanged since commit 5f9c399". Both are false: line 1 (the header comment, round 2) also changed. Fix (dataset-engineer): name line 1 in both places.
2. MEDIUM. The timeout comments (`RepairR2Spec.scala:15-19`, `CourseCloudConfigSpec.scala:20-21`, `RepairP11R09Spec.scala:22-23`, `RepairR8Spec.scala:15-16`, `RepairR11Spec.scala:12-13`) cite 13.8, 11.0, 10.9, 10.6 and 10.4 s "measured (P17-LATE-01 testOnly)" from the before-change run, whose per-test times exist only in the report prose; the JUnit XML was overwritten by the after-change run (RepairR2Spec F3 13.018 s, RepairR8Spec 9.722 s). RepairR8Spec qualifies under the "about a third of 30 s" rule only on the unsaved run. Fix: save per-test durations under `docs/agent-runs/phase-17/verification/p17-late/` or cite saved figures. The 300 s value itself is justified (sibling convention `RepairR3Spec.scala:18`; about 4 times the 75.774 s failure at `03-sbt-clean-check-attempt-1.log:1834`); the change is test configuration only.
3. LOW. Manifest status item (3) says the Experiment A target of 10500 was "approved by the human in chat only"; human-written records accept it afterwards (`docs/agent-runs/phase-15/human-gate-stage-p15-a.md`, "DBLP prefix for Experiment A (~10,500 works)", signed 2026-11-21; `docs/agent-runs/phase-15/human-gate.md:8` "A has about 10,500 works", and line 60 accepts "dataset skew"). Errs toward less approval, but not exact; README D05 repeats it. Suggested: "decided in chat on 2026-11-20; no record before the decision; later accepted by the stage record and the Phase 15 gate".
4. LOW. Item (3) omits one chat-only decision: `bias_decision` at manifest line 289 ("Yes, keep them", 2026-11-20, "No human-written gate record of this decision is cited"). README D05 "one gap" is incomplete for the same reason.
5. LOW. Item (1): `phase-03/human-gate.md:6-10` was written by Codex under delegation and "does not assert a personal signature or personal verification"; the record's accepted-commit line (152) lists `a7c24ad` and `6e6a5d3` (only `6e6a5d3` cited; acceptable but partial). Item (3) "inside the commit accepted by ... 294d968" is loose: coverage comes from the gate's scope (P15-WO-01 to WO-58), not the commit's contents.
6. LOW. Process records: P17-LATE-03 has no work-order file (recorded in its report); the round-2 line 1 authorization is recorded only in the P17-LATE-02 report; the README D05 link targets an untracked report (stage together).
7. INFO. Attempt 1 slowed AnalyticsFixturesSpec about 8 times (184.9 s against about 22.8 s; `attempt-1.log:1841`); at that factor its 4.956 s per-test maximum would pass 30 s. Correctly left unchanged under the work order's threshold.

Confirmed: the Phase 05 manifest changes in `37bf476` and the quotes from `phase-05/human-gate.md` and `human-gate-data-expansion.md`; `human-gate-expanded-manifest.md` covers the review-queue manifest only; the history 6e6a5d3, 37bf476, 5f9c399 (`git diff 5f9c399 --stat`: 2 insertions, 2 deletions); the phase-03 quotes (lines 28-32, 91-92, 144) verbatim; no approval overstated; ownership correct; no constitutional or `human-gate*` file touched; the status value is one double-quoted scalar.

Guard blocks on the reviewer's commands, verbatim: (a) "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain diff"; (b) "compound, substituting, redirecting, or escaping command for code-reviewer" (twice); (c) "command not on the code-reviewer read-only allowlist: git grep -n -i \"chat\" -- datasets/dataset-manifest.yaml"; (d) "command not on the code-reviewer read-only allowlist: grep -n -e \"RepairR2Spec\" ... 04-sbt-clean-check-attempt-2.log". Not worked around.

STATUS: DONE. OWNER: code-reviewer. FILES CREATED/MODIFIED: none. TEST RESULTS: not run (reviewer). NEXT GATE: `sbt check` pass, re-review of findings 1 and 2, the human's approval.

## Round 2 re-review (2026-11-28): APPROVE WITH CONDITIONS

All round-1 findings fixed. One condition left: C1, the final `sbt check` over the current tree (`../verification/p17-late/sbt-check-final.log`), because the five comments and manifest line 20 changed after the round-1 run.

- C1 round-1 code: passed (`sbt-check-round1.log:3213-3236`: nine module totals plus 127 meta-build tests = 4,998, all 0 failed; "[success] Total time: 1711 s ... completed Nov 28, 2026, 9:43:27 PM"; "Recorded passing gate").
- Finding 1 fixed: line 20 says "this status line and the line 1 header comment were rewritten ...; no other line changed"; item (4) names both; `git diff` shows only lines 1 and 20.
- Finding 2 / C3 fixed: every figure in the five comments matches the saved XML (RepairR2Spec F3 13.625 s, about 22 times; CourseCloudConfigSpec 10.341; RepairP11R09Spec 9.836, 9.562, 9.891; RepairR8Spec 9.935; RepairR11Spec 10.087, 9.585). The XML comes from the round-1 `sbt check` (`sun.java.command` "sbt-launch.jar check"; RepairR2Spec timestamp 2026-11-28T21:22:59), which already had the 300 s overrides. "Slowed tests 5 to 8 times" is consistent (75.8/13.6 about 5.6; AnalyticsFixturesSpec 184.9 s against about 22.8 s).
- Finding 3 fixed: the four decisions are "with no human-written record before the decision", and later records accept their results (`phase-15/human-gate-stage-p15-a.md` sha256 8fbededa..., about 10,500 works, signed 2026-11-21; `human-gate-stage-p15-b.md` sha256 2411bd77..., about 50,000 works; `phase-15/human-gate.md:8` and line 60); "No human-written record approves the Range request itself" agrees with manifest line 176.
- Finding 4 fixed: `bias_decision` listed; field references exist (manifest lines 176, 188, 189-191, 289).
- Finding 5 fixed: Codex delegation matches `phase-03/human-gate.md:6-10`; both accepted commits listed (line 152); Phase 15 coverage "through its scope".
- README D05 matches the manifest; still "partial".
- Finding 6 accepted as recorded.

New findings:
1. LOW. The saved JUnit XML recorded personal machine details (`hostname`, `user.name`, `user.home`, temp paths; the host name contains a first name). Precedent exists (commit 224d41b), but a Phase 17 log redacts the host name. The human decides whether to redact before commit. Orchestrator action: redacted before staging (see the note below).
2. LOW, not verified: the RepairR2Spec comment's "suite total 37.5 s (Phase 17 attempt 2)" comes from `p17-wo-09/04-sbt-clean-check-attempt-2.log`, not the saved XML (36.719 s); the reviewer's grep of that log was blocked. It does not affect the chosen value. Orchestrator check: `p17-wo-09/04-sbt-clean-check-attempt-2.log` has "RepairR2Spec: finished 37.535s" and "RepairR2Spec finished: 0 failed, 0 ignored, 8 total 37.541s", so the 37.5 s figure is correct.

Guard blocks on the reviewer's commands, verbatim: (a) "compound, substituting, redirecting, or escaping command for code-reviewer"; (b) "command not on the code-reviewer read-only allowlist: grep -h -o \"testcase.*time=.[0-9.]*\" .../TEST-org.scholarchain.spark.RepairR2Spec.xml"; (c) "command not on the code-reviewer read-only allowlist: tail -n 12 .../sbt-check-round1.log". Not worked around.

Orchestrator note (2026-11-28, after round 2): in the nine files under `../verification/p17-late/spark-test-reports/`, the `hostname` value, every `/Users/<name>` path prefix and the `user.name` value were replaced with `REDACTED-HOST`, `REDACTED-HOME` and `REDACTED-USER` (sed); a grep for the host and user strings then found 0 matches, every file still parses as XML, and every per-test maximum above is unchanged (re-read with ElementTree). No other byte was changed. Decision for the human: commit the redacted copies (default) or the originals (still in `modules/spark/target/test-reports/` until the next test run).
