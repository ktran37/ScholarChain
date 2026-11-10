# Review round 12 — code-reviewer, technical verdict (saved by orchestrator 2026-11-07)

VERDICT: APPROVE WITH CONDITIONS. Not APPROVE, so the technical target is not met. Full Phase 5 gate: not signed off (human decision).
Tree: fingerprint f78152f7b755d2081c029a59e9d804103e9e99c5347e0f9c3ab3b6f3affd017d (round-25 sbt check, exit 0 captured). Reviewer did not recompute it.

## Closure of round-11 findings (by reading)
- F1 whole-queue components, queue-level leakage, /5: closed (Split.scala:55, :78, :108-122).
- F2 candidate-recall provenance inputs: closed (CandidateRecallTool.scala:275-296, :353). Output paths still missing: finding 7.
- F3 manifest paths: NOT counted; open human decision.
- F4 notes-only row rejected: closed (Labels.scala:339-345; ReviewCli.scala:56).
- F5 batch manifest without queueSha256 refused: closed (Bindings.scala:175-185, wired into Evaluation.scala:680/690 and ReviewCli.scala:741-745, 725-749). See finding 5.
- F6 null provider to FAILED_CLOSED: closed (Adjudication.scala:360-363).
- F7 no .tmp- leftover: closed (Outputs.scala:56-73).
- F8 all-or-nothing evaluate: closed for move failure (EvaluateCli.scala:219-237; ReviewCli.scala:120-165). See finding 6.
- F9 conflicting workIds refused: closed (CandidateRecallTool.scala:122, :255-270). See findings 2 and 3.

## Leakage: PASS (by reading; limits stated by reviewer). Matching-side files do not import review, Split, Labels or EvaluationTool. Imports past line 14 unverified in several files. IndependenceSpec: 12 tests, 0 failed (log), contents not read.
## Boundary: PASS for entityResolution (depends on core only; no cycle). Exception: finding 1.

## Findings
1. MED — build.sbt:9-12, 146-154 (uncommitted): `adversarial` now dependsOn `entityResolution`. CLAUDE.md says module-graph changes are build-engineer changes needing human review. The edge is test-only and was approved by the human on 2026-11-06 (run-status item 2) for module-level tests, but CLAUDE.md and docs/agents.md do not list it; that is in the unratified H7 patch. Owner: build-engineer, with human review before the commit that carries it. [HUMAN: confirm the edge or ask for revert.]
2. LOW — CandidateRecallToolSpec.scala:89-101: F9 conflict test asserts only isLeft; should assert the refusal message contains "appears with different workIds". [entity-resolution-engineer]
3. LOW — CandidateRecallTool.scala:132, 255-270: same workId with different author lists is accepted; `headOption` takes first in file order. [entity-resolution-engineer]
4. LOW — QueueIO.scala:121, 130, 164, 169: `groupKeys: []` accepted; becomes component keyed `item:<pairId>`, not a group key. [entity-resolution-engineer]
5. LOW — ReviewCli.scala:741-745 duplicates Bindings.scala:175-185 rule; no test covers the freeze-split F5 branch or the F4 guard column. [entity-resolution-engineer]
6. LOW — ReviewCli.scala:153-162: restore `Files.write` failure masks the original exception and skips restoring other moved files; doc comment lines 111-119 do not say so. [entity-resolution-engineer]
7. LOW — candidate-recall report (CandidateRecallTool.scala:275-296, 353) and split manifest (Split.scala:146-223) record input paths but not output paths (CLAUDE.md rule 3). [entity-resolution-engineer]

## Reviewer's blocked commands
Three backslash-pipe grep calls were blocked by guard-dangerous.sh (family 4b) and were not retried. Repository-wide grep was therefore unavailable to the reviewer; locations were found by Read.

## Remaining review coverage gaps
Not read: review/Batch.scala, ReviewPairs.scala, SourceRecords.scala, TextNorm.scala, Csv.scala, CliArgs.scala, TestSupport.scala, core/Validator.scala, core/Contracts.scala, IndependenceSpec, about 40 of 41 round-11 module test files, all 15 adversarial specs, docs/entity-resolution.md, README lines 270-394 and 470-end. These must be covered before a final APPROVE.
