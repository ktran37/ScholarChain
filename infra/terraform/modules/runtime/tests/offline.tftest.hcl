# Offline plan of modules/runtime with a mock AWS provider (no credentials, no AWS call), run by
# scripts/test/test-terraform-offline.sh. Covers item 24 (ALB-request-count scaling), item 27 (ECR
# lifecycle), item 28 (internal ALB behind a CloudFront VPC origin, and the fallback), item 29 (the
# API starts at api_min_tasks with api_min..api_max) and item 30 (config env reaches the task).

mock_provider "aws" {
  override_during = plan
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::111122223333:role/mock-role" }
  }
  mock_resource "aws_lb" {
    defaults = {
      arn        = "arn:aws:elasticloadbalancing:us-east-1:111122223333:loadbalancer/app/scholarchain-course-alb/0123456789abcdef"
      arn_suffix = "app/scholarchain-course-alb/0123456789abcdef"
      dns_name   = "internal-scholarchain-course-alb-1.us-east-1.elb.amazonaws.com"
    }
  }
  mock_resource "aws_lb_target_group" {
    defaults = {
      arn        = "arn:aws:elasticloadbalancing:us-east-1:111122223333:targetgroup/scholarchain-course-svc/0123456789abcdef"
      arn_suffix = "targetgroup/scholarchain-course-svc/0123456789abcdef"
    }
  }
  mock_resource "aws_ecr_repository" {
    defaults = { arn = "arn:aws:ecr:us-east-1:111122223333:repository/mock", repository_url = "111122223333.dkr.ecr.us-east-1.amazonaws.com/mock" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:/mock" }
  }
  mock_resource "aws_ecs_cluster" {
    defaults = { arn = "arn:aws:ecs:us-east-1:111122223333:cluster/scholarchain-course" }
  }
  mock_resource "aws_ecs_task_definition" {
    defaults = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/mock:1" }
  }
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
}

# P10-LATE-01b: the graph target group gets its own ARN, so a check that names it cannot pass on
# the API target group's.
override_resource {
  target          = aws_lb_target_group.graph
  override_during = plan
  values = {
    arn        = "arn:aws:elasticloadbalancing:us-east-1:111122223333:targetgroup/scholarchain-course-graph/fedcba9876543210"
    arn_suffix = "targetgroup/scholarchain-course-graph/fedcba9876543210"
  }
}

# P10-LATE-01b: the runtime task role gets its own ARN (every other mocked role shares one), so the
# check that the graph task runs under it fails for any other role.
override_resource {
  target          = aws_iam_role.task["runtime"]
  override_during = plan
  values          = { arn = "arn:aws:iam::111122223333:role/scholarchain-course-runtime-task" }
}

variables {
  name_prefix        = "scholarchain-course"
  account_id         = "111122223333"
  partition          = "aws"
  region             = "us-east-1"
  cleanup_mode       = true
  log_retention_days = 3
  vpc_id             = "vpc-0123456789abcdef0"
  public_subnet_ids  = ["subnet-0000000000000000a", "subnet-0000000000000000b"]
  private_subnet_ids = ["subnet-0000000000000000c", "subnet-0000000000000000d"]
  security_group_ids = { alb = "sg-0000000000000000a", service = "sg-0000000000000000b" }
  logs_bucket_name   = "scholarchain-course-logs"
  bucket_arns = {
    raw     = "arn:aws:s3:::r", curated = "arn:aws:s3:::c", graph = "arn:aws:s3:::g", rag = "arn:aws:s3:::rg",
    reports = "arn:aws:s3:::rp", logs = "arn:aws:s3:::l", artifact = "arn:aws:s3:::a"
  }
  table_arns = { for n in [
    "RunLedger", "ArtifactRegistry", "EntityLinkCache", "QuerySession", "EvidenceBundle", "QueryJob", "IdempotencyKey", "EvidenceLookup",
    "researcher-metrics", "researcher-resolution", "researcher-uncertainty", "component-membership", "community-membership",
    "bridges", "coreness", "path-evidence", "edge-support", "affiliation-edges", "work-topic-links",
  ] : n => "arn:aws:dynamodb:us-east-1:111122223333:table/${n}" }
  vector_index_arns    = { i = "arn:aws:s3vectors:us-east-1:111122223333:bucket/v/index/i" }
  vector_bucket_arn    = "arn:aws:s3vectors:us-east-1:111122223333:bucket/v"
  neptune_resource_arn = "arn:aws:neptune-db:us-east-1:111122223333:cluster-ABC/*"
  secret_arns = {
    "api-token" = "arn:aws:secretsmanager:us-east-1:111122223333:secret:a"
    anthropic   = "arn:aws:secretsmanager:us-east-1:111122223333:secret:b"
    voyage      = "arn:aws:secretsmanager:us-east-1:111122223333:secret:c"
  }
  image_tag                           = "0123456789abcdef0123456789abcdef01234567"
  service_cpu                         = 256
  service_memory                      = 1024
  api_min_tasks                       = 1
  api_max_tasks                       = 3
  api_requests_per_target             = 60
  api_scale_in_cooldown_seconds       = 120
  api_scale_out_cooldown_seconds      = 60
  cloudfront_vpc_origin_enabled       = true
  graph_cpu                           = 256
  graph_memory                        = 1024
  graph_min_tasks                     = 1
  graph_max_tasks                     = 2
  graph_cpu_target_percent            = 60
  graph_latency_p95_threshold_seconds = 5
  alerts_topic_arn                    = "arn:aws:sns:us-east-1:111122223333:alerts"
  services_port                       = 8080
  services_probe_port                 = 8081
  cpu_architecture                    = "ARM64"
  config_env                          = { SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS = "4" }
  neptune_loader_role_arn             = "arn:aws:iam::111122223333:role/loader"
  enable_bedrock_invoke               = false
  bedrock_model_ids                   = ["amazon.titan-embed-text-v2:0"]
  bedrock_inference_profile_ids       = []
}

