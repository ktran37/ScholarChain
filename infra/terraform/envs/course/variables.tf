# Root variables. Committed values live in course.tfvars (no secrets, no e-mail, no account ID).
# E-mail addresses for budget alerts are personal data (interpretation I5): the human passes them at
# apply time in a gitignored *.local.tfvars file or with -var.

# ------------------------------------------------------------------ foundation (decisions 1, 15)
variable "environment" {
  description = "Environment name. Only the course environment exists (scripts refuse any other)."
  type        = string
  validation {
    condition     = var.environment == "course"
    error_message = "Only the course environment is defined."
  }
}

variable "region" {
  description = "AWS Region (decision 1)."
  type        = string
  default     = "us-east-1"
  validation {
    condition     = var.region == "us-east-1"
    error_message = "Decision 1 fixes the Region to us-east-1."
  }
}

variable "owner" {
  description = "Owner tag value: a team or role name, never an e-mail address."
  type        = string
  validation {
    condition     = length(var.owner) > 0 && !strcontains(var.owner, "@")
    error_message = "owner must be non-empty and must not be an e-mail address."
  }
}

variable "expires_on" {
  description = "ExpiresOn tag value (YYYY-MM-DD): the date after which the environment is torn down."
  type        = string
  validation {
    condition     = can(regex("^20[0-9]{2}-[01][0-9]-[0-3][0-9]$", var.expires_on))
    error_message = "expires_on must be YYYY-MM-DD."
  }
}

variable "course" {
  description = "Course tag value (decision 15)."
  type        = string
  default     = "CS441"
}

variable "cleanup_mode" {
  description = "Course cleanup mode (override O7): no deletion protection, buckets and repositories may be destroyed with their contents, Neptune skips its final snapshot. Set false for a persistent environment."
  type        = bool
  default     = true
}

# ------------------------------------------------------------------ budgets (decision 16)
variable "budget_limit_usd" {
  description = "Monthly budget limit in USD for both budgets."
  type        = number
  default     = 25
}

variable "budget_alert_thresholds_usd" {
  description = "ACTUAL-spend alert thresholds in USD (absolute values), for both budgets."
  type        = list(number)
  default     = [10, 15, 20]
}

variable "budget_alert_emails" {
  description = "E-mail subscribers for budget and alarm notifications. Personal data: never set in a committed file (I5)."
  type        = list(string)
  default     = []
}

variable "activate_cost_allocation_tags" {
  description = "Activate the user-defined cost-allocation tags. Only the management account of an organization (or a standalone account) can do this; see README."
  type        = bool
  default     = false
}

# ------------------------------------------------------------------ network (decisions 2, 3, 14)
variable "availability_zones" {
  description = "Two AZs. Given explicitly: the account's SCP denies ec2:DescribeAvailabilityZones to the read-only plan role."
  type        = list(string)
  default     = ["us-east-1a", "us-east-1b"]
  validation {
    condition     = length(var.availability_zones) == 2
    error_message = "Exactly two Availability Zones."
  }
}

variable "vpc_cidr" {
  description = "VPC CIDR block."
  type        = string
  default     = "10.40.0.0/16"
}

variable "cloudfront_origin_facing_prefix_list_id" {
  description = "ID of the AWS-managed prefix list com.amazonaws.global.cloudfront.origin-facing. Null looks it up by name (needs ec2:DescribeManagedPrefixLists, which the account SCP denies to the read-only plan role)."
  type        = string
  default     = null
  validation {
    condition     = var.cloudfront_origin_facing_prefix_list_id == null || can(regex("^pl-[0-9a-f]{8,17}$", var.cloudfront_origin_facing_prefix_list_id))
    error_message = "Must be null or a prefix list ID (pl-...)."
  }
}

# ------------------------------------------------------------------ runtime (decision 6)
variable "image_tag" {
  description = "Git commit SHA (40 hex) of the images to run. Images are tagged by Git SHA only."
  type        = string
  validation {
    condition     = can(regex("^[0-9a-f]{40}$", var.image_tag))
    error_message = "image_tag must be a full 40-character lowercase Git SHA."
  }
}

