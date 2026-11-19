STATUS: DONE (items 1-5 are FIXED; `sbt check` was not run, as the order said, see BLOCKED-ON EVIDENCE)
OWNER: infra-engineer
WORK ORDER: P13B-B7-FOLLOW-01 items 1-5. (1) R4-01: add `s3vectors:GetIndex` to the loader role only. (2) R5-01: set MAX_OUTPUT_TOKENS=16000 and REQUEST_TIMEOUT_MS=120000 on the services and entity-resolution tasks, with a README cost note marked as a gate decision. (3) R5-07: change the dashboard model_call query to group by provider, modelId and outcome, over every model-calling task's log group. (4) R4-05: add the storage-loader/10 rollback note. (5) R4-07: fix the identity comment. $0, no AWS call, no sbt. The per-family batch arguments are not in this order.

Per item:
- **Item 1 (R4-01): FIXED.**
  - `modules/runtime/main.tf`: `LoadVectors` now has `s3vectors:GetIndex` on `local.index_arns`. The comment cites the IAM reference (access level Read, resource type Index).
  - The embedding task's `WriteVectors` and the worker's `WriteVectors` are unchanged (R5-13).
  - New run `loader_get_index` checks GetIndex on the loader's index ARNs, and that no other role or statement has it.
- **Item 2 (R5-01): FIXED. This is a gate decision.**
  - New local `task_model_limits` (runtime and entity-resolution only) is merged into `task_model_env`, the same per-task map as the provider switches. It is not in the common env.
  - Bounds checked in core: `ConfigValidator.scala:198-204` with `ModelsConfig.MaxOutputTokensLimit=64000` and `MaxRequestTimeoutMs=600000` (`ConfigModel.scala:448-449`). Env names come from the ConfigModel docs (`SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS`, `SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS`).
  - The refusals do not block this route. The `app_config` validations (`envs/course/variables.tf:372-387`) and the `config_env` validations of runtime and worker refuse `secrets.*`, `queues.*`, `awsEndpoints.*`, `*.baseUrl` and the provider switches, not these paths. The per-task value is merged after the common env, so it wins on these two tasks. The run `task_model_limits_win_over_common_env` shows this: with a common 2048, services and entity-resolution get 16000 and the loader gets 2048.
  - The embedding entry of `task_model_env` gets no limits, so the worker's `model_env` validation is not affected.
  - Asserts: runtime runs `task_model_limits` and `task_model_limits_win_over_common_env`, plus a new assert in envs/course `deployment_env` (16000 and 120000 on services and entity-resolution; absent on loader, embedding and worker).
  - README: new row "Model output budget (P13B-R5-01): GATE DECISION". Its cost note:
    - Haiku 5.5 output is $0.50/M for prompts of 100K tokens or less, so at most $0.008 of output per request.
    - Above 100K prompt tokens the rate is $2.50/M, or $0.04 per request. The default `retrieval_context_token_budget` of 12000 keeps prompts far below that.
    - With the R5-04 retry multiplier (up to 9 HTTP requests per structured call), the worst case is $0.072 of output per call.
    - The price source is `PriceTable.ClaudeHaiku55` / `models-v1.md`, not re-verified.
    - The row also gives the revert path.
- **Item 3 (R5-07): FIXED.**
  - `modules/observability`: new variable `model_call_log_groups`. Its validation requires distinct names starting with `/` and requires the services log group.
  - The widget query is now: `SOURCE '<g1>' | ... | filter event = 'model_call' | stats sum(inputTokens) as inputTokens, sum(outputTokens) as outputTokens, sum(estimatedCostUsd) as estimatedCostUsd, count(*) as requests by provider, modelId, outcome`. The multi-SOURCE form follows the CloudWatch dashboard body structure doc.
  - New outputs: runtime `log_group_names` and observability `model_call_log_groups`.
  - envs/course passes the 4 runtime log groups plus the worker's. That is services, loader, embedding, entity-resolution and embedding-worker. The loader is included because it carries the Voyage key.
  - Asserts:
    - observability `model_call_widget` checks the exact query text and that the old query is gone;
    - `model_call_log_groups_without_services_refused`;
    - runtime `log_group_names_output`;
    - envs/course `deployment_env` checks that the widget's groups are exactly those 5.
  - Header comment and README row updated.
