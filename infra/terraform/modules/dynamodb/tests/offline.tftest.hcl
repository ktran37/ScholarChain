# Offline plan of modules/dynamodb with a mock AWS provider (no credentials, no AWS call), run by
# scripts/test/test-terraform-offline.sh. P15-WO-10 (human decision 2026-11-20, "Shared lookup
# table"; design docs/agent-runs/phase-15/work-orders/P15-WO-EV-shared-evidence-lookup.md): the
# EvidenceLookup table, so GET /v1/evidence/{id} works from any API task. Also the module-wide rules
# the new table must follow: on-demand, PITR exactly on the tables without TTL, the AWS-owned key.

mock_provider "aws" {
  override_during = plan
}

variables {
  name_prefix  = "scholarchain-course"
  cleanup_mode = true
}

run "evidence_lookup_table" {
  command = plan

  assert {
    condition = (
      aws_dynamodb_table.this["EvidenceLookup"].name == "scholarchain-course-evidence-lookup" &&
      aws_dynamodb_table.this["EvidenceLookup"].hash_key == "lookupKey" &&
      aws_dynamodb_table.this["EvidenceLookup"].range_key == null &&
      aws_dynamodb_table.this["EvidenceLookup"].billing_mode == "PAY_PER_REQUEST"
    )
    error_message = "P15-WO-10: EvidenceLookup is scholarchain-course-evidence-lookup, partition key lookupKey, no sort key, on-demand."
  }
  assert {
    condition     = [for a in aws_dynamodb_table.this["EvidenceLookup"].attribute : { name = a.name, type = a.type }] == [{ name = "lookupKey", type = "S" }]
    error_message = "P15-WO-10: the only key attribute is lookupKey (string); bundleId, expiresAt and schemaVersion are item attributes, not key attributes."
  }
  assert {
    condition = (
      one(aws_dynamodb_table.this["EvidenceLookup"].ttl).attribute_name == "expiresAt" &&
      one(aws_dynamodb_table.this["EvidenceLookup"].ttl).enabled == true &&
      one(aws_dynamodb_table.this["EvidenceLookup"].point_in_time_recovery).enabled == false
    )
    error_message = "P15-WO-10: TTL on expiresAt; PITR off (a disposable TTL table, the module's rule)."
  }
  assert {
    condition = (
      one(aws_dynamodb_table.this["EvidenceLookup"].server_side_encryption).enabled == false &&
      aws_dynamodb_table.this["EvidenceLookup"].tags == tomap({ LogicalTable = "EvidenceLookup" }) &&
      aws_dynamodb_table.this["EvidenceLookup"].deletion_protection_enabled == false
    )
    error_message = "P15-WO-10: the module's encryption (AWS-owned key, override O6), its LogicalTable tag, and no deletion protection in cleanup mode."
  }
  assert {
    condition     = output.config_table_names["evidenceLookup"] == "scholarchain-course-evidence-lookup" && output.table_names["EvidenceLookup"] == "scholarchain-course-evidence-lookup"
    error_message = "P15-WO-10: config key evidenceLookup carries the physical name (the same path as evidenceBundle)."
  }
  assert {
    condition     = length(aws_dynamodb_table.this) == 19 && length(output.config_table_names) == 19
    error_message = "P15-WO-10: 19 tables (the 18 before plus EvidenceLookup), each with its config key."
  }
}

# The module-wide rules, over every table (the new one included).
run "module_rules" {
  command = plan

  assert {
    condition = alltrue([for k, t in aws_dynamodb_table.this :
      one(t.point_in_time_recovery).enabled == (local.tables[k].ttl == null) && t.billing_mode == "PAY_PER_REQUEST" && one(t.server_side_encryption).enabled == false
    ])
    error_message = "Decision 8: PITR exactly on the tables without TTL; every table on-demand with the AWS-owned key."
  }
  assert {
    condition = toset([for k, t in local.tables : k if t.ttl == "expiresAt"]) == toset([
      "EntityLinkCache", "QuerySession", "QueryJob", "IdempotencyKey", "EvidenceLookup",
    ])
    error_message = "The TTL (disposable) tables are EntityLinkCache, QuerySession, QueryJob, IdempotencyKey and EvidenceLookup."
  }
}

run "deletion_protection_outside_cleanup_mode" {
  command = plan
  variables {
    cleanup_mode = false
  }
  assert {
    condition     = alltrue([for k, t in aws_dynamodb_table.this : t.deletion_protection_enabled])
    error_message = "Outside cleanup mode every table, EvidenceLookup included, has deletion protection."
  }
}