variable "service_cpu" {
  description = "Fargate task CPU units for the service (decision 6: 0.25 to 0.5 vCPU)."
  type        = number
  default     = 256
  validation {
    condition     = contains([256, 512], var.service_cpu)
    error_message = "service_cpu must be 256 or 512."
  }
}

variable "service_memory" {
  description = "Fargate task memory (MiB) for the service."
  type        = number
  default     = 1024
}

# ---- scaling bounds (item 29) and API scaling (item 24)
variable "api_min_tasks" {
  description = "API service autoscaling minimum and starting desired count (item 29: default 1). The image must exist before the service is created: plan.sh --bootstrap creates the repositories first and deploy.sh pushes the image before it applies (README, Deploy order)."
  type        = number
  default     = 1
  validation {
    condition     = var.api_min_tasks == floor(var.api_min_tasks) && var.api_min_tasks >= 1 && var.api_min_tasks <= var.api_max_tasks
    error_message = "api_min_tasks must be a whole number from 1 to api_max_tasks."
  }
}

variable "api_max_tasks" {
  description = "API service autoscaling maximum (item 29: default 3; decision 6 bounds it at 3)."
  type        = number
  default     = 3
  validation {
    condition     = var.api_max_tasks == floor(var.api_max_tasks) && var.api_max_tasks >= 1 && var.api_max_tasks <= 3
    error_message = "api_max_tasks must be a whole number 1..3."
  }
}

variable "max_workers" {
  description = "Embedding-worker autoscaling maximum. GATE DECISION P13B-R6-01 (orchestrator proposal; the human confirms at the Part B gate): default 1, so ONE worker task runs at concurrency 1, the contract the worker's non-atomic look-up-then-write relies on (review P13B-R5-09; rag EmbeddingWorker, prompts/models/models-v3.md). Item 29 had 2 (course.tfvars no longer sets it). Revert: put max_workers = 2 (or 3) in course.tfvars, only after the human accepts two concurrent writers per key or the worker's write becomes atomic. The worker scales 0 -> 1 (-> max_workers at the backlog threshold) and back to 0."
  type        = number
  default     = 1
  validation {
    condition     = var.max_workers == floor(var.max_workers) && var.max_workers >= 1 && var.max_workers <= 3
    error_message = "max_workers must be a whole number 1..3."
  }
}

variable "api_requests_per_target" {
  description = "Item 24: ALBRequestCountPerTarget target value (requests per task per minute). 60 is one request per second per task; a 15-second synchronous query keeps about 15 in flight per task at that rate."
  type        = number
  default     = 60
  validation {
    condition     = var.api_requests_per_target >= 5 && var.api_requests_per_target <= 6000
    error_message = "api_requests_per_target must be 5..6000."
  }
}

variable "api_scale_in_cooldown_seconds" {
  description = "Item 24: scale-in cooldown. 120 s lets each scale-in step show within a 20-minute low-load step (README; modules/runtime)."
  type        = number
  default     = 120
  validation {
    condition     = var.api_scale_in_cooldown_seconds >= 60 && var.api_scale_in_cooldown_seconds <= 300
    error_message = "api_scale_in_cooldown_seconds must be 60..300 so scale-in stays observable within a 20-minute step."
  }
}

variable "api_scale_out_cooldown_seconds" {
  description = "Item 24: scale-out cooldown."
  type        = number
  default     = 60
  validation {
    condition     = var.api_scale_out_cooldown_seconds >= 0 && var.api_scale_out_cooldown_seconds <= 300
    error_message = "api_scale_out_cooldown_seconds must be 0..300."
  }
}

# ---- graph retrieval service (P10-LATE-01b; README scaling table: graph retriever)
variable "graph_cpu" {
  description = "Fargate task CPU units for the graph service (same bounds as service_cpu)."
  type        = number
  default     = 256
  validation {
    condition     = contains([256, 512], var.graph_cpu)
    error_message = "graph_cpu must be 256 or 512."
  }
}

