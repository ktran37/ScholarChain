# P12-WO-04 round 5: code-reviewer report (saved by the orchestrator, verbatim)

**Verdict: APPROVE.** It is conditional on two things: the final `sbt check` (`target/p12-wo-03e`) finishing green, and the human deciding on the MINOR finding P12-R5-01, which I route to the human as a residual.

- No CRITICAL or MAJOR finding remains.
- R4-01 (MAJOR) is fixed and its test is realistic. R4-02 to R4-07 are closed.
- One new MINOR, P12-R5-01: the rollback filter allows any change at the allowed addresses, and the safety claim in the script header goes further than the code.
- Five new NITs, R5-02 to R5-06.

## Round-4 findings

| # | Status | Evidence |
|---|---|---|
| R4-01 MAJOR | **closed** | See "R4-01 in detail" below. |
| R4-02 NIT | **closed** | `batch-runner/main.tf:88-89,175-200`: after a RunTask error the state machine runs ListTasks by StartedBy up to 4 times, 15 s apart. A ListTasks error also counts as one lookup (`:185`). The claims are corrected (`:14-18`, `:129`, README `:100`, `:389-392`). The test is run `lookup_after_run_task_error` (`tests/offline.tftest.hcl:236-258`), which also checks that RunTask has no Retry. Both mutants fail it (`mutation-terraform.log:21-32`). One residual NIT is R5-04. |
| R4-03 NIT | **closed (live check)** | RunTask now uses `aws-sdk:ecs:runTask` (`main.tf:151`), cited at `:19-25`. The parameters are PascalCase (`Count`, `StartedBy`, `NetworkConfiguration.AwsvpcConfiguration`, `Overrides.ContainerOverrides`). IAM needs `ecs:RunTask` and `iam:PassRole`, both unchanged. It is in README "Live checks" `:169-173`. The mutant back to `ecs:runTask` fails (`mutation-terraform.log:33-38`). |
| R4-04 NIT | **closed** | `cleanup.sh:85-90` runs `require_no_tf_env` and `require_no_ignored_tf_inputs` in both modes, and `refuse_terraform_identity` with `--execute` only, all before `tf_init` at `:92`. Mutants fail (`mutation-scripts.log:40-45`). |
| R4-05 NIT | **closed (scope residual R5-02)** | `common.sh:107-115` is called at `plan.sh:96` (every mode), `deploy.sh:122`, `rollback.sh:112` and `cleanup.sh:85`. It prints names only. Tests are at `test-rollback.sh:176-182` and in the other test files. A no-op mutant fails all 5 test files (`mutation-scripts.log:27-39`). |
| R4-06 NIT | **closed** | README `:287-288` and `:425-429` now give the path from the repository root. `envs/course/variables.tf:259` requires `scale_in_minutes * 60 >= cooldown` (TF >= 1.9 allows the cross-variable reference; the pin is 1.16). Tests are at `envs/course/tests/offline.tftest.hcl:157-172`, and the 1..60 mutant fails (`mutation-terraform.log:39-44`). |
| R4-07 NIT (orchestrator) | **closed** | `run-status.md:153` now says "13 statements in 12 action groups ... corrected by the orchestrator". The new rerun log `verification/p12-repair-04/orchestrator-rerun-checks.log:33` has a single label. |

### R4-01 in detail

- **Policy:**
  - `family_arns` is now built from the known family names (`batch-runner/main.tf:96`, `task-definition/<family>:*`) through the new `family` field (`:61`).
  - The root passes `batch_task_family_names` (`envs/course/main.tf:244`, `runtime/main.tf:699`).
  - The precondition at `:347` ties each ARN to its own family and a revision. During a rollback plan the new ARN is unknown, so Terraform checks the precondition at apply.
  - Privilege is the same set as before: the batch families, with the `ecs:cluster` condition.
- **Filter** (`rollback.sh:62-71,161-183`):
  - The 5 image task definitions may be updated or replaced; `sort` accepts either create/delete order.
  - The 2 services may be updated, by address.
  - The state machine may be updated only when `only_definition_changes` holds (`:167-170`). Its jq logic is correct. Keys whose `after_unknown` is true are skipped, which fails closed, because an unknown value can only come from a change at another address, and that change is filtered.
  - Everything else is refused: other addresses, creates, deletes, forget.
