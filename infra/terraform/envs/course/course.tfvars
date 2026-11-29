# Course environment values (committed). No secret, no e-mail address, no account ID.
# Budget alert e-mails: put `budget_alert_emails = [...]` in a gitignored course.local.tfvars and
# pass -var-file=course.local.tfvars at apply time (interpretation I5).
# image_tag is passed on the command line: -var image_tag=$(git rev-parse HEAD).

environment = "course"
region      = "us-east-1"
owner       = "scholarchain-team"
expires_on  = "2026-12-30"
course      = "CS441"

cleanup_mode = true

budget_limit_usd              = 25
budget_alert_thresholds_usd   = [10, 15, 20]
activate_cost_allocation_tags = false

availability_zones = ["us-east-1a", "us-east-1b"]
vpc_cidr           = "10.40.0.0/16"

# AWS-managed prefix list com.amazonaws.global.cloudfront.origin-facing in us-east-1. Set
# explicitly because the account SCP denies ec2:DescribeManagedPrefixLists to the read-only plan
# role. Before apply the human checks it with credentials that may describe prefix lists:
#   aws ec2 describe-managed-prefix-lists --region us-east-1 \
#     --filters Name=prefix-list-name,Values=com.amazonaws.global.cloudfront.origin-facing
cloudfront_origin_facing_prefix_list_id = "pl-3b927c52"

# Item 28: CloudFront VPC origin to an internal ALB (no public ALB address).
cloudfront_vpc_origin_enabled = true

# Item 29 scaling bounds (the API starts with api_min_tasks; the image is pushed before the service
# is created: README "Deploy order"). Item 24 API scaling.
service_cpu                    = 256
service_memory                 = 1024
api_min_tasks                  = 1
api_max_tasks                  = 3
api_requests_per_target        = 60
api_scale_in_cooldown_seconds  = 120
api_scale_out_cooldown_seconds = 60
# P10-LATE-01b: the graph retrieval service (same image, SCHOLARCHAIN_SERVICES_ROLE = graph): one
# always-on 0.25 vCPU / 1 GB ARM task, CPU target tracking 1..2, p95 latency alarm at 5 s.
graph_cpu                           = 256
graph_memory                        = 1024
graph_min_tasks                     = 1
graph_max_tasks                     = 2
graph_cpu_target_percent            = 60
graph_latency_p95_threshold_seconds = 5
services_port                       = 8080
services_probe_port                 = 8081
cpu_architecture                    = "ARM64"
# max_workers is not set here: its variable default 1 applies (P13B-R6-01, a gate decision: ONE
# embedding-worker task, review P13B-R5-09). The revert path is in variables.tf.

# Item 23 embedding backlog (the worker image and command stay at their defaults: the batch image
# at image_tag, and the bounded course command of main.tf local.embedding_worker_command,
# P13B-B7-FOLLOW-02; the service starts at 0 tasks).
embedding_visibility_timeout_seconds = 300
embedding_scale_out_backlog          = 100
embedding_scale_in_minutes           = 5

# Item 30 operations limits (config-v1 operations.* and retrieval.contextTokenBudget).
operations_max_concurrent_llm_calls = 4
operations_synchronous_deadline_ms  = 15000
operations_max_workflow_retries     = 2
retrieval_context_token_budget      = 12000

# Item 25: CloudTrail event history only, until the human confirms no other trail logs this account.
enable_management_trail = false

enable_bedrock_invoke = false

# P15-WO-52: back to the Phase 12 default db.t4g.medium ($0.093/h). B-scale bulk loads (about 86k
# Researcher rows in one CSV) hit OUT_OF_MEMORY_ERROR on db.t4g.medium; B4 loaded on db.r6g.large
# ($0.3287/h; evidence docs/agent-runs/phase-15/verification/b4-diagnose/ and b4-rerun/). Scale up
# only for such a load and back down afterwards, as AWS bulk-load guidance advises.
neptune_instance_class         = "db.t4g.medium"
neptune_engine_version         = "1.4.8.1"
neptune_parameter_group_family = "neptune1.4"

vector_dimension = 256

# P15-WO-06: emr_spot_task_max_nodes = 1 offers capacityMode "managed" (Experiment B, at most
# 1 + 1 + 1 = 3 nodes, decision C12); capacityMode "fixed" (Experiment A) runs primary + core only
# (2 nodes). P15-WO-42: the name is kept, but managed scaling now adds that 1 node to the on-demand
# core fleet (core 1 -> 2); there is no Spot task fleet (RunJobFlow refused one at target 0).
# P15-WO-39 (Experiment B at about 50,000 works): Hadoop step 900 -> 2880 s (B's jobs about 5.6 x A1's
# 286 s, P15-WO-29, about 1,600 s, plus the client-side export; 2880 s is 1.8x the jobs estimate;
# P15-WO-38 measured 4.2x A's driver time locally at K = 5, so 2880 s has more margin still) and
# Spark step 840 -> 4200 s (P15-WO-28's 3,600-4,200 s estimate for B3). Execution worst case
# 3600 -> 8940 s (840 + 2880 + 60 + 4200 + 120 + 240 + 600), under the 9000 s cap
# (run-bounded-pipeline.sh HARD_MAX_MINUTES 150). Provisioning 840 s and IdleTimeout 600 s unchanged.
emr_release                     = "emr-7.12.0"
emr_instance_type               = "m6g.xlarge"
emr_core_nodes                  = 1
emr_spot_task_max_nodes         = 1
emr_idle_timeout_seconds        = 600
emr_provision_timeout_seconds   = 840
emr_hadoop_step_timeout_seconds = 2880
emr_spark_step_timeout_seconds  = 4200
emr_hadoop_client_heap_mb       = 3072

log_retention_days = 3

# Non-secret config-v1 values (keys are config paths; ConfigSchema.envName turns each into
# SCHOLARCHAIN_<UPPER_SNAKE_PATH>). Values copied from
# modules/services/src/main/resources/services-local.conf except the models (decision 13:
# claude-haiku-5-5 for synthesis and verification, voyage-4-lite at 256 dimensions for embeddings).
app_config = {
  "neptune.queryTimeoutMs"                  = "5000"
  "entityResolution.policyVersion"          = "researcher-identity-policy/2"
  "entityResolution.acceptThreshold"        = "0.9"
  "entityResolution.rejectThreshold"        = "0.2"
  "entityResolution.llmBandMin"             = "0.4"
  "entityResolution.llmBandMax"             = "0.8"
  "entityResolution.maxEvidencePerDecision" = "64"
  "graph.policyVersion"                     = "coauthor-v1"
  "graph.windows"                           = "1960-1995,1996-2009,2010-2029"
  "bridge.algorithm"                        = "sampled-brandes/1"
  "bridge.sampleSize"                       = "64"
  "bridge.maxIterations"                    = "10"
  "bridge.randomSeed"                       = "42"
  "retrieval.graphLimit"                    = "100"
  "retrieval.vectorLimit"                   = "30"
  "retrieval.fusionPolicyVersion"           = "fusion-v1"
  "models.embeddingModel"                   = "voyage-4-lite"
  "models.synthesisModel"                   = "claude-haiku-5-5"
  "models.verificationModel"                = "claude-haiku-5-5"
}
