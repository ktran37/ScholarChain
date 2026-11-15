# P9-WO-03 documentation-engineer update pass 8 (final) report

Saved by the orchestrator from the agent's final report (2026-11-15).

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P9-WO-03 update pass 8 (final): `docs/runtime-agents.md` from pass 7 to the final state: code review round 5 (R5-1..R5-4, R5-4 stale lines fixed), the human's "Fix R5-1", repair 19 (`rag-question-coverage/9`, `rag-workflow/10`), repair 20 as gate run of record; R20-1..R20-5 asserting and R20-6 observation; R5-2 closed; section 18 pruned; replay and link check. Prose only, no sbt, Write/Edit only.

FILES CREATED: none
FILES MODIFIED: `docs/runtime-agents.md` (4307 → 4911 lines; sha256 `2f70df2f31bae592e2945c246e3452b067eb9d0121dd4d96b6a6f90b4154fd55`; Edit only):
- Header and "Words used": pass 8; repair 20 run of record, repair 18 previous passing run; R5-1..R5-4, R20-1..R20-6 defined; counters cite [v20] (remap proven by check AG).
- Evidence table: rows for the repair 18 report and `work/`, pass 7, round 5, the decision after round 5, repair 19, repair 20.
- 1.1: repair 20 block (l.1 `2026-11-15T09:52:47Z`; `SBT_CHECK_EXIT=0` l.2284; rag 267 l.2262; adversarial 1176 l.2268; meta-build `VersionLedgerSpec` 93 l.2276 after a separate sbt start l.2271; "Recorded passing gate" once l.2283; 71 provenance lines `run=p9-repair-20`; marker 04:07:31); R5-2 (one shared `P9Kit.PersonRefusal`); R20-1..R20-5 assert, R20-5 the self-check, R20-6 observation; failing-before evidence, work logs, tree read, checksums (49/49, 5/5); repair 19 block (exit 1, R06-0 only l.2040; rag 267; 1169/1170); repair 18 demoted; R5-4 fixed; run table and rag totals updated.
- 1.2, 2, 4, 6.1, 6.3, 8.2: versions `/10`, `/9`; round 5 decision table ("Fix R5-1") and routing quoted; [wf] citations re-checked (call site 379-399, `Windows.choose` 402, `semanticOnly` 520-533, "Changes from `/9`" 140-149, N2 sentence 647).
- 7.4: `/9` paragraph (R5-1 gap, scenarios A and B; `ownPhrase` = `direct || partitive || copularOf`; `ClauseBoundaries` restored; new `Modals`, `PhraseVerbs`; direction of change; R5-3; rag's 7 tests and failing-before logs (Failed 4 of 7, then 5 of 7); R20-1..R20-6 with [v20] counters; four `/9` residuals with consequences); `/8` "coauthors of their coauthors" residual closed (pinned by rag's unit test); updates to existing paragraphs (R18-2 `unreadNote` 1→0; two R16-2 notes removed; one R14-2 reason changed; `/7` text notes `ClauseBoundaries` restored).
- 3-17: 68 [v18] citations moved to [v20], each checked by normalised content (check AG 68/68).
- 15.1, 15.2, 16: closures R4-1..R4-5 (round 5), R5-1, R5-2, R5-3 (not yet re-reviewed); D6, D14, D19 (N2 l.647), D26 updated; D22 resolved; round 5 verdict in D24; new D27 (formatter on scratchpad copies in repairs 18-20), D28 (Stop hook blocks in repairs 18, 20, quoted), D29 (`EXIT=0` line in `SHA256SUMS.rag-engineer`), D30 (R5-4 corrected).
- 17: rows for repairs 19, 20; gate benchmark 44/46, graph 44/46 (95.7%, l.1845), semantic mean recall 0.739 over 23 (separate); BQ-13 l.1861, BQ-33 l.1862; 20 differs from 18 in answerHash, rules, system only; `P9Repair20Spec` 6 added to 17.6.
- 18: removed as closed: round 5; R4-1..R4-5; round 5 conditions 1 (R5-1), 3 (R5-2, R5-3, R5-4), 4; the `/8` "coauthors of their coauthors" residual; D22. Still open: G5e (a) or (b); echo acceptance record; 18.1 findings and Phase 8 finding 5 owner; policy items; `/6`, `/7`, `/8` residuals (`/8` row trimmed); 12 spot-check labels. New "`/9` residuals" row: verb outside `PhraseVerbs`, copular "of" in a relative clause, a token ending in "." (code reading), and the R20-6 population-noun case ("Who among the members of their group …", "Who among the scientists of their team …" answered, [v20] l.2086-2088). 18.4 rows for repair 19, 20, pass 8, round 5 review column; round 6 next.
- 19: `/9` covered. 20: checks A-H, J-N, Q, T, X, Y, AB include repairs 19, 20 and repair 18 `work/`; N, AA moved to [v20]; T covers `/10`, `/9`, restored `ClauseBoundaries` (2), N2 l.647; new check AG (18 vs 19, 18 vs 20, versions, line-map proof). Links: 24 new definitions; 7 unused replaced.

