# Runtime compute (README module 10; decisions 3, 6, 13, 14, 17, 18; overrides O1-O3).
#
#   client -> CloudFront (*.cloudfront.net, HTTPS, caching disabled) -> VPC origin -> internal ALB
#   :80 (private subnets, SG: CloudFront origin-facing prefix list only; item 28) -> ECS service
#   tasks :8080 (public subnets, public IP for egress, SG: from the ALB only). The ALB health
#   check uses the probe port, which only the ALB group can reach and the listener never forwards
#   to (I2).
#
#   One API service (org.scholarchain.services.Main, all runtime agents in one process; O2),
#   api_min_tasks..api_max_tasks (default 1..3) by ALB-request-count target tracking (item 24).
#   P10-LATE-01b: a second runtime service, `graph` (graph retrieval), runs the same services image
#   with SCHOLARCHAIN_SERVICES_ROLE = "graph" (the API service runs it with "api"); the listener
#   forwards /v1/graph/* to its own target group, every other path to the API's. It scales
#   graph_min_tasks..graph_max_tasks (course 1..2) by ECS CPU target tracking, with a p95 latency
#   alarm on its target group (README scaling table: graph retriever).
#   The embedding-worker service is in modules/embedding-worker (item 23). One-off Fargate task
#   definitions, each with its own role:
#   loader (Neptune bulk load, DynamoDB loader tables, vectors, embedding cache writer), embedding,
#   entity-resolution (resolve and LLM adjudication). They are started on demand (pay per run).

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "account_id" { type = string }
variable "partition" { type = string }
variable "region" { type = string }
variable "cleanup_mode" { type = bool }
variable "log_retention_days" { type = number }
variable "vpc_id" { type = string }
variable "public_subnet_ids" { type = list(string) }
variable "security_group_ids" { type = map(string) }
variable "logs_bucket_name" { type = string }
variable "bucket_arns" { type = map(string) }
variable "table_arns" { type = map(string) }
variable "vector_index_arns" { type = map(string) }
variable "vector_bucket_arn" { type = string }
variable "neptune_resource_arn" { type = string }
variable "secret_arns" { type = map(string) }
variable "private_subnet_ids" { type = list(string) }
variable "image_tag" { type = string }
variable "service_cpu" { type = number }
variable "service_memory" { type = number }
variable "api_min_tasks" { type = number }
variable "api_max_tasks" { type = number }
variable "api_requests_per_target" { type = number }
variable "api_scale_in_cooldown_seconds" { type = number }
variable "api_scale_out_cooldown_seconds" { type = number }
# P10-LATE-01b: the graph retrieval service (same image, SCHOLARCHAIN_SERVICES_ROLE = "graph").
variable "graph_cpu" { type = number }
variable "graph_memory" { type = number }
variable "graph_min_tasks" { type = number }
variable "graph_max_tasks" { type = number }
variable "graph_cpu_target_percent" { type = number }
variable "graph_latency_p95_threshold_seconds" { type = number }
# The existing alerts topic (modules/foundation); the graph latency alarm notifies it, as the
# observability alarms do.
variable "alerts_topic_arn" { type = string }
variable "cloudfront_vpc_origin_enabled" { type = bool }
variable "services_port" { type = number }
variable "services_probe_port" { type = number }
variable "cpu_architecture" { type = string }
# The common config environment (envs/course config_env). P13B-R2-01: the model provider switches,
# every Secrets Manager key ID and every queue URL are per task (task_model_env below), never
# common. P13B-R2-01 item 7: a deployment never sets an endpoint override, a model base URL or a
# localhost URL.
variable "config_env" {
  type = map(string)
  validation {
    condition = length([for k in keys(var.config_env) : k
    if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|AWS_ENDPOINTS_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)|_BASE_URL$", k))]) == 0
    error_message = "config_env must not set SCHOLARCHAIN_SECRETS_*, SCHOLARCHAIN_QUEUES_*, SCHOLARCHAIN_AWS_ENDPOINTS_*, the model provider switches or any *_BASE_URL (P13B-R2-01: per task, or never in a deployment)."
  }
  validation {
    condition     = length([for v in values(var.config_env) : v if can(regex("(?i)^[a-z][a-z0-9+.-]*://(localhost|127\\.0\\.0\\.1)([:/]|$)", v))]) == 0
    error_message = "config_env must not hold a localhost URL (P13B-R2-01 item 7)."
  }
  # P13B-R3-05 (defence in depth; envs/course prefixes every key with SCHOLARCHAIN_, another root
  # might not): the AWS SDK for Java v2 also reads AWS_ENDPOINT_URL and AWS_ENDPOINT_URL_<SERVICE>,
  # and the JVM reads JAVA_TOOL_OPTIONS, JAVA_OPTS (start scripts) and JDK_JAVA_OPTIONS (the java
  # launcher), which can carry -Daws.* system properties. A caller may set none of them; the module's
  # own JAVA_TOOL_OPTIONS (services_env, java_tool_options below) is not a caller value.
  validation {
    condition     = length([for k in keys(var.config_env) : k if can(regex("(?i)^AWS_ENDPOINT_URL($|_)|^(JAVA_TOOL_OPTIONS|JAVA_OPTS|JDK_JAVA_OPTIONS)$", k))]) == 0
    error_message = "config_env must not set AWS_ENDPOINT_URL or AWS_ENDPOINT_URL_<SERVICE> (AWS SDK endpoint overrides), JAVA_TOOL_OPTIONS, JAVA_OPTS or JDK_JAVA_OPTIONS (JVM options can carry -Daws.* properties) (P13B-R3-05)."
  }
}
variable "neptune_loader_role_arn" { type = string }
variable "enable_bedrock_invoke" { type = bool }
variable "bedrock_model_ids" { type = list(string) }
variable "bedrock_inference_profile_ids" { type = list(string) }

# ------------------------------------------------------------------ ECR (immutable Git-SHA tags)
locals {
  repositories = {
    services = "${var.name_prefix}/services" # docker/services/Dockerfile (build-engineer)
    batch    = "${var.name_prefix}/batch"    # docker/batch/Dockerfile (BatchMain dispatcher; scripts/package.sh builds it)
  }
}

# AES256 (AWS-managed) encryption; a customer-managed key costs $1/month (override O6).
#trivy:ignore:AVD-AWS-0033
resource "aws_ecr_repository" "this" {
  for_each             = local.repositories
  name                 = each.value
  image_tag_mutability = "IMMUTABLE"
  force_delete         = var.cleanup_mode

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "AES256"
  }
}

