# Phase 04 late fix P04-LATE-02: block size bound before the reducer

Human gate record. Late fix, made on 2026-11-30 after Phase 17 (base `7931eeb`). It is not part of the original Phase 4 work.

## Change

A new job, `block-size`, runs before `blocking`. It counts the distinct members of every block key and lists the oversize keys. The blocking mapper sends an oversize block's members under exact chunk keys, so no reducer receives a whole oversize block. Before this fix, one reducer received the whole block and streamed it into chunks.

Above 100,000 index entries, the old reducer-side bound applies and is counted.

Files:
- code: `modules/hadoop/**`
- docs: `docs/data-lineage.md` and one clause in `docs/architecture.md`

## Evidence

- Reports:
  - [hadoop-engineer](agent-reports/P04-LATE-02-hadoop-engineer.md)
  - [documentation-engineer](agent-reports/P04-LATE-02b-documentation-engineer.md)
- Review: [code-reviewer](reviews/P04-LATE-02-code-reviewer.md), APPROVE WITH CONDITIONS. There is no correctness defect. The conditions are that `sbt check` passes and that the hadoop-engineer report holds the test summary.
- `hadoop/test`: 366 passed, 0 failed.
- `sbt check` on the final tree, run by the orchestrator and finished at 18:30:56 CST: exit 0.
  - Per-module totals, all with 0 failed: 1000, 84, 366, 855 (1 skipped), 424, 296, 116, 426, 1317 and 127. That is 5,011 tests.
  - `[success] Total time: 1723 s`, then `Recorded passing gate`.
- `match-candidates`: byte-identical to golden outputs captured on the unchanged code `7931eeb`, for five cases. The blocking counters are equal.

## What I accept

- **Rule version not bumped.** `RuleVersion` and the producer versions are not bumped, so run IDs are unchanged. The new behaviour is named by `hadoop-block-prepass/1` and by `boundStage` in each block summary.
- **Overflow rows reordered.** The order and part files of the `block-overflow` rows changed; their content did not. `BLOCK_SUMMARY` gains `boundStage`.
- **Cost not measured.** The pre-pass adds one more shuffle of the blocking input on EMR. It was tested locally only, with no EMR run, and earlier EMR evidence predates this change.
- **Review findings not fixed.** The deadline is 20:00 today. These remain:
  - Medium-1: above 100,000 index entries, the whole run falls back to the reducer-side bound.
  - Low-2: a missing `_SUCCESS` fails in the map task, not in the driver.
  - Low-3: golden provenance details.
  - Low-4: two README sentences go further than the tests.

## Decision

ACCEPTED.

Name: Kim Ngan Tran   Date: 2026-11-30   Signature: KNT
