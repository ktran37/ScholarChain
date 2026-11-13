# Phase 8 review round 2 (P8-WO-05, docs only): code-reviewer

Saved verbatim by the orchestrator on 2026-11-13 from the reviewer's final message (the reviewer has no write tools).

**Verdict: CHANGES REQUIRED** (docs only; equivalent to REJECT under law 11 for this round). Nothing is HIGH. Every number I checked matches its evidence, and the labelling is honest. What fails is item 3: several round-1 conditions are missing from the docs, and one bound stated in `docs/storage.md` is now known to be wrong. Every fix is a small prose edit by documentation-engineer. No source defect is new.

**Recommended next step:** route findings 1 to 9 to documentation-engineer as one short pass, then run a quick re-review of the edited lines.

## Findings, most severe first (owner of every fix: documentation-engineer)

1. **MEDIUM: the vector-batch "worst-case" bound is stated as fact, but round 1 finding 1 showed it is not an upper bound.**
   - Where: `docs/storage.md:863-866` (7.5 "Batch size": "worst-case batch time ... 267 calls x 1.7 s + 30 s = 483.9 s"); the same wording in the section 8 check row (around `:1056` of the full diff).
   - Why: `LoadModel.scala:584-595` counts the 200 ms latency allowance once per retried call, but `Retry.runWith` can make up to 5 attempts. The true worst case at the defaults is 267 x (1.5 s + 5 x 0.2 s) + 30 s = 697.5 s. It is still under 900 s, and no port has a timeout.
   - Fix: qualify the bound and add a 13.1 condition before the Bedrock adapter (multiply call time by `maxAttempts`; per-call timeout), next to the existing round 12 finding 1 row.

2. **LOW: round 1 finding 2 (unchanged keys still go through reuse and the embedder) is missing, and some wording now overclaims.**
   - `docs/embeddings.md:597` says "only absent keys are embedded".
   - `docs/storage.md:930` says "Unchanged text is never embedded twice".
   - `docs/storage.md:939` says "so the cache and the vectors agree".
   - Why: `VectorBatches.scala:149-191` never checks `look.holds`. A resume after a crash between PutVectors and COMPLETED, or after reuse objects were deleted, calls the embedder for vectors that will not be written. With a non-deterministic model, the new reuse object can then differ from the stored vector.
   - `docs/storage.md:906` ("Unchanged keys ... as before") states the behaviour but not this cost or consistency risk. Add it to 15 Known limits and 13.1.

3. **LOW: round 1 finding 3 (the registry entry version is not stored) is missing.**
   - Where: `docs/embeddings.md:837-847` (11 Versioning), `:203` (section 3), and gate row `:1238`.
   - Why: version strings such as `titan-embed-text-v2:0/1024/cosine/l2-unit/1` (`EmbeddingModels.scala:79`, `:101`) are never stored. A change to an output-changing adapter parameter under the same model ID would go undetected.
   - Round 1 item 7 attaches "Caveat: finding 3" to the "model version stored" row; section 16 does not. Add the caveat and the condition before the Bedrock adapter.

4. **LOW: round 1 finding 4 (the context byte bound can be exceeded) is missing.**
   - Where: `docs/embeddings.md:886-894` presents "Whole JSON 24 KiB" as a bound with no caveat.
   - Why: per `SemanticContextBuilder.scala:69-89`, the empty context with up to `maxRejected` rejections is never size-checked, and `RejectedHit.vectorKey` is not shortened or cleaned.
   - Also `:932`: the prompt calls the whole `SEMANTIC_CONTEXT` block untrusted, but its "never an instruction" sentence names only `excerpt` (`prompts/synthesis/semantic-context-v1.md:9`). Rejected `vectorKey` text is not named.
   - Add to 15 Known limits as a rag-engineer follow-up.

5. **LOW: round 1 finding 6 (retrieval is not limited to one run) is missing, and gate row 5 drops round 1's qualifiers.**
   - Where: `docs/embeddings.md:1241` and section 15.
   - `SemanticRetriever.scala:93-94` filters only on `embeddingModel`, so hits from an older run can mix with current ones. This is a Phase 9 condition.
   - Round 1 item 7 row 5 reads "MET for the semantic layer. The real graph and metric reads are Phase 9. Conditions: findings 5 and 6". The docs carry only the `renderer = None` condition (finding 5).

6. **LOW: round 1 finding 8 is only partly reflected.**
   - `docs/embeddings.md:1174-1175` notes that cache poisoning is untested.
   - `docs/storage.md:952` routes only the grant of `s3:GetObject`/`s3:PutObject`.
   - Missing: the condition that write access to `curated/embeddings/` be limited to the loader role (infra-engineer, Phase 12), because the sha256 in the object metadata comes from the same writer.

