# EMR workflow (README modules 5 and 11; decisions 10, 17, 19; Phase 11 residual (a)-(e)).
#
# A Standard Step Functions state machine runs ONE bounded EMR cluster:
#   Init -> Validate (input contract) -> SelectCapacity (capacityMode) -> CreateClusterFixed or
#   CreateClusterManaged (createCluster, returns the ID at once)
#   -> poll DescribeCluster every 30 s until WAITING, bounded by provision_timeout_seconds
#   -> Hadoop step (addStep.sync), then Spark step (addStep.sync), each optional by input
#   -> terminateCluster.sync on success.
# The Hadoop step has two states (P15-WO-39): HadoopStep (argv unchanged) and HadoopStepCapped
# (the same argv plus `--max-candidates-per-member K` when the input's hadoopMaxCandidatesPerMember
# is K > 0; Experiment B). Bounds since P15-WO-39: the execution worst case is at most
# max_execution_seconds (9000 s; course: 8940 s with a 2880 s Hadoop and a 4200 s Spark step).
# Every Task has TimeoutSeconds, and every failure, timeout or bad state goes to
# TerminateAfterFailure (terminateCluster.sync with retries) before the execution fails.
#
# Server-side bounds, all held without any client:
#   - each step runs under `timeout` on the primary node (TERM, then KILL) with
#     ActionOnFailure=TERMINATE_CLUSTER;
#   - each Task state has TimeoutSeconds (Catch -> terminate);
#   - provisioning is polled and bounded (Catch -> terminate);
#   - EMR auto-termination IdleTimeout ends a cluster left idle (for example after a human
#     StopExecution: Step Functions does not terminate the cluster when an execution is stopped);
#   - the execution itself has TimeoutSeconds as a final backstop (no Catch at that level, so the
#     idle timeout then ends the cluster).
#
# Capacity (decision 19; P15-WO-06 capacity modes): instance fleets. Primary 1 and core N
# on-demand. The execution input field capacityMode picks one of two cluster shapes, both fixed
# here (no input value changes a bound):
#   fixed    primary + core only, no task fleet, no managed scaling: at most 1 + N nodes
#            (Experiment A, minimum capacity);
#   managed  (offered only when spot_task_max_nodes > 0) the same two fleets, no task fleet, plus a
#            managed scaling policy that grows the on-demand CORE fleet from N to
#            N + spot_task_max_nodes units (P15-WO-42; course: core 1 -> 2, Experiment B).
#            1 + N + spot_task_max_nodes <= 3, all on-demand.
# The variable keeps its name spot_task_max_nodes (and emr_bounds its keys) because the course
# tfvars, the Spark config test and the recorded Terraform outputs use it; since P15-WO-42 it is the
# number of on-demand core nodes managed scaling may add, not a Spot task bound.
# The Validate state refuses any other capacityMode, and "managed" when spot_task_max_nodes = 0, so
# one deployed state machine runs A and B without an apply.
#
# P15-WO-42 (B1 attempt 6, the first use of the managed path): RunJobFlow refused the former
# Spot-only task fleet at TargetSpotCapacity 0 ("should have a value of one or greater for either
# targetOnDemandCapacity or targetSpotCapacity"), as API_InstanceFleetConfig states: "At least one of
# TargetSpotCapacity and TargetOnDemandCapacity should be greater than 0"
# (https://docs.aws.amazon.com/emr/latest/APIReference/API_InstanceFleetConfig.html). No fleet in
# either shape has a zero target. No Spot instance, Spot timeout or AllocationStrategy is used
# (P15-WO-19: Step Functions' createCluster schema rejects AllocationStrategy).
#
# Client heap (P15-WO-06 item 3): the Hadoop step runs its client JVM on the primary node, and the
# Phase 4 JSON-lines export runs in it (a bounded, spilling ExternalRowSort since P15-WO-01a, not
# whole streams in memory; Phase4JsonlExport.scala "MEMORY"). The step argv sets
# HADOOP_CLIENT_OPTS=-Xmx<hadoop_client_heap_mb>m for that one command (`env` before `bash -c`),
# the Hadoop client-JVM option variable, and -XX:+PrintCommandLineFlags so the step's stdout shows
# the heap the JVM really got (a later -Xmx from the EMR launch scripts would win and show there).
#
# Node failure handling: every node is on-demand (no Spot reclamation). A scaled-in core node is
# decommissioned by YARN and HDFS first; a step that still fails ends the cluster
# (ActionOnFailure=TERMINATE_CLUSTER and the Catch), and a re-run uses a new attempt number, so a
# new output root; nothing is overwritten.
#
# Placement: private subnets with only the S3 gateway endpoint; EMR nodes have no route to the
# internet (decision 17). EMR 7.x in a private subnet needs a route to S3 and the service-access
# security group; the EMR service interface endpoint is needed only from EMR 8.0.0
# (https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-clusters-in-a-vpc.html). Hourly cost
# of this placement beyond the nodes: $0 (no NAT, no interface endpoint, no public IPv4).

terraform {
  required_providers {
    aws = { source = "hashicorp/aws" }
  }
}

variable "name_prefix" { type = string }
variable "environment" { type = string }
variable "account_id" { type = string }
variable "partition" { type = string }
variable "region" { type = string }
variable "log_retention_days" { type = number }
variable "required_tags" { type = map(string) }
variable "private_subnet_ids" { type = list(string) }
variable "emr_security_group_ids" { type = map(string) }
variable "artifact_bucket_name" { type = string }
variable "artifact_bucket_arn" { type = string }
variable "logs_bucket_name" { type = string }
variable "logs_bucket_arn" { type = string }
variable "raw_bucket_arn" { type = string }
variable "curated_bucket_arn" { type = string }
variable "graph_bucket_arn" { type = string }
variable "emr_release" { type = string }
variable "instance_type" { type = string }
variable "core_nodes" { type = number }
variable "spot_task_max_nodes" { type = number }
variable "idle_timeout_seconds" { type = number }
variable "provision_timeout_seconds" { type = number }
variable "hadoop_step_timeout_seconds" { type = number }
variable "spark_step_timeout_seconds" { type = number }
variable "hadoop_client_heap_mb" {
  type = number
  validation {
    condition     = var.hadoop_client_heap_mb >= 512 && var.hadoop_client_heap_mb <= 4096 && var.hadoop_client_heap_mb == floor(var.hadoop_client_heap_mb)
    error_message = "hadoop_client_heap_mb must be an integer 512..4096 (MiB)."
  }
}

