# P12-WO-04 round 3: code-reviewer report (saved by the orchestrator, verbatim)

**Verdict: REQUEST_CHANGES.** There is no MAJOR finding. All eight round-2 findings are closed in code, and the P12-R2-01 repair does what the human chose in option (b). Four new MINOR findings stop me from approving:
- **R3-01:** gitignored Terraform override files get past the new dirty-tree check.
- **R3-02:** the worker start policy goes past 1 worker before the backlog threshold.
- **R3-03:** `rollback.sh` can't be used once budget e-mails are configured the documented way.
- **R3-04:** one-off batch tasks have no server-side time bound.

Each fix is small. Separately, the full `sbt check` on the current tree is not finished (see "Could not verify").

## Round-2 findings

| # | Status | Evidence |
|---|---|---|
| R2-01 MAJOR | **closed** (human decision (b)) | `identity/main.tf:89-144`: the policy is now jsonencode, with 15 statements. RegisterTaskDefinition, DeregisterTaskDefinition, UpdateService, TagResource and runtime-role PassRole are gone. PassRole covers only the execution role plus the 3 batch roles, passed to ecs-tasks (`runtime/main.tf:703-705`). RunTask is limited to `task-definition/<batch family>:*` in this cluster. I checked every script line in `infra/terraform/README.md:296-310` against the scripts: deploy.sh:205,215,219,224,244,246,248,250,253; rollback.sh:102,147,148,150; run-batch-task.sh:132,141,152,160,162; smoke-test.sh:135; run-bounded-pipeline.sh:487,492,500,504,510,519,526,527. All match. `identity/tests/offline.tftest.hcl:40-119` asserts the exact action set and the forbidden actions; the RegisterTaskDefinition mutation makes it fail (`target/p12-repair-02/mutation.log:11-13`). The deviation is recorded at `README.md:95`, and the run-status row "Human decision P12-R2-01" exists |
| R2-02 MINOR | **closed** for "never lowers" | `embedding-worker/main.tf:372-427`: start is ChangeInCapacity +1, backlog is ExactCapacity `max_workers`, and only the empty-queue alarm (`:483-518`, visible + in flight) lowers capacity. Test `busy_queue_never_lowers_capacity` (`tests/offline.tftest.hcl:205-222`); mutations 1 and 2 make it fail. New defect in the start policy: R3-02 |
| R2-03 MINOR | **closed for tracked and untracked files**; residual R3-01 | `plan.sh:83-88` (refuses a dirty tree before any call), `:125`; `variables.tf:310-314`; `deploy.sh:155-156`; tests at `test-plan.sh:59-76` and `test-deploy.sh:166-175`. rollback.sh and cleanup.sh make their own plans and take no plan file, so that is justified |
| R2-04 NIT | **closed in code** | `observability/main.tf:76-86`: `$or`, deployment events matched on the `resources` prefix `…:service/<cluster>/`. Test `ecs_events_pattern`. Task-count widgets use `AWS/ECS LiveTaskCount` (`:157-160`, `:265-273`). I could not check that this metric exists (see "Could not verify") |
| R2-05 NIT | **closed** | Queue policies are jsonencode (`embedding-worker/main.tf:107-153`), and test `queue_policies` checks the real statements (`:111-146`). The DLQ has the consume split; keeping its send side IAM-only is justified (`README.md:97`) |
| R2-06 NIT | **closed** | `README.md:34-45`; `envs/course/main.tf:8-14` |
| R2-07 NIT | **closed in code; live check pending** | `observability/main.tf:97-110` (`aws:SourceArn`); `smoke-test.sh:130-142` (`set +x`); the mutation makes the test fail (`mutation-scripts.log:1-2`) |
| R2-08 NIT (orchestrator) | **closed** | `plan.redacted.log:7` and `:95` keep the public ELB account 127311923021; `:3394` shows `<role-unique-id>`; the note is at `summary.txt:10`; the hygiene counts are labelled (cosmetic duplicate in R3-10) |

## Round-1 findings

