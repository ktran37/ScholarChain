# Offline plan of the EMR workflow module with a mock AWS provider (no credentials, no AWS call),
# run by scripts/test/test-terraform-offline.sh. P15-WO-06: capacity modes (fixed for Experiment A,
# managed for Experiment B, from one state machine), the snapshot rule of the Validate state, and
# the Hadoop client heap in the step argv. P15-WO-42: the managed shape scales the on-demand CORE
# fleet (no task fleet; no fleet with a zero target, which RunJobFlow refused at B1 attempt 6).

mock_provider "aws" {
  override_during = plan
}

variables {
  name_prefix                 = "scholarchain-course"
  environment                 = "course"
  account_id                  = "111122223333"
  partition                   = "aws"
  region                      = "us-east-1"
  log_retention_days          = 3
  required_tags               = { Project = "ScholarChain" }
  private_subnet_ids          = ["subnet-a", "subnet-b"]
  emr_security_group_ids      = { primary = "sg-p", core = "sg-c", service_access = "sg-s" }
  artifact_bucket_name        = "artifact"
  artifact_bucket_arn         = "arn:aws:s3:::artifact"
  logs_bucket_name            = "logs"
  logs_bucket_arn             = "arn:aws:s3:::logs"
  raw_bucket_arn              = "arn:aws:s3:::raw"
  curated_bucket_arn          = "arn:aws:s3:::curated"
  graph_bucket_arn            = "arn:aws:s3:::graph"
  emr_release                 = "emr-7.12.0"
  instance_type               = "m6g.xlarge"
  core_nodes                  = 1
  spot_task_max_nodes         = 1
  idle_timeout_seconds        = 600
  provision_timeout_seconds   = 840
  hadoop_step_timeout_seconds = 2880
  spark_step_timeout_seconds  = 4200
  hadoop_client_heap_mb       = 3072
}

