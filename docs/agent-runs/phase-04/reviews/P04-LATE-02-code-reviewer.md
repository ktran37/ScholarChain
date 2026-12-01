# P04-LATE-02 code-reviewer: block-size pre-pass

Saved by the orchestrator on 2026-11-30 from the reviewer's hand-back, condensed. The findings and verdict are as returned.

**Verdict: APPROVE WITH CONDITIONS.** The reviewer found no correctness defect.

## Conditions

- **C1.** `sbt check` passes, and its output is in the gate record.
- **C2.** The `hadoop/test` summary and the docs line list are in the hadoop-engineer report. The reviewer did not have that report. It is now saved at `../agent-reports/P04-LATE-02-hadoop-engineer.md`, with "Passed: Total 366, Failed 0" and the `docs/data-lineage.md` line list.

## Checks (by code reading)

1. **The bound applies before the reducer.**
   - Every member of an indexed key goes to a `blockchunk` key that is grouped and partitioned on 4 parts. Chunk c holds the distinct ranks [c·bound, (c+1)·bound), so no group holds more than the bound.
   - The single production caller always passes the pre-pass directory.
2. **`match-candidates` and the exports are unchanged.**
   - Plain-key emissions are unchanged, and oversize blocks still give 0 candidates.
   - `ExportMap`, `Phase4JsonlExport`, `RunConfig` and core are untouched.
   - The goldens are compared byte for byte, in part-file order. The counter maps are compared whole. The overflow rows are compared as a sorted multiset, without `boundStage`.
   - The capture on the unchanged code is plausible: the golden summaries have no `boundStage`, and the golden files (17:34 and 17:36) are older than every changed source file (17:37 to 17:53).
3. **The distinct counting is identical to `BlockingLogic.reduce`.** This covers duplicates, conflicts, parse failures and the coarse bound.
   - The chunk count is ceil(size/bound).
   - `chunkOf` compares the bytes of `id\u0001`, which is consistent with the shuffle sort, so all copies of one ID fall in one chunk.
4. **Summaries and counters.** Only chunk 0 writes the `BLOCK_SUMMARY` and counts `BLOCKS_SEEN` and `OVERSIZED_BLOCK`. The golden counter maps are equal.
5. **Versions.** `RuleVersion` and `ProducerVersions` are not in the diff. The non-bump is stated in the scaladoc and in the README.
6. **The ceiling** (100,000 entries) falls back to the reducer side, is counted, and is tested.
7. **`loadIndex`** throws without `_SUCCESS`.
8. **Tests** assert specific values, and the fail-before evidence is plausible.
9. **Scope.** Only `modules/hadoop/**` changed.

## Findings (not fixed: deadline 2026-11-30 20:00 CST)

- **Medium-1. The ceiling fallback is all-or-nothing.**
  - Above 100,000 entries, no key is re-keyed, so the whole run goes back to the reducer-side bound.
  - Loading keys up to the ceiling would degrade gracefully.
  - Full-scale DBLP could plausibly reach the ceiling. Not blocking.
- **Low-2.** The missing `_SUCCESS` fails in map-task setup, not in the driver. The test calls `loadIndex` directly.
- **Low-3. Golden provenance.**
  - There were two capture runs, at 17:34 and 17:36.
  - The capture tool was edited after the capture.
  - The overwrite guard checks one file only.
  - The sha256 pin refers only to itself.
  - The evidence still supports a capture on unchanged code.
- **Low-4. Two README sentences go further than the tests.**
  - The chunks are spread over reducers in expectation, not by guarantee.
  - The stats lines and the other streams are checked by code reading, or as aggregates, not by `BlockPrePassSpec`.
- **Nit-5.** A long line at README.md:299.
- **Nit-6.** `getGroup` creates an empty group. This is harmless.

## Hook blocks

`grep` with alternation, `git grep`, and `grep -c` on the golden files were blocked by the reviewer allowlist. The reviewer used `Read` or `git show | grep` instead, and rephrased no blocked command.
