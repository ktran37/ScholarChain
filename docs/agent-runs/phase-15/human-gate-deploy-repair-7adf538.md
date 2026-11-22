# Phase 15 deploy approval: plan for Experiment B (candidate cap, B bounds, ER and loader task sizes)

approval: deploy
environment: course
git-sha: 7adf53804ac290e1ab040b6adc49f0a366ecc904
plan-sha256: 870476de462db3ef0b15f5fee912f76cd8b8c70ab62a6757bad6a7775d5eae88
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The commit `7adf538` (P15-WO-38/38a Hadoop per-block candidate cap, P15-WO-39/39a/39b/39c bounds, flag plumbing and task sizes, P15-WO-40/40a B manifests and stage guards, P15-WO-41 loader per-file limit 1 GiB; `sbt check` exit 0, `verification/test-logs/sbt-check-b.log`; combined review APPROVE WITH CONDITIONS, conditions cleared, `reviews/P15-WO-38-39-40-code-reviewer.md`).

- Plan file: `target/plans/course/course-7adf53804ac2-infra-20261122T051146Z.tfplan` (`scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars`, `ScholarChainReadOnly` through the role's exported session in a subshell, clean tree). Redacted log and record: `docs/agent-runs/phase-15/verification/plan-full-7adf538/`.
- Changes: **0 create, 4 update, 5 task-definition replacements, 0 delete**; 0 destructive; 0 scale-down; IAM changes 0; stateful-resource changes 0.
  - Pipeline state machine updated in place: new `HadoopStepCapped` state (appends `--max-candidates-per-member K` when K > 0), `FirstStep` routing, `Validate` accepts `hadoopMaxCandidatesPerMember` 0..250; Hadoop step timeout 900 -> 2,880 s (Task 1,080 -> 3,060 s), Spark step timeout 840 -> 4,200 s (Task 1,080 -> 4,440 s), execution timeout 3,600 -> 8,940 s. Output `emr_bounds.execution_timeout_seconds` becomes 8,940 (B1's guard checks it).
  - Task definitions replaced: entity-resolution 1 vCPU / 8 GB -> 4 vCPU / 30 GB, loader 0.5 vCPU / 2 GB -> 2 vCPU / 16 GB; embedding, embedding worker and services only for the new image tag (`a5be899` -> `7adf538`). The batch image at `7adf538` contains P15-WO-41 (loader limit) and the Hadoop cap is in the Hadoop jar of the same package.
  - Batch state machine and the two ECS services updated to the new revisions.
- deploy.sh builds and pushes both images at `7adf538` (`--push-image`).

## After the apply

- Restage BOTH jars from `target/package/7adf53804ac290e1ab040b6adc49f0a366ecc904/jars/` (the Hadoop jar now carries the candidate cap; the Spark jar) and check each (OK line).
- Confirm the Terraform output `emr_bounds.execution_timeout_seconds` is 8940 before B1.
- B2 and B4 records quote the new entity-resolution and loader task-definition revisions.

## Cost

About $0.10 (image build and push); maximum $0.50. No standing cost change (the larger ER and loader tasks cost only while they run).

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] Only the state-machine updates, the 5 task-definition replacements and the 2 service updates that reference them; no IAM change; no delete; no scale-down.
- [x] Docker is running locally.
- [x] Apply path: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-7adf538.md --push-image --skip-smoke --execute`, run by me.

Approved by: Kim Ngan Tran
Date:2026-11-21
