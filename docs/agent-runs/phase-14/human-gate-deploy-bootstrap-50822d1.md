# Phase 14 deploy approval: bootstrap plan, third attempt (ECR repositories only)

approval: deploy
environment: course
git-sha: 50822d1a88c022290a96bbec585d723e4d402136
plan-sha256: 721fcd99c6972b552a71d695359919e26129e5d02d66a3b18ae844517ab8abba
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.01
max-cost-usd: 1

## What this approves

The bootstrap plan, step 1 of the deploy order (`infra/terraform/README.md`, "Deploy order, rollback, cleanup"), made a third time after two failed applies:

- Attempts 1 and 2 (`human-gate-deploy-bootstrap-a65e9df.md`, `human-gate-deploy-bootstrap-02871ee.md`): both `deploy.sh --execute` runs failed when `ecr:CreateRepository` in us-east-1 was refused by an explicit deny in an organization SCP (first `p-ig7uevns`, then `p-3wxhh0vz`). Nothing was created either time; each failed apply rewrote the local state (0 resources), so both plans are stale and are superseded by this record.
- Correction to record 2: it says the spend limit caused the deny. That was wrong. The IAM authorization details for the second failure (authorization id `8hk515ipx918jf46qf1siqlef`) show the deny came from SCP `p-3wxhh0vz`, `AdvancedModeRegionRestrictionSecurityControlPolicy`, attached to the organization Root; request context `aws:RequestedRegion = us-east-1`. Its statement `UsEast1Partitional` denied every action except a list of global services in us-east-1, because the project's home Region is us-east-2. (The spend limit itself is gone: activating advanced features on 2026-11-18 removed it, and `BudgetsSpendLimitDenyNewWorkloads` has no targets.)
- Security change I made (2026-11-18, AWS Organizations console, management account): I edited `p-3wxhh0vz` to remove only the `UsEast1Partitional` statement. `UsWest2Partitional` (us-west-2 limited to 35 global actions) and `RegionFloor` (deny every Region except us-east-1, us-east-2 and us-west-2) are unchanged, and the policy stays attached to the Root.
- Plan file: `target/plans/course/course-50822d1a88c0-bootstrap-20261119T042740Z.tfplan`, made by `scripts/plan.sh --env course --bootstrap` on 2026-11-19T04:27:46Z (UTC) as the read-only role `ScholarChainReadOnly`, from a clean tree at the source commit above (`50822d1` differs from `a65e9df` only by records under `docs/agent-runs/`).
- Plan record: `target/plans/course/course-50822d1a88c0-bootstrap-20261119T042740Z.plan-record.json` (kind bootstrap, applied false).
- Changes: 4 to add, 0 to change, 0 to destroy, 0 imports. Two ECR repositories (`scholarchain-course/services`, `scholarchain-course/batch`; immutable tags, scan on push, AES256) and their two lifecycle policies. No IAM change, no deletes or replacements, no scale-down.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No unexplained destroy or replacement (there are none).
- [x] Cost bound: the repositories are empty until the full deploy pushes images; close to $0. Maximum accepted for this step: $1.
- [x] The account is on the Paid Plan with advanced features active; no spend limit exists. Cost protection is the Terraform budget alerts ($10/$15/$20, created by the full apply) and short live windows with teardown.
- [x] I made the SCP change described above myself and accept it.
- [x] Apply path: I run `scripts/deploy.sh` with `--execute` myself, with my own credentials (not the read-only or the deployment role).

Approved by: Kim Ngan Tran 
Date: 2026-11-18
