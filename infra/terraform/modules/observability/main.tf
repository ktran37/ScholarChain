# Observability (README module 12; decisions 11, 20).
#
# Three dashboards (the decision 11 maximum) and ten alarms here (P10-LATE-01b added
# graph-ecs-cpu and graph-ecs-memory), plus four in modules/embedding-worker (start and
# empty-queue scaling alarms, both metric math; backlog scaling alarm; DLQ not empty) and one in
# modules/runtime (graph-latency-p95, the graph target group's p95). The API latency
# alarm is api-latency-p95 (ALB TargetResponseTime; item 20). NO custom metrics: every widget uses
# AWS-vended metrics (ALB, CloudFront, ECS service, Neptune, DynamoDB, EMR, Step Functions; free
# basic metrics) or a CloudWatch Logs Insights query over task log groups (paid per GB
# scanned when a dashboard is viewed, nothing at rest). Metric filters are not used because each
# one is a custom metric (about $0.30/month).
#
# Coverage of decision 20:
#   API latency, errors        ALB TargetResponseTime p50/p95/p99, 4xx/5xx; CloudFront requests and
#                              error rates; Logs Insights over the services `http_request` events
#   ECS                        service CPU and memory, healthy targets
#   Neptune                    CPU, Gremlin and openCypher requests, buffer cache hit ratio
#   DynamoDB                   consumed capacity, throttles and system errors (SEARCH over the tables)
#   EMR                        apps running, containers pending, idle (SEARCH by JobFlowId)
#   SQS (item 20)              embedding queue visible, in flight, oldest age; DLQ visible; worker
#                              task count = AWS/ECS LiveTaskCount (pipeline dashboard)
#   scaling evidence (item 24) task counts = AWS/ECS LiveTaskCount (free, vended) for both services
#                              plus ALB HealthyHostCount; ECS task, service and deployment events
#                              with timestamps (EventBridge to a log group)
#   S3 Vectors client, LLM     Logs Insights widgets. Model usage (P13B-R5-07): rag `model_call`
#   usage                      records (model-call-log-v2, one per provider HTTP request, written by
#                              P13B-B6 to each task's log) by provider, modelId and outcome, over
#                              the log groups of every task that can call a model
#                              (model_call_log_groups). Vector calls (P13B-B7-FOLLOW-02): the
#                              services `vector_call` records (vector-call-log-v1, P13B-B6) by
#                              index, operation and outcome, over every log group that writes them
#                              (vector_call_log_groups: API service, loader, embedding worker).

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "region" { type = string }
variable "alerts_topic_arn" { type = string }
variable "alb_arn_suffix" { type = string }
variable "target_group_suffix" { type = string }
variable "ecs_cluster_name" { type = string }
variable "ecs_service_name" { type = string }
# P10-LATE-01b: the graph retrieval service (modules/runtime aws_ecs_service.graph) and its target
# group's ARN suffix; every widget and alarm that names the API service by name names it too.
variable "graph_service_name" { type = string }
variable "graph_target_group" { type = string }
variable "neptune_cluster_id" { type = string }
variable "table_names" { type = map(string) }
variable "state_machine_arn" { type = string }
variable "services_log_group" { type = string }
variable "cloudfront_dist_id" { type = string }
variable "synchronous_deadline_s" { type = number }
variable "ecs_cluster_arn" { type = string }
variable "log_retention_days" { type = number }
variable "embedding_queue_name" { type = string }
variable "embedding_dlq_name" { type = string }
variable "worker_service_name" { type = string }
# P13B-R5-07: the log groups of every task that can make model calls and so log rag model_call
# events (model-call-log-v2, one record per provider HTTP request): the API service, the loader,
# the embedding and entity-resolution one-off tasks, and the embedding worker. The model-usage
# widget queries all of them; it must include the services log group.
variable "model_call_log_groups" {
  type = list(string)
  validation {
    condition     = contains(var.model_call_log_groups, var.services_log_group) && length(var.model_call_log_groups) == length(distinct(var.model_call_log_groups)) && alltrue([for g in var.model_call_log_groups : can(regex("^/[A-Za-z0-9_./#-]+$", g))])
    error_message = "model_call_log_groups must be distinct log group names (each starting with /) and include services_log_group."
  }
}
# P13B-B7-FOLLOW-02: the log groups of every task that logs services `vector_call` events
# (vector-call-log-v1, P13B-B6 LoggedVectorIndex: index, operation, count, resultCount, latencyMs,
# outcome): the API service, the loader and the embedding worker. The vector-call widget
# queries all of them; it must include the services log group.
variable "vector_call_log_groups" {
  type = list(string)
  validation {
    condition     = contains(var.vector_call_log_groups, var.services_log_group) && length(var.vector_call_log_groups) == length(distinct(var.vector_call_log_groups)) && alltrue([for g in var.vector_call_log_groups : can(regex("^/[A-Za-z0-9_./#-]+$", g))])
    error_message = "vector_call_log_groups must be distinct log group names (each starting with /) and include services_log_group."
  }
}
variable "ecs_services_arn_prefix" {
  description = "arn:...:service/<cluster>: the prefix of this cluster's service ARNs (deployment events)."
  type        = string
}