All stay closed. R1-07 is closed through R2-01. R1-01/04/09/10/12/13 logic is unchanged in deploy.sh, common.sh and cleanup.sh (I re-read them). Two still wait on other things:
- R1-17 still needs the human to accept it.
- R1-06, R1-08 and R1-15 still need their live checks.

## New findings, by severity

**P12-R3-01 MINOR** (infra-engineer): a "clean" tree can still give a plan of uncommitted configuration.
- **Where:** `.gitignore` (P12-WO-01) ignores `override.tf`, `*_override.tf`, `override.tf.json` and `*.auto.tfvars`. `plan.sh:84` and `common.sh:76` (`require_clean_tree`, used by `deploy.sh:117` and `rollback.sh:81`) use `git status --porcelain --untracked-files=normal`, which never lists ignored files.
- **Defect:** Terraform automatically loads `*_override.tf` in the root and in every module directory, and `*.auto.tfvars` in the root. So an ignored local file changes the plan while plan.sh reports `tree clean`, and deploy.sh accepts the plan. This is the R2-03 problem again by another path, and the README claim at `:211-212` ("a plan of uncommitted files is the plan of no commit") isn't fully true. An override file appears nowhere in `.variables`.
- **Failure:** a leftover `infra/terraform/modules/runtime/debug_override.tf` drops an IAM condition. plan.sh at commit C prints `tree clean`, the human signs git-sha C, and deploy.sh applies infrastructure that no commit contains.
- **Fix:** plan.sh, deploy.sh and rollback.sh refuse when `git ls-files --others --ignored --exclude-standard -- infra/terraform` lists any `*override.tf*` or `*.auto.tfvars*` file. Add tests both ways.

**P12-R3-02 MINOR** (infra-engineer): the start policy adds workers until one is live, not just one.
- **Where:** `embedding-worker/main.tf:379-388` (cooldown 60), `:429-464`; claims at `:363-366` ("the worst case is one extra worker") and `README.md:146` ("a misfire can only add one worker").
- **Defect:**
  - The start alarm stays in ALARM until `LiveTaskCount` reports at least 1.
  - A Fargate JVM task needs about 1-2 minutes to reach RUNNING, and the metric arrives about 1 minute late.
  - Once the 60 s cooldown ends, each re-invocation adds +1.
  - So any backlog, even a single message, takes the service to `max_workers` (2 by default, 3 if raised).
  - If LiveTaskCount doesn't exist, the result is the same (`FILL(live,0)` stays 0).
- **Failure:** item 23 asks for 1→2 at the backlog threshold. Experiment C would show 0→1→2 with 1 message, so the scaling evidence is wrong. Capacity never drops below what is needed and stays capped, so the cost bound holds.
- **Fix:**
  - Set the start cooldown above task start time plus metric delay (for example 300 s). During a scale-out cooldown, Application Auto Scaling counts the capacity already added, as far as I know (not checked live).
  - Correct the two claims.
  - Add a test.

**P12-R3-03 MINOR** (infra-engineer): `rollback.sh` refuses every rollback once budget e-mails are configured.
- **Where:** `rollback.sh:107-111` takes no `--var-file`; the filter is at `:117-128`.
- **Defect:** `README.md:365-366` says to put `budget_alert_emails` in `course.local.tfvars` and pass `--var-file` to plan.sh. A rollback plan without that file plans:
  - deletes of `aws_sns_topic_subscription.email` (`foundation/main.tf:79-84`);
  - updates of both `aws_budgets_budget` resources (`:117`).

  The filter rejects these, as it should.
- **Failure:** during an incident, `rollback.sh --execute` stops with "changes more than the task definitions and the service". The documented setup makes rollback impossible.
- **Fix:** accept `--var-file *.local.tfvars` exactly as plan.sh does. Add a test with a local tfvars file.

