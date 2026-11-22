# Review of P15-WO-42 and P15-WO-40c (code-reviewer; condensed by the orchestrator)

VERDICT: APPROVE WITH CONDITIONS (sequencing only).
- Managed shape valid by the documented rules: fleets MASTER (OD 1) and CORE (OD core_nodes, weight 1), no zero-target fleet; ComputeLimits InstanceFleetUnits 1/2/2/2 consistent; at most 3 nodes, all on-demand; a 1 -> 2 core scale-out allowed; role already grants PutManagedScalingPolicy; managed and fixed arguments differ only by ManagedScalingPolicy (`infra/terraform/modules/workflow/main.tf:550-583, 684-686`).
- Fixed path unchanged (pinned by a new assert); `emr_bounds` not in the diff (execution_timeout_seconds 8940 asserted); expected plan by code reading: one in-place update of the pipeline state machine.
- B manifest diffs exactly as stated (attempt 7; B1 raw-run-03; B2 previous; retryReason; neutral wording; `emrSpotTaskFleetTarget` removed); emrNodesMin 2 / emrNodesMax 3 still mean primary 1 + core 1..2; preflight refuses 1-6, allows 7.
- C1 MEDIUM: nothing mechanical shows the fixed state machine is deployed before B1 (the 8940 guard does not change); apply first, then confirm read-only that the deployed CreateClusterManaged has fleets [MASTER, CORE] and no TASK fleet, then re-sign B1.
- C2 MEDIUM: the B1 records are stale (attempt 6, sha256 `eb981646…`, git-sha `2b3487b`, deployed commit `7adf538`); re-sign after the commit and deploy.
- LOW: RunJobFlow acceptance of 1/2/2/2 and a live scale-out unverified (B1's 25 MB input may create no pending demand; a run without scale-out is a reportable result); plan effect argued, not shown; no run shows the new asserts failing before (by reading they would); naming debt `spot_task_max_nodes`.
- Evidence read: target/check/20261122T060836Z (all requested steps PASSED; 124 terraform test runs), `experiment-tests-wo40c.log` (292 OK, 163/163). Guard blocks reported verbatim by the reviewer; not worked around.
