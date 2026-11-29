# Outputs consumed by scripts/*.sh (names, ARNs and URLs only; no secret value exists anywhere in
# this configuration). Scripts read them with `terraform output -json`.

output "region" { value = var.region }
output "environment" { value = var.environment }

output "bucket_names" { value = { for k, v in module.data_lake.buckets : k => v.name } }

# Physical table names: the 16 config-v1 tables and QueryJob and IdempotencyKey (decision 8, I3).
output "dynamodb_table_names" { value = module.dynamodb.table_names }
output "dynamodb_config_table_names" { value = module.dynamodb.config_table_names }

output "neptune_endpoint" { value = module.neptune.endpoint }
output "neptune_reader_endpoint" { value = module.neptune.reader_endpoint }
output "neptune_port" { value = module.neptune.port }
output "neptune_cluster_identifier" { value = module.neptune.cluster_identifier }
output "neptune_bulk_loader_role_arn" { value = module.neptune.loader_role_arn }

output "vector_bucket_name" { value = module.vectors.vector_bucket_name }
output "vector_index_names" { value = module.vectors.index_names }

output "secret_arns" { value = module.identity.secret_arns }
output "deployer_role_arn" { value = module.identity.deployer_role_arn }

output "ecr_repository_urls" { value = module.runtime.ecr_repository_urls }
output "ecs_cluster_name" { value = module.runtime.ecs_cluster_name }
output "ecs_service_name" { value = module.runtime.ecs_service_name }
output "services_task_definition_arn" { value = module.runtime.services_task_definition_arn }
# P10-LATE-01b: the graph retrieval service (deploy.sh and rollback.sh read these two back).
output "graph_service_name" { value = module.runtime.graph_service_name }
output "graph_task_definition_arn" { value = module.runtime.graph_task_definition_arn }
output "graph_task_family" { value = module.runtime.graph_task_family }
output "graph_target_group_arn_suffix" { value = module.runtime.graph_target_group_arn_suffix }
output "graph_latency_alarm_name" { value = module.runtime.graph_latency_alarm_name }
output "batch_task_definition_arns" { value = module.runtime.batch_task_definition_arns }
output "task_role_arns" { value = module.runtime.task_role_arns }
output "image_tag" { value = var.image_tag }
output "cloudfront_url" { value = "https://${module.runtime.cloudfront_domain_name}" }
output "alb_dns_name" { value = module.runtime.alb_dns_name }
output "alb_internal" { value = module.runtime.alb_internal }
# smoke-test.sh (item 21). lookup, not an index (P16-WO-01c): a plan targeted at the Anthropic secret
# only (plan.sh --anthropic-secret) still evaluates this output, and its secret_arns then holds the
# "anthropic" key alone, so an index fails the plan ("Invalid index"). A full plan always has the key.
output "api_token_secret_arn" { value = lookup(module.identity.secret_arns, "api-token", null) }

# Embedding backlog (item 23).
output "embedding_queue_url" { value = module.embedding_worker.queue_url }
output "embedding_dlq_url" { value = module.embedding_worker.dlq_url }
output "embedding_worker_service_name" { value = module.embedding_worker.service_name }
output "embedding_job_submitter_role_arn" { value = module.embedding_worker.submitter_role_arn }
output "ecs_events_log_group_name" { value = module.observability.ecs_events_log_group_name }

# One-off batch tasks (P12-R3-04): the state machine that runs and bounds them (scripts/run-batch-task.sh).
output "batch_task_state_machine_arn" { value = module.batch_runner.state_machine_arn }
output "batch_task_bounds" { value = module.batch_runner.bounds }

# EMR workflow (decision 10). The subnet is not needed by the state machine (it chooses among the
# private subnets); the direct-mode scripts take the first private subnet.
output "pipeline_state_machine_arn" { value = module.workflow.state_machine_arn }
output "emr_service_role_name" { value = module.workflow.emr_service_role_name }
output "emr_instance_profile_name" { value = module.workflow.emr_instance_profile_name }
output "emr_subnet_ids" { value = module.network.private_subnet_ids }
output "emr_log_uri" { value = module.workflow.emr_log_uri }
output "artifact_prefix" { value = module.workflow.artifact_prefix }
output "emr_bounds" { value = module.workflow.emr_bounds }

output "alerts_topic_arn" { value = module.foundation.alerts_topic_arn }
output "budget_names" { value = module.foundation.budget_names }
output "dashboard_names" { value = module.observability.dashboard_names }