run "capacity_modes_with_one_scale_out_node" {
  command = plan

  assert {
    condition     = local.definition.States.Validate.Choices[0].Next == "SelectCapacity"
    error_message = "Validate must lead to SelectCapacity."
  }
  assert {
    condition = (
      local.definition.States.SelectCapacity.Type == "Choice" &&
      local.definition.States.SelectCapacity.Choices[0].Next == "CreateClusterManaged" &&
      strcontains(local.definition.States.SelectCapacity.Choices[0].Condition, ".capacityMode = 'managed'") &&
      local.definition.States.SelectCapacity.Default == "CreateClusterFixed"
    )
    error_message = "SelectCapacity must route 'managed' to CreateClusterManaged and everything else to CreateClusterFixed."
  }
  assert {
    condition     = !contains(keys(local.definition.States), "CreateCluster")
    error_message = "The single CreateCluster state must be gone."
  }
  assert {
    condition     = strcontains(local.validate, "$in.capacityMode in [\"fixed\",\"managed\"]")
    error_message = "Validate must accept exactly capacityMode fixed or managed when managed scale-out nodes are allowed (spot_task_max_nodes > 0)."
  }
  # fixed: primary + core, no task fleet, no managed scaling (2 nodes).
  assert {
    condition = (
      length(local.definition.States.CreateClusterFixed.Arguments.Instances.InstanceFleets) == 2 &&
      [for f in local.definition.States.CreateClusterFixed.Arguments.Instances.InstanceFleets : f.InstanceFleetType] == ["MASTER", "CORE"] &&
      !contains(keys(local.definition.States.CreateClusterFixed.Arguments), "ManagedScalingPolicy")
    )
    error_message = "capacityMode fixed must create primary + core only, without a managed scaling policy."
  }
  # The fixed shape (Experiment A's path) is byte-for-byte the one before P15-WO-42.
  assert {
    condition = jsonencode(local.definition.States.CreateClusterFixed.Arguments.Instances.InstanceFleets) == jsonencode([
      { Name = "Primary", InstanceFleetType = "MASTER", TargetOnDemandCapacity = 1, InstanceTypeConfigs = [{ InstanceType = "m6g.xlarge" }] },
      { Name = "Core", InstanceFleetType = "CORE", TargetOnDemandCapacity = 1, InstanceTypeConfigs = [{ InstanceType = "m6g.xlarge", WeightedCapacity = 1 }] },
    ])
    error_message = "capacityMode fixed must stay primary 1 + core 1, on-demand, m6g.xlarge (Experiment A's shape, unchanged by P15-WO-42)."
  }
  # P15-WO-42: managed creates the same two fleets as fixed (no task fleet) plus the scaling policy;
  # managed scaling grows the on-demand CORE fleet (Scenario 1 of the EMR node allocation scenarios).
  assert {
    condition = (
      [for f in local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets : f.InstanceFleetType] == ["MASTER", "CORE"] &&
      jsonencode(local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets) == jsonencode(local.definition.States.CreateClusterFixed.Arguments.Instances.InstanceFleets) &&
      jsonencode({ for k, v in local.definition.States.CreateClusterManaged.Arguments : k => v if k != "ManagedScalingPolicy" }) == jsonencode(local.definition.States.CreateClusterFixed.Arguments)
    )
    error_message = "capacityMode managed must create exactly the fixed fleets (primary + core, no task fleet) and differ from fixed only by ManagedScalingPolicy."
  }
  # P15-WO-42 regression (B1 attempt 6, CreateClusterManaged): RunJobFlow refused "The instance fleet
  # (SpotTask) should have a value of one or greater for either targetOnDemandCapacity or
  # targetSpotCapacity" (ValidationException). No fleet in either shape may have a zero target.
  assert {
    condition = alltrue(flatten([for s in ["CreateClusterFixed", "CreateClusterManaged"] : [
      for f in local.definition.States[s].Arguments.Instances.InstanceFleets : try(f.TargetOnDemandCapacity, 0) + try(f.TargetSpotCapacity, 0) >= 1
    ]]))
    error_message = "Every instance fleet in CreateClusterFixed and CreateClusterManaged must have TargetOnDemandCapacity or TargetSpotCapacity of at least 1 (RunJobFlow ValidationException at B1 attempt 6)."
  }
  assert {
    condition = (
      !strcontains(jsonencode(local.definition), "\"TargetSpotCapacity\":0") &&
      !strcontains(jsonencode(local.definition), "\"TargetOnDemandCapacity\":0") &&
      !strcontains(jsonencode(local.definition.States.CreateClusterManaged), "Spot")
    )
    error_message = "The definition must contain no zero fleet target, and the managed shape no Spot field (on-demand core scaling only)."
  }
  # P15-WO-19: Step Functions' createCluster schema rejected the definition with
  # 'The field "AllocationStrategy" is not supported by Step Functions' (full deploy at a41ad5c).
  # No AllocationStrategy may appear anywhere in the definition.
  assert {
    condition     = !strcontains(jsonencode(local.definition), "AllocationStrategy")
    error_message = "The state machine definition must not contain AllocationStrategy (unsupported by the Step Functions createCluster integration)."
  }
  # P15-WO-06a (review finding 6): decision C12, primary and core on-demand only, in both shapes.
  assert {
    condition = alltrue(flatten([for s in ["CreateClusterFixed", "CreateClusterManaged"] : [
      for f in local.definition.States[s].Arguments.Instances.InstanceFleets : (
        !contains(keys(f), "TargetSpotCapacity") && f.TargetOnDemandCapacity == (f.InstanceFleetType == "MASTER" ? 1 : var.core_nodes)
      ) if f.InstanceFleetType != "TASK"
    ]]))
    error_message = "Primary and core fleets must be on-demand only (no TargetSpotCapacity) in both capacity shapes (decision C12)."
  }
  # P15-WO-42: core 1 -> 2 on-demand units; the core and on-demand limits equal the maximum, so only
  # core nodes scale and only on-demand (EMR Scenario 1); primary 1 + core at most 2 = 3 nodes.
  assert {
    condition = (
      local.definition.States.CreateClusterManaged.Arguments.ManagedScalingPolicy.ComputeLimits == {
        UnitType                     = "InstanceFleetUnits"
        MinimumCapacityUnits         = 1
        MaximumCapacityUnits         = 2
        MaximumCoreCapacityUnits     = 2
        MaximumOnDemandCapacityUnits = 2
      } &&
      1 + local.definition.States.CreateClusterManaged.Arguments.ManagedScalingPolicy.ComputeLimits.MaximumCapacityUnits == output.emr_bounds.managed_max_nodes
    )
    error_message = "Managed scaling must grow the on-demand core fleet from 1 to 2 units (min 1, max 2, core max 2, on-demand max 2), primary + max = managed_max_nodes 3."
  }
  assert {
    condition = (
      local.definition.States.CreateClusterFixed.Next == "WaitForCluster" &&
      local.definition.States.CreateClusterManaged.Next == "WaitForCluster" &&
      local.definition.States.CreateClusterFixed.Catch[0].Next == "TerminateAfterFailure" &&
      local.definition.States.CreateClusterManaged.Catch[0].Next == "TerminateAfterFailure" &&
      strcontains(local.definition.States.CreateClusterManaged.Arguments.Tags, "'Key': 'CapacityMode'")
    )
    error_message = "Both cluster shapes must share the polling, the terminate Catch and the CapacityMode tag."
  }
  assert {
    condition = (
      output.emr_bounds.fixed_max_nodes == 2 && output.emr_bounds.managed_max_nodes == 3 &&
      output.emr_bounds.max_nodes == 3 && output.emr_bounds.capacity_modes == tolist(["fixed", "managed"])
    )
    error_message = "emr_bounds must report fixed 2, managed 3."
  }
}

