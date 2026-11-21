# Foundation: alert topic, the two budgets (decision 16), optional cost-allocation tag activation
# (decision 1, override O9), and the imported hand-made read-only role (decision 12).

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "account_id" { type = string }
variable "partition" { type = string }
variable "region" { type = string } # P15-WO-06a: limits the read-only S3 Vectors policy to this Region
variable "budget_limit_usd" { type = number }
variable "budget_alert_thresholds_usd" { type = list(number) }
variable "budget_alert_emails" { type = list(string) }
variable "activate_cost_allocation_tags" { type = bool }
variable "cost_allocation_tag_keys" { type = list(string) }

# ------------------------------------------------------------------ alert topic
# Not KMS-encrypted on purpose: AWS Budgets and CloudWatch alarms cannot publish to a topic
# encrypted with the AWS-managed aws/sns key (its key policy cannot grant them), and a
# customer-managed key costs $1/month (override O6). Messages carry spend and alarm state only.
#trivy:ignore:AVD-AWS-0095
resource "aws_sns_topic" "alerts" {
  name = "${var.name_prefix}-alerts"
}

data "aws_iam_policy_document" "alerts" {
  statement {
    sid       = "BudgetsPublish"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.alerts.arn]
    principals {
      type        = "Service"
      identifiers = ["budgets.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
  statement {
    sid       = "CloudWatchAlarmsPublish"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.alerts.arn]
    principals {
      type        = "Service"
      identifiers = ["cloudwatch.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
  statement {
    sid       = "TLSOnly"
    effect    = "Deny"
    actions   = ["sns:Publish"]
    resources = [aws_sns_topic.alerts.arn]
    principals {
      type        = "*"
      identifiers = ["*"]
    }
    condition {
      test     = "Bool"
      variable = "aws:SecureTransport"
      values   = ["false"]
    }
  }
}

resource "aws_sns_topic_policy" "alerts" {
  arn    = aws_sns_topic.alerts.arn
  policy = data.aws_iam_policy_document.alerts.json
}

resource "aws_sns_topic_subscription" "email" {
  for_each  = toset(var.budget_alert_emails)
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "email"
  endpoint  = each.value
}

# ------------------------------------------------------------------ budgets (decision 16)
locals {
  budgets = {
    # (a) cost before credits: what the course spend would be without credits.
    "cost-before-credits" = { include_credit = false }
    # (b) actual charges, credits applied: what the account is actually billed.
    "charges-after-credits" = { include_credit = true }
  }
}

resource "aws_budgets_budget" "monthly" {
  for_each = local.budgets

  name         = "${var.name_prefix}-${each.key}"
  budget_type  = "COST"
  limit_amount = format("%.2f", var.budget_limit_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  cost_types {
    include_credit = each.value.include_credit
  }

  dynamic "notification" {
    for_each = var.budget_alert_thresholds_usd
    content {
      comparison_operator        = "GREATER_THAN"
      threshold                  = notification.value
      threshold_type             = "ABSOLUTE_VALUE"
      notification_type          = "ACTUAL"
      subscriber_sns_topic_arns  = [aws_sns_topic.alerts.arn]
      subscriber_email_addresses = var.budget_alert_emails
    }
  }

  depends_on = [aws_sns_topic_policy.alerts]
}

# ------------------------------------------------------------------ cost-allocation tags (O9)
# Off by default: only the management account of an organization, or a standalone account, can
# activate cost-allocation tags (https://docs.aws.amazon.com/awsaccountbilling/latest/aboutv2/cost-alloc-tags.html).
# This account is an organization member (its SCP denials name the organization), so activation is
# a management-account action. Tag keys appear for activation up to 24 hours after first use.
resource "aws_ce_cost_allocation_tag" "required" {
  for_each = var.activate_cost_allocation_tags ? toset(var.cost_allocation_tag_keys) : toset([])
  tag_key  = each.value
  status   = "Active"
}

# ------------------------------------------------------------------ imported read-only role
# Described exactly as created by hand (trust: this account's root, empty condition; one managed
# policy, ReadOnlyAccess), so that the import changes nothing. Tags are ignored so the provider's
# default tags are not added to it.
resource "aws_iam_role" "readonly" {
  name = "ScholarChainReadOnly"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { AWS = "arn:${var.partition}:iam::${var.account_id}:root" }
      Action    = "sts:AssumeRole"
      Condition = {}
    }]
  })

  # Protected from destroy by Terraform itself (P12-R1-10), not only by cleanup discipline:
  #   - prevent_destroy: any plan that would delete or replace the role or its attachment while
  #     they are in state fails ("Instance cannot be destroyed"), including a plain
  #     `terraform destroy` and `terraform plan -destroy`;
  #   - scripts/cleanup.sh plans the teardown on a state copy without these two addresses, and
  #     removes them from the real state (state only; the role stays in AWS) just before the
  #     destroy;
  #   - scripts/deploy.sh refuses any plan that deletes or replaces a role named
  #     ScholarChainReadOnly (matched by value, so it also covers a moved address).
  # prevent_destroy lives in this block, so it disappears if the block is deleted. A refactor that
  # removes or moves this resource MUST replace it with the matching block, which makes Terraform
  # forget the role instead of deleting it (infra/terraform/README.md, "Read-only role"):
  #   removed {
  #     from = module.foundation.aws_iam_role.readonly
  #     lifecycle { destroy = false }
  #   }
  lifecycle {
    prevent_destroy = true
    ignore_changes  = [tags, tags_all, description, max_session_duration]
  }
}

resource "aws_iam_role_policy_attachment" "readonly" {
  role       = aws_iam_role.readonly.name
  policy_arn = "arn:${var.partition}:iam::aws:policy/ReadOnlyAccess"

  lifecycle {
    prevent_destroy = true
  }
}

# ------------------------------------------------------------------ read-only role: S3 Vectors metadata
# Phase 14 follow-up (docs/agent-runs/phase-14/human-gate-deploy-full-8758b71.md): the AWS-managed
# ReadOnlyAccess policy lacks s3vectors:ListTagsForResource, so a refreshing plan as
# ScholarChainReadOnly failed once the vector bucket existed. The human added this inline policy by
# hand (IAM console, 2026-11-19, same name); envs/course imports it. Read-only metadata actions
# only (no GetVectors, QueryVectors or ListVectors: no vector data). Resource types per
# https://docs.aws.amazon.com/service-authorization/latest/reference/list_s3vectors.html:
# ListVectorBuckets has none ("*"); the others act on vector buckets and indexes
# (arn:...:s3vectors:<region>:<account>:bucket/<name>[/index/<name>]), so they are limited to this
# account's vector buckets in var.region (P15-WO-06a, review INFO a). The hand-made policy used "*"
# for all six actions, so the
# import plans an in-place update that narrows it (an IAM change: human security review).
# Kept like the role: prevent_destroy, and scripts/cleanup.sh removes it from state before the
# destroy (KEEP_ADDRESSES), so the teardown leaves it on the kept role.
resource "aws_iam_role_policy" "readonly_s3vectors" {
  name = "ScholarChainPlanReadS3Vectors"
  role = aws_iam_role.readonly.name
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      { Sid = "ListVectorBuckets", Effect = "Allow", Action = ["s3vectors:ListVectorBuckets"], Resource = "*" },
      {
        Sid      = "ReadVectorBucketAndIndexMetadata"
        Effect   = "Allow"
        Action   = ["s3vectors:GetVectorBucket", "s3vectors:GetVectorBucketPolicy", "s3vectors:GetIndex", "s3vectors:ListIndexes", "s3vectors:ListTagsForResource"]
        Resource = "arn:${var.partition}:s3vectors:${var.region}:${var.account_id}:bucket/*"
      },
    ]
  })

  lifecycle {
    prevent_destroy = true
  }
}

output "readonly_s3vectors_policy" {
  value = {
    name   = aws_iam_role_policy.readonly_s3vectors.name
    role   = aws_iam_role_policy.readonly_s3vectors.role
    policy = aws_iam_role_policy.readonly_s3vectors.policy
  }
}
output "alerts_topic_arn" { value = aws_sns_topic.alerts.arn }
output "budget_names" { value = [for b in aws_budgets_budget.monthly : b.name] }
output "readonly_role_arn" { value = aws_iam_role.readonly.arn }
