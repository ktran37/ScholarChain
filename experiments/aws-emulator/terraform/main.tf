# Stage 1 emulator root (BONUS-EMU-WO-01 item 3): the SAME twelve modules as
# infra/terraform/envs/course/main.tf, by relative source, unchanged, wired the same way, with
# synthetic emulator-only values. Differences from the course root (each is recorded in README.md,
# "Stage 1 deviations from the course root"):
#   D1 no import blocks: the hand-made ScholarChainReadOnly role does not exist in the emulator, so
#      modules/foundation creates it there (its prevent_destroy does not matter: the emulator keeps
#      everything in memory and drops it when it stops)
#   D2 environment "emulator" (name prefix scholarchain-emulator), owner "emulator-rehearsal",
#      no budget e-mail (rail R4), synthetic image tag
#   D3 the CloudFront origin-facing prefix list is looked up by name, or replaced by a labelled
#      emulator-only stand-in (var.cloudfront_prefix_list_mode)
#   D4 embedding queue visibility timeout var.embedding_visibility_timeout_seconds (default 10 s;
#      course 300 s), and the worker command's --visibility-timeout-seconds follows it (the module
#      precondition requires them equal); maxReceiveCount 3 and the DLQ come from the module as is
# Everything else is the course value (course.tfvars, envs/course/variables.tf defaults).

locals {
  environment = "emulator"
  name_prefix = "scholarchain-${local.environment}"
  account_id  = data.aws_caller_identity.current.account_id
  partition   = data.aws_partition.current.partition
  region      = var.region

  # As envs/course/main.tf: an 8-hex suffix derived from the caller's account (here 000000000000).
  name_suffix = substr(sha256(local.account_id), 0, 8)

  batch_security_groups = {
    loader            = module.network.security_group_ids["batch_neptune"]
    embedding         = module.network.security_group_ids["batch_internet"]
    entity-resolution = module.network.security_group_ids["batch_internet"]
  }

  required_tags = {
    Project     = "ScholarChain"
    Environment = local.environment
    Owner       = "emulator-rehearsal"
    ExpiresOn   = "2026-12-30"
    Course      = "CS441"
    ManagedBy   = "terraform"
  }

  # Course values (course.tfvars; envs/course/variables.tf defaults where course.tfvars is silent).
  c = {
    cleanup_mode                        = true
    budget_limit_usd                    = 25
    budget_alert_thresholds_usd         = [10, 15, 20]
    activate_cost_allocation_tags       = false
    availability_zones                  = ["us-east-1a", "us-east-1b"]
    vpc_cidr                            = "10.40.0.0/16"
    cloudfront_vpc_origin_enabled       = true
    service_cpu                         = 256
    service_memory                      = 1024
    api_min_tasks                       = 1
    api_max_tasks                       = 3
    api_requests_per_target             = 60
    api_scale_in_cooldown_seconds       = 120
    api_scale_out_cooldown_seconds      = 60
    services_port                       = 8080
    services_probe_port                 = 8081
    cpu_architecture                    = "ARM64"
    max_workers                         = 1
    embedding_worker_cpu                = 256
    embedding_worker_memory             = 1024
    embedding_scale_out_backlog         = 100
    embedding_scale_in_minutes          = 5
    embedding_start_cooldown_seconds    = 300
    batch_max_task_minutes              = 120
    operations_max_concurrent_llm_calls = 4
    operations_synchronous_deadline_ms  = 15000
    operations_max_workflow_retries     = 2
    retrieval_context_token_budget      = 12000
    enable_management_trail             = false
    enable_bedrock_invoke               = false
    bedrock_model_ids                   = ["amazon.titan-embed-text-v2:0"]
    bedrock_inference_profile_ids       = []
    neptune_instance_class              = "db.t4g.medium"
    neptune_engine_version              = "1.4.8.1"
    neptune_parameter_group_family      = "neptune1.4"
    vector_dimension                    = 256
    emr_release                         = "emr-7.12.0"
    emr_instance_type                   = "m6g.xlarge"
    emr_core_nodes                      = 1
    emr_spot_task_max_nodes             = 0
    emr_idle_timeout_seconds            = 600
    emr_provision_timeout_seconds       = 840
    emr_hadoop_step_timeout_seconds     = 900
    emr_spark_step_timeout_seconds      = 840
    log_retention_days                  = 3
  }

  # The course app_config (course.tfvars), non-secret config-v1 values.
  app_config = {
    "neptune.queryTimeoutMs"                  = "5000"
    "entityResolution.policyVersion"          = "researcher-identity-policy/2"
    "entityResolution.acceptThreshold"        = "0.9"
    "entityResolution.rejectThreshold"        = "0.2"
    "entityResolution.llmBandMin"             = "0.4"
    "entityResolution.llmBandMax"             = "0.8"
    "entityResolution.maxEvidencePerDecision" = "64"
    "graph.policyVersion"                     = "coauthor-v1"
    "graph.windows"                           = "1960-1995,1996-2009,2010-2029"
    "bridge.algorithm"                        = "sampled-brandes/1"
    "bridge.sampleSize"                       = "64"
    "bridge.maxIterations"                    = "10"
    "bridge.randomSeed"                       = "42"
    "retrieval.graphLimit"                    = "100"
    "retrieval.vectorLimit"                   = "30"
    "retrieval.fusionPolicyVersion"           = "fusion-v1"
    "models.embeddingModel"                   = "voyage-4-lite"
    "models.synthesisModel"                   = "claude-haiku-5-5"
    "models.verificationModel"                = "claude-haiku-5-5"
  }
}