# spot_task_max_nodes (name kept; P15-WO-42: the core nodes managed scaling may add) = 0: fixed only.
run "fixed_only_without_scale_out_nodes" {
  command = plan
  variables {
    spot_task_max_nodes = 0
  }

  assert {
    condition     = strcontains(local.validate, "$in.capacityMode in [\"fixed\"]")
    error_message = "Without scale-out nodes Validate must accept capacityMode fixed only."
  }
  assert {
    condition = (
      length(local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets) == 2 &&
      !contains(keys(local.definition.States.CreateClusterManaged.Arguments), "ManagedScalingPolicy") &&
      output.emr_bounds.managed_max_nodes == 0 && output.emr_bounds.max_nodes == 2
    )
    error_message = "Without scale-out nodes no state may create a task fleet or a scaling policy."
  }
}

run "snapshot_rule_and_client_heap" {
  command = plan

  assert {
    condition     = strcontains(local.validate, "$contains($in.snapshot, /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/)")
    error_message = "The snapshot must start with a letter or digit and have at most 64 characters (within the P15-WO-01 intersection)."
  }
  assert {
    condition = (
      jsondecode(local.hadoop_args_prefix)[0] == "timeout" &&
      slice(jsondecode(local.hadoop_args_prefix), 3, 7) == ["env", "HADOOP_CLIENT_OPTS=-Xmx3072m -XX:+PrintCommandLineFlags", "bash", "-c"] &&
      output.emr_bounds.hadoop_client_heap_mb == 3072
    )
    error_message = "The Hadoop step must run its client JVM with HADOOP_CLIENT_OPTS=-Xmx<heap>m inside the server-side timeout."
  }
}