locals {
  total_nodes    = 1 + var.core_nodes + var.spot_task_max_nodes
  fixed_nodes    = 1 + var.core_nodes
  capacity_modes = var.spot_task_max_nodes > 0 ? ["fixed", "managed"] : ["fixed"]
}

resource "terraform_data" "bounds" {
  input = local.total_nodes

  lifecycle {
    precondition {
      condition     = var.core_nodes >= 1 && var.spot_task_max_nodes >= 0 && local.total_nodes <= 3
      error_message = "EMR bound: 1 primary + core (>= 1) + scale-out core nodes (spot_task_max_nodes) must be at most 3."
    }
    precondition {
      condition     = var.idle_timeout_seconds >= 60 && var.idle_timeout_seconds <= 3600
      error_message = "idle_timeout_seconds must be 60..3600."
    }
    # scripts/run-bounded-pipeline.sh caps an approved workflow run at HARD_MAX_MINUTES (150 since
    # P15-WO-39, was 60); the state machine's own worst case must fit inside it.
    precondition {
      condition     = local.execution_timeout <= local.max_execution_seconds
      error_message = "The execution worst case (provision + steps + kills + margins + termination) must be at most 9000 s (run-bounded-pipeline.sh HARD_MAX_MINUTES 150)."
    }
  }
}

# ------------------------------------------------------------------ service-linked role
# createCluster needs AWSServiceRoleForEMRCleanup
# (https://docs.aws.amazon.com/step-functions/latest/dg/connect-emr.html). It did not exist on
# 2026-11-16 (read-only iam get-role: NoSuchEntity), so Terraform creates it instead of granting
# the state machine iam:CreateServiceLinkedRole.
resource "aws_iam_service_linked_role" "emr_cleanup" {
  aws_service_name = "elasticmapreduce.amazonaws.com"
  description      = "EMR cleanup (created for the ScholarChain bounded pipeline)"
}

# ------------------------------------------------------------------ EMR service role
resource "aws_iam_role" "emr_service" {
  name = "${var.name_prefix}-emr-service"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "elasticmapreduce.amazonaws.com" }
      Action    = "sts:AssumeRole"
      Condition = { StringEquals = { "aws:SourceAccount" = var.account_id } }
    }]
  })
}

# AmazonEMRServicePolicy_v2 acts only on resources tagged
# for-use-with-amazon-emr-managed-policies=true (the VPC, private subnets and EMR security groups
# carry the tag; network module).
resource "aws_iam_role_policy_attachment" "emr_service" {
  role       = aws_iam_role.emr_service.name
  policy_arn = "arn:${var.partition}:iam::aws:policy/service-role/AmazonEMRServicePolicy_v2"
}

# The v2 policy lets the service pass only a role named EMR_EC2_DefaultRole; this adds ours.
resource "aws_iam_role_policy" "emr_service_pass" {
  name = "pass-scholarchain-instance-role"
  role = aws_iam_role.emr_service.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "PassInstanceRoleToEc2"
      Effect    = "Allow"
      Action    = "iam:PassRole"
      Resource  = aws_iam_role.emr_ec2.arn
      Condition = { StringLike = { "iam:PassedToService" = "ec2.amazonaws.com*" } }
    }]
  })
}

# ------------------------------------------------------------------ EMR EC2 instance profile
resource "aws_iam_role" "emr_ec2" {
  name = "${var.name_prefix}-emr-ec2"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ec2.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_instance_profile" "emr_ec2" {
  name = "${var.name_prefix}-emr-ec2"
  role = aws_iam_role.emr_ec2.name
}

locals {
  # Output prefixes: Hadoop and Spark write here (PutObject); nothing else is writable.
  # curated/hadoop/ receives the Phase 4 JSON-lines export only (PipelineDriver
  # --export-jsonl-root, P15-WO-01): <S>/<R>/phase4-jsonl/*.jsonl and export-manifest.json, keyed
  # by (snapshot, run ID) only. The run directory itself stays under bounded-run/. No DeleteObject
  # matches a *.jsonl or export-manifest.json name (emr_delete below), so a failed export leaves its
  # partial objects; recovery is a new --attempt (a new run ID, so a new folder) or a human cleanup
  # (P15-WO-01 review finding 1; widening DeleteObject is a human security decision, not made here).
  emr_out = [
    "${var.artifact_bucket_arn}/bounded-run/*/out/",
    "${var.curated_bucket_arn}/curated/hadoop/",
    "${var.graph_bucket_arn}/graph/spark/",
  ]
  emr_rw = [for p in local.emr_out : "${p}*"]

  # DeleteObject only on the objects the output committers and this project's rename steps remove
  # (P12-R1-06), never on a finished output file, so no step can delete an earlier run:
  #   */_temporary/*      FileOutputCommitter task and job attempt files. MapReduce and the RDD
  #                       API (saveAsTextFile in LoaderExport) never use the EMRFS S3-optimized
  #                       committer (https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-spark-committer-reqs.html,
  #                       "Occasions when EMRFS S3-optimized committer is not used"), so they
  #                       commit by writing under _temporary/ and renaming (copy, then delete)
  #   *_$folder$          EMRFS directory marker objects (the same page lists them among the
  #                       objects a job writes); IAM reads a literal "$" unless it starts "${...}"
  #                       (https://docs.aws.amazon.com/IAM/latest/UserGuide/reference_policies_variables.html)
  #   */part-?????        saveAsTextFile part names that LoaderExport.renameParts renames to
  #                       part-NNNNN<suffix> (modules/spark LoaderExport.scala:233-246)
  #   */part-*-*-*-*-*-*  Spark part names with a UUID that Export.renameParts renames to
  #                       part-NNNNN.cNNN... (modules/spark Export.scala:199-217)
  # Final names (part-NNNNN.<ext>, part-r-NNNNN, _SUCCESS, _run-manifest.json, ...) match none of
  # these. Not covered: .spark-staging* (dynamic partition overwrite only; Export writes with
  # SaveMode.ErrorIfExists).
  emr_delete = flatten([for p in local.emr_out : [
    "${p}*/_temporary/*",
    "${p}*_$folder$",
    "${p}*/part-?????",
    "${p}*/part-*-*-*-*-*-*",
  ]])
  emr_ro = [
    "${var.artifact_bucket_arn}/bounded-run/*",
    "${var.raw_bucket_arn}/raw/*",
    "${var.curated_bucket_arn}/curated/entity-resolution/*",
  ]
}

