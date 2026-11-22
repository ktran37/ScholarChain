# Phase 15 deploy approval: plan for the Experiment B restart (ER large-input fix)

approval: deploy
environment: course
git-sha: 3bdbe31e97e903ea66118627cd6de988fcb94d4f
plan-sha256: 2175c99effd9010f94fda3b55f895091e7e8ea78a6bcfea88cf68ca7c4b7c35e
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The commit `3bdbe31` (P15-WO-43: chunked UTF-8 encoding and hashing in entity resolution, so B2's ~813 M-char candidates file no longer overflows `getBytes`; A's outputs byte-identical; `sbt check` exit 0, `verification/test-logs/sbt-check-er.log`; review APPROVE WITH CONDITIONS, conditions cleared, finding 1 accepted, `reviews/P15-WO-43-code-reviewer.md`).

- Plan file: `target/plans/course/course-3bdbe31e97e9-infra-20261122T080644Z.tfplan` (`scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars`, `ScholarChainReadOnly` through the role's exported session in a subshell, clean tree). Redacted log and record: `docs/agent-runs/phase-15/verification/plan-full-3bdbe31/`.
- Changes: **0 create, 3 update, 5 task-definition replacements, 0 delete**; 0 destructive; 0 scale-down; IAM changes 0; stateful-resource changes 0.
  - The 5 task definitions are replaced only for the new image tag (`a64c4ac` -> `3bdbe31`; no cpu or memory change: ER stays 4 vCPU / 30 GB, loader 2 vCPU / 16 GB).
  - The batch state machine and the two services are updated to the new revisions.
  - The pipeline (EMR) state machine is **not** changed: the managed shape and the 8,940 s execution bound deployed in `a64c4ac` stay as they are.
- deploy.sh builds and pushes both images at `3bdbe31` (`--push-image`).

## After the apply

- Confirm read-only that the entity-resolution task definition is at a new revision (expected `:13`) with image tag `3bdbe31`.
- Restage the Hadoop and Spark jars only if their package sha256 differ from the staged ones (no Hadoop or Spark source change since `a64c4ac`, so they should be equal).
- B is restarted from B1 at attempt 8; B1 and B2 records are re-signed, and B2 and B4 records quote the post-apply task-definition revisions.

## Cost

About $0.10 (image build and push); maximum $0.50. No standing cost change.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] Only the image-tag task-definition replacements and the 3 updates that reference them; no IAM change; no delete; no scale-down.
- [x] Docker is running locally.
- [x] Apply path: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-3bdbe31.md --push-image --skip-smoke --execute`, run by me.

Approved by: Kim Ngan Tran
Date:2026-11-22
