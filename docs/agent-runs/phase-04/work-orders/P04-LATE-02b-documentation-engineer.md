# P04-LATE-02b documentation-engineer: docs for the block-size pre-pass

Issued by the orchestrator on 2026-11-30, after hadoop-engineer's P04-LATE-02 (work order `P04-LATE-02-hadoop-engineer.md` in this folder). The code change is uncommitted in `modules/hadoop/**`. Read `git diff modules/hadoop`, the new `modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockSizeJob.scala` and `modules/hadoop/README.md` (section "Block size bound before the reducer") first, and state only what the code shows. The submission is due at 20:00 CST today, so hand back by 18:40 CST.

## What changed in the code

- A new job, `block-size`, runs before `blocking`. It counts the distinct members of every block key and writes the keys above their bound to `block-size/oversize-keys`.
- The blocking mapper loads that list and sends the members of an oversize block under exact chunk keys (`blockchunk`). So no reducer gets more than the bound, and normal blocks are unchanged.
- `BlockingLogic.reduceChunk` writes the chunk rows. The chunk-0 group writes the one `BLOCK_SUMMARY`, which gains `boundStage`.
- Above `BlockSizeLogic.MaxIndexEntries` (100,000) the list is not loaded, the old reducer-side bound applies, and `PREPASS_INDEX_OVER_CEILING` is counted.
- `match-candidates`, the run ID, `RuleVersion` and the export are unchanged. The new constant is `BlockPrePassRuleVersion = "hadoop-block-prepass/1"`.

## Lines to change (as listed by hadoop-engineer)

`docs/data-lineage.md`:
- 89: the J05/J06 row mentions the pre-pass.
- 93: add `block-size` before `blocking` in the execution order.
- 95: "five jobs" becomes six, if that sentence counts the current jobs.
- 172: add a short `block-size` section or a sentence in 4.7.
- 174: the line reference for `configure`.
- 180 to 184: mapper output, partitioner, reducer, giant groups and counters.
- 186: fixtures.

Optional: one clause in `docs/architecture.md:202` (keep its historical "five jobs"). No other file, and no historical result changed. Edit tool only. Check that relative links resolve. Do not commit. End with the report contract and the old and new text of each changed line.
