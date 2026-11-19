# Phase 14 deploy approval: bootstrap plan (ECR repositories only)

approval: deploy
environment: course
git-sha: a65e9dfa6fd3b5a37809a58a95382fdf849494e5
plan-sha256: aa35f7b8cbe61185bc57b6b2205785745be170828bc82f05df433cced4f6bcb7
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.01
max-cost-usd: 1

## What this approves

The bootstrap plan, step 1 of the deploy order (`infra/terraform/README.md`, "Deploy order, rollback, cleanup"):

- Plan file: `target/plans/course/course-a65e9dfa6fd3-bootstrap-20261119T035126Z.tfplan`, made by `scripts/plan.sh --env course --bootstrap` on 2026-11-19T03:51:31Z (UTC) as the read-only role `ScholarChainReadOnly`, from a clean tree at the source commit above.
- Plan record: `target/plans/course/course-a65e9dfa6fd3-bootstrap-20261119T035126Z.plan-record.json` (kind bootstrap, applied false).
- Changes: 4 to add, 0 to change, 0 to destroy, 0 imports. Two ECR repositories (`scholarchain-course/services`, `scholarchain-course/batch`; immutable tags, scan on push, AES256) and their two lifecycle policies (untagged images expire after 1 day; keep the 5 most recent). No IAM change, no deletes or replacements, no scale-down.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No unexplained destroy or replacement (there are none).
- [x] Cost bound: the repositories are empty until the full deploy pushes images; ECR storage is priced per GB-month, so this step is close to $0. Maximum accepted for this step: $1.
- [x] The account is on the Paid Plan, with a $20 monthly spend limit on the ScholarChain project and no early cost controls.
- [x] Apply path: I run `scripts/deploy.sh` with `--execute` myself, with my own credentials (not the read-only or the deployment role).

Approved by: Kim Ngan Tran
Date: 2026-11-18
