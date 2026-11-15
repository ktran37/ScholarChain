# P9-WO-03 documentation-engineer update pass 6 (final) report

Saved by the orchestrator from the agent's final report (2026-11-15).

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P9-WO-03 update pass 6 (final): `docs/runtime-agents.md` from pass 5 to the final state: repair 16 gate run of record, repair 14 previous passing run, repair 15 `/7` and `/8` rule, the human's "Extend the rule" decision, version tables and sections 1.1, 7.4, 8.2, 11, 16, 17, 18; replay and link check with check Y's RunTag line and adversarial reads restored. Prose only, no sbt, Write/Edit only.

FILES CREATED: none
FILES MODIFIED: `docs/runtime-agents.md` (3227 → 3797 lines; sha256 `85b7a786c7a17cab257a5eabade929beeaf91fdd4950d78c4f740b21ba3f7b0a`):
- Header and "Words used": pass 6; state is repair 15 code plus repair 16 tests; repairs 01-16 named; R14-*/R16-* defined; counters cite [v16] by default.
- Evidence table: rows for pass 5, repair 14, the decision after repair 14, repair 15, repair 16.
- 1.1: repair 16 run of record (start 06:39:35Z; `SBT_CHECK_EXIT=0` l.2185; rag 251 l.2166, 23 suites; adversarial 1165 l.2169; meta-build `VersionLedgerSpec` 93 l.2177 in a separate sbt start l.2172; "Recorded passing gate" l.2184; 60 provenance lines `run=p9-repair-16`); what repair 16 changed, targeted logs, file times, checksums; repair 15's full check (`SBT_CHECK_EXIT=1`, only R06-0 l.2000, 1162/1163); repair 14 previous passing run (rag 244, adversarial 1163); check AD: every v12 provenance line unchanged in v16 except G5e2 (gained R3-3 counters) and R02-9 (63 → 65); v16 adds R14 and R16 lines; run table and rag totals updated.
- 1.2, 4, 6.3, 8.2 rule 10: `rag-workflow/8`, `rag-question-coverage/7` (from code constants); workflow lines 357-369 and `personReason(refs, probing.global)` cited.
- 2: decision table after repair 14 and routing, quoted.
- 7.4 `/7` paragraph: R14-4 gap; one rule for every ranking plan; who/whom antecedent of they/their; own-phrase exception with closed sets Interrogatives, Copulas, Partitives, ClauseBoundaries; singular pronouns; slots; what stays unchanged; who/which reason wording; two reworded rag controls; over-refusal controls (rag-engineer's nine, test-engineer's six in R16-2); 13 abstain cases; failing-before evidence (7 tests, 4 failed); R14-4 asserted; R16-1 and R16-2 counters. `/7` residuals with consequences: "…what are his topics?" abstains (pinned by a unit test); "Which one has … their" abstains (code reading); "Who are the coauthors with the most papers, and what are their topics?" answered (code reading, no test); the in-process gaps note. Also R14-1..R14-3 and the repair 16 reason-wording observation.
- 11: R3-3 and R3-4 done in repair 14 (quoted), "removedReasonProblems=0 plantedReasonsCaught=4/4" at l.1888/1890.
- About 45 `[v12]` line citations in sections 5-18 remapped to [v16] lines with the same content.
- 15.2, 16: added D17 (repair 16 report saved during the pass; resolved), D18 (hook blocks in repairs 14 and 16, quoted), D19, D20, D21; D6 and D9 updated.
- 17: rows for repairs 14, 15, 16; totals table; gate benchmark line (44/46, graph 44/46, answer 44/46, semantic 23 scored, mean recall 0.739); suites of the run of record.
- 18: rewritten to list only open items with current state (closed and removed: R3-3, R3-4, R14-4, round 3 condition 5, D17, the pending run); row for the `/7` residuals and the wording variant; 18.4 rows for pass 5 and repairs 14-16; section 19 updated.
- 20: checks A-H, J-N, Q, T, X, Y, AA, AB extended to repairs 14-16; N and AA read v16; new checks AD and AE; check Y RunTag line, check G adversarial file times and check T DEFECT-name grep restored; 10 new link definitions.

