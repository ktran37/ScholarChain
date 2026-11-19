# Work order P13B-B7-FOLLOW-04: ER family text, run-id check, models-v3 citations (infra-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources: `reviews/part-b-round-09-er-firewall-code-reviewer.md` P13B-R9-01; `agent-reports/p13b-b6-er-01-service-engineer-report.md` (BLOCKED-ON OWNER infra-engineer); `agent-reports/p13b-b5-repair-02-rag-engineer-report.md` (stale `models-v2.md` citations). All limits and host rules of `work-orders/P13B-B7-infra-engineer.md` apply: $0, **no AWS call of any kind**, no sbt, territory `infra/terraform/**` and `scripts/**`, one plain Bash command per call, no Bash command containing "secret", "credentials" or ".key". **Do not edit `infra/terraform/modules/observability/main.tf`** (a services test reads it while an sbt gate is running).

## Changes

1. **R9-01.** Replace the stale "entity-resolution exits 6 / firewall not available yet / an execution today ends FAILED" text in `scripts/run-batch-task.sh` (header and dry-run note), `scripts/README.md`, and the `infra/terraform/README.md` batch row with the real behaviour: firewalled adjudication (HELD_OUT gold pairs skipped, never sent to a model); call budget `min(100, --max-pairs)` (output up to 2048 tokens per call); `--run-id` is the Hadoop run whose `curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/` export is read; if that export is absent the job exits 6 with nothing written and no model call; output create-only to `curated/entity-resolution/<snapshot>/<erRunId>/` with `manifest.json` last. Update `test-run-batch-task.sh` and mutant V20 accordingly. Add `--run-id` validation `^run-[0-9a-f]{32}$` for the `entity-resolution` family in `check_family_args` (and say whether the loader's `--run-id` has the same form; do not change it unless it does).
2. Repoint `prompts/models/models-v2.md` citations to `prompts/models/models-v3.md` in `infra/terraform/README.md` (rows around 90, 93, 94), `infra/terraform/envs/course/main.tf:264` and `variables.tf:155` (the facts are unchanged; v3 is the current page).
3. Confirm by reading (no change expected) that the entity-resolution role in `modules/runtime/main.tf` grants exactly the actions in the B6-ER-01 report's IAM list.

## Verification and report

`terraform fmt -check -recursive`, `terraform validate` in `envs/course`, `scripts/test/test-terraform-offline.sh`, `scripts/test/run-all.sh`, `shellcheck -x` on changed scripts, mutants for the changed rules; evidence under `scripts/test/evidence/p13b-b7-follow-04/` with SHA256SUMS (account-ID check first). Report contract (STATUS ... NEXT GATE).
