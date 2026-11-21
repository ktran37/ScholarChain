# Phase 15 deploy approval: repair plan 3 (Spark runtime, submitter trust, EMR list permission)

approval: deploy
environment: course
git-sha: e11f9a9ce8df50f1a051ef84901a939a39a66d60
plan-sha256: 0a9ca1a7c1fe264b6d6520e725fc2a7fdff5bf6a248a0453464496f91ada7755
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The fix for A3-r2's Spark failure (EMR 7.12's Spark is Scala 2.12; our jar needs 2.13): P15-WO-24/24a and P15-WO-25, committed in `e11f9a9`, reviewed (`reviews/P15-WO-24-25-code-reviewer.md`, APPROVE WITH CONDITIONS; re-review of 24a approved; all conditions closed), with the $0 local Spark probe passed.

- Plan file: `target/plans/course/course-e11f9a9ce8df-infra-20261121T173948Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` as `ScholarChainReadOnly`, clean tree. Redacted log, record and pipeline definition: `docs/agent-runs/phase-15/verification/plan-full-e11f9a9/`.
- Changes: **0 create, 6 update, 5 task-definition replacements, 0 delete**; 0 destructive; 0 scale-down.
  - `module.workflow.aws_sfn_state_machine.pipeline`: the Spark step becomes the `bash -c` wrapper on the staged Apache Spark 3.5.9 for Scala 2.13 (sha256 of each runtime file checked before use; YARN; s3a; dynamic allocation).
  - `module.embedding_worker.aws_iam_role.submitter` (security change I approved): trust = `ecs-tasks` (unchanged) + Sid `HumanAdminRole`, principal exactly `arn:aws:iam::<account>:role/managed/AccountFullAccessRole`, no condition; the account root with MFA is removed. The role's policy stays `sqs:SendMessage` on the job queue only.
  - `module.workflow.aws_iam_role_policy.emr_ec2` (security change I approved): one added statement `ListProjectBucketsForHeadOfMissingKeys` = `s3:ListBucket`, no condition, on the artifact, raw, curated and graph buckets; no new read, write or delete.
  - The 5 ECS task definitions are replaced for the new image tag `e11f9a9` (environment unchanged in all five, checked); the API and worker services and the batch state machine are updated to the new revisions.

## Smoke test

As before: `--skip-smoke`; afterwards I run `AWS_PROFILE=scholarchain-tf scripts/smoke-test.sh --env course` (redirect, healthz, readyz must pass; the query abstains on the empty stack).

## Cost

Image build and push and the service roll: about $0.10; maximum $0.50. No hourly change (the state machine, IAM and task definitions are not billed).

## Order

After this apply: stage the three Spark runtime files (`scripts/README.md` step 3a), then C, then A attempt 3. No commit outside `docs/agent-runs/` and no apply until A4-r3 ends.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] I reviewed both IAM changes above; no other IAM change; no delete; no scale-down.
- [x] The pipeline definition validated with `aws stepfunctions validate-state-machine-definition` (read-only): "OK".
- [x] Docker is running locally.
- [x] Apply path: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-e11f9a9.md --push-image --skip-smoke --execute`, run by me.

Approved by: Kim Ngan Tran
Date:2026-11-21