# P15-WO-24: the Spark step runs the staged Apache Spark 3.5.9 for Scala 2.13 on YARN (EMR 7.12.0's
# own Spark is 3.5.6 on Scala 2.12, and the Scala 3 assembly failed there with NoSuchMethodError
# scala.runtime.ScalaRunTime$.wrapRefArray, A3-r2). Every runtime file is checked against a sha256
# from the execution input before use; S3 goes through s3a for the existing s3:// arguments.
run "spark_step_on_staged_apache_spark_2_13" {
  command = plan

  assert {
    condition = (
      slice(jsondecode(local.spark_args_prefix), 0, 5) == ["timeout", "--kill-after=120", "4200", "bash", "-c"] &&
      slice(jsondecode(local.spark_args_prefix), 6, 9) == [
        "scholarchain-spark-analytics",
        "s3://artifact/bounded-run/course/inputs/spark-runtime/",
        "org.scholarchain.spark.SparkAnalyticsMain",
      ] &&
      length(jsondecode(local.spark_args_prefix)) == 9
    )
    error_message = "The Spark step must run a bash -c wrapper inside the server-side timeout (4200 s since P15-WO-39, kill after 120 s), with the runtime prefix and SparkAnalyticsMain as its first parameters."
  }
  assert {
    condition = alltrue([for s in [
      "set -euo pipefail",
      "aws s3 cp \"$rt\"spark-3.5.9-bin-hadoop3-scala2.13.tgz ",
      "aws s3 cp \"$rt\"hadoop-aws-3.3.4.jar ",
      "aws s3 cp \"$rt\"aws-java-sdk-bundle-1.12.262.jar ",
      "check \"$work\"/spark-3.5.9-bin-hadoop3-scala2.13.tgz \"$3\"",
      "check \"$work\"/hadoop-aws-3.3.4.jar \"$4\"",
      "check \"$work\"/aws-java-sdk-bundle-1.12.262.jar \"$5\"",
      "sha256sum",
      "export HADOOP_CONF_DIR=/etc/hadoop/conf",
      "exec \"$SPARK_HOME\"/bin/spark-submit --master yarn --deploy-mode client --class \"$cls\"",
      "--jars \"$work\"/hadoop-aws-3.3.4.jar,\"$work\"/aws-java-sdk-bundle-1.12.262.jar",
      "--conf spark.hadoop.fs.s3.impl=org.apache.hadoop.fs.s3a.S3AFileSystem",
      "--conf spark.hadoop.fs.s3a.aws.credentials.provider=org.apache.hadoop.fs.s3a.auth.IAMInstanceCredentialsProvider",
      "--conf spark.hadoop.fs.s3a.directory.marker.retention=keep",
      "--conf spark.dynamicAllocation.enabled=true",
      "--conf spark.dynamicAllocation.shuffleTracking.enabled=true",
      "--conf spark.yarn.maxAppAttempts=1",
      "\"$work\"/app.jar \"$@\"",
    ] : strcontains(local.spark_step_script, s)])
    error_message = "The Spark wrapper must fetch the three staged runtime files, check each sha256 before use, and exec the Apache spark-submit on YARN with s3a for s3://, kept directory markers and dynamic allocation with shuffle tracking."
  }
  # Every check comes before extraction and before spark-submit; nothing runs on a mismatch.
  assert {
    condition = (
      strcontains(local.spark_step_script, "exit 3") &&
      length(split("check \"$work\"", split("tar -xzf", local.spark_step_script)[0])) == 4 &&
      length(split("tar -xzf", split("exec \"$SPARK_HOME\"", local.spark_step_script)[0])) == 2
    )
    error_message = "All three sha256 checks must precede tar and spark-submit, and a mismatch must exit."
  }
  # The Hadoop step script stays the constant one; the wrapper text is plain data (no "<", ">" or "&",
  # which jsonencode would escape inside the JSONata expression).
  assert {
    condition = (
      !strcontains(local.spark_step_script, "<") && !strcontains(local.spark_step_script, ">") &&
      !strcontains(local.spark_step_script, "&") && !strcontains(local.spark_step_script, "$${")
    )
    error_message = "The Spark wrapper must contain no <, >, & or $${ (escaped or interpolated inside the JSONata expression)."
  }
  assert {
    condition = (
      strcontains(local.definition.States.SparkStep.Arguments.Step.HadoopJarStep.Args, "$append(${local.spark_args_prefix}, $append($states.context.Execution.Input.sparkRuntimeSha256, $append(['s3://artifact/' & $states.context.Execution.Input.sparkJarKey], $states.context.Execution.Input.sparkArgs)))") &&
      local.definition.States.SparkStep.Arguments.Step.ActionOnFailure == "TERMINATE_CLUSTER" &&
      local.definition.States.SparkStep.Arguments.Step.HadoopJarStep.Jar == "command-runner.jar" &&
      local.definition.States.SparkStep.TimeoutSeconds == 4200 + 120 + 120
    )
    error_message = "The Spark step must pass the three sha256 values, the jar URI and the unchanged sparkArgs, keep ActionOnFailure, command-runner.jar and its Task timeout."
  }
  assert {
    condition = (
      strcontains(local.validate, "$sha := function($h) { $type($h) = 'array' and $count($h) = 3 and $count($h[$type($) = 'string']) = 3 and $count($h[$contains($string($), /^[0-9a-f]{64}$/)]) = 3 }") &&
      strcontains(local.validate, "$args($in.sparkArgs) and $sha($in.sparkRuntimeSha256)")
    )
    error_message = "Validate must require sparkRuntimeSha256: exactly three 64-hex strings, when runSpark."
  }
  # The runtime keys are under bounded-run/, which the instance role already reads.
  assert {
    condition     = contains(local.emr_ro, "arn:aws:s3:::artifact/bounded-run/*")
    error_message = "The EMR instance role must read bounded-run/* (the staged Spark runtime)."
  }
  assert {
    condition     = output.emr_bounds.execution_timeout_seconds == 840 + 2880 + 60 + 4200 + 120 + 240 + 600
    error_message = "The execution worst case is provisioning + Hadoop + kill + Spark + kill + margins + termination (8940 s at the P15-WO-39 bounds)."
  }
}