resource "aws_ecr_lifecycle_policy" "this" {
  for_each   = aws_ecr_repository.this
  repository = each.value.name
  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Expire untagged images after 1 day"
        selection    = { tagStatus = "untagged", countType = "sinceImagePushed", countUnit = "days", countNumber = 1 }
        action       = { type = "expire" }
      },
      {
        # Item 27: keep the last 5 images (rollback targets); older ones expire.
        rulePriority = 2
        description  = "Keep the 5 most recent images (rollback targets)"
        selection    = { tagStatus = "any", countType = "imageCountMoreThan", countNumber = 5 }
        action       = { type = "expire" }
      }
    ]
  })
}

# ------------------------------------------------------------------ logs
locals {
  log_groups = toset(["services", "loader", "embedding", "entity-resolution"])
}

# AWS-managed encryption (default) for log groups (override O6); 3-day retention (decision 11).
#trivy:ignore:AVD-AWS-0017
resource "aws_cloudwatch_log_group" "this" {
  for_each          = local.log_groups
  name              = "/${var.name_prefix}/${each.value}"
  retention_in_days = var.log_retention_days
}

# ------------------------------------------------------------------ IAM: execution role
data "aws_iam_policy_document" "ecs_tasks_trust" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
}

resource "aws_iam_role" "execution" {
  name               = "${var.name_prefix}-ecs-execution"
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
}

resource "aws_iam_role_policy" "execution" {
  name = "pull-images-write-logs"
  role = aws_iam_role.execution.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      { Sid = "EcrAuth", Effect = "Allow", Action = "ecr:GetAuthorizationToken", Resource = "*" },
      {
        Sid      = "PullScholarChainImages"
        Effect   = "Allow"
        Action   = ["ecr:BatchGetImage", "ecr:GetDownloadUrlForLayer", "ecr:BatchCheckLayerAvailability"]
        Resource = [for r in aws_ecr_repository.this : r.arn]
      },
      {
        Sid      = "WriteTaskLogs"
        Effect   = "Allow"
        Action   = ["logs:CreateLogStream", "logs:PutLogEvents"]
        Resource = [for g in aws_cloudwatch_log_group.this : "${g.arn}:*"]
      }
    ]
  })
}