- **`image_tag_change.tftest.hcl`:**
  - Run 1 applies the configuration to the mock provider, and run 2 plans with another tag. Computed values are produced at apply only (the default `override_during`), so Terraform core's own unknown propagation sets the dependent set (the services and the state machine).
  - **`plan_options.replace` models the real provider honestly.** Every argument of `aws_ecs_task_definition`, `container_definitions` included, forces a new resource in the AWS provider (revisions are immutable). The mock provider does not return RequiresReplace. The fixture confirms that `container_definitions` really differs before and after on all 5 task definitions, so the forced replace does not hide a missing image dependency.
  - Real-provider CustomizeDiff effects (for example `revision_id` on the state machine) cannot be modelled. They are either unknown, which the filter allows, or refused, which fails closed. The README live check "first real rollback plan = 8 fixture changes" (`:173-175`) covers this.
- **`normalize-plan-changes.jq`:** keeps addresses, actions, keys and top-level unknowns. Values become same/before/after, which preserves every equality the filter tests. It is deterministic (the owner ran it twice).
- **The committed fixture** holds 8 entries: SM update (only `definition` unknown), 2 service updates (only `task_definition` unknown), 5 task-definition delete,create.
- **`test-terraform-offline.sh:54-69`** compares the address and action list and also `cmp`s the full normalized JSON.
- **`test-rollback.sh`** feeds that same fixture (`:22-24`) and passes the dry run (`:47-56`). It has 7 single-change refusals (`:150-170`): ALB, IAM policy, SM role change, SM replaced, task definition at another address, service replaced, task definition deleted.
- **Failing on the defect:**
  - The pre-change scripts are refused on the real plan (`mutation-scripts.log:2-4`).
  - The pre-change infra plan has an extra `update module.batch_runner.aws_iam_role_policy.sfn` (`mutation-terraform.log:2-9`; the owner annotated that "diff exit=0" is sed's status).
  - Mutants without the SM allowance, with any SM update allowed, and with a task definition at any address all fail (`mutation-scripts.log:13-26`).

## Earlier findings where this repair touched code

These stay closed:
- **R1-01, -04, -10, -12, -13:** `deploy.sh:128,156-163,150-152,148,146` and `common.sh:287-292` are unchanged.
- **R1-09:** the `cleanup.sh` ordering and blockers are unchanged; the new checks come before `tf_init`.
- **R2-01:** the deployer action set is unchanged (the identity exact-set test passes). I checked every README `:347-358` line against the scripts, and all match:
  - `deploy.sh:215,225,229,234,254,256,258,260,263`
  - `rollback.sh:139,202,203,205`
  - `run-batch-task.sh:159,180,190`
- **R2-03:** `plan.sh:88-101` (dirty tree, review-only) is intact.
- **R3-01:** intact (`common.sh:90-102`) and extended to `cleanup.sh`.
- **R3-03:** `rollback.sh:104-106,147`.
- **R3-04:** input validation, no RunTask Retry, exit-0 rule, PassRole and SourceArn trust are unchanged. The policy now uses family ARNs, the same set as before.
- **R3-09:** `rollback.sh:125-129` before `tf_init`; `deploy.sh:206-207` after the dry run and before any push.

## New findings, by severity

**P12-R5-01 MINOR** (infra-engineer to fix, or the human to accept as a residual): the rollback filter limits addresses, not content.
- **Where:** `rollback.sh:175-177`.
  - The task definitions may be `updated or replaced` with any attribute changed.
  - The services may be `updated` with any attribute changed: network configuration, load balancer, capacity provider.
  - The state machine's `definition` may change entirely. It is unknown at plan time, so it cannot be compared.
- **Overstated claims:** "so a rollback can never change infrastructure" (`rollback.sh:16-18`) and "a configuration difference cannot reach any other resource" (`:45-47`, README `:289-296`). Before R4-01 the state machine change was refused outright; this repair opened it.
- **Failure:** HEAD contains a committed but unapplied change, for example to batch-runner bounds, the validation rule, task-definition roles or environment, or the service network. During an incident, `rollback.sh --execute` applies those changes together with the image rollback. The record binds only the environment and the target SHA, not a plan hash, and deploy-engineer may execute it.
- **Fix:** before the rollback plan, plan at the deployed `image_tag` (`terraform output image_tag`) and refuse unless that plan is empty (no drift between HEAD and what is deployed). Then correct the two claims. Otherwise, the human accepts the residual and the claims are reworded.

**P12-R5-02 NIT** (infra-engineer): `require_no_tf_env` covers `TF_VAR_*` and `TF_CLI_ARGS*` only (`common.sh:107-115`), but README `:230-232` states the general principle.
- Other environment inputs change a plan too:
  - `TF_WORKSPACE` selects another local state, `terraform.tfstate.d/<ws>`;
  - `TF_CLI_CONFIG_FILE` can set `provider_installation` or `dev_overrides`, which swaps the provider binary despite `-lockfile=readonly`;
  - `TF_DATA_DIR`.
- **Failure:** a plan against an empty workspace, or with an overridden provider, made at a clean commit.
- **Fix:** refuse these too, or name them in the README as residuals.

**P12-R5-03 NIT** (infra-engineer): `require_no_ignored_tf_inputs` fails open.
- The exit status of `git ls-files` in the process substitution (`common.sh:96`) is never checked. If git is missing or fails, the check prints "ok".
- `cleanup.sh:77` does not list `git` in `require_tools`. The other three scripts do, and they also run `require_clean_tree`.

**P12-R5-04 NIT** (infra-engineer): the execution backstop does not cover the RunTask-error lookup path at small bounds.
- Worst case: 60 s (RunTask) + 4 × (4 × 30 + 35) s + 3 × 15 s = 725 s, then StopTask up to 225 s, so about 950 s.
- `TimeoutSeconds = max_task_seconds + 600` is 660 to 900 s when `batch_max_task_minutes` is 1 to 5 (`envs/course/variables.tf:269` allows 1).
- The test asserts only the path after the deadline (`batch-runner/tests/offline.tftest.hcl:110-117`).
- **Failure:** only when every ListTasks call times out. The execution then times out instead of stopping the task it found on the last lookup.
- **Fix:** an assertion that covers the lookup path, or a minimum margin.

**P12-R5-05 NIT** (infra-engineer): stale text and one untested branch.
- `image_tag_change.tftest.hcl:9` names `rollback-image-tag-plan.tsv`; the fixture is `.json`.
- `:91` says "the four task definitions" but lists five.
- `cleanup.sh:15-19`: the new paragraph separates "List mode (...):" from its numbered list.
- The second clause of `only_definition_changes` (a new key in `after`, `rollback.sh:170`) has no refusal case in `test-rollback.sh`, so a mutant that removes it would survive.

**P12-R5-06 NIT** (infra-engineer; existed before this repair, not touched by it): every redeploy with a new SHA needs `allow-destructive: yes`.
- A new SHA replaces the 5 task definitions (`deploy.sh:153-155`, `plan.sh:156-158`).
- So the flag no longer separates a stateful destroy from routine task-definition replacements.
- **Fix:** exempt `aws_ecs_task_definition` replacements from the count, or count only stateful types.

## README Phase 12 gate (`work-orders/prompt.md:116-124`)

| Gate item | Status | Evidence |
|---|---|---|
| No unexplained destroy or replacement of stateful resources | met in code; real plan pending | Mock plan: 2 import, 240 add, 0 change, 0 destroy, unchanged from REPAIR-03. A rollback replaces only the 5 task definitions, which are not stateful. The human's real plan (234 add) predates REPAIR-02 to -04. |
| IAM scoped to actual resources and actions | met in code | Deployer: 13 statements, each used by a script line. The SFN role uses family ARNs and the cluster condition. Residuals are in open items 2 and 4. |
| Buckets and databases not public | met | No change. |
| Default capacity bounded | met | API 1..3; worker 0..`max_workers`; EMR 3 nodes; 1 Neptune `db.t4g.medium`; each batch task 120 min or less on the server side. Concurrency is not bounded (R1-17). |
| Secrets not in source or plan | met | No change. Orchestrator hygiene: 0 twelve-digit numbers other than 111122223333, 0 e-mail files. The new files I read hold only the doc example account. |
| Human reviews and signs the plan | pending | No plan from a clean commit yet. |
| Code reviewer approves | **met (this round)** | Conditional, as stated at the top. |
| fmt, validate, bash -n, shellcheck, trivy | met | `verification/p12-repair-04/orchestrator-rerun-checks.log:1-30`: all exit 0; 31 files; 12 test files, 46 terraform test runs, 0 failed. |
| Script requirements (rollback.sh) | met offline; live check pending | R4-01 closed; P12-R5-01 to be decided. |

Human decisions:
- **Item 27 (rollback):** now usable offline.
- **Item 26** deviation (b): unchanged.
- **Decisions 6, 14 and 17:** still met.
- **Items 23 and 29:** unchanged, apart from the R4-06 validation.
- All other start-prompt and correction items: unchanged from round 4.

## Open items needing a human decision (consolidated, all rounds, still open)

1. **R1-17:** accept that nothing bounds concurrent pipeline or batch-task executions, and that there is no EMR SecurityConfiguration.
2. **R3-04 and R4-02 residuals:**
   - The batch record binding (command-sha256, revision, single-use name) is enforced by the script only.
   - A StopExecution, an execution backstop timeout, or StopTaskFailed leaves the task running.
   - If ECS accepted a task that none of the 4 lookups sees, it runs unbounded (README action 8).
   - Every deploy invalidates the batch records.
3. **Orchestrator choices to confirm or reverse:**
   - R3-02: item 23 kept literally, with a 300 s cooldown that rests on an assumed 240 s;
   - R3-04: the batch-task state machine, about +$0.009 per task-hour and $0 idle (public price, not in the pricing record).
4. **Item 26 deviation text** (README `:96`): accept it, including that the SFN role may pass the 3 batch roles.
5. **aws:SourceArn on the ECS-events log policy:** accept the live-check risk.
6. **LiveTaskCount:** confirm at the first apply that the metric exists.
7. **DLQ:** accept that its send side is IAM-only and that a redrive needs a policy change.
8. **name_suffix:** accept that it narrows the account ID to a few hundred candidates.
9. **CloudTrail:** check for other trails before setting `enable_management_trail`.
10. **Account limits:** the Paid Plan or an SCP change before the post-bootstrap plan and the apply.
11. **Item 31 actions:**
    - put the three secret values in place;
    - activate cost-allocation tags;
    - set up a deployer CLI profile with MFA;
    - stage the pipeline inputs with your own credentials, and again after the 14-day expiry.
12. **Plans:** sign the bootstrap plan and then the full plan (about 240 add), each from a clean commit. This is now unblocked.
13. **Live checks at the first approved apply:**
    - the JSONata definition (`$millis`, Choice-rule Assign);
    - `aws-sdk:ecs:runTask` accepts `Count` and `StartedBy` and returns `Tasks[0].TaskArn`;
    - `listTasks` by StartedBy finds the task;
    - one bounded batch run is stopped at its deadline;
    - one message starts one worker;
    - the VPC origin and its prefix-list rule;
    - target-tracking scale-in after about 15 data points;
    - the first real rollback plan equals the 8-change fixture;
    - R1-06, R1-08 and R1-15.
14. **NEW P12-R5-01:** accept as a residual (the rollback applies HEAD's configuration at the 8 allowed addresses, including the whole state-machine definition) with the claims reworded, or route the no-drift pre-check fix.
15. **NEW P12-R5-02 to -06 (NIT):** accept or route.
16. **Deployed auth stub** (`SecretsManagerTokenSource`, README `:88`): `deploy.sh` and `rollback.sh` smoke tests fail until service-engineer implements it, so the first deploy needs `--skip-smoke` or that follow-up.

## Could not verify

- **Final `sbt check` (P12-WO-03e):** it started 2026-11-17T05:55:07Z on the tree after REPAIR-04 (`tree-at-start.txt` lists the new files). `sbt-check.log` ends at line 1551 in spark specs, with no result line. The last complete run, P12-WO-03d, had 4,105 tests and 0 failed, and no Scala file has changed since.
- **AWS documentation:** no aws-docs tool is exposed to me. The ForceNew behaviour of `aws_ecs_task_definition`, the CustomizeDiff of `aws_sfn_state_machine`, the SDK RunTask parameter and response casing, ListTasks consistency and the StartedBy charset come from my own knowledge.
- **Hygiene of untracked files:** I can't grep files. I read every file changed in this repair and found only 111122223333, and the orchestrator's counts are 0.
- **Owner mutation runs:** I read the logs; I did not rerun them.

---
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P12-WO-04 round 5: read-only re-review of the Phase 12 working tree after P12-REPAIR-04. Close or reopen R4-01..07, confirm earlier findings stay closed, re-check the gate and decisions, find new defects, check hygiene and ownership, give a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain --untracked-files=all`: exit 0
- `ls -R target/p12-repair-04`: exit 0
- `git diff --no-color --stat`: exit 0
- `git diff --no-color -- .gitignore`: exit 0
- `ls -la target/p12-wo-03e`: exit 0
- `grep -n ... infra/terraform/modules/runtime/main.tf`: blocked by the guard (verbatim under RISKS)
- `wc -l target/p12-wo-03e/sbt-check.log`: blocked by the guard (verbatim under RISKS)
- Read tool: round-4 review, `repair-round-04.md`, REPAIR-04 report, `run-status.md`, `prompt.md` gate, orchestrator rerun log; `rollback.sh`, `common.sh`, `deploy.sh`, `plan.sh`, `cleanup.sh`, `run-batch-task.sh` (part), `test-rollback.sh`, `test-terraform-offline.sh`, `normalize-plan-changes.jq`, the fixture; `image_tag_change.tftest.hcl`, `batch-runner` `main.tf` and its test, `envs/course` `main.tf`, `variables.tf`, `versions.tf`, `tests/offline.tftest.hcl` (part); `runtime/main.tf` (parts), `embedding-worker/main.tf` (part); `infra/terraform/README.md` `:80-430`; both mutation logs; `p12-wo-03e` `start.txt`, `tree-at-start.txt` and the sbt log tail.
TEST RESULTS: not run (outside the reviewer allowlist). Orchestrator evidence: `run-all.sh` 12 test files, 0 failed, 46 offline terraform test runs. The final full `sbt check` is incomplete (log ends at line 1551, no result line); the last complete run, P12-WO-03d, had 4,105 tests and 0 failed.
VALIDATION RESULTS:
- From the orchestrator rerun log, all exit 0: fmt -check, init `-lockfile=readonly` (lock file identical), validate, `bash -n` and `shellcheck -x` on 31 files, trivy `--exit-code 1`. Hygiene 0/0/0/0/0.
- I traced the rollback filter's jq by hand against the fixture and against the 7 refusal cases: correct.
- I checked every deployer-table line citation against the scripts: all match.
ASSUMPTIONS:
1. Files under `docs/agent-runs/phase-12/` and `target/` are faithful copies.
2. hashicorp/aws 6.73.0 forces replacement of `aws_ecs_task_definition` on a `container_definitions` change, and mock providers produce computed values at apply only (the default `override_during`). Both are from my knowledge.
3. The human's option (b) governs item 26, and the orchestrator's R3-02 and R3-04 choices stand until the human reverses them.
RISKS:
- Guard blocks, verbatim, not worked around:
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." (a grep with a quoted pattern on runtime/main.tf; I used the Read tool instead)
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: wc -l target/p12-wo-03e/sbt-check.log" (I used the Read tool instead)
- P12-R5-01: a rollback applies HEAD's configuration at the allowed addresses.
- The deployed service cannot authenticate yet (`SecretsManagerTokenSource` stub), so smoke tests fail after deploy or rollback.
MANUAL ACTION REQUIRED: decide open items 1-16 above (especially 14, P12-R5-01). Confirm that the final `sbt check` (`target/p12-wo-03e`) finishes green. Then make the bootstrap plan and then the full plan from clean commits, sign them, and apply under your own credentials.
BLOCKED-ON OWNER: infra-engineer, only if the human routes it: P12-R5-01 (a no-drift pre-check in `rollback.sh` plus corrected claims), and optionally the NITs P12-R5-02 to -06.
BLOCKED-ON EVIDENCE: the result line of the final `sbt check` on the current tree (`target/p12-wo-03e/sbt-check.log`); live checks at the first approved apply (open item 13).
NEXT GATE: the orchestrator records the completed `sbt check`; the human decides P12-R5-01 and the open items; then the human signs the bootstrap plan and then the full plan, each from a clean commit, before any apply.
