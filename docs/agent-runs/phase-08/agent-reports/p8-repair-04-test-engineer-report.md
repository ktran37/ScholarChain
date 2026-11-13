# P8-REPAIR-04 test-engineer final report

Saved verbatim by the orchestrator on 2026-11-13 (the marker path is abbreviated). Evidence copies: `../verification/p8-repair-04/`. This is the current-tree gate run for Phase 8.

## Summary
P8-REPAIR-04 is done and the full `sbt -batch check` passed (SBT_CHECK_EXIT=0, 929 s). The adversarial project is 1019/1019.

G2d now checks the new cost rule. It also still proves that embeddings are never reused across models, with a stronger setup than before. G1b's message is updated, and it gained assertions for the new rule. G7f now checks the repaired behaviour (no exception escapes the load) instead of only printing it. No production code was edited, and I found no new production defect.

## What changed (all in `P8KeyTextModelSpec.scala` and `P8AdversarialInputSpec.scala`)
- **G2d, the refused pass (first half).** The model is changed after a PARTIAL pass. The refusal checks are unchanged: EXISTING_VECTOR_CONFLICT "different model: embeddingModel" on all 367 stored keys, and the stored vectors stay byte-identical under the first model. The embedder is now called only for the texts of keys that were absent after pass 1: `e2.texts.toSet == absentTexts` and `e2.calls == absentTexts.size` (1 here). The second model's reuse objects are exactly those absent texts, so refused keys get 0 calls and no reuse object.
- **G2d, no reuse across models (second half, new setup).** Every reuse object of the first model is overwritten with unreadable bytes. All 356 of them are counted first: 357 distinct texts minus the 1 absent text. Then a second run ID (`run-...0004`) over the same 368 texts runs under a third model through `VectorBatches.ingest`. Results: the ingest completes, writes 368 vectors, and rejects nothing (any read of the first model's reuse path would have come back as EMBEDDING_CACHE_INVALID); the embedder is called 357 times on 357 distinct texts; the third model has 357 reuse objects of its own; `reused` equals the reuse within the third model only (perBatch - distinct).
- **G1b.** The message now says "the GetVectors conflict check runs before the embedder, so refused keys cost no call". New assertions: the embedder texts are exactly the revised texts of the keys absent after pass 1, the call count equals their number, and no reuse object exists for the revised text of any refused key. All existing assertions are kept.
- **G7f.** Renamed: "...is RENDER_FAILED / EMBEDDING_FAILED, does not escape the load, and the next loader proceeds". It no longer pins an escape. It asserts: a renderer throwing IOException gives Success, PARTIAL and [RENDER_FAILED], and the next load by the same loader COMPLETES with the correct text; an embedder throwing IllegalStateException gives Success, PARTIAL and only EMBEDDING_FAILED; another loader then COMPLETES at once (the lease is not left held), and the document gets stored. Observed: "renderer throwing java.io.IOException -> PARTIAL Vector(RENDER_FAILED)", "next load by the same loader -> COMPLETED", "embedder throwing IllegalStateException -> PARTIAL Vector(EMBEDDING_FAILED)", "then another loader -> COMPLETED".

```text
STATUS: DONE
OWNER: test-engineer
WORK ORDER: P8-REPAIR-04: update adversarial G2d to the P8-REPAIR-03 contract (embedder calls only for keys absent after pass 1; refused keys 0 calls and no reuse object) while still proving no reuse across models; update the G1b message; make G7f reflect the new behaviour without pinning escapes; tests/** only; targeted run and full sbt check.
FILES CREATED: none (logs, gitignored: tests/adversarial/target/p8-repair-04/{targeted.log, sbt-check.started, sbt-check.log})
FILES MODIFIED:
- tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8KeyTextModelSpec.scala (G1b, G2d)
- tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8AdversarialInputSpec.scala (G7f)
COMMANDS RUN:
- cat/sed of docs/agent-runs/phase-08/agent-reports/p8-repair-03-storage-engineer-report.md; grep of my specs (read-only): exit 0
- sbt -batch "adversarial/Test/scalafmt" "adversarial/Test/scalafmtCheck" "adversarial/testOnly org.scholarchain.adversarial.embedding.* org.scholarchain.adversarial.storage.P7LoaderContentionSpec": exit 0
- git status --short tests; LC_ALL=C grep for non-ASCII in my specs (0 in each file): read-only
- sbt -batch check (background, log tests/adversarial/target/p8-repair-04/sbt-check.log, started 2026-11-13T06:25:14Z): SBT_CHECK_EXIT=0
- python3 -I wait loops that only read the log
TEST RESULTS:
- Targeted: "[info] Passed: Total 66, Failed 0, Errors 0, Passed 66". Suites: P8RetrievalThroughLoaderSpec 7, P8AdversarialInputSpec 12, P8KeyTextModelSpec 10, P8MetricBoundarySpec 6, P8ReloadResumeSpec 6, P8FetchAdmissionSpec 9, P7LoaderContentionSpec 16; 0 failed in each.
- Full sbt -batch check, real tail:
    [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
    [info] Passed: Total 25, Failed 0, Errors 0, Passed 25
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    [info] Passed: Total 168, Failed 0, Errors 0, Passed 168
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 70, Failed 0, Errors 0, Passed 70
    [info] Passed: Total 1019, Failed 0, Errors 0, Passed 1019
    [success] Total time: 929 s (0:15:29.0), completed Nov 13, 2026, 12:40:48 AM
    Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total 0.187s
    [info] Passed: Total 93, Failed 0, Errors 0, Passed 93
    [success] Total time: 1 s, completed Nov 13, 2026, 12:40:49 AM
    [info] Recorded passing gate: (the test marker under .claude/)
    SBT_CHECK_EXIT=0
  No "==> X" line anywhere in the log. G3h and G7c (rag repair 02) pass.
VALIDATION RESULTS:
- scalafmtCheck clean (targeted run and the gate's format checks); only P8KeyTextModelSpec was re-wrapped.
- My specs remain ASCII-only.
- git status: only tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/ (untracked, mine) under tests/.
- Provenance unchanged: same input (run-9e35908d2405e70f02d7e11b7fb56137, snapshot-2026-11-05, sha256 5b474b7f...), rules storage-loader/5 + rag-embedding-templates/1 + local model/1024, in-memory fakes only; counts above come from the logs.
ASSUMPTIONS:
1. Corrupting the first model's reuse objects and requiring zero EMBEDDING_CACHE_INVALID rejections is valid evidence that the other model's path never reads them: storage's EmbeddingCache rejects such an object on any read.
2. Asserting the new G7f outcomes checks storage-engineer's documented P8-REPAIR-03 contract. Fatal errors and throws from other ports still escape by design, and P7LoaderContentionSpec covers that (16/16 pass).
3. These new assertions have no fail-before run against pre-repair code. The pre-repair behaviour (357 calls, the escapes) was observed in my P8-WO-03 run and in storage-engineer's fail-before logs.
RISKS:
- No hook or permission block in this run. The Stop-hook marker was recorded by the passing check ("Recorded passing gate").
- Stale wording outside my territory, as storage-engineer reported: docs/storage.md lines 509, 1274 and 1589-1590 (documentation-engineer).
- No AWS or Bedrock call; in-memory fakes only.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none for this repair. Carried, not blocking: documentation-engineer to fix the docs/storage.md wording above.
BLOCKED-ON EVIDENCE: none for this repair. Live AWS ingestion and Bedrock: NOT RUN (human decision).
NEXT GATE: Exact pass and fail report (test-engineer primary gate); then the orchestrator's evidence assembly and code-reviewer review (P8-WO-05), and the human Phase 8 gate.
```