# ------------------------------------------------------------------ IAM: task roles
locals {
  b = var.bucket_arns
  t = var.table_arns

  index_arns = values(var.vector_index_arns)

  loader_tables = [
    "RunLedger", "ArtifactRegistry", "EntityLinkCache",
    "researcher-metrics", "researcher-resolution", "researcher-uncertainty", "component-membership",
    "community-membership", "bridges", "coreness", "path-evidence", "edge-support",
    "affiliation-edges", "work-topic-links",
  ]
  runtime_write_tables = ["QueryJob", "IdempotencyKey", "QuerySession", "EvidenceBundle"]
  # P15-WO-10 (human decision 2026-11-20, "Shared lookup table"): the API task reads and writes the
  # evidence lookup with GetItem and PutItem (conditional put, IfAbsentOrEqual) and nothing else, so
  # the table is left out of the runtime role's general read and gets its own statement; no other
  # role names it (design docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md).
  evidence_lookup_table = "EvidenceLookup"

  # The Secrets Manager entries (modules/identity) each task role may read (decision 17). The one
  # list that both the role policies below and the task environments (task_model_env) are built
  # from, so a task never carries a key ID its role cannot read (P13B-R2-01).
  role_secrets = {
    runtime           = ["api-token", "anthropic", "voyage"]
    loader            = ["voyage"]
    embedding         = ["voyage"]
    entity-resolution = ["anthropic"]
  }
  role_secret_arns = { for r, names in local.role_secrets : r => [for n in names : var.secret_arns[n]] }

  ddb_read  = ["dynamodb:GetItem", "dynamodb:BatchGetItem", "dynamodb:Query", "dynamodb:DescribeTable"]
  ddb_write = ["dynamodb:PutItem", "dynamodb:UpdateItem", "dynamodb:ConditionCheckItem"]

  bedrock_resources = concat(
    [for m in var.bedrock_model_ids : "arn:${var.partition}:bedrock:*::foundation-model/${m}"],
    [for p in var.bedrock_inference_profile_ids : "arn:${var.partition}:bedrock:${var.region}:${var.account_id}:inference-profile/${p}"]
  )
  bedrock_statement = var.enable_bedrock_invoke ? [{
    Sid      = "BedrockInvokeNamedModelsOnly"
    Effect   = "Allow"
    Action   = ["bedrock:InvokeModel", "bedrock:InvokeModelWithResponseStream"]
    Resource = local.bedrock_resources
  }] : []

  # S3 statements: prefix-scoped object access plus prefix-scoped listing.
  s3_get = { for k, v in {
    runtime = [
      "${local.b["rag"]}/semantic-context/*",
      "${local.b["graph"]}/graph/spark/*",
      "${local.b["curated"]}/curated/hadoop/*",
    ]
    loader = [
      "${local.b["graph"]}/graph/spark/*",
      "${local.b["graph"]}/graph/neptune-load/*",
      "${local.b["curated"]}/curated/hadoop/*",
      "${local.b["curated"]}/curated/embeddings/*",
      "${local.b["rag"]}/semantic-context/*",
      "${local.b["reports"]}/reports/*",
    ]
    embedding = [
      "${local.b["rag"]}/semantic-context/*",
      "${local.b["curated"]}/curated/embeddings/*",
    ]
    entity-resolution = [
      "${local.b["curated"]}/curated/hadoop/*",
      "${local.b["curated"]}/curated/entity-resolution/*",
    ]
  } : k => v }

  # Every key here is one the role's code writes with ObjectStore.putIfAbsent (a create-only
  # PutObject, storage S3ObjectStore); the module test task_role_s3_writes pins the set (P14-WO-01).
  # P14-WO-01: the loader writes each semantic summary's text document to
  # semantic-context/<index id>/<spark run>/<summary id>.json in the rag bucket before the vector
  # put (S3Layout.semanticContext; VectorLoad keepText). Without it every summary was rejected with
  # TEXT_STORE_FAILED "s3.PutObject: AccessDenied" (Phase 14 loader attempt 5).
  s3_put = {
    runtime = []
    loader = [
      "${local.b["graph"]}/graph/neptune-load/*",
      "${local.b["curated"]}/curated/embeddings/*",
      "${local.b["reports"]}/reports/load-rejections/*",
      "${local.b["reports"]}/reports/load-reports/*",
      "${local.b["rag"]}/semantic-context/*",
    ]
    embedding         = []
    entity-resolution = ["${local.b["curated"]}/curated/entity-resolution/*"]
  }

  s3_list = {
    runtime = {
      (local.b["rag"])     = ["semantic-context/*"]
      (local.b["graph"])   = ["graph/spark/*"]
      (local.b["curated"]) = ["curated/hadoop/*"]
    }
    loader = {
      (local.b["graph"])   = ["graph/spark/*", "graph/neptune-load/*"]
      (local.b["curated"]) = ["curated/hadoop/*", "curated/embeddings/*"]
      (local.b["rag"])     = ["semantic-context/*"]
      (local.b["reports"]) = ["reports/*"]
    }
    embedding = {
      (local.b["rag"])     = ["semantic-context/*"]
      (local.b["curated"]) = ["curated/embeddings/*"]
    }
    entity-resolution = {
      (local.b["curated"]) = ["curated/hadoop/*", "curated/entity-resolution/*"]
    }
  }

  role_statements = {
    runtime = concat(
      [
        { Sid = "ReadDynamoDb", Effect = "Allow", Action = local.ddb_read, Resource = [for n, arn in local.t : arn if n != local.evidence_lookup_table] },
        { Sid = "WriteQueryRuntimeTables", Effect = "Allow", Action = local.ddb_write, Resource = [for n in local.runtime_write_tables : local.t[n]] },
        { Sid = "EvidenceLookup", Effect = "Allow", Action = ["dynamodb:GetItem", "dynamodb:PutItem"], Resource = [local.t[local.evidence_lookup_table]] },
        { Sid = "QueryVectors", Effect = "Allow", Action = ["s3vectors:QueryVectors", "s3vectors:GetVectors"], Resource = local.index_arns },
        # Decision 18: neptune-db read actions only (no neptune-db:connect, the pre-1.2.0.0
        # all-actions grant; https://docs.aws.amazon.com/neptune/latest/userguide/iam-dp-actions.html).
        { Sid = "ReadGraph", Effect = "Allow", Action = ["neptune-db:ReadDataViaQuery", "neptune-db:GetQueryStatus", "neptune-db:GetEngineStatus"], Resource = var.neptune_resource_arn },
        { Sid = "ReadRuntimeSecrets", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = local.role_secret_arns["runtime"] },
      ],
      local.bedrock_statement
    )
    loader = [
      { Sid = "LoadTables", Effect = "Allow", Action = concat(local.ddb_read, local.ddb_write, ["dynamodb:BatchWriteItem"]), Resource = [for n in local.loader_tables : local.t[n]] },
      # P13B-R4-01: GetIndex for the loader's index check (VectorLoad.checkIndexes -> index.describe,
      # S3VectorsIndex sends GetIndex), on the index ARNs only (access level Read, resource type
      # Index: https://docs.aws.amazon.com/service-authorization/latest/reference/list_s3vectors.html).
      # Not on the embedding task or the worker: the B5 worker calls only get and putBatch
      # (P13B-R5-13; B6 confirms its family).
      { Sid = "LoadVectors", Effect = "Allow", Action = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:ListVectors", "s3vectors:QueryVectors", "s3vectors:GetIndex"], Resource = local.index_arns },
      { Sid = "LoadGraph", Effect = "Allow", Action = ["neptune-db:StartLoaderJob", "neptune-db:GetLoaderJobStatus", "neptune-db:ListLoaderJobs", "neptune-db:CancelLoaderJob", "neptune-db:ReadDataViaQuery", "neptune-db:WriteDataViaQuery", "neptune-db:GetEngineStatus"], Resource = var.neptune_resource_arn },
      { Sid = "ReadEmbeddingSecret", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = local.role_secret_arns["loader"] },
    ]
    embedding = concat(
      [
        { Sid = "VectorBatchLedger", Effect = "Allow", Action = concat(local.ddb_read, local.ddb_write), Resource = [local.t["RunLedger"]] },
        { Sid = "WriteVectors", Effect = "Allow", Action = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:ListVectors"], Resource = local.index_arns },
        { Sid = "ReadEmbeddingSecret", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = local.role_secret_arns["embedding"] },
      ],
      local.bedrock_statement
    )
    entity-resolution = concat(
      [
        # Decision 17: read on the Anthropic secret only.
        { Sid = "ReadAdjudicationSecret", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = local.role_secret_arns["entity-resolution"] },
      ],
      local.bedrock_statement
    )
  }

  task_role_names = {
    runtime           = "${var.name_prefix}-runtime-task"
    loader            = "${var.name_prefix}-loader-task" # named in the curated bucket policy (data-lake)
    embedding         = "${var.name_prefix}-embedding-task"
    entity-resolution = "${var.name_prefix}-entity-resolution-task"
  }
}

resource "aws_iam_role" "task" {
  for_each           = local.task_role_names
  name               = each.value
  assume_role_policy = data.aws_iam_policy_document.ecs_tasks_trust.json
}

resource "aws_iam_role_policy" "task" {
  for_each = local.task_role_names
  name     = "${each.key}-least-privilege"
  role     = aws_iam_role.task[each.key].id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat(
      local.role_statements[each.key],
      [{ Sid = "GetObjects", Effect = "Allow", Action = "s3:GetObject", Resource = local.s3_get[each.key] }],
      length(local.s3_put[each.key]) == 0 ? [] : [{ Sid = "PutObjects", Effect = "Allow", Action = "s3:PutObject", Resource = local.s3_put[each.key] }],
      [for bucket, prefixes in local.s3_list[each.key] : {
        Sid       = "List${substr(sha1(bucket), 0, 8)}"
        Effect    = "Allow"
        Action    = "s3:ListBucket"
        Resource  = bucket
        Condition = { StringLike = { "s3:prefix" = prefixes } }
      }]
    )
  })
}

# ------------------------------------------------------------------ ECS cluster
# Container Insights off: it bills custom metrics per task; the free ECS service metrics (CPU,
# memory) and ALB metrics cover the dashboards and alarms (decision 20).
#trivy:ignore:AVD-AWS-0034
resource "aws_ecs_cluster" "this" {
  name = var.name_prefix

  setting {
    name  = "containerInsights"
    value = "disabled"
  }
}

