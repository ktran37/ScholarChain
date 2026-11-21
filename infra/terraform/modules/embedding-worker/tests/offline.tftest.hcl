# Offline plan of modules/embedding-worker with a mock AWS provider (no credentials, no AWS call),
# run by scripts/test/test-terraform-offline.sh. Covers item 23: queue and DLQ attributes, the
# worker service at 0, step scaling 0 -> 1 -> max_workers -> 0 that never lowers capacity while
# the queue is busy (P12-R2-02), the DLQ alarm, the IAM split, and the real queue-policy statements
# (P12-R2-05; the policies are jsonencode, nothing is mocked away).

mock_provider "aws" {
  override_during = plan
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::111122223333:role/mock-role" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:/mock" }
  }
  mock_resource "aws_ecs_task_definition" {
    defaults = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/mock:1" }
  }
}

# Distinct ARNs, so the tests can tell the queues and the roles apart.
override_resource {
  target          = aws_sqs_queue.jobs
  override_during = plan
  values          = { arn = "arn:aws:sqs:us-east-1:111122223333:scholarchain-course-embedding-jobs", id = "https://sqs.us-east-1.amazonaws.com/111122223333/scholarchain-course-embedding-jobs" }
}
override_resource {
  target          = aws_sqs_queue.dlq
  override_during = plan
  values          = { arn = "arn:aws:sqs:us-east-1:111122223333:scholarchain-course-embedding-jobs-dlq", id = "https://sqs.us-east-1.amazonaws.com/111122223333/scholarchain-course-embedding-jobs-dlq" }
}
override_resource {
  target          = aws_iam_role.submitter
  override_during = plan
  values          = { arn = "arn:aws:iam::111122223333:role/scholarchain-course-embedding-job-submitter" }
}
override_resource {
  target          = aws_iam_role.worker
  override_during = plan
  values          = { arn = "arn:aws:iam::111122223333:role/scholarchain-course-embedding-worker-task" }
}
override_resource {
  target          = aws_appautoscaling_policy.start
  override_during = plan
  values          = { arn = "arn:aws:autoscaling:us-east-1:111122223333:scalingPolicy:0001:resource/ecs/service/c/s:policyName/start" }
}
override_resource {
  target          = aws_appautoscaling_policy.backlog
  override_during = plan
  values          = { arn = "arn:aws:autoscaling:us-east-1:111122223333:scalingPolicy:0002:resource/ecs/service/c/s:policyName/backlog" }
}
override_resource {
  target          = aws_appautoscaling_policy.scale_in
  override_during = plan
  values          = { arn = "arn:aws:autoscaling:us-east-1:111122223333:scalingPolicy:0003:resource/ecs/service/c/s:policyName/scale-in" }
}

variables {
  name_prefix          = "scholarchain-course"
  account_id           = "111122223333"
  partition            = "aws"
  region               = "us-east-1"
  log_retention_days   = 3
  cluster_arn          = "arn:aws:ecs:us-east-1:111122223333:cluster/scholarchain-course"
  cluster_name         = "scholarchain-course"
  public_subnet_ids    = ["subnet-0000000000000000a", "subnet-0000000000000000b"]
  security_group_id    = "sg-0000000000000000e"
  batch_repository_arn = "arn:aws:ecr:us-east-1:111122223333:repository/scholarchain-course/batch"
  worker_image         = "111122223333.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/batch:0123456789abcdef0123456789abcdef01234567"
  worker_command       = []
  cpu_architecture     = "ARM64"
  worker_cpu           = 256
  worker_memory        = 1024
  config_env           = { SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS = "4" }
  # P13B-R3-06: modules/runtime task_model_env["embedding"] (role_secrets embedding = ["voyage"]).
  model_env = {
    SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
    SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:voyage"
  }
  vector_index_arns          = ["arn:aws:s3vectors:us-east-1:111122223333:bucket/v/index/i"]
  rag_bucket_arn             = "arn:aws:s3:::rag"
  curated_bucket_arn         = "arn:aws:s3:::curated"
  run_ledger_table_arn       = "arn:aws:dynamodb:us-east-1:111122223333:table/run-ledger"
  max_workers                = 2
  visibility_timeout_seconds = 300
  scale_out_backlog          = 100
  scale_in_minutes           = 5
  alerts_topic_arn           = "arn:aws:sns:us-east-1:111122223333:alerts"
  bedrock_statement          = []
}

