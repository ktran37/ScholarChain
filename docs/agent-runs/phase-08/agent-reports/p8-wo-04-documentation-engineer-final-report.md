# P8-WO-04 documentation-engineer pass 3 (final) report

Saved verbatim by the orchestrator on 2026-11-13.

Pass 3 of P8-WO-04 is done. `docs/embeddings.md` and `docs/storage.md` now cover P8-WO-03 and repairs 02 to 04, cite the current gate run (verification/p8-repair-04/sbt-check.log, SBT_CHECK_EXIT=0), and pass the link check and command replay. I ran no sbt or build command and edited no source file. I found two small discrepancies in the repair 03 evidence, listed under "Facts I could not confirm". Recommended next step: route P8-WO-05, the code-reviewer review.

```text
STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P8-WO-04 pass 3 (final), prose only. Update docs/embeddings.md and docs/storage.md from the evidence of P8-WO-03 and repairs 02, 03 and 04: fill section 14 (gate-property table, the two defects fixed, remaining observations), reflect the repair 02 cleaning rule, DOCUMENT_INVALID tests, TestLoad drift and the Chunker.normalize follow-up, reflect the repair 03 port-fault guard, conflict-first order, DEFERRED detail and label, fix the stale storage.md lines, update the section 16 gate table, then re-run the link check and command replay and fix moved line citations.
FILES CREATED: none
FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/embeddings.md (untracked; 1583 lines)
  - Header: pass 3 status, the gate run of record, a history table of the earlier full runs.
  - Section 1: 15 new evidence labels, 8 new code and test labels.
  - Section 2: the G5 bullet.
  - Section 3: loader line citations.
  - Section 4: the diagram in the new order (GetVectors before embedding); the repair 03 conflict-first and port-fault paragraphs; "a composition root must always pass rag's renderer"; [sret], [tpl] and [fakes] line citations.
  - Section 4.1: test layout and counts (rag 70, storage 168, storageApi 25, adversarial 969 to 1019).
  - Section 5: a note that the gate-run counts are identical; the "transient" label correction; [spec] line citations.
  - Section 7.2: Bedrock and S3 GET projections for refused keys.
  - Section 8: the cleaning rule and the template-version decision; [tpl] line citations.
  - Section 9: the tests also pass in the gate run.
  - Section 10: the Chunker.normalize open follow-up.
  - Sections 11 and 12: line citations; the DOCUMENT_UNAVAILABLE and DOCUMENT_INVALID definitions and direct tests; the G3h fix.
  - Section 13: rag 70 and the per-spec counts (ChunkingSpec 8 corrected to 7, from the repair 02 report); the line columns for [v02] and [v04]; the TestLoad drift resolved.
  - Section 14 (new): 14.1 gate-property table, G1 to G7 with test names, all PASS, and the G2d rewrite; 14.2 defects G3h and G7c with before and after, the G7f and G1b changes, the storage fail-before runs; 14.3 remaining observations: G3i, G4f, G7g, the unfilled institutionId, the 11 shared texts and same-name researchers, the synthetic ORCID records, cache poisoning not covered.
  - Section 15: Known limits (2 items resolved, 5 added).
  - Section 16: gate table, one row per README gate item and work-order line, each with a status.
  - Section 17: repair commands added.
  - Section 18: 18.2 outputs updated; 18.3 added (pass 3 replays).
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/storage.md (modified; 1798 lines)
  - Phase 8 status paragraph: the gate history and the gate run of record.
  - 8 new evidence labels and reference definitions.
  - Test counts: PortFaultSpec 3, VectorBatchSpec 20.
  - 5.5 (stale line ~509): the new DEFERRED detail at RunLoader.scala line 411 (lines 406 to 413, then 414 to 456); the old wording given as history; the G3i composition-root note.
  - 7.4: the embed and render contracts with the guard; G7f before and after; fatal errors and other ports escape by design.
  - 7.5: the status flow re-ordered (GetVectors at step 4); the G1b paragraph.
  - 7.7: the write order.
  - 8: 3 "(repair 03)" check rows; loader lines 430 to 439; the test counts sentence.
  - 9.1 item 9; 9.3: an embedder throw counts as Unavailable.
  - 13.1: sbt check row rewritten (stale ~1267); embedder and renderer row; the no-embedder wording row (stale ~1274) marked Fixed; 2 new rows, G7f and G1b, Fixed; review row widened.
  - 14: repair commands.
  - 15 replay (stale ~1589-1590): grep 'no embedder', output line 411.
  - Replay output corrected: VectorBatches PlanVersion moved from line 43 to 47, and pass 1's abbreviated ".../" outputs replaced with full paths.
  - New replays: NonFatal guards, the early lookup, the repair 03 and 04 totals, G1b before and after.
COMMANDS RUN:
- Read-only cat, sed -n, grep, wc, ls, diff, shasum, curl -w http_code over the reports, verification logs, rag, storage and adversarial sources: exit 0. One compound command exited 1 only because its last step echoed "=====" in zsh; no hook was involved.
- python3 -I heredocs doing exact, uniqueness-asserted string replacements in my two docs: exit 0.
- Scratchpad scripts: linkcheck.py (link check), replay.py (runs every bash block of embeddings.md section 18 and the storage.md Phase 8 replay block, and checks that each output line appears in order among the documented "# " lines), replay183.sh: exit 0.
- No sbt, no build command, no source edit, no AWS call.
TEST RESULTS: not run (prose-only order). Gate of record quoted from verification/p8-repair-04/sbt-check.log: lines 1533-1540 every "Passed: Total" at 0 failed (rag 70, storageApi 25, storage 168, adversarial 1019); line 1541 "[success] Total time: 929 s"; line 1555 "Recorded passing gate"; line 1556 "SBT_CHECK_EXIT=0"; 0 "==> X" lines. Targeted run: verification/p8-repair-04/targeted.log line 83 "Passed: Total 66, Failed 0".
VALIDATION RESULTS:
- Link check: embeddings.md 68 definitions, 68 used, 0 missing, 0 bad targets, 0 bad inline links; storage.md 66 definitions, 0 missing, 0 bad targets (the one unused definition, [stepC], predates this pass).
- Internal "section N.M" references resolve to headings in both docs.
- Command replay: embeddings.md section 18 (3 blocks: 17, 34 and 44 output lines) and the storage.md Phase 8 block (34 lines) give 0 unmatched lines. Fixed during replay: bash prints "./" for grep -r . (now piped through sed); a trailing space after cut (now trimmed); the storage.md PlanVersion line, 43 to 47; pass 1's ".../" outputs. The 3 pricing URLs still return HTTP 200.
- Evidence checks: the gate run's P8-EVIDENCE lines equal run A's apart from timings and line 16 (the relabelled EMBEDDING_FAILED line), including the GetVectors and PutVectors call counts, so the conflict-first change costs nothing when no key is refused; the rag SMOKE results in [v04] equal [v02]; the per-suite totals match the reports.
- Both docs are ASCII-only. The tool layer turned three of my written \u escapes into raw U+2028, U+2029 and U+202E. I replaced them with ASCII escapes by code point and checked: 0 non-ASCII characters.
- Claim sources: reports p8-wo-03-test-engineer-report.md, p8-repair-02-rag-engineer-report.md, p8-repair-03-storage-engineer-report.md, p8-repair-04-test-engineer-report.md, run-status.md, work-orders/prompt.md; logs p8-wo-03/{targeted.log, sbt-check.log}; p8-repair-02/{fail-before, rag-test-2, adversarial-embedding}.log; p8-repair-03/{fail-before, fail-before-2, storage-tests-2, sbt-check}.log; p8-repair-04/{targeted, sbt-check}.log; p8-wo-01/p8-evidence.txt; code RunLoader, VectorLoad, VectorBatches, Embedding.scala, Phase8IngestionSpec, PortFaultSpec, EmbeddingTemplates, Chunking, SemanticRetriever, SemanticContextBuilder, Fakes, SemanticContextSpec, EmbeddingTemplatesSpec, RetrievalSmokeSpec, and the six adversarial embedding specs.
- Facts I could not confirm, or discrepancies:
  1. The repair 03 report says the fatal-error test "passed both before and after". p8-repair-03/fail-before.log line 50 lists it as failing ("==> X ... never caught ... java.lang.LinkageError: injected fatal"). fail-before-2.log (1 of 5 passed) is consistent with the report, but it does not name the passing test. Recorded in embeddings.md sections 14.2 and 18.3, not resolved.
  2. The repair 03 report puts the new DEFERRED detail at RunLoader.scala line 413. The string is at line 411; 413 closes the same Right(...). The docs cite 411 and note the difference.
  3. The gate log has no test-engineer "P8-WO-03" printouts, so the observation quotes cite the targeted logs ([tt03], [tt04]) rather than the gate log.
  4. The G6d "ledger attempts {1:7, 2:1}", the G2b/G2c detail and similar row details are quoted from the test-engineer reports, not re-derived.
  5. "39 hits rejected" in G3i is the printed count; by test-code reading it is a 10-per-index query over the five indexes; that sum is not marked as derived in the doc.
ASSUMPTIONS:
1. "Met with local evidence" in section 16 means passing tests in the gate run over fakes and a stand-in or lexical embedder. It is not a gate verdict; the human decides.
2. "Cost and object counts are reported" is split: object counts are met locally; cost is NOT MET because no unit price was verified.
3. The gate run's timings are not added to the timing tables, which keep the two runs of record per the orchestrator note. Only its identical counts are cited.
4. The template-version decision (repair 02) and the conflict-first window (repair 03) are recorded as the owners' decisions, not yet reviewed (P8-WO-05).
RISKS:
- No hook or permission block happened in this run.
- Both docs describe an uncommitted working tree, so the cited line numbers can drift again with any later edit.
- Write and Edit can turn written \u escapes into raw characters. Future doc edits should check for non-ASCII characters.
- The local embedder is lexical and every result is fake-backed. The docs say they do not predict Titan or AWS behaviour.
MANUAL ACTION REQUIRED:
- Fill the unit-price table in embeddings.md section 7.3 from the pricing pages, with region and date (no price was verified).
- Confirm the tests/adversarial -> rag test-only edge at the Phase 8 gate.
BLOCKED-ON OWNER: none blocking this order. Follow-ups: storage-engineer or test-engineer to settle discrepancy 1; rag-engineer the Chunker.normalize control rule (chunking version decision); the later composition-root owner: always pass rag's renderer (G3i).
BLOCKED-ON EVIDENCE: live 10,000-vector AWS ingestion and Bedrock NOT RUN (human decision); verified unit prices: none; code-reviewer review (P8-WO-05): not run at the time of this pass.
NEXT GATE: documentation-engineer primary gate (link check, command replay, evidence review) by the orchestrator, then code-reviewer P8-WO-05, then the human Phase 8 gate.
```

Orchestrator note: code-reviewer round 1 (code and build, APPROVE) ran in parallel with this pass and is saved at `../reviews/round-01-p8-wo-05-code-reviewer.md`. Its finding 9d matches discrepancy 1 above.
