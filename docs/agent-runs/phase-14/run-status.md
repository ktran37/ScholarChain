# Phase 14 (apply and deploy through human approval): run status

Orchestrator log for Phase 14. Work order: `README.md`, "Phase 14: apply and deploy through human approval". Account IDs are masked here (`********8009` for the ScholarChain project account; the management account and organization are named by role only). Raw logs stay in gitignored `target/`; `scripts/archive-evidence.sh` produces the redacted evidence directory at the end of the phase.

## 2026-11-18: prerequisites

- Phase 13b post-commit evidence (clean-commit `package.sh` and fresh-clone `check.sh` at `8e3e748`, ALL GATES PASSED) committed as `a65e9df`.
- Human: account upgraded to the Paid Plan in AWS Settings (payment method added).
- Human: `infra/terraform/envs/course/course.local.tfvars` (gitignored) holds `budget_alert_emails` (one address, chosen by the human in chat). Every full plan and every rollback passes `--var-file infra/terraform/envs/course/course.local.tfvars`.

## 2026-11-18/19: bootstrap (ECR repositories only)

| Attempt | Plan (sha256, source commit) | Record | Result |
|---|---|---|---|
| 1 | `aa35f7b8…bcb7` at `a65e9df`, 4 to add | `human-gate-deploy-bootstrap-a65e9df.md` (`02871ee`) | `deploy.sh --execute` 2026-11-19T03:58Z: both `ecr:CreateRepository` calls denied by an explicit deny in organization SCP `p-ig7uevns`. Nothing created; the local state was rewritten (0 resources), so the plan became stale. |
| 2 | `6002ed79…6dbb` at `02871ee`, 4 to add | `human-gate-deploy-bootstrap-02871ee.md` (`50822d1`) | `deploy.sh --execute` 2026-11-19T04:14Z: denied again, now by SCP `p-3wxhh0vz`. Nothing created; plan stale. |
| 3 | `721fcd99…abba` at `50822d1`, 4 to add | `human-gate-deploy-bootstrap-50822d1.md` (`2b3ebe3`) | `deploy.sh --execute` 2026-11-19T04:29:57Z: **Apply complete, 4 added** (`scholarchain-course/services`, `scholarchain-course/batch`, two lifecycle policies). `target/deployments/course-20261119T042951Z/deployment.json` (planKind bootstrap). |

Cause and fix of the denials:

- Wrong first diagnosis (orchestrator): the $20 project spend limit, because the published spend-limit SCP is the only published new-experience policy that names `ecr:CreateRepository`. The human set the limit in AWS Settings, then activated advanced features (irreversible; it removes every spend limit and makes the human the organization administrator). The second attempt was still denied, so that diagnosis was wrong; record 2's statement about the spend limit is corrected in record 3.
- Actual cause (IAM authorization details of the second failure, read by the human now that advanced features allow it): SCP `p-3wxhh0vz` = `AdvancedModeRegionRestrictionSecurityControlPolicy`, attached to the organization Root; request context `aws:RequestedRegion = us-east-1`. Its statement `UsEast1Partitional` denied every action except a list of global services in us-east-1, because the ScholarChain project's home Region is **us-east-2** while the Terraform (Phase 12 decision 1) deploys to us-east-1. The same statement explains the read-only describe denials recorded on 2026-11-16 (`infra/terraform/README.md`, "Running a plan").
- Human decision (chat, 2026-11-18): edit the policy rather than move the deployment to us-east-2. Security change made by the human in the AWS Organizations console (management account): removed only the `UsEast1Partitional` statement from `p-3wxhh0vz`. Unchanged: `UsWest2Partitional` (us-west-2 limited to 35 global actions) and `RegionFloor` (deny every Region except us-east-1, us-east-2, us-west-2); the policy stays attached to the Root. The saved policy was pasted back and checked by the orchestrator: two statements, 35 and 14 NotAction entries, `RegionFloor` condition unchanged.
- Checked by the human: `BudgetsSpendLimitDenyNewWorkloads` (and the other spend-limit SCPs) have no targets.

Cost so far: the two empty repositories only (about $0).

## 2026-11-18: runtime values prepared (human, local files only)

- The human prepared the three values as local files outside the repository (mode 600): the API token (64 hex characters, generated with `openssl rand -hex 32`), an Anthropic key, and a Voyage key. Only prefixes were checked in chat (`sk-ant-`, `pa-`).
- Incident (handled): the first Anthropic key was pasted in full into the chat. The orchestrator asked for rotation; the human created a new key (a different key, checked by its first 14 characters) and was asked to delete the exposed one. No key value is in this repository.
- The new Anthropic key returned HTTP 200 from `GET https://api.anthropic.com/v1/models` (not billed; run by the human). The key is a user key (`sk-ant-usr-` prefix); the client sends it unchanged in `x-api-key` (`AnthropicLanguageModel.scala:112`).

## Open

- Full deploy, value order (read-only subagent check, citations spot-checked by the orchestrator): the services read the Anthropic and Voyage keys once at startup and exit with code 2 when either is missing (`DeployedComposition.scala:199-206`, `Main.scala:176-179`); a missing API token keeps the process up but `/readyz` and every `/v1` route return 503 until about 15 s after the value appears (`Auth.scala`). The entries `scholarchain-course/{api-token,anthropic,voyage}` are created only by the full apply (`modules/identity/main.tf:57-62`; the bootstrap targets ECR only), so README "Deploy order" step 2 (values before the full plan) cannot be done as written. The ECS container has no health check, the ALB checks `/healthz`, the circuit breaker (rollback on) is enabled, and `deploy.sh` waits about 600 s for services-stable. Plan: the entries have no dependencies and are created at the start of the apply, while the API task definition depends on the Neptune cluster endpoint (`envs/course/main.tf:155`), so the service is created minutes later; the human puts the three values in place from local files during the apply, from a second terminal, as soon as the entries exist.
- Docs follow-up (infra-engineer / documentation-engineer): `infra/terraform/README.md` "Running a plan" note on the SCP and "Required human actions" item 1 should record the region-SCP cause and the edit; "Deploy order" step 2 places the values before the full plan, but the entries do not exist until the full apply.