variable "graph_memory" {
  description = "Fargate task memory (MiB) for the graph service (a valid Fargate size for graph_cpu: 256 takes 512..2048, 512 takes 1024..4096)."
  type        = number
  default     = 1024
  validation {
    condition     = contains([512, 1024, 2048, 3072, 4096], var.graph_memory) && (var.graph_cpu == 512 ? var.graph_memory >= 1024 : var.graph_memory <= 2048)
    error_message = "graph_memory must be a valid Fargate size for graph_cpu (256: 512, 1024 or 2048; 512: 1024..4096 in 1024 steps)."
  }
}

variable "graph_min_tasks" {
  description = "Graph service autoscaling minimum and starting desired count (course 1; one always-on task)."
  type        = number
  default     = 1
  validation {
    condition     = var.graph_min_tasks == floor(var.graph_min_tasks) && var.graph_min_tasks >= 1 && var.graph_min_tasks <= var.graph_max_tasks
    error_message = "graph_min_tasks must be a whole number from 1 to graph_max_tasks."
  }
}

variable "graph_max_tasks" {
  description = "Graph service autoscaling maximum (course 2; bounded at 3 like the API)."
  type        = number
  default     = 2
  validation {
    condition     = var.graph_max_tasks == floor(var.graph_max_tasks) && var.graph_max_tasks >= 1 && var.graph_max_tasks <= 3
    error_message = "graph_max_tasks must be a whole number 1..3."
  }
}

variable "graph_cpu_target_percent" {
  description = "Graph service target tracking: ECSServiceAverageCPUUtilization target value (percent)."
  type        = number
  default     = 60
  validation {
    condition     = var.graph_cpu_target_percent >= 10 && var.graph_cpu_target_percent <= 90
    error_message = "graph_cpu_target_percent must be 10..90."
  }
}

variable "graph_latency_p95_threshold_seconds" {
  description = "Graph latency alarm: p95 TargetResponseTime of the graph target group above this many seconds (5-minute period)."
  type        = number
  default     = 5
  validation {
    condition     = var.graph_latency_p95_threshold_seconds > 0 && var.graph_latency_p95_threshold_seconds <= 60
    error_message = "graph_latency_p95_threshold_seconds must be above 0 and at most 60 (the ALB idle timeout)."
  }
}

# ---- ingress (item 28)
variable "cloudfront_vpc_origin_enabled" {
  description = "Item 28: CloudFront reaches an INTERNAL ALB in the private subnets through a VPC origin (pinned provider has aws_cloudfront_vpc_origin). False restores the internet-facing ALB."
  type        = bool
  default     = true
}

# ---- embedding backlog (item 23)
variable "embedding_worker_image" {
  description = "Worker image. Empty: <batch repository>:<image_tag>. Otherwise an image pinned by a 40-hex Git SHA tag or a sha256 digest (no moving tags). The worker program does not exist yet (rag-engineer)."
  type        = string
  default     = ""
  validation {
    condition     = var.embedding_worker_image == "" || can(regex("(:[0-9a-f]{40}|@sha256:[0-9a-f]{64})$", var.embedding_worker_image))
    error_message = "embedding_worker_image must be empty or end in :<40-hex SHA> or @sha256:<digest>."
  }
}

variable "embedding_worker_command" {
  description = "Worker container command for the batch image's BatchMain dispatcher. null (default): the bounded course command of main.tf local.embedding_worker_command (P13B-B7-FOLLOW-02). Otherwise [\"embedding\", <args>...] with BatchMain's required --max-receives and --max-messages (P13B-B6); an empty list is refused, because BatchMain exits 2 without arguments and the scaled worker would crash-loop (P13B-R3-04 c)."
  type        = list(string)
  default     = null
  validation {
    condition = var.embedding_worker_command == null ? true : try(
      var.embedding_worker_command[0] == "embedding" && contains(var.embedding_worker_command, "--max-receives") && contains(var.embedding_worker_command, "--max-messages"),
      false
    )
    error_message = "embedding_worker_command must be null (the course default) or start with the BatchMain family \"embedding\" and give --max-receives and --max-messages (P13B-B6; an empty command crash-loops, P13B-R3-04 c)."
  }
}