run "vpc_origin_internal_alb" {
  command = plan

  assert {
    condition     = aws_lb.this.internal == true && toset(aws_lb.this.subnets) == toset(var.private_subnet_ids)
    error_message = "Item 28: the ALB must be internal, in the private subnets."
  }
  assert {
    condition     = length(aws_cloudfront_vpc_origin.alb) == 1
    error_message = "Item 28: one CloudFront VPC origin."
  }
  assert {
    condition = alltrue([for o in aws_cloudfront_distribution.this.origin :
    length(o.vpc_origin_config) == 1 && length(o.custom_origin_config) == 0])
    error_message = "Item 28: the distribution origin must use the VPC origin, not a custom (public) origin."
  }
  assert {
    condition     = one(aws_cloudfront_vpc_origin.alb[0].vpc_origin_endpoint_config).origin_protocol_policy == "http-only"
    error_message = "VPC origin protocol."
  }
}

run "public_alb_fallback" {
  command = plan
  variables {
    cloudfront_vpc_origin_enabled = false
  }
  assert {
    condition     = aws_lb.this.internal == false && toset(aws_lb.this.subnets) == toset(var.public_subnet_ids) && length(aws_cloudfront_vpc_origin.alb) == 0
    error_message = "With the VPC origin off the ALB is internet-facing in the public subnets."
  }
  assert {
    condition     = alltrue([for o in aws_cloudfront_distribution.this.origin : length(o.custom_origin_config) == 1 && length(o.vpc_origin_config) == 0])
    error_message = "With the VPC origin off the distribution uses a custom origin."
  }
}

run "api_scaling" {
  command = plan

  assert {
    condition     = aws_ecs_service.services.desired_count == 1 && aws_appautoscaling_target.services.min_capacity == 1 && aws_appautoscaling_target.services.max_capacity == 3
    error_message = "Item 29: the API starts at api_min_tasks (1) and scales 1..3."
  }
  assert {
    condition = (
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).predefined_metric_specification[0].predefined_metric_type == "ALBRequestCountPerTarget" &&
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).predefined_metric_specification[0].resource_label == "app/scholarchain-course-alb/0123456789abcdef/targetgroup/scholarchain-course-svc/0123456789abcdef"
    )
    error_message = "Item 24: target tracking on ALBRequestCountPerTarget for this ALB and target group."
  }
  assert {
    condition = (
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).target_value == 60 &&
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).scale_in_cooldown == 120 &&
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).scale_out_cooldown == 60
    )
    error_message = "Item 24: target value and cooldowns come from the variables."
  }
}

run "api_scaling_bounds_follow_variables" {
  command = plan
  variables {
    api_min_tasks = 2
    api_max_tasks = 2
  }
  assert {
    condition     = aws_ecs_service.services.desired_count == 2 && aws_appautoscaling_target.services.min_capacity == 2 && aws_appautoscaling_target.services.max_capacity == 2
    error_message = "Item 29: bounds change without editing the module."
  }
}

run "ecr_lifecycle" {
  command = plan
  assert {
    condition = alltrue([for k, p in aws_ecr_lifecycle_policy.this :
      length([for r in jsondecode(p.policy).rules : r if r.selection.tagStatus == "untagged" && r.selection.countType == "sinceImagePushed" && r.selection.countNumber == 1]) == 1 &&
      length([for r in jsondecode(p.policy).rules : r if r.selection.tagStatus == "any" && r.selection.countType == "imageCountMoreThan" && r.selection.countNumber == 5]) == 1
    ]) && length(aws_ecr_lifecycle_policy.this) == 2
    error_message = "Item 27: every repository keeps the last 5 images and expires untagged images after 1 day."
  }
}