resource "aws_iam_role_policy" "emr_ec2" {
  name = "bounded-pipeline-data"
  role = aws_iam_role.emr_ec2.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      { Sid = "ReadInputs", Effect = "Allow", Action = "s3:GetObject", Resource = concat(local.emr_ro, local.emr_rw) },
      {
        Sid      = "WriteOutputs"
        Effect   = "Allow"
        Action   = ["s3:PutObject", "s3:AbortMultipartUpload", "s3:ListMultipartUploadParts"]
        Resource = local.emr_rw
      },
      { Sid = "DeleteCommitterTemporaries", Effect = "Allow", Action = "s3:DeleteObject", Resource = local.emr_delete },
      {
        Sid       = "ListPipelinePrefixes"
        Effect    = "Allow"
        Action    = ["s3:ListBucket", "s3:ListBucketMultipartUploads"]
        Resource  = [var.artifact_bucket_arn, var.raw_bucket_arn, var.curated_bucket_arn, var.graph_bucket_arn]
        Condition = { StringLike = { "s3:prefix" = ["bounded-run/*", "raw/*", "curated/hadoop/*", "curated/entity-resolution/*", "graph/spark/*"] } }
      },
      {
        # P15-WO-24a (code-review condition C2; security change approved by the human, 2026-11-21):
        # S3A (the Spark step since P15-WO-24) HEADs keys that may not exist (the run-directory
        # existence check, SaveMode.ErrorIfExists, directory probes). Without s3:ListBucket on the
        # bucket S3 answers such a HEAD with 403, not 404, and a HEAD never carries s3:prefix, so the
        # statement above cannot cover it. This grants ListBucket on the four project buckets the
        # role already reads or writes, without the prefix condition: the role can list every key
        # name in them (no object read or write beyond the statements above).
        Sid      = "ListProjectBucketsForHeadOfMissingKeys"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = [var.artifact_bucket_arn, var.raw_bucket_arn, var.curated_bucket_arn, var.graph_bucket_arn]
      },
      { Sid = "WriteClusterLogs", Effect = "Allow", Action = "s3:PutObject", Resource = "${var.logs_bucket_arn}/logs/emr/*" },
      {
        # AWS-owned buckets an EMR 7.x private-subnet cluster reads and writes
        # (https://docs.aws.amazon.com/emr/latest/ManagementGuide/private-subnet-iampolicy.html).
        Sid    = "EmrAndAmazonLinuxRepositories"
        Effect = "Allow"
        Action = "s3:GetObject"
        Resource = [
          "arn:${var.partition}:s3:::repo.${var.region}.emr.amazonaws.com/*",
          "arn:${var.partition}:s3:::al2023-repos-${var.region}-de612dc2/*",
        ]
      },
      { Sid = "EmrSystemLogs", Effect = "Allow", Action = "s3:PutObject", Resource = "arn:${var.partition}:s3:::aws157-logs-prod/*" },
      {
        Sid       = "DescribeOwnCluster"
        Effect    = "Allow"
        Action    = ["elasticmapreduce:DescribeCluster", "elasticmapreduce:ListInstanceFleets", "elasticmapreduce:ListSteps", "elasticmapreduce:ListBootstrapActions"]
        Resource  = "arn:${var.partition}:elasticmapreduce:${var.region}:${var.account_id}:cluster/*"
        Condition = { StringEquals = { "elasticmapreduce:ResourceTag/ManagedBy" = "step-functions" } }
      },
      { Sid = "DescribeInstanceTags", Effect = "Allow", Action = ["ec2:DescribeTags", "ec2:DescribeInstances"], Resource = "*" },
    ]
  })
}

# ------------------------------------------------------------------ Step Functions role
resource "aws_iam_role" "sfn" {
  name = "${var.name_prefix}-pipeline-sfn"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "states.amazonaws.com" }
      Action    = "sts:AssumeRole"
      Condition = { StringEquals = { "aws:SourceAccount" = var.account_id } }
    }]
  })
}

locals {
  cluster_arns = "arn:${var.partition}:elasticmapreduce:${var.region}:${var.account_id}:cluster/*"
}

resource "aws_iam_role_policy" "sfn" {
  name = "bounded-emr-pipeline"
  role = aws_iam_role.sfn.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        # RunJobFlow has no resource-level permission; it is limited to requests that tag the
        # cluster ManagedBy=step-functions.
        Sid       = "CreateTaggedClusters"
        Effect    = "Allow"
        Action    = "elasticmapreduce:RunJobFlow"
        Resource  = "*"
        Condition = { StringEquals = { "elasticmapreduce:RequestTag/ManagedBy" = "step-functions" } }
      },
      {
        Sid       = "TagOnCreate"
        Effect    = "Allow"
        Action    = "elasticmapreduce:AddTags"
        Resource  = local.cluster_arns
        Condition = { StringEquals = { "elasticmapreduce:RequestTag/ManagedBy" = "step-functions" } }
      },
      {
        # Both actions support elasticmapreduce:ResourceTag/${TagKey} on the cluster resource
        # (https://docs.aws.amazon.com/service-authorization/latest/reference/list_amazonelasticmapreduce.html),
        # so the role can set the idle timeout or scaling of its own clusters only (P12-R1-08).
        Sid       = "PoliciesOnOwnClusters"
        Effect    = "Allow"
        Action    = ["elasticmapreduce:PutAutoTerminationPolicy", "elasticmapreduce:PutManagedScalingPolicy"]
        Resource  = local.cluster_arns
        Condition = { StringEquals = { "elasticmapreduce:ResourceTag/ManagedBy" = "step-functions" } }
      },
      {
        # Same actions during RunJobFlow, when the cluster's tags are still request tags (the
        # TagOnCreate pattern above). Unverified live: if EMR authorizes them only against the
        # resource tags, this statement never matches and adds nothing. A standalone Put*Policy
        # call carries no request tags, so this statement cannot reach another cluster.
        Sid       = "PoliciesOnCreate"
        Effect    = "Allow"
        Action    = ["elasticmapreduce:PutAutoTerminationPolicy", "elasticmapreduce:PutManagedScalingPolicy"]
        Resource  = local.cluster_arns
        Condition = { StringEquals = { "elasticmapreduce:RequestTag/ManagedBy" = "step-functions" } }
      },
      {
        Sid    = "OperateOwnClusters"
        Effect = "Allow"
        Action = [
          "elasticmapreduce:DescribeCluster", "elasticmapreduce:TerminateJobFlows",
          "elasticmapreduce:AddJobFlowSteps", "elasticmapreduce:DescribeStep", "elasticmapreduce:CancelSteps",
        ]
        Resource  = local.cluster_arns
        Condition = { StringEquals = { "elasticmapreduce:ResourceTag/ManagedBy" = "step-functions" } }
      },
      {
        Sid       = "PassServiceRole"
        Effect    = "Allow"
        Action    = "iam:PassRole"
        Resource  = aws_iam_role.emr_service.arn
        Condition = { StringLike = { "iam:PassedToService" = "elasticmapreduce.amazonaws.com*" } }
      },
      {
        Sid       = "PassInstanceRole"
        Effect    = "Allow"
        Action    = "iam:PassRole"
        Resource  = aws_iam_role.emr_ec2.arn
        Condition = { StringLike = { "iam:PassedToService" = ["elasticmapreduce.amazonaws.com*", "ec2.amazonaws.com*"] } }
      },
      {
        # Log delivery actions for state machine logging have no resource-level permission.
        Sid    = "StateMachineLogDelivery"
        Effect = "Allow"
        Action = [
          "logs:CreateLogDelivery", "logs:GetLogDelivery", "logs:UpdateLogDelivery", "logs:DeleteLogDelivery",
          "logs:ListLogDeliveries", "logs:PutResourcePolicy", "logs:DescribeResourcePolicies", "logs:DescribeLogGroups",
        ]
        Resource = "*"
      },
    ]
  })
}

