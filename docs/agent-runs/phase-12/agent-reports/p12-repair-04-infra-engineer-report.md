# P12-REPAIR-04 infra-engineer report (saved by the orchestrator, verbatim)

STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P12-REPAIR-04: fix P12-R4-01 (MAJOR: rollback.sh refused every rollback) and the NITs R4-02..06. That includes a realistic mock-provider apply-then-plan test of an image_tag change, a test-rollback.sh fixture with the same change set, and proof that the new rollback test fails on the pre-change code. Logs and the pre-change copy are under target/p12-repair-04/.

All six findings are fixed (R4-01 to R4-06). The gate is green: run-all 12 files, 0 failed (46 terraform test runs). The mock plan is unchanged at 2 to import, 240 to add, 0 to change, 0 to destroy; no new resources were added this round.

Rollback now works offline against a plan this configuration really produces. The plan comes from a mock apply, so the real-AWS behaviour is still a live check at the first approved apply.

Findings (file:line):

- **P12-R4-01 (MAJOR) fixed.**
  - **Policy:** the batch-runner RunTask policy now uses family ARNs `task-definition/<family>:*` (`modules/batch-runner/main.tf:96`). It is built from a new `family` field (`:61`). The root passes it (`envs/course/main.tf:244`) from the new output `batch_task_family_names` (`runtime/main.tf:699`). Family names are known at plan time, so an image_tag change no longer touches the IAM policy.
  - **Precondition:** each ARN must carry a revision and belong to its own family (`main.tf:~347`).
  - **Filter:** `rollback.sh` now allows changes by address (`:63-71`, filter `:160-190`):
    - the 5 image task definitions replaced or updated;
    - the API and worker services updated;
    - `module.batch_runner.aws_sfn_state_machine.batch` updated, with only `definition` changing (`only_definition_changes`, `:167`).

    Everything else is refused.
  - **Realistic test:** new `envs/course/tests/image_tag_change.tftest.hcl`.
    - Run 1 applies tag A to the mock provider. Run 2 plans tag B with `plan_options.replace` on the 5 task definitions, because a mock provider cannot know that the real provider replaces a task definition whose container definitions change.
    - It asserts that the policy's RunTask resources are the 3 family ARNs.
    - `scripts/test/test-terraform-offline.sh` reads run 2's plan from `terraform test -json -verbose` and normalizes it (`scripts/test/normalize-plan-changes.jq`; the output is deterministic, checked twice). It fails unless the result equals the committed fixture `scripts/test/fixtures/rollback-image-tag-plan.json`.
    - `test-rollback.sh` feeds that same fixture to rollback.sh, plus 7 single-change refusals (ALB, IAM policy update, state-machine role change, state machine replaced, task definition at another address, service replaced, task definition deleted).
  - **Before/after:**
    - Pre-change plan (`target/p12-repair-04/pre-change-image-tag-plan.log`): "Plan: 5 to add, 4 to change, 5 to destroy", including `module.batch_runner.aws_iam_role_policy.sfn will be updated in-place` and the state-machine update.
    - Current plan: "Plan: 5 to add, 3 to change, 5 to destroy". The 8 changes are:
      - update `module.batch_runner.aws_sfn_state_machine.batch`
      - update `module.embedding_worker.aws_ecs_service.worker`
      - delete,create `module.embedding_worker.aws_ecs_task_definition.worker`
      - update `module.runtime.aws_ecs_service.services`
      - delete,create `module.runtime.aws_ecs_task_definition.batch["embedding"]`, `["entity-resolution"]`, `["loader"]`
      - delete,create `module.runtime.aws_ecs_task_definition.services`
  - **Pre-change code fails the new tests:**
    - `test-rollback.sh` against the pre-change scripts: "FAIL: rollback dry run: expected exit 0, got 1", with "::fail:: the rollback plan changes more than the task definitions and the service (listed above); refusing".
    - The pre-change infra's normalized plan differs from the fixture by "> update module.batch_runner.aws_iam_role_policy.sfn", so test-terraform-offline.sh fails there.
  - README updated at `:278-292` and `:170-175`.
- **P12-R4-02 (NIT) fixed.**
  - After a RunTask error or timeout, the state machine looks the task up by StartedBy with ListTasks up to 4 times, 15 s apart (`main.tf:88`, states `:176-202`). A ListTasks error also counts as one lookup.
  - The claim is corrected: the comment now reads "stops every task whose ARN it knows". `main.tf:14-18` and README `:100` state the remaining case.
  - The RunTaskFailed cause names the execution, and README human action 8 (`:390-392`) says to run `list-tasks --started-by`.
  - Test: `batch-runner/tests/offline.tftest.hcl` run "lookup_after_run_task_error", which also checks that RunTask has no Retry.
