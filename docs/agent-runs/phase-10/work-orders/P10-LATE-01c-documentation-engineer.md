# P10-LATE-01c documentation-engineer: record the third ECS service in the documentation

Issued by the orchestrator on 2026-11-28, after P10-LATE-01a (service role switch) and P10-LATE-01b (graph ECS service in Terraform and scripts). Branch `graph-service-late-fix`; reaches `main` only after review and the human's approval. Prose only; write strictly from recorded evidence.

## What changed (evidence)

- `../agent-reports/P10-LATE-01a-service-engineer.md`: `SCHOLARCHAIN_SERVICES_ROLE` (`all` default, `api`, `graph`); refusal text "SCHOLARCHAIN_SERVICES_ROLE must be all, api or graph"; check order mode then role; unserved routes answer like an unknown route (404 `ROUTE_NOT_FOUND`); the `started` line gains `role`; role graph still builds the query workflow, job store and model clients.
- `../agent-reports/P10-LATE-01b-infra-engineer.md`: ECS service `graph` (same image, runtime task role, role `graph`), the API service gets role `api`; ALB listener rule priority 10, `/v1/graph/*` to the graph target group, default action the API; CPU target tracking 1..2 tasks at 60 %, p95 latency alarm at 5 s; deploy.sh, rollback.sh and smoke-test.sh (new graph step 4b) cover it; deployer `ecs:DescribeServices` widened to both ARNs; cost about $0.0167 per hour, $0.40 per day at one task.
- `../reviews/P10-LATE-01-code-reviewer.md`: APPROVE WITH CONDITIONS.

## Required change (owner: documentation-engineer; `README.md` and `docs/**` except `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**`)

Update every line the two reports list (README.md:77, :179 optional, :277, :449, :2127-2128 and the minimum-gate status where the top part of README summarises it; docs/rest-api.md:168-180, :239, :354-365; docs/api-reference.md:23-24; docs/demo-script.md:46 optional; architecture, deploy order, service limits and cost lines that state the service count, the ALB routing or the always-on cost). Line numbers are hints; find the actual lines.

Rules:
1. The top part of README (above "# Course assignment (kept for reference)") is the project's own status; edit it. The course text below that heading stays unchanged except dated correction notes in the existing style, and only if one is needed.
2. State honestly: the third service was added on 2026-11-28 as late fix P10-LATE-01, after Phases 15 and 16; it is defined in Terraform and tested offline, and NOT yet deployed or measured live (no plan against the account, no apply, no live smoke) unless and until a later deploy record exists. Phase 15 and 16 results were measured on the two-service shape and stay as recorded. The graph retriever has no live scaling evidence.
3. D11 and the "Deployment shape" limitation: rewrite to the new state (three ECS services in Terraform: API, graph, embedding worker; vector retrieval and synthesis still in the API service; not yet deployed). Do not claim the minimum gate is met live.
4. Known limit: the graph task shares the runtime task role (all API grants).
5. Do not invent numbers; cite the reports or the Terraform files.

Run the repository's documentation checks if they exist (for example `bash scripts/test/test-doc-citations.sh` and any link check you normally run) and paste the real output. Do not run sbt. No AWS call. Do not commit. End with the standard report contract with every changed line.
