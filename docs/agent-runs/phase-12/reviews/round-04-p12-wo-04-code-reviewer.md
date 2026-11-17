# P12-WO-04 round 4: code-reviewer report (saved by the orchestrator, verbatim)

**Verdict: REQUEST_CHANGES.** All of R3-01 to R3-09 are fixed in code, and the R1 and R2 findings stay closed. One new MAJOR finding blocks approval:

- **P12-R4-01:** `rollback.sh` now refuses every rollback. The new batch-runner state machine and its IAM policy embed the batch task-definition ARNs. A rollback plan changes `image_tag`, which replaces those task definitions and so updates both resources. `rollback.sh:138-149` refuses that.
- The offline rollback test uses a hand-made plan fixture that this configuration can no longer produce, so the test stays green while the script is broken.

Seven NITs follow. The full `sbt check` on the current tree has not finished yet (see "Could not verify").

## Round-3 findings

| # | Status | Evidence |
|---|---|---|
| R3-01 MINOR | **closed** | `common.sh:90-102` `require_no_ignored_tf_inputs` (`git ls-files --others --ignored --exclude-standard -- infra/terraform`; override, auto.tfvars and terraform.tfvars names). It runs before any Terraform or AWS call: `plan.sh:93-97` (before `require_caller_role` at `:112`), `deploy.sh:120`, `rollback.sh:95`. Tests go both ways. Mutants fail on the no-op (`target/p12-repair-03/mutation-scripts.log:18-23`). README `:217-228` is corrected. What remains is in R4-04 and R4-05 (NIT). |
| R3-02 MINOR | **closed in code; live check pending** | `embedding-worker/main.tf:51-58` (cooldown 300..3600), `:63-70` (240 s bound), `:395-412` (quoted cooldown rule), `:431-440` (two preconditions). The precondition arithmetic is sound: scale-in to 0 needs `scale_in_minutes` of empty queue, and that window can only start after a start. The test at `tests/offline.tftest.hcl:230-275` adds the model plus three expect_failures runs, and the 60 s mutant fails it (`mutation-terraform.log:2-10`). Its first assertion is arithmetically the same as precondition 1, so the real evidence is Experiment C. The claims in README `:148` and `main.tf:363-370` are corrected. |
| R3-03 MINOR | **closed as specified; superseded by P12-R4-01** | `rollback.sh:73,88-90,130` uses `resolve_local_var_file`. The test at `test-rollback.sh:80-93` builds its fixture e-mail with printf, and the mutant fails (`mutation-scripts.log:29-30`). The goal, a usable rollback, is still not met because of R4-01. |
| R3-04 MINOR | **closed in code; live checks pending** | `modules/batch-runner/main.tf` is checked in detail below. `run-batch-task.sh:127-143` binds the task-definition revision, command-sha256, attempt and minutes, and `:143` sets the single-use name. The deployer holds only StartExecution and DescribeExecution (`identity/main.tf:112-113`). Residuals go to the human (open items 2-3). |
| R3-05 NIT | **closed** | README `:68`, `:87`, `:180`; `observability/main.tf:3-5`; `runtime/main.tf:699-703`. |
| R3-06 NIT | **closed** | The deployer has no StopTask (`identity/tests/offline.tftest.hcl:55-62`). The state-machine role has StopTask and DescribeTasks only on `task/<cluster>/*` with `ecs:cluster` (`batch-runner/main.tf:264`), and the `"*"` mutant fails (`mutation-terraform.log:54-60`). |
| R3-07 NIT | **closed** | `test-run-batch-task.sh:93-131` covers the poll bound (22 describes, 21 sleeps) and INT/TERM (exit 130, nothing stopped). The push-under-profile mutant fails (`mutation-scripts.log:38-40`). Both SourceArn single-change mutants fail (`mutation-terraform.log:12-24`), and so does the mutant that removes only the review-only refusal (`mutation-scripts.log:15-17`). |
| R3-08 NIT | **closed** | README `:285-295` (step 5, own credentials, 14-day expiry) and `:371-374`. |
| R3-09 NIT | **closed** | `common.sh:116-125`, `deploy.sh:204-205` (after the dry-run exit, before any push), `rollback.sh:108-112` (before `tf_init`). Tests are at `test-rollback.sh:106-118`, and mutants fail (`mutation-scripts.log:24-27,33-37`). |
| R3-10 NIT (orchestrator) | **kept as recorded; recurs** | The orchestrator kept the old log as recorded. The new `verification/p12-repair-03/orchestrator-rerun-checks.log:33` repeats its label in the same way ("files with e-mail-like strings: 0 files with e-mail-like strings: 0"). Cosmetic. |

