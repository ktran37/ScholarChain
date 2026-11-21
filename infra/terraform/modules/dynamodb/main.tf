# DynamoDB (README module 6, decision 8). Source of truth:
# modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/Tables.scala
#   Tables.control      RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry
#   Tables.loaderTables 11 Spark loader tables (partition <entity id>, sort runKey)
#   Tables.queryRuntime QueryJob (jobId), IdempotencyKey (scopedKey)
#   EvidenceLookup      (lookupKey; P15-WO-10, ahead of its storage-api schema: P15-WO-04a item 6)
# Key names: TableSchema.partitionKey/sortKey (all type S); TTL attribute Tables.ExpiresAt
# ("expiresAt") on the disposable tables. config_key is the core config-v1 dynamoDb field
# (ConfigSchema.dynamoDbTable for the 16 tables; P13B-B3 added the optional dynamoDb.queryJob and
# dynamoDb.idempotencyKey fields for the two query runtime tables, which closes I3; P15-WO-11 adds
# dynamoDb.evidenceLookup). All 19 flow through config_table_names; setting any dynamoDb field
# makes the section present, so the 16 required names must be set too, and they are. Until
# P15-WO-11 lands, the config resolver reads only the fields it knows (env overlays are per known
# field), so SCHOLARCHAIN_DYNAMO_DB_EVIDENCE_LOOKUP is ignored, not refused.
#
# PAY_PER_REQUEST: no idle cost and no capacity to size for short live windows. PITR on every table
# without TTL (decision 8). Encryption: the default AWS-owned key (free; override O6).

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "cleanup_mode" { type = bool }

locals {
  tables = {
    "RunLedger"              = { hash = "runId", range = "step", ttl = null, config_key = "runLedger" }
    "EntityLinkCache"        = { hash = "sourceRef", range = "policyVersion", ttl = "expiresAt", config_key = "entityLinkCache" }
    "QuerySession"           = { hash = "sessionId", range = "queryId", ttl = "expiresAt", config_key = "querySession" }
    "EvidenceBundle"         = { hash = "bundleId", range = null, ttl = null, config_key = "evidenceBundle" }
    "ArtifactRegistry"       = { hash = "artifactType", range = "artifactId", ttl = null, config_key = "artifactRegistry" }
    "researcher-metrics"     = { hash = "researcherId", range = "runKey", ttl = null, config_key = "researcherMetrics" }
    "researcher-resolution"  = { hash = "researcherId", range = "runKey", ttl = null, config_key = "researcherResolution" }
    "researcher-uncertainty" = { hash = "researcherId", range = "runKey", ttl = null, config_key = "researcherUncertainty" }
    "component-membership"   = { hash = "researcherId", range = "runKey", ttl = null, config_key = "componentMembership" }
    "community-membership"   = { hash = "researcherId", range = "runKey", ttl = null, config_key = "communityMembership" }
    "bridges"                = { hash = "researcherId", range = "runKey", ttl = null, config_key = "bridges" }
    "coreness"               = { hash = "researcherId", range = "runKey", ttl = null, config_key = "coreness" }
    "path-evidence"          = { hash = "pathId", range = "runKey", ttl = null, config_key = "pathEvidence" }
    "edge-support"           = { hash = "edgeId", range = "runKey", ttl = null, config_key = "edgeSupport" }
    "affiliation-edges"      = { hash = "edgeId", range = "runKey", ttl = null, config_key = "affiliationEdges" }
    "work-topic-links"       = { hash = "edgeId", range = "runKey", ttl = null, config_key = "workTopicLinks" }
    "QueryJob"               = { hash = "jobId", range = null, ttl = "expiresAt", config_key = "queryJob" }
    "IdempotencyKey"         = { hash = "scopedKey", range = null, ttl = "expiresAt", config_key = "idempotencyKey" }
    # P15-WO-10 (human decision 2026-11-20, "Shared lookup table"; binding names in
    # docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md): evidence ID ->
    # bundle, so GET /v1/evidence/{id} works from any API task. lookupKey = a stable hash of
    # (caller principal, evidenceId) from modules/core; item attributes bundleId, expiresAt,
    # schemaVersion. Disposable (TTL, so no PITR); only the API task role may use it.
    "EvidenceLookup" = { hash = "lookupKey", range = null, ttl = "expiresAt", config_key = "evidenceLookup" }
  }

  # RunLedger -> run-ledger; loader table IDs are already kebab-case.
  physical = {
    for id, t in local.tables :
    id => "${var.name_prefix}-${lower(replace(id, "/([a-z0-9])([A-Z])/", "$1-$2"))}"
  }
}

# Encryption uses the AWS-owned key (default, free); a customer-managed key would cost $1/month and
# KMS requests (override O6).
#trivy:ignore:AVD-AWS-0025
resource "aws_dynamodb_table" "this" {
  for_each = local.tables

  name                        = local.physical[each.key]
  billing_mode                = "PAY_PER_REQUEST"
  hash_key                    = each.value.hash
  range_key                   = each.value.range
  deletion_protection_enabled = !var.cleanup_mode

  attribute {
    name = each.value.hash
    type = "S"
  }

  dynamic "attribute" {
    for_each = each.value.range == null ? [] : [each.value.range]
    content {
      name = attribute.value
      type = "S"
    }
  }

  dynamic "ttl" {
    for_each = each.value.ttl == null ? [] : [each.value.ttl]
    content {
      attribute_name = ttl.value
      enabled        = true
    }
  }

  point_in_time_recovery {
    enabled = each.value.ttl == null
  }

  server_side_encryption {
    enabled = false
  }

  tags = { LogicalTable = each.key }
}

output "table_names" { value = { for k, v in aws_dynamodb_table.this : k => v.name } }
output "table_arns" { value = { for k, v in aws_dynamodb_table.this : k => v.arn } }

# config-v1 dynamoDb.<field> -> physical name, for all 19 tables (16 required with the section,
# plus the optional queryJob and idempotencyKey of P13B-B3 and evidenceLookup of P15-WO-10).
output "config_table_names" {
  value = { for k, t in local.tables : t.config_key => aws_dynamodb_table.this[k].name if t.config_key != null }
}
