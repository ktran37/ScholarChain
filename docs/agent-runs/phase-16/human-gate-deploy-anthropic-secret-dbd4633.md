# Phase 16 deploy approval: the Anthropic key store only (D2b window)

approval: deploy
environment: course
git-sha: dbd46337ef5e3bda072331e0a04b12695f7a699b
plan-sha256: c7bde52a63d372e2ea1738d98da482a13de72c1a4eb5c9f5825e1d13bb8956db
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.02
max-cost-usd: 0.50

## What this approves

One apply of the targeted plan `target/plans/course/course-dbd46337ef5e-anthropic-secret-20261124T125444Z.tfplan`, made on 2026-11-24 at 12:54Z with `scripts/plan.sh --env course --anthropic-secret` as `ScholarChainReadOnly`, tree clean.

- Changes: 1 create (`module.identity.aws_secretsmanager_secret.this["anthropic"]`, name `scholarchain-course/anthropic`, recovery window 0 days, AWS-managed key `aws/secretsmanager`), 0 update, 0 replace, 0 delete. IAM changes 0, scale-down 0.
- No image, no push, no service, no smoke test. The entry is created empty; I put the key in afterwards.
- This is the only AWS change in Phase 16 (D1 exception D2b). I remove the entry the same day under the cleanup record.

## Cost

A secret costs $0.40 per month, prorated by the hour, plus $0.05 per 10,000 API calls. For a few hours this is well under $0.01. The estimate is $0.02 and the maximum is $0.50. The Anthropic model cost is separate, bounded by the held-out experiment record.

## My checks

- [x] `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] The plan creates only the one secret entry. No IAM change, no delete, no scale-down.
- [x] Apply path, run by me: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file target/plans/course/course-dbd46337ef5e-anthropic-secret-20261124T125444Z.tfplan --approval-record docs/agent-runs/phase-16/human-gate-deploy-anthropic-secret-dbd4633.md`, first as a dry run, then with `--execute`.

Approved by: Kim Ngan Tran
Date:2026-11-22
