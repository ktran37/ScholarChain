# Phase 15 deploy approval: storage-loader/14 image and Neptune db.r6g.large for the B4 reload

approval: deploy
environment: course
git-sha: c7886db7bb0b4893b937b3afcae896c0bfb9025b
plan-sha256: 9f35b9d93c3163a021cb46fa16c85a58e0020ab39c13e551be7342fb29fe0889
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.50
max-cost-usd: 1.50

## What this approves

This record approves the commit `c7886db`, which deploys the B4 fix for the Neptune out-of-memory failure (diagnosis in `verification/b4-diagnose/`):
- P15-WO-50 `a909a40`: storage-loader/14 sets the bulk-load `parallelism` to LOW.
- P15-WO-51 `c7886db`: the Neptune writer moves from `db.t4g.medium` (4 GiB) to **`db.r6g.large`** (2 vCPU, 16 GiB).

Both passed review with conditions.

- Plan file: `target/plans/course/course-c7886db7bb0b-infra-20261122T235906Z.tfplan`. It was made with `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars`, using the read-only role's exported session.
- Changes: **0 create, 4 update, 5 task-definition replacements, 0 delete**. Destructive 0, scale-down 0, IAM changes 0. One stateful change: an update of `module.neptune.aws_neptune_cluster_instance.writer`.
  - **WO-51 condition C1 is met.** The writer `scholarchain-course-graph-1` is updated in place. Only `instance_class` changes (db.t4g.medium → db.r6g.large); 25 attributes are unchanged. The cluster, the parameter groups and the subnet group do not change. The data lives on the cluster volume and is kept.
  - The image tag changes from `0e4f441` to `c7886db` for the 5 task definitions. The batch-task state machine and the two ECS services are updated to match.
- deploy.sh builds and pushes both images at `c7886db` (`--push-image`).

## Departures and cost (WO-51 condition C3)

- **This departs from the Phase 12 gate decision** (Neptune `db.t4g.medium`, `docs/agent-runs/phase-12/human-gate.md`), only for the B4 reload. B's Neptune load therefore runs on a larger instance than A's, so the two are not like-for-like (WO-51 condition C5, for the final report).
- **Cost.** At public us-east-1 prices, Neptune goes from $0.0930/h to $0.3287/h, which is +$0.2357/h. If a free trial covered the t4g hours, the full $0.3287/h is new cost.
  - Estimate: about 2 hours on r6g.large until teardown, plus the image build and push, about $0.50.
  - Maximum: $1.50, which allows about 4 hours on r6g.large.
- **Outage.** The class change takes the single writer offline for minutes (AWS gives no duration). Neptune queries and loads fail during that time. Any queued loads from the diagnostic pass are cancelled; they would fail anyway, and the rerun resumes them.
- **After teardown** (WO-51 condition C4), `course.tfvars` goes back to `db.t4g.medium`. That is a commit only, with no apply.

## After the apply

- The loader task definition gets a new revision (expected `scholarchain-course-loader:15`). The B4 rerun batch record quotes the revision in the Terraform output `batch_task_definition_arns.loader`.
- Wait until the Neptune writer shows `available` on `db.r6g.large` before the B4 rerun. deploy.sh waits for ECS only.
- Next: the B4 rerun as a direct loader task (the human's "Commit, direct task", a recorded departure), with its own batch record.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] The plan contains only the Neptune writer's in-place class change, the 5 task-definition replacements and the 3 in-place updates that reference them. No IAM change, no delete, no scale-down.
- [x] Docker is running locally.
- [x] No batch task is running. I accept that queued Neptune loads from the diagnostic pass are cancelled by the class change.
- [x] Apply path, run by me: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-c7886db.md --push-image --skip-smoke --execute`.

Approved by:Kim Ngan Tran
Date:2026-11-22
