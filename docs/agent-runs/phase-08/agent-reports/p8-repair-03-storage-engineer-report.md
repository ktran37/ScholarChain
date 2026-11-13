# P8-REPAIR-03 storage-engineer final report

Saved verbatim by the orchestrator on 2026-11-13 (the marker path in the Stop-hook quote is abbreviated). Evidence copies: `../verification/p8-repair-03/`.

**Summary.** All three fixes are made, and each new test fails before and passes after. The full `sbt -batch check` still fails, by exactly one test: adversarial `P8KeyTextModelSpec` G2d. That test belongs to test-engineer, and it expects the old behaviour that fix 2 removes (re-embedding every text for keys that are then refused). I did not edit it. Recommended next step: route the G2d change below to test-engineer, then run the full check again.

`VectorLoad.metadata` is not changed. Its body is the same; it only moved down 5 lines, so rag's mirror of lines 168-190 is now lines 173-195.

```text
STATUS: PARTIAL
OWNER: storage-engineer
WORK ORDER: P8-REPAIR-03: (1) G7f: a non-fatal Embedder throwable or a non-Runtime DocumentRenderer exception must not escape RunLoader.load while the run lease is held; map it to EMBEDDING_FAILED / RENDER_FAILED (batch FAILED, retried next pass), use NonFatal, and do not leave the lease held for 900 s. (2) G1b: check existing-vector conflicts (GetVectors and the textHash/model comparison) before calling the embedder or writing reuse objects; refusals unchanged; tests with call counts. (3) Fix the stale DEFERRED detail (RunLoader ~408) and the "transient" evidence label in Phase8IngestionSpec. Verify with storageApi/test, storage/test, the adversarial embedding suite (50/50) and a full sbt check.
FILES CREATED:
- modules/storage/src/test/scala/org/scholarchain/storage/load/PortFaultSpec.scala (3 tests, G7f)
FILES MODIFIED:
- modules/storage/src/main/scala/org/scholarchain/storage/load/VectorLoad.scala: `embedded` (about line 222) wraps `embed` in `NonFatal`, which becomes `EmbedError.Unavailable("the embedder threw <t> (outside its port contract)")`. `rendered` (about line 312) now catches `NonFatal` instead of `RuntimeException`, which becomes `RenderError.Failed`. New `Existing` and `existing()` (about lines 503 and 535) do the GetVectors lookup and expose `refusal` and `holds`. `write` takes `known: Option[Existing] = None`; when it is None, write does its own GetVectors as before. Doc comments updated.
- modules/storage/src/main/scala/org/scholarchain/storage/load/VectorBatches.scala: `process` calls `VectorLoad.existing` on all ready units BEFORE the cache lookup and the embedder. Conflicting keys and keys whose state is unknown are refused at that point, with the same reason and detail text as before, and are never embedded or cached. The same lookup is passed to `write`, so GetVectors runs once per batch, not twice. `apiCalls` and `retries` include the lookup. Object comment updated.
- modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala: the DEFERRED detail now reads "no embedder given: an S3_VECTORS load needs LoadInputs.embedder" (line 413). "Phase 8" was removed from the LoadInputs doc. The DynamoDB and vector entry bodies became local defs `dynamoEntry` and `vectorEntry`, called with `foreach`; their behaviour is the same.
- modules/storage/src/test/scala/org/scholarchain/storage/load/VectorBatchSpec.scala: 2 new G1b tests.
- modules/storage/src/test/scala/org/scholarchain/storage/load/Phase8IngestionSpec.scala: `transient` renamed to `unavailable`; it now asserts the detail ends with "injected failure". The evidence line now reads "(b) injected EmbedError.Unavailable rejections resolved by resume: EMBEDDING_FAILED=4 (pass 1; not retried within the pass)".
- modules/storage-api/src/main/scala/org/scholarchain/storage/api/Embedding.scala: wording only. The Embedder and DocumentRenderer docs say adapters must not throw, and that the loader treats a non-fatal throwable as Unavailable or Failed only as a guard.
COMMANDS RUN:
- sbt -batch "storage/testOnly ...PortFaultSpec ...VectorBatchSpec -- *G7f* *G1b* *safety*" (old code, fail-before): exit 1
- sbt -batch "storage/testOnly org.scholarchain.storage.load.PortFaultSpec" (old code, fail-before): exit 1
- sbt -batch storageApi/test storage/test: exit 0
- sbt -batch "adversarial/testOnly org.scholarchain.adversarial.embedding.*": exit 1 (G2d only)
- sbt -batch check (run 1): exit 1 (scalafmtCheck failed on VectorLoad.scala)
- sbt -batch storageApi/scalafmt storageApi/Test/scalafmt storage/scalafmt storage/Test/scalafmt: exit 0 (re-wrapped VectorLoad.scala only)
- sbt -batch check (run 2): exit 1 (G2d, plus P7LoaderContentionSpec test 5, which my extra safety net broke; removed, see ASSUMPTIONS 3)
- sbt -batch storage/Test/scalafmt storage/scalafmt: exit 0 (re-wrapped PortFaultSpec.scala only)
- sbt -batch storageApi/scalafmtCheck storageApi/Test/scalafmtCheck storage/scalafmtCheck storage/Test/scalafmtCheck storageApi/test storage/test: exit 0
- sbt -batch "adversarial/testOnly org.scholarchain.adversarial.embedding.* org.scholarchain.adversarial.storage.P7LoaderContentionSpec": exit 1 (G2d only; contention 16/16)
- sbt -batch check (final, background, log modules/storage/target/p8-repair-03/sbt-check.log, started 2026-11-13T05:56:24Z): SBT_CHECK_EXIT=1
TEST RESULTS:
Fail-before (old main code, logs fail-before.log and fail-before-2.log):
- G7f embedder test: "==> X ...PortFaultSpec.G7f: an embedder throwing IllegalStateException ... java.lang.IllegalStateException: injected" (thrown out of RunLoader.load via VectorBatches.process and RunLoader.write)
- G7f renderer test: "==> X ...G7f: a renderer throwing a checked IOException ... java.io.IOException: injected checked"
- G1b renderer test: "VectorBatchSpec.scala:546 assertEquals(e2.calls, absentTexts.size) ... Obtained 368, expected 50"
- G1b GetVectors test: "VectorBatchSpec.scala:563 ... Obtained (10, 10), expected (0, 0)"
- The fatal-error test passed both before and after. It is a regression guard showing a LinkageError is never caught, not a fail-before test.
Pass-after:
- storageApi: "Passed: Total 25, Failed 0". storage: "Passed: Total 168, Failed 0". PortFaultSpec 3/3, VectorBatchSpec 20/20, Phase8IngestionSpec 2/2.
- Adversarial G7f observations after the fix: "renderer throwing java.io.IOException -> PARTIAL Vector(RENDER_FAILED)"; "next load by the same loader -> COMPLETED"; "embedder throwing IllegalStateException -> PARTIAL Vector(EMBEDDING_FAILED)"; "then another loader -> COMPLETED".
- Adversarial G1b observation after the fix: "pass 2 (renderer changed) made 1 embedder calls and was refused for 367 keys" (it was 357 calls). The G1b assertions still pass.
- Adversarial embedding suite: 49/50, NOT 50/50. P8KeyTextModelSpec.G2d fails at line 313, `assertEquals(e2.calls, distinct)`: "Obtained 1, expected 357".
Final full check, real tail:
  [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
  [info] Passed: Total 25, Failed 0, Errors 0, Passed 25
  [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
  [info] Passed: Total 70, Failed 0, Errors 0, Passed 70
  [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
  [info] Passed: Total 168, Failed 0, Errors 0, Passed 168
  [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
  [error] Failed: Total 1019, Failed 1, Errors 0, Passed 1018
  [error] Failed tests:
  [error]   org.scholarchain.adversarial.embedding.P8KeyTextModelSpec
  [error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
  [error] Total time: 961 s (0:16:01.0), completed Nov 13, 2026, 12:12:29 AM
  SBT_CHECK_EXIT=1
The only failing test is G2d. Formatting and compile pass for every module. rag's tests passed inside this check.
VALIDATION RESULTS:
- scalafmtCheck passes for storageApi and storage (main and test) and in the final full check.
- Refusals are unchanged. The adversarial G1b, G1c, G2d (refusal part, lines 301-310), G6 and G7 tests pass. The VectorBatchSpec gate tests pass with the same EXISTING_VECTOR_CONFLICT and READ_FAILED reasons and detail text.
- When no key is refused, the GetVectors calls are the same as before: same keys, same per-index grouping, at most 100 keys per call.
- Provenance: no new data transformation. Evidence logs are in modules/storage/target/p8-repair-03/. Rule version: the loader rule constant was not changed.
ASSUMPTIONS:
1. An embedder throwable is treated as `Unavailable`, which is not retried within the pass. This matches the work order's "existing failure path, retried next pass".
2. Unchanged keys (stored with the same metadata) still go through embedding reuse as before. Only refused keys skip the embedder. This keeps the reuse counters the same for the G6 resume tests.
3. I first added a general NonFatal safety net in RunLoader.write that released both leases on a throw from any port. Full check run 2 showed it breaks adversarial P7LoaderContentionSpec test 5 ("crash holding both leases ..."). That test deliberately models a crashed process as an IllegalStateException from submit, and expects the load to throw and the leases to stay held until they expire. The work order named only the embedder and the renderer, so I removed the safety net and its 2 tests. Contention now passes 16/16. Throws from the other ports still escape by design.
4. The rejection order inside a batch is: input rejections, then embedding rejections, then the early refusals (where `write` used to report conflicts), then document and PutVectors failures.
RISKS:
- No hook or permission block on any tool call. The Stop hook verify-tests-ran.sh blocks stopping ("the test marker is older than your source changes. ... Run: sbt check and fix failures before stopping."). It stays blocked until a full check passes, which needs the G2d change. I did not touch the marker.
- A fatal error (for example a LinkageError) from the embedder or renderer, or any throw from the other ports, still escapes with the run lease held until it expires (900 s). This is intended, and the contention test pins it.
- GetVectors now runs before embedding, so more time passes between GetVectors and PutVectors within one batch. Keys are run-scoped and protected by the run lease, which is renewed before each batch, so this is an accepted, bounded window.
- Stale text elsewhere, not mine: docs/storage.md lines 509, 1274 and 1589-1590 quote the old DEFERRED wording, and line 1590 quotes RunLoader line 408. The adversarial G1b println still says "the embedder is called before the GetVectors conflict check".
- No AWS, Bedrock or live call was made. In-memory fakes only.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER:
- test-engineer: P8KeyTextModelSpec.scala, test "G2d: after a PARTIAL pass, another model under the same keys is refused (different model: embeddingModel); its embeddings are never reused across models". Line 313 `assertEquals(e2.calls, distinct)` pins the old cost behaviour (357 calls, including calls for the 367 keys that are then refused). Expected change: assert calls equal to the distinct texts of the keys that are absent after pass 1. That is 1 here (the victim key), and the run now gives 1. Line 314, the cache-under-other-model check, should then hold. If G2d must still prove "no reuse across models", it needs another setup, for example a second run ID over the same texts under the other model with every text re-embedded. Also optional: update the G1b println wording.
- documentation-engineer (wording only): update docs/storage.md lines 509, 1274 and 1589-1590 to the new DEFERRED detail (now RunLoader.scala line 413), the "transient" note, and say that G7f and G1b are fixed in P8-REPAIR-03.
- rag-engineer (information only): VectorLoad.metadata is unchanged; its body moved from lines 168-190 to lines 173-195.
BLOCKED-ON EVIDENCE: a passing full `sbt -batch check` (latest SBT_CHECK_EXIT=1, from G2d only). Bounded live load test: NOT RUN.
NEXT GATE: test-engineer repair of G2d, then a full `sbt -batch check`, code-reviewer review (P8-WO-05), and the human Phase 8 gate.
```
