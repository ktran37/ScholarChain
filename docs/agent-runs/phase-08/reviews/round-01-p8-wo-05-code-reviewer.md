# Phase 8 review round 1 (P8-WO-05, code and build): code-reviewer

Saved verbatim by the orchestrator on 2026-11-13 from the reviewer's final message (the reviewer has no write tools).

**Verdict: APPROVE** for code and build, Phase 8 review round 1 (P8-WO-05). None of the findings blocks this round. All are LOW or informational. Several are conditions to clear before the live Bedrock and S3 Vectors work or Phase 9.

I checked the gate of record myself: `verification/p8-repair-04/sbt-check.log` lines 1533-1556 show every project passing and `SBT_CHECK_EXIT=0`. The newest in-scope source file is from 00:24:21 on Nov 13, and the gate started at 00:25:14, so the log covers the current tree.

**Recommended next step:** send findings 1 and 2 to storage-engineer and findings 3, 4 and 6 to rag-engineer as tracked follow-ups. Then run the docs review round.

## Findings, most severe first

1. **LOW: the lease time limit for one embedding batch undercounts call time.** Owner: storage-engineer.
   - Where: `modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala:575-595`.
   - `vectorBatchGapMillis` allows 200 ms of call time once per retried call. `Retry.runWith` can make up to 5 attempts per call, so the call time can be counted up to 5 times.
   - Nothing enforces the 200 ms: the ports have no timeout.
   - At the defaults the true worst case is about 267 x (1.5 s + 5 x 0.2 s) + 30 s = 697.5 s. That is still under the 900 s lease, but the formula is not the upper bound its doc comment (LoadModel ~383-389) says it is.
   - Failure scenario: with a slow live embedder, or a larger `vectorBatchSize` that passes the check, a batch outlives the lease. Another loader then takes the same run while GetVectors and PutVectors are in flight.
   - Condition before the Bedrock adapter: multiply call time by `maxAttempts`, and give the adapter a per-call timeout no longer than that allowance.

2. **LOW: keys whose stored vector is unchanged still go through the embedder.** Owner: storage-engineer.
   - Where: `VectorBatches.scala:149-191`. `process` drops only refused keys. It never checks `look.holds(...)` before the cache lookup and the embedder.
   - Failure scenario: a resume after a crash between PutVectors and the COMPLETED write, or after a human deleted reuse objects.
     - The embedder is called for vectors that will not be written, which wastes Bedrock cost.
     - If Titan is not bit-for-bit deterministic, the newly stored reuse object differs from the stored vector. That breaks the promise that "the cache and the vectors agree" (`EmbeddingCache.scala:63-66`).
   - Fix: skip embedding for units where `look.holds` is true.

3. **LOW: the model registry version is not stored anywhere.** Owners: rag-engineer (adapter contract) and storage-engineer (if the key changes).
   - Where: `EmbeddingModels.scala:79` and `:101` define version strings such as `titan-embed-text-v2:0/1024/cosine/l2-unit/1`. Vectors store only `embeddingModel` = model ID (`VectorLoad.scala:160`). The reuse key is model ID plus dimension (`S3Layout.embeddingCache`).
   - Failure scenario: the Bedrock adapter changes a parameter that alters its output (for example `embeddingTypes`) under the same model ID. Old reuse objects are then reused, and old vectors count as "unchanged". A `normalize` change is harmless under cosine.
   - Condition before the Bedrock adapter: put every output-changing parameter into the `modelId` that storage sees, or into the reuse key.

4. **LOW: the semantic context's byte limit does not hold when rejections are large.** Owner: rag-engineer.
   - Where: `SemanticContextBuilder.scala:69-89`. The `empty` context, which already holds up to `maxRejected` rejections, is never size-checked.
   - `RejectedHit.vectorKey` (line 96) is not shortened or cleaned. The validator (`SemanticContext.scala:169-187`) checks only the length of `detail`.
   - Failure scenario: with `maxBytes = 2048`, eight rejected hits with long keys (S3 Vectors allows 1,024-byte keys) give a context over `maxBytes`. Those keys also reach the synthesis model as untrusted text, and `prompts/synthesis/semantic-context-v1.md:9` names only `excerpt` as untrusted.

