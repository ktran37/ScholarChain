STATUS: DONE. All six items are FIXED. Everything ran offline and cost $0, with no AWS call of any kind. sbt was not run, as the work order says; see BLOCKED-ON EVIDENCE.

OWNER: infra-engineer

WORK ORDER: P13B-B7-FOLLOW-02 items 1-6:
- (1) `check_family_args` enforces the B6 BatchMain argument lists;
- (2) a bounded default command for the embedding worker;
- (3) `max_workers` defaults to 1, as gate decision R6-01;
- (4) the vector widget covers every `vector_call` log group;
- (5) `smoke-test.sh` handles a 202 from `/v1/query` and polls the job;
- (6) R6-02, the stale v1 and Voyage-cost text.
Evidence goes under `scripts/test/evidence/p13b-b7-follow-02/` with a SHA256SUMS. Limits: $0, no AWS, no sbt, territory `infra/terraform/**` and `scripts/**`.

Per item:
- **Item 1: FIXED** (`scripts/run-batch-task.sh`).
  - `check_family_args` is a jq check of the compact args JSON. It runs after the generic checks and before any Terraform output read or AWS call.
  - `loader`: `--snapshot S --run-id R [--max-vectors 1..100000] [--max-seconds 1..86400]`.
  - `entity-resolution`: `--snapshot S --run-id R [--max-pairs 1..10000] [--max-seconds 1..86400]`.
  - Rules, in order:
    - arguments are `--name value` pairs, and an odd count is refused;
    - an unknown name is refused by its position (another family's bound, `-Xmx8g`, `--name=value`);
    - each name at most once;
    - required names are checked;
    - S and R must match `^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$`;
    - integers must match `^[1-9][0-9]{0,8}$`, then the range (no sign, no leading zero, no exponent). This is stricter than BatchMain's `toLongOption`.
  - Messages name the argument, never its value.
  - `embedding` is refused with "the embedding family runs only as the embedding-worker service ...". It stays in `FAMILIES`, so `--family` gives the specific refusal message rather than the generic one.
  - The `entity-resolution` dry run prints a note that BatchMain exits 6 (REFUSED) today.
  - Header, usage and the `scripts/README.md` section are updated, and the TODO is removed.
- **Item 2: FIXED.**
  - `envs/course/variables.tf`: `embedding_worker_command` now defaults to `null`. An override must start with `embedding` and include `--max-receives` and `--max-messages`; an empty list is refused, since an empty command crash-loops (R3-04 c).
  - `envs/course/main.tf`: new `local.embedding_worker_command` = `["embedding","--max-receives","500","--max-messages","2000","--wait-seconds","20","--visibility-timeout-seconds",tostring(var.embedding_visibility_timeout_seconds),"--max-seconds","3600"]`.
  - Cost reasoning (in the comment and the README):
    - Each run handles at most 2000 messages. Texts are at most 8192 characters (`embedding-job-v1`). At the `model-price-table/2` list price of $0.02 per million tokens, free tier not subtracted, that is at most $0.33 of Voyage tokens per run if one token were one character, and about $0.08 at 4 characters per token.
    - Each run lasts at most 1 h of a 0.25 vCPU / 1 GB task. The Fargate price, about $0.012 per hour, is from the public price list and not re-verified.
    - 500 receives allow at least the 200 needed for 2000 messages. SQS costs $0.40 per million requests.
    - The visibility timeout equals the queue's.
    - Total Voyage spend is bounded by what is enqueued, not by these values.
  - Module `embedding-worker`: a new precondition requires the command's `--visibility-timeout-seconds` to equal the queue's `visibility_timeout_seconds`. New outputs: `worker_command` and `max_workers`.
- **Item 3: FIXED, a gate decision.**
  - The `max_workers` default is now 1.
  - `course.tfvars` no longer sets `max_workers = 2`; a comment points to the variable. Without this the tfvars would have overridden the default.
  - The variable description states the gate decision and the revert path: put `max_workers = 2` in `course.tfvars`, only if the human accepts two writers per key or the worker's write becomes atomic.
  - New README row "Embedding worker count (P13B-R6-01): GATE DECISION". It notes that `deployment_maximum_percent = 100` with minimum healthy 0 means a deployment never overlaps two tasks.
  - The capacity row, the "Embedding worker" scaling row and the module comments are updated.
- **Item 4: FIXED.**
  - `modules/observability` has a new variable `vector_call_log_groups`. Its validation requires distinct names starting with `/` and requires the services log group.
  - It builds a multi-SOURCE `local.vector_lg` and a new output.
  - New query: `SOURCE '<g>' | ... | filter event = 'vector_call' | stats count(*) as calls, sum(resultCount) as results, avg(latencyMs) as avgMs, pct(latencyMs, 95) as p95Ms by index, operation, outcome`. The old services-only `event like /vector/ ... by event, status` query is gone.
  - `envs/course` passes the services, loader and embedding-worker groups (B6: those three write `vector_call` lines; entity-resolution uses no vectors).
- **Item 5: FIXED** (`scripts/smoke-test.sh`).
  - On 202 the script checks:
    - `mode == "async"`;
    - the string fields and `statusUrl == /v1/jobs/<jobId>`;
    - that `queryId` matches `^qry-[0-9A-Za-z]{8,64}$`;
    - that `jobId == "job-" + queryId body`;
    - that the `Location` header equals the statusUrl.
  - It then polls `GET /v1/jobs/{jobId}` every 3 s:
    - QUEUED or RUNNING continue;
    - SUCCEEDED breaks;
    - FAILED, TIMED_OUT and CANCELLED die with the job's `error.code: message`;
    - any other state dies.
  - Poll bound: `ceil(--job-max-seconds / 3)` polls and `--job-max-seconds` of wall time. The new option takes 1..900, default 120; the job's own deadline at course values is min(600, 4 x 15 s) = 60 s.
  - Then `GET /v1/jobs/{jobId}/result` is checked like a 200 answer, with the same queryId required.
  - The replay step is unchanged: a SYNC key replays 200 once the job has SUCCEEDED (`QueryService.scala:696-717`).
  - Other codes give "query: HTTP n, expected 200 or 202".
  - The stale "until SecretsManagerTokenSource is implemented" text is corrected.
  - The fake curl has a new hand-off mode: the `async` file, `job-states`, `async-body.json`, `no-location`, `job-error.json`, `job-other-id` and `result.json`. Default behaviour is unchanged.
- **Item 6 (R6-02): FIXED.**
  - `model-call-log-v1` becomes `-v2` in `infra/terraform/README.md` and in the `modules/observability` header, variable and widget comments.
  - "LLM usage" row: `model-price-table/2` prices voyage-4-lite at $0.02 per million tokens, the cost column covers Anthropic and Voyage, the ledger is an upper bound (list price, free tier not subtracted, cache writes at the higher multiplier), and Bedrock is null.
  - "Model output budget" row: it cites `prompts/models/models-v2.md` (price source, and the section "Deployed token cap and timeout") instead of models-v1.
  - A grep of `infra/terraform` and `scripts` finds no `model-call-log-v1` or `models-v1` left.

FILES CREATED:
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-02/`:
  - SHA256SUMS
  - terraform-fmt-check.log, terraform-validate-envs-course.log
  - test-terraform-offline.log
  - run-all.out, run-all-logs/ (17 logs)
  - trivy-config.log, shellcheck.log
  - mutants-terraform.out, mutants/ (baseline, F1, F2, TX1-TX28, summary.txt)
  - mutants-scripts.out, mutants-scripts/ (2 baselines, S1-S15, V9-V20, summary.txt)

FILES MODIFIED:
- scripts/run-batch-task.sh
- scripts/smoke-test.sh
- scripts/README.md
- scripts/test/test-run-batch-task.sh
- scripts/test/test-smoke-test.sh
- scripts/test/fakes/curl
- scripts/test/mutants.sh (S7-S15, V11-V20, TX19-TX28)
- infra/terraform/envs/course/main.tf
- infra/terraform/envs/course/variables.tf
- infra/terraform/envs/course/course.tfvars
- infra/terraform/envs/course/tests/offline.tftest.hcl
- infra/terraform/envs/course/tests/deployment_env.tftest.hcl
- infra/terraform/modules/embedding-worker/main.tf
- infra/terraform/modules/embedding-worker/tests/offline.tftest.hcl
- infra/terraform/modules/observability/main.tf
- infra/terraform/modules/observability/tests/offline.tftest.hcl
- infra/terraform/README.md

COMMANDS RUN (exit status):
- **Format and validate:**
  - `terraform -chdir=infra/terraform fmt -check -recursive -diff`: 0, no output (twice, the second time captured with `script -q`).
  - `terraform -chdir=infra/terraform/envs/course validate -no-color`: 0, "Success! The configuration is valid."
- **Offline Terraform tests:**
  - First try: exit 1. Two asserts compared a `list(string)` with a tuple literal; fixed with `tolist()`.
  - Then exit 0, three times (including the captured run): "PASS: 97 terraform test runs". It was 87; the 10 new runs are 5 in envs/course, 2 in embedding-worker and 3 in observability.
  - The image_tag rollback fixture is unchanged at 8 changes, and the no-drift plan is empty.
- **Script tests:**
  - `bash scripts/test/test-run-batch-task.sh`: the first try exited 1 (a jq scoping bug in `has(.n)`, fixed). Then exit 0, "PASS: 63 checks".
  - `bash scripts/test/test-smoke-test.sh`: 0, "PASS: 79 checks".
  - `bash scripts/test/run-all.sh <evidence>/run-all-logs` (background): 0, "script test files failed: 0" (17 files).
- **Security scan:** `trivy config --exit-code 1 --skip-check-update --skip-version-check infra/terraform`: 0, 0 misconfigurations in all 11 targets.
- **Shell checks:**
  - `bash -n`, one file per call, on run-batch-task.sh, smoke-test.sh, both test files, fakes/curl and mutants.sh: all 0.
  - `shellcheck -x` on the same 6 files: 0, no findings.
- **Mutants:**
  - `bash scripts/test/mutants.sh --log-dir <ev>/mutants test-terraform-offline.sh`: 0, "mutants: 30; killed: 30; problems (survived, not applied, failed baselines): 0".
  - `bash scripts/test/mutants.sh --log-dir <ev>/mutants-scripts test-run-batch-task.sh test-smoke-test.sh`: 0, "mutants: 27; killed: 27; problems ...: 0".
- **Read-only:**
  - grep, find, ls, cat, git diff, pgrep and `caffeinate -w <pid>` (to wait for the background runs): all 0.
  - A `cd` to the evidence directory did not persist, so `find . ... -exec shasum` hashed the whole repository instead. It was read-only and its output was discarded; I reran it with the repo-relative evidence path.
  - `shasum -a 256 -c --quiet SHA256SUMS`: 0.
- aws-docs MCP and aws-api MCP: not used.

TEST RESULTS:
- Offline Terraform: 97 of 97 runs pass.
- Script tests: 17 of 17 files pass (run-batch-task 63 checks, smoke-test 79).
- Mutants: 57 of 57 killed:
  - V11-V20: required, duplicate and unknown names; identifier pattern; upper bound; strict integer form; max-vectors and max-pairs bounds; embedding accepted; ER note.
  - S7-S15: 202 handling, poll bound, failed job, result not read, other query's result, other query's job, Location, `--job-max-seconds` range, no sleep.
  - TX19-TX28: no command, visibility not from the variable, per-run bound 10x, an override without the required bounds, the module precondition, the `max_workers` default of 2, and the vector widget's source, grouping, filter and worker group.
  - The earlier F1, F2, TX1-TX18, S1-S6, V9 and V10 are also still killed.
- `sbt check` was not run (work order: build-engineer's sbt is running). No Scala file was changed by me.

VALIDATION RESULTS:
- fmt clean; validate valid; trivy 0 findings (the AVD-AWS-0036 ignore still covers the worker task definition); shellcheck and `bash -n` clean.
- Evidence check before hashing:
  - the only 12-digit numbers are 111122223333 (the AWS documentation example) and 127311923021 (the public ELB account);
  - every ARN uses 111122223333;
  - no e-mail address (grep exit 1).
  - The logs carry ANSI codes, `^D` from `script`, and temporary paths under /private/var/folders.
- SHA256SUMS (87 files, repo-relative paths, verified with `shasum -c`): sha256 `9569c7cd14973e3e0c6297c238cb8433cf430a3557a36a5fcbc2067453b9a929`. Key files:

| File | sha256 |
|---|---|
| test-terraform-offline.log | `a804a1fe…39de` |
| run-all.out | `085a9ff1…f4b5` |
| mutants/summary.txt | `a4036535…7f7` |
| mutants-scripts/summary.txt | `9fb4c08f…fc6` |
| trivy-config.log | `1f23873b…43c` |
| terraform-validate-envs-course.log | `449abd15…8481` |
| terraform-fmt-check.log and shellcheck.log (both contain only `^D`) | `349fa649…cb2a` |

Expected extra plan changes, from code reading only; no plan was run against AWS:
- `module.embedding_worker.aws_ecs_task_definition.worker`: replace (the container gains `command`). As a result, `module.embedding_worker.aws_ecs_service.worker` updates in place.
- `module.embedding_worker.aws_appautoscaling_target.worker`: update in place (`max_capacity` 2 -> 1).
- `module.embedding_worker.aws_appautoscaling_policy.backlog`: update in place (`scaling_adjustment` 2 -> 1).
- `module.observability.aws_cloudwatch_dashboard.runtime`: update in place (the vector widget query and title).
- No new resource, no destroy of any stateful resource, and no IAM change. The script changes do not affect the plan.
- Cost: $0 at rest; at most one worker task, only while messages are queued.

ASSUMPTIONS:
1. The B6 argument lists and the vector_call log groups are as stated in the B6 report and in `BatchMain.scala`, which I read without editing.
2. Each per-run bound in the worker command makes BatchMain exit 0, and so does the first empty receive (`stopAfterEmptyReceives = 1`). ECS then restarts the task while the desired count is above 0, and each start is billed at least one Fargate minute.
3. The token bound of one character per token is a deliberate overestimate for Latin-script text. The Fargate price is not re-verified.
4. A handed-off synchronous query keeps `IdempotencyMode.SYNC`, so the replay after SUCCEEDED is 200 (`QueryService.scala:518, 714`).
5. Logs Insights accepts `sum(resultCount)` and `pct(...)` in the multi-SOURCE dashboard form; not executed live.

RISKS:
- A Stop hook block repeated at each stop, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: build.sbt project/src/test/scala/VersionLedgerSpec.scala project/ClasspathFence.scala Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." Those are build-engineer's in-progress files. I did not run sbt, as the work order says, and did not touch the marker.
- No guard or permission block happened. No Bash command contained "secret", "credentials" or ".key"; secret-related paths were only read with Read.
- With one worker the queue drains at one task's speed (Phase 15 Experiment C).
- The ECS deployment circuit breaker's handling of a task that exits 0 repeatedly is not verified live.
- The `entity-resolution` one-off still exits 6 by design.
- Neither widget query has run live.

MANUAL ACTION REQUIRED:
- At the Part B gate the human confirms or reverts R6-01 (`max_workers = 1`; README "Embedding worker count" row) and accepts the worker command bounds.
- After apply, the human checks the vector-call and model-call widget queries once in the console.
- Any plan or apply is the human's.

BLOCKED-ON OWNER: none for this order.
- Still open for others: entity-resolution-engineer, the held-out firewall (B6), after which ER exits 6 no more.
- build-engineer: the services Main-Class (B6).

BLOCKED-ON EVIDENCE: a fresh `sbt check` of the combined tree. It was not run here because the order forbids sbt while build-engineer's run is in progress.

NEXT GATE: code-reviewer re-review of P13B-B7-FOLLOW-02 (items 1-6, R6-01 and R6-02). Then the Part B human gate: the R6-01 decision, the plan and cost review including the expected changes above, and a fresh `sbt check`.