run "queues" {
  command = plan
  assert {
    condition = (
      aws_sqs_queue.jobs.message_retention_seconds == 345600 && aws_sqs_queue.jobs.sqs_managed_sse_enabled == true &&
      aws_sqs_queue.jobs.visibility_timeout_seconds == 300 && aws_sqs_queue.jobs.receive_wait_time_seconds == 20
    )
    error_message = "Item 23: 4-day retention, SQS-managed SSE, visibility timeout from the variable, long polling."
  }
  assert {
    condition     = jsondecode(aws_sqs_queue.jobs.redrive_policy).maxReceiveCount == 3 && jsondecode(aws_sqs_queue.jobs.redrive_policy).deadLetterTargetArn == aws_sqs_queue.dlq.arn
    error_message = "Item 23: redrive to the DLQ after 3 receives."
  }
  assert {
    condition     = aws_sqs_queue.dlq.sqs_managed_sse_enabled == true && aws_sqs_queue.dlq.message_retention_seconds > aws_sqs_queue.jobs.message_retention_seconds
    error_message = "The DLQ is encrypted and keeps messages longer than the source queue."
  }
  assert {
    condition     = jsondecode(aws_sqs_queue_redrive_allow_policy.dlq.redrive_allow_policy).redrivePermission == "byQueue"
    error_message = "Only the job queue may redrive into the DLQ."
  }
}

# P12-R2-05: the queue policies' real statements.
run "queue_policies" {
  command = plan
  # try(..., false): the statements have different shapes, and HCL's && does not short-circuit.
  assert {
    condition = length([for s in jsondecode(aws_sqs_queue_policy.jobs.policy).Statement : s
      if try(s.Effect == "Deny" && s.Principal == "*" && s.Action == "sqs:SendMessage" && s.Resource == aws_sqs_queue.jobs.arn
    && s.Condition.ArnNotEquals["aws:PrincipalArn"] == aws_iam_role.submitter.arn, false)]) == 1
    error_message = "Job queue: SendMessage is denied to every principal except the submitter role."
  }
  assert {
    condition = length([for s in jsondecode(aws_sqs_queue_policy.jobs.policy).Statement : s
      if try(s.Effect == "Deny" && s.Principal == "*" && toset(s.Action) == toset(["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility"])
    && s.Resource == aws_sqs_queue.jobs.arn && s.Condition.ArnNotEquals["aws:PrincipalArn"] == aws_iam_role.worker.arn, false)]) == 1
    error_message = "Job queue: Receive/Delete/ChangeMessageVisibility are denied to every principal except the worker role."
  }
  assert {
    condition = alltrue([for p in [aws_sqs_queue_policy.jobs.policy, aws_sqs_queue_policy.dlq.policy] :
      length([for s in jsondecode(p).Statement : s
    if try(s.Effect == "Deny" && s.Action == "sqs:*" && s.Condition.Bool["aws:SecureTransport"] == "false", false)]) == 1])
    error_message = "Both queues deny every non-TLS request."
  }
  assert {
    condition = length([for s in jsondecode(aws_sqs_queue_policy.dlq.policy).Statement : s
      if try(s.Effect == "Deny" && toset(s.Action) == toset(["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility"])
    && s.Resource == aws_sqs_queue.dlq.arn && s.Condition.ArnNotEquals["aws:PrincipalArn"] == aws_iam_role.worker.arn, false)]) == 1
    error_message = "DLQ: the consume actions are denied to every principal except the worker role."
  }
  assert {
    condition     = length([for s in jsondecode(aws_sqs_queue_policy.dlq.policy).Statement : s if s.Action == "sqs:SendMessage"]) == 0
    error_message = "DLQ: no SendMessage deny (SQS redrive delivers to it; send stays IAM-only, no role may send to it)."
  }
  assert {
    condition     = length([for s in jsondecode(aws_sqs_queue_policy.jobs.policy).Statement : s if s.Effect == "Allow"]) == 0 && length([for s in jsondecode(aws_sqs_queue_policy.dlq.policy).Statement : s if s.Effect == "Allow"]) == 0
    error_message = "The queue policies only deny; access comes from the two roles' IAM policies."
  }
}

