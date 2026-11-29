# P12-R4-01: what a rollback (an image_tag change and nothing else) plans, on a mock AWS provider
# (no credentials, no AWS call). Run 1 APPLIES the root with image tag A to the mock provider (the
# state lives only in this test run); run 2 plans tag A again and must change nothing (the
# no-drift plan, P12-R6-02); run 3 plans the same configuration with image tag B.
# Computed values are produced only at apply (the default override_during), so a replaced
# resource's new ARN is unknown in run 3, as it is against AWS.
#
# scripts/test/test-terraform-offline.sh reads run 3's plan from `terraform test -verbose` and
# compares its exact set of changed addresses and actions with
# scripts/test/fixtures/rollback-image-tag-plan.json, which test-rollback.sh feeds to rollback.sh.
# So the rollback test plans what this configuration really plans.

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
  # ARN-shaped values where the provider validates an ARN that another resource receives.
  mock_resource "aws_ecs_task_definition" {
    defaults = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-mock:1", revision = 1 }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:us-east-1:111122223333:mock" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::111122223333:role/mock" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:/mock" }
  }
  mock_resource "aws_lb" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:111122223333:loadbalancer/app/mock/0123456789abcdef", arn_suffix = "app/mock/0123456789abcdef" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:111122223333:targetgroup/mock/0123456789abcdef", arn_suffix = "targetgroup/mock/0123456789abcdef" }
  }
  # P10-LATE-01b: the graph listener rule validates its listener_arn.
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:111122223333:listener/app/mock/0123456789abcdef/0123456789abcdef" }
  }
  mock_resource "aws_appautoscaling_policy" {
    defaults = { arn = "arn:aws:autoscaling:us-east-1:111122223333:scalingPolicy:mock-policy-id:resource/ecs/service/scholarchain-course/mock:policyName/mock" }
  }
  mock_resource "aws_sfn_state_machine" {
    defaults = { arn = "arn:aws:states:us-east-1:111122223333:stateMachine:mock" }
  }
}

# Each batch task definition's ARN names its own family (the batch-runner precondition checks it).
override_resource {
  target = module.runtime.aws_ecs_task_definition.batch["loader"]
  values = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:1", revision = 1 }
}
override_resource {
  target = module.runtime.aws_ecs_task_definition.batch["embedding"]
  values = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-embedding:1", revision = 1 }
}
override_resource {
  target = module.runtime.aws_ecs_task_definition.batch["entity-resolution"]
  values = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-entity-resolution:1", revision = 1 }
}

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

run "deploy_revision_a" {
  command = apply
  variables {
    image_tag = "0123456789abcdef0123456789abcdef01234567"
  }
}

# P12-R6-02: rollback.sh first plans HEAD at the DEPLOYED image tag and refuses unless that plan
# changes nothing. This run plans the same configuration again at revision A, after the apply of
# run 1; scripts/test/test-terraform-offline.sh reads its plan from `terraform test -verbose` and
# requires zero resource changes (no create, update, delete, replace or import). A perpetual diff
# in this configuration (a value that differs on every plan) would fail here, offline, instead of
# making every real rollback refuse. The real provider can still differ (a provider-side
# normalization); that is the live check "the first real rollback: an empty no-drift plan".
run "no_drift_plan_at_revision_a" {
  command = plan
  variables {
    image_tag = "0123456789abcdef0123456789abcdef01234567"
  }
}

run "rollback_plan_to_revision_b" {
  command = plan
  variables {
    image_tag = "89abcdef0123456789abcdef0123456789abcdef"
  }
  # A mock provider cannot say which attribute changes force a replacement, so it plans the task
  # definitions as in-place updates. The real provider replaces a task definition whose container
  # definitions change (an ECS task definition revision is immutable; a change registers a new
  # revision), so its new ARN is unknown in the plan. This replace list reproduces exactly that for
  # the six task definitions whose image follows image_tag (P10-LATE-01b: plus graph); nothing else
  # is forced.
  plan_options {
    replace = [
      module.runtime.aws_ecs_task_definition.services,
      module.runtime.aws_ecs_task_definition.graph,
      module.runtime.aws_ecs_task_definition.batch["loader"],
      module.runtime.aws_ecs_task_definition.batch["embedding"],
      module.runtime.aws_ecs_task_definition.batch["entity-resolution"],
      module.embedding_worker.aws_ecs_task_definition.worker,
    ]
  }

  # The batch-task role's RunTask resources are family ARNs (no revision), so they stay known and
  # unchanged when the task definitions are replaced.
  assert {
    condition = toset([for s in jsondecode(module.batch_runner.sfn_policy).Statement : s.Resource if s.Sid == "RunBatchTaskDefinitions"][0]) == toset([
      "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-loader:*",
      "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-embedding:*",
      "arn:aws:ecs:us-east-1:111122223333:task-definition/scholarchain-course-entity-resolution:*",
    ])
    error_message = "RunTask: family ARNs (:*), independent of the task-definition revision."
  }
}
