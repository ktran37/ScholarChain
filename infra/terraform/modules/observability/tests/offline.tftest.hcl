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
