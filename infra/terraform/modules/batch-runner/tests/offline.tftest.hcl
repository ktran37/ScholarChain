# Offline plan of modules/batch-runner with a mock AWS provider (no credentials, no AWS call), run
# by scripts/test/test-terraform-offline.sh. P12-R3-04: the one-off batch task bound is held by the
# state machine (server side): request-response RunTask, a deadline checked on every poll, an
# explicit StopTask on the deadline and on every error after the task started, and an execution
# timeout above the longest path. P12-R3-06: ecs:StopTask is limited to this cluster's tasks. The
# definition and the policy are jsonencode, so these are the real documents.

mock_provider "aws" {
  override_during = plan
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::111122223333:role/scholarchain-course-batch-task-sfn" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:/aws/vendedlogs/states/scholarchain-course-batch-task" }
  }
  mock_resource "aws_sfn_state_machine" {
    defaults = { arn = "arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-batch-task" }
  }
}

variables {
  name_prefix        = "scholarchain-course"
  account_id         = "111122223333"
  partition          = "aws"
  region             = "us-east-1"
  log_retention_days = 3
  cluster_arn        = "arn:aws:ecs:us-east-1:111122223333:cluster/scholarchain-course"
  cluster_name       = "scholarchain-course"
  passable_role_arns = [
    "arn:aws:iam::111122223333:role/scholarchain-course-ecs-execution",
    "arn:aws:iam::111122223333:role/scholarchain-course-loader-task",
  ]
  tasks = {
    loader = {
      family              = "scholarchain-course-loader"
      task_definition_arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:3"
      container_name      = "loader"
      subnets             = ["subnet-0000000000000000a"]
      security_groups     = ["sg-0000000000000000c"]
      assign_public_ip    = "ENABLED"
    }
    embedding = {
      family              = "scholarchain-course-embedding"
      task_definition_arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-embedding:4"
      container_name      = "embedding"
      subnets             = ["subnet-0000000000000000a"]
      security_groups     = ["sg-0000000000000000d"]
      assign_public_ip    = "ENABLED"
    }
  }
}

run "server_side_bound" {
  command = plan
  assert {
    condition     = jsondecode(aws_sfn_state_machine.batch.definition).QueryLanguage == "JSONata" && aws_sfn_state_machine.batch.type == "STANDARD"
    error_message = "A Standard JSONata state machine."
  }
  assert {
    condition     = jsondecode(aws_sfn_state_machine.batch.definition).TimeoutSeconds == 7200 + 600
    error_message = "Execution backstop: the hard bound plus a 600 s margin."
  }
  assert {
    condition = (
      jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Resource == "arn:aws:states:::aws-sdk:ecs:runTask" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments.LaunchType == "FARGATE" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments.Count == 1 &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments.Cluster == var.cluster_arn
    )
    error_message = "RunTask is request-response (the task ARN at once), one Fargate task, this cluster."
  }
  assert {
    condition = length([for k, s in jsondecode(aws_sfn_state_machine.batch.definition).States : k
    if try(endswith(s.Resource, ".sync"), false)]) == 0
    error_message = "No .sync integration: a Task timeout would not stop the ECS task."
  }
  assert {
    condition = length([for c in jsondecode(aws_sfn_state_machine.batch.definition).States.TaskDone.Choices : c
    if c.Condition == "{% $millis() >= $Deadline %}" && c.Next == "StopTask"]) == 1
    error_message = "Every poll checks the deadline and goes to StopTask when it has passed."
  }
  assert {
    condition     = jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Assign.Deadline == "{% $millis() + $states.context.Execution.Input.maxSeconds * 1000 %}"
    error_message = "The deadline is maxSeconds after RunTask."
  }
  assert {
    condition = (
      jsondecode(aws_sfn_state_machine.batch.definition).States.DescribeTask.Catch[0].Next == "StopTask" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.DescribeTask.Catch[0].ErrorEquals == ["States.ALL"] &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Catch[0].Next == "FindStartedTask" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopIfStarted.Choices[0].Next == "StopTask"
    )
    error_message = "After a task may have started, every error path stops it."
  }
  assert {
    condition = (
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Resource == "arn:aws:states:::aws-sdk:ecs:stopTask" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Arguments.Task == "{% $TaskArn %}" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Retry[0].MaxAttempts >= 3 &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Next == "Stopped" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.Stopped.Type == "Fail"
    )
    error_message = "StopTask stops the started task with retries, and the execution then fails."
  }
  assert {
    condition = alltrue([for k, s in jsondecode(aws_sfn_state_machine.batch.definition).States :
    try(s.TimeoutSeconds > 0 && s.TimeoutSeconds <= 60, false) if s.Type == "Task"])
    error_message = "Every Task state has a short TimeoutSeconds."
  }
  # Longest path after the deadline: one wait, a describe with its retries, a stop with its retries.
  assert {
    condition = (
      60 + 30 + (30 * 4 + 5 + 10 + 20) + (30 * 5 + 5 + 10 + 20 + 40)
      < jsondecode(aws_sfn_state_machine.batch.definition).TimeoutSeconds - var.max_task_seconds
    )
    error_message = "The execution backstop must not fire before the deadline path has stopped the task."
  }
  assert {
    condition     = jsondecode(aws_sfn_state_machine.batch.definition).States.TaskDone.Choices[0].Condition == "{% $LastStatus = 'STOPPED' and $ExitCode = 0 %}"
    error_message = "Success only for a stopped task with exit code 0."
  }
  assert {
    condition     = one(aws_sfn_state_machine.batch.logging_configuration).level == "ERROR" && one(aws_sfn_state_machine.batch.logging_configuration).include_execution_data == false
    error_message = "ERROR-level logging without execution data (the command is not logged)."
  }
}

