# P8-REPAIR-02 rag-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back (raw control characters the agent quoted are written here as `\uXXXX` escapes). Evidence copies: `../verification/p8-repair-02/`.

Summary: all three items are fixed inside `modules/rag/**`. rag tests pass 70/70 (62 before, 8 added). The adversarial embedding suite passes 50/50, including G3h and G7c. The rag format checks are clean. I kept every template at version 1, and the pinned digest of the real-sample texts is unchanged. As instructed, I did not run the full `sbt check`, so the Stop-hook marker is still blocked until the orchestrator's full run passes.

Recommended next step: the storage-engineer repair, then the full `sbt -batch check`, then the docs update for `docs/embeddings.md` described below.

```text
STATUS: DONE
OWNER: rag-engineer
WORK ORDER: P8-REPAIR-02: fix P8-WO-03 finding 1 (a document that is read but invalid must be DOCUMENT_INVALID, not DOCUMENT_UNAVAILABLE; add a direct rag test), finding 2 (EmbeddingTemplates.clean must remove C1 controls including U+0085 and U+2028/U+2029; decide bidi; make and prove the template-version decision), and the TestLoad metadata drift observation (add componentId, source, venueId; add a filter test); verify with rag/test, the adversarial embedding suite (50/50) and the rag format check; no full sbt check.
FILES CREATED:
- Logs (gitignored target): modules/rag/target/p8-repair-02/fail-before.log, rag-test-1.log, rag-test-2.log, adversarial-embedding.log
FILES MODIFIED (all untracked new files from P8-WO-02, inside modules/rag/**):
- modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticRetriever.scala (new `enum DocumentFault { Unavailable(detail); Invalid(detail) }` with `reason`; new `SemanticDocuments.get: Either[DocumentFault, SemanticContextDocument]`; `fetch` keeps its Either[String, ...] signature and returns the detail, so the adversarial tests that call it compile unchanged; the retriever uses `get`)
- modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContextBuilder.scala (`Candidate.document` is now Either[DocumentFault, SemanticContextDocument]; the label comes from the fault; a null document or fault becomes DOCUMENT_UNAVAILABLE; `cut` handles null; scaladoc updated)
- modules/rag/src/main/scala/org/scholarchain/rag/embedding/EmbeddingTemplates.scala (`clean`; scaladoc records the version decision)
- modules/rag/src/test/scala/org/scholarchain/rag/Fakes.scala (TestLoad.metadata now matches storage's VectorLoad.metadata)
- modules/rag/src/test/scala/org/scholarchain/rag/context/SemanticContextSpec.scala (+4 tests; helper updated to the DocumentFault type)
- modules/rag/src/test/scala/org/scholarchain/rag/embedding/EmbeddingTemplatesSpec.scala (+2 tests)
- modules/rag/src/test/scala/org/scholarchain/rag/RetrievalSmokeSpec.scala (+2 tests)
- prompts/**: not changed (the prompt names no rejection reason and no cleaning rule). tests/**: not touched.
COMMANDS RUN:
- ls, find, grep, sed -n, cat -v, od, git status (read-only): exit 0
- python3 -I read-only scan of the vendored real sample for U+0080-U+009F, U+2028/9 and bidi controls: exit 0 (0 matches, raw and JSON-decoded; 0 fact values affected)
- mkdir -p modules/rag/target/p8-repair-02: exit 0
- sbt -batch rag/test (tests written, production code unchanged = fail-before): exit 1, "Failed: Total 69, Failed 6, Errors 0, Passed 63" (the 6 new tests, as intended)
- sbt -batch rag/scalafmtAll rag/scalafmtCheckAll rag/test: exit 0, 70/70
- sed -i '' with line numbers on my own EmbeddingTemplatesSpec.scala: the edit succeeded; the compound command exited 1 only because its last step, `grep -c` for non-ASCII characters, counted 0. Why: Write/Edit had turned my  ,  , ‮ escapes and one non-ASCII literal into raw characters, and Edit could not match them afterwards ("String to replace not found"). I replaced those lines with ASCII code-point builders (cp(0x2028), ...). No hook blocked it.
- sbt -batch rag/scalafmtAll rag/scalafmtCheckAll rag/Test/scalafmtCheck rag/test: exit 0
- sbt -batch "adversarial/testOnly org.scholarchain.adversarial.embedding.*": exit 0
TEST RESULTS:
- rag (rag-test-2.log): "[info] Passed: Total 70, Failed 0, Errors 0, Passed 70". By suite: PromptFilesSpec 3, EmbeddingModelsSpec 9, SemanticContextSpec 13, RetrievalSmokeSpec 16, EmbeddingTemplatesSpec 22, ChunkingSpec 7. (The P8-WO-02 report listed ChunkingSpec as 8; the real count was 7, and the total was 62 then too.)
- Adversarial (adversarial-embedding.log): "[info] Passed: Total 50, Failed 0, Errors 0, Passed 50". P8FetchAdmissionSpec 9/9 (includes G3h), P8AdversarialInputSpec 12/12 (includes G7c), P8KeyTextModelSpec 10, P8MetricBoundarySpec 6, P8ReloadResumeSpec 6, P8RetrievalThroughLoaderSpec 7. The G7c printout now reads: "embedded text Researcher profile: Ann Lee Line two Parareversed. Coauthorship window 2010-2029.; ... bidi override U+202E kept: false".
- Fail-before / pass-after:
  1. Finding 1. Before: the rag tests "a document that is read but breaks a rule is DOCUMENT_INVALID" (obtained Vector((DOCUMENT_UNAVAILABLE,vectorKey INCONSISTENT_RECORD))) and "bytes that are not a semantic-context-v1 document are DOCUMENT_INVALID" (obtained DOCUMENT_UNAVAILABLE) both failed, and test-engineer's G3h failed with Some(DOCUMENT_UNAVAILABLE). After: all three pass. The control test "a missing object or a non-S3 textRef is DOCUMENT_UNAVAILABLE" passed before and after, as intended. Two checks added after the fix have no fail-before run, because they use the new API (`SemanticDocuments.get`, `DocumentFault`) and could not compile before it.
  2. Finding 2. Before: "C1 controls (NEL), U+2028, U+2029 become one space; bidi controls are removed" (obtained "Researcher profile: Ann<NEL>Lee Line two Para<U+202E>reversed. ...") and "clean: every C0, DEL, C1, line, paragraph and bidi control" both failed, and G7c failed in test-engineer's run. After: all three pass.
  3. TestLoad drift. Before: "smoke fixture: componentId and source filters" (obtained Nil) and "real sample: componentId, source and venueId filters" (obtained Set()) both failed. After: both pass, with "SMOKE metadata filters: componentId=207 source=86 venueId=68 vectors", the counts P8-WO-03 measured against storage's real loader.
VALIDATION RESULTS:
- Format: rag/scalafmtCheckAll and rag/Test/scalafmtCheck report [success].
- The changed rag files are ASCII-only (LC_ALL=C grep found 0 non-ASCII characters). The emoji literals in ChunkingSpec and SemanticContextSpec were already there and are unchanged.
- Template-version decision: kept embed-*/1 and rag-embedding-templates/1. Evidence: (a) the pinned real-sample digest test (sha256:58ba1e1b6900b54bd8bd4ec2ecf2aa8fc9e44ad3a03083c691cb4ef750916168) passed before and after without being touched, and all 6 fixture goldens and the 4 real-sample goldens are unchanged; (b) the scan found 0 affected characters in the evaluation set; (c) no vector exists outside in-memory tests (no live load); (d) under the same key, a document made by the old rule from such a value is refused in two places: rag admission re-renders it and rejects it as TEMPLATE_MISMATCH, and the loader refuses the changed text (the G1b behaviour); (e) bumping to version 2 would also break adversarial G3f, which uses templateVersion 2 as the tampered value.
- Bidi decision: removed (deleted, not replaced by a space): U+061C, U+200E, U+200F, U+202A-U+202E, U+2066-U+2069. Turned into one space: ASCII whitespace, \p{Cc} (C0, DEL, C1 including U+0085), \p{Zl} (U+2028) and \p{Zp} (U+2029). Kept: other Unicode spaces (for example U+00A0), U+200D ZWJ, and letters with diacritics; a test pins this.
- Retrieval numbers (evaluation sets unchanged: the vendored Phase 7 sample, sha256 5b474b7f6efb90d98c1664910a801f6a192ebbb3f1db5f8a38be8d8825fdcd06, and smoke-fixture-v1; local.scholarchain-feature-hash-v1/1024; in-memory fakes only): researcher-name recall@1 197/197; name+window 207/207; paper exact recall@1 78/86, same title and year 85/86, exact recall@3 86/86; community anchor+window 66/66; path 9/9. Identical to P8-WO-02. Groundedness: admission still rejects every tamper case (G3c-G3i pass).
ASSUMPTIONS:
1. "Read" means the object store returned the bytes. Bytes that are not JSON, empty bytes, or JSON of the wrong shape are therefore DOCUMENT_INVALID. A missing textRef, a non-S3 textRef, an invalid object key, or any object-store error is DOCUMENT_UNAVAILABLE.
2. SemanticDocuments.fetch keeps its String-error signature on purpose, because the adversarial tests call `.fold(e => fail(e), ...)` on it.
3. The mirror follows the working-tree modules/storage/.../load/VectorLoad.scala, lines 168-190. If storage-engineer's next repair changes that metadata, the mirror can drift again.
RISKS:
- No hook or permission block happened in this run.
- Same defect class, out of scope and not fixed: Chunker.normalize in modules/rag/.../embedding/Chunking.scala line 139 uses the same ASCII-only "[\\s\\p{Cntrl}]+", so NEL, U+2028 and U+2029 would survive in chunk text. No data path reaches it today. Fixing it changes chunking-v1 output and needs its own version decision. Recommend a follow-up rag-engineer work order.
- Write/Edit turned unicode escapes into raw characters in Scala source (test-engineer saw the same). Other agents should build hostile characters from code points.
- The full sbt check has not been run.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none blocking. Follow-ups: documentation-engineer to update docs/embeddings.md (cleaning rule ~567; DOCUMENT_INVALID tests ~763, ~885, ~1058; TestLoad drift resolved ~887; moved line citations). rag-engineer (later order): the Chunker.normalize fix with a chunking version decision.
BLOCKED-ON EVIDENCE: a passing full `sbt -batch check` (not run, by instruction).
NEXT GATE: full sbt -batch check by the orchestrator, then code-reviewer review (P8-WO-05), then the retrieval and groundedness evaluation gate and the human Phase 8 gate.
```
