# Phase 15 deploy approval: bootstrap plan (ECR repositories only)

approval: deploy
environment: course
git-sha: 777183d9820b6d98e507e55bebf5fed0f2c1c128
plan-sha256: 37cc2af3b2bf0c40444e893b2ded27812f1160be07f7c4c5b843fa25a91f360a
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.01
max-cost-usd: 0.50

## What this approves

The bootstrap plan, step 1 of the deploy order (`scripts/deploy.sh` header, "Deploy order", item 29). The Phase 14 teardown (2026-11-19) removed the ECR repositories with the stack, so they are created again before the full plan.

- Plan file: `target/plans/course/course-777183d9820b-bootstrap-20261121T134100Z.tfplan`, made by `scripts/plan.sh --env course --bootstrap` on 2026-11-21T13:41:05Z (UTC) as the read-only role `ScholarChainReadOnly`, from a clean tree at the source commit above.
- Plan record: `target/plans/course/course-777183d9820b-bootstrap-20261121T134100Z.plan-record.json` (kind bootstrap, applied false); redacted copies in `docs/agent-runs/phase-15/verification/plan-bootstrap-777183d/`.
- Changes: 4 to add, 0 to change, 0 to destroy, 0 imports. Two ECR repositories (`scholarchain-course/services`, `scholarchain-course/batch`; immutable tags, scan on push, AES256) and their two lifecycle policies (untagged images expire after 1 day; keep the 5 most recent). No IAM change, no deletes or replacements, no scale-down.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No unexplained destroy or replacement (there are none).
- [x] Cost bound: the repositories stay empty until the full deploy pushes images; ECR storage is priced per GB-month, so this step is close to $0. Maximum accepted for this step: $0.50 (the deploy line of `drafts/budget-plan.md`).
- [x] Spend to date read on 2026-11-21: AWS $0.44 before credits, Anthropic $0.01, Voyage $0; the budget plan keeps S = $2.01.
- [x] Apply path: I run `scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-bootstrap-777183d.md --execute` myself, as `AWS_PROFILE=scholarchain-tf`, in a terminal WITHOUT the exported read-only keys.

Approved by: Kim Ngan Tran 
Date: 2026-11-21