# D3: emulator-only STAND-IN for the AWS-managed CloudFront origin-facing prefix list. Its single
# entry is a documentation range (RFC 5737), not a CloudFront range.
resource "aws_ec2_managed_prefix_list" "cloudfront_standin" {
  count          = var.cloudfront_prefix_list_mode == "standin" ? 1 : 0
  name           = "${local.name_prefix}-cloudfront-origin-facing-STANDIN"
  address_family = "IPv4"
  max_entries    = 1

  entry {
    cidr        = "192.0.2.0/24"
    description = "emulator stand-in (RFC 5737 documentation range)"
  }
}

module "foundation" {
  source = "../../../infra/terraform/modules/foundation"

  name_prefix                   = local.name_prefix
  account_id                    = local.account_id
  partition                     = local.partition
  budget_limit_usd              = local.c.budget_limit_usd
  budget_alert_thresholds_usd   = local.c.budget_alert_thresholds_usd
  budget_alert_emails           = [] # rail R4: no e-mail address
  activate_cost_allocation_tags = local.c.activate_cost_allocation_tags
  cost_allocation_tag_keys      = keys(local.required_tags)
}

module "data_lake" {
  source = "../../../infra/terraform/modules/data-lake"

  name_prefix  = local.name_prefix
  name_suffix  = local.name_suffix
  account_id   = local.account_id
  partition    = local.partition
  region       = local.region
  cleanup_mode = local.c.cleanup_mode

  enable_management_trail = local.c.enable_management_trail
}

module "network" {
  source = "../../../infra/terraform/modules/network"

  name_prefix               = local.name_prefix
  vpc_cidr                  = local.c.vpc_cidr
  availability_zones        = local.c.availability_zones
  region                    = local.region
  cloudfront_prefix_list_id = var.cloudfront_prefix_list_mode == "standin" ? aws_ec2_managed_prefix_list.cloudfront_standin[0].id : null
  services_port             = local.c.services_port
  services_probe_port       = local.c.services_probe_port
  flow_log_bucket_arn       = module.data_lake.logs_bucket_arn_with_policy
}

module "dynamodb" {
  source = "../../../infra/terraform/modules/dynamodb"

  name_prefix  = local.name_prefix
  cleanup_mode = local.c.cleanup_mode
}

module "neptune" {
  source = "../../../infra/terraform/modules/neptune"

  name_prefix            = local.name_prefix
  private_subnet_ids     = module.network.private_subnet_ids
  security_group_id      = module.network.security_group_ids["neptune"]
  instance_class         = local.c.neptune_instance_class
  engine_version         = local.c.neptune_engine_version
  parameter_group_family = local.c.neptune_parameter_group_family
  query_timeout_ms       = 20000
  cleanup_mode           = local.c.cleanup_mode
  graph_bucket_arn       = module.data_lake.buckets["graph"].arn
  account_id             = local.account_id
  log_retention_days     = local.c.log_retention_days
}

