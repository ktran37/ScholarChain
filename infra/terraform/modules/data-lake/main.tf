# Data lake (README module 4, decision 7). Bucket roles follow
# modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/S3Layout.scala:
#   raw      raw/<source>/<version>/...                    StorageConfig.rawBucket
#   curated  curated/hadoop/..., curated/embeddings/...    StorageConfig.curatedBucket
#   graph    graph/spark/..., graph/neptune-load/...       StorageConfig.graphBucket
#   rag      semantic-context/...                          StorageConfig.ragBucket
#   reports  reports/load-rejections/..., load-reports/... StorageConfig.reportsBucket
#   logs     logs/<component>/<run>/<name>; also EMR, ALB, VPC flow and S3 access logs
#   artifact jars, bootstrap scripts, bounded-run inputs and outputs (scripts/run-bounded-*.sh)
# Every bucket: public access blocked, bucket-owner-enforced ownership, SSE-S3 (override O6),
# TLS-only policy, abort of incomplete multipart uploads. Versioning on raw and reports.

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "name_suffix" { type = string }
variable "account_id" { type = string }
variable "partition" { type = string }
variable "region" { type = string }
variable "cleanup_mode" { type = bool }
variable "enable_management_trail" { type = bool }

locals {
  bucket_keys = ["raw", "curated", "graph", "rag", "reports", "logs", "artifact"]
  names       = { for k in local.bucket_keys : k => "${var.name_prefix}-${var.name_suffix}-${k}" }
  versioned   = toset(["raw", "reports"])
  logged      = toset([for k in local.bucket_keys : k if k != "logs"])

  # Lifecycle (decision 7: logs, reports, intermediate). Days are course-sized. No rule expires a
  # current object under a prefix that evidence or the runtime reads (P12-R1-05; checked against
  # S3Layout.scala and the runtime task role's GetObject prefixes in modules/runtime):
  #   curated/hadoop/    NOT expired: Hadoop output and the enrichment export that AFFILIATED_WITH
  #                      sourceEvidence pointers resolve to (S3Layout.scala:36-41); runtime reads it
  #   curated/embeddings/, graph/spark/, semantic-context/: NOT expired (evidence, vectors' text)
  #   graph/neptune-load/  expired after 30 days: bulk-load staging only (S3Layout.scala:141-160),
  #                      a validated copy of graph/spark/ bytes; no evidence pointer or runtime read
  #   logs/              expired after 14 days: operational logs (S3Layout.scala:276-283); no
  #                      evidence pointer resolves into the logs bucket
  #   bounded-run/       expired after 14 days: artifact-bucket smoke-run inputs and outputs (not an
  #                      S3Layout prefix; the runtime role has no read on the artifact bucket); the
  #                      run scripts copy each manifest and counters to a local report
  #   raw, reports       noncurrent versions only; current objects are kept
  lifecycle_rules = {
    raw      = [{ id = "noncurrent", prefix = "", expire_days = null, noncurrent_days = 7 }]
    curated  = []
    graph    = [{ id = "neptune-staging", prefix = "graph/neptune-load/", expire_days = 30, noncurrent_days = null }]
    rag      = []
    reports  = [{ id = "noncurrent", prefix = "", expire_days = null, noncurrent_days = 30 }]
    logs     = [{ id = "logs", prefix = "", expire_days = 14, noncurrent_days = null }]
    artifact = [{ id = "bounded-run-outputs", prefix = "bounded-run/", expire_days = 14, noncurrent_days = null }]
  }
}

# Server access logging is enabled for every bucket except the logs bucket, which cannot log to
# itself without a loop.
resource "aws_s3_bucket" "this" {
  for_each      = local.names
  bucket        = each.value
  force_destroy = var.cleanup_mode
  tags          = { DataRole = each.key }
}