## Earlier findings where the repair touched code

- **R2-01:** stays closed and is narrower now. The deployer has 13 statements in 12 action groups (`identity/main.tf:90-130`), and none is RunTask, StopTask or PassRole. I checked each README `:331-342` line against the scripts and all match:
  - `deploy.sh:213,223,227,232,252,254,256,258,261`
  - `rollback.sh:122,168,169,171`
  - `run-batch-task.sh:159,180,190`
- **R2-02:** the never-lowers test is unchanged (`tests/offline.tftest.hcl:205-222`).
- **R2-03:** `plan.sh:86-91` and `deploy.sh:158-159` are intact.
- **R1-01, -04, -10, -12, -13** (`deploy.sh` `require_source_sha`, scale-down, protected deletes, full plan shown, `-lockfile=readonly`) and **R1-09** (cleanup ordering, out-of-state blockers): the logic is unchanged. `cleanup.sh:108-110` adds batch-task executions to the blocker list.
- **R1-17:** still needs human acceptance. **R1-06, R1-08 and R1-15:** still need their live checks.

## Batch-runner review (work order item d)

- **Deadline and stop:** the Deadline is set from `$millis()` after RunTask returns (`:147`). Every poll checks it (`:203`) and goes to an explicit StopTask with 5 attempts (`:207-215`). A DescribeTask error after its retries also goes to StopTask (`:195`). RunTask has no Retry, so a retry cannot start a second task.
- **Exit-code success rule:** STOPPED with `Containers[0].ExitCode = 0` (`:201`). That is correct here because every batch task definition has exactly one container (`runtime/main.tf:443-455`). A missing exit code becomes -1, which is a failure.
- **Execution backstop:** 7200 + 600 s. The longest path after the deadline is 470 s (`tests/offline.tftest.hcl:109-115`), and the margin-60 mutant fails the test.
- **Input validation:** the input must have exactly 4 keys. The family must be a key of Terraform's map, taskDefinition must equal Terraform's ARN, and the command is 1..64 strings of 1..1024 characters. maxSeconds must be a whole number from 60 to the bound (`:94-106`). If evaluation errors out, the execution fails before RunTask, so no task starts.
- **Fixed by Terraform:** the task definition, network, roles, CPU and memory. Overrides can change the container command only (`:142`), and the test at `:149-152` checks this.
- **State-machine role:** RunTask is limited to the batch families in this cluster. DescribeTasks and StopTask are limited to cluster tasks, and ListTasks to `*` with `ecs:cluster`. PassRole covers the 3 batch roles plus the execution role, passed to ecs-tasks only, and never the runtime role (`runtime/main.tf:704-706`). Log delivery is `*`, as the service requires. The trust policy has SourceAccount and SourceArn conditions. Least privilege holds.
- **What a human StopExecution leaves running:** the task. The same is true of an execution that times out on the backstop and of the StopTaskFailed path. This is documented at README `:100,373-374`, and the StopFailed cause names the task ARN.
- **StartedBy lookup after a RunTask error:** see R4-02 and R4-03.

## New findings, by severity