resource "aws_ecs_cluster_capacity_providers" "this" {
  cluster_name       = aws_ecs_cluster.this.name
  capacity_providers = ["FARGATE", "FARGATE_SPOT"]

  default_capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
  }
}

# ------------------------------------------------------------------ task definitions
locals {
  services_image = "${aws_ecr_repository.this["services"].repository_url}:${var.image_tag}"
  batch_image    = "${aws_ecr_repository.this["batch"].repository_url}:${var.image_tag}"

  common_env = merge(var.config_env, { SCHOLARCHAIN_SERVICES_MODE = "deployed" })

  # P13B-R2-01: per-task model providers and Secrets Manager key IDs (config-v1 fields from P13B-B3:
  # secrets.apiTokenSecretId, secrets.anthropicApiKeySecretId, secrets.voyageApiKeySecretId,
  # models.llmProvider, models.embeddingProvider). Each task gets exactly the key IDs of the secrets
  # its role reads (role_secrets above) and selects the provider of each model key; core
  # ConfigValidator refuses a selected provider without its key ID, and the key IDs are names of
  # Secrets Manager entries (ARNs), never values. secrets.modelEndpointSecretId is not set
  # anywhere: it is no alias and no fallback for either key (P13B-B3), and it used to hold a
  # different provider's key per task.
  #   services          (runtime role: api-token, anthropic, voyage): llm anthropic, embedding voyage
  #   loader, embedding (voyage)                                    : embedding voyage
  #   entity-resolution (anthropic)                                 : llm anthropic, embedding model local (P15-WO-21a)
  # The embedding worker (modules/embedding-worker) is set the same way as the embedding task.
  # No task here produces embedding jobs (only the submitter role may SendMessage; the job queue
  # policy denies every other principal), so none gets the SCHOLARCHAIN_QUEUES_* URLs.
  secret_env_names = {
    "api-token" = "SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID"
    anthropic   = "SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID"
    voyage      = "SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID"
  }
  secret_provider_env = {
    "api-token" = {}
    anthropic   = { SCHOLARCHAIN_MODELS_LLM_PROVIDER = "anthropic" }
    voyage      = { SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER = "voyage" }
  }
  # P13B-R5-01 (the orchestrator's proposal; the human accepts or reverts it at the Part B gate,
  # README "Model output budget"): the language-model tasks (services, entity-resolution) get a
  # per-request output cap of 16000 tokens (the synthesis request budget, RagSettings) and a 120 s
  # request timeout, instead of the config-v1 defaults 1024 and 30000 ms, under which a synthesis
  # stops at max_tokens and abstains. Bounds (core ConfigValidator): models.maxOutputTokens
  # 1..64000, models.requestTimeoutMs 1..600000. Per task, like the provider switches: the loader,
  # the embedding task and the worker make no language-model call and keep the defaults. These
  # values win over an app_config value of the same path on these two tasks (merged after the
  # common env).
  task_model_limits = {
    runtime = {
      SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS  = "16000"
      SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS = "120000"
    }
    entity-resolution = {
      SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS  = "16000"
      SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS = "120000"
    }
  }
  # P15-WO-21 / P15-WO-21a (human decision 2026-11-21, "Yes, fix and restart"): the embedding model
  # follows the task's embedding provider. app_config sets models.embeddingModel = voyage-4-lite for
  # every task (envs/course course.tfvars), but a role that reads no Voyage key keeps the default
  # provider local (secret_provider_env above), and rag refuses voyage-4-lite under local
  # ("needs models.embeddingProvider = voyage", modules/rag/.../embedding/EmbeddingModels.scala:218-219;
  # ModelClients.build always builds an embedder, ModelClients.scala:310-354). A2 failed so (the ER
  # task exited 4, DEPENDENCY). So every role without "voyage" in role_secrets (today
  # entity-resolution only) gets the local feature-hash model, rag EmbeddingModels.LocalHashId
  # (EmbeddingModels.scala:72; no network, no key), merged last so it wins over the common env. Least
  # privilege is unchanged: no Voyage key ID and no new grant. scripts/test/test-terraform-offline.sh
  # checks that this literal equals LocalHashId.
  local_embedding_model = "local.scholarchain-feature-hash-v1"
  task_embedding_model = { for r, names in local.role_secrets : r =>
    contains(names, "voyage") ? {} : { SCHOLARCHAIN_MODELS_EMBEDDING_MODEL = local.local_embedding_model }
  }
  task_model_env = { for r, names in local.role_secrets : r => merge(
    { for n in names : local.secret_env_names[n] => var.secret_arns[n] },
    merge([for n in names : local.secret_provider_env[n]]...),
    lookup(local.task_model_limits, r, {}),
    local.task_embedding_model[r]
  ) }

  # The module's own JVM options (the read-only root file system needs /tmp). P13B-R3-05: no -Daws.*
  # property here (the offline tests assert it); a caller cannot set JAVA_TOOL_OPTIONS (config_env).
  java_tool_options = "-Djava.io.tmpdir=/tmp"

  # P10-LATE-01b: SCHOLARCHAIN_SERVICES_ROLE (the services process switch, P10-LATE-01a): "api"
  # serves every route except /v1/graph/...; "graph" serves only the two /v1/graph/nodes routes
  # plus /healthz, /readyz and /metrics. Set here, after config_env, so a config value cannot change it.
  services_env = merge(local.common_env, local.task_model_env["runtime"], {
    SCHOLARCHAIN_SERVICES_PORT       = tostring(var.services_port)
    SCHOLARCHAIN_SERVICES_PROBE_PORT = tostring(var.services_probe_port)
    JAVA_TOOL_OPTIONS                = local.java_tool_options
    SCHOLARCHAIN_SERVICES_ROLE       = "api"
  })
  # The graph task: the services task's environment with the role switched, nothing else.
  graph_env = merge(local.services_env, { SCHOLARCHAIN_SERVICES_ROLE = "graph" })

  batch_env = {
    loader = merge(local.common_env, local.task_model_env["loader"], {
      SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN = var.neptune_loader_role_arn
    })
    embedding         = merge(local.common_env, local.task_model_env["embedding"])
    entity-resolution = merge(local.common_env, local.task_model_env["entity-resolution"])
  }

  # P15-WO-09 (human decision 2026-11-20, "bigger ER task"): entity resolution holds the whole
  # Phase 4 export in memory (about 5.5 to 7.2 heap bytes per input byte, P15-WO-05); it ran at
  # 1 vCPU / 8 GB for Experiment A (heap about 6 GiB, input limit about 780 MB).
  # P15-WO-39 (Experiment B2 at about 50,000 works, K = 5 candidate cap: input 1,249,220,325 bytes,
  # measured locally by P15-WO-38; P15-WO-29 estimated 1.23 GB; so a heap need of at least about
  # 9.99 GB): 4 vCPU / 30 GB, a valid Fargate size (4096 CPU units take 8 to 30 GB in 1 GB steps;
  # https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-tasks-services.html). With
  # -XX:MaxRAMPercentage=75.0 (docker/batch/Dockerfile) the heap is 23040 MiB (about 24.2 GB, about
  # 2.4x the 9.99 GB need); maxHeap / 8 is about 3.02 GB, so the services input limit
  # min(2,147,483,639, maxHeap / 8) is the 2,147,483,639-byte ceiling and 1,249,220,325 bytes is 58 % of it.
  # 2 vCPU / 16 GB was not chosen: heap 12288 MiB (1.3x the need), limit about 1.61 GB (77.6 %).
  # On demand only: $0.23632 per running hour on ARM (4 x $0.03238/vCPU-hour + 30 x $0.00356/GB-hour,
  # docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md), nothing while idle. The
  # embedding size is unchanged. scripts/run-batch-task.sh states the ER size (tied by its test).
  # P15-WO-39a (Experiment B4): the loader holds every selected file of the run at once (Neptune CSV,
  # DynamoDB JSON lines, the semantic-summary JSON lines) with its parsed rows, and in the vector phase
  # every prepared summary (modules/storage LoadSettings "Memory bound"). Estimated files read: A
  # about 137 MB (A3-r5 record counts x the bytes per line of a local run of the same Spark code:
  # DynamoDB about 69 MB, summaries about 57 MB, Neptune about 10 MB); B at 5x about 683 MB; held
  # in memory at an estimated 5-8x, a peak of about 3.4-5.5 GB (storage-engineer, P15-WO-41: 4-6 GB),
  # against a heap of 1.5 GiB at 2 GB. Per-file limit: maxFileBytes is 1 GiB since P15-WO-41 (was
  # 256 MiB), about 3.75x B's largest loader file (the semantic-summary part, about 286 MB).
  # 2 vCPU / 16 GB (2048 CPU units take 4 to 16 GB): heap 12 GiB (-XX:MaxRAMPercentage=75.0), 2.3x
  # the upper estimate. $0.12172 per running hour on ARM (2 x $0.03238 + 16 x $0.00356; was $0.02331
  # at 0.5 vCPU / 2 GB), nothing while idle. An estimate, not a measurement.
  batch_sizes = {
    loader            = { cpu = 2048, memory = 16384 }
    embedding         = { cpu = 256, memory = 1024 }
    entity-resolution = { cpu = 4096, memory = 30720 }
  }

  container_defaults = {
    essential              = true
    readonlyRootFilesystem = true
    user                   = "10001:10001"
    mountPoints            = [{ sourceVolume = "tmp", containerPath = "/tmp", readOnly = false }]
  }
}