- **Item 4 (R4-05): FIXED.** New bullet in the `scripts/README.md` rollback.sh section:
  - a batch image from before `storage-loader/10` cannot read `/10` attempt records (`"acceptedAfter": null`, strict parsing);
  - it then stops every submit of runs with open attempts, which fails closed;
  - so roll back only with no loader run open;
  - rollback.sh does not check this; the human does.
  - There is no assert, because this is documentation only.
- **Item 5 (R4-07): FIXED.** `modules/identity/main.tf:107-109` now says rollback.sh looks up both images. Comment only, no assert.

FILES CREATED:
- scripts/test/evidence/p13b-b7-follow-01/ containing SHA256SUMS, test-terraform-offline.log, run-all.out, run-all-logs/ (17 logs), mutants.out, mutants/ (baseline, F1, F2, TX1-TX18, summary.txt), trivy-config.log, terraform-fmt-check.log, terraform-validate-envs-course.log, shellcheck.log

FILES MODIFIED:
- infra/terraform/modules/runtime/main.tf
- infra/terraform/modules/runtime/tests/offline.tftest.hcl
- infra/terraform/modules/observability/main.tf
- infra/terraform/modules/observability/tests/offline.tftest.hcl
- infra/terraform/modules/identity/main.tf (comment only)
- infra/terraform/envs/course/main.tf
- infra/terraform/envs/course/tests/deployment_env.tftest.hcl
- infra/terraform/README.md
- scripts/README.md
- scripts/test/mutants.sh (TX9-TX18 added, header updated)

COMMANDS RUN (each one plain, with no redirect; outputs were captured with `script -q <file> <cmd>`):
- `terraform fmt -check -recursive -diff`: exit 3 on the first try (alignment in envs/course/main.tf). Fixed, then exit 0 with no output.
- `terraform -chdir=infra/terraform/envs/course validate -no-color`: exit 0, "Success! The configuration is valid."
- `bash scripts/test/test-terraform-offline.sh`: exit 0, "PASS: 87 terraform test runs" (was 81, plus 6 new runs). The image_tag rollback fixture is unchanged at 8 changes, and the no-drift plan is empty.
- `bash scripts/test/mutants.sh --log-dir ... test-terraform-offline.sh` (background): exit 0, "mutants: 20; killed: 20; problems (survived, not applied, failed baselines): 0". The new mutants:
  - TX9: GetIndex removed from the loader (killed).
  - TX10: GetIndex added to the embedding role (killed).
  - TX11: limits merge removed (killed).
  - TX12: limits moved to the loader (killed).
  - TX13: entity-resolution cap set to 1024 (killed).
  - TX14: timeout put in the common env (killed).
  - TX15: old ispresent filter (killed).
  - TX16: grouping by provider only (killed).
  - TX17: services log group only (killed).
  - TX18: worker log group dropped (killed).
- `bash scripts/test/run-all.sh <evidence>/run-all-logs` (background): exit 0, "script test files failed: 0". 17 files PASS, including test-doc-citations (3 checks) and test-terraform-offline (87).
- `trivy config --exit-code 1 --skip-check-update --skip-version-check infra/terraform`: exit 0, 0 misconfigurations in all 11 targets.
- `bash -n` on mutants.sh and test-terraform-offline.sh: exit 0. `shellcheck -x` on the same two files: exit 0, no findings.
- Read-only greps and finds; `shasum -a 256 -c SHA256SUMS --quiet`: exit 0.
- aws-docs MCP (public docs only): CloudWatch dashboard body structure, and the S3 Vectors service authorization reference (GetIndex).

TEST RESULTS: The offline Terraform tests pass (87 runs). All 17 script test files pass. 20 of 20 mutants were killed. `sbt check` was not run: the order says no sbt, because rag-engineer's sbt run is in progress, and no Scala file was changed by me.