**P12-R4-01 MAJOR** (infra-engineer): `rollback.sh` refuses every rollback.
- **Where:**
  - `runtime/main.tf:345,422-456`: the batch task definitions use `${batch repo}:${var.image_tag}`.
  - `envs/course/main.tf:243-249`: those ARNs feed `module.batch_runner`.
  - `batch-runner/main.tf:78,83-88,100,306`: the ARN, revision included, is inside the state-machine definition and the `family_arns` policy resource.
  - `rollback.sh:138-149`: the plan filter.
- **Defect:**
  - `rollback.sh` plans `-var=image_tag=<target>`. That replaces the 3 batch task definitions, which is allowed.
  - Their new ARNs are unknown at plan time. So `module.batch_runner.aws_sfn_state_machine.batch` (definition) and `module.batch_runner.aws_iam_role_policy.sfn` (policy, through `replace(arn)`) both plan as `update`.
  - The filter allows only `aws_ecs_task_definition` and `aws_ecs_service`, so it rejects every rollback plan with "changes more than the task definitions and the service". No configuration or flag avoids this.
  - `test-rollback.sh:20-22` feeds a 2-entry fake plan, so the test passes.
- **Failure:** after a bad deploy, during an incident, `rollback.sh --execute --to-sha <good sha>` always stops before the apply. Rollback is a required Phase 12 script and the default incident path (`docs/agents.md`, Rollback), and it can't be used. This repair introduced the defect.
- **Fix:**
  - Allow `update` of exactly those two addresses, by address. Better still, build `family_arns` from known family names (`task-definition/${name_prefix}-${k}:*`) so the policy stays known, and allow only the state-machine update.
  - Add a rollback test whose plan fixture contains every change a real image-tag change produces: services, the 3 batch task definitions and the worker task definition replaced; the API and worker services updated; the state machine updated.
  - Ideally, derive that fixture from a `terraform test` file that runs `command = apply` on the mock provider, then a `plan` run with another `image_tag`, and asserts that only the allowed types or addresses change.

**P12-R4-02 NIT** (infra-engineer): the stop after a RunTask timeout depends on a single ListTasks read.
- **Where:** `batch-runner/main.tf:159-173`. Retry covers errors only. An empty `TaskArns` goes straight to `RunTaskFailed`.
- **Failure:** RunTask hits its 60 s TimeoutSeconds after ECS has already accepted the task. ListTasks is eventually consistent and returns nothing yet. The execution fails, and the task runs with no server bound.
- The comment "always stops its task" (`:111`) and the README claim (`:100`) say more than the code guarantees.
- **Fix:** on an empty result, loop (Wait about 15 s, ListTasks, up to N times) before `RunTaskFailed`, or correct the claim.

**P12-R4-03 NIT** (infra-engineer; live check): `StartedBy` and `Count` are passed to the optimized `arn:aws:states:::ecs:runTask` integration (`:138-140`).
- I could not check the integration's supported-parameter list (connect-ecs.html). If `StartedBy` is not passed through or is rejected, one of two things happens:
  - FindStartedTask never finds a task, and R4-02 applies on every RunTask error; or
  - every RunTask fails, which fails closed: no cost, but batch tasks can't be used.
- **Fix:** cite the supported parameters, or use `aws-sdk:ecs:runTask`. Add it to README "Live checks".

**P12-R4-04 NIT** (infra-engineer): `cleanup.sh` gets neither `require_no_ignored_tf_inputs` nor `refuse_terraform_identity`.
- It runs `plan -destroy` and `apply` (`:145-155,220-225`). A gitignored `*_override.tf` can change provider or lifecycle configuration for the destroy, and a read-only-role shell fails only partway through the destroy.
- The R3-01 and R3-09 scope was the three other scripts, so this is NIT.