module "vectors" {
  source = "../../../infra/terraform/modules/vectors"

  name_prefix = local.name_prefix
  name_suffix = local.name_suffix
  dimension   = local.c.vector_dimension
  partition   = local.partition
}

module "identity" {
  source = "../../../infra/terraform/modules/identity"

  name_prefix  = local.name_prefix
  account_id   = local.account_id
  partition    = local.partition
  region       = local.region
  cleanup_mode = local.c.cleanup_mode

  services_repository_arn = module.runtime.services_repository_arn
  batch_repository_arn    = module.runtime.batch_repository_arn
  ecs_cluster_arn         = module.runtime.ecs_cluster_arn
  api_service_arn         = module.runtime.ecs_service_arn
  batch_state_machine_arn = module.batch_runner.state_machine_arn
  state_machine_arn       = module.workflow.state_machine_arn
  artifact_bucket_arn     = module.data_lake.buckets["artifact"].arn
}

locals {
  b = module.data_lake.buckets

  # Same field set as envs/course/main.tf infra_config.
  infra_config = merge(
    {
      "application.environment"             = local.environment
      "application.region"                  = local.region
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
      "s3Vectors.dimension"                 = tostring(local.c.vector_dimension)
      "s3Vectors.distanceMetric"            = "cosine"
      "operations.maxConcurrentLlmCalls"    = tostring(local.c.operations_max_concurrent_llm_calls)
      "operations.synchronousDeadlineMs"    = tostring(local.c.operations_synchronous_deadline_ms)
      "operations.maxWorkflowRetries"       = tostring(local.c.operations_max_workflow_retries)
      "retrieval.contextTokenBudget"        = tostring(local.c.retrieval_context_token_budget)
    },
    { for k, v in module.dynamodb.config_table_names : "dynamoDb.${k}" => v }
  )

  # Same transformation as envs/course/main.tf config_env (ConfigSchema.envName).
  config_env = {
    for path, value in merge(local.app_config, local.infra_config) :
    "SCHOLARCHAIN_${join("_", [for s in split(".", path) : upper(replace(s, "/([a-z0-9])([A-Z])/", "$${1}_$${2}"))])}" => value
  }
}

module "runtime" {
  source = "../../../infra/terraform/modules/runtime"

  name_prefix        = local.name_prefix
  account_id         = local.account_id
  partition          = local.partition
  region             = local.region
  cleanup_mode       = local.c.cleanup_mode
  log_retention_days = local.c.log_retention_days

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
  service_cpu                    = local.c.service_cpu
  service_memory                 = local.c.service_memory
  api_min_tasks                  = local.c.api_min_tasks
  api_max_tasks                  = local.c.api_max_tasks
  api_requests_per_target        = local.c.api_requests_per_target
  api_scale_in_cooldown_seconds  = local.c.api_scale_in_cooldown_seconds
  api_scale_out_cooldown_seconds = local.c.api_scale_out_cooldown_seconds
  cloudfront_vpc_origin_enabled  = local.c.cloudfront_vpc_origin_enabled
  services_port                  = local.c.services_port
  services_probe_port            = local.c.services_probe_port
  cpu_architecture               = local.c.cpu_architecture
  config_env                     = local.config_env
  neptune_loader_role_arn        = module.neptune.loader_role_arn

  enable_bedrock_invoke         = local.c.enable_bedrock_invoke
  bedrock_model_ids             = local.c.bedrock_model_ids
  bedrock_inference_profile_ids = local.c.bedrock_inference_profile_ids
}

module "batch_runner" {
  source = "../../../infra/terraform/modules/batch-runner"

  name_prefix        = local.name_prefix
  account_id         = local.account_id
  partition          = local.partition
  region             = local.region
  log_retention_days = local.c.log_retention_days
  cluster_arn        = module.runtime.ecs_cluster_arn
  cluster_name       = module.runtime.ecs_cluster_name
  passable_role_arns = module.runtime.batch_passable_role_arns
  max_task_seconds   = local.c.batch_max_task_minutes * 60
  tasks = { for k, arn in module.runtime.batch_task_definition_arns : k => {
    family              = module.runtime.batch_task_family_names[k]
    task_definition_arn = arn
    container_name      = k
    subnets             = module.network.public_subnet_ids
    security_groups     = [local.batch_security_groups[k]]
    assign_public_ip    = "ENABLED"
  } }
}