# P13B-R2-01: per-task provider switches and Secrets Manager key IDs. Pinned per task, and checked
# against the task role's own secretsmanager:GetSecretValue resources: every *_SECRET_ID value in a
# task's environment is a secret its role reads, and every secret its role reads has its ID there.
run "task_model_env" {
  command = plan

  assert {
    condition = {
      for e in jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment : e.name => e.value
      if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", e.name))
      } == {
      SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID         = "arn:aws:secretsmanager:us-east-1:111122223333:secret:a"
      SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:b"
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID    = "arn:aws:secretsmanager:us-east-1:111122223333:secret:c"
      SCHOLARCHAIN_MODELS_LLM_PROVIDER                 = "anthropic"
      SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER           = "voyage"
    }
    error_message = "services: llmProvider anthropic, embeddingProvider voyage, and the api-token, Anthropic and Voyage key IDs."
  }
  assert {
    condition = alltrue([for f in ["loader", "embedding"] : {
      for e in jsondecode(aws_ecs_task_definition.batch[f].container_definitions)[0].environment : e.name => e.value
      if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", e.name))
      } == {
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:c"
      SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
    }])
    error_message = "loader and embedding: embeddingProvider voyage and the Voyage key ID only."
  }
  assert {
    condition = {
      for e in jsondecode(aws_ecs_task_definition.batch["entity-resolution"].container_definitions)[0].environment : e.name => e.value
      if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", e.name))
      } == {
      SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:b"
      SCHOLARCHAIN_MODELS_LLM_PROVIDER                 = "anthropic"
    }
    error_message = "entity-resolution: llmProvider anthropic and the Anthropic key ID only."
  }
  assert {
    condition = alltrue([for t in [
      { env = jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment, role = "runtime" },
      { env = jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].environment, role = "runtime" },
      { env = jsondecode(aws_ecs_task_definition.batch["loader"].container_definitions)[0].environment, role = "loader" },
      { env = jsondecode(aws_ecs_task_definition.batch["embedding"].container_definitions)[0].environment, role = "embedding" },
      { env = jsondecode(aws_ecs_task_definition.batch["entity-resolution"].container_definitions)[0].environment, role = "entity-resolution" },
      ] : toset([for e in t.env : e.value if endswith(e.name, "_SECRET_ID")]) == toset(flatten([
        for s in jsondecode(aws_iam_role_policy.task[t.role].policy).Statement : flatten([s.Resource])
        if contains(flatten([s.Action]), "secretsmanager:GetSecretValue")
    ]))])
    error_message = "A task carries exactly the key IDs of the secrets its role may read (no key ID its role cannot read)."
  }
  assert {
    condition = alltrue([for td in concat([aws_ecs_task_definition.services, aws_ecs_task_definition.graph], values(aws_ecs_task_definition.batch)) :
      alltrue([for e in jsondecode(td.container_definitions)[0].environment :
        e.name != "SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID" && !startswith(e.name, "SCHOLARCHAIN_AWS_ENDPOINTS_") &&
        !endswith(e.name, "_BASE_URL") && !startswith(e.name, "SCHOLARCHAIN_QUEUES_") && !contains(["EMBEDDING_QUEUE_URL", "EMBEDDING_DLQ_URL"], e.name) &&
        !can(regex("(?i)://(localhost|127\\.0\\.0\\.1)([:/]|$)", e.value))
    ])])
    error_message = "No task sets modelEndpointSecretId, an endpoint override, a base URL, a queue URL (no task here produces embedding jobs) or a localhost URL."
  }
  # P13B-R3-05: no AWS SDK endpoint override (AWS_ENDPOINT_URL, AWS_ENDPOINT_URL_<SERVICE>), no
  # JAVA_OPTS or JDK_JAVA_OPTIONS, and no -Daws.* property in any value. JAVA_TOOL_OPTIONS only on
  # the API task, and only the module's own value.
  assert {
    condition = alltrue([for td in concat([aws_ecs_task_definition.services, aws_ecs_task_definition.graph], values(aws_ecs_task_definition.batch)) :
      alltrue([for e in jsondecode(td.container_definitions)[0].environment :
        !can(regex("(?i)^AWS_ENDPOINT_URL($|_)", e.name)) && !contains(["JAVA_OPTS", "JDK_JAVA_OPTIONS"], upper(e.name)) &&
        !can(regex("-Daws\\.", e.value))
    ])])
    error_message = "P13B-R3-05: a task sets AWS_ENDPOINT_URL*, JAVA_OPTS, JDK_JAVA_OPTIONS or a -Daws.* property."
  }
  assert {
    condition = (
      { for e in jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment : e.name => e.value if upper(e.name) == "JAVA_TOOL_OPTIONS" } == { JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=/tmp" } &&
      alltrue([for td in values(aws_ecs_task_definition.batch) : alltrue([for e in jsondecode(td.container_definitions)[0].environment : upper(e.name) != "JAVA_TOOL_OPTIONS"])])
    )
    error_message = "P13B-R3-05: JAVA_TOOL_OPTIONS is the module's own -Djava.io.tmpdir=/tmp on the API task only."
  }
  assert {
    condition     = output.task_environments["services"]["SCHOLARCHAIN_MODELS_LLM_PROVIDER"] == "anthropic" && length(output.task_environments) == 5 && contains(keys(output.task_environments), "graph")
    error_message = "The task_environments output lists the five task definitions (services, graph and the three batch tasks; P10-LATE-01b)."
  }
}

# P15-WO-21a: the embedding model follows the embedding provider. A role that reads no Voyage key
# (entity-resolution) gets the local feature-hash model (rag EmbeddingModels.LocalHashId), which wins
# over a common-env voyage-4-lite; the Voyage roles carry no per-task model and keep the common one.
run "task_embedding_model_matches_provider" {
  command = plan

  variables {
    config_env = { SCHOLARCHAIN_MODELS_EMBEDDING_MODEL = "voyage-4-lite" }
  }

  assert {
    condition = (
      output.task_environments["entity-resolution"]["SCHOLARCHAIN_MODELS_EMBEDDING_MODEL"] == "local.scholarchain-feature-hash-v1" &&
      !contains(keys(output.task_environments["entity-resolution"]), "SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER") &&
      !contains(keys(output.task_environments["entity-resolution"]), "SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID")
    )
    error_message = "entity-resolution: embeddingModel local.scholarchain-feature-hash-v1, no embeddingProvider and no Voyage key ID."
  }
  assert {
    condition = {
      for e in jsondecode(aws_ecs_task_definition.batch["entity-resolution"].container_definitions)[0].environment : e.name => e.value
      if e.name == "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL"
    } == { SCHOLARCHAIN_MODELS_EMBEDDING_MODEL = "local.scholarchain-feature-hash-v1" }
    error_message = "The entity-resolution task definition carries the local embedding model once."
  }
  assert {
    condition = alltrue([for t in ["services", "loader", "embedding"] :
    output.task_environments[t]["SCHOLARCHAIN_MODELS_EMBEDDING_MODEL"] == "voyage-4-lite"])
    error_message = "services, loader and embedding keep the common-env embedding model voyage-4-lite."
  }
  assert {
    condition = alltrue([for r in ["runtime", "loader", "embedding"] :
    !contains(keys(output.task_model_env[r]), "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL")])
    error_message = "The Voyage roles (runtime, loader, embedding; embedding also feeds the worker) carry no per-task embedding model."
  }
}