run "fixed_by_terraform" {
  command = plan
  assert {
    condition     = strcontains(jsondecode(aws_sfn_state_machine.batch.definition).States.Validate.Choices[0].Condition, "$in.taskDefinition = $lookup($t, $in.family).taskDefinition")
    error_message = "The input's task definition must equal Terraform's (a record for an older revision fails)."
  }
  assert {
    condition     = strcontains(jsondecode(aws_sfn_state_machine.batch.definition).States.Validate.Choices[0].Condition, "$in.maxSeconds <= 7200") && strcontains(jsondecode(aws_sfn_state_machine.batch.definition).States.Validate.Choices[0].Condition, "$count($keys($in)) = 4")
    error_message = "maxSeconds is bounded server side, and no extra input key is accepted."
  }
  assert {
    condition     = strcontains(jsondecode(aws_sfn_state_machine.batch.definition).States.Validate.Choices[0].Condition, "and $in.command[0] = $in.family")
    error_message = "P13B-B7: the command's first element (the BatchMain family) must be the input's family."
  }
  assert {
    condition     = strcontains(jsondecode(aws_sfn_state_machine.batch.definition).States.Validate.Choices[0].Condition, "task-definition/scholarchain-course-loader:3") && strcontains(jsondecode(aws_sfn_state_machine.batch.definition).States.Validate.Choices[0].Condition, "sg-0000000000000000c")
    error_message = "The task definitions and networks are Terraform's, embedded in the definition."
  }
  assert {
    condition = (
      startswith(jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments.TaskDefinition, "{% $lookup({\"embedding\":{\"container\":\"embedding\"") &&
      endswith(jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments.TaskDefinition, "}, $states.context.Execution.Input.family).taskDefinition %}") &&
      endswith(jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments.NetworkConfiguration, "}, $states.context.Execution.Input.family).network %}") &&
      strcontains(jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments.Overrides, "'Command': $states.context.Execution.Input.command")
    )
    error_message = "The caller chooses only the family key and the command; never the task definition, roles, network, CPU or memory."
  }
  assert {
    condition     = length([for k, v in jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.Arguments : k if contains(["TaskRoleArn", "ExecutionRoleArn", "Cpu", "Memory", "PlatformVersion", "EnableExecuteCommand", "Tags", "PropagateTags"], k)]) == 0
    error_message = "No role, size, exec or tag field is set at run time."
  }
}

run "sfn_role_least_privilege" {
  command = plan
  assert {
    condition = toset(flatten([for s in jsondecode(aws_iam_role_policy.sfn.policy).Statement : s.Action])) == toset([
      "ecs:RunTask", "ecs:DescribeTasks", "ecs:StopTask", "ecs:ListTasks", "iam:PassRole",
      "logs:CreateLogDelivery", "logs:GetLogDelivery", "logs:UpdateLogDelivery", "logs:DeleteLogDelivery",
      "logs:ListLogDeliveries", "logs:PutResourcePolicy", "logs:DescribeResourcePolicies", "logs:DescribeLogGroups",
    ])
    error_message = "The batch-task role holds exactly the actions its states use plus log delivery."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.sfn.policy).Statement : s
      if try(s.Action == ["ecs:RunTask"] && toset(s.Resource) == toset([
        "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:*",
        "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-embedding:*",
    ]) && s.Condition.ArnEquals["ecs:cluster"] == var.cluster_arn, false)]) == 1
    error_message = "RunTask: the batch families only, in this cluster."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.sfn.policy).Statement : s
      if try(toset(s.Action) == toset(["ecs:DescribeTasks", "ecs:StopTask"]) && s.Resource == "arn:aws:ecs:us-east-1:111122223333:task/scholarchain-course/*"
    && s.Condition.ArnEquals["ecs:cluster"] == var.cluster_arn, false)]) == 1
    error_message = "P12-R3-06: StopTask and DescribeTasks only on this cluster's tasks."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.sfn.policy).Statement : s
      if try(s.Action == ["iam:PassRole"] && toset(s.Resource) == toset(var.passable_role_arns)
    && s.Condition.StringEquals["iam:PassedToService"] == "ecs-tasks.amazonaws.com", false)]) == 1
    error_message = "PassRole: the batch roles only, to ecs-tasks only."
  }
  assert {
    condition = alltrue([for s in jsondecode(aws_iam_role_policy.sfn.policy).Statement :
    s.Resource != "*" if !contains(["ListClusterTasks", "StateMachineLogDelivery"], s.Sid)])
    error_message = "Only ListTasks (ecs:cluster condition) and log delivery use Resource \"*\"."
  }
  assert {
    condition = alltrue([for s in jsondecode(aws_iam_role.sfn.assume_role_policy).Statement :
      s.Principal.Service == "states.amazonaws.com" && s.Condition.StringEquals["aws:SourceAccount"] == var.account_id &&
    s.Condition.ArnLike["aws:SourceArn"] == "arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-batch-task"])
    error_message = "Only this state machine in this account can assume the role."
  }
}