**P12-R4-05 NIT** (infra-engineer): environment inputs are not refused.
- `TF_VAR_*` and `TF_CLI_ARGS`/`TF_CLI_ARGS_plan` change a plan made at a clean commit without any file. They reach variables that `course.tfvars` does not set, for example `max_workers`, `batch_max_task_minutes` and `embedding_start_cooldown_seconds`, or they can add `-var` or `-target`.
- The README `:217-218` principle ("the plan of no commit") applies here too.
- **Fix:** `plan.sh` and `rollback.sh` refuse when any `TF_VAR_` or `TF_CLI_ARGS` variable is set, or the README names this as a residual.

**P12-R4-06 NIT** (infra-engineer): stale text and a variable constraint.
- README `:278` and `:408` say `--var-file course.local.tfvars`. `resolve_local_var_file` resolves that from the working directory, so from the repository root it fails unless the file is there. Give the path, for example `infra/terraform/envs/course/course.local.tfvars`.
- `envs/course/variables.tf:259` still allows `embedding_scale_in_minutes` 1..60. The module precondition now needs at least `cooldown / 60` (5 by default), so values 1-4 fail only at plan. Align the validation or the description.

**P12-R4-07 NIT** (orchestrator, cosmetic):
- `run-status.md:153` says "deployer down to 12 statements". The policy has 13 statements in 12 action groups.
- The R3-10 duplicate label recurs at `verification/p12-repair-03/orchestrator-rerun-checks.log:33`.

## README Phase 12 gate (`work-orders/prompt.md:116-124`)

| Gate item | Status | Evidence |
|---|---|---|
| No unexplained destroy or replacement of stateful resources | met in code; real plan pending | The mock plan is 2 import, 240 add, 0 change, 0 destroy (+4: log group, role, policy, state machine). The real plan (234 add) predates REPAIR-02 and -03 |
| IAM scoped to actual resources and actions | met in code | Deployer: 13 statements, each used by a script line. State-machine role scoped as above. Residuals in open items 2-4 |
| Buckets and databases not public | met | No change |
| Default capacity bounded | met | API 1..3; worker 0..`max_workers` (start 0→1 only, by design); EMR 3 nodes / 60 min; 1 Neptune `db.t4g.medium`. Batch tasks are now bounded server side at 120 min or less each. Concurrency is not bounded (R1-17) |
| Secrets not in source or plan | met | No change. Batch-runner logging is ERROR level with no execution data |
| Human reviews and signs the plan | pending | No plan from a clean commit yet |
| Code reviewer approves | **not met** | P12-R4-01 |
| fmt, validate, bash -n, shellcheck, trivy | met | Orchestrator rerun log `:1-30`: all exit 0; 31 files; 12 test files, 40 terraform test runs, 0 failed |
| Script requirements (rollback.sh) | **not met** | R4-01 |

Decisions and items 13-32 that the repair touched:
- **Item 23:** met as kept literally (0→1 start, 1→2 only at the backlog alarm). The 240 s bound is an assumption that Experiment C must measure.
- **Item 26:** deviation (b) is recorded at README `:96`, and the deployer is narrower now.
- **Item 27 (rollback targets):** blocked by R4-01.
- **Item 14:** batch networks are fixed in Terraform (`envs/course/main.tf:17-21,243-249`).
- **Decisions 6 and 17** (one-off task definitions, pay per run): met. They now run through the state machine.
- All other start-prompt decisions (1-12), the other second-correction items, and the human decision P12-R2-01 (b): unchanged from round 3.

## Open items needing a human decision (consolidated, still open)

1. **R1-17:** accept that nothing bounds concurrent pipeline or batch-task executions (each batch task is time-bounded now), and that there is no EMR SecurityConfiguration.
2. **R3-04 residuals:**
   - The batch record binding (`command-sha256`, task-definition revision, the single-use execution name) is enforced by the script only. The deployment role can start any command of a batch family, under any name.
   - A human StopExecution, an execution backstop timeout, or a StopTaskFailed path leaves the task running; it must be stopped by hand with `aws ecs stop-task`.
   - A batch record is valid for one image revision only, so every deploy invalidates the records (owner assumption 3).
