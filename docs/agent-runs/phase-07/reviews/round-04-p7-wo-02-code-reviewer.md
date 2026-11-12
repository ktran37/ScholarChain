# Code review round 4: P7-WO-02 (spark-engineer loader-ready exports)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: REQUEST CHANGES, limited to finding 1.** No HIGH. Assumption 1 (join reading) is a human decision; facts under check 4.

## Checks

1. Exports correct: rows only from `NeptuneCsv.*Row` (LoaderExport.scala:86, :115-185; unrenderable row throws :74-75); header per partition (:258-261); `validateFile(layout, bytes, policy)` per part file on executors (:306-326), failure throws (:370-372) before `_SUCCESS` (LocalRun.scala:183-229); negative test LoaderExportSpec.scala:432-489 (mutations R1, R6). Duplicates across part files land in one file by `:ID` keying (:98, :257; strengthened precondition :442-458). Manifest entries complete (RunOutputs.scala `loadManifest`); 79 entries match sample-run-compare.txt:7-35. Paths disjoint (corrected re-run 0 overlaps, determinism file:24-25). Deterministic (determinism file:1-3).
2. Phase 6 compatible: run ID and configHash unchanged (sample-run-counters.txt:9); 0 of 32 recordDigests differ vs r11 and gate-r4; `published-in` `msum-v1:68:49bb7c5a…` (compare.txt:2-4); `publishedIn` via `StableIds.publishedInEdgeId` (LoaderExportSpec.scala:247-258). `AcceptedLinks.perLink` token-identical to the removed code (SparkSupport.scala:89-106); behaviour-preserving.
3. HAS_TOPIC correct: endpoint drops (LoaderEdgesJob.scala:164-198); derived dropped (:151-162); de-duplication by `hasTopicEdgeId` (:200-247); no re-keying, Hadoop provenance kept (test :96-105; real run `openalex`, determinism file:22).
4. AFFILIATED_WITH join, facts for the human:
   - Rule 2 (LoaderEdgesJob.scala:284-334) takes positions from `in.allSourceWorks`, applies job 1's four link checks via the shared `perLink` and F1; target must be a LINKED researcher.
   - Links on non-selected records come from the same resolver run, decisions file and acceptance test; no new merge or match rule. The resolver uses the OpenAlex author ID as an identifier (entity-resolution README.md:675-676).
   - **Phase 6 never used these links**: the all-source stream was "only checked by the key" (CanonicalTablesJob.scala:107-108). A new use of existing decisions.
   - Job 1 checks rule 2 does not repeat: (a) NODE_ID_COLLISION (CanonicalTablesJob.scala:349-375), in effect covered by the `linkedNodes` join (:271-274); (b) AUTHORED consistency check (:402-412) not applied; (c) job 1 never maps positions on non-representative merged records (:269, :292), but job 12 counts them as "selected" (:284, :300). So "selected-only = 8" is not "only mappings job 1 used"; the strict alternative is to reuse job 1's `mentions` output (`MentionState.nodeId`).
   - Risk: selected-only adds no new error type but leaves 11 of 19 authors unmatched. All-record adds 11 authors whose edges rest on a resolver link for a mention with no AUTHORED edge in the graph, so no exported fact cross-checks them. Both share unvalidated resolver accuracy (Phase 5 figures "on hold", entity-resolution README.md:716) and OpenAlex author-ID errors. Guards: ambiguity drop (0 in the real run) and F1.
5. Evidence targets: `affiliation-edges` keyed by `edgeId`; `work-topic-links` has no ID field, so the loader computes `hasTopicEdgeId(...)` (LoaderExportSpec.scala:351-359). Files are core JSON, not DynamoDB JSON (BatchWriteItem fits; native S3 import does not).
6. Driver bounds met (Ledger; small `countByKey` key spaces; file list ≤ `partitions.output`). README table present; memory note incomplete (finding 7).
7. Mutation logs R1, R3 match; files OK vs baseline after each revert; check started 05:35:29Z after the last edit (23:35:23 local), `SBT_CHECK_EXIT=0`, sparkAnalytics 80. Only modules/spark changed; no build, library, AWS or storage import.

## Findings

