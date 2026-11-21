# Phase 15 deploy approval: repair plan 5 (Hadoop committer for the Spark step; image tag)

approval: deploy
environment: course
git-sha: a5be8992a76e8ac0f6bd423a55fa2806dfd181c7
plan-sha256: 2c70874195e5f2305976cbe5244adf6e4e97f867d4c974f1085f244bbe2578d6
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The commit `a5be899` (P15-WO-32 Spark wrapper setting `spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter`; P15-WO-33 collector fixes and the A attempt-5 and C-r3 manifests; `sbt check` exit 0; review APPROVE WITH CONDITIONS, `reviews/P15-WO-32-33-code-reviewer.md`).

- Plan file: `target/plans/course/course-a5be8992a76e-infra-20261121T223431Z.tfplan` (`scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars`, `ScholarChainReadOnly` through the role's exported session in a subshell, clean tree). Redacted log and record: `docs/agent-runs/phase-15/verification/plan-full-a5be899/`.
- Changes: **0 create, 4 update, 5 task-definition replacements, 0 delete**; 0 destructive; 0 scale-down; IAM changes 0; stateful-resource changes 0. The 5 task definitions change only their image tag (`9c58624` -> `a5be899`); the API and worker services and the batch state machine are updated to the new revisions (same diff shape as repair plan 4); the pipeline state machine's `SparkStep` arguments gain the one `--conf spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter`.
- deploy.sh builds and pushes both images at `a5be899` (`--push-image`).

## After the apply

- Restage the Spark jar from `target/package/a5be8992a76e8ac0f6bd423a55fa2806dfd181c7/jars/scholarchain-spark-assembly-0.1.0-SNAPSHOT.jar` to `jars/scholarchain-spark-assembly.jar` and check it (OK line); restage the Hadoop jar too if its package sha256 differs from the staged one.
- Then Experiment A attempt 5 from stage 1, with new records; the Spark stage again in the terminal with the three `SC_*_SHA256` values.

## Cost

About $0.10 (image build and push); maximum $0.50.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked), Region `us-east-1`.
- [x] Only task-definition replacements (image tag), the 3 updates that reference them, and the pipeline state machine's Spark step setting; no IAM change; no delete; no scale-down.
- [x] Docker is running locally.
- [x] Apply path: `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-a5be899.md --push-image --skip-smoke --execute`, run by me.

Approved by: Kim Ngan Tran
Date:2026-11-21
