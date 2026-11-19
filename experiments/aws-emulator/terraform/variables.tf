# Emulator-only variables. Every other input of the course modules is a fixed synthetic or course
# value in main.tf (locals), copied from infra/terraform/envs/course/course.tfvars and
# variables.tf defaults; no tfvars file with real values is read (rail R3, R4).

variable "emulator_endpoint" {
  description = "The emulator's endpoint, exactly https://127.0.0.1:<port> (rail R1). No default: bin/stage1-apply.sh passes the value that bin/preflight.sh checked."
  type        = string
  validation {
    condition     = can(regex("^https://127\\.0\\.0\\.1:[0-9]{1,5}$", var.emulator_endpoint))
    error_message = "emulator_endpoint must be exactly https://127.0.0.1:<port> (rail R1)."
  }
}

variable "region" {
  description = "Region for every request (the emulator keeps one Region per instance; the course uses us-east-1)."
  type        = string
  default     = "us-east-1"
  validation {
    condition     = var.region == "us-east-1"
    error_message = "The rehearsal mirrors the course Region us-east-1."
  }
}

variable "provider_max_retries" {
  description = "AWS SDK retries per request. Low, so an emulator gap fails fast instead of retrying."
  type        = number
  default     = 2
  validation {
    condition     = var.provider_max_retries >= 0 && var.provider_max_retries <= 5
    error_message = "provider_max_retries must be 0..5."
  }
}

# Deviation from the course (recorded in README.md): the course queue uses 300 s
# (envs/course/main.tf:272, :321; course.tfvars). Stage 3 uses a short timeout so that Experiment F
# (three receives, then the DLQ) finishes in about a minute.
variable "embedding_visibility_timeout_seconds" {
  description = "SQS visibility timeout of the embedding job queue in the emulator (course: 300)."
  type        = number
  default     = 10
  validation {
    condition     = var.embedding_visibility_timeout_seconds == floor(var.embedding_visibility_timeout_seconds) && var.embedding_visibility_timeout_seconds >= 1 && var.embedding_visibility_timeout_seconds <= 43200
    error_message = "embedding_visibility_timeout_seconds must be a whole number 1..43200."
  }
}

# The course pins the AWS-managed prefix list com.amazonaws.global.cloudfront.origin-facing by ID
# (course.tfvars). That ID is real-AWS data; in the emulator the list may not exist.
#   lookup  : pass null, so modules/network looks the list up by name (data source; tests the emulator)
#   standin : create an emulator-only customer-managed prefix list and pass its ID (labelled
#             STAND-IN; chosen by bin/stage1-apply.sh only when the emulator has no such list)
variable "cloudfront_prefix_list_mode" {
  description = "lookup (modules/network data source) or standin (emulator-only prefix list)."
  type        = string
  default     = "lookup"
  validation {
    condition     = contains(["lookup", "standin"], var.cloudfront_prefix_list_mode)
    error_message = "cloudfront_prefix_list_mode must be lookup or standin."
  }
}

variable "image_tag" {
  description = "Synthetic 40-hex image tag. No image exists in the emulator's ECR; the services are expected not to reach a running task."
  type        = string
  default     = "0000000000000000000000000000000000000000"
  validation {
    condition     = can(regex("^[0-9a-f]{40}$", var.image_tag))
    error_message = "image_tag must be 40 lowercase hex characters."
  }
}
