# ScholarChain course environment: root module. Module map and gate mapping: ../../README.md.

locals {
  name_prefix = "scholarchain-${var.environment}"
  account_id  = data.aws_caller_identity.current.account_id
  partition   = data.aws_partition.current.partition

  # Stable suffix for the globally unique S3 and S3 Vectors bucket names, derived at plan time from
  # the caller's account so that no account ID is written in the repository or a tfvars file
  # (P12-WO-02 item 12). What it does NOT protect (P12-R2-06): it is not a secret and does not hide
  # the account. 8 hex characters are 32 bits of a public hash over a space of 10^12 account IDs,
  # so anyone who sees a bucket name can narrow the account to a few hundred candidates offline,
  # and S3 bucket names are discoverable anyway. It only keeps the literal ID out of committed files.
  name_suffix = substr(sha256(local.account_id), 0, 8)

  # One-off batch task security groups (P12-R3-04: fixed in the batch-task state machine).
  batch_security_groups = {
    loader            = module.network.security_group_ids["batch_neptune"]
    embedding         = module.network.security_group_ids["batch_internet"]
    entity-resolution = module.network.security_group_ids["batch_internet"]
  }

  # Decisions 1 and 15. ManagedBy is added so that hand-made resources are distinguishable.
  required_tags = {
    Project     = "ScholarChain"
    Environment = var.environment
    Owner       = var.owner
    ExpiresOn   = var.expires_on
    Course      = var.course
    ManagedBy   = "terraform"
  }
}

# ------------------------------------------------------------------ hand-made role (decision 12)
# The read-only role used for planning was created by hand before Phase 12. It is imported (a
# read of the role during plan; executed only by a human apply) and described exactly as it
# exists, so the import plans no change to it. It carries prevent_destroy (modules/foundation), so
# no plan can delete it while it is in state; scripts/cleanup.sh plans the teardown without it and
# removes it from state (state only) before the destroy, so the human keeps the read-only path.
import {
  to = module.foundation.aws_iam_role.readonly
  id = "ScholarChainReadOnly"
}

import {
  to = module.foundation.aws_iam_role_policy_attachment.readonly
  id = "ScholarChainReadOnly/arn:aws:iam::aws:policy/ReadOnlyAccess"
}

module "foundation" {
  source = "../../modules/foundation"

  name_prefix                   = local.name_prefix
  account_id                    = local.account_id
  partition                     = local.partition
  budget_limit_usd              = var.budget_limit_usd
  budget_alert_thresholds_usd   = var.budget_alert_thresholds_usd
  budget_alert_emails           = var.budget_alert_emails
  activate_cost_allocation_tags = var.activate_cost_allocation_tags
  cost_allocation_tag_keys      = keys(local.required_tags)
}

module "data_lake" {
  source = "../../modules/data-lake"

  name_prefix  = local.name_prefix
  name_suffix  = local.name_suffix
  account_id   = local.account_id
  partition    = local.partition
  region       = var.region
  cleanup_mode = var.cleanup_mode

  enable_management_trail = var.enable_management_trail
}

module "network" {
  source = "../../modules/network"

  name_prefix               = local.name_prefix
  vpc_cidr                  = var.vpc_cidr
  availability_zones        = var.availability_zones
  region                    = var.region
  cloudfront_prefix_list_id = var.cloudfront_origin_facing_prefix_list_id
  services_port             = var.services_port
  services_probe_port       = var.services_probe_port
  flow_log_bucket_arn       = module.data_lake.logs_bucket_arn_with_policy
}

module "dynamodb" {
  source = "../../modules/dynamodb"

  name_prefix  = local.name_prefix
  cleanup_mode = var.cleanup_mode
}

module "neptune" {
  source = "../../modules/neptune"

