# P12-REPAIR-05 infra-engineer report (saved by the orchestrator, verbatim)

STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P12-REPAIR-05: fix P12-R5-01 (MINOR: a no-drift pre-check in rollback.sh, plus corrected claims) and the NITs R5-02..06 in one pass, offline only. Logs and the pre-change copy are under target/p12-repair-05/.

All six findings are fixed. The gate is green: run-all 12 files, 0 failed (47 terraform test runs); fmt, init `-lockfile=readonly`, validate, bash -n, shellcheck and trivy all exit 0. The mock plan is unchanged at 2 to import, 240 to add, 0 to change, 0 to destroy, and the rollback fixture still matches the apply-then-plan test.

One mutant first survived: the second clause of `only_definition_changes`. My first test used the key `publish`, which already exists in "before". I changed the test to use a key that exists only in "after", and the rerun now fails as it should. Both runs are kept in the log.

Findings (file:line):
- **P12-R5-01 (MINOR) fixed.**
  - **Pre-check:** `scripts/rollback.sh:166-178` reads the deployed `image_tag` output (it must be a SHA) and plans HEAD at that tag with the same tfvars and `--var-file`, through the shared `rollback_plan` (`:154`). It refuses, listing every change, unless that plan has no resource change.
  - **Order:** the target plan and the by-address filter run only after that.
  - **Claims corrected:** the header (`:16-25`, "What the code guarantees" and what it does not), steps 3-5 (`:35-38`), the record paragraph (`:51-52`) and README `:297-306`.
  - **Fake:** `scripts/test/fakes/terraform:64-65` reads an explicit per-tag file, `plan-changes-<tag>.json`.
  - **Tests (`test-rollback.sh`):**
    - no drift: passes, and the no-drift plan comes before the target plan;
    - drift refused, with `--execute`: a state-machine update and an API-service network change, both at addresses the filter would allow, so the target plan is never made and nothing is applied;
    - drift at another address: refused;
    - a deployed image_tag output that is not a SHA: refused.
