# One-off batch tasks with a SERVER-SIDE bound (P12-R3-04; README "Deploy order", "Deployment
# role"). scripts/run-batch-task.sh starts ONE execution of this Standard state machine; the
# deployment role can start and read executions, nothing else here. The state machine runs one
# Fargate task of a batch family (loader, embedding, entity-resolution) and stops it at its bound,
# whether or not the laptop that started it is still running:
#
#   Init -> Validate (input contract) -> RunTask (aws-sdk:ecs:runTask, request-response: the task
#   ARN is known at once) -> poll aws-sdk:ecs:describeTasks every 30 s -> STOPPED: exit code 0
#   succeeds, any other code fails; deadline (maxSeconds after RunTask) or a describe error:
#   aws-sdk:ecs:stopTask (with retries), then the execution fails. A RunTask error (or timeout)
#   looks the task up by StartedBy (the execution name) with ListTasks, up to 4 times 15 s apart
#   (ListTasks may not show a task at once), and stops it if one is found.
#
# What it cannot guarantee (P12-R4-02): if RunTask fails or times out AFTER ECS accepted the task
# and no ListTasks in that minute shows it, the execution fails with RunTaskFailed and the task
# runs without this bound; the failure cause says so, and the README tells the human to look for a
# task whose startedBy is the execution name.
#
# AWS SDK integration (P12-R4-03), not the optimized ecs:runTask: the SDK integration takes the
# RunTask API's own parameters, PascalCase (https://docs.aws.amazon.com/step-functions/latest/dg/supported-services-awssdk.html,
# "Using AWS SDK service integrations"), and RunTask has `count` and `startedBy`
# (https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_RunTask.html). The optimized
# integration's page lists no parameter set to check them against. Same IAM: ecs:RunTask and
# iam:PassRole.
#
# Why not ecs:runTask.sync with TimeoutSeconds: Step Functions cancels a .sync job on a best-effort
# basis when the execution is stopped or a Parallel or Map state fails; a Task state timeout is not
# among those cases (https://docs.aws.amazon.com/step-functions/latest/dg/connect-to-resource.html,
# "Run a Job (.sync)"), and on a timeout the task ARN is not in the error output, so the task could
# not be stopped. Here the stop is an explicit state that holds the ARN.
#
# Backstop: the execution's TimeoutSeconds is the hard bound plus a 600 s margin, but at least the
# longest RunTask-error path (4 lookups with their retries and waits, then a stop: 950 s) plus
# 60 s (P12-R5-04), so it is above both the deadline path (deadline + one poll + describe retries
# + stop retries) and the lookup path at every allowed bound. A human StopExecution (the
# deployment role cannot call it) does not stop the task: stop it with `aws ecs stop-task` (README).
#
# Fixed by Terraform, not by the caller: the task definition (and so the image, roles, CPU and
# memory), the container name, the subnets, the security group and the public IP setting. The
# caller gives only {family, taskDefinition (must equal Terraform's), command, maxSeconds}.
#
# Cost: Standard workflow state transitions only, about 6 per minute of task time while polling
# (Wait, describeTasks, Choice every 30 s), so about 360 per hour; at the public us-east-1 price of
# $0.025 per 1,000 transitions (4,000 free per month) that is about $0.01 per task-hour; $0 idle.
# Logging is ERROR level without execution data.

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
variable "tasks" {
  description = "Per batch family key: the task-definition family name (known at plan time), the Terraform task definition ARN (with revision), its container name and its network."
  type = map(object({
    family              = string
    task_definition_arn = string
    container_name      = string
    subnets             = list(string)
    security_groups     = list(string)
    assign_public_ip    = string
  }))
}
variable "passable_role_arns" {
  description = "The execution role and the batch task roles (RunTask passes them); never the runtime role."
  type        = list(string)
}
variable "max_task_seconds" {
  description = "Hard server-side bound on one batch task, in seconds (the caller's maxSeconds may not exceed it)."
  type        = number
  default     = 7200
  validation {
    condition     = var.max_task_seconds == floor(var.max_task_seconds) && var.max_task_seconds >= 60 && var.max_task_seconds <= 7200
    error_message = "max_task_seconds must be a whole number 60..7200."
  }
}