run "worker_service_and_scaling" {
  command = plan
  assert {
    condition     = aws_ecs_service.worker.desired_count == 0 && aws_appautoscaling_target.worker.min_capacity == 0 && aws_appautoscaling_target.worker.max_capacity == 2
    error_message = "Item 23/29: the worker starts at 0 and scales 0..max_workers."
  }
  assert {
    condition = (
      one(aws_appautoscaling_policy.start.step_scaling_policy_configuration).adjustment_type == "ChangeInCapacity" &&
      alltrue([for s in one(aws_appautoscaling_policy.start.step_scaling_policy_configuration).step_adjustment : s.scaling_adjustment == 1])
    )
    error_message = "Start policy: +1 worker (0 -> 1), never an absolute count."
  }
  assert {
    condition = (
      one(aws_appautoscaling_policy.backlog.step_scaling_policy_configuration).adjustment_type == "ExactCapacity" &&
      alltrue([for s in one(aws_appautoscaling_policy.backlog.step_scaling_policy_configuration).step_adjustment : s.scaling_adjustment == var.max_workers])
    )
    error_message = "Backlog policy: exactly max_workers (1 -> 2 with this test's max_workers = 2)."
  }
  assert {
    condition = (
      aws_cloudwatch_metric_alarm.start.alarm_actions == toset([aws_appautoscaling_policy.start.arn]) &&
      length([for q in aws_cloudwatch_metric_alarm.start.metric_query : q if q.expression == "IF(FILL(visible, 0) > 0 AND FILL(live, 0) < 1, 1, 0)"]) == 1 &&
      length([for q in aws_cloudwatch_metric_alarm.start.metric_query : q if try(one(q.metric).metric_name, "") == "LiveTaskCount" && try(one(q.metric).namespace, "") == "AWS/ECS"]) == 1
    )
    error_message = "Start alarm: messages visible and no live worker (AWS/ECS LiveTaskCount)."
  }
  assert {
    condition = (
      aws_cloudwatch_metric_alarm.backlog.alarm_actions == toset([aws_appautoscaling_policy.backlog.arn]) &&
      aws_cloudwatch_metric_alarm.backlog.metric_name == "ApproximateNumberOfMessagesVisible" && aws_cloudwatch_metric_alarm.backlog.threshold == 100 &&
      aws_cloudwatch_metric_alarm.backlog.comparison_operator == "GreaterThanOrEqualToThreshold"
    )
    error_message = "Backlog alarm: visible >= scale_out_backlog."
  }
  assert {
    condition = (
      aws_cloudwatch_metric_alarm.empty.alarm_actions == toset([aws_appautoscaling_policy.scale_in.arn]) &&
      aws_cloudwatch_metric_alarm.empty.evaluation_periods == 5 && aws_cloudwatch_metric_alarm.empty.treat_missing_data == "breaching" &&
      aws_cloudwatch_metric_alarm.empty.comparison_operator == "LessThanOrEqualToThreshold" && aws_cloudwatch_metric_alarm.empty.threshold == 0 &&
      length([for q in aws_cloudwatch_metric_alarm.empty.metric_query : q if q.expression == "visible + inflight"]) == 1 &&
      one(aws_appautoscaling_policy.scale_in.step_scaling_policy_configuration).adjustment_type == "ExactCapacity" &&
      alltrue([for s in one(aws_appautoscaling_policy.scale_in.step_scaling_policy_configuration).step_adjustment : s.scaling_adjustment == 0])
    )
    error_message = "Scale-in to 0 only when nothing is visible or in flight for scale_in_minutes."
  }
  assert {
    condition     = aws_cloudwatch_metric_alarm.dlq.threshold == 0 && aws_cloudwatch_metric_alarm.dlq.comparison_operator == "GreaterThanThreshold" && aws_cloudwatch_metric_alarm.dlq.alarm_actions == toset([var.alerts_topic_arn])
    error_message = "Item 23: alarm when the DLQ has any message."
  }
}