5. **LOW: the loader still accepts no renderer (P8-WO-03 G3i).** Owner: whoever builds the production job (later phase). Recorded now.
   - Where: `VectorLoad.scala:305-306` and `RunLoader.scala` around 1181 (`inputs.renderer`).
   - With `renderer = None`, Spark's metric-stating `renderedText` is embedded into S3 Vectors. Only rag's admission check (TEMPLATE_UNSUPPORTED) keeps it out of the context.
   - Condition for the production job: always pass `TemplateRenderer`, with a test that pins this, or refuse `None` outside tests.

6. **LOW: semantic retrieval is not limited to one run.** Owner: rag-engineer (Phase 9 condition).
   - Where: `SemanticRetriever.scala:93-94` adds only the `embeddingModel` filter.
   - Failure scenario: vectors of an older run for the same subject are admitted next to the current run's vectors. Each hit is consistent on its own, but a question can mix runs.
   - Related: G4f, where one `researcherId` filter across all five indexes makes the whole retrieve fail.

7. **LOW: `Chunker.normalize` still uses the ASCII-only pattern.** Owner: rag-engineer.
   - Where: `Chunking.scala:139`, `[\s\p{Cntrl}]+`. NEL, U+2028 and U+2029 survive in chunk text.
   - No data path reaches it today. rag-engineer already reported it, and the fix needs a chunking version decision.

8. **LOW: reuse-cache integrity rests on bucket access alone.** Owner: infra-engineer (Phase 12 IAM).
   - Where: `EmbeddingCache.scala:108-118`. The sha256 in the object metadata is written by the same writer, so it catches corruption but not a well-formed wrong vector (test-engineer already listed this as a risk).
   - Acceptable only if write access to `curated/embeddings/` is limited to the loader role.

9. **INFO: gaps in evidence and provenance.**
   - (a) rag mutation 2 (switching off the text-hash admission check) was denied and never run. By reading, `SemanticContextSpec.scala:207-211` changes only the metadata `textHash`, so disabling the check would make that test fail. It is a real guard, but there is no executed fail-before log.
   - (b) The P8-REPAIR-04 assertions have no fail-before run. The old behaviour is shown elsewhere: `p8-repair-03/fail-before.log:80-89` (368 calls where 50 were expected) and the P8-WO-03 logs.
   - (c) P8-WO-01 has no executed fail-before log, because its specs use new APIs. The `LoadGuardSpec` N4 change is stricter, not weaker: ">= 368" became "== distinct texts".
   - (d) The P8-REPAIR-03 report says the fatal-error test "passed both before and after". `p8-repair-03/fail-before.log:50-74` shows it failing in the first run (a LinkageError escaping munit `intercept`). `fail-before-2.log:90` shows it passing with the revised test. The wording is inaccurate; no code issue.
   - (e) The P8-WO-01 timings that were never logged are already excluded by the orchestrator.
   - No assertion was weakened and no wrong behaviour was pinned. G1b, G2d and G7f now check the repaired contract, and G2d proves "no reuse across models" with a stronger setup.

10. **INFO: keeping the templates at version 1 after the cleaning change is acceptable.**
    - `EmbeddingTemplates.scala:61-67`. The rag module was untracked at HEAD 608973e and no vector exists outside in-memory tests.
    - From the Phase 8 commit onward, `rag-embedding-templates/1` and `embed-*/1` must be treated as frozen.

## What I verified (no finding)