3. **Orchestrator choices to confirm or reverse:**
   - R3-02: item 23 kept literally, with a 300 s cooldown resting on an assumed 240 s live delay.
   - R3-04: a server-side bound through a new state machine, about +$0.009 per batch-task hour and $0 idle, a public price not in the pricing record.
4. **Item 26 deviation text** (README `:96`).
   - The round-3 residual, "a family can run under any of the 3 batch roles", is reduced. The state-machine role can pass the 3 batch roles, but the definition fixes each family's task definition and roles, and only Terraform changes it. Accept or reject.
5. **aws:SourceArn on the ECS-events log policy:** accept the live-check risk; if no events arrive, remove the condition.
6. **LiveTaskCount:** confirm at the first apply that the metric exists. It drives the dashboards and the start alarm.
7. **DLQ:** accept that its send side is IAM-only and that a redrive needs a policy change.
8. **name_suffix:** accept that it narrows the account ID to a few hundred candidates.
9. **CloudTrail:** check for other trails before setting `enable_management_trail`.
10. **Account limits:** the Paid Plan or an SCP change before the post-bootstrap plan and the apply.
11. **Item 31 actions:**
    - put the three secret values in place;
    - activate cost-allocation tags;
    - set up a deployer CLI profile with MFA;
    - stage the pipeline inputs with your own credentials, and again after the 14-day expiry.
12. **Plans:** after R4-01 is fixed, sign the bootstrap plan and then the full plan (about 240 add), each from a clean commit.
13. **Live checks at the first approved apply:**
    - AWS accepts the batch-runner JSONata definition (`$millis`, Choice-rule Assign);
    - the batch-runner's `StartedBy` is accepted (R4-03);
    - one bounded batch run reaches its deadline and is stopped;
    - one message starts exactly one worker;
    - the VPC origin and its prefix-list rule work;
    - target-tracking scale-in comes after about 15 data points;
    - the open R1 live checks: the EMR delete scope (R1-06) and R1-08 and R1-15.

## Could not verify

- **Full `sbt check` on the current tree:** `target/p12-wo-03d/sbt-check.log` has 1550 lines and ends in spark specs, with no result line yet. It started at 2026-11-17T05:22:03Z (`start.txt`), after the owner's last mutation runs (report directories stamped about 05:15-05:16Z). `tree-at-start.txt` lists only directories. REPAIR-03 changed no Scala file. The last complete run was P12-WO-03c: 4,105 tests, 0 failed.
- **AWS docs:** the aws-docs tool is not available to me. So I could not check:
  - `$millis()` and Choice-rule `Assign` in Step Functions JSONata;
  - the `StartedBy`/`Count` parameters of the optimized `ecs:runTask` integration;
  - the casing of the response fields (`Tasks[0].TaskArn`, `Containers[0].ExitCode`);
  - ListTasks consistency right after RunTask;
  - the quoted cooldown rule;
  - LiveTaskCount.
- **The real-plan effect in R4-01:** found by reading the code, not by running a plan.
- **Untracked-file hygiene:** my allowlist can't grep. I read every new or changed file in this repair and found only the documentation account 111122223333 and no e-mail address. `test-rollback.sh:82` builds its address at run time.
- **Owner mutation runs:** I read the logs; I did not rerun them.

