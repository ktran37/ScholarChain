# ScholarChain infrastructure (Terraform)

Owner: `infra-engineer`. Phase 12 work order: `docs/agent-runs/phase-12/work-orders/prompt.md`, as
changed by the human decisions 1-12, the second correction (items 13-32), overrides O1-O10 and
interpretations I1-I5 in `docs/agent-runs/phase-12/run-status.md`. Agents plan; only a human
applies (`CLAUDE.md` rule 6).

## Layout

```text
infra/terraform/
  envs/course/                 the only root (environment "course")
    versions.tf                Terraform >= 1.16.0, < 1.17.0; hashicorp/aws = 6.73.0
    providers.tf               us-east-1; default tags; caller identity and partition data sources
    main.tf                    module wiring, the import blocks, config-v1 environment mapping
    variables.tf, outputs.tf
    course.tfvars              committed values: no secret, no e-mail address, no account ID
    .terraform.lock.hcl        provider lock (committed)
    tests/offline.tftest.hcl   offline plan with a mock provider (scripts/test/test-terraform-offline.sh)
  modules/
    foundation/                alert SNS topic, two budgets, optional cost-allocation tags, imported read-only role
    network/                   VPC (2 AZs), subnets, route tables, S3 and DynamoDB gateway endpoints, flow logs, security groups
    identity/                  Secrets Manager entries (metadata only), deployment role (non-Terraform steps only)
    data-lake/                 seven S3 buckets with policies, encryption, versioning, lifecycle, access logs; optional CloudTrail trail
    dynamodb/                  19 on-demand tables (P15-WO-10 added EvidenceLookup)
    neptune/                   cluster, writer instance, subnet and parameter groups, bulk-loader role, audit log group
    vectors/                   S3 Vectors bucket and five indexes
    runtime/                   ECR, ECS cluster, API service, one-off task definitions, task roles, internal ALB, CloudFront VPC origin, autoscaling
    embedding-worker/          SQS embedding queue and DLQ, embedding-worker service, step scaling, submitter and worker roles, alarms
    batch-runner/              batch-task state machine: runs one one-off task and stops it at its server-side bound (P12-R3-04)
    workflow/                  EMR roles, instance profile, EMR cleanup service-linked role, Step Functions state machine
    observability/             three dashboards, eight alarms, ECS events to a log group (EventBridge rule)
```

Plans (P12-R2-06):

- A real **review-only** plan was run by the human on 2026-11-17 with the read-only role
  (`docs/agent-runs/phase-12/verification/plan-course-20261117T035619Z/`): `Plan: 2 to import, 234
  to add, 0 to change, 0 to destroy`; both imports no-op. It was made from a dirty tree, so it can
  be read but not approved (and `plan.sh` now marks such a plan review-only, which `deploy.sh`
  refuses).
- After P12-REPAIR-03 the offline mock-provider plan of the root (`terraform test -verbose`)
  counts **240 to add, 2 to import, 0 to change, 0 to destroy** with `enable_management_trail =
  false`: 236 after P12-REPAIR-02 plus the four batch-runner resources of P12-R3-04 (the
  batch-task state machine, its role, role policy and log group). The trail adds 1 when enabled. The next real plans are the bootstrap plan and then the full plan, each from a
  clean commit.

## Sources of truth (read, never edited here)

| Terraform | Comes from |
|---|---|
| bucket roles and prefixes (`data-lake`, IAM prefixes everywhere) | `modules/storage-api/.../schema/S3Layout.scala` (`DataPrefix`, the key layout comment) |
| 19 tables, key names, TTL attribute (`dynamodb`) | `modules/storage-api/.../schema/Tables.scala` (`control`, `loaderTables`, `queryRuntime`; `ExpiresAt`, `RunKey`); `QueryJobs.scala` (`jobId`), `IdempotencyKeys.scala` (`scopedKey`); `EvidenceLookup` (`lookupKey`, TTL `expiresAt`, config key `evidenceLookup`) from `docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md` until its storage-api schema lands (P15-WO-04a item 6) |
| `dynamoDb.<field>` names | `modules/core/.../config/ConfigSchema.scala` (`dynamoDbTable(...)`) |
| five index names, non-filterable keys (`vectors`) | README "S3 Vectors design"; `VectorIndexes.scala` (`ids`, `common`) |
| task environment names | `ConfigSchema.envName` (`ConfigSchema.scala:93`, reimplemented in `envs/course/main.tf`, `config_env`; tested offline) and `ConfigSchema.fields` |
| operations limits (item 30) | `ConfigSchema.scala:154` `retrieval.contextTokenBudget`, `:159-161` `operations.synchronousDeadlineMs`, `operations.maxWorkflowRetries`, `operations.maxConcurrentLlmCalls`, set from the variables `retrieval_context_token_budget`, `operations_*` |
| ports, probe listener, mode | `modules/services/.../Main.scala` (`SCHOLARCHAIN_SERVICES_PORT` default 8080, `..._PROBE_PORT`, `..._PROBE_HOST`, `..._MODE`) |
| non-secret config values (`app_config`) | `modules/services/src/main/resources/services-local.conf`, models per item 13 |
| API token secret format | `modules/services/.../auth/Auth.scala:136-137` (the value is the bare token), `:60-80` (format) |
| EMR step script and bounds | `scripts/run-bounded-pipeline.sh` (`STEP_SCRIPT`, kill-after, idle timeout); a test asserts the copies are equal |

## How the Phase 12 gate items are met

| Gate item | How |
|---|---|
| No unexplained destroy or replacement of stateful resources | First plan creates only, plus two imports. `scripts/plan.sh` prints every delete and replace; `deploy.sh` refuses them unless the approval record says `allow-destructive: yes`. P12-R5-06: replacements of ECS task definitions (immutable revisions holding no data, which every new image tag replaces) are listed apart and not counted, so a routine redeploy needs no `allow-destructive: yes`; every other delete or replace, stateful or not, and a task definition deleted without a replacement, still needs it |
| IAM scoped to actual resources and actions | Every task, EMR, Step Functions, loader, worker, submitter and deployer policy names its buckets and prefixes, tables, index ARNs, the Neptune data resource, secret ARNs, queues and repositories. The few `"*"` resources are actions with no resource-level permission (ECR auth, RunJobFlow with a request-tag condition, log delivery, EC2 describe, ECS `DescribeTaskDefinition`), or ECS task actions bound to this cluster by an `ecs:cluster` condition (`DescribeTasks` and `ListTasks` for the deployment role, `ListTasks` for the batch-task state machine). The batch-task role's `StopTask` and `DescribeTasks` name this cluster's tasks (`task/<cluster>/*`) |
| Buckets and databases not public | Public access block on all buckets, TLS-only bucket and queue policies, Neptune in private subnets reachable only from two security groups, the ALB internal behind a CloudFront VPC origin, DynamoDB, SQS and S3 Vectors reached by IAM only |
| Bounded default capacity | 1 Neptune writer, `db.t4g.medium` (the `envs/course` variable default and the `course.tfvars` value, P15-WO-52; B-scale bulk loads hit `OUT_OF_MEMORY_ERROR` on it, so B4 loaded on `db.r6g.large`, P15-WO-51; scale up only for such a load and back down afterwards); API `api_min_tasks`..`api_max_tasks` (default 1..3, at most 3); graph retrieval service `graph_min_tasks`..`graph_max_tasks` (course 1..2, at most 3; P10-LATE-01b); embedding worker 0..`max_workers` (default 1, at most 3; P13B-R6-01, a gate decision, see the "Embedding worker count" row); EMR at most 3 nodes and an execution worst case of 8940 s with `course.tfvars`, under the 9000 s cap (both are `terraform_data.bounds` preconditions in `modules/workflow`; section "Step timeouts"); on-demand DynamoDB; model-call concurrency `operations_max_concurrent_llm_calls` per task (item 30) |
| Secrets never in source or plan | `aws_secretsmanager_secret` only, no version resource; tasks get secret ARNs, not values; the smoke test reads the API token at run time and never prints it (item 21) |
| Human signs the plan before apply | `deploy.sh` applies only the plan file whose sha256 a human-written record quotes, made from the source commit the record names (`git-sha`); it shows that full plan again before applying |

## Deviations and limitations (item 22)