run "task_embedding_model_without_common_model" {
  command = plan

  assert {
    condition = (
      output.task_environments["entity-resolution"]["SCHOLARCHAIN_MODELS_EMBEDDING_MODEL"] == "local.scholarchain-feature-hash-v1" &&
      alltrue([for t in ["services", "loader", "embedding"] : !contains(keys(output.task_environments[t]), "SCHOLARCHAIN_MODELS_EMBEDDING_MODEL")])
    )
    error_message = "Without a common embedding model, only entity-resolution carries one (the local model)."
  }
}

run "provider_switch_in_common_env_refused" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_MODELS_LLM_PROVIDER = "anthropic" }
  }
  expect_failures = [var.config_env]
}

run "model_endpoint_secret_in_common_env_refused" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:b" }
  }
  expect_failures = [var.config_env]
}

run "endpoint_override_refused" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_AWS_ENDPOINTS_S3 = "https://s3.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "base_url_refused" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL = "https://proxy.example.invalid/v1" }
  }
  expect_failures = [var.config_env]
}

run "localhost_url_refused" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_NEPTUNE_ENDPOINT = "http://localhost:8182" }
  }
  expect_failures = [var.config_env]
}

# P13B-R3-05: names outside SCHOLARCHAIN_* that the AWS SDK for Java v2 or the JVM reads.
run "aws_endpoint_url_refused" {
  command = plan
  variables {
    config_env = { AWS_ENDPOINT_URL = "https://s3.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "aws_endpoint_url_service_refused" {
  command = plan
  variables {
    config_env = { AWS_ENDPOINT_URL_DYNAMODB = "https://dynamodb.example.invalid" }
  }
  expect_failures = [var.config_env]
}

# A caller's JAVA_TOOL_OPTIONS is refused even though services_env would overwrite it on the API
# task: the batch tasks would carry it unchanged.
run "java_tool_options_refused" {
  command = plan
  variables {
    config_env = { JAVA_TOOL_OPTIONS = "-Daws.endpointUrl=https://s3.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "java_opts_refused" {
  command = plan
  variables {
    config_env = { JAVA_OPTS = "-Daws.endpointUrl=https://s3.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "jdk_java_options_refused" {
  command = plan
  variables {
    config_env = { JDK_JAVA_OPTIONS = "-Daws.endpointUrl=https://s3.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "lower_case_endpoint_name_refused" {
  command = plan
  variables {
    config_env = { aws_endpoint_url_s3 = "https://s3.example.invalid" }
  }
  expect_failures = [var.config_env]
}

# P13B-R3-06: the task_model_env output (envs/course passes its "embedding" entry to the worker).
run "task_model_env_output" {
  command = plan
  assert {
    condition = output.task_model_env["embedding"] == {
      SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:c"
    } && toset(keys(output.task_model_env)) == toset(["runtime", "loader", "embedding", "entity-resolution"])
    error_message = "P13B-R3-06: task_model_env lists every role's provider switches and key IDs."
  }
}

run "task_environment" {
  command = plan
  assert {
    condition = contains(
      [for e in jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment : "${e.name}=${e.value}"],
      "SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS=4"
    )
    error_message = "Item 30: the config environment reaches the API task definition."
  }
}

# P13B-R4-01: the loader's index check (VectorLoad.checkIndexes -> describe -> GetIndex) is granted
# on the index ARNs, in LoadVectors; no other task role gets GetIndex (P13B-R5-13: the embedding
# path calls only get and putBatch).
run "loader_get_index" {
  command = plan
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.task["loader"].policy).Statement : s
      if s.Sid == "LoadVectors" && contains(flatten([s.Action]), "s3vectors:GetIndex") && toset(flatten([s.Resource])) == toset(values(var.vector_index_arns))
    ]) == 1
    error_message = "P13B-R4-01: LoadVectors grants s3vectors:GetIndex on the index ARNs."
  }
  assert {
    condition = alltrue([for r in ["loader", "embedding", "runtime", "entity-resolution"] : alltrue([
      for s in jsondecode(aws_iam_role_policy.task[r].policy).Statement :
      !contains(flatten([s.Action]), "s3vectors:GetIndex") || (r == "loader" && s.Sid == "LoadVectors")
    ])])
    error_message = "P13B-R4-01/R5-13: only the loader's LoadVectors statement grants s3vectors:GetIndex."
  }
}

# P13B-R5-01 (a gate decision): models.maxOutputTokens 16000 and models.requestTimeoutMs 120000 on
# the services and entity-resolution tasks only, per task (task_model_env), never in the common env.
run "task_model_limits" {
  command = plan
  assert {
    condition = alltrue([for td in [aws_ecs_task_definition.services, aws_ecs_task_definition.batch["entity-resolution"]] : {
      for e in jsondecode(td.container_definitions)[0].environment : e.name => e.value
      if contains(["SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS", "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS"], e.name)
      } == {
      SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS  = "16000"
      SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS = "120000"
    }])
    error_message = "P13B-R5-01: services and entity-resolution carry MAX_OUTPUT_TOKENS=16000 and REQUEST_TIMEOUT_MS=120000."
  }
  assert {
    condition = alltrue([for f in ["loader", "embedding"] : alltrue([
      for e in jsondecode(aws_ecs_task_definition.batch[f].container_definitions)[0].environment :
      !contains(["SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS", "SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS"], e.name)
    ])]) && !contains(keys(output.task_model_env["embedding"]), "SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS")
    error_message = "P13B-R5-01: the loader and embedding tasks (and the worker's model_env) keep the default model limits."
  }
  assert {
    condition     = output.task_model_env["runtime"]["SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS"] == "16000" && output.task_model_env["entity-resolution"]["SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS"] == "120000"
    error_message = "P13B-R5-01: the limits go through the per-task map (task_model_env), like the provider switches."
  }
}

# P13B-R5-01: the config_env refusals do not refuse these paths, and the per-task value wins on the
# two language-model tasks while another task keeps the common value.
run "task_model_limits_win_over_common_env" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS = "2048" }
  }
  assert {
    condition = (
      { for e in jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment : e.name => e.value }["SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS"] == "16000" &&
      { for e in jsondecode(aws_ecs_task_definition.batch["entity-resolution"].container_definitions)[0].environment : e.name => e.value }["SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS"] == "16000" &&
      { for e in jsondecode(aws_ecs_task_definition.batch["loader"].container_definitions)[0].environment : e.name => e.value }["SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS"] == "2048"
    )
    error_message = "P13B-R5-01: the per-task limit overrides a common value on services and entity-resolution only."
  }
}

# P14-WO-01: every S3 object write each task role's process makes (ObjectStore.putIfAbsent, the
# only S3 write in the code: a create-only PutObject, S3ObjectStore.scala:78-117), pinned to the
# keys the Scala code builds (storage-api S3Layout). Phase 14 loader attempt 5 failed every
# semantic summary with TEXT_STORE_FAILED "s3.PutObject: AccessDenied (HTTP 403)": the loader
# writes semantic-context/<index id>/<spark run>/<summary id>.json in the rag bucket
# (S3Layout.semanticContext; VectorLoad.scala:372-375 builds the key, 590-612 puts it) and its
# role had no PutObject there.
#   loader: graph/neptune-load/* (NeptuneLoad.scala:367-378), curated/embeddings/*
#     (EmbeddingCache.scala:49, 82), reports/load-rejections/* (RunLoader.scala:728-741),
#     reports/load-reports/* (RunLoader.scala:2142-2152), semantic-context/* (above);
#   entity-resolution: curated/entity-resolution/* (EntityResolutionJob.scala:424-436);
#   runtime and embedding: none (the API reads semantic-context documents only: rag
#     SemanticRetriever get, no put in modules/rag; the embedding worker is built without the
#     object store, BatchMain.scala:893 EmbeddingWorker.create(config, queue, vectors, ...)).
run "task_role_s3_writes" {
  command = plan

  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.task["loader"].policy).Statement : s
      if s.Effect == "Allow" && contains(flatten([s.Action]), "s3:PutObject") && contains(flatten([s.Resource]), "arn:aws:s3:::rg/semantic-context/*")
    ]) == 1
    error_message = "P14-WO-01: the loader role must allow s3:PutObject on <rag bucket>/semantic-context/* (VectorLoad keepText, S3Layout.semanticContext)."
  }
  assert {
    condition = { for r in ["runtime", "loader", "embedding", "entity-resolution"] : r => toset(flatten([
      for s in jsondecode(aws_iam_role_policy.task[r].policy).Statement : flatten([s.Resource])
      if s.Effect == "Allow" && contains(flatten([s.Action]), "s3:PutObject")
      ])) } == {
      runtime = toset([])
      loader = toset([
        "arn:aws:s3:::g/graph/neptune-load/*",
        "arn:aws:s3:::c/curated/embeddings/*",
        "arn:aws:s3:::rp/reports/load-rejections/*",
        "arn:aws:s3:::rp/reports/load-reports/*",
        "arn:aws:s3:::rg/semantic-context/*",
      ])
      embedding         = toset([])
      entity-resolution = toset(["arn:aws:s3:::c/curated/entity-resolution/*"])
    }
    error_message = "P14-WO-01: each task role's s3:PutObject resources are exactly the keys its code writes (least privilege; only the loader writes semantic-context/*)."
  }
  # A create-only put that gets 412 reads the stored object back with HeadObject, which needs
  # s3:GetObject on the key (S3ObjectStore.scala:103-110), so every put prefix is also readable.
  assert {
    condition = alltrue([for r in ["loader", "entity-resolution"] : alltrue([
      for p in flatten([for s in jsondecode(aws_iam_role_policy.task[r].policy).Statement : flatten([s.Resource]) if contains(flatten([s.Action]), "s3:PutObject")]) :
      anytrue([for g in flatten([for s in jsondecode(aws_iam_role_policy.task[r].policy).Statement : flatten([s.Resource]) if contains(flatten([s.Action]), "s3:GetObject")]) :
      startswith(p, trimsuffix(g, "*"))])
    ])])
    error_message = "P14-WO-01: every s3:PutObject prefix of a role is also an s3:GetObject prefix (the 412 HeadObject read-back)."
  }
}

