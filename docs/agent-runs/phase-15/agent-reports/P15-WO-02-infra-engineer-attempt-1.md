# P15-WO-02 infra-engineer, attempt 1 (condensed excerpt of the final report; full text in the session transcript)

STATUS: BLOCKED. BLOCKED-ON OWNER: orchestrator (write location). No file changed (worktree `git status` empty), no test run, no AWS account call (public AWS docs via the docs MCP only).

## Guard blocks (quoted verbatim by the agent, not worked around)

- Bash python heredoc editing `modules/workflow/main.tf`: blocked as "terraform apply/destroy (or wrapper or -auto-approve)" (the matcher hit words in the file text). The agent then used Edit for the same change and disclosed it.
- Five Edit calls on `.claude/worktrees/agent-aa69e59918ad95a5f/infra/terraform/modules/workflow/main.tf`: blocked as "write to constitutional file" (the worktree path is under `.claude/`). No Bash write was attempted afterwards.

## Design, ready to build (from code reading and cited public AWS docs)

**Item 1, EMR capacity for A and B from one stack.**
- A required execution-input field `capacityMode` (`fixed` | `managed`), validated against a Terraform-fixed list (`["fixed","managed"]` when `spot_task_max_nodes > 0`, else `["fixed"]`).
- A Choice state `SelectCapacity` leading to `CreateClusterFixed` (primary 1 + core 1 on-demand, no task fleet, no ManagedScalingPolicy; bound 2 nodes) or `CreateClusterManaged` (plus a Spot-only `SpotTask` fleet, target 0, price-capacity-optimized; `ResizeSpecifications.SpotResizeSpecification {TimeoutDurationMinutes 10}`; ManagedScalingPolicy InstanceFleetUnits min 1, max 2, MaximumCoreCapacityUnits 1, MaximumOnDemandCapacityUnits 1; bound 3 nodes). Static arguments, no conditional JSONata.
- `CapacityMode` cluster tag and output field; `emr_bounds` gains `fixed_max_nodes` 2, `managed_max_nodes` 3; existing precondition (1 + core + spot <= 3) and 3600 s worst case kept; `course.tfvars` `emr_spot_task_max_nodes = 1`.
- `run-bounded-pipeline.sh`: `--capacity fixed|managed` (default fixed), `SC_EMR_FIXED_NODES`, `--max-instances` must equal the mode's bound, a required `capacity:` line in the approval record, `capacityMode` in `run-summary.json`.
- Tests: a new `modules/workflow/tests/offline.tftest.hcl` (wired into `test-terraform-offline.sh`); the existing workflow-field tie test covers the new field.
- Spot `TimeoutAction = TERMINATE_CLUSTER` applies only at initial provisioning, not to resizes (https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-instance-fleet.html, https://docs.aws.amazon.com/emr/latest/APIReference/API_SpotProvisioningSpecification.html); with target 0 at creation nothing times out. `SpotResizeSpecification` bounds resize provisioning (https://docs.aws.amazon.com/emr/latest/APIReference/API_SpotResizingSpecification.html).
- Open risk: API_InstanceFleetConfig says at least one of TargetSpotCapacity and TargetOnDemandCapacity "should be greater than 0"; whether RunJobFlow accepts a zero-target task fleet is unverified live. If refused, CreateCluster fails before any cluster exists (no cost). Starting the task fleet at 1 instead brings back the provisioning timeout; SWITCH_TO_ON_DEMAND conflicts with C12. Human decision if it comes to that.
- B's capacity evidence: CloudWatch TotalUnitsRequested/TotalNodesRequested, TaskNodesRequested, TotalUnitsRunning/TotalNodesRunning (https://docs.aws.amazon.com/emr/latest/ManagementGuide/UsingEMR_ViewingMetrics.html), read by the experiment collector with the read-only role.
- Step timeouts (Hadoop 900 s, Spark 840 s): no evidence for ~50k works; they sum with provisioning and margins to exactly the 3600 s cap (`HARD_MAX_MINUTES` 60), so they cannot be raised without a Terraform change and a cost approval. Recommendation: A records actual step durations; the human decides before B.

**Item 2, DBLP prefix staging: does not work today.** `run-bounded-pipeline.sh:153` fixes `DBLP_FILE="dblp-2026-11-01-sample.xml"`; `:301,:313` build the input URI; `:507-510` head-check only the jars, bootstrap and DTD; nothing hashes or uploads an input (README "Deploy order" step 5: the human uploads by hand; the deployment role has no `s3:PutObject`). Design: a new `scripts/stage-dblp-prefix.sh` (dry run by default; approval record `approval: stage-input` with environment, object, sha256; create-only `put-object --if-none-match "*"` with SHA-256 checksum, https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes.html; idempotent on an identical object; `stage-record.json` provenance), run with the human's credentials; `run-bounded-pipeline.sh --dblp-object <name>` (must start `dblp-2026-11-01-`, tied by test to `--sv dblp=2026-11-01`), optional `--dblp-sha256`, a checksum head-check of the DBLP key recorded in `run-summary.json`. `DRIVER_ARGS` untouched; the `:153` change must not collide with WO-06.

**Item 3, budgets: no change needed.** Two monthly COST budgets (`cost-before-credits`, `charges-after-credits`), ACTUAL / ABSOLUTE_VALUE notifications, recreated by the next FULL apply (not the bootstrap). Thresholds from `budget_alert_thresholds_usd` (no lower bound); the gitignored `*.local.tfvars` overrides `course.tfvars` [10,15,20] (`plan.sh:145-146`); pass the same file to `rollback.sh`. Limits: AWS charges only; billing data updated at least daily, alerts once per budget period per threshold (https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-best-practices.html); month-to-date from 1 November, so a threshold already passed alerts at the first refresh; resets 1 December while the $25 cap is cumulative.

**Item 4, Phase 14 follow-ups (designed, not written).** `ScholarChainPlanReadS3Vectors` as an `aws_iam_role_policy` on the read-only role (actions and ARNs per https://docs.aws.amazon.com/service-authorization/latest/reference/list_s3vectors.html; an IAM change, needs human security review; offline count 240 -> 241; not needed for the first empty-state plans, needed for every refreshing plan after the full deploy). README: "Deploy order" step 2 (secret values entered during the full apply from a second terminal), the region-SCP cause, the `credential_process` profile and the exported-keys-override-profile pitfall. `deploy.sh` smoke-question options. `archive-evidence.sh`: drop `target` segments, refuse an ignored `--out` (`git check-ignore`), list nested `SHA256SUMS` (`:439`), optional org/session ID redaction. P14-WO-01 LOW 1, P14-WO-07 LOW 1-2 deferred.

**Item 5, prices (us-east-1).** "Record" = `docs/agent-runs/phase-12/verification/public-pricing-2026-11-16.md`; others UNVERIFIED (no tool reached the pricing pages).

| Resource | Price | Status |
|---|---|---|
| EMR m6g.xlarge EC2 on-demand | $0.154/h per node | UNVERIFIED |
| EMR uplift m6g.xlarge | about $0.0385/h per node | UNVERIFIED |
| Spot m6g.xlarge | market price | UNVERIFIED |
| EMR fixed mode (2 nodes) | about $0.385/h plus EBS | UNVERIFIED (derived) |
| Batch Fargate task (0.5 vCPU, 2 GB, ARM) | $0.0233/h + IPv4 $0.005/h | record |
| Embedding worker (0.25 vCPU, 1 GB) | $0.0167/h incl. IPv4 | record |
| Neptune I/O | $0.20 per million | record |
| DynamoDB on-demand | about $0.625/M writes, $0.125/M reads | UNVERIFIED |
| S3 Vectors | PUT $0.20/GB (128 KB min per PUT); queries $2.50/M plus data processed; storage $0.06/GB-month | record |
| Step Functions Standard | $0.000025 per transition, 4,000 free/month | record |
| SQS standard | about $0.40/M after 1M free | UNVERIFIED |
| CloudWatch | metrics ~$0.30/metric-month; logs ingest ~$0.50/GB; GetMetricData ~$0.01/1,000 metrics | UNVERIFIED |