  name_prefix            = local.name_prefix
  private_subnet_ids     = module.network.private_subnet_ids
  security_group_id      = module.network.security_group_ids["neptune"]
  instance_class         = var.neptune_instance_class
  engine_version         = var.neptune_engine_version
  parameter_group_family = var.neptune_parameter_group_family
  query_timeout_ms       = 20000
  cleanup_mode           = var.cleanup_mode
  graph_bucket_arn       = module.data_lake.buckets["graph"].arn
  account_id             = local.account_id
  log_retention_days     = var.log_retention_days
}

module "vectors" {
  source = "../../modules/vectors"

  name_prefix = local.name_prefix
  name_suffix = local.name_suffix
  dimension   = var.vector_dimension
  partition   = local.partition
}

module "identity" {
  source = "../../modules/identity"

  name_prefix  = local.name_prefix
  account_id   = local.account_id
  partition    = local.partition
  region       = var.region
  cleanup_mode = var.cleanup_mode

  # Human decision P12-R2-01 (option b): the deployment role keeps only the non-Terraform steps.
  services_repository_arn = module.runtime.services_repository_arn
  ecs_cluster_arn         = module.runtime.ecs_cluster_arn
  api_service_arn         = module.runtime.ecs_service_arn
  batch_state_machine_arn = module.batch_runner.state_machine_arn
  state_machine_arn       = module.workflow.state_machine_arn
  artifact_bucket_arn     = module.data_lake.buckets["artifact"].arn
}

locals {
  b = module.data_lake.buckets

  # Infrastructure-derived config-v1 fields (ConfigSchema.fields). Keys are config paths.
  infra_config = merge(
    {
      "application.environment"             = var.environment
      "application.region"                  = var.region
      "application.awsAccountId"            = local.account_id
      "storage.rawBucket"                   = local.b["raw"].name
      "storage.curatedBucket"               = local.b["curated"].name
      "storage.graphBucket"                 = local.b["graph"].name
      "storage.ragBucket"                   = local.b["rag"].name
      "storage.reportsBucket"               = local.b["reports"].name
      "storage.logsBucket"                  = local.b["logs"].name
      "neptune.endpoint"                    = module.neptune.endpoint
      "neptune.port"                        = tostring(module.neptune.port)
      "s3Vectors.vectorBucket"              = module.vectors.vector_bucket_name
      "s3Vectors.indexes.researchers"       = module.vectors.index_names["researcher-profile-v1"]
      "s3Vectors.indexes.communities"       = module.vectors.index_names["collaboration-community-v1"]
      "s3Vectors.indexes.abstracts"         = module.vectors.index_names["paper-abstract-v1"]
      "s3Vectors.indexes.paths"             = module.vectors.index_names["collaboration-path-v1"]
      "s3Vectors.indexes.topicInstitutions" = module.vectors.index_names["topic-institution-summary-v1"]
      "s3Vectors.dimension"                 = tostring(var.vector_dimension)
      "s3Vectors.distanceMetric"            = "cosine"
      "secrets.apiTokenSecretId"            = module.identity.secret_arns["api-token"]
      "secrets.modelEndpointSecretId"       = module.identity.secret_arns["anthropic"]
      # Item 30: operations limits from Terraform variables (ConfigSchema.scala:154, :159-161).
      "operations.maxConcurrentLlmCalls" = tostring(var.operations_max_concurrent_llm_calls)
      "operations.synchronousDeadlineMs" = tostring(var.operations_synchronous_deadline_ms)
      "operations.maxWorkflowRetries"    = tostring(var.operations_max_workflow_retries)
      "retrieval.contextTokenBudget"     = tostring(var.retrieval_context_token_budget)
    },
    { for k, v in module.dynamodb.config_table_names : "dynamoDb.${k}" => v }
  )

  # ConfigSchema.envName: SCHOLARCHAIN_ + each path segment in UPPER_SNAKE (an underscore before an
  # upper-case letter that follows a lower-case letter or digit), joined by "_".
  # The replacement is "${1}_${2}" (escaped as $${...} in HCL): in "$1_$2" the regexp engine reads
  # "$1_" as a group named "1_", which drops the letter, so rawBucket and ragBucket both became
  # RABUCKET (found by the offline mock-provider plan, scripts/test/test-terraform-offline.sh).
  config_env = {
    for path, value in merge(var.app_config, local.infra_config) :
    "SCHOLARCHAIN_${join("_", [for s in split(".", path) : upper(replace(s, "/([a-z0-9])([A-Z])/", "$${1}_$${2}"))])}" => value
  }
}