- **P12-R5-02 (NIT) fixed.**
  - `common.sh:120` (`SC_TF_ENV_RE`) now also refuses `TF_WORKSPACE`, `TF_CLI_CONFIG_FILE`, its legacy name `TERRAFORM_CONFIG`, and `TF_DATA_DIR`. They are cited at `:108-119` (https://developer.hashicorp.com/terraform/cli/config/environment-variables) and named in the README (`:231-241`).
  - Residuals named in the README: `~/.terraformrc` (it can hold the same `provider_installation` or `dev_overrides` blocks) and `TF_PLUGIN_CACHE_DIR` (cached providers are still checked against the lock file hashes).
  - Tests: test-common (4 new inputs refused; TF_PLUGIN_CACHE_DIR and look-alike names not refused) and test-plan (TF_WORKSPACE, TF_CLI_CONFIG_FILE).
- **P12-R5-03 (NIT) fixed.**
  - `common.sh:91-95`: `require_no_ignored_tf_inputs` captures the `git ls-files` output and dies if git fails.
  - `cleanup.sh:78` adds `git` to `require_tools`.
  - Tests:
    - test-common: a failing fake git is refused and "ok" is never printed;
    - test-cleanup: a failing git, and no git on PATH, are both refused before any Terraform or AWS call.
- **P12-R5-04 (NIT) fixed.**
  - `batch-runner/main.tf:89-103` computes the worst case of the deadline path and of the RunTask-error lookup path (950 s). The backstop is now max(bound + 600, deadline path + 60, lookup path + 60).
  - At the 60 s bound that gives 1010 s; at the default 7200 s bound it stays 7800 s.
  - Test: `tests/offline.tftest.hcl:263`, run "backstop_covers_the_lookup_path_at_the_smallest_bound", recomputes the path from the definition's own TimeoutSeconds, Retry values, lookup count and wait.
- **P12-R5-05 (NIT) fixed.**
  - `image_tag_change.tftest.hcl:9` now says `.json`, and `:91` says "five".
  - In `cleanup.sh:15-20` the "List mode" heading is back above its numbered list.
  - New refusal case in test-rollback.sh for the second clause (a key only in "after").
- **P12-R5-06 (NIT) fixed.**
  - `plan_summary` (`common.sh:246-257`) lists replacements of `aws_ecs_task_definition` separately (`SC_PLAN_TASKDEF_REPLACEMENTS`) and leaves them out of `SC_PLAN_DESTRUCTIVE`.
  - Still counted: every other delete or replace, of any type, and a task definition deleted without a replacement.
  - The wording changed in `deploy.sh:36-41,79-80`, `plan.sh:157` and README `:67`.
  - Tests:
    - test-deploy: a routine redeploy (the real 8-change fixture) passes with `allow-destructive: no`; adding an S3 bucket replace, a DynamoDB delete or a task-definition delete is refused;
    - test-plan: a new-image plan is not flagged;
    - test-common: the counts, plus a security-group replace and a task-definition delete that both count.

The README deployment-role table line citations were updated for the shifted lines:
- deploy.sh 219, 229, 233, 238, 258, 260, 262, 264, 267;
- rollback.sh 149, 231, 232, 234;
- run-batch-task.sh and smoke-test.sh unchanged.

FILES CREATED: logs under /Users/ktran/Downloads/cs441/ScholarChain/target/p12-repair-05/: tf-checks.log, shell-checks.log, trivy.log, run-all.log, tests/, hygiene.log, mock-plan-verbose.log, resource-counts.txt, mutation-scripts.log, mutation-terraform.log; the pre-change copy is in before/.

FILES MODIFIED:
- scripts: rollback.sh, cleanup.sh, deploy.sh, plan.sh, lib/common.sh
- script tests: test/fakes/terraform, test/test-rollback.sh, test/test-cleanup.sh, test/test-common.sh, test/test-plan.sh, test/test-deploy.sh
- Terraform: infra/terraform/README.md, envs/course/tests/image_tag_change.tftest.hcl, modules/batch-runner/{main.tf,tests/offline.tftest.hcl}

COMMANDS RUN (final gate, all exit 0):
- `terraform fmt -check -recursive`
- `terraform init -lockfile=readonly` (envs/course, temp copy with the committed lock file): "Reusing previous version of hashicorp/aws from the dependency lock file"; lock file unchanged and identical to the pre-change copy
- `terraform validate` on envs/course and 5 modules: all "Success! The configuration is valid."
- `bash -n` on 31 files: 0 errors
- `shellcheck -x` (0.11.0) on 31 files: exit 0. The first run flagged SC2015 in my new test-rollback.sh line; I fixed it and reran.
- `trivy config --exit-code 1 infra/terraform`
- `scripts/test/run-all.sh`
- mock-plan `terraform test -verbose`
- the mutation runs below

TEST RESULTS (`scripts/test/run-all.sh`, script test files failed: 0):
- test-cleanup 28 checks
- test-common 70 checks
- test-deploy 59 checks
- test-plan 34 checks
- test-rollback 42 checks
- test-run-batch-task 27 checks
- test-smoke-test 35 checks
- test-terraform-offline 47 terraform test runs, including the rollback-fixture derivation check
- test-run-bounded-pipeline-workflow 29 checks
- test-run-bounded-pipeline 36 checks
- test-run-bounded-spark 58 checks
- test-timeout-cleanup PASS

`sbt check` was not run: no application source changed, and the work order forbids sbt this round.

Mutation evidence:
- Script copies against the current tests (`mutation-scripts.log`), each exit 1:
  - pre-change rollback.sh: "expected 'no drift: HEAD at the deployed image_tag ... plans no change'"
  - pre-change deploy.sh: "routine redeploy with allow-destructive: no: expected exit 0, got 1"
  - pre-change plan.sh: fails on the new note wording
  - pre-change common.sh: plan_summary counts fail
  - pre-change cleanup.sh: "cleanup with a failing git: expected a refusal, got exit 0"
  - no-drift refusal skipped: "HEAD differs from what is deployed: expected a refusal, got exit 0"
  - second clause removed: first run exit 0 (the survivor above); after the test fix, exit 1, "state machine update that adds an attribute: expected a refusal, got exit 0"
  - TF env regex back to TF_VAR_*/TF_CLI_ARGS* only: test-common and test-plan fail on TF_WORKSPACE
  - ignored-file check fails open: test-common and test-cleanup fail
  - git removed from cleanup's require_tools: "expected 'required tool not found: git'"
  - task-definition replacements counted again: the routine redeploy fails
  - every task-definition delete exempted: "redeploy plus delete of aws_ecs_task_definition: expected a refusal, got exit 0"
- Terraform (`mutation-terraform.log`), each exit 1 with "backstop_covers_the_lookup_path_at_the_smallest_bound ... fail":
  - pre-change batch-runner with the current tests;
  - backstop back to bound + 600 s;
  - lookup-path term dropped from the backstop.

VALIDATION RESULTS:
- Mock plan (run "defaults"): "Plan: 2 to import, 240 to add, 0 to change, 0 to destroy". Resource types are identical to REPAIR-04.
- The image_tag-change plan still equals the 8-change fixture.
- Hygiene:
  - 12-digit numbers other than 111122223333: 0
  - occurrences of 111122223333: 137
  - e-mail-like strings: 0
  - state or plan files: 0
  - .terraform dirs or lock files under modules: 0
  - gitignored override or auto.tfvars files: 0
  - Terraform environment inputs in this shell: 0

ASSUMPTIONS:
1. The `image_tag` output in state is the deployed tag: it is written by the last apply, and only deploy.sh and rollback.sh apply.
2. An empty no-drift plan, made in the same run right before the target plan, means every change in the rollback plan comes from the image_tag variable.
3. The four extra TF_* inputs come from the Terraform CLI environment-variable documentation (the Terraform MCP server is not connected this session).

RISKS:
1. Guard block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh What: terraform apply/destroy (or wrapper or -auto-approve)". This was a python edit of rollback.sh whose text contained "terraform apply of that plan file". I made the same edits with the Edit tool and did not script around the block.
2. Residuals stated in the README:
   - a rollback still applies HEAD's configuration at the allowed addresses, now proven equal to what is deployed by the no-drift plan;
   - `~/.terraformrc` and `TF_PLUGIN_CACHE_DIR` are not refused.
3. Live checks are unchanged: the first real rollback plan should show an empty no-drift plan and the 8 fixture changes.

MANUAL ACTION REQUIRED:
- Review this diff.
- Make the bootstrap plan and then the full plan from clean commits, sign them, and apply under your own credentials.
- Keep `~/.terraformrc` free of `provider_installation` or `dev_overrides` blocks.
- Do the live checks at the first apply.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of P12-REPAIR-05 (with the completed `sbt check`), then the human gate: format, validate, plan, script syntax checks, security scan, human approval.
