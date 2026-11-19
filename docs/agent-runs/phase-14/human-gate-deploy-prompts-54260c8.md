# Phase 14 deploy approval: P14-WO-02..06 (planner v2, synthesis v8, failure log)

approval: deploy
environment: course
git-sha: 54260c808ba8e92f72faa8afb2a58d7f8dcb4b7e
plan-sha256: cd5c23df14492eae8d34acb2c9bed016a893819e778a47438bff4b52a9dab5ff
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 2

## What this approves

The application change of P14-WO-02..06 (commit `54260c8`; code-reviewer APPROVE WITH CONDITIONS twice, `reviews/p14-wo-02-03-code-reviewer.md` and `reviews/p14-wo-04-05-code-reviewer.md`; `scripts/check.sh` ALL GATES PASSED, `verification/p14-wo-02-05-check/`), applied with `scripts/deploy.sh --push-image`: the planner prompt `rag-planner-prompt-v2` and synthesis prompt `rag-synthesis-prompt-v8` state the full output formats, and a failed query writes one `rag-model-failure-log-v1` line (safe codes only) to the service log.

- Plan file: `target/plans/course/course-54260c808ba8-infra-20261119T123549Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` on 2026-11-19T12:36:03Z (UTC) as `ScholarChainReadOnly`, from a clean tree at the source commit above. (A first attempt at 12:34Z stopped on a local DNS failure for `budgets.amazonaws.com` before writing a plan.) Plan record: `….plan-record.json` (kind infra, applied false).
- Changes: **5 to add, 3 to change, 5 to destroy** (summary: create 0, update 3, replace 5, delete 0, import 0); **0 destructive entries**, 0 scale-down, **0 IAM changes**, 0 stateful changes. All of it is the new image tag `54260c8`: 5 task-definition replacements (services, the three batch families, the embedding worker; not destructive) and in-place updates of the API service, the embedding-worker service and the batch-task state machine.

## Cost

No new resource. The stack keeps costing about $0.14/hour; this step adds the image build and push and the API service's rolling deployment. The smoke test after it makes a few Anthropic and Voyage calls (planner v2 and synthesis v8; synthesis about 1,100 more input tokens per attempt than v7), cents at most. Estimate $0.10; maximum accepted $2.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1`.
- [x] No destructive entry, no IAM change, no scale-down; only the image tag changes.
- [x] Apply path: I run `scripts/deploy.sh --push-image --execute` myself with `AWS_PROFILE=scholarchain-tf` (my own credentials, no leftover exported keys).
- [x] After the apply I run the smoke test with the sample question; if it fails, its `rag-model-failure-log-v1` line is recorded (review condition C3).

Approved by: Kim Ngan Tran
Date: 2026-11-19
