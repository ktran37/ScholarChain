# Work order P13B-B9 round 9: review of P13B-ER1, P13B-B6-ER-01, P13B-B7-FOLLOW-03 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope (uncommitted working tree):
- **ER1** (entity-resolution-engineer): `modules/entity-resolution/**` (firewall artifact, `AdjudicationFirewall`, `BoundedAdjudicator.firewalled`, `ResolveEntry`, `firewall-artifact-v7` command, README). Report `agent-reports/p13b-er1-entity-resolution-engineer-report.md`; log `part-b/verification/p13b-er1-sbt-check.txt`.
- **B6-ER-01** (service-engineer): `EntityResolutionJob`, `BatchMain`, `ErBatchJobSpec`. Report `agent-reports/p13b-b6-er-01-service-engineer-report.md`; log `part-b/verification/p13b-b6-er-01-sbt-check.txt`.
- **B7-FOLLOW-03** (infra-engineer): `scripts/run-batch-task.sh`, `scripts/smoke-test.sh`, READMEs, comments. Report `agent-reports/p13b-b7-follow-03-infra-engineer-report.md`; evidence `scripts/test/evidence/p13b-b7-follow-03/` (orchestrator `shasum -c` exit 0). Close or keep open R8-01..R8-04, R8-07 (1).

**Condition 3 is the focus** (`human-gate-professor-approval-2026-11-17.md`): verify that nothing reads label files; that the artifact holds only pair ID, endpoint key and partition; that it is pinned and derived from the frozen manifest (whose sha256 is pinned); that a HELD_OUT pair can never reach a model call or a cache read (including renamed, swapped, re-spelled pairs; including the in-memory and CLI paths); that the held-out evaluation path is separate; that the synthetic constructor cannot take real inputs; and that tests use synthetic data. Also check: the whole-run policy (skip vs refuse; ER1 assumptions 1 and 2) and give your view; `--run-id` meaning change and the Phase 4 JSON-lines input path; create-only writes with `manifest.json` last; IAM facts vs the entity-resolution role in Terraform; the R7-03/R7-04 behaviour kept; the 100-call budget cap; the stale "exits 6" text in scripts.

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt or terraform (rag-engineer's sbt is running). Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files. Do not read the label files yourself; reading the artifact and the frozen manifest's structure is enough.

Report: verdict; earlier findings closed or open; new findings `P13B-R9-NN` with severity, file:line, owner, fix; report contract (STATUS ... NEXT GATE).
