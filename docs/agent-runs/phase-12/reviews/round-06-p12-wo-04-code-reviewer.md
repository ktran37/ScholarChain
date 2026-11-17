# P12-WO-04 round 6: code-reviewer report (saved by the orchestrator, verbatim)

**Verdict: APPROVE (APPROVE WITH CONDITIONS under my role contract).** It depends on one thing: the final `sbt check` (`target/p12-wo-03f`) must finish green.
- No CRITICAL, MAJOR or MINOR finding remains.
- P12-R5-01 to R5-06 are all closed with evidence.
- I found 5 new NITs (P12-R6-01 to -05). Each one goes to the human to accept or to route to infra-engineer. None of them blocks the gate.

## Round-5 findings

| # | Status | Evidence |
|---|---|---|
| R5-01 MINOR | **closed** | See "R5-01 in detail" below. |
| R5-02 NIT | **closed** | `common.sh:108-129`: the regex at `:120` now also refuses `TF_WORKSPACE`, `TF_CLI_CONFIG_FILE`, `TERRAFORM_CONFIG` and `TF_DATA_DIR`, with the doc cited at `:110`. Only names are printed. README `:230-240` names two residuals: `~/.terraformrc` and `TF_PLUGIN_CACHE_DIR`. Tests at `test-common.sh:199-205` cover the 4 inputs, the cache dir allowed, and look-alike names. The mutant fails test-common and test-plan (`mutation-scripts.log:18-22`). One related gap is new NIT R6-03. |
| R5-03 NIT | **closed** | `common.sh:93-94` dies when `git ls-files` fails. `cleanup.sh:78` lists `git` in `require_tools`. A failing fake git is refused and "ok" is never printed (`test-common.sh:210-217`). Mutants fail (`mutation-scripts.log:23-30`). |
| R5-04 NIT | **closed** | `batch-runner/main.tf:92-103`: the backstop is `max(bound+600, deadline_path+60, lookup_path+60)`. I recomputed the paths: lookup path 60 + 4×155 + 45 + 225 = 950 s, so 1010 s at the 60 s bound; at 7200 s it stays 7800 s (deadline path 7730). The test at `tests/offline.tftest.hcl:263-288` derives the path from the definition's own timeouts, retries, lookup count and wait. Both mutants fail (`mutation-terraform.log`). |
| R5-05 NIT | **closed** | `image_tag_change.tftest.hcl:9` now says `.json` and `:91` says "five". `cleanup.sh:20` puts the heading back above its list. A new refusal case for the second clause (a key that appears only in "after") is at `test-rollback.sh:174-180`. The first mutant survived, the test was fixed, and the rerun fails as it should (`mutation-scripts.log:15-17,37-40`). |
| R5-06 NIT | **closed** | `common.sh:250-256`: the exemption is `.type == "aws_ecs_task_definition"` and `sort(actions) == ["create","delete"]` only. Every other delete or replace counts, of any type, and so does a task-definition delete without a replacement; the jq precedence checks out. `deploy.sh:157-159` gates on that count. Tests: the real 8-change fixture passes with `allow-destructive: no`, and adding an S3 bucket replace, a DynamoDB delete or a task-definition delete is refused (`test-deploy.sh:273-293`). The SG replace is still refused (`:263-267`), and an SG replace plus a task-definition delete counts 2 (`test-common.sh:112-116`). Both mutants fail (`mutation-scripts.log:31-36`). |

### R5-01 in detail

- **Pre-check** (`rollback.sh:165-177`):
  - It reads `terraform output -json image_tag`, which is `var.image_tag` (`envs/course/outputs.tf:31`).
  - It refuses a missing output (`:166`) and a non-SHA value (`:167`).
  - It plans HEAD at that tag through the shared `rollback_plan` (`:154-163`). So the tfvars, `--var-file`, `-refresh=true` and `-lock=false` are the same as for the target plan, by construction.
  - It refuses and lists every entry whose action is not no-op or read (`:171-176`). A failing `show` or `jq` aborts under `set -e`, so the check fails closed.
- **Order:** the target plan and the filter come after the pre-check (`:179-213`).
- **Autoscaling:** `desired_count` is in `ignore_changes` (`runtime/main.tf:645-647`), so autoscaling does not show up as drift.
- **Fake terraform:** it reads `plan-changes-<tag>.json` only for that tag (`fakes/terraform:64-65`).
- **Tests (`test-rollback.sh`):**
  - No drift passes, and the no-drift plan comes before the target plan (`:19-21,61-67`).
  - Drift under `--execute` is refused: a state-machine `definition` change and an API-service `network_configuration` change, both at addresses the filter allows. The target plan is never made and nothing is applied (`:194-207`).
  - Drift at another address is refused (`:208-209`).
  - A non-SHA output is refused (`:211-212`).
  - The mutant that skips the refusal fails (`mutation-scripts.log:12-14`).