variable "embedding_worker_cpu" {
  description = "Worker task CPU units."
  type        = number
  default     = 256
  validation {
    condition     = contains([256, 512, 1024], var.embedding_worker_cpu)
    error_message = "embedding_worker_cpu must be 256, 512 or 1024."
  }
}

variable "embedding_worker_memory" {
  description = "Worker task memory (MiB)."
  type        = number
  default     = 1024
}

variable "embedding_visibility_timeout_seconds" {
  description = "Item 23: SQS visibility timeout, longer than one embedding batch. One batch is LoadSettings.vectorBatchSize texts (modules/storage VectorBatches.scala:12, :258): an embedding call for the batch, PutVectors calls of at most 500 vectors (VectorLoad.scala:123) and run-ledger writes, each with client retries. A batch is expected to take well under a minute; 300 s leaves several times that, so a slow batch is not received twice, while a crashed worker's message becomes visible again within 5 minutes. Measure in Phase 15 and raise it if a batch runs longer."
  type        = number
  default     = 300
  validation {
    condition     = var.embedding_visibility_timeout_seconds >= 60 && var.embedding_visibility_timeout_seconds <= 43200
    error_message = "embedding_visibility_timeout_seconds must be 60..43200 (the SQS maximum is 12 hours)."
  }
}

variable "embedding_scale_out_backlog" {
  description = "Item 23: visible messages at which the worker goes from 1 to max_workers."
  type        = number
  default     = 100
  validation {
    condition     = var.embedding_scale_out_backlog >= 1
    error_message = "embedding_scale_out_backlog must be at least 1."
  }
}

variable "embedding_scale_in_minutes" {
  description = "Item 23: minutes with no visible and no in-flight message before the worker goes to 0. At least embedding_start_cooldown_seconds / 60 (5 by default; P12-R3-02, the module precondition), at most 60."
  type        = number
  default     = 5
  validation {
    condition     = var.embedding_scale_in_minutes == floor(var.embedding_scale_in_minutes) && var.embedding_scale_in_minutes <= 60 && var.embedding_scale_in_minutes * 60 >= var.embedding_start_cooldown_seconds
    error_message = "embedding_scale_in_minutes must be a whole number of minutes, at most 60, and at least embedding_start_cooldown_seconds / 60 (P12-R4-06)."
  }
}

variable "batch_max_task_minutes" {
  description = "P12-R3-04: server-side bound on one one-off batch task (the batch-task state machine stops the task at the caller's bound, which may not exceed this)."
  type        = number
  default     = 120
  validation {
    condition     = var.batch_max_task_minutes == floor(var.batch_max_task_minutes) && var.batch_max_task_minutes >= 1 && var.batch_max_task_minutes <= 120
    error_message = "batch_max_task_minutes must be a whole number 1..120."
  }
}

variable "embedding_start_cooldown_seconds" {
  description = "P12-R3-02: scale-out cooldown of the worker start policy (0 -> 1). It must exceed the time a new worker needs to show in LiveTaskCount (module default bound 240 s) and be at most embedding_scale_in_minutes * 60 (module preconditions), so one message starts one worker; 1 -> max_workers happens only at embedding_scale_out_backlog."
  type        = number
  default     = 300
  validation {
    condition     = var.embedding_start_cooldown_seconds == floor(var.embedding_start_cooldown_seconds) && var.embedding_start_cooldown_seconds >= 300 && var.embedding_start_cooldown_seconds <= 3600
    error_message = "embedding_start_cooldown_seconds must be a whole number 300..3600."
  }
}