- **P12-R4-03 (NIT) fixed.**
  - The optimized integration's page (connect-ecs.html) lists no parameter set, so I switched to `arn:aws:states:::aws-sdk:ecs:runTask` (`main.tf:151`). Cited at `main.tf:19-25`:
    - the SDK integration takes the API's parameters in PascalCase (https://docs.aws.amazon.com/step-functions/latest/dg/supported-services-awssdk.html);
    - RunTask has count and startedBy (https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_RunTask.html).
  - IAM is unchanged.
  - Added to README "Live checks" (`:170-175`).
- **P12-R4-04 (NIT) fixed.** `cleanup.sh:85-90` now runs three checks before any Terraform call:
  - `require_no_tf_env` and `require_no_ignored_tf_inputs`, in both modes;
  - `refuse_terraform_identity`, with `--execute` only.

  Tests in test-cleanup.sh: both modes, plus ScholarChainReadOnly and the deployment role refused with only the sts call made.
- **P12-R4-05 (NIT) fixed.**
  - New `require_no_tf_env` (`common.sh:107`) refuses any exported `TF_VAR_*`, `TF_CLI_ARGS` or `TF_CLI_ARGS_<cmd>` and prints names only.
  - Called at `plan.sh:96` (every mode), `deploy.sh:122`, `rollback.sh:112` and `cleanup.sh:85`.
  - Tests in test-common (7 cases, including "value never printed"), test-plan, test-deploy, test-rollback and test-cleanup.
- **P12-R4-06 (NIT) fixed.**
  - The README now gives `--var-file infra/terraform/envs/course/course.local.tfvars` from the repository root (`:280`, `:426-429`).
  - `embedding_scale_in_minutes` validation (`envs/course/variables.tf:254`) now requires a whole number, at most 60, and at least `embedding_start_cooldown_seconds / 60`.
  - Tests: runs "scale_in_window_below_start_cooldown_refused" and "longer_start_cooldown_needs_a_longer_scale_in_window" (`envs/course/tests/offline.tftest.hcl:157`, `:165`).

The README deployment-role table line citations were updated for the shifted lines (deploy.sh 215, 225, 229, 234, 254, 256, 258, 260, 263; rollback.sh 139, 202, 203, 205). The deployer action set is unchanged.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/envs/course/tests/image_tag_change.tftest.hcl
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/normalize-plan-changes.jq
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/fixtures/rollback-image-tag-plan.json
- logs under /Users/ktran/Downloads/cs441/ScholarChain/target/p12-repair-04/: tf-checks.log, shell-checks.log, trivy.log, run-all.log, tests/, hygiene.log, mock-plan-verbose.log, resource-counts.txt, pre-change-image-tag-plan.log, mutation-scripts.log, mutation-terraform.log; the pre-change copy is in before/

FILES MODIFIED:
- scripts: rollback.sh, plan.sh, deploy.sh, cleanup.sh, lib/common.sh
- script tests: test/test-rollback.sh, test/test-cleanup.sh, test/test-common.sh, test/test-plan.sh, test/test-deploy.sh, test/test-terraform-offline.sh
- Terraform: infra/terraform/README.md, envs/course/{main.tf,variables.tf,tests/offline.tftest.hcl}, modules/batch-runner/{main.tf,tests/offline.tftest.hcl}, modules/runtime/main.tf

COMMANDS RUN (final gate):
- `terraform fmt -check -recursive`: exit 0.
- `terraform init -lockfile=readonly` (envs/course, temp copy with the committed lock file, -plugin-dir, -backend=false): exit 0, "Reusing previous version of hashicorp/aws from the dependency lock file", lock file unchanged.
- `terraform validate` on envs/course and 5 modules: all "Success! The configuration is valid.", exit 0.
- `bash -n` on 31 files: 0 errors.
- `shellcheck -x` (0.11.0) on 31 files: exit 0. The first run flagged SC2001 at common.sh:111; I fixed it and reran.
- `trivy config --exit-code 1 infra/terraform`: exit 0; batch-runner and envs/course clean.
- `scripts/test/run-all.sh`: exit 0.
- Mock-plan count, mutation runs and hygiene counts: below.

TEST RESULTS (`scripts/test/run-all.sh`, script test files failed: 0):
- test-cleanup 25 checks
- test-common 61 checks
- test-deploy 54 checks
- test-plan 31 checks
- test-rollback 36 checks
- test-run-batch-task 27 checks
- test-smoke-test 35 checks
- test-terraform-offline 46 terraform test runs (mock provider: plans, plus one apply to the mock provider in image_tag_change), including "envs/course: image_tag change plans exactly the 8 changes of the rollback fixture"
- test-run-bounded-pipeline-workflow 29 checks
- test-run-bounded-pipeline 36 checks
- test-run-bounded-spark 58 checks
- test-timeout-cleanup PASS

