# Offline plan of the EMR workflow module with a mock AWS provider (no credentials, no AWS call),
# run by scripts/test/test-terraform-offline.sh. P15-WO-06: capacity modes (fixed for Experiment A,
# managed for Experiment B, from one state machine), the snapshot rule of the Validate state, the
# Spot resize bound, and the Hadoop client heap in the step argv.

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
  hadoop_step_timeout_seconds = 900
  spark_step_timeout_seconds  = 840
  hadoop_client_heap_mb       = 3072
}

run "capacity_modes_with_one_spot_task_node" {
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
    error_message = "Validate must accept exactly capacityMode fixed or managed when Spot task nodes are allowed."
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
  # managed: plus a Spot-only task fleet at target 0 with a resize bound, and the scaling policy.
  assert {
    condition = (
      [for f in local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets : f.InstanceFleetType] == ["MASTER", "CORE", "TASK"] &&
      local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets[2].TargetSpotCapacity == 0 &&
      !contains(keys(local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets[2]), "TargetOnDemandCapacity") &&
      local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets[2].ResizeSpecifications.SpotResizeSpecification.TimeoutDurationMinutes == 10
    )
    error_message = "capacityMode managed must add a Spot-only task fleet at target 0 with a 10-minute Spot resize bound."
  }
  # P15-WO-19: Step Functions' createCluster schema rejected the definition with
  # 'The field "AllocationStrategy" is not supported by Step Functions' (full deploy at a41ad5c).
  # The launch timeout stays; no AllocationStrategy may appear anywhere in the definition.
  assert {
    condition = (
      !strcontains(jsonencode(local.definition), "AllocationStrategy") &&
      local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets[2].LaunchSpecifications.SpotSpecification == { TimeoutDurationMinutes = 10, TimeoutAction = "TERMINATE_CLUSTER" } &&
      local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets[2].ResizeSpecifications.SpotResizeSpecification == { TimeoutDurationMinutes = 10 }
    )
    error_message = "The state machine definition must not contain AllocationStrategy (unsupported by the Step Functions createCluster integration); the Spot launch and resize timeouts stay at 10 minutes."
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
  assert {
    condition = (
      local.definition.States.CreateClusterManaged.Arguments.ManagedScalingPolicy.ComputeLimits.MinimumCapacityUnits == 1 &&
      local.definition.States.CreateClusterManaged.Arguments.ManagedScalingPolicy.ComputeLimits.MaximumCapacityUnits == 2 &&
      local.definition.States.CreateClusterManaged.Arguments.ManagedScalingPolicy.ComputeLimits.MaximumCoreCapacityUnits == 1 &&
      local.definition.States.CreateClusterManaged.Arguments.ManagedScalingPolicy.ComputeLimits.MaximumOnDemandCapacityUnits == 1
    )
    error_message = "Managed scaling may add at most the one Spot task node (core and on-demand capped at 1)."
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

run "fixed_only_without_spot_task_nodes" {
  command = plan
  variables {
    spot_task_max_nodes = 0
  }

  assert {
    condition     = strcontains(local.validate, "$in.capacityMode in [\"fixed\"]")
    error_message = "Without Spot task nodes Validate must accept capacityMode fixed only."
  }
  assert {
    condition = (
      length(local.definition.States.CreateClusterManaged.Arguments.Instances.InstanceFleets) == 2 &&
      !contains(keys(local.definition.States.CreateClusterManaged.Arguments), "ManagedScalingPolicy") &&
      output.emr_bounds.managed_max_nodes == 0 && output.emr_bounds.max_nodes == 2
    )
    error_message = "Without Spot task nodes no state may create a task fleet or a scaling policy."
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
      slice(jsondecode(local.spark_args_prefix), 0, 5) == ["timeout", "--kill-after=120", "840", "bash", "-c"] &&
      slice(jsondecode(local.spark_args_prefix), 6, 9) == [
        "scholarchain-spark-analytics",
        "s3://artifact/bounded-run/course/inputs/spark-runtime/",
        "org.scholarchain.spark.SparkAnalyticsMain",
      ] &&
      length(jsondecode(local.spark_args_prefix)) == 9
    )
    error_message = "The Spark step must run a bash -c wrapper inside the unchanged server-side timeout (840 s, kill after 120 s), with the runtime prefix and SparkAnalyticsMain as its first parameters."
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
      local.definition.States.SparkStep.TimeoutSeconds == 840 + 120 + 120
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
    condition     = output.emr_bounds.execution_timeout_seconds == 840 + 900 + 60 + 840 + 120 + 240 + 600
    error_message = "The execution worst case must not change."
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
