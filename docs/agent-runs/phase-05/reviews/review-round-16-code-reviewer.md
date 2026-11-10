# Review round 16 — code-reviewer, technical verdict (saved by orchestrator 2026-11-07)

VERDICT: APPROVE WITH CONDITIONS. Not APPROVE. No HIGH defect; no leakage or provenance break found. Full Phase 5 gate: human decision.
Tree: fingerprint d40776026940a97356e247aac6323f460a9110cb3b181840ed9e6db6769e283b (round 31 sbt check, exit 0 captured). Reviewer read every listed file in full; it did not read README.md, test resources, review-queue and golden data, the hadoop module, core source, or round 31's output file.

## Findings
F1 MEDIUM — HUMAN RULING NEEDED. Pipelines.scala:254-276: an IdVerdict.AGREE returns ACCEPTED before structural rules are consulted, so RI-D1 (Pipelines.scala:419-420) is unreachable for AGREE. Clusterer.scala:185-187, 255, 268 treats a shared source record as a cannot-link. Resolver.scala:549-552 raises CLUSTER_CANNOT_LINK. Scenario: one DBLP record lists two authors at positions 1 and 2 with the same ORCID; the pair is ACCEPTED (counted as accepted) but the merge is refused, so decisions and canonical links disagree. Mitigation: shadow REJECTED sets disagreement and EVIDENCE_DISAGREEMENT; only a guarded-pair test pins this (Round12ResolveSpec.scala:508-518). Human question: may an exact identifier ACCEPT two mentions of one source record? Then a pinned test either way. Owner: entity-resolution-engineer after ruling.
F2 LOW — Phase4Intake.scala:267 calls Intake.dedupe, not resolveDuplicates; Intake.scala:357-362 says every caller uses the conflict-first order. No effect today (candidate endpoints come from one mention table). Owner: entity-resolution-engineer.
F3 LOW — Resolver.scala:435: RunContext.sourceVersion = inputDigest.take(23), a truncated hash used as provenance.sourceVersion for every DERIVED decision and link; CLAUDE.md rule 3 asks for the source dataset version. Owner: entity-resolution-engineer.
F4 LOW (weakened) — PipelineSpec.scala:185-197: "adding only MISSING data does not change the score" compares inputs already missing in the original; cannot fail. Owner: entity-resolution-engineer.
F5 LOW (name) — GuardOptionBSpec.scala:123-130: name says "at or above accept by score alone stays UNRESOLVED"; comments say these pairs score below accept. Owner: entity-resolution-engineer.
F6 LOW (skipped) — Wo17ReviewSpec.scala:237-241: `if (n != "policy-hash-num")` skips the candidate-recall outcome check. Owner: entity-resolution-engineer.
F7 LOW (loosened) — Wo22ReviewSpec.scala:179: `c == 0 || c == 3`; exit 3 cannot occur there. Owner: entity-resolution-engineer.
F8 LOW (loosened) — Wo14ReviewSpec.scala:145-158: `!= 0` for D3 cases also passes exit 2; check() helper (61-74) discards stderr. Owner: entity-resolution-engineer.
F9 LOW — SourceRecords.scala:264, 320: Try(ujson.read(text)) without SafeJson guard; StackOverflowError is fatal and not caught, so a deeply nested committed line aborts QueueBuilder.run. Owner: entity-resolution-engineer.
F10 LOW (weak) — tests/adversarial erpipeline/ErpResolvePipelineSpec.scala:531: asserts only that "policyOverride" is present, not its value. Owner: test-engineer.
F11 LOW (asserts less than name) — er/ErPositionAndIdAdversarialSpec.scala:235-244: checks only isSuccess for a 5000-evidence decision. Owner: test-engineer.
F12 LOW (vacuous on Left) — er/ErIdentifierAdversarialSpec.scala:114-115: forall is true when parse is refused. Owner: test-engineer.
F13 LOW (loosened) — erpipeline/ErpReviewToolsSpec.scala:568: `code != 0` passes exit 1 or 2 for a malformed freeze-batch line. Owner: test-engineer.
INFO: timing assertions (ClustererSpec.scala:154; ScaleBoundsSpec.scala:59, 151) depend on the machine.

## Leakage: none found (matching-side files do not import review, read labels, splits, review tools or evaluation output). Known exception: eval/Eval.scala (open human decision).
## Boundary: entityResolution dependsOn(core) only; adversarial test-only edge to hadoop and entityResolution (known open item).
## Provenance: decisions and links carry versions, inputs and counters; gap F3.
## Known open items, not defects: RI-D1/RI-D4 (ErpRound15GuardPathsSpec.scala:325-358); bridge cluster (:227-260); D5 splitVersion "x" (ErpRound15EvaluationSpec.scala:1367-1378); eval/Eval.scala placement; adversarial build edge; manifest-path question.

## Not read by round 16: README.md, test resources (phase4-sample/*), review-queue and golden data, tests/adversarial/run-adversarial.sh, core source, hadoop module, project/*. Coverage gap listed.

## Orchestrator routing (2026-11-07): F2-F9 to entity-resolution-engineer; F10-F13 to test-engineer; F1 to the human (ruling needed before any change).