# P15-WO-10 (human decision 2026-11-20, "Shared lookup table"; design
# docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md): the API task role, and
# no other task role, may GetItem and PutItem on the EvidenceLookup table, and nothing else on it
# (not the general DynamoDB read of the runtime role: no BatchGetItem, Query or DescribeTable).
run "evidence_lookup_grant" {
  command = plan

  assert {
    condition = [for s in jsondecode(aws_iam_role_policy.task["runtime"].policy).Statement : {
      sid = s.Sid, effect = s.Effect, actions = toset(flatten([s.Action])), resources = flatten([s.Resource])
      } if contains(flatten([s.Resource]), var.table_arns["EvidenceLookup"])] == [{
      sid = "EvidenceLookup", effect = "Allow", actions = toset(["dynamodb:GetItem", "dynamodb:PutItem"]), resources = [var.table_arns["EvidenceLookup"]]
    }]
    error_message = "P15-WO-10: exactly one runtime statement names the EvidenceLookup ARN: Sid EvidenceLookup, Allow, dynamodb:GetItem and dynamodb:PutItem, on that ARN only."
  }
  assert {
    condition = alltrue([for r in ["loader", "embedding", "entity-resolution"] : alltrue([
      for s in jsondecode(aws_iam_role_policy.task[r].policy).Statement :
      !contains(flatten([s.Resource]), var.table_arns["EvidenceLookup"]) && !anytrue([for x in flatten([s.Resource]) : can(regex("(?i)evidencelookup|\\*", x)) && startswith(x, "arn:aws:dynamodb")])
    ])])
    error_message = "P15-WO-10: the loader, embedding and entity-resolution roles get no access to EvidenceLookup (by ARN or by a DynamoDB wildcard)."
  }
  assert {
    condition = alltrue([for s in jsondecode(aws_iam_role_policy.task["runtime"].policy).Statement :
      !contains(flatten([s.Resource]), var.table_arns["EvidenceLookup"]) || s.Sid == "EvidenceLookup"
    ]) && length([for s in jsondecode(aws_iam_role_policy.task["runtime"].policy).Statement : s if s.Sid == "ReadDynamoDb" && length(flatten([s.Resource])) == length(var.table_arns) - 1]) == 1
    error_message = "P15-WO-10: the runtime role's general DynamoDB read covers every table except EvidenceLookup."
  }
}

