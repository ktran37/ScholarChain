# Phase 15 deploy approval: repair plan (pipeline state machine, P15-WO-19)

approval: deploy
environment: course
git-sha: f7c55175f8f6a22bd56b8b5ef033ef291e64f082
plan-sha256: 76548a796aca71edee868be35900ca28cc4dd06eab8b894f773a1963b1810bc1
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The repair of the failed full deploy at `a41ad5c` (`human-gate-deploy-full-a41ad5c.md`): Step Functions rejected the pipeline state machine ("The field \"AllocationStrategy\" is not supported by Step Functions"), so 227 of 238 creates were done and 11 were not. P15-WO-19 (`f7c5517`, reviewed: `reviews/P15-WO-19-code-reviewer.md`, APPROVE WITH CONDITIONS, both conditions met) removed the field; Experiment A and B bounds are unchanged.

- Plan file: `target/plans/course/course-f7c55175f8f6-infra-20261121T143444Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` as `ScholarChainReadOnly` from a clean tree at the source commit above. Redacted log, plan record and the validated definition: `docs/agent-runs/phase-15/verification/plan-full-f7c5517/`.
- Changes: **11 to create, 3 to update, 5 task-definition replacements, 0 to delete, 0 imports**; 0 destructive entries; 0 scale-down.
  - Creates: the pipeline state machine `scholarchain-course-bounded-pipeline`, the 8 observability alarms, the pipeline dashboard, the deployer role's inline policy (the one IAM change).
  - Replacements: the 5 ECS task definitions, for the new image tag `f7c5517` (deploy.sh builds and pushes both images at this commit; the batch image keeps BatchMain `--vector-cap`).
  - Updates: the API service and the embedding-worker service (new task definitions; the API service rolls to the new revision), and the batch state machine (new task-definition ARNs).
- Pre-apply validation: `aws stepfunctions validate-state-machine-definition` of this plan's pipeline definition returned `"result": "OK"` with no diagnostics (run by me, read-only).

## Smoke test

As in the full deploy record: `--skip-smoke`, because the empty stack abstains and `smoke-test.sh` fails on an abstention; then deploy-engineer runs `scripts/smoke-test.sh --env course` (redirect, `/healthz` and `/readyz` must pass; the query step is expected to abstain); the full smoke after A4.

## Cost

This step adds only the image build and push, ECR storage and the API task's roll to the new revision: about $0.10; maximum accepted $0.50. The stack's idle time stays under the full deploy record's bound ($3.50 for the day). The state machine and alarms are already priced there.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1`.
- [x] No delete or replacement other than the 5 task definitions; no scale-down.
- [x] The one IAM change (the deployer role's inline policy) was already in the reviewed full plan.
- [x] Docker is running locally.
- [x] Apply path: I run `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-f7c5517.md --push-image --skip-smoke --execute` myself, in a terminal without the read-only keys. The three runtime values are already in place.

Approved by: Kim Ngan Tran
Date: 2026-11-21