1. **MEDIUM (blocking).** Rule 2's safety checks have no test: LoaderEdgesJob.scala:315-317 and the `linkedNodes` status filter :272-273; fixture LoaderEdgesSpec.scala:130-163 has only an UNRESOLVED link, a non-node and F1. Removing `ds.nonEmpty`, the policy check, `sourceQualifiedIds.contains(ref)`, the single-link match, or replacing `linkedNodes` with `researcherNodes` fails no test. Fix: fixture cases for LINKED without ACCEPTED decision (`r:`), policy mismatch, source-ref mismatch, two links on one member, non-LINKED target; each shown with a mutation. Owner: spark-engineer.
2. **MEDIUM.** Per-edge join basis not recorded: `AffiliationEdge` provenance counters empty (LoaderEdgesJob.scala:489-495); the rule used (canonical, selected, other) and link and decision IDs exist only as run counters (:561-567). Cannot audit or re-apply assumption 1 to stored edges; a "R was at I" claim has no evidence ID for the identity step. Fix: side table or field, needs a core contract. Owner: orchestrator decides; domain-engineer then spark-engineer.
3. **LOW.** "selected" counter label includes positions on non-representative records job 1 never mapped (LoaderEdgesJob.scala:284, :300 vs CanonicalTablesJob.scala:269); AUTHORED consistency check not applied. Owner: spark-engineer if a strict reading is chosen.
4. **LOW.** Other loader-file checks (key equality, row counts, JSON-lines digest equality, COAUTHORED_WITH support, job 12 invariants) are recorded in the run manifest only (LoaderExport.scala:364-369, :382-400, :417-422, :485-489); `_SUCCESS` still written (Phase 6 convention). Owner: storage-engineer (P7-WO-05: refuse a run whose `invariantFailures` is non-empty).
5. **LOW.** AFFILIATED_WITH `sourceEvidence` = `author-enrichment/<source>/<id>` names a record not stored; the record keyed by edge ID is the derived edge. Owner: orchestrator or human.
6. **LOW.** Loader follow-ups: `work-topic-links` key recomputed by the loader (second copy of the ID rule); `_SUCCESS` files in each `neptune/<layout>/` and `jsonl/<table>/` directory (excluded from hashes, Export.scala:225) may be picked up by a Neptune prefix load (unchecked against AWS docs). Owner: storage-engineer (explicit file list or verify; core `StableIds`).
7. **LOW.** README memory note covers only `validateFile`; `csvRecords` holds a fully parsed part file for the key check, digest read-back and support check (LoaderExport.scala:272-294, :390, :404, :476); each CSV read about 4 times plus a driver-side sha256 stream. Owner: spark-engineer.
8. **LOW (process).** One edit to LoaderEdgesJob.scala via python3 through Bash, against order line 28 (known gap 1A, disclosed, no guard block). Final file reviewed in full. Owner: spark-engineer (do not repeat); orchestrator (record).
9. **LOW.** HAS_TOPIC links stay on non-representative Work nodes, which have no AUTHORED edges (CanonicalTablesJob.scala:269, :413-417); researcher -> AUTHORED -> Work -> HAS_TOPIC misses those topics. Owner: orchestrator or human; tell rag-engineer.
10. **NIT.** LoaderEdgesSpec.scala:259-268 titled as a join test, tests only `canonicalIdOf`. Owner: spark-engineer.
11. **NIT.** sample-run-determinism…txt:4 "run manifest equal after masking root: False" without itemizing fields. Owner: spark-engineer or orchestrator.
12. **NIT.** `HAS_TOPIC_TOPIC_NOT_EXPORTED` is INTEGRITY, the work case POLICY (LoaderEdgesJob.scala:171, :188). Documented. Owner: spark-engineer (optional).

## Blocks (verbatim; Read used instead)

- "compound, substituting, redirecting, or escaping command for code-reviewer" (x3)
- "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff --stat -- modules/spark"
- "command not on the code-reviewer read-only allowlist: git grep -n -e invariantFailures -e "failures.isEmpty" -e "InvariantFailure" -- modules/spark/src/main modules/core/src/main/scala/org/scholarchain/core/SparkManifestModel.scala"
- "command not on the code-reviewer read-only allowlist: grep -n -i -e "folder" ... p7-wo-00-service-limits.md"
