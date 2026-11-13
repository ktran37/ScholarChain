# P8-WO-04 documentation-engineer draft pass 1 report

Saved verbatim by the orchestrator on 2026-11-12.

Summary: I updated `docs/storage.md` for the Phase 8 storage changes and created `docs/embeddings.md`. Everything in both comes from the P8-WO-01 evidence and the code; no sbt was run. One discrepancy needs a decision. The storage-engineer report's timings (for example "149.3 ms, about 2,465 vectors/s") are in neither saved log, so I used only the two logged runs. All the counts match. Recommended next step: ask storage-engineer which run produced the report's timings, or accept the logged ones.

```text
STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P8-WO-04 draft pass 1. Update docs/storage.md for the Phase 8 storage changes (sections 7, 9, 13 and related). Create docs/embeddings.md: purpose and exact-metrics rule, model, ingestion path, measured local results, live load NOT RUN, cost and object counts with an unverified price placeholder, and TO BE FILLED FROM P8-WO-02 placeholders. Prose only; no sbt; no source edits; README.md not touched.
FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/embeddings.md
FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/storage.md (398 insertions, 22 deletions per git diff --stat)
  - Phase 8 status paragraph and Phase 8 evidence and code labels (section 1).
  - curated/embeddings key (4); storage-loader/5 (5.1).
  - 5.5 rewritten: the Phase 7 "no active run" stays as history; the corrected COMPLETED statement is new.
  - 7.1 and 7.2: metadata schema table with the four new filterable keys, and per-index keys.
  - 7.3: semantic-context-v1 document versus summary line.
  - New 7.4 ports, 7.5 batches, 7.6 reuse, 7.7 write order, 7.8 pointer to embeddings.md.
  - 8: Phase 8 checks and memory bound.
  - 9.1 items 9, 11, 12; 9.2 batch sizes; 9.3 retries and new reasons.
  - 10: new reject reasons and the vectorBatches field.
  - 12: cleanup of the embedding cache.
  - 13.1: nine Phase 8 rows.
  - 14: Phase 8 commands, not replayed.
  - 15: Phase 8 read-only replays.
COMMANDS RUN (all read-only):
- cat/sed/grep/wc/ls of the Phase 8 work orders, reports, verification logs and changed storage sources: exit 0
- git status, git diff --stat, git diff on S3Layout/Tables/VectorIndexes, git show HEAD:LoadModel.scala | grep: exit 0
- awk arithmetic for the derived averages: exit 0
- curl -s -o /dev/null -L -w '%{http_code}' on 5 AWS URLs (link check): all 200, exit 0
- Replay of every command documented in storage.md section 15 (Phase 8 block) and embeddings.md section 15: exit 0, outputs pasted in the docs
- Link check of reference definitions, inline links and labels in both docs: no missing targets. The flagged "labels" were regex or log text such as [info] and [0-9], plus a pre-existing [pointer] in Phase 7 text.
- One replay ran through zsh, which stopped at my `echo ====` line ("(eval):6: === not found"); I reran it without the echo.
TEST RESULTS: not run. The work order forbids sbt, and another agent holds it. Latest recorded results:
- P8-WO-01 `sbt -batch check`: SBT_CHECK_EXIT=1 (sbt-check.log 1481-1492); the only failure was Spark ExportSpec timing out (line 1201).
- Repair 01 `testOnly ExportSpec`: 6/6, exit 0.
- No full sbt check has run since.
VALIDATION RESULTS:
- Command replay: every documented output matches the live output after these fixes:
  (a) `grep -c '149.3\|1551\|9768'` matched 2 unrelated hex IDs in sbt-check.log (lines 811, 880); replaced with fixed strings `-F -e 'wall=149.3' ...`, now 0/0/0.
  (b) grep output order across several files varied between runs; added `| sort` to both multi-file commands and replayed twice (stable).
  (c) Corrected the `cut -c1-110` output and a `./` path prefix.
  (d) Corrected two spec line ranges.
- Evidence cross-check: p8-evidence.txt equals the P8-EVIDENCE lines of storage-test.log (diff identical, 26 lines). sbt-check.log has its own 26 P8-EVIDENCE lines (1240-1265): same counts, different timings.
- Code cross-check:
  - storage-loader/5 (LoadModel.scala:34).
  - Four new keys (VectorIndexes.scala:113-116).
  - Batch defaults 50 / 10,000 / limit 1,000,000 (LoadModel.scala:422-423, 573).
  - The 483.9 s bound: 267 calls x 1.7 s + 30 s.
  - Format embedding-f32le-v1, vector-batch-plan-v1, vector-batch# prefix.
  - Write order: GetVectors, then documents, then PutVectors (VectorLoad comment).
  - LoadInputs.embedder is still Option, default None, and the DEFERRED path is still present (RunLoader.scala:37-41, 406-408).
- Link check: the bedrock, s3 and dynamodb pricing URLs and two AWS doc URLs return HTTP 200. Page content was not read.
CLAIM SOURCES USED:
- Work orders and decisions: docs/agent-runs/phase-08/work-orders/prompt.md, work-orders/assignments.md, run-status.md
- Reports: agent-reports/p8-wo-01-storage-engineer-report.md, agent-reports/p8-repair-01-spark-engineer-report.md, repairs/repair-01-exportspec-timeout.md
- Logs: verification/p8-wo-01/p8-evidence.txt, storage-test.log, sbt-check.log, spark-exportspec-rerun{,-2}.log
- Phase 7: phase-07/verification/p7-wo-00-service-limits.md (via storage.md section 11)
- Storage API code: modules/storage-api/.../Embedding.scala, schema/VectorIndexes.scala, schema/S3Layout.scala, schema/Tables.scala
- Storage load code: modules/storage/.../load/LoadModel.scala, RunLoader.scala, VectorLoad.scala, VectorBatches.scala, EmbeddingCache.scala, RunLedger.scala
- Tests: Phase8IngestionSpec.scala, TestKit.scala, SyntheticSummaries.scala, LoadGuardSpec.scala (lines 118, 153), fake/InMemoryObjectStore.scala (seed bypasses the counter)
- HEAD LoadModel.scala via git show
- docs/graph-analytics.md section 6
ASSUMPTIONS:
1. Run A (storage-test.log, with P8_EVIDENCE_DIR) and run B (the sbt check log) are the only saved measurements. I report both sets of timings and none of the report's unlogged timings.
2. Run-level object puts and gets are the totals minus the vector path (one document put per vector, plus one embedding put and one lookup per distinct text). I derived this by code reading and marked it derived.
3. The projected 10,000-vector counts assume 10,000 distinct texts, batch size 50, no failures and no existing cache. Bedrock "one request per embed call" depends on an adapter that is not written, and the docs say so.
4. The S3 Vectors metadata upper bound uses the largest per-index total bound (1,421 B, paper-abstract) from the report. It is a bound, not a measurement.
5. The synthetic run uses the real sample's run ID, because TestKit.rewrite replaces only the semantic-summaries entry. Code reading plus the evidence label.
RISKS:
- No hook or permission blocks.
- The report's timings differ from both saved logs (e.g. sample 149.3 ms vs 174.1 / 155.5 ms; second run 1,024 ms vs 1,353.1 / 1,004.0 ms; query p50/p95). The docs use the logs and state the discrepancy in embeddings.md section 15.
- The evidence calls the 4 EMBEDDING_FAILED rejections "transient", but the injected error is EmbedError.Unavailable (Phase8IngestionSpec line 246). The docs explain this.
- Stale wording in code: the DEFERRED detail still says "no embedder: embeddings are produced in Phase 8" (RunLoader.scala:408). Recorded in storage.md 13.1 as wording only.
- No repository config sets amazon.titan-embed-text-v2:0. The only config with models.embeddingModel is a Spark test resource ("example-embedding-model").
- The round 11 N4 "closed" judgment is the storage engineer's own and is not yet reviewed (P8-WO-05).
- Both docs describe an uncommitted working tree. Line numbers can drift.
MANUAL ACTION REQUIRED: Fill the unit-price table in docs/embeddings.md section 7.3 from the pricing pages, with region and date. No price was verified.
BLOCKED-ON OWNER:
- rag-engineer (P8-WO-02): content for embeddings.md sections 8-12 (templates, chunking, model registry, synthesis semantic-context format, retrieval smoke tests).
- test-engineer (P8-WO-03): gate-property tests referenced in embeddings.md section 13.
- storage-engineer (optional, LOW): say which run produced the report's timings; fix the stale DEFERRED detail wording at RunLoader.scala:408.
BLOCKED-ON EVIDENCE:
- A full passing sbt check after repair 01.
- P8-WO-02 and P8-WO-03 reports.
- Verified unit prices.
- Live AWS ingestion: NOT RUN by human decision (README gate item NOT MET).
NEXT GATE: documentation-engineer primary gate (link check, command replay, evidence review) by the orchestrator and code-reviewer in P8-WO-05, then a second P8-WO-04 pass after P8-WO-02 and P8-WO-03 report, then the human Phase 8 gate.
```