# ------------------------------------------------------------------ state machine
#trivy:ignore:AVD-AWS-0017
resource "aws_cloudwatch_log_group" "sfn" {
  name              = "/aws/vendedlogs/states/${var.name_prefix}-bounded-pipeline"
  retention_in_days = var.log_retention_days
}

locals {
  poll_seconds  = 30
  max_polls     = ceil(var.provision_timeout_seconds / local.poll_seconds)
  hadoop_kill   = 60
  spark_kill    = 120
  step_margin   = 120
  terminate_max = 600
  # P15-WO-39 (Experiment B at about 50,000 works): cap of the execution worst case, equal to
  # scripts/run-bounded-pipeline.sh HARD_MAX_MINUTES (150) x 60 (a test ties them; was 3600 s). At the
  # course bounds (Hadoop step 2880 s, Spark step 4200 s) the worst case is 8940 s.
  max_execution_seconds = 9000
  # P15-WO-39 item 1: upper bound of the execution input hadoopMaxCandidatesPerMember (PipelineDriver
  # --max-candidates-per-member, P15-WO-38). The driver runs with --max-block-size 500, so a member
  # has at most 499 candidates and K >= 250 (2K >= 500) caps nothing. Equals
  # scripts/run-bounded-pipeline.sh HADOOP_MAX_CANDIDATES_MAX (a test ties them).
  max_candidates_per_member = 250
  execution_timeout = (
    var.provision_timeout_seconds + var.hadoop_step_timeout_seconds + local.hadoop_kill +
    var.spark_step_timeout_seconds + local.spark_kill + 2 * local.step_margin + local.terminate_max
  )

  node_jar = "/home/hadoop/scholarchain-hadoop-assembly.jar"
  dtd_path = "/home/hadoop/dblp-2023-06-28.dtd"
  s3_base  = "s3://${var.artifact_bucket_name}/"
  input    = "$states.context.Execution.Input"

  # Same constant step script as scripts/run-bounded-pipeline.sh (data passed as positional
  # parameters, never interpolated into the script).
  step_script = "set -euo pipefail; jar_uri=\"$1\"; node_jar=\"$2\"; shift 2; test ! -e \"$node_jar\"; aws s3 cp \"$jar_uri\" \"$node_jar\" --only-show-errors; exec hadoop jar \"$node_jar\" \"$@\""

  # Same element as HADOOP_CLIENT_ENV in scripts/run-bounded-pipeline.sh (a test ties them).
  hadoop_client_env = "HADOOP_CLIENT_OPTS=-Xmx${var.hadoop_client_heap_mb}m -XX:+PrintCommandLineFlags"
  hadoop_args_prefix = jsonencode([
    "timeout", "--kill-after=${local.hadoop_kill}", tostring(var.hadoop_step_timeout_seconds),
    "env", local.hadoop_client_env,
    "bash", "-c", local.step_script, "scholarchain-pipeline-driver",
  ])
  # Spark runtime (P15-WO-24; human decision "Fix Spark today", 2026-11-21). EMR 7.12.0's own Spark
  # is 3.5.6 on Scala 2.12.18; the Scala 3 assembly is built against Spark's Scala 2.13 artifacts,
  # and EMR's spark-submit failed it at the first varargs call (NoSuchMethodError
  # scala.runtime.ScalaRunTime$.wrapRefArray returning ArraySeq, A3-r2; P15-WO-23). The step
  # therefore runs the Apache Spark 3.5.9 for Scala 2.13 prebuilt tarball, which the human downloads,
  # verifies against Apache's sha512 and stages under bounded-run/<env>/inputs/spark-runtime/ (no NAT:
  # the nodes cannot download). Stated deviation: Apache Spark 3.5.9/2.13 on EMR's YARN and HDFS
  # instead of EMR's Spark 3.5.6/2.12. The file names are fixed here and in
  # scripts/run-bounded-pipeline.sh SPARK_RUNTIME_FILES (a test ties them).
  spark_main_class = "org.scholarchain.spark.SparkAnalyticsMain"
  spark_runtime = {
    prefix     = "s3://${var.artifact_bucket_name}/bounded-run/${var.environment}/inputs/spark-runtime/"
    tgz        = "spark-3.5.9-bin-hadoop3-scala2.13.tgz"
    home       = "spark-3.5.9-bin-hadoop3-scala2.13"
    hadoop_aws = "hadoop-aws-3.3.4.jar"             # = the Hadoop client (hadoop-client-api 3.3.4) in the tarball
    sdk_bundle = "aws-java-sdk-bundle-1.12.262.jar" # hadoop-aws 3.3.4's declared SDK dependency
    # /home/hadoop, where the Hadoop step already writes its jar (writable by the step user, shown
    # live); write permission on /mnt for that user is not verified.
    work = "/home/hadoop/scholarchain-spark-runtime"
  }
  # spark-submit settings. Without EMR's spark-defaults the Apache defaults apply, so memory is set.
  # S3: EMRFS is EMR's Spark only, so s3:// goes to S3A (the hadoop-aws jar), and every existing s3://
  # argument and provenance URI stays as it is. S3A authenticates with the instance profile; the
  # regional endpoint is reached through the S3 gateway endpoint. directory.marker.retention=keep:
  # S3A never deletes parent directory markers, so its deletes stay inside the emr_delete patterns
  # (*/_temporary/*, part renames); bucket.probe=0: no HeadBucket call at start-up (the buckets are
  # known to exist; one request fewer). Dynamic allocation with shuffle tracking (no external
  # shuffle service; EMR's spark_shuffle aux service is version 3.5.6) lets Experiment B's managed
  # scaling add executors.
  # io.compression.codecs: Hadoop's own codecs only, so a codec class listed by EMR's core-site
  # that the Apache client lacks cannot fail a read. timeline-service off: the 3.3.4 YARN client
  # does not talk to EMR's timeline server.
  # mapred.output.committer.class (P15-WO-32; A3-r4): the old-API writes (RDD.saveAsTextFile in
  # LoaderExport) resolve this key in JobConf.getOutputCommitter, and EMR's mapred-site names EMR's
  # own org.apache.hadoop.mapred.DirectFileOutputCommitter, absent from the Apache classpath
  # (ClassNotFoundException on the first loader export write). Hadoop's own FileOutputCommitter is
  # the JobConf default, the committer the local tests use, and the one the emr_delete patterns
  # (*/_temporary/*) were written for; it wraps the new-API FileOutputCommitter directly, with no
  # committer factory lookup.
  spark_conf = [
    "spark.yarn.maxAppAttempts=1",
    "spark.dynamicAllocation.enabled=true",
    "spark.dynamicAllocation.shuffleTracking.enabled=true",
    "spark.shuffle.service.enabled=false",
    "spark.hadoop.fs.s3.impl=org.apache.hadoop.fs.s3a.S3AFileSystem",
    "spark.hadoop.fs.s3a.aws.credentials.provider=org.apache.hadoop.fs.s3a.auth.IAMInstanceCredentialsProvider",
    "spark.hadoop.fs.s3a.endpoint=s3.${var.region}.amazonaws.com",
    "spark.hadoop.fs.s3a.endpoint.region=${var.region}",
    "spark.hadoop.fs.s3a.directory.marker.retention=keep",
    "spark.hadoop.fs.s3a.bucket.probe=0",
    "spark.hadoop.yarn.timeline-service.enabled=false",
    "spark.hadoop.io.compression.codecs=org.apache.hadoop.io.compress.DefaultCodec,org.apache.hadoop.io.compress.GzipCodec,org.apache.hadoop.io.compress.BZip2Codec",
    "spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter",
  ]
  # Constant wrapper (data passed as positional parameters, never interpolated into it):
  #   $1 runtime prefix, $2 main class, $3 $4 $5 expected sha256 of the tarball, hadoop-aws and the
  #   SDK bundle (execution input sparkRuntimeSha256, which scripts/run-bounded-pipeline.sh compares
  #   with the staged objects' S3 SHA-256 before start-execution), $6 the application jar URI, then
  #   the unchanged sparkArgs. Each file is checked with sha256sum after the copy and before use; a
  #   mismatch exits 3 before tar and spark-submit (the step fails, the cluster terminates). The step
  #   stdout shows each checked sha256 and spark-submit --version (Spark and Scala versions).
  #   No "<", ">", "&" or "$${": jsonencode escapes the first three inside the JSONata expression.
  spark_step_script = join("; ", [
    "set -euo pipefail",
    "rt=\"$1\"; cls=\"$2\"; app_uri=\"$6\"; work=${local.spark_runtime.work}",
    "check() { got=\"$(sha256sum \"$1\" | cut -c 1-64)\"; if test \"$got\" != \"$2\"; then echo \"spark-runtime sha256 MISMATCH: $1 is $got, expected $2\"; exit 3; fi; echo \"spark-runtime sha256 ok: $1 $got\"; }",
    "test ! -e \"$work\"",
    "mkdir -p \"$work\"",
    "aws s3 cp \"$rt\"${local.spark_runtime.tgz} \"$work\"/${local.spark_runtime.tgz} --only-show-errors",
    "aws s3 cp \"$rt\"${local.spark_runtime.hadoop_aws} \"$work\"/${local.spark_runtime.hadoop_aws} --only-show-errors",
    "aws s3 cp \"$rt\"${local.spark_runtime.sdk_bundle} \"$work\"/${local.spark_runtime.sdk_bundle} --only-show-errors",
    "check \"$work\"/${local.spark_runtime.tgz} \"$3\"",
    "check \"$work\"/${local.spark_runtime.hadoop_aws} \"$4\"",
    "check \"$work\"/${local.spark_runtime.sdk_bundle} \"$5\"",
    "aws s3 cp \"$app_uri\" \"$work\"/app.jar --only-show-errors",
    "tar -xzf \"$work\"/${local.spark_runtime.tgz} -C \"$work\"",
    "export SPARK_HOME=\"$work\"/${local.spark_runtime.home}",
    "export SPARK_CONF_DIR=\"$SPARK_HOME\"/conf",
    "export HADOOP_CONF_DIR=/etc/hadoop/conf",
    "export YARN_CONF_DIR=/etc/hadoop/conf",
    "unset SPARK_DIST_CLASSPATH",
    "\"$SPARK_HOME\"/bin/spark-submit --version",
    "shift 6",
    join(" ", concat(
      ["exec \"$SPARK_HOME\"/bin/spark-submit --master yarn --deploy-mode client --class \"$cls\""],
      ["--driver-memory 4g --executor-memory 4g --executor-cores 2"],
      ["--jars \"$work\"/${local.spark_runtime.hadoop_aws},\"$work\"/${local.spark_runtime.sdk_bundle}"],
      [for c in local.spark_conf : "--conf ${c}"],
      ["\"$work\"/app.jar \"$@\""],
    )),
  ])
  spark_args_prefix = jsonencode([
    "timeout", "--kill-after=${local.spark_kill}", tostring(var.spark_step_timeout_seconds),
    "bash", "-c", local.spark_step_script, "scholarchain-spark-analytics", local.spark_runtime.prefix, local.spark_main_class,
  ])

  cluster_tags = [for k, v in merge(var.required_tags, {
    ManagedBy                                  = "step-functions"
    Purpose                                    = "bounded-pipeline"
    "for-use-with-amazon-emr-managed-policies" = "true"
  }) : { Key = k, Value = v }]

  fleet_type = { InstanceType = var.instance_type, WeightedCapacity = 1 }
  # Both capacity modes create primary and core only (no task fleet). Every fleet has a target of
  # at least 1: RunJobFlow refuses a fleet with neither target above 0 (B1 attempt 6, P15-WO-42).
  fixed_fleets = [
    { Name = "Primary", InstanceFleetType = "MASTER", TargetOnDemandCapacity = 1, InstanceTypeConfigs = [{ InstanceType = var.instance_type }] },
    { Name = "Core", InstanceFleetType = "CORE", TargetOnDemandCapacity = var.core_nodes, InstanceTypeConfigs = [local.fleet_type] },
  ]
  # capacityMode "managed" (P15-WO-42): the same fleets as "fixed"; only the scaling policy differs.
  # The former Spot-only TASK fleet at TargetSpotCapacity 0 is removed: RunJobFlow refused it with
  # "The instance fleet (SpotTask) should have a value of one or greater for either
  # targetOnDemandCapacity or targetSpotCapacity" (ValidationException; raw:
  # target/experiments/p15-b1-hadoop-50k/raw-run-02/emr/hadoop/execution-history.json). With it go
  # its SpotSpecification and SpotResizeSpecification; no Spot field remains in either shape.
  managed_fleets = local.fixed_fleets

  # Managed scaling grows the on-demand CORE fleet from core_nodes to core_nodes +
  # spot_task_max_nodes units (course: 1 -> 2). "To scale core nodes only ... The On-Demand limit is
  # equal to the maximum boundary. The maximum core node is equal to the maximum boundary" (Scenario
  # 1, https://docs.aws.amazon.com/emr/latest/ManagementGuide/managed-scaling-allocation-strategy.html).
  # The limits apply to core and task nodes only, never the primary
  # (https://docs.aws.amazon.com/emr/latest/APIReference/API_ComputeLimits.html), so the cluster has
  # at most 1 + core_nodes + spot_task_max_nodes = total_nodes (<= 3) nodes, all on-demand.
  # Scale-down removes core nodes no lower than MinimumCapacityUnits; HDFS replication is 1 on a
  # cluster provisioned with fewer than four core nodes
  # (https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-hdfs-config.html), and
  # ScaleDownBehavior TERMINATE_AT_TASK_COMPLETION lets running tasks finish first.
  managed_scaling = var.spot_task_max_nodes > 0 ? {
    ManagedScalingPolicy = {
      ComputeLimits = {
        UnitType                     = "InstanceFleetUnits"
        MinimumCapacityUnits         = var.core_nodes
        MaximumCapacityUnits         = var.core_nodes + var.spot_task_max_nodes
        MaximumCoreCapacityUnits     = var.core_nodes + var.spot_task_max_nodes
        MaximumOnDemandCapacityUnits = var.core_nodes + var.spot_task_max_nodes
      }
    }
  } : {}

  # Input contract (built and checked again by scripts/run-bounded-pipeline.sh --engine workflow):
  #   snapshot ^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$ (1..64 characters, first one a letter or digit;
  #   within the P15-WO-01 intersection ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$);
  #   capacityMode one of capacity_modes ("fixed", plus "managed" when spot_task_max_nodes > 0);
  #   attempt integer 1..99; runHadoop, runSpark booleans (one true);
  #   with runHadoop: hadoopJarKey (.jar), bootstrapKey, dtdKey under bounded-run/, hadoopArgs
  #   (never containing --max-candidates-per-member), and optionally hadoopMaxCandidatesPerMember
  #   (P15-WO-39: absent or an integer 0..max_candidates_per_member; 0 and absent mean off);
  #   with runSpark: sparkJarKey (.jar) under bounded-run/, sparkArgs, and sparkRuntimeSha256 (P15-WO-24:
  #   exactly three lowercase 64-hex sha256 values: the Spark tarball, hadoop-aws, the SDK bundle).
  #   Keys are artifact-bucket keys; every segment is [A-Za-z0-9._=-]+ and never "." or "..";
  #   args are arrays of at most 64 strings (argv data, never shell text).
  validate = <<-EOT
    {% (
      $in := ${local.input};
      $seg := function($k) { $type($k) = 'string' and $substring($k, 0, 12) = 'bounded-run/' and $count($split($k, '/')[$not($contains($, /^[A-Za-z0-9._=-]+$/)) or $ = '.' or $ = '..']) = 0 };
      $args := function($a) { $type($a) = 'array' and $count($a) <= 64 and $count($a[$type($) != 'string']) = 0 };
      $sha := function($h) { $type($h) = 'array' and $count($h) = 3 and $count($h[$type($) = 'string']) = 3 and $count($h[$contains($string($), /^[0-9a-f]{64}$/)]) = 3 };
      $capk := function($k) { $not($exists($k)) or ($type($k) = 'number' and $k >= 0 and $k <= ${local.max_candidates_per_member} and $k = $floor($k)) };
      $type($in.snapshot) = 'string' and $contains($in.snapshot, /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/)
      and $type($in.capacityMode) = 'string' and $in.capacityMode in ${jsonencode(local.capacity_modes)}
      and $type($in.attempt) = 'number' and $in.attempt >= 1 and $in.attempt <= 99 and $in.attempt = $floor($in.attempt)
      and $type($in.runHadoop) = 'boolean' and $type($in.runSpark) = 'boolean' and ($in.runHadoop or $in.runSpark)
      and ($not($in.runHadoop) or ($seg($in.hadoopJarKey) and $substring($in.hadoopJarKey, -4) = '.jar' and $seg($in.bootstrapKey) and $seg($in.dtdKey) and $args($in.hadoopArgs) and $capk($in.hadoopMaxCandidatesPerMember) and $count($in.hadoopArgs[$ = '--max-candidates-per-member']) = 0))
      and ($not($in.runSpark) or ($seg($in.sparkJarKey) and $substring($in.sparkJarKey, -4) = '.jar' and $args($in.sparkArgs) and $sha($in.sparkRuntimeSha256)))
    ) %}
  EOT

  terminate_catch = [{ ErrorEquals = ["States.ALL"], Next = "TerminateAfterFailure", Assign = { Failure = "{% $states.errorOutput %}" } }]

  # Hadoop step (P15-WO-39 item 1). Two states that differ only in the Args expression:
  #   HadoopStep        hadoopMaxCandidatesPerMember absent or 0: the expression is the one used
  #                     before P15-WO-39, so the driver argv is byte-identical to Experiment A's;
  #   HadoopStepCapped  hadoopMaxCandidatesPerMember K > 0: the same argv with
  #                     `--max-candidates-per-member K` appended after the unchanged hadoopArgs
  #                     (PipelineDriver's flag of P15-WO-38; its parser takes each flag once, in any
  #                     order, and the Validate state refuses the flag inside hadoopArgs).
  # FirstStep picks one. Both run under the same server-side timeout, Task timeout and Catch.
  hadoop_driver_head = "['${local.s3_base}' & ${local.input}.hadoopJarKey, '${local.node_jar}', 'org.scholarchain.hadoop.PipelineDriver']"
  hadoop_step_args = {
    uncapped = "{% $append(${local.hadoop_args_prefix}, $append(${local.hadoop_driver_head}, ${local.input}.hadoopArgs)) %}"
    capped   = "{% $append(${local.hadoop_args_prefix}, $append(${local.hadoop_driver_head}, $append(${local.input}.hadoopArgs, ['--max-candidates-per-member', $string(${local.input}.hadoopMaxCandidatesPerMember)]))) %}"
  }
  hadoop_step = { for k, args in local.hadoop_step_args : k => {
    Type           = "Task"
    Resource       = "arn:${var.partition}:states:::elasticmapreduce:addStep.sync"
    TimeoutSeconds = var.hadoop_step_timeout_seconds + local.hadoop_kill + local.step_margin
    Arguments = {
      ClusterId = "{% $ClusterId %}"
      Step = {
        Name            = "scholarchain-pipeline-driver"
        ActionOnFailure = "TERMINATE_CLUSTER"
        HadoopJarStep = {
          Jar  = "command-runner.jar"
          Args = args
        }
      }
    }
    Catch = local.terminate_catch
    Next  = "AfterHadoop"
  } }

  # createCluster arguments shared by both capacity shapes; only InstanceFleets and the managed
  # scaling policy differ (create_cluster below).
  create_arguments = {
    Name                  = "{% '${var.name_prefix}-' & ${local.input}.snapshot & '-a' & $string(${local.input}.attempt) %}"
    ReleaseLabel          = var.emr_release
    Applications          = [{ Name = "Hadoop" }, { Name = "Spark" }]
    ServiceRole           = aws_iam_role.emr_service.name
    JobFlowRole           = aws_iam_instance_profile.emr_ec2.name
    LogUri                = "s3://${var.logs_bucket_name}/logs/emr/"
    VisibleToAllUsers     = true
    StepConcurrencyLevel  = 1
    ScaleDownBehavior     = "TERMINATE_AT_TASK_COMPLETION"
    AutoTerminationPolicy = { IdleTimeout = var.idle_timeout_seconds }
    Tags                  = "{% $append(${jsonencode(local.cluster_tags)}, [{'Key': 'Snapshot', 'Value': ${local.input}.snapshot}, {'Key': 'Execution', 'Value': $states.context.Execution.Name}, {'Key': 'CapacityMode', 'Value': ${local.input}.capacityMode}]) %}"
    BootstrapActions      = "{% ${local.input}.runHadoop ? [{'Name': 'fetch-dtd', 'ScriptBootstrapAction': {'Path': '${local.s3_base}' & ${local.input}.bootstrapKey, 'Args': ['${local.s3_base}' & ${local.input}.dtdKey, '${local.dtd_path}']}}] : [] %}"
  }
  instances = {
    KeepJobFlowAliveWhenNoSteps   = true
    TerminationProtected          = false
    Ec2SubnetIds                  = var.private_subnet_ids
    EmrManagedMasterSecurityGroup = var.emr_security_group_ids["primary"]
    EmrManagedSlaveSecurityGroup  = var.emr_security_group_ids["core"]
    ServiceAccessSecurityGroup    = var.emr_security_group_ids["service_access"]
  }
  create_cluster_task = {
    Type           = "Task"
    Resource       = "arn:${var.partition}:states:::elasticmapreduce:createCluster"
    TimeoutSeconds = 120
    Assign         = { ClusterId = "{% $states.result.ClusterId %}" }
    Catch          = local.terminate_catch
    Next           = "WaitForCluster"
  }
  create_cluster = {
    fixed = merge(local.create_cluster_task, {
      Arguments = merge(local.create_arguments, { Instances = merge(local.instances, { InstanceFleets = local.fixed_fleets }) })
    })
    # With spot_task_max_nodes = 0 this equals "fixed" and the Validate state never routes to it.
    managed = merge(local.create_cluster_task, {
      Arguments = merge(local.create_arguments, { Instances = merge(local.instances, { InstanceFleets = local.managed_fleets }) }, local.managed_scaling)
    })
  }

  definition = {
    Comment        = "ScholarChain bounded EMR pipeline (Hadoop then Spark); always terminates its cluster"
    QueryLanguage  = "JSONata"
    TimeoutSeconds = local.execution_timeout
    StartAt        = "Init"
    States = {
      Init = {
        Type   = "Pass"
        Assign = { ClusterId = "", Polls = 0, Failure = "" }
        Next   = "Validate"
      }
      Validate = {
        Type    = "Choice"
        Choices = [{ Condition = trimspace(local.validate), Next = "SelectCapacity" }]
        Default = "InvalidInput"
      }
      SelectCapacity = {
        Type    = "Choice"
        Choices = [{ Condition = "{% ${local.input}.capacityMode = 'managed' %}", Next = "CreateClusterManaged" }]
        Default = "CreateClusterFixed"
      }
      InvalidInput = {
        Type  = "Fail"
        Error = "InvalidInput"
        Cause = "The execution input does not match the bounded pipeline input contract; no cluster was created."
      }
      CreateClusterFixed   = local.create_cluster.fixed
      CreateClusterManaged = local.create_cluster.managed
      WaitForCluster = {
        Type    = "Wait"
        Seconds = local.poll_seconds
        Next    = "DescribeCluster"
      }
      DescribeCluster = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::aws-sdk:emr:describeCluster"
        TimeoutSeconds = 60
        Arguments      = { ClusterId = "{% $ClusterId %}" }
        Retry          = [{ ErrorEquals = ["States.TaskFailed"], IntervalSeconds = 5, MaxAttempts = 3, BackoffRate = 2 }]
        Assign         = { State = "{% $states.result.Cluster.Status.State %}", Polls = "{% $Polls + 1 %}" }
        Catch          = local.terminate_catch
        Next           = "ClusterReady"
      }
      ClusterReady = {
        Type = "Choice"
        Choices = [
          { Condition = "{% $State = 'WAITING' %}", Next = "FirstStep" },
          { Condition = "{% $State in ['TERMINATING', 'TERMINATED', 'TERMINATED_WITH_ERRORS'] %}", Next = "TerminateAfterFailure", Assign = { Failure = "{% 'cluster ended during provisioning: ' & $State %}" } },
          { Condition = "{% $Polls >= ${local.max_polls} %}", Next = "TerminateAfterFailure", Assign = { Failure = "provisioning exceeded ${var.provision_timeout_seconds}s" } },
        ]
        Default = "WaitForCluster"
      }
      FirstStep = {
        Type = "Choice"
        # P15-WO-39: an absent hadoopMaxCandidatesPerMember compares false in JSONata, so it routes
        # like 0 to HadoopStep.
        Choices = [
          { Condition = "{% ${local.input}.runHadoop and ${local.input}.hadoopMaxCandidatesPerMember > 0 %}", Next = "HadoopStepCapped" },
          { Condition = "{% ${local.input}.runHadoop %}", Next = "HadoopStep" },
        ]
        Default = "SparkStep"
      }
      HadoopStep       = local.hadoop_step.uncapped
      HadoopStepCapped = local.hadoop_step.capped
      AfterHadoop = {
        Type    = "Choice"
        Choices = [{ Condition = "{% ${local.input}.runSpark %}", Next = "SparkStep" }]
        Default = "TerminateOnSuccess"
      }
      SparkStep = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::elasticmapreduce:addStep.sync"
        TimeoutSeconds = var.spark_step_timeout_seconds + local.spark_kill + local.step_margin
        Arguments = {
          ClusterId = "{% $ClusterId %}"
          Step = {
            Name            = "scholarchain-spark-analytics"
            ActionOnFailure = "TERMINATE_CLUSTER"
            HadoopJarStep = {
              Jar  = "command-runner.jar"
              Args = "{% $append(${local.spark_args_prefix}, $append(${local.input}.sparkRuntimeSha256, $append(['${local.s3_base}' & ${local.input}.sparkJarKey], ${local.input}.sparkArgs))) %}"
            }
          }
        }
        Catch = local.terminate_catch
        Next  = "TerminateOnSuccess"
      }
      TerminateOnSuccess = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::elasticmapreduce:terminateCluster.sync"
        TimeoutSeconds = local.terminate_max
        Arguments      = { ClusterId = "{% $ClusterId %}" }
        Retry          = [{ ErrorEquals = ["States.ALL"], IntervalSeconds = 10, MaxAttempts = 3, BackoffRate = 2 }]
        Catch          = [{ ErrorEquals = ["States.ALL"], Next = "TerminationFailed" }]
        Next           = "Succeeded"
      }
      Succeeded = {
        Type   = "Succeed"
        Output = "{% {'clusterId': $ClusterId, 'snapshot': ${local.input}.snapshot, 'attempt': ${local.input}.attempt, 'capacityMode': ${local.input}.capacityMode, 'ranHadoop': ${local.input}.runHadoop, 'ranSpark': ${local.input}.runSpark, 'terminated': true} %}"
      }
      TerminateAfterFailure = {
        Type    = "Choice"
        Choices = [{ Condition = "{% $ClusterId != '' %}", Next = "TerminateCluster" }]
        Default = "Failed"
      }
      TerminateCluster = {
        Type           = "Task"
        Resource       = "arn:${var.partition}:states:::elasticmapreduce:terminateCluster.sync"
        TimeoutSeconds = local.terminate_max
        Arguments      = { ClusterId = "{% $ClusterId %}" }
        Retry          = [{ ErrorEquals = ["States.ALL"], IntervalSeconds = 10, MaxAttempts = 3, BackoffRate = 2 }]
        Catch          = [{ ErrorEquals = ["States.ALL"], Next = "TerminationFailed" }]
        Next           = "Failed"
      }
      TerminationFailed = {
        Type  = "Fail"
        Error = "ClusterTerminationFailed"
        Cause = "{% 'terminate the cluster by hand and check it: ' & $ClusterId %}"
      }
      Failed = {
        Type  = "Fail"
        Error = "PipelineFailed"
        Cause = "{% $string($Failure) %}"
      }
    }
  }
}

