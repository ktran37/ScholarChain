# Work order P13B-ER1-REPAIR-01: endpoint-key agreement test, CLI statement, comments (entity-resolution-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-09-er-firewall-code-reviewer.md` findings P13B-R9-02, R9-03, R9-04. All limits and hard rules of `work-orders/P13B-ER1-entity-resolution-engineer.md` apply ($0, no network, no model call, **no held-out evaluation, no metric, no label file read, no label printed**, territory `modules/entity-resolution/**`, the `bgCopyClasspath` setting for `/7` commands, one plain Bash command per call, sbt in the foreground one at a time, never `dangerouslyDisableSandbox`, no Bash command containing "secret", "credentials" or ".key"). If a temporary mutation is denied by the permission classifier, report it and do not retry.

## Changes

1. **R9-02.** A synthetic test that writes the same pair as a queue line and as a Phase 4 export, with one DBLP side and one OpenAlex (or Crossref) side, and asserts that `FirewallArtifact.endpointKey` is equal on both paths (`Intake.readQueue` vs `Phase4Intake`). Optionally, a counts-only run of the real firewall over `src/test/resources/phase4-sample` that prints counts only (no pair IDs), if it adds evidence; say what it shows.
2. **R9-03.** State in `ResolveCli` (scaladoc and usage) and in the module README that the CLI adjudicator path accepts test doubles only, and that a real provider must come through `BoundedAdjudicator.firewalled`; pin in a test that `Doubles.byName` refuses every non-double name (if no such test exists).
3. **R9-04 (NIT).** Correct the `AdjudicationFirewallSpec` header comment (it uses real phase4-sample data and real queue side data of one HELD_OUT and one CALIBRATION pair, never printed, never sent to a provider) and the `SplitV7Cli` doc reference (`review.FirewallArtifact.derive`).

## Verification and report

`sbt -batch entityResolution/test`, then one `sbt -batch check`. Report contract (STATUS ... NEXT GATE), real counts and exit codes.
