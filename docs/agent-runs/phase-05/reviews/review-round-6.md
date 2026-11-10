# Phase 5 code-reviewer, round 6 (CONDENSED by the orchestrator; every finding kept)

Tree reviewed: orchestrator tree-id `4ed64a939234c6cd7a12401d78fe056830badd5c0073370530f7eeb8a310ea35` (identical before and after); `sbt check` exit 0 (core 632, entityResolution 344, hadoop 261, adversarial 257, build 83): [../verification/round6-orchestrator-sbt-check.txt](../verification/round6-orchestrator-sbt-check.txt). Reviewer ran no sbt/shasum; two greps were refused by the read-only allowlist and not retried.

## Verdicts
(a) Code/technical: **APPROVE**.
  - Covers: the production code and tests the reviewer read, and the orchestrator log.
  - Does not cover: the specs it did not read (`CandidateRecallToolSpec`, the other review-package specs, `ErIdentifierAdversarialSpec`, `ErPositionAndIdAdversarialSpec`, `ErKit`), any behaviour on real labels or real data, and the stale-text items (findings 1 and 2), which are non-code.
(b) Full Phase 5 gate: **REQUEST CHANGES**. Gate APPROVE impossible while the human items below are absent.

## R5 verification
- R5-1 verified: `README.md:258` describes the real Names line.
- R5-2 verified: `Clusterer.scala:154` reads `edges.sortBy(e => (e.priority, -e.score, key(e)))` (priority-first); `RepairRound1Spec.scala:115-143`: in both tests the higher-score edge has the larger priority number and the lower-score edge the lower number, with a cannot-link joining a and c; under a score-first sort a-x (0.99) merges first, x-c is then refused, and the assertions at lines 126, 128, 140 and 142 fail, so the tests discriminate. The agent's caveat is accurate: the `ResolverRepairSpec` F3 test uses default score 1.0 on both edges and does not discriminate.
- R5-3 verified: `EndToEndSpec.scala:257-301` wraps `ThresholdDouble` in a counting `Adjudicator` and asserts `calls.get() > 0` (line 281) and `llm.nonEmpty` (line 282); the suite passes with 19 tests.
- Production code unchanged except the Clusterer restoration: the reviewer cannot prove this (the module is untracked, so git cannot diff it); by reading, `Clusterer.scala:154-160` is in its intended state and the repair record lists only test and README edits. Tree-id differs from round 5 (`2c80dae9...`), consistent with those edits. Review-queue hashes in the round-6 log match `run-status.md` and `docs/entity-resolution.md` section 10.
- R5-4 verified (`docs/entity-resolution.md:532-535`). R5-5/R5-6 only partly met at review time (findings 1-3).

## Findings (all LOW; none blocks the technical verdict)
1. `run-status.md` stale (line 8 says R5-1..R5-3 "are being repaired"; line 13 names the round-5 log as latest; line 47 "Next action" waits for the repair). Owner: orchestrator. Acceptance: reflect R5-1..R5-6 repaired and verified, cite the round-6 log with tree-id `4ed64a93...ea35` and 344, move the next action to the round-6 result, final-batch announcement and human decisions.
2. `PREPARED-human-gate.md` stale (line 7 "round 5 is the next re-check" and round-5 log; line 8 "rounds 1 to 4 ... REQUEST CHANGES" - round 5 returned code APPROVE WITH CONDITIONS and gate REQUEST CHANGES, and round 6 exists; lines 9 and 15 cite the round-5 log; line 19 "about lines 104-108" should be `modules/entity-resolution/README.md:106-110`, meta-parenthetical at 108-110). Owner: orchestrator.
3. `PREPARED-data-expansion-request.md:29` stale ("AFTER review round 3's sheet-wording fix"); reword: regeneration happens before any label exists and the current sheet wording is already fixed. Owner: orchestrator.
4. `docs/entity-resolution.md:482-495` section 11 replay note carries older-round values (341 tests, round-5 log as "the" re-run, round-3/4 replay) and does not mention the round-6 log (344). Internally labelled as history, so not false. Owner: documentation-engineer.
5. Test-quality notes, no engineer fix required (optional): `PipelineSpec.scala:110`, `:156`, `:92` and `ErDecisionAdversarialSpec.scala:250-261` use `assertNotEquals(..., REJECTED/ACCEPTED)` or accept Right or Left, which would pass if behaviour moved to another non-excluded outcome (they pin the safety property; sibling tests pin exact outcomes at `PipelineSpec.scala:84-93`, `:105-111`); `ErDecisionAdversarialSpec.bad(...)` checks only that some violation exists, not which (each `bad` has an `ok` baseline); `ScaleBoundsSpec.scala:130-152` 15 s bound measured at 6.88 s could flake on a slow machine (regression guard, not a correctness claim).

## Spec sweep
Read in full: MetricsSpec, ScaleBoundsSpec, Phase4IntakeSpec (+QueueIdentifierKindsSpec), IdRulesSpec, FeaturesSpec, LabelsAndSplitSpec (LabelFileSpec and SplitSpec), PipelineSpec, adversarial ErDecisionAdversarialSpec. No test found that would pass if the behaviour it pins were broken, apart from the weaker-assertion notes in finding 5 (examples verified: abstention counted as a miss with exact confusion counts `MetricsSpec.scala:21-47`; non-vacuous leakage detection in SplitSpec lines 112-144; Phase 4 intake accounting that sums to 133 with the exact reason map; `external.ids` agree/conflict/one-sided in FeaturesSpec).

## Is every engineer-fixable defect fixed?
Yes, as far as the reviewer read. No remaining defect in `modules/entity-resolution/**` that the entity-resolution-engineer can fix; remaining items are text corrections (findings 1-4) and optional test hardening (finding 5).

## What blocks a gate APPROVE (human or named owner; nothing inferred)
1. At least 200 distinct human-reviewed labels with real reviewer identity and timestamps on the final batch (effective independent size 34 components, no CJK pair, no work hard negatives); the orchestrator announces the final batch first. 2. Labeling-instruction wording (`README.md:106-110`), whether UNSURE counts toward the 200, the 60/40 split. 3. Metrics: freeze the split, leakage review, calibrate on CALIBRATION only, run evaluate and candidate-recall, repeat (possible only after labels). 4. The `adversarial -> entityResolution` build edge (F5), then build-engineer and test-engineer module-level adversarial coverage; human approves the edge. 5. `hadoop-blocking/1` bump or acceptance (F7). 6. Data-expansion decision with a protected `human-gate*.md` approval record. 7. DOI-conflict policy, RI-D3 acceptability including R4-6, Kravets / RI-D2 cross-script treatment. 8. Phase 4 intake scope. 9. Acknowledgement of accepted limits: N3, N7, N1 run-scoped canonical IDs, the best-effort label guard, the scale caveat F13. 10. A fresh final-tree review APPROVE, the summary and handoff files, and the human's own `human-gate.md`.

Risk noted by the reviewer: the human labeling-wording decision is still open, so the sheets may be regenerated if the human changes the wording, which would change the hashes.
