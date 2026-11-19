# Rail R1: never real AWS.
#
# 1. allowed_account_ids = ["000000000000"]: the provider fetches the caller's account (STS
#    GetCallerIdentity) before any plan or apply and stops if it is not the emulator's single
#    account (https://docs.aws.amazon.com/emulator/latest/userguide/point-sdk-to-emulator.html,
#    "To check that you're using the emulator": "The emulator uses one account, 000000000000").
#    skip_requesting_account_id and skip_credentials_validation are deliberately NOT set, so the
#    account check always runs (the offline test asserts both are absent).
# 2. An explicit endpoints {} entry for every service the modules call, all set to
#    var.emulator_endpoint (validated to be https://127.0.0.1:<port>). The service list and the
#    resource types behind each entry are in README.md ("Rail R1: services and endpoints"); the
#    offline test test/run-tests.sh derives the services from the module sources and fails if one
#    is missing here.
#    Why explicit entries and not only AWS_ENDPOINT_URL: the terraform MCP provider docs were not
#    available to this agent. The provider's own guide at the pinned tag
#    (https://raw.githubusercontent.com/hashicorp/terraform-provider-aws/v6.73.0/website/docs/guides/custom-service-endpoints.html.markdown,
#    "Getting Started with Custom Endpoints") says AWS_ENDPOINT_URL is honoured, but it ranks
#    "Endpoints defined on the provider" first and lets AWS_IGNORE_CONFIGURED_ENDPOINT_URLS switch
#    the environment variables off. Explicit entries cannot be switched off that way, so they are
#    the primary rail; AWS_ENDPOINT_URL (checked by bin/preflight.sh) and the emulator's shared
#    config file (endpoint_url) are the second and third layers for any service not listed.
# 3. s3_use_path_style: the emulator does not accept the bucket name in the host name (same page,
#    "Host names that your SDK changes", Amazon S3).
# Credentials and the CA bundle come from the emulator's files through AWS_SHARED_CREDENTIALS_FILE,
# AWS_CONFIG_FILE and AWS_CA_BUNDLE, which bin/preflight.sh checks; no credential is in this file.
provider "aws" {
  region              = var.region
  allowed_account_ids = ["000000000000"]
  s3_use_path_style   = true
  max_retries         = var.provider_max_retries

  # Never ask an EC2 instance metadata service for credentials.
  skip_metadata_api_check = true

  endpoints {
    appautoscaling = var.emulator_endpoint
    budgets        = var.emulator_endpoint
    ce             = var.emulator_endpoint
    cloudfront     = var.emulator_endpoint
    cloudtrail     = var.emulator_endpoint
    cloudwatch     = var.emulator_endpoint
    dynamodb       = var.emulator_endpoint
    ec2            = var.emulator_endpoint
    ecr            = var.emulator_endpoint
    ecs            = var.emulator_endpoint
    elb            = var.emulator_endpoint
    elbv2          = var.emulator_endpoint
    events         = var.emulator_endpoint
    iam            = var.emulator_endpoint
    logs           = var.emulator_endpoint
    neptune        = var.emulator_endpoint
    rds            = var.emulator_endpoint
    s3             = var.emulator_endpoint
    s3vectors      = var.emulator_endpoint
    secretsmanager = var.emulator_endpoint
    sfn            = var.emulator_endpoint
    sns            = var.emulator_endpoint
    sqs            = var.emulator_endpoint
    sts            = var.emulator_endpoint
  }

  default_tags {
    tags = local.required_tags
  }
}

data "aws_caller_identity" "current" {}
data "aws_partition" "current" {}