# P12-R2-02: from every current count c (0..max_workers), every policy that can fire while the
# queue holds a message (start, backlog) leaves at least c workers: ChangeInCapacity +k with k > 0
# gives min(c + k, max) >= c, ExactCapacity v gives v >= c only if v == max_workers. So a 2-worker
# state with a non-empty queue is never lowered; only the empty-queue policy lowers capacity.
run "busy_queue_never_lowers_capacity" {
  command = plan
  assert {
    condition = alltrue(flatten([
      for c in range(0, var.max_workers + 1) : [
        for p in [aws_appautoscaling_policy.start, aws_appautoscaling_policy.backlog] : [
          for s in one(p.step_scaling_policy_configuration).step_adjustment :
          (one(p.step_scaling_policy_configuration).adjustment_type == "ChangeInCapacity" ? min(c + s.scaling_adjustment, var.max_workers) : s.scaling_adjustment) >= c
        ]
      ]
    ]))
    error_message = "A policy that fires while messages are waiting would lower the worker count."
  }
  assert {
    condition     = alltrue([for a in [aws_cloudwatch_metric_alarm.start, aws_cloudwatch_metric_alarm.backlog] : !contains(a.alarm_actions, aws_appautoscaling_policy.scale_in.arn)])
    error_message = "The scale-in policy is attached only to the empty-queue alarm."
  }
}

# P12-R3-02: one visible message with a worker that is starting (not yet in LiveTaskCount) does not
# reach 2. Model, from the Application Auto Scaling step-scaling cooldown rule (cited in main.tf):
# the start alarm stays in ALARM for at most worker_live_delay_bound_seconds; the start policy acts
# at t = 0 and again only when a cooldown ends while the alarm is still in ALARM, so it acts
# ceil(bound / cooldown) times. One message is below the backlog threshold, so the backlog policy
# never acts. max_workers = 3 is the case with the most room to climb.
run "one_message_with_a_starting_worker_stays_at_one" {
  command = plan
  variables {
    max_workers = 3
  }
  assert {
    condition = min(
      ceil(var.worker_live_delay_bound_seconds / one(aws_appautoscaling_policy.start.step_scaling_policy_configuration).cooldown)
      * one(one(aws_appautoscaling_policy.start.step_scaling_policy_configuration).step_adjustment).scaling_adjustment,
      var.max_workers
    ) == 1
    error_message = "One message would start more than one worker before the first is live: the start cooldown is shorter than the live-delay bound."
  }
  assert {
    condition     = aws_cloudwatch_metric_alarm.backlog.threshold > 1 && aws_cloudwatch_metric_alarm.backlog.comparison_operator == "GreaterThanOrEqualToThreshold"
    error_message = "One visible message must stay below the backlog threshold (1 -> max_workers only at scale_out_backlog)."
  }
  assert {
    condition     = one(aws_appautoscaling_policy.start.step_scaling_policy_configuration).cooldown == 300
    error_message = "The start cooldown defaults to 300 s (P12-R3-02)."
  }
}

run "start_cooldown_below_the_live_delay_bound_is_rejected" {
  command = plan
  variables {
    worker_live_delay_bound_seconds = 300
  }
  expect_failures = [aws_appautoscaling_policy.start]
}

run "start_cooldown_above_the_scale_in_window_is_rejected" {
  command = plan
  variables {
    scale_in_minutes = 4
  }
  expect_failures = [aws_appautoscaling_policy.start]
}

run "the_old_60_second_cooldown_is_rejected" {
  command = plan
  variables {
    start_cooldown_seconds = 60
  }
  expect_failures = [var.start_cooldown_seconds]
}

run "single_worker_bound" {
  command = plan
  variables {
    max_workers = 1
  }
  assert {
    condition     = aws_appautoscaling_target.worker.max_capacity == 1 && alltrue([for s in one(aws_appautoscaling_policy.backlog.step_scaling_policy_configuration).step_adjustment : s.scaling_adjustment == 1])
    error_message = "max_workers bounds every step."
  }
}