COMMANDS RUN (read-only, exit 0 unless noted): ls, ls -lT, head, tail, sed -n, grep, awk, find -newermt, wc, cut, cmp, diff; `shasum -a 256 -c` on the 14, 15, 16 and 16/work sums and once on `tests/adversarial/target/p9-repair-16/SHA256SUMS` (15/15 OK); `python3 -I -c` reads (benchmark field diff, line mapping, link check); `git status --porcelain -- docs README.md`; one shell loop ran `cmp` without a matching echo (expected); Write to the scratchpad BLOCKED (RISKS), not retried. Doc edited only with Edit; no heredoc, no `sed -i`, no file redirection. Section 20 comparison run three times; final REPLAY-MATCH.

TEST RESULTS: not run. Cited [v16]: `[info] Passed: Total 251` (l.2166), `[info] Passed: Total 1165` (l.2169), `[info] Passed: Total 93` (l.2177), `[info] Recorded passing gate` (l.2184), `SBT_CHECK_EXIT=0` (l.2185); 0 `[error]`, 0 `[warn]`, 0 `==> X`.

VALIDATION RESULTS: replay REPLAY-MATCH (31 checks, 506 expected lines); link check 176 reference definitions, 0 missing targets, 0 unused, 3 inline links, 0 missing (bracketed non-links are code or log text: `[error]`, `[warn]`, `[vNN]`, `[4]`, `G5e2[0]`, `[1]`, `[are]`, `[AUTHORED]`, `[marker]`; two paragraph lines rewrapped so none starts with `[label]:`); checksums p9-repair-14 40/40 (both files), p9-repair-15 8/8 (both, equal), p9-repair-16 38/38, work 3/3; report hashes equal replayed ones (`54a83c83…`, `c1c19670…`, `e4cb7eb9…`, `c0409326…`); nothing under rag, prompts or tests/adversarial newer than repair 16's start; `RagLimits` unchanged.

ASSUMPTIONS: 1. Local time UTC-6. 2. `/6` residual consequences and the `/7` "Which one has … their" and "Who are the coauthors with the most papers …" cases by code reading only, labelled. 3. A `[v12]` counter cited at a remapped [v16] line is the same counter (check AD). 4. "Closed" in section 18 means reported fixed with a passing test; round 4 review pending for all of it.

RISKS: hook block, verbatim: "PreToolUse:Write hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: documentation-engineer may not write /private/tmp/claude-501/-Users-ktran--claude-spares-spare-q9Qd15/7513af1c-5d04-4965-8a55-b436e9f9e7d0/scratchpad/s20.sh (outside its owned territory) Why: One artifact class has exactly one owning agent; documentation-engineer owns only: ^(README\.md|docs/(?!(?i:agents\.md$|agent-runs/|incidents/))|reports/final/) Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it." Not retried in any form; replay commands written only into the owned doc. Discrepancies: repair 14 `SHA256SUMS` and `.orchestrator` differ in line order only (equal sorted); [rep14] cites `CollaborationWorkflow.scala:605`, now l.619 (D19); pass 5's check X read only one of two targeted logs because `strip` takes only its first argument (D21, fixed); repair 16 observation ("Who is her most prolific coauthor …" abstains with the `/6` reason wording); its first listing missed the repair 16 report (saved 00:56:42 local), then read and checked, no disagreement. Checks Y and H read the `verification/` listing; a later orchestrator addition changes their output.

MANUAL ACTION REQUIRED (human at the gate): accept or route the `/6` and `/7` person-reference residuals and the reason-wording variant (18.2); record the echo acceptance and G5e option (a) or (b) in `human-gate.md`; decide the other 18.2 items and the 12 spot-check labels; name an owner for Phase 8 finding 5.
BLOCKED-ON OWNER: none (optional: test-engineer, seven test names still containing "DEFECT").
BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer round 4 (repairs 13-16, passes 5 and 6), human Phase 9 gate.
