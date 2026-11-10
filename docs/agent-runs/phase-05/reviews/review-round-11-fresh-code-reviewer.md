# Review round 11 — fresh code-reviewer, technical verdict (saved by orchestrator 2026-11-07)

VERDICT: REQUEST CHANGES (technical). Full Phase 5 gate: human decision, not given here.
Tree: HEAD d8d3bff plus working changes; fingerprint 3e2960155ae4e89fc66d0e53feaedd44523e90a31f553527aaf2a0c2cd241257 (as stated in the round-20 header; not recomputed by the reviewer).
Scope limit: the reviewer read about 25 production and test files in full; 41 of 44 module test files and 15 adversarial Phase 5 specs were NOT read. Those remain open coverage gaps.
Tool limit: the reviewer's `find` and `git -C` commands were blocked by its read-only allowlist. It used `ls` and plain `git status`. It did not run sbt.

## Findings (owner in brackets)

1. HIGH — split components computed from labelled pairs only. `review/Split.scala:68-69`. The contract (Split.scala:24-27, README:173-177) says pairs sharing any key form one component across the queue. An unlabelled bridge pair can therefore place two linked labelled pairs in different buckets. No test covers an unlabelled bridge. [entity-resolution-engineer]
2. MED — candidate-recall reports carry no input provenance. `review/CandidateRecallTool.scala:178-194, 264-298`. No sha256 or path for queue, labels, split, works export or match-candidates export. [entity-resolution-engineer]
3. LOW — batch, split and evaluation manifests record hashes but not input or output paths (`Split.scala:122-200`, `Batch.scala:167-238`, `Evaluation.scala:776-786`). [entity-resolution-engineer]
4. LOW — a notes-only label row is treated as unlabelled (`Labels.scala:339-340`; `ReviewCli.scala:58-59`); README:99-101 says a partly filled row is rejected. [entity-resolution-engineer; test case to test-engineer]
5. LOW — a batch manifest without `queueSha256` binds to any queue (`Bindings.scala:175-179`; `ReviewCli.scala:733-740`). [entity-resolution-engineer]
6. LOW — a provider returning null escapes fail-closed (`adjudicate/Adjudication.scala:356-381`), as a MatchError. Latent: shipped doubles never return null. [entity-resolution-engineer; null-provider test to test-engineer]
7. LOW — a failed decision write leaves a `.tmp-<runId>` directory (`run/Outputs.scala:48-57`). [entity-resolution-engineer]
8. LOW — `evaluate` writes files sequentially, not all-or-nothing (`EvaluateCli.scala:227-230`). Undocumented, not wrong. [entity-resolution-engineer]
9. LOW — candidate-recall endpoint lookup takes the first work in file order (`CandidateRecallTool.scala:124, 131`). [entity-resolution-engineer]
10. LOW — documentation accuracy: README:253 says `entity-work-grouped-split/3` (code is /4); README hash table titles and "round 12 header" reference; README:3 provenance meta-comment (human directive: no meta-comment); two stacked doc comments in `ReviewCli.scala:10-15`. [entity-resolution-engineer]

## Clean checks (reviewer's reading)

- Leakage into matching: no matching package imports `review`; intake reads identity-neutral fields only; resolver writes label fields as empty strings; batch selection reads the queue only.
- Module boundaries: `entityResolution` depends on `core` only (build.sbt:139-144). The adversarial edge to entityResolution is human-approved for tests; it is not yet listed in CLAUDE.md or docs/agents.md (already in the unratified H7 patch).
- Labelling wording matches the draft word for word; the human's own record was not available to the reviewer.

## Orchestrator note

Finding 1 changes the grouping design, but the design text already says what the code must do. The change alters assignments, so the split version changes. No split is frozen yet. The human must still confirm the change before any split is frozen.
