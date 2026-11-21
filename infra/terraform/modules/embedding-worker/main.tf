# Embedding backlog (second correction, item 23; README module 11; Phase 15 Experiments C and F).
#
#   job submitter --SendMessage--> SQS standard queue "embedding-jobs" (SQS-managed SSE)
#        --(3 failed receives)--> dead-letter queue "embedding-jobs-dlq"
#   embedding-worker ECS Fargate service (same cluster, public subnet, 443 egress only) polls the
#   queue: ReceiveMessage, DeleteMessage, ChangeMessageVisibility.
#
# The worker program is the `embedding` family of the batch image's fixed dispatcher
# (org.scholarchain.services.batch.BatchMain, P13B-B5/B6): the image defaults to the batch
# repository at image_tag, and the command is [embedding, <args>...] (worker_command; the P13B-B6
# arguments --max-receives, --max-messages, --wait-seconds, --visibility-timeout-seconds and
# --max-seconds; the course root sets a bounded default, P13B-B7-FOLLOW-02). The service starts at
# desired count 0, so nothing runs until messages arrive. Step scaling on the queue depth (no
# backlog-per-task ratio, which is undefined while the running count is 0); nothing lowers
# capacity while a message is visible or in flight (P12-R2-02):
#   messages visible and no live worker                       -> +1 worker (0 -> 1; 300 s cooldown)
#   ApproximateNumberOfMessagesVisible >= scale_out_backlog   -> max_workers (the course root sets
#                                                                1, P13B-R6-01: one worker task)
#   visible + in flight = 0 for scale_in_minutes              -> 0 workers
# The worker program needs no ECS task scale-in protection for this, because scale-in happens only
# when no message is in flight.
# The REST query-job queue stays in-process (Phase 10 D3). No other SQS queue exists.

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "account_id" { type = string }
variable "partition" { type = string }
variable "region" { type = string }
variable "log_retention_days" { type = number }
variable "cluster_arn" { type = string }
variable "cluster_name" { type = string }
variable "public_subnet_ids" { type = list(string) }
variable "security_group_id" { type = string }
variable "batch_repository_arn" { type = string }
variable "worker_image" { type = string }
# Empty (the image has no CMD, so BatchMain exits with its usage), or the dispatcher command
# [embedding, <args>...] (P13B-R1-06: the first argument is the family).
variable "worker_command" {
  type = list(string)
  validation {
    condition     = length(var.worker_command) == 0 || try(var.worker_command[0] == "embedding", false)
    error_message = "worker_command must be empty or start with the BatchMain family \"embedding\"."
  }
}
variable "cpu_architecture" { type = string }
variable "worker_cpu" { type = number }
variable "worker_memory" { type = number }
# The common config environment; the same rules as modules/runtime (P13B-R2-01): no secret key
# ID, provider switch, queue URL, endpoint override, *_BASE_URL or localhost URL in it.
variable "config_env" {
  type = map(string)
  validation {
    condition = length([for k in keys(var.config_env) : k
    if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|AWS_ENDPOINTS_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)|_BASE_URL$", k))]) == 0
    error_message = "config_env must not set SCHOLARCHAIN_SECRETS_*, SCHOLARCHAIN_QUEUES_*, SCHOLARCHAIN_AWS_ENDPOINTS_*, the model provider switches or any *_BASE_URL (P13B-R2-01)."
  }
  validation {
    condition     = length([for v in values(var.config_env) : v if can(regex("(?i)^[a-z][a-z0-9+.-]*://(localhost|127\\.0\\.0\\.1)([:/]|$)", v))]) == 0
    error_message = "config_env must not hold a localhost URL (P13B-R2-01 item 7)."
  }
  # P13B-R3-05: as in modules/runtime (AWS SDK endpoint overrides; JVM options that can carry
  # -Daws.* properties). The worker module sets no JVM option of its own.
  validation {
    condition     = length([for k in keys(var.config_env) : k if can(regex("(?i)^AWS_ENDPOINT_URL($|_)|^(JAVA_TOOL_OPTIONS|JAVA_OPTS|JDK_JAVA_OPTIONS)$", k))]) == 0
    error_message = "config_env must not set AWS_ENDPOINT_URL or AWS_ENDPOINT_URL_<SERVICE> (AWS SDK endpoint overrides), JAVA_TOOL_OPTIONS, JAVA_OPTS or JDK_JAVA_OPTIONS (JVM options can carry -Daws.* properties) (P13B-R3-05)."
  }
}
# P13B-R3-06: the worker's provider switches and Secrets Manager key IDs, the "embedding" entry of
# modules/runtime task_model_env (built from its role_secrets map). Both the worker's environment and
# its GetSecretValue grant (ReadEmbeddingSecret) are built from this one map, so the worker never
# carries a key ID its role cannot read, nor reads a secret whose ID it does not carry. Values are
# Secrets Manager ARNs (references), never secret values.
variable "model_env" {
  type = map(string)
  validation {
    condition     = alltrue([for k in keys(var.model_env) : can(regex("^SCHOLARCHAIN_(SECRETS_[A-Z0-9_]+_SECRET_ID|MODELS_(LLM|EMBEDDING)_PROVIDER)$", k))])
    error_message = "model_env may hold only SCHOLARCHAIN_SECRETS_*_SECRET_ID key IDs and the SCHOLARCHAIN_MODELS_LLM_PROVIDER / SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER switches (P13B-R3-06)."
  }
  validation {
    condition     = !contains(keys(var.model_env), "SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID")
    error_message = "model_env must not set secrets.modelEndpointSecretId (no alias and no fallback, P13B-B3)."
  }
  # The value shape is not checked here: the values are modules/identity ARNs, and the mock provider
  # of the offline tests computes non-ARN strings for them.
  validation {
    condition     = length([for k in keys(var.model_env) : k if endswith(k, "_SECRET_ID")]) > 0 && alltrue([for v in values(var.model_env) : trimspace(v) != ""])
    error_message = "model_env must hold at least one key ID, and no empty value (P13B-R3-06)."
  }
}
variable "vector_index_arns" { type = list(string) }
variable "rag_bucket_arn" { type = string }
variable "curated_bucket_arn" { type = string }
variable "run_ledger_table_arn" { type = string }
variable "max_workers" { type = number }
variable "visibility_timeout_seconds" { type = number }
variable "scale_out_backlog" { type = number }
variable "scale_in_minutes" { type = number }
# P12-R3-02: the start policy's scale-out cooldown. See "step scaling (item 23)" below.
variable "start_cooldown_seconds" {
  type    = number
  default = 300
  validation {
    condition     = var.start_cooldown_seconds == floor(var.start_cooldown_seconds) && var.start_cooldown_seconds >= 300 && var.start_cooldown_seconds <= 3600
    error_message = "start_cooldown_seconds must be a whole number 300..3600."
  }
}
# Assumed upper bound, in seconds, from the start policy's +1 until its alarm sees the new worker
# (Fargate provisioning, image pull and container start, about 120 s for this image size; plus the
# 60-second LiveTaskCount period; plus the alarm's 60-second evaluation). Phase 15 Experiment C
# measures the real start time; if it is longer, raise start_cooldown_seconds.
variable "worker_live_delay_bound_seconds" {
  type    = number
  default = 240
  validation {
    condition     = var.worker_live_delay_bound_seconds >= 120
    error_message = "worker_live_delay_bound_seconds must be at least 120."
  }
}
variable "alerts_topic_arn" { type = string }
# The one human role that may assume the submitter role (P15-WO-24): the human's admin role,
# arn:aws:iam::<account>:role/managed/AccountFullAccessRole (P15-WO-24a: the role has the IAM path
# /managed/, read by the human with aws iam get-role). Path and name together form the exact ARN.
variable "submitter_human_role_name" {
  type    = string
  default = "AccountFullAccessRole"
  validation {
    condition     = can(regex("^[A-Za-z0-9+=,.@_-]{1,64}$", var.submitter_human_role_name))
    error_message = "submitter_human_role_name must be one IAM role name (no slash, no wildcard)."
  }
}
variable "submitter_human_role_path" {
  type    = string
  default = "/managed/"
  validation {
    condition     = can(regex("^/([A-Za-z0-9+=,.@_-]+/)*$", var.submitter_human_role_path))
    error_message = "submitter_human_role_path must be an IAM path: \"/\" or \"/<segment>/.../\" (no wildcard)."
  }
}
variable "bedrock_statement" { type = list(any) }

locals {
  queue_name = "${var.name_prefix}-embedding-jobs"
  trust = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Action    = "sts:AssumeRole"
      Condition = { StringEquals = { "aws:SourceAccount" = var.account_id } }
    }]
  })
  consume_actions = ["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility"]
  # P13B-R3-06: the secrets the worker role reads are exactly the key IDs in its environment.
  worker_secret_arns = sort(distinct([for k, v in var.model_env : v if endswith(k, "_SECRET_ID")]))
}

