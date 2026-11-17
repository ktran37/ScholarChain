# Phase 12 repair round 2 (P12-WO-05 round 2)

Source: `../reviews/round-02-p12-wo-04-code-reviewer.md` (REQUEST_CHANGES; 1 MAJOR, 2 MINOR, 5 NIT). Human decision on P12-R2-01: option (b), "Narrow the role (Recommended)" (`../run-status.md`). Routed by the orchestrator on 2026-11-17. R2-08 was the orchestrator's and is fixed.

## P12-REPAIR-02 (infra-engineer)

Same limits as P12-REPAIR-01 and P12-WO-02b: write only `infra/terraform/**` and `scripts/**`; no AWS call; no apply, destroy, import or `--execute` against AWS; no sbt; no credential export; no account ID, e-mail or secret value in any file.

| Finding | Required |
|---|---|
| P12-R2-01 MAJOR, option (b) | Deployment role keeps only what the scripts actually use outside Terraform: ECR push on the repositories, `GetSecretValue` on the api-token secret (smoke test), Step Functions start and read-back, `ecs:RunTask` for the batch families with PassRole only on the batch task and execution roles (not the runtime role), and the read-back calls the scripts make. Drop `RegisterTaskDefinition`, `DeregisterTaskDefinition`, `UpdateService` and the runtime-role PassRole. `deploy.sh` and `rollback.sh` state which steps run under the human's own credentials (Terraform plan and apply) and which under the deployment role, and the README records this as a deviation from item 26 with the justification in `../run-status.md`. Every action the deployment role keeps must be used by a script step; list each action with the script line that uses it. Tests updated |
| P12-R2-02 MINOR | The worker never loses capacity while the queue has visible or in-flight messages; scale-in to 0 only when empty (item 23). Either a scale-out policy that never lowers capacity, or document a task-protection requirement in the worker contract and make the policy safe without it. Add a test that a 2-worker state with a non-empty queue is not lowered |
| P12-R2-03 MINOR | `plan.sh` refuses a dirty tree unless run in an explicit review-only mode; a review-only plan is marked so that `deploy.sh` (and `rollback.sh`, `cleanup.sh` if they accept plans) refuse it (for example a variable recorded in the plan's `.variables`). Tests both ways |
| P12-R2-04 NIT | Verify the ECS Deployment State Change event fields in AWS docs (`mcp__aws-docs`) and fix the EventBridge pattern if needed; give the worker dashboard a task-count series if a free vended metric exists (cite the doc), otherwise say so |
| P12-R2-05 NIT | Test the jobs-queue policy statements (do not mock the policy document away); add a resource-policy split on the DLQ or justify IAM-only |
| P12-R2-06 NIT | README "real plan pending" updated: a review-only plan was run on 2026-11-17 (2 import, 234 add, 0 change, 0 destroy; `docs/agent-runs/phase-12/verification/plan-course-20261117T035619Z/`); correct the `name_suffix` claim (a truncated hash narrows the account ID; say what it does and does not protect) |
| P12-R2-07 NIT | `aws:SourceArn` condition for the events rule on the log resource policy; `set +x` around token handling in `smoke-test.sh` (test under `bash -x` that the token does not appear) |

Gate: rerun and paste fmt -check, validate, bash -n and shellcheck on every script, trivy `--exit-code 1`, `scripts/test/run-all.sh`, hygiene (labelled counts). Report each finding fixed or justified with file:line, and the deployment role's final action list.