# AVD-AWS-0036 (aws-ecs-no-plaintext-secrets) matches environment variable NAMES containing SECRET:
# SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID, _ANTHROPIC_API_KEY_SECRET_ID and _VOYAGE_API_KEY_SECRET_ID
# (P13B-R2-01). Each value is a Secrets Manager ARN (a reference, config-v1 secrets.*SecretId),
# never a secret value; the task reads the value at run time with its role. Trivy does not evaluate
# the for-expression names here today (the scan passes without this), so the ignore is kept for a
# scanner that does, with the same reason as modules/embedding-worker.
#trivy:ignore:AVD-AWS-0036
resource "aws_ecs_task_definition" "services" {
  family                   = "${var.name_prefix}-services"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = tostring(var.service_cpu)
  memory                   = tostring(var.service_memory)
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task["runtime"].arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = var.cpu_architecture
  }

  volume {
    name = "tmp"
  }

  container_definitions = jsonencode([merge(local.container_defaults, {
    name  = "services"
    image = local.services_image
    portMappings = [
      { containerPort = var.services_port, protocol = "tcp", name = "http" },
      { containerPort = var.services_probe_port, protocol = "tcp", name = "probe" },
    ]
    environment = [for k in sort(keys(local.services_env)) : { name = k, value = local.services_env[k] }]
    stopTimeout = 30
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this["services"].name
        awslogs-region        = var.region
        awslogs-stream-prefix = "services"
      }
    }
  })])
}

# P10-LATE-01b: the graph retrieval task. Same image, execution role and environment as the API
# task except SCHOLARCHAIN_SERVICES_ROLE = "graph". KNOWN LIMIT (recorded, not fixed here): it runs
# under the SAME runtime task role (aws_iam_role.task["runtime"]), so it holds every grant of that
# role (role_statements["runtime"] and the S3 statements above): DynamoDB read on every table but
# EvidenceLookup, PutItem/UpdateItem/ConditionCheckItem on QueryJob, IdempotencyKey, QuerySession and
# EvidenceBundle, GetItem/PutItem on EvidenceLookup, s3vectors QueryVectors/GetVectors, the
# neptune-db read actions, GetSecretValue on the api-token, Anthropic and Voyage entries, Bedrock
# invoke when enable_bedrock_invoke, and s3:GetObject plus s3:ListBucket on semantic-context/,
# graph/spark/ and curated/hadoop/ (the runtime role has no s3:PutObject). Why it needs most of them
# today: in role graph the services process still builds the full runtime (P10-LATE-01a), namely
# the model clients (DeployedComposition ProcessClients.build withModels = true), the query
# workflow and the job store, and its readiness includes the model-clients check; only the route
# table is narrowed. A narrower graph role therefore first needs the services process to skip those
# components in role graph (P10-LATE-01a optional item 5, not done), and then is a security change
# for a later, human-reviewed work order. Logs:
# the services log group with stream prefix "graph" (no new log group, so the execution role's
# WriteTaskLogs grant and the Logs Insights widgets over the services group cover it unchanged).
# AVD-AWS-0036: as for the services task definition above (Secrets Manager ARNs, not values).
#trivy:ignore:AVD-AWS-0036
resource "aws_ecs_task_definition" "graph" {
  family                   = "${var.name_prefix}-graph"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = tostring(var.graph_cpu)
  memory                   = tostring(var.graph_memory)
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task["runtime"].arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = var.cpu_architecture
  }

  volume {
    name = "tmp"
  }

  container_definitions = jsonencode([merge(local.container_defaults, {
    name  = "graph"
    image = local.services_image
    portMappings = [
      { containerPort = var.services_port, protocol = "tcp", name = "http" },
      { containerPort = var.services_probe_port, protocol = "tcp", name = "probe" },
    ]
    environment = [for k in sort(keys(local.graph_env)) : { name = k, value = local.graph_env[k] }]
    stopTimeout = 30
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this["services"].name
        awslogs-region        = var.region
        awslogs-stream-prefix = "graph"
      }
    }
  })])
}

