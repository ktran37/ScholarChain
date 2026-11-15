# P9-WO-03 documentation-engineer draft-pass report

Saved by the orchestrator from the agent's final report (2026-11-14).

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P9-WO-03, draft pass. Draft `docs/runtime-agents.md` (Phase 9 runtime workflow) strictly from recorded evidence, with a pending "Benchmark results" placeholder. In `docs/embeddings.md` section 16, fix only the stale "docs re-review pending" wording. No sbt, no README change.

FILES CREATED:
- `docs/runtime-agents.md` (997 lines, 19 sections): ten stages with inputs and outputs; language-model port, bounded structured-output retry, deterministic local model (no Bedrock call exists; stated and cited); prompt, schema and rule versions; allowlisted operations and metrics and the local keyword rules (from the code); identity resolution and the 12 abstention triggers; all 9 graph templates (parameters, maxRows, list bound, whether each returns `runId`), call bounds and timeout, why user text never becomes Cypher; path search and ranking pool; read contract and graph/semantic split; verification rules, 17 assertion kinds, status order; audit record and storage (bundle in `EvidenceBundle` IfAbsentOrEqual; audit in `QuerySession` IfAbsent, 30-day TTL default); budgets and retry; known failure modes; section 16 code-vs-report disagreements; section 17 "Benchmark results: PENDING" (no numbers); section 18 not measured; section 19 replayed read-only commands.

FILES MODIFIED:
- `docs/embeddings.md`: section 16 only (3 hunks, lines 1307-1336). "Review status" bullet now says round 3 returned APPROVE; row 1 "Open" cell no longer says "docs re-review"; "Other conditions" bullet says the re-review is done. Both cite `agent-runs/phase-08/reviews/round-03-p8-wo-05-docs-code-reviewer.md` and `agent-runs/phase-08/human-gate.md` inline.

COMMANDS RUN (read-only except the doc writes): cat, sed, grep, wc, head over sources, rag tests, core enums and schema versions, storage-api `Graph.scala` and `ServiceLimits.scala`, Phase 7 and 8 gates (exit 0); `shasum -a 256` on prompts and schemas (exit 0); `python3 -I` to list schema properties (exit 0); `stat` and `find -newer` against the gate log (exit 0); `git rev-parse`, `git diff`, `git status` (exit 0); one `python3 -I` string replace on its own new file (exit 0); section 19 command replay with bash, diffed against documented outputs: IDENTICAL (after adding `tr -d ' '` and `sort` for macOS `wc` padding and glob order); link check on both docs (exit 0).

TEST RESULTS: not run (sbt forbidden in this pass; prose only). Cited gate run `verification/p9-wo-01/sbt-check.log` ends `SBT_CHECK_EXIT=0` (line 1606), 0 `[error]`, 0 `[warn]`, 0 `==> X`; its 15 rag suites sum to 148 (line 1587).

VALIDATION RESULTS: runtime-agents.md 50 reference definitions, all targets exist, 0 undefined, 0 unused, 4 inline links resolve; embeddings.md 70 definitions OK, 6 inline links resolve; command replay identical; prompt sha256 values match the report's abbreviations; no rag or prompts file newer than the gate log (mtime only); no personal data.

Disagreements between code and report (doc section 16):
- D0. Report says "rag 88 -> 148 tests". Phase 8 gate logs (p8-repair-04, p8-recheck) sum rag suites to 70, matching embeddings.md "rag 70/70"; 88 is another project's total. Increase is 78, not 60.
- D1. Report and `GraphTemplates.scala` comment (lines 32-33) say every template returns `runId`; four of nine do not: coauthor-context/1, window-researchers/1, topic-researchers/1, institution-researchers/1 (lines 80, 118, 129, 141; `grep -c 'AS runId'` = 5). Elements read by those four are not in `graphElementRunIds`.
- D2. `prompts/schemas/rag-query-audit-v1.schema.json` title says "no question or claim text"; `QueryAudit.scala` lines 40-41 say the cleaned question is inside the persisted plan (core `QueryPlan.question`); for identity abstentions `abstentionReason` holds the cleaned query names (`CollaborationWorkflow.scala` lines 424, 557).
- D3 (nuance). Report says a venue filter or a ranking pool over 500 "abstains"; code returns a ranking gap and the workflow abstains with "insufficient evidence: no stored graph fact answers the question" (lines 210, 347). Same outcome, different stated reason.
- D4 (omission). Report's planner table lacks "total coauthor occurrences", "average team", "who has"/"who did", and the no-metric condition for DIRECT_COAUTHORS; the doc follows the code.

ASSUMPTIONS: code not covered by a test or the report is labelled "by code reading" (O1-O7, section 15.2); "only that" in embeddings.md means the three stale statements inside section 16; DBLP names in the doc are sample-data names from the report and tests; code line numbers refer to the working tree on 2026-11-14.

RISKS: no hook or permission block. Line numbers go stale after repairs. Untested code-reading observations: O1, a claim with no assertions and no digits citing any bundle ID is kept as PARTIALLY_SUPPORTED (`ClaimVerifier.scala` line 458); O4, a failed bundle write skips the audit write; O6, hops of a stored Spark path carry no names, so intermediate identities are not name-verifiable.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: none blocking. Routable to rag-engineer: D1, D2, optionally O1 and O4.

BLOCKED-ON EVIDENCE: Benchmark results (P9-WO-02 report and logs do not exist yet); section 17 is a placeholder.

NEXT GATE: orchestrator and code-reviewer evidence review (P9-WO-04); docs pass to fill section 17 from P9-WO-02; human Phase 9 gate.

## Orchestrator check (2026-11-14)
- D0 confirmed: `phase-08/verification/p8-repair-04/sbt-check.log` line 1539 `Passed: Total 70` is the rag project; 88 (line 1536) is another project. The P9-WO-01 report's "88 -> 148" is wrong; correct is 70 -> 148.
- D1 confirmed: `grep -c 'AS runId' GraphTemplates.scala` = 5; the comment at lines 32-33 says each template returns `runId`.
- D2 confirmed: schema title line 4 says "no question or claim text".
- Routed: rag-engineer repair 01 (D1, D2, O1, O4, plus deprecated `retrieve` removal once test-engineer has migrated its call sites), queued after P9-WO-02 so only one agent runs sbt and edits the rag tree at a time.
