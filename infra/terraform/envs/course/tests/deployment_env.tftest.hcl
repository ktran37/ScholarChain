# P13B-R2-01 (items 1, 2, 4 and 7): the deployed task environments of the whole course root, on a
# mock AWS provider (no credentials, no AWS call), run by scripts/test/test-terraform-offline.sh.
# The run APPLIES to the mock provider (state only inside this test run), because most environment
# values (secret ARNs, queue URLs, the Neptune endpoint) are computed and so unknown in a plan.
# Checked for the four task definitions (modules/runtime task_environments) and the embedding
# worker (modules/embedding-worker worker_environment):
#   - each task's model provider switches and Secrets Manager key IDs, equal to the identity
#     module's ARNs (the module tests check them against each task role's secret reads);
#   - the queue URLs under SCHOLARCHAIN_QUEUES_*, on the worker only (no ECS task produces);
#   - no SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID, no SCHOLARCHAIN_AWS_ENDPOINTS_*, no
#     *_BASE_URL and no localhost URL anywhere;
#   - the P13B-R5-01 model limits on services and entity-resolution only, and the P13B-R5-07
#     model-usage widget over the five task log groups;
#   - P13B-B7-FOLLOW-02: the vector-call widget over the three vector_call log groups, and the
#     worker task definition's bounded embedding command.

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "111122223333", arn = "arn:aws:iam::111122223333:root" }
  }
  mock_data "aws_partition" {
    defaults = { partition = "aws" }
  }
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
  mock_data "aws_elb_service_account" {
    defaults = { arn = "arn:aws:iam::111122223333:root" }
  }
  # ARN-shaped values where the provider validates an ARN that another resource receives.
  mock_resource "aws_ecs_task_definition" {
    defaults = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-mock:1", revision = 1 }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:us-east-1:111122223333:mock" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::111122223333:role/mock" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:/mock" }
  }
  mock_resource "aws_lb" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:111122223333:loadbalancer/app/mock/0123456789abcdef", arn_suffix = "app/mock/0123456789abcdef" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:111122223333:targetgroup/mock/0123456789abcdef", arn_suffix = "targetgroup/mock/0123456789abcdef" }
  }
  # P10-LATE-01b: the graph listener rule validates its listener_arn.
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:111122223333:listener/app/mock/0123456789abcdef/0123456789abcdef" }
  }
  mock_resource "aws_appautoscaling_policy" {
    defaults = { arn = "arn:aws:autoscaling:us-east-1:111122223333:scalingPolicy:mock-policy-id:resource/ecs/service/scholarchain-course/mock:policyName/mock" }
  }
  mock_resource "aws_sfn_state_machine" {
    defaults = { arn = "arn:aws:states:us-east-1:111122223333:stateMachine:mock" }
  }
}