# AVD-AWS-0036: as for the services task definition above (the loader and embedding tasks carry
# SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID, entity-resolution
# SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID; ARNs, not values).
#trivy:ignore:AVD-AWS-0036
resource "aws_ecs_task_definition" "batch" {
  for_each                 = local.batch_env
  family                   = "${var.name_prefix}-${each.key}"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = tostring(local.batch_sizes[each.key].cpu)
  memory                   = tostring(local.batch_sizes[each.key].memory)
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task[each.key].arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = var.cpu_architecture
  }

  volume {
    name = "tmp"
  }

  # The batch image's ENTRYPOINT always runs the fixed dispatcher
  # org.scholarchain.services.batch.BatchMain (docker/batch/Dockerfile, P13B-R1-06); the run-time
  # containerOverrides.command is [<family>, <args>...] (scripts/run-batch-task.sh builds it, the
  # batch-task state machine checks command[0] = family). No command is set here.
  container_definitions = jsonencode([merge(local.container_defaults, {
    name        = each.key
    image       = local.batch_image
    environment = [for k in sort(keys(each.value)) : { name = k, value = each.value[k] }]
    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.this[each.key].name
        awslogs-region        = var.region
        awslogs-stream-prefix = each.key
      }
    }
  })])
}

# ------------------------------------------------------------------ ALB (decisions 3, item 28)
# Item 28: the pinned provider (hashicorp/aws 6.73.0) has aws_cloudfront_vpc_origin (checked with
# `terraform providers schema -json`, P12-WO-02b), so by default the ALB is INTERNAL, in the private
# subnets, and CloudFront reaches it through a VPC origin
# (https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-vpc-origins.html).
# The ALB then has no public IPv4 address. cloudfront_vpc_origin_enabled = false restores the
# internet-facing ALB in the public subnets. In both cases the ALB group admits only the CloudFront
# origin-facing prefix list on port 80 (the doc's "Option 1"; network module). HTTP only: there is
# no custom domain or certificate; CloudFront terminates TLS for viewers (README: limitation).
#trivy:ignore:AVD-AWS-0053
resource "aws_lb" "this" {
  name                       = "${var.name_prefix}-alb"
  internal                   = var.cloudfront_vpc_origin_enabled
  load_balancer_type         = "application"
  security_groups            = [var.security_group_ids["alb"]]
  subnets                    = var.cloudfront_vpc_origin_enabled ? var.private_subnet_ids : var.public_subnet_ids
  drop_invalid_header_fields = true
  enable_deletion_protection = !var.cleanup_mode
  idle_timeout               = 60

  access_logs {
    bucket  = var.logs_bucket_name
    prefix  = "logs/alb"
    enabled = true
  }

}

resource "aws_lb_target_group" "services" {
  name                 = "${var.name_prefix}-svc"
  port                 = var.services_port
  protocol             = "HTTP"
  target_type          = "ip"
  vpc_id               = var.vpc_id
  deregistration_delay = 30

  # Liveness on the probe listener. /readyz is checked by smoke-test.sh: a NOT_READY dependency
  # must not take every task out of service.
  health_check {
    path                = "/healthz"
    port                = tostring(var.services_probe_port)
    protocol            = "HTTP"
    matcher             = "200"
    interval            = 30
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

# P10-LATE-01b: the graph service's targets, with the same probe-port liveness check.
resource "aws_lb_target_group" "graph" {
  name                 = "${var.name_prefix}-graph"
  port                 = var.services_port
  protocol             = "HTTP"
  target_type          = "ip"
  vpc_id               = var.vpc_id
  deregistration_delay = 30

  health_check {
    path                = "/healthz"
    port                = tostring(var.services_probe_port)
    protocol            = "HTTP"
    matcher             = "200"
    interval            = 30
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

#trivy:ignore:AVD-AWS-0054
resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.this.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.services.arn
  }
}

# P10-LATE-01b: /v1/graph/* goes to the graph service; every other path keeps the default action
# (the API target group). The ALB path pattern is case sensitive and is matched against the path
# only (not the query string), so /v1/graph/nodes/{nodeId} and .../neighbors?depth=2 both match.
resource "aws_lb_listener_rule" "graph" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 10

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.graph.arn
  }

  condition {
    path_pattern {
      values = ["/v1/graph/*"]
    }
  }
}

# ------------------------------------------------------------------ CloudFront (decision 3)
data "aws_cloudfront_cache_policy" "disabled" {
  name = "Managed-CachingDisabled"
}

data "aws_cloudfront_origin_request_policy" "all_viewer_except_host" {
  name = "Managed-AllViewerExceptHostHeader"
}

# Default *.cloudfront.net certificate (no custom domain), so the viewer TLS minimum cannot be
# raised (AVD-AWS-0013). No WAF ($5/month plus rules; cap) and no standard logging (needs an
# ACL-enabled bucket); ALB access logs record every origin request.
# VPC origin (item 28): CloudFront reaches the internal ALB through a service-managed ENI in the
# private subnets. No charge for the VPC origin itself (the doc's prerequisites: "These addresses
# can be private, and there is no additional cost for them"). CloudFront creates its service-linked
# role on first use; the human who applies needs iam:CreateServiceLinkedRole.
resource "aws_cloudfront_vpc_origin" "alb" {
  count = var.cloudfront_vpc_origin_enabled ? 1 : 0

  vpc_origin_endpoint_config {
    name                   = "${var.name_prefix}-alb"
    arn                    = aws_lb.this.arn
    http_port              = 80
    https_port             = 443
    origin_protocol_policy = "http-only"

    origin_ssl_protocols {
      items    = ["TLSv1.2"]
      quantity = 1
    }
  }
}

