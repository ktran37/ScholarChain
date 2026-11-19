# Work order P13B-B7-FOLLOW-06: ER run-time floor, scripts README cost line (infra-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B.

Sources:
- `agent-reports/p13b-b6-repair-02-service-engineer-report.md`: the derived ER per-call timeout is 435 s, and `--max-seconds` below 495 exits 2;
- `agent-reports/p13b-b7-follow-05-infra-engineer-report.md`, RISKS;
- `agent-reports/p13b-b10-docs-documentation-engineer-report.md`, discrepancy 2.

All limits and host rules of `work-orders/P13B-B7-infra-engineer.md` apply:
- $0, **no AWS call of any kind**, no sbt;
- territory `infra/terraform/**` and `scripts/**`;
- one plain Bash command per call;
- no Bash command containing "secret", "credentials" or ".key";
- do not edit `infra/terraform/modules/observability/main.tf`.

## Changes

1. **ER run-time floor.** In `scripts/run-batch-task.sh` `check_family_args`, refuse an `entity-resolution` run whose `--max-minutes` gives BatchMain a `--max-seconds` below 495. Use the script's real rule for turning `--max-minutes` into `--max-seconds` (the 120 s stop margin). Refuse it before any AWS call, with a clear message citing P13B-B6-REPAIR-02. Keep the constant next to `ER_HTTP_REQUESTS_PER_CALL` with a provenance comment: it is valid for the deployed settings (120000 ms, maxRetries 2) and must change with them. Do not change the loader's bounds. Add tests and mutants: below the floor is refused, at the floor is accepted.
2. **`scripts/README.md`.** The `run-batch-task.sh` ER cost line, around line 169, still says 100 × 2048 = 204800 output tokens, $0.10. Change it to match the dry-run line and `infra/terraform/README.md`: up to 3 HTTP requests per counted call, 614400 output tokens, about $0.31, input tokens on top. Also state the new ER `--max-minutes` floor and the 435 s per-call timeout.
3. Add the floor to the `infra/terraform/README.md` ER rows too.

## Verification and report

- Run `scripts/test/run-all.sh`.
- Run `shellcheck -x` on the changed scripts.
- Run mutants for the changed rule.
- Run `bash scripts/test/test-doc-citations.sh`.
- Put the evidence under `scripts/test/evidence/p13b-b7-follow-06/` with SHA256SUMS; run the account-ID check first.
- End with the report contract (STATUS ... NEXT GATE).