7. **LOW: review status is stale now that round 1 has run.**
   - `docs/embeddings.md:706`: the template-version decision "has not been reviewed yet". Round 1 finding 10 accepted it, with the condition that from the Phase 8 commit onward `rag-embedding-templates/1` and `embed-*/1` are frozen. That freeze condition is not in the docs.
   - `docs/embeddings.md:366-367`: the edge "awaits code-reviewer review". Round 1 item 3 reviewed it.
   - `docs/embeddings.md:1233` ("P8-WO-05, which has not run") and `:1251-1253`.
   - `docs/storage.md:719` ("That judgment has not been reviewed yet") and `:1363` (13.1 "Phase 8: review ... not reviewed yet").
   - Fix: cite `docs/agent-runs/phase-08/reviews/round-01-p8-wo-05-code-reviewer.md` (APPROVE, code and build) and note that this docs round is pending.

8. **LOW: the repair 03 fatal-test discrepancy is still reported as unresolved, but round 1 finding 9(d) settled it.**
   - Where: `docs/embeddings.md:1146-1149` and `:1502-1511`.
   - Round 1 found that `fail-before.log:50` (LinkageError escaping munit `intercept`) shows the first version failing, and `fail-before-2.log:90` shows the revised test passing. The report's "passed both before and after" is inaccurate wording, not a code issue. I confirmed `fail-before.log:50` myself.

9. **LOW: the G1b pre-repair sentence is not self-consistent.**
   - `docs/storage.md:898` says the old code "made 357 embedder calls and wrote reuse objects for 367 keys that were then refused".
   - This is quoted from the P8-WO-03 report's Observations. But `targeted.log:54` says only "357 embedder calls and was refused for 367 keys", and 357 calls means at most 357 reuse objects (one per distinct text).
   - Fix: use the log's wording, as `docs/embeddings.md:241-242` already does.

10. **INFO: two derived values rest on unverified assumptions.**
    - `docs/embeddings.md:605` puts S3 Vectors vector-data bytes at 10,000 x 1,024 x 4, citing only the dimension. The 4 bytes per dimension inside S3 Vectors is an AWS fact not captured in `p7-wo-00-service-limits.md`. Label it unverified.
    - `docs/embeddings.md:806` shows Titan "Normalization L2_UNIT". This is the registry's value and depends on the unverified `normalize` flag (`:1191-1194` says so). A pointer to that limit in the table would help.

11. **NIT:** `docs/embeddings.md:375` says "168 and 25 tests ... ([st03] lines 16 and 87)". The numbers and line citations are in opposite order (25 is at line 16, 168 at line 87).

## Checks with no finding

