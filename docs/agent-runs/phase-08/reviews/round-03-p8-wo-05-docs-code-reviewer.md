# Phase 8 review round 3 (P8-WO-05, docs re-review of changed lines): code-reviewer

Saved verbatim by the orchestrator on 2026-11-13 from the reviewer's final message.

**Verdict: APPROVE** (docs review round 3, P8-WO-05, changed lines only). All 11 round-2 findings are resolved. The edited passages add no new inaccuracy and no stale statement. The source is unchanged since round 1, so the gate of record still covers it. The four non-blocking cosmetic notes below are optional.

**Recommended next step:** the docs are ready for the human Phase 8 gate.

## Round-2 findings, each resolved

1. **MEDIUM, vector-batch bound: resolved.** `docs/storage.md:867-880`: "worst-case" is now "the batch time the code computes". New bullets add "Not an upper bound", the true worst case 267 x (1.5 + 5 x 0.2) + 30 = 697.5 s (recomputed), the failure scenario, and a pointer to 13.1. The section 8 row `:1056` is qualified the same way. New 13.1 condition row `:1365` (owner storage-engineer). `docs/embeddings.md:1258-1261`. Checked against `LoadModel.scala:385` and `:584-595`.
2. **LOW, unchanged keys reach the embedder: resolved.** `docs/embeddings.md:604`; `docs/storage.md:919-924`, `:947-950`, `:957-960`; new 13.1 row `:1366`; `docs/embeddings.md:1262-1266`. Matches `VectorBatches.scala:149-191`.
3. **LOW, registry entry version not stored: resolved.** `docs/embeddings.md:208`, `:857-867` (the strings are at `EmbeddingModels.scala:79` and `:101`), gate row `:1316`, `:1267-1269`.
4. **LOW, context byte bound: resolved.** `docs/embeddings.md:912` and `:916-926` match `SemanticContextBuilder.scala:69-89`. The prompt wording at `:964-966` matches `prompts/synthesis/semantic-context-v1.md:9`. Also listed at `:1270-1272`.
5. **LOW, finding 6 and the row 5 qualifiers: resolved.** Row 5 `docs/embeddings.md:1319` matches round-1 item 7. Finding 6 at `:1275-1277`; row 3's "not real S3" at `:1317`.
6. **LOW, reuse-cache write access: resolved.** `docs/storage.md:974-977`, the 13.1 row `:1382`, `docs/embeddings.md:1213-1217` and `:1279-1280`.
7. **LOW, stale review status and the template freeze: resolved.** `docs/embeddings.md:371-373`, `:713-715`, `:1281-1283`, `:1303-1311`, `:1329-1333`; `docs/storage.md:721-723` (says only what round 1 verified), `:1389`. No "not reviewed" left in storage.md. New labels [rv1]/[rv2] and [p8r1]/[p8r2] resolve to existing files.
8. **LOW, fatal-test discrepancy: resolved.** `docs/embeddings.md:1180-1188`, `:1592-1594`, intro `:1383-1385`. "Revised version passed" holds by elimination: `fail-before-2.log` names 4 failing tests of 5.
9. **LOW, G1b sentence: resolved.** `docs/storage.md:910-911` quotes `p8-wo-03/targeted.log:54` word for word.
10. **INFO, unverified values: resolved.** `docs/embeddings.md:612` and `:815`.
11. **NIT, test-count order: resolved.** `docs/embeddings.md:382`.

## Other checks (no finding)

- Nothing else changed: `git status` lists the same paths as in rounds 1 and 2. No `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json` or `project/Versions.scala` change.
- Source unchanged: every in-scope source file is older than the gate run's start (00:25:14, Nov 13); newest `P8KeyTextModelSpec.scala` (00:24:21), `RunLoader.scala` (Nov 12, 23:53:53), `build.sbt` (Nov 12, 21:41:59). `verification/p8-repair-04/sbt-check.log:1556` (`SBT_CHECK_EXIT=0`) still covers the tree.
- No secret in the edited passages.

## Cosmetic notes (optional, owner documentation-engineer)

- Uneven line wrapping at `docs/storage.md:912` and `:960`, and at `docs/embeddings.md:371` and `:1385`.
- `docs/embeddings.md:604` says "Keys absent from the index are embedded". Strictly, an absent key first gets a reuse lookup and is embedded only on a miss; the projection's assumption (no stored embeddings) makes that the same in this row.

```text
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P8-WO-05 docs review round 3: re-review the lines documentation-engineer changed for round-2 findings 1-11 in docs/embeddings.md and docs/storage.md; check for new inaccuracies or stale statements and that nothing else changed.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- git status --porcelain=v1: exit 0
- ls docs/agent-runs/phase-08/reviews: exit 0
- git diff -U5000 docs/storage.md | grep -n "p8r[12]": exit 0
- git diff -U5000 docs/storage.md | grep -n -i "not reviewed": exit 1 (no match, expected)
- git diff --stat: exit 0
- git status --porcelain=v1 docs/agent-runs/phase-08/verification/p8-repair-03: exit 0
- ls -laTt (source directories and build.sbt): exit 0
- Read tool: the review2-repair report; docs/storage.md 715-724, 858-982, 1050-1063, 1360-1393; docs/embeddings.md 1-50, 108-117, 200-213, 364-385, 598-615, 700-723, 808-867, 900-974, 1170-1344, 1380-1391, 1580-1604; SemanticContextBuilder.scala 40-99; p8-repair-03/fail-before-2.log
TEST RESULTS: not run (the reviewer has no sbt). The gate of record is unchanged: verification/p8-repair-04/sbt-check.log line 1556, SBT_CHECK_EXIT=0. Every source mtime predates the gate start.
VALIDATION RESULTS: all 11 findings resolved, with new lines cited above. 697.5 s recomputed. New citations checked against the code (LoadModel 385 and 584-595, VectorBatches 149-191, EmbeddingModels 79 and 101, SemanticContextBuilder 69-89, prompt line 9) and the logs (p8-wo-03/targeted.log:54, fail-before.log:50, fail-before-2.log:90). [p8r1], [p8r2], [rv1] and [rv2] point at files that exist.
ASSUMPTIONS:
1. "Source unchanged since round 1" is checked by mtimes against the gate start; no content snapshot was available to the allowlist.
2. The fatal test passing in fail-before-2.log is inferred by elimination (5 tests, 4 failures named).
RISKS: none new. No hook block in this round. Line citations still point at an uncommitted tree.
MANUAL ACTION REQUIRED: unchanged: fill the 7.3 unit-price table; confirm the tests/adversarial -> rag edge at the Phase 8 gate.
BLOCKED-ON OWNER: none (the cosmetic notes are optional, documentation-engineer).
BLOCKED-ON EVIDENCE: none for this verdict.
NEXT GATE: the human Phase 8 gate.
```