**P12-R3-04 MINOR** (infra-engineer; or the human accepts it as a residual): one-off batch tasks are bounded only by the client.
- **Where:** `run-batch-task.sh:148-158`; record checks at `:109-121`.
- **Defect:**
  - The `--max-minutes` bound and the stop on failure live only in the polling shell (EXIT/INT/TERM trap).
  - If the laptop sleeps or the process is killed with SIGKILL, the Fargate task keeps running, and nothing on the server side stops it. The pipeline, by contrast, has server-side bounds.
  - The record binds the family and the minutes. It does not bind the command, the task-definition revision or a git SHA, and it can be reused any number of times.
- **Failure:** an entity-resolution task that loops on Anthropic calls runs on after the laptop closes, outside the $25 cap. A record approved for one loader command also allows any other loader command, including ones that write Neptune or `curated/embeddings/`.
- **Fix:** either
  - add a server-side bound, for example wrap the command in `timeout` when the image has it, or run the task through a Step Functions `ecs:runTask.sync` state with `TimeoutSeconds`, plus a `command-sha256:` record key; or
  - document it in `README.md` deviations next to R1-17 for the human to accept.

**P12-R3-05 NIT** (infra-engineer): stale text.
- `README.md:67` still lists "ECS task-definition register/describe/deregister" among the `"*"` resources.
- `README.md:86` says task counts come "from ECS events and ALB HealthyHostCount instead", which contradicts `:148`.
- `README.md:175` says "3 new alarms (one metric-math…)"; there are now 4, two of them metric math.
- `observability/main.tf:3-4` says "plus three in modules/embedding-worker"; there are four.

**P12-R3-06 NIT** (infra-engineer): `identity/main.tf:110`. `ecs:StopTask` (`*` plus the cluster condition) lets the deployer stop API and worker tasks too, not only the tasks it started. Narrow it if a condition key allows that, or document it as a residual.

**P12-R3-07 NIT** (infra-engineer): test gaps.
- The time-bound path in `run-batch-task.sh:156` is untested; the test uses a describe-tasks failure instead (`test-run-batch-task.sh:62-73`). INT/TERM is untested too.
- `test-deploy.sh:143-162` runs `--deployer-profile` without `--push-image`, so `awsd ecr get-login-password` under the profile is never exercised.
- Mutation 4 changed two things at once, and the `log_policy_source_arn` run was skipped (`mutation.log:14-16`). So the SourceArn assertion was never shown to fail on its own.
- The pre-change deploy test failed on `--deployer-profile` first, so it doesn't prove the review-only refusal either.

**P12-R3-08 NIT** (infra-engineer): staging the workflow inputs is undocumented under option (b).
- `run-bounded-pipeline.sh:486-489` requires the jars, bootstrap script and DTD under `bounded-run/course/inputs/`. No script uploads them, and the deployer no longer has `s3:PutObject`.
- README step 5 (`:267-268`) should say the human uploads them with their own credentials.
- Those inputs also fall under the 14-day `bounded-run/` expiry.

**P12-R3-09 NIT** (infra-engineer): deploy.sh and rollback.sh never check the identity Terraform runs under.
- The `README.md:221-223` recipe exports the read-only role into the shell. If deploy.sh then runs in that same shell, it pushes the image under the deployer and then fails at apply with AccessDenied.
- Fix: refuse `ScholarChainReadOnly` and the deployer as the Terraform identity before the push (`require_caller_role`, negated).

**P12-R3-10 NIT** (orchestrator, cosmetic): `verification/p12-repair-02/orchestrator-rerun-checks.log:30` prints its label twice.

## README Phase 12 gate (`work-orders/prompt.md:116-124`)

| Gate item | Status | Evidence |
|---|---|---|
| No unexplained destroy or replacement of stateful resources | met for the 2026-11-17 plan | 234 create, 2 no-op imports, 0 delete. That plan predates REPAIR-02, so the bootstrap and full plans need their own review |
| IAM scoped to actual resources and actions | met in code | R2-01 closed. Residuals: PassRole across the 3 batch roles; StopTask cluster-wide (R3-06). The new deployer policy has not appeared in a real plan yet |
| Buckets and databases not public | met | No change since round 2 |
| Default capacity bounded | met | API 1..3, worker 0..`max_workers` (this cap also bounds R3-02), EMR 3 nodes / 60 min, 1 Neptune `db.t4g.medium`. Batch-task duration is client-side only (R3-04) |
| Secrets not in source or plan | met | Metadata-only secrets; the token never appears in tests, including under `bash -x` |
| Human reviews and signs the plan | pending | No plan from a clean commit exists yet; R3-01 affects what "clean" means |
| Code reviewer approves | **not met** | This review (R3-01 to R3-04) |
| fmt, validate, bash -n, shellcheck, trivy | met | `p12-repair-02/orchestrator-rerun-checks.log`: all exit 0 on 31 files; `run-all.sh` 12 files with 0 failed, including 31 terraform test runs |

