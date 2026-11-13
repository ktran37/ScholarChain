# P8-WO-04 documentation-engineer repair pass (docs review round 2) report

Saved verbatim by the orchestrator on 2026-11-13.

I applied all 11 docs review round 2 findings in `docs/embeddings.md` and `docs/storage.md`, along with the round 1 conditions they pointed to. Both docs are ASCII-only and pass the link check and command replay. I ran no sbt or build command and edited no source file. Next step: a code-reviewer re-review of the changed lines (round 3).

```text
STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P8-WO-04 repair pass for docs review round 2 (CHANGES REQUIRED: 1 MEDIUM, the rest LOW, INFO or NIT). Apply findings 1 to 11 from round-02-p8-wo-05-docs-code-reviewer.md, using the round-1 review's findings 1 to 10 as conditions, in docs/embeddings.md and docs/storage.md. Prose only, no sbt, no source edits. Keep the docs ASCII-only, re-run the link check and command replay, and list each finding with the lines changed.
FILES CREATED: none
FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/embeddings.md (1668 lines)
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/storage.md (1826 lines)
Changes by finding (line numbers in the edited files; E = embeddings.md, S = storage.md):
1. MEDIUM, the vector-batch bound.
   - S 7.5 "Batch size" (lines 862-882): "worst-case" becomes "the batch time the code computes" (483.9 s). New sub-bullets "Not an upper bound (P8-WO-05 round 1 finding 1)" (line 873): call time is counted once per call, not once per attempt, and no port has a timeout. The true worst case at the defaults is 267 x (1.5 + 5 x 0.2) + 30 = 697.5 s (derived; recomputed with awk), still under 900 s.
   - S section 8 check row (line 1056): qualified the same way, citing [model] lines 575-595 and [p8r1] finding 1.
   - S 13.1 new row "Condition before the Bedrock adapter: vector-batch time bound" (line 1365), next to the round 12 conditions row: multiply call time by maxAttempts, and set a per-call timeout. Owner storage-engineer.
   - E section 15 also lists it (line 1256 block).
2. Round 1 finding 2, unchanged keys still reach the embedder.
   - E line 604: "only absent keys are embedded" now also covers unchanged keys whose reuse object is missing.
   - S line 920 (7.5 "Unchanged keys"): adds the cost and consistency risk (`look.holds` is never checked; [vbatch] lines 149-191).
   - S line 948 (7.6 opening): "Unchanged text is never embedded twice" is now conditioned on the reuse object existing.
   - S line 958: "the cache and the vectors agree" is limited to the vectors written in that pass, with the exception named.
   - S 13.1 new row (line 1366); E section 15 block (line 1256).
3. Round 1 finding 3, the registry entry version is not stored.
   - E section 3 row (line 208).
   - E section 11 new bullet (line 857), with the condition before the Bedrock adapter (owners rag-engineer, and storage-engineer if the key changes).
   - E gate row "model version stored": "Caveat: round 1 finding 3" (line 1316).
   - E section 15 (line 1256 block).
4. Round 1 finding 4, the context byte bound can be exceeded.
   - E bounds table "Whole JSON" now says it can be exceeded (line 912).
   - E new "Byte bound caveat" paragraph ([scb] lines 69-89; RejectedHit.vectorKey not shortened or cleaned) (line 916).
   - E prompt bullet: only `excerpt` is named, [scprompt] line 9 (line 964).
   - E section 15 entry as a rag-engineer follow-up.
5. Round 1 finding 6 and the gate row 5 qualifiers.
   - E gate row 5 is now "Met with local evidence, for the semantic layer". It adds "The real graph and metric reads are Phase 9. Conditions: round 1 findings 5 and 6", with both explained (line 1319).
   - E section 15 entry for finding 6 ([sret] lines 93-94; Phase 9; rag-engineer).
   - E row 3 now says "Against in-memory fakes only, not real S3", following round 1 item 7 (line 1317).
6. Round 1 finding 8, reuse-cache write access.
   - S 7.6 Terraform follow-up: adds the condition that write access to curated/embeddings/ is limited to the loader role (line 974).
   - S 13.1 loader-role row (line 1382).
   - E 14.3 "Not covered by any test" bullet (line 1215) and the section 15 entry. Owner infra-engineer, Phase 12.
7. Stale review status and the template freeze.
   - E line 371: the edge was reviewed in round 1 (item 3), no longer "awaits review".
   - E line 714: the template-version decision was accepted by round 1 finding 10, with a "Template freeze" condition: from the Phase 8 commit onward, `rag-embedding-templates/1` and `embed-*/1` are frozen.
   - E section 16 intro (line 1305): round 1 APPROVE for code and build, cited; this docs revision pending re-review. The table's "review" open cells are replaced.
   - E "Other conditions" list (line 1329).
   - S line 721 (the N4 judgment): round 1 approved and verified STARTED-before-embedding and resume skipping COMPLETED batches. It does not name N4, and the doc says so rather than claiming more.
   - S 13.1 "Phase 8: review" row (line 1389): code and build done; docs re-review pending.
   - New labels [rv1]/[rv2] in E (lines 113-114) and [p8r1]/[p8r2] in S, with reference definitions.
   - E header bullet for this pass (line 13).
8. Fatal-test discrepancy.
   - E 14.2 (line 1180) and the note after 18.3 (line 1592): now settled by round 1 finding 9(d). The first test version failed ([fb03] line 50, a LinkageError escaping munit intercept); the revised version passed ([fb03b] line 90). The report's wording was inaccurate, with no code issue.
   - The section 18 intro sentence was updated to match.
9. S line 911: the G1b pre-repair sentence now quotes the log, "made 357 embedder calls and was refused for 367 keys" ([p8tt03] line 54). The "wrote reuse objects for 367 keys" claim is removed.
10. Unverified values labelled.
   - E line 612: the 4 bytes per dimension in S3 Vectors is marked unverified (not in [limits]).
   - E line 815: Titan L2_UNIT is the registry's value and depends on the unverified `normalize` flag, with a pointer to section 15 "Titan V2 facts not re-verified".
11. E line 382: now "storageApi 25 and storage 168 tests ... ([st03] lines 16 and 87)", in the same order as the line citations.
COMMANDS RUN:
- Read-only cat, sed -n, grep, awk over the two reviews, the docs, LoadModel.scala, EmbeddingModels.scala, SemanticContextBuilder.scala, VectorBatches.scala, prompts/synthesis/semantic-context-v1.md and fail-before-2.log: exit 0.
- python3 -I heredocs doing uniqueness-asserted replacements in my two docs: exit 0. One run exited 1 on a failed assertion before writing anything; I re-ran it with the exact sentence text, and it exited 0.
- Two read-only line-number listing loops: the first exited 1 only because a zsh "====" separator echo failed after it had printed its results; the second exited 0.
- Link check, command replay, ASCII and section-reference checks (scratchpad linkcheck.py and replay.py): exit 0.
TEST RESULTS: not run (prose-only order; no sbt). The gate of record is unchanged: verification/p8-repair-04/sbt-check.log line 1556 SBT_CHECK_EXIT=0.
VALIDATION RESULTS:
- Non-ASCII characters: 0 in embeddings.md, 0 in storage.md.
- Link check: embeddings.md 70 definitions, 70 used, 0 missing, 0 bad targets, 0 bad inline links; storage.md 68 definitions, 0 missing, 0 bad targets; the only unused definition, [stepC], predates this pass.
- Section references: 0 unresolved in either doc.
- Command replay: embeddings.md section 18 (3 blocks: 17, 34 and 44 output lines) and the storage.md Phase 8 block (34 lines) give 0 unmatched lines.
- Newly cited lines checked in the code: EmbeddingModels.scala 79 and 101 hold the entry version strings; SemanticContextBuilder.scala 69 (`val empty`) through 89; VectorBatches.scala 149-191; prompts/.../semantic-context-v1.md line 9 (instruction 1); fail-before-2.log line 90 ("Failed: Total 5, Failed 4, ... Passed 1"); LoadModel.scala 575-595 (the formula).
ASSUMPTIONS:
1. Round 1 does not mention the round 11 N4 judgment by name. I record what round 1 verified instead of saying it approved N4.
2. The README gate rows follow round 1 item 7's statuses and caveats. They remain evidence status, not a verdict.
3. The template freeze is recorded as round 1's condition. When the freeze takes effect (the Phase 8 commit) is a later human action.
RISKS:
- No hook or permission block happened in this pass.
- The line numbers above, and the code citations in both docs, refer to an uncommitted tree and will drift with any later edit.
MANUAL ACTION REQUIRED: unchanged from earlier passes: fill the unit-price table in embeddings.md 7.3; confirm the tests/adversarial -> rag edge at the Phase 8 gate.
BLOCKED-ON OWNER: none for this pass. The code follow-ups stay as round 1 routed them: storage-engineer (findings 1, 2), rag-engineer (3, 4, 6, 7, and the 10 freeze), infra-engineer in Phase 12 (8), the later production-job owner (5).
BLOCKED-ON EVIDENCE: none for this pass. For the gate: live AWS ingestion and Bedrock NOT RUN (human decision); no unit price verified.
NEXT GATE: code-reviewer re-review of the changed lines (round 3), then the human Phase 8 gate.
```