# ---- runtime bounds (item 30): config-v1 operations limits, set from Terraform variables
# Names from modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala:154 and
# :159-161 (retrieval.contextTokenBudget, operations.synchronousDeadlineMs,
# operations.maxWorkflowRetries, operations.maxConcurrentLlmCalls); ConfigSchema.envName (:93)
# turns them into SCHOLARCHAIN_RETRIEVAL_CONTEXT_TOKEN_BUDGET, SCHOLARCHAIN_OPERATIONS_*.
variable "operations_max_concurrent_llm_calls" {
  description = "operations.maxConcurrentLlmCalls: model-call concurrency per task (README cost controls)."
  type        = number
  default     = 4
  validation {
    condition     = var.operations_max_concurrent_llm_calls == floor(var.operations_max_concurrent_llm_calls) && var.operations_max_concurrent_llm_calls >= 1 && var.operations_max_concurrent_llm_calls <= 16
    error_message = "operations_max_concurrent_llm_calls must be a whole number 1..16."
  }
}

variable "operations_synchronous_deadline_ms" {
  description = "operations.synchronousDeadlineMs: synchronous query deadline. The CloudFront origin read timeout is 30 s, so it stays below 30000."
  type        = number
  default     = 15000
  validation {
    condition     = var.operations_synchronous_deadline_ms == floor(var.operations_synchronous_deadline_ms) && var.operations_synchronous_deadline_ms >= 1000 && var.operations_synchronous_deadline_ms < 30000
    error_message = "operations_synchronous_deadline_ms must be a whole number from 1000 to 29999."
  }
}

variable "operations_max_workflow_retries" {
  description = "operations.maxWorkflowRetries."
  type        = number
  default     = 2
  validation {
    condition     = var.operations_max_workflow_retries == floor(var.operations_max_workflow_retries) && var.operations_max_workflow_retries >= 0 && var.operations_max_workflow_retries <= 5
    error_message = "operations_max_workflow_retries must be a whole number 0..5."
  }
}

variable "retrieval_context_token_budget" {
  description = "retrieval.contextTokenBudget: tokens of retrieved context per answer (README cost controls: token budgets)."
  type        = number
  default     = 12000
  validation {
    condition     = var.retrieval_context_token_budget == floor(var.retrieval_context_token_budget) && var.retrieval_context_token_budget >= 1000 && var.retrieval_context_token_budget <= 100000
    error_message = "retrieval_context_token_budget must be a whole number 1000..100000."
  }
}

# ---- plan provenance (P12-R2-03)
variable "plan_review_only" {
  description = "Set only by scripts/plan.sh --review-only (a plan from a dirty tree, for reading). It changes no resource; it is recorded in the plan's variables so that scripts/deploy.sh refuses to apply that plan."
  type        = bool
  default     = false
}

# ---- audit (item 25)
variable "enable_management_trail" {
  description = "Item 25: one single-Region management-events CloudTrail trail to the logs bucket. Off by default: it is free only if no other trail (for example an organization trail) already logs this account; the human checks before enabling (README)."
  type        = bool
  default     = false
}

variable "services_port" {
  description = "SCHOLARCHAIN_SERVICES_PORT (Main.scala default 8080)."
  type        = number
  default     = 8080
}

variable "services_probe_port" {
  description = "SCHOLARCHAIN_SERVICES_PROBE_PORT: the probe-only listener used by the ALB health check."
  type        = number
  default     = 8081
}

variable "cpu_architecture" {
  description = "Fargate CPU architecture. ARM64 is about 20% cheaper than X86_64; images must be built for linux/arm64."
  type        = string
  default     = "ARM64"
  validation {
    condition     = contains(["ARM64", "X86_64"], var.cpu_architecture)
    error_message = "ARM64 or X86_64."
  }
}

