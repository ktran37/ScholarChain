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