resource "aws_sfn_state_machine" "pipeline" {
  name       = "${var.name_prefix}-bounded-pipeline"
  role_arn   = aws_iam_role.sfn.arn
  type       = "STANDARD"
  definition = jsonencode(local.definition)

  logging_configuration {
    log_destination        = "${aws_cloudwatch_log_group.sfn.arn}:*"
    include_execution_data = false
    level                  = "ERROR"
  }

  # X-Ray tracing off (cost); execution history and the error log cover failures.
  tracing_configuration {
    enabled = false
  }

  depends_on = [aws_iam_role_policy.sfn, aws_iam_service_linked_role.emr_cleanup, terraform_data.bounds]
}

output "state_machine_arn" { value = aws_sfn_state_machine.pipeline.arn }
output "log_group_arn" { value = aws_cloudwatch_log_group.sfn.arn }
output "emr_service_role_name" { value = aws_iam_role.emr_service.name }
output "emr_instance_profile_name" { value = aws_iam_instance_profile.emr_ec2.name }
output "emr_ec2_role_arn" { value = aws_iam_role.emr_ec2.arn }
output "sfn_role_arn" { value = aws_iam_role.sfn.arn }
output "emr_log_uri" { value = "s3://${var.logs_bucket_name}/logs/emr/" }
output "artifact_prefix" { value = "s3://${var.artifact_bucket_name}/bounded-run/${var.environment}/" }
output "emr_bounds" {
  value = {
    release                     = var.emr_release
    instance_type               = var.instance_type
    max_nodes                   = local.total_nodes
    fixed_max_nodes             = local.fixed_nodes
    managed_max_nodes           = var.spot_task_max_nodes > 0 ? local.total_nodes : 0
    capacity_modes              = local.capacity_modes
    hadoop_client_heap_mb       = var.hadoop_client_heap_mb
    core_nodes                  = var.core_nodes
    spot_task_max_nodes         = var.spot_task_max_nodes
    idle_timeout_seconds        = var.idle_timeout_seconds
    provision_timeout_seconds   = var.provision_timeout_seconds
    hadoop_step_timeout_seconds = var.hadoop_step_timeout_seconds
    spark_step_timeout_seconds  = var.spark_step_timeout_seconds
    execution_timeout_seconds   = local.execution_timeout
  }
}