# Each batch task definition's ARN names its own family (the batch-runner precondition checks it).
override_resource {
  target = module.runtime.aws_ecs_task_definition.batch["loader"]
  values = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:1", revision = 1 }
}
override_resource {
  target = module.runtime.aws_ecs_task_definition.batch["embedding"]
  values = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-embedding:1", revision = 1 }
}
override_resource {
  target = module.runtime.aws_ecs_task_definition.batch["entity-resolution"]
  values = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-entity-resolution:1", revision = 1 }
}
# Distinct secret ARNs, so a task carrying the wrong key ID is caught.
override_resource {
  target = module.identity.aws_secretsmanager_secret.this["api-token"]
  values = { arn = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/api-token-AAAAAA" }
}
override_resource {
  target = module.identity.aws_secretsmanager_secret.this["anthropic"]
  values = { arn = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/anthropic-BBBBBB" }
}
override_resource {
  target = module.identity.aws_secretsmanager_secret.this["voyage"]
  values = { arn = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/voyage-CCCCCC" }
}

# Imports cannot run against a mock provider; these stand in for the imported read-only role.
override_resource {
  target = module.foundation.aws_iam_role.readonly
  values = { arn = "arn:aws:iam::111122223333:role/ScholarChainReadOnly", name = "ScholarChainReadOnly" }
}
override_resource {
  target = module.foundation.aws_iam_role_policy_attachment.readonly
  values = {}
}
override_resource {
  target = module.foundation.aws_iam_role_policy.readonly_s3vectors
  values = {}
}

variables {
  image_tag = "0123456789abcdef0123456789abcdef01234567"
}

run "deployed_task_environments" {
  command = apply

  # Per task: exactly these provider switches, key IDs and queue URLs (P13B-R2-01 items 1, 2, 4).
  assert {
    condition = alltrue([for t, want in {
      services = {
        SCHOLARCHAIN_MODELS_LLM_PROVIDER                 = "anthropic"
        SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER           = "voyage"
        SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID         = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/api-token-AAAAAA"
        SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/anthropic-BBBBBB"
        SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID    = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/voyage-CCCCCC"
      }
      graph = {
        SCHOLARCHAIN_MODELS_LLM_PROVIDER                 = "anthropic"
        SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER           = "voyage"
        SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID         = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/api-token-AAAAAA"
        SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/anthropic-BBBBBB"
        SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID    = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/voyage-CCCCCC"
      }
      loader = {
        SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
        SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/voyage-CCCCCC"
      }
      embedding = {
        SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
        SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/voyage-CCCCCC"
      }
      entity-resolution = {
        SCHOLARCHAIN_MODELS_LLM_PROVIDER                 = "anthropic"
        SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/anthropic-BBBBBB"
      }
      } : { for k, v in module.runtime.task_environments[t] : k => v
    if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", k)) } == want])
    error_message = "P13B-R2-01: a task's provider switches and key IDs differ from its role's secret reads."
  }
  assert {
    condition = { for k, v in module.embedding_worker.worker_environment : k => v
      if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", k)) } == {
      SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/voyage-CCCCCC"
      SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL       = output.embedding_queue_url
      SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL         = output.embedding_dlq_url
    }
    error_message = "P13B-R2-01: the worker gets embeddingProvider voyage, the Voyage key ID and the SCHOLARCHAIN_QUEUES_* URLs only."
  }

  # Item 3: the query runtime tables reach every task through the common env.
  assert {
    condition = alltrue([for env in concat(values(module.runtime.task_environments), [module.embedding_worker.worker_environment]) :
      env["SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB"] == "scholarchain-course-query-job" && env["SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY"] == "scholarchain-course-idempotency-key"
    ])
    error_message = "P13B-R2-01 item 3: dynamoDb.queryJob and dynamoDb.idempotencyKey in every task."
  }
  # P15-WO-10: dynamoDb.evidenceLookup reaches the API task the same way as dynamoDb.evidenceBundle
  # (the common env, so every task carries the name; only the API task role may use the table).
  assert {
    condition = alltrue([for env in concat(values(module.runtime.task_environments), [module.embedding_worker.worker_environment]) :
      env["SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP"] == "scholarchain-course-evidence-lookup" && env["SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_BUNDLE"] == "scholarchain-course-evidence-bundle"
    ]) && output.dynamodb_config_table_names["evidenceLookup"] == "scholarchain-course-evidence-lookup"
    error_message = "P15-WO-10: dynamoDb.evidenceLookup = scholarchain-course-evidence-lookup in the task environments, as dynamoDb.evidenceBundle."
  }

  # Item 7: no deployment sets an endpoint override, a base URL, a localhost URL, an old queue name
  # or modelEndpointSecretId, in any task.
  assert {
    condition = alltrue([for env in concat(values(module.runtime.task_environments), [module.embedding_worker.worker_environment]) :
      alltrue([for k, v in env :
        !startswith(k, "SCHOLARCHAIN_AWS_ENDPOINTS_") && !endswith(k, "_BASE_URL") &&
        !contains(["SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID", "EMBEDDING_QUEUE_URL", "EMBEDDING_DLQ_URL"], k) &&
        !can(regex("(?i)(localhost|127\\.0\\.0\\.1)", v))
    ])]) && length(module.runtime.task_environments) == 5
    error_message = "P13B-R2-01 item 7: a deployment sets an endpoint override, a base URL, a localhost URL, an old queue name or modelEndpointSecretId."
  }

  # P13B-R3-05: nor an AWS SDK endpoint override outside SCHOLARCHAIN_* (AWS_ENDPOINT_URL,
  # AWS_ENDPOINT_URL_<SERVICE>), nor JAVA_OPTS / JDK_JAVA_OPTIONS, nor a -Daws.* property; the only
  # JAVA_TOOL_OPTIONS is the runtime module's own value on the API task.
  assert {
    condition = alltrue([for env in concat(values(module.runtime.task_environments), [module.embedding_worker.worker_environment]) :
      alltrue([for k, v in env :
        !can(regex("(?i)^AWS_ENDPOINT_URL($|_)", k)) && !contains(["JAVA_OPTS", "JDK_JAVA_OPTIONS"], upper(k)) && !can(regex("-Daws\\.", v))
      ])]) && alltrue([for t, env in merge(module.runtime.task_environments, { worker = module.embedding_worker.worker_environment }) :
      contains(["services", "graph"], t) ? env["JAVA_TOOL_OPTIONS"] == "-Djava.io.tmpdir=/tmp" : !contains(keys(env), "JAVA_TOOL_OPTIONS")
    ])
    error_message = "P13B-R3-05: a deployed task sets AWS_ENDPOINT_URL*, JAVA_OPTS, JDK_JAVA_OPTIONS, a -Daws.* property, or a JAVA_TOOL_OPTIONS other than the API task's own."
  }

  # P13B-R3-06: the worker's key IDs and provider switch are the one-off embedding task's (both from
  # modules/runtime role_secrets), and its secret grant is exactly those key IDs.
  assert {
    condition = { for k, v in module.embedding_worker.worker_environment : k => v
      if can(regex("^SCHOLARCHAIN_(SECRETS_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", k)) } == { for k, v in module.runtime.task_environments["embedding"] : k => v
      if can(regex("^SCHOLARCHAIN_(SECRETS_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", k))
    }
    error_message = "P13B-R3-06: the worker's key IDs and provider switches differ from the embedding role's (role_secrets)."
  }

  # P13B-R5-01 (a gate decision): the deployed model limits, on the language-model tasks only.
  assert {
    condition = alltrue([for t, env in merge(module.runtime.task_environments, { worker = module.embedding_worker.worker_environment }) :
      contains(["services", "graph", "entity-resolution"], t) ?
      (lookup(env, "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS", "") == "16000" && lookup(env, "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS", "") == "120000") :
      (!contains(keys(env), "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS") && !contains(keys(env), "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS"))
    ])
    error_message = "P13B-R5-01: MAX_OUTPUT_TOKENS=16000 and REQUEST_TIMEOUT_MS=120000 on services and entity-resolution only."
  }

  # P15-WO-21a: in every deployed task and the worker, the embedding model matches the embedding
  # provider: provider voyage means model voyage-4-lite (course.tfvars app_config) and the Voyage
  # key ID; otherwise the local model (rag EmbeddingModels.LocalHashId) and no Voyage key ID. A2
  # failed on the ER task, which had voyage-4-lite under the local provider.
  assert {
    condition = alltrue([for t, env in merge(module.runtime.task_environments, { worker = module.embedding_worker.worker_environment }) :
      lookup(env, "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER", "local") == "voyage" ?
      (lookup(env, "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL", "") == "voyage-4-lite" && contains(keys(env), "SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID")) :
      (lookup(env, "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL", "") == "local.scholarchain-feature-hash-v1" && !contains(keys(env), "SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID"))
    ]) && length(merge(module.runtime.task_environments, { worker = module.embedding_worker.worker_environment })) == 6
    error_message = "P15-WO-21a: a task's embedding model does not match its embedding provider (voyage: voyage-4-lite and the Voyage key ID; local: local.scholarchain-feature-hash-v1 and no Voyage key ID)."
  }
  assert {
    condition = (
      module.runtime.task_environments["entity-resolution"]["SCHOLARCHAIN_MODELS_EMBEDDING_MODEL"] == "local.scholarchain-feature-hash-v1" &&
      !contains(keys(module.runtime.task_environments["entity-resolution"]), "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER")
    )
    error_message = "P15-WO-21a: the entity-resolution task runs the local embedding model under the local provider."
  }

  # P13B-R5-07: the model-usage widget covers the log group of every task that can call a model:
  # the four task definitions and the embedding worker.
  assert {
    condition = module.observability.model_call_log_groups == sort(concat(values(module.runtime.log_group_names), [module.embedding_worker.log_group_name])) && toset(module.observability.model_call_log_groups) == toset([
      "/scholarchain-course/services", "/scholarchain-course/loader", "/scholarchain-course/embedding",
      "/scholarchain-course/entity-resolution", "/scholarchain-course/embedding-worker",
    ])
    error_message = "P13B-R5-07: the model-usage widget must query the services, loader, embedding, entity-resolution and embedding-worker log groups."
  }

  # P13B-B7-FOLLOW-02: the vector-call widget covers every log group that writes vector_call lines
  # (P13B-B6: the API service, the loader and the embedding worker).
  assert {
    condition = module.observability.vector_call_log_groups == sort([
      module.runtime.log_group_names["services"], module.runtime.log_group_names["loader"], module.embedding_worker.log_group_name,
      ]) && toset(module.observability.vector_call_log_groups) == toset([
      "/scholarchain-course/services", "/scholarchain-course/loader", "/scholarchain-course/embedding-worker",
    ])
    error_message = "P13B-B7-FOLLOW-02: the vector-call widget must query the services, loader and embedding-worker log groups."
  }

  # P10-LATE-01b: the deployed role switch (services api, graph graph; no other task), the graph
  # service's outputs (the deployment role's read-back of both services: modules/identity tests).
  assert {
    condition = alltrue([for t, env in merge(module.runtime.task_environments, { worker = module.embedding_worker.worker_environment }) :
      t == "services" ? env["SCHOLARCHAIN_SERVICES_ROLE"] == "api" : (t == "graph" ? env["SCHOLARCHAIN_SERVICES_ROLE"] == "graph" : !contains(keys(env), "SCHOLARCHAIN_SERVICES_ROLE"))
    ])
    error_message = "P10-LATE-01b: SCHOLARCHAIN_SERVICES_ROLE is api on the services task, graph on the graph task, and absent elsewhere."
  }
  assert {
    condition = (
      { for k, v in module.runtime.task_environments["graph"] : k => v if k != "SCHOLARCHAIN_SERVICES_ROLE" } ==
      { for k, v in module.runtime.task_environments["services"] : k => v if k != "SCHOLARCHAIN_SERVICES_ROLE" }
    )
    error_message = "P10-LATE-01b: the deployed graph environment equals the services environment except the role switch."
  }
  assert {
    condition = (
      output.graph_service_name == "graph" && output.graph_task_family == "scholarchain-course-graph" &&
      output.graph_latency_alarm_name == "scholarchain-course-graph-latency-p95" && output.ecs_service_name == "services"
    )
    error_message = "P10-LATE-01b: the graph service, task family and latency alarm outputs."
  }

  # P13B-B7-FOLLOW-02 (P13B-R3-04 c): the worker's task definition carries the bounded BatchMain
  # embedding command.
  assert {
    condition = tolist(module.embedding_worker.worker_command) == tolist(local.embedding_worker_command) && tolist(module.embedding_worker.worker_command) == tolist([
      "embedding", "--max-receives", "500", "--max-messages", "2000", "--wait-seconds", "20",
      "--visibility-timeout-seconds", "300", "--max-seconds", "3600",
    ])
    error_message = "P13B-B7-FOLLOW-02: the worker task definition's command is the bounded embedding command."
  }
}
