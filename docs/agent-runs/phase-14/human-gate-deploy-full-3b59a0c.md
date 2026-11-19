# Phase 14 deploy approval: full plan (whole course environment)

approval: deploy
environment: course
git-sha: 3b59a0c627408e842a82d15f1ffbf887f40f43c9
plan-sha256: 4abe63e3b3dc5bfd8644f07bcf5c70ef31d0fa53ff394ae40d7f3587b238c312
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 1.50
max-cost-usd: 5

## What this approves

Step 3 of the deploy order (`infra/terraform/README.md`, "Deploy order, rollback, cleanup"): the full plan, applied by `scripts/deploy.sh --push-image`, which builds both images from the source commit with `scripts/package.sh`, pushes `scholarchain-course/services:<git-sha>` and `scholarchain-course/batch:<git-sha>` to the repositories made by the bootstrap, applies the plan, waits for the API service to be stable, checks the deployed revision, and runs `scripts/smoke-test.sh`.

- Plan file: `target/plans/course/course-3b59a0c62740-infra-20261119T044342Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` on 2026-11-19 (UTC) as the read-only role `ScholarChainReadOnly`, from a clean tree at the source commit above (`3b59a0c` differs from the bootstrap source `50822d1` only under `docs/agent-runs/`).
- Plan record: `target/plans/course/course-3b59a0c62740-infra-20261119T044342Z.plan-record.json` (kind infra, applied false).
- Changes: **2 to import, 237 to add, 0 to change, 0 to destroy**; 0 destructive entries, 0 task-definition replacements, 0 scale-down entries. The two imports are the hand-made read-only role `ScholarChainReadOnly` and its `ReadOnlyAccess` attachment (Phase 12 decision 12). With the 4 ECR resources already in state from the bootstrap, this matches the Phase 12 design (VPC with 2 AZs and no NAT, internal ALB behind a CloudFront VPC origin, ECS cluster with the API service at 1 task and the embedding worker at 0, Neptune cluster with one db.t4g.medium writer, 18 on-demand DynamoDB tables, 7 S3 buckets, the S3 Vectors bucket with 5 indexes, 3 Secrets Manager entries without values, SQS queue and DLQ, two Step Functions state machines, EMR roles only (no cluster), 12 alarms, 3 dashboards, 2 budgets).
- IAM: 31 creates (task, execution, worker, submitter, deployer, Neptune loader, Step Functions and EMR roles, their inline policies, one AWS-managed attachment `AmazonEMRServicePolicy_v2`, the EMR instance profile and the EMR cleanup service-linked role). No IAM deletes or replacements.
- Stateful resources: 47 creates (buckets, tables, the Neptune cluster and writer, vector bucket and indexes, queues, log groups, the three Secrets Manager entries). None deleted or replaced.
- Budgets: `scholarchain-course-cost-before-credits` and `scholarchain-course-charges-after-credits`, ACTUAL-spend alerts at $10, $15 and $20, to the e-mail address in the gitignored `course.local.tfvars` (one SNS e-mail subscription; I confirm it from the e-mail AWS sends).

## Runtime values (deviation from README "Deploy order" step 2, recorded in `run-status.md`)

The Secrets Manager entries `scholarchain-course/api-token`, `scholarchain-course/anthropic` and `scholarchain-course/voyage` are created by this apply, without values, so the values cannot be put in place before the plan. The API process exits at startup without the Anthropic and Voyage keys. I put the three values in place from local files outside the repository during the apply, as soon as the entries exist and before the API service starts (it waits for the Neptune cluster endpoint), with `aws secretsmanager put-secret-value --secret-string file://...` under my own credentials. No value is in this repository, the plan, the state or any log.

## Cost

Public prices from `docs/agent-runs/phase-12/verification/public-pricing-2026-11-16.md` and the `infra/terraform/README.md` cost table, us-east-1, while the stack is up with no load: Neptune db.t4g.medium about $0.093/hour (upper estimate, unverified), ALB about $0.0225/hour, API task (0.25 vCPU, 1 GiB, ARM) about $0.012/hour, one public IPv4 $0.005/hour, alarms, dashboards beyond the free three, Secrets Manager entries and logs together under about $0.01/hour: **about $0.14/hour, about $3.4/day**. Plus a few cents of ECR storage, CloudFront within the free tier, and the smoke test's model calls (a few cents of Anthropic and Voyage). Estimate for this step: $1.50 (the stack up for about 8 hours, including the smoke test). Maximum accepted: $5 (about one day up). The stack keeps costing about $3.4/day until `scripts/cleanup.sh` tears it down; I plan the teardown or the next phase's runs before that matters for the $25 ceiling.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No destroy or replacement (0 of each); no scale-down.
- [x] I reviewed the IAM and stateful-resource lists above.
- [x] Cost bound as stated above; the budgets in this plan alert me at $10, $15 and $20.
- [x] Docker is running locally (the images are built by `scripts/package.sh` inside `deploy.sh`).
- [x] Apply path: I run `scripts/deploy.sh --push-image --execute` myself, with my own credentials (not the read-only or the deployment role), and put the three values in place during the apply as described above.

Approved by: Kim Ngan Tran
Date: 2026-11-18