run "iam_split" {
  command = plan
  assert {
    condition = (
      length(jsondecode(aws_iam_role_policy.submitter.policy).Statement) == 1 &&
      jsondecode(aws_iam_role_policy.submitter.policy).Statement[0].Action == "sqs:SendMessage" &&
      jsondecode(aws_iam_role_policy.submitter.policy).Statement[0].Resource == aws_sqs_queue.jobs.arn
    )
    error_message = "Item 23: the submitter may only SendMessage, only to the job queue."
  }
  assert {
    condition = toset(flatten([for s in jsondecode(aws_iam_role_policy.worker.policy).Statement :
    [for a in flatten([s.Action]) : a if startswith(a, "sqs:")]])) == toset(["sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility"])
    error_message = "Item 23: the worker's only SQS actions are Receive, Delete and ChangeMessageVisibility."
  }
  assert {
    condition     = alltrue([for s in jsondecode(aws_iam_role_policy.worker.policy).Statement : !contains(flatten([s.Action]), "s3:PutObject")])
    error_message = "The worker does not write S3 (the loader is the only embedding-cache writer)."
  }
  # P15-WO-24 (security change approved by the human, 2026-11-21): `aws login` sessions never carry
  # aws:MultiFactorAuthPresent, so the trust names the human's admin role exactly, without the
  # account root and without an MFA condition; the ecs-tasks statement and the session bound stay.
  assert {
    condition = (
      length(jsondecode(aws_iam_role.submitter.assume_role_policy).Statement) == 2 &&
      jsondecode(aws_iam_role.submitter.assume_role_policy).Statement[1] == {
        Sid       = "HumanAdminRole"
        Effect    = "Allow"
        Principal = { AWS = "arn:aws:iam::111122223333:role/managed/AccountFullAccessRole" }
        Action    = "sts:AssumeRole"
      }
    )
    error_message = "The submitter's human trust must name exactly arn:aws:iam::<account>:role/managed/AccountFullAccessRole (P15-WO-24a: the role's IAM path), with no condition."
  }
  assert {
    condition = (
      !strcontains(aws_iam_role.submitter.assume_role_policy, ":root") &&
      !strcontains(aws_iam_role.submitter.assume_role_policy, "MultiFactorAuthPresent") &&
      !strcontains(aws_iam_role.submitter.assume_role_policy, "*")
    )
    error_message = "The submitter trust must not name the account root, an MFA condition or a wildcard."
  }
  assert {
    condition = (
      jsondecode(aws_iam_role.submitter.assume_role_policy).Statement[0] == {
        Effect    = "Allow"
        Principal = { Service = "ecs-tasks.amazonaws.com" }
        Action    = "sts:AssumeRole"
        Condition = { StringEquals = { "aws:SourceAccount" = "111122223333" } }
      } &&
      aws_iam_role.submitter.max_session_duration == 3600
    )
    error_message = "The ecs-tasks statement and the one-hour session bound of the submitter must not change."
  }
}

run "submitter_human_role_wildcard_refused" {
  command = plan
  variables {
    submitter_human_role_name = "*"
  }
  expect_failures = [var.submitter_human_role_name]
}

# P15-WO-24a: a valid IAM path is accepted and rendered into the principal ARN.
run "submitter_human_role_path_accepted_and_rendered" {
  command = plan
  variables {
    submitter_human_role_path = "/a/b-c/"
    submitter_human_role_name = "Admin"
  }
  assert {
    condition     = jsondecode(aws_iam_role.submitter.assume_role_policy).Statement[1].Principal.AWS == "arn:aws:iam::111122223333:role/a/b-c/Admin"
    error_message = "The submitter principal must be arn:<partition>:iam::<account>:role<path><name>."
  }
}

run "submitter_human_role_path_without_leading_slash_refused" {
  command = plan
  variables {
    submitter_human_role_path = "managed/"
  }
  expect_failures = [var.submitter_human_role_path]
}

