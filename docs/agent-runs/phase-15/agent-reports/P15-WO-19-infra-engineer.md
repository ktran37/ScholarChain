# P15-WO-19 infra-engineer report (condensed by the orchestrator from the agent's final message, 2026-11-21)

STATUS: DONE. No hook or permission block.

Files modified: `infra/terraform/modules/workflow/main.tf` (SpotTask fleet, lines about 445-461: `AllocationStrategy` removed from both `LaunchSpecifications.SpotSpecification` and `ResizeSpecifications.SpotResizeSpecification`; header comment lines 42-43), `infra/terraform/modules/workflow/tests/offline.tftest.hcl` (new assertion in `capacity_modes_with_one_spot_task_node`: no `AllocationStrategy` anywhere in `jsonencode(local.definition)`, launch and resize specs equal the 10-minute shapes), `infra/terraform/README.md` (paragraph "No `AllocationStrategy` (P15-WO-19)", lines 234-248). No change in `scripts/**` or `experiments/**` (nothing references the field).

Correction to the work order's reading: the Phase 12 `SpotSpecification.AllocationStrategy` was never sent to Step Functions before: Phase 14's course root had `emr_spot_task_max_nodes = 0`, so the managed task fleet and `ManagedScalingPolicy` were not rendered (`git show 5f9c399 -- infra/terraform/envs/course/course.tfvars`: 0 -> 1). Which of the two occurrences triggered the error is unknown; both are removed.

Documentation cited: https://docs.aws.amazon.com/step-functions/latest/dg/connect-emr.html (createCluster uses the RunJobFlow request syntax with exceptions); https://docs.aws.amazon.com/emr/latest/APIReference/API_SpotResizingSpecification.html (resize default `price-capacity-optimized` on EMR 6.9.0+; course uses emr-7.12.0); https://docs.aws.amazon.com/emr/latest/APIReference/API_SpotProvisioningSpecification.html (AllocationStrategy not required; launch timeout applies at initial provisioning only, target 0); https://docs.aws.amazon.com/step-functions/latest/apireference/API_ValidateStateMachineDefinition.html.

Bounds: unchanged (fixed: primary 1 + core 1; managed: Spot task fleet target 0, ComputeLimits min 1 / max 2 / core max 1 / on-demand max 1, `managed_max_nodes` 3, `spot_task_max_nodes` 1, 10-minute Spot launch timeout with TERMINATE_CLUSTER and 10-minute resize timeout).

Commands and results:
- `terraform fmt -check -recursive`: exit 0.
- Fail-before (scratch copy with HEAD `main.tf` and the new test): `terraform test`: "Failure! 4 passed, 1 failed." (the new assertion).
- `scripts/check.sh --only terraform-fmt --only terraform-init --only terraform-validate --only terraform-test --only trivy --only shell-syntax --only shell-lint`: exit 3 (partial run, every step that ran passed); "PASS: 111 terraform test runs"; workflow module 5/5; validate "Success! The configuration is valid."; trivy, shell-syntax, shell-lint PASSED. Logs `target/check/20261121T142420Z`. (A first attempt with space-separated step names exited 2, usage error.)
- `scripts/check.sh --only script-tests`: exit 3 (partial), "script test files failed: 0" (152 s). Logs `target/check/20261121T142458Z`.
- `sbt check` not run (work order; no Scala or build file changed; the Stop hook does not count `infra/` as source).

Risks: Step Functions reports only the first schema error; never sent before: `SpotSpecification` (TimeoutAction, TimeoutDurationMinutes), `ResizeSpecifications`, `TargetSpotCapacity`, `ManagedScalingPolicy.ComputeLimits`. If `ResizeSpecifications` is also rejected, the options are (a) drop it (unbounded Spot resize wait; node bound holds) or (b) move CreateClusterManaged to `aws-sdk:emr:runJobFlow` (larger change): a human decision. The target-0 task-fleet risk (README 225-232) is unchanged.

Expected next full plan (agent's expectation, not verified): the 11 missing creates (pipeline state machine, 8 alarms, pipeline dashboard, deployer role policy), no destroy or replace. Orchestrator note: a new commit also changes `image_tag` (plan.sh default HEAD; deploy.sh requires image_tag = git-sha), so the plan will also replace the 5 ECS task definitions and deploy.sh will build and push new images.

Manual action proposed: an optional read-only `aws stepfunctions validate-state-machine-definition` of the rendered definition before the apply (human decision; the read-only role may lack `states:ValidateStateMachineDefinition`).
