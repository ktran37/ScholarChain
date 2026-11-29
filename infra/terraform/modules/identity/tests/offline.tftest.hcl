# Offline plan of modules/identity with a mock AWS provider (no credentials, no AWS call), run by
# scripts/test/test-terraform-offline.sh. P12-R2-01 (human decision, option b): the deployment role
# holds exactly the actions that a script step uses outside Terraform, and nothing that writes ECS
# services, task definitions or tasks, or passes any role. P12-R3-04/06: one-off batch tasks run
# through the batch-task state machine, so the role starts and reads its executions and holds no
# ecs:RunTask, ecs:StopTask or iam:PassRole. The policy is jsonencode, so these are the real
# statements.

mock_provider "aws" {
  override_during = plan
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
}

override_resource {
  target          = aws_secretsmanager_secret.this["api-token"]
  override_during = plan
  values          = { arn = "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/api-token-AbCdEf" }
}

variables {
  name_prefix             = "scholarchain-course"
  account_id              = "111122223333"
  partition               = "aws"
  region                  = "us-east-1"
  cleanup_mode            = true
  services_repository_arn = "arn:aws:ecr:us-east-1:111122223333:repository/scholarchain-course/services"
  batch_repository_arn    = "arn:aws:ecr:us-east-1:111122223333:repository/scholarchain-course/batch"
  ecs_cluster_arn         = "arn:aws:ecs:us-east-1:111122223333:cluster/scholarchain-course"
  api_service_arn         = "arn:aws:ecs:us-east-1:111122223333:service/scholarchain-course/services"
  graph_service_arn       = "arn:aws:ecs:us-east-1:111122223333:service/scholarchain-course/graph"
  batch_state_machine_arn = "arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-batch-task"
  state_machine_arn       = "arn:aws:states:us-east-1:111122223333:stateMachine:scholarchain-course-bounded-pipeline"
  artifact_bucket_arn     = "arn:aws:s3:::scholarchain-course-abcd1234-artifact"
}

run "deployer_actions" {
  command = plan

  # Every action, and the script step that uses it (README "Deployment role" has file:line).
  assert {
    condition = toset(flatten([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s.Action])) == toset([
      "ecr:GetAuthorizationToken",                                                                                                                         # deploy.sh ecr get-login-password
      "ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:CompleteLayerUpload", "ecr:InitiateLayerUpload", "ecr:PutImage", "ecr:UploadLayerPart", # deploy.sh docker push
      "ecr:DescribeImages",                                                                                                                                # deploy.sh, rollback.sh describe-images
      "ecs:DescribeServices",                                                                                                                              # deploy.sh, rollback.sh wait services-stable, describe-services
      "ecs:DescribeTaskDefinition",                                                                                                                        # deploy.sh, rollback.sh describe-task-definition
      "ecs:DescribeTasks", "ecs:ListTasks",                                                                                                                # deploy.sh list-tasks, describe-tasks
      "secretsmanager:GetSecretValue",                                                                                                                     # smoke-test.sh
      "states:StartExecution", "states:DescribeExecution",                                                                                                 # run-bounded-pipeline.sh workflow engine; run-batch-task.sh
      "s3:GetObject", "s3:ListBucket",                                                                                                                     # run-bounded-pipeline.sh head-object, s3 cp, list-objects-v2
    ])
    error_message = "The deployment role's actions differ from the list of actions the scripts use."
  }

  assert {
    condition = length(setintersection(toset(flatten([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s.Action])), toset([
      "ecs:RegisterTaskDefinition", "ecs:DeregisterTaskDefinition", "ecs:UpdateService", "ecs:CreateService", "ecs:DeleteService", "ecs:TagResource",
      "ecs:RunTask", "ecs:StopTask", "iam:PassRole",
      "s3:PutObject", "states:StopExecution", "states:RedriveExecution", "logs:FilterLogEvents", "elasticmapreduce:DescribeCluster",
    ]))) == 0
    error_message = "P12-R2-01/R3-04: the deployment role must not change ECS services, task definitions or tasks, pass a role, nor keep unused actions."
  }

  assert {
    condition = alltrue([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement :
    s.Effect == "Allow" && s.Resource != "*" if !contains(["EcrLogin", "ReadTaskDefinitions", "ReadTasks"], s.Sid)])
    error_message = "Only actions without resource-level permission (or bound by an ecs:cluster condition) use Resource \"*\"."
  }

  assert {
    condition = alltrue([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement :
    s.Condition.ArnEquals["ecs:cluster"] == var.ecs_cluster_arn if contains(["ReadTasks"], s.Sid)])
    error_message = "Task reads are limited to this cluster."
  }
}

run "batch_tasks_through_the_state_machine" {
  command = plan
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
    if try(s.Action == ["states:StartExecution"] && s.Resource == var.batch_state_machine_arn, false)]) == 1
    error_message = "run-batch-task.sh: StartExecution of the batch-task state machine."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
    if try(s.Action == ["states:DescribeExecution"] && s.Resource == "arn:aws:states:us-east-1:111122223333:execution:scholarchain-course-batch-task:*", false)]) == 1
    error_message = "run-batch-task.sh: DescribeExecution of the batch-task executions only."
  }
  assert {
    condition     = toset(flatten([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : flatten([s.Resource]) if contains(flatten([s.Action]), "states:StartExecution")])) == toset([var.state_machine_arn, var.batch_state_machine_arn])
    error_message = "StartExecution: the bounded pipeline and the batch-task state machine only."
  }
  assert {
    condition = alltrue([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement :
    !anytrue([for r in flatten([s.Resource]) : strcontains(r, "runtime-task") || strcontains(r, ":role/")])])
    error_message = "P12-R2-01/R3-04: no statement names any IAM role."
  }
}

run "scoped_image_push" {
  command = plan
  # P13B-B7: deploy.sh pushes and looks up the services image and the batch image; ECR push and
  # describe actions name exactly those two repositories.
  assert {
    condition = alltrue([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement :
      toset(flatten([s.Resource])) == toset([var.services_repository_arn, var.batch_repository_arn])
    if anytrue([for a in flatten([s.Action]) : startswith(a, "ecr:") && a != "ecr:GetAuthorizationToken"])])
    error_message = "ECR push and lookup: the services and batch repositories only."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
      if contains(flatten([s.Action]), "ecr:PutImage")]) == 1 && length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
    if contains(flatten([s.Action]), "ecr:DescribeImages")]) == 1
    error_message = "One push statement and one lookup statement."
  }
}

run "scoped_reads" {
  command = plan
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
    if s.Action == ["secretsmanager:GetSecretValue"] && s.Resource == "arn:aws:secretsmanager:us-east-1:111122223333:secret:scholarchain-course/api-token-AbCdEf"]) == 1
    error_message = "The smoke-test token read is limited to the api-token secret."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
      if s.Sid == "ReadRuntimeServices" && s.Action == ["ecs:DescribeServices"] && s.Resource == [var.api_service_arn, var.graph_service_arn]]) == 1 && length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
    if contains(flatten([s.Action]), "ecs:DescribeServices")]) == 1
    error_message = "Service read-back (P10-LATE-01b): ecs:DescribeServices in one statement, on the API and graph services only."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.deployer.policy).Statement : s
    if try(s.Action == ["s3:ListBucket"] && s.Condition.StringLike["s3:prefix"] == ["bounded-run/*"], false)]) == 1
    error_message = "Artifact listing is limited to bounded-run/."
  }
}
