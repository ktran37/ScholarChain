# Phase 12 repair round 1 (P12-WO-05)

Source: `../reviews/round-01-p12-wo-04-code-reviewer.md` (REQUEST_CHANGES; 3 MAJOR, 8 MINOR, 6 NIT). All findings are owned by infra-engineer. Routed by the orchestrator on 2026-11-16.

## P12-REPAIR-01 (infra-engineer)

Fix in `infra/terraform/**` and `scripts/**` only; same limits as P12-WO-02 (no apply, destroy, import, AWS write, other profile, `--execute`, sbt; no account ID, e-mail or secret value in any file).

| Finding | Required |
|---|---|
| P12-R1-01 MAJOR | Make the deploy approval record satisfiable: bind it to the deployed source SHA; accept a HEAD whose only diff from that SHA is under `docs/agent-runs/**`; compare the plan's `image_tag` to the record SHA. Same rule for `rollback.sh` and `cleanup.sh` records if they share the logic |
| P12-R1-02 MAJOR | `smoke-test.sh` request matches `QueryCommand.scala` (all three `output` booleans, or omit the section). Check every other request, header and response field the smoke test uses against `modules/services` (routes, `Idempotency-Key`, `Idempotency-Replayed`, `queryId` form, `claims[].evidenceIds`, error contract) and cite the file:line for each |
| P12-R1-03 MAJOR | Committed shell tests (for example `scripts/test/test-*.sh`, runnable offline with fake `aws`, `terraform`, `curl`, `git`, `docker` on PATH) for `plan.sh`, `deploy.sh`, `rollback.sh`, `smoke-test.sh`, `cleanup.sh`, `lib/common.sh`: refusals AND a positive path each. A positive-path test must fail before the 01 and 02 fixes. Add tests for the `run-bounded-pipeline.sh` workflow `--execute` path (start, poll, output checks) and the direct-engine widening (`--env course`, `m6g.xlarge`). For the input-contract test, compare against the JSONata `Validate` state in the Terraform definition, not a jq copy, or state why that cannot be done offline |
| P12-R1-04 MINOR | Keep the 0-task default only as a PROPOSED override of decision 6 (two-stage bootstrap): add it to the `infra/terraform/README.md` deviation table marked "pending human decision". Whatever the default, `deploy.sh` must refuse a plan that lowers the service's autoscaling `min_capacity`/`max_capacity` or `desired_count` on a running service unless the approval record says so; add a test. Add `service_min_tasks` validation (NIT 14) |
| P12-R1-05 MINOR | No lifecycle expiry on a prefix that evidence pointers resolve to (`curated/hadoop/`, and check every other expiring prefix against `S3Layout.scala`) |
| P12-R1-06 MINOR | Scope EMR `s3:DeleteObject` to committer temporary paths, or justify each wider grant in the README with the committer behavior cited from AWS docs |
| P12-R1-07 MINOR | Deployer cannot pass `runtime-task`; tie each passable role to its task family (condition) or explain why it cannot be done |
| P12-R1-08 MINOR | Tag condition (`ManagedBy=step-functions`) on `PutAutoTerminationPolicy` and `PutManagedScalingPolicy`, if the actions support it (cite the service authorization reference) |
| P12-R1-09 MINOR | `cleanup.sh`: check the destroy count against the record BEFORE any `state rm`; before destroy, list and refuse on resources outside state (RUNNING Step Functions executions, EMR clusters tagged for the project not TERMINATED, running one-off ECS tasks); test both |
| P12-R1-10 MINOR | Protect ScholarChainReadOnly from destroy without relying on cleanup discipline (for example a `removed { lifecycle { destroy = false } }` path or `prevent_destroy`), documented |
| P12-R1-11 MINOR | Verify the EMR instance-fleet `AllocationStrategy` value format in AWS docs (`mcp__aws-docs`) and fix if wrong; cite the URL |
| NITs 12, 13, 15, 16 | Fix: full `terraform show` before apply in `deploy.sh`; `terraform init -lockfile=readonly` in deploy, rollback and cleanup; verify the dashboard SEARCH syntax in AWS docs and fix; bound `--attempt` to the state machine's range |
| NIT 17 | Document (no change required) |

Gate: rerun and paste `terraform fmt -check -recursive`, `terraform validate`, `bash -n` and `shellcheck -x` on every script, `trivy config --exit-code 1 infra/terraform`, every `scripts/emr/test-*.sh` and every new test, with the counts. Report each finding as fixed or justified with file:line.
