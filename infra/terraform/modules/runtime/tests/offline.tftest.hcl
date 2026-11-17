# Offline plan of modules/runtime with a mock AWS provider (no credentials, no AWS call), run by
# scripts/test/test-terraform-offline.sh. Covers item 24 (ALB-request-count scaling), item 27 (ECR
# lifecycle), item 28 (internal ALB behind a CloudFront VPC origin, and the fallback), item 29 (the
# API starts at api_min_tasks with api_min..api_max) and item 30 (config env reaches the task).

mock_provider "aws" {
  override_during = plan
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::111122223333:role/mock-role" }
  }
  mock_resource "aws_lb" {
    defaults = {
      arn        = "arn:aws:elasticloadbalancing:us-east-1:111122223333:loadbalancer/app/scholarchain-course-alb/0123456789abcdef"
      arn_suffix = "app/scholarchain-course-alb/0123456789abcdef"
      dns_name   = "internal-scholarchain-course-alb-1.us-east-1.elb.amazonaws.com"
    }
  }
  mock_resource "aws_lb_target_group" {
    defaults = {
      arn        = "arn:aws:elasticloadbalancing:us-east-1:111122223333:targetgroup/scholarchain-course-svc/0123456789abcdef"
      arn_suffix = "targetgroup/scholarchain-course-svc/0123456789abcdef"
    }
  }
  mock_resource "aws_ecr_repository" {
    defaults = { arn = "arn:aws:ecr:us-east-1:111122223333:repository/mock", repository_url = "111122223333.dkr.ecr.us-east-1.amazonaws.com/mock" }
  }
  mock_resource "aws_cloudwatch_log_group" {
    defaults = { arn = "arn:aws:logs:us-east-1:111122223333:log-group:/mock" }
  }
  mock_resource "aws_ecs_cluster" {
    defaults = { arn = "arn:aws:ecs:us-east-1:111122223333:cluster/scholarchain-course" }
  }
  mock_resource "aws_ecs_task_definition" {
    defaults = { arn = "arn:aws:ecs:us-east-1:111122223333:task-definition/mock:1" }
  }
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
}

variables {
  name_prefix        = "scholarchain-course"
  account_id         = "111122223333"
  partition          = "aws"
  region             = "us-east-1"
  cleanup_mode       = true
  log_retention_days = 3
  vpc_id             = "vpc-0123456789abcdef0"
  public_subnet_ids  = ["subnet-0000000000000000a", "subnet-0000000000000000b"]
  private_subnet_ids = ["subnet-0000000000000000c", "subnet-0000000000000000d"]
  security_group_ids = { alb = "sg-0000000000000000a", service = "sg-0000000000000000b" }
  logs_bucket_name   = "scholarchain-course-logs"
  bucket_arns = {
    raw     = "arn:aws:s3:::r", curated = "arn:aws:s3:::c", graph = "arn:aws:s3:::g", rag = "arn:aws:s3:::rg",
    reports = "arn:aws:s3:::rp", logs = "arn:aws:s3:::l", artifact = "arn:aws:s3:::a"
  }
  table_arns = { for n in [
    "RunLedger", "ArtifactRegistry", "EntityLinkCache", "QuerySession", "EvidenceBundle", "QueryJob", "IdempotencyKey",
    "researcher-metrics", "researcher-resolution", "researcher-uncertainty", "component-membership", "community-membership",
    "bridges", "coreness", "path-evidence", "edge-support", "affiliation-edges", "work-topic-links",
  ] : n => "arn:aws:dynamodb:us-east-1:111122223333:table/${n}" }
  vector_index_arns    = { i = "arn:aws:s3vectors:us-east-1:111122223333:bucket/v/index/i" }
  vector_bucket_arn    = "arn:aws:s3vectors:us-east-1:111122223333:bucket/v"
  neptune_resource_arn = "arn:aws:neptune-db:us-east-1:111122223333:cluster-ABC/*"
  secret_arns = {
    "api-token" = "arn:aws:secretsmanager:us-east-1:111122223333:secret:a"
    anthropic   = "arn:aws:secretsmanager:us-east-1:111122223333:secret:b"
    voyage      = "arn:aws:secretsmanager:us-east-1:111122223333:secret:c"
  }
  image_tag                      = "0123456789abcdef0123456789abcdef01234567"
  service_cpu                    = 256
  service_memory                 = 1024
  api_min_tasks                  = 1
  api_max_tasks                  = 3
  api_requests_per_target        = 60
  api_scale_in_cooldown_seconds  = 120
  api_scale_out_cooldown_seconds = 60
  cloudfront_vpc_origin_enabled  = true
  services_port                  = 8080
  services_probe_port            = 8081
  cpu_architecture               = "ARM64"
  config_env                     = { SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS = "4" }
  neptune_loader_role_arn        = "arn:aws:iam::111122223333:role/loader"
  enable_bedrock_invoke          = false
  bedrock_model_ids              = ["amazon.titan-embed-text-v2:0"]
  bedrock_inference_profile_ids  = []
}