# ------------------------------------------------------------------ ECS events (item 24)
# Task counts come from the vended, free AWS/ECS LiveTaskCount (ClusterName, ServiceName;
# https://docs.aws.amazon.com/AmazonECS/latest/developerguide/available-metrics.html) on the
# dashboards (P12-R2-04). The events add the WHY and WHEN of every scale-out and scale-in: an
# EventBridge rule on the default bus sends the cluster's task state changes, service actions and
# deployment state changes to a log group, each with its event time. AWS service events on the
# default bus carry no EventBridge charge; the log group bills ingestion only (a few KB per scaling
# event). This is the only EventBridge use (observability, not messaging).
#trivy:ignore:AVD-AWS-0017
resource "aws_cloudwatch_log_group" "ecs_events" {
  name              = "/aws/events/${var.name_prefix}-ecs"
  retention_in_days = var.log_retention_days
}

# P12-R2-04: task state changes and service actions carry detail.clusterArn, but deployment state
# changes do not; they name the service only in `resources`
# (https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs_service_deployment_events.html,
# https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs_service_events.html). So the
# pattern matches deployment events by the cluster's service-ARN prefix.
resource "aws_cloudwatch_event_rule" "ecs" {
  name        = "${var.name_prefix}-ecs-events"
  description = "ECS task, service and deployment events of the ${var.name_prefix} cluster (scaling evidence)"
  event_pattern = jsonencode({
    source = ["aws.ecs"]
    "$or" = [
      { "detail-type" = ["ECS Task State Change", "ECS Service Action"], detail = { clusterArn = [var.ecs_cluster_arn] } },
      { "detail-type" = ["ECS Deployment State Change"], resources = [{ prefix = "${var.ecs_services_arn_prefix}/" }] },
    ]
  })
}

resource "aws_cloudwatch_event_target" "ecs_logs" {
  rule = aws_cloudwatch_event_rule.ecs.name
  arn  = aws_cloudwatch_log_group.ecs_events.arn
}

# P12-R2-07: only this rule may write (aws:SourceArn). The AWS example policy for EventBridge log
# targets has no condition; whether EventBridge sets aws:SourceArn on this delivery is not
# verified live. If no events arrive after the first apply, this condition is the first suspect
# (README, "Live checks").
resource "aws_cloudwatch_log_resource_policy" "ecs_events" {
  policy_name = "${var.name_prefix}-ecs-events"
  policy_document = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "EventBridgeToEcsEventsLogGroup"
      Effect    = "Allow"
      Principal = { Service = ["events.amazonaws.com", "delivery.logs.amazonaws.com"] }
      Action    = ["logs:CreateLogStream", "logs:PutLogEvents"]
      Resource  = "${aws_cloudwatch_log_group.ecs_events.arn}:*"
      Condition = { ArnEquals = { "aws:SourceArn" = aws_cloudwatch_event_rule.ecs.arn } }
    }]
  })
}

