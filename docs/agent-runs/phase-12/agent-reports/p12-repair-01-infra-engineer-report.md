# P12-REPAIR-01 infra-engineer report (saved by the orchestrator, verbatim)

STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P12-REPAIR-01 (P12-WO-05 round 1). Fix code-reviewer findings P12-R1-01 to -17, writing only `infra/terraform/**` and `scripts/**`, with no AWS call, no apply/destroy/import, no sbt and no account ID, e-mail or secret value in any file. Add committed offline tests and show that the 01 and 02 positive-path tests fail on the pre-fix code. Rerun fmt, validate, `bash -n`, `shellcheck -x`, trivy and every test.

All 17 findings are fixed or justified below. Every gate command exits 0, and all 10 script test files pass (the 7 new files run 170 checks).
- Two findings need more than offline work: 04 waits on a human decision (the 0-task default), and the RunJobFlow half of 08 can only be confirmed on a live cluster.
- I made no AWS call. I used `mcp__aws-docs` for documentation.
- The pre-fix copy of `scripts/` and `infra/terraform/` is in `target/p12-repair-01/before/` (gitignored).

FINDINGS:
- **P12-R1-01 MAJOR, fixed.** `scripts/lib/common.sh:98` `require_source_sha`: the record's `git-sha` is the commit the plan was made from. HEAD must be that commit or a descendant whose only changes (`git diff --no-renames -z`, :109) are under `docs/agent-runs/`.
  - Uses in `scripts/deploy.sh`: :101 (source binding), :134 (plan `image_tag` must equal the record SHA), :177 (image built, labelled and tagged with the record SHA).
  - `deployment.json` now records both `gitSha` and `headSha`.
  - `rollback.sh` and `cleanup.sh` share only `check_record_file`. Their records are already satisfiable once committed: they bind the environment plus target SHA or destroy-count, not HEAD. The tests prove it, and the reason is documented at `scripts/rollback.sh:25-28`.
  - `plan.sh:121` prints the `git-sha` a record quotes and flags a dirty tree as not approvable.
- **P12-R1-02 MAJOR, fixed.** `scripts/smoke-test.sh:165` sends all three `output` booleans.
  - The header (:2-52) cites file:line for every route, header and field: `/healthz` and `/readyz` (Routes:145-174), the Content-Type check (Routes:36-43), `Idempotency-Key` count and format (Routes:59-64, QueryService:227-232), the body rules (QueryCommand:76-110, 199-269, 305-310), `queryId` form (CollaborationWorkflow:911-915, IdFormat:64), `claims[].evidenceIds` (AnswerModel:149-156, IdFormat:63), `Idempotency-Replayed` (Views:19-22), evidence route and scopes (Routes:102-112, Auth:16, 21), error contract (HttpTypes:157-171) and 401 challenge (Auth:173-183).
  - The 401 check now also requires `retryable == false` and a `WWW-Authenticate: Bearer` header.
  - CloudFront does forward `Authorization` on GET. The AllViewerExceptHostHeader policy forwards every viewer header except Host: https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/using-managed-origin-request-policies.html
- **P12-R1-03 MAJOR, fixed.** New committed tests in `scripts/test/` (fake `aws`, `terraform`, `curl`, `docker`, `sbt` and `sleep` in `scripts/test/fakes/`; real git in a throw-away repository), listed under TEST RESULTS.
  - The input contract cannot be checked against the JSONata `Validate` state offline: there is no JSONata evaluator here, adding one is a new third-party dependency, and `states:TestState` is an AWS call. The test instead reads the `Validate` block from `workflow/main.tf` and checks that its referenced fields equal the fields the script emits, and that its attempt, snapshot, argument-count and key-prefix bounds equal the script's constants.
- **P12-R1-04 MINOR, fixed in code; the override waits for the human.**
  - `infra/terraform/README.md:74` adds a deviation row marked "PROPOSED override of decision 6, pending human decision".
  - `deploy.sh:130` refuses a plan that lowers the autoscaling min/max or `desired_count` of a running service unless the record says `allow-scale-down: yes`. This is a new required record key; detection is `common.sh:175` `plan_scale_down`, and `plan.sh` also warns.