# The course worker command (envs/course/main.tf local.embedding_worker_command) with the
# visibility timeout of D4. No worker image exists in the emulator, so no worker runs.
locals {
  embedding_worker_command = [
    "embedding",
    "--max-receives", "500",
    "--max-messages", "2000",
    "--wait-seconds", "20",
    "--visibility-timeout-seconds", tostring(var.embedding_visibility_timeout_seconds),
    "--max-seconds", "3600",
  ]
}

module "embedding_worker" {
  source = "../../../infra/terraform/modules/embedding-worker"

  name_prefix        = local.name_prefix
  account_id         = local.account_id
  partition          = local.partition
  region             = local.region
  log_retention_days = local.c.log_retention_days

  cluster_arn          = module.runtime.ecs_cluster_arn
  cluster_name         = module.runtime.ecs_cluster_name
  public_subnet_ids    = module.network.public_subnet_ids
  security_group_id    = module.network.security_group_ids["embedding_worker"]
  batch_repository_arn = module.runtime.batch_repository_arn
  worker_image         = "${module.runtime.batch_repository_url}:${var.image_tag}"
  worker_command       = local.embedding_worker_command
  cpu_architecture     = local.c.cpu_architecture
  worker_cpu           = local.c.embedding_worker_cpu
  worker_memory        = local.c.embedding_worker_memory
  config_env           = local.config_env

  model_env            = module.runtime.task_model_env["embedding"]
  vector_index_arns    = values(module.vectors.index_arns)
  rag_bucket_arn       = local.b["rag"].arn
  curated_bucket_arn   = local.b["curated"].arn
  run_ledger_table_arn = module.dynamodb.table_arns["RunLedger"]
  bedrock_statement    = module.runtime.bedrock_statement

  max_workers                = local.c.max_workers
  visibility_timeout_seconds = var.embedding_visibility_timeout_seconds
  scale_out_backlog          = local.c.embedding_scale_out_backlog
  scale_in_minutes           = local.c.embedding_scale_in_minutes
  start_cooldown_seconds     = local.c.embedding_start_cooldown_seconds
  alerts_topic_arn           = module.foundation.alerts_topic_arn
}

module "workflow" {
  source = "../../../infra/terraform/modules/workflow"

  name_prefix        = local.name_prefix
  environment        = local.environment
  account_id         = local.account_id
  partition          = local.partition
  region             = local.region
  log_retention_days = local.c.log_retention_days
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

  emr_release                 = local.c.emr_release
  instance_type               = local.c.emr_instance_type
  core_nodes                  = local.c.emr_core_nodes
  spot_task_max_nodes         = local.c.emr_spot_task_max_nodes
  idle_timeout_seconds        = local.c.emr_idle_timeout_seconds
  provision_timeout_seconds   = local.c.emr_provision_timeout_seconds
  hadoop_step_timeout_seconds = local.c.emr_hadoop_step_timeout_seconds
  spark_step_timeout_seconds  = local.c.emr_spark_step_timeout_seconds
}

module "observability" {
  source = "../../../infra/terraform/modules/observability"

  name_prefix             = local.name_prefix
  region                  = local.region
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
  synchronous_deadline_s  = local.c.operations_synchronous_deadline_ms / 1000
  ecs_cluster_arn         = module.runtime.ecs_cluster_arn
  log_retention_days      = local.c.log_retention_days
  embedding_queue_name    = module.embedding_worker.queue_name
  embedding_dlq_name      = module.embedding_worker.dlq_name
  worker_service_name     = module.embedding_worker.service_name
  ecs_services_arn_prefix = module.runtime.ecs_services_arn_prefix

  model_call_log_groups  = concat(values(module.runtime.log_group_names), [module.embedding_worker.log_group_name])
  vector_call_log_groups = [module.runtime.log_group_names["services"], module.runtime.log_group_names["loader"], module.embedding_worker.log_group_name]
}