#trivy:ignore:AVD-AWS-0010
#trivy:ignore:AVD-AWS-0011
resource "aws_cloudfront_distribution" "this" {
  enabled         = true
  comment         = "${var.name_prefix} API"
  price_class     = "PriceClass_100"
  http_version    = "http2"
  is_ipv6_enabled = true

  origin {
    origin_id   = "alb"
    domain_name = aws_lb.this.dns_name

    dynamic "vpc_origin_config" {
      for_each = aws_cloudfront_vpc_origin.alb
      content {
        vpc_origin_id       = vpc_origin_config.value.id
        origin_read_timeout = 30
      }
    }

    dynamic "custom_origin_config" {
      for_each = var.cloudfront_vpc_origin_enabled ? [] : [1]
      content {
        http_port              = 80
        https_port             = 443
        origin_protocol_policy = "http-only"
        origin_ssl_protocols   = ["TLSv1.2"]
        origin_read_timeout    = 30
      }
    }
  }

  default_cache_behavior {
    target_origin_id         = "alb"
    viewer_protocol_policy   = "redirect-to-https"
    allowed_methods          = ["DELETE", "GET", "HEAD", "OPTIONS", "PATCH", "POST", "PUT"]
    cached_methods           = ["GET", "HEAD"]
    cache_policy_id          = data.aws_cloudfront_cache_policy.disabled.id
    origin_request_policy_id = data.aws_cloudfront_origin_request_policy.all_viewer_except_host.id
    compress                 = true
  }

  restrictions {
    geo_restriction {
      restriction_type = "none"
    }
  }

  viewer_certificate {
    cloudfront_default_certificate = true
  }
}

# ------------------------------------------------------------------ service and autoscaling
resource "aws_ecs_service" "services" {
  name            = "services"
  cluster         = aws_ecs_cluster.this.id
  task_definition = aws_ecs_task_definition.services.arn
  # Item 29: the API starts with api_min_tasks (default 1). The image for image_tag must exist in
  # ECR before this service is created or updated: deploy.sh pushes it (or checks that it exists)
  # before it applies, and the ECR repositories come from a first bootstrap plan
  # (plan.sh --bootstrap; README "Deploy order").
  desired_count                      = var.api_min_tasks
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200
  health_check_grace_period_seconds  = 90
  enable_execute_command             = false
  propagate_tags                     = "SERVICE"

  capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
  }

  network_configuration {
    subnets          = var.public_subnet_ids
    security_groups  = [var.security_group_ids["service"]]
    assign_public_ip = true # no NAT gateway (override O1)
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.services.arn
    container_name   = "services"
    container_port   = var.services_port
  }

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  lifecycle {
    ignore_changes = [desired_count]
  }

  depends_on = [aws_lb_listener.http, aws_iam_role_policy.task, aws_iam_role_policy.execution]
}

resource "aws_appautoscaling_target" "services" {
  service_namespace  = "ecs"
  resource_id        = "service/${aws_ecs_cluster.this.name}/${aws_ecs_service.services.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  min_capacity       = var.api_min_tasks
  max_capacity       = var.api_max_tasks
}

# Item 24: target tracking on ALB requests per target, not CPU (the service mostly waits on
# Neptune and the model API). Numbers (variables in envs/course):
#   - target api_requests_per_target requests per target per minute (the metric is a 1-minute Sum);
#   - scale-out cooldown api_scale_out_cooldown_seconds (default 60 s);
#   - scale-in cooldown api_scale_in_cooldown_seconds (default 120 s, below the ECS default of 300 s:
#     https://docs.aws.amazon.com/autoscaling/application/userguide/target-tracking-scaling-policy-overview.html).
#     Scale-in also waits for the AWS-managed low alarm (about 15 one-minute data points; AWS
#     default, measured, not set here), so in a 20-minute low-load step the first scale-in comes
#     after about 15-17 minutes and the cooldown cannot push it past the step. With no requests at
#     all the metric has no data points and target tracking does not scale in (same page,
#     "Considerations"); the low-load step therefore keeps a small request rate.
# Load levels (1, 10, 50, 100 clients) live in the Phase 15 experiment manifest, not here.
resource "aws_appautoscaling_policy" "requests" {
  name               = "${var.name_prefix}-services-alb-requests"
  service_namespace  = aws_appautoscaling_target.services.service_namespace
  resource_id        = aws_appautoscaling_target.services.resource_id
  scalable_dimension = aws_appautoscaling_target.services.scalable_dimension
  policy_type        = "TargetTrackingScaling"

  target_tracking_scaling_policy_configuration {
    target_value       = var.api_requests_per_target
    scale_in_cooldown  = var.api_scale_in_cooldown_seconds
    scale_out_cooldown = var.api_scale_out_cooldown_seconds
    predefined_metric_specification {
      predefined_metric_type = "ALBRequestCountPerTarget"
      resource_label         = "${aws_lb.this.arn_suffix}/${aws_lb_target_group.services.arn_suffix}"
    }
  }
}

# ------------------------------------------------------------------ graph service (P10-LATE-01b)
# A third independently deployable ECS service (README minimum gate), in the same cluster, subnets
# and security group as the API, with a public IP for egress (no NAT, override O1).
resource "aws_ecs_service" "graph" {
  name                               = "graph"
  cluster                            = aws_ecs_cluster.this.id
  task_definition                    = aws_ecs_task_definition.graph.arn
  desired_count                      = var.graph_min_tasks
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200
  health_check_grace_period_seconds  = 90
  enable_execute_command             = false
  propagate_tags                     = "SERVICE"

  capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
  }

  network_configuration {
    subnets          = var.public_subnet_ids
    security_groups  = [var.security_group_ids["service"]]
    assign_public_ip = true # no NAT gateway (override O1)
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.graph.arn
    container_name   = "graph"
    container_port   = var.services_port
  }

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  lifecycle {
    ignore_changes = [desired_count]
  }

  depends_on = [aws_lb_listener_rule.graph, aws_iam_role_policy.task, aws_iam_role_policy.execution]
}

resource "aws_appautoscaling_target" "graph" {
  service_namespace  = "ecs"
  resource_id        = "service/${aws_ecs_cluster.this.name}/${aws_ecs_service.graph.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  min_capacity       = var.graph_min_tasks
  max_capacity       = var.graph_max_tasks
}

