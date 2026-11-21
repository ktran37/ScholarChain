# Phase 15 deploy approval: full plan (whole course environment)

approval: deploy
environment: course
git-sha: a41ad5c276ce0b22d263743639c210890b813850
plan-sha256: e42e76c34bdd9048e4766122879c3bf9dc8f2677108336d6dabe9f9d0216ae3b
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 2.40
max-cost-usd: 3.50

## What this approves

Step 3 of the deploy order: the full plan, applied by `scripts/deploy.sh --push-image`, which builds both images from the source commit with `scripts/package.sh` (Docker must be running), pushes `scholarchain-course/services:<git-sha>` and `scholarchain-course/batch:<git-sha>` to the repositories the bootstrap made, applies the plan, waits for the API service to be stable and checks the deployed revision. The batch image is built from this commit, so its BatchMain has `--vector-cap` (`BatchMain.scala:726`, P15-WO-18, committed in `5f9c399`).

- Plan file: `target/plans/course/course-a41ad5c276ce-infra-20261121T135256Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` on 2026-11-21T13:53:02Z (UTC) as `ScholarChainReadOnly`, from a clean tree at the source commit above (`a41ad5c` differs from `777183d` only under `docs/agent-runs/`).
- Plan record and redacted log: `docs/agent-runs/phase-15/verification/plan-full-a41ad5c/` (README there has the full breakdown).
- Changes: **3 to import, 238 to add, 1 to change, 0 to destroy**; 0 destructive, 0 task-definition replacements, 0 scale-down.
- Imports: the hand-made read-only role `ScholarChainReadOnly`, its `ReadOnlyAccess` attachment (both no-op), and its inline policy `ScholarChainPlanReadS3Vectors`.
- The 1 change: that inline policy is narrowed (same six s3vectors read actions; the five metadata actions are limited to this account's vector buckets in us-east-1 instead of `*`). It adds no action. It is a security change to the read-only role, which I review here.
- IAM: 31 creates plus that update. No IAM delete or replacement.
- Stateful: 48 creates (7 buckets, 19 DynamoDB tables including `EvidenceLookup`, the Neptune cluster and one db.t4g.medium writer, the vector bucket and 5 indexes, SQS queue and DLQ, 3 Secrets Manager entries without values, 9 log groups). None deleted or replaced.
- Budgets: `scholarchain-course-cost-before-credits` and `scholarchain-course-charges-after-credits`, limit $25, ACTUAL-spend alerts at $13, $19 and $22 (`drafts/budget-alert-thresholds.md`), to the e-mail address in `course.local.tfvars` (I confirm the SNS subscription from the e-mail AWS sends).

## Runtime values (as in Phase 14)

The entries `scholarchain-course/api-token`, `scholarchain-course/anthropic` and `scholarchain-course/voyage` are created by this apply without values. The API process exits at startup without the model keys, and it starts only after the Neptune endpoint exists, minutes into the apply. I put the three values in place from local files outside the repository during the apply, from a second terminal, as soon as the entries exist, with `aws secretsmanager put-secret-value --secret-string file://...` under my own credentials. No value is in this repository, the plan, the state or any log.

## Smoke test

The stack starts empty: no run has loaded, so any query abstains, and `smoke-test.sh` treats an abstention as a failure (`smoke-test.sh:392`, "an abstention is not a smoke pass"; Phase 14 saw the same). Therefore:

1. The deploy runs with `--skip-smoke` (as Phase 14's prompts deploy did).
2. Right after it, deploy-engineer runs `scripts/smoke-test.sh --env course`: the redirect, `/healthz` and `/readyz` checks must pass; the query step is expected to fail with the abstention ("no active run pointer"), recorded as expected, not as a pass.
3. The full smoke (query with evidence, evidence fetch, idempotency, error path) runs after A4 has loaded Experiment A's data, with a question that data can answer.

## Cost

From `drafts/budget-plan.md` (public prices, us-east-1): the idle stack about $0.14/hour, planned at $0.20/hour; one experiment day of about 11.5 hours = $2.30, plus about $0.10 for the image build and push, ECR storage and the few smoke model calls. Estimate: $2.40. Maximum accepted: $3.50 (the deploy cap $0.50 plus the idle-stack cap $3.00). Experiments are capped by their own records. Stop rule: if the stack has been up for 13 hours, the remaining experiments pause and the stack is torn down the same evening with `scripts/cleanup.sh` under a signed cleanup record.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No destroy or replacement (0 of each); no scale-down.
- [x] I reviewed the IAM list, including the narrowing of `ScholarChainPlanReadS3Vectors`, and the stateful-resource list.
- [x] The budgets in this plan alert me at $13, $19 and $22; spend to date read on 2026-11-21 (S = $2.01 planned).
- [x] Docker is running locally.
- [x] Apply path: I run `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-full-a41ad5c.md --push-image --skip-smoke --execute` myself, in a terminal without the read-only keys, and put the three values in place during the apply as described above.

Approved by: Kim Ngan Tran
Date:2026-11-21