module "runtime" {
  source = "../../modules/runtime"

  name_prefix        = local.name_prefix
  account_id         = local.account_id
  partition          = local.partition
  region             = var.region
  cleanup_mode       = var.cleanup_mode
  log_retention_days = var.log_retention_days

  vpc_id               = module.network.vpc_id
  public_subnet_ids    = module.network.public_subnet_ids
  private_subnet_ids   = module.network.private_subnet_ids
  security_group_ids   = module.network.security_group_ids
  logs_bucket_name     = module.data_lake.logs_bucket_name_with_policy
  bucket_arns          = { for k, v in local.b : k => v.arn }
  table_arns           = module.dynamodb.table_arns
  vector_index_arns    = module.vectors.index_arns
  vector_bucket_arn    = module.vectors.vector_bucket_arn
  neptune_resource_arn = module.neptune.data_resource_arn
  secret_arns          = module.identity.secret_arns

  image_tag                      = var.image_tag
  service_cpu                    = var.service_cpu
  service_memory                 = var.service_memory
  api_min_tasks                  = var.api_min_tasks
  api_max_tasks                  = var.api_max_tasks
  api_requests_per_target        = var.api_requests_per_target
  api_scale_in_cooldown_seconds  = var.api_scale_in_cooldown_seconds
  api_scale_out_cooldown_seconds = var.api_scale_out_cooldown_seconds
  cloudfront_vpc_origin_enabled  = var.cloudfront_vpc_origin_enabled
  services_port                  = var.services_port
  services_probe_port            = var.services_probe_port
  cpu_architecture               = var.cpu_architecture
  config_env                     = local.config_env
  neptune_loader_role_arn        = module.neptune.loader_role_arn

  enable_bedrock_invoke         = var.enable_bedrock_invoke
  bedrock_model_ids             = var.bedrock_model_ids
  bedrock_inference_profile_ids = var.bedrock_inference_profile_ids
}

# P12-R3-04: one-off batch tasks run through a Standard state machine that stops each task at its
# server-side bound (scripts/run-batch-task.sh starts it; the deployment role only starts and
# reads executions).
module "batch_runner" {
  source = "../../modules/batch-runner"

  name_prefix        = local.name_prefix
  account_id         = local.account_id
  partition          = local.partition
  region             = var.region
  log_retention_days = var.log_retention_days
  cluster_arn        = module.runtime.ecs_cluster_arn
  cluster_name       = module.runtime.ecs_cluster_name
  passable_role_arns = module.runtime.batch_passable_role_arns
  max_task_seconds   = var.batch_max_task_minutes * 60
  tasks = { for k, arn in module.runtime.batch_task_definition_arns : k => {
    family              = module.runtime.batch_task_family_names[k]
    task_definition_arn = arn
    container_name      = k
    subnets             = module.network.public_subnet_ids
    security_groups     = [local.batch_security_groups[k]]
    assign_public_ip    = "ENABLED"
  } }
}

# Item 23: SQS embedding queue, DLQ and the embedding-worker service (same ECS cluster).
module "embedding_worker" {
  source = "../../modules/embedding-worker"

  name_prefix        = local.name_prefix
  account_id         = local.account_id
  partition          = local.partition
  region             = var.region
  log_retention_days = var.log_retention_days