# P15-WO-09 (human decision 2026-11-20, "bigger ER task") and P15-WO-39 (Experiment B2 at about
# 50,000 works): the entity-resolution task is 4 vCPU / 30 GB, a valid Fargate size (4096 CPU units:
# 8 to 30 GB in 1 GB steps; Fargate task CPU and memory,
# https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-tasks-services.html). The JVM
# heap follows from -XX:MaxRAMPercentage=75.0 (docker/batch/Dockerfile): 23040 MiB, so maxHeap / 8 is
# about 3.02 GB and the input limit min(2,147,483,639, maxHeap / 8) (services EntityResolutionJob) is
# the 2,147,483,639-byte ceiling; B2's capped input (K = 5) is 1,249,220,325 bytes (P15-WO-38,
# measured locally). The loader changes too (P15-WO-39a, below); the embedding task (0.25 vCPU /
# 1 GB) and the API task (the service_cpu and service_memory variables) keep their sizes, on the
# same ARM64 platform.
run "batch_task_sizes" {
  command = plan
  assert {
    condition     = aws_ecs_task_definition.batch["entity-resolution"].cpu == "4096" && aws_ecs_task_definition.batch["entity-resolution"].memory == "30720"
    error_message = "P15-WO-39: the entity-resolution task is 4 vCPU / 30 GB (cpu 4096, memory 30720)."
  }
  assert {
    condition = (
      contains([for g in range(8, 31) : tostring(g * 1024)], aws_ecs_task_definition.batch["entity-resolution"].memory) &&
      aws_ecs_task_definition.batch["entity-resolution"].cpu == "4096"
    )
    error_message = "P15-WO-39: 4096 CPU units take 8 to 30 GB in 1 GB steps on Fargate."
  }
  # The input limit at this size: heap 75 % of 30720 MiB; heap / 8 above the 2,147,483,639-byte
  # ceiling, so the ceiling applies, and B2's 1,249,220,325 bytes are below 60 % of it (58 %).
  assert {
    condition = (
      floor(tonumber(aws_ecs_task_definition.batch["entity-resolution"].memory) * 75 / 100) == 23040 &&
      min(2147483639, floor(23040 * 1048576 / 8)) == 2147483639 &&
      1249220325 / 2147483639 < 0.6
    )
    error_message = "P15-WO-39: at 30720 MiB the ER input limit is the 2,147,483,639-byte ceiling and B2's 1,249,220,325 bytes (P15-WO-38) are below 60 % of it."
  }
  assert {
    condition = (
      aws_ecs_task_definition.batch["embedding"].cpu == "256" && aws_ecs_task_definition.batch["embedding"].memory == "1024" &&
      aws_ecs_task_definition.services.cpu == "256" && aws_ecs_task_definition.services.memory == "1024" &&
      length(aws_ecs_task_definition.batch) == 3
    )
    error_message = "P15-WO-09/39a: the embedding task (256/1024) and the API task (service_cpu 256, service_memory 1024 here) keep their sizes."
  }
  # P15-WO-39a (Experiment B4): the loader is 2 vCPU / 16 GB (was 0.5 vCPU / 2 GB), a valid Fargate
  # size (2048 CPU units: 4 to 16 GB in 1 GB steps); heap 75 % = 12288 MiB, at least 2x the
  # estimated B4 peak of about 5.5 GB.
  assert {
    condition = (
      aws_ecs_task_definition.batch["loader"].cpu == "2048" && aws_ecs_task_definition.batch["loader"].memory == "16384" &&
      contains([for g in range(4, 17) : tostring(g * 1024)], aws_ecs_task_definition.batch["loader"].memory) &&
      floor(tonumber(aws_ecs_task_definition.batch["loader"].memory) * 75 / 100) * 1048576 >= 2 * 5500000000
    )
    error_message = "P15-WO-39a: the loader task is 2 vCPU / 16 GB (cpu 2048, memory 16384), a valid Fargate size, with a heap of at least 2x the estimated 5.5 GB B4 peak."
  }
  assert {
    condition = alltrue([for td in concat([aws_ecs_task_definition.services, aws_ecs_task_definition.graph], values(aws_ecs_task_definition.batch)) :
    one(td.runtime_platform).cpu_architecture == "ARM64" && td.requires_compatibilities == toset(["FARGATE"])])
    error_message = "P15-WO-09: every task stays on ARM64 Fargate (the cost line uses the ARM price)."
  }
}

