# Phase 15 deploy approval: repair plan 4 (Spark S3A FileSystem fix, image tag only)

approval: deploy
environment: course
git-sha: 9c586242726213559d146f7994ca82011d401604
plan-sha256: 793db01d602f14bc0e7561e119ef68116dbb463ba2bcacd8902f72fad428c2c4
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The image for `9c58624` (P15-WO-26 Spark `PassThrough.copyFile` fix and P15-WO-27 C/F send fix; `sbt check` exit 0; reviewed, `reviews/P15-WO-26-27-code-reviewer.md`).

- Plan file: `target/plans/course/course-9c5862427262-infra-20261121T201457Z.tfplan` (`scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars`, `ScholarChainReadOnly`, clean tree). Redacted log and record: `docs/agent-runs/phase-15/verification/plan-full-9c58624/`.
- Changes: **0 create, 3 update, 5 task-definition replacements, 0 delete**; 0 destructive; 0 scale-down; no IAM or stateful change. The 5 task definitions change only their image tag (`e11f9a9` -> `9c58624`; environments unchanged, checked); the API and worker services and the batch state machine are updated to the new revisions.
- deploy.sh builds and pushes both images at `9c58624` (`--push-image`).

## After the apply

- Restage the Spark jar: `put_in target/package/9c58624…/jars/scholarchain-spark-assembly-0.1.0-SNAPSHOT.jar jars/scholarchain-spark-assembly.jar` and check it with `sum_in`/`b64sum` (the Hadoop jar is unchanged, but restage it too if its package sha256 differs from the staged one).
- Smoke: `AWS_PROFILE=scholarchain-tf scripts/smoke-test.sh --env course` (the query still abstains on the empty stack).

## Cost

About $0.10 (image build and push); maximum $0.50.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] Only task-definition replacements (image tag) and the 3 updates that reference them; no IAM change; no delete; no scale-down.
- [x] Docker is running locally.
- [x] Apply path: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-9c58624.md --push-image --skip-smoke --execute`, run by me.

Approved by: Kim Ngan Tran
Date:2026-11-21