- **P12-R1-05 MINOR, fixed.** `modules/data-lake/main.tf:48` removes the expiry on `curated/hadoop/`. Lines 32-46 check every other expiring prefix against `S3Layout.scala`: `graph/neptune-load` (staging), `logs/`, artifact `bounded-run/` and noncurrent versions stay expiring, and none of them is read by evidence or by the runtime. README:75 has the same list.
- **P12-R1-06 MINOR, fixed.** `modules/workflow/main.tf:185` and :211: `s3:DeleteObject` only on `*/_temporary/*`, `*_$folder$`, `*/part-?????` and `*/part-*-*-*-*-*-*`. Those are the names the committers and the two `renameParts` functions (LoaderExport:233-246, Export:199-217) delete; no finished output name matches.
  - Committer behaviour: https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-spark-committer-reqs.html
  - A literal `$` in IAM is safe: https://docs.aws.amazon.com/IAM/latest/UserGuide/reference_policies_variables.html
  - README:76 documents it.
- **P12-R1-07 MINOR, fixed in part, rest justified.** `modules/runtime/main.tf:640` removes `runtime-task` from the roles the deployer may pass.
  - Tying each role to its task family is not possible: for `ecs:RunTask` the only `iam:PassRole` condition key is `iam:PassedToService` (https://docs.aws.amazon.com/service-authorization/latest/reference/list_amazonelasticcontainerservice.html). See `identity/main.tf:115` and README:77.
- **P12-R1-08 MINOR, fixed.** `workflow/main.tf:288` adds an `elasticmapreduce:ResourceTag/ManagedBy=step-functions` condition, which both actions support (https://docs.aws.amazon.com/service-authorization/latest/reference/list_amazonelasticmapreduce.html).
  - A second statement (:299) with a RequestTag condition covers RunJobFlow, when the new cluster's tags are still request tags.
  - Unverified live: whether EMR evaluates the request tags this way at create time.
- **P12-R1-09 MINOR, fixed.** `scripts/cleanup.sh`:
  - Before any change, read-only list calls refuse while a RUNNING execution, an active cluster tagged Project=ScholarChain or a RUNNING one-off task exists (:181).
  - The destroy is previewed on a state copy (:167), and the count is compared with the record (:195) before any `state rm` (:202).
  - The real destroy plan must then match the preview in count and addresses (:213-215).
- **P12-R1-10 MINOR, fixed.** `modules/foundation/main.tf:168` and :178: `prevent_destroy = true` on the read-only role and its attachment.
  - `deploy.sh:124` refuses any plan deleting a role named ScholarChainReadOnly, matched by value so a moved address is caught. No record can allow it.
  - README:177 "Read-only role" documents the `removed { lifecycle { destroy = false } }` step a refactor must use.
- **P12-R1-11 MINOR, fixed.** `workflow/main.tf:400`: `price-capacity-optimized`. The reviewer was right; the valid values are lowercase and hyphenated (https://docs.aws.amazon.com/emr/latest/APIReference/API_SpotProvisioningSpecification.html).
- **NIT 12, fixed.** `deploy.sh:121` shows the full plan (`show_plan_text`, `common.sh:210`) before the apply.
- **NIT 13, fixed.** `tf_init` (`common.sh:201`, `-lockfile=readonly`) is used in `deploy.sh:119`, `rollback.sh:91`, `cleanup.sh:79` and `plan.sh:94`.
- **NIT 14, fixed.** `envs/course/variables.tf:144`: `service_min_tasks` must be a whole number from 1 to `service_max_tasks`; `service_max_tasks` must now also be whole.
- **NIT 15, fixed.** `observability/main.tf:150`: unquoted `TableName=<prefix>`. A quoted value is an exact match and matched no table (https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/search-expression-syntax.html).
- **NIT 16, fixed.** `run-bounded-pipeline.sh:131` and :397-400: workflow `--attempt` must be 1..99. Two checks I added on top of the request, because the same `Validate` state would reject them after the start: snapshot at most 64 characters (:402) and no `.` segment in a jar key (:423).
- **NIT 17, documented.** README:78-79: nothing bounds concurrent executions or one-off tasks, and EMR has no SecurityConfiguration.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/lib.sh, query-contract.sh, query-validate.jq, run-all.sh
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/test-common.sh, test-plan.sh, test-deploy.sh, test-rollback.sh, test-smoke-test.sh, test-cleanup.sh
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/fakes/aws, terraform, curl, docker, sbt, sleep
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/emr/test-run-bounded-pipeline-workflow.sh

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/lib/common.sh, deploy.sh, plan.sh, rollback.sh, smoke-test.sh, cleanup.sh, run-bounded-pipeline.sh (all under scripts/), scripts/emr/README.md
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/README.md
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/envs/course/main.tf (comment), envs/course/variables.tf
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/modules/foundation, data-lake, workflow, runtime, identity (comment), observability (each main.tf)

COMMANDS RUN (logs in /Users/ktran/Downloads/cs441/ScholarChain/target/p12-repair-01/):
- `rsync` of scripts/ and infra/ into target/p12-repair-01/before/: exit 0.
- `terraform fmt -recursive` (write): exit 0, rewrote modules/observability/main.tf. Then `terraform fmt -check -recursive`: exit 0.
- `terraform validate` (envs/course): exit 0.
- `bash -n` and `shellcheck -x` on 28 files: exit 0. An earlier shellcheck run exited 1 on SC2015/SC2016 info notes; I fixed them.
- `trivy config --exit-code 1 infra/terraform`: exit 0.
- `bash scripts/test/run-all.sh target/p12-repair-01/tests`: exit 0.
- New tests run against the pre-fix scripts (`SC_TEST_SCRIPTS_SRC=target/p12-repair-01/before/scripts`): each exits 1, as expected.
- `query-contract.sh` on QueryCommand.scala: exit 0, after two fixes to the script.
- Hygiene greps: no 12-digit number except the AWS documentation example 111122223333 (in test fakes only), no e-mail address, no state or plan file.
- One Bash call was blocked by the guard (RISKS).

TEST RESULTS (real output, `target/p12-repair-01/run-all.log`):
```
PASS test-cleanup: PASS: 17 checks (scripts/cleanup.sh; offline, fakes only)
PASS test-common: PASS: 38 checks (scripts/lib/common.sh; offline, fakes only)
PASS test-deploy: PASS: 30 checks (scripts/deploy.sh; offline, fakes only)
PASS test-plan: PASS: 17 checks (scripts/plan.sh; offline, fakes only)
PASS test-rollback: PASS: 15 checks (scripts/rollback.sh; offline, fakes only)
PASS test-smoke-test: PASS: 24 checks (scripts/smoke-test.sh; offline, fakes only)
PASS test-run-bounded-pipeline-workflow: PASS: 29 checks (run-bounded-pipeline.sh workflow --execute and direct widening; offline, fakes only)
PASS test-run-bounded-pipeline: PASS: 36 checks (server-side step timeout and idle auto-termination are planned, built and verified; no AWS call)
PASS test-run-bounded-spark: PASS: 58 checks; no AWS CLI call was made
PASS test-timeout-cleanup: PASS: failed waiter retries cleanup without claiming termination; successful waiter confirms termination
script test files failed: 0 (logs in target/p12-repair-01/tests)
```
What each new test covers:
- **test-common.sh:** env checks; every record-file refusal; `record_value`; `require_source_sha` (HEAD itself, docs-only descendant, script change, rename trick, unknown SHA, non-ancestor); clean tree; plan summary; scale-down cases; protected deletes matched by value; caller role (prints no account ID); `tf_init` flags.
- **test-plan.sh:** exact plan arguments; fmt, init and validate; sha256 and git-sha lines; destructive, protected-role, scale-down and dirty-tree notes; refusals before any Terraform or AWS call; non-read-only caller refused.
- **test-deploy.sh:** positive dry run and positive `--execute` (push, revision check, smoke) with the record committed after the plan; image tagged with the source SHA; full plan shown before apply; token never on a command line; no re-push of an existing tag; 19 refusals including stale HEAD, wrong `image_tag`, destructive, read-only role and scale-down.
- **test-rollback.sh:** a committed record passes the dry run and `--execute`; plan restriction; refusals.
- **test-smoke-test.sh:** the fake service applies the contract read from QueryCommand.scala; all six steps pass; token hygiene; input refusals; each failure path.
- **test-cleanup.sh:** `prevent_destroy` present; list mode leaves the real state unchanged; out-of-state blockers listed and refused; count checked before `state rm`; execute order and result.
- **test-run-bounded-pipeline-workflow.sh:** start, poll and output checks; failure paths; refusals before start; `Validate` fields and bounds tie; `--env course` and `m6g.xlarge` on the direct engine.

Evidence that the 01 and 02 positive paths fail on the pre-fix code:
```
== test-deploy against the PRE-FIX scripts
exit=1
FAIL: dry run: expected exit 0, got 1: ::step:: check inputs
::fail:: record git-sha differs from HEAD 019e95a16d089472b9eb49df7915fd241fa3b121
== test-smoke-test against the PRE-FIX scripts
exit=1
{"error":"INVALID_FIELD","message":"$.output.includeScores: is required",...}
::fail:: query: HTTP 400, expected 200
```
- The pre-fix `cleanup.sh` fails its list mode against the fake that mimics `prevent_destroy` ("terraform plan -destroy failed").
- The pre-fix pipeline script accepts `--attempt 100` ("expected a refusal, got exit 0").
- `sbt check`: not run. The work order forbids it, the orchestrator is running it now, and no Scala file changed.

VALIDATION RESULTS:
```
## terraform fmt -check -recursive (infra/terraform)
exit=0
## terraform validate (envs/course)
Success! The configuration is valid.
exit=0
bash -n: 28 files, 0 errors
shellcheck -x (28 files) exit=0            (shellcheck 0.11.0)
trivy config --exit-code 1 infra/terraform: exit=0 (trivy 0.76.2); Misconfigurations 0 for envs/course and modules/data-lake, dynamodb, foundation, identity, neptune, runtime, workflow
```
- Plan: not run (no AWS calls this round). By code, no resource is added or removed: the resource count is unchanged, the changes are IAM statements, one lifecycle rule, a dashboard expression, lifecycle blocks and variable validations. The cost estimate is unchanged ($0 change). Nothing exists yet, so nothing is destroyed or replaced.

ASSUMPTIONS:
1. No build, image or Terraform root reads `docs/agent-runs/**`, so a HEAD that differs from the approved commit only there builds and plans the same as that commit.
2. The `DeleteObject` patterns follow the commit behaviour in the AWS docs and the two `renameParts` functions. The Spark checkpoint directory is not under these prefixes.
3. The unquoted SEARCH `TableName=scholarchain-course` matches all 18 tables, by the documented composite-token rule (table names are lowercase).
4. Running `apply` through the fake `terraform` in the tests is allowed: the fake touches only files in a temp directory.

RISKS:
- Guard block, verbatim:
  ```
  PreToolUse:Bash hook error: ["$CLAUDE_PROJECT_DIR"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh
    What: terraform apply/destroy (or wrapper or -auto-approve)
    Why: Only a human, after reviewing the plan and cost, may change live infrastructure.
    Instead: Ask infra-engineer for terraform fmt/validate/plan output; the human runs apply. Deployment goes through deploy-engineer and scripts/deploy.sh after approval.
  ```
  - The blocked call was a python heredoc that edited the text of `cleanup.sh`, and that text contained Terraform destroy wording. It ran no Terraform.
  - I did not retry it in Bash. I made that and every later file edit with the Edit or Write tool, which do not check content. Review whether you accept that.
- `prevent_destroy` makes a plain `terraform destroy` and `plan.sh --destroy` fail on purpose; the only teardown path is `cleanup.sh`. Protection after a refactor depends on the `removed` block step (prose) and on the `deploy.sh` check (bypassed by a hand-run apply).
- The deploy record format changed: `allow-scale-down` is a new required key.
- Accepted residual: the deployer can run any of the three batch families under any batch role, or push its own batch image, and so holds the loader role's permissions.
- The fakes model AWS, Terraform and the service. JSONata validity, the RunJobFlow tag condition and the EMR delete scope are confirmed only by a live run.
- The 0-task default is still a deviation from decision 6 until the human decides.

MANUAL ACTION REQUIRED:
1. Human: accept or reject the PROPOSED 0-task override of decision 6 (README:74).
2. Human: run `scripts/plan.sh --env course` with credentials Terraform can load, and give the redacted output to the reviewer.
3. Human: review the new record keys and the teardown flow (README:148-202) before any apply.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: the `terraform plan` output (human step); the full `sbt check` output (orchestrator); live confirmation of findings 06 and 08 and of the JSONata definition at the first approved run.
NEXT GATE: code-reviewer re-review (P12-WO-04 round 2) with the plan output and the full `sbt check`, then human sign-off of the plan before any apply.
