# Offline plan of modules/observability with a mock AWS provider (no credentials, no AWS call),
# run by scripts/test/test-terraform-offline.sh. P12-R2-04: deployment events are matched by the
# cluster's service-ARN prefix (they have no detail.clusterArn); the worker and API task counts
# come from AWS/ECS LiveTaskCount. P12-R2-07: only the events rule may write to the log group.

mock_provider "aws" {
  override_during = plan
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:/aws/events/scholarchain-course-ecs" }
  }
}

override_resource {
  target          = aws_cloudwatch_event_rule.ecs
  override_during = plan
  values          = { arn = "arn:aws:events:us-east-1:111122223333:rule/scholarchain-course-ecs-events" }
}

variables {
  name_prefix             = "scholarchain-course"
  region                  = "us-east-1"
  alerts_topic_arn        = "arn:aws:sns:us-east-1:111122223333:alerts"
  alb_arn_suffix          = "app/scholarchain-course-alb/0123456789abcdef"
  target_group_suffix     = "targetgroup/scholarchain-course-svc/0123456789abcdef"
  ecs_cluster_name        = "scholarchain-course"
  ecs_service_name        = "services"
  graph_service_name      = "graph"
  graph_target_group      = "targetgroup/scholarchain-course-graph/fedcba9876543210"
  neptune_cluster_id      = "scholarchain-course"
  table_names             = { RunLedger = "scholarchain-course-run-ledger" }
  state_machine_arn       = "arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-bounded-pipeline"
  services_log_group      = "/scholarchain-course/services"
  cloudfront_dist_id      = "E1234567890ABC"
  synchronous_deadline_s  = 15
  ecs_cluster_arn         = "arn:aws:ecs:us-east-1:111122223333:cluster/scholarchain-course"
  log_retention_days      = 3
  embedding_queue_name    = "scholarchain-course-embedding-jobs"
  embedding_dlq_name      = "scholarchain-course-embedding-jobs-dlq"
  worker_service_name     = "embedding-worker"
  ecs_services_arn_prefix = "arn:aws:ecs:us-east-1:111122223333:service/scholarchain-course"
  model_call_log_groups = [
    "/scholarchain-course/services", "/scholarchain-course/loader", "/scholarchain-course/embedding",
    "/scholarchain-course/entity-resolution", "/scholarchain-course/embedding-worker",
  ]
  vector_call_log_groups = [
    "/scholarchain-course/services", "/scholarchain-course/loader", "/scholarchain-course/embedding-worker",
  ]
}

run "ecs_events_pattern" {
  command = plan
  assert {
    condition = (
      length([for b in jsondecode(aws_cloudwatch_event_rule.ecs.event_pattern)["$or"] : b
      if b["detail-type"] == ["ECS Deployment State Change"] && b.resources == [{ prefix = "arn:aws:ecs:us-east-1:111122223333:service/scholarchain-course/" }]]) == 1 &&
      length([for b in jsondecode(aws_cloudwatch_event_rule.ecs.event_pattern)["$or"] : b
      if toset(b["detail-type"]) == toset(["ECS Task State Change", "ECS Service Action"]) && b.detail.clusterArn == [var.ecs_cluster_arn]]) == 1
    )
    error_message = "Deployment events by service-ARN prefix; task and service events by detail.clusterArn."
  }
  assert {
    condition     = alltrue([for b in jsondecode(aws_cloudwatch_event_rule.ecs.event_pattern)["$or"] : !(contains(b["detail-type"], "ECS Deployment State Change") && can(b.detail.clusterArn))])
    error_message = "No branch filters deployment events on detail.clusterArn (they do not carry it)."
  }
}

run "log_policy_source_arn" {
  command = plan
  assert {
    condition     = jsondecode(aws_cloudwatch_log_resource_policy.ecs_events.policy_document).Statement[0].Condition.ArnEquals["aws:SourceArn"] == aws_cloudwatch_event_rule.ecs.arn
    error_message = "Only the ECS events rule may write to the log group (aws:SourceArn)."
  }
}

run "task_count_widgets" {
  command = plan
  assert {
    condition     = strcontains(aws_cloudwatch_dashboard.pipeline.dashboard_body, "\"LiveTaskCount\",\"ClusterName\",\"scholarchain-course\",\"ServiceName\",\"embedding-worker\"")
    error_message = "The pipeline dashboard shows the worker task count (LiveTaskCount)."
  }
  assert {
    condition     = strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "\"LiveTaskCount\",\"ClusterName\",\"scholarchain-course\",\"ServiceName\",\"services\"")
    error_message = "The runtime dashboard shows the API task count (LiveTaskCount)."
  }
}

