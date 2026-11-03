---
description: Execute an approved ScholarChain deployment through deploy-engineer
argument-hint: <environment> <approval-record-path> <plan-id-or-hash>
---

Route this deployment to the `deploy-engineer` subagent. The orchestrator must not run deployment commands itself.

Arguments: $ARGUMENTS

Gates, all required before invoking `deploy-engineer`; if any is missing, stop and ask the human:

1. A human approval record exists under `docs/agent-runs/**` naming the environment, the reviewed Terraform plan identifier or hash, and the estimated cost.
2. The environment is one the human has approved. Unknown environments are refused.
3. The git tree is clean at a recorded commit SHA; `sbt check` and `infra-engineer` format, validate, plan, and security-scan results are on record.
4. A rollback gate is defined (`scripts/rollback.sh` exists and the approval covers it).

Put the approval path, environment, plan hash, and commit SHA in the work order. `deploy-engineer` runs only `scripts/plan.sh`, `scripts/deploy.sh`, and `scripts/smoke-test.sh`. It never authors scripts and never runs `terraform apply` directly. `terraform apply` itself is a human act.

After the run: require the report contract, smoke-test results, and a release record under `releases/**`. Route failures to `/rollback` or `/incident`. Route script defects to `infra-engineer`. Ask `code-reviewer` to review the execution report before the human closes the gate.