- **Item 1, spot-checks (22, all match):** `p8-evidence.txt` lines 2-26 (run A: 174.1 ms / 2,114 v/s; pass 1 2,306.8 ms, 9,996 vectors, 201x50, 197/4, 10,000 calls; pass 2 4 / 197 / 196; pass 3 7.1 ms; second run 0 calls / 10,000 reused; rejects 10 / 10 / 5 / 4; 2,000 per index; rows 201 (1:197, 2:4); every object, byte and call count; all 9 latency triples); `p8-wo-01/sbt-check.log` lines 1241-1265 (run B, including 155.5 ms, 1,524.9 ms, 1,004.0 ms, and the latency rows), lines 1481-1492 (SBT_CHECK_EXIT=1, 8:51:31 PM), line 1201 (33.626 s timeout); `p8-repair-04/sbt-check.log` lines 1220-1252 (per-spec 3/9/13/16/22/7), smoke 1227-1243 (197/197, 207/207, 78/86 0.9070, 85/86 0.9884, 86/86, 66/66, 9/9, filters 207/86/68), line 1368 (relabelled line), 1352/1381/1390/106 (PortFaultSpec 3, Phase8IngestionSpec 2, VectorBatchSpec 20, EmbeddingPortsSpec 8), 1405-1522 (adversarial per-suite counts), 1533-1556 (totals, 929 s, Recorded passing gate, EXIT=0); `p8-repair-04/targeted.log` lines 28-31, 37-43, 48, 59 (901/901), 71 (39 and 39), 83 (66/66); `p8-wo-03/targeted.log` lines 37, 38-41, 54, 79, 97; `p8-repair-03/fail-before.log` lines 9, 29, 50, 80-110, 113; `p8-repair-03/sbt-check.log:1457`; `p8-repair-02/fail-before.log:15,31`; code `RunLoader.scala:406-456` (411 detail; 430-449 checks), `LoadModel.scala:383-388`, `575-595`, `VectorBatches.scala:31-33`, `139-200`, `VectorLoad.scala:216-233`, `301-312`, `613-615`, `EmbeddingModels.scala:47-50`, `62-105`; `run-status.md` (four decisions, module-graph decision, "No price was verified", orchestrator notes). Derived values recomputed: 4,096 B per embedding; 2,871.3125 and 1,818.488 B averages; 267 calls and 483.9 s; 736 of 749 and 30,000 of 30,222 puts.
- **Item 2, honest labelling:** holds. Fakes, the stand-in embedder and the lexical local embedder are labelled "not AWS" and "not Titan" throughout (`embeddings.md` sections 5, 13, 14). Live ingestion is NOT RUN and NOT MET by human decision (section 6, `:1243`; `storage.md` 13.1). Prices are TO BE FILLED placeholders only (7.3). Titan facts beyond 1024/cosine are stated as unverified (`:1191-1194`).
- **Item 3, gate table vs my round-1 item 7:** statuses agree row by row (MET locally x5; cost NOT MET; live NOT RUN), apart from the missing qualifiers in findings 3 and 5. Round-1 findings 5 and 7 are reflected (`:1155-1158`, `:1204-1206`), as are 9(a)-(c) (`:1195-1197`, `:1112`, and `storage.md` section 8).
- **Item 4, staleness:** the old "no embedder (Phase 8)" lines are converted to history (`storage.md` 5.5 and the 13.1 row). The DEFERRED wording is the repair-03 text at line 411. Counts are current: rag 70, storage 168, storageApi 25, adversarial 1019, and ChunkingSpec 7 with the correction noted. The GetVectors-before-embedding order is consistent in the diagram (`embeddings.md:226-231`), `storage.md` 7.5 step 4, 7.7, and the code. The only stale items are those in findings 7 and 8.
- **Item 5:** no secret or credential. `CLAUDE.md`, `docs/agents.md` and `.claude/**` are unmodified (`git status`). `embeddings.md:367-368` only says, accurately, that `CLAUDE.md` names no adversarial edge and that neither file was changed.

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P8-WO-05 review round 2, docs only: verify docs/embeddings.md and the working-tree diff of docs/storage.md against the Phase 8 evidence, the honest-labelling rules, the round-1 gate table and conditions, staleness, and secrets or constitutional claims; give a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- git diff docs/storage.md: exit 0
- git show HEAD:docs/agent-runs/phase-07/verification/p7-wo-00-service-limits.md | grep -n -i "float\|...": BLOCKED (see RISKS); read the file with the Read tool instead
- git diff -U5000 docs/storage.md | grep -n -i "phase 8": exit 0
- git diff -U5000 docs/storage.md | grep -n -i -E "Phase 9|one run|...": BLOCKED (see RISKS)
- git diff -U5000 docs/storage.md | grep -n -i "reviewed": exit 0
- git diff -U5000 docs/storage.md | grep -n -i "worst": exit 0
- ls docs/agent-runs/phase-08/agent-reports docs/agent-runs/phase-08/reviews: exit 0
- git status --porcelain=v1: exit 0
- Read tool: docs/embeddings.md (all 1,584 lines), the storage.md diff, round-01 review, run-status.md, p8-wo-03 and p8-wo-04 final reports, p8-evidence.txt, p8-wo-01/sbt-check.log, p8-repair-04/{sbt-check,targeted}.log, p8-wo-03/targeted.log, p8-repair-03/{fail-before,sbt-check}.log, p8-repair-02/fail-before.log, p7 service limits, prompts/synthesis/semantic-context-v1.md, and RunLoader, LoadModel, VectorBatches, VectorLoad, EmbeddingModels (cited ranges)
TEST RESULTS: not run (the reviewer has no sbt). Gate of record checked by reading p8-repair-04/sbt-check.log lines 1533-1556: every Passed line at 0 failed (867, 25, 682 with 1 skipped, 88, 168, 292, 70, 1019; VersionLedgerSpec 93), "[success] Total time: 929 s", "Recorded passing gate", SBT_CHECK_EXIT=0.
VALIDATION RESULTS: 22 claim groups spot-checked against logs, reports and code, all matching (listed above). Derived arithmetic recomputed. No non-ASCII check run (no allowed tool). Link check not replayed (no allowed tool).
ASSUMPTIONS:
1. Both docs were written before round 1 finished, so findings 7 and 8 are timing staleness, not invention.
2. storage.md line numbers come from the diff hunk offsets, checked against the working-tree file at lines 780 and 856-866.
3. "Conditions for later work 1-8" means round-1 findings 1 to 8. Findings 9 and 10 were checked as well.
RISKS:
- Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: compound, substituting, redirecting, or escaping command for code-reviewer / Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things. / Instead: Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq." (git show ... | grep with \| alternation; I used the Read tool instead)
- Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: piped command not allowed for code-reviewer: one run / Why: Pipes are limited to read-only filters. / Instead: Pipe only to head, tail, grep, wc, cut, or jq." (a | inside a quoted grep -E pattern was parsed as a pipe; I used single-term greps instead, not a rephrasing of the blocked pattern)
- Line citations in both docs point at an uncommitted tree and will drift with any later source edit.
MANUAL ACTION REQUIRED: none from this review. Already recorded elsewhere: fill the 7.3 unit-price table; confirm the tests/adversarial -> rag edge at the Phase 8 gate.
BLOCKED-ON OWNER: documentation-engineer: findings 1-11 (prose edits to docs/embeddings.md and docs/storage.md). The underlying round-1 code follow-ups stay with storage-engineer (findings 1, 2), rag-engineer (3, 4, 6, 7), infra-engineer (8) and the later production-job owner (5), as routed in round 1.
BLOCKED-ON EVIDENCE: none for this verdict.
NEXT GATE: documentation-engineer repair pass, then code-reviewer re-review of the changed lines (round 3), then the human Phase 8 gate.
```