# ------------------------------------------------------------------ queues
# The DLQ keeps messages 14 days, longer than the 4-day source queue: a standard queue keeps a
# message's original enqueue time when it moves to the DLQ, so a shorter or equal DLQ retention
# could expire it on arrival.
resource "aws_sqs_queue" "dlq" {
  name                      = "${local.queue_name}-dlq"
  sqs_managed_sse_enabled   = true
  message_retention_seconds = 1209600
}

resource "aws_sqs_queue" "jobs" {
  name                       = local.queue_name
  sqs_managed_sse_enabled    = true
  message_retention_seconds  = 345600 # 4 days (item 23)
  visibility_timeout_seconds = var.visibility_timeout_seconds
  receive_wait_time_seconds  = 20 # long polling: fewer empty receives (each is a billed request)
  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.dlq.arn
    maxReceiveCount     = 3
  })
}

resource "aws_sqs_queue_redrive_allow_policy" "dlq" {
  queue_url = aws_sqs_queue.dlq.id
  redrive_allow_policy = jsonencode({
    redrivePermission = "byQueue"
    sourceQueueArns   = [aws_sqs_queue.jobs.arn]
  })
}

# Queue policies (jsonencode, so the offline tests check the real statements; P12-R2-05).
#   Both queues: TLS only.
#   Job queue: SendMessage denied to every principal except the submitter role; the consume
#     actions denied to every principal except the worker role. The split holds even for broader
#     identities in the account.
#   DLQ: the consume actions denied to every principal except the worker role (Experiment F reads
#     the DLQ with it). SendMessage is NOT denied on the DLQ: SQS itself moves messages there on
#     redrive, and the docs do not say that path is exempt from a resource-policy deny, so a deny
#     could silently drop failed jobs. No IAM policy grants SendMessage on the DLQ (the submitter
#     may send to the job queue only), so the DLQ send side is IAM-only.
locals {
  deny_insecure = { Sid = "DenyInsecureTransport", Effect = "Deny", Principal = "*", Action = "sqs:*", Condition = { Bool = { "aws:SecureTransport" = "false" } } }
}

