# P10-LATE-01a service-engineer: a service role switch, so graph retrieval runs as its own ECS service

Issued by the orchestrator on 2026-11-28, after Phase 17 and P04-LATE-01, at the human's request ("Add it first": add a third independently deployable ECS service before the final deploy; deadline 2026-11-30). A late fix to Phase 10, on branch `graph-service-late-fix`; it reaches `main` only after review and the human's approval.

## Problem

The README minimum gate asks for "at least three independently deployable runtime services" (README.md, Minimum gate) and Terraform module 10 asks for services for query, graph retrieval, vector retrieval and others "or a justified consolidation that preserves independent scaling where needed". Today there are two ECS services: the API (`org.scholarchain.services.Main`, every route) and the embedding worker. README.md line 277 and D11 record this as an unapproved gap.

Plan (chosen by the orchestrator, accepted by the human): the same `services` image runs as two ECS services. A role switch picks the routes a process serves. The ALB sends `/v1/graph/*` to the graph service; every other path goes to the API service.

## Required change (owner: service-engineer; `modules/services/**` only)

1. A new environment variable `SCHOLARCHAIN_SERVICES_ROLE`, read by `Startup` like `SCHOLARCHAIN_SERVICES_MODE`, with exactly three values:
   - `all` (default when unset or empty): every route, as today. Local mode and every existing test keep this behaviour byte-for-byte.
   - `api`: every route except the two `/v1/graph/...` routes (`graph.node.v1`, `graph.neighbors.v1`).
   - `graph`: only `graph.node.v1`, `graph.neighbors.v1`, plus `/healthz`, `/readyz` and `/metrics`.
   Any other value is a startup refusal with a fixed reason (one `startup_refused` line, exit 2), like an invalid mode. This is these exact names and values: infra-engineer (P10-LATE-01b) sets `api` on the existing service and `graph` on the new one in parallel with you.
2. In every role a route the role does not serve answers exactly as an unknown route does today (the same status and error body; read `Router` to see what that is), so no route table detail leaks.
3. Authentication, scopes, readiness, the probe listener, the error model, metrics and the startup log are unchanged in every role. The `started` log line gains a `role` field.
4. Do not change `modules/core` (the role is a process switch like the mode, not a config-v1 field), the module graph, the build, or any library. If you find that is not possible, stop and return `BLOCKED-ON OWNER` with the reason.
5. Optional, only if small and safe: in role `graph`, skip building anything the graph routes never use (for example model clients). If you do, show it in a test; if you do not, say so in the report. Do not change the deployed refusals.
6. Update the `Startup` scaladoc (the environment list) and the module README where it lists environment variables or the route table. `docs/**` and `README.md` are not yours: list in your report the exact lines that name the route table, the ECS service count or the startup environment, for a documentation-engineer follow-up.

## Acceptance tests (module tests, yours; each must fail before and pass after)

- `Startup.role` (or what you name it): unset, empty, `all`, `api`, `graph` parse; any other value is refused with the fixed reason; `compose` refuses before binding.
- The route table per role: `all` equals today's table exactly; `api` is today's minus the two graph route IDs; `graph` is exactly the two graph routes plus the three operational routes. Assert by route ID, not by count.
- Over a real bound runtime (the existing local harness): with role `graph`, `GET /v1/graph/nodes/{id}` answers as in role `all`, and `POST /v1/query` answers like an unknown route; with role `api` the reverse. `/healthz` and `/readyz` answer in every role.
- The `started` log line carries the role.
- The existing services tests stay green.

Run `sbt "services/test"` and paste the real summary. Do not run `sbt check` (the orchestrator runs it). No AWS call. Do not commit.

## Report

End with the standard report contract: exact files changed, tests added (names and what each asserts), the fail-before evidence (how you showed each new test fails on the unchanged code), and the doc lines for the follow-up.