# P13B-R5-07: the log groups of every task definition, for the model-usage widget.
run "log_group_names_output" {
  command = plan
  assert {
    condition     = output.log_group_names == { for k in ["services", "loader", "embedding", "entity-resolution"] : k => "/scholarchain-course/${k}" }
    error_message = "P13B-R5-07: log_group_names lists the four task log groups."
  }
}

# P10-LATE-01b: the graph retrieval service. The same services image runs as a second ECS service
# with SCHOLARCHAIN_SERVICES_ROLE = "graph" (the API task: "api"), behind a listener rule that
# forwards /v1/graph/* to its own target group, under the SAME runtime task role (no IAM change; a
# separate role is a recorded known limit), scaled graph_min..graph_max by ECS CPU target tracking,
# with a p95 TargetResponseTime alarm on its target group.
run "graph_service" {
  command = plan

  # The role switch on both task definitions, exactly once each.
  assert {
    condition = (
      [for e in jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment : e.value if e.name == "SCHOLARCHAIN_SERVICES_ROLE"] == ["api"] &&
      [for e in jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].environment : e.value if e.name == "SCHOLARCHAIN_SERVICES_ROLE"] == ["graph"] &&
      output.task_environments["services"]["SCHOLARCHAIN_SERVICES_ROLE"] == "api" && output.task_environments["graph"]["SCHOLARCHAIN_SERVICES_ROLE"] == "graph"
    )
    error_message = "P10-LATE-01b: SCHOLARCHAIN_SERVICES_ROLE is api on the services task definition and graph on the graph task definition."
  }
  # Otherwise the graph task's environment is the services task's.
  assert {
    condition = { for e in jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].environment : e.name => e.value if e.name != "SCHOLARCHAIN_SERVICES_ROLE" } == {
      for e in jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment : e.name => e.value if e.name != "SCHOLARCHAIN_SERVICES_ROLE"
    }
    error_message = "P10-LATE-01b: the graph task's environment equals the services task's except SCHOLARCHAIN_SERVICES_ROLE."
  }
  # No batch task carries the role switch (it is set on the two runtime tasks only).
  assert {
    condition     = alltrue([for td in values(aws_ecs_task_definition.batch) : alltrue([for e in jsondecode(td.container_definitions)[0].environment : e.name != "SCHOLARCHAIN_SERVICES_ROLE"])])
    error_message = "P10-LATE-01b: no batch task sets SCHOLARCHAIN_SERVICES_ROLE."
  }
  # Same image, execution role and runtime task role; its own family, container and log stream prefix.
  assert {
    condition = (
      aws_ecs_task_definition.graph.task_role_arn == aws_iam_role.task["runtime"].arn &&
      aws_ecs_task_definition.graph.task_role_arn == "arn:aws:iam::111122223333:role/scholarchain-course-runtime-task" &&
      aws_ecs_task_definition.graph.task_role_arn == aws_ecs_task_definition.services.task_role_arn &&
      aws_ecs_task_definition.graph.execution_role_arn == aws_ecs_task_definition.services.execution_role_arn &&
      jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].image == jsondecode(aws_ecs_task_definition.services.container_definitions)[0].image &&
      endswith(jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].image, ":0123456789abcdef0123456789abcdef01234567") &&
      aws_ecs_task_definition.graph.family == "scholarchain-course-graph" &&
      jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].name == "graph" &&
      jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].logConfiguration.options["awslogs-stream-prefix"] == "graph" &&
      jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].logConfiguration.options["awslogs-group"] == "/scholarchain-course/services"
    )
    error_message = "P10-LATE-01b: the graph task runs the services image (image_tag) under the runtime task role and the shared execution role, family scholarchain-course-graph, container graph, stream prefix graph in the services log group."
  }
  assert {
    condition = (
      aws_ecs_task_definition.graph.cpu == "256" && aws_ecs_task_definition.graph.memory == "1024" &&
      one(aws_ecs_task_definition.graph.runtime_platform).cpu_architecture == "ARM64" &&
      jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].readonlyRootFilesystem == true &&
      jsondecode(aws_ecs_task_definition.graph.container_definitions)[0].user == "10001:10001"
    )
    error_message = "P10-LATE-01b: the graph task is graph_cpu / graph_memory (256 / 1024) on ARM64, read-only root file system, non-root user."
  }
  # Listener rule: /v1/graph/* forwards to the graph target group; the default stays the API's.
  assert {
    condition = (
      one(one(aws_lb_listener_rule.graph.condition).path_pattern).values == toset(["/v1/graph/*"]) &&
      length(aws_lb_listener_rule.graph.condition) == 1 &&
      one(aws_lb_listener_rule.graph.action).type == "forward" &&
      one(aws_lb_listener_rule.graph.action).target_group_arn == aws_lb_target_group.graph.arn &&
      aws_lb_target_group.graph.arn != aws_lb_target_group.services.arn &&
      one(aws_ecs_service.graph.load_balancer).target_group_arn == aws_lb_target_group.graph.arn &&
      one(aws_lb_listener.http.default_action).target_group_arn == aws_lb_target_group.services.arn
    )
    error_message = "P10-LATE-01b: the listener rule forwards /v1/graph/* to the graph target group; the default action stays the API target group."
  }
  assert {
    condition = (
      one(aws_lb_target_group.graph.health_check).path == "/healthz" && one(aws_lb_target_group.graph.health_check).port == "8081" &&
      aws_lb_target_group.graph.port == 8080 && aws_lb_target_group.graph.target_type == "ip" && aws_lb_target_group.graph.name == "scholarchain-course-graph"
    )
    error_message = "P10-LATE-01b: the graph target group checks /healthz on the probe port and forwards to the services port."
  }
  # The ECS service: same cluster, subnets, security group and public-IP setting as the API.
  assert {
    condition = (
      aws_ecs_service.graph.name == "graph" && aws_ecs_service.graph.desired_count == 1 &&
      one(aws_ecs_service.graph.network_configuration).subnets == one(aws_ecs_service.services.network_configuration).subnets &&
      one(aws_ecs_service.graph.network_configuration).security_groups == one(aws_ecs_service.services.network_configuration).security_groups &&
      one(aws_ecs_service.graph.network_configuration).assign_public_ip == true &&
      one(aws_ecs_service.graph.load_balancer).container_name == "graph" && one(aws_ecs_service.graph.load_balancer).container_port == 8080 &&
      one(aws_ecs_service.graph.deployment_circuit_breaker).enable == true && one(aws_ecs_service.graph.deployment_circuit_breaker).rollback == true
    )
    error_message = "P10-LATE-01b: the graph service shares the API's subnets, security group and public IP, registers container graph:8080, and rolls back a failed deployment."
  }
  # Scaling bounds and the CPU target tracking policy.
  assert {
    condition = (
      aws_appautoscaling_target.graph.min_capacity == 1 && aws_appautoscaling_target.graph.max_capacity == 2 &&
      aws_appautoscaling_target.graph.scalable_dimension == "ecs:service:DesiredCount" &&
      aws_appautoscaling_target.graph.resource_id == "service/scholarchain-course/graph" &&
      one(aws_appautoscaling_policy.graph_cpu.target_tracking_scaling_policy_configuration).predefined_metric_specification[0].predefined_metric_type == "ECSServiceAverageCPUUtilization" &&
      one(aws_appautoscaling_policy.graph_cpu.target_tracking_scaling_policy_configuration).target_value == 60
    )
    error_message = "P10-LATE-01b: the graph service scales 1..2 by ECSServiceAverageCPUUtilization target tracking at 60 %."
  }
  # The latency alarm: p95 TargetResponseTime of the graph target group on this ALB.
  assert {
    condition = (
      aws_cloudwatch_metric_alarm.graph_latency_p95.namespace == "AWS/ApplicationELB" &&
      aws_cloudwatch_metric_alarm.graph_latency_p95.metric_name == "TargetResponseTime" &&
      aws_cloudwatch_metric_alarm.graph_latency_p95.extended_statistic == "p95" &&
      aws_cloudwatch_metric_alarm.graph_latency_p95.statistic == null &&
      aws_cloudwatch_metric_alarm.graph_latency_p95.threshold == 5 &&
      length(aws_cloudwatch_metric_alarm.graph_latency_p95.dimensions) == 2 &&
      aws_cloudwatch_metric_alarm.graph_latency_p95.dimensions["LoadBalancer"] == "app/scholarchain-course-alb/0123456789abcdef" &&
      aws_cloudwatch_metric_alarm.graph_latency_p95.dimensions["TargetGroup"] == "targetgroup/scholarchain-course-graph/fedcba9876543210" &&
      length(aws_cloudwatch_metric_alarm.graph_latency_p95.alarm_actions) == 1 &&
      contains(aws_cloudwatch_metric_alarm.graph_latency_p95.alarm_actions, var.alerts_topic_arn)
    )
    error_message = "P10-LATE-01b: the graph latency alarm is the p95 of AWS/ApplicationELB TargetResponseTime on the graph target group (threshold 5 s), notifying the alerts topic."
  }
  assert {
    condition     = output.graph_service_name == "graph" && output.graph_task_family == "scholarchain-course-graph"
    error_message = "P10-LATE-01b: graph_service_name and graph_task_family outputs."
  }
}

run "graph_scaling_bounds_follow_variables" {
  command = plan
  variables {
    graph_min_tasks                     = 2
    graph_max_tasks                     = 3
    graph_cpu_target_percent            = 45
    graph_latency_p95_threshold_seconds = 2
  }
  assert {
    condition = (
      aws_ecs_service.graph.desired_count == 2 && aws_appautoscaling_target.graph.min_capacity == 2 && aws_appautoscaling_target.graph.max_capacity == 3 &&
      one(aws_appautoscaling_policy.graph_cpu.target_tracking_scaling_policy_configuration).target_value == 45 &&
      aws_cloudwatch_metric_alarm.graph_latency_p95.threshold == 2 &&
      aws_appautoscaling_target.services.min_capacity == 1 && aws_appautoscaling_target.services.max_capacity == 3
    )
    error_message = "P10-LATE-01b: the graph bounds, CPU target and alarm threshold follow their variables and leave the API's bounds alone."
  }
}
