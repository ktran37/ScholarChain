# Phase 15 deploy approval: storage-loader/13 image for the B4 diagnosis

approval: deploy
environment: course
git-sha: 0e4f44187883b4c8867c6432f578103b373b1d14
plan-sha256: ef3adc00913496a788de30bb5ec41bc5e56682843342a578b5d29bc6f974fecf
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The commit `0e4f441`. It deploys the loader change that keeps a FAILED Neptune load's cause:
- P15-WO-48 `50a41fd`: storage-loader/13 writes a create-only `neptune-failure#<kind>#<loadId>` ledger step with bounded Neptune error detail, and logs a `neptune_load_failed` event.
- P15-WO-49 `0e4f441`: that event goes through the batch GatedLog.

Both passed `sbt check` and code review (APPROVE WITH CONDITIONS, conditions closed). It is step 3 of the B4 fix plan, which the human chose with "I want to try fix today".

- Plan file: `target/plans/course/course-0e4f44187883-infra-20261122T221311Z.tfplan`, from `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` with the read-only role's exported session.
- Changes: **0 create, 3 update, 5 task-definition replacements, 0 delete**. Destructive 0, scale-down 0, IAM changes 0, stateful-resource changes 0.
  - The image tag changes from `3bdbe31` to `0e4f441` for the embedding, embedding-worker, entity-resolution, loader and services task definitions. Their sizes are unchanged.
  - The batch-task state machine and the two ECS services are updated to the new revisions.
- deploy.sh builds and pushes both images at `0e4f441` (`--push-image`).

## After the apply

- The loader task definition gets a new revision (expected `scholarchain-course-loader:14`). The diagnostic batch record quotes the revision that the Terraform output `batch_task_definition_arns.loader` shows.
- No jar restage. The Hadoop and Spark code are unchanged since `7adf538`; B attempt 9 checks the jars separately if it runs.
- Next is the diagnostic loader pass. It is a separate batch record and a human run of `scripts/run-batch-task.sh`.

## Cost

About $0.10 for the image build and push; maximum $0.50. No standing cost change.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above. (The orchestrator recomputed it: `ef3adc00…fecf`.)
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] The plan contains only the 5 task-definition replacements and the 3 in-place updates that reference them. No IAM change, no delete, no scale-down.
- [x] Docker is running locally (the orchestrator saw server 29.1.3).
- [x] Apply path, run by me: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-0e4f441.md --push-image --skip-smoke --execute`.

Approved by: Kim Ngan Tran
Date:2026-11-22
