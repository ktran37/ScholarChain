# P10-LATE-01a service-engineer report (assembled by the orchestrator, 2026-11-28)

STATUS: DONE
OWNER: service-engineer
WORK ORDER: P10-LATE-01a (`../work-orders/P10-LATE-01a-service-engineer.md`). Add the `SCHOLARCHAIN_SERVICES_ROLE` switch (`all` | `api` | `graph`, default `all`) so one `services` image can run as an API service and a separate graph service. A route the role does not serve answers exactly like an unknown route. The `started` line gains `role`. Only `modules/services/**` is touched; no core, build or library change.

FILES CREATED:
- `modules/services/src/test/scala/org/scholarchain/services/ServiceRoleSpec.scala`
- `modules/services/src/test/scala/org/scholarchain/services/ServiceRoleWireSpec.scala`
- Logs (in target, not source): `modules/services/target/p10-late-01a/fail-before-wire.log`, `fail-before-unit.log`, `services-test.log`

FILES MODIFIED:
- `modules/services/src/main/scala/org/scholarchain/services/api/Routes.scala`: new `enum ServiceRole { case all, api, graph }`; new `Routes.GraphRoutes` = {graph.node.v1, graph.neighbors.v1} and `Routes.OperationalRoutes` = {healthz, readyz, metrics}; new `Routes.forRole(role, s)`, a filtered subset of `Routes.all` in the same order. `Routes.all` itself is unchanged.
- `modules/services/src/main/scala/org/scholarchain/services/Main.scala`: new `Startup.role(env)` and `Startup.RoleRefusal` = "SCHOLARCHAIN_SERVICES_ROLE must be all, api or graph"; new `Startup.startedLine(port, probePort, role)`, which `Main` now logs through, so the line gains `"role"`. `compose` checks in this order: mode, role, config, token, bind, probe, then composition. It passes the role to both the local and the deployed composition. The scaladoc environment list documents the new variable.
- `modules/services/src/main/scala/org/scholarchain/services/ServiceComposition.scala`: new field `RuntimeInputs.role` (default `all`) and `ServiceRuntime.role`; the router is built from `Routes.forRole(in.role, services)`.
- `modules/services/src/main/scala/org/scholarchain/services/deployed/DeployedComposition.scala`: `compose` and `composeWith` take `role` (default `all`) and pass it into `RuntimeInputs`. The deployed refusals and client building are unchanged.

