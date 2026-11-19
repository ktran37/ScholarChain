STATUS: DONE. Work order items 1-9 are done. As the order directs, the per-family argument lists in item 9 are a documented TODO because B6 has not run. `sbt check` was not run because the order forbids it (see BLOCKED-ON EVIDENCE).

OWNER: infra-engineer

WORK ORDER: P13B-B7. Make Terraform and the scripts follow the P13B-B3 config contract and the batch image:
- per-task provider switches and key IDs that match each role's Secrets Manager grant;
- the SCHOLARCHAIN_QUEUES_* names;
- config_key for QueryJob and IdempotencyKey;
- stop setting MODEL_ENDPOINT_SECRET_ID;
- the comment and trivy updates;
- a test that deployments set no endpoint override, base URL or localhost URL;
- package.sh builds the batch image, and deploy.sh pushes it;
- run-batch-task.sh sends [family, args...].

$0 cost and no AWS call.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/envs/course/tests/deployment_env.tftest.hcl (applies to the mock provider and checks every task's environment values)

FILES MODIFIED:
- Terraform, all under /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/:
  - modules/runtime/main.tf
  - modules/runtime/tests/offline.tftest.hcl
  - modules/embedding-worker/main.tf
  - modules/embedding-worker/tests/offline.tftest.hcl
  - modules/dynamodb/main.tf
  - modules/identity/main.tf
  - modules/identity/tests/offline.tftest.hcl
  - modules/batch-runner/main.tf
  - modules/batch-runner/tests/offline.tftest.hcl
  - envs/course/main.tf
  - envs/course/variables.tf
  - envs/course/tests/offline.tftest.hcl
  - README.md
- Scripts, all under /Users/ktran/Downloads/cs441/ScholarChain/scripts/:
  - package.sh
  - deploy.sh
  - run-batch-task.sh
  - README.md
  - test/test-package.sh
  - test/test-deploy.sh
  - test/test-run-batch-task.sh
  - test/test-terraform-offline.sh
  - test/lib.sh
  - test/fakes/docker
  - test/fakes/aws
  - test/mutants.sh
- Scripts that changed for image push: deploy.sh now pushes and requires both images. rollback.sh pushes nothing and is unchanged.

COMMANDS RUN (each Bash call held one command):
- Baseline and final checks:
  - baseline `trivy config --exit-code 1 --skip-check-update infra/terraform`: exit 0
  - `terraform fmt -recursive -diff`, then `fmt -recursive`, then the final `terraform fmt -check -recursive`: all exit 0
  - `terraform -chdir=envs/course validate`: exit 0, run 3 times, the last after the final edit
  - `bash scripts/test/test-terraform-offline.sh`:
    - the first run exited 1, because the plan-time asserts on computed values were unknown;
    - I moved those value asserts to the new apply-based test file;
    - the next 2 runs exited 0.
- Fail-before evidence:
  - copied HEAD with `git archive ... -o <scratch>/head.tar HEAD infra/terraform scripts` and `tar -xf`, then copied in the new test files with `cp`;
  - in that copy, ran `terraform init -backend=false -plugin-dir=<local providers>` and `terraform test` for runtime and for batch-runner. Both exited 1 as expected: `task_model_env` and `fixed_by_terraform` failed. One more call with an unsupported `-run` flag also exited 1.
- Script tests:
  - `test-run-batch-task.sh`: exit 1 once (a stale `--command-json` test call, which I fixed), then exit 0 twice;
  - `test-package.sh`: exit 129 once (`git revert -q` is not a valid flag, fixed), then exit 0 four times;
  - `test-deploy.sh`: exit 0;
  - `test-doc-citations.sh`: exit 0.
- Lint and syntax:
  - `shellcheck -x` on the 11 changed scripts, and again on package.sh and run-batch-task.sh after later edits: exit 0;
  - `bash -n` on each of the 11 changed scripts, and again on run-batch-task.sh and package.sh after later edits: exit 0.
- `bash scripts/test/run-all.sh <scratch>`: exit 0, run twice, the last at the end.
- `trivy config ... infra/terraform` (with `--quiet` on the second run): exit 0, run twice.
- Mutation tests:
  - `scripts/test/mutants.sh --log-dir <scratch>/mutants test-package.sh test-run-batch-task.sh test-deploy.sh test-doc-citations.sh` (in the background): exit 1, 25 mutants, 24 killed, V2 survived;
  - after the fix, `mutants.sh --log-dir <scratch>/mutants-package test-package.sh`: exit 0, 7 of 7 killed.
- Read-only: `git status`, `git diff`, `find`, `ls`, `grep`, `sed -n`, `cat` of the mutant summary.
- No sbt, no `terraform plan` against AWS, no apply or destroy, no AWS CLI and no aws-api MCP call. The aws-api MCP server was not connected in this session anyway.

TEST RESULTS (real output):
- `test-terraform-offline.sh`: `PASS: 65 terraform test runs (mock provider: plans, plus one apply to the mock provider in image_tag_change and one in deployment_env; no AWS call)`.
  - The new runs passed: deployed_task_environments; defaults with the new asserts; secret_id / provider_switch / endpoint_override / base_url / localhost_queue in app_config refused; worker_command_of_another_family_refused; runtime task_model_env plus 5 refusals; embedding-worker worker_task, worker_command_not_the_embedding_family_refused, worker_provider_switch_in_common_env_refused, worker_localhost_queue_refused; identity scoped_image_push; batch-runner fixed_by_terraform with the new command[0] = family assert.
  - The rollback fixture is unchanged: "image_tag change plans exactly the 8 changes of the rollback fixture".
- Fail-before:
  - HEAD runtime: `run "task_model_env"... fail`. The services env diff was actual `{}` against the expected 5 keys, and HEAD batch tasks carry `SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID`.
  - HEAD batch-runner: `Failure! 7 passed, 1 failed.` The failing assert was "P13B-B7: the command's first element ... must be the input's family".
- run-all.sh, final: every file PASS ("script test files failed: 0"):
  - test-deploy 88 checks
  - test-package 28
  - test-run-batch-task 33
  - test-doc-citations 3
  - test-rollback 50
  - test-terraform-offline 65 runs
- Mutants:
  - the first run reported "mutants: 25; killed: 24; problems ...: 1": V2 survived ("the batch image is built from the services Dockerfile"). I fixed package.sh so the manifest records the sha256 of the Dockerfile actually in the build context.
  - The rerun reported "mutants: 7; killed: 7; problems ...: 0" (G1-G4, V1-V3).
  - The other new mutants were killed in the first run: V4-V10, plus the re-anchored D4 and N21.
- `sbt check`: not run (forbidden by the work order; build-engineer runs sbt). No test needed sbt: lib.sh puts the fake sbt on PATH, and smoke-local.sh is not in run-all.

VALIDATION RESULTS:
- fmt -check: exit 0. validate: "Success! The configuration is valid." trivy: 0 misconfigurations in all 11 targets, offline (`--skip-check-update`, local cache). bash -n and shellcheck -x are clean.
- Per-task environment after the change. Every task also gets the common env:
  - all 18 `SCHOLARCHAIN_DYNAMO_DB_*` names (including `_QUERY_JOB=scholarchain-course-query-job` and `_IDEMPOTENCY_KEY=scholarchain-course-idempotency-key`);
  - `SCHOLARCHAIN_SERVICES_MODE=deployed`.

  | Task (role) | LLM_PROVIDER | EMBEDDING_PROVIDER | *_SECRET_ID set | QUEUES_* | Role's GetSecretValue |
  |---|---|---|---|---|---|
  | services (runtime) | anthropic | voyage | API_TOKEN, ANTHROPIC_API_KEY, VOYAGE_API_KEY | none | api-token, anthropic, voyage |
  | loader (loader) | - | voyage | VOYAGE_API_KEY | none | voyage |
  | embedding one-off (embedding) | - | voyage | VOYAGE_API_KEY | none | voyage |
  | entity-resolution (ER) | anthropic | - | ANTHROPIC_API_KEY | none | anthropic |
  | embedding-worker (worker) | - | voyage | VOYAGE_API_KEY | EMBEDDING_QUEUE_URL, EMBEDDING_DLQ_URL | voyage |

  - No task sets `SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID`, `SCHOLARCHAIN_AWS_ENDPOINTS_*`, `*_BASE_URL`, a localhost URL, or the old `EMBEDDING_QUEUE_URL` / `EMBEDDING_DLQ_URL`.
  - The role grants and the env are built from one map (`role_secrets` in modules/runtime). The tests also cross-check each task's `*_SECRET_ID` values against its role policy's GetSecretValue resources.
  - `app_config`, and the `config_env` variables of runtime and embedding-worker, now refuse `secrets.*`, `queues.*`, `awsEndpoints.*`, `*.baseUrl`, the two provider switches and localhost URLs.
- Producers (item 2): no ECS task produces embedding jobs.
  - The job queue policy denies SendMessage to every principal except the submitter role, and no task definition runs as that role.
  - So only the worker (the consumer) gets the queue URLs. The producer is the submitter role: a human with MFA in Experiment C, who reads the `embedding_queue_url` output.
- IAM comparison with the B4 adapters: the B4 report (`agent-reports/p13b-b4-storage-engineer-report.md`) does not exist, so a full comparison was not possible. From the B4 work order:
  - Secrets Manager reads match the table above.
  - SQS consume is granted to the worker role only. No ECS role can SendMessage.
  - Neptune: runtime has read only; loader has the loader-job and write actions.
  - S3 Vectors: runtime has Query and GetVectors; loader and embedding have Put, Get and List.
  - DynamoDB: runtime has read on all tables and write on QueryJob, IdempotencyKey, QuerySession and EvidenceBundle, with no DeleteItem.
  - Any adapter call outside these lists needs a later IAM change.
- Deploy role (identity module): ECR push and DescribeImages now cover the services and batch repositories only (asserted by the test).
- Expected plan changes, from code reading and the offline plan; not planned against AWS:
  - replaced (new revisions): the 5 ECS task definitions (services, loader, embedding, entity-resolution, worker);
  - in-place updates: the 2 ECS services, the batch-task state machine definition, the deployer role policy and role description, and the runtime-module task role policies only if their JSON differs (the resource lists are the same as before);
  - no stateful resource is replaced or deleted, and `config_key` is not a resource attribute.
- Cost: $0 for this change itself. The batch image adds ECR storage, about $0.10 per GB-month from public ECR pricing (not checked in the account). Up to 5 kept images of roughly 0.3 GB is about $0.15/month or less. This is an estimate.

ASSUMPTIONS:
1. Least-privilege reading of "no task carries a key ID its role cannot read": I removed `secrets.apiTokenSecretId` from the common env. The services task still gets it; the batch tasks and the worker no longer do. B6's `BatchMain` must not require it.
2. "Producer" means an ECS task allowed to SendMessage. Under the current queue policy none exists.
3. New manifest format: `manifestVersion 2`, with a `batchImage` object next to `image`. Each records its Dockerfile sha256 and the services jar sha256. deploy.sh refuses version-1 manifests.
4. `--command-json` is replaced by `--args-json`, and the command is `[family] + args`. At most 63 arguments are allowed, because the state machine allows 64 command elements. Per-family rules are a TODO stub in `check_family_args`.
5. The batch-task state machine now also requires `command[0] == family`. `embedding_worker_command` must be empty or start with `embedding`.
6. I added `#trivy:ignore:AVD-AWS-0036` to the runtime services and batch task definitions with the ARN justification. Trivy does not flag them today, because it does not evaluate the for-expression names.

RISKS:
- No hook or permission block happened in this run. The aws-api MCP server failed to connect, but it was not needed.
- Security change for human review: the deployment role gains ECR push and DescribeImages on the batch repository (Sids renamed to PushImages and LookUpImages).
- B6 conflict: B6 plans the `embedding` family as the SQS worker. Only the worker role may consume the queue; the one-off `embedding` task role cannot (the queue policy denies it). Either B6 runs that family only in the worker service, or the human approves an IAM and queue-policy change.
- rollback.sh checks only the services target image. Rolling back to a SHA that was deployed before B7 would point the batch task definitions at a batch tag that does not exist. This is not fixed here.
- Until B6 ships `BatchMain`, the batch image cannot run (its ENTRYPOINT class is missing), and the worker command default is empty.
- A local `docker build` was not run. package.sh was exercised only with the fakes.

MANUAL ACTION REQUIRED:
- The human reviews the IAM change (deployer push to the batch repository) and decides whether any ECS task should produce embedding jobs. That would need a SendMessage grant and a queue-policy exception.
- Before any apply, the human runs a real `plan.sh` with a cost and destruction review. The expected result is 5 task-definition replacements and nothing stateful.
- The human applies through deploy.sh. Agents do not.

BLOCKED-ON OWNER:
- service-engineer (P13B-B6): the BatchMain argument lists per family, needed to finish `check_family_args` and `embedding_worker_command`, and confirmation that BatchMain does not need `apiTokenSecretId` and runs `embedding` as the SQS worker service only.
- storage-engineer (P13B-B4): the report with the actions each live adapter needs, for the IAM comparison.

BLOCKED-ON EVIDENCE:
- `sbt check` was not run (the order forbids it while build-engineer runs sbt). No Scala or build files were changed.
- The B4 report is missing.
- No AWS plan was made, by instruction, so the plan list and cost above are not verified against the account.

NEXT GATE: code-reviewer review of P13B-B7. Then the B7 follow-up for the per-family arguments after B6. Then the human gate: plan review with cost and the IAM change, and the human applies.