- **Item 1, ingestion path:** batch IDs are content-hashed, and a COMPLETED batch with a different hash fails closed (`VectorBatches.scala:282-290`); batch rows are created only if absent and moved by version, with COMPLETED final and a hash mismatch refused (`RunLedger.scala` putBatch); STARTED is written before any embedding; resume skips COMPLETED batches; the budget leaves batches DEFERRED and the ledger step PARTIAL (RunLoader vectorEntry); the reuse cache is create-only, scoped by model and dimension, and refuses corrupt objects without replacing them; conflicts are checked before embedding (`VectorBatches.scala:139-156`); non-fatal throws are mapped to EMBEDDING_FAILED or RENDER_FAILED (`VectorLoad.scala:228-233` and `:310-312`), fatal errors are not caught; a model or dimension mismatch is refused before any write (`RunLoader.scala:430-449`); the metadata of any stored key is compared, `textHash` included, a mismatch is EXISTING_VECTOR_CONFLICT and is never replaced; the document is stored before its vector.
- **Item 2, rag:** templates are pure and versioned; the number policy states only TEXT, YEAR and WINDOW facts; withheld facts are always given a pointer (`MetricPointers.scala:123-126`), and the validator enforces it (`SemanticContext.scala:165-166`); the cleaning rule covers C0, DEL, C1 and the two separators, and removes bidi controls; chunking-v1 is license-gated and refuses rather than truncates; `embedderFor` refuses Titan; the local model ID is in the `local.` namespace; admission covers all 8 rejection reasons, including a full re-render check.
- **Item 3, module boundaries:** the only edge change in `build.sbt` is `rag % "compile->compile;test->test"` on the adversarial project; no production `dependsOn` changed; storageApi imports only core (`Embedding.scala:3-5`); the rag main sources import only `storage.api`; VersionLedgerSpec adds 5 tests that pin the edge; no `project/Versions.scala` or `project/Dependencies.scala` change, and no new library or version constant.
- **Item 4, ownership:** every path was written by its owner: `build.sbt` and `project/src/test/**` build-engineer; ExportSpec spark-engineer; `modules/storage/**` and `modules/storage-api/**` storage-engineer; `modules/rag/**` (including the vendored fixture, with provenance in `SOURCE.txt`) and `prompts/**` rag-engineer; `tests/adversarial/**/embedding/` test-engineer; `modules/core` unchanged.
- **Item 6, security:** no secret, credential, AWS SDK or AWS call, and nothing reads `.env*`. The two hook blocks were false positives on `u.key` and `f.key`, and neither was retried as a rephrased command.

## Item 7: README Phase 8 gate items

