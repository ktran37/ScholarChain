# Values Stage 3 and the IAM probe read with `terraform output -json` (names and ARNs only; no
# secret value exists in Terraform: modules/identity creates secret metadata only).
output "account_id" { value = local.account_id }
output "embedding_queue_url" { value = module.embedding_worker.queue_url }
output "embedding_queue_arn" { value = module.embedding_worker.queue_arn }
output "embedding_dlq_url" { value = module.embedding_worker.dlq_url }
output "embedding_dlq_arn" { value = module.embedding_worker.dlq_arn }
output "embedding_visibility_timeout_seconds" { value = var.embedding_visibility_timeout_seconds }
output "embedding_submitter_role_arn" { value = module.embedding_worker.submitter_role_arn }
output "embedding_worker_role_arn" { value = module.embedding_worker.worker_role_arn }
output "bucket_names" { value = { for k, v in module.data_lake.buckets : k => v.name } }
output "secret_arns" { value = module.identity.secret_arns }
output "loader_task_role_arn" { value = module.runtime.task_role_arns["loader"] }
output "cloudfront_prefix_list_mode" { value = var.cloudfront_prefix_list_mode }