## Items 13-32 (only what the repair touched; the rest are as in round 2)

| # | Status | Note |
|---|---|---|
| 20 | met | SQS widgets plus LiveTaskCount widgets; the metric is unverified |
| 21 | met | `smoke-test.sh:130-149`: `set +x`, mode-600 header file, `--header @file`, redaction |
| 23 | **partly met** | Never-lowers, queue-policy tests and DLQ split: met. 1→2 only at the backlog threshold: not met (R3-02) |
| 24 | met | LiveTaskCount plus the corrected event pattern (live check pending) |
| 26 | met as decided by the human | Deviation (b) recorded at `README.md:95,277-314` and in run-status. The deployment role covers only the non-Terraform steps of deploy.sh and rollback.sh |
| 29 | met | Unchanged |
| 13-19, 22, 25, 27, 28, 30-32 | unchanged from round 2 | met; item 32 not triggered |

## Open items needing a human decision

1. **R1-17:** accept the residual: no bound on concurrent pipeline executions or one-off tasks, and no EMR SecurityConfiguration.
2. **Item 26 / R2-01 residual:** accept that a batch family can run under any of the 3 batch roles (never the runtime role), and the deviation text in `README.md:95`.
3. **R3-04:** require a server-side bound for batch tasks and a command binding in the batch record, or accept a client-side-only bound.
4. **R3-02:** keep item 23's 1→2-at-backlog strictly (lengthen the cooldown), or accept that the start goes to `max_workers`.
5. **R3-06:** accept or narrow the deployer's cluster-wide StopTask.
6. **aws:SourceArn on the ECS-events log policy:** accept the live-check risk; if no events arrive, remove the condition.
7. **LiveTaskCount:** check at the first apply that the metric exists. If it doesn't, the dashboards show nothing and the start alarm can't see live workers.
8. **DLQ:** accept send IAM-only, and that a DLQ redrive (message move) needs a policy change.
9. **name_suffix:** accept that it narrows the account ID to a few hundred candidates.
10. **CloudTrail:** check for other trails before setting `enable_management_trail`.
11. **Account limits:** Paid Plan or an SCP change before the post-bootstrap plan and the apply.
12. **Item 31 actions:** put the three secret values in place, activate cost-allocation tags, configure a deployer CLI profile with MFA, and stage the pipeline inputs with your own credentials (R3-08).
13. **Plans:** sign the bootstrap plan and then the full plan, each from a clean commit, after R3-01 is fixed.

## Could not verify

- **Full `sbt check` on the current tree:** `target/p12-wo-03c/sbt-check.log` has 1553 lines and ends in spark specs with no result line. It started at 2026-11-17T04:33:02Z, and its tree-at-start matches the current `git status`. The last complete run (P12-WO-03b, 4,105 tests, 0 failed) predates REPAIR-02, which changed no Scala file.
- **AWS docs:** the aws-docs tool isn't available to me. So I could not check:
  - whether `AWS/ECS LiveTaskCount` exists and how often it is published;
  - EventBridge `aws:SourceArn` on Logs delivery and `$or` patterns live;
  - metric-math alarms driving step scaling;
  - cooldown accounting for ChangeInCapacity;
  - RunTask, DescribeTasks, ListTasks and StopTask with the `ecs:cluster` condition.
