# Phase 14 deploy approval: P14-WO-01 (loader may write rag semantic-context)

approval: deploy
environment: course
git-sha: 0f7a9e8134e888bf473bc2456db796c1728cf8d4
plan-sha256: 662acf5d8a522ba3c66ce61f32f210903ba99eab9b8ae6f2b6ff49ae5907a23e
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 2

## What this approves

The fix from P14-WO-01 (commit `5e0242b`; code-reviewer APPROVE WITH CONDITIONS, `reviews/p14-wo-01-code-reviewer.md`; `scripts/check.sh` ALL GATES PASSED, `verification/p14-wo-01-check/`), applied with `scripts/deploy.sh --push-image`.

- Plan file: `target/plans/course/course-0f7a9e8134e8-infra-20261119T075503Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` on 2026-11-19T07:55:15Z (UTC) as `ScholarChainReadOnly`, from a clean tree at the source commit above. Plan record: `….plan-record.json` (kind infra, applied false).
- Changes: **5 to add, 4 to change, 5 to destroy** (summary: create 0, update 4, replace 5, delete 0, import 0); **0 destructive entries**, 0 scale-down.
  - The fix: `module.runtime.aws_iam_role_policy.task["loader"]` updated in place; its PutObjects statement gains exactly `arn:aws:s3:::scholarchain-course-dd22322b-rag/semantic-context/*`. This is the only IAM change.
  - The new image tag `0f7a9e8` (application code identical to `8758b71`; the commits between change only Terraform and `docs/agent-runs/`): 5 task-definition replacements (services, the three batch families, the embedding worker; not destructive) and in-place updates of the API service, the embedding-worker service and the batch-task state machine.
  - Review condition C2 holds: besides the image change, the loader policy update is the only change; nothing else is changed or destroyed.

## Cost

IAM policies are free. The stack keeps costing about $0.14/hour; this step adds the image build and push and the API service's rolling deployment (about 30 minutes of stack time). Estimate $0.10; maximum accepted $2.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1`.
- [x] The only IAM change is the loader policy gaining `rag/semantic-context/*`; no destructive entry; no scale-down.
- [x] Apply path: I run `scripts/deploy.sh --push-image --execute` myself with `AWS_PROFILE=scholarchain-tf` (my own credentials, no leftover exported keys).
- [x] After the apply I run loader attempt 6 under its own record.

Approved by: Kim Ngan Tran 
Date: 2026-11-19