run "submitter_human_role_path_wildcard_refused" {
  command = plan
  variables {
    submitter_human_role_path = "/*/"
  }
  expect_failures = [var.submitter_human_role_path]
}

run "worker_task" {
  command = plan
  assert {
    condition = (
      !contains(keys(jsondecode(aws_ecs_task_definition.worker.container_definitions)[0]), "command") &&
      jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].image == var.worker_image
    )
    error_message = "Item 23: image from the variable, no command by default."
  }
  # P13B-R2-01: the SCHOLARCHAIN_QUEUES_* names, embeddingProvider voyage and the Voyage key ID
  # (the worker role's one secret read); nothing else of these families.
  assert {
    condition = {
      for e in jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].environment : e.name => e.value
      if can(regex("^SCHOLARCHAIN_(SECRETS_|QUEUES_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", e.name))
      } == {
      SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL       = "https://sqs.us-east-1.amazonaws.com/111122223333/scholarchain-course-embedding-jobs"
      SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL         = "https://sqs.us-east-1.amazonaws.com/111122223333/scholarchain-course-embedding-jobs-dlq"
      SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:voyage"
    }
    error_message = "P13B-R2-01: queue URLs under SCHOLARCHAIN_QUEUES_*, embeddingProvider voyage and the Voyage key ID only."
  }
  assert {
    condition = toset([for e in jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].environment : e.value if endswith(e.name, "_SECRET_ID")]) == toset(flatten([
      for s in jsondecode(aws_iam_role_policy.worker.policy).Statement : flatten([s.Resource]) if contains(flatten([s.Action]), "secretsmanager:GetSecretValue")
    ]))
    error_message = "The worker carries exactly the key IDs of the secrets its role may read."
  }
  assert {
    condition = alltrue([for e in jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].environment :
      e.name != "SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID" && !contains(["EMBEDDING_QUEUE_URL", "EMBEDDING_DLQ_URL"], e.name) &&
      !startswith(e.name, "SCHOLARCHAIN_AWS_ENDPOINTS_") && !endswith(e.name, "_BASE_URL") &&
      !can(regex("(?i)://(localhost|127\\.0\\.0\\.1)([:/]|$)", e.value))
    ])
    error_message = "No modelEndpointSecretId, old queue names, endpoint override, base URL or localhost URL."
  }
  # P13B-R3-05: no AWS SDK endpoint override and no JVM option variable (the worker sets none).
  assert {
    condition = alltrue([for e in jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].environment :
      !can(regex("(?i)^AWS_ENDPOINT_URL($|_)", e.name)) && !contains(["JAVA_TOOL_OPTIONS", "JAVA_OPTS", "JDK_JAVA_OPTIONS"], upper(e.name)) &&
      !can(regex("-Daws\\.", e.value))
    ])
    error_message = "P13B-R3-05: the worker sets no AWS_ENDPOINT_URL*, no JAVA_TOOL_OPTIONS / JAVA_OPTS / JDK_JAVA_OPTIONS and no -Daws.* property."
  }
  # P13B-R3-06: the environment's key IDs and provider switches are model_env, and the
  # ReadEmbeddingSecret grant is exactly model_env's key IDs.
  assert {
    condition = tomap({
      for e in jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].environment : e.name => e.value
      if can(regex("^SCHOLARCHAIN_(SECRETS_|MODELS_LLM_PROVIDER$|MODELS_EMBEDDING_PROVIDER$)", e.name))
      }) == var.model_env && toset([for s in jsondecode(aws_iam_role_policy.worker.policy).Statement : s if s.Sid == "ReadEmbeddingSecret"][0].Resource) == toset([
      for k, v in var.model_env : v if endswith(k, "_SECRET_ID")
    ])
    error_message = "P13B-R3-06: the worker's key IDs and its secret grant must both come from model_env."
  }
  assert {
    condition     = output.worker_environment["SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL"] == aws_sqs_queue.jobs.id
    error_message = "The worker_environment output is the task environment."
  }
}

