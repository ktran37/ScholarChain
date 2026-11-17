# P12-REPAIR-03 infra-engineer report (saved by the orchestrator, verbatim)

STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P12-REPAIR-03: fix the round-3 findings P12-R3-01..09 in infra/terraform/** and scripts/** (offline only), rerun the gate, and report each finding with file:line, the deployment role's final action list, the mock-plan counts and the cost of any new resource. Logs and the pre-change copy are under target/p12-repair-03/.

All nine findings are fixed; none was left as a justified residual. The gate is green: run-all 12 files, 0 failed; fmt, validate, bash -n, shellcheck and trivy all exit 0. The mock plan is 2 to import, 240 to add, 0 to change, 0 to destroy (+4, all new batch-task resources).

Findings (file:line):
- **P12-R3-01 (MINOR) fixed.**
  - `scripts/lib/common.sh:90` adds `require_no_ignored_tf_inputs`. It finds gitignored files under infra/terraform named `*override.tf`, `*override.tf.json`, `*.auto.tfvars`, `*.auto.tfvars.json` or `terraform.tfvars[.json]` (via `git ls-files --others --ignored --exclude-standard`), lists them and refuses.
  - Called at `scripts/plan.sh:94`, `scripts/deploy.sh:120` and `scripts/rollback.sh:95`, each before any Terraform or AWS call.
  - `plan.sh --review-only` still plans but adds "gitignored override or auto.tfvars present" to the tree state (`plan.sh:95-96`).
  - Tests both ways:
    - refusals: test-plan (3 file kinds), test-deploy, test-rollback, test-common;
    - passes: a gitignored `*.local.tfvars` or plan file does not block, and `--var-file` still reaches the plan.
  - README "Running a plan" claim corrected at `infra/terraform/README.md:216-227`.
- **P12-R3-02 (MINOR) fixed; item 23 is kept literally.** One message now starts only one worker (0 -> 1); a second worker comes only from the backlog alarm (1 -> 2).
  - The start policy cooldown is `var.start_cooldown_seconds`, default 300, range 300..3600 (`embedding-worker/main.tf:51`, `:422`).
  - New assumed bound `worker_live_delay_bound_seconds` = 240 s (`:63`), from about 120 s Fargate start, the 60 s LiveTaskCount period and the 60 s alarm evaluation. Experiment C must measure it.
  - Two preconditions (`:432`, `:436`):
    - cooldown > that bound;
    - cooldown <= scale_in_minutes x 60, so a restart after a scale-in to 0 never falls inside an earlier start's cooldown.
  - Root variable `embedding_start_cooldown_seconds` (`envs/course/variables.tf:274`), wired at `envs/course/main.tf:285`.
  - Citations: the step-scaling cooldown rule is quoted at `main.tf:395-413` and README `:148`, from https://docs.aws.amazon.com/autoscaling/application/userguide/step-scaling-policy-overview.html ("Cooldown period"). The LiveTaskCount task states come from https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service_utilization.html.
  - Both wrong claims are corrected: `main.tf:363-370` and README `:148`.
  - Tests (`embedding-worker/tests/offline.tftest.hcl:230-275`):
    - "one_message_with_a_starting_worker_stays_at_one" (max_workers 3) models min(ceil(bound/cooldown) x step, max) == 1 and checks that the backlog threshold is above 1;
    - three expect_failures runs: the old 60 s cooldown, a bound above the cooldown, and scale_in_minutes 4.
  - Residual, stated in the code and the README: a worker that takes longer than the cooldown to become live gets one more worker per cooldown, still capped at max_workers.
- **P12-R3-03 (MINOR) fixed.**
  - `rollback.sh` takes `--var-file` (`:71`, `:89`) through the same `resolve_local_var_file` as plan.sh (`common.sh:106`, `plan.sh:79`), appended after the committed tfvars (`rollback.sh:127-129`).
  - The test fixture holding a budget e-mail is written at test time with `printf '%s@%s'`, so no address exists in any file (hygiene: 0 e-mails).
  - README `:278-281` and `:408` updated.
- **P12-R3-04 (MINOR) fixed: the bound is now server-side.**
  - New module `infra/terraform/modules/batch-runner/main.tf`, a Standard JSONata state machine:
    - request-response `ecs:runTask`;
    - `aws-sdk:ecs:describeTasks` every 30 s;
    - at the deadline (maxSeconds after RunTask), or on any error once the task may have started, an explicit `aws-sdk:ecs:stopTask` with retries;
    - a RunTask error finds the task by StartedBy (the execution name) and stops it;
    - success only on exit code 0;
    - execution TimeoutSeconds = bound + 600 s as a backstop (`:113`).
  - Why not `runTask.sync`: Step Functions cancels a .sync job only, best effort, when the execution is stopped or a Parallel or Map state fails, not on a Task timeout (https://docs.aws.amazon.com/step-functions/latest/dg/connect-to-resource.html). Cited at `:13-17`.
  - Terraform fixes the task definition, container, subnets, security group and public IP. The input is exactly {family, taskDefinition (must equal Terraform's), command, maxSeconds <= 7200}.
  - Wired at `envs/course/main.tf:231`, with `batch_max_task_minutes` (`variables.tf:264`).
  - Outputs `batch_task_state_machine_arn` and `batch_task_bounds` (`outputs.tf:45-46`); `one_off_task_network` was removed (nothing else used it).
  - `scripts/run-batch-task.sh` is rewritten:
    - `start-execution` (`:159`) and `describe-execution` (`:180`, `:190`);
    - the record binds `task-definition: <family>:<revision>` and `command-sha256:` (sha256 of `jq -c` of the command), plus `attempt:`;
    - the execution name is `<family>-a<attempt>-<record sha256, 40 hex>`. A Standard execution name cannot be reused for 90 days (https://docs.aws.amazon.com/step-functions/latest/apireference/API_StartExecution.html), so a record starts at most one task.
  - `cleanup.sh:108-123` now also counts running batch-task executions as teardown blockers.
  - Deployment-role changes: see the action list below; the identity test was rewritten (`identity/tests/offline.tftest.hcl`).
  - Cost: about 360 Standard transitions per task-hour, at $0.025 per 1,000 after 4,000 free per month (public us-east-1 price, not in the pricing record). That is about +$0.009 per running batch-task hour and $0 idle. The IAM role and an empty ERROR-level log group cost $0. README cost table `:180-181`.
- **P12-R3-05 (NIT) fixed.**
  - README `:68`: the `"*"` resource list now matches the actual statements.
  - README `:87`: task counts come from LiveTaskCount, with events and HealthyHostCount beside it.
  - README `:180`: now "4 new alarms (two of them metric-math)", with cost +$0.0008/h.
  - `observability/main.tf:3-5`: "plus four".
  - Also fixed the stale PassRole comment at `runtime/main.tf:699-703`.
- **P12-R3-06 (NIT) fixed.**
  - The deployer has no ecs:StopTask any more.
  - The state-machine role holds StopTask and DescribeTasks only on `task/<cluster>/*` with an `ecs:cluster` condition (`batch-runner/main.tf:264`). StopTask has the task resource type and the ecs:cluster condition key (service authorization reference, ECS).
- **P12-R3-07 (NIT) fixed.**
  - Batch runner client wait bound: 22 polls then stop waiting, and the script stops nothing itself (`test-run-batch-task.sh`).
  - INT and TERM: exit 130, with the message that the server-side bound still stops the task. The fake sleep gained FAKE_SLEEP_REAL.
  - `--deployer-profile` with `--push-image`: `ecr get-login-password` runs under the profile, in the order login, push, apply (`test-deploy.sh`).
  - Single-change SourceArn mutants (ArnEquals->ArnLike; value -> log group ARN) both fail `log_policy_source_arn`.
  - Deleting only the review-only refusal (`deploy.sh:158-159`) fails test-deploy at "a plan.sh --review-only plan".
- **P12-R3-08 (NIT) fixed.**
  - README "Deploy order" step 5 (`:285-297`): the human stages the jar, bootstrap/fetch-dtd.sh, the DTD, the samples and the Spark jar under `bounded-run/course/inputs/` with their own credentials (the deployer has no PutObject).
  - It notes the 14-day expiry of all of `bounded-run/`.
  - Required human actions 7-8 added (`:371-374`).
- **P12-R3-09 (NIT) fixed.**
  - `common.sh:116` adds `refuse_terraform_identity`: one plain `aws sts get-caller-identity` under the caller's own credentials (the ones Terraform uses).
  - It refuses ScholarChainReadOnly and `scholarchain-<env>-deployer`.
  - Called in deploy.sh `--execute` before any build or push (`deploy.sh:205`) and in rollback.sh `--execute` before any Terraform or ECR call (`rollback.sh:111`). Dry runs are not refused.
  - Tested in test-deploy, test-rollback and test-common.

Deployment role, final action list (`modules/identity/main.tf:89-131`; exact set asserted in `identity/tests/offline.tftest.hcl`):
- `ecr:GetAuthorizationToken`: `deploy.sh:223` (`awsd ecr get-login-password`)
- `ecr:BatchCheckLayerAvailability`, `BatchGetImage`, `CompleteLayerUpload`, `InitiateLayerUpload`, `PutImage`, `UploadLayerPart`: `deploy.sh:227` (`docker push`)
- `ecr:DescribeImages`: `deploy.sh:213`, `:232`; `rollback.sh:122`
- `ecs:DescribeServices`: `deploy.sh:252`, `:254`; `rollback.sh:168`, `:169`
- `ecs:DescribeTaskDefinition`: `deploy.sh:256`; `rollback.sh:171`
- `ecs:ListTasks`: `deploy.sh:258`
- `ecs:DescribeTasks`: `deploy.sh:261`
- `secretsmanager:GetSecretValue`: `smoke-test.sh:135`
- `states:StartExecution` (pipeline and batch-task state machines): `run-bounded-pipeline.sh:500`; `run-batch-task.sh:159`
- `states:DescribeExecution` (their executions): `run-bounded-pipeline.sh:504`, `:510`; `run-batch-task.sh:180`, `:190`
- `s3:GetObject`: `run-bounded-pipeline.sh:487`, `:526`, `:527`
- `s3:ListBucket`: `run-bounded-pipeline.sh:492`, `:519`
- Removed this round: `ecs:RunTask`, `ecs:StopTask`, `iam:PassRole`.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/modules/batch-runner/main.tf
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/modules/batch-runner/tests/offline.tftest.hcl
- logs under /Users/ktran/Downloads/cs441/ScholarChain/target/p12-repair-03/:
  - tf-checks.log, shell-checks.log, trivy.log, run-all.log, tests/
  - hygiene.log, mock-plan-verbose.log, resource-counts.txt
  - mutation-scripts.log, mutation-terraform.log, init-*.log
  - the pre-change copy is in before/

FILES MODIFIED:
- scripts: plan.sh, deploy.sh, rollback.sh, run-batch-task.sh, cleanup.sh, lib/common.sh
- script tests: test/lib.sh, test/fakes/aws, test/fakes/sleep, test/test-plan.sh, test/test-deploy.sh, test/test-rollback.sh, test/test-run-batch-task.sh, test/test-cleanup.sh, test/test-common.sh, test/test-terraform-offline.sh
- Terraform: infra/terraform/README.md, envs/course/{main,variables,outputs}.tf, modules/embedding-worker/{main.tf,tests/offline.tftest.hcl}, modules/identity/{main.tf,tests/offline.tftest.hcl}, modules/observability/main.tf, modules/runtime/main.tf (comment only)

COMMANDS RUN (final gate, all exit 0):
- `terraform -chdir=infra/terraform fmt -check -recursive`
- `terraform validate` in a temp copy (init with -plugin-dir, -backend=false) of envs/course and modules batch-runner, identity, embedding-worker, runtime, observability
- `bash -n` and `shellcheck -x` on 31 script files
- `trivy config --exit-code 1 infra/terraform`
- `scripts/test/run-all.sh`
- `terraform test -verbose -var-file=course.tfvars` (envs/course, temp copy)
- the mutation runs, each with the expected failure (pasted below)

TEST RESULTS:
- `scripts/test/run-all.sh`, script test files failed: 0:
  - test-cleanup 17, test-common 54, test-deploy 52, test-plan 28, test-rollback 27, test-run-batch-task 27, test-smoke-test 35 checks;
  - test-terraform-offline 40 terraform test runs;
  - test-run-bounded-pipeline-workflow 29, test-run-bounded-pipeline 36, test-run-bounded-spark 58 checks;
  - test-timeout-cleanup PASS.
- Pre-change scripts against the new tests (`target/p12-repair-03/mutation-scripts.log`), each exit 1:
  - test-plan: "plan with .../debug_override.tf: expected a refusal, got exit 0"
  - test-deploy and test-rollback: fail on the identity-check assertions
  - test-run-batch-task: dry-run input mismatch
  - test-cleanup: "expected '4 resource(s)...'"
  - test-common: "refuse_terraform_identity: command not found"
- Single script mutants, each exit 1:
  - review-only refusal removed: "a plan.sh --review-only plan: expected a refusal, got exit 0"
  - ignored-input check made a no-op: plan, deploy and rollback refusals fail
  - identity check runs but never refuses: "execute with Terraform as ScholarChainReadOnly: expected a refusal, got exit 0" (deploy and rollback)
  - ECR login without the profile: "ECR login not under the profile"
  - rollback drops --var-file: "rollback plan args with --var-file"
  - maxSeconds forced to 7200: dry-run input mismatch
- Terraform single-change mutants (`mutation-terraform.log`), each terraform test exit 1:
  - cooldown back to 60: `one_message_with_a_starting_worker_stays_at_one` fails
  - SourceArn ArnEquals->ArnLike, and SourceArn value -> log group ARN: `log_policy_source_arn` fails
  - deadline choice goes back to waiting; RunTask as .sync; margin 60: `server_side_bound` fails
  - StopTask on "*": `sfn_role_least_privilege` fails
  - deployer gets ecs:StopTask back: `deployer_actions` fails
- `sbt check` not run: no application source changed, and the work order forbids sbt this round.

VALIDATION RESULTS:
- fmt -check exit=0.
- validate "Success! The configuration is valid." for all 6 directories.
- Provider lock file identical to the pre-change copy.
- bash -n 31 files, 0 errors; shellcheck 0.11.0 -x on 31 files, exit=0.
- trivy exit=0; every scanned file 0 findings, including modules/batch-runner/main.tf.
- Hygiene:
  - 12-digit numbers other than 111122223333: 0
  - occurrences of the documentation example 111122223333: 116
  - e-mail-like strings: 0
  - state or plan files: 0
  - .terraform dirs or lock files under modules: 0
  - gitignored override or auto.tfvars files under infra/terraform: 0
- Mock plan, run "defaults": "Plan: 2 to import, 240 to add, 0 to change, 0 to destroy". By type against REPAIR-02: aws_cloudwatch_log_group 8->9, aws_iam_role 13->14, aws_iam_role_policy 13->14, aws_sfn_state_machine 1->2. Nothing destroyed or replaced.

ASSUMPTIONS:
1. A new worker shows in LiveTaskCount within 240 s of the +1. If Experiment C measures longer, raise `embedding_start_cooldown_seconds` (the preconditions then require `embedding_scale_in_minutes` x 60 to be at least as large).
2. Step Functions JSONata supports `$millis()` (its Date/Time function library is documented as available; only `$eval` is excluded).
3. The record binding the task definition revision (not just the family) is a stricter reading of "task-definition family". A new image revision needs a new record.
4. The Step Functions transition price comes from the public pricing page, not the repo pricing record.

RISKS:
1. Guard blocks, verbatim. Each time I redid the edit with the Edit tool and did not script around the block:
   - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command references secret material: credentials" (a python edit of deploy.sh).
   - "BLOCKED by .claude/hooks/guard-dangerous.sh What: terraform apply/destroy (or wrapper or -auto-approve)", twice: an identity edit plus fmt, and a test-cleanup edit whose text contained those words.
   - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command references secret material: secret" (a README table edit).
   - Write tool: "infra-engineer may not write /private/tmp/.../scratchpad/gate.sh (outside its owned territory)". The gate ran as individual Bash commands instead.
2. Nothing offline checks the state machine's JSONata and ASL semantics. AWS validates them only when a human apply creates the state machine, so a definition error would fail that apply (README "Live checks").
3. A human StopExecution leaves the batch task running; the README documents the manual `aws ecs stop-task`. Single use of a record is enforced by the script; the deployment role could start an execution under another name.
4. The start-cooldown guarantee rests on assumption 1.
5. New cost: about $0.009 per batch-task hour, $0 idle.

MANUAL ACTION REQUIRED:
- Human review of this diff and of the next real bootstrap and full plans, made from a clean commit (expect about 240 to add).
- Apply by the human only.
- At the first apply, check live: the batch-task definition is accepted, one bounded run reaches its deadline and is stopped, and the start cooldown with one message gives one worker.
- Stage the pipeline inputs with your own credentials (README step 5).

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer round-4 review of P12-REPAIR-03, then the human gate: format, validate, plan, script syntax checks, security scan, human approval.