locals {
  state_machine_name  = "${var.name_prefix}-batch-task"
  state_machine_arn   = "arn:${var.partition}:states:${var.region}:${var.account_id}:stateMachine:${local.state_machine_name}"
  poll_seconds        = 30
  margin_seconds      = 600
  lookups             = 4
  lookup_wait_seconds = 15
  # P12-R5-04: worst case of each path, every attempt timing out (TimeoutSeconds x attempts plus
  # the Retry intervals 5, 10, 20, 40 s). The values mirror the states below; the offline test
  # recomputes both paths from the definition itself.
  run_task_worst = 60                        # RunTask: no Retry
  lookup_worst   = 30 * 4 + 5 + 10 + 20      # FindStartedTask: 1 + 3 retries
  describe_worst = 30 * 4 + 5 + 10 + 20      # DescribeTask: 1 + 3 retries
  stop_worst     = 30 * 5 + 5 + 10 + 20 + 40 # StopTask: 1 + 4 retries
  deadline_path  = local.run_task_worst + var.max_task_seconds + local.poll_seconds + local.describe_worst + local.stop_worst
  lookup_path    = local.run_task_worst + local.lookups * local.lookup_worst + (local.lookups - 1) * local.lookup_wait_seconds + local.stop_worst
  # The backstop covers both paths at every allowed bound: bound + 600 s, but never less than the
  # RunTask-error lookup path (950 s) plus 60 s. At the default 7200 s bound it is 7800 s.
  execution_timeout = max(var.max_task_seconds + local.margin_seconds, local.deadline_path + 60, local.lookup_path + 60)
  input             = "$states.context.Execution.Input"

  # Task-definition FAMILY ARNs (any revision of these families only). Built from the family
  # names, which are known at plan time, so an image_tag change (new revisions, unknown ARNs) does
  # not change this policy (P12-R4-01).
  family_arns = [for t in values(var.tasks) : "arn:${var.partition}:ecs:${var.region}:${var.account_id}:task-definition/${t.family}:*"]
  task_arns   = "arn:${var.partition}:ecs:${var.region}:${var.account_id}:task/${var.cluster_name}/*"
  in_cluster  = { ArnEquals = { "ecs:cluster" = var.cluster_arn } }

  # The per-family request parts, embedded in the definition as a JSONata object.
  task_map = jsonencode({ for k, t in var.tasks : k => {
    taskDefinition = t.task_definition_arn
    container      = t.container_name
    network        = { AwsvpcConfiguration = { Subnets = t.subnets, SecurityGroups = t.security_groups, AssignPublicIp = t.assign_public_ip } }
  } })
  task = "$lookup(${local.task_map}, ${local.input}.family)"

  # Input contract (built and checked again by scripts/run-batch-task.sh): exactly the keys family,
  # taskDefinition, command, maxSeconds; family is a key of the map and taskDefinition is
  # Terraform's ARN for it (so a record for an older revision fails here); command is 1..64
  # strings of 1..1024 characters whose first is the family itself (P13B-B7: the batch image runs
  # the fixed dispatcher BatchMain, whose first argument selects the job, so a family's task
  # definition and role only ever run that family's job); maxSeconds is a whole number
  # 60..max_task_seconds.
  validate = <<-EOT
    {% (
      $in := ${local.input};
      $t := ${local.task_map};
      $count($keys($in)) = 4
      and $type($in.family) = 'string' and $in.family in $keys($t)
      and $type($in.taskDefinition) = 'string' and $in.taskDefinition = $lookup($t, $in.family).taskDefinition
      and $type($in.command) = 'array' and $count($in.command) >= 1 and $count($in.command) <= 64
      and $count($in.command[$type($) != 'string' or $length($) < 1 or $length($) > 1024]) = 0
      and $in.command[0] = $in.family
      and $type($in.maxSeconds) = 'number' and $in.maxSeconds = $floor($in.maxSeconds)
      and $in.maxSeconds >= 60 and $in.maxSeconds <= ${var.max_task_seconds}
    ) %}
  EOT

  stop_catch = [{ ErrorEquals = ["States.ALL"], Next = "StopTask", Assign = { Failure = "{% $states.errorOutput %}" } }]

  definition = {
    Comment        = "ScholarChain one-off batch task with a server-side bound; stops every task whose ARN it knows"
    QueryLanguage  = "JSONata"
    TimeoutSeconds = local.execution_timeout
    StartAt        = "Init"
    States = {
      Init = {
        Type   = "Pass"
        Assign = { TaskArn = "", Failure = "", Deadline = 0, LastStatus = "", ExitCode = -1, StoppedReason = "", Lookups = 0 }
        Next   = "Validate"
      }
      Validate = {
        Type    = "Choice"
        Choices = [{ Condition = trimspace(local.validate), Next = "RunTask" }]
        Default = "InvalidInput"
      }
      InvalidInput = {
        Type  = "Fail"
        Error = "InvalidInput"
        Cause = "The execution input does not match the batch task input contract; no task was started."
      }
      RunTask = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::aws-sdk:ecs:runTask"
        TimeoutSeconds = 60
        Arguments = {
          Cluster              = var.cluster_arn
          TaskDefinition       = "{% ${local.task}.taskDefinition %}"
          LaunchType           = "FARGATE"
          Count                = 1
          StartedBy            = "{% $states.context.Execution.Name %}"
          NetworkConfiguration = "{% ${local.task}.network %}"
          Overrides            = "{% {'ContainerOverrides': [{'Name': ${local.task}.container, 'Command': ${local.input}.command}]} %}"
        }
        Assign = {
          TaskArn  = "{% $exists($states.result.Tasks[0].TaskArn) ? $states.result.Tasks[0].TaskArn : '' %}"
          Failure  = "{% $exists($states.result.Failures) ? $string($states.result.Failures) : '' %}"
          Deadline = "{% $millis() + ${local.input}.maxSeconds * 1000 %}"
        }
        Catch = [{ ErrorEquals = ["States.ALL"], Next = "FindStartedTask", Assign = { Failure = "{% $states.errorOutput %}" } }]
        Next  = "Started"
      }
      Started = {
        Type    = "Choice"
        Choices = [{ Condition = "{% $TaskArn != '' %}", Next = "WaitForTask" }]
        Default = "RunTaskFailed"
      }
      # RunTask failed or timed out: a task may still have started; it carries StartedBy = the
      # execution name. Looked up to local.lookups (4) times, local.lookup_wait_seconds (15) s
      # apart (P12-R4-02).
      FindStartedTask = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::aws-sdk:ecs:listTasks"
        TimeoutSeconds = 30
        Arguments      = { Cluster = var.cluster_arn, StartedBy = "{% $states.context.Execution.Name %}" }
        Retry          = [{ ErrorEquals = ["States.ALL"], IntervalSeconds = 5, MaxAttempts = 3, BackoffRate = 2 }]
        Assign         = { TaskArn = "{% $exists($states.result.TaskArns[0]) ? $states.result.TaskArns[0] : '' %}", Lookups = "{% $Lookups + 1 %}" }
        Catch          = [{ ErrorEquals = ["States.ALL"], Next = "StopIfStarted", Assign = { Lookups = "{% $Lookups + 1 %}" } }]
        Next           = "StopIfStarted"
      }
      StopIfStarted = {
        Type = "Choice"
        Choices = [
          { Condition = "{% $TaskArn != '' %}", Next = "StopTask" },
          { Condition = "{% $Lookups < ${local.lookups} %}", Next = "WaitBeforeLookup" },
        ]
        Default = "RunTaskFailed"
      }
      WaitBeforeLookup = {
        Type    = "Wait"
        Seconds = local.lookup_wait_seconds
        Next    = "FindStartedTask"
      }
      RunTaskFailed = {
        Type  = "Fail"
        Error = "RunTaskFailed"
        Cause = "{% 'no task was found after the RunTask error; if one started, find it by startedBy = ' & $states.context.Execution.Name & ' and stop it by hand: ' & $string($Failure) %}"
      }
      WaitForTask = {
        Type    = "Wait"
        Seconds = local.poll_seconds
        Next    = "DescribeTask"
      }
      DescribeTask = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::aws-sdk:ecs:describeTasks"
        TimeoutSeconds = 30
        Arguments      = { Cluster = var.cluster_arn, Tasks = "{% [$TaskArn] %}" }
        Retry          = [{ ErrorEquals = ["States.ALL"], IntervalSeconds = 5, MaxAttempts = 3, BackoffRate = 2 }]
        Assign = {
          LastStatus    = "{% $exists($states.result.Tasks[0].LastStatus) ? $states.result.Tasks[0].LastStatus : 'UNKNOWN' %}"
          ExitCode      = "{% $exists($states.result.Tasks[0].Containers[0].ExitCode) ? $states.result.Tasks[0].Containers[0].ExitCode : -1 %}"
          StoppedReason = "{% $exists($states.result.Tasks[0].StoppedReason) ? $states.result.Tasks[0].StoppedReason : '' %}"
        }
        Catch = local.stop_catch
        Next  = "TaskDone"
      }
      TaskDone = {
        Type = "Choice"
        Choices = [
          { Condition = "{% $LastStatus = 'STOPPED' and $ExitCode = 0 %}", Next = "Succeeded" },
          { Condition = "{% $LastStatus = 'STOPPED' %}", Next = "TaskFailed" },
          { Condition = "{% $millis() >= $Deadline %}", Next = "StopTask", Assign = { Failure = "{% 'bound reached: ' & $string(${local.input}.maxSeconds) & ' s after RunTask' %}" } },
        ]
        Default = "WaitForTask"
      }
      StopTask = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::aws-sdk:ecs:stopTask"
        TimeoutSeconds = 30
        Arguments      = { Cluster = var.cluster_arn, Task = "{% $TaskArn %}", Reason = "{% 'scholarchain batch-task bound: ' & $states.context.Execution.Name %}" }
        Retry          = [{ ErrorEquals = ["States.ALL"], IntervalSeconds = 5, MaxAttempts = 4, BackoffRate = 2 }]
        Catch          = [{ ErrorEquals = ["States.ALL"], Next = "StopFailed" }]
        Next           = "Stopped"
      }
      StopFailed = {
        Type  = "Fail"
        Error = "StopTaskFailed"
        Cause = "{% 'stop the task by hand (aws ecs stop-task) and check it: ' & $TaskArn %}"
      }
      Stopped = {
        Type  = "Fail"
        Error = "BatchTaskStopped"
        Cause = "{% $string($Failure) %}"
      }
      TaskFailed = {
        Type  = "Fail"
        Error = "TaskFailed"
        Cause = "{% 'exit code ' & $string($ExitCode) & ': ' & $StoppedReason %}"
      }
      Succeeded = {
        Type   = "Succeed"
        Output = "{% {'taskArn': $TaskArn, 'exitCode': $ExitCode, 'stoppedReason': $StoppedReason, 'family': ${local.input}.family} %}"
      }
    }
  }
}