run "vpc_origin_internal_alb" {
  command = plan

  assert {
    condition     = aws_lb.this.internal == true && toset(aws_lb.this.subnets) == toset(var.private_subnet_ids)
    error_message = "Item 28: the ALB must be internal, in the private subnets."
  }
  assert {
    condition     = length(aws_cloudfront_vpc_origin.alb) == 1
    error_message = "Item 28: one CloudFront VPC origin."
  }
  assert {
    condition = alltrue([for o in aws_cloudfront_distribution.this.origin :
    length(o.vpc_origin_config) == 1 && length(o.custom_origin_config) == 0])
    error_message = "Item 28: the distribution origin must use the VPC origin, not a custom (public) origin."
  }
  assert {
    condition     = one(aws_cloudfront_vpc_origin.alb[0].vpc_origin_endpoint_config).origin_protocol_policy == "http-only"
    error_message = "VPC origin protocol."
  }
}

run "public_alb_fallback" {
  command = plan
  variables {
    cloudfront_vpc_origin_enabled = false
  }
  assert {
    condition     = aws_lb.this.internal == false && toset(aws_lb.this.subnets) == toset(var.public_subnet_ids) && length(aws_cloudfront_vpc_origin.alb) == 0
    error_message = "With the VPC origin off the ALB is internet-facing in the public subnets."
  }
  assert {
    condition     = alltrue([for o in aws_cloudfront_distribution.this.origin : length(o.custom_origin_config) == 1 && length(o.vpc_origin_config) == 0])
    error_message = "With the VPC origin off the distribution uses a custom origin."
  }
}

run "api_scaling" {
  command = plan

  assert {
    condition     = aws_ecs_service.services.desired_count == 1 && aws_appautoscaling_target.services.min_capacity == 1 && aws_appautoscaling_target.services.max_capacity == 3
    error_message = "Item 29: the API starts at api_min_tasks (1) and scales 1..3."
  }
  assert {
    condition = (
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).predefined_metric_specification[0].predefined_metric_type == "ALBRequestCountPerTarget" &&
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).predefined_metric_specification[0].resource_label == "app/scholarchain-course-alb/0123456789abcdef/targetgroup/scholarchain-course-svc/0123456789abcdef"
    )
    error_message = "Item 24: target tracking on ALBRequestCountPerTarget for this ALB and target group."
  }
  assert {
    condition = (
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).target_value == 60 &&
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).scale_in_cooldown == 120 &&
      one(aws_appautoscaling_policy.requests.target_tracking_scaling_policy_configuration).scale_out_cooldown == 60
    )
    error_message = "Item 24: target value and cooldowns come from the variables."
  }
}

run "api_scaling_bounds_follow_variables" {
  command = plan
  variables {
    api_min_tasks = 2
    api_max_tasks = 2
  }
  assert {
    condition     = aws_ecs_service.services.desired_count == 2 && aws_appautoscaling_target.services.min_capacity == 2 && aws_appautoscaling_target.services.max_capacity == 2
    error_message = "Item 29: bounds change without editing the module."
  }
}

run "ecr_lifecycle" {
  command = plan
  assert {
    condition = alltrue([for k, p in aws_ecr_lifecycle_policy.this :
      length([for r in jsondecode(p.policy).rules : r if r.selection.tagStatus == "untagged" && r.selection.countType == "sinceImagePushed" && r.selection.countNumber == 1]) == 1 &&
      length([for r in jsondecode(p.policy).rules : r if r.selection.tagStatus == "any" && r.selection.countType == "imageCountMoreThan" && r.selection.countNumber == 5]) == 1
    ]) && length(aws_ecr_lifecycle_policy.this) == 2
    error_message = "Item 27: every repository keeps the last 5 images and expires untagged images after 1 day."
  }
}

run "task_environment" {
  command = plan
  assert {
    condition = contains(
      [for e in jsondecode(aws_ecs_task_definition.services.container_definitions)[0].environment : "${e.name}=${e.value}"],
      "SCHOLARCHAIN_OPERATIONS_MAX_CONCURRENT_LLM_CALLS=4"
    )
    error_message = "Item 30: the config environment reaches the API task definition."
  }
}