variable "app_config" {
  description = "Non-secret config-v1 values passed to the tasks as SCHOLARCHAIN_* variables (keys are config paths). Infrastructure-derived fields (buckets, tables, Neptune, vectors, secrets, region, account) and the item 30 limits (operations.*, retrieval.contextTokenBudget) are filled by Terraform and must not be set here."
  type        = map(string)
  validation {
    condition     = length([for k in keys(var.app_config) : k if startswith(k, "operations.") || k == "retrieval.contextTokenBudget"]) == 0
    error_message = "operations.* and retrieval.contextTokenBudget come from their Terraform variables (item 30), not app_config."
  }
  # P13B-R2-01: Secrets Manager key IDs, the model provider switches and the queue URLs are set per
  # task by Terraform (modules/runtime, modules/embedding-worker); a deployment never sets an
  # endpoint override (awsEndpoints.*), a model base URL (*.baseUrl) or a localhost URL.
  validation {
    condition = length([for k in keys(var.app_config) : k
    if startswith(k, "secrets.") || startswith(k, "queues.") || startswith(k, "awsEndpoints.") || endswith(k, ".baseUrl") || contains(["models.llmProvider", "models.embeddingProvider"], k)]) == 0
    error_message = "app_config must not set secrets.*, queues.*, awsEndpoints.*, any *.baseUrl, models.llmProvider or models.embeddingProvider (P13B-R2-01: per task, or never in a deployment)."
  }
  validation {
    condition     = length([for v in values(var.app_config) : v if can(regex("(?i)^[a-z][a-z0-9+.-]*://(localhost|127\\.0\\.0\\.1)([:/]|$)", v))]) == 0
    error_message = "app_config must not hold a localhost URL (P13B-R2-01 item 7)."
  }
}

variable "enable_bedrock_invoke" {
  description = "Decision 13: add an IAM statement for bedrock:InvokeModel on the named Haiku and Titan Embeddings V2 model and inference-profile ARNs. Off by default."
  type        = bool
  default     = false
}

variable "bedrock_model_ids" {
  description = "Bedrock foundation-model IDs allowed when enable_bedrock_invoke is true: Titan Embeddings V2 plus the exact Bedrock ID of the approved Claude Haiku model, which the human adds when enabling (not guessed here)."
  type        = list(string)
  default     = ["amazon.titan-embed-text-v2:0"]
  validation {
    condition     = alltrue([for m in var.bedrock_model_ids : can(regex("^(amazon\\.titan-embed-text-v2:0|anthropic\\.claude-[a-z0-9-]*haiku[a-z0-9.:-]*)$", m))])
    error_message = "Only Titan Embeddings V2 and Claude Haiku model IDs are allowed (decision 13)."
  }
}

variable "bedrock_inference_profile_ids" {
  description = "Bedrock system inference-profile IDs (for example us.<haiku model id>) allowed when enable_bedrock_invoke is true. Supplied by the human when enabling."
  type        = list(string)
  default     = []
  validation {
    condition     = alltrue([for p in var.bedrock_inference_profile_ids : can(regex("^(us|global)\\.anthropic\\.claude-[a-z0-9-]*haiku[a-z0-9.:-]*$", p))])
    error_message = "Only Claude Haiku inference profiles are allowed (decision 13)."
  }
}

# ------------------------------------------------------------------ Neptune (decisions 5, 18)
variable "neptune_instance_class" {
  description = "Neptune instance class (decision 5)."
  type        = string
  default     = "db.t4g.medium"
}

variable "neptune_engine_version" {
  description = "Neptune engine version (pinned; 1.4.8.1 is active with no end-of-life date on 2026-11-16)."
  type        = string
  default     = "1.4.8.1"
}

variable "neptune_parameter_group_family" {
  description = "Parameter group family matching neptune_engine_version."
  type        = string
  default     = "neptune1.4"
}

# ------------------------------------------------------------------ vectors (decision 9)
variable "vector_dimension" {
  description = "S3 Vectors index dimension (voyage-4-lite, 256)."
  type        = number
  default     = 256
}

