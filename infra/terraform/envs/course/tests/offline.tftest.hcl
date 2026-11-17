# Offline plan of the whole course root with a mock AWS provider (no credentials, no AWS call):
# `terraform test -var-file=course.tfvars`, run by scripts/test/test-terraform-offline.sh.
# Covers item 29 (scaling-bound validations), item 30 (operations limits reach the task
# environment under their ConfigSchema names), and the envName mapping (no collisions).

mock_provider "aws" {
  override_during = plan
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

# Imports cannot run against a mock provider; these stand in for the imported read-only role.
override_resource {
  target = module.foundation.aws_iam_role.readonly
  values = { arn = "arn:aws:iam::111122223333:role/ScholarChainReadOnly", name = "ScholarChainReadOnly" }
}
override_resource {
  target = module.foundation.aws_iam_role_policy_attachment.readonly
  values = {}
}

variables {
  image_tag = "0123456789abcdef0123456789abcdef01234567"
}

run "defaults" {
  command = plan

  assert {
    condition = (
      local.config_env["SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS"] == "4" &&
      local.config_env["SCHOLARCHAIN_OPERATIONS_SYNCHRONOUS_DEADLINE_MS"] == "15000" &&
      local.config_env["SCHOLARCHAIN_OPERATIONS_MAX_WORKFLOW_RETRIES"] == "2" &&
      local.config_env["SCHOLARCHAIN_RETRIEVAL_CONTEXT_TOKEN_BUDGET"] == "12000"
    )
    error_message = "Item 30: the operations limits must reach the task environment under their ConfigSchema names."
  }

  assert {
    condition     = length(local.config_env) == length(merge(var.app_config, local.infra_config))
    error_message = "Two config paths map to the same SCHOLARCHAIN_* name."
  }

  assert {
    condition = (
      contains(keys(local.config_env), "SCHOLARCHAIN_STORAGE_RAW_BUCKET") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_STORAGE_RAG_BUCKET") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_S3_VECTORS_INDEXES_TOPIC_INSTITUTIONS") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID") &&
      contains(keys(local.config_env), "SCHOLARCHAIN_DYNAMO_DB_RUN_LEDGER")
    )
    error_message = "ConfigSchema.envName mapping is wrong (for example rawBucket must be RAW_BUCKET)."
  }

  assert {
    condition     = output.alb_internal == true
    error_message = "Item 28: the ALB must be internal behind the CloudFront VPC origin by default."
  }
}

run "operations_limits_follow_variables" {
  command = plan
  variables {
    operations_max_concurrent_llm_calls = 2
  }
  assert {
    condition     = local.config_env["SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS"] == "2"
    error_message = "Item 30: the variable must set the task environment value."
  }
}

run "api_min_tasks_zero_refused" {
  command = plan
  variables {
    api_min_tasks = 0
  }
  expect_failures = [var.api_min_tasks]
}

run "api_min_above_max_refused" {
  command = plan
  variables {
    api_min_tasks = 3
    api_max_tasks = 2
  }
  expect_failures = [var.api_min_tasks]
}

run "api_max_tasks_four_refused" {
  command = plan
  variables {
    api_max_tasks = 4
  }
  expect_failures = [var.api_max_tasks]
}

run "max_workers_four_refused" {
  command = plan
  variables {
    max_workers = 4
  }
  expect_failures = [var.max_workers]
}

run "max_workers_zero_refused" {
  command = plan
  variables {
    max_workers = 0
  }
  expect_failures = [var.max_workers]
}

run "operations_key_in_app_config_refused" {
  command = plan
  variables {
    app_config = { "operations.maxConcurrentLlmCalls" = "64" }
  }
  expect_failures = [var.app_config]
}

run "moving_worker_image_tag_refused" {
  command = plan
  variables {
    embedding_worker_image = "example.dkr.ecr.us-east-1.amazonaws.com/worker:latest"
  }
  expect_failures = [var.embedding_worker_image]
}

run "deadline_above_cloudfront_timeout_refused" {
  command = plan
  variables {
    operations_synchronous_deadline_ms = 30000
  }
  expect_failures = [var.operations_synchronous_deadline_ms]
}

run "slow_scale_in_cooldown_refused" {
  command = plan
  variables {
    api_scale_in_cooldown_seconds = 600
  }
  expect_failures = [var.api_scale_in_cooldown_seconds]
}

# P12-R4-06: the root validation matches the worker module precondition (scale-in window at least
# the start cooldown), so a too-short window fails at the variable, not later in the plan.
run "scale_in_window_below_start_cooldown_refused" {
  command = plan
  variables {
    embedding_scale_in_minutes = 4
  }
  expect_failures = [var.embedding_scale_in_minutes]
}

run "longer_start_cooldown_needs_a_longer_scale_in_window" {
  command = plan
  variables {
    embedding_start_cooldown_seconds = 600
    embedding_scale_in_minutes       = 9
  }
  expect_failures = [var.embedding_scale_in_minutes]
}