| Item | What and why |
|---|---|
| Public ECS subnets (O1) | The API service, the embedding worker and one-off tasks run in public subnets with a public IP (for egress only); no NAT gateway (about $32/month, more than the $25 cap). The API tasks accept traffic only from the ALB group; the worker and one-off tasks accept none. Egress: 443 to the internet plus 8182 to the Neptune group for the API and the loader; 443 only for the embedding worker (it makes no Neptune call), embedding and entity-resolution tasks (item 14). Neptune, EMR and the internal ALB are in private subnets |
| Single API service plus one embedding worker (O2, O3; item 23) | One API service runs `org.scholarchain.services.Main` (all runtime agents in one process); one embedding-worker service consumes the embedding queue; no service discovery. Loader, embedding and entity-resolution jobs are separate one-off task definitions with their own roles |
| In-process query queue; SQS only for the embedding backlog (O4 narrowed, item 23) | The REST query-job queue stays in-process with DynamoDB job and idempotency records (Phase 10 D3). The only SQS queues are the embedding job queue and its DLQ (Phase 15 Experiments C and F). The only EventBridge use is the ECS-events rule for scaling evidence (observability, not messaging; item 24) |
| No OpenSearch (O5) | No implemented and evaluated hot or hybrid tier |
| CloudFront to the origin over HTTP inside AWS, no custom domain (decision 3, item 28) | Viewers use HTTPS to `*.cloudfront.net` (default certificate, so the viewer TLS minimum cannot be raised). CloudFront reaches the INTERNAL ALB through a VPC origin over plain HTTP on port 80 inside AWS's network, so the bearer token crosses that hop unencrypted. See "Ingress" for the security-group rule |
| AWS-managed encryption (O6) | SSE-S3, SQS-managed SSE, `aws/rds`, `aws/secretsmanager`, AWS-owned DynamoDB keys, AES256 ECR, default log-group encryption; the alert topic is unencrypted because Budgets and CloudWatch cannot publish to an `aws/sns`-encrypted topic |
| No deletion protection (O7) | `cleanup_mode = true`: Neptune skips its final snapshot and keeps 1 day of backups, buckets and repositories may be destroyed with their contents, secrets have no recovery window |
| Local state (O8) | See "Remote state design" |
| Cost-allocation tags (O9) | `activate_cost_allocation_tags = false`: only the management account of an organization or a standalone account can activate them (https://docs.aws.amazon.com/awsaccountbilling/latest/aboutv2/cost-alloc-tags.html); this account is an organization member (human action, item 31) |
| No WAF, no CloudFront standard logging, no Container Insights, no X-Ray | Cost (WAF $5/month plus rules; Container Insights bills custom metrics). ALB access logs record every origin request; ECS task counts come from the vended, free AWS/ECS `LiveTaskCount` metric, with ECS events and ALB `HealthyHostCount` beside it (item 24, "Scaling") |
| Deployed auth not implemented yet | `SecretsManagerTokenSource` returns "not implemented in this build", so the deployed `/v1` routes cannot authenticate until service-engineer implements it; `/readyz` may report NOT_READY and the smoke test fails at the query step. The ALB health check uses `/healthz` on the probe port so the service still deploys |
| Batch image, worker program and job entry points (P13B-B7) | `scripts/package.sh` builds the batch image from `docker/batch/Dockerfile` (P13B-B2) with the same services jar, and `deploy.sh --push-image` pushes it to the `batch` repository next to the services image. Its ENTRYPOINT always runs the fixed dispatcher `org.scholarchain.services.batch.BatchMain` (P13B-B6); a task's command is `[<family>, <args>...]` (`scripts/run-batch-task.sh --args-json`; the batch-task state machine refuses a command whose first element is not the family). P13B-B7-FOLLOW-02: `run-batch-task.sh` checks each family's BatchMain arguments before any AWS call (`loader` and `entity-resolution`: `--snapshot <S> --run-id <R>` plus their own bounds; `embedding` is refused as a one-off task, because its role cannot receive from the queue). P13B-B7-FOLLOW-04 (review P13B-R9-01): `--run-id` must be a run ID, `^run-[0-9a-f]{32}$`, for both families (core `IdFormat.isRunId`, which storage-api `S3Layout` applies; BatchMain would otherwise exit 3 after the task started); for `entity-resolution` (P13B-B6-ER-01) it is the Hadoop run whose Phase 4 JSON-lines export `curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/` is read. `entity-resolution` runs firewalled adjudication: HELD_OUT gold pairs are skipped by the bundled held-out firewall and never sent to a model; the call budget is `min(100, --max-pairs)` counted Anthropic calls (policy `llm.maxCalls` 100), each sending up to 3 HTTP requests (1 + the client's `maxRetries` 2; P13B-B7-FOLLOW-05, review P13B-R10-01/02: the ER per-call timeout is derived from the model budget, human decision of 2026-11-18, P13B-B6-REPAIR-02) of up to 2048 output tokens each (at most 100 x 3 x 2048 = 614400 output tokens, $0.31 at the Haiku output price of $0.50 per million tokens of `model-price-table/2`, `prompts/models/models-v3.md`, not re-verified here; input tokens on top); if that export is absent (or does not match its manifest, or the firewall does not load) the job exits 6, REFUSED, with nothing written and no model call; output is create-only to `curated/entity-resolution/<snapshot>/<erRunId>/` with `manifest.json` last. The role is unchanged (`modules/runtime`: `s3:GetObject` on `curated/hadoop/*` and `curated/entity-resolution/*`, `s3:PutObject` on `curated/entity-resolution/*`, `s3:ListBucket` on those two prefixes, `secretsmanager:GetSecretValue` on the Anthropic key only, Bedrock only when `enable_bedrock_invoke`). The dry run of `run-batch-task.sh` prints the call budget and the run-time floor. P13B-R8-01 stop margin: BatchMain's `--max-seconds` stays at least 120 s below the state machine's `maxSeconds` (`--max-minutes` x 60), so BatchMain's own TIMEOUT (exit 7) writes the `batch_run` summary with its provenance and counters before StopTask; the script refuses a larger value and appends `--max-seconds <maxSeconds - 120>` when none is given (1680 at the default 30 min; `--max-minutes` at least 3). Entity-resolution run-time floor (P13B-B7-FOLLOW-06, P13B-B6-REPAIR-02, rule `services-er-call-timeout/1`): BatchMain derives one counted call's timeout from the model budget, 435 s at the deployed `requestTimeoutMs` 120000 and `maxRetries` 2 (3 x 130 s + 2 x 20 s + 5 s), and exits 2 (USAGE) after the task has started when its `--max-seconds` is below 495 s (that call plus a 60 s reserve); `run-batch-task.sh` refuses such a run before any AWS call, so for `entity-resolution` a given `--max-seconds` is at least 495 and `--max-minutes` at least 11 (BatchMain then gets 540 s appended). The script constants hold only for those settings: a change to the entity-resolution request timeout (the "Model output budget" row) or to `maxRetries` must change them too. The worker's command defaults to `local.embedding_worker_command` in `envs/course/main.tf`: `["embedding", "--max-receives", "500", "--max-messages", "2000", "--wait-seconds", "20", "--visibility-timeout-seconds", <embedding_visibility_timeout_seconds>, "--max-seconds", "3600"]`. Per task run that is at most 2000 messages; at the `model-price-table/2` Voyage list price ($0.02 per million tokens) and at most 8192 characters per `embedding-job-v1` text, at most $0.33 of Voyage tokens per run if a token were one character (about $0.08 at 4 characters per token), plus at most 1 h of a 0.25 vCPU / 1 GB Fargate task. The total is bounded by what is put on the queue. `embedding_worker_command` may override it (it must start with `embedding` and give `--max-receives` and `--max-messages`; an empty command is refused, because BatchMain would exit 2 and the scaled worker would crash-loop, P13B-R3-04 c). The worker exits 0 at its first empty receive or at `--max-receives` or `--max-messages`, and 7 (TIMEOUT) when `--max-seconds` passes first (P13B-R8-03); either way ECS starts a new task while the desired count is above 0; each start is billed at least one Fargate minute. The worker service stays at 0 tasks until messages arrive |
| **Embedding worker count (P13B-R6-01): GATE DECISION, the orchestrator's proposal; the human confirms or reverts it at the Part B gate** | `max_workers` defaults to 1 and `course.tfvars` no longer sets it, so at most ONE embedding-worker task runs, at concurrency 1 inside BatchMain. That is the contract the worker's look-up-then-write relies on (review P13B-R5-09, `prompts/models/models-v3.md`): with two tasks on one queue, two jobs for the same key with different texts can both see "not stored", and the later write wins. The backlog policy (`embedding_scale_out_backlog`) then sets ExactCapacity 1, which never raises the count. ECS deployments of the worker stop the old task before the new one starts (`deployment_maximum_percent = 100`, minimum healthy 0), so a deployment does not run two either. Cost: one worker at most, so the queue drains at one task's speed (Phase 15 Experiment C measures it). Revert: put `max_workers = 2` (or 3) in `course.tfvars`, only if the human accepts two concurrent writers per key or the worker's write becomes atomic (rag-engineer) |
| Worker queue contract (P13B-B7) | The worker gets `SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL` and `SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL` (config-v1 `queues.*`, P13B-B3; the old `EMBEDDING_QUEUE_URL` and `EMBEDDING_DLQ_URL` are not read). It is the only ECS task with them: the only producer is the submitter role (the job queue policy denies SendMessage to every other principal) |
| Per-task model keys (P13B-R2-01) | Each task gets the provider switches and Secrets Manager key IDs of exactly the secrets its role reads (`modules/runtime` `role_secrets`): API service `llmProvider=anthropic`, `embeddingProvider=voyage`, the api-token, Anthropic and Voyage key IDs; loader, embedding job and embedding worker `embeddingProvider=voyage` and the Voyage key ID; entity-resolution `llmProvider=anthropic` and the Anthropic key ID. `secrets.modelEndpointSecretId` is set nowhere. `app_config` and the common env refuse `secrets.*`, `queues.*`, `awsEndpoints.*`, `*.baseUrl`, the provider switches and localhost URLs (variable validations; offline tests in `envs/course/tests/deployment_env.tftest.hcl` and the module tests). P13B-R3-05 (defence in depth; the course root prefixes every name with `SCHOLARCHAIN_`, another root might not): the `config_env` of `modules/runtime` and `modules/embedding-worker` also refuses `AWS_ENDPOINT_URL` and `AWS_ENDPOINT_URL_<SERVICE>` (read by the AWS SDK for Java v2) and `JAVA_TOOL_OPTIONS`, `JAVA_OPTS` and `JDK_JAVA_OPTIONS` (JVM options that can carry `-Daws.*` properties), case-insensitively; the only `JAVA_TOOL_OPTIONS` is the runtime module's own `-Djava.io.tmpdir=/tmp` on the API task, and the tests assert that no task value holds `-Daws.`. P13B-R3-06: the embedding worker's key IDs and its `ReadEmbeddingSecret` grant are both built from its `model_env` input, which `envs/course` sets to `modules/runtime` output `task_model_env["embedding"]` (from `role_secrets`), so every task's key IDs and grants come from that one map |
| **Model output budget (P13B-R5-01): GATE DECISION, the orchestrator's proposal; the human accepts or reverts it at the Part B gate** | The API service and the entity-resolution task get `SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS=16000` and `SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS=120000` (config-v1 `models.maxOutputTokens`, `models.requestTimeoutMs`; core `ConfigValidator` bounds 1..64000 and 1..600000), per task through `modules/runtime` `task_model_limits` merged into `task_model_env` (not the common env; the loader, the embedding task and the worker make no language-model call and keep the defaults 1024 and 30000 ms). Why: with the default cap of 1024 a synthesis (request budget 16000, `RagSettings`) stops at `max_tokens` and the query abstains, and a higher cap without a longer timeout turns slow generations into timeouts. The timeout applies to every model request of those tasks, Voyage query embeddings included. Read together with this row (P13B-R7-01, R8-07): the timeout also sets the derived deployed job deadline of a handed-off query, `min(600 s, max(4 x synchronousDeadlineMs, 3 x requestTimeoutMs))` = `min(600 s, max(4 x 15 s, 3 x 120 s))` = 360 s at the 120 s request timeout and the 15 s synchronous deadline (human decision of 2026-11-18); so accepting or reverting this row also sets that deadline (360 s, or max(60 s, 90 s) = 90 s at the 30000 ms default), and `scripts/smoke-test.sh --job-max-seconds` defaults to 420 (360 s plus 60 s) to cover it. Cost bound (the price is `PriceTable.ClaudeHaiku55` of `model-price-table/2`, `prompts/models/models-v3.md`, not re-verified here): Claude Haiku 5.5 output is $0.50 per million tokens for prompts of 100K tokens or fewer, so one request costs at most 16000 x $0.50 / 10^6 = $0.008 of output (thinking tokens count against the cap); above 100K prompt tokens the output rate is $2.50 per million ($0.04 per request), and the default `retrieval_context_token_budget` (12000) keeps prompts far below that. Requests are billed for the tokens generated, not the cap. Retries multiply this: up to 9 HTTP requests per structured call with the default retries (review P13B-R5-04), so at most $0.072 of output per structured call. To revert: remove `task_model_limits` (the tasks fall back to 1024 tokens and 30000 ms; the entity-resolution per-call timeout of 435 s and the `run-batch-task.sh` run-time floor of 495 s, `--max-minutes` at least 11, are derived from the 120000 ms timeout and must then be recomputed, P13B-B7-FOLLOW-06). rag-engineer records the deployed values in `prompts/models/models-v3.md`, section "Deployed token cap and timeout" (16000 tokens, 120000 ms), which also gives the input-inclusive bound ($0.010 per request with a 20000-token prompt, at most $0.090 per structured call) |
| LLM usage and S3 Vectors client widgets | Model usage (P13B-R5-07): a Logs Insights widget over rag `model_call` records (`model-call-log-v2`, one per provider HTTP request, written by P13B-B6 to each task's log), `stats sum(inputTokens), sum(outputTokens), sum(estimatedCostUsd), count(*) by provider, modelId, outcome`, over the log groups of all five tasks that can call a model (API service, loader, embedding, entity-resolution, embedding worker; `modules/observability` `model_call_log_groups`). `estimatedCostUsd` comes from `model-price-table/2` (`prompts/models/models-v3.md`), which prices Claude Haiku 5.5 and voyage-4-lite ($0.02 per million tokens), so the cost column covers both Anthropic and Voyage; it is the list price with the Voyage free tier not subtracted and cache writes at the higher multiplier, so the ledger is an upper bound. Bedrock stays unpriced (`null`). Vector calls (P13B-B7-FOLLOW-02): a Logs Insights widget over the services `vector_call` records (`vector-call-log-v1`, P13B-B6), `stats count(*), sum(resultCount), avg(latencyMs), pct(latencyMs, 95) by index, operation, outcome`, over every log group that writes them (API service, loader, embedding worker; `modules/observability` `vector_call_log_groups`). Neither query has run live yet: check both once in the console after apply. No custom metric is created; each widget refresh is billed per GB scanned |
| Entity resolution between Hadoop and Spark | The state machine runs Hadoop and/or Spark on one cluster; the Fargate entity-resolution job runs between two executions (Spark reads an existing resolution run), so the cluster never idles while waiting for it |
| Expiring S3 prefixes (decision 7, P12-R1-05) | No current object expires under a prefix that evidence pointers or the runtime read (`curated/hadoop/`, `curated/embeddings/`, `graph/spark/`, `semantic-context/`; `S3Layout.scala`). Expiring: `graph/neptune-load/` (30 days; bulk-load staging), `logs/` (14 days, CloudTrail objects included), artifact `bounded-run/` (14 days; not an `S3Layout` prefix, unreadable by the runtime role; the run scripts copy each manifest and counters to a local report), and noncurrent versions in `raw` (7) and `reports` (30). Full list in `modules/data-lake/main.tf` |
| EMR delete scope (P12-R1-06) | The EMR instance role may `PutObject` anywhere under its three output prefixes but `DeleteObject` only on committer temporaries: `*/_temporary/*` (FileOutputCommitter, used by MapReduce and the RDD API, which never use the EMRFS S3-optimized committer: https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-spark-committer-reqs.html), `*_$folder$` EMRFS markers, and the two pre-rename part-file name shapes of `LoaderExport.renameParts` and `Export.renameParts`. A finished output file matches none. Residual: it can delete in-flight temporaries of a concurrent run |
| **Deployment role narrowed: deviation from item 26** (human decision P12-R2-01, option (b) "Narrow the role (Recommended)", `docs/agent-runs/phase-12/run-status.md`) | Item 26 asked for a role "assumed by the human for deploy.sh and rollback.sh (ECS service and task-definition updates, ECR push, iam:PassRole only for the task roles)". Both scripts make service and task-definition changes only through `terraform plan -refresh=true` and `terraform apply`. A refresh of the about 236 resources needs read access on every service (S3, IAM, EC2, Neptune, DynamoDB, CloudFront, SQS and more), which a narrow role cannot have, and humans apply anyway (`CLAUDE.md` rule 6). So Terraform runs under the human's own credentials. The deployment role keeps only the non-Terraform steps, and every action it holds is used by a script line (section "Deployment role"). Dropped: `RegisterTaskDefinition`, `DeregisterTaskDefinition`, `UpdateService`, PassRole on the runtime and worker roles; unused grants removed too (`DescribeImageScanFindings`, `GetExecutionHistory`, `StopExecution`, EMR read-back, S3 `PutObject`, log reads). This closes the P12-R1-07 reopening (P12-R2-01). P12-R3-04/06: one-off batch tasks now run through the batch-task state machine, so the deployment role also lost `ecs:RunTask`, `ecs:StopTask` and every `iam:PassRole`; it starts and reads executions of that state machine only. The state machine's own role holds RunTask (the batch families, this cluster), StopTask and DescribeTasks (this cluster's tasks) and PassRole (the execution and batch task roles, to `ecs-tasks`); the task definition, and so the role pair, of each family is fixed in the definition by Terraform, and RunTask overrides only the container command |
| Embedding-cache writer (decision 7, item 23) | The worker writes S3 Vectors but not `curated/embeddings/`: the curated bucket policy keeps the loader role as the only embedding-cache writer. If the worker program must write the cache, that is a decision-7 change for the human |
| Queue policies and DLQ redrive (P12-R2-05) | Job queue: SendMessage denied to every principal except the submitter role; Receive/Delete/ChangeMessageVisibility denied to every principal except the worker role. DLQ: the same consume split; SendMessage is not denied there, because SQS itself delivers redriven messages and the docs do not say that path is exempt from a resource-policy deny (no IAM policy grants SendMessage on the DLQ, so its send side is IAM-only). Both: TLS only. An SQS message-move task from the DLQ back to the job queue therefore needs a policy change or a dedicated redrive identity; Experiment F reads the DLQ with the worker role. The offline tests check the real policy statements |
| No bound on concurrent runs (NIT 17) | The 3-node bound is per cluster and the execution worst case is per execution; nothing in IAM or Step Functions limits how many executions or one-off tasks the deployer starts at once. The bound is procedural only: `run-bounded-pipeline.sh` needs a human approval record (which is not single-use) and refuses a non-empty output prefix per attempt, and the budgets alert at $10/$15/$20. A batch-task record is single-use (P12-R3-04): `run-batch-task.sh` names the execution after the record's sha256 and attempt, and a Standard execution name cannot be reused for 90 days after it closes (https://docs.aws.amazon.com/step-functions/latest/apireference/API_StartExecution.html). That binding is enforced by the script, not by IAM: the deployment role itself could start an execution with another name. Each batch task is bounded server side at its `maxSeconds` (at most `batch_max_task_minutes`, 120) |
| One-off batch tasks (P12-R3-04) | `scripts/run-batch-task.sh` starts one execution of the batch-task state machine (`modules/batch-runner`): request-response `aws-sdk:ecs:runTask` (the SDK integration, so `Count` and `StartedBy` are the RunTask API's own parameters; P12-R4-03), a `describeTasks` poll every 30 s, and an explicit `stopTask` (with retries) at the deadline (`maxSeconds` after RunTask) or on any error after the task ARN is known; a RunTask error (or timeout) looks the task up by `StartedBy` (the execution name) with `listTasks` up to 4 times, 15 s apart, and stops it if found (P12-R4-02). Residual: if ECS accepted the task but no lookup in that minute shows it, the execution fails with `RunTaskFailed`, whose cause names the execution, and that task runs without the server bound until a human stops it. Not `runTask.sync` with `TimeoutSeconds`: Step Functions cancels a `.sync` job on a best-effort basis only when the execution is stopped or a Parallel or Map state fails, not on a Task timeout (https://docs.aws.amazon.com/step-functions/latest/dg/connect-to-resource.html, "Run a Job (.sync)"). The bound holds when the laptop sleeps or the script is killed. Execution `TimeoutSeconds` is a backstop above the longest stop path, computed in `modules/batch-runner/main.tf` (`local.execution_timeout`) as max(bound + 600, deadline path + 60, lookup path + 60) s; the deadline path + 60 is bound + 530 s, always below bound + 600, and the RunTask-error lookup path + 60 is 950 + 60 = 1010 s, so it is max(bound + 600, 1010): 1010 s at the 60 s minimum bound, 7800 s at the 7200 s default (P12-R5-04, P12-R6-01). Residual: a human `StopExecution` (the deployment role cannot call it) leaves the task running; stop it with `aws ecs stop-task --cluster scholarchain-course --task <arn>` (the task's `startedBy` is the execution name). The record binds the task definition (family and revision, so one image), the command (`command-sha256`), the minutes and the attempt. The JSONata in the definition is checked by AWS only when the state machine is created (a live check below) |
| No EMR SecurityConfiguration (NIT 17, O6) | No local-disk or in-transit encryption configuration for EMR (a security configuration with in-transit TLS needs certificates); S3 data is SSE-S3 at rest and reached over TLS (bucket policies deny non-TLS requests) |
| Audit trail (item 25) | CloudTrail event history (90 days of management events, free) is the audit record. The single-Region management-events trail to `logs/cloudtrail/` is built but off (`enable_management_trail = false`): "The first copy of management events within each region is delivered free of charge" (https://docs.aws.amazon.com/awscloudtrail/latest/userguide/cloudtrail-trail-manage-costs.html), but this account is an organization member and an organization trail may already be that first copy, which would make this trail billable. Checking needs an AWS call (human: `aws cloudtrail describe-trails --include-shadow-trails`). When enabled, the logs bucket policy admits only `cloudtrail.amazonaws.com`, only for this trail (`aws:SourceArn`), only under `logs/cloudtrail/AWSLogs/<account>/` |

## Ingress (decision 3, item 28)

The pinned provider (hashicorp/aws 6.73.0) has `aws_cloudfront_vpc_origin` (checked with
`terraform providers schema -json`, `target/p12-wo-02b/resources-checked.txt`), so by default
(`cloudfront_vpc_origin_enabled = true`) the ALB is **internal**, in the private subnets, and
CloudFront reaches it through a VPC origin
(https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-vpc-origins.html).
The VPC keeps its internet gateway, which the VPC origin requires (same page, "Prerequisites").

Security group: the ALB group admits port 80 only from the CloudFront origin-facing managed prefix
list. That is the page's "Option 1" ("Allow traffic from the CloudFront managed prefix list ... This
can be done before the VPC origin is created as well. For an IPv4 VPC origin, use only
`com.amazonaws.global.cloudfront.origin-facing`"). The stricter "Option 2", the service-managed
`CloudFront-VPCOrigins-Service-SG`, exists only after the VPC origin is created; referencing it would
need a second apply and `ec2:DescribeSecurityGroups` on every plan, so it is not used. With an
internal ALB the earlier "any CloudFront distribution can reach the ALB" gap is closed for other
accounts: only a VPC origin that names this ALB, created in this account, can route to it.

Cost effect: the internal ALB has no public IPv4 addresses (2 fewer, -$0.010/hour, -$0.24/day);
the VPC origin itself has no charge. `cloudfront_vpc_origin_enabled = false` restores the
internet-facing ALB in the public subnets with a custom origin.

## Network and EMR placement (decisions 2, 17)

EMR runs in the private subnets with only the S3 gateway endpoint, so its nodes have no route to
the internet. That is the cheapest compliant placement: EMR 7.x in a private subnet needs a route
to S3 and the service-access security group, and needs the EMR service interface endpoint
(`aws.api.region.emr-service-cell01`) only from EMR 8.0.0
(https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-clusters-in-a-vpc.html). Security
group rules follow https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-man-sec-groups.html
(8443 from service access to the nodes, 9443 from the primary to service access, which is also the
auto-termination metrics path; egress reduced to the documented minimum). The S3 endpoint keeps the
full-access default policy because EMR needs AWS-owned repository and log buckets
(https://docs.aws.amazon.com/emr/latest/ManagementGuide/private-subnet-iampolicy.html).
Comparison: a public subnet would cost one public IPv4 per node ($0.005/hour each) and give the
nodes an internet route (not allowed by decision 17); a private subnet with interface endpoints
would cost $0.01/hour per endpoint per AZ plus data processing; the chosen placement costs $0 per
hour beyond the nodes.

## Scaling (items 23, 24, 29)

| Service | Bounds (variables) | Policy |
|---|---|---|
| API | `api_min_tasks` 1 .. `api_max_tasks` 3 | Target tracking on `ALBRequestCountPerTarget`, target `api_requests_per_target` (60 requests per task per minute), scale-out cooldown 60 s, scale-in cooldown 120 s. The AWS-managed low alarm needs about 15 one-minute data points, so in a 20-minute low-load step the first scale-in comes after about 15-17 minutes. With no requests at all the metric has no data points and target tracking does not scale in (https://docs.aws.amazon.com/autoscaling/application/userguide/target-tracking-scaling-policy-overview.html, "Considerations"); keep a small request rate in the low-load step |
| Graph retrieval (P10-LATE-01b) | `graph_min_tasks` 1 .. `graph_max_tasks` 2 (at most 3) | The same services image as a second ECS service, `graph`, with `SCHOLARCHAIN_SERVICES_ROLE=graph` (the API task runs `api`); the ALB listener rule forwards `/v1/graph/*` to its own target group (same probe-port health check), every other path stays on the API target group. Target tracking on `ECSServiceAverageCPUUtilization`, target `graph_cpu_target_percent` (60), with the API's cooldowns (out 60 s, in 120 s). Latency alarm `<prefix>-graph-latency-p95`: p95 of AWS/ApplicationELB `TargetResponseTime` on the graph target group above `graph_latency_p95_threshold_seconds` (5 s) over 5 minutes, to the alerts topic. Task size `graph_cpu` / `graph_memory` (256 / 1024, ARM64). Known limit: it runs under the runtime task role and holds all of its grants: DynamoDB read on every table but EvidenceLookup, writes (PutItem, UpdateItem, ConditionCheckItem) on QueryJob, IdempotencyKey, QuerySession and EvidenceBundle, GetItem and PutItem on EvidenceLookup, S3 Vectors QueryVectors and GetVectors, the Neptune read actions, GetSecretValue on the api-token, Anthropic and Voyage entries, Bedrock invoke when `enable_bedrock_invoke`, and `s3:GetObject` and `s3:ListBucket` on `semantic-context/`, `graph/spark/` and `curated/hadoop/` (no `s3:PutObject`). It needs most of them because in role `graph` the services process still builds the model clients (`withModels = true` in `DeployedComposition`), the query workflow and the job store, and its readiness includes `model-clients`; only the route table is narrowed (P10-LATE-01a). A narrower role first needs the services process to skip those components in role `graph` (P10-LATE-01a optional item 5, not done), and is then a security change for a human-reviewed work order |
| Embedding worker | 0 .. `max_workers` 1 (P13B-R6-01 gate decision; was 2) | Step scaling (P12-R2-02: nothing lowers capacity while a message is visible or in flight). Start: messages visible AND no live worker (vended, free AWS/ECS `LiveTaskCount`, which counts ACTIVATING, RUNNING and DEACTIVATING tasks, not PROVISIONING or PENDING ones) -> ChangeInCapacity +1 with a scale-out cooldown of `embedding_start_cooldown_seconds` (300). P12-R3-02: the start alarm stays in ALARM until the new worker shows in `LiveTaskCount`, and the policy adds again only when its cooldown ends ("A scaling policy won't increase the desired capacity again unless either a larger scale out is triggered or the cooldown period ends. While the scale-out cooldown period is in effect, the capacity added by the initiating scale-out activity is calculated as part of the desired capacity for the next scale-out activity", https://docs.aws.amazon.com/autoscaling/application/userguide/step-scaling-policy-overview.html, "Cooldown period"). With a 60 s cooldown one message took the service to `max_workers` before the first worker was live; with 300 s, above the assumed 240 s from +1 to a visible live worker (Fargate start about 120 s, the 60 s metric period, the 60 s alarm evaluation; module variable `worker_live_delay_bound_seconds`, to be measured in Experiment C), one message starts one worker (0 -> 1 only). Preconditions: cooldown > that bound, and cooldown <= `embedding_scale_in_minutes` x 60, so a restart after a scale-in to 0 never falls inside an earlier start's cooldown. Residual: a worker that needs longer than the cooldown to become live (a slow image pull, or a task that keeps failing to start) gets one more worker per cooldown, up to `max_workers` (the cost bound holds). Backlog: visible >= `embedding_scale_out_backlog` (100) -> ExactCapacity `max_workers` (the only way to a second worker; "a larger scale out", so the start cooldown does not hold it back), never below the current count; with the course default `max_workers = 1` it adds no worker (P13B-R6-01). Empty: visible + in flight = 0 for `embedding_scale_in_minutes` (5) -> ExactCapacity 0 (missing data counts as empty). CloudWatch re-invokes an Auto Scaling action about once a minute while its alarm stays in ALARM, which is why no busy-queue policy may set an absolute count below the maximum. The worker contract needs no ECS task scale-in protection: scale-in happens only with nothing in flight. Visibility timeout `embedding_visibility_timeout_seconds` (300 s, the reasoning is in the variable) |

Scaling evidence (item 24): the task counts of both services are the vended, free AWS/ECS
`LiveTaskCount` (ClusterName, ServiceName; https://docs.aws.amazon.com/AmazonECS/latest/developerguide/available-metrics.html)
on the runtime and pipeline dashboards (P12-R2-04), next to ALB `HealthyHostCount` and the queue
depth. An EventBridge rule sends the cluster's ECS task state changes and service actions (by
`detail.clusterArn`) and deployment state changes (by the cluster's service-ARN prefix in
`resources`, because those events carry no `detail.clusterArn`:
https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs_service_deployment_events.html),
each with its event time, to the log group `/aws/events/scholarchain-course-ecs` (output
`ecs_events_log_group_name`). Scaling decisions with timestamps are also in `aws
application-autoscaling describe-scaling-activities` (read-only). Load levels (1, 10, 50, 100
clients) live in the Phase 15 experiment manifest, not in Terraform.

Live checks at the first approved apply (not checkable offline): the events reach the log group
with the `aws:SourceArn` condition on its resource policy (P12-R2-07; the AWS example policy has
no condition, so it is the first suspect if no events arrive); the start alarm's metric-math
expression with `LiveTaskCount`; the start policy's 300 s cooldown with one message (one worker,
Experiment C) and the real worker start time against `worker_live_delay_bound_seconds`; the VPC
origin and its prefix-list rule; the 15-datapoint target-tracking scale-in; the batch-task state
machine's JSONata (AWS validates the definition when it is created) and one bounded run that
reaches its deadline and is stopped; that `aws-sdk:ecs:runTask` accepts `Count` and `StartedBy`
and returns `Tasks[0].TaskArn`, and that `listTasks` by `StartedBy` finds the task (P12-R4-03;
RunTask's parameters are in https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_RunTask.html,
and the SDK integration takes an API's parameters in PascalCase,
https://docs.aws.amazon.com/step-functions/latest/dg/supported-services-awssdk.html); and the
first real rollback: an empty no-drift plan (HEAD planned at the deployed `image_tag` must change
nothing, or `rollback.sh` refuses every rollback; the offline counterpart is the run
`no_drift_plan_at_revision_a` in `envs/course/tests/image_tag_change.tftest.hcl`, P12-R6-02), then
a rollback plan that contains only the eight changes of
`scripts/test/fixtures/rollback-image-tag-plan.json` (P12-R4-01).

## Cost effect of P12-WO-02b (public prices, `docs/agent-runs/phase-12/verification/public-pricing-2026-11-16.md`)

| Change | While up, per hour | Idle day (infrastructure up, no load) |
|---|---|---|
| API default 1 task (256 CPU, 1 GiB ARM, $0.03238/vCPU-h, $0.00356/GB-h) + its public IPv4 ($0.005/h) | +$0.0167 | +$0.40 |
| Internal ALB: 2 fewer public IPv4 | -$0.010 | -$0.24 |
| CloudFront VPC origin | $0 | $0 |
| Embedding worker at 0 tasks; SQS with no polling | $0 | $0 |
| Embedding worker while working (each task as the API task) | +$0.0167 per worker, at most 2 | n/a |
| 4 new alarms (two of them metric-math alarms on 2 metrics each: start and empty queue; plus backlog and DLQ), about $0.10 per metric per month (not in the pricing record; unverified) | about +$0.0008 | about +$0.020 |
| Batch-task state machine, its role, policy and log group (P12-REPAIR-03): Standard transitions only, about 360 per task-hour (Wait, describeTasks, Choice every 30 s), $0.025 per 1,000 after 4,000 free per month (public Step Functions price, us-east-1; not in the pricing record); ERROR-level logs without execution data | about +$0.009 per running batch task, $0 idle | $0 |
| ECS events: EventBridge for AWS service events, Logs ingestion of a few KB | about $0 | about $0 |
| CloudTrail trail (off by default) | $0 | $0 |
| **Net** | **about +$0.0075 (no worker, no batch task)** | **about +$0.18** |

## EMR in Phase 15 (P15-WO-06)

**Capacity modes from one stack.** The execution input field `capacityMode` (validated by the
state machine's Validate state against `capacity_modes`) selects one of two cluster shapes, both
fixed in Terraform; no input value can change a bound. Course values (`emr_core_nodes = 1`,
`emr_spot_task_max_nodes = 1`, m6g.xlarge, decision C12: at most 3 nodes, primary and core
on-demand; since P15-WO-42 no Spot instance is used at all):

| `capacityMode` | State | Fleets | Scaling | Node bound (`emr_bounds`) | Experiment |
|---|---|---|---|---|---|
| `fixed` | `CreateClusterFixed` | primary 1 + core 1, on-demand | none | `fixed_max_nodes` 2 | A (minimum capacity) |
| `managed` | `CreateClusterManaged` | the same two fleets (no task fleet; P15-WO-42) | managed scaling of the core fleet, InstanceFleetUnits min 1, max 2, core max 2, on-demand max 2 | `managed_max_nodes` 3 | B (managed scaling) |

`emr_spot_task_max_nodes` keeps its name (the course tfvars, the Spark course-config test and the
recorded `terraform-outputs-used.json` files use it, and `emr_bounds` keeps its keys); since
P15-WO-42 it is the number of on-demand core nodes managed scaling may add, not a Spot task bound.
With `emr_spot_task_max_nodes = 0` only `fixed` is accepted (`managed_max_nodes` 0). The cluster
carries the tag `CapacityMode`, and the execution output names it. `run-bounded-pipeline.sh
--capacity` requires `--max-instances` equal to the mode's bound and the record line `capacity:`.
Changing `emr_spot_task_max_nodes` from 0 to 1 adds no idle cost (no cluster exists between runs).

**Managed path at RunJobFlow (P15-WO-42).** B1 at attempt 6, the first use of `capacityMode
managed`, failed in `CreateClusterManaged` before any cluster existed (no EMR cost):
`EMR.AmazonElasticMapReduceException: The instance fleet (SpotTask) should have a value of one or
greater for either targetOnDemandCapacity or targetSpotCapacity` (ValidationException, status 400;
raw: `target/experiments/p15-b1-hadoop-50k/raw-run-02/emr/hadoop/execution-history.json`). This was
the open risk recorded here before: API_InstanceFleetConfig says "At least one of
`TargetSpotCapacity` and `TargetOnDemandCapacity` should be greater than 0"
(https://docs.aws.amazon.com/emr/latest/APIReference/API_InstanceFleetConfig.html), and the Spot
task fleet had `TargetSpotCapacity = 0`. Fix: the managed shape creates the same primary 1 + core 1
fleets as `fixed` (no task fleet), and managed scaling grows the on-demand core fleet from 1 to 2
units: `MinimumCapacityUnits` 1, `MaximumCapacityUnits` 2, `MaximumCoreCapacityUnits` 2,
`MaximumOnDemandCapacityUnits` 2. That is EMR's "Scenario 1: Scale Core Nodes Only" ("The
On-Demand limit is equal to the maximum boundary. The maximum core node is equal to the maximum
boundary"; https://docs.aws.amazon.com/emr/latest/ManagementGuide/managed-scaling-allocation-strategy.html).
The limits apply to core and task nodes only
(https://docs.aws.amazon.com/emr/latest/APIReference/API_ComputeLimits.html), so the cluster has at
most primary 1 + core 2 = 3 on-demand nodes. Rejected alternative: a Spot task fleet at
`TargetSpotCapacity = 1` is valid at RunJobFlow, but the cluster then starts at its 3-node maximum
(core 1 + task 1 = 2 units), so a scale-out could only follow a scale-in, B would not start from
A's shape, and it brings back the initial-provisioning Spot timeout (`TERMINATE_CLUSTER` could end
B before it starts). For instance fleets, a task fleet cannot be
relied on to appear later (only `AddInstanceFleet` adds one; the Spot-task-group creation in
Scenario 4 is stated for instance groups only), so omitting it means no task nodes at all.
Scale-in: managed scaling removes core nodes no lower than the minimum (same page); HDFS replication
is 1 on a cluster provisioned with fewer than four core nodes
(https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-hdfs-config.html), and the second core
node is decommissioned (YARN and HDFS) before it is removed. Every Spot field (the task fleet's
`SpotSpecification` and `SpotResizeSpecification`) is gone, so the Spot timeouts no longer apply.
Experiment A's `fixed` shape is unchanged (an offline test pins its fleets). Offline tests (fail
before, pass after): no fleet in either create state has a zero target; the managed fleets equal the
fixed ones; the managed and fixed arguments differ only by `ManagedScalingPolicy`; the compute limits
are exactly 1/2/2/2 and 1 + maximum = `managed_max_nodes`; the definition has no zero target and the
managed state no Spot field. Step Functions' createCluster schema already accepted a
`ManagedScalingPolicy` with the same five keys (the deployed state machine that B1 ran has it), but
EMR has never received it. Unverified until a live run: that RunJobFlow accepts these limits, and
that managed scaling actually adds the second core node during B's steps (it scales on YARN demand).

**No `AllocationStrategy` (P15-WO-19).** The full deploy at `a41ad5c` failed on
`module.workflow.aws_sfn_state_machine.pipeline` with `SCHEMA_VALIDATION_FAILED: The field
"AllocationStrategy" is not supported by Step Functions`. The task fleet carried the field twice
(`LaunchSpecifications.SpotSpecification` and `ResizeSpecifications.SpotResizeSpecification`); it
had never been sent to Step Functions before, because the Phase 14 state machine was rendered with
`emr_spot_task_max_nodes = 0` (no task fleet). Both occurrences are removed, and the offline test
asserts that the definition contains no `AllocationStrategy`. Since P15-WO-42 the task fleet itself
is gone, so no Spot field remains. Step Functions reports only the first schema error; the deploy
after P15-WO-19 accepted the definition, but RunJobFlow then refused the task fleet (P15-WO-42,
above), so EMR has still never received the `ManagedScalingPolicy`. `aws stepfunctions
validate-state-machine-definition` on the planned definition (read-only, it creates nothing and
returns up to 100 diagnostics) is the check to run before apply; it checks the Step Functions
schema, not EMR's RunJobFlow rules.

**Local embedding model for roles without the Voyage key (P15-WO-21, P15-WO-21a).** A2
(`p15-a2-er-10k`) failed on the entity-resolution task (exit 4, DEPENDENCY, "model clients not
built: voyage-4-lite needs models.embeddingProvider = voyage"). `app_config` sets
`models.embeddingModel = voyage-4-lite` for every task, but the ER role reads no Voyage key, so its
embedding provider stays `local`, and rag refuses a Voyage model under `local`
(`EmbeddingModels.scala:218-219`); `ModelClients.build` builds an embedder for every model-using
task. Fix: `modules/runtime` gives every role without `voyage` in `role_secrets` (today ER only)
`SCHOLARCHAIN_MODELS_EMBEDDING_MODEL = local.scholarchain-feature-hash-v1` (rag
`EmbeddingModels.LocalHashId`, no network, no key), merged last into `task_model_env`; the Voyage
roles and the worker keep `voyage-4-lite`. Least privilege is unchanged: no Voyage key ID and no new
grant on the ER task. The offline tests check that the model matches the provider in every task and
the worker, and `scripts/test/test-terraform-offline.sh` checks the literal against `LocalHashId`.
Expected plan effect: the ER task definition is replaced (a new revision) and the batch state
machine that names it is updated in place.

**Capacity evidence for B.** Managed scaling decisions are visible in the CloudWatch EMR metrics
`TotalUnitsRequested`, `TotalNodesRequested`, `TotalUnitsRunning`, `TotalNodesRunning` and, since
P15-WO-42 scales the core fleet, `CoreNodesRunning` and `CoreNodesPending`
(https://docs.aws.amazon.com/emr/latest/ManagementGuide/UsingEMR_ViewingMetrics.html), read by the
experiment collector with the read-only role; `list-instances` shows the second core node's launch
and release times. B can show: core 1 -> 2 (scale-out, on-demand) under YARN demand, and 2 -> 1
(scale-in) after it, never more than 3 nodes. Task-node metrics stay at 0. Whether managed scaling
adds the core node during a step of this length is not known in advance; a run without scale-out is
a result to report.

**Step timeouts.** Experiment A ran with Hadoop 900 s and Spark 840 s (execution worst case 3600 s,
the former 60-minute cap of `run-bounded-pipeline.sh`). P15-WO-39 (Experiment B at about 50k works)
raises them in `envs/course/course.tfvars`: Hadoop 900 -> 2880 s (A1's jobs took 286 s; B is
about 5.6x, about 1,600 s of jobs plus the client-side export, P15-WO-29) and Spark 840 -> 4200 s
(P15-WO-28's 3,600-4,200 s estimate for B3). The execution worst case becomes 840 provisioning +
2880 + 60 kill + 4200 + 120 kill + 2 x 120 margins + 600 termination = 8940 s, under the cap
`max_execution_seconds` = 9000 s in `modules/workflow` (the `terraform_data.bounds` precondition),
which equals the workflow engine's `HARD_MAX_MINUTES` 150 x 60 in `run-bounded-pipeline.sh` (a test
ties them; the direct engine keeps 60 minutes). Provisioning (840 s) and IdleTimeout (600 s) are
unchanged. A caller's `--max-minutes` must cover 8940 s, so it is at least 149, and an approval
record for Experiment A (max-minutes 60) no longer authorizes any run: every run after this change
needs a record with max-minutes >= 149. Per-stage cluster lifetime bound (provisioning + the step's
Task timeout + termination): Hadoop only 840 + 3060 + 600 = 4500 s; Spark only 840 + 4440 + 600 =
5880 s. Worst-case EMR cost at 3 x m6g.xlarge ($0.154 EC2 + $0.039 EMR per node-hour; every node
on-demand since P15-WO-42, which is the price this bound already used for the former Spot node; 79
GiB gp3 per node at $0.08 per GB-month; prices verified 2026-11-20 in
`docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md`): $0.6050 per cluster-hour, so
about $0.76 for a Hadoop-only stage, $0.99 for a Spark-only stage, and $1.60 for the backstop
(execution timeout 8940 s plus the 600 s IdleTimeout).

**Hadoop candidate cap (P15-WO-39).** The execution input field `hadoopMaxCandidatesPerMember`
(integer 0..250; `run-bounded-pipeline.sh --hadoop-max-candidates-per-member K`) selects the Hadoop
step state: 0 or absent runs `HadoopStep`, whose Args expression is unchanged (the driver argv,
after the step's `timeout` and `env` tokens, is byte-identical to Experiment A's; the timeout value
itself is now 2880, and `execution-input.json` always carries the field); K > 0 runs
`HadoopStepCapped`, the same state with
`--max-candidates-per-member K` appended after the unchanged `hadoopArgs` as two separate argv
tokens, the form the PipelineDriver of P15-WO-38 takes (position free, at most once; the
`--name=value` form is a usage error; the driver accepts 0..10,000, this bound is stricter; omitting
the flag and passing 0 give the same run ID). The appended tokens are not part of `hadoopArgs`, so
the Validate state's 64-argument bound is unaffected. The Validate state refuses a non-integer, a value outside 0..250 and the flag inside
`hadoopArgs`. 250 is the largest useful value: the driver runs with `--max-block-size 500`, so a
member has at most 499 candidates. The JSONata expressions are checked by text only (no evaluator is
installed); the first B1 execution is their first evaluation.

**Expected plan effect (P15-WO-39 and P15-WO-39a).** Updated in place:
`module.workflow.aws_sfn_state_machine.pipeline` (execution and step timeouts, Validate, FirstStep,
HadoopStepCapped) and `module.batch_runner.aws_sfn_state_machine.batch` (the new task-definition
ARNs). Replaced (a new revision each; the old revision is deregistered):
`module.runtime.aws_ecs_task_definition.batch["entity-resolution"]` (4 vCPU / 30 GB) and
`module.runtime.aws_ecs_task_definition.batch["loader"]` (2 vCPU / 16 GB). No change:
`module.workflow.terraform_data.bounds` (its input is the node count, still 3). IAM changes: none
(the batch policies name task-definition families with `:*`). Expected, not planned: no real
`terraform plan` was run for these work orders.

**Client heap of the Hadoop step.** The step runs `PipelineDriver` and the Phase 4 JSON-lines
export in the step's client JVM on the primary node. Since P15-WO-01a the export does not hold a
stream, a file or the run in memory: each stream is sorted by `ExternalRowSort`, a bounded sort
buffer (64 MiB default) spilled as compressed run files to a temporary directory and merged, then
written by streaming (`modules/hadoop` `Phase4JsonlExport.scala`, "MEMORY"). The earlier estimate
(P15-WO-01 risk 1: about 670 MB of files at 50k works, 1.5-2.5 GB peak heap) assumed whole streams
in memory and no longer applies; the heap below is a margin, not a requirement. The step argv sets `HADOOP_CLIENT_OPTS=-Xmx<emr_hadoop_client_heap_mb>m
-XX:+PrintCommandLineFlags` with `env` inside the server-side `timeout`, for that one command.
`HADOOP_CLIENT_OPTS` is Hadoop's documented variable for the JVM options of end-user (client)
commands such as `hadoop jar` (Apache Hadoop "Unix Shell Guide",
https://hadoop.apache.org/docs/stable/hadoop-project-dist/hadoop-common/UnixShellGuide.html; not
re-read in this session). The documented EMR way to set Hadoop environment variables cluster-wide is
the `hadoop-env` classification with an `export` sub-classification
(https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-3x-customizeappconfig.html); it is not used
because it would apply to every Hadoop command and daemon on the cluster. Default 3072 MiB:
m6g.xlarge has 16 GiB (https://docs.aws.amazon.com/ec2/latest/instancetypes/gp.html); the primary
node's Hadoop daemons have at most 8969 MiB of heap (ResourceManager 2401, proxy server 2401, job
history server 2401, NameNode 1766; https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-hadoop-daemons.html),
which leaves about 7 GiB for the OS, the Spark history server and the client; 3072 is the upper end
of what fits with margin and above the 2.5 GB peak estimate. The bound is 512..4096 (variable
validation), so it can never take the primary node's memory. Unverified live: whether EMR's launch
scripts keep this value (a later `-Xmx`, for example from `HADOOP_HEAPSIZE_MAX`, would win); the
first line of the step's stdout (`-XX:MaxHeapSize=...`) records the heap the JVM really got, so
Experiment A shows it. A and B use the same value: it is fixed in Terraform, so a different value
for B needs a Terraform change (one in-place update of the pipeline state machine) and a human apply.
hadoop-engineer is bounding the export's memory separately (P15-WO-01a).

**JSON-lines export: location and IAM.** Both engines pass `--export-jsonl-root
s3://<curated bucket>/curated/hadoop`; the driver writes `curated/hadoop/<S>/<R>/phase4-jsonl/`,
keyed by (snapshot, run ID) only (P15-WO-01 review finding 7: two output roots with the same
`--attempt` and snapshot would collide; the driver refuses a non-empty target, so that is refused,
not overwritten). `run-bounded-pipeline.sh` puts `--attempt` into both the output root and the
driver argument, and (P15-WO-06a) refuses an attempt that an earlier Hadoop run of the same
snapshot claimed in this repository's evidence, because the output root expires after 14 days
while the export folder does not (`scripts/README.md`, "Used attempts"). The EMR role (`modules/workflow`, `emr_rw`) already allows `s3:GetObject`,
`s3:PutObject`, `s3:AbortMultipartUpload` and `s3:ListMultipartUploadParts` on
`curated/hadoop/*`, and `s3:ListBucket` on the curated bucket for prefixes `curated/hadoop/*`; the
bucket uses SSE-S3 (no KMS grant needed). No DeleteObject matches `*.jsonl` or
`export-manifest.json`, so a failed export leaves its partial objects; recovery is a new
`--attempt` (a new run ID and folder) or a human cleanup (P15-WO-01 review finding 1). Widening
DeleteObject is a human security decision and is not made here.

**First-run check: EMRFS probes under `curated/hadoop/` (P15-WO-01 review finding 5; unverified).**
S3 answers a HEAD of a missing key with 404 only when the caller "has the s3:ListBucket permission
on the bucket", otherwise with 403 (https://docs.aws.amazon.com/AmazonS3/latest/API/API_HeadObject.html).
The role's ListBucket carries an `s3:prefix` condition, and a HEAD request has no prefix, so whether
S3 counts it is not documented. EMRFS checks for a file or a parent "directory" by HEAD (and LIST)
before it creates one; if such a HEAD of a missing key under `curated/hadoop/` (or of the key
`curated/hadoop` itself, which `curated/hadoop/*` does not match) returns 403, EMRFS may report
AccessDenied instead of "not found" and the export fails. The same design covers the
`bounded-run/` and `graph/spark/` outputs, which have not run live yet either. Check in the first
real run (Experiment A): the Hadoop step's stderr and `stdout.gz` must show no `AccessDenied` or
`403` for the curated bucket, and `export-manifest.json` must exist. If it fails that way, the
options (each an IAM change for the human's security review, not made here) are: allow
`s3:ListBucket` on the curated bucket without the prefix condition, or add the parent keys
(`curated/hadoop`, `curated/hadoop/<S>`, ...) to the GetObject resources. P15-WO-24a made the
first of these (on all four project buckets; next section).

## Spark runtime on EMR and the submitter trust (P15-WO-24)

**Cause.** EMR 7.12.0 ships Spark 3.5.6 on Scala 2.12.18. The Spark assembly is Scala 3, built
against Spark 3.5.9's Scala 2.13 artifacts (`project/Versions.scala`), and bundles scala-library
2.13. EMR's `spark-submit` put Scala 2.12 first, so A3-r2 failed at the first varargs call
(`NoSuchMethodError: scala.runtime.ScalaRunTime$.wrapRefArray`, P15-WO-23). Scala 3 can only use
2.13 artifacts, so EMR's own Spark cannot host the jar.

**Change (human decision "Fix Spark today", 2026-11-21).** `modules/workflow` `spark_step_script`:
the Spark step is a `bash -c` wrapper inside the unchanged `timeout --kill-after=120 840`
(ActionOnFailure, class, jar and every argument unchanged). It copies the staged Apache Spark 3.5.9
for Scala 2.13 tarball, `hadoop-aws-3.3.4.jar` and `aws-java-sdk-bundle-1.12.262.jar` from
`bounded-run/course/inputs/spark-runtime/` (the nodes have no internet route), checks each with
`sha256sum` against the execution input `sparkRuntimeSha256` (three 64-hex values; the Validate
state requires them, and `scripts/run-bounded-pipeline.sh` compares them with each object's stored
SHA-256 before start-execution), then runs that tarball's `spark-submit --master yarn --deploy-mode
client` with `HADOOP_CONF_DIR=/etc/hadoop/conf`. S3 goes through s3a (`fs.s3.impl` is
`S3AFileSystem`, so every `s3://` argument and provenance URI stays), with instance-profile
credentials, the regional endpoint, `fs.s3a.directory.marker.retention=keep` and
`fs.s3a.bucket.probe=0`. Dynamic allocation runs with shuffle tracking (no external shuffle
service). Memory: driver and executors 4g, 2 cores per executor (EMR's spark-defaults are not read).
**Stated deviation:** Apache Spark 3.5.9/2.13 on EMR's YARN and HDFS instead of EMR's Spark
3.5.6/2.12 (EMRFS, the EMRFS S3-optimized committer and the EMR Spark history server are not used).

**Old-API output committer (P15-WO-32; human decision "Fix both, restart A", 2026-11-21).**
Cause: A3-r4 ran every analytics job and the Parquet exports, then failed on the first loader
export write (`RDD.saveAsTextFile` in `LoaderExport.writeLines`, the old `mapred` API) with
`ClassNotFoundException: org.apache.hadoop.mapred.DirectFileOutputCommitter` at
`JobConf.getOutputCommitter`. With `HADOOP_CONF_DIR=/etc/hadoop/conf` the Apache 3.3.4 client reads
EMR's `mapred-site.xml`, whose `mapred.output.committer.class` names EMR's own committer, which the
Apache classpath does not have (stderr tail `target/experiments/p15-a3-spark-10k-r4/spark-step-stderr.tail.txt`).
Fix: `spark_conf` adds `spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter`
(Hadoop's default, the committer the local tests use and the one `emr_delete` was written for); a
`spark.hadoop.*` value is set on the Hadoop configuration programmatically, and 3.3.4's
`Configuration.getProps` applies that overlay after the site resources, so it wins over
`mapred-site.xml` (read from the 3.3.4 bytecode). Audit of the other EMR-only class names on the remaining
writes (loader exports and `FileSystem.create` of the run files): Hadoop 3.3.4's old-API
`FileOutputCommitter` builds the new-API `FileOutputCommitter` directly (no
`mapreduce.outputcommitter.factory.*` lookup, read from the 3.3.4 bytecode); the Spark SQL committer
settings (`spark.sql.sources.commitProtocolClass`, `spark.sql.parquet.output.committer.class`) are
EMR `spark-defaults` values for EMR's Spark, which this wrapper does not read
(`SPARK_CONF_DIR` is the tarball's), and the Parquet exports of A3-r4 succeeded with them unset;
`fs.s3.impl` is already `S3AFileSystem`, and no `s3n://` or `s3a://` path is used. Nothing else is
changed. Not verified live; A attempt 5 is the check.

**IAM: one EMR instance-role change (P15-WO-24a, code-review condition C2; security change
approved by the human, 2026-11-21).** `modules/workflow` `aws_iam_role_policy.emr_ec2` gets one new
statement, `ListProjectBucketsForHeadOfMissingKeys`: `s3:ListBucket` with no condition on exactly
the artifact, raw, curated and graph buckets. Reason: s3a HEADs keys that may not exist (the
run-directory existence check, `SaveMode.ErrorIfExists`, directory probes), and without
`s3:ListBucket` S3 answers a HEAD of a missing key with 403 instead of 404. A HEAD never carries
`s3:prefix`, so the existing prefix-conditioned statement `ListPipelinePrefixes` (`s3:ListBucket` and
`s3:ListBucketMultipartUploads` under `bounded-run/*`, `raw/*`, `curated/hadoop/*`,
`curated/entity-resolution/*`, `graph/spark/*`) cannot cover it; it stays unchanged. Effect: the EMR
role can list every key name in those four buckets. It can read, write or delete no object beyond
the existing statements. No other action or resource changes. The runtime keys are under
`bounded-run/*`, which the role already reads. By reading of the s3a 3.3.4 request pattern, the rest
fits the existing statements: GET needs `s3:GetObject` (granted on the input and output prefixes),
PUT and multipart are `s3:PutObject` plus `AbortMultipartUpload`, copy (rename) is GET plus PUT, and
deletes are bulk `DeleteObjects` of committer temporaries (`*/_temporary/*`, markers included) and
of the two pre-rename part-name shapes, all inside `emr_delete`. With markers kept, s3a deletes no
parent marker; with the bucket probe off it makes no HeadBucket. Not verified live.

**Submitter trust (security change approved by the human, 2026-11-21).** `modules/embedding-worker`
`aws_iam_role.submitter`: the statement that trusted the account root with
`aws:MultiFactorAuthPresent = true` is replaced by one that names only
`arn:aws:iam::<account>:role<submitter_human_role_path><submitter_human_role_name>`, by default
`arn:aws:iam::<account>:role/managed/AccountFullAccessRole` (the human's admin role; its IAM path
`/managed/` was read by the human with `aws iam get-role`, P15-WO-24a), with no condition. The path
must match `^/([A-Za-z0-9+=,.@_-]+/)*$` and the name `^[A-Za-z0-9+=,.@_-]{1,64}$` (no wildcard). Reason: `aws login` (AWS Builder ID) sessions never carry
`aws:MultiFactorAuthPresent`, so assuming the role failed with AccessDenied and Experiments C and F
could not send jobs. The ecs-tasks statement, the role policy (`sqs:SendMessage` on the job queue
only) and `max_session_duration = 3600` are unchanged. Effect: only sessions of that one role can
assume the submitter (the root principal, which delegated to every IAM identity of the account with
an allowing identity policy, is gone), and MFA is no longer required for them.

## Phase 15 price inputs (us-east-1)

Per-hour or per-unit public prices of what Phase 15 adds on top of the idle stack, for the budget
plan. "record" = read on 2026-11-16 into `docs/agent-runs/phase-12/verification/public-pricing-2026-11-16.md`
(its status column applies: "example" = from a worked example on the AWS page, "consistent" = from
third-party guides that agree). "UNVERIFIED" = not read from a public page in Phase 12 or in this
work order (no tool here reaches the pricing pages; retrieval date: none). Derived figures are
computed from the rates in the same row.

| Resource | Price | Status | Source |
|---|---|---|---|
| EMR m6g.xlarge, EC2 on-demand (per node) | about $0.154/hour | UNVERIFIED | https://aws.amazon.com/ec2/pricing/on-demand/ |
| EMR uplift, m6g.xlarge (per node) | about $0.0385/hour | UNVERIFIED | https://aws.amazon.com/emr/pricing/ |
| Spot m6g.xlarge | not used since P15-WO-42 (B scales the on-demand core fleet; no task fleet) | n/a | n/a |
| EMR fixed mode (A): 2 nodes | about $0.385/hour plus EBS | UNVERIFIED (derived from the two rows above) | as above |
| EMR managed mode (B): up to 3 nodes, all on-demand (P15-WO-42) | about $0.385/hour at 2 nodes, at most about $0.578/hour while the second core node runs, plus EBS | UNVERIFIED (derived) | as above |
| Loader batch task (0.5 vCPU, 2 GB, ARM) | $0.0233/hour ($0.03238/vCPU-hour, $0.00356/GB-hour) plus its public IPv4 $0.005/hour | record ("consistent"; IPv4: AWS page) | https://aws.amazon.com/fargate/pricing/ ; https://aws.amazon.com/vpc/pricing/ |
| Entity-resolution batch task (1 vCPU, 8 GB, ARM; P15-WO-09, human decision 2026-11-20 "bigger ER task") | $0.0609/hour (1 x $0.03238/vCPU-hour + 8 x $0.00356/GB-hour) plus its public IPv4 $0.005/hour, so $0.0659/hour; on demand only, $0 idle | rates re-verified 2026-11-20 (`docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md`); the sum is derived | https://aws.amazon.com/fargate/pricing/ ; https://aws.amazon.com/vpc/pricing/ |
| Embedding-worker task (0.25 vCPU, 1 GB, ARM) | $0.0167/hour including its public IPv4 | record (derived, as the API task in "Cost effect of P12-WO-02b") | as above |
| Neptune I/O (bulk load) | $0.20 per million I/O requests | record ("example") | https://aws.amazon.com/neptune/pricing/ |
| DynamoDB on-demand | $0.625 per million write request units, $0.125 per million read request units | verified 2026-11-20 (`docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md`) | https://aws.amazon.com/dynamodb/pricing/on-demand/ |
| S3 Vectors | PUT $0.20/GB (128 KB minimum per PUT); queries $2.50 per million plus data processed; storage $0.06/GB-month | record ("example") | https://aws.amazon.com/s3/pricing/ |
| Step Functions Standard | $0.000025 per state transition, 4,000 free per month | record ("example") | https://aws.amazon.com/step-functions/pricing/ |
| SQS standard queue | about $0.40 per million requests after 1 million free per month | UNVERIFIED | https://aws.amazon.com/sqs/pricing/ |
| CloudWatch | custom or detailed metrics about $0.30 per metric-month; Logs ingestion about $0.50/GB; GetMetricData about $0.01 per 1,000 metrics requested | UNVERIFIED | https://aws.amazon.com/cloudwatch/pricing/ |

Not in this table: Anthropic and Voyage calls (not AWS; not seen by AWS Budgets), data transfer,
and S3 request charges (small at this scale; UNVERIFIED). The idle-stack floor ($0.14/hour, Neptune
an unverified upper estimate) is in the Phase 15 prompt, amendment 7.

## Shared evidence lookup (P15-WO-10)

Human decision 2026-11-20 ("Shared lookup table"), design and binding names in
`docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md`: `GET /v1/evidence/{id}`
read only the answering task's in-memory index, so with more than one API task it could miss.

- Table `EvidenceLookup` (`modules/dynamodb`): physical name `<prefix>-evidence-lookup`, partition
  key `lookupKey` (string; a hash of caller principal and evidence ID, computed in `modules/core`),
  no sort key, TTL on `expiresAt`, on-demand, the AWS-owned key (O6), PITR off (a disposable TTL
  table, decision 8's rule), deletion protection off in cleanup mode like every table.
- Config: `dynamoDb.evidenceLookup` = the physical name, through `config_table_names` into the
  common task environment (`SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP`), the same path as
  `dynamoDb.evidenceBundle`. Until P15-WO-11 adds the field to the core schema the resolver ignores
  the variable (environment overlays are read per known field), so this change can be applied first.
- IAM (a security change for human review): the API task role (`<prefix>-runtime-task`) gets one
  statement, Sid `EvidenceLookup`, `dynamodb:GetItem` and `dynamodb:PutItem` on the table ARN only;
  the table is taken out of that role's general `ReadDynamoDb` statement, so the role has no
  `BatchGetItem`, `Query` or `DescribeTable` on it. The loader, embedding and entity-resolution task
  roles and the embedding-worker role do not name it. The hand-made read-only role keeps its
  existing account-wide read and gets nothing new.
- Plan effect against a live stack (by reading the configuration and the rollback fixture, which
  shows what an environment change of every task does; not planned against AWS): 1 create
  (`module.dynamodb.aws_dynamodb_table.this["EvidenceLookup"]`), 1 in-place update
  (`module.runtime.aws_iam_role_policy.task["runtime"]`), and, because the common environment gains
  one variable, the same eight entries as an `image_tag` change: the five task definitions
  replaced (delete,create: a new revision registered, the old one deregistered), the API and worker
  services and the batch-task state machine updated in place. No stateful resource is deleted or
  replaced. The offline mock plan of a fresh root counts 241 creates (was 240) and 19
  `aws_dynamodb_table` (was 18).
- Teardown: `cleanup.sh` destroys the table with the rest; its destroy count is one higher than for
  the same stack without it, so the human's cleanup record `destroy-count` must match the preview.
- Cost (verified 2026-11-20): $0 idle (on-demand, no capacity). One lookup item is well under 1 KB:
  a `PutItem` is 1 write request unit ($0.625 per million) and a strongly consistent `GetItem` 1 read
  request unit ($0.125 per million); one write and one read per answered query is about $0.00000075,
  under $0.001 per 1,000 queries. Storage at TTL-bounded size is negligible (storage price not in the
  2026-11-20 record).

## Remote state design (not built; O8)

State is local (`envs/course/terraform.tfstate`, gitignored) because the course environment lives
for one or two short windows and is then destroyed, and a state bucket is one more resource to
protect and clean up. The remote design for a persistent environment:

```hcl
terraform {
  backend "s3" {
    bucket       = "<state bucket, created once by hand or by a bootstrap root>"
    key          = "scholarchain/<env>/terraform.tfstate"
    region       = "us-east-1"
    encrypt      = true      # SSE on the state object
    use_lockfile = true      # native S3 lockfile (no DynamoDB lock table)
  }
}
```

The state bucket: versioning on (state history and recovery), public access blocked, TLS-only
policy, SSE-S3 or a customer-managed KMS key, a lifecycle rule expiring noncurrent versions after
90 days, access limited to the deploy role and the read-only plan role (read). Migration:
`terraform init -migrate-state` after adding the block.

## Running a plan

```bash
scripts/plan.sh --env course --bootstrap   # step 1 of the deploy order: the two ECR repositories only
scripts/plan.sh --env course               # everything (the API starts with api_min_tasks = 1)
scripts/plan.sh --env course --review-only # from a dirty tree, for reading only (deploy.sh refuses it)
```

`plan.sh` refuses a dirty tree before any AWS or Terraform call (P12-R2-03): a saved plan carries
its own copy of the configuration, so a plan of uncommitted files is the plan of no commit. `git
status` does not show gitignored files, and Terraform loads some of them by itself: `override.tf`,
`*_override.tf` and their `.tf.json` forms, and `*.auto.tfvars` (all gitignored here), plus
`terraform.tfvars` and `*.auto.tfvars.json`, which are not ignored and so already make the tree
dirty. P12-R3-01: `plan.sh`, `deploy.sh`, `rollback.sh` and `cleanup.sh` (P12-R4-04) also
refuse, before any call, when a gitignored file under `infra/terraform/` has one of those names
(`lib/common.sh` `require_no_ignored_tf_inputs`). The environment can change a plan in the same
way, so the four scripts also refuse any exported `TF_VAR_*`, `TF_CLI_ARGS` or `TF_CLI_ARGS_<cmd>`
variable (P12-R4-05), and `TF_WORKSPACE` (another workspace, so another local state),
`TF_CLI_CONFIG_FILE` and its legacy name `TERRAFORM_CONFIG` (another CLI configuration, whose
`provider_installation` or `dev_overrides` can swap the provider binary), and `TF_DATA_DIR`
(P12-R5-02; https://developer.hashicorp.com/terraform/cli/config/environment-variables;
`require_no_tf_env`, only the names are printed). A workspace chosen with `terraform workspace
select` is stored in `.terraform/environment` (gitignored) with the same effect as
`TF_WORKSPACE`, so after `terraform init` the four scripts also require `terraform workspace show`
to print `default` and refuse otherwise (P12-R6-03; `require_default_workspace`). Residuals, not refused: the default CLI
configuration file (`~/.terraformrc`), which can hold the same `provider_installation` or
`dev_overrides` blocks, so the human keeps it free of them (Terraform prints a warning when
`dev_overrides` is active); and `TF_PLUGIN_CACHE_DIR`, whose cached providers are still checked
against the committed lock file's hashes. `require_no_ignored_tf_inputs` refuses when `git
ls-files` fails (P12-R5-03). `cleanup.sh --execute`
also refuses to run Terraform as `ScholarChainReadOnly` or the deployment role (P12-R4-04). The one extra variable file allowed is the one named on the
command line, `--var-file <path>.local.tfvars` (not auto-loaded; `plan.sh` and `rollback.sh`). With
`--review-only` `plan.sh` plans anyway (and notes such a file) and records `plan_review_only =
true` in the plan's variables; `deploy.sh` refuses any plan with that value, even under a matching
signed record.

`plan.sh` requires the caller to be the `ScholarChainReadOnly` role. If the profile
`scholarchain-readonly` assumes its role from a source profile that Terraform's AWS SDK cannot load
(the provider fails with `failed to load assume role ... of profile scholarchain`), the human
exports the read-only role's session into the shell and runs the plan without a profile:

```bash
eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)"
AWS_REGION=us-east-1 scripts/plan.sh --env course
```

Note on this account: on 2026-11-16 an AWS Organizations SCP explicitly denied the read-only role
`ec2:DescribeAvailabilityZones`, `ec2:DescribeVpcs`, `ec2:DescribeManagedPrefixLists`,
`rds:Describe*`, and list calls of DynamoDB, ECS, ECR, Step Functions, EMR, Secrets Manager,
S3 Vectors and Cost Explorer. Availability Zones and the CloudFront prefix list are therefore
given explicitly in `course.tfvars`. If the same SCP applies to the apply identity, the apply
fails; the human must lift it (the Paid Plan, item 31) before applying, and a plan with refresh
after the first apply needs those describe permissions too.

Cause, found in Phase 14 (`docs/agent-runs/phase-14/run-status.md`, "Cause and fix of the
denials"): the denials came from the organization SCP `AdvancedModeRegionRestrictionSecurityControlPolicy`
(attached to the organization Root), statement `UsEast1Partitional`, which denied every action
except a list of global services in us-east-1, because the project's home Region is us-east-2 while
this configuration deploys to us-east-1 (Phase 12 decision 1). The Paid Plan alone did not lift it
(the first diagnosis, the project spend limit, was wrong). The human removed only that statement in
the AWS Organizations console on 2026-11-18 (a security change outside Terraform; it applies to every
account in the organization); `UsWest2Partitional` and `RegionFloor` (deny every Region except
us-east-1, us-east-2, us-west-2) stay. If the statement comes back (a new account, a reset of the
policy), the bootstrap apply is denied again before anything is created.

The read-only role also needs `ScholarChainPlanReadS3Vectors` (see "Read-only role") for every
refreshing plan once the vector bucket exists: the AWS-managed `ReadOnlyAccess` lacks
`s3vectors:ListTagsForResource`. A plan of an empty state (the first bootstrap and full plans) does
not need it.

### Long applies: a self-renewing CLI profile, and the persistent-terminal pitfall

The full apply waits for the Neptune writer and the CloudFront VPC origin and took longer than one
exported session (Phase 14: `ExpiredToken` after about 7 minutes, two resources left tainted). For
`deploy.sh --execute`, `rollback.sh --execute` and `cleanup.sh --execute`, use an AWS CLI profile
whose credentials renew themselves, for example in the human's own `~/.aws/config` (no repository
file; the profile name `scholarchain-tf` is the Phase 14 one, `scholarchain` the human's login
profile):

```ini
[profile scholarchain-tf]
region = us-east-1
credential_process = aws configure export-credentials --profile scholarchain --format process
```

`credential_process` runs the command each time the SDK needs credentials, so Terraform gets fresh
ones from the underlying login during the apply
(https://docs.aws.amazon.com/cli/latest/userguide/cli-configure-sourcing-external.html). Then run
`AWS_PROFILE=scholarchain-tf scripts/deploy.sh ... --execute`.

Pitfall (Phase 14, the first rerun of the full deploy): a terminal that still holds the read-only
role's exported keys (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`, from the
`eval "$(aws configure export-credentials ...)"` used for `plan.sh`) overrides `AWS_PROFILE`:
environment credentials come before the profile in the credential chain
(https://docs.aws.amazon.com/cli/latest/userguide/cli-configure-envvars.html), so Terraform would run
as `ScholarChainReadOnly`. `deploy.sh`, `rollback.sh` and `cleanup.sh` refuse that identity before
any change (P12-R3-09), but the clean fix is a fresh terminal for the apply, or
`unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN` before it. Keep the plan terminal
(read-only keys) and the apply terminal (`AWS_PROFILE=scholarchain-tf`) apart.

Offline checks that need no credentials: `scripts/test/run-all.sh` (all script tests, including
`test-terraform-offline.sh`, a mock-provider plan of the root and of five modules: runtime,
embedding-worker, batch-runner, identity, observability).

## Deploy order, rollback, cleanup

Approval records bind a source commit, not HEAD (a commit cannot contain its own hash). At a
clean commit C: `plan.sh` prints the plan sha256 and `git-sha: C`; the human writes
`docs/agent-runs/<phase>/human-gate-deploy-<...>.md` with `git-sha: C`, `plan-sha256`,
`allow-destructive`, `allow-scale-down` and the cost lines (format in `scripts/deploy.sh`) and
commits it (HEAD becomes C+1); `deploy.sh` accepts HEAD only when it is C or a descendant whose
changes from C are all under `docs/agent-runs/`, applies the plan whose `image_tag` is C, and
builds and tags the image as C.

Item 29 sets the API default to 1 task, so the services image must exist in ECR before any plan
creates the API service. The bootstrap order solves that inside the 1-task default (the earlier
PROPOSED 0-task override is withdrawn; the human answered P12-R1-04 with item 29):

1. `plan.sh --env course --bootstrap`: a plan of only the two ECR repositories and their lifecycle
   policies (`-target`; Terraform reserves `-target` for exceptional cases, and creating the image
   store before the image is one). Human record; `deploy.sh --plan-file <bootstrap plan> ... --execute`
   (deploy.sh recognises a bootstrap plan: no image, no revision check, no smoke test).
2. (Corrected after Phase 14.) The three Secrets Manager entries
   `scholarchain-course/{api-token,anthropic,voyage}` are created only by the FULL apply (step 3;
   `modules/identity`, the bootstrap targets ECR only), so their values cannot be put in place
   before the full plan. During the full apply, from a SECOND terminal with the human's own
   credentials, the human puts the three values in place from local files as soon as the entries
   exist (`aws secretsmanager put-secret-value --secret-id <arn> --secret-string file://<local file>`,
   item 31; the ARNs are printed by `aws secretsmanager list-secrets` or, after the apply, by the
   `secret_arns` output). The entries have no dependencies and are created at the start of the
   apply, while the API service waits for the Neptune cluster endpoint and is created minutes later.
   The services read the Anthropic and Voyage keys once at startup and exit with code 2 when
   either is missing; a missing API token keeps `/readyz` and every `/v1` route at 503 until about
   15 s after it appears (Phase 14 run-status, "Full deploy, value order"). If the API task started
   before the keys were in place, the ECS service replaces it; a smoke failure in `deploy.sh` then
   means "put the values in place and run the smoke test again", not a rollback.
3. `plan.sh --env course` (everything); human record; `deploy.sh ... --push-image [--deployer-profile <profile>] --execute`
   builds and pushes `<services repo>:<git sha>` and `<batch repo>:<git sha>` (P13B-B7) BEFORE the
   apply, checks read-only that both images exist, applies, verifies the revision and runs
   `smoke-test.sh` (token from Secrets Manager). `deploy.sh` refuses a full plan whose repositories
   are not in state ("apply the bootstrap plan first") and refuses to apply a full plan whose
   services or batch image is missing. It still refuses a plan that
   lowers a running service's capacity unless the record says `allow-scale-down: yes`.
4. Rollback (image revision only): `scripts/rollback.sh --env course --to-sha <sha> --approval-record <record> [--var-file infra/terraform/envs/course/course.local.tfvars] --execute`
   (paths from the repository root).
   The rollback record names the environment and the target SHA (not HEAD). First, a no-drift
   check (P12-R5-01): `rollback.sh` plans HEAD at the DEPLOYED `image_tag` (the `image_tag`
   output in state) and refuses unless that plan changes nothing; an entry that would import a
   resource (`change.importing` set, even with action `no-op`) counts as a change there and is
   refused by the rollback filter too (P12-R6-05). So HEAD has no committed but
   unapplied change (and AWS no change outside Terraform) against what is deployed, and every
   change in the rollback plan comes from the `image_tag` variable alone. If HEAD has drifted,
   deploy it first (plan.sh + deploy.sh) or roll back from the deployed commit. After a rollback
   the `image_tag` output names the target image, not the configuration commit, so
   `rollback.json` records both: `headSha` (the commit whose configuration was applied) and
   `previousImageTag` (the image tag deployed before the rollback) (P12-R6-04); `deployment.json`
   records `headSha` and `gitSha`. The deployed commit to roll back from is the latest record's
   `headSha`. What this does
   not add: the rollback still applies HEAD's configuration at the allowed addresses (the new task
   definitions carry HEAD's roles and environment, and the state machine's whole definition is
   rewritten), which the no-drift plan has shown equal to what is deployed. The rollback plan is then limited,
   by address, to what an image_tag change plans (P12-R4-01): the five task definitions whose
   image follows `image_tag` (services, the three batch families, the embedding worker) replaced,
   the API and worker services updated, and the batch-task state machine updated with only its
   `definition` changing (it embeds the batch task-definition ARNs; its role policy uses family
   ARNs, `task-definition/<family>:*`, so it does not change). That set is what
   `envs/course/tests/image_tag_change.tftest.hcl` plans after a mock-provider apply, and
   `test-terraform-offline.sh` checks it against the fixture `test-rollback.sh` uses. Pass the same `--var-file` as `plan.sh` when budget
   e-mails are set (P12-R3-03), or the plan would delete the e-mail subscriptions and the filter
   would refuse it. Only the last 5 images are kept (item 27). With `--execute`, `deploy.sh` and
   `rollback.sh` refuse to run Terraform as `ScholarChainReadOnly` or as the deployment role
   (P12-R3-09), before any push or plan.
   Batch image (P13B-R3-01): the rollback plan points the three batch task definitions and the
   embedding worker at `<batch repo>:<target sha>` too, and no batch tag exists for a commit before
   P13B-B7 (or after the lifecycle rule expired it). Before any plan, `rollback.sh` checks read-only
   that both `<services repo>:<target sha>` and `<batch repo>:<target sha>` exist. A missing
   services tag is always refused. A missing batch tag is refused unless the human's record says
   `allow-missing-batch-image: yes`, which accepts that batch runs and any embedding worker that
   starts, or is running during the rollback, fail to pull their image until a later deploy. Any
   other lookup error (access denied, timeout) is refused whatever the record says. `rollback.json`
   records `batchImage` (`present` or `missing-allowed`) and `batchImageDigest`.
5. Stage the pipeline inputs (P12-R3-08). The human uploads them with their OWN credentials (the
   deployment role has no `s3:PutObject`), to `s3://<bucket_names.artifact>/bounded-run/course/inputs/`:
   the Hadoop jar (`sbt hadoop/assembly`; key `jars/scholarchain-hadoop-assembly.jar` unless
   `SC_HADOOP_JAR_KEY` names another), `bootstrap/fetch-dtd.sh`
   (from `scripts/emr/fetch-dtd.sh`), `dtd/dblp-2023-06-28.dtd`, the committed bounded sample
   files and, for Spark, the Spark jar (`jars/scholarchain-spark-assembly.jar`, the default
   `--spark-jar-key`) and the two configuration documents `config/application.conf` and
   `config/spark-analytics.conf` (the only keys `run-bounded-pipeline.sh` accepts, P15-WO-16; the
   ordered list with commands, records and read-only checks is `scripts/README.md`, "Staging
   before Experiment A"); for example
   `aws s3api put-object --bucket <bucket> --key bounded-run/course/inputs/bootstrap/fetch-dtd.sh --body scripts/emr/fetch-dtd.sh --checksum-algorithm SHA256`.
   Every input is uploaded as one PUT with `--checksum-algorithm SHA256` (P15-WO-16a): the
   workflow engine refuses an input without a whole-object SHA-256 checksum (`aws s3 cp` of a file
   above 8 MiB gives a composite one) and records each in `run-summary.json` `inputs.checksumsSha256`.
   Everything under `bounded-run/` (inputs and outputs) EXPIRES after 14 days (data-lake lifecycle
   rule), so stage again before a run that is more than 14 days after the upload; the run scripts
   copy each manifest and its counters to a local report. `run-bounded-pipeline.sh` checks every
   key read-only (`head-object`) before it starts anything. Phase 15 DBLP prefixes (about 10k and
   50k works of the pinned 2026-11-01 release, `datasets/.cache/`): `scripts/stage-dblp-prefix.sh
   --env course --file <prefix> --object dblp-2026-11-01-<name>.xml` (dry run: sha256 and bytes),
   a human record `approval: stage-input`, then `--execute`: create-only, with the SHA-256 checksum
   S3 verifies (`scripts/README.md`, "stage-dblp-prefix.sh").
6. Bounded pipeline: `scripts/run-bounded-pipeline.sh --engine workflow --env course ...` starts the
   state machine (values from `terraform output`; see the script header; `--attempt` 1..99).
   Phase 15: `--capacity fixed --max-instances 2` (Experiment A) or `--capacity managed
   --max-instances 3` (Experiment B) from the same deployed stack, `--dblp-object <name>
   --dblp-sha256 <sha256>`, and the record line `capacity: fixed|managed` ("EMR in Phase 15" below).
7. One-off batch task (loader or entity-resolution; P12-R3-04; `embedding` is not a one-off family:
   it runs only as the embedding-worker service, and `run-batch-task.sh` refuses it because the
   one-off embedding task role cannot receive from the queue, P13B-B7, review P13B-R3-04 b and
   P13B-R10-03): `scripts/run-batch-task.sh
   --env course --family <f> --args-json '<json array>'` (dry run; the command sent is
   `[<f>, <args>...]` for the BatchMain dispatcher) prints the `task-definition` and `command-sha256`
   lines; the human writes `human-gate-batch-<...>.md` with them, `attempt`,
   `max-minutes` and the cost lines, commits it, and runs the same command with `--approval-record
   <record> [--deployer-profile <profile>] --execute`. The batch-task state machine stops the task at
   `--max-minutes` even if the script is interrupted. For `entity-resolution`, `--max-minutes` is
   at least 11 and a given `--max-seconds` at least 495 (the run-time floor, P13B-B7-FOLLOW-06:
   one adjudication call's derived 435 s timeout plus a 60 s reserve, P13B-B6-REPAIR-02); the
   script refuses a lower value before any AWS call. The entity-resolution task is 4 vCPU / 30 GB
   (P15-WO-39, for B2; was 1 vCPU / 8 GB for Experiment A, P15-WO-09; `modules/runtime`
   `batch_sizes`): the job holds the whole Phase 4 export in memory, about 5.5 to 7.2 heap bytes per
   input byte (P15-WO-05), and its input limit is min(2,147,483,639, the JVM's maximum heap / 8)
   (`services-er-input-limit/1`). At `-XX:MaxRAMPercentage=75.0` (`docker/batch/Dockerfile`) the
   heap is 23040 MiB, so heap / 8 is about 3.02 GB and the 2,147,483,639-byte ceiling applies; B2's
   input with the K = 5 candidate cap is 1,249,220,325 bytes (measured locally by P15-WO-38; P15-WO-29
   estimated 1.23 GB), 58 % of the limit, and its heap need of at least about 9.99 GB is 0.41 of the
   heap (not measured on the task). 2 vCPU /
   16 GB was not chosen (heap 12288 MiB, 1.3x the need; limit about 1.61 GB, 77.6 %). Cost: $0.23632
   per running hour (4 x $0.03238 + 30 x $0.00356) plus the public IPv4 $0.005, $0.24132 per hour.
   Uncapped B (about 4.30 GB) exceeds the ceiling at any task size. The loader task is 2 vCPU /
   16 GB (P15-WO-39a, for B4; was 0.5 vCPU / 2 GB): the loader holds every selected file of the run
   at once with its parsed rows (`modules/storage` `LoadSettings`, "Memory bound"). Estimated files
   read: A about 137 MB (A3-r5 record counts x the bytes per line of a local run of the same Spark
   code), B at 5x about 683 MB, held at an estimated 5-8x: a peak of about 3.4-5.5 GB, against a
   1.5 GiB heap at 2 GB; storage-engineer's own B4 estimate (P15-WO-41) is 4-6 GB. The 12 GiB heap
   at 16 GB is 2.3x the upper estimate here and about 2.1x the 6 GB of P15-WO-41. $0.12172 per
   running hour (2 x $0.03238 + 16 x $0.00356) plus the public IPv4 $0.005. Per-file limit: since
   P15-WO-41 (storage-engineer) the `maxFileBytes` default and hard upper bound are 1 GiB
   (1,073,741,824 bytes; a larger file is refused, fail-closed; it was 268,435,456 bytes). B's
   largest loader file, the single semantic-summary JSON-lines part (Spark `partitions.output = 1`),
   is estimated at about 259-286 MB (4.5-5x A's about 57 MB), so the limit is about 3.75x the
   upper estimate. On the 1 vCPU / 8 GB task the
   limit was about 780 MB (805,306,368 bytes); the 2 GB task (limit about 195 MB) resolved about 30k
   works. The dry run
   prints the size, the hourly price and the cost bound for `--max-minutes`.
8. Teardown: `scripts/cleanup.sh --env course` first prints the preserve list (decision D7 of
   Phase 13: the local state file, never deleted; the reports bucket prefixes `evidence/` and
   `log-exports/`, which `--execute` downloads to `target/cleanup/<run>/preserved/` and counts
   before any state change; the run's own logs; the read-only role), then lists resources outside state that would break
   a destroy (running pipeline and batch-task executions, active ScholarChain EMR clusters, running one-off tasks)
   and refuses while any exists; then it plans the destroy on a state copy without the read-only
   role and lists every resource. A human record with `destroy-count` and
   `data-loss-acknowledged: yes`, then `--execute`: the same checks again, the count is compared
   with the record BEFORE any state change, then the role is removed from state (kept in AWS), the
   real destroy plan must match the preview, and it is applied. If `--execute` fails after the
   role was removed from state, follow "Teardown recovery" below; every such failure message of
   `cleanup.sh` names that section.

## Teardown recovery

What to do when `scripts/cleanup.sh --env course --execute` fails (P14-WO-09a; review
`docs/agent-runs/phase-14/reviews/p14-wo-09-code-reviewer.md`, findings 2 and 3). Every step below
that changes state or AWS is a human action; agents are denied `terraform import`, `apply` and
`destroy`. Statements marked "(inferred)" come from reading the code, not from a run.

The run directory `target/cleanup/course-<UTC timestamp>/` keeps: `execute.state-before.txt` and
`execute.state-after.txt` (the real state's addresses before and after the role's state rm),
`execute.state-rm.log`, `destroy.plan.log`, `destroy.tfplan` and `destroy.tfplan.json`,
`destroy.apply.log`, and `preserved/` (the `evidence/` and `log-exports/` copies, downloaded at
step 4 before any state change). Keep it.

Which case applies is in the `::fail::` line:

- "nothing was changed": a failure before step 5 (the record, a blocker, the preview, the count,
  a download). The real state is untouched. Fix the cause and rerun; a wrong count needs a new
  list mode and a new record.
- "the read-only role addresses are now OUT of the real state", "may already be OUT of the real
  state", "may have lost the read-only role addresses" or "may still have changed": case (a).
- "the real state LOST MORE than the read-only role addresses": case (a2).
- "the destroy may be PARTLY APPLIED", "resources remain in state after cleanup", or "the destroy
  plan was applied; whether resources remain is unknown": case (b).

(a) Failed after step 5, before the apply. The cause is one of: the state rm failed or reported
success with an address still there, the after-list of the real state failed, the real destroy
plan (or its `show -json`) failed, the plan deletes the read-only role or an attachment to it
(matched by value), or its count or addresses differ from the preview and the record. Nothing was
destroyed. The read-only addresses `module.foundation.aws_iam_role.readonly`,
`module.foundation.aws_iam_role_policy_attachment.readonly` and (P15-WO-06)
`module.foundation.aws_iam_role_policy.readonly_s3vectors` are, or may be, no longer in the real
state; the role, its attachment and its inline policy still exist in AWS. Check with `terraform -chdir=infra/terraform/envs/course
state list` (read-only).

1. To finish the teardown: fix the cause and rerun `--execute` with the same record. The rerun
   finds neither address, makes no state rm and prints "removed now: 0" for the copy and the real
   state, then goes on (offline test: `scripts/test/test-cleanup.sh`, "P14-WO-09a finding 1" and
   "finding 6"). The DESTROY count never includes the two addresses, so it does not change because
   they are gone. If the cause was a count or address difference, the record no longer matches:
   run list mode again and write a new record.
2. To abandon the teardown: put the read-only addresses back into state with the human's own
   credentials, then check with `state list` that all of them are there:

   ```text
   terraform -chdir=infra/terraform/envs/course import -var-file=course.tfvars -var=image_tag=<deployed tag> \
     module.foundation.aws_iam_role.readonly ScholarChainReadOnly
   terraform -chdir=infra/terraform/envs/course import -var-file=course.tfvars -var=image_tag=<deployed tag> \
     module.foundation.aws_iam_role_policy_attachment.readonly ScholarChainReadOnly/arn:aws:iam::aws:policy/ReadOnlyAccess
   terraform -chdir=infra/terraform/envs/course import -var-file=course.tfvars -var=image_tag=<deployed tag> \
     module.foundation.aws_iam_role_policy.readonly_s3vectors ScholarChainReadOnly:ScholarChainPlanReadS3Vectors
   ```

   The import IDs are the ones in the `import` blocks of `envs/course/main.tf`; `<deployed tag>` is
   the `image_tag` output. Without this, (inferred) the next `plan.sh` plan shows the two entries
   as imports, because those `import` blocks are still in `envs/course/main.tf`, and `rollback.sh`
   refuses any plan with an importing entry (P12-R6-05) until a reviewed deploy has applied the
   imports. If those `import` blocks are ever removed, the plan would instead try to create
   `ScholarChainReadOnly` and the apply would fail with `EntityAlreadyExists` (inferred).

(a2) The state rm removed more than the role. The `<` lines of the printed diff (also the
difference between `execute.state-before.txt` and `execute.state-after.txt`) are resources that
still exist in AWS but are no longer in state. Nothing was destroyed. Do not rerun: a rerun's
preview would not list them, so they would be left in AWS. A human restores them first, either
with `terraform import` of each lost address, or from `infra/terraform/envs/course/terraform.tfstate.backup`
after checking with `terraform state list -state=<that file>` that it holds them (inferred: the
local backend writes that backup when the state rm rewrites the state; not checked by this
script). Then case (a) applies.

(b) A failed or incomplete apply. Some resources may be destroyed and others remain; the role is
out of state and stays in AWS. A rerun with the same record is expected to refuse (inferred, by
reading `cleanup.sh`; not run against a partly destroyed environment) at one of:

- "no image_tag output: nothing is deployed in course", or "no region output" / "no bucket_names
  output" (the destroy plan sets the root outputs to null, and an output with no remaining
  dependency may be removed early: inferred, not verified);
- "cannot list s3://<reports bucket>/evidence/ (read-only call failed); refusing", when the
  reports bucket is already deleted;
- "the destroy plan has N resources; the record approved M; nothing was changed", when the
  outputs and the bucket remain but fewer resources are left.

Recovery, either way under a NEW human record (the old record's `destroy-count` no longer
describes what is left):

1. If list mode still runs (`scripts/cleanup.sh --env course`): it prints the new DESTROY list
   and count; the human writes a new record with that count and reruns `--execute`. The
   `preserved/` directory of the failed run stays the kept copy; the rerun downloads what is left
   of the two prefixes again.
2. If list mode refuses (outputs or the reports bucket gone): the human runs `terraform
   -chdir=infra/terraform/envs/course plan -destroy -var-file=course.tfvars -var=image_tag=<tag>
   -out=<file>` with their own credentials, reviews it (it cannot contain the two role addresses,
   which are out of state; check that no `aws_iam_role` named `ScholarChainReadOnly` or attachment
   to it is in it), records it in a new human record, and applies that plan. `<tag>` is the
   `image_tag` the failed run used: `.variables.image_tag.value` in
   `target/cleanup/<run>/destroy.tfplan.json`.

After either path, `terraform state list` should print nothing, and the role stays in AWS out of
state. To deploy into this account again later, import the two role addresses first (case (a),
step 2).

## Deployment role (item 26 as narrowed by human decision P12-R2-01, option b)

Who runs what:

- **Human's own credentials** (the caller's environment): every Terraform command (`plan.sh`;
  `terraform init/show/apply/output` inside `deploy.sh` and `rollback.sh`; `cleanup.sh`). All
  infrastructure, task-definition and service changes happen here.
- **Deployment role** (`deployer_role_arn`, assumed with MFA through a local AWS CLI profile the
  human configures): only the AWS CLI calls below.
  - `deploy.sh`, `rollback.sh`, `smoke-test.sh` and `run-batch-task.sh` pass that profile to those
    calls with `--deployer-profile <profile>` (never exported, so Terraform never sees it).
  - `run-bounded-pipeline.sh --engine workflow` makes only deployment-role calls, so the human runs
    it with `AWS_PROFILE=<profile>`.

Every action the role holds, and the script step that uses it (`modules/identity/main.tf`;
`modules/identity/tests/offline.tftest.hcl` asserts this exact set). Each citation names the
script, its `::step::` name (or, for `run-bounded-pipeline.sh`, its function) and the call text,
not a line number, so it does not drift (P13-R1-04); `scripts/test/test-doc-citations.sh` checks
that every cited call text occurs inside the cited step or function:

| Action (resource) | Script step and call |
|---|---|
| `ecr:GetAuthorizationToken` (`*`, no resource-level permission) | `scripts/deploy.sh` step "push the services and batch images": `awsd ecr get-login-password` |
| `ecr:BatchCheckLayerAvailability`, `BatchGetImage`, `CompleteLayerUpload`, `InitiateLayerUpload`, `PutImage`, `UploadLayerPart` (services and batch repositories, P13B-B7; https://docs.aws.amazon.com/AmazonECR/latest/userguide/image-push-iam.html) | `scripts/deploy.sh` step "push the services and batch images": `docker push "${url}:${SOURCE_SHA}"` |
| `ecr:DescribeImages` (services and batch repositories) | `scripts/deploy.sh` step "push the services and batch images": `awsd ecr describe-images` (does the tag exist); `scripts/deploy.sh` step "check that the images exist before the apply": `awsd ecr describe-images`; `scripts/rollback.sh` step "check that the target image exists": `awsd ecr describe-images`; `scripts/rollback.sh` step "check that the target batch image exists": `awsd ecr describe-images` (P13B-R3-01) |
| `ecs:DescribeServices` (API and graph services, P10-LATE-01b) | `scripts/deploy.sh` step "verify the deployed revision": `awsd_wait ecs wait services-stable`; `scripts/deploy.sh` step "verify the deployed revision": `awsd ecs describe-services`; `scripts/rollback.sh` step "verify the deployed revision": `awsd_wait ecs wait services-stable`; `scripts/rollback.sh` step "verify the deployed revision": `awsd ecs describe-services` |
| `ecs:DescribeTaskDefinition` (`*`, no resource-level permission) | `scripts/deploy.sh` step "verify the deployed revision": `awsd ecs describe-task-definition`; `scripts/rollback.sh` step "verify the deployed revision": `awsd ecs describe-task-definition` |
| `ecs:ListTasks` (this cluster) | `scripts/deploy.sh` step "verify the deployed revision": `awsd ecs list-tasks` |
| `ecs:DescribeTasks` (this cluster) | `scripts/deploy.sh` step "verify the deployed revision": `awsd ecs describe-tasks` |
| `secretsmanager:GetSecretValue` (api-token secret only) | `scripts/smoke-test.sh` step "read the API token from Secrets Manager": `awsd secretsmanager get-secret-value`; `scripts/write-api-auth-header.sh` step "read the API token from Secrets Manager": `awsd secretsmanager get-secret-value` (P15-WO-16, with `--deployer-profile`) |
| `states:StartExecution` (pipeline state machine; batch-task state machine) | `scripts/run-bounded-pipeline.sh` function "workflow_main": `aws stepfunctions start-execution`; `scripts/run-batch-task.sh` step "aws stepfunctions start-execution": `awsd stepfunctions start-execution` |
| `states:DescribeExecution` (the executions of those two state machines) | `scripts/run-bounded-pipeline.sh` function "workflow_main": `aws stepfunctions describe-execution` (the poll and the final read); `scripts/run-batch-task.sh` step "wait for the execution": `awsd stepfunctions describe-execution` (the poll and the final read) |
| `s3:GetObject` (artifact `bounded-run/*`) | `scripts/run-bounded-pipeline.sh` function "workflow_main": `aws s3api head-object` (the inputs and `_SUCCESS`; for a Spark run also the two configuration documents and the Hadoop run's `_SUCCESS` and `_run-manifest.json`, P15-WO-16); `scripts/run-bounded-pipeline.sh` function "workflow_main": `aws s3 cp` (`_run-manifest.json`) |
| `s3:ListBucket` (artifact bucket, prefix `bounded-run/*`) | `scripts/run-bounded-pipeline.sh` function "workflow_main": `aws s3api list-objects-v2` (the empty-output check of a run with the Hadoop step, and the run directory) |

Not held, so done only with the human's credentials through Terraform: `ecs:RegisterTaskDefinition`,
`ecs:DeregisterTaskDefinition`, `ecs:UpdateService`, `ecs:TagResource`, and every read a Terraform
refresh needs. Not held at all (P12-R3-04/06): `ecs:RunTask`, `ecs:StopTask` and `iam:PassRole`;
the batch-task state machine's own role (`modules/batch-runner`) runs and stops the one-off tasks.
Also not held: `states:StopExecution` and `states:RedriveExecution`.

The Terraform identity check of `deploy.sh` and `rollback.sh` (`lib/common.sh`
`refuse_terraform_identity`, P12-R3-09) is one plain `aws sts get-caller-identity` under the
caller's own credentials, the ones Terraform uses; it is not a deployment-role call.

## Required human actions (item 31)

1. Upgrade the account to the Paid Plan before Phase 14 (the SCP denies Neptune, EMR and many
   describe calls today; see "Running a plan"). Phase 14 showed that the Paid Plan is not enough:
   the organization region SCP statement `UsEast1Partitional` had to be removed too (done by the
   human on 2026-11-18; "Running a plan", "Cause, found in Phase 14").
2. Put the API token, the Anthropic key and the Voyage key into their Secrets Manager entries
   (`secret_arns` output) during the full apply, as soon as the entries exist (they are created by
   the full apply, not the bootstrap; "Deploy order" step 2), outside Terraform. The API token must
   be 32..4096 of `[A-Za-z0-9._~+/-]` (Auth.scala) and the token's principal needs the scopes
   `query:write` and `results:read` for the smoke test.
3. Activate the cost-allocation tags in Billing (management account), because Terraform cannot
   from this member account (O9).
4. Review and sign every plan (bootstrap, then full) in a human-gate record before `deploy.sh`.
5. Decide on the CloudTrail trail: check `aws cloudtrail describe-trails --include-shadow-trails`
   and set `enable_management_trail = true` only if no other trail already logs this account in
   us-east-1 (item 25).
6. Configure a local AWS CLI profile that assumes the deployment role (`deployer_role_arn`, with
   MFA) for `--deployer-profile` and `run-bounded-pipeline.sh`; the infrastructure apply keeps
   using the human's own credentials (P12-R2-01).
7. Stage the bounded-pipeline inputs with your own credentials, and again after the 14-day
   `bounded-run/` expiry ("Deploy order", step 5; P12-R3-08).
8. If you ever stop a batch-task execution by hand (`StopExecution`), also stop its task (`aws ecs
   stop-task`; the task's `startedBy` is the execution name): a stopped execution does not stop it.
   Do the same when an execution ends with `RunTaskFailed` or `StopTaskFailed`: look for a task
   with `aws ecs list-tasks --cluster scholarchain-course --started-by <execution name>` (P12-R4-02).

## Read-only role (decision 12, P12-R1-10)

`ScholarChainReadOnly` is imported and protected by Terraform itself, not only by `cleanup.sh`:

- `prevent_destroy = true` on the role and its policy attachment (`modules/foundation`): any plan
  that would delete or replace them while they are in state fails, including a plain
  `terraform destroy`;
- `deploy.sh` refuses any plan that deletes or replaces a role named `ScholarChainReadOnly` (matched
  by value, so a moved address is caught too); no approval record can allow it;
- `cleanup.sh` plans the teardown on a state copy without the read-only addresses and removes them
  from the real state (state only) just before the destroy.

Inline policy `ScholarChainPlanReadS3Vectors` (P15-WO-06, Phase 14 follow-up): the human added it by
hand on 2026-11-19 because `ReadOnlyAccess` lacks `s3vectors:ListTagsForResource`, which every
refreshing plan needs once the vector bucket exists. It is now `module.foundation.aws_iam_role_policy.readonly_s3vectors`:
`s3vectors:ListVectorBuckets` on `*` (no resource type) and `GetVectorBucket`, `GetVectorBucketPolicy`,
`GetIndex`, `ListIndexes`, `ListTagsForResource` on `arn:aws:s3vectors:<region>:<account>:bucket/*` (`var.region`, us-east-1; the
vector buckets and their indexes, https://docs.aws.amazon.com/service-authorization/latest/reference/list_s3vectors.html);
no action reads or writes vector data. It is kept like the role: `prevent_destroy`, a third
`cleanup.sh` KEEP address, and `plan_protected_deletes` refuses any plan that deletes an
`aws_iam_role_policy` of `ScholarChainReadOnly` (by value). `envs/course` imports the hand-made
policy (`ScholarChainReadOnly:ScholarChainPlanReadS3Vectors`); it was not in state at the Phase 14
teardown, so it is still on the kept role. The hand-made version used `*` for all six actions, so
the first full plan shows the import plus an in-place update that narrows it: an IAM change for the
human's security review. If the policy no longer exists, the plan fails with "Cannot import
non-existent remote object": delete that `import` block and plan again (the apply then creates it).

`prevent_destroy` lives in the resource block. A refactor that deletes or moves the block MUST put
this in its place, so that Terraform forgets the role instead of deleting it:

```hcl
removed {
  from = module.foundation.aws_iam_role.readonly
  lifecycle {
    destroy = false
  }
}

removed {
  from = module.foundation.aws_iam_role_policy_attachment.readonly
  lifecycle {
    destroy = false
  }
}

removed {
  from = module.foundation.aws_iam_role_policy.readonly_s3vectors
  lifecycle {
    destroy = false
  }
}
```

Budget alert e-mails: put `budget_alert_emails = ["..."]` in the gitignored
`infra/terraform/envs/course/course.local.tfvars` and pass
`--var-file infra/terraform/envs/course/course.local.tfvars` (from the repository root; the path
is resolved from the working directory, P12-R4-06) to `plan.sh` and to `rollback.sh` (P12-R3-03). Never
name it `*.auto.tfvars`: Terraform would load it by itself, and the scripts refuse such a file.