# P15-WO-32 (human decision "Fix both, restart A", 2026-11-21): A3-r4 ran every analytics job, then
# failed on the first loader export write (RDD.saveAsTextFile, old mapred API) with
# ClassNotFoundException org.apache.hadoop.mapred.DirectFileOutputCommitter at
# JobConf.getOutputCommitter: HADOOP_CONF_DIR=/etc/hadoop/conf gives the Apache 3.3.4 client EMR's
# mapred-site.xml, whose mapred.output.committer.class names EMR's own committer. The wrapper sets
# Hadoop's own FileOutputCommitter, and no EMR-only class name is passed to spark-submit.
run "spark_old_api_committer_is_hadoops_own" {
  command = plan

  assert {
    condition     = contains(local.spark_conf, "spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter")
    error_message = "spark_conf must set mapred.output.committer.class to Hadoop's org.apache.hadoop.mapred.FileOutputCommitter (A3-r4: EMR's DirectFileOutputCommitter is absent from the Apache classpath)."
  }
  assert {
    condition = (
      strcontains(local.spark_step_script, " --conf spark.hadoop.mapred.output.committer.class=org.apache.hadoop.mapred.FileOutputCommitter ") &&
      length([for c in local.spark_conf : c if startswith(c, "spark.hadoop.mapred.output.committer.class=")]) == 1
    )
    error_message = "spark-submit must receive exactly one mapred.output.committer.class setting, Hadoop's FileOutputCommitter."
  }
  assert {
    condition = alltrue([for s in [
      "com.amazon", "DirectFileOutputCommitter", "EmrFileSystem", "EmrOptimized", "SQLEmr", "MagicCommitProtocol",
    ] : !strcontains(local.spark_step_script, s)])
    error_message = "The Spark wrapper must name no EMR-only class (EMRFS, EMR committers or commit protocols); the Apache client cannot load them."
  }
}