  cluster_arn          = module.runtime.ecs_cluster_arn
  cluster_name         = module.runtime.ecs_cluster_name
  public_subnet_ids    = module.network.public_subnet_ids
  security_group_id    = module.network.security_group_ids["embedding_worker"]
  batch_repository_arn = module.runtime.batch_repository_arn
  worker_image         = var.embedding_worker_image != "" ? var.embedding_worker_image : "${module.runtime.batch_repository_url}:${var.image_tag}"
  worker_command       = var.embedding_worker_command
  cpu_architecture     = var.cpu_architecture
  worker_cpu           = var.embedding_worker_cpu
  worker_memory        = var.embedding_worker_memory
  config_env           = local.config_env

  voyage_secret_arn    = module.identity.secret_arns["voyage"]
  vector_index_arns    = values(module.vectors.index_arns)
  rag_bucket_arn       = local.b["rag"].arn
  curated_bucket_arn   = local.b["curated"].arn
  run_ledger_table_arn = module.dynamodb.table_arns["RunLedger"]
  bedrock_statement    = module.runtime.bedrock_statement

  max_workers                = var.max_workers
  visibility_timeout_seconds = var.embedding_visibility_timeout_seconds
  scale_out_backlog          = var.embedding_scale_out_backlog
  scale_in_minutes           = var.embedding_scale_in_minutes
  start_cooldown_seconds     = var.embedding_start_cooldown_seconds
  alerts_topic_arn           = module.foundation.alerts_topic_arn
}

module "workflow" {
  source = "../../modules/workflow"

  name_prefix        = local.name_prefix
  environment        = var.environment
  account_id         = local.account_id
  partition          = local.partition
  region             = var.region
  log_retention_days = var.log_retention_days
  required_tags      = local.required_tags

  private_subnet_ids = module.network.private_subnet_ids
  emr_security_group_ids = {
    primary        = module.network.security_group_ids["emr_primary"]
    core           = module.network.security_group_ids["emr_core"]
    service_access = module.network.security_group_ids["emr_service_access"]
  }
  artifact_bucket_name = local.b["artifact"].name
  artifact_bucket_arn  = local.b["artifact"].arn
  logs_bucket_name     = local.b["logs"].name
  logs_bucket_arn      = local.b["logs"].arn
  raw_bucket_arn       = local.b["raw"].arn
  curated_bucket_arn   = local.b["curated"].arn
  graph_bucket_arn     = local.b["graph"].arn

  emr_release                 = var.emr_release
  instance_type               = var.emr_instance_type
  core_nodes                  = var.emr_core_nodes
  spot_task_max_nodes         = var.emr_spot_task_max_nodes
  idle_timeout_seconds        = var.emr_idle_timeout_seconds
  provision_timeout_seconds   = var.emr_provision_timeout_seconds
  hadoop_step_timeout_seconds = var.emr_hadoop_step_timeout_seconds
  spark_step_timeout_seconds  = var.emr_spark_step_timeout_seconds
}

module "observability" {
  source = "../../modules/observability"

  name_prefix             = local.name_prefix
  region                  = var.region
  alerts_topic_arn        = module.foundation.alerts_topic_arn
  alb_arn_suffix          = module.runtime.alb_arn_suffix
  target_group_suffix     = module.runtime.target_group_arn_suffix
  ecs_cluster_name        = module.runtime.ecs_cluster_name
  ecs_service_name        = module.runtime.ecs_service_name
  neptune_cluster_id      = module.neptune.cluster_identifier
  table_names             = module.dynamodb.table_names
  state_machine_arn       = module.workflow.state_machine_arn
  services_log_group      = module.runtime.services_log_group_name
  cloudfront_dist_id      = module.runtime.cloudfront_distribution_id
  synchronous_deadline_s  = var.operations_synchronous_deadline_ms / 1000
  ecs_cluster_arn         = module.runtime.ecs_cluster_arn
  log_retention_days      = var.log_retention_days
  embedding_queue_name    = module.embedding_worker.queue_name
  embedding_dlq_name      = module.embedding_worker.dlq_name
  worker_service_name     = module.embedding_worker.service_name
  ecs_services_arn_prefix = module.runtime.ecs_services_arn_prefix
}
