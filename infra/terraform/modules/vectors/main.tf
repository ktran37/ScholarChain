# S3 Vectors (README module 8, decision 9). One vector bucket, the five README indexes
# (README "S3 Vectors design"; VectorIndexes.ids in
# modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/VectorIndexes.scala),
# float32, dimension 256 (voyage-4-lite), cosine (config-v1 s3Vectors.distanceMetric), and the four
# non-filterable metadata keys declared at creation (VectorIndexes: summaryId, textRef, textHash,
# schemaVersion). Every other metadata key is filterable by default. Encryption: SSE-S3 (AES256).
# Access: identity policies on the task roles only (no bucket policy grants anyone else access).

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "name_suffix" { type = string }
variable "dimension" { type = number }
variable "partition" { type = string }

locals {
  index_names = [
    "researcher-profile-v1",
    "collaboration-community-v1",
    "paper-abstract-v1",
    "collaboration-path-v1",
    "topic-institution-summary-v1",
  ]
  non_filterable = ["summaryId", "textRef", "textHash", "schemaVersion"]
}

resource "aws_s3vectors_vector_bucket" "this" {
  vector_bucket_name = "${var.name_prefix}-${var.name_suffix}-vectors"

  encryption_configuration {
    sse_type = "AES256"
  }
}

resource "aws_s3vectors_index" "this" {
  for_each = toset(local.index_names)

  vector_bucket_name = aws_s3vectors_vector_bucket.this.vector_bucket_name
  index_name         = each.value
  data_type          = "float32"
  dimension          = var.dimension
  distance_metric    = "cosine"

  metadata_configuration {
    non_filterable_metadata_keys = local.non_filterable
  }

  encryption_configuration {
    sse_type = "AES256"
  }
}

output "vector_bucket_name" { value = aws_s3vectors_vector_bucket.this.vector_bucket_name }
output "vector_bucket_arn" { value = aws_s3vectors_vector_bucket.this.vector_bucket_arn }
output "index_names" { value = { for k, v in aws_s3vectors_index.this : k => v.index_name } }
output "index_arns" { value = { for k, v in aws_s3vectors_index.this : k => v.index_arn } }