resource "aws_sqs_queue_policy" "jobs" {
  queue_url = aws_sqs_queue.jobs.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      merge(local.deny_insecure, { Resource = aws_sqs_queue.jobs.arn }),
      {
        Sid       = "SendOnlyBySubmitter"
        Effect    = "Deny"
        Principal = "*"
        Action    = "sqs:SendMessage"
        Resource  = aws_sqs_queue.jobs.arn
        Condition = { ArnNotEquals = { "aws:PrincipalArn" = aws_iam_role.submitter.arn } }
      },
      {
        Sid       = "ConsumeOnlyByWorker"
        Effect    = "Deny"
        Principal = "*"
        Action    = local.consume_actions
        Resource  = aws_sqs_queue.jobs.arn
        Condition = { ArnNotEquals = { "aws:PrincipalArn" = aws_iam_role.worker.arn } }
      },
    ]
  })
}

resource "aws_sqs_queue_policy" "dlq" {
  queue_url = aws_sqs_queue.dlq.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      merge(local.deny_insecure, { Resource = aws_sqs_queue.dlq.arn }),
      {
        Sid       = "ConsumeOnlyByWorker"
        Effect    = "Deny"
        Principal = "*"
        Action    = local.consume_actions
        Resource  = aws_sqs_queue.dlq.arn
        Condition = { ArnNotEquals = { "aws:PrincipalArn" = aws_iam_role.worker.arn } }
      },
    ]
  })
}

