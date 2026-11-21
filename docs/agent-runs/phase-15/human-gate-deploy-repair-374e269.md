# Phase 15 deploy approval: repair plan 2 (ER task embedding model, P15-WO-21a)

approval: deploy
environment: course
git-sha: 374e2697f2b6b5a0a2ff6cb9b78159191e8b415d
plan-sha256: e6ed1e3a7a1fc0b47a94bc89ee35d52e3a66cdd4bf4d9c6f9a96ced210ef8896
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: 0.10
max-cost-usd: 0.50

## What this approves

The fix for A2's failure (ER task exit 4, "voyage-4-lite needs models.embeddingProvider = voyage"): P15-WO-21a, committed in `374e269` and reviewed (`reviews/P15-WO-21a-22-code-reviewer.md`, APPROVE WITH CONDITIONS; I accepted condition C3 in chat).

- Plan file: `target/plans/course/course-374e2697f2b6-infra-20261121T154017Z.tfplan`, made by `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` as `ScholarChainReadOnly` from a clean tree at the source commit above. Redacted log and record: `docs/agent-runs/phase-15/verification/plan-full-374e269/`.
- Changes: **0 to create, 3 to update, 5 task-definition replacements, 0 to delete**; 0 destructive; 0 scale-down; no IAM, key, grant or stateful change.
  - Replacements: the 5 ECS task definitions for the new image tag `374e269`; the only environment change is the ER task's `SCHOLARCHAIN_MODELS_EMBEDDING_MODEL` (`voyage-4-lite` -> `local.scholarchain-feature-hash-v1`). The ER task still has no Voyage key and no vector-store access.
  - Updates: the API service and the embedding-worker service (new task definitions; the API rolls to the new revision) and the batch state machine (new task-definition ARNs).
- deploy.sh builds and pushes both images at `374e269` (`--push-image`); the batch image keeps BatchMain `--vector-cap`.

## Smoke test

As before: `--skip-smoke` (the empty stack abstains); afterwards I run `AWS_PROFILE=scholarchain-tf scripts/smoke-test.sh --env course` (redirect, healthz and readyz must pass; the query step is expected to abstain); the full smoke after A4-r2.

## Cost

Image build and push, ECR storage and the API roll: about $0.10; maximum accepted $0.50. Idle time stays under the full deploy record's bound for the day.

## Order (review condition C2)

After this apply and before A4-r2 ends: no commit outside `docs/agent-runs/` and no further apply, or the later stages are refused.

## My checks

- [x] I checked the plan checksum: `shasum -a 256` of the plan file equals the plan-sha256 above.
- [x] Target account `********8009` (masked) and Region `us-east-1`.
- [x] No delete or replacement other than the 5 task definitions; no scale-down; no IAM change.
- [x] Docker is running locally.
- [x] Apply path: I run `AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course --plan-file <plan file above> --approval-record docs/agent-runs/phase-15/human-gate-deploy-repair-374e269.md --push-image --skip-smoke --execute` myself. The three runtime values are already in place.

Approved by: Kim Ngan Tran
Date:2026-11-21