# P15-WO-24a (code-review condition C2, human-approved 2026-11-21): s3:ListBucket without the prefix
# condition on exactly the four project buckets, so a HEAD of a missing key is 404, not 403. The
# prefix-conditioned statement (with ListBucketMultipartUploads) stays; nothing else changes.
run "emr_role_lists_project_buckets_for_head_of_missing_keys" {
  command = plan

  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.emr_ec2.policy).Statement : s if try(s.Sid, "") == "ListProjectBucketsForHeadOfMissingKeys" && s == {
      Sid      = "ListProjectBucketsForHeadOfMissingKeys"
      Effect   = "Allow"
      Action   = "s3:ListBucket"
      Resource = ["arn:aws:s3:::artifact", "arn:aws:s3:::raw", "arn:aws:s3:::curated", "arn:aws:s3:::graph"]
    }]) == 1
    error_message = "The EMR instance role must allow s3:ListBucket, with no condition, on exactly the artifact, raw, curated and graph buckets."
  }
  assert {
    condition = length([for s in jsondecode(aws_iam_role_policy.emr_ec2.policy).Statement : s if try(s.Sid, "") == "ListPipelinePrefixes" && s == {
      Sid       = "ListPipelinePrefixes"
      Effect    = "Allow"
      Action    = ["s3:ListBucket", "s3:ListBucketMultipartUploads"]
      Resource  = ["arn:aws:s3:::artifact", "arn:aws:s3:::raw", "arn:aws:s3:::curated", "arn:aws:s3:::graph"]
      Condition = { StringLike = { "s3:prefix" = ["bounded-run/*", "raw/*", "curated/hadoop/*", "curated/entity-resolution/*", "graph/spark/*"] } }
    }]) == 1
    error_message = "The prefix-conditioned list statement (ListBucket and ListBucketMultipartUploads) must stay unchanged."
  }
  assert {
    condition = (
      length(jsondecode(aws_iam_role_policy.emr_ec2.policy).Statement) == 10 &&
      length([for s in jsondecode(aws_iam_role_policy.emr_ec2.policy).Statement : s if !can(s.Condition) && contains(flatten([s.Action]), "s3:ListBucket")]) == 1 &&
      !strcontains(aws_iam_role_policy.emr_ec2.policy, "s3:*") && !strcontains(aws_iam_role_policy.emr_ec2.policy, "\"arn:aws:s3:::*\"")
    )
    error_message = "Exactly one unconditioned ListBucket statement is added (10 statements in all), with no s3:* action and no all-bucket resource."
  }
}

run "client_heap_out_of_range_refused" {
  command = plan
  variables {
    hadoop_client_heap_mb = 256
  }
  expect_failures = [var.hadoop_client_heap_mb]
}

run "more_than_three_nodes_refused" {
  command = plan
  variables {
    spot_task_max_nodes = 2
  }
  expect_failures = [terraform_data.bounds]
}

# P15-WO-39 (Experiment B at about 50,000 works; human decision "I want continue working",
# 2026-11-22): bounds for B. Hadoop step 900 -> 2880 s (B about 5.6x A1's ~300 s of jobs, P15-WO-29),
# Spark step 840 -> 4200 s (P15-WO-28), execution worst case 3600 -> 8940 s, under the new cap of
# 9000 s (scripts/run-bounded-pipeline.sh HARD_MAX_MINUTES 150 for the workflow engine).
run "b_bounds_and_execution_cap" {
  command = plan

  assert {
    condition = (
      slice(jsondecode(local.hadoop_args_prefix), 0, 3) == ["timeout", "--kill-after=60", "2880"] &&
      local.definition.States.HadoopStep.TimeoutSeconds == 2880 + 60 + 120 &&
      local.definition.States.HadoopStepCapped.TimeoutSeconds == 2880 + 60 + 120 &&
      local.definition.States.SparkStep.TimeoutSeconds == 4200 + 120 + 120 &&
      local.definition.TimeoutSeconds == 8940 && output.emr_bounds.execution_timeout_seconds == 8940 &&
      local.max_execution_seconds == 9000
    )
    error_message = "P15-WO-39: Hadoop step 2880 s (Task 3060 s), Spark step 4200 s (Task 4440 s), execution 8940 s, cap 9000 s."
  }
}

run "execution_worst_case_at_the_cap_accepted" {
  command = plan
  variables {
    hadoop_step_timeout_seconds = 2940
  }
  assert {
    condition     = output.emr_bounds.execution_timeout_seconds == 9000
    error_message = "A worst case of exactly 9000 s is within the cap."
  }
}

run "execution_worst_case_above_the_cap_refused" {
  command = plan
  variables {
    hadoop_step_timeout_seconds = 2941
  }
  expect_failures = [terraform_data.bounds]
}