# README scaling table (graph retriever): ECS target tracking on CPU. The graph service runs the
# bounded breadth-first walk itself (services GraphExplorer), so its CPU follows its work more
# closely than the API's, which mostly waits on Neptune and the model API (item 24). Cooldowns:
# the API's (api_scale_in_cooldown_seconds, api_scale_out_cooldown_seconds).
resource "aws_appautoscaling_policy" "graph_cpu" {
  name               = "${var.name_prefix}-graph-cpu"
  service_namespace  = aws_appautoscaling_target.graph.service_namespace
  resource_id        = aws_appautoscaling_target.graph.resource_id
  scalable_dimension = aws_appautoscaling_target.graph.scalable_dimension
  policy_type        = "TargetTrackingScaling"

  target_tracking_scaling_policy_configuration {
    target_value       = var.graph_cpu_target_percent
    scale_in_cooldown  = var.api_scale_in_cooldown_seconds
    scale_out_cooldown = var.api_scale_out_cooldown_seconds
    predefined_metric_specification {
      predefined_metric_type = "ECSServiceAverageCPUUtilization"
    }
  }
}

# README scaling table: latency alarm. p95 of the graph target group's TargetResponseTime
# (AWS/ApplicationELB, dimensions LoadBalancer and TargetGroup; a vended metric). It notifies the
# existing alerts topic, as the observability alarms do.
resource "aws_cloudwatch_metric_alarm" "graph_latency_p95" {
  alarm_name          = "${var.name_prefix}-graph-latency-p95"
  alarm_description   = "Graph service p95 target response time above graph_latency_p95_threshold_seconds"
  namespace           = "AWS/ApplicationELB"
  metric_name         = "TargetResponseTime"
  dimensions          = { LoadBalancer = aws_lb.this.arn_suffix, TargetGroup = aws_lb_target_group.graph.arn_suffix }
  extended_statistic  = "p95"
  period              = 300
  evaluation_periods  = 1
  threshold           = var.graph_latency_p95_threshold_seconds
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [var.alerts_topic_arn]
  ok_actions          = [var.alerts_topic_arn]
}

# ------------------------------------------------------------------ outputs
output "ecr_repository_arns" { value = [for r in aws_ecr_repository.this : r.arn] }
output "ecr_repository_urls" { value = { for k, r in aws_ecr_repository.this : k => r.repository_url } }
output "ecs_cluster_arn" { value = aws_ecs_cluster.this.arn }
output "ecs_cluster_name" { value = aws_ecs_cluster.this.name }
output "ecs_service_arn" { value = aws_ecs_service.services.id }
output "ecs_service_name" { value = aws_ecs_service.services.name }
output "batch_task_families" { value = [for t in aws_ecs_task_definition.batch : t.family] }
# Family names by key; known at plan time even when a new revision replaces a task definition.
output "batch_task_family_names" { value = { for k, t in aws_ecs_task_definition.batch : k => t.family } }
output "batch_task_definition_arns" { value = { for k, t in aws_ecs_task_definition.batch : k => t.arn } }
# Roles the batch-task state machine may pass to ECS when it runs a batch family (P12-R3-04,
# modules/batch-runner; the deployment role passes no role): the shared execution role and the
# loader, embedding and entity-resolution task roles. Never the runtime role (human decision
# P12-R2-01, option b: the API service and its task definitions change only through the human's
# Terraform apply).
output "batch_passable_role_arns" {
  value = concat([aws_iam_role.execution.arn], [for k, r in aws_iam_role.task : r.arn if k != "runtime"])
}
output "services_repository_arn" { value = aws_ecr_repository.this["services"].arn }
output "batch_repository_arn" { value = aws_ecr_repository.this["batch"].arn }
output "batch_repository_url" { value = aws_ecr_repository.this["batch"].repository_url }
output "ecs_services_arn_prefix" { value = "arn:${var.partition}:ecs:${var.region}:${var.account_id}:service/${aws_ecs_cluster.this.name}" }
output "services_task_family" { value = aws_ecs_task_definition.services.family }
output "alb_internal" { value = aws_lb.this.internal }
output "bedrock_statement" { value = local.bedrock_statement } # decision 13 option, reused by the embedding worker
output "task_role_arns" { value = { for k, r in aws_iam_role.task : k => r.arn } }
output "execution_role_arn" { value = aws_iam_role.execution.arn }
output "log_group_arns" { value = [for g in aws_cloudwatch_log_group.this : g.arn] }
output "services_log_group_name" { value = aws_cloudwatch_log_group.this["services"].name }
# P13B-R5-07: every task log group by task (services, loader, embedding, entity-resolution); each of
# these tasks can log rag model_call events, so the model-usage widget queries all of them.
output "log_group_names" { value = { for k, g in aws_cloudwatch_log_group.this : k => g.name } }
output "alb_arn_suffix" { value = aws_lb.this.arn_suffix }
output "alb_dns_name" { value = aws_lb.this.dns_name }
output "target_group_arn_suffix" { value = aws_lb_target_group.services.arn_suffix }
output "cloudfront_domain_name" { value = aws_cloudfront_distribution.this.domain_name }
output "cloudfront_distribution_id" { value = aws_cloudfront_distribution.this.id }
output "services_task_definition_arn" { value = aws_ecs_task_definition.services.arn }
# P10-LATE-01b: the graph service (deploy.sh and rollback.sh wait for it and check its revision).
output "graph_service_name" { value = aws_ecs_service.graph.name }
output "graph_service_arn" { value = aws_ecs_service.graph.id }
output "graph_task_definition_arn" { value = aws_ecs_task_definition.graph.arn }
output "graph_task_family" { value = aws_ecs_task_definition.graph.family }
output "graph_target_group_arn_suffix" { value = aws_lb_target_group.graph.arn_suffix }
output "graph_latency_alarm_name" { value = aws_cloudwatch_metric_alarm.graph_latency_p95.alarm_name }
# P13B-R2-01: the environment of each task definition (names and non-secret values: config values,
# resource names and Secrets Manager ARNs), for the root offline tests. P10-LATE-01b: plus graph.
output "task_environments" { value = merge({ services = local.services_env, graph = local.graph_env }, local.batch_env) }
# P13B-R3-06: the per-role provider switches and Secrets Manager key IDs (ARNs, not values), built
# from role_secrets, plus the P13B-R5-01 model limits of the runtime and entity-resolution roles
# (task_model_limits; the embedding entry has none). envs/course passes task_model_env["embedding"] to modules/embedding-worker, which
# builds both the worker's environment and its GetSecretValue grant from it, so every task's key IDs
# and grants come from the one role_secrets map.
output "task_model_env" { value = local.task_model_env }
