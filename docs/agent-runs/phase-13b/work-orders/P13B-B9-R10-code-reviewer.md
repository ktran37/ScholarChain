# Work order P13B-B9 round 10: review of P13B-B5-REPAIR-02, P13B-B7-FOLLOW-04, P13B-ER1-REPAIR-01, P13B-B4-REPAIR-02 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope (uncommitted working tree):
- **B5-REPAIR-02** (rag-engineer): R6-03 (`ClientDescriptor.Invalid` for a live model without a descriptor), R6-04 / R6-08 documentation, deployed time bounds, `prompts/models/models-v3.md` (v2 kept). Work order `work-orders/P13B-B5-REPAIR-02-rag-engineer.md`; report `agent-reports/p13b-b5-repair-02-rag-engineer-report.md`; log `part-b/verification/p13b-b5-repair-02-sbt-check.txt`. Close or keep open R6-03, R6-04, R6-08.
- **B7-FOLLOW-04** (infra-engineer): `scripts/run-batch-task.sh`, `scripts/README.md`, `infra/terraform/README.md`, `envs/course/main.tf`, `variables.tf`, `scripts/test/**`. Work order `work-orders/P13B-B7-FOLLOW-04-infra-engineer.md`; report `agent-reports/p13b-b7-follow-04-infra-engineer-report.md`; evidence `scripts/test/evidence/p13b-b7-follow-04/` (orchestrator `shasum -c` exit 0). Close or keep open R9-01. Check the `--run-id` rule for loader and ER against how each family uses the value, and the IAM confirmation for the ER role.
- **ER1-REPAIR-01** (entity-resolution-engineer): `EndpointKeyAgreementSpec`, `ResolveCliDoublesOnlySpec`, `Adjudication.scala` (`Doubles.Names`), `ResolveCli.scala`, README, comment fixes. Work order `work-orders/P13B-ER1-REPAIR-01-entity-resolution-engineer.md`; report `agent-reports/p13b-er1-repair-01-entity-resolution-engineer-report.md`; log `part-b/verification/p13b-er1-repair-01-sbt-check.txt`. Close or keep open R9-02, R9-03, R9-04. Condition 3 stays the focus: confirm the counts-only firewall run reads no label file and prints no pair ID, key or text.
- **B4-REPAIR-02** (storage-engineer): `DynamoKeyValueStore.scala`, `DynamoKeyValueStoreSpec.scala`. Report `agent-reports/p13b-b4-repair-02-storage-engineer-report.md`; log `part-b/verification/p13b-b4-repair-02-sbt-check.txt`. Close or keep open R6-06.

Also: list every earlier finding (R1-R9) that is still open, with its route, so the gate proposal can carry them.

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt or terraform (build-engineer's sbt is running). Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files. Do not read label files.

Report: verdict; earlier findings closed or open; new findings `P13B-R10-NN` with severity, file:line, owner, fix; report contract (STATUS ... NEXT GATE).
