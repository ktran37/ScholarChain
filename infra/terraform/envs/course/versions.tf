# Provider and Terraform pins (README Phase 12 module 1, "Provider versions pinned").
#
# hashicorp/aws 6.73.0 is the newest release on 2026-11-16 and ships the S3 Vectors resources
# (aws_s3vectors_vector_bucket, aws_s3vectors_index, aws_s3vectors_vector_bucket_policy), checked
# with `terraform providers schema -json` after `terraform init` (P12-WO-02 report). The exact pin
# plus the committed .terraform.lock.hcl make every plan use the same provider build.
#
# State: local (decision 12, override O8). The remote-state design (S3 backend with the native
# S3 lockfile, SSE, versioning) is documented in infra/terraform/README.md and not built.
terraform {
  required_version = ">= 1.16.0, < 1.17.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "= 6.73.0"
    }
  }
}
