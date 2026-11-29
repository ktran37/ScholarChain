# Offline plan of the whole course root with a mock AWS provider (no credentials, no AWS call):
# `terraform test -var-file=course.tfvars`, run by scripts/test/test-terraform-offline.sh.
# Covers item 29 (scaling-bound validations), item 30 (operations limits reach the task
# environment under their ConfigSchema names), and the envName mapping (no collisions).

mock_provider "aws" {
  override_during = plan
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

run "defaults" {
  command = plan

  assert {
    condition = (
      local.config_env["SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS"] == "4" &&
      local.config_env["SCHOLARCHAIN_OPERATIONS_SYNCHRONOUS_DEADLINE_MS"] == "15000" &&
      local.config_env["SCHOLARCHAIN_OPERATIONS_MAX_WORKFLOW_RETRIES"] == "2" &&
      local.config_env["SCHOLARCHAIN_RETRIEVAL_CONTEXT_TOKEN_BUDGET"] == "12000"
    )
    error_message = "Item 30: the operations limits must reach the task environment under their ConfigSchema names."
  }

  assert {
    condition     = length(local.config_env) == length(merge(var.app_config, local.infra_config))
    error_message = "Two config paths map to the same SCHOLARCHAIN_* name."
  }

  assert {
    condition = (
      contains(keys(local.config_env), "SCHOLARCHAIN_STORAGE_RAW_BUCKET") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_STORAGE_RAG_BUCKET") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_S3_VECTORS_INDEXES_TOPIC_INSTITUTIONS") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_DYNAMO_DB_RUN_LEDGER")
    )
    error_message = "ConfigSchema.envName mapping is wrong (for example rawBucket must be RAW_BUCKET)."
  }

  assert {
    condition     = output.alb_internal == true
    error_message = "Item 28: the ALB must be internal behind the CloudFront VPC origin by default."
  }

  # P13B-R2-01 item 3: all 19 DynamoDB names flow through config_table_names, the two query
  # runtime tables under their P13B-B3 env names. P15-WO-10: EvidenceLookup (config key
  # evidenceLookup) the same way as evidenceBundle.
  assert {
    condition = (
      local.config_env["SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB"] == "scholarchain-course-query-job" &&
      local.config_env["SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY"] == "scholarchain-course-idempotency-key" &&
      local.config_env["SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP"] == "scholarchain-course-evidence-lookup" &&
      length([for k in keys(local.config_env) : k if startswith(k, "SCHOLARCHAIN_DYNAMO_DB_")]) == 19 &&
      alltrue([for k in [
        "RUN_LEDGER", "ENTITY_LINK_CACHE", "QUERY_SESSION", "EVIDENCE_BUNDLE", "ARTIFACT_REGISTRY", "RESEARCHER_METRICS",
        "RESEARCHER_RESOLUTION", "RESEARCHER_UNCERTAINTY", "COMPONENT_MEMBERSHIP", "COMMUNITY_MEMBERSHIP", "BRIDGES", "CORENESS",
        "PATH_EVIDENCE", "EDGE_SUPPORT", "AFFILIATION_EDGES", "WORK_TOPIC_LINKS", "QUERY_JOB", "IDEMPOTENCY_KEY", "EVIDENCE_LOOKUP",
      ] : startswith(local.config_env["SCHOLARCHAIN_DYNAMO_DB_${k}"], "scholarchain-course-")])
    )
    error_message = "P13B-R2-01, P15-WO-10: the 16 required dynamoDb names plus queryJob, idempotencyKey and evidenceLookup must all be set."
  }
  # P15-WO-10: the API task's environment carries the lookup table name (names are known at plan).
  assert {
    condition     = contains(keys(module.runtime.task_environments["services"]), "SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP") && contains(keys(module.runtime.task_environments["services"]), "SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_BUNDLE")
    error_message = "P15-WO-10: the services task gets SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP, as it gets SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_BUNDLE."
  }

  # P13B-R2-01 items 1 and 4: nothing secret-related, no provider switch and no queue URL in the
  # common env (each task sets its own), and modelEndpointSecretId nowhere.
  assert {
    condition     = length([for k in keys(local.config_env) : k if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", k))]) == 0
    error_message = "The common config env must not carry key IDs, provider switches or queue URLs."
  }
  # The names (known at plan; most values are known only after an apply to the mock provider, so
  # the values are checked in tests/deployment_env.tftest.hcl).
  assert {
    condition = alltrue([for env in concat(values(module.runtime.task_environments), [module.embedding_worker.worker_environment]) :
      alltrue([for k in keys(env) :
        !startswith(k, "SCHOLARCHAIN_AWS_ENDPOINTS_") && !endswith(k, "_BASE_URL") &&
        !contains(["SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID", "EMBEDDING_QUEUE_URL", "EMBEDDING_DLQ_URL"], k)
    ])]) && length(module.runtime.task_environments) == 5
    error_message = "A deployment sets an endpoint override, a base URL, an old queue name or modelEndpointSecretId (five task definitions with graph, P10-LATE-01b)."
  }
  # P13B-R3-05: every common config env name is SCHOLARCHAIN_*, so the root cannot produce an AWS SDK
  # endpoint override or a JVM option variable (the modules also refuse them in config_env).
  assert {
    condition = alltrue([for k in keys(local.config_env) : startswith(k, "SCHOLARCHAIN_")]) && alltrue([
      for env in concat(values(module.runtime.task_environments), [module.embedding_worker.worker_environment]) :
      alltrue([for k in keys(env) : !can(regex("(?i)^AWS_ENDPOINT_URL($|_)", k)) && !contains(["JAVA_OPTS", "JDK_JAVA_OPTIONS"], upper(k))])
    ])
    error_message = "P13B-R3-05: a task sets AWS_ENDPOINT_URL*, JAVA_OPTS or JDK_JAVA_OPTIONS, or a common env name lacks the SCHOLARCHAIN_ prefix."
  }
}

run "secret_id_in_app_config_refused" {
  command = plan
  variables {
    app_config = { "secrets.modelEndpointSecretId" = "arn:aws:secretsmanager:us-east-1:111122223333:secret:x" }
  }
  expect_failures = [var.app_config]
}

run "provider_switch_in_app_config_refused" {
  command = plan
  variables {
    app_config = { "models.llmProvider" = "anthropic" }
  }
  expect_failures = [var.app_config]
}

run "endpoint_override_in_app_config_refused" {
  command = plan
  variables {
    app_config = { "awsEndpoints.s3" = "https://s3.example.invalid" }
  }
  expect_failures = [var.app_config]
}

run "base_url_in_app_config_refused" {
  command = plan
  variables {
    app_config = { "models.voyage.baseUrl" = "https://proxy.example.invalid" }
  }
  expect_failures = [var.app_config]
}

run "localhost_queue_in_app_config_refused" {
  command = plan
  variables {
    app_config = { "queues.embeddingQueueUrl" = "http://localhost:4566/000000000000/q" }
  }
  expect_failures = [var.app_config]
}

run "worker_command_of_another_family_refused" {
  command = plan
  variables {
    embedding_worker_command = ["loader"]
  }
  expect_failures = [var.embedding_worker_command]
}

# P13B-B7-FOLLOW-02 (P13B-R3-04 c): the default worker command is the bounded BatchMain embedding
# command (P13B-B6 arguments), with the queue's visibility timeout; an empty command is refused.
run "worker_command_default" {
  command = plan
  assert {
    condition = tolist(local.embedding_worker_command) == tolist([
      "embedding", "--max-receives", "500", "--max-messages", "2000", "--wait-seconds", "20",
      "--visibility-timeout-seconds", "300", "--max-seconds", "3600",
    ]) && var.embedding_worker_command == null
    error_message = "P13B-B7-FOLLOW-02: the worker's default command is [embedding, --max-receives 500, --max-messages 2000, --wait-seconds 20, --visibility-timeout-seconds 300, --max-seconds 3600]."
  }
}

run "worker_command_follows_the_queue_visibility_timeout" {
  command = plan
  variables {
    embedding_visibility_timeout_seconds = 600
  }
  assert {
    condition     = local.embedding_worker_command[index(local.embedding_worker_command, "--visibility-timeout-seconds") + 1] == "600"
    error_message = "P13B-B7-FOLLOW-02: the worker's per-receive visibility timeout is the queue's."
  }
}

run "worker_command_empty_refused" {
  command = plan
  variables {
    embedding_worker_command = []
  }
  expect_failures = [var.embedding_worker_command]
}

run "worker_command_without_bounds_refused" {
  command = plan
  variables {
    embedding_worker_command = ["embedding", "--max-receives", "5"]
  }
  expect_failures = [var.embedding_worker_command]
}

# P13B-R6-01 (gate decision): one worker task by default and in course.tfvars.
run "max_workers_one" {
  command = plan
  assert {
    condition     = var.max_workers == 1 && module.embedding_worker.max_workers == 1
    error_message = "P13B-R6-01: the course root runs at most ONE embedding-worker task (R5-09)."
  }
}

run "operations_limits_follow_variables" {
  command = plan
  variables {
    operations_max_concurrent_llm_calls = 2
  }
  assert {
    condition     = local.config_env["SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS"] == "2"
    error_message = "Item 30: the variable must set the task environment value."
  }
}

run "api_min_tasks_zero_refused" {
  command = plan
  variables {
    api_min_tasks = 0
  }
  expect_failures = [var.api_min_tasks]
}

run "api_min_above_max_refused" {
  command = plan
  variables {
    api_min_tasks = 3
    api_max_tasks = 2
  }
  expect_failures = [var.api_min_tasks]
}

# P10-LATE-01b: the graph service's bounds and sizes are validated like the API's.
run "graph_course_values" {
  command = plan
  assert {
    condition = (
      var.graph_min_tasks == 1 && var.graph_max_tasks == 2 && var.graph_cpu == 256 && var.graph_memory == 1024 &&
      var.graph_cpu_target_percent == 60 && var.graph_latency_p95_threshold_seconds == 5 &&
      module.runtime.task_environments["graph"]["SCHOLARCHAIN_SERVICES_ROLE"] == "graph" &&
      module.runtime.task_environments["services"]["SCHOLARCHAIN_SERVICES_ROLE"] == "api"
    )
    error_message = "P10-LATE-01b: course.tfvars runs the graph service at 256 / 1024, 1..2 tasks, CPU target 60 %, p95 alarm 5 s; role graph on the graph task and api on the services task."
  }
}

run "graph_min_tasks_zero_refused" {
  command = plan
  variables {
    graph_min_tasks = 0
  }
  expect_failures = [var.graph_min_tasks]
}

run "graph_min_above_max_refused" {
  command = plan
  variables {
    graph_min_tasks = 3
    graph_max_tasks = 2
  }
  expect_failures = [var.graph_min_tasks]
}

run "graph_max_tasks_four_refused" {
  command = plan
  variables {
    graph_max_tasks = 4
  }
  expect_failures = [var.graph_max_tasks]
}

run "graph_memory_invalid_for_cpu_refused" {
  command = plan
  variables {
    graph_cpu    = 256
    graph_memory = 4096
  }
  expect_failures = [var.graph_memory]
}

run "graph_cpu_target_out_of_range_refused" {
  command = plan
  variables {
    graph_cpu_target_percent = 95
  }
  expect_failures = [var.graph_cpu_target_percent]
}

run "api_max_tasks_four_refused" {
  command = plan
  variables {
    api_max_tasks = 4
  }
  expect_failures = [var.api_max_tasks]
}

run "max_workers_four_refused" {
  command = plan
  variables {
    max_workers = 4
  }
  expect_failures = [var.max_workers]
}

run "max_workers_zero_refused" {
  command = plan
  variables {
    max_workers = 0
  }
  expect_failures = [var.max_workers]
}

run "operations_key_in_app_config_refused" {
  command = plan
  variables {
    app_config = { "operations.maxConcurrentLlmCalls" = "64" }
  }
  expect_failures = [var.app_config]
}

run "moving_worker_image_tag_refused" {
  command = plan
  variables {
    embedding_worker_image = "example.dkr.ecr.us-east-1.amazonaws.com/worker:latest"
  }
  expect_failures = [var.embedding_worker_image]
}

run "deadline_above_cloudfront_timeout_refused" {
  command = plan
  variables {
    operations_synchronous_deadline_ms = 30000
  }
  expect_failures = [var.operations_synchronous_deadline_ms]
}

run "slow_scale_in_cooldown_refused" {
  command = plan
  variables {
    api_scale_in_cooldown_seconds = 600
  }
  expect_failures = [var.api_scale_in_cooldown_seconds]
}

# P12-R4-06: the root validation matches the worker module precondition (scale-in window at least
# the start cooldown), so a too-short window fails at the variable, not later in the plan.
run "scale_in_window_below_start_cooldown_refused" {
  command = plan
  variables {
    embedding_scale_in_minutes = 4
  }
  expect_failures = [var.embedding_scale_in_minutes]
}

run "longer_start_cooldown_needs_a_longer_scale_in_window" {
  command = plan
  variables {
    embedding_start_cooldown_seconds = 600
    embedding_scale_in_minutes       = 9
  }
  expect_failures = [var.embedding_scale_in_minutes]
}

# P15-WO-06: the course values offer both EMR capacity modes from one stack (fixed 2 nodes,
# managed 3 nodes; decision C12) and an explicit, recorded Hadoop client heap.
run "emr_capacity_modes_and_client_heap" {
  command = plan

  assert {
    condition = (
      output.emr_bounds.capacity_modes == tolist(["fixed", "managed"]) &&
      output.emr_bounds.fixed_max_nodes == 2 && output.emr_bounds.managed_max_nodes == 3 &&
      output.emr_bounds.max_nodes == 3 && output.emr_bounds.hadoop_client_heap_mb == 3072 &&
      output.emr_bounds.execution_timeout_seconds <= 9000
    )
    error_message = "emr_bounds must offer fixed (2 nodes) and managed (3 nodes), heap 3072 MiB, worst case <= 9000 s (P15-WO-39)."
  }
  # P15-WO-39: the Experiment B bounds (Hadoop 900 -> 2880 s, Spark 840 -> 4200 s; provisioning 840 s
  # and idle timeout 600 s unchanged), worst case 840 + 2880 + 60 + 4200 + 120 + 240 + 600 = 8940 s.
  assert {
    condition = (
      output.emr_bounds.hadoop_step_timeout_seconds == 2880 && output.emr_bounds.spark_step_timeout_seconds == 4200 &&
      output.emr_bounds.provision_timeout_seconds == 840 && output.emr_bounds.idle_timeout_seconds == 600 &&
      output.emr_bounds.execution_timeout_seconds == 8940 && output.emr_bounds.instance_type == "m6g.xlarge"
    )
    error_message = "P15-WO-39: course EMR bounds Hadoop 2880 s, Spark 4200 s, provisioning 840 s, idle 600 s, worst case 8940 s, m6g.xlarge."
  }
}

run "emr_client_heap_out_of_range_refused" {
  command = plan
  variables {
    emr_hadoop_client_heap_mb = 8192
  }
  expect_failures = [var.emr_hadoop_client_heap_mb]
}

# Phase 14 follow-up: the read-only role's S3 Vectors policy reads metadata only.
run "readonly_s3vectors_policy_is_metadata_only" {
  command = plan

  assert {
    condition = (
      module.foundation.readonly_s3vectors_policy.name == "ScholarChainPlanReadS3Vectors" &&
      module.foundation.readonly_s3vectors_policy.role == "ScholarChainReadOnly" &&
      toset(flatten([for s in jsondecode(module.foundation.readonly_s3vectors_policy.policy).Statement : s.Action])) == toset([
        "s3vectors:ListVectorBuckets", "s3vectors:GetVectorBucket", "s3vectors:GetVectorBucketPolicy",
        "s3vectors:GetIndex", "s3vectors:ListIndexes", "s3vectors:ListTagsForResource",
      ]) &&
      alltrue([for s in jsondecode(module.foundation.readonly_s3vectors_policy.policy).Statement : s.Effect == "Allow"]) &&
      [for s in jsondecode(module.foundation.readonly_s3vectors_policy.policy).Statement : s.Resource if s.Sid != "ListVectorBuckets"] == ["arn:aws:s3vectors:us-east-1:111122223333:bucket/*"]
    )
    error_message = "ScholarChainPlanReadS3Vectors must grant exactly the six S3 Vectors metadata reads."
  }
}