# P10-LATE-01b: every widget and alarm that names the API service by name names the graph service
# too: task count, CPU and memory, healthy targets and p95 of its target group, and the two
# service alarms (CPU, memory) with the same thresholds.
run "graph_service_widgets_and_alarms" {
  command = plan
  assert {
    condition = alltrue([for m in ["LiveTaskCount", "CPUUtilization", "MemoryUtilization"] :
    strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "\"${m}\",\"ClusterName\",\"scholarchain-course\",\"ServiceName\",\"graph\"")])
    error_message = "P10-LATE-01b: the runtime dashboard shows the graph service's LiveTaskCount, CPUUtilization and MemoryUtilization."
  }
  assert {
    condition = (
      strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "\"HealthyHostCount\",\"TargetGroup\",\"targetgroup/scholarchain-course-graph/fedcba9876543210\"") &&
      strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "\"TargetResponseTime\",\"TargetGroup\",\"targetgroup/scholarchain-course-graph/fedcba9876543210\"")
    )
    error_message = "P10-LATE-01b: the runtime dashboard shows the graph target group's healthy hosts and response time."
  }
  assert {
    condition = alltrue([for k, m in { "graph-ecs-cpu" = "CPUUtilization", "graph-ecs-memory" = "MemoryUtilization" } :
      aws_cloudwatch_metric_alarm.this[k].metric_name == m && aws_cloudwatch_metric_alarm.this[k].namespace == "AWS/ECS" &&
      length(aws_cloudwatch_metric_alarm.this[k].dimensions) == 2 &&
      aws_cloudwatch_metric_alarm.this[k].dimensions["ClusterName"] == "scholarchain-course" &&
      aws_cloudwatch_metric_alarm.this[k].dimensions["ServiceName"] == "graph" &&
      aws_cloudwatch_metric_alarm.this[k].threshold == aws_cloudwatch_metric_alarm.this[trimprefix(k, "graph-")].threshold &&
      aws_cloudwatch_metric_alarm.this[k].statistic == "Average"
    ]) && length(aws_cloudwatch_metric_alarm.this) == 10
    error_message = "P10-LATE-01b: graph-ecs-cpu and graph-ecs-memory alarm on the graph service as ecs-cpu and ecs-memory do on the API (ten alarms)."
  }
}

# P13B-R5-07: the model-usage widget counts model_call records only, by provider, modelId and
# outcome, over the log groups of every task that can call a model (sorted, one SOURCE each).
run "model_call_widget" {
  command = plan
  assert {
    condition = length([for w in jsondecode(aws_cloudwatch_dashboard.runtime.dashboard_body).widgets : w
      if w.type == "log" && try(w.properties.query, "") == join("", [
        "SOURCE '/scholarchain-course/embedding' | SOURCE '/scholarchain-course/embedding-worker' | ",
        "SOURCE '/scholarchain-course/entity-resolution' | SOURCE '/scholarchain-course/loader' | SOURCE '/scholarchain-course/services' | ",
        "filter event = 'model_call' | stats sum(inputTokens) as inputTokens, sum(outputTokens) as outputTokens, ",
        "sum(estimatedCostUsd) as estimatedCostUsd, count(*) as requests by provider, modelId, outcome",
    ])]) == 1
    error_message = "P13B-R5-07: one log widget with the model_call query over the five task log groups."
  }
  assert {
    condition     = !strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "ispresent(inputTokens)") && !strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "by bin(1h)")
    error_message = "P13B-R5-07: the old token query (any record with token fields, summed across providers) is gone."
  }
}

run "model_call_log_groups_without_services_refused" {
  command = plan
  variables {
    model_call_log_groups = ["/scholarchain-course/loader", "/scholarchain-course/embedding-worker"]
  }
  expect_failures = [var.model_call_log_groups]
}

# P13B-B7-FOLLOW-02: the vector-call widget counts vector_call records only, by index, operation
# and outcome, over every log group that writes them (sorted, one SOURCE each); the old
# services-only "event like /vector/ ... by event, status" query is gone.
run "vector_call_widget" {
  command = plan
  assert {
    condition = length([for w in jsondecode(aws_cloudwatch_dashboard.runtime.dashboard_body).widgets : w
      if w.type == "log" && try(w.properties.query, "") == join("", [
        "SOURCE '/scholarchain-course/embedding-worker' | SOURCE '/scholarchain-course/loader' | SOURCE '/scholarchain-course/services' | ",
        "filter event = 'vector_call' | stats count(*) as calls, sum(resultCount) as results, avg(latencyMs) as avgMs, ",
        "pct(latencyMs, 95) as p95Ms by index, operation, outcome",
    ])]) == 1
    error_message = "P13B-B7-FOLLOW-02: one log widget with the vector_call query over the three vector_call log groups."
  }
  assert {
    condition     = !strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "event like /vector/") && !strcontains(aws_cloudwatch_dashboard.runtime.dashboard_body, "by event, status")
    error_message = "P13B-B7-FOLLOW-02: the old services-only vector query is gone."
  }
  assert {
    condition     = output.vector_call_log_groups == tolist(["/scholarchain-course/embedding-worker", "/scholarchain-course/loader", "/scholarchain-course/services"])
    error_message = "The vector_call_log_groups output is the sorted input."
  }
}

run "vector_call_log_groups_without_services_refused" {
  command = plan
  variables {
    vector_call_log_groups = ["/scholarchain-course/loader", "/scholarchain-course/embedding-worker"]
  }
  expect_failures = [var.vector_call_log_groups]
}

run "vector_call_log_groups_repeated_refused" {
  command = plan
  variables {
    vector_call_log_groups = ["/scholarchain-course/services", "/scholarchain-course/services"]
  }
  expect_failures = [var.vector_call_log_groups]
}
