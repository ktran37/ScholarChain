# Phase 15 deploy approval: plan for Experiment B retry (managed capacity scales the core fleet)

approval: deploy
environment: course
git-sha: a64c4ac387c4ed623ad1632fff97bb78b2373583
plan-sha256: 89954f65c947022314b3672555d27aa035b0d72fccf415facf3d735c87da52af
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The commit `a64c4ac` (P15-WO-42: the managed EMR shape without the zero-target Spot task fleet that EMR refused in B1 attempt 6; managed scaling grows the on-demand core fleet 1 -> 2; P15-WO-40c: B at attempt 7; review APPROVE WITH CONDITIONS, `reviews/P15-WO-42-40c-code-reviewer.md`).

- Plan file: `target/plans/course/course-a64c4ac387c4-infra-20261122T062510Z.tfplan` (`scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars`, `ScholarChainReadOnly` through the role's exported session in a subshell, clean tree). Redacted log and record: `docs/agent-runs/phase-15/verification/plan-full-a64c4ac/`.
- Changes: **0 create, 4 update, 5 task-definition replacements, 0 delete**; 0 destructive; 0 scale-down; IAM changes 0; stateful-resource changes 0.
  - Pipeline state machine updated in place: in `CreateClusterManaged` only, the `SpotTask` TASK fleet (TargetSpotCapacity 0) is removed and the managed scaling limits change MaximumCoreCapacityUnits 1 -> 2 and MaximumOnDemandCapacityUnits 1 -> 2 (MinimumCapacityUnits 1, MaximumCapacityUnits 2 unchanged). The fixed shape (Experiment A) and all other states are unchanged.
  - The 5 task definitions are replaced only for the new image tag (`7adf538` -> `a64c4ac`; no cpu or memory change: ER stays 4 vCPU / 30 GB, loader 2 vCPU / 16 GB); the batch state machine and the two services are updated to the new revisions.
- deploy.sh builds and pushes both images at `a64c4ac` (`--push-image`).

## After the apply

- Confirm read-only that the deployed pipeline definition's `CreateClusterManaged` has fleets [MASTER, CORE] and no TASK fleet (review condition C1), and that `emr_bounds.execution_timeout_seconds` is still 8940.
- Restage the Hadoop and Spark jars if their package sha256 differ from the staged ones (no Scala change since `7adf538`, so they should be equal).
- B2 and B4 records quote the post-apply task-definition revisions.

## Cost

About $0.10 (image build and push); maximum $0.50. No standing cost change.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] Only the CreateClusterManaged change, the image-tag task-definition replacements and the updates that reference them; no IAM change; no delete; no scale-down.
- [x] Docker is running locally.
- [x] Apply path: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-a64c4ac.md --push-image --skip-smoke --execute`, run by me.

Approved by:Kim Ngan Tran
Date:2026-11-22