resource "aws_s3_bucket_public_access_block" "this" {
  for_each                = aws_s3_bucket.this
  bucket                  = each.value.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_ownership_controls" "this" {
  for_each = aws_s3_bucket.this
  bucket   = each.value.id
  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

# SSE-S3 (AES256): approved AWS-managed encryption (decision 4, override O6). SSE-KMS would add
# KMS request charges; a customer-managed key adds $1/month.
#trivy:ignore:AVD-AWS-0132
resource "aws_s3_bucket_server_side_encryption_configuration" "this" {
  for_each = aws_s3_bucket.this
  bucket   = each.value.id
  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

# Versioning on raw and reports only (decision 7). The other buckets hold rebuildable or
# content-addressed, create-only keys (S3Layout: a new run or version writes new keys).
#trivy:ignore:AVD-AWS-0090
resource "aws_s3_bucket_versioning" "this" {
  for_each = aws_s3_bucket.this
  bucket   = each.value.id
  versioning_configuration {
    status = contains(local.versioned, each.key) ? "Enabled" : "Disabled"
  }
}

resource "aws_s3_bucket_lifecycle_configuration" "this" {
  for_each = aws_s3_bucket.this
  bucket   = each.value.id

  rule {
    id     = "abort-incomplete-multipart"
    status = "Enabled"
    filter {}
    abort_incomplete_multipart_upload {
      days_after_initiation = 1
    }
  }

  dynamic "rule" {
    for_each = local.lifecycle_rules[each.key]
    content {
      id     = rule.value.id
      status = "Enabled"
      filter {
        prefix = rule.value.prefix
      }
      dynamic "expiration" {
        for_each = rule.value.expire_days == null ? [] : [rule.value.expire_days]
        content {
          days = expiration.value
        }
      }
      dynamic "noncurrent_version_expiration" {
        for_each = rule.value.noncurrent_days == null ? [] : [rule.value.noncurrent_days]
        content {
          noncurrent_days = noncurrent_version_expiration.value
        }
      }
    }
  }

  depends_on = [aws_s3_bucket_versioning.this]
}

resource "aws_s3_bucket_logging" "this" {
  for_each      = local.logged
  bucket        = aws_s3_bucket.this[each.key].id
  target_bucket = aws_s3_bucket.this["logs"].id
  target_prefix = "logs/s3-access/${each.key}/"

  depends_on = [aws_s3_bucket_policy.logs]
}

# ------------------------------------------------------------------ bucket policies
# TLS only on every bucket. On curated, writes under curated/embeddings/ are limited to the loader
# role (decision 7); every other principal is denied PutObject and DeleteObject there.
data "aws_iam_policy_document" "tls" {
  for_each = { for k, v in aws_s3_bucket.this : k => v if k != "logs" }

  statement {
    sid       = "DenyInsecureTransport"
    effect    = "Deny"
    actions   = ["s3:*"]
    resources = [each.value.arn, "${each.value.arn}/*"]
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

  dynamic "statement" {
    for_each = each.key == "curated" ? [1] : []
    content {
      sid       = "EmbeddingCacheWriterIsTheLoaderOnly"
      effect    = "Deny"
      actions   = ["s3:PutObject", "s3:DeleteObject", "s3:DeleteObjectVersion"]
      resources = ["${each.value.arn}/curated/embeddings/*"]
      principals {
        type        = "*"
        identifiers = ["*"]
      }
      condition {
        test     = "ArnNotEquals"
        variable = "aws:PrincipalArn"
        values   = ["arn:${var.partition}:iam::${var.account_id}:role/${var.name_prefix}-loader-task"]
      }
    }
  }
}

resource "aws_s3_bucket_policy" "tls" {
  for_each = data.aws_iam_policy_document.tls
  bucket   = aws_s3_bucket.this[each.key].id
  policy   = each.value.json

  depends_on = [aws_s3_bucket_public_access_block.this]
}

# Logs bucket: TLS only, plus the log-delivery principals that write into it.
data "aws_elb_service_account" "this" {}

data "aws_iam_policy_document" "logs" {
  statement {
    sid       = "DenyInsecureTransport"
    effect    = "Deny"
    actions   = ["s3:*"]
    resources = [aws_s3_bucket.this["logs"].arn, "${aws_s3_bucket.this["logs"].arn}/*"]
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

  statement {
    sid       = "S3ServerAccessLogs"
    actions   = ["s3:PutObject"]
    resources = ["${aws_s3_bucket.this["logs"].arn}/logs/s3-access/*"]
    principals {
      type        = "Service"
      identifiers = ["logging.s3.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }

  # us-east-1 ALB access logs are delivered by the Region's Elastic Load Balancing account
  # (data.aws_elb_service_account; no account ID literal here).
  statement {
    sid       = "AlbAccessLogs"
    actions   = ["s3:PutObject"]
    resources = ["${aws_s3_bucket.this["logs"].arn}/logs/alb/AWSLogs/${var.account_id}/*"]
    principals {
      type        = "AWS"
      identifiers = [data.aws_elb_service_account.this.arn]
    }
  }

  statement {
    sid       = "VpcFlowLogsWrite"
    actions   = ["s3:PutObject"]
    resources = ["${aws_s3_bucket.this["logs"].arn}/logs/vpc-flow/AWSLogs/${var.account_id}/*"]
    principals {
      type        = "Service"
      identifiers = ["delivery.logs.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
    condition {
      test     = "StringEquals"
      variable = "s3:x-amz-acl"
      values   = ["bucket-owner-full-control"]
    }
  }

  # Item 25: only CloudTrail, only for this account's trail, only under logs/cloudtrail/.
  dynamic "statement" {
    for_each = var.enable_management_trail ? [1] : []
    content {
      sid       = "CloudTrailAclCheck"
      actions   = ["s3:GetBucketAcl"]
      resources = [aws_s3_bucket.this["logs"].arn]
      principals {
        type        = "Service"
        identifiers = ["cloudtrail.amazonaws.com"]
      }
      condition {
        test     = "StringEquals"
        variable = "aws:SourceArn"
        values   = [local.trail_arn]
      }
    }
  }

  dynamic "statement" {
    for_each = var.enable_management_trail ? [1] : []
    content {
      sid       = "CloudTrailWrite"
      actions   = ["s3:PutObject"]
      resources = ["${aws_s3_bucket.this["logs"].arn}/logs/cloudtrail/AWSLogs/${var.account_id}/*"]
      principals {
        type        = "Service"
        identifiers = ["cloudtrail.amazonaws.com"]
      }
      condition {
        test     = "StringEquals"
        variable = "aws:SourceArn"
        values   = [local.trail_arn]
      }
      condition {
        test     = "StringEquals"
        variable = "s3:x-amz-acl"
        values   = ["bucket-owner-full-control"]
      }
    }
  }

  statement {
    sid       = "VpcFlowLogsAclCheck"
    actions   = ["s3:GetBucketAcl", "s3:ListBucket"]
    resources = [aws_s3_bucket.this["logs"].arn]
    principals {
      type        = "Service"
      identifiers = ["delivery.logs.amazonaws.com"]
    }
    condition {
      test     = "StringEquals"
      variable = "aws:SourceAccount"
      values   = [var.account_id]
    }
  }
}

resource "aws_s3_bucket_policy" "logs" {
  bucket = aws_s3_bucket.this["logs"].id
  policy = data.aws_iam_policy_document.logs.json

  depends_on = [aws_s3_bucket_public_access_block.this]
}

# ------------------------------------------------------------------ audit (item 25)
# CloudTrail event history (90 days of management events, free, always on) is the default audit
# record. One single-Region management-events trail to the logs bucket is optional
# (enable_management_trail, default false): "The first copy of management events within each
# region is delivered free of charge", but only when no other trail already logs this account in
# us-east-1 (https://docs.aws.amazon.com/awscloudtrail/latest/userguide/cloudtrail-trail-manage-costs.html).
# This account is an organization member and an organization trail may already log it; that is
# not checkable without an AWS call, so the human checks (`aws cloudtrail describe-trails
# --include-shadow-trails`, read-only) before enabling. Its log objects expire with logs/ (14 days).
locals {
  trail_name = "${var.name_prefix}-management"
  trail_arn  = "arn:${var.partition}:cloudtrail:${var.region}:${var.account_id}:trail/${local.trail_name}"
}

# Single Region (us-east-1 only, decision 1; a multi-Region trail would duplicate an organization
# trail in other Regions), no KMS key (O6), no CloudWatch Logs delivery (cost), management events
# only (data events are never free).
#trivy:ignore:AVD-AWS-0014
#trivy:ignore:AVD-AWS-0015
#trivy:ignore:AVD-AWS-0162
resource "aws_cloudtrail" "management" {
  count                         = var.enable_management_trail ? 1 : 0
  name                          = local.trail_name
  s3_bucket_name                = aws_s3_bucket.this["logs"].id
  s3_key_prefix                 = "logs/cloudtrail"
  include_global_service_events = true
  is_multi_region_trail         = false
  enable_log_file_validation    = true

  event_selector {
    read_write_type           = "All"
    include_management_events = true
  }

  depends_on = [aws_s3_bucket_policy.logs]
}

output "buckets" {
  value = { for k, v in aws_s3_bucket.this : k => { name = v.bucket, arn = v.arn } }
}

# Log-delivery consumers (ALB access logs, VPC flow logs) use these: they are read through the
# bucket policy resource, so the delivery permissions exist before the consumer is created.
output "logs_bucket_name_with_policy" { value = aws_s3_bucket_policy.logs.bucket }
output "logs_bucket_arn_with_policy" { value = "arn:${var.partition}:s3:::${aws_s3_bucket_policy.logs.bucket}" }