# ------------------------------------------------------------------ IAM
# Job submitter: SendMessage on the job queue, nothing else. Assumable by a future submitter task
# (ecs-tasks) and by the human's admin role, named exactly (Phase 15 Experiments C and F fill the
# backlog). P15-WO-24 (security change approved by the human, 2026-11-21): the former statement
# trusted the account root with aws:MultiFactorAuthPresent = true, but the human signs in with
# `aws login` (AWS Builder ID), whose sessions never carry that key, so every AssumeRole was
# AccessDenied. The trust now names one role ARN and has no MFA condition; the account root, and
# with it every other principal of the account, can no longer assume the submitter.
resource "aws_iam_role" "submitter" {
  name = "${var.name_prefix}-embedding-job-submitter"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect    = "Allow"
        Principal = { Service = "ecs-tasks.amazonaws.com" }
        Action    = "sts:AssumeRole"
        Condition = { StringEquals = { "aws:SourceAccount" = var.account_id } }
      },
      {
        Sid       = "HumanAdminRole"
        Effect    = "Allow"
        Principal = { AWS = "arn:${var.partition}:iam::${var.account_id}:role${var.submitter_human_role_path}${var.submitter_human_role_name}" }
        Action    = "sts:AssumeRole"
      },
    ]
  })
  max_session_duration = 3600
}

resource "aws_iam_role_policy" "submitter" {
  name = "send-embedding-jobs"
  role = aws_iam_role.submitter.id
  policy = jsonencode({
    Version   = "2012-10-17"
    Statement = [{ Sid = "SendEmbeddingJobs", Effect = "Allow", Action = "sqs:SendMessage", Resource = aws_sqs_queue.jobs.arn }]
  })
}

# Worker task role: consume both queues (the DLQ too, for Experiment F inspection and redrive
# tests), plus what one embedding batch needs, like the one-off embedding task (modules/runtime):
# the run ledger, S3 Vectors writes, the Voyage secret, and reads of the summary text and the
# embedding cache. It does not write curated/embeddings/: the curated bucket policy keeps the
# loader role as the only cache writer (decision 7).
resource "aws_iam_role" "worker" {
  name               = "${var.name_prefix}-embedding-worker-task"
  assume_role_policy = local.trust
}

resource "aws_iam_role_policy" "worker" {
  name = "embedding-worker-least-privilege"
  role = aws_iam_role.worker.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat([
      { Sid = "ConsumeEmbeddingJobs", Effect = "Allow", Action = local.consume_actions, Resource = [aws_sqs_queue.jobs.arn, aws_sqs_queue.dlq.arn] },
      {
        Sid      = "VectorBatchLedger"
        Effect   = "Allow"
        Action   = ["dynamodb:GetItem", "dynamodb:BatchGetItem", "dynamodb:Query", "dynamodb:DescribeTable", "dynamodb:PutItem", "dynamodb:UpdateItem", "dynamodb:ConditionCheckItem"]
        Resource = [var.run_ledger_table_arn]
      },
      { Sid = "WriteVectors", Effect = "Allow", Action = ["s3vectors:PutVectors", "s3vectors:GetVectors", "s3vectors:ListVectors"], Resource = var.vector_index_arns },
      { Sid = "ReadEmbeddingSecret", Effect = "Allow", Action = "secretsmanager:GetSecretValue", Resource = local.worker_secret_arns },
      { Sid = "GetObjects", Effect = "Allow", Action = "s3:GetObject", Resource = ["${var.rag_bucket_arn}/semantic-context/*", "${var.curated_bucket_arn}/curated/embeddings/*"] },
      {
        Sid       = "ListSummaryText"
        Effect    = "Allow"
        Action    = "s3:ListBucket"
        Resource  = var.rag_bucket_arn
        Condition = { StringLike = { "s3:prefix" = ["semantic-context/*"] } }
      },
      {
        Sid       = "ListEmbeddingCache"
        Effect    = "Allow"
        Action    = "s3:ListBucket"
        Resource  = var.curated_bucket_arn
        Condition = { StringLike = { "s3:prefix" = ["curated/embeddings/*"] } }
      },
    ], var.bedrock_statement)
  })
}

