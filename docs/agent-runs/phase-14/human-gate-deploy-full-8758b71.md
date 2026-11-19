# Phase 14 deploy approval: full plan, second attempt (finish the interrupted apply)

approval: deploy
environment: course
git-sha: 8758b710e2a1141961f9db9b393c5178749a16de
plan-sha256: f4b331db7fc543a536e2aa8560b782ff04f05e1a973bf1b74805917a45d502c4
allow-destructive: yes
allow-scale-down: no
estimated-cost-usd: 0.50
max-cost-usd: 5

## What happened to the first full apply

`human-gate-deploy-full-3b59a0c.md` (plan `4abe63e3…c312`): `deploy.sh --push-image --execute` built and pushed both images at `3b59a0c`, then the apply stopped after about 7 minutes because the exported session credentials expired (`ExpiredToken` while waiting for the Neptune writer and the CloudFront VPC origin). Most of the stack was created (256 instances in state, including the API service). The Neptune writer and the VPC origin finished creating in AWS but are **tainted** in state; the CloudFront distribution and the runtime dashboard were not created. The value loader put the API token in place but not the Anthropic and Voyage keys; I put those two in place afterwards from the same local files (`put-secret-value`, names printed only). The API task could not start without them (0 of 1 running).

## Changes made by hand since then (security changes, mine)

- New AWS CLI profile `scholarchain-tf` in my own `~/.aws/config` (`credential_process` that re-exports my `scholarchain` login), so Terraform renews its credentials during a long apply. Nothing in the repository changes.
- Inline policy `ScholarChainPlanReadS3Vectors` added to the hand-made role `ScholarChainReadOnly` (IAM console, project account): `s3vectors:GetVectorBucket`, `GetVectorBucketPolicy`, `GetIndex`, `ListVectorBuckets`, `ListIndexes`, `ListTagsForResource` on `*`. Read-only metadata; no vector data, no write. Needed because the AWS-managed `ReadOnlyAccess` policy does not allow `s3vectors:ListTagsForResource`, so the refreshing plan failed. Terraform does not manage this role's inline policies (`modules/foundation`, no `inline_policy`), so it shows no drift. Follow-up for `infra-engineer`: codify it.

## What this approves

- Plan file: `target/plans/course/course-8758b710e2a1-infra-20261119T051743Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` on 2026-11-19T05:17:56Z (UTC) as `ScholarChainReadOnly`, from a clean tree at the source commit above (`8758b71` differs from `3b59a0c` only under `docs/agent-runs/`). Plan record: `….plan-record.json` (kind infra, applied false).
- Changes: **9 to add, 3 to change, 7 to destroy** (summary: create 2, update 3, replace 7, delete 0, import 0).
  - **The 2 destructive replacements I allow (`allow-destructive: yes` covers exactly these):** `module.neptune.aws_neptune_cluster_instance.writer` and `module.runtime.aws_cloudfront_vpc_origin.alb[0]`, both tainted by the interrupted apply. The Neptune writer holds no data yet (nothing has been loaded; the cluster and its storage are not replaced). The VPC origin has no distribution yet.
  - 5 task-definition replacements for the new image tag `8758b71` (services, the three batch families, the embedding worker); not counted as destructive.
  - Creates: `module.runtime.aws_cloudfront_distribution.this`, `module.observability.aws_cloudwatch_dashboard.runtime`.
  - Updates in place: the API service and the embedding-worker service (new task definitions), the batch-task state machine (embeds the batch task-definition ARNs).
  - No IAM change, no scale-down, no other stateful change.
- `deploy.sh --push-image` builds and pushes `services:8758b71…` and `batch:8758b71…`, applies, waits for the API service, checks the revision and runs the smoke test. The new task definition gives the API service a fresh deployment, now with all three values in place.

## Cost

The stack is already up (about $0.14/hour, Neptune about $0.093 of it; `human-gate-deploy-full-3b59a0c.md`, Cost). This step adds about an hour of that, a few cents for the replaced Neptune writer, and the smoke test's model calls: estimate $0.50; maximum accepted $5.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1`.
- [x] The only destructive entries are the 2 tainted resources listed above; I allow exactly those.
- [x] No scale-down; no IAM change in the plan.
- [x] All three runtime values are in place (each entry has a version; checked by name and count only).
- [x] I made the two hand changes above and accept them.
- [x] Apply path: I run `scripts/deploy.sh --push-image --execute` myself with `AWS_PROFILE=scholarchain-tf` (my own credentials; not the read-only or the deployment role).

Approved by: Kim Ngan Tran 
Date: 2026-11-18
