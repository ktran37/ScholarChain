# P8-WO-04 documentation-engineer pass 2 report

Saved verbatim by the orchestrator on 2026-11-12.

P8-WO-04 pass 2 is done. Every "TO BE FILLED FROM P8-WO-02" placeholder in `docs/embeddings.md` is now filled from the rag report, logs and code, and all six items you listed are in place. No sbt or build command was run and no source file was edited. One new finding: the rag admission reason `DOCUMENT_INVALID` exists in code, but no rag test asserts it. The guard also blocked two of my read-only greps, quoted under RISKS. Recommended next step: route the P8-WO-05 code-reviewer review. Fill section 14 once test-engineer's P8-WO-03 report and logs exist.

```text
STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P8-WO-04 pass 2. Fill the P8-WO-02 placeholders in docs/embeddings.md from evidence: the five embed-* templates, the number policy, chunking-v1, the model registry, rag-semantic-context-v1 and its admission rejections, and the smoke results, labelled as fakes with a lexical local embedder. Add a Known limits section. Record the test-only edge tests/adversarial -> rag wherever the docs describe the module graph or test layout. Add a P8-WO-03 placeholder. Keep the cost section as counts only. Re-run the link check and command replay. Prose only, no sbt.
FILES CREATED: none (docs/embeddings.md already existed, untracked, from pass 1)
FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/embeddings.md (rewritten for pass 2; 1115 lines)
  - Sections 1 to 7 kept and updated: header status, evidence labels, the rag ports, the stale "no full sbt check has passed since" corrected.
  - 4.1 new: module graph and test layout.
  - 8 templates, 9 number policy, 10 chunking-v1, 11 registry, 12 rag-semantic-context-v1, 13 smoke tests.
  - 14 P8-WO-03 placeholder, 15 Known limits, 16 gate table, 17 reproduction, 18 replays (18.1 storage, 18.2 rag and build edge).
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/storage.md
  - Phase 8 status paragraph: the two later passing gates and the edge.
  - Evidence table and reference definitions: [p8r02], [p8v02], [p8b03a], [p8v03a].
  - 7.4: the test-only rag edge.
  - 13.1: the "passing sbt check" and "production embedder and renderer" rows.
COMMANDS RUN:
- Read-only cat, sed, grep, ls, wc, awk, shasum, git status, git diff, git show HEAD:docs/storage.md over the reports, verification logs, rag sources and tests, prompts, build.sbt, VersionLedgerSpec.scala: exit 0
- Two read-only greps BLOCKED by the guard (see RISKS); not retried in that form
- python3 -I heredoc doing exact string replacements in docs/embeddings.md and docs/storage.md (my own files; each match asserted unique): exit 0
- python3 -I link-check script in the scratchpad (/private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/a51ab3d3-6233-49e3-bb6f-ecc29fd701aa/scratchpad/linkcheck.py): exit 0
- Replay of every command in embeddings.md 18.1 and 18.2, including the curl HTTP-status checks on the 3 pricing URLs (all 200): exit 0
TEST RESULTS: not run. The work order forbids sbt, and test-engineer holds it. Latest recorded gate results:
- P8-WO-02 `sbt -batch check`: "[success] Total time: 914 s", "SBT_CHECK_EXIT=0", rag "Passed: Total 62" (verification/p8-wo-02/sbt-check.log lines 1515, 1519, 1534).
- P8-WO-03a `sbt -batch check`: "[success] Total time: 941 s", "EXIT=0", VersionLedgerSpec "Passed: Total 93" (verification/p8-wo-03a/sbt-check.log lines 1519, 1528, 1536).
- Both logs: 0 "[error]" lines and 0 "Failed [1-9]" matches.
VALIDATION RESULTS:
- Link check:
  - embeddings.md: 45 reference definitions, 45 used, 0 missing, 0 bad targets, 0 bad inline links.
  - storage.md: 58 definitions, 0 missing, 0 bad targets. One unused definition, [stepC], is older than this pass (it is in HEAD).
- Internal section references in embeddings.md checked against its 18 headings.
- Command replay, first attempt: two discrepancies, both fixed and replayed again until the output matched.
  - (a) `grep '^SMOKE [a-z]'` also matched the "SMOKE miss@1" lines; now filtered with `grep -v 'SMOKE miss@1'`.
  - (b) macOS `wc -l` pads its output (e.g. "      26"). Pass 1's documented outputs "26" and "0" did not match the shell character for character; `| tr -d ' '` was added. Pass 1's shortened ".../" paths were replaced with the real paths.
- Placeholders: "TO BE FILLED FROM P8-WO-02" occurrences now 0. The remaining "TO BE FILLED" lines (4) are the unit-price table only, as intended.
- Claim sources:
  - Reports: p8-wo-02-rag-engineer-report.md (Summary, TEST RESULTS, VALIDATION RESULTS, ASSUMPTIONS 1 to 7, RISKS, BLOCKED-ON OWNER); p8-wo-03a-build-engineer-report.md; run-status.md (decisions, "Module-graph decision: tests/adversarial -> rag (test scope)", Orchestrator notes).
  - Logs: verification/p8-wo-02/{sbt-check.log lines 1253-1268, 1511-1534; rag-test-6.log line 50; mutation-1.log line 29}; verification/p8-wo-03a/{sbt-check.log, classpath.log lines 6-11, 13-26}.
  - Code: rag EmbeddingTemplates, EmbeddingModels, LocalHashEmbedder, Chunking, SemanticContext, SemanticContextBuilder, MetricPointers, SemanticRetriever; tests EmbeddingTemplatesSpec, EmbeddingModelsSpec, ChunkingSpec, SemanticContextSpec, RetrievalSmokeSpec, Fakes; fixtures/SOURCE.txt; prompts/synthesis/semantic-context-v1.md; build.sbt lines 9-23 and 157-165.
  - Pass 1 sources unchanged.
- Facts I could not confirm, or discrepancies:
  1. DOCUMENT_INVALID (SemanticContextBuilder) has no direct test: `grep -rl DOCUMENT_INVALID modules/rag/src/test/scala` gives 0 files. Not in the rag report. Recorded in embeddings.md sections 12 and 15.
  2. That each of the 8 exact-title paper misses is a crossref/openalex duplicate is the rag report's attribution. I did not check each pair. The "A Synthetic Study of Coauthorship Windows" miss shows two records at equal distance, and that title is in 2 lines of the fixture.
  3. "At least 8 of the 86 paper summaries" being duplicates is quoted from the report, not counted by me.
  4. Titan V2 facts beyond 1024/cosine (8,192-token limit, normalize flag) also appear in code comments (EmbeddingModels.scala lines 47-50, Chunking.scala lines 61-64). They are unverified, and the doc does not state them as facts.
  5. The rag report abbreviates the smoke testOnly class ("...RetrievalSmokeSpec"). The doc uses the full name from the source, marked not run.
  6. README.md was not changed. It lists no module-graph edges, and its layout tree already shows tests/adversarial and prompts/. Its prompts/ subfolders (runtime/, schemas/) differ from the actual prompts/synthesis/; the README says directory names may change.
ASSUMPTIONS:
1. Both passing gates ran on the combined uncommitted tree, as the reports state, and neither covers P8-WO-03 tests (none exist yet).
2. "197 distinct names of 207 profiles" comes from the test code (distinct display names) plus the logged 197/197.
3. Updating the stale "no full sbt check has passed since" statements in both docs is within this order, because they contradicted the evidence.
4. The rag report's figures and the code agree wherever I compared them; where they differ only in ordering (index counts 207/66/86/9/0 against template order 207/66/9/86/0), the doc names each index.
RISKS:
- Guard blocks, verbatim. Both were read-only greps whose text named a constitutional path in an exclusion pattern. They were not retried in that form; I then searched only my own docs, named one by one, with no constitutional path in the command:
  "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh
  What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json)
  Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session.
  Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need."
  (The same message twice: first on `grep ... | grep -v 'docs/agents.md'`, then on a for-loop with a case pattern naming that path.)
- Both docs describe an uncommitted working tree, so cited line numbers can drift.
- The smoke results are lexical and fake-backed. The doc says they do not predict Titan quality.
- CLAUDE.md and docs/agents.md do not list the adversarial project or its edges. Recording them there is factory-engineer's change, needs human ratification, and was not requested here.
MANUAL ACTION REQUIRED:
- The human confirms the tests/adversarial -> rag edge at the Phase 8 gate (from the P8-WO-03a report).
- Fill the unit-price table in embeddings.md section 7.3 from the pricing pages, with the region and date (no price was verified).
BLOCKED-ON OWNER:
- test-engineer (P8-WO-03): report and logs for embeddings.md section 14.
- rag-engineer (optional, LOW): a direct test for DOCUMENT_INVALID; fail-before evidence for TEXT_HASH_MISMATCH.
- spark-engineer (follow-up from the rag report): descriptor facts for researchers and communities.
BLOCKED-ON EVIDENCE:
- P8-WO-03 cross-module test results.
- A current-tree sbt check after P8-WO-03 (P8-WO-05).
- Verified unit prices.
- Live Bedrock embedding and the live 10,000-vector load: NOT RUN (human decision).
NEXT GATE: documentation-engineer primary gate (link check, command replay, evidence review) by the orchestrator and code-reviewer in P8-WO-05. Then a pass to fill section 14 after P8-WO-03 reports. Then the human Phase 8 gate.
```