# ------------------------------------------------------------------ Step Functions role
resource "aws_iam_role" "sfn" {
  name = "${var.name_prefix}-batch-task-sfn"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "states.amazonaws.com" }
      Action    = "sts:AssumeRole"
      Condition = { StringEquals = { "aws:SourceAccount" = var.account_id }, ArnLike = { "aws:SourceArn" = local.state_machine_arn } }
    }]
  })
}

# jsonencode (not a policy-document data source) so the offline tests check the real statements.
locals {
  sfn_statements = [
    # RunTask: request-response template of https://docs.aws.amazon.com/step-functions/latest/dg/connect-ecs.html
    # ("IAM policies for calling Amazon ECS/AWS Fargate"), limited to the batch families and this
    # cluster (ecs:cluster is a RunTask condition key,
    # https://docs.aws.amazon.com/service-authorization/latest/reference/list_amazonelasticcontainerservice.html).
    { Sid = "RunBatchTaskDefinitions", Effect = "Allow", Action = ["ecs:RunTask"], Resource = local.family_arns, Condition = local.in_cluster },
    # describeTasks and stopTask (the bound) on tasks of this cluster only: both have the task
    # resource type and the ecs:cluster condition key (same reference). This narrows ecs:StopTask
    # (P12-R3-06), which the deployment role no longer holds.
    { Sid = "ReadAndStopClusterTasks", Effect = "Allow", Action = ["ecs:DescribeTasks", "ecs:StopTask"], Resource = local.task_arns, Condition = local.in_cluster },
    # listTasks (find a task after a RunTask error); ListTasks has no task resource, only the
    # ecs:cluster condition key.
    { Sid = "ListClusterTasks", Effect = "Allow", Action = ["ecs:ListTasks"], Resource = "*", Condition = local.in_cluster },
    # RunTask passes the task definition's execution and task roles; batch roles only.
    {
      Sid       = "PassBatchRoles"
      Effect    = "Allow"
      Action    = ["iam:PassRole"]
      Resource  = var.passable_role_arns
      Condition = { StringEquals = { "iam:PassedToService" = "ecs-tasks.amazonaws.com" } }
    },
    # Log delivery actions for state machine logging have no resource-level permission.
    {
      Sid    = "StateMachineLogDelivery"
      Effect = "Allow"
      Action = [
        "logs:CreateLogDelivery", "logs:GetLogDelivery", "logs:UpdateLogDelivery", "logs:DeleteLogDelivery",
        "logs:ListLogDeliveries", "logs:PutResourcePolicy", "logs:DescribeResourcePolicies", "logs:DescribeLogGroups",
      ]
      Resource = "*"
    },
  ]
}