# A separate execution role: pulls only from the batch repository and writes only this log group.
resource "aws_iam_role" "execution" {
  name               = "${var.name_prefix}-embedding-worker-execution"
  assume_role_policy = local.trust
}

resource "aws_iam_role_policy" "execution" {
  name = "pull-image-write-logs"
  role = aws_iam_role.execution.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      { Sid = "EcrAuth", Effect = "Allow", Action = "ecr:GetAuthorizationToken", Resource = "*" },
      { Sid = "PullWorkerImage", Effect = "Allow", Action = ["ecr:BatchGetImage", "ecr:GetDownloadUrlForLayer", "ecr:BatchCheckLayerAvailability"], Resource = var.batch_repository_arn },
      { Sid = "WriteWorkerLogs", Effect = "Allow", Action = ["logs:CreateLogStream", "logs:PutLogEvents"], Resource = "${aws_cloudwatch_log_group.worker.arn}:*" },
    ]
  })
}

# ------------------------------------------------------------------ task definition and service
# AWS-managed encryption (default) for log groups (override O6); 3-day retention (decision 11).
#trivy:ignore:AVD-AWS-0017
resource "aws_cloudwatch_log_group" "worker" {
  name              = "/${var.name_prefix}/embedding-worker"
  retention_in_days = var.log_retention_days
}

locals {
  # P13B-R2-01 (config-v1 fields of P13B-B3). The queue URLs are config-v1 queues.embeddingQueueUrl
  # and queues.embeddingDlqUrl (SCHOLARCHAIN_QUEUES_*; the old EMBEDDING_QUEUE_URL and
  # EMBEDDING_DLQ_URL are no longer read). The worker is the only ECS task that gets them: it
  # consumes the job queue and reads the DLQ; the only producer is the submitter role (the job
  # queue policy denies SendMessage to every other principal). The model provider switches and the
  # key IDs are var.model_env (P13B-R3-06: modules/runtime task_model_env["embedding"], from its
  # role_secrets map; for the course root models.embeddingProvider = voyage and
  # secrets.voyageApiKeySecretId), the same map the ReadEmbeddingSecret grant below is built from. No
  # secrets.modelEndpointSecretId (no alias and no fallback, P13B-B3; refused in model_env).
  worker_env = merge(var.config_env, var.model_env, {
    SCHOLARCHAIN_SERVICES_MODE              = "deployed"
    SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL = aws_sqs_queue.jobs.id
    SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL   = aws_sqs_queue.dlq.id
  })
}

# AVD-AWS-0036 (aws-ecs-no-plaintext-secrets) flags environment variable NAMES that contain
# SECRET, such as SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID (and, in modules/runtime,
# SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID and SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID).
# Each value is a Secrets Manager ARN (a reference; config-v1 secrets.*SecretId, ConfigSchema.scala),
# never a secret value; the task reads the value at run time with its role.
#trivy:ignore:AVD-AWS-0036
resource "aws_ecs_task_definition" "worker" {
  family                   = "${var.name_prefix}-embedding-worker"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = tostring(var.worker_cpu)
  memory                   = tostring(var.worker_memory)
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.worker.arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = var.cpu_architecture
  }

  volume {
    name = "tmp"
  }

  container_definitions = jsonencode([merge(
    {
      name                   = "embedding-worker"
      image                  = var.worker_image
      essential              = true
      readonlyRootFilesystem = true
      user                   = "10001:10001"
      mountPoints            = [{ sourceVolume = "tmp", containerPath = "/tmp", readOnly = false }]
      environment            = [for k in sort(keys(local.worker_env)) : { name = k, value = local.worker_env[k] }]
      stopTimeout            = 30
      logConfiguration = {
        logDriver = "awslogs"
        options = {
          awslogs-group         = aws_cloudwatch_log_group.worker.name
          awslogs-region        = var.region
          awslogs-stream-prefix = "embedding-worker"
        }
      }
    },
    length(var.worker_command) == 0 ? {} : { command = var.worker_command }
  )])

  lifecycle {
    # P13B-B7-FOLLOW-02: a --visibility-timeout-seconds in the command (the per-receive value the
    # worker passes to ReceiveMessage) equals the queue's own visibility timeout.
    precondition {
      condition     = !contains(var.worker_command, "--visibility-timeout-seconds") || try(var.worker_command[index(var.worker_command, "--visibility-timeout-seconds") + 1] == tostring(var.visibility_timeout_seconds), false)
      error_message = "worker_command --visibility-timeout-seconds must equal visibility_timeout_seconds (the queue's visibility timeout)."
    }
  }
}

