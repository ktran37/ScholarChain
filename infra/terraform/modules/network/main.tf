# Network (README module 2; decisions 2, 3, 14, 17; overrides O1).
#
#   public subnets  (2 AZs): ECS service tasks, the embedding worker and one-off Fargate tasks
#                            (public IP; no NAT); the ALB only when the CloudFront VPC origin is off
#   private subnets (2 AZs): the internal ALB behind the CloudFront VPC origin (item 28), Neptune,
#                            EMR (no route to the internet: decision 17)
#   The internet gateway stays: tasks use it for egress, and a CloudFront VPC origin requires one
#   in the VPC (https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-vpc-origins.html).
#   gateway endpoints (free): S3 and DynamoDB on both route tables; S3 is also the route for the
#   Neptune bulk loader and for EMR in the private subnets
#   no NAT gateway (about $32/month, more than the $25 cap) and no interface endpoint
#
# Security groups are chained by role. Rules are separate resources (no inline rules) so that the
# rules Amazon EMR adds to its managed security groups are not removed on the next apply.

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "vpc_cidr" { type = string }
variable "availability_zones" { type = list(string) }
variable "region" { type = string }
variable "cloudfront_prefix_list_id" {
  type    = string
  default = null
}
variable "services_port" { type = number }
variable "services_probe_port" { type = number }
variable "flow_log_bucket_arn" { type = string }

locals {
  # Amazon EMR managed policy v2 (AmazonEMRServicePolicy_v2) acts only on resources carrying this tag.
  emr_tag = { "for-use-with-amazon-emr-managed-policies" = "true" }
}

resource "aws_vpc" "this" {
  cidr_block           = var.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true
  tags                 = merge({ Name = "${var.name_prefix}-vpc" }, local.emr_tag)
}

# The default security group allows nothing.
resource "aws_default_security_group" "this" {
  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-default-deny" }
}

resource "aws_internet_gateway" "this" {
  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-igw" }
}

resource "aws_subnet" "public" {
  count                   = 2
  vpc_id                  = aws_vpc.this.id
  availability_zone       = var.availability_zones[count.index]
  cidr_block              = cidrsubnet(var.vpc_cidr, 8, count.index)
  map_public_ip_on_launch = false
  tags                    = { Name = "${var.name_prefix}-public-${var.availability_zones[count.index]}", Tier = "public" }
}

resource "aws_subnet" "private" {
  count             = 2
  vpc_id            = aws_vpc.this.id
  availability_zone = var.availability_zones[count.index]
  cidr_block        = cidrsubnet(var.vpc_cidr, 8, 10 + count.index)
  tags              = merge({ Name = "${var.name_prefix}-private-${var.availability_zones[count.index]}", Tier = "private" }, local.emr_tag)
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-public" }
}

resource "aws_route" "public_internet" {
  route_table_id         = aws_route_table.public.id
  destination_cidr_block = "0.0.0.0/0"
  gateway_id             = aws_internet_gateway.this.id
}

# Private route table: local VPC routes and the gateway endpoints only; no default route.
resource "aws_route_table" "private" {
  vpc_id = aws_vpc.this.id
  tags   = { Name = "${var.name_prefix}-private" }
}