| Gate item | Local evidence |
|---|---|
| Same key never silently refers to different text | MET locally (G1a-G1e, VectorBatchSpec, admission TEXT_HASH_MISMATCH and KEY_MISMATCH) |
| Embedding model version stored | MET locally: model ID on every vector and in the reuse key (G2a, G2b-G2d). Caveat: finding 3 |
| Source text fetchable through its ordinary S3 pointer | MET against in-memory fakes only (G3a, 368/368); not against real S3 |
| Retrieval smoke tests pass | MET with the lexical local embedder; no Titan |
| Exact metrics come from graph or metric stores | MET for the semantic layer (number policy, fetch pointers, G5a-G5f). The real graph and metric reads are Phase 9. Conditions: findings 5 and 6 |
| Cost and object counts reported | Object counts MET (in-memory). Cost NOT MET (estimate only, docs round) |
| Bounded AWS ingestion of at least 10,000 vectors, with throughput, latency and index counts | NOT RUN (human decision). The 10,000-vector synthetic run and all timings are in-memory only |

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P8-WO-05 review round 1: read-only review of the Phase 8 code and build diff (storage ingestion, rag, module boundaries, ownership, evidence, security, gate items) against HEAD 608973e; docs excluded.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- git status --porcelain=v1 --untracked-files=all: exit 0
- ls -R docs/agent-runs/phase-08: exit 0
- grep -nE ... sbt-check.log: BLOCKED (see RISKS)
- ls -la verification/p8-repair-04: exit 0
- ls -laT (source mtimes, two calls): exit 0
- git -C <repo> diff --stat: BLOCKED (see RISKS)
- git -C <repo> diff build.sbt ExportSpec.scala: BLOCKED (see RISKS)
- git diff --stat: exit 0
- git diff build.sbt modules/spark/.../ExportSpec.scala: exit 0
- git show HEAD:build.sbt: exit 0
- git diff project/src/test/scala/VersionLedgerSpec.scala: exit 0
- git show HEAD:project/src/test/scala/VersionLedgerSpec.scala | grep -n -A8 "def mutate": exit 0
- git diff modules/storage-api: exit 0
- git diff RunLoader.scala, RunLedger.scala, LoadModel.scala: exit 0 each
- git diff LoadGuardSpec, DynamoLoadSpec, VectorLoadSpec: exit 0
- git diff TestKit.scala: exit 0
- ls -la (evidence dirs): exit 0
- git show HEAD:modules/storage/.../Retry.scala: exit 0
- .claude/hooks/validate-agent-files.sh --all: exit 0 (VALIDATION PASSED)
- Read tool on all in-scope source files, reports, and logs listed above
TEST RESULTS: not run (reviewer has no sbt). Gate of record verified by reading docs/agent-runs/phase-08/verification/p8-repair-04/sbt-check.log lines 1533-1556: Passed 867, 25, 682 (1 skipped), 88, 168, 292, 70, 1019; VersionLedgerSpec 93; "Recorded passing gate"; SBT_CHECK_EXIT=0. All in-scope source mtimes (latest 00:24:21, Nov 13) predate the gate start (2026-11-13T06:25:14Z = 00:25:14 local).
VALIDATION RESULTS: validate-agent-files.sh --all: VALIDATION PASSED (18 agents). No .claude/**, CLAUDE.md, docs/agents.md, .mcp.json, project/Versions.scala or project/Dependencies.scala change in git status.
ASSUMPTIONS:
1. The fake VectorIndex.putBatch overwrites, as real PutVectors does (SemanticContextSpec redirect uses it), so key safety rests on GetVectors-before-PutVectors under the run lease; I treated that Phase 7 design as accepted.
2. "Never committed" for the template-version decision is based on modules/rag/src/main/scala/org/ being untracked at HEAD 608973e.
3. The "1 passed" in p8-repair-03/fail-before-2.log is the revised fatal-error test; I did not see the intermediate test source.
4. Untracked files cannot be grepped with the allowlist; I read every new main source file in full, and the absence of AWS SDK use rests on that reading plus the unchanged libraryDependencies in build.sbt and the p8-wo-03a classpath report.
RISKS:
- Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: compound, substituting, redirecting, or escaping command for code-reviewer / Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things. / Instead: Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq." (on a standalone grep of sbt-check.log; I read the log with the Read tool instead)
- Hook block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff --stat / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. / Instead: Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner." (same block for `git -C ... diff build.sbt ...`; I used plain `git diff` from the repo working directory instead)
- Findings 1, 3 and 5 become real risks only when a Bedrock adapter or a production job exists; they are conditions for those steps.
MANUAL ACTION REQUIRED: the human confirms the test-scope edge tests/adversarial -> rag at the Phase 8 gate (as run-status.md requires).
BLOCKED-ON OWNER: none blocking. Follow-ups to route: storage-engineer (findings 1, 2; report wording in 9d); rag-engineer (findings 3, 4, 6, 7); infra-engineer, Phase 12 (finding 8); the later production-job owner (finding 5).
BLOCKED-ON EVIDENCE: none for this verdict. Missing for the gate as a whole: live bounded AWS ingestion (NOT RUN, human decision); cost estimate (docs round); executed fail-before runs for rag mutation 2 and the P8-REPAIR-04 assertions (recorded in finding 9).
NEXT GATE: docs review round (docs/embeddings.md, docs/storage.md), then the human Phase 8 gate.
```
