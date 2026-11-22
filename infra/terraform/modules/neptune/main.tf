# Neptune (README module 7; decisions 5, 18; override O7).
# One writer of class var.instance_class (default db.t4g.medium; course.tfvars sets db.r6g.large
# for the B4 reload, P15-WO-51), no replicas, private subnets, encrypted (aws/rds key), IAM database
# authentication on, audit log to CloudWatch (3-day retention), backups 1 day in cleanup mode,
# no final snapshot and no deletion protection in cleanup mode.

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "private_subnet_ids" { type = list(string) }
variable "security_group_id" { type = string }
variable "instance_class" { type = string }
variable "engine_version" { type = string }
variable "parameter_group_family" { type = string }
variable "query_timeout_ms" { type = number }
variable "cleanup_mode" { type = bool }
variable "graph_bucket_arn" { type = string }
variable "account_id" { type = string }
variable "log_retention_days" { type = number }

locals {
  cluster_id = "${var.name_prefix}-graph"
}

resource "aws_neptune_subnet_group" "this" {
  name       = "${var.name_prefix}-neptune"
  subnet_ids = var.private_subnet_ids
}

resource "aws_neptune_cluster_parameter_group" "this" {
  name   = "${var.name_prefix}-neptune-cluster"
  family = var.parameter_group_family

  parameter {
    name  = "neptune_enable_audit_log"
    value = "1"
  }
}

resource "aws_neptune_parameter_group" "this" {
  name   = "${var.name_prefix}-neptune-instance"
  family = var.parameter_group_family

  # Server-side query bound (the client bound is config neptune.queryTimeoutMs).
  parameter {
    name  = "neptune_query_timeout"
    value = tostring(var.query_timeout_ms)
  }
}

# The audit log group is created here so it has a retention; Neptune would otherwise create it
# with no expiry.
#trivy:ignore:AVD-AWS-0017
resource "aws_cloudwatch_log_group" "audit" {
  name              = "/aws/neptune/${local.cluster_id}/audit"
  retention_in_days = var.log_retention_days
}

# Bulk-loader role (decision 5): Neptune assumes it to read graph/neptune-load/ only.
resource "aws_iam_role" "loader" {
  name = "${var.name_prefix}-neptune-bulk-loader"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "rds.amazonaws.com" }
      Action    = "sts:AssumeRole"
      Condition = { StringEquals = { "aws:SourceAccount" = var.account_id } }
    }]
  })
}

resource "aws_iam_role_policy" "loader" {
  name = "read-neptune-staging"
  role = aws_iam_role.loader.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid       = "ListStaging"
        Effect    = "Allow"
        Action    = "s3:ListBucket"
        Resource  = var.graph_bucket_arn
        Condition = { StringLike = { "s3:prefix" = ["graph/neptune-load/*"] } }
      },
      {
        Sid      = "ReadStaging"
        Effect   = "Allow"
        Action   = "s3:GetObject"
        Resource = "${var.graph_bucket_arn}/graph/neptune-load/*"
      }
    ]
  })
}

# Encrypted with the AWS-managed aws/rds key (decision 4); one-day backups in cleanup mode.
#trivy:ignore:AVD-AWS-0128
resource "aws_neptune_cluster" "this" {
  cluster_identifier                   = local.cluster_id
  engine                               = "neptune"
  engine_version                       = var.engine_version
  neptune_subnet_group_name            = aws_neptune_subnet_group.this.name
  neptune_cluster_parameter_group_name = aws_neptune_cluster_parameter_group.this.name
  vpc_security_group_ids               = [var.security_group_id]
  storage_encrypted                    = true
  iam_database_authentication_enabled  = true
  iam_roles                            = [aws_iam_role.loader.arn]
  enable_cloudwatch_logs_exports       = ["audit"]
  backup_retention_period              = var.cleanup_mode ? 1 : 7
  preferred_backup_window              = "07:00-07:30"
  skip_final_snapshot                  = var.cleanup_mode
  final_snapshot_identifier            = var.cleanup_mode ? null : "${local.cluster_id}-final"
  deletion_protection                  = !var.cleanup_mode
  apply_immediately                    = true
  copy_tags_to_snapshot                = true

  depends_on = [aws_cloudwatch_log_group.audit, aws_iam_role_policy.loader]
}

resource "aws_neptune_cluster_instance" "writer" {
  identifier                   = "${local.cluster_id}-1"
  cluster_identifier           = aws_neptune_cluster.this.id
  instance_class               = var.instance_class
  engine                       = "neptune"
  neptune_parameter_group_name = aws_neptune_parameter_group.this.name
  publicly_accessible          = false
  auto_minor_version_upgrade   = false
  apply_immediately            = true
}

output "endpoint" { value = aws_neptune_cluster.this.endpoint }
output "reader_endpoint" { value = aws_neptune_cluster.this.reader_endpoint }
output "port" { value = aws_neptune_cluster.this.port }
output "cluster_identifier" { value = aws_neptune_cluster.this.cluster_identifier }
output "cluster_resource_id" { value = aws_neptune_cluster.this.cluster_resource_id }
output "loader_role_arn" { value = aws_iam_role.loader.arn }

# IAM data-access resource (https://docs.aws.amazon.com/neptune/latest/userguide/iam-data-resources.html):
# arn:<partition>:neptune-db:<region>:<account>:<cluster resource id>/*
output "data_resource_arn" {
  value = "${replace(replace(aws_neptune_cluster.this.arn, ":rds:", ":neptune-db:"), ":cluster:${local.cluster_id}", ":${aws_neptune_cluster.this.cluster_resource_id}")}/*"
}