# P15-WO-39 item 1: the execution input field hadoopMaxCandidatesPerMember (integer 0..250, absent =
# 0 = off) adds `--max-candidates-per-member K` after the hadoopArgs, in a second Hadoop step state.
# K = 0 or absent runs HadoopStep, whose Args expression is unchanged from P15-WO-38's base (so the
# driver argv is byte-identical to Experiment A's); K > 0 runs HadoopStepCapped, which differs from it
# only in that expression.
run "hadoop_candidate_cap_plumbing" {
  command = plan

  assert {
    condition     = local.definition.States.HadoopStep.Arguments.Step.HadoopJarStep.Args == "{% $append(${local.hadoop_args_prefix}, $append(['s3://artifact/' & $states.context.Execution.Input.hadoopJarKey, '/home/hadoop/scholarchain-hadoop-assembly.jar', 'org.scholarchain.hadoop.PipelineDriver'], $states.context.Execution.Input.hadoopArgs)) %}"
    error_message = "K = 0 or absent: the HadoopStep Args expression must be exactly the pre-P15-WO-39 one (byte-identical step argv)."
  }
  assert {
    condition     = local.definition.States.HadoopStepCapped.Arguments.Step.HadoopJarStep.Args == "{% $append(${local.hadoop_args_prefix}, $append(['s3://artifact/' & $states.context.Execution.Input.hadoopJarKey, '/home/hadoop/scholarchain-hadoop-assembly.jar', 'org.scholarchain.hadoop.PipelineDriver'], $append($states.context.Execution.Input.hadoopArgs, ['--max-candidates-per-member', $string($states.context.Execution.Input.hadoopMaxCandidatesPerMember)]))) %}"
    error_message = "K > 0: HadoopStepCapped must append exactly --max-candidates-per-member <K> after the hadoopArgs."
  }
  assert {
    condition = (
      { for k, v in local.definition.States.HadoopStepCapped : k => v if k != "Arguments" } == { for k, v in local.definition.States.HadoopStep : k => v if k != "Arguments" } &&
      local.definition.States.HadoopStepCapped.Arguments.ClusterId == local.definition.States.HadoopStep.Arguments.ClusterId &&
      { for k, v in local.definition.States.HadoopStepCapped.Arguments.Step : k => v if k != "HadoopJarStep" } == { for k, v in local.definition.States.HadoopStep.Arguments.Step : k => v if k != "HadoopJarStep" } &&
      local.definition.States.HadoopStepCapped.Arguments.Step.HadoopJarStep.Jar == "command-runner.jar" &&
      local.definition.States.HadoopStepCapped.Arguments.Step.Name == "scholarchain-pipeline-driver" &&
      local.definition.States.HadoopStepCapped.Arguments.Step.ActionOnFailure == "TERMINATE_CLUSTER" &&
      local.definition.States.HadoopStepCapped.Catch[0].Next == "TerminateAfterFailure" &&
      local.definition.States.HadoopStepCapped.Next == "AfterHadoop"
    )
    error_message = "HadoopStepCapped must equal HadoopStep (timeout, Catch, Next, step name, ActionOnFailure, jar) except its Args expression."
  }
  assert {
    condition = (
      local.definition.States.FirstStep.Choices == [
        { Condition = "{% $states.context.Execution.Input.runHadoop and $states.context.Execution.Input.hadoopMaxCandidatesPerMember > 0 %}", Next = "HadoopStepCapped" },
        { Condition = "{% $states.context.Execution.Input.runHadoop %}", Next = "HadoopStep" },
      ] &&
      local.definition.States.FirstStep.Default == "SparkStep"
    )
    error_message = "FirstStep must route runHadoop with K > 0 to HadoopStepCapped, other runHadoop inputs to HadoopStep, the rest to SparkStep."
  }
  assert {
    condition = (
      strcontains(local.validate, "$capk := function($k) { $not($exists($k)) or ($type($k) = 'number' and $k >= 0 and $k <= 250 and $k = $floor($k)) };") &&
      strcontains(local.validate, "$args($in.hadoopArgs) and $capk($in.hadoopMaxCandidatesPerMember) and $count($in.hadoopArgs[$ = '--max-candidates-per-member']) = 0")
    )
    error_message = "Validate must accept hadoopMaxCandidatesPerMember absent or an integer 0..250, and refuse --max-candidates-per-member inside hadoopArgs."
  }
  assert {
    condition     = length([for s in keys(local.definition.States) : s if startswith(s, "HadoopStep")]) == 2
    error_message = "Exactly two Hadoop step states (HadoopStep, HadoopStepCapped)."
  }
}
