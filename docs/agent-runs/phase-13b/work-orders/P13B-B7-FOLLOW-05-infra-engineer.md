# Work order P13B-B7-FOLLOW-05: ER cost line qualifier, README step 7 (infra-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources: `reviews/part-b-round-10-repairs-code-reviewer.md` P13B-R10-02 (LOW) and P13B-R10-03 (NIT). All limits and host rules of `work-orders/P13B-B7-infra-engineer.md` apply: $0, **no AWS call of any kind**, no sbt, territory `infra/terraform/**` and `scripts/**`, one plain Bash command per call, no Bash command containing "secret", "credentials" or ".key". Do not edit `infra/terraform/modules/observability/main.tf`.

Context: the human decided (2026-11-18) that the ER per-call timeout is derived from the model budget (service-engineer, P13B-B6-REPAIR-02), so one counted ER call can send up to 1 + maxRetries = 3 HTTP requests.

## Changes

1. **R10-02.** `scripts/run-batch-task.sh` ER dry-run cost line: state the bound as N counted calls, up to 3 HTTP requests each, so at most N × 3 × 2048 output tokens, with input tokens on top (match the README rows). Update `test-run-batch-task.sh` and the matching mutants.
2. **R10-03.** `infra/terraform/README.md` around line 356 (step 7): `embedding` is not a one-off family (it runs only in the worker service); correct the text.

## Verification and report

`scripts/test/run-all.sh`, `shellcheck -x` on changed scripts, mutants for the changed rule; evidence under `scripts/test/evidence/p13b-b7-follow-05/` with SHA256SUMS (account-ID check first). Report contract (STATUS ... NEXT GATE).
