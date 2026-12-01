# P04-LATE-02 hadoop-engineer: apply the block size bound before the reducer (pre-pass)

Issued by the orchestrator on 2026-11-30 at the human's request ("trying to fix"), after Phase 17 (HEAD `7931eeb`). This is a late fix to Phase 4 blocking. It reaches the submission only after review, `sbt check` and the human's approval; it must be done and committed before 2026-11-30 22:30 CST. If it cannot be done safely, stop and report: the human keeps the code as it is.

## Problem

`BlockingJob` partitions and groups by `(blockType, blockKey)`. A block above the bound (`maxBlockSize`, or `CjkNameKeys.CoarseBlockSizeCap` for coarse keys) still reaches one reducer in full. `BlockingLogic.reduce` streams it into `BLOCK_CHUNK` rows, writes a `BLOCK_SUMMARY`, counts `OVERSIZED_BLOCK` (or `NAME_CJK_COARSE_BLOCKS_DROPPED`) and emits no candidates (`BlockingLogic.scala` around 464-566). The course asks that the bound take effect before a whole oversize group reaches one reducer, for example "a pre-pass that counts block sizes and re-keys oversize groups in the mapper, composite or salted keys, or sampling"; "simply allocating a larger reducer is not a strategy".

## Required change (owner: hadoop-engineer; `modules/hadoop/**` only)

1. **Pre-pass job** (for example `block-size`) over the same input as `blocking` (`team-pair/selected-works`), using the SAME key emission as the blocking mapper (share the code; do not duplicate the key rules). It counts DISTINCT members per block key exactly (a duplicate member must not make a block oversize; use a composite key with the member ID, or another exact method), with bounded reducer memory. It writes only the keys whose distinct size is above that key's bound, with the size, to a small side output under the run directory.
2. **Blocking job**: before the shuffle, the mapper loads that oversize-key list (bounded; state an explicit, counted ceiling and the behaviour above it) and, for an oversize key, does not send the members under the plain block key. Re-key or route them so that no single reducer receives the whole group (for example a salted key by member-ID hash, with chunk rows written per salt), and make sure the `BLOCK_SUMMARY` record of each oversize block is still written exactly once, with the same fields (the pre-pass knows the size).
3. **Keep unchanged:**
   - `match-candidates`, byte for byte, for every input: oversize blocks already give 0 candidates. Show this with a golden captured on the unchanged code.
   - Every other stream that is exported.
   - The counters `OVERSIZED_BLOCK`, `NAME_CJK_COARSE_BLOCKS_DROPPED`, `BLOCK_MEMBERS`, `DUPLICATE` and `CONFLICT`, which must keep the same values for the same input.
   - `PipelineDriver.ExportMap`, `Phase4JsonlExport`, `modules/core/**`, Spark, scripts and Terraform.
4. **Run ID and provenance.** Do not change `PipelineDriver.ProducerVersions` or `BlockingLogic.RuleVersion`. A change there alters every run ID and every golden; P04-LATE-01 set the precedent. Add an additive marker field to the `BLOCK_SUMMARY` record, for example `boundStage: "pre-pass"` and a new constant `BlockPrePassRuleVersion = "hadoop-block-prepass/1"`. State the non-bump and its reason in the scaladoc and in the module README.
5. **What may change, documented:** how `block-overflow` rows are split into chunks, and their order (chunk boundaries per salt). State exactly what changed.
6. **Documentation:** update the scaladoc and `modules/hadoop/README.md` (job graph, blocking contract, bounds). List the exact lines of `docs/data-lineage.md` and any other `docs/**` file that describe blocking or the oversize policy, for a documentation-engineer follow-up.

## Acceptance tests (module tests, yours; each fails before and passes after)

- **Pre-pass counts:** hand-checked distinct sizes; a block with duplicates at exactly the bound is NOT oversize; the side output lists only oversize keys.
- **Re-keying:** with a small `maxBlockSize` (for example 3), an oversize block's members are emitted by the blocking mapper under more than one reduce key, and no reduce group holds more than the bound plus the chosen salt spread (state the exact bound you assert). Normal blocks are emitted exactly as before.
- **Golden:** `match-candidates` for the existing local fixtures is byte-identical to a golden captured on `7931eeb`. Counter values are equal.
- **Summary:** exactly one `BLOCK_SUMMARY` per oversize block with the expected `size`, `chunks` and `maxBlockSize`, for both a normal and a coarse key.
- **Job path:** a local job-runner or harness test of the two-job sequence; deterministic over two runs.
- The existing Hadoop tests stay green.

Run `sbt "hadoop/test"` and paste the real summary. Do not run `sbt check` (the orchestrator runs it). No AWS call. Do not commit. If you find the change cannot keep `match-candidates` and the run ID unchanged, stop and report BLOCKED with the reason instead of weakening a constraint.

## Report

End with the standard report contract: the exact files changed, the tests added (names, and what each asserts), the fail-before evidence, the golden capture procedure, and the doc lines for the follow-up.
