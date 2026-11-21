# P15-WO-19 infra-engineer: pipeline state machine rejected by Step Functions (live-day repair)

Owner: infra-engineer. Routed by the orchestrator on 2026-11-21 on the human's decision "Fix it, stack stays up".

## Failure (evidence)

The full deploy at `a41ad5c` (`human-gate-deploy-full-a41ad5c.md`, run dir `target/deployments/course-20261121T140322Z/`, `apply.log` line 696) failed on one resource:

```text
Error: invalid Step Functions State Machine definition: ERROR (SCHEMA_VALIDATION_FAILED): The field "AllocationStrategy" is not supported by Step Functions
  with module.workflow.aws_sfn_state_machine.pipeline,
  on ../../modules/workflow/main.tf line 676
```

227 of 238 creates succeeded and the stack is live (idle cost running). Not created: `module.workflow.aws_sfn_state_machine.pipeline` and its dependants (8 `module.observability` alarms, `aws_cloudwatch_dashboard.pipeline`, `module.identity.aws_iam_role_policy.deployer`). The batch state machine was created.

Orchestrator reading (`git blame`, not a conclusion): `LaunchSpecifications.SpotSpecification.AllocationStrategy` dates from Phase 12 (`a2e262c`) and the state machine was created with it in Phase 14. New in `5f9c399` (P15-WO-02, managed capacity for B) is `ResizeSpecifications.SpotResizeSpecification = { TimeoutDurationMinutes = 10, AllocationStrategy = "price-capacity-optimized" }` at `modules/workflow/main.tf:453`. Verify rather than assume; check whether anything else added in `5f9c399` to the `createCluster` arguments (for example the managed-scaling policy) could fail the same schema check after this one is fixed, since the service reports only the first error.

## Task

1. Make the `pipeline` state machine definition acceptable to Step Functions' EMR `createCluster` integration, keeping the approved behaviour: capacity mode `fixed` (A) unchanged; mode `managed` (B) still has the Spot task fleet at target 0, managed scaling within the approved bounds (`managed_max_nodes` 3, `spot_task_max_nodes` 1), and a bounded resize if the integration allows one. If a bound cannot be kept, say exactly which one and why, with the AWS documentation URL (use `mcp__aws-docs`), so the human can decide; do not widen any bound.
2. Update `modules/workflow/tests/offline.tftest.hcl` (line 77 asserts the resize spec) and any other test or script that names the removed field, and the comment at `main.tf:38`.
3. Offline checks only: `terraform fmt -check -recursive`, `terraform validate`, the module's `terraform test` (offline tests), and `scripts/check.sh`'s Terraform and shell steps if they run without sbt. Do NOT run sbt (another sbt process is running on this machine; one sbt at a time). No `terraform plan` or apply, and no AWS call (the human runs the plan). If you believe a read-only `stepfunctions:ValidateStateMachineDefinition` call on the rendered definition would prevent another failed apply, say so with the exact command; the human decides whether to run it.
4. Touch only `infra/terraform/**` and, if needed, `scripts/**`. Do not edit `experiments/**` (frozen manifests) or `docs/agent-runs/**`. If an experiment manifest or collector depends on the removed field, report it as `BLOCKED-ON OWNER: experiment-engineer` instead of editing it.

## Report

The structured report contract, plus: the diff summary (file:line), the AWS documentation that supports the change, the exact test output (pass/fail counts), and the expected effect on the next full plan (which resources it should create or change).
