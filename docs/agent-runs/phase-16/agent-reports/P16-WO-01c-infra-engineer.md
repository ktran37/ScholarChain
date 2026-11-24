# P16-WO-01c infra-engineer: targeted plan, deploy and cleanup for the Anthropic key store (condensed, rounds 0-1)

Assembled by the orchestrator from the agent's reports (2026-11-23). Scope: `infra/terraform/**`, `scripts/**`. Plan only, offline only: no AWS call, no apply.

## Round 0

- One target, `module.identity.aws_secretsmanager_secret.this["anthropic"]` (`SC_ANTHROPIC_SECRET_ADDR` in `scripts/lib/common.sh`); AWS-managed key `aws/secretsmanager` (no customer key, alias or key policy); no resource policy, no secret version; import blocks not planned (mock plan: 1 create, no import).
- Terraform change: the targeted plan failed with `Error: Invalid index ... output "api_token_secret_arn"`; `outputs.tf` now uses `lookup(module.identity.secret_arns, "api-token", null)` (full plans unchanged; rollback fixture plan unchanged).
- `plan.sh --anthropic-secret`; `deploy.sh` kind `anthropic-secret` (no image, push, revision check or smoke; all record checks kept; refuses anything but that one create or update, any import, and a recovery window other than 0); `cleanup.sh --anthropic-secret` (list and `--execute` under a record with `scope: anthropic-secret` and `destroy-count: 1`; state must hold that one address; state empty after; recovery window 0, ForceDeleteWithoutRecovery); the full cleanup refuses a scoped record.
- Read identity at run time: the human's own profile; `ScholarChainReadOnly` lacks `secretsmanager:GetSecretValue`. No IAM change.
- Fail-before (old scripts): `FAIL: plan --anthropic-secret: expected exit 0, got 1: ::fail:: unknown argument: --anthropic-secret`; `FAIL: anthropic-secret dry run`; `FAIL: full cleanup with a scope: anthropic-secret record: expected a refusal, got exit 0`; `FAIL: plan_kind: the Anthropic secret only -> anthropic-secret`.
- Pass-after: `PASS: 51 checks (scripts/plan.sh)`, `PASS: 102 checks (scripts/deploy.sh)`, `PASS: 78 checks (scripts/cleanup.sh)`, `PASS: 80 checks (scripts/lib/common.sh)`, `PASS: 125 terraform test runs` incl. `run "anthropic_secret_plan"... pass`.
- `check.sh` steps shell-syntax, shell-lint, terraform-fmt, terraform-init, terraform-validate, terraform-test, trivy, script-tests: PASSED (partial run, "NOT A PASS" by design). Estimate under $0.02 of AWS (public list prices from memory, not checked).

## Round 1 (review findings 1, 4, 5)

- Finding 1: `SC_PRIOR_MANAGED_JQ`; the targeted kind only when the prior state holds no other managed resource; `plan.sh --anthropic-secret` refuses a deployed state.
- Finding 4: `refuse_full` in `cleanup.sh` (the full cleanup on a key-only state refuses with a clear message); realistic outputs in the targeted tests.
- Finding 5: in-place update tests (they passed before too: coverage, not a fix).
- Fail-before: `FAIL: plan --anthropic-secret on a deployed state: expected a refusal, got exit 0`; `FAIL: expected 'full plan for 909d272e…' in anth-deployed.out`; the clear cleanup message missing (old: `::fail:: no bucket_names output`); `FAIL: plan_kind: an untargeted plan whose only change is the Anthropic entry, on a deployed state -> full`.
- Pass-after: plan 54, deploy 104, cleanup 81, common 83 checks; 125 terraform test runs; full script suite `run-all.sh`: "script test files failed: 0". shellcheck rc=0, `terraform fmt -check` rc=0, `terraform validate` "Success! The configuration is valid."

## Runbook (for the human, same day)

0. Clean tree (commit 1). Optional read-only `aws secretsmanager describe-secret --secret-id scholarchain-course/anthropic`: expect ResourceNotFoundException.
1. `scripts/plan.sh --env course --anthropic-secret` with the read-only role (export the role session if the provider cannot load the profile; `infra/terraform/README.md`, "Running a plan"). Expect 1 to add, 0 destructive, IAM 0; note plan file, plan sha256, git-sha.
2. Sign the deploy record (approval: deploy; environment; git-sha; plan-sha256; allow-destructive: no; allow-scale-down: no; estimated-cost-usd 0.02; max-cost-usd 0.50).
3. `scripts/deploy.sh --env course --plan-file <plan> --approval-record <record>` dry run, then with the own apply profile and `--execute`.
4. Put the key in without printing it (`put-secret-value --secret-string file://...` from a mode-600 temporary file outside the repository, printing only the VersionId; delete the file after).
5. The single held-out run (WO-03).
6. `scripts/cleanup.sh --env course --anthropic-secret` list mode: expect `DESTROY count: 1`, recovery window 0 days.
7. Sign the cleanup record (approval: cleanup; environment; scope: anthropic-secret; destroy-count: 1; data-loss-acknowledged: yes).
8. `scripts/cleanup.sh --env course --anthropic-secret --execute --approval-record <record>`: expect state empty, `ScholarChainReadOnly` untouched.
