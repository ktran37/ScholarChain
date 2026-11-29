# Identity (README module 3; decisions 4, 13).
#  - Secrets Manager entries, METADATA ONLY: no aws_secretsmanager_secret_version and no generated
#    value, so no secret value exists in source, tfvars, state or plan. The human puts the value
#    in place after apply (put-secret-value from a local file, outside Terraform).
#  - The deployment role (item 26 as narrowed by human decision P12-R2-01, option b), assumed by
#    the human with MFA and separate from every runtime role. It holds ONLY the AWS actions that a
#    script step makes outside Terraform: the services image push and lookup, the post-apply
#    revision read-back, the smoke-test token read, the bounded-pipeline start and read-back, and
#    the start and read-back of one-off batch tasks (the batch-task state machine runs, bounds and
#    stops the task itself, P12-R3-04, so this role has no ecs:RunTask, ecs:StopTask or
#    iam:PassRole). Every Terraform plan and apply (deploy.sh, rollback.sh, cleanup.sh,
#    plan.sh) runs under the human's own credentials; the scripts pass the deployment role's
#    profile only to their AWS CLI calls (--deployer-profile). README "Deployment role" lists every
#    action with the script line that uses it.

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
variable "services_repository_arn" {
  description = "The services ECR repository (deploy.sh pushes and looks up the services image; rollback.sh looks it up)."
  type        = string
}
variable "batch_repository_arn" {
  description = "The batch ECR repository (deploy.sh pushes and looks up the batch image, P13B-B7)."
  type        = string
}
variable "ecs_cluster_arn" { type = string }
variable "api_service_arn" {
  description = "The API service (deploy.sh and rollback.sh read it back after the human's apply)."
  type        = string
}
variable "graph_service_arn" {
  description = "The graph retrieval service (P10-LATE-01b; deploy.sh and rollback.sh read it back after the human's apply, as the API service)."
  type        = string
}
variable "batch_state_machine_arn" {
  description = "The batch-task state machine (scripts/run-batch-task.sh starts and reads its executions)."
  type        = string
}
variable "state_machine_arn" { type = string }
variable "artifact_bucket_arn" { type = string }

locals {
  secrets = {
    "api-token" = "REST API bearer token(s) read by the services (config secrets.apiTokenSecretId)"
    "anthropic" = "Anthropic API key (claude-haiku-5-5: synthesis, verification, ER adjudication)"
    "voyage"    = "Voyage AI API key (voyage-4-lite embeddings, 256 dimensions)"
  }
}

# Encrypted with the AWS-managed aws/secretsmanager key (decision 4, override O6).
#trivy:ignore:AVD-AWS-0098
resource "aws_secretsmanager_secret" "this" {
  for_each                = local.secrets
  name                    = "${var.name_prefix}/${each.key}"
  description             = each.value
  recovery_window_in_days = var.cleanup_mode ? 0 : 7
}

# ------------------------------------------------------------------ deployment role
data "aws_iam_policy_document" "deployer_trust" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "AWS"
      identifiers = ["arn:${var.partition}:iam::${var.account_id}:root"]
    }
    condition {
      test     = "Bool"
      variable = "aws:MultiFactorAuthPresent"
      values   = ["true"]
    }
  }
}

resource "aws_iam_role" "deployer" {
  name                 = "${var.name_prefix}-deployer"
  description          = "Deployment (non-Terraform steps): services and batch image push and lookup, revision read-back, smoke-test token, bounded pipeline and batch-task executions. No Terraform apply, no service, task-definition or task writes."
  assume_role_policy   = data.aws_iam_policy_document.deployer_trust.json
  max_session_duration = 3600
}

