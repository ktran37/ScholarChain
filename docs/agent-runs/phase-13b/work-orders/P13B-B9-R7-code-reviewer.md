# Work order P13B-B9 round 7: review of P13B-B6 (code-reviewer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Read-only; you write nothing.

Scope (uncommitted working tree): `modules/services/**` changes from P13B-B6. Work order `work-orders/P13B-B6-service-engineer.md` (items 1-9) plus the orchestrator's message adding R6-03 and R6-05 (recorded in `part-b/run-status.md`, round 6 section); report `agent-reports/p13b-b6-service-engineer-report.md`; check log `part-b/verification/p13b-b6-sbt-check.txt`. Also read: `human-gate-professor-approval-2026-11-17.md` condition 3; reviews round 5 (R5-02, R5-05, R5-07, R5-12) and round 6 (R6-03, R6-05); round 4 (R4-02); the B7 report (per-task env, batch contract).

Check at least: `SecretsManagerTokenSource` (fail closed, refresh rule, no value in logs, probes never read the secret); the deployed composition really uses `LiveClients.deployed` and `ModelClients.deployed`, every deployed refusal (R2-05 b, R5-12), and that no main code references `org.scholarchain.storage.api.memory` (R4-02) or any `software.amazon.awssdk` type (R1-02); `BatchMain` (allowlist, `-` refusal, exit codes, no API token, `embedding` concurrency 1, one summary line with provenance); the ER adapter's provenance and model-ID check (R5-02) and that `entity-resolution` fails closed (exit 6) without touching data; the sync-to-202 hand-off and the per-call bound (R6-05) and what this means for `scripts/smoke-test.sh`; the dashboard events against `observability/main.tf`; `GuardedModel` forwarding the descriptor (R6-03, with its fail-before); `ServiceRuntime.store` throwing in deployed mode; any change to local mode or the golden files (there should be none).

Bash: only your allowlisted read-only commands, one plain command per call; do not run sbt or terraform (build-engineer's sbt is running). Never run a Bash command containing "secret", "credentials" or ".key"; use Read for such files.

Report: verdict; earlier findings closed or open (R4-02, R5-02, R5-05, R5-07, R5-12, R6-03, R6-05); new findings `P13B-R7-NN` with severity, file:line, owner, fix; report contract (STATUS ... NEXT GATE).
