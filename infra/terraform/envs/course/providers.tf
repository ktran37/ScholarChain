# One provider, us-east-1 (decision 1). CloudFront, Budgets and the CloudFront origin-facing prefix
# list are global or us-east-1 services, so no alias is needed.
#
# Credentials come from the caller's standard AWS environment. For plan the approved profile is
# scholarchain-readonly (docs/agent-runs/phase-12/human-gate-aws-profile.md); apply is a human
# action with the human's own credentials. No credential, profile or account ID is in this file.
provider "aws" {
  region = var.region

  default_tags {
    tags = local.required_tags
  }
}

data "aws_caller_identity" "current" {}
data "aws_partition" "current" {}
