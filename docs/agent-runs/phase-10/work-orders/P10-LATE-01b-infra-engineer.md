# P10-LATE-01b infra-engineer: a third ECS service (graph retrieval) in Terraform and the scripts

Issued by the orchestrator on 2026-11-28 with P10-LATE-01a, at the human's request ("Add it first": add a third independently deployable ECS service before the final deploy; deadline 2026-11-30). Branch `graph-service-late-fix`; it reaches `main` only after review and the human's approval. You author and plan only: no `terraform apply`, no deployment, no AWS mutation.

## Problem

The README minimum gate asks for at least three independently deployable runtime services; today there are two ECS services (`module.runtime.aws_ecs_service.services` and `module.embedding_worker.aws_ecs_service.worker`). The README scaling table asks for the graph retriever: "ECS target tracking on CPU or request count with latency alarm", evidence task count, CPU, p95 latency.

Plan: the same `services` image runs as a second runtime ECS service, `graph`. service-engineer (P10-LATE-01a, in parallel) adds the process switch `SCHOLARCHAIN_SERVICES_ROLE` with values `all` (default), `api` (every route except `/v1/graph/...`) and `graph` (only `/v1/graph/nodes/{nodeId}` and `/v1/graph/nodes/{nodeId}/neighbors`, plus `/healthz`, `/readyz`, `/metrics`).

## Required change (owner: infra-engineer; `infra/terraform/**` and `scripts/**` only)

In `infra/terraform/modules/runtime/main.tf` (and its variables, outputs and the course env):

1. Set `SCHOLARCHAIN_SERVICES_ROLE = "api"` in the existing services task environment.
2. A new task definition for the graph service: same image, same execution role, the SAME runtime task role (`aws_iam_role.task["runtime"]`; no IAM change: a separate least-privilege role is a security change and is out of scope; record it as a known limit in a comment), the same environment as the services task except `SCHOLARCHAIN_SERVICES_ROLE = "graph"`, its own log stream prefix (a new log group only if that is the cleaner fit with `aws_cloudwatch_log_group.this`; your call, state it).
3. A new target group with the same probe-port health check, and a listener rule on `aws_lb_listener.http` that forwards path `/v1/graph/*` to it. The default action stays the API target group.
4. A new `aws_ecs_service` `graph` in the same cluster, subnets, security group and public-IP setting, circuit breaker with rollback, `ignore_changes = [desired_count]`, like the API service.
5. Autoscaling: a scalable target with new variables `graph_min_tasks` (course default 1) and `graph_max_tasks` (course default 2), a target-tracking policy on CPU (`ECSServiceAverageCPUUtilization`, new variable for the target, for example 60), and a CloudWatch alarm on the graph target group's p95 `TargetResponseTime` (new variable for the threshold; no alarm action is required, an SNS topic only if one already exists for alarms). Task size: new `graph_cpu` / `graph_memory` variables, course defaults equal to the services values (256 / 1024).
6. Outputs for the graph service (name, ARN, task definition ARN and family, target group ARN suffix), and the graph service in `task_environments`.
7. Existing offline tests (`modules/runtime/tests/offline.tftest.hcl`, `envs/course/tests/deployment_env.tftest.hcl`, `scripts/test/test-terraform-offline.sh`) extended to assert: the role values on both task definitions; the listener rule path and target; the graph service uses the runtime task role; the scaling bounds; the alarm metric and statistic.

In `scripts/**`:

8. `deploy.sh`: wait for the graph service to become stable too and check that its live task definition is the planned one, like the API service.
9. `rollback.sh`: add `module.runtime.aws_ecs_service.graph` to `ROLLBACK_SERVICES` and wait and check it the same way.
10. `smoke-test.sh`: if it already calls a `/v1/graph` route, nothing to add beyond confirming it now reaches the graph service through the same CloudFront URL; if it does not, add one authenticated `GET /v1/graph/nodes/{id}` check with the same auth helper and the same node ID source the script already uses for other checks. Keep its existing checks.
11. Any CloudWatch dashboard or alarm in Terraform that lists the runtime ECS service by name: add the graph service.
12. Script tests under `scripts/test/` for 8 to 10.

Cost: state in your report the added always-on cost of one 256 CPU / 1024 MB ARM Fargate task per hour and per day, from the public price already recorded in `docs/agent-runs/phase-15/verification/public-pricing-2026-11-20.md` (no AWS call for prices).

## Gates

Run `terraform fmt -check`, `terraform validate`, the offline `terraform test` suites, `scripts/test/test-terraform-offline.sh`, the script tests, `bash -n` on every changed script, and the repository's existing security scan for Terraform if one is wired (state which). Paste the real output summaries. Do NOT run `terraform plan` against the account and make no AWS call (the human runs `scripts/plan.sh` and applies). Do not run `sbt`. Do not commit.

## Report

End with the standard report contract: exact files changed, every new resource address, new variables and their course values, tests added, the cost figure, and any `docs/**` or `README.md` lines (deploy order, service limits, cost) that need a documentation-engineer follow-up.