resource "aws_iam_role_policy" "sfn" {
  name   = "bounded-batch-task"
  role   = aws_iam_role.sfn.id
  policy = jsonencode({ Version = "2012-10-17", Statement = local.sfn_statements })
}

# ------------------------------------------------------------------ state machine
#trivy:ignore:AVD-AWS-0017
resource "aws_cloudwatch_log_group" "sfn" {
  name              = "/aws/vendedlogs/states/${local.state_machine_name}"
  retention_in_days = var.log_retention_days
}

resource "aws_sfn_state_machine" "batch" {
  name       = local.state_machine_name
  role_arn   = aws_iam_role.sfn.arn
  type       = "STANDARD"
  definition = jsonencode(local.definition)

  logging_configuration {
    log_destination        = "${aws_cloudwatch_log_group.sfn.arn}:*"
    include_execution_data = false
    level                  = "ERROR"
  }

  tracing_configuration {
    enabled = false
  }

  lifecycle {
    precondition {
      condition     = length(var.tasks) >= 1 && alltrue([for t in values(var.tasks) : can(regex(":task-definition/${t.family}:[0-9]+$", t.task_definition_arn))])
      error_message = "Every batch task needs a task definition ARN with a revision, of its own family."
    }
  }

  depends_on = [aws_iam_role_policy.sfn]
}

output "state_machine_arn" { value = aws_sfn_state_machine.batch.arn }
output "execution_arn_prefix" { value = replace(local.state_machine_arn, ":stateMachine:", ":execution:") }
output "sfn_role_arn" { value = aws_iam_role.sfn.arn }
output "sfn_policy" { value = aws_iam_role_policy.sfn.policy }
output "bounds" {
  value = {
    max_task_seconds          = var.max_task_seconds
    poll_seconds              = local.poll_seconds
    execution_timeout_seconds = local.execution_timeout
  }
}
