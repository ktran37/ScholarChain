# Repair plan at `374e269` (Phase 15, P15-WO-21a: local embedding model for the ER task)

Made by the human on 2026-11-21 with the exported read-only session (same form as `plan-full-a41ad5c/`, plus `unset AWS_PROFILE` inside the subshell) and `--var-file infra/terraform/envs/course/course.local.tfvars`.

| Item | Value |
|---|---|
| Plan file (gitignored) | `target/plans/course/course-374e2697f2b6-infra-20261121T154017Z.tfplan` |
| Plan sha256 | `e6ed1e3a7a1fc0b47a94bc89ee35d52e3a66cdd4bf4d9c6f9a96ced210ef8896` (recomputed by the orchestrator) |
| git-sha / HEAD | `374e2697f2b6b5a0a2ff6cb9b78159191e8b415d`, tree clean |
| Counts | create 0, update 3, replace 5 (task definitions only), delete 0, import 0; destructive 0; scale-down 0; IAM 0; stateful 0 |
| Replacements | the 5 ECS task definitions: image tag `f7c5517` -> `374e269` in all five; the ONLY environment change is `SCHOLARCHAIN_MODELS_EMBEDDING_MODEL` on `batch["entity-resolution"]` (`voyage-4-lite` -> `local.scholarchain-feature-hash-v1`), checked by the orchestrator with `jq` over before/after `container_definitions` of all five |
| Updates | `module.runtime.aws_ecs_service.services`, `module.embedding_worker.aws_ecs_service.worker`, `module.batch_runner.aws_sfn_state_machine.batch` (new task-definition ARNs) |

Matches code-review condition C2 of `reviews/P15-WO-21a-22-code-reviewer.md` (ER task-definition replacement and batch state machine update, no IAM, key or grant change), plus the image-tag replacements that a new commit always brings.

Files: the redacted plan log (original sha256 `254d4660207ef111eb7c398eca779b073c40e065360a0fab094cb7b3b3602e81`; same `perl -pe` redaction as `plan-full-a41ad5c/`; afterwards only the public ELB account `127311923021` remains as a 12-digit number, no AROA ID, e-mail or home path) and the plan record (unchanged).