locals {
  r     = var.region
  alb   = ["LoadBalancer", var.alb_arn_suffix]
  ecs   = ["ClusterName", var.ecs_cluster_name, "ServiceName", var.ecs_service_name]
  graph = ["ClusterName", var.ecs_cluster_name, "ServiceName", var.graph_service_name]
  nep   = ["DBClusterIdentifier", var.neptune_cluster_id]
  sfn   = ["StateMachineArn", var.state_machine_arn]
  lg    = "SOURCE '${var.services_log_group}'"
  # Several log groups: "SOURCE 'a' | SOURCE 'b' | <query>" (CloudWatch dashboard body structure,
  # log widget `query`:
  # https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/CloudWatch-Dashboard-Body-Structure.html).
  model_lg  = join(" | ", [for g in sort(var.model_call_log_groups) : "SOURCE '${g}'"])
  vector_lg = join(" | ", [for g in sort(var.vector_call_log_groups) : "SOURCE '${g}'"])

  runtime_widgets = [
    {
      type = "metric", x = 0, y = 0, width = 12, height = 6
      properties = {
        title = "API latency (ALB target response time, s)", region = local.r, view = "timeSeries", period = 60
        metrics = [
          concat(["AWS/ApplicationELB", "TargetResponseTime"], local.alb, [{ stat = "p50" }]),
          concat(["AWS/ApplicationELB", "TargetResponseTime"], local.alb, [{ stat = "p95" }]),
          concat(["AWS/ApplicationELB", "TargetResponseTime"], local.alb, [{ stat = "p99" }]),
          # P10-LATE-01b: the graph service's own p95 (its target group; graph-latency-p95 alarm).
          concat(["AWS/ApplicationELB", "TargetResponseTime", "TargetGroup", var.graph_target_group], local.alb, [{ stat = "p95", label = "graph p95" }]),
        ]
      }
    },
    {
      type = "metric", x = 12, y = 0, width = 12, height = 6
      properties = {
        title = "API errors (count)", region = local.r, view = "timeSeries", period = 60, stat = "Sum"
        metrics = [
          concat(["AWS/ApplicationELB", "HTTPCode_Target_5XX_Count"], local.alb),
          concat(["AWS/ApplicationELB", "HTTPCode_Target_4XX_Count"], local.alb),
          concat(["AWS/ApplicationELB", "HTTPCode_ELB_5XX_Count"], local.alb),
          concat(["AWS/ApplicationELB", "RequestCount"], local.alb),
        ]
      }
    },
    {
      type = "metric", x = 0, y = 6, width = 12, height = 6
      properties = {
        title = "ECS service CPU and memory (%; API and graph services)", region = local.r, view = "timeSeries", period = 60, stat = "Average"
        metrics = [
          concat(["AWS/ECS", "CPUUtilization"], local.ecs),
          concat(["AWS/ECS", "MemoryUtilization"], local.ecs),
          concat(["AWS/ECS", "CPUUtilization"], local.graph),
          concat(["AWS/ECS", "MemoryUtilization"], local.graph),
        ]
      }
    },
    {
      type = "metric", x = 12, y = 6, width = 12, height = 6
      properties = {
        title = "API and graph task counts (LiveTaskCount, healthy targets; 1 min) and CloudFront", region = local.r, view = "timeSeries", period = 60
        metrics = [
          concat(["AWS/ECS", "LiveTaskCount"], local.ecs, [{ stat = "Maximum" }]),
          concat(["AWS/ApplicationELB", "HealthyHostCount", "TargetGroup", var.target_group_suffix], local.alb, [{ stat = "Minimum" }]),
          concat(["AWS/ECS", "LiveTaskCount"], local.graph, [{ stat = "Maximum" }]),
          concat(["AWS/ApplicationELB", "HealthyHostCount", "TargetGroup", var.graph_target_group], local.alb, [{ stat = "Minimum" }]),
          ["AWS/CloudFront", "Requests", "DistributionId", var.cloudfront_dist_id, "Region", "Global", { stat = "Sum", region = "us-east-1" }],
          ["AWS/CloudFront", "5xxErrorRate", "DistributionId", var.cloudfront_dist_id, "Region", "Global", { stat = "Average", region = "us-east-1" }],
        ]
      }
    },
    {
      type = "log", x = 0, y = 12, width = 24, height = 6
      properties = {
        title = "Requests by route and status (Logs Insights, services http_request)", region = local.r, view = "table"
        query = "${local.lg} | filter event = 'http_request' | stats count(*) as requests, avg(latencyMs) as avgMs, pct(latencyMs, 95) as p95Ms by route, status | sort requests desc"
      }
    },
    {
      type = "log", x = 0, y = 18, width = 12, height = 6
      properties = {
        # P13B-R5-07: model_call records only (one per provider HTTP request, so failed attempts
        # count as requests, by outcome), split by provider and model so Voyage tokens and Haiku
        # tokens are never summed together. inputTokens excludes cache tokens (model-call-log-v2).
        title = "Model calls (model_call events; tokens, estimated cost, requests by provider, model, outcome)", region = local.r, view = "table"
        query = "${local.model_lg} | filter event = 'model_call' | stats sum(inputTokens) as inputTokens, sum(outputTokens) as outputTokens, sum(estimatedCostUsd) as estimatedCostUsd, count(*) as requests by provider, modelId, outcome"
      }
    },
    {
      type = "log", x = 12, y = 18, width = 12, height = 6
      properties = {
        # P13B-B7-FOLLOW-02: vector_call records only (one per S3 Vectors call; P13B-B6), over the
        # API service, loader and worker log groups, by logical index, operation and outcome.
        # resultCount is the number of vectors returned; no vector, key or metadata is logged.
        title = "S3 Vectors calls (vector_call events; calls, results, latency by index, operation, outcome)", region = local.r, view = "table"
        query = "${local.vector_lg} | filter event = 'vector_call' | stats count(*) as calls, sum(resultCount) as results, avg(latencyMs) as avgMs, pct(latencyMs, 95) as p95Ms by index, operation, outcome"
      }
    },
  ]

  data_widgets = concat(
    [
      {
        type = "metric", x = 0, y = 0, width = 12, height = 6
        properties = {
          title = "Neptune CPU (%) and buffer cache hit ratio", region = local.r, view = "timeSeries", period = 300, stat = "Average"
          metrics = [
            concat(["AWS/Neptune", "CPUUtilization"], local.nep),
            concat(["AWS/Neptune", "BufferCacheHitRatio"], local.nep),
          ]
        }
      },
      {
        type = "metric", x = 12, y = 0, width = 12, height = 6
        properties = {
          title = "Neptune requests per second", region = local.r, view = "timeSeries", period = 300, stat = "Average"
          metrics = [
            concat(["AWS/Neptune", "GremlinRequestsPerSec"], local.nep),
            concat(["AWS/Neptune", "openCypherRequestsPerSec"], local.nep),
            concat(["AWS/Neptune", "TotalClientErrorsPerSec"], local.nep),
            concat(["AWS/Neptune", "TotalServerErrorsPerSec"], local.nep),
          ]
        }
      },
    ],
    [for i, m in ["ConsumedReadCapacityUnits", "ConsumedWriteCapacityUnits", "ThrottledRequests", "SystemErrors"] : {
      type = "metric", x = (i % 2) * 12, y = 6 + floor(i / 2) * 6, width = 12, height = 6
      properties = {
        title = "DynamoDB ${m} (all ${var.name_prefix} tables)", region = local.r, view = "timeSeries", period = 300
        # Unquoted TableName=<prefix> is a partial match on the composite token (case sensitive),
        # so it matches every table named <prefix>-...; a quoted value is an exact match and
        # would match no table (P12-R1-15):
        # https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/search-expression-syntax.html
        metrics = [[{ expression = "SEARCH('{AWS/DynamoDB,TableName} MetricName=\"${m}\" TableName=${var.name_prefix}', 'Sum', 300)", id = "e${i}" }]]
      }
    }]
  )

  pipeline_widgets = [
    {
      type = "metric", x = 0, y = 0, width = 12, height = 6
      properties = {
        title = "Bounded pipeline executions", region = local.r, view = "timeSeries", period = 300, stat = "Sum"
        metrics = [
          concat(["AWS/States", "ExecutionsStarted"], local.sfn),
          concat(["AWS/States", "ExecutionsSucceeded"], local.sfn),
          concat(["AWS/States", "ExecutionsFailed"], local.sfn),
          concat(["AWS/States", "ExecutionsTimedOut"], local.sfn),
        ]
      }
    },
    {
      type = "metric", x = 12, y = 0, width = 12, height = 6
      properties = {
        title = "EMR clusters (any JobFlowId)", region = local.r, view = "timeSeries", period = 300
        metrics = [
          [{ expression = "SEARCH('{AWS/ElasticMapReduce,JobFlowId} MetricName=\"AppsRunning\"', 'Maximum', 300)", id = "apps" }],
          [{ expression = "SEARCH('{AWS/ElasticMapReduce,JobFlowId} MetricName=\"ContainerPending\"', 'Maximum', 300)", id = "pending" }],
          [{ expression = "SEARCH('{AWS/ElasticMapReduce,JobFlowId} MetricName=\"IsIdle\"', 'Maximum', 300)", id = "idle" }],
        ]
      }
    },
    # Item 20/23: queue depth, in-flight, age and the DLQ (vended SQS metrics, 1 minute).
    {
      type = "metric", x = 0, y = 6, width = 12, height = 6
      properties = {
        title = "Embedding queue depth and DLQ (messages)", region = local.r, view = "timeSeries", period = 60, stat = "Maximum"
        metrics = [
          ["AWS/SQS", "ApproximateNumberOfMessagesVisible", "QueueName", var.embedding_queue_name],
          ["AWS/SQS", "ApproximateNumberOfMessagesNotVisible", "QueueName", var.embedding_queue_name],
          ["AWS/SQS", "ApproximateAgeOfOldestMessage", "QueueName", var.embedding_queue_name, { yAxis = "right" }],
          ["AWS/SQS", "ApproximateNumberOfMessagesVisible", "QueueName", var.embedding_dlq_name, { label = "DLQ visible" }],
        ]
      }
    },
    # Item 23/P12-R2-04: the worker task count (vended LiveTaskCount, free) next to the queue depth.
    {
      type = "metric", x = 12, y = 6, width = 12, height = 6
      properties = {
        title = "Embedding worker task count (LiveTaskCount) and messages in flight", region = local.r, view = "timeSeries", period = 60, stat = "Maximum"
        metrics = [
          ["AWS/ECS", "LiveTaskCount", "ClusterName", var.ecs_cluster_name, "ServiceName", var.worker_service_name],
          ["AWS/SQS", "ApproximateNumberOfMessagesNotVisible", "QueueName", var.embedding_queue_name, { yAxis = "right" }],
        ]
      }
    },
    # Item 24: every scale-out and scale-in of both services with its timestamp.
    {
      type = "log", x = 0, y = 12, width = 24, height = 6
      properties = {
        title = "ECS service and task events (timestamps for scaling evidence)", region = local.r, view = "table"
        query = "SOURCE '${aws_cloudwatch_log_group.ecs_events.name}' | fields @timestamp, `detail-type`, detail.group, detail.lastStatus, detail.desiredStatus, detail.eventName | sort @timestamp desc | limit 200"
      }
    },
  ]
}