resource "aws_ecs_service" "worker" {
  name                               = "embedding-worker"
  cluster                            = var.cluster_arn
  task_definition                    = aws_ecs_task_definition.worker.arn
  desired_count                      = 0 # item 23: starts at 0; step scaling sets it from the queue depth
  deployment_minimum_healthy_percent = 0
  deployment_maximum_percent         = 100
  enable_execute_command             = false
  propagate_tags                     = "SERVICE"

  capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
  }

  network_configuration {
    subnets          = var.public_subnet_ids
    security_groups  = [var.security_group_id]
    assign_public_ip = true # no NAT gateway (override O1)
  }

  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  lifecycle {
    ignore_changes = [desired_count]
  }

  depends_on = [aws_iam_role_policy.worker, aws_iam_role_policy.execution]
}

# ------------------------------------------------------------------ step scaling (item 23)
resource "aws_appautoscaling_target" "worker" {
  service_namespace  = "ecs"
  resource_id        = "service/${var.cluster_name}/${aws_ecs_service.worker.name}"
  scalable_dimension = "ecs:service:DesiredCount"
  min_capacity       = 0
  max_capacity       = var.max_workers
}

# P12-R2-02: no policy that fires while the queue holds a message can LOWER the worker count.
# CloudWatch re-invokes an Auto Scaling action about once a minute while its alarm stays in ALARM,
# so an ExactCapacity 1 step on "visible > 0" would cut 2 workers back to 1 as soon as the backlog
# fell below the threshold, stopping a worker mid-batch. Instead:
#   start   (alarm "start"):   messages visible AND no live worker -> ChangeInCapacity +1, with a
#           scale-out cooldown of start_cooldown_seconds (default 300). Live workers: AWS/ECS
#           LiveTaskCount, free and vended; it counts ACTIVATING, RUNNING and DEACTIVATING tasks,
#           not PROVISIONING or PENDING ones
#           (https://docs.aws.amazon.com/AmazonECS/latest/developerguide/service_utilization.html,
#           "Service LIVE task count"); a missing data point counts as 0 live.
#   backlog (alarm "backlog"): visible >= scale_out_backlog -> ExactCapacity max_workers, which is
#           never below the current count.
#   scale_in (alarm "empty"):  visible + in flight = 0 for scale_in_minutes -> ExactCapacity 0.
# Only the empty-queue policy lowers capacity, and only when no message is visible or in flight.
#
# P12-R3-02: 0 -> 1 only, and 1 -> max_workers only at the backlog threshold (item 23; the course
# root sets max_workers 1, P13B-R6-01, so it never adds a worker there). The start alarm stays
# in ALARM until LiveTaskCount shows the new worker, and "the adjustments can continue for
# additional alarm breaches until the alarm state returns to OK"; but "a scaling policy won't
# increase the desired capacity again unless either a larger scale out is triggered or the
# cooldown period ends. While the scale-out cooldown period is in effect, the capacity added by the
# initiating scale-out activity is calculated as part of the desired capacity for the next
# scale-out activity" (Application Auto Scaling User Guide, "How step scaling for Application Auto
# Scaling works", Cooldown period:
# https://docs.aws.amazon.com/autoscaling/application/userguide/step-scaling-policy-overview.html).
# So the start policy adds a second worker only if the first one is still not seen as live when
# the cooldown ends. The preconditions below require the cooldown to exceed
# worker_live_delay_bound_seconds (an assumed bound, measured in Experiment C) and to be at most
# scale_in_minutes, so a later 0 -> 1 never falls inside an earlier start's cooldown (scale-in to 0
# needs scale_in_minutes of empty queue, which cannot begin before the start, when a message was
# visible). The backlog policy is "a larger scale out", so it is not held back by that cooldown.
# Residual (recorded): if a worker takes longer than the cooldown to become live (a slow image
# pull, or a task that keeps failing to start), the start policy adds one more worker per
# cooldown, up to max_workers; the cost bound (max_workers) still holds.
resource "aws_appautoscaling_policy" "start" {
  name               = "${var.name_prefix}-embedding-worker-start"
  service_namespace  = aws_appautoscaling_target.worker.service_namespace
  resource_id        = aws_appautoscaling_target.worker.resource_id
  scalable_dimension = aws_appautoscaling_target.worker.scalable_dimension
  policy_type        = "StepScaling"

  step_scaling_policy_configuration {
    adjustment_type         = "ChangeInCapacity"
    cooldown                = var.start_cooldown_seconds
    metric_aggregation_type = "Maximum"

    step_adjustment {
      metric_interval_lower_bound = 0
      scaling_adjustment          = 1
    }
  }

  lifecycle {
    precondition {
      condition     = var.start_cooldown_seconds > var.worker_live_delay_bound_seconds
      error_message = "P12-R3-02: start_cooldown_seconds must exceed worker_live_delay_bound_seconds, or one message can start a second worker before the first is seen as live."
    }
    precondition {
      condition     = var.start_cooldown_seconds <= var.scale_in_minutes * 60
      error_message = "P12-R3-02: start_cooldown_seconds must be at most scale_in_minutes * 60, so a restart after a scale-in to 0 never falls inside an earlier start's cooldown."
    }
  }
}

