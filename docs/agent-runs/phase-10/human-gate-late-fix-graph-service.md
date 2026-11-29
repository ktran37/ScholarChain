# Phase 10 late fix P10-LATE-01: human approval

Late fix, made on 2026-11-28 after Phase 17 and P04-LATE-01 (branch `graph-service-late-fix`, from `0571b51`). It is not part of the original Phase 10 work.

Change: a third independently deployable runtime ECS service. The same `services` image runs as two ECS services, selected by `SCHOLARCHAIN_SERVICES_ROLE` (`all` default, `api`, `graph`); the ALB sends `/v1/graph/*` to the new `graph` service (1 to 2 tasks, CPU target 60 %, p95 latency alarm 5 s). deploy.sh, rollback.sh and smoke-test.sh cover it. Docs: `README.md` (top part), `docs/architecture.md`, `rest-api.md`, `api-reference.md`, `demo-script.md`, `runbook.md`, `service-limits.md`, `threat-model.md`, `experiments.md`. Defined in Terraform and tested offline only; not planned against the account, applied or measured live.

Evidence: `sbt check` exit 0, 4,998 tests, 0 failed, 1 skipped, 28 min 31 s (`verification/p10-late-01/sbt-check-final.log`); Terraform offline "PASS: 134 terraform test runs" and script tests `run-all rc=0` (`verification/p10-late-01/infra-gates/`); code-reviewer APPROVE WITH CONDITIONS, C1 to C4 closed, C5 met by the final `sbt check` (`reviews/P10-LATE-01-code-reviewer.md`).

Decision: ACCEPTED.
- [x] I accept that the graph task shares the runtime task role (every API grant); a narrower role is a later, separately reviewed security change.
- [x] I will review the deployer `ecs:DescribeServices` widening (read-only, API and graph service ARNs; Sid `ReadRuntimeServices`) and the services task-definition replacement in the `scripts/plan.sh` output before any apply.
- [x] I acknowledge the added always-on cost of about $0.0167 per hour ($0.40 per day) at one graph task while a stack is up; any deploy needs my cost approval record first.
- [x] I accept that Phase 15 and 16 results stay as measured on the two-service shape, and that the graph service has no live scaling evidence until a later deploy records it.

Name: Kim Ngan Tran  Date: 2026-11-28   Signature: KNT