run "task_definition_without_revision_refused" {
  command = plan
  variables {
    tasks = {
      loader = {
        family              = "scholarchain-course-loader"
        task_definition_arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader"
        container_name      = "loader"
        subnets             = ["subnet-0000000000000000a"]
        security_groups     = ["sg-0000000000000000c"]
        assign_public_ip    = "ENABLED"
      }
    }
  }
  expect_failures = [aws_sfn_state_machine.batch]
}

run "task_definition_of_another_family_refused" {
  command = plan
  variables {
    tasks = {
      loader = {
        family              = "scholarchain-course-loader"
        task_definition_arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-services:3"
        container_name      = "loader"
        subnets             = ["subnet-0000000000000000a"]
        security_groups     = ["sg-0000000000000000c"]
        assign_public_ip    = "ENABLED"
      }
    }
  }
  expect_failures = [aws_sfn_state_machine.batch]
}

# P12-R4-02: after a RunTask error the task is looked up by StartedBy up to 4 times, 15 s apart,
# also when ListTasks itself fails, before the execution gives up.
run "lookup_after_run_task_error" {
  command = plan
  assert {
    condition = (
      jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Resource == "arn:aws:states:::aws-sdk:ecs:listTasks" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Arguments.StartedBy == "{% $states.context.Execution.Name %}" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Catch[0].Next == "StopIfStarted" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopIfStarted.Choices[0].Next == "StopTask" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopIfStarted.Choices[1].Condition == "{% $Lookups < 4 %}" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopIfStarted.Choices[1].Next == "WaitBeforeLookup" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.WaitBeforeLookup.Seconds == 15 &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.WaitBeforeLookup.Next == "FindStartedTask" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Assign.Lookups == "{% $Lookups + 1 %}" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Catch[0].Assign.Lookups == "{% $Lookups + 1 %}" &&
      jsondecode(aws_sfn_state_machine.batch.definition).States.Init.Assign.Lookups == 0
    )
    error_message = "A RunTask error must look the task up 4 times, 15 s apart, before failing; each lookup (or lookup error) counts."
  }
  assert {
    condition     = !contains(keys(jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask), "Retry")
    error_message = "RunTask has no Retry (a retry could start a second task)."
  }
}

# P12-R5-04: at the smallest allowed bound the backstop still covers the RunTask-error path. The
# path is recomputed from the definition: RunTask timeout; per lookup, TimeoutSeconds x (1 +
# MaxAttempts) plus the Retry intervals; the waits between lookups; then StopTask the same way.
run "backstop_covers_the_lookup_path_at_the_smallest_bound" {
  command = plan
  variables {
    max_task_seconds = 60
  }
  assert {
    condition = (
      jsondecode(aws_sfn_state_machine.batch.definition).States.RunTask.TimeoutSeconds
      + tonumber(regex("< ([0-9]+)", jsondecode(aws_sfn_state_machine.batch.definition).States.StopIfStarted.Choices[1].Condition)[0]) * (
        jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.TimeoutSeconds * (1 + jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Retry[0].MaxAttempts)
        + sum(concat([0], [for k in range(jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Retry[0].MaxAttempts) :
        jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Retry[0].IntervalSeconds * pow(jsondecode(aws_sfn_state_machine.batch.definition).States.FindStartedTask.Retry[0].BackoffRate, k)]))
      )
      + (tonumber(regex("< ([0-9]+)", jsondecode(aws_sfn_state_machine.batch.definition).States.StopIfStarted.Choices[1].Condition)[0]) - 1) * jsondecode(aws_sfn_state_machine.batch.definition).States.WaitBeforeLookup.Seconds
      + jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.TimeoutSeconds * (1 + jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Retry[0].MaxAttempts)
      + sum(concat([0], [for k in range(jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Retry[0].MaxAttempts) :
      jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Retry[0].IntervalSeconds * pow(jsondecode(aws_sfn_state_machine.batch.definition).States.StopTask.Retry[0].BackoffRate, k)]))
      < jsondecode(aws_sfn_state_machine.batch.definition).TimeoutSeconds
    )
    error_message = "The execution backstop must not fire before the RunTask-error lookup path has stopped a task it found."
  }
  assert {
    condition     = jsondecode(aws_sfn_state_machine.batch.definition).TimeoutSeconds == 1010 && output.bounds.execution_timeout_seconds == 1010
    error_message = "At a 60 s bound the backstop is the 950 s lookup path plus 60 s."
  }
}

run "bound_above_two_hours_refused" {
  command = plan
  variables {
    max_task_seconds = 7201
  }
  expect_failures = [var.max_task_seconds]
}