VALIDATION RESULTS:
- fmt: clean. validate: valid. trivy: 0 findings. shellcheck and bash -n: clean.
- Evidence check before saving:
  - the only 12-digit numbers are 111122223333 (the AWS documentation example) and 127311923021 (the public ELB account);
  - every ARN uses 111122223333;
  - there are no e-mail addresses.
- The logs contain ANSI codes and `^D` from `script`. The paths include the local home directory.
- SHA256SUMS: sha256 `8ac6b3c614e16dcb8ab4fc218ac848e74b960a576f0e80311b77073f31328d26`. It lists 47 files and was verified. Key files:
  - test-terraform-offline.log `6875f354…9989`
  - run-all.out `ee82c49e…6a9b`
  - mutants.out `0fad83c5…0f23`
  - mutants/summary.txt `aea41c88…038b`
  - trivy-config.log `39b6c52c…bbe5`
  - terraform-validate-envs-course.log `449abd15…8481`
  - terraform-fmt-check.log and shellcheck.log `349fa649…cb2a` (both contain only `^D`)

Expected additional plan changes (from code reading; no plan was run against AWS):
- module.runtime.aws_iam_role_policy.task["loader"]: update in-place (adds GetIndex).
- module.runtime.aws_ecs_task_definition.services: replace (new revision, 2 env vars). This causes module.runtime.aws_ecs_service.services to update in-place.
- module.runtime.aws_ecs_task_definition.batch["entity-resolution"]: replace. This causes module.batch_runner.aws_sfn_state_machine.batch to update in-place (task definition ARN).
- module.observability.aws_cloudwatch_dashboard.runtime: update in-place (query).
- No new resources and no destroy of any stateful resource. The task-definition replacements are the same kind as an image_tag change. Loader, embedding and worker task definitions do not change.
- Cost at rest: $0. Dashboard viewing: Logs Insights is billed per GB scanned, now over 5 small log groups with 3-day retention (negligible, not measured).

ASSUMPTIONS:
1. Only services and entity-resolution make language-model calls; the loader, embedding and worker use only Voyage.
2. The loader can make model calls (it carries the Voyage key), so its log group is in the widget.
3. B6 will log `model_call` records to each task's stdout log group.
4. The Haiku 5.5 price is the repo's `PriceTable.ClaudeHaiku55` / `models-v1.md` value, not re-verified.
5. The limits are a module local, not a variable. Reverting means removing `task_model_limits`.
6. The 120 s timeout also applies to Voyage query embeddings on the services task.

RISKS:
- IAM widening: loader GetIndex (Read, index ARNs only). Needs human review.
- The 16000 / 120000 values are a proposal; the human accepts or reverts them.
- The real task-definition replacements on apply are the same kind as a normal deploy.
- Recording the values in models-v1 is rag-engineer's work and is not done.
- Stop hook block, verbatim, repeated at every stop: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryAudit.scala modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.sc… Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." Those files are rag-engineer's in-progress changes, not mine. I did not run sbt and did not touch the marker.

MANUAL ACTION REQUIRED:
- The human reviews the loader GetIndex widening.
- The human accepts or reverts the R5-01 limits (README "Model output budget" row) at the Part B gate.
- Any plan or apply is the human's.

BLOCKED-ON OWNER:
- rag-engineer: record the accepted maxOutputTokens / requestTimeoutMs in models-v1 (R5-01 fix text).
- service-engineer (B6): write `model_call` records to the task logs, and confirm that the embedding family needs no GetIndex.

BLOCKED-ON EVIDENCE: A fresh `sbt check` of the combined tree. It was not run here because the order said no sbt (rag-engineer's run). The Stop hook is waiting on rag files changed by rag-engineer.

NEXT GATE: code-reviewer re-review of P13B-B7-FOLLOW-01 (R4-01, R4-05, R4-07, R5-01, R5-07), then the Part B human gate (IAM review, the R5-01 decision, plan and cost review, a fresh `sbt check`).
