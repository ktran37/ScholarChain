# P16-WO-01c: the targeted plan kind of scripts/plan.sh --anthropic-secret, on a mock AWS provider
# (no credentials, no AWS call). The target below must be exactly the -target of plan.sh
# (scripts/test/test-terraform-offline.sh compares the two texts). That script also reads this
# run's plan from `terraform test -json -verbose` and requires exactly ONE change: the create of the
# Anthropic secret's metadata, with no import (the import blocks of the read-only role in main.tf
# are not targeted, so they are not planned) and no other resource.
#
# Why this one address is enough: the secret is encrypted with the AWS-managed key
# aws/secretsmanager (modules/identity, decision 4, override O6), so no customer KMS key or alias
# exists to target; it has no resource policy and no secret version (the value is put in place by
# the human after the apply, outside Terraform). Its only inputs are var.name_prefix and
# var.cleanup_mode, which are variables, not resources.

mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "111122223333", arn = "arn:aws:iam::111122223333:root" }
  }
  mock_data "aws_partition" {
    defaults = { partition = "aws" }
  }
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
  mock_data "aws_elb_service_account" {
    defaults = { arn = "arn:aws:iam::111122223333:root" }
  }
}

# Imports cannot run against a mock provider; these stand in for the imported read-only role. In a
# targeted plan they are not planned at all (checked by test-terraform-offline.sh).
override_resource {
  target = module.foundation.aws_iam_role.readonly
  values = { arn = "arn:aws:iam::111122223333:role/ScholarChainReadOnly", name = "ScholarChainReadOnly" }
}
override_resource {
  target = module.foundation.aws_iam_role_policy_attachment.readonly
  values = {}
}
override_resource {
  target = module.foundation.aws_iam_role_policy.readonly_s3vectors
  values = {}
}

variables {
  image_tag = "0123456789abcdef0123456789abcdef01234567"
}

run "anthropic_secret_plan" {
  command = plan

  plan_options {
    target = [module.identity.aws_secretsmanager_secret.this["anthropic"]]
  }

  # A root-level test cannot read a child module's resource, so the secret's own values (name
  # scholarchain-course/anthropic, recovery_window_in_days = 0, no kms_key_id) are checked by
  # test-terraform-offline.sh on this run's plan JSON.
  assert {
    condition     = keys(output.secret_arns) == ["anthropic"]
    error_message = "The targeted plan must hold the Anthropic secret and no other secret."
  }

  assert {
    condition     = output.api_token_secret_arn == null
    error_message = "api_token_secret_arn must evaluate (to null) in a plan without the api-token secret."
  }
}
