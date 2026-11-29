# Phase 17 redeploy approval: full deploy (configuration at HEAD, image 188caf2)

approval: deploy
environment: course
git-sha: 188caf218b81acdd4dc3d9f68e61c3dfa45fdb32
plan-sha256: b2bfec58dce5280b39d4a5cf4ffb1c645c02ec545124fc87af4c9a18918c4347
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 1.10
max-cost-usd: 3.00

## What this approves

Step 3 of the deploy order (`infra/terraform/README.md`, "Deploy order"), step 8 of the redeploy plan (decision D1, approved in chat 2026-11-29: the first full deploy uses image `188caf2` so that `rollback.sh` later has an earlier tag in ECR; `188caf2` and `da9fe95` have the same code, `git diff 188caf2 da9fe95` changes only `docs/agent-runs/phase-17/commit.txt`).

- Plan file: `target/plans/course/course-188caf218b81-infra-20261129T093400Z.tfplan`, made by `scripts/plan.sh --env course --image-tag 188caf218b81acdd4dc3d9f68e61c3dfa45fdb32 --var-file infra/terraform/envs/course/course.local.tfvars` on 2026-11-29T09:34Z (UTC) as `ScholarChainReadOnly`, clean tree at HEAD `a0eecec` (differs from the source commit only under `docs/agent-runs/`).
- Plan record, log (redacted) and the orchestrator's review: `docs/agent-runs/phase-17/verification/p17-redeploy/plan-full-188caf2/`.
- Changes: 247 to add, 0 to change, 0 to destroy; 3 no-op imports (the hand-made read-only role, its attachment and inline policy). 31 IAM creates, 48 stateful creates. No delete, no replacement, no scale-down.
- `deploy.sh --push-image` builds and pushes `services:188caf2…` and `batch:188caf2…`, applies, waits for the API and graph services and checks the revision. `--skip-smoke`: the store is empty until the loader (step 10); the smoke test runs at step 12.

## Security change I accept

- [x] The deployment role's statement `ReadRuntimeServices` allows `ecs:DescribeServices` on the API service and the graph service only (`infra/terraform/modules/identity/main.tf:117`; offline test `modules/identity/tests/offline.tftest.hcl:129-131`). Read-only; it widens the earlier API-only statement to the graph service (late fix P10-LATE-01b). Its text is "known after apply" in the plan because it embeds the two ARNs.

## Live window

- The window started at the bootstrap apply, 2026-11-29T09:31:30Z (03:31 CST, `target/deployments/course-20261129T093130Z/`). Latest end: 2026-11-29T15:31Z (09:31 CST), cleanup finished. At 14:46Z (08:46 CST), if the recording has not started, the orchestrator stops and asks me.

## Cost

- Idle stack about $0.16/h (planned $0.20/h) from public prices (Neptune db.t4g.medium $0.093/h, ALB $0.0225/h, two 0.25 vCPU ARM tasks with public IPv4 $0.0334/h, Secrets Manager, alarms; review file above). Estimate for the rest of the window, about 5.5 h of stack: $1.10 at $0.20/h, including image pushes and the few model calls of the deploy checks. Maximum accepted for this step: $3.00.
- The whole window stays within about $4.80 at most (30 real LLM queries at the worst case), spend to date about $6 to $10 of the $25 cap; AWS budget alerts $13, $19, $22.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1` are the course environment.
- [x] No destroy, replacement or scale-down; the 3 imports are the kept read-only role.
- [x] The image is `188caf2`, as decided in D1; the stack shape is three ECS services (`services` 1, `graph` 1, `embedding-worker` 0) on `db.t4g.medium`.
- [x] During the apply, from a second terminal with my own credentials, I put the three values in place from local files as soon as the entries exist (`aws secretsmanager put-secret-value --secret-id <arn> --secret-string file://<local file>`, api-token, anthropic, voyage). No value is printed, pasted or committed.
- [x] Apply path: I run `scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-17/human-gate-deploy-full-188caf2.md --push-image --skip-smoke --execute` myself as `AWS_PROFILE=scholarchain-tf`, in a terminal WITHOUT the exported read-only keys.

Approved by: Kim Ngan Tran
Date:2026-11-29
