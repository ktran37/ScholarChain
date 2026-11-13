# P8-WO-03 test-engineer final report

Saved verbatim by the orchestrator on 2026-11-12. Evidence copies: `../verification/p8-wo-03/` (from `tests/adversarial/target/p8-wo-03/`). The marker path in the Stop-hook quote is abbreviated.

## Summary
I wired rag's real `TemplateRenderer` and `LocalHashEmbedder` (local.scholarchain-feature-hash-v1, 1024, cosine) into storage's real `RunLoader` over storage's in-memory fakes, using the real 368-summary Phase 7 sample. I then put rag's real `SemanticRetriever`, `SemanticDocuments.fetch` and `SemanticContextBuilder` on top. That is 50 new tests in 6 specs plus a kit, all under `tests/**`.

All six gate properties hold end to end. 48 tests pass. 2 tests fail on purpose: each is named "DEFECT (rag-engineer, LOW)" and shows a real rag defect. Because of these two, the full `sbt -batch check` exited 1 (SBT_CHECK_EXIT=1). Every other project passed, and so did the 969 earlier adversarial tests. The Stop hook will keep blocking until rag-engineer fixes the two defects and a full check passes.

Recommended next step: send the two LOW findings to rag-engineer, then rerun `sbt -batch check`.

## Gate property table (targeted run, then confirmed in the full check)
| # | Property | Tests | Result |
|---|---|---|---|
| 1 | Same key never silently refers to different text | P8KeyTextModelSpec G1a (COMPLETED reload with other text or template version: ALREADY_LOADED, 0 writes, renders or embeds), G1b (after a PARTIAL pass, other text: EXISTING_VECTOR_CONFLICT "different text: textHash" for all 367 stored keys, vectors and documents byte-identical; the reverse direction is refused too), G1c (template version bump: conflict names templateVersion), G1d (changed run content: RUN_MISMATCH after COMPLETED, RUN_CONTENT_CHANGED while PARTIAL, nothing written), G1e (same key with other text in one pass: DUPLICATE_VECTOR_KEY, first text kept) | PASS |
| 2 | Model version stored; model or dimension mismatch refused | G2a (all 368 vectors carry embeddingModel and a rag template; each embedding equals its reuse object `/<model>/1024/`), G2b (other model ID, an embedder claiming the Titan ID, or a Titan config served by the local embedder: REFUSED CONFIGURATION embeddingModel, 0 calls, 0 mutations), G2c (dimension 512: CONFIGURATION vectorDimension; indexes of another dimension: INDEX_MISMATCH), G2d (other model after PARTIAL: "different model: embeddingModel", no reuse across models), G2e (retriever returns only query-model vectors even when another model's identical vectors tie at distance 0) | PASS |
| 3 | Text fetchable via ordinary S3 `textRef`, hash matches; rag admits it and rejects tampering | P8FetchAdmissionSpec G3a (368/368 fetched; key, index, run, summary, document and hash match), G3b (368 queries, all hits admitted, 0 rejected), G3c control, G3d TEXT_HASH_MISMATCH, G3e KEY_MISMATCH (swapped document, redirected textRef), G3f TEMPLATE_MISMATCH (summary changed, metadata version changed), G3g missing, non-S3 or unreadable document never admitted, G3i Phase 7 vectors (no renderer) and Spark-text documents never admitted | PASS |
| 3 | (label) | G3h DEFECT: a document that is read but invalid is labelled DOCUMENT_UNAVAILABLE, not DOCUMENT_INVALID | FAIL (finding 1) |
| 4 | Retrieval smoke through the real loader; TestLoad mirror drift | P8RetrievalThroughLoaderSpec G4a counts 207/66/86/9/0; G4b name recall@1 197/197, name+window 207/207; G4c community 66/66, path 9/9, paper 78/86 at @1, 85/86 same title, 86/86 at @3 (rag's baselines reproduced exactly); G4d researcherId and window filters exact; G4e componentId, communityId, source, venueId, researcherIds and pathStatus filters exact; G4f SemanticRetriever with a filter; G4g mirror vs loader | PASS |
| 5 | No metric from the semantic layer; every withheld fact has fetchFrom | P8MetricBoundarySpec G5a (no stray number in the 368 embedded texts), G5b (metadata numbers are only window, year and templateVersion), G5c (context JSON numbers only in rank, templateVersion, retrievalDistance and omitted counts; no metric value in any string), G5d (every INTEGER or DECIMAL fact withheld and pointed to), G5e (901 distinct DynamoDB pointers name real loader tables and keys; 901/901 resolve to items the same load wrote), G5f (publicationCount of all 207 profiles equals the researcher-metrics record) | PASS |
| 6 | Idempotent reload and resume | P8ReloadResumeSpec G6a (ALREADY_LOADED, 0 writes, renders or calls), G6b (second run ID over the same texts: 0 embedder calls, 368 written), G6c (full loader on fresh tables and indexes, shared S3: 0 calls), G6d (injected Unavailable: 1 batch FAILED, resume makes exactly 1 call and COMPLETES, ledger attempts {1:7, 2:1}, third load ALREADY_LOADED), G6e (transient errors retried in the pass), G6f (budget of 100: 3x DEFERRED then COMPLETED, result identical to a one-pass load) | PASS |
| 7 | Other adversarial inputs | P8AdversarialInputSpec G7a and G7a2 (8,192-character bound loaded whole; one over is RECORD_INVALID or RENDER_INPUT_INVALID, never truncated), G7b (C0, DEL and CR/LF removed), G7d (RenderError.Failed or a thrown RuntimeException gives RENDER_FAILED and resumes), G7e (another summary's document or a wrong hash gives DOCUMENT_INVALID), G7f (observation), G7g (Spark template v2 gives RENDER_INPUT_INVALID), G7h (identical line folded; ID moved to another index's subject is RECORD_INVALID; one index per key), G7i (357 distinct texts for 368 summaries; shared embedding, distinct keys and documents), G7j (metadata over the bound is VECTOR_METADATA_INVALID before embedding; at the bound it loads; 64-character templateId), G7k (short, NaN or zero embedding is EMBEDDING_INVALID, never cached, resume completes) | PASS |
| 7 | (control characters) | G7c DEFECT: U+0085 NEL and U+2028/U+2029 pass rag's `clean` | FAIL (finding 2) |

## Findings
1. **rag-engineer, LOW (G3h).** `SemanticDocuments.fetch` validates through `Contracts.read`, so a document that is readable but breaks a rule comes back as `Left`. `SemanticContextBuilder` then labels it DOCUMENT_UNAVAILABLE ("could not be read"), and its DOCUMENT_INVALID branch can't be reached through `SemanticRetriever`. The hit is still rejected; only the label is wrong. Failure scenario: tamper `vectorKey` in a stored semantic-context object and run a query; the result is `Some(DOCUMENT_UNAVAILABLE)` where `Some(DOCUMENT_INVALID)` is expected.
2. **rag-engineer, LOW (G7c).** `EmbeddingTemplates.clean` uses `[\s\p{Cntrl}]+`. In java.util.regex `\p{Cntrl}` covers ASCII only, so U+0085 NEL (a C1 control and a line terminator), U+2028 and U+2029 survive into the embedded text, the stored document and the excerpt the synthesis agent reads. This breaks the promise that "a value can never inject line structure". Observed embedded text (escaped here): `Researcher profile: Ann\u0085Lee Line two Para‮reversed. ...`. U+202E (bidi override) is also kept; that is recorded as an observation only.

## Observations (recorded, not failing)
- **TestLoad drift (rag-engineer, LOW).** Routing, document bytes and vector values are identical for 368/368 summaries, with 0 differing values. The mirror leaves out keys that storage writes: `componentId` (207 vectors), `source` (86), `venueId` (68). rag's own tests therefore never filter on those keys; G4e covers them against the real loader.
- **G7f (storage-engineer, LOW robustness).** These are outside the port contracts, which say renderers and embedders never throw. A renderer throwing a checked `IOException` escapes `RunLoader.load`; the same loader's next load COMPLETES. An embedder throwing `IllegalStateException` also escapes, and another loader is then REFUSED `LOAD_IN_PROGRESS_ELSEWHERE` until the lease expires, 900 s later. `VectorLoad.rendered` catches only `RuntimeException`, and the embedder call has no guard at all. The future Bedrock adapter must wrap every SDK exception.
- **G1b (storage-engineer, cost).** A changed renderer over a PARTIAL run made 357 embedder calls and wrote reuse objects for 367 keys that were then refused, because the embedder runs before the GetVectors conflict check. This would be Bedrock cost in a live run.
- **G3i (later composition root).** The loader still accepts `renderer = None` (or any renderer), so Spark's metric-stating text can be embedded into S3 Vectors. Only rag's admission keeps it out of the context: 0 hits, all rejected.
- **G4f.** One `researcherId` filter over all five indexes makes the whole retrieve fail ("not filterable: researcherId"), because the key exists only on the researcher and community indexes. Callers must pass matching index IDs.
- **G7g.** A new Spark template version is rejected as input-invalid and the run still COMPLETES; only the rejected-record file shows it.
- The topic index declares `institutionId`, but nothing fills it (there is no topic producer yet).
- 11 summaries share text with another summary, for example same-name researchers in one window ("Ying Liu", "Jiwen Liu"). Name lookups can't tell them apart without a `researcherId` filter. The sample includes the documented SYNTHETIC ORCID records ("A. Synthetica", "Chidi Example"; see `datasets/schemas/orcid.md`).

```text
STATUS: PARTIAL
OWNER: test-engineer
WORK ORDER: P8-WO-03: cross-module adversarial tests under tests/** wiring rag's TemplateRenderer and LocalHashEmbedder (local.scholarchain-feature-hash-v1, 1024, cosine) into storage's real RunLoader/VectorLoad over in-memory fakes with the real Phase 7 sample; probe the Phase 8 gate properties 1-7; targeted run and full sbt check.
FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8Kit.scala
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8KeyTextModelSpec.scala (10 tests)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8FetchAdmissionSpec.scala (9 tests)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8RetrievalThroughLoaderSpec.scala (7 tests)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8MetricBoundarySpec.scala (6 tests)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8ReloadResumeSpec.scala (6 tests)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/embedding/P8AdversarialInputSpec.scala (12 tests)
- Logs (gitignored target): /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/target/p8-wo-03/{compile-1.log, compile-2.log, run-1.log ... run-4.log, targeted.log, sbt-check.started, sbt-check.log}
FILES MODIFIED: none (git status: only the new untracked tests/adversarial/.../embedding/ directory under tests/)
COMMANDS RUN:
- sbt -batch "adversarial/Test/compile": exit 0 (twice); once exit 1 (my own name clash, fixed)
- sbt -batch "adversarial/testOnly ...P8KeyTextModelSpec": exit 1 (my wrong G1d expectation; the loader's documented code is RUN_MISMATCH, fixed)
- sbt -batch "adversarial/testOnly org.scholarchain.adversarial.embedding.*": exit 1 (my bugs: an infinite-iterator OOM in G7a and a wrong `reused` counter expectation in G6b/G6c, fixed; G3h DEFECT)
- sbt -batch "adversarial/testOnly ...P8AdversarialInputSpec ...P8ReloadResumeSpec": exit 1 twice (G7c DEFECT; my G7a redesign, fixed)
- sed -i on my own new test file (removed raw Unicode characters the Write tool had inserted; the source is now ASCII-only): exit 0
- sbt -batch "adversarial/Test/scalafmt" "adversarial/Test/scalafmtCheck" "adversarial/testOnly org.scholarchain.adversarial.embedding.*": exit 1 (48/50, the 2 DEFECT tests)
- sbt -batch check (background, log tests/adversarial/target/p8-wo-03/sbt-check.log): SBT_CHECK_EXIT=1
- read-only: cat, sed -n, grep, ls, wc, shasum, od, git status, git diff build.sbt, date; python3 -I wait loops that read the log only
TEST RESULTS:
- Targeted: "adversarial/testOnly org.scholarchain.adversarial.embedding.*": "Failed: Total 50, Failed 2, Errors 0, Passed 48". Per suite: P8RetrievalThroughLoaderSpec 0/7 failed, P8AdversarialInputSpec 1/12 failed, P8KeyTextModelSpec 0/10, P8MetricBoundarySpec 0/6, P8ReloadResumeSpec 0/6, P8FetchAdmissionSpec 1/9.
- Failing (both production defects, owner rag-engineer, LOW, left failing on purpose):
  - org.scholarchain.adversarial.embedding.P8FetchAdmissionSpec "G3h DEFECT (rag-engineer, LOW): ..."; obtained Some(DOCUMENT_UNAVAILABLE), expected Some(DOCUMENT_INVALID)
  - org.scholarchain.adversarial.embedding.P8AdversarialInputSpec "G7c DEFECT (rag-engineer, LOW): ..."; "line terminators in the embedded text: Researcher profile: Ann\u0085Lee Line two Para‮reversed. Coauthorship window 2010-2029." (escaped here)
- Full sbt -batch check, real tail (started 2026-11-13T04:49:18Z):
    [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
    [info] Passed: Total 62, Failed 0, Errors 0, Passed 62
    [info] Passed: Total 25, Failed 0, Errors 0, Passed 25
    [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
    [info] Passed: Total 163, Failed 0, Errors 0, Passed 163
    [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
    [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
    ==> X org.scholarchain.adversarial.embedding.P8AdversarialInputSpec.G7c DEFECT (rag-engineer, LOW): ...
    ==> X org.scholarchain.adversarial.embedding.P8FetchAdmissionSpec.G3h DEFECT (rag-engineer, LOW): ...
    [error] Failed: Total 1019, Failed 2, Errors 0, Passed 1017
    [error] Failed tests:
    [error] 	org.scholarchain.adversarial.embedding.P8AdversarialInputSpec
    [error] 	org.scholarchain.adversarial.embedding.P8FetchAdmissionSpec
    [error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
    [error] Total time: 945 s (0:15:45.0), completed Nov 12, 2026, 11:05:07 PM
    SBT_CHECK_EXIT=1
  Adversarial 1019 = 969 earlier (all pass) + 50 new. The scalafmt checks in the gate passed.
VALIDATION RESULTS:
- scalafmt: adversarial/Test/scalafmt reformatted my 7 files; scalafmtCheck clean; the gate's format checks passed.
- Source is ASCII-only (LC_ALL=C grep for non-ASCII: none).
- Provenance: each spec prints "P8-WO-03 PROVENANCE" lines naming the dataset and run (run-9e35908d2405e70f02d7e11b7fb56137, snapshot-2026-11-05), the input sha256 5b474b7f6efb90d98c1664910a801f6a192ebbb3f1db5f8a38be8d8825fdcd06 (storage's copy and rag's copy are identical, checked with shasum), the input path, the rules (storage-loader/5 + rag-embedding-templates/1 + local.scholarchain-feature-hash-v1/1024), output (in-memory fakes only) and counters. Every number in this report comes from the logs listed above.
- Build edge checked read-only: build.sbt has `rag % "compile->compile;test->test"` on adversarial.
ASSUMPTIONS:
1. The P8-WO-03a build-engineer report is not in docs/agent-runs/phase-08/agent-reports/; I checked the edge directly in build.sbt instead.
2. Semantics of the `reused` counter: one per distinct text per batch (VectorBatches.process). My tests assert that, and that embedder calls are 0.
3. "Second run over the same texts" is tested two ways: the vector phase under another run ID (as storage did), and the full loader on fresh tables and indexes sharing the object store.
4. The tests that probe throws outside the port contract (G7f) record behaviour and do not pin it.
5. All timings and latencies are in-memory fakes only; nothing touched AWS, and no Titan or Bedrock call was made.
RISKS:
- No hook or permission block happened in this run. The Stop hook verify-tests-ran.sh blocks, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. ... Run: sbt check and fix failures before stopping. Do not edit (the test marker)." I did not touch the marker; it stays blocked until a full check passes.
- An embedder exception escapes RunLoader.load and holds the run lease for up to 900 s (G7f). The future Bedrock adapter must catch every SDK exception.
- A renderer change between passes costs embedder calls for keys that are then refused (G1b).
- renderer = None is still accepted, so metric-stating text can reach S3 Vectors (G3i); a composition root must always pass rag's renderer.
- Not covered: poisoning the embedding-reuse cache with a correctly formatted wrong vector (the cache trusts its own object meta). Bash-free path only.
- The local embedder is lexical; the smoke results do not predict Titan quality.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER:
- rag-engineer (finding 2): make EmbeddingTemplates.clean also replace C1 controls and Unicode line and paragraph separators, for example U+0080-U+009F, U+0085, U+2028, U+2029, or use (?U)\s with \p{Cc}. This is a template output change, so it needs a template-version decision (rag's call). G7c then passes.
- rag-engineer (finding 1): label a document that is read but fails validation as DOCUMENT_INVALID (split fetch's read failure from its validation failure). G3h then passes.
- Follow-ups, not blocking: rag-engineer to add componentId, source and venueId to TestLoad.metadata; storage-engineer to consider guarding the embedder call (and non-Runtime renderer throws) and checking conflicts before embedding.
BLOCKED-ON EVIDENCE: a passing full `sbt -batch check` (latest SBT_CHECK_EXIT=1, only from the 2 DEFECT tests above). Live AWS and Bedrock: NOT RUN (human decision).
NEXT GATE: Exact pass and fail report (test-engineer primary gate). Then rag-engineer repair of findings 1 and 2, a full sbt check by the orchestrator, code-reviewer review (P8-WO-05), and the human Phase 8 gate.
```

Orchestrator note: assumption 1 is out of date; `p8-wo-03a-build-engineer-report.md` was saved here while test-engineer was running.
