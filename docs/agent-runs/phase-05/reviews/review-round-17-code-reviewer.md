# Review round 17 — code-reviewer, re-review of round-16 repairs (saved by orchestrator 2026-11-07)

VERDICT: APPROVE WITH CONDITIONS. Not APPROVE. No HIGH finding. Full Phase 5 gate: human decision.
Tree: fingerprint 9cd8ec8b60ee06db04876a19786f0786f8723e03c534a8cdeb27de7b35fa13c5 (round 32 sbt check, exit 0 captured). The reviewer did not recompute the fingerprint.

## Round-16 items
- F2 (Phase4Intake candidate path): fixed; no observable change.
- F3 (sourceVersionDefinition): documentation only, as requested. Record-level sourceVersion is still the 23-character hash prefix (Resolver.scala:435), accepted by the brief.
- F4 (PipelineSpec): PARTLY fixed. The presence-count assertion is real, but line 207 compares two identical constructions and cannot fail (N2).
- F5 (GuardOptionBSpec name): fixed.
- F6 (Wo17 skip): fixed.
- F7 (Wo22 exit): fixed.
- F8 (Wo14 stderr): fixed for D3; NOT fixed for D4 and D5 (N1).
- F9 (deep JSON): fixed (SafeJson depth guard, MaxDepth 100; SourceRecords parse wrapped).
- F10 (policyOverride value): fixed.
- F11 (5000 evidence): fixed as PINNED behaviour; human decision still open (domain).
- F12 (ORCID vacuous): fixed.
- F13 (exit 2): fixed.

## New findings
N1 LOW — modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Wo14ReviewSpec.scala:175 and 202: D4 and D5 use assertNotEquals(...,0), so exit 2 (usage error) would pass. D5 has no message assertion. Owner: entity-resolution-engineer. Fix: assertEquals(...,1) and assert the refusal message, as D3 does.
N2 LOW — PipelineSpec.scala:194-207: line 207 compares two identical constructions and cannot fail; the claim "adding only missing data does not change the score" is not tested in any form. Owner: entity-resolution-engineer. Fix: compare the PRESENT and MISSING states under the stated property, or rename the test.
N3 LOW — Phase4Intake.scala:62 with Intake.scala:329 and 382: line numbers come from two different files (match-candidates and pair-candidates), but the conflict and dedupe order sorts by (line, pairId) only. A candidate at match-candidates line 40 and a coauthor pair at pair-candidates line 3 with the same endpoints: the coauthor pair is kept and the candidate reported as DUPLICATE_PAIR. Outcome is the same; kept ID and provenance differ. Owner: entity-resolution-engineer. Fix: order by (file rank, line, pairId) with a documented file rank, or document the cross-file rule; add a two-file test.
N4 INFO — tests/adversarial/.../erpipeline/ErpReviewToolsSpec.scala:230-233 and 257: disjunctive assertions (`!exists || count == 0`) pass when nothing is written. Owner: test-engineer. Fix: assert the refusal exit code and the absence of output explicitly.
N5 INFO — review/SourceRecords.scala:267 and 324: a refused JSON line is counted only as CROSSREF_LINE_UNUSABLE or OPENALEX_LINE_UNUSABLE; the refusal reason (TOO_LARGE or NOT_JSON) is not recorded. Provenance gap. Owner: entity-resolution-engineer.

## Leakage: no violation in changed files (Resolver, Phase4Intake, Intake). Other matching-side files not re-read this round.
## Boundary: entityResolution dependsOn(core) only (build.sbt:139-144). Adversarial edge test-only, open item.
## Coverage: changed files read in full; round 32 output lines 1-587 and 1100-1199 read; 588-1099 not read individually. Not read: README, test resources, review-queue and golden data, core source, hadoop module. The reviewer's git diff was blocked by the guard hook (reported verbatim in its report); the untracked module files cannot be diffed.