COMMANDS RUN:
- `sbt "services/testOnly org.scholarchain.services.ServiceRoleWireSpec"` on unchanged main code: exit 1 (fail-before, expected).
- `sbt "services/testOnly org.scholarchain.services.ServiceRoleSpec"` on unchanged main code: exit 1 (compile failure, fail-before, expected).
- `sbt "services/test"`, first run: exit 1 (a compile error in the agent's own Routes scaladoc: the text `/v1/graph/*` opened a nested Scala comment; fixed).
- `sbt "services/test"`: exit 0.
- `sbt "services/test"`, final run after a comment-only rewrap in Main.scala: exit 0.
- A read-only `sed -n` of `.claude/hooks/format-scala.sh`: blocked by the guard (see RISKS); not retried.
- `sbt check` was not run, as the work order says.

TEST RESULTS (final `sbt "services/test"`, quoted from the agent):
- "Test run org.scholarchain.services.ServiceRoleWireSpec finished: 0 failed, 0 ignored, 5 total"
- "Test run org.scholarchain.services.ServiceRoleSpec finished: 0 failed, 0 ignored, 5 total"
- "[info] Passed: Total 294, Failed 0, Errors 0, Passed 294"
- "[success] Total time: 94 s (0:01:34.0), completed Nov 28, 2026, 7:44:16 PM"

Tests added:
- ServiceRoleSpec 1, `Startup.role`: unset, empty and `all` parse to `all`; `api` and `graph` parse; `GRAPH`, `Api`, ` api`, `graph `, `query`, `vector`, `all,graph`, `worker` return `Left(RoleRefusal)`; refusal text pinned.
- ServiceRoleSpec 2: `Startup.compose` refuses an unknown role before config, token and bind (local and deployed); an invalid mode is still reported first; nothing logged; the reason carries no value.
- ServiceRoleSpec 3: role `all` route IDs equal today's 11 IDs in order; `forRole(all)` equals `Routes.all`.
- ServiceRoleSpec 4: role `api` is today's list minus the two graph IDs, in order; role `graph` is exactly the two graph IDs plus healthz, readyz, metrics; kept routes keep method, path and scope; a composed runtime's router equals `forRole`.
- ServiceRoleSpec 5: the `started` line keys are exactly event, port, probePort, role, for every role.
- ServiceRoleWireSpec (real bound runtime via `Startup.compose`, local mode, ephemeral port): role all serves node, neighbors and POST /v1/query; role graph serves the graph routes with bodies equal to role all, and POST /v1/query, GET /v1/query, GET /v1/jobs/{id}, GET /v1/explain/{id} answer exactly like `/v1/no-such-route` (404 ROUTE_NOT_FOUND, same body except IDs, same header names, no `Allow`; log `route: unmatched`); role api the reverse; every role answers /healthz (GET, HEAD), /readyz without a token, /metrics 401 without and 200 with a token; a missing or wrong token on a served /v1 route is 401 in roles graph and api.

Fail-before evidence: wire spec on unchanged main code "Failed: Total 5, Failed 2, Errors 0, Passed 3" (test 2 "200 != 404": POST /v1/query served in role graph; test 3 "200 != 404": graph node served in role api; tests 1, 4, 5 assert unchanged behaviour by design). Unit spec on unchanged main code: compilation failed ("value ServiceRole is not a member of org.scholarchain.services.api"; "value role is not a member of object org.scholarchain.services.Startup").

VALIDATION RESULTS: every changed file at or under 100 columns (awk); the PostToolUse scalafmt hook ran on Write/Edit calls, some edits were made with python and sed, `scalafmtCheck` left to the orchestrator's `sbt check`; only `modules/services/**` changed; no AWS call; no commit.

ASSUMPTIONS: role values case-sensitive and not trimmed, like the mode; role checked right after mode; "like an unknown route" means absent from the router (404, and a known path with another method in an unserved role is 404, not 405); role `all` unchanged except the new `role` field in `started`; no module README exists; optional item 5 (skip model clients in role graph) not done, because it would change readiness checks.

RISKS: the guard blocked a read-only `sed -n` of `.claude/hooks/format-scala.sh` (not retried), verbatim as returned by the agent: "PreToolUse:Bash hook error: [\"$CLAUDE_PROJECT_DIR\"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need."; ALB routing must match (P10-LATE-01b); role graph still builds the query workflow, job store and model clients (same memory as role api, no idle cost).

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER (doc follow-up for documentation-engineer): README.md:77 (local env list), :179 (local start command, optional), :277 (deployment shape), :449 (D11), :2127-2128 (graph routes), :3366 (minimum gate); docs/rest-api.md:168-180 (route table), :239 (`started` fields), :354-365 (startup environment table); docs/api-reference.md:23-24; docs/demo-script.md:46 (optional).

BLOCKED-ON EVIDENCE: `sbt check` not run, by work-order instruction.

NEXT GATE: orchestrator `sbt check`, code-reviewer review, human approval before merge to main.

## Round 2 (2026-11-28): scalafmt

The orchestrator's first `sbt check` (19:51) failed in 1 s at `services / Compile / scalafmtCheck` (Main.scala, ServiceComposition.scala) and `services / Test / scalafmtCheck` (ServiceRoleWireSpec.scala). Routed back to service-engineer, formatting only.

STATUS: DONE. COMMANDS RUN: `sbt "services/scalafmt" "services/Test/scalafmt"` (exit 0, "Reformatted 2 Scala sources" Compile, "Reformatted 1 Scala sources" Test); `diff -r` against a pre-format copy showed only three hunks, in comments or whitespace (Main.scala scaladoc lines 30-34, ServiceComposition.scala scaladoc lines 33-34, ServiceRoleWireSpec.scala line 57 alignment); `sbt "services/scalafmtCheck" "services/Test/scalafmtCheck" "services/test"` exit 0. TEST RESULTS: both scalafmtCheck tasks "[success]"; "[info] Passed: Total 294, Failed 0, Errors 0, Passed 294"; "[success] Total time: 95 s (0:01:35.0), completed Nov 28, 2026, 7:53:44 PM". Log: `modules/services/target/p10-late-01a/round2-check-test.log`. Cause recorded by the agent: the PostToolUse scalafmt hook does not run on python or sed edits.

## Round 3 (2026-11-28): code-reviewer condition C1 (finding F1), a role test on the deployed path

STATUS: DONE. FILES CREATED: `modules/services/src/test/scala/org/scholarchain/services/ServiceRoleDeployedSpec.scala`; logs `modules/services/target/p10-late-01a/round3-*.log`. FILES MODIFIED: `Main.scala`: `Startup.compose` gains a defaulted test seam `access: Access = Access.Deployed` (documented in its scaladoc); the deployed branch calls `DeployedComposition.compose(c, access, log, role = r)`. `Main` still calls `Startup.compose(sys.env, LogSink.stderr)`, so production keeps `Access.Deployed`. Reason: `Access.Deployed` refuses to start with a test framework on the classpath, so `Main.scala:201` could not be tested without it. Edit and Write tools only.

Tests (ServiceRoleDeployedSpec, local stubs via `DeployedStubs.World` on 127.0.0.1, no AWS or model call): (1) `DeployedComposition.compose` (Access.Stub) for api, graph and all: `rt.role` equals the role; router IDs equal `Routes.forRole` (graph exactly the two graph routes plus healthz, readyz, metrics; api no graph route, query.v1 present; all equals `Routes.all`); over a bound port with the deployed token, graph serves the node (200) and answers POST /v1/query 404 ROUTE_NOT_FOUND, api the reverse, all both 200, /healthz 200 in every role. (2) `Startup.compose(env, log, Access.Stub)` in deployed mode with `SCHOLARCHAIN_SERVICES_ROLE=api` or `graph`: same assertions, covering the parsing and the `role = r` wiring.

Fail-before (each mutation restored at once, checked by grep): mutation A, `role = role` dropped in `DeployedComposition.composeWith`: "[error] Failed: Total 2, Failed 2, Errors 0, Passed 0" ("values are not the same => Obtained all()" at ServiceRoleDeployedSpec.scala:57). Mutation B, `role = r` dropped in `Startup.compose`: "[error] Failed: Total 2, Failed 1, Errors 0, Passed 1". The `compose` to `composeWith` pass-through cannot be dropped silently: `composeWith`'s `role` has no default (compile error).

COMMANDS RUN: wait loops until sbt was quiet (two early loops matched their own command line and were stopped with `pkill -f` on the loop text; no sbt process was killed); `sbt "services/testOnly org.scholarchain.services.ServiceRoleDeployedSpec"` (exit 0; exit 1 under each mutation); `sbt "services/scalafmtCheck" "services/Test/scalafmtCheck" "services/test"` exit 0.

TEST RESULTS (quoted): both scalafmtCheck "[success]"; "Test run org.scholarchain.services.ServiceRoleDeployedSpec finished: 0 failed, 0 ignored, 2 total"; "[info] Passed: Total 296, Failed 0, Errors 0, Passed 296"; "[success] Total time: 93 s (0:01:33.0), completed Nov 28, 2026, 8:27:37 PM".

RISKS, verbatim guard blocks: "PreToolUse:Write hook error: [...guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh What: service-engineer may not write /private/tmp/claude-501/.../scratchpad/ServiceRoleDeployedSpec.scala (outside its owned territory) Why: One artifact class has exactly one owning agent; service-engineer owns only: ^modules/services/ Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it." (the spec was then written only under `modules/services/`); the Stop hook (verify-tests-ran.sh) fired twice while waiting; the agent did not run `sbt check` or touch the marker. The agent waited until the orchestrator's `sbt check` (finished 20:23:56) was done before editing.
