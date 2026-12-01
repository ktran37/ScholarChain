# P04-LATE-02 hadoop-engineer report

Saved by the orchestrator on 2026-11-30 from the agent's hand-back, condensed to the report contract. Work order: `../work-orders/P04-LATE-02-hadoop-engineer.md`. Base commit `7931eeb`.

STATUS: DONE
OWNER: hadoop-engineer
WORK ORDER: P04-LATE-02. Add a `block-size` pre-pass so that the block size bound takes effect before the blocking reducer. Keep `match-candidates`, the exported streams, the named counters, `ProducerVersions` and `RuleVersion` unchanged.

## Design

1. **Pre-pass job `block-size`** (`BlockSizeJob.scala`: `BlockSizeLogic`, `OversizeIndex`).
   - Its mapper is the blocking mapper (`BlockingLogic.mapWork`) with an empty index, so the key rules are shared code.
   - The reducer counts the distinct member IDs of each key with the same "repeated ID is not counted" rule as `BlockingLogic.reduce`. It keeps O(1) state.
   - It writes `block-size/oversize-keys` (`block-oversize-v1`, gzip JSON lines) for keys above their bound only. The bound is `maxBlockSize`, or min(maxBlockSize, 200) for the coarse CJK key. Each line has the size, the bound, the chunk count, and the IDs at distinct ranks bound, 2×bound and so on.
2. **Blocking mapper.**
   - It loads that list, and refuses a directory without `_SUCCESS`.
   - A member of an oversize key is sent under `blockchunk\u0001<type>\u0001<key>\u0001<chunk>/<chunks>/<size>`. The chunk is found by binary search over the boundaries, in the shuffle sort order of the IDs.
   - Each chunk is its own reduce group and holds at most the bound of distinct members.
   - Normal blocks are emitted as before.
3. **`BlockingLogic.reduceChunk`.**
   - It writes the chunk's `BLOCK_CHUNK` row, with the same boundaries, `chunkIndex` and `memberIds` as before. A coarse block, which is dropped, gets none.
   - It counts `BLOCK_MEMBERS`, `DUPLICATE` and `CONFLICT` as before.
   - The chunk-0 group counts `BLOCKS_SEEN` and `OVERSIZED_BLOCK` (or `NAME_CJK_COARSE_BLOCKS_DROPPED`). It also writes the block's one `BLOCK_SUMMARY`, with the new field `boundStage: "pre-pass"`.
4. **Ceiling.**
   - `BlockSizeLogic.MaxIndexEntries` is 100,000 entries.
   - Above it the list is not loaded, and the old reducer-side bound applies (`boundStage: "reducer"`). `PREPASS_INDEX_OVER_CEILING` counts the map tasks.
5. **Run ID.**
   - `RuleVersion` `hadoop-blocking/2`, `RuleVersions` and `ProducerVersions` are unchanged, so run IDs are unchanged. This follows the P04-LATE-01 precedent, and the reason is stated in the scaladoc and the README.
   - The new constant `BlockPrePassRuleVersion = "hadoop-block-prepass/1"` is the `block-size` job's rule version in the job graph and in every oversize-keys line.

## What changed in the output

- `BLOCK_CHUNK` rows of an oversize block now come from one reducer per chunk, so their order and their part files in `block-overflow` changed. Their content is identical.
- `BLOCK_SUMMARY` gains `boundStage`.
- There is one more job, `block-size`, in `jobGraph`, `partitionCounts`, `frameworkCounters` and `skippedJobs`.
- A new counter group, `ScholarChainBlockPrePass` (`PREPASS_*`).

## Files

FILES CREATED:
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockSizeJob.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/BlockPrePassSpec.scala`
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/BlockPrePassGolden.scala`: the capture tool. It refuses to overwrite goldens that exist.
- `modules/hadoop/src/test/resources/p04-late-02/`: 15 golden files in 5 cases.

FILES MODIFIED:
- `BlockingLogic.scala`, `BlockingJob.scala`, `PipelineDriver.scala`, `JobSupport.scala` and `Records.scala` under `modules/hadoop/src/main/scala/org/scholarchain/hadoop/`.
- `modules/hadoop/README.md`.
- Tests: `MrHarness.scala`, `PipelineSpec.scala` (the job graph and `skippedJobs` now include `block-size`) and `LocalJobRunnerSpec.scala` (block-size runs before blocking).

## Commands and results

COMMANDS RUN:
- **Golden capture.** `sbt -batch "hadoop/Test/runMain org.scholarchain.hadoop.BlockPrePassGolden"` ran on the unchanged main code (only the capture tool added), twice, at 17:34 and 17:36. It ran before any edit to the main code.
- **Fail-before, compile.** On a `git archive 7931eeb` copy, `BlockPrePassSpec` gave "[error] 28 errors found" (for example "Not found: BlockSizeLogic").
- **Fail-before, PipelineSpec.** The updated `PipelineSpec` failed on `7931eeb`: "Failed: Total 14, Failed 2".
- **Final run.** `sbt -batch "hadoop/scalafmtCheckAll" "hadoop/test"` exited 0.
- **Adversarial specs.** The Hadoop-related adversarial specs under `tests/**` were run read-only.

TEST RESULTS:
- `hadoop/test`: "Passed: Total 366, Failed 0, Errors 0, Passed 366". This includes `BlockPrePassSpec`, 13 of 13.
- The adversarial subset: "Passed: Total 217, Failed 0".
- `BlockPrePassSpec` asserts:
  - hand-checked distinct sizes, where duplicates at the bound are not oversize, and the coarse bound is 200;
  - a side output that lists only the oversize keys;
  - re-keying: no reduce group holds more than the bound, and normal-block emissions are identical;
  - exactly one `BLOCK_SUMMARY` per oversize block, with its size and chunk count;
  - the pinned sha256 of every golden;
  - `match-candidates` byte-identical and all blocking counters equal to the goldens, for five cases;
  - the job path deterministic over 3 and 2 reducers;
  - the ceiling fallback;
  - that the blocking job refuses a pre-pass directory without `_SUCCESS`.

VALIDATION RESULTS:
- `hadoop/scalafmtCheckAll` passes.
- `ExportMap` and `Phase4JsonlExport` are unchanged.
- `match-candidates` is byte-identical on every golden case, compared as the sequence of rows, with the output root normalized.

## Assumptions, risks and next steps

ASSUMPTIONS:
- Exact chunk keys count as composite-key re-keying.
- Member IDs contain no `\u0001`.
- The ceiling of 100,000 entries is enough for full DBLP. This is not measured, because no EMR run was made.

RISKS:
- **Cost.** The pre-pass shuffles the member JSON once more, which adds roughly one blocking shuffle on EMR. Not measured.
- **Order.** The order of the overflow rows changed. No Spark or ER code reads them.
- **Above the ceiling,** the bound falls back to the reducer.
- **Blocked commands,** not retried:
  - auto mode denied `rm -rf modules/hadoop/src/test/resources/p04-late-02`, so a fifth golden case, captured on the unchanged code at 17:34, was kept;
  - the guard blocked a read-only `sed` of a log under `~/.claude/projects` (it matched the path text).

MANUAL ACTION REQUIRED: the human approves and commits.
BLOCKED-ON OWNER: documentation-engineer for `docs/data-lineage.md` 89, 93, 95, 172 to 186 (P04-LATE-02b).
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer, the orchestrator's `sbt check`, the human's approval.