- **Earlier live checks, still pending:** VPC origin and its prefix-list rule, the 15-datapoint scale-in, JSONata, the EMR delete scope.
- **Untracked files:** my allowlist can't grep them. Hygiene relies on the orchestrator's counts plus my full reading of every changed infra and script file. In those files I saw only the documentation account 111122223333 and no e-mail addresses.
- **Owner mutation runs:** I read the logs; I did not rerun them.

---
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P12-WO-04 round 3. Read-only re-review of the Phase 12 working tree after P12-REPAIR-02: close or reopen R2-01..08, confirm R1 stays closed, re-check the README gate and items 13-32, review the new run-batch-task.sh, the credential split, review-only refusal, worker scaling, the identity and observability tests, and hygiene and ownership; give a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain --untracked-files=all`: exit 0
- `git diff .gitignore`, `git diff --stat`, `git diff scripts/emr/README.md`, `git diff scripts/run-bounded-pipeline.sh`: exit 0
- `ls` of `docs/agent-runs/phase-12/work-orders`, `target/p12-wo-03c` and `target/p12-repair-02`: exit 0
- `wc -l` on target/p12-wo-03c/sbt-check.log: blocked by the guard (verbatim under RISKS)
- Read tool: round-2 review, repair-round-02 work order, owner report, run-status, prompt.md gate, orchestrator rerun log; identity, embedding-worker, observability and foundation main.tf (foundation partly) plus their tests; runtime main.tf (parts); envs/course main.tf and variables.tf; infra/terraform/README.md; deploy.sh, rollback.sh, plan.sh, run-batch-task.sh, smoke-test.sh, lib/common.sh, run-bounded-pipeline.sh (parts); test-run-batch-task.sh, test-deploy.sh, test-plan.sh, fakes/terraform; plan-copy summary.txt and plan.redacted.log (lines 1-12, 88-99, 3355-3399); mutation logs; sbt-check.log tail, start.txt and tree-at-start.txt
TEST RESULTS: not run (outside the reviewer allowlist). Orchestrator evidence: run-all.sh 12 test files, 0 failed, including 31 offline terraform test runs. Full `sbt check` on the current tree incomplete (1553 lines, no result line).
VALIDATION RESULTS: from the orchestrator rerun log: fmt -check, validate, bash -n and shellcheck -x on 31 files, trivy --exit-code 1 all exit 0; hygiene 0 twelve-digit numbers other than the doc example, 0 e-mail addresses, 0 state or plan files. Script line references in README "Deployment role" checked against the scripts: all match.
ASSUMPTIONS:
1. Files under docs/agent-runs/phase-12/ and target/ are faithful copies.
2. AWS behaviour cited in R3-02 (alarm re-invocation, cooldown accounting, task start time) and the Terraform loading of override and auto.tfvars files in R3-01 come from my knowledge, not from docs fetched this session.
3. The human's choice of option (b) governs item 26.
RISKS:
- Guard block, verbatim, not worked around: "What: command not on the code-reviewer read-only allowlist: wc -l /Users/ktran/Downloads/cs441/ScholarChain/target/p12-wo-03c/sbt-check.log". I used the Read tool instead.
- The deployed service still cannot authenticate (SecretsManagerTokenSource stub).
- R3-01 can let an unreviewed configuration be applied under a valid signature.
MANUAL ACTION REQUIRED: decide the open items above; after the repairs, make the bootstrap plan and then the full plan from clean commits, sign them, and apply under your own credentials.
BLOCKED-ON OWNER: infra-engineer: fix R3-01, R3-02, R3-03 and R3-04 (MINOR) or route R3-04 to the human as a residual; R3-05 to R3-09 are NITs. Orchestrator: R3-10 (cosmetic).
BLOCKED-ON EVIDENCE: a complete `sbt check` on the current tree (target/p12-wo-03c); live checks at the first approved apply (LiveTaskCount, EventBridge delivery with SourceArn, start-alarm metric math, VPC origin, scale-in timing).
NEXT GATE: P12 repair round 3 (infra-engineer), then a code-reviewer round-4 re-review with the full `sbt check`, then the human signs the bootstrap plan and then the full plan, each from a clean commit, before any apply.