- **Claims now match the code:** header `:16-24` (what it guarantees and what it does not), `:35-38` and `:54-57`; README `:298-306`. Given an empty no-drift plan in the same run, against the same state, every change in the target plan comes from `image_tag`.
- **Failure scenario:** the round-5 case (a committed but unapplied change riding along with a rollback) is now refused.

## Earlier findings where this repair touched code (still closed)

- **R1-01, -04, -10, -12, -13:**
  - `require_source_sha` (`common.sh:181-200`) is unchanged.
  - Scale-down and protected-role checks: `deploy.sh:154-163`.
  - `show_plan_text` before apply: `deploy.sh:152`.
  - `tf_init -lockfile=readonly`: `common.sh:310-315`.
- **R1-09:** `cleanup.sh` runs the environment, ignored-file and identity checks before `tf_init` (`:86-93`). The record is checked before any state change, and the order of preview, `state rm` and the real plan is unchanged.
- **R2-01:** I re-checked every line citation in the README deployer table (`:364-375`) against the moved lines, and all match:
  - deploy.sh `:219,229,233,238,258,260,262,264,267`;
  - rollback.sh `:149,231,232,234`.
  - `run-batch-task.sh` and `smoke-test.sh` are byte-identical to the pre-repair copies (same size and mtime).
- **R2-03:** `plan.sh:88-101` is intact.
- **R3-01:** intact, and now fails closed.
- **R3-03:** `--var-file` reaches both rollback plans (shared function).
- **R3-09:** `rollback.sh:135-139` comes before `tf_init` at `:142`.
- **R4-01:** the filter (`rollback.sh:190-213`) and the 8-change fixture are unchanged. The fixture is still compared with the apply-then-plan test (47 terraform test runs pass).
- **R4-02:** unchanged. `run-batch-task.sh:100,175` derives its client wait from `execution_timeout_seconds`, so it follows the new backstop.

## New findings (all NIT, owner infra-engineer; accept or route)

**P12-R6-01 NIT: stale text after REPAIR-05.**
- `deploy.sh:32-34` and `plan.sh:17-18` still list only `TF_VAR_*` / `TF_CLI_ARGS*`. The R5-02 inputs are refused, but these headers do not say so.
- README `:100` still says "Execution `TimeoutSeconds` = bound + 600 s is a backstop above the longest stop path". Since R5-04 it is max(bound + 600, 1010).
- `rollback.sh:72` says "(step 3; P12-R4-01)". The filter is now step 4.
- **Failure:** a reader of `--help` or the README underestimates what is refused or what the backstop is.

**P12-R6-02 NIT: nothing shows yet that the no-drift plan can be empty.**
- README "Live checks" (`:162-175`) lists only "the first real rollback plan = 8 fixture changes", not "the no-drift plan is empty". The owner raised this in RISKS 3, but it is not in the README.
- `image_tag_change.tftest.hcl` has no run that plans again at tag A after the apply and expects no change.
- **Failure:** any perpetual diff (a provider normalization, or a value that differs on every plan) makes `rollback.sh` refuse every rollback during an incident. It fails closed, and the fallback is deploying the earlier commit.
- **Fix:** add the live-check line, plus an offline run "plan at revision A after apply: no resource change".

**P12-R6-03 NIT: a selected workspace is not checked.**
- `TF_WORKSPACE` is refused. But `terraform workspace select <ws>` stores the choice in `.terraform/environment` (gitignored, inside `.terraform/`), with the same effect.
- Neither `require_no_tf_env` nor `require_no_ignored_tf_inputs` checks it, and the README does not name it as a residual.
- **Failure:** `plan.sh` plans against an empty workspace (about 240 creates) at a clean commit, and a human could sign it. `rollback.sh` would refuse anyway, because the empty state has no `image_tag` output.
- **Fix:** after `tf_init`, require `terraform workspace show` to be `default`, or name it as a residual.

**P12-R6-04 NIT: provenance gap in `rollback.json`.**
- `rollback.sh:244-247` does not record the HEAD commit (whose configuration was applied) or the image tag deployed before the rollback (`DEPLOYED_TAG`). `deploy.json` does record `headSha`.
- After a rollback, `image_tag` no longer names the configuration commit. So the new advice to "roll back from the deployed commit" (`rollback.sh:38`, README `:303`) has no record of which commit that is. In practice that means a branch at that commit with the record committed on it.
- This touches CLAUDE.md rule 3 (provenance: code version).
- **Fix:** add `headSha` and `previousImageTag`.

