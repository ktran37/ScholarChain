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
variable "cloudfront_vpc_origin_enabled" { type = bool }
variable "services_port" { type = number }
variable "services_probe_port" { type = number }
variable "cpu_architecture" { type = string }
variable "config_env" { type = map(string) }
variable "neptune_loader_role_arn" { type = string }
variable "enable_bedrock_invoke" { type = bool }
variable "bedrock_model_ids" { type = list(string) }
variable "bedrock_inference_profile_ids" { type = list(string) }

# ------------------------------------------------------------------ ECR (immutable Git-SHA tags)
locals {
  repositories = {
    services = "${var.name_prefix}/services" # docker/services/Dockerfile (build-engineer)
    batch    = "${var.name_prefix}/batch"    # loader, embedding and entity-resolution jobs (image not built yet)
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

  s3_put = {
    runtime = []
    loader = [
      "${local.b["graph"]}/graph/neptune-load/*",
      "${local.b["curated"]}/curated/embeddings/*",
      "${local.b["reports"]}/reports/load-rejections/*",
      "${local.b["reports"]}/reports/load-reports/*",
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
        { Sid = "ReadDynamoDb", Effect = "Allow", Action = local.ddb_read, Resource = values(local.t) },
        { Sid = "WriteQueryRuntimeTables", Effect = "Allow", Action = local.ddb_write, Resource = [for n in local.runtime_write_tables : local.t[n]] },
        { Sid = "QueryVectors", Effect = "Allow", Action = ["s3vectors:QueryVectors", "s3vectors:GetVectors"], Resource = local.index_arns },
        # Decision 18: neptune-db read actions only (no neptune-db:connect, the pre-1.2.0.0
        # all-actions grant; https://docs.aws.amazon.com/neptune/latest/userguide/iam-dp-actions.html).
        { Sid = "ReadGraph", Effect = "Allow", Action = ["neptune-db:ReadDataViaQuery", "neptune-db:GetQueryStatus", "neptune-db:GetEngineStatus"], Resource = var.neptune_resource_arn },
        { Sid = "ReadRuntimeSecrets", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = [var.secret_arns["api-token"], var.secret_arns["anthropic"], var.secret_arns["voyage"]] },
      ],
      local.bedrock_statement
    )
    loader = [
      { Sid = "LoadTables", Effect = "Allow", Action = concat(local.ddb_read, local.ddb_write, ["dynamodb:BatchWriteItem"]), Resource = [for n in local.loader_tables : local.t[n]] },
      { Sid = "LoadVectors", Effect = "Allow", Action = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:ListVectors", "s3vectors:QueryVectors"], Resource = local.index_arns },
      { Sid = "LoadGraph", Effect = "Allow", Action = ["neptune-db:StartLoaderJob", "neptune-db:GetLoaderJobStatus", "neptune-db:ListLoaderJobs", "neptune-db:CancelLoaderJob", "neptune-db:ReadDataViaQuery", "neptune-db:WriteDataViaQuery", "neptune-db:GetEngineStatus"], Resource = var.neptune_resource_arn },
      { Sid = "ReadEmbeddingSecret", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = [var.secret_arns["voyage"]] },
    ]
    embedding = concat(
      [
        { Sid = "VectorBatchLedger", Effect = "Allow", Action = concat(local.ddb_read, local.ddb_write), Resource = [local.t["RunLedger"]] },
        { Sid = "WriteVectors", Effect = "Allow", Action = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:ListVectors"], Resource = local.index_arns },
        { Sid = "ReadEmbeddingSecret", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = [var.secret_arns["voyage"]] },
      ],
      local.bedrock_statement
    )
    entity-resolution = concat(
      [
        # Decision 17: read on the Anthropic secret only.
        { Sid = "ReadAdjudicationSecret", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = [var.secret_arns["anthropic"]] },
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

  services_env = merge(local.common_env, {
    SCHOLARCHAIN_SERVICES_PORT       = tostring(var.services_port)
    SCHOLARCHAIN_SERVICES_PROBE_PORT = tostring(var.services_probe_port)
    JAVA_TOOL_OPTIONS                = "-Djava.io.tmpdir=/tmp"
  })

  # One-off jobs: the model secret of each job is its provider (config-v1 has one model secret
  # field, secrets.modelEndpointSecretId; a second field is a domain-engineer follow-up).
  batch_env = {
    loader = merge(local.common_env, {
      SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN          = var.neptune_loader_role_arn
      SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID = var.secret_arns["voyage"]
    })
    embedding = merge(local.common_env, {
      SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID = var.secret_arns["voyage"]
    })
    entity-resolution = merge(local.common_env, {
      SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID = var.secret_arns["anthropic"]
    })
  }

  batch_sizes = {
    loader            = { cpu = 512, memory = 2048 }
    embedding         = { cpu = 256, memory = 1024 }
    entity-resolution = { cpu = 512, memory = 2048 }
  }

  container_defaults = {
    essential              = true
    readonlyRootFilesystem = true
    user                   = "10001:10001"
    mountPoints            = [{ sourceVolume = "tmp", containerPath = "/tmp", readOnly = false }]
  }
}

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

  # The job entry point is given at run time (containerOverrides.command); no job main class exists
  # yet in modules/storage, modules/rag or modules/entity-resolution packaging for the batch image.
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
output "alb_arn_suffix" { value = aws_lb.this.arn_suffix }
output "alb_dns_name" { value = aws_lb.this.dns_name }
output "target_group_arn_suffix" { value = aws_lb_target_group.services.arn_suffix }
output "cloudfront_domain_name" { value = aws_cloudfront_distribution.this.domain_name }
output "cloudfront_distribution_id" { value = aws_cloudfront_distribution.this.id }
output "services_task_definition_arn" { value = aws_ecs_task_definition.services.arn }