---
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P12-WO-04 round 4. Read-only re-review of the Phase 12 working tree after P12-REPAIR-03: close or reopen R3-01..10; confirm R1 and R2 stay closed where touched; re-check the README gate and the human decisions; review the batch-runner state machine, run-batch-task.sh, the ignored-input and identity checks, the worker cooldown, the deployer action list and cleanup.sh; check hygiene and ownership; give a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git -C /Users/ktran/Downloads/cs441/ScholarChain status --porcelain --untracked-files=all`: blocked by the guard (verbatim under RISKS)
- `git status --porcelain --untracked-files=all`: exit 0
- `git diff .gitignore`: exit 0
- `ls target/p12-repair-03 target/p12-wo-03d`: exit 0
- `tail -n 30 target/p12-wo-03d/sbt-check.log`: blocked by the guard (verbatim under RISKS); read with the Read tool instead
- Read tool:
  - review, routing and report files: round-3 review, `repair-round-03.md`, the REPAIR-03 owner report, `run-status.md`, the `prompt.md` gate, the orchestrator rerun log;
  - Terraform: `batch-runner` `main.tf` and its test; `identity` `main.tf` and its test; `embedding-worker` `main.tf` (parts) and its test (parts); `runtime` `main.tf` (parts); `envs/course` `main.tf`, `variables.tf` (parts) and `outputs.tf`; `observability` header; `infra/terraform/README.md` `:50-410`;
  - scripts: `common.sh`, `plan.sh`, `deploy.sh`, `rollback.sh`, `cleanup.sh`, `run-batch-task.sh`, `test-run-batch-task.sh`, `test-rollback.sh`;
  - evidence: mutation logs, and the sbt-check log, `start.txt` and `tree-at-start.txt` from `target/p12-wo-03d/`
TEST RESULTS: not run (outside the reviewer allowlist). Orchestrator evidence: `run-all.sh` 12 test files, 0 failed, including 40 offline terraform test runs. The full `sbt check` on the current tree is incomplete (1550 lines, no result line).
VALIDATION RESULTS:
- From the orchestrator rerun log, all exit 0: fmt -check, init `-lockfile=readonly`, validate, `bash -n` and `shellcheck -x` on 31 files, trivy `--exit-code 1`.
- Hygiene from the same log: 0 twelve-digit numbers other than the doc example, 0 e-mail files, 0 state or plan files, 0 ignored override files.
- I checked the deployer action list against the script lines: all match.
- I traced rollback plan contents by hand: the filter rejects the batch-runner updates (R4-01).
ASSUMPTIONS:
1. Files under `docs/agent-runs/phase-12/` and `target/` are faithful copies.
2. Terraform marks a replaced resource's ARN as unknown at plan time, so the resources that depend on it plan as `update`. This is from my knowledge, not from a plan I ran.
3. Step Functions and ECS behaviour cited in R4-02 and R4-03 comes from my knowledge, not from docs fetched this session.
4. The human's choice of option (b) governs item 26, and the orchestrator's recorded R3-02 and R3-04 choices stand until the human reverses them.
RISKS:
- Guard blocks, verbatim, not worked around:
  - "What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --porcelain --untracked-files=all". I reran it as plain `git status`.
  - "What: command not on the code-reviewer read-only allowlist: tail -n 30 /Users/ktran/Downloads/cs441/ScholarChain/target/p12-wo-03d/sbt-check.log". I used the Read tool instead.
- R4-01: rollback is unusable in every configuration while its offline test passes.
- The deployed service still cannot authenticate (SecretsManagerTokenSource stub).
MANUAL ACTION REQUIRED: decide open items 1-13 above. After R4-01 is repaired and re-reviewed, make the bootstrap plan and then the full plan from clean commits, sign them, and apply under your own credentials.
BLOCKED-ON OWNER: infra-engineer: fix P12-R4-01 (MAJOR: the rollback filter, or a known `family_arns` plus an allowed state-machine update by address, and a realistic rollback plan test); P12-R4-02 to -06 are NITs. Orchestrator: P12-R4-07 (cosmetic).
BLOCKED-ON EVIDENCE: a complete `sbt check` on the current tree (`target/p12-wo-03d`); live checks at the first approved apply (open item 13).
NEXT GATE: P12 repair round 4 (infra-engineer) for R4-01, then a code-reviewer round-5 re-review with the completed `sbt check`, then the human signs the bootstrap plan and then the full plan, each from a clean commit, before any apply.