locals {
  execution_arn_prefix       = replace(var.state_machine_arn, ":stateMachine:", ":execution:")
  batch_execution_arn_prefix = replace(var.batch_state_machine_arn, ":stateMachine:", ":execution:")
  in_cluster                 = { ArnEquals = { "ecs:cluster" = var.ecs_cluster_arn } }

  # Each statement names the script step that uses it (README "Deployment role" has file:line).
  # jsonencode (not a policy-document data source) so the offline tests check the real statements.
  deployer_statements = [
    # deploy.sh: `aws ecr get-login-password` before `docker push`. No resource-level permission.
    { Sid = "EcrLogin", Effect = "Allow", Action = ["ecr:GetAuthorizationToken"], Resource = "*" },
    # deploy.sh: `docker push` of the services image and the batch image (P13B-B7; both built by
    # package.sh from the same services jar); the six push actions of
    # https://docs.aws.amazon.com/AmazonECR/latest/userguide/image-push-iam.html, on these two
    # repositories only.
    {
      Sid      = "PushImages"
      Effect   = "Allow"
      Action   = ["ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:CompleteLayerUpload", "ecr:InitiateLayerUpload", "ecr:PutImage", "ecr:UploadLayerPart"]
      Resource = [var.services_repository_arn, var.batch_repository_arn]
    },
    # deploy.sh: `aws ecr describe-images` of both images (does the tag exist; its digest);
    # rollback.sh: of both images too (the target services tag, then the target batch tag,
    # P13B-R3-01).
    { Sid = "LookUpImages", Effect = "Allow", Action = ["ecr:DescribeImages"], Resource = [var.services_repository_arn, var.batch_repository_arn] },
    # deploy.sh and rollback.sh: `aws ecs wait services-stable` and `aws ecs describe-services`, of
    # the API service and (P10-LATE-01b) the graph service; read only, these two services only.
    { Sid = "ReadRuntimeServices", Effect = "Allow", Action = ["ecs:DescribeServices"], Resource = [var.api_service_arn, var.graph_service_arn] },
    # deploy.sh and rollback.sh: `aws ecs describe-task-definition`. No resource-level permission.
    { Sid = "ReadTaskDefinitions", Effect = "Allow", Action = ["ecs:DescribeTaskDefinition"], Resource = "*" },
    # deploy.sh: `aws ecs list-tasks` and `describe-tasks` (every running task runs the new
    # revision).
    { Sid = "ReadTasks", Effect = "Allow", Action = ["ecs:DescribeTasks", "ecs:ListTasks"], Resource = "*", Condition = local.in_cluster },
    # run-batch-task.sh: `aws stepfunctions start-execution` of the batch-task state machine and
    # `describe-execution` of its executions (P12-R3-04).
    { Sid = "StartBatchTasks", Effect = "Allow", Action = ["states:StartExecution"], Resource = var.batch_state_machine_arn },
    { Sid = "ReadBatchTaskExecutions", Effect = "Allow", Action = ["states:DescribeExecution"], Resource = "${local.batch_execution_arn_prefix}:*" },
    # smoke-test.sh: `aws secretsmanager get-secret-value` of the API token (item 21).
    { Sid = "ReadSmokeTestToken", Effect = "Allow", Action = ["secretsmanager:GetSecretValue"], Resource = aws_secretsmanager_secret.this["api-token"].arn },
    # run-bounded-pipeline.sh --engine workflow: `aws stepfunctions start-execution` and
    # `describe-execution`.
    { Sid = "StartBoundedPipeline", Effect = "Allow", Action = ["states:StartExecution"], Resource = var.state_machine_arn },
    { Sid = "ReadPipelineExecutions", Effect = "Allow", Action = ["states:DescribeExecution"], Resource = "${local.execution_arn_prefix}:*" },
    # run-bounded-pipeline.sh --engine workflow: `s3api head-object` and `s3 cp` (GetObject) of
    # inputs and outputs, `s3api list-objects-v2` (ListBucket) of bounded-run/ only.
    { Sid = "ReadPipelineArtifacts", Effect = "Allow", Action = ["s3:GetObject"], Resource = "${var.artifact_bucket_arn}/bounded-run/*" },
    {
      Sid       = "ListPipelineArtifacts"
      Effect    = "Allow"
      Action    = ["s3:ListBucket"]
      Resource  = var.artifact_bucket_arn
      Condition = { StringLike = { "s3:prefix" = ["bounded-run/*"] } }
    },
  ]
}

resource "aws_iam_role_policy" "deployer" {
  name   = "deployment-non-terraform-steps"
  role   = aws_iam_role.deployer.id
  policy = jsonencode({ Version = "2012-10-17", Statement = local.deployer_statements })
}

output "secret_arns" { value = { for k, v in aws_secretsmanager_secret.this : k => v.arn } }
output "deployer_role_arn" { value = aws_iam_role.deployer.arn }