# ------------------------------------------------------------------ EMR workflow (decisions 10, 19)
variable "emr_release" {
  description = "EMR release label."
  type        = string
  default     = "emr-7.12.0"
  validation {
    condition     = can(regex("^emr-7\\.[0-9]+\\.[0-9]+$", var.emr_release))
    error_message = "An emr-7.x release (the private-subnet design needs no EMR service interface endpoint before 8.0)."
  }
}

variable "emr_instance_type" {
  description = "Instance type for every EMR node. m6g.xlarge (Graviton) is the cheapest allowed type."
  type        = string
  default     = "m6g.xlarge"
  validation {
    condition     = contains(["m6g.xlarge", "m5.xlarge", "c5.xlarge"], var.emr_instance_type)
    error_message = "One of m6g.xlarge, m5.xlarge, c5.xlarge."
  }
}

variable "emr_core_nodes" {
  description = "On-demand core nodes."
  type        = number
  default     = 1
}

variable "emr_spot_task_max_nodes" {
  description = "On-demand core nodes that managed scaling may add in capacityMode \"managed\" (0 = none: only capacityMode \"fixed\" is offered). Name kept for compatibility; since P15-WO-42 there is no Spot task fleet in either mode (RunJobFlow refused a task fleet at target 0)."
  type        = number
  default     = 0
}

variable "emr_hadoop_client_heap_mb" {
  description = <<-EOT
    Max heap (MiB) of the Hadoop step's client JVM on the primary node (HADOOP_CLIENT_OPTS=-Xmx<n>m;
    P15-WO-06 item 3). The Phase 4 JSON-lines export runs in it; since P15-WO-01a it sorts each
    stream with a bounded, spilling ExternalRowSort (Phase4JsonlExport.scala "MEMORY"), so the heap
    does not grow with the export size (the earlier estimate, about 670 MB of files at 50k works and
    a heap of about twice that, assumed whole streams in memory). Default 3072: m6g.xlarge
    has 16 GiB (https://docs.aws.amazon.com/ec2/latest/instancetypes/gp.html); the primary node's
    daemons have at most 8969 MiB of heap there (ResourceManager 2401, proxy server 2401, job
    history server 2401, NameNode 1766;
    https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-hadoop-daemons.html), which leaves
    about 7 GiB for the OS, the Spark history server and this client. 3072 is about 2.3 times the
    1.34 GB estimate at 50k. c5.xlarge (8 GiB) is not covered by this reasoning. Changing it is a
    Terraform change (one in-place update of the pipeline state machine).
  EOT
  type        = number
  default     = 3072
  validation {
    condition     = var.emr_hadoop_client_heap_mb >= 512 && var.emr_hadoop_client_heap_mb <= 4096 && var.emr_hadoop_client_heap_mb == floor(var.emr_hadoop_client_heap_mb)
    error_message = "emr_hadoop_client_heap_mb must be an integer 512..4096."
  }
}

variable "emr_idle_timeout_seconds" {
  description = "EMR auto-termination IdleTimeout (server-side backstop)."
  type        = number
  default     = 600
}

variable "emr_provision_timeout_seconds" {
  description = "Bound on cluster provisioning (polled); past it the cluster is terminated."
  type        = number
  default     = 840
}

variable "emr_hadoop_step_timeout_seconds" {
  description = "Server-side `timeout` around the Hadoop step. course.tfvars sets 2880 for Experiment B (P15-WO-39); the default is the Experiment A value. The workflow module refuses an execution worst case above 9000 s."
  type        = number
  default     = 900
}

variable "emr_spark_step_timeout_seconds" {
  description = "Server-side `timeout` around spark-submit. course.tfvars sets 4200 for Experiment B (P15-WO-39); the default is the Experiment A value. The workflow module refuses an execution worst case above 9000 s."
  type        = number
  default     = 840
}

# ------------------------------------------------------------------ observability (decision 11)
variable "log_retention_days" {
  description = "CloudWatch log retention (decision 11: 3 days)."
  type        = number
  default     = 3
}