COMMANDS RUN: read-only cat, grep, sed -n, awk, head, tail, ls, ls -lT, ls -lTd, find -newermt, cut, wc, cmp, diff, `shasum -a 256` / `-c` on verification checksum files (exit 0; one grep malformed-pattern error and one python3 header parse on truncated input, both harmless); `ls -lT .claude/.last-test-run` once (04:07:31); `python3 -I -c` read-only (v18→v20 map, provenance diffs, link check ×3); replay four times (run 1 exit 1 expected additions; run 2 exit 1, one line-order difference in check D, fixed; run 3 REPLAY-MATCH; run 4 after final edits REPLAY-MATCH); one combined replay + link check + `git status --porcelain -- docs/agents.md docs/agent-runs README.md CLAUDE.md .claude` BLOCKED (RISKS); `git status` part not retried; replay and link check run separately.

TEST RESULTS: not run. Cited `verification/p9-repair-20/sbt-check.log`: `[info] Passed: Total 267 …` (l.2262); `[info] Passed: Total 1176 …` (l.2268); `Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total` (l.2275); `[info] Passed: Total 93 …` (l.2276); `[info] Recorded passing gate: …/.claude/.last-test-run` (l.2283); `SBT_CHECK_EXIT=0` (l.2284); 0 `[error]`, 0 `[warn]`, 0 `==> X`.

VALIDATION RESULTS: replay REPLAY-MATCH (33 checks, 759 expected lines); link check 221 reference definitions, 0 duplicate, 0 unused, 0 missing targets, 3 inline links resolve (only undefined bracket the pre-existing editorial "[are]"); remap 68/68 equal (check AG; only counter changes R18-2 `unreadNote` 1→0, R02-9 66→67, plus R20-1..R20-6); checksums p9-repair-20 49/49, `work/` 5/5, p9-repair-18 `work/` 4/4, p9-repair-19 orchestrator 14/14, rag-engineer file 14 of 15 (15th is `EXIT=0`, D29); report hashes `a2238191…`, `6d1f18b1…` and five work-log prefixes match; no rag, prompts or adversarial file newer than 03:52:47 local; `RagLimits` unchanged; N2 sentence byte-identical at `CollaborationWorkflow.scala:647`.

ASSUMPTIONS: 1. Local time UTC-6. 2. v18→v20 offsets (+21 below l.2060, +52 above) proven per cited line by check AG. 3. `/9` residual consequences by code reading (labelled), except the population-noun case shown only by R20-6 (not asserted). 4. R20-6 `withProblems=2` read from `counters(rs, refusalProblems)` as both questions answered. 5. "Closed" = reported fixed with a passing test or closed by review; repairs 19, 20 await round 6.

RISKS:
- Hook block, verbatim, not retried: "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need." Trigger: a read-only `git status --porcelain` naming those paths; no constitutional file changed or needed; those paths not re-checked by the agent.
- The agent reports that an instruction it attributes to an MCP server suggested using sed or heredocs for edits; it did not follow it (the work order forbids it).
- Discrepancies recorded: repair 19's report says "N2 reason at l.635", now l.647 (D19); rag-engineer's checksum file contains an `EXIT=0` line (D29); repair 19's RISKS lists three `/9` residuals, the code lists four (doc follows code); the `/8` "coauthors of their coauthors" closure is pinned only by rag's unit test (no end-to-end case logs that wording).
- Fakes and the local model only.

MANUAL ACTION REQUIRED (human at the gate, `human-gate.md`): echo acceptance; G5e (a) or (b); accept or route the `/6`, `/7`, `/8`, `/9` person-reference residuals incl. the R20-6 population-noun case and other 18.2 items; the 12 spot-check labels; an owner for Phase 8 finding 5.
BLOCKED-ON OWNER: none (optional: factory-engineer, the format-hook question (D27); test-engineer, renaming seven passing tests still containing "DEFECT").
BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer round 6, human Phase 9 gate.

## Orchestrator notes
- The orchestrator checked the constitutional paths that this pass could not (blocked): see the round 6 review and the orchestrator's `git status` there.
- The "MCP server instruction" the agent mentions is not something the orchestrator sent. Whatever its source, it was correctly ignored in favour of the work order.