**P12-R6-05 NIT: import-only entries are not drift.**
- Both the drift check (`rollback.sh:171`) and the filter (`:201`) skip `["no-op"]` entries. An entry with `.change.importing` set is therefore not treated as drift.
- A HEAD with an unapplied `import` block would have it executed by the rollback apply. That is a state-only change, which goes against "refuses unless that plan changes nothing".
- **Impact:** low. The only import blocks (ScholarChainReadOnly) are consumed at the first apply.
- **Fix:** count `importing != null` as drift, or reword the claim.

Observation (not a finding; existed before): the two rollback plans use `-lock=false`, so a concurrent human apply between them is not excluded. Applying a saved plan refuses a stale state, so only the no-drift result could be outdated.

## README Phase 12 gate (`work-orders/prompt.md:116-124`)

| Gate item | Status | Evidence |
|---|---|---|
| No unexplained destroy or replacement of stateful resources | met in code; real plan pending | Mock plan unchanged: 2 import, 240 add, 0 change, 0 destroy. R5-06 exempts only task-definition replacements, which hold no data; every stateful delete or replace still needs `allow-destructive: yes`, as tested. The human's real plan (234 add) predates REPAIR-02 to -05. |
| IAM scoped to actual resources and actions | met in code | No IAM change this round. Deployer has 13 statements, each tied to a cited line. The SFN role uses family ARNs and the cluster condition. |
| Buckets and databases not public | met | No change. |
| Default capacity bounded | met | No change. The batch backstop now covers both paths at every bound. Concurrency is unbounded (R1-17). |
| Secrets not in source or plan | met | No change. Orchestrator hygiene 0/0/0/0/0. Owner log: 0 twelve-digit numbers other than 111122223333, 0 e-mail strings. The test e-mail is built at run time. Files I read hold only the doc example account. |
| Human reviews and signs the plan | pending | No plan from a clean commit yet. |
| Code reviewer approves | **met (this round)** | Conditional on 03f. |
| fmt, validate, bash -n, shellcheck, trivy | met | `verification/p12-repair-05/orchestrator-rerun-checks.log:1-30`: all exit 0; 31 files; 12 test files, 47 terraform test runs, 0 failed. |
| Script requirements (rollback.sh) | met offline; live check pending | R5-01 closed. Plan output is still never hidden: both plans go through `tee`. |

Human decisions:
- P12-R5-01 ("Fix it, one more round") is carried out as routed.
- Items 23, 26 (option b), 27 and 29 and decisions 6, 14 and 17 are unchanged and still met.
- No start-prompt or correction item changed this round.

## Open items needing a human decision (consolidated, all rounds, still open)

1. **R1-17:** accept that nothing bounds concurrent pipeline or batch-task executions, and that there is no EMR SecurityConfiguration.
2. **R3-04 and R4-02 residuals:**
   - the batch record binding is enforced by the script only;
   - StopExecution, the backstop timeout or StopTaskFailed leave the task running;
   - a task that none of the 4 lookups sees runs unbounded;
   - every deploy invalidates the batch records.
3. **Orchestrator choices to confirm or reverse:**
   - R3-02: item 23 kept literally, with a 300 s cooldown that rests on an assumed 240 s;
   - R3-04: the batch-task state machine, about +$0.009 per task-hour and $0 idle.
4. **Item 26 deviation text** (README `:96`), including that the SFN role may pass the 3 batch roles.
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
    - stage the pipeline inputs, and again after the 14-day expiry.
12. **Plans:** sign the bootstrap plan and then the full plan (about 240 add), each from a clean commit.
13. **Live checks at the first approved apply:**
    - the JSONata definition;
    - `aws-sdk:ecs:runTask` accepts `Count` and `StartedBy` and returns `Tasks[0].TaskArn`;
    - `listTasks` by StartedBy finds the task;
    - one bounded batch run is stopped at its deadline;
    - one message starts one worker;
    - the VPC origin and its prefix-list rule;
    - target-tracking scale-in;
    - the first real rollback: an empty no-drift plan, then the 8-change fixture;
    - R1-06, R1-08 and R1-15.
14. **Deployed auth stub** (`SecretsManagerTokenSource`, README `:88`): the smoke tests fail until service-engineer implements it, so the first deploy needs `--skip-smoke` or that follow-up.
15. **NEW, from R5-02:** accept the named residuals `~/.terraformrc` (keep it free of `provider_installation` and `dev_overrides`) and `TF_PLUGIN_CACHE_DIR`.
16. **NEW, from R5-01:** accept the operating rule. When HEAD has unapplied changes, a rollback is refused: deploy HEAD first, or roll back from a branch at the deployed commit with the record committed on that branch.
17. **NEW:** P12-R6-01 to -05 (NIT): accept or route to infra-engineer.

## Could not verify

