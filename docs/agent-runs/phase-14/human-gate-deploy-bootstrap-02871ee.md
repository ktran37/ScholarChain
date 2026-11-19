# Phase 14 deploy approval: bootstrap plan, second attempt (ECR repositories only)

approval: deploy
environment: course
git-sha: 02871eec1951fbe7e0c8c62ebf3fb9a29f6a7a82
plan-sha256: 6002ed79b54cc240a6e56f510d5d9b448c351835be2a61a96169ee3b5a406dbb
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.01
max-cost-usd: 1

## What this approves

The bootstrap plan, step 1 of the deploy order (`infra/terraform/README.md`, "Deploy order, rollback, cleanup"), made again after the first attempt failed:

- First attempt: `human-gate-deploy-bootstrap-a65e9df.md` (plan sha256 `aa35f7b8…bcb7`). Its `deploy.sh --execute` on 2026-11-19T03:58Z (UTC) failed: both `ecr:CreateRepository` calls were refused by an explicit deny in an AWS-managed organization SCP. Nothing was created; the local state was written with 0 resources, so that plan is stale and is superseded by this record. Cause (by comparing the published policies): the published Free and Paid Plan SCPs allow `ecr:*`, and only the spend-limit SCP lists `ecr:CreateRepository`, so the $20 project spend limit set that day is the likely cause. The spend limit was removed before this plan.
- Plan file: `target/plans/course/course-02871eec1951-bootstrap-20261119T040308Z.tfplan`, made by `scripts/plan.sh --env course --bootstrap` on 2026-11-19T04:03:13Z (UTC) as the read-only role `ScholarChainReadOnly`, from a clean tree at the source commit above (`02871ee` differs from `a65e9df` only by the first record under `docs/agent-runs/`).
- Plan record: `target/plans/course/course-02871eec1951-bootstrap-20261119T040308Z.plan-record.json` (kind bootstrap, applied false).
- Changes: 4 to add, 0 to change, 0 to destroy, 0 imports. Two ECR repositories (`scholarchain-course/services`, `scholarchain-course/batch`; immutable tags, scan on push, AES256) and their two lifecycle policies. No IAM change, no deletes or replacements, no scale-down.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No unexplained destroy or replacement (there are none).
- [x] Cost bound: the repositories are empty until the full deploy pushes images; close to $0. Maximum accepted for this step: $1.
- [x] The account is on the Paid Plan. I removed the project spend limit; cost protection is the Terraform budget alerts ($10/$15/$20, created by the full apply) and short live windows with teardown.
- [x] Apply path: I run `scripts/deploy.sh` with `--execute` myself, with my own credentials (not the read-only or the deployment role).

Approved by: Kim Ngan Tran
Date: 2026-11-18
