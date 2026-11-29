# Phase 17 redeploy approval: bootstrap plan (ECR repositories only)

approval: deploy
environment: course
git-sha: da9fe953fb80d7a055ca9d3f69fa50565547cb29
plan-sha256: c4ec6335ae83821c600b786dd409e765050e03a9aab7e7baf271da2ce78f2158
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.01
max-cost-usd: 0.05

## What this approves

Step 1 of the deploy order (`infra/terraform/README.md`, "Deploy order"), for the late Phase 17 redeploy (`target/p17-redeploy/redeploy-plan.md`, decisions D1 to D3 approved in chat on 2026-11-29). The Phase 15 teardown removed the ECR repositories, so they are created again before the full plan.

- Plan file: `target/plans/course/course-da9fe953fb80-bootstrap-20261129T081702Z.tfplan`, made by `scripts/plan.sh --env course --bootstrap` on 2026-11-29T08:17Z (UTC) as the read-only role `ScholarChainReadOnly`, from a clean tree at the source commit above (`origin/main`).
- Plan record and log (home path redacted): `docs/agent-runs/phase-17/verification/p17-redeploy/plan-bootstrap-da9fe95/`.
- Changes: 4 to add, 0 to change, 0 to destroy, 0 imports. Two ECR repositories (`scholarchain-course/services`, `scholarchain-course/batch`; immutable tags, scan on push, AES256) and their two lifecycle policies (untagged images expire after 1 day; keep the 5 most recent). No IAM change, no delete or replacement, no scale-down.

## Live window

- The window starts when I run this record's `--execute` (the first apply). Its latest end is 6 hours later, cleanup finished. Start (local time, I fill in when I execute): ____ ; latest end: ____ .
- If the demonstration has not started 5 h 15 min after the start, the orchestrator stops and asks me; nothing continues past the latest end without my new decision.
- Whole-window estimate (public prices, `redeploy-plan.md` section 2): about $1.21 expected, at most about $4.80, with at most 30 real LLM queries in the window.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No unexplained destroy or replacement (there are none).
- [x] Cost bound: the repositories stay empty until the full deploy pushes images; ECR storage is $0.10 per GB-month (https://aws.amazon.com/ecr/pricing/), so this step is close to $0. Maximum accepted for this step: $0.05.
- [x] Spend to date: about $6 to $10 of the $25 cap (Phase 14 to 16 records); this window adds at most about $5.
- [x] Apply path: I run `scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-17/human-gate-deploy-bootstrap-da9fe95.md --execute` myself, as `AWS_PROFILE=scholarchain-tf`, in a terminal WITHOUT the exported read-only keys.

Approved by: Kim Ngan Tran
Date:2026-11-29