resource "aws_cloudwatch_dashboard" "runtime" {
  dashboard_name = "${var.name_prefix}-runtime"
  dashboard_body = jsonencode({ widgets = local.runtime_widgets })
}

resource "aws_cloudwatch_dashboard" "data" {
  dashboard_name = "${var.name_prefix}-data"
  dashboard_body = jsonencode({ widgets = local.data_widgets })
}

resource "aws_cloudwatch_dashboard" "pipeline" {
  dashboard_name = "${var.name_prefix}-pipeline"
  dashboard_body = jsonencode({ widgets = local.pipeline_widgets })
}

# ------------------------------------------------------------------ alarms (decision 11)
# Budget alerts are the two AWS Budgets (foundation module), not CloudWatch alarms.
locals {
  alarms = {
    "api-5xx" = {
      description = "Target 5xx responses", namespace = "AWS/ApplicationELB", metric = "HTTPCode_Target_5XX_Count"
      dimensions  = { LoadBalancer = var.alb_arn_suffix }, statistic = "Sum", extended = null, threshold = 5, op = "GreaterThanThreshold", period = 300
    }
    "api-latency-p95" = {
      description = "p95 latency above the synchronous deadline", namespace = "AWS/ApplicationELB", metric = "TargetResponseTime"
      dimensions  = { LoadBalancer = var.alb_arn_suffix }, statistic = null, extended = "p95", threshold = var.synchronous_deadline_s, op = "GreaterThanThreshold", period = 300
    }
    "api-unhealthy-targets" = {
      description = "Unhealthy service targets", namespace = "AWS/ApplicationELB", metric = "UnHealthyHostCount"
      dimensions  = { LoadBalancer = var.alb_arn_suffix, TargetGroup = var.target_group_suffix }, statistic = "Maximum", extended = null, threshold = 0, op = "GreaterThanThreshold", period = 300
    }
    "ecs-cpu" = {
      description = "Service CPU high", namespace = "AWS/ECS", metric = "CPUUtilization"
      dimensions  = { ClusterName = var.ecs_cluster_name, ServiceName = var.ecs_service_name }, statistic = "Average", extended = null, threshold = 85, op = "GreaterThanThreshold", period = 300
    }
    "ecs-memory" = {
      description = "Service memory high", namespace = "AWS/ECS", metric = "MemoryUtilization"
      dimensions  = { ClusterName = var.ecs_cluster_name, ServiceName = var.ecs_service_name }, statistic = "Average", extended = null, threshold = 85, op = "GreaterThanThreshold", period = 300
    }
    # P10-LATE-01b: the same two service alarms for the graph service.
    "graph-ecs-cpu" = {
      description = "Graph service CPU high", namespace = "AWS/ECS", metric = "CPUUtilization"
      dimensions  = { ClusterName = var.ecs_cluster_name, ServiceName = var.graph_service_name }, statistic = "Average", extended = null, threshold = 85, op = "GreaterThanThreshold", period = 300
    }
    "graph-ecs-memory" = {
      description = "Graph service memory high", namespace = "AWS/ECS", metric = "MemoryUtilization"
      dimensions  = { ClusterName = var.ecs_cluster_name, ServiceName = var.graph_service_name }, statistic = "Average", extended = null, threshold = 85, op = "GreaterThanThreshold", period = 300
    }
    "neptune-cpu" = {
      description = "Neptune CPU high", namespace = "AWS/Neptune", metric = "CPUUtilization"
      dimensions  = { DBClusterIdentifier = var.neptune_cluster_id }, statistic = "Average", extended = null, threshold = 80, op = "GreaterThanThreshold", period = 300
    }
    "pipeline-failed" = {
      description = "Bounded pipeline execution failed", namespace = "AWS/States", metric = "ExecutionsFailed"
      dimensions  = { StateMachineArn = var.state_machine_arn }, statistic = "Sum", extended = null, threshold = 0, op = "GreaterThanThreshold", period = 300
    }
    "pipeline-timed-out" = {
      description = "Bounded pipeline execution timed out (cluster left to idle auto-termination)", namespace = "AWS/States", metric = "ExecutionsTimedOut"
      dimensions  = { StateMachineArn = var.state_machine_arn }, statistic = "Sum", extended = null, threshold = 0, op = "GreaterThanThreshold", period = 300
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "this" {
  for_each = local.alarms

  alarm_name          = "${var.name_prefix}-${each.key}"
  alarm_description   = each.value.description
  namespace           = each.value.namespace
  metric_name         = each.value.metric
  dimensions          = each.value.dimensions
  statistic           = each.value.statistic
  extended_statistic  = each.value.extended
  period              = each.value.period
  evaluation_periods  = 1
  threshold           = each.value.threshold
  comparison_operator = each.value.op
  treat_missing_data  = "notBreaching"
  alarm_actions       = [var.alerts_topic_arn]
  ok_actions          = [var.alerts_topic_arn]
}

output "ecs_events_log_group_arn" { value = aws_cloudwatch_log_group.ecs_events.arn }
# P13B-R5-07: the log groups the model-usage widget queries (sorted), for the root offline test.
output "model_call_log_groups" { value = sort(var.model_call_log_groups) }
# P13B-B7-FOLLOW-02: the log groups the vector-call widget queries (sorted).
output "vector_call_log_groups" { value = sort(var.vector_call_log_groups) }
output "ecs_events_log_group_name" { value = aws_cloudwatch_log_group.ecs_events.name }

output "dashboard_names" {
  value = [aws_cloudwatch_dashboard.runtime.dashboard_name, aws_cloudwatch_dashboard.data.dashboard_name, aws_cloudwatch_dashboard.pipeline.dashboard_name]
}
