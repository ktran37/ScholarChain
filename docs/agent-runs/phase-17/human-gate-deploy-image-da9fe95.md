# Phase 17 redeploy approval: image-only deploy to da9fe95 (goal 1)

approval: deploy
environment: course
git-sha: da9fe953fb80d7a055ca9d3f69fa50565547cb29
plan-sha256: 6372d95a3e76b0891da17df569b40d8466a0cb7722a6eca23675b19c1ec2c3c4
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.05
max-cost-usd: 0.50

## What this approves

Step 12 of the redeploy plan (decision D1): move the stack from image `188caf2` to `da9fe95`, the commit the redeploy is "from", and check goal 1 there: `smoke-test.sh` passes through CloudFront, including step 4b (the graph route answers from the graph service and the API service answers `/v1/graph/*` with 404), and `describe-services` shows the three ECS services.

- Plan file: `target/plans/course/course-da9fe953fb80-infra-20261129T101219Z.tfplan`, made by `scripts/plan.sh --env course --image-tag da9fe953fb80d7a055ca9d3f69fa50565547cb29 --var-file infra/terraform/envs/course/course.local.tfvars` on 2026-11-29T10:12Z (UTC) as `ScholarChainReadOnly`, clean tree at HEAD `f3c95f2` (differs from `da9fe95` only under `docs/agent-runs/`). Redacted record and log: `docs/agent-runs/phase-17/verification/p17-redeploy/plan-image-da9fe95/`.
- Changes: 0 create, 4 update, 6 replace, 0 delete, 0 import; destructive 0, scale-down 0. Replaced: the six task definitions whose image follows `image_tag` (services, graph, loader, entity-resolution, embedding, embedding-worker); updated: the `services`, `graph` and `embedding-worker` ECS services (attribute `task_definition` only) and the batch-task state machine (attribute `definition` only). This is the expected image-tag set; the services task definition replacement is expected.
- `deploy.sh --push-image` builds and pushes `services:da9fe95…` and `batch:da9fe95…`, applies, waits for the API and the graph service, checks the revision and runs the smoke test with the sample question.

## The graph service before this deploy

After the full deploy the graph service had 0 of 1 tasks: four graph tasks exited with code 2 between 09:46 and 09:49Z (UTC), before I had put the model keys in place (the services exit 2 when a key is missing at startup), and the ECS deployment circuit breaker marked that first graph deployment FAILED (`deploy.sh`: "service graph did not become stable"). The API service recovered by itself. This deploy replaces the graph task definition, so ECS starts a new graph deployment with the keys present. No manual `update-service` was run.

## Live window

Started 2026-11-29T09:31:30Z (03:31 CST); latest end 15:31Z (09:31 CST); stop-and-ask at 14:46Z if the recording has not started.

## Cost

Image build local; ECR push free inbound; a few minutes of a second task per service during the replacement (0.25 vCPU / 1 GB ARM, $0.0167/h with IPv4); one smoke query (audited $0.0056, worst case $0.11, Claude Haiku 5.5 $0.10/M input, $0.50/M output, https://platform.claude.com/docs/en/about-claude/pricing). Estimate $0.05; maximum accepted $0.50. The idle stack is in the full-deploy record.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] The plan changes only what an image tag changes (6 task definitions, 3 services' `task_definition`, the state machine's `definition`); no destroy, no scale-down.
- [x] The loader (`human-gate-batch-loader-p17.md`) ran before this deploy.
- [x] Apply path: `scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-17/human-gate-deploy-image-da9fe95.md --push-image --smoke-question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --smoke-year-from 1996 --smoke-year-to 2009 --smoke-no-topic --execute`, as `AWS_PROFILE=scholarchain-tf`, without the exported read-only keys.

Approved by: Kim Ngan Tran
Date: 2026-11-29