resource "aws_appautoscaling_policy" "backlog" {
  name               = "${var.name_prefix}-embedding-worker-backlog"
  service_namespace  = aws_appautoscaling_target.worker.service_namespace
  resource_id        = aws_appautoscaling_target.worker.resource_id
  scalable_dimension = aws_appautoscaling_target.worker.scalable_dimension
  policy_type        = "StepScaling"

  step_scaling_policy_configuration {
    adjustment_type         = "ExactCapacity"
    cooldown                = 60
    metric_aggregation_type = "Maximum"

    step_adjustment {
      metric_interval_lower_bound = 0
      scaling_adjustment          = var.max_workers
    }
  }
}

resource "aws_appautoscaling_policy" "scale_in" {
  name               = "${var.name_prefix}-embedding-worker-scale-in"
  service_namespace  = aws_appautoscaling_target.worker.service_namespace
  resource_id        = aws_appautoscaling_target.worker.resource_id
  scalable_dimension = aws_appautoscaling_target.worker.scalable_dimension
  policy_type        = "StepScaling"

  step_scaling_policy_configuration {
    adjustment_type         = "ExactCapacity"
    cooldown                = 60
    metric_aggregation_type = "Maximum"

    step_adjustment {
      metric_interval_upper_bound = 0
      scaling_adjustment          = 0
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "start" {
  alarm_name          = "${var.name_prefix}-embedding-start"
  alarm_description   = "Embedding jobs waiting and no live worker: add one worker"
  evaluation_periods  = 1
  threshold           = 0
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_appautoscaling_policy.start.arn]

  metric_query {
    id          = "start"
    expression  = "IF(FILL(visible, 0) > 0 AND FILL(live, 0) < 1, 1, 0)"
    label       = "messages waiting with no live worker"
    return_data = true
  }
  metric_query {
    id = "visible"
    metric {
      namespace   = "AWS/SQS"
      metric_name = "ApproximateNumberOfMessagesVisible"
      dimensions  = { QueueName = aws_sqs_queue.jobs.name }
      period      = 60
      stat        = "Maximum"
    }
  }
  metric_query {
    id = "live"
    metric {
      namespace   = "AWS/ECS"
      metric_name = "LiveTaskCount"
      dimensions  = { ClusterName = var.cluster_name, ServiceName = aws_ecs_service.worker.name }
      period      = 60
      stat        = "Maximum"
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "backlog" {
  alarm_name          = "${var.name_prefix}-embedding-backlog"
  alarm_description   = "Embedding backlog at the threshold: run max_workers workers (never fewer than now)"
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateNumberOfMessagesVisible"
  dimensions          = { QueueName = aws_sqs_queue.jobs.name }
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 1
  threshold           = var.scale_out_backlog
  comparison_operator = "GreaterThanOrEqualToThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_appautoscaling_policy.backlog.arn]
}

# Empty means no visible AND no in-flight message, so a worker is never stopped mid-batch. Missing
# data (an idle queue) counts as empty.
resource "aws_cloudwatch_metric_alarm" "empty" {
  alarm_name          = "${var.name_prefix}-embedding-queue-empty"
  alarm_description   = "No embedding job visible or in flight: scale the worker to 0"
  evaluation_periods  = var.scale_in_minutes
  threshold           = 0
  comparison_operator = "LessThanOrEqualToThreshold"
  treat_missing_data  = "breaching"
  alarm_actions       = [aws_appautoscaling_policy.scale_in.arn]

  metric_query {
    id          = "total"
    expression  = "visible + inflight"
    label       = "messages visible or in flight"
    return_data = true
  }
  metric_query {
    id = "visible"
    metric {
      namespace   = "AWS/SQS"
      metric_name = "ApproximateNumberOfMessagesVisible"
      dimensions  = { QueueName = aws_sqs_queue.jobs.name }
      period      = 60
      stat        = "Maximum"
    }
  }
  metric_query {
    id = "inflight"
    metric {
      namespace   = "AWS/SQS"
      metric_name = "ApproximateNumberOfMessagesNotVisible"
      dimensions  = { QueueName = aws_sqs_queue.jobs.name }
      period      = 60
      stat        = "Maximum"
    }
  }
}

# Item 23: an alarm when the DLQ holds any message.
resource "aws_cloudwatch_metric_alarm" "dlq" {
  alarm_name          = "${var.name_prefix}-embedding-dlq-not-empty"
  alarm_description   = "An embedding job failed 3 receives and is in the dead-letter queue"
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateNumberOfMessagesVisible"
  dimensions          = { QueueName = aws_sqs_queue.dlq.name }
  statistic           = "Maximum"
  period              = 300
  evaluation_periods  = 1
  threshold           = 0
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [var.alerts_topic_arn]
  ok_actions          = [var.alerts_topic_arn]
}

output "queue_url" { value = aws_sqs_queue.jobs.id }
output "queue_arn" { value = aws_sqs_queue.jobs.arn }
output "queue_name" { value = aws_sqs_queue.jobs.name }
output "dlq_url" { value = aws_sqs_queue.dlq.id }
output "dlq_arn" { value = aws_sqs_queue.dlq.arn }
output "dlq_name" { value = aws_sqs_queue.dlq.name }
output "service_name" { value = aws_ecs_service.worker.name }
output "service_arn" { value = aws_ecs_service.worker.id }
output "task_family" { value = aws_ecs_task_definition.worker.family }
output "task_definition_arn" { value = aws_ecs_task_definition.worker.arn }
# P13B-B7-FOLLOW-02 and P13B-R6-01: the container command and the autoscaling maximum the module
# was given, for the root offline tests.
output "worker_command" { value = try(jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].command, []) }
output "max_workers" { value = aws_appautoscaling_target.worker.max_capacity }
output "worker_role_arn" { value = aws_iam_role.worker.arn }
output "execution_role_arn" { value = aws_iam_role.execution.arn }
output "submitter_role_arn" { value = aws_iam_role.submitter.arn }
output "log_group_arn" { value = aws_cloudwatch_log_group.worker.arn }
output "log_group_name" { value = aws_cloudwatch_log_group.worker.name }
# P13B-R2-01: the worker task's environment (names and non-secret values), for the root offline tests.
output "worker_environment" { value = local.worker_env }