- **Final `sbt check` (P12-WO-03f):**
  - It started 2026-11-17T06:20:57Z, and `tree-at-start.txt` matches the current status.
  - `sbt-check.log` ends at line 1337, inside the spark specs, with no result line.
  - P12-WO-03e completed with `SBT_CHECK_EXIT=0` (`verification/p12-wo-03e/sbt-check.log:2523,2538`) on the tree after REPAIR-04. REPAIR-05 changed no Scala.
- **AWS and Terraform docs:** no aws-docs or terraform tool is exposed to me. From my own knowledge, not checked against the docs:
  - Step Functions `MaxAttempts` counts retries after the first attempt;
  - `States.ALL` matches `States.Timeout`;
  - `.terraform/environment` holds the selected workspace;
  - the provider's perpetual-diff behaviour.
- **Hygiene of untracked files:** I cannot grep (guard family 4b), so I rely on the orchestrator and owner counts plus the files I read.
- **Mutation runs:** I read the logs; I did not rerun them.

---
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P12-WO-04 round 6: read-only re-review of the Phase 12 working tree after P12-REPAIR-05. Close or reopen R5-01..06, confirm earlier findings stay closed, re-check the gate and decisions, find new defects, check hygiene and ownership, give a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git -C /Users/ktran/Downloads/cs441/ScholarChain status --porcelain --untracked-files=all`: blocked by the guard (verbatim under RISKS); rerun as `git status --porcelain --untracked-files=all`: exit 0
- `grep -n ... runtime/main.tf embedding-worker/main.tf`: blocked by the guard
- `ls -la` on runtime/, embedding-worker/, target/p12-repair-05, target/p12-wo-03f: exit 0
- `git diff --stat`: exit 0 (4 tracked files, not touched by this repair)
- `ls -la` on target/p12-repair-05/before and scripts/: exit 0
- `ls -la` on scripts, scripts/lib and before/scripts/lib: exit 0
- `grep -n ... test-deploy.sh`: blocked by the guard
- Read tool: round-5 review, repair-round-05.md, REPAIR-05 report, run-status.md, prompt.md gate, orchestrator rerun log; rollback.sh, common.sh, deploy.sh, plan.sh, cleanup.sh, run-batch-task.sh (1-200), fakes/terraform, test-rollback.sh, test-common.sh, test-deploy.sh; batch-runner main.tf and its test (95-297), image_tag_change.tftest.hcl, envs/course outputs.tf, providers.tf, course.tfvars; runtime/main.tf `:560-726`; infra/terraform/README.md `:50-379`; both mutation logs, hygiene.log; 03e and 03f sbt log tails, 03f start and tree-at-start.
TEST RESULTS: not run (outside the reviewer allowlist). Orchestrator evidence: `scripts/test/run-all.sh` 12 test files, 0 failed, 47 offline terraform test runs. Last complete `sbt check` (P12-WO-03e): SBT_CHECK_EXIT=0. Final `sbt check` (P12-WO-03f) is incomplete: the log ends at line 1337 with no result line.
VALIDATION RESULTS:
- Orchestrator rerun, all exit 0: fmt -check, init `-lockfile=readonly` (lock file identical), validate, bash -n and shellcheck on 31 files, trivy `--exit-code 1`. Hygiene 0/0/0/0/0.
- Checked by hand: the backstop arithmetic (950/1010/7800 s), the drift and filter jq, the plan_summary exemption precedence, and every deployer-table line citation.
ASSUMPTIONS:
1. Files under `docs/agent-runs/phase-12/` and `target/` are faithful copies.
2. Step Functions retry semantics and Terraform workspace selection are as stated above, from my knowledge.
3. Item 26 option (b) and the orchestrator's R3-02 and R3-04 choices stand until the human reverses them.
RISKS:
- Guard blocks, verbatim, not worked around:
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --porcelain --untracked-files=all Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." (I reran it as plain `git status`.)
  - Twice: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." (grep on runtime/embedding-worker main.tf and on test-deploy.sh; I used the Read tool instead.)
- P12-R6-02: a perpetual diff in the real provider would make every rollback refuse (fails closed).
- The deployed service cannot authenticate yet (auth stub), so smoke tests fail after deploy or rollback.
MANUAL ACTION REQUIRED: Confirm that P12-WO-03f finishes green. Decide open items 1-17 above. Then make the bootstrap plan and then the full plan from clean commits, sign them, and apply under your own credentials.
BLOCKED-ON OWNER: infra-engineer, only if the human routes them: P12-R6-01 to -05 (stale text; no-drift live check and offline run; workspace check; rollback.json headSha and previousImageTag; import entries counted as drift).
BLOCKED-ON EVIDENCE: the result line of `target/p12-wo-03f/sbt-check.log`; live checks at the first approved apply (open item 13).
NEXT GATE: the orchestrator records a green P12-WO-03f; the human decides the open items, then signs the bootstrap plan and the full plan, each from a clean commit, before any apply.
