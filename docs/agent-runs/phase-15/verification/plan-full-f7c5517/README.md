# Repair plan at `f7c5517` (Phase 15, after the failed full apply at `a41ad5c`)

Made by the human on 2026-11-21 (plan record `createdAt` in the record), after P15-WO-19 (`f7c5517`, `AllocationStrategy` removed from the pipeline state machine). Command: the same exported read-only session form as for `plan-full-a41ad5c/`, with `--var-file infra/terraform/envs/course/course.local.tfvars`.

| Item | Value |
|---|---|
| Plan file (gitignored) | `target/plans/course/course-f7c55175f8f6-infra-20261121T143444Z.tfplan` |
| Plan sha256 | `76548a796aca71edee868be35900ca28cc4dd06eab8b894f773a1963b1810bc1` (recomputed by the orchestrator) |
| git-sha / HEAD | `f7c55175f8f6a22bd56b8b5ef033ef291e64f082`, tree clean |
| Counts | create 11, update 3, replace 5 (task definitions only), delete 0, import 0; destructive 0; scale-down 0; IAM 1 create; stateful 0 |
| Creates | `module.workflow.aws_sfn_state_machine.pipeline`, 8 `module.observability` alarms, `aws_cloudwatch_dashboard.pipeline`, `module.identity.aws_iam_role_policy.deployer` (the 11 the `a41ad5c` apply did not create) |
| Replacements | the 5 ECS task definitions (image tag `a41ad5c` -> `f7c5517`) |
| Updates | `module.runtime.aws_ecs_service.services`, `module.embedding_worker.aws_ecs_service.worker`, `module.batch_runner.aws_sfn_state_machine.batch` (new task-definition ARNs) |

Pre-apply validation (code-review condition C2, human decision; run by the human 2026-11-21):

```bash
aws stepfunctions validate-state-machine-definition --profile scholarchain-readonly --region us-east-1 --type STANDARD --severity ERROR --max-results 100 --definition file://<repo>/target/plans/course/course-f7c55175f8f6-infra-20261121T143444Z.pipeline-definition.json
```

Output: `{"result": "OK", "diagnostics": [], "truncated": false}`. The definition was extracted by the orchestrator with `jq -r '.resource_changes[] | select(.address=="module.workflow.aws_sfn_state_machine.pipeline") | .change.after.definition'` from the plan JSON (sha256 of the extracted file `ed804a9f7ecbc118d124969bec10a32903dbd4eadb34256854861e860de8497a`; 0 `AllocationStrategy`, 1 `ResizeSpecifications`); the copy here is identical (it held no 12-digit number).

Files: the redacted plan log (original sha256 `86669a6bba0f9ef4198c74ba5740393fa36687b57d314c690044ec80ebc511d3`; same `perl -pe` redaction as `plan-full-a41ad5c/`: repository path, project account, AROA IDs, e-mail addresses; the public ELB account `127311923021` kept), the plan record (unchanged) and the validated definition.
