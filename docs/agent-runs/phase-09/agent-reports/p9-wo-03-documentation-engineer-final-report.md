# P9-WO-03 documentation-engineer final-pass report

Saved by the orchestrator from the agent's final report (2026-11-14).

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P9-WO-03 final pass. Bring `docs/runtime-agents.md` up to date from recorded evidence only (repairs 01-03, human decisions, Phase 9 logs, rag code and prompts); fill section 17 with the P9-WO-02 baseline and repair 03 numbers; list open items for the human gate. Prose only; no sbt; no edits to `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**`, `README.md`.

FILES CREATED: none

FILES MODIFIED: `docs/runtime-agents.md` (rewritten; 1685 lines, 20 sections; nothing else edited):
- Section 6, current versions, each checked against code; history table; states that only prompt files v1, v2 and semantic-context v1 are kept as bytes and sha256-pinned in `PromptFilesSpec`; earlier rule versions are retired names.
- Section 12.2 canonical-rendering rule (normalization, list parsing, 13 forms, value-state phrases from the cited fact); 12.4 the 7-step status order.
- Section 9.5 affiliation-year rule (inclusive edges; affiliations without years excluded with a gap note) and tie wording, check, tie note, cut note; evidence R02-6, R02-7, R02-8.
- Section 13 write order (bundle first; audit always written; failed bundle write in `storeFaults`; `auditStored` reports it; test "O4").
- Section 10 `retrieve` removal (WO-02, repair 01, R02-9).
- Section 16 D0-D2 resolved with evidence.
- Section 17 Benchmark results: baseline P9-WO-02 40/46, graph 40/46, answer 42/46, semantic 0.696 on 23, 17/23 any hit; repairs 02 and 03 44/46, graph 44/46, answer 44/46, semantic 0.739 on 23, 18/23; per-category table with graph and semantic in separate columns; the 4 changed items; BQ-13, BQ-33 (P9-F07) remaining; provenance per run; repair 04 in progress, numbers not recorded.
- Section 18 open items: P9-F07, F09, F10, F11, F13, F16, F17, F20, F21, Phase 8 finding 5 (no owner named in the evidence), each with recorded status and the decision asked; the 12 unchecked spot-check labels with values.

COMMANDS RUN: read-only cat, sed, grep, head, tail, wc, ls, find (exit 0); `shasum -a 256` on prompts and benchmark files (exit 0); `shasum -a 256 -c` on p9-wo-02 SHA256SUMS (8 OK), p9-repair-03 SHA256SUMS (7 OK), the two resolvable p9-repair-02 entries (2 OK); git log, ls-files, status, diff --stat (exit 0); `python3 -I` scratchpad scripts recounting the benchmark from per-item rows, comparing runs, extracting the replay block, checking links (exit 0); bash replay of section 20 (exit 0); `sed -i ''` and Edit on its own file only.

TEST RESULTS: not run (sbt forbidden in this pass). Cited gate `verification/p9-repair-03/sbt-check.log`: line 1774 `SBT_CHECK_EXIT=0`; 0 `[error]`, 0 `[warn]`, 0 `==> X`; rag `Passed: Total 185` (17 suites sum to 185); adversarial `Passed: Total 1125`; "Recorded passing gate" once (line 1772).

VALIDATION RESULTS: section 20 replay IDENTICAL (91 lines, empty stderr) after the final edit; link check runtime-agents.md 81 definitions all used, 0 undefined, 0 missing targets, 3 inline links resolve; embeddings.md 70 definitions, 6 inline links OK; benchmark summary lines equal a recount from per-item rows for P9-WO-02 and repair 03; repair 02 and 03 have 0 per-item score differences; no local absolute path, user name or secret-like text.

New discrepancies (doc section 16):
- D5. Comments still name `/1` templates: `ResearcherResolver.scala:53`, `GraphStages.scala:646-647`; the code calls `/2`.
- D6. Repair 03 results header omits `rag-claim-render/1` and `rag-ranking/1`; `P9Kit.RunTag` still `p9-repair-02`; all 19 `P9 PROVENANCE` lines in the repair 03 log say `run=p9-repair-02`. Labelling only; scores unaffected.
- D7. The `GraphTemplates` comment says the `/1` texts "are in the Phase 9 history at the commit before repair 01"; no such commit exists (HEAD `fd8271c`, `runtime/` untracked, `git log --all` on the file empty). The `/1` texts exist nowhere in the tree.
- O8 (by code reading). A claim whose text equals the rendering of its verified subset but which also lists UNVERIFIED assertions is kept as PARTIALLY_SUPPORTED; no test or report covers it.
- Own correction: a first wording cited 4 provenance lines; the evidence has 19. Fixed and added to the replay.

ASSUMPTIONS: 1. "Current state" = code and logs after repair 03; repair 04 not used. 2. Repair 03 benchmark numbers are test-engineer's suite running inside rag-engineer's full check (stated in 17.1). 3. Recall rounded to 3 places with raw values shown. 4. Line numbers refer to the 2026-11-14 working tree. 5. No owner given for Phase 8 finding 5.

RISKS: no hook or permission block. The doc describes an uncommitted working tree with no recorded tree hash. 12 spot-check labels unverified. Repair 04 may change numbers or findings (section 17 would need another pass). `docs/embeddings.md` still carries the draft-pass edit.

MANUAL ACTION REQUIRED: none from this pass; at the gate the human decides section 18.1 items and spot-checks the 12 labels in 18.2.

BLOCKED-ON OWNER: none blocking. Optional: rag-engineer D5, D7; test-engineer D6; code-reviewer O8.

BLOCKED-ON EVIDENCE: repair 04 results not recorded; human spot check pending.

NEXT GATE: repair 04, orchestrator evidence assembly, code-reviewer review of the doc against the evidence, human Phase 9 gate.

## Orchestrator routing
- O8 and D6 sent to test-engineer's running repair 04 by message.
- D5 and D7 queued for rag-engineer after repair 04, batched with any repair 04 findings. D7 matters for reproducibility: a version described as frozen should keep its text recoverable.