resource "aws_route_table_association" "public" {
  count          = 2
  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

resource "aws_route_table_association" "private" {
  count          = 2
  subnet_id      = aws_subnet.private[count.index].id
  route_table_id = aws_route_table.private.id
}

# Gateway endpoints are free. Default (full-access) endpoint policy: EMR in a private subnet needs
# AWS-owned buckets (AL2023 and EMR repositories, the EMR system log bucket) that a restrictive
# endpoint policy would have to enumerate
# (https://docs.aws.amazon.com/emr/latest/ManagementGuide/private-subnet-iampolicy.html); access to
# ScholarChain buckets is still limited by IAM and bucket policies.
resource "aws_vpc_endpoint" "s3" {
  vpc_id            = aws_vpc.this.id
  service_name      = "com.amazonaws.${var.region}.s3"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = [aws_route_table.public.id, aws_route_table.private.id]
  tags              = { Name = "${var.name_prefix}-s3" }
}

resource "aws_vpc_endpoint" "dynamodb" {
  vpc_id            = aws_vpc.this.id
  service_name      = "com.amazonaws.${var.region}.dynamodb"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = [aws_route_table.public.id, aws_route_table.private.id]
  tags              = { Name = "${var.name_prefix}-dynamodb" }
}

# VPC flow logs (rejected traffic only, to keep the volume small) to the logs bucket.
resource "aws_flow_log" "this" {
  vpc_id               = aws_vpc.this.id
  traffic_type         = "REJECT"
  log_destination_type = "s3"
  log_destination      = "${var.flow_log_bucket_arn}/logs/vpc-flow/"
  tags                 = { Name = "${var.name_prefix}-flow-reject" }
}

# ------------------------------------------------------------------ security groups
data "aws_ec2_managed_prefix_list" "cloudfront" {
  count = var.cloudfront_prefix_list_id == null ? 1 : 0
  name  = "com.amazonaws.global.cloudfront.origin-facing"
}

locals {
  cloudfront_pl = var.cloudfront_prefix_list_id != null ? var.cloudfront_prefix_list_id : data.aws_ec2_managed_prefix_list.cloudfront[0].id

  sgs = {
    alb                = { desc = "ALB: HTTP from CloudFront origin-facing servers only", emr = false }
    service            = { desc = "ECS service tasks: from the ALB only", emr = false }
    batch_neptune      = { desc = "One-off loader task: no inbound; 443 out and Neptune", emr = false }
    batch_internet     = { desc = "One-off embedding and entity-resolution tasks: no inbound; 443 out", emr = false }
    embedding_worker   = { desc = "Embedding-worker service: no inbound; 443 out only (no Neptune use)", emr = false }
    neptune            = { desc = "Neptune: 8182 from the service and loader task groups", emr = false }
    emr_primary        = { desc = "EMR primary (private subnet, custom managed group)", emr = true }
    emr_core           = { desc = "EMR core and task (private subnet, custom managed group)", emr = true }
    emr_service_access = { desc = "EMR service access (private subnet, custom managed group)", emr = true }
  }
}

resource "aws_security_group" "this" {
  for_each    = local.sgs
  name        = "${var.name_prefix}-${replace(each.key, "_", "-")}"
  description = each.value.desc
  vpc_id      = aws_vpc.this.id
  tags        = merge({ Name = "${var.name_prefix}-${replace(each.key, "_", "-")}" }, each.value.emr ? local.emr_tag : {})

  # EMR adds cross-references between its managed groups; revoke them so destroy can finish.
  revoke_rules_on_delete = each.value.emr

}

locals {
  sg = { for k, v in aws_security_group.this : k => v.id }
}

# ---- ALB (decision 3): inbound HTTP only from the CloudFront origin-facing prefix list
resource "aws_vpc_security_group_ingress_rule" "alb_from_cloudfront" {
  security_group_id = local.sg["alb"]
  description       = "HTTP from CloudFront origin-facing servers"
  ip_protocol       = "tcp"
  from_port         = 80
  to_port           = 80
  prefix_list_id    = local.cloudfront_pl
}

resource "aws_vpc_security_group_egress_rule" "alb_to_service" {
  security_group_id            = local.sg["alb"]
  description                  = "Forward to the service port"
  ip_protocol                  = "tcp"
  from_port                    = var.services_port
  to_port                      = var.services_port
  referenced_security_group_id = local.sg["service"]
}

resource "aws_vpc_security_group_egress_rule" "alb_to_probe" {
  security_group_id            = local.sg["alb"]
  description                  = "Health checks to the probe port"
  ip_protocol                  = "tcp"
  from_port                    = var.services_probe_port
  to_port                      = var.services_probe_port
  referenced_security_group_id = local.sg["service"]
}

# ---- service tasks (decisions 6, 14; I2)
resource "aws_vpc_security_group_ingress_rule" "service_from_alb" {
  security_group_id            = local.sg["service"]
  description                  = "Client traffic from the ALB"
  ip_protocol                  = "tcp"
  from_port                    = var.services_port
  to_port                      = var.services_port
  referenced_security_group_id = local.sg["alb"]
}

resource "aws_vpc_security_group_ingress_rule" "service_probe_from_alb" {
  security_group_id            = local.sg["service"]
  description                  = "ALB health check to the probe listener only"
  ip_protocol                  = "tcp"
  from_port                    = var.services_probe_port
  to_port                      = var.services_probe_port
  referenced_security_group_id = local.sg["alb"]
}

# Decision 14 (second correction, item 14): 443 to the internet (Anthropic, Voyage, ECR, Secrets
# Manager, CloudWatch Logs, S3 Vectors, SQS, and S3/DynamoDB through the gateway endpoints) plus
# 8182 to the Neptune group only. The embedding worker gets 443 only: the embedding and vector-load
# code (modules/storage/.../load/VectorLoad.scala, VectorBatches.scala, EmbeddingCache.scala) makes
# no Neptune call; it reads S3 and DynamoDB, calls Voyage (or Bedrock), and writes S3 Vectors.
resource "aws_vpc_security_group_egress_rule" "https_out" {
  for_each          = toset(["service", "batch_neptune", "batch_internet", "embedding_worker"])
  security_group_id = local.sg[each.value]
  description       = "HTTPS to AWS APIs and the model provider APIs (no NAT, no interface endpoints)"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  cidr_ipv4         = "0.0.0.0/0"
}

resource "aws_vpc_security_group_egress_rule" "to_neptune" {
  for_each                     = toset(["service", "batch_neptune"])
  security_group_id            = local.sg[each.value]
  description                  = "Gremlin and openCypher to Neptune"
  ip_protocol                  = "tcp"
  from_port                    = 8182
  to_port                      = 8182
  referenced_security_group_id = local.sg["neptune"]
}

# ---- Neptune (decision 5)
resource "aws_vpc_security_group_ingress_rule" "neptune_from" {
  for_each                     = toset(["service", "batch_neptune"])
  security_group_id            = local.sg["neptune"]
  description                  = "8182 from ${each.value}"
  ip_protocol                  = "tcp"
  from_port                    = 8182
  to_port                      = 8182
  referenced_security_group_id = local.sg[each.value]
}

# The bulk loader reads graph/neptune-load/ from S3 through the gateway endpoint.
resource "aws_vpc_security_group_egress_rule" "neptune_to_s3" {
  security_group_id = local.sg["neptune"]
  description       = "Bulk loader to S3 (gateway endpoint)"
  ip_protocol       = "tcp"
  from_port         = 443
  to_port           = 443
  prefix_list_id    = aws_vpc_endpoint.s3.prefix_list_id
}

# ---- EMR in private subnets, release 7.x
# Rules from https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-man-sec-groups.html
# (private subnets). Egress is the documented minimum (the "All traffic 0.0.0.0/0" default is not
# created): S3 prefix list, the other cluster groups, and 9443 to service access. No rule allows
# inbound from 0.0.0.0/0 (EMR block public access).
resource "aws_vpc_security_group_ingress_rule" "emr_intra" {
  for_each = {
    primary_from_primary = ["emr_primary", "emr_primary"]
    primary_from_core    = ["emr_primary", "emr_core"]
    core_from_core       = ["emr_core", "emr_core"]
    core_from_primary    = ["emr_core", "emr_primary"]
  }
  security_group_id            = local.sg[each.value[0]]
  description                  = "Cluster-internal traffic (${each.key})"
  ip_protocol                  = "-1"
  referenced_security_group_id = local.sg[each.value[1]]
}

resource "aws_vpc_security_group_ingress_rule" "emr_from_service_access" {
  for_each                     = toset(["emr_primary", "emr_core"])
  security_group_id            = local.sg[each.value]
  description                  = "Cluster manager to nodes (8443; EMR 7.x and earlier)"
  ip_protocol                  = "tcp"
  from_port                    = 8443
  to_port                      = 8443
  referenced_security_group_id = local.sg["emr_service_access"]
}

resource "aws_vpc_security_group_ingress_rule" "service_access_from_primary" {
  security_group_id            = local.sg["emr_service_access"]
  description                  = "Primary to service access (9443; EMR 5.30 to 7.x, also the auto-termination metrics path)"
  ip_protocol                  = "tcp"
  from_port                    = 9443
  to_port                      = 9443
  referenced_security_group_id = local.sg["emr_primary"]
}

resource "aws_vpc_security_group_egress_rule" "service_access_to_nodes" {
  for_each                     = toset(["emr_primary", "emr_core"])
  security_group_id            = local.sg["emr_service_access"]
  description                  = "Service access to nodes (8443)"
  ip_protocol                  = "tcp"
  from_port                    = 8443
  to_port                      = 8443
  referenced_security_group_id = local.sg[each.value]
}

resource "aws_vpc_security_group_egress_rule" "emr_to_s3" {
  for_each          = toset(["emr_primary", "emr_core"])
  security_group_id = local.sg[each.value]
  description       = "S3 through the gateway endpoint"
  ip_protocol       = "tcp"
  from_port         = 0
  to_port           = 65535
  prefix_list_id    = aws_vpc_endpoint.s3.prefix_list_id
}

resource "aws_vpc_security_group_egress_rule" "emr_intra" {
  for_each = {
    primary_to_primary = ["emr_primary", "emr_primary"]
    primary_to_core    = ["emr_primary", "emr_core"]
    core_to_core       = ["emr_core", "emr_core"]
    core_to_primary    = ["emr_core", "emr_primary"]
  }
  security_group_id            = local.sg[each.value[0]]
  description                  = "Cluster-internal traffic (${each.key})"
  ip_protocol                  = "-1"
  referenced_security_group_id = local.sg[each.value[1]]
}

resource "aws_vpc_security_group_egress_rule" "emr_to_service_access" {
  for_each = {
    primary_9443 = ["emr_primary", 9443]
    core_9443    = ["emr_core", 9443]
    primary_443  = ["emr_primary", 443]
    core_443     = ["emr_core", 443]
  }
  security_group_id            = local.sg[each.value[0]]
  description                  = "To service access (${each.key})"
  ip_protocol                  = "tcp"
  from_port                    = each.value[1]
  to_port                      = each.value[1]
  referenced_security_group_id = local.sg["emr_service_access"]
}

output "vpc_id" { value = aws_vpc.this.id }
output "public_subnet_ids" { value = aws_subnet.public[*].id }
output "private_subnet_ids" { value = aws_subnet.private[*].id }
output "security_group_ids" { value = local.sg }
output "s3_prefix_list_id" { value = aws_vpc_endpoint.s3.prefix_list_id }
