# P9-WO-03 documentation-engineer update pass 4 report

Saved by the orchestrator from the agent's final report (2026-11-15).

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P9-WO-03 update pass 4: `docs/runtime-agents.md` from pass 3 to the final state from recorded evidence (review round 2 N1-N6, human N1 and N2 decisions, repair 11 and the G5e routing, repair 12, code, orchestrator evidence fixes); gate run of record, run history, versions, coverage, gap-note order, the G5e change, sections 16-18; replay; link check. Prose only, no sbt.

FILES CREATED: none
FILES MODIFIED: `docs/runtime-agents.md` (2509 → 2819 lines):
- Header and section 1: PASS 4; evidence rows [pass3], [review2], [rep11], [rep12], [v11], [v12]; repair 10 relabelled "previous passing full check".
- 1.1: gate run of record repair 12 (start 04:08:32Z line 1; `SBT_CHECK_EXIT=0` line 2096; rag 235 line 2079; adversarial 1159 line 2080; services 93 line 2088; "Recorded passing gate" once line 2095; 0 `[error]`, 0 `[warn]`, 0 `==> X`; 54 provenance lines `run=p9-repair-12`). Repair 11 described (`SBT_CHECK_EXIT=1` line 2111; only G5e `None.get` line 1816 and R06-0 line 1928). Targeted, scalafmt and temporary-probe runs recorded. Run history 13 rows. Counters cited from [v12]; check Z: equal to [v10] except G1b (33 → 54), R02-9 (62 → 63 files) and five new lines.
- Versions (check Q): `rag-workflow/6`, `rag-question-coverage/5`; others unchanged; audit list 17 values, 19 when the local model answered.
- 7.4 `/5` block: N1 lookups (adjacent vocabulary words, joined lookups when the bound has room, capitalised non-sentence-initial vocabulary words); N2 (global who/which definition, exact abstention reason); residuals ("field" alone, "he, kaiming", sentence-initial surname) and costs; failing-before evidence; R12-1, R12-2; N4.
- 8.2 abstention rule 8 (N2); later rules renumbered; section 14 reference updated.
- 12.7 summary gap-note order (lead notes, others, per-word notes; at most `MaxSummaryGaps` = 8; "K more notes are not shown."); section 14 bounds table updated.
- Section 11: the G5e change (old test, why it broke, option (a), new G5e, new G5e2, the fail-closed route, the rejected-number observation).
- Section 16: D9, D12 resolved; D10 to Resolved; D8 partly resolved (open: `LanguageModel.scala:15`, `LocalLanguageModel.scala:27` name `rag-synthesis-input-v2`; word-list headers; 7 test names with "DEFECT"); new D13 (repair 11 rewording after a hook block); new D14 (repair 12 log has no finish-time line).
- Section 17: rows for repairs 10, 11, 12; repair 12 results `f6d94074…`: 44/46, graph 44/46, semantic mean recall 0.739 over 23; per item and per category equal to repair 03 (check M).
- Section 18: removed as closed: repair 09 vocabulary gap, D9, D12, review finding 10; kept all listed items plus the G5e2 observation; a separate small table for items still open but not listed (severity grades, deprecated `retrieve`, smaller limits, D8 remainder, D11, D13, D14); 18.4 "Reviewed" column (repairs 11, 12, N5 and this document "not yet (round 3)").
- Section 20: replay regenerated, 27 checks (A-Z, AA).

COMMANDS RUN: read-only cat, head, tail, sed -n, grep, awk, ls -lT, find -newermt, wc, diff, cmp (exit 0; one compound with `======` exited 1 in zsh, the read itself succeeded); `shasum -a 256 -c` on every `SHA256SUMS` and `SHA256SUMS.orchestrator` in `verification/` (exit 0); python3 -I reads of results (exit 0); `git status --porcelain -- docs/runtime-agents.md docs/embeddings.md README.md` (exit 0); nine python3 -I heredoc rewrites of its own doc, each requiring exact single matches (exit 0); one `sed -i ''` on its doc (exit 0); section 20 comparison REPLAY-MATCH twice (second after the final edit); link check (exit 0); one command blocked (RISKS).

TEST RESULTS: not run (prose only). Cited repair 12 log lines 2079 (rag 235), 2080 (adversarial 1159), 2088 (services 93), 2095 ("Recorded passing gate"), 2096 (`SBT_CHECK_EXIT=0`).

VALIDATION RESULTS: replay 27/27 REPLAY-MATCH; link check 147 reference definitions, 0 missing targets, 0 unused, 3 inline links, 0 missing ("[vNN]" placeholder and "[are]" editorial insert are not links, both from pass 3); checksums: `p9-repair-04/SHA256SUMS` 12/14 (known two-path quirk), `.orchestrator` 16/16; `p9-repair-07` 5/5; 06/08/10 `.orchestrator` 24/24, 30/30, 31/31; `p9-repair-11` 8/8 (both files); `p9-repair-12` 38/38 (both files equal); repair 12 verification sums equal `target/p9-repair-12/SHA256SUMS`; log and results sha256 match the repair 12 report; file times (check G): no rag, prompt or adversarial test file newer than repair 12's start (22:08:32 local); no rag or prompt file newer than repair 11's start (21:42:53 local); RagLimits defaults and ranges unchanged.

ASSUMPTIONS: 1. The repair 12 report (saved 22:25:12 local) is cited as [rep12]; statements from logs and tests agree. 2. Counters cited from [v12]. 3. Items still open but not on the list are kept in a separate small table. 4. Local time UTC-6. 5. The comparison of repair 12's sums with `tests/adversarial/target/` was made once, not in the replay block.

RISKS: hook block, verbatim (read-only log tails combined with `ls -lT` of the marker plus `2>&1`): "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: writing the test marker .claude/.last-test-run directly Why: The marker is written only by verify-tests-ran.sh after a successful sbt check; forging it defeats the Stop hook. Instead: Run `sbt check` and let the PostToolUse hook record it." Not retried; marker read dropped; no marker-time claim for repair 12. Own-doc edits through Bash heredocs and one `sed -i`, inside its territory; nothing written elsewhere. The replay must be re-run if `verification/`, rag sources or adversarial tests change. Fakes and the local model only.

MANUAL ACTION REQUIRED (human at the gate): G5e option (a) vs (b); the rejected-number echo; letters-only text; "Smith and Taylor" in who/which questions; titles by work ID; over-abstention incl. N2 cost; remaining vocabulary-word residuals; script allowlist; P9-F07, F11, F13, F16; owner for Phase 8 finding 5; 12 spot-check labels; two word lists; D7 reconstructed record.

BLOCKED-ON OWNER: none required. Optional: rag-engineer D8 remainder (two `rag-synthesis-input-v2` comments); test-engineer seven test names still carrying "DEFECT".
BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer round 3, human Phase 9 gate.

## Orchestrator notes
- The human decided the rejected-number echo after this pass was written ("Accept, it's labelled", `run-status.md`, "Decisions after repair 12"). The doc still lists it as open. That is accurate as of the pass, and the human records the acceptance in `human-gate.md`.
- Marker time for repair 12 (taken by the orchestrator, read-only, earlier): the gate log contains "Recorded passing gate" once (line 2095).

## Orchestrator correction (review round 3 R3-2)
"services 93" in this report is the project meta-build `VersionLedgerSpec` (93 tests), not the services module; `modules/services` has no tests in Phase 9. The agent text above is kept as reported.