`sbt check` was not run: no application source changed, and the work order forbids sbt this round.

Mutation evidence:
- Script copies against the current tests (`target/p12-repair-04/mutation-scripts.log`), each exit 1:
  - pre-change rollback.sh: the dry run on the real plan is refused;
  - pre-change cleanup.sh, plan.sh and deploy.sh: "TF_VAR_ set ... expected a refusal";
  - pre-change common.sh: "require_no_tf_env: command not found";
  - rollback.sh without the state-machine allowance: the dry run is refused;
  - rollback.sh allowing any state-machine update: "state machine update that also changes its role: expected a refusal";
  - rollback.sh allowing a task definition at any address: "a task definition at another address: expected a refusal";
  - require_no_tf_env made a no-op: plan, deploy, rollback, cleanup and common each fail;
  - cleanup.sh without the identity check: "cleanup --execute as ScholarChainReadOnly: expected a refusal";
  - cleanup.sh without the ignored-input check: the list-mode override refusal fails.
- Terraform mutants (`mutation-terraform.log`), each terraform test exit 1:
  - family_arns back to revision ARNs: "rollback_plan_to_revision_b ... fail";
  - 1 lookup, or a ListTasks error failing at once: "lookup_after_run_task_error ... fail";
  - back to the optimized ecs:runTask: "server_side_bound ... fail";
  - scale-in validation back to 1..60: "scale_in_window_below_start_cooldown_refused ... fail".

VALIDATION RESULTS:
- Mock plan (run "defaults"): "Plan: 2 to import, 240 to add, 0 to change, 0 to destroy". Resource types are identical to REPAIR-03 (`diff` of resource-counts.txt: none).
- Image-tag change plan: "Plan: 5 to add, 3 to change, 5 to destroy", the 8 changes listed above. The 5 destroys are the 5 task-definition replacements.
- Hygiene:
  - 12-digit numbers other than 111122223333: 0. The first run found 1: the 12 zeros at the end of a mock scaling-policy UUID in my new test, which I changed to "mock-policy-id".
  - occurrences of 111122223333: 137
  - e-mail-like strings: 0
  - state or plan files: 0
  - .terraform dirs or lock files under modules: 0
  - gitignored override or auto.tfvars files: 0
  - TF_VAR_*/TF_CLI_ARGS* in the shell: 0

ASSUMPTIONS:
1. The real provider replaces an aws_ecs_task_definition whose container definitions change (task-definition revisions are immutable). The test reproduces that with `plan_options.replace` on exactly the 5 image task definitions; the mock provider alone shows in-place updates.
2. Normalizing values to "same", "before" or "after" keeps every equality the rollback filter checks. Mock values are random, so the raw values cannot be committed.
3. The SDK RunTask response uses `Tasks[0].TaskArn` (PascalCase, as with the other aws-sdk states). This is a live check.

RISKS:
1. Guard blocks, verbatim. Each time I redid the edit with the Edit tool and did not script around the block:
   - "BLOCKED by .claude/hooks/guard-dangerous.sh What: terraform apply/destroy (or wrapper or -auto-approve)" (a python edit of test-rollback.sh whose text contained "terraform apply").
2. Claude Code safety check, verbatim: "This command passes a shell -c script that runs rm, and Claude Code could not check the script for dangerous removals." The command was not run. The removal (`rm -rf target/p12-repair-04/tests` before a rerun) was unnecessary; run-all overwrites its logs. Nothing for you to delete.
3. Evidence-log note: in mutation-terraform.log, the printed "diff exit=0" is the status of `sed`, not `diff`. A note appended to the log says so; the diff output above it shows the difference.
4. Still live-only:
   - AWS acceptance of the JSONata definition and of the `aws-sdk:ecs:runTask` parameters;
   - ListTasks by StartedBy finding the task;
   - the first real rollback plan matching the 8-change fixture (README "Live checks").
5. If ECS accepts a task but none of the 4 lookups sees it, that task runs without the server bound. This is documented, and README action 8 covers it.

MANUAL ACTION REQUIRED:
- Review this diff.
- Make the bootstrap plan and then the full plan from clean commits, sign them, and apply under your own credentials.
- At the first apply, do the live checks above, including that a real rollback plan shows only the 8 fixture changes.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer round-5 re-review of P12-REPAIR-04 (with the completed `sbt check`), then the human gate: format, validate, plan, script syntax checks, security scan, human approval.