run "worker_command_variable" {
  command = plan
  variables {
    # P13B-B6 BatchMain embedding arguments (P13B-B7-FOLLOW-02).
    worker_command = ["embedding", "--max-receives", "5", "--max-messages", "50", "--visibility-timeout-seconds", "300"]
  }
  assert {
    condition     = jsondecode(aws_ecs_task_definition.worker.container_definitions)[0].command == ["embedding", "--max-receives", "5", "--max-messages", "50", "--visibility-timeout-seconds", "300"]
    error_message = "Item 23: the command comes from the variable."
  }
  assert {
    condition     = tolist(output.worker_command) == tolist(var.worker_command) && output.max_workers == var.max_workers
    error_message = "P13B-B7-FOLLOW-02: the worker_command and max_workers outputs are the task definition's command and the scaling maximum."
  }
}

# P13B-B7-FOLLOW-02: the per-receive visibility timeout in the command equals the queue's.
run "worker_command_visibility_differs_from_queue_refused" {
  command = plan
  variables {
    worker_command = ["embedding", "--max-receives", "5", "--max-messages", "50", "--visibility-timeout-seconds", "120"]
  }
  expect_failures = [aws_ecs_task_definition.worker]
}

run "worker_command_visibility_without_value_refused" {
  command = plan
  variables {
    worker_command = ["embedding", "--max-receives", "5", "--max-messages", "50", "--visibility-timeout-seconds"]
  }
  expect_failures = [aws_ecs_task_definition.worker]
}

# P13B-R1-06/B7: the batch image runs BatchMain; the worker's command starts with its family.
run "worker_command_not_the_embedding_family_refused" {
  command = plan
  variables {
    worker_command = ["java", "-cp", "/app/batch.jar", "org.example.Worker"]
  }
  expect_failures = [var.worker_command]
}

run "worker_provider_switch_in_common_env_refused" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER = "voyage" }
  }
  expect_failures = [var.config_env]
}

run "worker_localhost_queue_refused" {
  command = plan
  variables {
    config_env = { SCHOLARCHAIN_STORAGE_RAW_BUCKET = "http://127.0.0.1:4566/000000000000/q" }
  }
  expect_failures = [var.config_env]
}

# P13B-R3-05: names outside SCHOLARCHAIN_* that the AWS SDK or the JVM reads.
run "worker_aws_endpoint_url_refused" {
  command = plan
  variables {
    config_env = { AWS_ENDPOINT_URL = "https://sqs.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "worker_aws_endpoint_url_service_refused" {
  command = plan
  variables {
    config_env = { AWS_ENDPOINT_URL_SQS = "https://sqs.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "worker_java_tool_options_refused" {
  command = plan
  variables {
    config_env = { JAVA_TOOL_OPTIONS = "-Daws.endpointUrl=https://sqs.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "worker_java_opts_refused" {
  command = plan
  variables {
    config_env = { JAVA_OPTS = "-Daws.endpointUrl=https://sqs.example.invalid" }
  }
  expect_failures = [var.config_env]
}

run "worker_jdk_java_options_refused" {
  command = plan
  variables {
    config_env = { JDK_JAVA_OPTIONS = "-Daws.endpointUrl=https://sqs.example.invalid" }
  }
  expect_failures = [var.config_env]
}

# P13B-R3-06: model_env holds only key IDs (Secrets Manager ARNs) and provider switches.
run "worker_model_env_other_name_refused" {
  command = plan
  variables {
    model_env = {
      SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:voyage"
      AWS_ENDPOINT_URL                              = "https://sqs.example.invalid"
    }
  }
  expect_failures = [var.model_env]
}

run "worker_model_env_endpoint_secret_refused" {
  command = plan
  variables {
    model_env = {
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:voyage"
      SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID = "arn:aws:secretsmanager:us-east-1:111122223333:secret:b"
    }
  }
  expect_failures = [var.model_env]
}

run "worker_model_env_empty_key_id_refused" {
  command = plan
  variables {
    model_env = {
      SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER        = "voyage"
      SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID = ""
    }
  }
  expect_failures = [var.model_env]
}

run "worker_model_env_without_key_id_refused" {
  command = plan
  variables {
    model_env = { SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER = "voyage" }
  }
  expect_failures = [var.model_env]
}
