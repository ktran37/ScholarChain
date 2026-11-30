# ScholarChain REST API (Phase 10)

**Status: DRAFT (P10-WO-04 draft pass, pass 2 after P10-repair-01, pass 3 after P10-repair-02, pass 4 after
P10-repair-03, pass 5 after P10-repair-04, pass 6 after docs review round 1, pass 7 after docs review round
2).** Written by `documentation-engineer` on 2026-11-15, prose only. Docs review round 1 returned REQUEST CHANGES,
with one HIGH, one MEDIUM and three LOW findings ([drev1]); pass 6 fixes those five findings. Docs review round 2
returned APPROVE WITH CONDITIONS with two LOW findings ([drev2]); pass 7 fixes their wording. No
sbt was run for this document: the work order says a separate review was reading the tree at the same time. The
document describes the uncommitted Phase 10 tree after P10-WO-01, P10-WO-02, P10-WO-03 and service-engineer's
repairs 01 to 04, and the human decisions on code review rounds 2, 3 and 4 ([run-status]). It makes **no gate
claim**. Code review round 4 approved with conditions ([rev4]); the human then chose to fix R4-1 and R4-2, and
repair 04 reports both fixed, with tests ([rr04]). Code review round 5, on repair 04 only, is **APPROVE WITH
CONDITIONS** with no HIGH or MEDIUM finding: R4-1, R4-2, R4-5 and the retention comment are closed, and it adds
four LOW findings, R5-1 (a human decision) and R5-2 to R5-4 (record only) ([rev5] verdict and Findings). Sections
6, 7 and 19 describe the repair-04 code. The human decides the Phase 10 gate ([prompt] "Gate"; [assign] P10-WO-05;
[run-status]). Round 5 section 7 is the list of what the human must accept; it is restated at the end of section
18.

- **Sources.** These are the Phase 10 work order ([prompt]), the human decisions D1 to D4, the human decisions on
  review rounds 2 and 3 and the orchestrator notes ([run-status]), the three owner reports ([r01], [r02], [r03]),
  code review rounds 1 to 5 ([rev1], [rev2], [rev3], [rev4], [rev5]), docs review round 1 ([drev1]),
  service-engineer's repair reports ([rr01], [rr02], [rr03], [rr04]), the saved logs under `agent-runs/phase-10/verification/`, and the source files linked in each section. Every
  route, status code, default and bound below was read in the source on 2026-11-15, not only in a report. Where a
  report and the code differ, the code is described and the difference is listed in section 19. Statements marked
  **(code reading)** were checked only by reading the code; no test or log shows them.
- **Gate run of record.** service-engineer's full `sbt check` in repair 04, its first and only full run in that
  repair, ends `SBT_CHECK_EXIT=0` with 0 `[error]` lines and no `BindException` line ([vr04] line 2334). It ran
  3,813 tests: 3,812 passed, 0 failed, 1 skipped; services 118 (section 16). No file under
  `modules/services/src`, `modules/services/local`, `modules/storage-api/src` or `modules/core/src` is newer than
  service-engineer's copy of that log, that copy has the same sha256 as the saved one, and every entry of the saved
  repair-04 `final-sha256.txt` matches the services tree on 2026-11-15 (checks K and U, replayed in pass 5). The
  repair-03 run ([vr03], 3,808 tests), the repair-02 run ([vr02], 3,795 tests) with its two failed runs, and the
  earlier runs are history.
- **Not live.** The tree has no live AWS, no Secrets Manager client, no container smoke test and no load test
  ([r03] BLOCKED-ON EVIDENCE; section 18). (Update, Phase 13b Part B, P13B-B10-DOCS: a real Secrets Manager token
  source and a deployed composition over live AWS and model clients now exist, tested offline only; nothing has been
  called live yet. See section 21.)
- **Phase 13b Part B: deployed mode (P13B-B10-DOCS, 2026-11-18; uncommitted working tree).** service-engineer's
  P13B-B6, -B6-REPAIR-01 and -B6-ER-01 add the deployed composition: the real `SecretsManagerTokenSource`, a
  synchronous query that is handed off with 202 when it is not answered by the synchronous deadline, a deployed job
  deadline derived from the model budget, the replay answers after a hand-off, and deployed `/readyz` checks
  ([p13b6]; [p13b6r1]). Section 21 describes them, with the token rotation procedure (review P13B-R7-06). **Nothing
  has been called live yet:** Part B is tested offline only, against local stubs on 127.0.0.1, at $0; the first
  live calls are Phase 14 ([p13bstatus] "Cost rule for Part B"; [p13b6] RISKS). Local mode is unchanged (section
  21.1). Sections 1 to 20 still describe the Phase 10 and Phase 11 local service. Written by `documentation-engineer`
  under work order P13B-B10-DOCS (prose only, no sbt). No gate claim; the human decides the hand-off contract and the
  rotation procedure at the Part B gate ([p13bv7] MANUAL ACTION REQUIRED).
- **Phase 11 repair 03 (P11-REPAIR-03-DOC).** Code review round 1 of Phase 11 found P11-R1-08 (model failures
  were a cached 200 abstention; model calls were unguarded), P11-R1-09 (`/readyz` 503 while only the optional
  semantic breaker refused) and P11-R1-10 (out-of-range operations values were clamped silently) ([p11rev1]
  Findings). service-engineer's P11-REPAIR-03 changes `modules/services` for all three, uncommitted ([p11rr03]).
  Sections 5, 6, 7, 8, 12, 13 and 17 describe that code where it changed; each such passage names the finding.
  The repair's evidence is `services/test` "Passed: Total 136, Failed 0, Errors 0, Passed 136" and
  `P11Repair03Spec` "0 failed, 0 ignored, 18 total" ([p11vr03] lines 30 and 55), not a full `sbt check` (P11-WO-05;
  [p11rr03] ASSUMPTIONS 6). The "Gate run of record" bullet above, the test counts in section 16 and the expected
  output of section 20 describe the Phase 10 tree and were not updated in this pass (section 20 lists the checks
  that now differ).
- **Phase 11 repairs 13 and 14 (P11-REPAIR-DOCS-4).** rag-engineer's P11-REPAIR-13 (finding P11-R1-12, flagged
  merges) changed rag rule, schema and prompt versions and therefore evidence IDs ([p11rr13] VERSIONS).
  service-engineer's P11-REPAIR-14 then regenerated the three contract files that this changes
  (`query-response-sync.json`, `evidence-response.json`, `explain-response.json`; the other 10 are
  byte-identical), and the fixture loader now labels each item with its record's own `schemaVersion` under rule
  `services-fixture-load/2` ([p11rr14] FILES MODIFIED and GOLDEN-EXAMPLE DIFF). Sections 14, 16, 17 and 20 describe
  that code where it changed. The repair's evidence is `services/test` "Passed: Total 140, Failed 0, Errors 0,
  Passed 140" ([p11vr14] line 54), not a full `sbt check` ([p11rr14] BLOCKED-ON EVIDENCE). The "Gate run of
  record" bullet above still describes the Phase 10 tree.
- **Phase 11 full run (P11-REPAIR-DOCS-5; docs review P11-D1-06, [p11drev1]; updated by P11-REPAIR-DOCS-6).** The
  orchestrator's P11-WO-05, the first full `sbt check` of the Phase 11 tree that passed, ends `SBT_CHECK_EXIT=0` at
  2026-11-16T14:37:28Z ([p11wo05] line 2446; [p11wo05end]); it ran **before code repair round 2** (P11-REPAIR-17 to
  -21). P11-WO-05b, the first full run on the round 2 tree before P11-REPAIR-21, failed on one services test (section
  19, item 33). P11-WO-06, after P11-REPAIR-21, ends `SBT_CHECK_EXIT=0` ([p11wo06] line 2535); it ran **before code
  repair round 3** (P11-REPAIR-22 to -24), which changed code after it, so it is not the run of record for the final
  Phase 11 tree (section 16). **P11-WO-07 is the run of record for Phase 11:** the orchestrator's full `sbt check`
  on the final code tree, after code repair round 3 (2026-11-16T20:57:55Z to 21:15:59Z, [p11wo07start],
  [p11wo07end]), ends `SBT_CHECK_EXIT=0` ([p11wo07] line 2538) after "Recorded passing gate" (line 2537), with
  services "Passed: Total 145, Failed 0" (line 2520) and the adversarial "Passed: Total 1267, Failed 0" (line 2522);
  4,105 tests, 0 failed, over the ten totals at lines 2514 to 2522 and 2530 ([p11run-status] row P11-WO-07). The
  code-diff sha256 (excluding `docs/` and `README.md`) is `776001d6…b6f1` at the start ([p11wo07diff]) and after
  the run ([p11run-status] row P11-WO-07), so no code changed during it. P11-WO-05 and P11-WO-06 predate later
  repairs. The "Gate run of record" bullet above still describes the Phase 10 tree.
- **Phase 11 repairs 21 and 23 (P11-REPAIR-DOCS-6; docs review P11-D2-01, [p11rev3]).** service-engineer's
  P11-REPAIR-21 diagnosed the P11-WO-05b failure as a production race and added one rule for a job's terminal state,
  the "decision in force" ([p11rr21]; `verification/p11-repair-21/`). Its saved report is an orchestrator summary:
  the agent's full final report was not kept ([p11rr21] header). P11-REPAIR-23 then changed comments only, so that
  the `QueryService` comments state that rule exactly ([p11rr23]; [p11diff23]). Sections 6, 7, 8, 13, 16, 18, 19
  and 20 describe the rule in the same words as the code. This pass also re-read every `[qs]`, `[settings]` and
  `[comp]` line reference against the current files; a changed reference keeps its old number in brackets.

## Contents

1. Scope and human decisions
2. Route table
3. Common HTTP behaviour
4. Authentication and authorization
5. Error model
6. Query API
7. Idempotency
8. Jobs API and the job lifecycle
9. Evidence API
10. Explain and audit API
11. Graph exploration
12. Health, readiness and metrics
13. Timeout, retry, circuit-breaker and queue policy
14. Runtime data: fixtures and provenance
15. Dependency graph
16. Tests and mutation runs
17. Contract examples
18. Known limits and deferred items
19. Differences between the reports and the code
20. Read-only checks replayed by `documentation-engineer`
21. Deployed mode (Phase 13b Part B)

## 1. Scope and human decisions

The human made four setup decisions, recorded in [run-status] under "Authorization and human decisions". The
work orders apply them:

| Decision | Choice (human's option label) | Where it shows |
|---|---|---|
| D1 HTTP server | "JDK httpserver (Recommended)" | `com.sun.net.httpserver` in [host]; no new library; `build.sbt` unchanged (check M) |
| D2 Authentication | "Bearer token (Recommended)" | [auth]; core `secrets.apiTokenSecretId` ([configmodel]; [r01]) |
| D3 Asynchronous path | "Queue + new KV tables (Recommended)" | in-process bounded queue [runner]; `QueryJob` and `IdempotencyKey` tables in storage-api ([jobs]; [idem]; [r02]) |
| D4 Runtime data | "Services-local fixtures (Recommended)" | main-scope in-memory ports seeded from bounded fixture copies ([memkv]; [fxload]; [semfx]; [source]) |

Phase 10 was authorized in chat ("start phase 10 follow work order in README", [run-status] "Authorization").

**Human decisions on code review round 2** ([run-status], section "Human decisions, review round 2"; [rev2]
findings 3, 4 and 6). The orchestrator asked three questions in chat. The human picked the recommended option each
time. The labels below are the human's selected option labels, verbatim; the effect column paraphrases the
recorded answer:

| Review round 2 finding | Human answer (option label) | Effect in this document |
|---|---|---|
| 3: graph timeout and retry policy (repair 01 used 3 attempts × 1,480 ms) | "No retry on timeout (Recommended)" | one graph call of about 4.5 s; a timeout is not retried and counts once against the breaker; only fast transient failures are retried (section 13). Replaces the 1,480 ms per-attempt policy of repair 01 |
| 4: replay semantics | "Say 'new key' up front (Recommended)" | replays stay as in repair 01; the first failure of a keyed request also says that a retry needs a new Idempotency-Key (sections 6 and 7). This replaces the orchestrator default of repair 01 |
| 6: expired idempotency keys are purged by the TTL sweep within about 60 s | "Accept the sweep (Recommended)" | 409 `IDEMPOTENCY_KEY_EXPIRED` applies only until the item is purged, then the key is free (section 7). This resolves the earlier open item (storage-engineer Assumption 3) for the in-memory store |

service-engineer applied all three in repair 02 ([rr02] WORK ORDER and per-finding table). For decision 4 it
applied the wording more narrowly than the literal decision text ([rr02] Assumption 1). Code review round 3 asked
the human to ratify or reject that narrower wording ([rev3] condition C1, finding R3-3).

**Human decisions on code review round 3** ([run-status], section "Human decisions, review round 3"; [rev3]). The
orchestrator asked two questions in chat. The human picked the recommended option each time. The labels below are
the human's selected option labels, verbatim; the effect column paraphrases the recorded answer:

| Question | Human answer (option label) | Effect in this document |
|---|---|---|
| R3-3: wording of the finding-4 "pending" cases (repair 02 told the client that a same-key retry returns the recorded outcome) | "Split by case (Recommended)" | the synchronous-timeout pending case now says that a retry needs a new Idempotency-Key, because its outcome is almost always TIMED_OUT; the reconcile-pending case keeps "a same-key retry returns the recorded outcome", which may be the answer (sections 6 and 7). Since Phase 11 repair 21 the timeout outcome is fixed by rule: TIMED_OUT, or shutdown's FAILED `NOT_READY` when that was in force first, unless a write already sent to the store lands first (section 8) |
| Round 3 LOW findings: fix before the gate or carry them | "Fix now, then re-review (Recommended)" | repair 03 by service-engineer, a round-4 re-review, and this final docs pass |

The orchestrator routed repair 03 with R3-3 as decided and the LOW findings R3-1, R3-4, R3-5, R3-6, the code part
of R3-2, R3-8 and the R3-9 reruns. It kept R3-7 and the deployment part of R3-2 for the human at the gate
([run-status], repair 03 routing entry). service-engineer reports all of them done ([rr03] per-finding table); this
document describes them in sections 3 to 16, checked against the code.

**Human decision on code review round 4** ([run-status], section "Human decision, review round 4"; [rev4] R4-1,
R4-2). The orchestrator asked one question in chat; the human picked the recommended option. The label is verbatim:

| Question | Human answer (option label) | Effect in this document |
|---|---|---|
| R4-1 (watchdog-wins sync timeout says "same key") and R4-2 (failed job read after a sync timeout says "same key"): fix before the gate? | "Fix both now (Recommended)" | repair 04 by service-engineer: both timeout-related cases are to say "new key", each with a test; full `sbt check`; a short round-5 re-review. The failed-job-read case outside a sync timeout keeps the same-key wording. Repair 04 reports both done ([rr04] per-finding table); sections 6 and 7 describe the repair-04 code, and section 19 closes items 26 and 27. Code review round 5 closes both ([rev5] section 1) |

## 2. Route table

Source: `Routes.all` in [routes]. `UnitSpec` "route table: path-versioned API routes, each with its scope; probes
open" asserts this exact table ([unitspec] lines 181 to 207). There are **11 routes**. Every `/v1` route needs a
bearer token. Only `/healthz` and `/readyz` are open.

| Method | Path | Route ID | Scope | Application call | Contract example |
|---|---|---|---|---|---|
| POST | `/v1/query` | `query.v1` | `query:write` | `QueryService.submit` | request: `query-request.json`, `query-request-async.json`; response: `query-response-sync.json` (200), `query-response-async.json` (202) |
| GET | `/v1/jobs/{jobId}` | `jobs.get.v1` | `results:read` | `JobsService.get` | `job-response.json` |
| GET | `/v1/jobs/{jobId}/result` | `jobs.result.v1` | `results:read` | `JobsService.result` | none |
| GET | `/v1/queries/{queryId}/evidence` | `queries.evidence.v1` | `results:read` | `EvidenceService.ofQuery` | none |
| GET | `/v1/evidence/{evidenceId}` | `evidence.get.v1` | `results:read` | `EvidenceService.item` | `evidence-response.json` |
| GET | `/v1/graph/nodes/{nodeId}` | `graph.node.v1` | `graph:read` | `GraphExplorer.node` | `node-response.json` |
| GET | `/v1/graph/nodes/{nodeId}/neighbors` | `graph.neighbors.v1` | `graph:read` | `GraphExplorer.neighbors` | `neighbors-response.json` |
| GET | `/v1/explain/{queryId}` | `explain.v1` | `audit:read` | `ExplainService.explain` | `explain-response.json` |
| GET | `/healthz` | `healthz` | open | constant body | `health-response.json` |
| GET | `/readyz` | `readyz` | open | `Operations.readiness` | `readiness-response.json` |
| GET | `/metrics` | `metrics` | `metrics:read` | `Operations.prometheus` | none |

`GET /v1/queries/{queryId}/evidence` is not in the course route list ([prompt] "Required services"). The service
adds it so that a client can fetch the evidence bundle of a finished query ([r03] item 1).

**Service role (late fix P10-LATE-01a, 2026-11-28, after this document's passes).** `SCHOLARCHAIN_SERVICES_ROLE`
picks which routes one process serves, so one image can run as an API service and a graph service ([routes]
`ServiceRole`, `Routes.forRole`; [p10late01a]). `all` (unset or empty) serves the table above, unchanged
(`forRole(all)` equals `Routes.all`). `api` serves the table minus the two `/v1/graph/nodes` routes. `graph` serves
`graph.node.v1`, `graph.neighbors.v1`, `healthz`, `readyz` and `metrics` only. A route the role does not serve is
removed from the router, so it answers exactly like an unknown route: 404 `ROUTE_NOT_FOUND`, no `Allow` header,
log `route: unmatched`, before any token check; a known path with another method is 404 too in a role that does
not serve it, not 405 (`ServiceRoleSpec`, `ServiceRoleWireSpec`, local mode; [p10late01a]). Deployed, Terraform runs the API task with
`api` and a second ECS service, `graph`, with `graph`; an ALB listener rule (priority 10) forwards `/v1/graph/*` to
the graph target group and every other path stays on the API ([tf-runtime]; [p10late01b]). That deployment shape
is defined in Terraform and tested offline; it was deployed once, in the Phase 17 redeploy of 2026-11-29, where the
graph role answered `graph.node.v1` through the ALB rule (smoke step 4b,
[response](agent-runs/phase-17/verification/p17-redeploy/live/smoke/course-20261129T102850Z/graph-node.body)); the
`api` role's 404 for the graph routes cannot be reached from outside and was not shown live. The deployed composition path is covered
by `ServiceRoleDeployedSpec` ([roledeployedspec]): it composes through `DeployedComposition.compose` with
`Access.Stub` for `api`, `graph` and `all`, and through `Startup.compose` in deployed mode, with local stubs and no
AWS call. It was added in round 3 and closed code review condition C1 ([p10late01a] "Round 3"; [p10late01rev]
"Round 2 re-review").

**`HEAD` of the probes (repair 03, review round 3 R3-1).** The table has 11 `GET` and `POST` routes and no `HEAD`
route. Since repair 03 the router also answers `HEAD /healthz` and `HEAD /readyz` with the `GET` handler, because
the composition passes `Routes.HeadAsGet` = `{healthz, readyz}` to it ([routes] `HeadAsGet`; [router] `answers`;
[comp] `new Router(...)`). Section 3 has the details. Every other route still answers `HEAD` with 405.

Routes are thin. Each route parses the request, validates it, calls one application method and maps the result
to a status ([routes] class comment). `UnitSpec` "routes do not embed retrieval" scans the `api` and `http`
source directories. It fails if any file names `org.scholarchain.rag`, `CollaborationWorkflow`, `GraphTemplates`,
`BoundedGraph`, `ParameterizedQuery`, `KeyValueStore`, `GraphQuery`, `VectorIndex`, the `ports` package or the
`resilience` package. It also requires that `QueryService.scala` is the only `app` file that calls `.answer(`
([unitspec] lines 209 to 262).

**Import rule for storage-api (repair 01).** The same test limits storage-api in `api/` and `http/` to three
record types: `GraphValue`, `JobState` and `QueryJobRecord`. These are data types, not ports, and [views] imports
exactly these. Any other imported symbol fails the test. So does a wildcard import, or any mention of
`org.scholarchain.storage` outside an allowed import (a fully qualified use, for example). The test title now says
this: "routes do not embed retrieval: the route and HTTP layers import no rag, port, resilience or storage-api port
code; storage-api use is limited to three record types". Repair mutation R-M22 added a storage-api table import to
`api/Views.scala`, and the test caught it ([mutr01]). This resolves draft item 5 in section 19.

## 3. Common HTTP behaviour

Sources: [host], [router], [paths], [httptypes].

- **Versioning.** The API is versioned by path: every API route starts with `/v1`.
- **Front pool and work pool (repair 01 finding 5; repair 02 review round 2 finding 1).** The JDK server's
  executor is the front pool: `frontThreads`, 64 by default (2 before repair 02, then `probeThreads`), with a queue
  of 1,024 tasks; idle front threads end after 60 s ([host] `bounded`). service-engineer read the JDK 17.0.20
  sources for this repair: the JDK reads each request's line and headers on the executor thread with blocking reads.
  A client that stalls inside its headers therefore holds one front thread until `maxReqTime` (30 s) ([rr02] "JDK
  httpserver behaviour"; [host] class comment). Since repair 02, a front thread answers only a **bodyless `GET` or
  `HEAD` of `/healthz` or `/readyz`** (no `Transfer-Encoding`, and `Content-Length` absent or 0). It never reads a
  body. Every other request, a `POST /healthz` included, goes to the work pool (`httpThreads` 16 workers,
  `httpQueue` 64 waiting), which reads bodies and runs routes ([host] `frontProbe`, `dispatch`). When the work pool
  is full, the request gets 503 `SERVER_BUSY` with `Retry-After: 1` at once. It has the normal error body, and the
  access log shows route `unmatched`, because the request was not routed. No request runs on the dispatcher thread
  (no caller-runs) ([host] `busy`; `CapacitySpec` "finding 5: with every HTTP worker busy and the queue full, probes
  answer at once and API requests get 503 SERVER_BUSY"). `HardeningSpec` "finding 1: 16 stalled connections
  (partial headers) and 6 dribbled bodies do not block /healthz or /readyz" asserts that both probes answer 200 in
  under 1.5 s while 16 front threads and 6 work threads are held (repair mutations R2-M01 and R2-M02, section 16).
- **Queue wait bound (repair 02, review round 2 LOW 7).** The host notes when it hands an exchange to the work
  pool. When a worker takes an exchange that waited longer than `httpQueueWaitMs` (10,000 ms), the worker answers
  it with 503 `SERVER_BUSY`, `Retry-After: 1`, and its trace ID instead of running it ([host] `fromQueue`;
  `HardeningSpec` "LOW 7: a request queued longer than httpQueueWaitMs gets 503 SERVER_BUSY with its trace ID";
  R2-M04). A settings check keeps two queue waits within the JDK's `maxReqTime`, and the queue wait plus the longest
  request deadline below `maxRspTime` (section 13). **(code reading)** The check runs when a worker takes the
  exchange; it does not free a worker earlier.
- **Optional probe listener (repair 02; repair 03).** With `SCHOLARCHAIN_SERVICES_PROBE_PORT` set (0..65535; no
  default), the service opens a second listener with its own executor: 4 threads, a queue of 1,024 and a backlog of
  16. It serves only bodyless `GET` and `HEAD` probes of `/healthz` and `/readyz`. Any other bodyless request gets
  404 `ROUTE_NOT_FOUND`, "the probe listener serves /healthz and /readyz", with a trace ID. A request with a body is
  closed without being read or answered ([host] `probeOnly`; `HardeningSpec` "finding 1: the probe listener
  answers while every front thread of the main port is stalled; it serves nothing else" and "finding 1: startup
  reads an optional probe port"; R2-M03). `Main` logs the bound probe port in its `started` line (`"probePort"`,
  null when unset). Since P10-LATE-01a (2026-11-28) the `started` line also carries `"role"`; its keys are exactly
  `event`, `port`, `probePort` and `role` ([main] `Startup.startedLine`; `ServiceRoleSpec` test 5; [p10late01a]). Repair 03 (review round 3 R3-2, code part) added three things ([main] `Startup.probeListener`,
  `Startup.serve`; [host] `BindRefused`; [comp] `bind`):
  - **Probe bind host.** `SCHOLARCHAIN_SERVICES_PROBE_HOST` (optional) is the probe listener's bind address. Unset
    or empty, the listener binds the main host. It is read only together with a probe port: set without
    `SCHOLARCHAIN_SERVICES_PROBE_PORT`, it is **silently ignored** (no listener, no refusal, no log line) ([main]
    `Startup.probeListener` and its class comment; [rev4] R4-4).
  - **Equal ports refused.** A probe port equal to the main port, other than 0 (an ephemeral port), refuses
    startup: "SCHOLARCHAIN_SERVICES_PROBE_PORT must differ from SCHOLARCHAIN_SERVICES_PORT". The check compares
    ports only, so equal ports are refused **even when the two hosts differ** and both binds would succeed ([main]
    `Startup.probeListener`; [rev4] R4-4).
  - **Bind failure refused.** The probe listener is bound first, then the main port. A listener that cannot be
    bound (address in use, unknown host) refuses startup with a fixed reason, "the probe listener could not be
    bound" or "the main listener could not be bound": one `startup_refused` line, exit 2, no stack trace. No
    listener is left bound. When the main bind fails after the probe listener was bound, the host starts and stops
    the probe listener so that its port is released, because the JDK closes a bound but never started listener's
    socket only when its selector runs ([host] class comment; [rr03] R3-2 row). Before repair 03 a bind failure
    threw out of `start` with a stack trace, after the main port was bound ([rev3] R3-2).

  `ReviewRound3Spec` "R3-2: startup refuses a probe port equal to the main port and reads an optional probe host",
  "R3-2: a probe bind failure is a typed refusal that leaves the main port unbound; the probe listener binds its own
  host" and "R3-2: a main-port bind failure after the probe listener was bound is a typed refusal that releases the
  probe port" (R3-M30 to R3-M32). The probe host itself has no mutation, because a test can bind only loopback
  addresses ([rr03] "No M33").

  **Residual risk (review round 3 R3-2; the deployment part is for the human).** Isolation on the main port is a
  higher threshold, not isolation: 64 connections that each send one header byte and repeat every 30 s still delay
  every probe on the main port up to `maxReqTime`. The time an exchange spends in the front queue is not counted in
  `httpQueueWaitMs`, so a `POST` can still be closed without a response. A rejected or timed-out request with a
  body drains up to 64 KiB on the closing thread. The probe listener's 4 threads can be stalled by anyone who can
  reach its port ([rev3] R3-2). Behind a load balancer that buffers complete headers, the partial-header vector is
  probably unreachable; the review did not verify this ([rev3] R3-2). The review's condition C2 asks the human to
  accept R3-2 as residual risk for this local-only phase, with a deployment precondition: before any deployment,
  `infra-engineer` puts the health check on the probe port or behind a header-buffering proxy ([rev3] C2).
  service-engineer names the deployment items for infra-engineer: `SCHOLARCHAIN_SERVICES_PROBE_PORT` and
  `SCHOLARCHAIN_SERVICES_PROBE_HOST` in the task definition, the target-group health check on the probe port, and
  that port kept off the client security group ([rr03] BLOCKED-ON OWNER). Section 18 lists it for the gate.
- **Front queue.** **(code reading)** The front pool and the probe listener each queue up to 1,024 tasks. When a
  queue is full, the JDK closes the connection without an answer ([host] comment on `front`).
- **`HEAD` probes (repair 03, review round 3 R3-1).** `HEAD /healthz` and `HEAD /readyz` are answered by the
  probe's `GET` handler, with the same status and headers and no body: a bodyless `HEAD` on a front thread or on
  the probe listener, and on the main port a `HEAD` that announces a body, which goes to the work pool like any
  request with a body ([router] `answers`; [host] `respond`, which sends no body for `HEAD`). **Not every path
  answers:** on the probe listener a `HEAD` that announces a body is closed without a response, like any
  probe-listener request with a body ([host] `probeOnly`; [rev4] R4-5). Since repair 04 the [host] class comment
  says so too: "On the probe listener a `HEAD` that announces a body is closed without a response" ([rr04] R4-5
  row; section 19, item 28, closed). A `HEAD /readyz` after shutdown is 503,
  as `GET` is. A wrong method on a probe path is 405 with `Allow: GET, HEAD`, for example `POST /healthz`. `HEAD`
  of any other route, for example `/metrics` or `/v1/query`, is still 405 ([router] `dispatch`). `ReviewRound3Spec`
  "R3-1: HEAD /healthz and /readyz are answered like GET without a body, on the main port (front and work pool)
  and the probe listener" (R3-M28, R3-M29). Before repair 03 every `HEAD` was 405 with `Allow: GET`, although
  comments said `HEAD` probes were answered ([rev3] R3-1; section 19, item 19).
- **Dispatch order.** The checks run in this order:
  1. The host checks the URI and the body size: 400 `INVALID_PARAMETER` for a malformed URI, 413
     `PAYLOAD_TOO_LARGE` for a body over `maxBodyBytes`.
  2. The router matches the path: 404 `ROUTE_NOT_FOUND`.
  3. The router checks the method: 405 `METHOD_NOT_ALLOWED`, with an `Allow` header.
  4. The router authenticates: 401 `UNAUTHENTICATED`, or 503 `AUTH_UNAVAILABLE` when no token source is loaded.
  5. The router checks the scope: 403 `FORBIDDEN`.
  6. The handler checks readiness for `/v1` routes: 503 `NOT_READY` until the runtime data is loaded.
  7. The handler validates the request.
- **Paths.** A path is split on `/` before it is percent-decoded. An encoded slash therefore stays inside one ID
  (`orcid%3A0000-0001-5024-6613`; `UnitSpec` "path decoding is strict ..."). Decoding is strict UTF-8, and a
  malformed `%` escape is a 400. A trailing slash does not create a different route.
- **Query parameters.** Every `/v1` route except `/neighbors` refuses query parameters with 400 `INVALID_PARAMETER`
  ([routes] `noQuery`). The probes and `/metrics` ignore them (corrected 2026-11-24, P17-WO-03c; code reading).
- **Request and trace IDs.** The host keeps a client `X-Request-Id` when it is 1 to 128 characters of
  `[A-Za-z0-9._:-]`. Otherwise it generates `req-<32 hex>`. The trace ID comes from a valid W3C `traceparent`
  (its 32-hex trace ID, all-zero refused), else from a valid `X-Trace-Id` of the form `trace-<32 hex>`, else it is
  generated. It always has the form `trace-<32 hex>` ([httptypes] `Ids`; `UnitSpec` "request and trace IDs";
  `QueryApiSpec` "a client request ID and a W3C traceparent are carried into the response").
- **Response headers.** Every response carries `X-Request-Id`, `X-Trace-Id`, `Cache-Control: no-store` and
  `X-Content-Type-Options: nosniff`. JSON bodies are `application/json; charset=utf-8` ([host] `serve`).
- **Request body.** `POST /v1/query` needs `Content-Type: application/json` (parameters allowed after `;`), else
  415. Its body is at most `maxBodyBytes`, 64 KiB by default ([settings]).
- **Unexpected exceptions.** The host answers 500 `INTERNAL_ERROR` with a fixed message. It never writes
  exception text or a stack trace to a response ([host] class comment).
- **Access log.** The log has one JSON line per request: `event`, `method`, `route` (route ID, or `unmatched`),
  `status`, `latencyMs`, `requestId`, `traceId`, `principal` (the caller's name or null) and `error` (the error
  code or null) ([comp] `start`). The log line never holds a header value, a token, a body or a query string
  ([ops] `LogSink` comment; `AuthSpec` "no token, digest or Authorization header in responses or logs").

## 4. Authentication and authorization

Source: [auth]; startup in [main] (`Startup`).

**Scheme.** The client sends `Authorization: Bearer <token>`, in exactly one header. The scheme name is
case-insensitive. A token must be an RFC 6750 `b64token` of at most 4,096 characters. The authenticator hashes
the presented token with SHA-256. It compares the digest with **every** configured credential digest by
`MessageDigest.isEqual` and does not stop at the first match. It stores only digests, and `Credential.toString`
shows `<redacted>`. A missing token, a malformed header, two `Authorization` headers and a wrong token all get the
same 401 message, "a valid bearer token is required", with `WWW-Authenticate: Bearer realm="scholarchain"` (plus
`error="invalid_token"` for a malformed, repeated or wrong token). The token is never echoed or logged (`AuthSpec`
"unauthorized request ...", "constant-time comparison ...", "no token, digest or Authorization header in responses
or logs"; mutation M01, section 16).

**Scopes.** These are the values of `enum Scope` in [auth]:

| Scope | Routes |
|---|---|
| `query:write` | `POST /v1/query` |
| `results:read` | `GET /v1/jobs/{jobId}`, `/v1/jobs/{jobId}/result`, `/v1/queries/{queryId}/evidence`, `/v1/evidence/{evidenceId}` |
| `graph:read` | `GET /v1/graph/nodes/{nodeId}`, `/neighbors` |
| `audit:read` | `GET /v1/explain/{queryId}` |
| `metrics:read` | `GET /metrics` |

A valid token without the route's scope gets 403 `FORBIDDEN` ("the caller lacks the scope ..."). Jobs, query
evidence bundles, explain records and, since repair 01, single evidence items are owned by their caller. When
another caller asks for them, the answer is 404 (`JOB_NOT_FOUND`, `QUERY_NOT_FOUND` or `EVIDENCE_NOT_FOUND`),
never 403, so an ID tells a stranger nothing ([reads] `JobsService`, `EvidenceService.item`; `AuthSpec`
"authorization: a token without the route's scope is 403; another caller's job is 404"; `LifecycleSpec` "finding
9: GET /v1/evidence/{id} is scoped to the caller (bundle -> query -> job -> principal)"; section 9). The graph
routes are not scoped to a caller. The graph data is not per caller, and the review accepted that ([rev1] finding
10: "graph data not caller-scoped").

**Startup modes** ([main] `Startup`). The environment variable `SCHOLARCHAIN_SERVICES_MODE` is `local` or
`deployed`. It defaults to `deployed`, which fails closed (`AuthSpec` "deployed mode ...": "the default mode fails
closed"). Any other value is refused.

| | `local` | `deployed` |
|---|---|---|
| Configuration | classpath `services-local.conf` ([localconf]) with the `SCHOLARCHAIN_*` environment overlay; the three model IDs are filled with the in-process model IDs | `SCHOLARCHAIN_*` environment variables only (core `ConfigLoader.fromEnvironment`) |
| Token source | `LocalFileTokenSource`: the file named by `SCHOLARCHAIN_API_TOKEN_FILE`; without it, startup is refused | `SecretsManagerTokenSource` from `secrets.apiTokenSecretId`; without it, startup is refused: "refusing to start the authenticated /v1 routes: secrets.apiTokenSecretId is not configured" |
| Default bind | `127.0.0.1` | `0.0.0.0` |
| Port | `SCHOLARCHAIN_SERVICES_PORT`, default 8080 (0..65535); host `SCHOLARCHAIN_SERVICES_HOST` | same |
| Probe port (repair 02; repair 03) | `SCHOLARCHAIN_SERVICES_PROBE_PORT`, optional, 0..65535, no default; another value refuses startup, and so does a value equal to the main port other than 0 (section 3) | same |
| Probe bind host (repair 03) | `SCHOLARCHAIN_SERVICES_PROBE_HOST`, optional; default the main host; read only with a probe port | same |
| Service role (P10-LATE-01a, 2026-11-28) | `SCHOLARCHAIN_SERVICES_ROLE`: `all` (default, also when empty), `api` or `graph`, case-sensitive and not trimmed; any other value refuses startup with "SCHOLARCHAIN_SERVICES_ROLE must be all, api or graph" (section 2) | same; Terraform sets `api` on the API task and `graph` on the graph task |

On a refused startup, `Main` logs `{"event":"startup_refused","reason":...}` and exits with status 2 ([main]
`Main.main`, `refuse`). Since P10-LATE-01a, `Startup.compose` checks the mode first, then the role, then
configuration, token, bind and probe; an unknown role is refused before configuration, token and bind, and the
reason carries no value ([main] `Startup.role`, `Startup.RoleRefusal`; [p10late01a]). Since repair 03 this also covers a listener that cannot be bound ("the probe listener could
not be bound", "the main listener could not be bound") and equal probe and main ports (section 3). **No run of
`Main` is recorded** in Phase 10. Every test composes the service through `ServiceComposition` or `Startup`
directly (section 18).

**Local placeholder flow.** The approved placeholder is [example-token] (human decision D2; [run-status]
orchestrator note "Decision 2 placeholder"). It holds comment lines and one line,
`REPLACE_WITH_A_LOCAL_RANDOM_TOKEN`, and no token (check I). Its own comments give the steps:

1. Copy the file to a path outside the repository.
2. Replace the placeholder line with a locally generated random token of at least 32 characters of
   `A-Za-z0-9._~+/-`.
3. Start the services with `SCHOLARCHAIN_SERVICES_MODE=local` and `SCHOLARCHAIN_API_TOKEN_FILE=<path of the copy>`.

The file source ignores blank lines and lines starting with `#`. It needs exactly one token line and a file of at
most 8 KiB. It refuses a line that starts with `REPLACE_WITH`, so a copy that was not edited never authenticates.
It refuses a token shorter than 32 characters. The local caller is `local-developer` with every scope ([auth]
`LocalFileTokenSource`; `AuthSpec` "the approved local placeholder never authenticates; a local token file
does"). This procedure was **not replayed** for this document, because starting the service needs sbt or a built
jar (section 18; BLOCKED-ON EVIDENCE in the report).

**Deployed Secrets Manager reference: a stub.** (Note, 2026-11-24, P17-WO-03c: this passage, through "BLOCKED-ON OWNER" below, describes Phase 10. The stub was replaced by a real source in Phase 13b Part B, section 21.6, and the deployed service authenticated with it on 2026-11-22: [`smoke-after-a4`](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T002614Z/).) The reference is core's `SecretsConfig.apiTokenSecretId:
Option[String] = None`. Its config key is `secrets.apiTokenSecretId` and its environment variable is
`SCHOLARCHAIN_SECRETS_API_TOKEN_SECRET_ID` ([configmodel] lines 272 to 294; [r01] "Contract"). It holds a
Secrets Manager secret name or ARN, never a value. The validator accepts a name `^[A-Za-z0-9/_+=.@-]{1,512}$` or
an ARN of the Secrets Manager form, and never echoes a rejected value ([r01]; `ApiTokenReferenceSpec`, 19 tests).
`SecretsManagerTokenSource.load()` always returns "the Secrets Manager token source is not implemented in this
build" ([auth]). With the reference set, the deployed service therefore starts, but:

- every authenticated route (all of `/v1` and `/metrics`) answers 503 `AUTH_UNAVAILABLE` with `Retry-After: 30`;
- `/readyz` is 503 with check `token-source` false;
- `/healthz` is 200.

`AuthSpec` "deployed mode ..." shows this. No other token is used as a fallback. Reading the secret needs an AWS
SDK client, which is a new library: it needs a human approval record, then `dependency-updater` and
`build-engineer` ([r03] BLOCKED-ON OWNER).

## 5. Error model

Source: `enum ErrorCode` and `ApiResponse.error` in [httptypes]. Every error body has exactly these five fields:

```json
{"error": "<CODE>", "message": "<fixed text>", "traceId": "trace-<32 hex>", "requestId": "<id>", "retryable": <bool>}
```

The message is fixed text written in the code. It is never exception text, a header value or a secret. Every
error carries `traceId` and `requestId`. `TestKit.assertErrorShape` checks this shape in the specs. The four
`error-response-*.json` contract files pin it (section 17). P10-WO-03 mutation M11, which drops the trace ID, failed 7 of 11
`QueryApiSpec` tests ([mut03]). `UnitSpec` "every error code has a README error-model status and the error body
has the README shape" checks that every code maps to one of 400, 401, 403, 404, 405, 409, 413, 415, 422, 429, 500,
502, 503 or 504.

| Status | Code | Retryable | `Retry-After` (s) | Raised when |
|---|---|---|---|---|
| 200 | (none) | | | answer or read; an abstention is also a 200 answer ([r03] Assumption 3), except a model failure, which since Phase 11 repair 03 is a FAILED job with a typed model error (below; P11-R1-08) |
| 202 | (none) | | | asynchronous query accepted; `Location: /v1/jobs/{jobId}` |
| 400 | `MALFORMED_JSON` | no | | body not UTF-8 JSON, or its top level not an object |
| 400 | `INVALID_FIELD` | no | | a body field is unknown, null where not allowed, of the wrong type or out of bounds (message names the JSON path) |
| 400 | `INVALID_PARAMETER` | no | | malformed URI, query parameter on a route that takes none, bad neighbour parameter |
| 400 | `INVALID_ID` | no | | malformed job, query, evidence or node ID |
| 400 | `INVALID_IDEMPOTENCY_KEY` | no | | more than one `Idempotency-Key`, or a key outside 1 to 255 of `[A-Za-z0-9._~:+/=-]` |
| 400 | `INVALID_CURSOR` | no | | cursor not valid for this exact neighbour query |
| 401 | `UNAUTHENTICATED` | no | | missing, malformed, repeated or wrong bearer token; `WWW-Authenticate` |
| 403 | `FORBIDDEN` | no | | token lacks the route's scope |
| 404 | `ROUTE_NOT_FOUND` | no | | no route has this path |
| 404 | `QUERY_NOT_FOUND`, `JOB_NOT_FOUND`, `EVIDENCE_NOT_FOUND`, `NODE_NOT_FOUND` | no | | the item is absent, expired, or owned by another caller (jobs and queries) |
| 405 | `METHOD_NOT_ALLOWED` | no | | path exists with another method; `Allow` |
| 409 | `IDEMPOTENCY_CONFLICT` | no | | key reused with a different request (section 7) |
| 409 | `IDEMPOTENCY_KEY_EXPIRED` | no | | key expired but its record not yet purged (section 7) |
| 409 | `REQUEST_IN_PROGRESS` | yes | 1 | replayed synchronous request still running, or key contended for 3 rounds |
| 409 | `JOB_NOT_FINISHED` | yes | 1 | result, bundle or audit asked for before the job ends |
| 409 | `JOB_CANCELLED` | no | | the job was withdrawn (section 8) |
| 413 | `PAYLOAD_TOO_LARGE` | no | | body over `maxBodyBytes` |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | no | | `POST /v1/query` without `application/json` |
| 422 | `UNSUPPORTED_CONSTRAINT` | no | | venue constraint; year range that overlaps no configured window |
| 422 | `UNSUPPORTED_RETRIEVAL_PLAN` | no | | `maxPathDepth` > 6, `vectorLimit` > 10,000, `graphLimit` > 10,000 |
| 422 | `UNSUPPORTED_NODE_TYPE` | no | | institution, topic, venue, mention, chunk or snapshot node; neighbours of a non-researcher |
| 422 | `UNSUPPORTED_EDGE_TYPE` | no | | `AUTHORED`, `HAS_TOPIC` or `PUBLISHED_IN` asked for |
| 429 | `QUEUE_FULL` | yes | 2 | workers and queue full; or, for a synchronous query, `maxSyncWaits` synchronous waits already held (repair 01); nothing written |
| 500 | `INTERNAL_ERROR` | no | | unexpected failure, a stored record that fails its own check, or a job ID already taken by another request |
| 502 | `DOWNSTREAM_FAILURE` | yes | 2 | a port failed |
| 503 | `NOT_READY` | yes | 5 | runtime data not loaded, or the service is shutting down (`/v1` routes) |
| 503 | `AUTH_UNAVAILABLE` | yes | 30 | token source not available |
| 503 | `DOWNSTREAM_UNAVAILABLE` | yes | 5 | a breaker is refusing calls; since repair 02 also 5 from a stored job error (was 2). The model breaker added in Phase 11 repair 03 gives `MODEL_TRANSIENT_FAILURE` instead (below) |
| 503 | `SERVER_BUSY` | yes | 1 | the HTTP work pool is full, or an exchange waited over 10 s for a worker (repair 02) (section 3); the bounded downstream pool refused a port call (repair 02: a store refusal, a stored job error, or "the service was too busy to reach the graph"; repair 03: also a workflow whose graph call was refused, section 6) or the graph exploration itself (section 11) |
| 503 | `CAPACITY_EXCEEDED` | yes | 30 | the in-memory store is full (section 13); since repair 02 also 30 from a stored job error (was 2) |
| 504 | `WORKFLOW_TIMEOUT` | yes | 2 | synchronous deadline passed, or a job timed out |
| 504 | `DOWNSTREAM_TIMEOUT` | yes | 2 | a port call or the graph exploration passed its timeout |
| 502 | `MODEL_FAILURE` | no | | Phase 11 repair 03 (P11-R1-08): the language model gave no usable output and a retry does not help until the model or its configuration changes: rag's `ModelFailure` codes `MODEL_MISSING`, `MODEL_NOT_CONFIGURED`, `MODEL_ID_MISMATCH`, `MODEL_UNAVAILABLE`, `MODEL_REFUSED`, `MODEL_INVALID_OUTPUT` (below) |
| 503 | `MODEL_TRANSIENT_FAILURE` | yes | 5 | Phase 11 repair 03 (P11-R1-08): rag's `MODEL_TRANSIENT` after rag's attempts (throttling, a timeout or a 5xx), or the model breaker refused the call (below) |
| 504 | `MODEL_TIMEOUT` | yes | 2 | Phase 11 repair 03 (P11-R1-08): the services model guard timed a model call out, at `modelTimeoutMs` or at the request deadline (section 13) |

**Model failures (Phase 11 repair 03, P11-R1-08).** Before the repair, any model failure gave HTTP 200 "ABSTAINED:
planner: model failure ...", a SUCCEEDED job and no retry hint ([p11rr03] P11-R1-08 (a); [p11rev1] P11-R1-08).
Now, when rag's outcome carries a typed `RagOutcome.modelFailure`, the job is FAILED with a typed error, never an
answer ([qs] `classify`, lines 882 to 883 [was 779 to 780]). The error is chosen in this order from the model
guard's own monitor, then from rag's code ([qs] `modelFailed`, lines 836 to 858 [was 733 to 755]; rag's codes in
[modelfailure] `enum ModelFailure`,
line 179):

1. a model call the guard timed out: 504 `MODEL_TIMEOUT`, "the language model did not answer in time";
2. a call the open model breaker refused: 503 `MODEL_TRANSIENT_FAILURE`, "the language model is temporarily
   unavailable (circuit open)";
3. a call refused because the bounded model pool was full: the existing 503 `SERVER_BUSY`, "the service was too
   busy to reach the language model";
4. a retryable rag code (`MODEL_TRANSIENT`): 503 `MODEL_TRANSIENT_FAILURE`, "the language model is temporarily
   unavailable (MODEL_TRANSIENT)";
5. every other rag code: 502 `MODEL_FAILURE`, "the language model gave no usable output (<code>)", for example
   "(MODEL_REFUSED)".

The message is fixed text that names rag's code, never provider text ([httptypes] comment at lines 55 to 59). The
guard's counters are kept apart from the port counters, so a transient model error that succeeds on rag's retry
is still a 200 answer, and an evidence abstention (the report's example question is "Tell a joke") is still a 200
`ABSTAINED` answer ([p11rr03] P11-R1-08 (a); [qs] `ragPorts` comment). Tests ([p11spec03]): "P11-R1-08:
MODEL_UNAVAILABLE is 502 MODEL_FAILURE, not retryable, no Retry-After", "P11-R1-08: MODEL_TRANSIENT is 503
MODEL_TRANSIENT_FAILURE, retryable with Retry-After 5", "P11-R1-08: a transient model error that succeeds on retry
is an answer; an evidence abstention is still 200", "P11-R1-08 (c): a model slower than modelTimeoutMs is 504
MODEL_TIMEOUT after about modelTimeoutMs, not retried, retryable", and "P11-R1-08: every non-retryable rag model
failure code is 502 MODEL_FAILURE naming the code; the model breaker counts only real model failures". Before the
fix, the first 13 tests ran with "Failed: Total 13, Failed 9, Errors 0, Passed 4"; the MODEL_UNAVAILABLE test
failed with "200 != 502" on a body whose summary was "ABSTAINED: planner: model failure MODEL_UNAVAILABLE: the
language model is unavailable." ([p11before03] lines 9 and 69; [p11rr03] TEST RESULTS). Client-visible change: a
model outage that was 200 `ABSTAINED` is now 502, 503 or 504 ([p11rr03] RISKS 3).

**One `Retry-After` table (repair 03, review round 3 R3-5).** `RetryHints.of(code)` in [httptypes] is the only
table of hints. Every hint in the services comes from it: a direct answer through `ApiError.hinted(code,
message)`, a store refusal answered directly through `Downstream.error`, and a stored job error through
`QueryService.errorOf`. `Downstream.retryAfter` now only calls `RetryHints.of` ([jobstore]). The only answers
without a hint on purpose are the final-failure answer of the job result route (section 8) and the same-key replays
(section 7), which set `retryAfterSeconds = None` ([qs] `finalFailure`, `replayedFailure`):

| Code | `RetryHints.of` (seconds) |
|---|---|
| `SERVER_BUSY`, `REQUEST_IN_PROGRESS`, `JOB_NOT_FINISHED` | 1 |
| `QUEUE_FULL`, `DOWNSTREAM_FAILURE`, `DOWNSTREAM_TIMEOUT`, `WORKFLOW_TIMEOUT`; since Phase 11 repair 03 `MODEL_TIMEOUT` | 2 |
| `NOT_READY`, `DOWNSTREAM_UNAVAILABLE`; since Phase 11 repair 03 `MODEL_TRANSIENT_FAILURE` | 5 |
| `CAPACITY_EXCEEDED`, `AUTH_UNAVAILABLE` | 30 |
| any other retryable code (none today; the default for a code added later) | 2 |
| any code that is not retryable | none |

repair 03 replaced all 20 literal hints in the main code with `ApiError.hinted` (3 in [reads], 6 in [explorer], 8
in [qs], 1 each in [auth], [host] and [routes]; counted with `grep` on 2026-11-15, as [rr03] states). The setting
`retryAfterSeconds` no longer exists: `ServiceSettings` has no such field, and `QUEUE_FULL` takes 2 from the
table ([settings]; [rr03] "Changes for the docs pass"). It was never read from the configuration ([rr03]).

What changed on the wire: nothing a client of the repair-02 tree saw directly. Before repair 03 the function said
2 for `JOB_NOT_FINISHED` and `AUTH_UNAVAILABLE`, while the answers sent 1 and 30, and `QUEUE_FULL` came from the
setting ([rev3] R3-5; section 19, item 20). The table now holds the values the answers send. One stored path
changes: a stored `AUTH_UNAVAILABLE` error would now be answered with 30, not 2 ([rr03] Assumption 2; no job
stores that code today, code reading).

Tests: `ReviewRound3Spec` "R3-5: the one table: every retryable code has its contract hint, no other code has one"
compares every code with pinned values (since Phase 11 repair 03 the pinned table also lists
`MODEL_TRANSIENT_FAILURE` 5 and `MODEL_TIMEOUT` 2; [p11rr03] FILES MODIFIED) and scans the main sources: no main
file other than [httptypes] contains a `Some(<n>)` hint. That scan has a limit, which round 4 records as R4-6
(LOW, record only; [rev4] R4-6): it matches only the text `Some(<digits>)` (the regex `Some\(\s*\d+\s*\)`, line
by line, `ReviewRound3Spec.scala` lines 438 to 450), so a retryable code answered with a plain `ApiError(code,
msg)` and no hint would not be caught. Round 4 found none in the files it read; it did not re-read
`Operations.scala`, `QueryCommand.scala` or `Views.scala` ([rev4] R4-6). "R3-5: direct answers carry the table's
hint: JOB_NOT_FINISHED 1 (three routes), QUEUE_FULL 2 (sync permit and runner), NOT_READY 5" and "R3-5: direct
answers carry the table's hint: AUTH_UNAVAILABLE 30, SERVER_BUSY 1 (host)" check direct answers (R3-M35 to
R3-M38). The repair-02 loop in `HardeningSpec` "item b: ..." that compared `errorOf` with `Downstream.retryAfter`
was removed, because `errorOf` calls that function ([rev3] R3-5: "a tautology"); the test still asserts the first
answer, 503 with `Retry-After: 30` (R2-M24).

**`retryable` is per answer, not only per code.** `ApiError.retryableOverride` can replace the code's default
([httptypes]). Two cases use it: a same-key replay of a failed, timed-out or cancelled query (repair 01, section 7)
and, since repair 02, `GET /v1/jobs/{jobId}/result` of a FAILED, TIMED_OUT or CANCELLED job (section 8). Both
answers are `retryable: false` with no `Retry-After`, even when the code is retryable. Check F lists each code's
default.

## 6. Query API

Sources: [cmd] (`QueryCommand.parse`, `QueryCapabilities.check`), [qs], [views] (`Views.query`).

**Request body** (`POST /v1/query`). Unknown keys are refused at every level with 400 `INVALID_FIELD`. A
whole section that is absent or `null` counts as absent.

| Field | Rule |
|---|---|
| `question` | required string; not blank; at most 2,000 characters |
| `sessionId` | optional; 1 to 128 of `[A-Za-z0-9._:-]`; default `api-` plus the first 16 characters of core `Hashing.hash32("services-session/1", <caller name>)` |
| `mode` | optional; `"synchronous"` (the default) or `"asynchronous"` |
| `constraints` | optional object: `yearFrom` and `yearTo`, each a whole number 1900..2100 or `null`, with `yearFrom` not after `yearTo`; `topics`, `institutions` and `venues`, each an array of at most 10 non-blank strings of at most 200 characters (trimmed; an absent array is empty) |
| `analysis` | optional object: `rankingMetric` (`null` or a core `CollaborationMetric` name); `includeTeamSize`, `includeBridgeMetrics`, `includeCommunities`, `includePaths` (booleans, default false) |
| `retrieval` | optional object; when present, all three fields are required: `graphLimit`, `vectorLimit` and `maxPathDepth`, each a whole number of at least 1 |
| `output` | optional object; when present, all three booleans are required: `includeEvidence`, `includeScores` and `includeUncertainty` |

**Capability checks** (422, after the body is valid; [cmd] `QueryCapabilities`):

- a non-empty `venues` list is refused: "venue constraints are not supported by this deployment";
- a year range that overlaps no configured graph window is refused (the local windows are 1960-1995, 1996-2009
  and 2010-2029, [localconf]);
- `maxPathDepth` above 6 (`RagLimits.HardMaxPathDepth`) is refused;
- `vectorLimit` above 10,000 (`ServiceLimits.VectorQueryMaxTopK`) is refused;
- `graphLimit` above 10,000 is refused.

`QueryApiSpec` "unsupported query constraint ..." and `UnitSpec` "query capabilities ..." test these checks.
Mutation M06 accepted a venue constraint, and the spec caught it ([mut03]).

**Check order** inside the route ([routes]; [qs] `submit`):

1. no query parameters (400);
2. JSON content type (415);
3. at most one `Idempotency-Key` header (400);
4. the JSON parses (400 `MALFORMED_JSON`);
5. the fields are valid (400 `INVALID_FIELD`);
6. the capability checks pass (422);
7. the key is well formed (400);
8. the idempotency decision, for a request with a key (section 7). A replay, a conflict and an expired key are
   answered here;
9. only when a workflow will start: a synchronous query takes one of `maxSyncWaits` permits, or gets 429
   `QUEUE_FULL` with the message "too many synchronous queries are waiting; retry later or use asynchronous mode"
   (repair 01). Since repair 02 (item c) the permit comes after the idempotency decision, so **a synchronous
   same-key replay never needs a permit and is never answered 429** ([qs] `submit`, `withKey`,
   `holdingSyncWait`). A request that loses the race for its key and decides again keeps the permit it holds.
   `HardeningSpec` "item c: a synchronous same-key replay is answered while every sync-wait permit is taken"
   holds the only permit (`maxSyncWaits = 1`) with a blocked query, gets 200 with `Idempotency-Replayed: true` for
   the replay, and 429 `QUEUE_FULL` for a new key (R2-M25);
10. admission to the queue (429);
11. the job is created.

**Responses.**

- **Synchronous** (`mode` absent or `"synchronous"`): 200 with the core `AnswerResponse` JSON exactly as stored in
  the job (`Contracts.write` output). Its top-level keys in the example are `queryId`, `mode`, `answer`, `claims`,
  `links`, `window` and `provenance` (`query-response-sync.json`). A replayed answer adds the header
  `Idempotency-Replayed: true`.
- **Asynchronous**: 202 with `{"queryId", "mode": "asynchronous", "jobId", "status", "statusUrl"}` and
  `Location: /v1/jobs/{jobId}` (`query-response-async.json`). This body names the state `status`; the job resource
  names it `state` (section 8).
- **Failure**: a FAILED or TIMED_OUT job returns its stored error code, for example 504 `WORKFLOW_TIMEOUT` or 502
  `DOWNSTREAM_FAILURE`. An abstention that a failing downstream port caused is a FAILED job with a typed error,
  not an answer. So is an answer whose evidence bundle or audit could not be stored ([qs] `classify`;
  `ResilienceSpec` "downstream failure ..."; P10-WO-03 mutation M10). Since repair 02 (review round 2 LOW 5), an
  abstention caused only by a local refusal of the bounded downstream pool is also FAILED, with `SERVER_BUSY`
  ("the service was too busy to reach a downstream store"), not SUCCEEDED ([res] `DownstreamMonitor.rejected`;
  [qs] `classify`; `HardeningSpec` "LOW 5: a local pool refusal is counted, and an abstention it causes is FAILED,
  not SUCCEEDED"; R2-M18). On this first answer, `retryable` and `Retry-After` follow the code (`errorOf`,
  section 5).
- **A model failure (Phase 11 repair 03, P11-R1-08).** A workflow whose rag outcome carries a model failure is a
  FAILED job with 502 `MODEL_FAILURE`, 503 `MODEL_TRANSIENT_FAILURE`, 504 `MODEL_TIMEOUT` or 503 `SERVER_BUSY`,
  never a 200 abstention; an asynchronous query gets the same typed code in its FAILED job (section 5; [qs]
  `classify`; [p11spec03] "P11-R1-08: an asynchronous query whose model fails is a FAILED job with the typed
  code"). An abstention for lack of evidence is still a 200 answer.
- **A locally refused graph call (repair 03, review round 3 R3-4).** In repair 02 this held for key-value and
  semantic calls only. rag records a graph call that the local pool refused as a `STORE_ERROR` call, and the
  `graphErrors == 0` condition then sent the job to 502 `DOWNSTREAM_FAILURE` ([rev3] R3-4). Since repair 03 the
  rule is `m.rejected > 0 && m.failures == 0`, whichever port was refused: an abstention caused only by local
  refusals is FAILED `SERVER_BUSY` (503, `Retry-After: 1`), also for the graph. A real graph failure is counted in
  `m.failures` by the graph guard, so it is still `DOWNSTREAM_FAILURE` ([qs] `classify` and its comment;
  `ReviewRound3Spec` "R3-4: a graph call refused by a saturated local pool makes the abstention FAILED SERVER_BUSY,
  not DOWNSTREAM_FAILURE"; R3-M34). **Residual risk, as stated by service-engineer:** "a non-transient graph answer
  (e.g. `Invalid`, counted as success) together with a local refusal elsewhere in the same workflow classifies
  SERVER_BUSY, not DOWNSTREAM_FAILURE (rare)" ([rr03] RISKS). **(code reading)** That fits the code: a
  non-retryable store answer counts as a success, so it is not in `m.failures` (section 13), and the rule no longer
  looks at `graphErrors`.
- **"New key" message on the first keyed failure (repair 02, human decision "Say 'new key' up front").** When the
  request carried an `Idempotency-Key` and its key is stored, so that a same-key retry would replay this failure,
  the first failure's message ends with:

  > `; this Idempotency-Key is used up: retry with a new Idempotency-Key`

  `retryable` and `Retry-After` stay as the code has them ([qs] `keyed`, `KeyUsedUpSuffix`). A request without a
  key keeps its message. This covers a terminal FAILED or TIMED_OUT job, a refused start whose FAILED move landed,
  shutdown ("the service is shutting down" plus the suffix), since repair 03 a synchronous timeout whose
  TIMED_OUT write is still being reconciled (human decision "Split by case (Recommended)", below), and since
  repair 04 the same timeout whichever timer ended the wait, and a failed job read after it (human decision "Fix
  both now (Recommended)", below). `HardeningSpec`
  "finding 4: the first failure of a keyed request says a retry needs a new key; an unkeyed failure keeps its
  message" (R2-M15). Section 7 lists the other two suffixes and the cases that get none.
- **Synchronous timeout (repair 03, human decision R3-3 "Split by case (Recommended)").** When the synchronous
  deadline passes, the request settles its job toward TIMED_OUT and interrupts the worker. If the job is not yet
  terminal because the TIMED_OUT write is being reconciled, the answer is 504 `WORKFLOW_TIMEOUT`, `retryable:
  true`, `Retry-After: 2`, and, with a key, the message "the workflow did not finish within its deadline; this
  Idempotency-Key is used up: retry with a new Idempotency-Key" ([qs] `first(QueryService.timeoutApiError,
  keyed)`). In repair 02 this case said that a same-key retry returns the recorded outcome. The human decided that
  it says a retry needs a new key, "because its outcome is almost always TIMED_OUT" ([run-status], "Human
  decisions, review round 3"). Without a key the message is unchanged. Once the reconcile lands, the same key
  replays a non-retryable failure (section 7) ([rr03] R3-3 row; `ReviewRound3Spec` "R3-3: a sync timeout whose
  TIMED_OUT write is still reconciling says a retry needs a new Idempotency-Key; unkeyed keeps its message";
  R3-M26). **Since Phase 11 repair 21** "almost always" is a rule: at the timeout TIMED_OUT is the decision in
  force (or shutdown's FAILED `NOT_READY`, in force first) and no later decision replaces it, so the recorded
  outcome is TIMED_OUT, or shutdown's FAILED `NOT_READY` when that was in force first, unless a write already sent
  to the store lands first ([qs] comment at lines 432 to 437; `settle` with `overriding = true` at line 431;
  section 8). `P11Repair21Spec` R21-2 asserts that the waiter's own timeout is recorded TIMED_OUT and replayed as
  504 `WORKFLOW_TIMEOUT` even when the store recovers just as the worker's late FAILED write retries.

  **Whichever timer ends the wait (repair 04, R4-1, human decision "Fix both now (Recommended)").** In the
  repair-03 code the answer above held only when the waiting request's own timeout fired first. When the deadline
  watchdog settled the job and cancelled the worker first, the waiter saw a cancellation and answered 409
  `REQUEST_IN_PROGRESS` "the original request is still running" with the same-key `OutcomePendingSuffix` ([rev4]
  R4-1). Since repair 04 the watchdog sets a per-job flag, `cancelledAtDeadline`, just before it cancels the slot,
  and the waiter counts a cancellation with that flag set as its own timeout ([qs] `deadlineReached`, `case _:
  CancellationException => cancelledAtDeadline.get`). The answer is then the same either way: 504
  `WORKFLOW_TIMEOUT`, "the workflow did not finish within its deadline; this Idempotency-Key is used up: retry with
  a new Idempotency-Key", `retryable: true`, `Retry-After: 2`; without a key, "the workflow did not finish within
  its deadline" ([rr04] "Changes for the docs pass"). `ReviewRound4Spec` "R4-1: a keyed sync timeout ended by the
  deadline watchdog answers like the waiter's own timeout: 504 WORKFLOW_TIMEOUT, a new key" asserts that message,
  `retryable`, `Retry-After`, the same shape as a waiter-wins run, the unkeyed message, and, once reconciled, a
  non-retryable TIMED_OUT replay for the same key (R4-M44, R4-M44r, R4-M45). Before the fix that test got 409
  ([rr04-before]). That "once reconciled, a TIMED_OUT replay" step is the one that failed in the Phase 11 full run
  P11-WO-05b (one job FAILED `DOWNSTREAM_TIMEOUT`); P11-REPAIR-21 fixed the race behind it, and `P11Repair21Spec`
  R21-1 asserts the watchdog path (section 19, item 33). Shutdown is unchanged: shutdown's own cancellation of a queued slot sets no flag, so it still
  answers 503 `NOT_READY` ("R4-1: shutdown cancelling a queued keyed sync query still answers 503 NOT_READY, never
  a timeout", R4-M46). A watchdog cancellation during shutdown is still a timeout ("R4-1: a watchdog-ended sync
  timeout during shutdown answers like the waiter's own timeout (failed job read: a new key)", R4-M47).
- **Failed job read after a synchronous timeout (repair 04, R4-2, same decision).** If, after the timeout, the
  job cannot be read, the answer is the read's store error with `KeyUsedUpSuffix`; for a store failure that is 502
  `DOWNSTREAM_FAILURE`, "the job store failed; this Idempotency-Key is used up: retry with a new Idempotency-Key",
  `retryable: true`, `Retry-After: 2` ([qs] `first(QueryService.timeoutApiError, keyed)` with `case Left(e) =>
  Left(unrecorded(e))`; [rr04] "Changes for the docs pass"). `ReviewRound3Spec` "R3-3: a failed read of the job
  after a sync timeout says a retry needs a new Idempotency-Key (R4-2)" and `ReviewRound4Spec` "R4-2: a failed job
  read after a watchdog-ended sync timeout says a retry needs a new Idempotency-Key" (R4-M48). Outside a timeout a
  failed job read keeps the same-key wording (section 7).
- **Result write refused (repair 01, worded in repair 02).** The workflow can finish while the store refuses the
  job's terminal write. The synchronous caller then gets the store's typed, retryable error (for example 502
  `DOWNSTREAM_FAILURE`), and the job is reconciled later (section 8). A same-key retry replays the outcome the job
  settles to: 200 with `Idempotency-Replayed: true` once the answer lands ([qs] comment at the `writeFailure`
  match; `JobLifecycleSpec` "finding 2: a refused terminal write is reconciled; the sync caller gets a typed 5xx;
  a same-key retry replays the answer"). Since repair 02 the message says so. With a key, it ends with "; the
  outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded" ([qs]
  `pending`, `OutcomePendingSuffix`; R2-M17 caught in `JobLifecycleSpec`). This is the reconcile-pending case of
  the R3-3 decision, which keeps the same-key wording ([run-status], "Human decisions, review round 3"). If the
  write is still refused at the
  deadline, the watchdog moves the job to TIMED_OUT instead. A same-key retry then gets the non-retryable replay of
  504 `WORKFLOW_TIMEOUT` ("finding 2: the watchdog decides from the stored record; ..."). Since Phase 11 repair 21
  this holds whatever order the store later accepts the writes in: the refused answer is reconciled only while it
  is the decision in force, the deadline's TIMED_OUT replaces it if it has not landed by then, and the answer's
  write is not tried again after that ([qs] comment at lines 441 to 444; section 8). The one exception is a write
  already sent to the store, which can still land first. `P11Repair21Spec` R21-3: the worker answers inside the
  deadline, its SUCCEEDED write is refused, the waiter gets `OutcomePendingSuffix`, and once the store recovers the
  job is TIMED_OUT and the same key replays 504 `WORKFLOW_TIMEOUT`. Before repair 21 that job ended SUCCEEDED or
  TIMED_OUT depending on which reconcile loop ran first ([p11spec21] R21-3 comment). Code review round 3 asks the
  human to confirm this behaviour ([p11rev3] MANUAL ACTION REQUIRED; section 18).
- **Shutdown.** A synchronous caller whose job has not finished when the service stops gets 503 `NOT_READY` with
  `Retry-After: 5` (section 13; [qs] `first`, `stoppingApiError`; `JobLifecycleSpec` "finding 12: graceful
  shutdown ..."). Since repair 02 (review round 2 LOW 8), a request whose job enters the active set after
  shutdown's pass sees the stop flag, moves its own job to FAILED `NOT_READY` and answers 503 the same way
  ([qs] `start`; `HardeningSpec` "LOW 8: a request admitted after shutdown's pass settles its own job (never left
  QUEUED)"; R2-M19). What shutdown writes to the job changed in Phase 11 repair 21 (section 8): a job whose
  deadline's TIMED_OUT is already in force is written TIMED_OUT, not FAILED `NOT_READY`, and an interrupted
  worker's late result is dropped.

Each query gets a query ID from rag's `CollaborationWorkflow.queryId(sessionId, question, at)` and one job with ID
`job-` plus the body of the query ID ([qs] `jobIdOf`). A strictly increasing millisecond clock gives two queries
two different creation instants ([settings] `ServiceClock.uniqueInstant`). The Graph-RAG work itself is rag's
`CollaborationWorkflow.answer`. The services do not plan, retrieve, synthesize or verify ([qs] class comment).

## 7. Idempotency

Sources: [qs] `submit`, `withKey`, `replay`; [jobstore]; storage contract [idem] and [r02] "Contract summary".

- **Optional header.** `Idempotency-Key` is optional. Without it, no idempotency record is written, and every
  request starts a new job ([r03] Assumption 1).
- **Scope.** A key is scoped as `<routeId>#<principal>#<clientKey>`. The same key from another caller, or on
  another route, is a different key.
- **Request digest.** The digest is `sha256` of the canonical form `services-request-digest/1`: the route ID and
  the normalized body, with every key in a fixed order and absent sections as `null`. It contains no header: not
  `Authorization`, not the key, not the request or trace IDs ([cmd] `canonical`; `ContractExamplesSpec` first
  test). `mode` is part of the body, so the same key with a different `mode` is a conflict.
- **Record.** A record is created with `IfAbsent` only and never rewritten. Its TTL is the smaller of 24 h and the
  job's own expiry ([jobstore] `newKey`; [settings] `idempotencyTtlSeconds`). A settings check refuses an
  idempotency TTL longer than the job TTL ([settings] `problems`).

`IdempotencyRecord.decide` ([idem] lines 245 to 274) returns one of four decisions for the stored item
(`IdempotencyDecision`, [idem] lines 50 to 73: `Absent`, `Replay`, `Conflict`, `ExpiredNotPurged`), or
`Left(StorageError.Invalid)` when the request scope or digest is malformed, or the stored item is malformed or
belongs to another scope. `Invalid` is not a decision. The service maps each outcome to an HTTP answer:

| Outcome of `decide` | Condition | HTTP |
|---|---|---|
| `Absent` | no stored item | start a job, then create the key with `IfAbsent`. If another request created the key first, withdraw this job (CANCELLED) and decide again, at most 3 rounds, then 409 `REQUEST_IN_PROGRESS`. An ambiguous key write is read again first (below) |
| `Replay` | live item, same digest | the original outcome; nothing new starts. SYNC record: 200 with the stored answer and `Idempotency-Replayed: true`; a still-running job gives 409 `REQUEST_IN_PROGRESS`; a FAILED, TIMED_OUT or CANCELLED job gives the replayed failure (below). ASYNC record: 202 with the job's current state and `Idempotency-Replayed: true` |
| `Conflict` | live item, different digest | 409 `IDEMPOTENCY_CONFLICT`; nothing written |
| `ExpiredNotPurged` | item with `expiresAt <= now`, not yet deleted | 409 `IDEMPOTENCY_KEY_EXPIRED`, "the Idempotency-Key has expired and cannot be reused yet; send a new key"; the item is never replaced. Once the TTL sweep has purged it, the decision is `Absent` and the same key starts a new run (below) |
| `Left(StorageError.Invalid)` (not a decision) | malformed request scope or digest, or a malformed or foreign stored item | on the key lookup, 500 `INTERNAL_ERROR`, "a stored idempotency record is malformed", `retryable: false`, no key suffix ([qs] `withKey`, any `Left` from `decide`; [httptypes] `INTERNAL_ERROR` is 500, not retryable). On the re-read after an ambiguous key write it is not 500: it is handled like a failed re-read, so this request's job is cancelled and the write error is returned with the "may be used up" suffix ([qs] `decideCreation`, the `case _` branch; "Ambiguous key write" below) **(code reading)** |

A replay also returns 500 when the record names no job, when the job is missing, or when the job does not match
the record (`jobLinkViolations`, or another principal).

**Same-key replay of a failed, timed-out or cancelled job (repair 01, review finding 4).** A key record is never
rewritten, so a same-key retry of a query that did not succeed can only replay that outcome for up to 24 h. The
replay answer therefore says so ([qs] `QueryService.replayedFailure`):

| Stored job | Replayed answer |
|---|---|
| FAILED or TIMED_OUT | the original code and status (for example 502 `DOWNSTREAM_FAILURE`, 504 `WORKFLOW_TIMEOUT`); `retryable: false`; no `Retry-After`; message "the original request with this Idempotency-Key did not succeed and is not run again; send a new Idempotency-Key to try again"; header `Idempotency-Replayed: true` |
| CANCELLED | 409 `JOB_CANCELLED`; `retryable: false`; no `Retry-After`; message "the original request with this Idempotency-Key was cancelled and is not run again; send a new Idempotency-Key to try again"; header `Idempotency-Replayed: true` |

`JobLifecycleSpec` tests the replays: "finding 4: a same-key replay of a failed query is not retryable, has no
Retry-After and asks for a new key" (and a new key then answers 200), and "finding 4: a replayed cancelled job is
not retryable and asks for a new key" (repair mutation R-M08). The asynchronous result route is not a replay; since
repair 02 it has its own final-failure answer (section 8).

**A model failure under an Idempotency-Key (Phase 11 repair 03, P11-R1-08 (b)).** Before the repair, the 200
abstention of a model failure was stored and replayed as a success ([p11rr03] P11-R1-08 (b)). A model failure is
now a FAILED job (section 5), so it follows the existing failed-job rule above; no new rule was added, and
idempotency items are still never rewritten ([p11rr03] ASSUMPTIONS 3, which records this as the Phase 10 human
decision "Say 'new key' up front"; [qs] `classify` comment, `replayedFailure`):

| Request | Answer |
|---|---|
| first keyed request | the model error's code and status (for example 503 `MODEL_TRANSIENT_FAILURE`); `retryable` as the code has it; `Retry-After` when the code is retryable (5 for `MODEL_TRANSIENT_FAILURE`, 2 for `MODEL_TIMEOUT`, none for `MODEL_FAILURE`); the message ends with "; this Idempotency-Key is used up: retry with a new Idempotency-Key" |
| same-key replay | the same code and status; `retryable: false`; no `Retry-After`; `Idempotency-Replayed: true`; the replayed-failure message; the model is not called again |
| new key | a new workflow |

[p11spec03] "P11-R1-08: a retryable model failure under an Idempotency-Key is not cached as a success; a same-key
replay returns the failure, says 'new key' and never calls the model again" asserts each row for
`MODEL_TRANSIENT_FAILURE`. [p11rr03] MANUAL ACTION REQUIRED asks the human to review these replay semantics.

**The rule is now a human decision.** Repair 01 applied it as an orchestrator default. On review round 2 finding 4
the human chose "Say 'new key' up front (Recommended)": "replays stay as in repair 01; the first failure of a keyed
request also says that a retry needs a new Idempotency-Key. This replaces the orchestrator default of repair 01"
([run-status], "Human decisions, review round 2").

**The first, non-replayed failure of a keyed request (repair 02; split by case in repair 03).** It keeps its
code's `retryable` and `Retry-After` (section 5). Its message gets one of three suffixes, or none, depending on what
a same-key retry would get ([qs] `start`, `first`, `keyed`, `pending`, `decideCreation`; the constants in `object
QueryService`):

| Situation | Suffix added to the message | What a same-key retry gets |
|---|---|---|
| the key is stored and the job is terminal FAILED or TIMED_OUT; a refused start whose FAILED move landed; shutdown, including a request admitted after shutdown's pass; since repair 03, a synchronous timeout whose TIMED_OUT write is still being reconciled (R3-3, "Split by case"); since repair 04, that timeout also when the watchdog ended the wait (R4-1), and a failed job read after a synchronous timeout (R4-2) | `; this Idempotency-Key is used up: retry with a new Idempotency-Key` (`KeyUsedUpSuffix`) | the replayed failure above (for the timeout cases once the TIMED_OUT write lands; until then 409 `REQUEST_IN_PROGRESS`) |
| the key write's outcome is unknown, the re-read failed too, and this request's job was cancelled (review round 2 finding 4, sub-point d) | `; this Idempotency-Key may be used up: retry with a new Idempotency-Key` (`KeyMayBeUsedSuffix`) | 409 `JOB_CANCELLED` if the key landed, else a new run |
| the job's outcome is not recorded yet and may be the answer: a refused terminal write being reconciled, or a refused start whose FAILED move was refused too (the reconcile-pending case of R3-3); the job could not be read outside a synchronous timeout (below); since repair 04, a synchronous call that ended while its job is neither terminal nor timed out (409 `REQUEST_IN_PROGRESS`) only in the defect or stale-read cases listed below | `; the outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded` (`OutcomePendingSuffix`) | the recorded outcome, which may be the answer; since Phase 11 repair 21 the answer only if its write lands before the deadline, else TIMED_OUT (section 8) |
| no key of this request is stored: queue full, a refused job creation, a refused key write whose re-read finds no key; a key contended for 3 rounds by other requests (409 `REQUEST_IN_PROGRESS`) | none | a new run, or what the other request's key decides |
| the request had no key | none | (no replay) |

Tests: `HardeningSpec` "finding 4: the first failure of a keyed request says a retry needs a new key; an unkeyed
failure keeps its message" (R2-M15) and "finding 4 (d): a failed re-read after an ambiguous key write cancels the
job and asks for a new key; the key replays 409 JOB_CANCELLED" (R2-M16); `JobLifecycleSpec` "finding 2: a refused
terminal write is reconciled; ..." for the pending suffix (R2-M17); `ReviewRound3Spec` "R3-3: a sync timeout whose
TIMED_OUT write is still reconciling says a retry needs a new Idempotency-Key; unkeyed keeps its message" (R3-M26)
and, edited in repair 04, "R3-3: a failed read of the job after a sync timeout says a retry needs a new
Idempotency-Key (R4-2)" (R3-M27 in repair 03, when the test asserted the same-key wording; R4-M48 since);
`ReviewRound4Spec`, five tests (R4-M44 to R4-M49; section 16).

**The scope of the "new key" wording is now decided (R3-3).** service-engineer applied decision 4 only where a
same-key retry would replay the failure ([rr02] Assumption 1). Failures that leave no stored key keep their
message, because the same key still works. Code review round 3 found that wording faithful where the key is still
free, and asked the human to ratify the "pending" cases ([rev3] section 2, R3-3). The human chose "Split by case
(Recommended)": "the sync-timeout pending case says a retry needs a new Idempotency-Key, because its outcome is
almost always TIMED_OUT; the reconcile-pending case keeps 'a same-key retry returns the recorded outcome', which
may be the answer" ([run-status], "Human decisions, review round 3"). Repair 03 implemented that, and repair 04
keeps the shape: `first(unsettled, unrecorded)` takes one wording function for both answers that cannot report a
recorded outcome (job not terminal; job read failed), `keyed` on the timeout path and `pending` on the
`REQUEST_IN_PROGRESS` path ([qs] `first`; [rr03] R3-3 rows; [rr04] R4-2 row).

**Phase 11 repair 21: the timeout outcome is decided by rule.** The R3-3 decision and round 4's R4-2 rest on the
outcome after a sync timeout being "almost always TIMED_OUT". Since P11-REPAIR-21 it is TIMED_OUT, or shutdown's
FAILED `NOT_READY` when that was in force first, unless a write already sent to the store lands first ([qs]
comments at lines 328 to 332, 432 to 437 and 925 to 928, the last on `KeyUsedUpSuffix`). So the "new key" wording
on the timeout path now matches the recorded outcome except in that last case. The reconcile-pending case keeps
the same-key wording; its outcome is the answer only if the answer's write lands before the deadline (section 6,
"Result write refused"; section 8).

**Failed job read (repair 04: split by timeout).** Code review round 3 named three pending cases: the refused
terminal write being reconciled, a failed job read in `first`, and the synchronous timeout ([rev3] section 2).
Repair 03 kept the same-key wording for the failed read in every case, which round 4 called "the orchestrator's
choice, not the human's" ([rev4] section 2), and round 4 finding R4-2 found that after a sync timeout the outcome
is almost always TIMED_OUT ([rev4] R4-2). The human chose "Fix both now (Recommended)": after a sync timeout the
failed read says "new key", and "the failed-job-read case outside a sync timeout keeps the same-key wording
(outcome unknown)" ([run-status], "Human decision, review round 4"). Repair 04 implements that ([qs] `first`, `case
Left(e) => Left(unrecorded(e))`; [rr04] R4-2 row):

| Keyed synchronous request | Answer ([rr04] "Changes for the docs pass"; checked in [qs]) |
|---|---|
| sync timeout, whichever timer ended the wait, job not terminal or already TIMED_OUT | 504 `WORKFLOW_TIMEOUT`, "the workflow did not finish within its deadline; this Idempotency-Key is used up: retry with a new Idempotency-Key", `retryable: true`, `Retry-After: 2` |
| sync timeout, then a failed job read | the read's store error plus `KeyUsedUpSuffix`; for a store failure 502 `DOWNSTREAM_FAILURE`, "the job store failed; this Idempotency-Key is used up: retry with a new Idempotency-Key", `retryable: true`, `Retry-After: 2` (new in repair 04) |
| failed job read outside a timeout | the read's store error plus `OutcomePendingSuffix`; for a store failure 502 `DOWNSTREAM_FAILURE`, "the job store failed; the outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded", `retryable: true`, `Retry-After: 2` (unchanged) |
| refused terminal write being reconciled | the original error plus "; the outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded" (unchanged) |
| shutdown | 503 `NOT_READY`, "the service is shutting down" (job not terminal) or "the service shut down before the query finished" (job already FAILED by shutdown), plus "; this Idempotency-Key is used up: retry with a new Idempotency-Key", `Retry-After: 5` (unchanged) |

Without a key the same messages carry no suffix. **(code reading)** The "job store failed" text is the store-error
mapping for a generic transient failure ([jobstore] `Downstream.error`, "the job store"); a read that times out,
meets an open breaker or a full local pool gets that mapping's other code and text (`DOWNSTREAM_TIMEOUT`,
`DOWNSTREAM_UNAVAILABLE`, `SERVER_BUSY`) with the same suffix. `ReviewRound4Spec` "R4-2: a failed job read outside a
timeout keeps the same-key wording, and the same key then returns the answer": the SUCCEEDED write lands, the
reads then fail, the answer is 502 with `OutcomePendingSuffix`, and once reads work the same key replays 200 with
`Idempotency-Replayed: true` (R4-M49).

**When a keyed synchronous request can still get the same-key wording (repair 04).** service-engineer lists these
cases ([rr04] "Can a keyed sync request still get the same-key wording?"); each was checked against [qs]:

1. **Open point for the human.** 409 `REQUEST_IN_PROGRESS`, "the original request is still running", with
   `OutcomePendingSuffix`, after the worker's future ends with an `ExecutionException` while the job is readable,
   not terminal, has no recorded write failure, and the service is not stopping ([qs] `case _: ExecutionException
   => false`, then `first(..., pending)`). That happens only when the worker body throws something `execute` does
   not catch: a fatal throwable that `NonFatal` excludes (for example `OutOfMemoryError`, `StackOverflowError`,
   `LinkageError`), or an exception from code outside the `runWorkflow` try, which would be a defect. The job stays
   QUEUED or RUNNING until its watchdog moves it to TIMED_OUT, so the same-key wording is misleading here: 409 until
   the deadline, then a replayed TIMED_OUT. A cancellation no longer reaches this path. Code review round 5
   confirms this case and records it as R5-1 (LOW, a human decision) ([rev5] section 5 and finding 1).
   - **The offered change must not be applied.** service-engineer offers a one-line change (`case _:
     ExecutionException => true`, or a separate flag), "not made, not asked" ([rr04]). Round 5 says it "should not
     be applied as written": it "stores TIMED_OUT 'the workflow did not finish within its deadline' before the
     deadline for a crash (false job error, false provenance) and answers 504 instead of an internal error"
     ([rev5] section 5).
   - **Round 5's fix, if routed** (service-engineer): on `ExecutionException`, settle the job to FAILED
     `INTERNAL_ERROR` "the workflow failed unexpectedly" (the move `execute` uses at [qs] lines 754 to 758 [was
     600 to 604]) and
     answer with `keyed`. A wording-only alternative: pass `keyed` to `first` on that path ([rev5] section 5).
   - **Round 5's recommendation:** accept as residual, because it "needs a JVM fatal error or a code defect; the
     client is not trapped: 409 until the deadline, then a non-retryable replay saying 'send a new
     Idempotency-Key'" ([rev5] section 5; section 7 item 1). Listed for the human in section 18.
2. The same 409 with `OutcomePendingSuffix` after the future returns normally but the job read returns a stale
   non-terminal copy after the terminal write landed. That needs an eventually consistent store, not the
   in-memory store; the wording is correct there ([rr04]; **(code reading)**).
3. 502 (the read's store error) with `OutcomePendingSuffix`: a failed job read after a normal return, an
   `ExecutionException`, or shutdown's drain cancellation. This is the kept "outcome unknown" case; the shutdown
   variant is unchanged ([rr04]).
4. Not affected: other `REQUEST_IN_PROGRESS` answers carry no key suffix (the replay of a running job; a key lost
   three times in a race, "the Idempotency-Key is contended"), and the reconcile-pending case keeps the same-key
   wording by the R3-3 decision ([rr04]; [qs] `Created.LostKey`).

**Ambiguous key write (repair 01).** A key write can fail in a way that does not show whether it landed, for
example a timeout. The service then reads the key again before it cancels anything ([qs] `decideCreation`):

- the key holds this request's record (same digest, naming this job): the key landed after all, and the query
  goes on;
- the key is absent: this request's own job is cancelled, and the write error is returned;
- the key holds another request's record: treated as a lost race (withdraw this job, decide again);
- the re-read itself fails: this request's own job is cancelled, and the write error is returned. Since repair
  02 its message ends with the "may be used up" suffix above, because the key may have landed linked to the
  cancelled job and then replays 409 `JOB_CANCELLED` (review round 2 finding 4 (d)).

Before repair 01, the job was cancelled at once, and the key pointed at a CANCELLED job for 24 h ([rev1] finding
4). `JobLifecycleSpec` "finding 4: an ambiguous key write is read again before anything is cancelled" (repair
mutation R-M09).

**Only this request's own job is ever cancelled (repair 01, review finding 7).** A cleanup cancels a job only when
its query ID, principal, request digest and creation instant are all this request's ([qs] `start`, `owns`). A job
ID that is already taken is not ambiguous: the request gets 500 `INTERNAL_ERROR` ("the job ID is already taken"),
and the stored job is never touched ([jobstore] `create`; `JobLifecycleSpec` "finding 7: a job ID already taken by
another request's job is never cancelled"; R-M15).

**Expired keys: how long the 409 lasts (human decision "Accept the sweep (Recommended)").** The 409 for an
expired key that is not yet purged was service-engineer's choice; storage left the status open ([r02] contract
summary). Review round 2 finding 6 found that the in-memory store's TTL sweep purges expired keys, after which the
same key starts a fresh run ([rev2] finding 6). The human accepted that: "matches DynamoDB TTL; 409
`IDEMPOTENCY_KEY_EXPIRED` applies only until the item is purged, then the key is free; the docs state it. This
resolves the earlier open item (storage-engineer Assumption 3) for the in-memory store" ([run-status], "Human
decisions, review round 2"). repair 02 did not change the behaviour; it states it in comments and a test ([rr02]
finding 6 row; [qs] comment at `ExpiredNotPurged`).

How long it lasts in the services-local store ([memkv] class comment and `maybeSweep`, `maintain`; section 13):

- The key expires at its `expiresAt` (24 h after creation by default, never after its job).
- A sweep runs at most once per 60 s of store time. It is started by a write (`put`, `batchPut`) or by a readiness
  check (`/readyz` calls `maintain`, since repair 02), and also at once before a write would be refused for
  capacity while some item has expired. Since repair 03 one sweep removes at most 10,000 expired entries; when
  more remain, the next write or readiness check sweeps again at once (section 13).
- So the 409 lasts until the first write or readiness check at least 60 s after the previous sweep: with steady
  traffic or probes, about 60 s or less after expiry. **(code reading)** A store that gets neither writes nor
  readiness checks does not sweep, and the 409 lasts until one arrives ([rr02] RISKS: "A store with neither writes
  nor readiness checks does not sweep").
- Then the key is free: the decision is `Absent`, and the same key starts a new run. The purged item is deleted,
  not rewritten, so the storage-api rule "never rewritten or replaced" still holds for the item ([idem]).

A durable store (DynamoDB) deletes expired items "typically within a few days" ([`storage.md`](storage.md)
section 6.3), so there the 409 can last much longer. `QueryApiSpec` "an expired idempotency key is 409
IDEMPOTENCY_KEY_EXPIRED only until the TTL sweep purges it (at most every 60 s); then the key is free" shows the
whole sequence: 409, the item still stored, a `/readyz` that purges it, then a fresh 200 with no
`Idempotency-Replayed` header for the same key (repair mutation R2-M09).

Tests: `QueryApiSpec` "idempotent repeated request: same key and body replays the first answer, workflow runs
once"; "idempotent asynchronous request: the replay returns the same job; concurrent duplicates make one job";
and the expired-key test above. Mutation M02 started a new workflow on a replay, and the spec caught it
([mut03]).

## 8. Jobs API and the job lifecycle

Sources: storage contract [jobs] (`JobState`, `QueryJobRecord`); service use in [qs], [jobstore] and [reads]
(`JobsService`); view in [views] (`jobJson`).

**States and legal moves** (`JobState.Allowed`, [jobs]):

```text
QUEUED  -> RUNNING | FAILED | TIMED_OUT | CANCELLED
RUNNING -> RUNNING (a new stage) | SUCCEEDED | FAILED | TIMED_OUT | CANCELLED
SUCCEEDED, FAILED, TIMED_OUT, CANCELLED: terminal, never left
```

A job is created QUEUED at version 1 with `IfAbsent`. Every move writes version + 1 under `IfVersion("version",
current)`. When `IfVersion` is refused, the service reads the job again and decides again from the stored state,
at most 8 rounds ([jobstore] `move`). It never repeats the same write blind. A QUEUED job has no `startedAt`. A
RUNNING or SUCCEEDED job has one. `finishedAt` is set exactly on a terminal state and equals `updatedAt` ([jobs]
`violations`).

**What the service writes** ([qs] `start`, `execute`, `deadlineReached`, `settle`, `claim`, `decisions`,
`reconcile`, `shutdown`; [runner] `drain`):

| Move | When | Stage |
|---|---|---|
| create QUEUED (v1) | the query is admitted | none |
| QUEUED -> RUNNING | a worker starts it | `GRAPH_RAG_WORKFLOW` |
| RUNNING -> RUNNING | the workflow returned an answer | `RESULT_STORE` |
| RUNNING -> SUCCEEDED | the answer is stored inline (at most 300 KB, `MaxAnswerRecordBytes`) | stays `RESULT_STORE` |
| -> FAILED | workflow exception (`INTERNAL_ERROR`), downstream-caused abstention or unstored bundle or audit (`DOWNSTREAM_*`; since repair 02 `SERVER_BUSY` when only local pool refusals caused it), answer contract or size failure; since Phase 11 repair 03 a model failure (`MODEL_FAILURE`, `MODEL_TRANSIENT_FAILURE`, `MODEL_TIMEOUT`, or `SERVER_BUSY` for a full model pool; section 5, P11-R1-08) | |
| QUEUED -> FAILED (the store's code, for example `DOWNSTREAM_FAILURE`, `SERVER_BUSY` or `CAPACITY_EXCEEDED`) | repair 01: the store refused the QUEUED -> RUNNING write. The workflow is not run, and the job has no `startedAt` | |
| -> TIMED_OUT (`WORKFLOW_TIMEOUT`) | the job's deadline passes (synchronous or asynchronous) while the **stored** record is not terminal. Since Phase 11 repair 21 this decision is overriding: it replaces any decision whose write has not landed, including a computed answer whose write was refused, and the worker's late result is dropped (below). Also written by shutdown for a job whose TIMED_OUT is already in force | |
| -> FAILED (`NOT_READY`) | repair 01: the service shut down before the job finished; since repair 02 also a job admitted after shutdown's pass, settled by its own request (section 13). Since Phase 11 repair 21 shutdown's decision is overriding like TIMED_OUT, unless TIMED_OUT is already in force (then the job is written TIMED_OUT); it is made before the running workflows are interrupted (below) | |
| -> CANCELLED | the service withdraws its own job (lost key race, or a failed key or job write; only a job it owns, section 7) | |

A worker starts only a job that is still QUEUED. A late result cannot overwrite a job that already timed out,
because every move is decided from the re-read state ([qs] `execute` comment; `ResilienceSpec` "timeout: a
synchronous query over its deadline is 504 WORKFLOW_TIMEOUT; the late result is dropped"). Since Phase 11 repair 21
a late result is also never written or reconciled while the deadline's TIMED_OUT, or shutdown's FAILED
`NOT_READY`, is in force and its write has not landed (below). No route lets a client
cancel a job. The stages are coarse. The workflow has no progress callback, so a RUNNING job shows only
`GRAPH_RAG_WORKFLOW` or `RESULT_STORE` ([r03] RISKS).

**Every admitted job reaches a terminal state (repair 01, review finding 2).** Before the repair, a job could
stay QUEUED or RUNNING until its 24 h TTL when its terminal write was refused ([rev1] finding 2). Now:

- **Watchdog for every job.** Each admitted job has a watchdog at its deadline. Synchronous jobs (15,000 ms
  locally) have one too, and asynchronous jobs (60,000 ms) keep theirs. The watchdog moves the job to TIMED_OUT
  when the stored record is not terminal, whatever the worker did ([qs] `deadlineReached`; `JobLifecycleSpec`
  "finding 2: the watchdog decides from the stored record; sync and async jobs whose result write keeps failing
  end TIMED_OUT"; R-M04, R-M05).
- **Reconcile.** A refused write of the job's decision in force (next bullet) is decided again later from the
  stored record. The same write is never repeated blind. The delays start at `reconcileBaseMs` (200 ms) and
  double up to `reconcileMaxMs` (30,000 ms). Reconciling stops when the job is terminal or absent, when more than
  the job TTL (24 h) has passed since the first refusal, or, since Phase 11 repair 21, when the decision was
  replaced: only the decision in force is reconciled, and a reconcile loop whose decision was replaced stops ([qs]
  `settle`, `reconcile`, lines 589 to 640; "finding 2: a refused terminal write is reconciled; ..."; R-M03).
  Shutdown's decisions are not reconciled; the shutdown pass writes each once. `/metrics` shows the jobs waiting
  in `scholarchain_jobs_reconciling`.
- **One decision in force per job (Phase 11 repair 21).** The rule, in the words of the code ([qs] class
  comment, lines 170 to 176; `decisions` and `claim`, lines 544 to 576): "before the deadline the first decision
  is in force, and it stands only if its write lands before the deadline; at the deadline TIMED_OUT replaces any
  decision whose write has not landed (shutdown's FAILED `NOT_READY` likewise, unless TIMED_OUT is already in
  force); once one of those two is in force no other decision is written or reconciled (the worker's late result
  is dropped). The one exception: a write already sent to the store when its decision is replaced can still land
  first." In detail:
  - the deadline's TIMED_OUT (the watchdog, or a synchronous waiter's own timeout) and shutdown's FAILED
    `NOT_READY` are overriding decisions. An overriding decision replaces a decision that is not; between two
    overriding decisions the first stays, so a job timed out before shutdown stays TIMED_OUT ([qs] `claim`, lines
    573 to 576, `compute` for an overriding decision, `putIfAbsent` for another);
  - any other decision (the worker's SUCCEEDED or FAILED, a cancellation) is in force only when no decision is;
    it stays in force until it lands, is released, or an overriding decision replaces it ([qs] lines 553 to 555);
  - a decision that is not in force writes the decision in force once more and is never reconciled in its own
    right ([qs] lines 557 to 558; `settle`, lines 596 to 614, which reconciles only when `inForce eq mine`);
  - a write already sent to the store when its decision is replaced can still land first; the store's
    conditional put orders it, and the replacing decision then finds the job terminal ([qs] lines 563 to 565;
    [jobstore] `move`);
  - the entry for a job goes when the job is seen terminal or is gone, when the decision does not apply to the
    stored record, or when its reconcile loop gives up at the job's TTL ([qs] lines 565 to 568).

  **Shutdown.** Shutdown's decision is claimed for every job left BEFORE the running workflows are interrupted
  (`WorkflowRunner.drain` runs `beforeInterrupt` before `shutdownNow`, [runner] lines 127 to 143) and again after
  the drain for the jobs whose workflows ended within the bound or never started; then one pass writes each job's
  decision in force, with no reconcile ([qs] `shutdown`, lines 685 to 718). So an interrupted worker's result
  (typically FAILED `DOWNSTREAM_TIMEOUT`, its graph call cut short) is dropped, and a job whose deadline's
  TIMED_OUT is in force is written TIMED_OUT, not FAILED `NOT_READY` ([qs] lines 692 to 698).

  **Why (P11-WO-05b, R4-1).** Before repair 21 every refused terminal decision had its own reconcile loop, and
  the loop that ran first after the store recovered decided the state: in the full run P11-WO-05b one job ended
  FAILED `DOWNSTREAM_TIMEOUT` after the waiter had answered 504 `WORKFLOW_TIMEOUT` ([qs] lines 561 to 563;
  [p11wo05b] line 1648; section 19, item 33).

  **Tests** (`P11Repair21Spec`, 5 tests, new in repair 21): R21-1 (the watchdog's TIMED_OUT is recorded even
  when the store recovers just as the worker's late FAILED write retries), R21-2 (the same for the waiter's own
  timeout), R21-3 (a worker result still unrecorded at the deadline loses to TIMED_OUT), R21-4 (shutdown records
  the deadline's TIMED_OUT that is still being reconciled, not FAILED `NOT_READY`) and R21-5 (shutdown's FAILED
  `NOT_READY` is recorded even when the interrupted worker's FAILED write is attempted first) ([p11spec21] test
  titles). Before the fix all 5 failed ("Failed: Total 5, Failed 5, Errors 0, Passed 0", [p11before21] line 75);
  after it they pass in the repair gate ("0 failed, 0 ignored, 5 total", [p11gate21] line 42). Each test drives the
  store with a `RecoveryGate` that lets the status the old code could record wrongly land first, so the result
  does not depend on which reconcile thread runs first ([p11spec21] class comment). R21-1, R21-2 and R21-3 also
  assert that the same-key replay is 504 `WORKFLOW_TIMEOUT` with `Idempotency-Replayed: true`, as the first answer
  said ([p11spec21] lines 136 to 139 and 179 to 181); R21-4 and R21-5 use asynchronous queries and assert the
  stored job only. Not tested: that the `decisions` map is empty after jobs end ([p11rev3] gate condition G2).

  **Changed behaviour for the human to confirm.** An answer computed before the deadline whose job write has not
  landed at the deadline now always ends TIMED_OUT; a TIMED_OUT or `NOT_READY` decision is final for the client
  even if the worker's own outcome arrives later ([p11rev3] opening paragraph and MANUAL ACTION REQUIRED; [p11rr21]
  ASSUMPTIONS, "per the agent's summary"). Section 18 lists it.
- **Split schedulers (repair 02, review round 2 LOW 9).** Deadlines and reconciles run on two separate
  schedulers, `services-watchdog` and `services-reconcile`, with 2 threads each (`timerThreads`, default 2). A
  slow reconcile, which does store I/O, therefore never delays a deadline. Both remove a cancelled timer from their
  queue at once (`setRemoveOnCancelPolicy(true)`) ([runner] `schedule`, `scheduleReconcile`; [qs] `reconcile`;
  `HardeningSpec` "LOW 9: a slow reconcile never delays a deadline; cancelled timers leave the queue"; R2-M20,
  R2-M21). Before repair 02, one watchdog thread did both.
- **Refused start.** A refused QUEUED -> RUNNING write fails the job with the store's typed error. The workflow is
  not run ("finding 2: a refused job start fails the job with the store's typed error (never QUEUED)"; R-M06).
- **Admission latch.** The worker waits for the creation decision at most the asynchronous deadline, and the
  decision is always signalled, even when creation throws ([qs] `start`; "finding 8: a failure between admission
  and the decision never leaves a worker blocked"; R-M16).
- **Limit.** A store that refuses writes for longer than the job TTL leaves the job non-terminal ([rr01] RISKS).
  The watchdogs and the reconcile schedule are in-process state, and a restart loses them. **(code reading)** With
  the in-memory store of this phase, a restart also loses the jobs themselves.

**`GET /v1/jobs/{jobId}`** returns `jobId`, `queryId`, `state`, `stage`, `createdAt`, `updatedAt`, `startedAt`,
`finishedAt`, `resultUrl` (set only on SUCCEEDED), and `error` (`{code, message}` or null) (`job-response.json`).
A job ID that is not `job-` plus 8 to 64 of `[0-9A-Za-z]` is 400 `INVALID_ID`. An absent job, an expired job
(TTL 24 h, `jobTtlSeconds`) or another caller's job is 404 `JOB_NOT_FOUND`.

**The job TTL outlives the deadline (repair 03, review round 3 R3-6).** A settings check now refuses a job TTL that
is not longer than the asynchronous deadline plus a margin of 60 s (`jobTtlSeconds * 1000 > asyncDeadlineMs +
JobTtlMarginMs`, "jobTtlSeconds must exceed asyncDeadlineMs plus 60 s (a job must not expire while it runs or
before its outcome can be read)"). With the local 60,000 ms asynchronous deadline, the shortest accepted job TTL is
121 s; the default is 24 h ([settings] `problems`, `JobTtlMarginMs`). Before repair 03 a TTL of 60 s was accepted
with an asynchronous deadline of up to 600,000 ms, so a RUNNING job's item could expire mid-run and its result be
lost ([rev3] R3-6). service-engineer chose the margin to cover two reconcile rounds at the 30 s maximum delay
([rr03] Assumption 4). `ReviewRound3Spec` "R3-6: the job TTL must exceed the async deadline plus the margin;
retention at least the TTL" refuses 60 and 120 s and accepts 121 s with the 60 s deadline (R3-M39). The existing
`HardeningSpec` retention test now uses a 180 s job TTL instead of 60 s ([rr03]; checked with `diff` against the
repair-03 baseline copy).

**`GET /v1/jobs/{jobId}/result`** ([reads] `JobsService.result`):

| Job state | Answer |
|---|---|
| SUCCEEDED | 200 with the stored `AnswerResponse` JSON |
| FAILED, TIMED_OUT | the stored error code and status (for example 502 `DOWNSTREAM_FAILURE`, 504 `WORKFLOW_TIMEOUT`); **`retryable: false`**, no `Retry-After`; the stored message plus `FinalFailureSuffix` (repair 02) |
| CANCELLED | 409 `JOB_CANCELLED`, "the query was cancelled" plus `FinalFailureSuffix`; `retryable: false`, no `Retry-After` (repair 02) |
| QUEUED, RUNNING | 409 `JOB_NOT_FINISHED`, `Retry-After: 1` |

**A finished job's failure is final (repair 02, item a).** Asking for the same job's result again can never change
the answer, so since repair 02 the route answers a FAILED, TIMED_OUT or CANCELLED job with `retryable: false`, no
`Retry-After`, and a message that ends with:

> `; this job's failure is final: submit a new query (with a new Idempotency-Key if one was used)`

([reads] `JobsService.result`; [qs] `finalFailure`, `FinalFailureSuffix`; `HardeningSpec` "item a: the result of a
FAILED job is final: retryable false, no Retry-After, a new-query hint", which asserts 502 `DOWNSTREAM_FAILURE`,
`retryable: false`, no `Retry-After` and the suffix; R2-M23). Before repair 02 this route answered with the
code's `retryable` and `Retry-After: 2` (pass 2, section 19, item 9). The route is still not a replay: it sends no
`Idempotency-Replayed` header.

Tests: `QueryApiSpec` "asynchronous query: 202 job reference, job states and timestamps, then the result" and
"asynchronous job not finished: the result is 409 JOB_NOT_FINISHED, the job RUNNING"; `ResilienceSpec` "timeout:
an asynchronous job over its deadline is TIMED_OUT by the watchdog"; `UnitSpec` "JobStore follows the QueryJob
contract ..."; the nine `JobLifecycleSpec` tests (repair 01); the `HardeningSpec` tests named above (repair 02).
Mutation M08 answered an asynchronous query with 200, and the spec caught it ([mut03]).

**Storage contract.** The contract of the two tables is in [r02] "Contract summary" and in [`storage.md`](storage.md)
section 6.4. In short: `QueryJob` is keyed by `jobId`, has schema `query-job-v1` and a TTL `expiresAt` between
60 s and 30 days. `IdempotencyKey` is keyed by `scopedKey`, has schema `idempotency-key-v1` and a TTL between
60 s and 7 days.

## 9. Evidence API

Source: [reads] `EvidenceService`.

- **`GET /v1/evidence/{evidenceId}`** returns one core `EvidenceItem` as its wire JSON (`Contracts.write`). It
  carries its provenance (`schemaVersion`, `sourceDataset`, `sourceVersion`, `sourceRecordId`, `inputPath`,
  `ruleVersion`, `runId`, `outputPath`, `counters` and `textHash`), plus `sourceUri`, `graphPath` or `chunkId`,
  and compact `text` (`evidence-response.json`). A malformed ID is 400 `INVALID_ID`. An ID the service has not
  indexed for this caller is 404 `EVIDENCE_NOT_FOUND`.
- **Scoped to the caller (repair 01, review finding 9).** The lookup goes from evidence ID to bundle, from the
  bundle to its query, from the query to its job, and from the job to its principal ([reads]
  `EvidenceService.item`). Another caller's evidence is 404 `EVIDENCE_NOT_FOUND`, like an unknown ID. When two
  callers' queries cite the same evidence ID, each caller reads it from their own bundle (`LifecycleSpec` "finding
  9: GET /v1/evidence/{id} is scoped to the caller (bundle -> query -> job -> principal)"; R-M17). Once the job's
  24 h TTL has passed, the evidence is also 404 by ID, because the principal check goes through the job ([rr01]
  Assumption 3; the job read treats an expired job as absent, [jobstore] `read`).
- **Local retention of bundles (repair 02, review round 2 finding 2).** `EvidenceBundle` has no TTL in the
  storage-api contract. The services-local store now removes each bundle one job TTL (24 h) after it was written
  ([comp] `localRetentionSeconds`; [memkv]). The bundle is written after its job was created, so its job has
  expired by then, and every route that reaches it answers 404 once the job has expired. Before repair 02 bundles
  were never removed and could fill the store (pass 2, section 19, item 15). A durable store keeps the contract
  TTLs ([rr02] Assumption 2). `HardeningSpec` "finding 2: local retention removes evidence bundles and audit
  records one job TTL after they were written; a full store recovers and readiness shows it" (R2-M06).
  **(code reading)** `GET /v1/evidence/{evidenceId}` reads the caller's index, then the bundle, then the bundle's
  job, and answers 404 `EVIDENCE_NOT_FOUND` when the bundle is gone or the job absent; `/v1/queries/{queryId}/evidence`
  and `/v1/explain/{queryId}` read the job first (404 `QUERY_NOT_FOUND`). The answer after expiry is 404 either
  way. Since repair 04 the [memkv] class comment states this read order per route ([rr04] "Orchestrator addition"
  row; [reads] `EvidenceService.item`, `ofQuery`, `ExplainService.audit`; section 19, item 21, closed).
- **Retention is validated (repair 03, review round 3 R3-6).** The composition computes the local retention map
  (`ServiceComposition.localRetention`: bundle and audit tables, each the job TTL) and refuses to build when any
  retention is shorter than the job TTL: "local retention must be at least jobTtlSeconds (evidence and audit
  records must outlive their job)" ([comp] `localRetention`, `retentionProblems`, `build`). `ReviewRound3Spec`
  "R3-6: a sweep forced just before the job expires leaves the result, explain and evidence answering 200" uses
  the default 24 h TTL and forces a sweep 2 s before the job expires: the job result, explain, query evidence and
  evidence item all answer 200, and the bundle and audit record are still stored; 3 s later explain is 404 and the
  sweep removes both (R3-M40, R3-M41; [rr03] R3-6 row). This is the test that review round 3 found missing.
- **`GET /v1/queries/{queryId}/evidence`** returns the whole `EvidenceBundle` of one of the caller's finished
  queries. A query that is still QUEUED or RUNNING is 409 `JOB_NOT_FINISHED`. A finished query with no bundle is
  404 `EVIDENCE_NOT_FOUND`. An unknown query, or another caller's query, is 404 `QUERY_NOT_FOUND`.
- **Integrity.** A stored bundle is read only when its record hashes to its stored `contentHash`; otherwise the
  answer is 500.
- **Evidence index.** The `EvidenceBundle` table is keyed by bundle only. The service therefore keeps an
  in-process, bounded `(principal, evidenceId) -> bundleId` index (100,000 entries by default,
  `evidenceIndexEntries`; the most recent entry per caller wins). The index is filled when a job SUCCEEDS,
  including a job whose terminal write was reconciled later ([qs] `EvidenceIndex`, `execute`; `JobLifecycleSpec`
  "finding 2: a refused terminal write is reconciled; ..." reads a cited evidence item with 200). It is lost on
  restart. A durable index needs a storage table ([r03] Assumption 7 and BLOCKED-ON OWNER).

Tests: `LifecycleSpec` "full query-to-evidence lifecycle: answer, bundle, every cited evidence item, explain,
graph" (over real HTTP on an ephemeral port, [r03] gate bullets), "missing evidence: unknown IDs are 404,
malformed IDs 400, unknown queries 404", and "finding 9: ..." (repair 01). P10-WO-03 mutations M07 (evidence ID not
validated) and M09 (evidence not indexed) were caught ([mut03]), and so was R-M17 (lookup not scoped).

## 10. Explain and audit API

Source: [reads] `ExplainService`, `ExplainView` (schema `services-explain-v1`).

`GET /v1/explain/{queryId}` reads the stored audit record. The record is rag's `QueryAudit` in the
`QuerySession` table; the service checks its content hash. The response holds these fields:

- `plan` and `plannerFailure`;
- `retrievalModes`, `stagesExecuted`, `graphTemplates` and `graphCalls` (template, rows, truncated, elapsed,
  outcome);
- `prompts` (ID and sha256 only, never prompt text);
- `models` (stage, task, model ID, prompt ID, schemas, attempts, success);
- `evidenceIds` (bundle, graph, semantic);
- `scoreComponents` (fusion policy, weights, per-item channel and score);
- `verification` (abstention, counts, per-claim status, evidence IDs, reasons);
- `counters` (tokens, model calls, attempts, retries, graph calls, rows read, store faults, total latency,
  `cacheHits`);
- `stageLatencyMs`;
- `versions` (rules, schemas, metrics, graph run ID, active source version, graph element run IDs);
- `answerHash`;
- `"hiddenReasoning": "not recorded and not returned"`.

The audit format has no field for hidden reasoning, and none is returned (course requirement "Do not return
hidden chain-of-thought", [prompt]).

The query must belong to the caller (404 `QUERY_NOT_FOUND` otherwise). A query with no audit yet that is not
terminal is 409 `JOB_NOT_FINISHED`.

**Local retention of audit records (repair 02).** The services-local store removes each `QuerySession` audit
record one job TTL (24 h) after it was written, or at its own `expiresAt` if that is earlier (the store takes the
earlier of the two, [memkv] `expiryFor`; the report gives the audit TTL as 30 days, not checked here). The explain route
reads the job first, so it answers 404 `QUERY_NOT_FOUND` once the job has expired, before the record is removed
([comp] `localRetentionSeconds`; [reads] `ExplainService.audit`; [rr02] Assumption 2). A durable store keeps the
contract TTL. Since repair 03 the composition refuses a retention shorter than the job TTL, and `ReviewRound3Spec`
shows explain answering 200 after a sweep forced just before the job expires (section 9). Review round 3 records
that this local retention shortens the 30-day audit contract to 24 h in the in-memory store; that is part of R3-7,
for the human (section 18; [rev3] R3-7).

**Fields that are not available** ([r03] RISKS; [reads] `ExplainView`):

- no "metadata filters" and no "indexes queried": rag's audit has no field for them;
- `cacheHits` is always 0;
- the score weights are fixed descriptive strings, not computed values;
- no semantic gap note: a degraded semantic retrieval shows in the answer summary ("No semantic context: ..."),
  not here, where `retrievalModes=graph` looks the same as no semantic hits (section 21.9; Phase 13b Part B).

## 11. Graph exploration

Source: [explorer]. Exploration runs only through rag's fixed, parameterized template set (`GraphTemplates`, run
by rag's `BoundedGraph`). No query text is built in the services, and `FixtureGraph` refuses any text that is not
one of those templates (`PortsSpec` "FixtureGraph answers only rag's fixed templates ...").

**`GET /v1/graph/nodes/{nodeId}`**

| Node ID | Answer |
|---|---|
| researcher ID | 200 with `label: "Researcher"` and properties `displayName`, `normalizedName`, `identityConfidence`, `resolutionPolicyVersion` |
| work ID | 200 with `label: "Work"` and properties `title`, `year`, `authorCount` |
| institution, topic, venue, mention, chunk or snapshot ID | 422 `UNSUPPORTED_NODE_TYPE` |
| any other text | 400 `INVALID_ID` |
| valid but absent | 404 `NODE_NOT_FOUND` |

Every 200 node response also carries `runId` and a link to its neighbours (`node-response.json`).

**`GET /v1/graph/nodes/{nodeId}/neighbors`** is served for researcher nodes only; other node types get 422. Each
parameter may appear at most once, and an unknown parameter is 400.

| Parameter | Values | Default |
|---|---|---|
| `direction` | `in`, `out`, `both` | `both` |
| `depth` | 1..3 (`MaxDepth`) | 1 |
| `limit` | 1..200 (`MaxLimit`) | 50 |
| `edgeTypes` | comma-separated subset of `COAUTHORED_WITH`, `AUTHORED`, `HAS_TOPIC`, `AFFILIATED_WITH`, `PUBLISHED_IN`; only `COAUTHORED_WITH` and `AFFILIATED_WITH` are served, and the other three are 422 `UNSUPPORTED_EDGE_TYPE` | `COAUTHORED_WITH,AFFILIATED_WITH` |
| `window` | a configured window label (local: `1960-1995`, `1996-2009`, `2010-2029`) | none (all windows) |
| `cursor` | opaque, from a previous `nextCursor` | none |

**Walk.** The exploration is a bounded breadth-first walk:

- `COAUTHORED_WITH` is undirected, so it is walked in every direction whatever `direction` says;
- `AFFILIATED_WITH` is read out of researchers, at depth 1 only, and not when `direction=in`;
- with a `window`, the walk uses the `CoauthorEdges` template; without one, it uses `CoauthorContext`.

**Bounds**, all from [settings]:

- the whole exploration runs under `explorerTimeoutMs`, which is `max(1000, 2 x neptune.queryTimeoutMs)` and
  10,000 ms with the local configuration (since repair 01, the case-class default is also 10,000 ms);
- the exploration runs on the service's bounded downstream pool (`timedThreads`, 256). When that pool is full, the
  answer is 503 `SERVER_BUSY` with `Retry-After: 1` ([explorer] `withDeadline`; code reading for this route).
  Since repair 02 (LOW 5), a template call inside the walk that the pool refuses is counted as well: when there
  were refusals and no failure, the answer is 503 `SERVER_BUSY`, "the service was too busy to reach the graph",
  `Retry-After: 1`, not 502 ([explorer] `failure`; code reading for this route);
- at most `explorerMaxCalls` = 16 template calls, counting the start-node check;
- at most `explorerMaxVisited` = 500 visited nodes;
- frontiers are sent in batches of 100;
- each call is bounded by rag's row, list and timeout limits, and each graph call by the services graph budget of
  section 13 (4,500 ms since repair 02).

When any bound is hit, `truncated` is true. A timeout is 504 `DOWNSTREAM_TIMEOUT`, and a failing graph is 502
(`GraphApiSpec`, `ResilienceSpec` "graph exploration timeout is 504 DOWNSTREAM_TIMEOUT; a failing graph is 502").
An open graph breaker answers at once with 503 `DOWNSTREAM_UNAVAILABLE` (`ResilienceSpec` "finding 3: a hung
graph opens the graph breaker ..." asserts this in under 500 ms).

**Order and cursoring.** Items are sorted by depth, edge type, source, heaviest first (`jointPublicationCount`),
then target and edge ID. Duplicates are removed. `total` is the number of items before paging. The cursor is
base64url of `v1|<offset>|<digest>`, and the digest covers every other parameter. A cursor is therefore valid only
for the same node, direction, depth, limit, edge types and window. Anything else is 400 `INVALID_CURSOR`, and so is
a cursor longer than 200 characters or a negative offset (code reading, [explorer] `offsetOf`). Paging is
stateless: each page runs the bounded walk again and slices it. `nextCursor` is null on the last page
(`GraphApiSpec` "cursor pagination: pages cover every item exactly once; a cursor is valid for its query only").

**Cursor cap (repair 01, review finding 10).** The offset is capped at `total`, and the page end is computed in
`Long`, so no offset can overflow. A cursor whose offset is at or beyond `total`, up to `Int.MaxValue`, gives 200
with an empty `items` list, `nextCursor: null` and the same `total` ([explorer] `neighbors`; `GraphApiSpec`
"finding 10: a cursor offset near Int.MaxValue gives an empty last page, never a negative cursor"). Before the
repair, such an offset produced a negative `nextCursor` that the next call refused with 400. The first mutation run
of R-M18 survived, and the targeted test was then changed (section 16).
Each item gives the neighbour (`nodeId`, `label`, `displayName`, `depth`) and its `edge`: `type`, `from`, `to`,
`edgeId`, `jointPublicationCount`, `firstYear`, `lastYear` and `runIds`. The response echoes the query and
`bounds` (`maxDepth` 3, `maxLimit` 200) (`neighbors-response.json`).

## 12. Health, readiness and metrics

Sources: [routes], [ops], [comp].

| Endpoint | Auth | Meaning | Body |
|---|---|---|---|
| `GET` or `HEAD /healthz` | open | liveness: the process serves HTTP; always 200 | `{"status":"UP"}`; `HEAD`: no body |
| `GET` or `HEAD /readyz` | open | readiness (Phase 11 repair 03, P11-R1-09): 200 `READY` when every check passes; 200 `DEGRADED` when every required check passes and an optional one does not; 503 `NOT_READY` when a required check fails | 200: `status` and `checks` (`name`, `ok`, `required`); 503: the same plus `traceId` and `requestId` (repair 01); no values; `HEAD`: same status and headers, no body |
| `GET /metrics` | `metrics:read` | Prometheus text, version 0.0.4 | counters and gauges below |

A bodyless `GET` or `HEAD` probe is answered on the front pool, so it never waits behind API requests. `HEAD` is
answered since repair 03 (section 3). A probe can wait behind 64 or more stalled connections on the main port; the
optional probe listener avoids that when clients cannot reach its port (section 3, residual risk R3-2).

**Readiness verdict (Phase 11 repair 03, P11-R1-09).** Every check is `{name, ok, required}` ([ops] `Check`, line
44). `Readiness.of` gives `NOT_READY` (503) when a required check fails, else `DEGRADED` (200) when any check
fails, else `READY` (200) ([ops] `enum Readiness` and `Readiness.of`, lines 49 to 60; [routes] `readyz`, lines 161
to 172). Required: `runtime-data`, `token-source`, `workers`, `store-capacity`, `breaker-graph` and
`breaker-key-value`. Optional (`required: false`): `breaker-semantic` and `breaker-model`, the breakers named in
`QueryRuntime.optionalBreakers` ([qs] line 77; [ops] `readiness`, lines 84 to 87). `Operations.ready` is true for
`READY` and `DEGRADED` ([ops] line 92).

- **This supersedes the Phase 10 readiness rule for the semantic breaker.** Before the repair, any refusing
  breaker, the semantic one included, made `/readyz` 503 `NOT_READY` ([p11rev1] P11-R1-09; [p11rr03] P11-R1-09).
  On P11-R1-09 the human chose "Stay ready (Recommended)". The record says: "service-engineer changes `/readyz` to
  stay 200 and report the semantic dependency as degraded while graph answers work; required dependencies (graph,
  job store) still give 503. This supersedes the Phase 10 readiness rule for the semantic breaker only"
  ([p11run-status], "Human decisions in the repair loop"). Tests ([p11spec03]): "P11-R1-09: only the semantic
  breaker open: /readyz is 200 DEGRADED, graph answers still work", "P11-R1-09: the graph breaker open
  (required) is 503 NOT_READY even with the semantic one open too", "P11-R1-09: the key-value (job store) breaker
  open (required) is 503 NOT_READY" and "P11-R1-09 unit: the readiness verdict of required and optional checks".
  Before the fix the first of these failed ([p11before03] line 47).
- **The model breaker is optional by service-engineer's choice, not by a human decision.** The human decision
  above names the semantic breaker only. service-engineer's reasoning: only `POST /v1/query` needs the model; the
  model is one external service shared by every task, so failing readiness "would pull every task for an outage a
  restart cannot fix"; queries instead fail fast with a retryable 503 `MODEL_TRANSIENT_FAILURE` ([p11rr03] P11-R1-08
  (c); [qs] `optionalBreakers` comment, lines 63 to 76). The report flags this for human review: "Model breaker
  optional for readiness (DEGRADED, 200); the human can make it required by removing "model" from
  QueryRuntime.optionalBreakers" ([p11rr03] ASSUMPTIONS 1 and MANUAL ACTION REQUIRED). [p11spec03] "P11-R1-08 (c):
  repeated model failures open the model breaker: calls fail fast with 503 MODEL_TRANSIENT_FAILURE and never reach
  the model; /readyz stays 200 DEGRADED" asserts 200 `DEGRADED`, `breaker-model` false, and a graph node route
  still 200.

**Readiness checks**, in this order (`readiness-response.json`, changed in repair 02 and in Phase 11 repair 03):

- `runtime-data`: the fixtures loaded and passed their sha256 check;
- `token-source`: the token source is available;
- `workers`: the worker pool is running, and the service is not shutting down (repair 01);
- `store-capacity` (repair 02, review round 2 finding 2): the in-memory store is not fuller than
  `storeReadyFillPercent` (90 %), where fill is the fuller of items over `storeMaxItems` and accounted bytes over
  `storeMaxBytes`. The check first runs the store's periodic sweep when one is due (`maintain`), so a store that
  gets no writes still recovers as items expire ([comp] `storeHasRoom`; [memkv] `fill`, `maintain`;
  `HardeningSpec` "finding 2: local retention removes ..." shows 503 with `store-capacity` false when full, and 200
  again after the TTL has passed; R2-M07, R2-M08). Only `/readyz` uses this check. The `/v1` routes are gated on
  the runtime data and shutdown only ([comp] `acceptsWork`), so a store above 90 % still serves reads and
  accepts writes until a write does not fit (503 `CAPACITY_EXCEEDED`, section 13) (code reading);
- `breaker-graph`, `breaker-key-value`, `breaker-semantic` and, since Phase 11 repair 03, `breaker-model`: the
  breaker is **not refusing calls** (repair 01, review finding 1). It is refusing while it is OPEN within its open
  interval (5,000 ms), and while it is HALF_OPEN with its one trial call in flight. A HALF_OPEN breaker with no
  trial in flight is passing, because the next call would pass ([ops] `readiness`; [res]
  `CircuitBreaker.refusing`). A refusing `breaker-graph` or `breaker-key-value` makes readiness `NOT_READY`; a
  refusing `breaker-semantic` or `breaker-model` makes it `DEGRADED` (above).

**A trial is never lost.** A trial whose caller is interrupted, or which the local pool cannot start, is given
back (`release`), so the next call becomes the trial. A trial that is never resolved at all is reclaimed after its
lease, `max(breakerOpenMs, 2 x timeout + 1000)`. Since repair 02 that is 10,000 ms for the graph breaker (graph
timeout 4,500 ms) and 5,000 ms for the key-value and semantic breakers (2,000 ms) ([qs] `breaker`). Since Phase 11
repair 03 the model breaker is built with `modelTimeoutMs`, so its lease is `max(5,000, 2 x 10,000 + 1,000)` =
21,000 ms ([qs] `breaker`, lines 43 to 49, and `modelBreaker`, line 53; arithmetic, code reading). Before repair
01, an interrupted trial kept the breaker refusing until restart while `/readyz` stayed 200 ([rev1] finding 1).
`ResilienceSpec` "finding 1: an interrupted half-open trial is given back; the next call is the trial" and
"finding 1: readiness is false while a breaker refuses calls; a lost trial is reclaimed" (R-M01, R-M02).

**A stale release cannot admit a second trial (repair 02, review round 2 LOW 10).** Each admitted call holds a
ticket: 0 when admitted while CLOSED, else the generation of the half-open trial it is. `release(ticket)` gives a
trial back only when it is the current trial. A trial reclaimed after its lease and released late can therefore no
longer clear a newer trial's flag ([res] `CircuitBreaker.admit`, `release`; `HardeningSpec` "LOW 10: a stale
trial's release after a lease reclaim cannot admit a second trial"; R2-M22). The review rated this record only and
"unreachable in practice" ([rev2] finding 10).

**The 503 body (repair 01, review finding 11).** A 503 readiness answer carries `traceId` and `requestId`, the
same values as the `X-Trace-Id` and `X-Request-Id` headers, as every error body does. Its fields are `status`
(`NOT_READY`), `checks`, `traceId` and `requestId`. It is not the five-field error body of section 5: it has no
`error`, `message` or `retryable` field ([routes] `readyz`; `OperationsSpec` "a fixture that fails verification
keeps the service live but not ready"; R-M19). The 200 body, `READY` or, since Phase 11 repair 03, `DEGRADED`, has
neither field ([routes] lines 169 to 171; `readiness-response.json`). Since Phase 11 repair 03 every check in
both bodies also carries `required` (P11-R1-09).

All checks are cheap in-process checks and none calls an external service ([ops] `Operations` comment). Until the
runtime data is loaded, `/healthz` is 200, `/readyz` is 503, and every `/v1` route is 503 `NOT_READY` (`OperationsSpec`
"health and readiness distinction: live while loading, ready only once the runtime data is loaded"; mutation M04).
A fixture that fails verification keeps the service live but not ready (`OperationsSpec` "a fixture that fails
verification ..."). **(code reading)** `Startup.compose` loads the fixtures before the server starts, because
`loadInBackground` defaults to false. A process started by `Main` is therefore ready from its first request when
the load succeeds. Tests use background loading to show the loading state.

**Metrics** ([ops] `prometheus`). The labels are route ID, status, dependency and logical table ID only, never a
raw path, an ID or user text (`OperationsSpec` "metrics: authenticated, counters by route ID and status only, no
IDs or config values"):

- `scholarchain_http_requests_total{route,status}`
- `scholarchain_http_request_duration_ms_sum{route}`
- `scholarchain_workflows_running`
- `scholarchain_workflows_queued`
- `scholarchain_workflow_capacity`
- `scholarchain_circuit_open{dependency}` (1 only in the OPEN state, not while HALF_OPEN)
- `scholarchain_circuit_openings_total{dependency}`
- `scholarchain_store_items{table}`, for QueryJob, IdempotencyKey, QuerySession and EvidenceBundle
- repair 01 gauges ([comp]): `scholarchain_jobs_reconciling` (refused job writes waiting to be decided again),
  `scholarchain_sync_waits` (synchronous queries holding an HTTP worker) and `scholarchain_store_purged` (items
  removed by TTL sweeps and, since repair 02, by local retention)
- repair 02 store gauges ([comp]): `scholarchain_store_fill_percent` (the fuller of items and bytes, whole
  percent, rounded down), `scholarchain_store_bytes` (accounted bytes held) and `scholarchain_store_capacity_bytes`
  (the byte cap). The retention test reads `scholarchain_store_fill_percent 100` from a full store

`/metrics` needs a token: service-engineer chose this, and it is for the human at the gate ([run-status] P10-WO-03
note). `OperationsSpec` "health checks do not expose secrets or configuration values, and need no token" checks
that the probes expose no secret or configuration value.

## 13. Timeout, retry, circuit-breaker and queue policy

Sources: [settings] (`ServiceSettings`, `GraphBudget`, `StoreBudget`, `ServiceSettings.from`), [res], [runner],
[host], [main], [qs], [comp] and [memkv]. The values "from config" are those of [localconf]. Check G prints the
defaults and derivations. Rows marked "repair 02" changed in service-engineer's repair 02 ([rr02] "Changes for
the docs pass", checked against the code).

| Item | Rule | Local value |
|---|---|---|
| Synchronous deadline | `operations.synchronousDeadlineMs`, copied unchanged; a value outside 100..120,000 refuses startup (Phase 11 repair 03, P11-R1-10; below); covers queue wait plus workflow. When it passes: 504 `WORKFLOW_TIMEOUT`, job TIMED_OUT, worker interrupted. Since repair 01, a watchdog at the same deadline also decides from the stored record (section 8) | 15,000 ms |
| Asynchronous watchdog | `min(600,000, 4 x sync deadline)`, from creation to a terminal state; then TIMED_OUT when the stored record is not terminal | 60,000 ms |
| Graph port call (repair 02, human decision "No retry on timeout (Recommended)") | one budget for the whole guarded call, `GraphBudget.of`: `neptune.queryTimeoutMs` minus a margin of `max(10 ms, a tenth)` = 5,000 − 500 = 4,500 ms. The first attempt may use all of it. **A timed-out attempt is never retried** and counts once against the graph breaker (`retryTimeouts = false`). A failed attempt is retried only when it failed fast: the budget left after the backoff must be at least half of the graph timeout (2,250 ms locally), and each retry's timeout is the smaller of the graph timeout and what is left of the budget, so a guarded call never outlasts 4,500 ms ([res] `Guard`; [qs] `graphGuard`). At most `graphAttempts` attempts, a fixed services default of 3 that no longer reads `operations.maxWorkflowRetries`. `ServiceComposition` refuses settings whose budget is not below rag's timeout. rag's `BoundedGraph` still runs each template call under `neptune.queryTimeoutMs` | 4,500 ms budget; at most 3 attempts, fast failures only |
| Key-value and semantic port calls | `kvTimeoutMs` per attempt; unchanged in repair 02: a timed-out attempt is retried, and there is no whole-call budget | 2,000 ms |
| Retries | reads only (key-value `get`, `batchGet` and `query`; vector `describe`, `get` and `query`; object `get`, `head` and `list`; graph `run`); writes never. Key-value and semantic attempts `readAttempts` = `1 + operations.maxWorkflowRetries`, computed in `Long` and saturated to `Int`; a value outside 0..2 refuses startup (Phase 11 repair 03, P11-R1-10; below); graph attempts `graphAttempts` (above). Backoff 20 ms doubling, at most 200 ms; no retry while the breaker is OPEN or the caller is interrupted | 3 attempts each |
| Circuit breakers | one each for graph, key-value and semantic, and since Phase 11 repair 03 one for the model (next row). 5 consecutive failures open it; open for 5,000 ms; then one HALF_OPEN trial, whose success closes it and whose failure reopens it. A refused call never reaches the port. A non-retryable store answer (NotFound, ConditionFailed, Invalid, LimitExceeded) counts as a success. Since repair 01, every acquired call is resolved exactly once: an interrupted caller, or a call the local pool refuses, releases the trial without counting a success or a failure. Since repair 02, only the current trial can be released (ticket). An unresolved trial is reclaimed after its lease, `max(breakerOpenMs, 2 x timeout + 1000)` (section 12) | 5 / 5,000 ms; lease graph 10,000 ms, key-value and semantic 5,000 ms, model 21,000 ms |
| Model calls (Phase 11 repair 03, P11-R1-08 (c)) | every language model call goes through `GuardedModel`, built per request, with its own breaker `model`, its own bounded pool `modelThreads` (apart from the port pool `timedThreads`) and its own monitor. Each call runs on that pool, never on the workflow worker, for at most the smaller of `modelTimeoutMs` and the time left until the model deadline ([res] `GuardedModel`, lines 379 to 440, `limitMs` at line 408; [qs] `guardedModel`, lines 111 to 113). The model deadline is the job's deadline minus a margin of `min(200 ms, a tenth of the time left)` (`ModelDeadlineMarginMs` = 200), so the workflow records a model timeout itself before the watchdog times the job out ([qs] lines 747 to 749 and 821 [were 644 to 646 and 718]). A call past that deadline, refused by the open breaker, timed out, refused by a full pool, interrupted, or that threw, returns a fixed `ModelError.Unavailable` to rag, so rag does not retry it. A `Refused` reply and every response count as breaker successes; `Transient` and `Unavailable` count as failures; a timeout counts as a failure; an interrupted or pool-refused call releases its ticket. rag's structured-call policy owns the attempts, so a `Transient` error is retried by rag and each attempt passes the guard ([res] `GuardedModel` comment). Answers: section 5. Settings checks: `modelTimeoutMs` 100..600,000 and `modelThreads` from `workers` to 4,096 ([settings] lines 205 to 206 [were 204 to 205]). Both are fixed services defaults, because config-v1 has no model timeout key ([settings] class comment, lines 90 to 97 [were 89 to 96]; [p11rr03] ASSUMPTIONS 4) | `modelTimeoutMs` 10,000 ms; `modelThreads` 128 ([settings] lines 134 to 135 [were 133 to 134]); margin 200 ms |
| Reconcile of refused job writes (repair 01; Phase 11 repair 21) | first delay `reconcileBaseMs`, doubling, at most `reconcileMaxMs`; until the job is terminal or absent, or the job TTL has passed. Since Phase 11 repair 21 only the job's decision in force is reconciled; a loop whose decision was replaced stops, and shutdown's decisions are not reconciled (section 8; [settings] `reconcileBaseMs` comment) | 200 ms doubling to 30,000 ms |
| Shutdown (repair 01; Phase 11 repair 21) | idempotent. `/v1` answers 503 `NOT_READY` at once, and readiness is false. Workflow tasks not yet started are cancelled; running ones get `shutdownDrainMs`, then are interrupted. Every job of this process still QUEUED or RUNNING then moves to FAILED (`NOT_READY`) in one pass, without reconcile, or, since Phase 11 repair 21, to TIMED_OUT when the deadline's TIMED_OUT is already in force. Since repair 21 shutdown's decision is made before the running workflows are interrupted (`WorkflowRunner.drain`'s `beforeInterrupt`) and again after the drain, so an interrupted worker's late result is dropped (section 8). In-flight HTTP exchanges get `min(2,000 ms, shutdownDrainMs)` before the listener closes; the watchdog stops last | drain 10,000 ms; HTTP grace 2,000 ms |
| Graph exploration | `max(1000, 2 x neptune.queryTimeoutMs)` overall; 16 calls; 500 nodes; runs on the downstream pool below | 10,000 ms |
| Workflow queue | `workers` = `operations.maxConcurrentLlmCalls`, copied unchanged; a value outside 1..64 refuses startup (Phase 11 repair 03, P11-R1-10; below), plus `queueCapacity` 32 waiting. Admission takes a permit before anything is written; when full: 429 `QUEUE_FULL`, nothing written | 4 + 32 |
| Synchronous waits (repair 01) | at most `maxSyncWaits` synchronous queries hold an HTTP worker at once, strictly fewer than `httpThreads` (a settings check refuses `maxSyncWaits >= httpThreads`). Beyond it: 429 `QUEUE_FULL`, `Retry-After: 2` (from `RetryHints` since repair 03), nothing written. Since repair 02 only a query that starts a workflow takes a permit; a same-key replay takes none (section 6) | 12 of 16 |
| HTTP pools (repair 01; repair 02) | front pool `frontThreads` (queue 1,024, idle threads end after 60 s): the JDK reads request lines and headers there; it answers bodyless `GET` and, since repair 03, `HEAD` probes and hands every other request on without reading a body. Work pool `httpThreads` with `httpQueue` waiting exchanges; beyond that, 503 `SERVER_BUSY`, `Retry-After: 1`. No caller-runs. Listener backlog 64. Settings check `frontThreads` 2..512 | 64 front; 16 workers, 64 waiting |
| Queue wait (repair 02) | an exchange that waited longer than `httpQueueWaitMs` when a worker takes it is answered 503 `SERVER_BUSY`, `Retry-After: 1`, instead of being run. Settings checks: `2 x httpQueueWaitMs <= httpMaxRequestSeconds`, and `httpQueueWaitMs + max(syncDeadlineMs, explorerTimeoutMs) < httpMaxResponseSeconds` (10 + 15 = 25 s < 120 s locally) | 10,000 ms |
| Probe listener (repair 02; repair 03) | optional, `SCHOLARCHAIN_SERVICES_PROBE_PORT`; own executor of 4 threads (queue 1,024), backlog 16; bodyless `GET` and `HEAD` `/healthz` and `/readyz` only. Since repair 03: bind address `SCHOLARCHAIN_SERVICES_PROBE_HOST` (default the main host); a probe port equal to the main port (other than 0) refuses startup; bound before the main port, and a bind failure of either listener refuses startup with a fixed reason and leaves nothing bound (section 3) | off unless set |
| Downstream pool, `TimedPool` (repair 01) | every port call and the graph exploration run on one bounded pool of `timedThreads` daemon threads, with no queue. A call beyond the bound is refused at once (`Rejected`) and never started, so calls that ignore an interrupt cannot grow the thread count without bound. A refused port call is "local capacity exhausted" and does not count against the breaker. Since repair 02 (LOW 5) it is counted as trouble (`DownstreamMonitor.rejected`): a store refusal answered directly is 503 `SERVER_BUSY`, and an abstention it causes is FAILED `SERVER_BUSY`. A refused exploration is 503 `SERVER_BUSY` | 256 threads |
| Timers (repair 02) | deadlines and reconciles on two schedulers, `timerThreads` each, cancelled timers removed at once (section 8) | 2 + 2 threads |
| In-memory store cap (repair 01; repair 02) | at most `storeMaxItems` items and `storeMaxBytes` accounted bytes over all tables, the loaded fixture items included. Accounted bytes are the item's bytes plus `ItemOverheadBytes` (256) per item. Since repair 02 the byte cap is `StoreBudget.bytes(Runtime.maxMemory)` = `min(512 MiB, max heap / 8)`; before, a fixed 512 MiB. The 256 bytes and the eighth are estimates, not measured heap ([rr02] Assumption 3). A write that does not fit, after a sweep when something has expired, is `LimitExceeded("MemoryStoreCapacity")`, which becomes 503 `CAPACITY_EXCEEDED`, `Retry-After: 30`. Readiness `store-capacity` is false above `storeReadyFillPercent` (section 12). Not changed in repair 03; review round 3 R3-7 is for the human (section 18) | 500,000 items or min(512 MiB, heap / 8); not ready above 90 % |
| TTL sweep and local retention (repair 01; repair 02) | a sweep removes every item whose expiry is `<= now` (epoch seconds). The expiry is the item's TTL attribute in the tables that have one (QueryJob, IdempotencyKey, QuerySession, EntityLinkCache), or, since repair 02, the local retention when that is earlier: EvidenceBundle and QuerySession items expire one job TTL (24 h) after they were written ([comp] `localRetentionSeconds`). Items are kept in an expiry-ordered index, so a sweep visits only expired items, and a capacity refusal with nothing expired does not sweep. A sweep runs at most once per 60 s of the store clock, started by a write or, since repair 02, by a readiness check; and at once before a capacity refusal when some item has expired. Since repair 03 (review round 3 R3-8) one sweep removes at most `maxSweepRemovals` expired index entries (`DefaultMaxSweepRemovals`, 10,000), so a write or readiness check holds the store's lock for a bounded time; when expired entries remain, the store marks a backlog, and the next write or readiness check sweeps at once instead of waiting for the interval, until the backlog is gone ([memkv] `sweep`, `maybeSweep`). Since repair 03 the composition also refuses a local retention shorter than the job TTL (section 9). Items in other tables without a TTL are never evicted. An expired item not yet swept is still returned, and readers treat it as absent | sweep at most every 60 s, at once while a backlog remains; at most 10,000 per sweep; retention 24 h |
| Body size | `maxBodyBytes` | 64 KiB |
| JDK server properties (repair 02) | `sun.net.httpserver.maxReqTime`, `maxRspTime` and `idleInterval` from `httpMaxRequestSeconds`, `httpMaxResponseSeconds` and `httpIdleSeconds` (`HttpHost.jdkLimitProperties`); `Main.main` sets them after composing and before `start`, because the JDK reads them once, when its first server is created. `HardeningSpec` "LOW 7: the queue wait is bounded below the JDK request timer; Main sets the JDK limits from the settings" checks the list `jdkLimitProperties` returns; that `Main` sets them is code reading. No test sets them, so the tests do not run with them | 30 / 120 / 30 s |
| TTLs | job 24 h; idempotency key 24 h, never longer than its job. Since repair 03 a settings check refuses a job TTL that is not longer than the asynchronous deadline plus 60 s (`JobTtlMarginMs`; section 8) | 24 h / 24 h; job TTL > 120 s required locally |

**Out-of-range operations values refuse startup (Phase 11 repair 03, P11-R1-10).** Before the repair,
`ServiceSettings.from` clamped `operations.synchronousDeadlineMs`, `operations.maxConcurrentLlmCalls` and
`operations.maxWorkflowRetries` silently, so the effective value differed from the configured one with no
violation and no log line ([p11rev1] P11-R1-10). Now `from` copies the three values unchanged ([settings] lines
274 to 279 [were 273 to 278]), and `problems` refuses an out-of-range value with fixed text that names the
setting, its configuration key and the allowed range, never the value ([settings] lines 148 to 207 [were 147 to
206]):

| Configuration key | Range | Problem text |
|---|---|---|
| `operations.synchronousDeadlineMs` | 100..120,000 | "syncDeadlineMs (operations.synchronousDeadlineMs) 100..120000" |
| `operations.maxConcurrentLlmCalls` | 1..64 | "workers (operations.maxConcurrentLlmCalls) 1..64" |
| `operations.maxWorkflowRetries` | 0..2 | "operations.maxWorkflowRetries 0..2 (readAttempts is one more)" |

`ServiceComposition.build` returns "service settings: " followed by the problems joined with "; " and builds no
runtime ([comp] lines 237 to 241 [were 236 to 240]); `Main` logs one `startup_refused` line with that reason and
exits 2 ([main] lines 148 to 151). core's `ConfigValidator` checks only the lower bounds ([settings] `from`
comment, lines 257 to 269 [were 256 to 268]). The other settings checks still apply to an accepted value: [p11spec03] "P11-R1-10: the boundary values are
accepted unchanged" uses a synchronous deadline of 100,000 ms, not 120,000, with the comment "a 120 s deadline is
refused by the httpMaxResponseSeconds rule". Tests ([p11spec03]): "P11-R1-10: each out-of-range operations value
is a startup violation naming the key and range, never the value" and the boundary test; before the fix the first
failed with "operations.synchronousDeadlineMs=1/4/2 accepted: Vector()" ([p11before03] line 59). On the
repair-03 tree, test-engineer's adversarial test `P11ConfigSpec` "P11-21j OBSERVATION ... ServiceSettings.from
clamps out-of-range operations values instead of refusing them" still pinned the clamped values and failed;
[p11rr03] routed its inversion to test-engineer ([p11vr03] lines 96 and 663; [p11rr03] BLOCKED-ON OWNER).
test-engineer's P11-REPAIR-08 inverted it ([p11rr08] TASK 2: "21j: values copied unchanged, startup refused via
ServiceComposition.build and Startup.compose ..."): the test is now "P11-21j (service-engineer P11-REPAIR-03 guard):
out-of-range operations values are copied unchanged and refused at startup, naming the key and range, never the
value" ([p11cfg] lines 418 to 493). In P11-WO-05's full run `P11ConfigSpec` finished "0 failed, 0 ignored, 16
total" and the adversarial suite "Passed: Total 1263, Failed 0" ([p11wo05] lines 2329 and 2430; docs review
P11-D1-02, [p11drev1]).

Each request gets its own `DownstreamMonitor` (since Phase 11 repair 03 a second one for its model calls; [qs]
`ragPorts`), and the breakers are shared. The case-class defaults of the derived
values equal what `ServiceSettings.from(config)` (used by `Startup`) derives for the local configuration on the
running JVM: `graphTimeoutMs` 4,500 ms since repair 02 (1,480 ms after repair 01, 5,000 ms before),
`explorerTimeoutMs` 10,000 ms, and, since repair 02, `storeMaxBytes` from `Runtime.maxMemory` ([settings] class
comment). `ResilienceSpec` "finding 3: a whole graph call (its budget) ends strictly before rag's per-template
timeout" asserts the graph and explorer equalities, and that a composition with `graphTimeoutMs` equal to rag's
timeout is refused. `HardeningSpec` "finding 2: the byte cap is derived from Runtime.maxMemory under a ceiling"
covers the byte cap (R2-M10, caught on its rerun, section 16).

**The graph-timeout decision (repair 02).** Repair 01 split rag's 5 s into 3 attempts of 1,480 ms. Review round 2
finding 3 found the cost: a healthy template slower than about 1.48 s failed, each slow call counted 3 failures,
and two slow calls opened the shared graph breaker ([rev2] finding 3). The human chose "No retry on timeout
(Recommended)": "one attempt of about 4.5 s; a timeout is not retried and counts once against the breaker; only
fast transient failures are retried" ([run-status], "Human decisions, review round 2"). The code does that (table
above). Tests: `HardeningSpec` "finding 3: a timed-out graph attempt is not retried and counts once against the
breaker" (R2-M11, caught on its rerun), "finding 3: fast transient graph failures are retried inside the budget; a
slow failure is not" (R2-M12), and "finding 3: one graph call of about 4.5 s, inside rag's 5 s; graph attempts do
not depend on operations.maxWorkflowRetries" (R2-M13, R2-M14). `ResilienceSpec` "finding 3: a hung graph call
times out inside rag's timer and counts against the graph breaker" now runs with `breakerFailures = 1`, because one
hung call counts one failure ([rr02] finding 3 row). **(code reading)** With 5 consecutive failures to open, five
slow graph calls in a row now open the graph breaker, not two.

**Readers of `operations.maxWorkflowRetries`** (review round 2 finding 3 (d) asked about them; [rr02] "Changes for
the docs pass"; checked with `git grep` over tracked and untracked files on 2026-11-15, `docs/agent-runs/`
excluded):

- core: `ConfigModel.scala` (the field), `ConfigSchema.scala` (`operations.maxWorkflowRetries`, an integer) and
  `ConfigValidator.scala` (at least 0);
- services: `ServiceSettings.from`, for the key-value and semantic `readAttempts` only; `services-local.conf`
  (`maxWorkflowRetries = 2`). Since repair 02 no graph setting reads it; `HardeningSpec` sets it to 0 and asserts
  graph attempts 3 and `readAttempts` 1;
- tests and fixtures: core `ConfigFixtures`, `ConfigResolverSpec`, `HoconDocumentParserSpec`,
  `StorageLoadConfigSpec`, `LocaleSpec` (the environment name `SCHOLARCHAIN_OPERATIONS_MAX_WORKFLOW_RETRIES`); spark
  `local-sample-application.conf`; services `HardeningSpec`;
- documentation: this document and `README.md` (the config example).

No main code in rag, storage, hadoop, entity-resolution or spark reads the field by name, and infra and scripts do
not name it. **(code reading)** rag's `RagSettings.configDigest` is `Hashing.textHash` of the whole configuration
JSON, so a change of this value changes that digest, which rag records in the query run ID ([ragsettings]
`from`; [ragwf] line 219). That is an indirect use the report does not list ("None in rag",
[rr02]); it is the same effect run-status records for P10-WO-01's new key (section 19, item 22).

**Not changed, rag-owned (optional).** rag's `BoundedGraph` runs template calls on an unbounded cached thread pool
(rag `GraphTemplates.scala` line 266). Its `withTimeout` catches `NonFatal`, which excludes
`InterruptedException` (line 285). The services treat an interrupt there as "no outcome", and the watchdog or
shutdown settles the job ([rr01] RISKS and BLOCKED-ON OWNER, optional, for rag-engineer). Both were checked by
reading rag's source.

**Read amplification** ([r03] RISKS). rag's `RunScopedStore` makes up to 3 attempts (`Attempts = 3`, rag
`RunScopedStore.scala` line 40). Each of those attempts can be retried 3 times by the services `Guard`. A logical
read can therefore make up to 9 port calls.

Tests: `ResilienceSpec`, 15 tests. Ten were there before repair 01: the synchronous and asynchronous timeouts,
downstream failure of graph and key-value, the breaker (end to end and as a unit), bounded retries, a retried
transient failure, the exploration timeout, and the bounded queue. Repair 01 added five: two for the half-open
trial and readiness (finding 1), two for the graph budget and a hung graph (finding 3), and one for the bounded
downstream pool (finding 12). Repair 02 renamed the two graph tests and changed the hung-graph test (above).
`CapacitySpec`, 6 tests (new in repair 01): busy HTTP workers with probes still answered and 503 `SERVER_BUSY`; the
bounded synchronous waits (429, nothing written); the `maxSyncWaits` settings check; TTL deletion for `expiresAt <=
now`, by a sweep at most every 60 s of store time (title extended in repair 02), with tables without a TTL kept;
the capacity cap with a sweep that frees room; and a full store answering `POST /v1/query` with 503
`CAPACITY_EXCEEDED` and `Retry-After: 30`. `HardeningSpec`, 20 tests (new in repair 02), covers the repair 02 rows
of the table: the front pool, the probe listener, the queue wait, the store cap, retention and readiness, the graph
budget, local refusals, the shutdown race, the timers and the stale release. P10-WO-03 mutation M03 (synchronous
wait without a deadline) was caught ([mut03]). The repair 01 mutations for this section are R-M01, R-M02, R-M07 and
R-M10 to R-M14, R-M20 and R-M21 ([mutr01]); the repair 02 mutations are R2-M01 to R2-M14 and R2-M18 to R2-M22
([mutr02]; section 16). `ReviewRound3Spec`, 13 tests (new in repair 03), covers the repair 03 rows: `HEAD` probes,
the probe-port checks and bind failures, the local graph refusal, the one `Retry-After` table, the job TTL margin
and retention, and the sweep cap ("R3-8: one sweep removes at most maxSweepRemovals items; the next call continues
at once", with a cap of 10 and 25 expired items, 10, 20 and then all 25 removed after three calls). The repair 03
mutations are R3-M26 to R3-M43, plus the reruns of R2-M02, R2-M13 and R2-M14 on the final files ([mutr03];
section 16).

## 14. Runtime data: fixtures and provenance

Source: [source] (provenance record), [fxload], [semfx], [memkv].

- **Source dataset and version.** The frozen Phase 7 Spark sample run `run-9e35908d2405e70f02d7e11b7fb56137`,
  `snapshot-2026-11-05`, graph policy `coauthor-v1` (producer spark-engineer, P7-WO-02b).
- **Input path.** `modules/storage/src/test/resources/fixtures/p7-wo-02b/run-9e35908d2405e70f02d7e11b7fb56137/`.
  The files were copied byte for byte with `cp -p` on 2026-11-15.
- **Output path.** `modules/services/src/main/resources/fixtures/p7-wo-02b/`: 17 files, 8 Neptune CSV layouts and
  9 JSON-lines tables including the semantic summaries, 2,324,852 bytes in total (check H).
- **Transformation.** None. The services do not copy the affiliation-edges, researcher-uncertainty,
  work-topic-links, `PUBLISHED_IN` and `Venue` files or the two manifests, because the rag workflow never reads
  them ([source]).
- **Rules.** `services-fixture-load/2` (`FixtureGraph`, `MemoryKeyValueStore`) and `services-semantic-load/1`
  (`MemoryVectorIndex`, `MemoryObjectStore`; rag `TemplateRenderer`, the local hash embedder at dimension 256)
  ([fxload] line 58; [semfx] line 188). P11-REPAIR-14 changed the fixture rule from `/1` to `/2`: each key-value
  item now carries its record's `schemaVersion`, read from the line's `provenance.schemaVersion`
  (`FixtureLoader.itemSchemaVersion`, [fxload] lines 71 and 299), where it used to carry the table's current
  writer version. Only a line whose `provenance` has no `schemaVersion` falls back to that writer version. A
  blank or non-string version, a version the table's contract cannot read, or a line without `provenance`
  fails the load ([p11rr14] FILES MODIFIED and ASSUMPTIONS 1 and 2). All 1,619 vendored lines carry their
  version, each the v1 version of its table, so the fallback is never taken with the shipped fixtures ([p11rr14]
  VALIDATION RESULTS).
- **Checks.** The sha256 of each file is pinned in the loaders and checked at load time. A differing file fails
  the load, and the service stays not ready (fail closed; `PortsSpec` "a tampered fixture fails the load"). Each
  file is limited to 1 MiB and 5,000 rows. All 17 listed sha256 values match the files (check H).
- **Counters** ([source]; [r03] VALIDATION RESULTS; the earlier probe log `p10-wo-03/probe-1.log` shows 631, 750
  and 1,619, from before the semantic wiring):
  - 631 nodes (205 + 86 + 239 + 101);
  - 750 relationships (360 + 220 + 50 + 120);
  - 1,619 key-value items plus the active-run pointer;
  - 368 semantic summaries, vectors and context objects.

  `PortsSpec` "fixture provenance: pinned sha256 equal SOURCE.txt, loader counters equal the listed rows" asserts
  the counters.
- **Load log line.** At load time the service logs `{"event":"fixture_load","rule","runId","sourceVersion","nodes",
  "relationships","items","semanticRule","semanticSummaries","semanticObjects"}` ([comp]).

**Mode.** Both startup modes use these in-memory ports. `ServiceComposition` has no live adapter path, so a
`deployed` process would also serve fixture data, if its authentication were not a stub (section 4). The
physical names of the two runtime tables are fixed local names: `scholarchain-local-query-job` and
`scholarchain-local-idempotency-key` (`ServiceComposition.DefaultRuntimeTables`, [comp]). config-v1 has no key
for them yet (section 18).

## 15. Dependency graph

The build edge is `services.dependsOn(core, rag)` ([build] line 209). `build.sbt` is unchanged in Phase 10
(check M). There is no `services -> storage` edge: every `org.scholarchain.storage` import in
`modules/services/src` is `storage.api` (check M). storage-api reaches services through rag (`rag ->
storageApi`). The HTTP server is the JDK module `jdk.httpserver` (D1). JSON is ujson from upickle, which `core`
already declares ([build] line 134); services reaches it through `core`.

```text
services ──> rag ──> storageApi ──> core
    └──────────────────────────────> core
services also uses: JDK jdk.httpserver (com.sun.net.httpserver)

inside services:  api (Routes, Views) ──> app (QueryService, JobsService, EvidenceService,
                  ExplainService, GraphExplorer, Operations) ──> storageApi port traits
                  resilience (Guard, CircuitBreaker, TimedPool, DownstreamMonitor) wraps the ports
                  ports (MemoryKeyValueStore, FixtureGraph, SemanticFixtures) wired only in ServiceComposition
```

The rag code the services call ([r03] item 4): `CollaborationWorkflow.answer`, `GraphTemplates`, `BoundedGraph`,
`LocalLanguageModel`, `TemplateRenderer`, `LocalHashEmbedder`, `QueryAudit`.

## 16. Tests and mutation runs

**Gate run of record** ([vr04]): the tree after repair 04, service-engineer's only full run in that repair, which
passed the first time. It was run as `sbt -batch check` ([rr04] COMMANDS RUN), with the exit status appended as
the last line.

- per project, in log order: 886 (core), 88, 43, 682 (681 passed, 1 skipped), 118 (services), 168, 292, 267, 1176
  (lines 2310 to 2318), and the meta-build `VersionLedgerSpec` 93 (line 2326). The core, services and
  `VersionLedgerSpec` labels match the sums of the per-spec lines by package; the others are not labelled here.
  The order differs from the repair-03 log; the totals other than services are the same (check C);
- sum 3,813, 0 failed, 0 errors, 1 skipped. The 1 skipped test predates Phase 10 ([rr01] TEST RESULTS);
- `[success] Total time: 898 s (0:14:58.0), completed Nov 15, 2026, 3:30:30 PM` (line 2319), "Recorded passing
  gate" (line 2333), `SBT_CHECK_EXIT=0` (line 2334). The log has 2,334 lines, 0 `[error]` lines and no
  `BindException` line, as [rr04] TEST RESULTS states.
- The saved copy and service-engineer's target copy have the same sha256, `925b3a8b...899a` (check K), as the
  report and the orchestrator state ([rr04] TEST RESULTS and "Orchestrator verification").
- **The tree the gate ran on is the tree described here.** Repair 04 saved its sha256 lists as files ([rr04]
  FILES CREATED): `baseline-sha256.txt` (73 files, before the repair), `pre-mutation-sha256.txt`,
  `post-mutation-sha256.txt` and `final-sha256.txt` (74 files each). The last three are the same file (one
  sha256, `3435f711...6e02`). `repair03-final-vs-baseline.diff` (the start tree is the repair-03 final tree),
  `pre-vs-post-mutation.diff` and `pre-mutation-vs-final.diff` each hold the single line `TREE-IDENTICAL`, and
  `baseline-vs-final.diff` names the 7 files in `changed-files.txt`: the main files `ServiceComposition.scala`,
  `QueryService.scala`, `HttpHost.scala` (comment) and `MemoryKeyValueStore.scala` (comment), the test files
  `ReviewRound3Spec.scala` and `TestKit.scala`, and the new `ReviewRound4Spec.scala` (check U). When pass 5
  replayed section 20 on 2026-11-15, all 74 entries of `final-sha256.txt` matched `modules/services` (check U), as
  the orchestrator also found ([rr04] "Orchestrator verification"). The `diff -rq` of the repair-04 baseline copy
  against today's tree names the same 7 files (check B), and `local/` is unchanged.

The SHA256SUMS of the 100 copied repair-04 evidence files all verify (check D).

**The repair-03 gate run (history).** [vr03], service-engineer's only full run in repair 03: 3,808 tests, 0
failed, 1 skipped, services 113; `[success] Total time: 882 s (0:14:42.0), completed Nov 15, 2026, 2:38:38 PM`
(line 2317); `SBT_CHECK_EXIT=0` (line 2332); 2,332 lines ([rr03] gives 2,325, section 19, item 24); sha256
`ab98dc6b...61b36` (checks C and K). Its four sha256 lists (72, 73, 73, 73 entries; the last three one file,
`47b4388f...d091`) and two `TREE-IDENTICAL` comparisons are saved; on today's tree 67 of the 73 `final-sha256.txt`
entries match and 6 differ, the 6 existing files repair 04 changed (check R). The 110 copied repair-03 evidence
files verify (check D). The extracted JDK source (`jdk17-src/`, one file, third-party) was not copied into the
repository evidence ([rr03] FILES CREATED and "Orchestrator verification"), so the JDK reading behind the R3-2 bind
fix cannot be re-checked from the repository.

**The repair-02 gate run (history).** [vr02], service-engineer's third full run in repair 02: 3,795 tests, 0
failed, 1 skipped, services 100; `[success] Total time: 899 s (0:14:59.0), completed Nov 15, 2026, 1:36:28 PM`
(line 2310); `SBT_CHECK_EXIT=0` (line 2325); 2,325 lines; sha256 `a83eb160...7fb0b` (checks C and K). The 114
copied repair-02 evidence files verify (check D).

**The two failed full runs of repair 02 (history, recorded evidence).** Both are kept beside the repair-02 gate log.
What the logs show (check P):

| Log | End | Failed project line | Specs listed as failed | `BindException` lines |
|---|---|---|---|---|
| [vr02f1] `sbt-check-1-network-outage.log` (2,536 lines) | `SBT_CHECK_EXIT=1`; `[error] Total time: 757 s (0:12:37.0), completed Nov 15, 2026, 1:00:08 PM` | `[error] Failed: Total 1142, Failed 4, Errors 0, Passed 1138` | 4 adversarial specs: `P7AffiliationAdversarialSpec`, `SparkEndToEndAdversarialSpec`, `SparkIdentityAdversarialSpec`, `P7LoaderContentionSpec` | 8 |
| [vr02f2] `sbt-check-2-stale-host-address.log` (2,716 lines) | `SBT_CHECK_EXIT=1`; `[error] Total time: 743 s (0:12:23.0), completed Nov 15, 2026, 1:18:45 PM` | `[error] Failed: Total 1106, Failed 7, Errors 0, Passed 1099` | the 4 above plus `SparkGraphAdversarialSpec`, `P7VectorMetadataSpec`, `P7ExportToLoaderSpec` | 14 |

Each `BindException` line reads `java.net.BindException: Can't assign requested address: Service 'sparkDriver'
failed after 16 retries (on a random free port)!`. In both logs the other eight project lines are `Passed` lines,
services `Passed: Total 100` among them; the meta-build `VersionLedgerSpec` line (`Total 93`) does not appear,
because the run stopped at the failed project. The sha256 of both logs match [rr02] TEST RESULTS (check D covers them through
SHA256SUMS).

The cause is recorded, not shown by these logs. The orchestrator wrote that the first failure came during "the same
host network outage, not a code defect" (the agent had stopped on "Can't reach the API server ... (ENOTFOUND)").
For the second it wrote that "the Mac had changed networks (IPv6 prefix `2601:240` → `2601:243`), and at 13:06
the hostname still resolved to the old address, which was no longer on any interface", found "with read-only
commands". It also wrote that the passing third run "supports the host-address diagnosis: no code or config changed
between the second and third runs" ([run-status], repair 02 entries). service-engineer reported "no SPARK_LOCAL_IP,
no workaround" for the second run ([rr02] TEST RESULTS). This document makes no further claim about the cause.

**Earlier full checks**, all ending `SBT_CHECK_EXIT=0` (check C): 3,677 tests after P10-WO-01 ([v01]); 3,695 after
P10-WO-02 ([v02]); 3,752 after P10-WO-03 ([v03]; services 57, `[success] Total time: 904 s`); 3,775 after repair 01
([vr01]; services 80, `[success] Total time: 897 s`, sha256 `eabd2e9d...b09ec`); 3,795 after repair 02 ([vr02];
services 100); 3,808 after repair 03 ([vr03]; services 113). Repair 01 added 23 services tests (57 to 80), repair
02 added 20 (80 to 100), repair 03 added 13 (100 to 113), repair 04 added 5 (113 to 118), and none of them changed
a test count outside services.

**Phase 11 services count (P11-REPAIR-DOCS-4; not a full check).** P11-REPAIR-14's gate log is a targeted gate,
not a full `sbt check`. It has `services/test` "Passed: Total 140, Failed 0, Errors 0, Passed 140" ([p11vr14] line
54). Its per-spec lines sum to 140: the 14 specs of the table below with the same counts (118), plus
`P11Repair03Spec` 18 (P11-REPAIR-03) and `P11Repair14Spec` 4 (P11-REPAIR-14); `ContractExamplesSpec` passes 3 of 3
([p11vr14] line 17). The same gate log ends `GATE_EXIT=1` on two adversarial tests owned by test-engineer
("Failed: Total 185, Failed 2", line 848; [p11rr14] TEST RESULTS). The table below and the "Gate run of record"
above still describe the Phase 10 tree; no full `sbt check` figure for the Phase 11 tree is claimed here.

**Phase 11 full run, before code repair round 2 (P11-REPAIR-DOCS-5; docs review P11-D1-06, [p11drev1]).** The
orchestrator's P11-WO-05 is the first full `sbt check` of the Phase 11 tree that passed: it ran from
2026-11-16T14:20:14Z to 14:37:28Z ([p11wo05end]) and its log ([p11wo05], 2,446 lines, 0 `[error]` lines, no
`BindException` line) has a project line "Passed: Total 140, Failed 0, Errors 0, Passed 140" (line 2429), the
adversarial line "Passed: Total 1263, Failed 0" (line 2430), the meta-build "Passed: Total 93" (line 2438) and
`SBT_CHECK_EXIT=0` (line 2446). The orchestrator labels the project lines (services 140) and gives 4,066 tests, 0
failed ([p11run-status] row P11-WO-05). That run is **before code repair round 2** (P11-REPAIR-17 to -21), so it
is not the run of record for the final Phase 11 tree.

**Phase 11 services count after P11-REPAIR-21 (P11-REPAIR-DOCS-6).** The services module now has 145 tests: the
140 above plus `P11Repair21Spec` 5 (`test(` count in the source, check C). Evidence:

- the repair-21 gate (a targeted gate, not a full `sbt check`): `P11Repair21Spec` "0 failed, 0 ignored, 5 total"
  (line 42), services "Passed: Total 145, Failed 0, Errors 0, Passed 145" (line 61), the adversarial API subset
  "Passed: Total 16, Failed 0" (line 86), `GATE_EXIT=0` (line 88) ([p11gate21]). Code review round 3 notes that the
  two 20-run load runs of repair 21 ran before the final scalafmt rewrite of `QueryService.scala` and
  `P11Repair21Spec.scala`, so only this gate run covers the final bytes of repair 21 ([p11rev3] P11-R3-05);
- the full run P11-WO-05b, before P11-REPAIR-21 (2026-11-16T16:18:29Z to 16:36:40Z, [p11wo05bstart],
  [p11wo05bend]): services "Failed: Total 140, Failed 1, Errors 0, Passed 139" (line 2519), the one failure being
  `ReviewRound4Spec` R4-1 (line 1648), and `SBT_CHECK_EXIT=1` (line 2525) ([p11wo05b]; section 19, item 33). Not a
  pass;
- the full run P11-WO-06, after P11-REPAIR-21 (2026-11-16T20:17:57Z to 20:36:13Z, [p11wo06start], [p11wo06end]):
  `P11Repair21Spec` "0 failed, 0 ignored, 5 total" (line 1674), services "Passed: Total 145, Failed 0, Errors 0,
  Passed 145" (line 2518), adversarial "Passed: Total 1267, Failed 0" (line 2519), the meta-build "Passed: Total
  93" (line 2527), "Recorded passing gate" (line 2534) and `SBT_CHECK_EXIT=0` (line 2535); the log has 2,535 lines,
  0 `[error]` lines and no `BindException` line (check X). The orchestrator gives 4,103 tests, 0 failed
  ([p11run-status] row P11-WO-06). It ran **before code repair round 3**: P11-REPAIR-22 (storage) and P11-REPAIR-23
  (services comments only) changed code after it ([p11run-status] repair round 3 rows; [p11rr23] VALIDATION
  RESULTS: "CODE IDENTICAL" in all 4 files after stripping comments), so it is not the run of record for the final
  tree.
- the full run P11-WO-07, the run of record for Phase 11, on the final code tree after code repair round 3
  (2026-11-16T20:57:55Z to 21:15:59Z, [p11wo07start], [p11wo07end]): `P11Repair21Spec` "0 failed, 0 ignored, 5
  total" (line 1678), services "Passed: Total 145, Failed 0, Errors 0, Passed 145" (line 2520), adversarial
  "Passed: Total 1267, Failed 0" (line 2522), "Recorded passing gate" (line 2537) and `SBT_CHECK_EXIT=0` (line
  2538); the log has 2,538 lines, 0 `[error]` lines and no `BindException` line ([p11wo07]). The orchestrator
  gives 4,105 tests, 0 failed, and the same code-diff sha256 at the start and after the run ([p11run-status] row
  P11-WO-07; [p11wo07diff]). P11-WO-05 and P11-WO-06 predate later repairs.

The per-spec table below still lists the 14 Phase 10 specs (118); the Phase 11 specs are `P11Repair03Spec` 18,
`P11Repair14Spec` 4 and `P11Repair21Spec` 5 (check C).

**Services tests per spec** (118; [vr04] per-spec lines; the `test(` counts in the sources agree, check C):

| Spec | Tests | Change in repair 01 | Change in repair 02 | Covers (course required test, [prompt]; review findings) |
|---|---|---|---|---|
| `HardeningSpec` | 20 | | new (repair 03: two tests edited, below) | round 2 findings 1 (front pool, probe listener, probe port), 2 (sweep cost, byte cap, retention and readiness), 3 (graph budget, no retry on timeout), 4 (new-key suffixes), LOW 5, LOW 7 (queue wait, JDK limits), LOW 8, LOW 9, LOW 10; items a, b, c |
| `ReviewRound4Spec` | 5 | | (new in repair 04) | round 4 R4-1 (watchdog-ended sync timeout: 504 and a new key; shutdown's own cancellation still 503; a watchdog cancellation during shutdown with a failed job read: a new key), R4-2 (failed job read after a watchdog-ended timeout: a new key; outside a timeout: the same key, then the answer) |
| `ReviewRound3Spec` | 13 | | (new in repair 03; one test edited in repair 04) | round 3 R3-3 (sync-timeout wording, failed job read; since repair 04 the failed-read test expects "new key"), R3-1 (`HEAD` probes), R3-2 (equal ports and probe host, two bind failures), R3-4 (local graph refusal), R3-5 (one table, direct answers; three tests), R3-6 (TTL margin and retention, forced sweep), R3-8 (sweep cap) |
| `ResilienceSpec` | 15 | +5 | two titles changed; hung-graph test uses `breakerFailures = 1` | timeout and downstream failure; breakers; retries; queue; half-open trial and readiness (finding 1); graph budget and a hung graph (finding 3); bounded downstream pool (finding 12) |
| `QueryApiSpec` | 11 | | expired-key test rewritten | successful synchronous query; asynchronous path; invalid JSON; invalid fields; unsupported constraint; idempotent repeated request (sync, async, expired key purged by the sweep); request and trace IDs; 404 and 405 |
| `JobLifecycleSpec` | 9 | new | file changed (finding 4 tests, [rr02] cites lines 66 and 132) | reconcile and watchdog (finding 2, three tests); same-key replay of failed and cancelled jobs, ambiguous key write (finding 4, three tests); job ID taken (finding 7); admission latch (finding 8); graceful shutdown (finding 12) |
| `PortsSpec` | 8 | | | in-memory store semantics; template-only graph; fixture provenance; fail closed |
| `UnitSpec` | 8 | title and import check changed | | paths, IDs, error model, parsing, capabilities, neighbour parameters, route table, routes do not embed retrieval (with the storage-api import rule, section 2) |
| `AuthSpec` | 7 | | | unauthorized request; scopes; no token in output; constant time; local placeholder; deployed mode |
| `CapacitySpec` | 6 | new | one title extended | probes and `SERVER_BUSY`, sync-wait bound, settings check (finding 5); TTL sweep, capacity cap, 503 `CAPACITY_EXCEEDED` (finding 6) |
| `GraphApiSpec` | 6 | +1 | | nodes, bounds, depth, cursoring; cursor cap (finding 10) |
| `OperationsSpec` | 4 | assertions added | expected readiness body gains `store-capacity` | health and readiness distinction; failed fixture, with the 503 `traceId` and `requestId` (finding 11); no secrets; metrics |
| `ContractExamplesSpec` | 3 | +1 | | request examples valid; every response example compared, 13 comparisons asserted; write mode fails by design (finding 11; section 17) |
| `LifecycleSpec` | 3 | +1 | | full query-to-evidence lifecycle with fakes; missing evidence; evidence scoped to the caller (finding 9) |

The repair 02 column lists the spec files that differ from the repair's baseline copy
(`verification/p10-repair-02/baseline-src/`, compared with `diff -rq` on 2026-11-15), plus the test titles that
changed. `TestKit.scala` also changed. Repair 02 removed no test.

Repair 03 changed two test files, compared with `diff -rq` against `verification/p10-repair-03/baseline-src/` on
2026-11-15 (check B): the new `ReviewRound3Spec.scala` and `HardeningSpec.scala`. In `HardeningSpec` no title
changed and no test was removed. The retention test now uses a job TTL of 180 s instead of 60 s (60 s is refused
since R3-6), and the item b test no longer loops over every code comparing `errorOf` with `Downstream.retryAfter`
(section 5).

Repair 04 changed three test files, compared with `diff -rq` against `verification/p10-repair-04/baseline-src/` on
2026-11-15 (check B): the new `ReviewRound4Spec.scala`, `ReviewRound3Spec.scala` (the R3-3 failed-read test now
expects the R4-2 wording; its title gained "says a retry needs a new Idempotency-Key (R4-2)"), and `TestKit.scala`
(`running(..., syncWaitGraceMs)`). `syncWaitGraceMs` is a test seam, not a setting: a defaulted `RuntimeInputs`
field, 0 in service, that `Main` never sets; the R4-1 tests use 30 s so that only the watchdog can end the wait in
time ([rr04] R4 seam row; [comp] `RuntimeInputs` comment; [qs] class comment; check V).

**Phase 10 tests in other modules:**

- `ApiTokenReferenceSpec` (core), 19 tests. Before the change, test compilation failed with 19 errors. A mutant
  without the validator failed 4 of 19 tests ([r01]; [mut01]).
- `QueryRuntimeTablesSpec` (storage-api), 18 tests. A mutation run failed 3 of 18 tests ([r02]; [mut02]).

**Mutation IDs.** Five services mutation runs exist, and their IDs overlap. In this document, M01 to M12 are the
P10-WO-03 run ([mut03]), R-M01 to R-M22 are the repair 01 run ([mutr01]; files `M01.log` to `M22.log`),
R2-M01 to R2-M25 are the repair 02 run ([mutr02]; files `M01.log` to `M25.log` under
`verification/p10-repair-02/mutation/`), R3-M26 to R3-M43 are the repair 03 run ([mutr03]; files `M26.log` to
`M43.log` under `verification/p10-repair-03/mutation/`; there is no M33), and R4-M44 to R4-M49 with R4-M44r are
the repair 04 run ([mutr04]; files `M44.log` to `M49.log` and `M44r.log` under
`verification/p10-repair-04/mutation/`). The repair 03 run also reran R2-M02, R2-M13 and R2-M14 (files `M02.log`,
`M13.log`, `M14.log` there). "R3-n" or "R4-n" without an M names a review finding.

**Repair 04 mutations** ([mutr04], 7 rows; [mutate04]). Same method as repair 03: exact, unique replacements in
one file, the named specs run with sbt, every named test expected to fail, and the file restored byte for byte,
sha256 compared, with a plain write of the original bytes, no `cp -p` ([mutate04] header). All 7 rows record
"CAUGHT", `sbt exit 1` and "RESTORED", with `sha256_before` equal to `sha256_after` (`dff2bff4...1753`, the
`QueryService.scala` of the repair-04 final list and of today's tree); the run log ends `MUTATE_EXIT=0`; the
summary's sha256 is `504ebe00...47a4`, as [rr04] states (check W). The "Named tests" column is the number of test
titles the mutation names ("all n targeted tests failed" in [mutr04]); "Tests that failed" is read from each log
(check W; [mutr04] `failing-tests.txt`). Each mutation's exact original text occurs once in today's source (check
W).

| ID | Finding | Mutation | Named tests | Tests that failed |
|---|---|---|---|---|
| R4-M44 | R4-1 | fix reverted: a cancellation is never the timeout case | 1 | ReviewRound4Spec 3/5 (the watchdog-wins test gets 409, as before the fix) |
| R4-M44r | R4-1 | the same, rerun (the seam makes the watchdog win every time) | 1 | ReviewRound4Spec 3/5 |
| R4-M45 | R4-1 | the watchdog never sets its flag | 1 | ReviewRound4Spec 3/5 |
| R4-M46 | R4-1 | every cancellation is a timeout (shutdown's too) | 1 | ReviewRound4Spec 1/5 (`504 != 503`) |
| R4-M47 | R4-1 | the reviewer's variant: a watchdog cancellation during shutdown is not a timeout (`&& !stopping.get`) | 1 | ReviewRound4Spec 1/5 |
| R4-M48 | R4-2 | reverted: a failed job read always says "same key" | 3 | ReviewRound3Spec 1/13, ReviewRound4Spec 2/5 |
| R4-M49 | R4-2 | overshoot: a failed job read always says "new key" | 1 | ReviewRound4Spec 1/5 |

The fix of R4-1 is a per-job flag rather than the reviewer's deadline clock check, and without `!stopping.get`;
service-engineer gives its reasons in [rr04] Assumption 1 and "Disagreements" (the watchdog delay is rounded down
to whole milliseconds, so it can fire up to about 1 ms before the deadline; with `!stopping.get` a watchdog
cancellation during shutdown followed by a failed read would answer "same key", which R4-M47 catches). Code
review round 5 agrees with both reasons, the flag instead of the clock check and dropping `!stopping` ([rev5]
section 3).

**Repair 03 mutations (history)** ([mutr03], 20 rows; [mutate03]). The method is the one of repair 02: each mutation
reverts one repair with one or more exact, unique replacements in one file, runs the targeted spec with `sbt
-batch services/testOnly ...`, counts as caught only when the named test fails, and restores the file byte for
byte, sha256 compared, with a plain write of the original bytes ([mutate03] header). All 20 rows record "CAUGHT
(targeted test failed)", `sbt exit 1` and "RESTORED", with `sha256_before` equal to `sha256_after`; the run log ends
`MUTATE_EXIT=0` (check S). The "Tests that failed" column is read from each log (check S). Where more than one
test failed, the targeted test is among them ([mutr03] `failing-tests.txt`). Each mutation's exact original text
occurs once in today's source (check S), except R3-M27's `case Left(e)     => Left(pending(e))`, which repair 04
replaced with `Left(unrecorded(e))` (R4-2), so it prints 0; R4-M48 and R4-M49 now cover that line.

| ID | Finding | Mutation (pre-repair behaviour restored) | Tests that failed |
|---|---|---|---|
| R3-M26 | R3-3 | the sync-timeout pending case says "same key" | ReviewRound3Spec 1/13 |
| R3-M27 | R3-3 | a failed job read says "new key" | ReviewRound3Spec 1/13 |
| R3-M28 | R3-1 | the router never answers `HEAD` | ReviewRound3Spec 2/13 |
| R3-M29 | R3-1 | the composition passes no `HEAD` routes | ReviewRound3Spec 2/13 |
| R3-M30 | R3-2 | equal probe and main ports accepted | ReviewRound3Spec 1/13 |
| R3-M31 | R3-2 | main port bound before the probe listener | ReviewRound3Spec 1/13 |
| R3-M32 | R3-2 | probe listener stopped without being started (port kept) | ReviewRound3Spec 1/13 |
| R3-M34 | R3-4 | graph errors block `SERVER_BUSY` | ReviewRound3Spec 1/13 |
| R3-M35 | R3-5 | table says 2 for `JOB_NOT_FINISHED` | ReviewRound3Spec 2/13 |
| R3-M36 | R3-5 | a direct literal hint for `JOB_NOT_FINISHED` | ReviewRound3Spec 2/13 |
| R3-M37 | R3-5 | table gives `AUTH_UNAVAILABLE` the default 2 | ReviewRound3Spec 2/13 |
| R3-M38 | R3-5 | a direct literal hint for `QUEUE_FULL` | ReviewRound3Spec 2/13 |
| R3-M39 | R3-6 | no job TTL margin check | ReviewRound3Spec 1/13 |
| R3-M40 | R3-6 | retention shortened by 60 s, validation kept (the composition refuses to build) | ReviewRound3Spec 10/13 |
| R3-M41 | R3-6 | retention shortened by 60 s and validation removed | ReviewRound3Spec 2/13 |
| R3-M42 | R3-8 | no removal cap | ReviewRound3Spec 1/13 |
| R3-M43 | R3-8 | a backlog waits for the interval | ReviewRound3Spec 1/13 |
| R2-M02 (rerun) | round 2 finding 1 | front pool back to 2 threads | HardeningSpec 1/20 |
| R2-M13 (rerun) | round 2 finding 3 | per-attempt split of the budget | HardeningSpec 1/20 |
| R2-M14 (rerun) | round 2 finding 3 | graph attempts from `maxWorkflowRetries` | HardeningSpec 1/20 |

**R3-9 closed.** Review round 3 found that the repair-02 verdicts of R2-M02, R2-M13 and R2-M14 were taken on an
earlier `ServiceSettings.scala` (`a700a477...`), not the final one ([rev3] R3-9). In the repair 03 rerun all three
rows record `sha256_before` `615cdfb1...` for that file, which is its entry in the repair-03 pre-mutation and final
lists (check S), and all three were caught.

**Repair 02 mutations (history)** ([mutr02], 27 rows for 25 mutations; [mutate02]). Each mutation replaced one exact text
of the repaired code with its pre-repair form, ran the targeted spec with `sbt -batch services/testOnly ...`,
counted it caught only when the named test failed (a `==> X` line with the test's title), and restored the file
byte for byte, with its sha256 compared ([mutate02] header and `main`). Every row records "RESTORED". 25 rows
record "CAUGHT (targeted test failed)" with `sbt exit 1`. The other two are the first runs of R2-M10 and R2-M11,
"SURVIVED (targeted test passed)" with `sbt exit 0`. service-engineer called both "test gaps, fixed" and reran
them ([rr02] COMMANDS RUN; [mutr02rr]); the rerun rows record CAUGHT. For R2-M10 the rerun row's `sha256_before` of
`ServiceSettings.scala` differs from the first row's, so the fix also changed that main file, not only the spec
(section 19, item 17). The `M10.log` and `M11.log` files hold the reruns. In each of the 25 logs exactly one test
of the targeted spec failed (check J). The exact text each mutation looks for occurs once in today's source (check
P), except R2-M06 ("no local retention"): repair 03 replaced the inline retention map it looks for with
`localRetention` (section 9), and R3-M40 and R3-M41 now cover retention.

| ID | Finding | Mutation (pre-repair behaviour restored) | Tests that failed |
|---|---|---|---|
| R2-M01 | 1 | bodies read on the front thread | HardeningSpec 1/20 |
| R2-M02 | 1 | front pool back to 2 threads | HardeningSpec 1/20 |
| R2-M03 | 1 | probe listener shares the front pool | HardeningSpec 1/20 |
| R2-M04 | LOW 7 | no queue-wait bound | HardeningSpec 1/20 |
| R2-M05 | 2 | every refusal sweeps | HardeningSpec 1/20 |
| R2-M06 | 2 | no local retention | HardeningSpec 1/20 |
| R2-M07 | 2 | no `store-capacity` readiness | HardeningSpec 1/20 |
| R2-M08 | 2 | readiness does not run the due sweep | HardeningSpec 1/20 |
| R2-M09 | 6 | readiness does not run the due sweep (expired key) | QueryApiSpec 1/11 |
| R2-M10 | 2 | fixed byte cap (first run survived; rerun caught) | HardeningSpec 1/20 (rerun) |
| R2-M11 | 3 | timeouts retried (first run survived; rerun caught) | HardeningSpec 1/20 (rerun) |
| R2-M12 | 3 | slow failures retried | HardeningSpec 1/20 |
| R2-M13 | 3 | per-attempt split of the budget | HardeningSpec 1/20 |
| R2-M14 | 3 | graph attempts from `maxWorkflowRetries` | HardeningSpec 1/20 |
| R2-M15 | 4 | no new-key message | HardeningSpec 1/20 |
| R2-M16 | 4 (d) | no may-be-used message | HardeningSpec 1/20 |
| R2-M17 | 4 | pending outcome says used up | JobLifecycleSpec 1/9 |
| R2-M18 | LOW 5 | rejections not trouble | HardeningSpec 1/20 |
| R2-M19 | LOW 8 | no stopping check after `active.put` | HardeningSpec 1/20 |
| R2-M20 | LOW 9 | reconciles on the deadline scheduler | HardeningSpec 1/20 |
| R2-M21 | LOW 9 | cancelled timers stay queued | HardeningSpec 1/20 |
| R2-M22 | LOW 10 | stale release clears the trial | HardeningSpec 1/20 |
| R2-M23 | item a | job result retryable | HardeningSpec 1/20 |
| R2-M24 | item b | fixed `Retry-After` 2 for stored errors | HardeningSpec 1/20 |
| R2-M25 | item c | permit before the replay decision | HardeningSpec 1/20 |

Two hash lists were taken before the mutation runs. `pre-mutation-sha256-rerun.txt` lists 71 services files. In
pass 3 all 71 matched the repair-02 tree; after repair 03, 57 matched and 14 differed, which are the 14 listed files
repair 03 changed (check P; [rr03] FILES MODIFIED); after repair 04, 56 match and 15 differ, the fifteenth being
`TestKit.scala`, which repair 04 changed and repair 03 did not. It differs from the first list, `pre-mutation-sha256.txt`, in
exactly two entries, `ServiceSettings.scala` and `HardeningSpec.scala`. The repair-02 report says that the tree
after each mutation run was "TREE-IDENTICAL"; no saved repair-02 file contains that line (check P; section 19,
item 16). Repair 03 saves that output as files (above).

**Repair 01 mutations (history; the counts are of the tree after repair 01).**

[mutr01], 23 rows for 22 mutations. Each mutation restored the pre-repair behaviour
in the named file. It then ran the targeted spec, expected the named test to fail, and restored the file byte for
byte, with its sha256 compared ([rr01] TEST RESULTS; [mutate] header). Every row records "RESTORED". 22 rows
record `exit=1`, "targeted test failed". The one other row is the first run of R-M18 (`exit=0`, "TEST PASSED
(mutation survived)"). service-engineer then changed the targeted test to use an offset of `Int.MaxValue`, and the
rerun row (`exit=1`, also in [mutr01M18]) caught it. The "Tests that failed" column is read from each mutation's
log; `M18.log` holds the rerun.

| ID | Finding | Mutation (pre-repair behaviour restored) | Tests that failed |
|---|---|---|---|
| R-M01 | 1 | an interrupted half-open trial is not given back | ResilienceSpec 1/15 |
| R-M02 | 1 | readiness fails only on OPEN | ResilienceSpec 1/15 |
| R-M03 | 2 | a refused job write is dropped, never reconciled | JobLifecycleSpec 1/9 |
| R-M04 | 2 | the watchdog acts only when the slot is not done | JobLifecycleSpec 1/9 |
| R-M05 | 2 | no watchdog for synchronous jobs | JobLifecycleSpec 1/9 |
| R-M06 | 2 | a refused job start leaves the job QUEUED | JobLifecycleSpec 1/9 |
| R-M07 | 3 | graph attempt timeout equal to rag's, and no composition check | ResilienceSpec 2/15 |
| R-M08 | 4 | a replayed failure keeps `retryable: true` and `Retry-After` | JobLifecycleSpec 1/9 |
| R-M09 | 4 | an ambiguous key write cancels the job without reading the key | JobLifecycleSpec 1/9 |
| R-M10 | 5 | probes go through the shared work pool | CapacitySpec 1/6 |
| R-M11 | 5 | caller-runs on a full work queue | CapacitySpec 1/6 |
| R-M12 | 5 | synchronous waits not bounded | CapacitySpec 2/6 |
| R-M13 | 6 | no TTL sweep | CapacitySpec 2/6 |
| R-M14 | 6 | no capacity cap | CapacitySpec 3/6 |
| R-M15 | 7 | cleanup cancels a job it does not own | JobLifecycleSpec 1/9 |
| R-M16 | 8 | the decision is not signalled when creation throws | JobLifecycleSpec 1/9 |
| R-M17 | 9 | evidence lookup not scoped to the caller | LifecycleSpec 1/3 |
| R-M18 | 10 | offset + limit computed in `Int`, not capped (first run survived; rerun caught) | GraphApiSpec 1/6 (rerun) |
| R-M19 | 11 | the `/readyz` 503 body without `traceId` and `requestId` | OperationsSpec 1/4 |
| R-M20 | 12 | abrupt shutdown (no drain, `stop(0)`) | JobLifecycleSpec 1/9 |
| R-M21 | 12 | unbounded downstream pool | ResilienceSpec 1/15 |
| R-M22 | scope addition | a storage-api table import in `api/` | UnitSpec 1/8 |

The write-mode check of finding 11 is not a row of this table. It has its own two logs (section 17).
`pre-mutation-sha256.txt` lists 70 services files from before the mutation run. On 2026-11-15, 69 of them still
match, and `GraphApiSpec.scala` differs, as expected after the R-M18 test change (check O). The report says that a
whole-tree comparison against this list printed `TREE-IDENTICAL`. No saved file contains that line (check O;
section 19, item 7).

**P10-WO-03 mutations** ([mut03], 12 rows, history; the counts are of the tree before repair 01). Each row records
`exit=1`, "targeted test failed" and "RESTORED" with the file's sha256:

| ID | Mutation | Tests that failed |
|---|---|---|
| M01 | auth accepts a wrong token | AuthSpec 2/7 |
| M02 | a replay starts a new workflow | QueryApiSpec 2/11 |
| M03 | the sync wait has no deadline | ResilienceSpec 1/10 |
| M04 | readiness ignores the runtime data | OperationsSpec 3/4 |
| M05 | malformed JSON gets the wrong code | QueryApiSpec 1/11 |
| M06 | a venue constraint is accepted | QueryApiSpec 1/11 |
| M07 | the evidence ID is not validated | LifecycleSpec 1/2 |
| M08 | an async query answers 200 | QueryApiSpec 2/11 |
| M09 | evidence is not indexed | LifecycleSpec 1/2 |
| M10 | a downstream-caused abstention is served | ResilienceSpec 2/10 |
| M11 | an error body has no trace ID | QueryApiSpec 7/11 |
| M12 | a sync answer has the wrong status | QueryApiSpec 4/11 |

## 17. Contract examples

The canonical examples are the files in [contract], 2 requests and 13 responses. service-engineer generated them
twice per version and found them identical ([r03] COMMANDS RUN). Repair 01 changed no contract file ([rr01]
FILES MODIFIED). **Repair 02 changed exactly one, `readiness-response.json`**: it adds `{"name":
"store-capacity", "ok": true}` after `workers` ([rr02] FILES MODIFIED and "Changes for the docs pass"). Checked
with `diff -rq` against `verification/p10-repair-02/baseline-src/` on 2026-11-15: of the test resources, only that
file differs (check B). The P10-WO-03 copies in [ex] equal the test resources except that file, and so do the 13
files repair 01's write-mode run left in `modules/services/target/contract-examples/` (check B). The gate run
passes `ContractExamplesSpec` 3/3, so the service produces the new readiness body ([vr04]; check C). **Repairs 03
and 04 changed no contract file** ([rr03] "Contract examples: none changed"; [rr04] FILES MODIFIED, "no ...
contract-example change"): no test resource differs from `verification/p10-repair-04/baseline-src/` (check B), and
that baseline is the repair-03 final tree, whose 15 contract entries are in both final lists
(`repair03-final-vs-baseline.diff`, `TREE-IDENTICAL`; check U). **Phase 11 repair 03 changed one contract file
again, `readiness-response.json`**: every check gains `required`, and `breaker-model` follows `breaker-semantic`.
service-engineer regenerated it in write mode (`SERVICES_WRITE_EXAMPLES=1`); "only that file of 13 differed"
([p11rr03] CONTRACT CHANGES and COMMANDS RUN; the file's hunk in [p11diff03]). The pinned compact body in
`OperationsSpec` changed with it ([p11rr03] FILES MODIFIED). **Phase 11 repair 14 changed three contract files**:
`query-response-sync.json`, `evidence-response.json` and `explain-response.json`. service-engineer regenerated them
in write mode after rag-engineer's P11-REPAIR-13 (P11-R1-12) and found the other 10 byte-identical ([p11rr14]
GOLDEN-EXAMPLE DIFF and COMMANDS RUN). Only evidence IDs, rule, schema and prompt versions, run IDs, the bundle ID,
hashes, the identity fact text and the explain input-token count changed; no answer text, claim text, status
code, `verificationStatus` or count changed ([p11rr14] GOLDEN-EXAMPLE DIFF). The identity fact text inside
`evidence-response.json` gained a new `mergeUncertainty` key (`{"assessed":false,...}`, not assessed for this v1
record) that is absent at HEAD 134f8a3, so that example grew by 120 bytes, from 1,930 bytes at HEAD to 2,050 bytes;
`query-response-sync.json` (8,196 bytes) and `explain-response.json` (8,661 bytes) keep their sizes (`git show
HEAD:<file> | wc -c` and `wc -c <file>`, run read-only on 2026-11-16 in P11-REPAIR-DOCS-5). The saved report says
"sizes unchanged" (listing the evidence file at its current 2,050 bytes) and describes the change as
"mergeUncertainty null -> {...}"; neither holds for the evidence file, which had no such key before ([p11drev1]
P11-D1-01 and P11-D1-10; the saved report is evidence and is not edited). The blocks below are copies of the files, and check A
compares each block with its file.

**How `ContractExamplesSpec` checks them** ([cspec]; [testkit] `example`, `pretty`):

- Every run starts a service with a fixed clock (`2026-11-15T12:00:00Z`), `X-Request-Id: req-example-0001` and
  `traceparent: 00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01`. The synchronous request also sends
  `Idempotency-Key: example-key-1`.
- It sends the request examples and the error and probe requests.
- It re-serializes each response body as JSON with two-space indentation. It then asserts that this text equals
  the example file, with the file's trailing line end removed. The comparison is byte for byte on the
  pretty-printed form, not on the compact bytes the server sends.
- Only the explain example is normalized first: `stageLatencyMs` values, `graphCalls[].elapsedMs` and
  `counters.totalLatencyMs` are set to 0, because they depend on thread timing.
- The request examples are parsed and validated, not compared as text.
- The spec asserts that it made exactly 13 comparisons (`assertEquals(checked, 13)`, [cspec]).
- **Write mode fails by design (repair 01, review finding 11).** When `SERVICES_WRITE_EXAMPLES=1` is set, the spec
  writes the produced JSON to `modules/services/target/contract-examples/` (never into `src/`). It then fails on
  purpose with "SERVICES_WRITE_EXAMPLES=1: 13 examples written to target/contract-examples/ and NOT compared; this
  run fails by design (unset the variable to compare)" ([testkit] `ExampleMode`). A run in write mode can no
  longer pass as if the examples had been compared. The evidence is two logs. With the fix, the write-mode run
  fails: "Failed: Total 3, Failed 1, Errors 0, Passed 2" ([m23fix]). With the verdict line removed, it passes:
  "Passed: Total 3, Failed 0, Errors 0, Passed 3" ([m23nofix]). service-engineer then restored the file, with its
  sha256 equal ([rr01] COMMANDS RUN). The test "write mode can never pass: a run with SERVICES_WRITE_EXAMPLES=1
  fails by design" checks the mode switch and the verdict without the environment variable. Of the 13 files that
  the repair-01 write-mode run left in service-engineer's target directory, 12 equal the contract files byte for
  byte; `readiness-response.json` predates repair 02's change (check B). This resolves draft item 4 in section 19.
- The timestamps in the examples come from the fixed test clock. That is why every timestamp in
  `job-response.json` is the same millisecond.

Requests that produced the error examples: `POST /v1/query` with the body `{"question": ` (malformed);
`POST /v1/query` with no token (unauthenticated); a `venues: ["DAC"]` constraint (unsupported); and `GET
/v1/evidence/ev-graph-path-00000000000000000000000000000000` (not found) ([cspec]).

**Large examples, by link only.**

- [`query-response-sync.json`](../modules/services/src/test/resources/contract/query-response-sync.json), 8,196
  bytes. Its top-level keys are `queryId`, `mode`, `answer`, `claims` (5), `links`, `window` and `provenance`.
- [`explain-response.json`](../modules/services/src/test/resources/contract/explain-response.json), 8,661
  bytes:
  - 12 `stagesExecuted`;
  - 4 graph templates (`coauthor-context/2`, `coauthor-edges/1`, `researcher-affiliations/1`,
    `researchers-by-name/1`);
  - `retrievalModes` `graph` and `semantic`;
  - prompts `rag-planner-prompt-v2` and `rag-synthesis-prompt-v8`, since Phase 14 (planner `v1` before
    P14-WO-02 and -03, [p14wo03] FILES MODIFIED; synthesis `v7` before P14-WO-04 and -05, [p14wo05] FILES
    MODIFIED; synthesis `v6` before P11-REPAIR-13 and -14, [p11rr14] GOLDEN-EXAMPLE DIFF);
  - verification counts `VERIFIED` 4 and `PARTIALLY_SUPPORTED` 1;
  - `"hiddenReasoning": "not recorded and not returned"`.

<!-- example: query-request.json -->
`query-request.json` (synchronous request; sent with `Idempotency-Key: example-key-1`):

```json
{
  "question": "Who are the coauthors of Randal E. Bryant between 1996 and 2009?",
  "sessionId": "example-session-1",
  "constraints": {
    "yearFrom": 1996,
    "yearTo": 2009,
    "topics": [],
    "institutions": [],
    "venues": []
  },
  "analysis": {
    "rankingMetric": null,
    "includeTeamSize": false,
    "includeBridgeMetrics": false,
    "includeCommunities": false,
    "includePaths": false
  },
  "retrieval": {
    "graphLimit": 100,
    "vectorLimit": 30,
    "maxPathDepth": 6
  },
  "output": {
    "includeEvidence": true,
    "includeScores": true,
    "includeUncertainty": true
  }
}
```

<!-- example: query-request-async.json -->
`query-request-async.json`:

```json
{
  "question": "How many distinct coauthors does Randal E. Bryant have between 1996 and 2009?",
  "sessionId": "example-session-1",
  "mode": "asynchronous"
}
```

<!-- example: query-response-async.json -->
`query-response-async.json` (202; `Location: /v1/jobs/job-17947440000010b7f8aaa6f897ef8`):

```json
{
  "queryId": "qry-17947440000010b7f8aaa6f897ef8",
  "mode": "asynchronous",
  "jobId": "job-17947440000010b7f8aaa6f897ef8",
  "status": "QUEUED",
  "statusUrl": "/v1/jobs/job-17947440000010b7f8aaa6f897ef8"
}
```

<!-- example: job-response.json -->
`job-response.json` (`GET /v1/jobs/{jobId}` after the job finished):

```json
{
  "jobId": "job-17947440000010b7f8aaa6f897ef8",
  "queryId": "qry-17947440000010b7f8aaa6f897ef8",
  "state": "SUCCEEDED",
  "stage": "RESULT_STORE",
  "createdAt": "2026-11-15T12:00:00.001Z",
  "updatedAt": "2026-11-15T12:00:00.001Z",
  "startedAt": "2026-11-15T12:00:00.001Z",
  "finishedAt": "2026-11-15T12:00:00.001Z",
  "resultUrl": "/v1/jobs/job-17947440000010b7f8aaa6f897ef8/result",
  "error": null
}
```

<!-- example: evidence-response.json -->
`evidence-response.json` (`GET /v1/evidence/{evidenceId}`, the first evidence ID of the synchronous answer's
claims):

```json
{
  "evidenceId": "ev-identity-resolution-21b51d6454d2f79520434307e3af9d33",
  "evidenceType": "IDENTITY_RESOLUTION",
  "workId": null,
  "sourceDataset": "derived",
  "sourceRecordId": "identity/orcid:0000-0001-5024-6613/538f215743aad6d7da7295dff39cf444",
  "snapshot": "snapshot-2026-11-05",
  "sourceUri": null,
  "chunkId": null,
  "graphPath": null,
  "score": 1,
  "text": "{\"$type\":\"IdentityFact\",\"queryName\":\"Randal E. Bryant\",\"researcherId\":\"orcid:0000-0001-5024-6613\",\"displayName\":\"Randal E. Bryant\",\"normalizedName\":\"randal e bryant\",\"decision\":\"RESOLVED\",\"matchKind\":\"EXACT\",\"matchScore\":1,\"resolutionStatus\":\"LINKED\",\"resolutionPolicyVersion\":\"researcher-identity-policy/2\",\"nodeIdentityConfidence\":0,\"sourceIdentifiers\":[\"orcid:0000-0001-5024-6613\"],\"mentionCount\":1,\"canonicalLinkIds\":[\"cl-v1:294270e77d21a26e87812307ed2adf2c\"],\"decisionIds\":[\"rd-v1:930c186fde674cc0229561ddfc592aa3\",\"rd-v1:9425eee3bcb0aacbf9e0a6af1df2517e\"],\"affiliations\":[],\"topCoauthors\":[{\"researcherId\":\"orcid:0000-0001-6190-8707\",\"displayName\":\"Sanjit A. Seshia\",\"jointPublicationCount\":1},{\"researcherId\":\"orcid:0000-0002-4446-4777\",\"displayName\":\"Shuvendu K. Lahiri\",\"jointPublicationCount\":1}],\"graphRunId\":\"run-9e35908d2405e70f02d7e11b7fb56137\",\"mergeUncertainty\":{\"assessed\":false,\"reasons\":[],\"rejectedPairDecisionIds\":[],\"rejectedPairDecisionCount\":0}}",
  "textS3Uri": null,
  "provenance": {
    "schemaVersion": "evidence-v1",
    "sourceDataset": "derived",
    "sourceVersion": "snapshot-2026-11-05",
    "sourceRecordId": "identity/orcid:0000-0001-5024-6613/538f215743aad6d7da7295dff39cf444",
    "inputPath": "neptune:Researcher,AFFILIATED_WITH,COAUTHORED_WITH;dynamodb:researcher-resolution",
    "ruleVersion": "rag-evidence-builder/2+rag-evidence-fact-v4",
    "runId": "run-9e35908d2405e70f02d7e11b7fb56137",
    "outputPath": null,
    "counters": {},
    "textHash": "sha256:839954485e07635b1e8cd6c5732558f1edc2ee76d9b208d1d46ad7b79b45eaaa"
  }
}
```

<!-- example: node-response.json -->
`node-response.json` (`GET /v1/graph/nodes/orcid%3A0000-0001-5024-6613`):

```json
{
  "nodeId": "orcid:0000-0001-5024-6613",
  "label": "Researcher",
  "properties": {
    "displayName": "Randal E. Bryant",
    "normalizedName": "randal e bryant",
    "identityConfidence": 0,
    "resolutionPolicyVersion": "researcher-identity-policy/2"
  },
  "runId": "run-9e35908d2405e70f02d7e11b7fb56137",
  "links": {
    "neighbors": "/v1/graph/nodes/orcid%3A0000-0001-5024-6613/neighbors"
  }
}
```

<!-- example: neighbors-response.json -->
`neighbors-response.json` (`.../neighbors?window=1996-2009&limit=2`):

```json
{
  "nodeId": "orcid:0000-0001-5024-6613",
  "direction": "both",
  "depth": 1,
  "limit": 2,
  "edgeTypes": [
    "COAUTHORED_WITH",
    "AFFILIATED_WITH"
  ],
  "window": "1996-2009",
  "items": [
    {
      "nodeId": "orcid:0000-0001-6190-8707",
      "label": "Researcher",
      "displayName": "Sanjit A. Seshia",
      "depth": 1,
      "edge": {
        "type": "COAUTHORED_WITH",
        "from": "orcid:0000-0001-5024-6613",
        "to": "orcid:0000-0001-6190-8707",
        "edgeId": "coedge-v1:25bb4ef1464df5dd73cfac408856b82f",
        "jointPublicationCount": 1,
        "firstYear": 2003,
        "lastYear": 2003,
        "runIds": [
          "run-9e35908d2405e70f02d7e11b7fb56137"
        ]
      }
    },
    {
      "nodeId": "orcid:0000-0002-4446-4777",
      "label": "Researcher",
      "displayName": "Shuvendu K. Lahiri",
      "depth": 1,
      "edge": {
        "type": "COAUTHORED_WITH",
        "from": "orcid:0000-0001-5024-6613",
        "to": "orcid:0000-0002-4446-4777",
        "edgeId": "coedge-v1:6e36db7533e659da11005b90420a0958",
        "jointPublicationCount": 1,
        "firstYear": 2003,
        "lastYear": 2003,
        "runIds": [
          "run-9e35908d2405e70f02d7e11b7fb56137"
        ]
      }
    }
  ],
  "total": 2,
  "nextCursor": null,
  "truncated": false,
  "bounds": {
    "maxDepth": 3,
    "maxLimit": 200
  }
}
```

<!-- example: error-response-malformed-json.json -->
`error-response-malformed-json.json` (400):

```json
{
  "error": "MALFORMED_JSON",
  "message": "the request body is not valid JSON",
  "traceId": "trace-0af7651916cd43dd8448eb211c80319c",
  "requestId": "req-example-0001",
  "retryable": false
}
```

<!-- example: error-response-unauthenticated.json -->
`error-response-unauthenticated.json` (401):

```json
{
  "error": "UNAUTHENTICATED",
  "message": "a valid bearer token is required",
  "traceId": "trace-0af7651916cd43dd8448eb211c80319c",
  "requestId": "req-example-0001",
  "retryable": false
}
```

<!-- example: error-response-unsupported-constraint.json -->
`error-response-unsupported-constraint.json` (422):

```json
{
  "error": "UNSUPPORTED_CONSTRAINT",
  "message": "venue constraints are not supported by this deployment",
  "traceId": "trace-0af7651916cd43dd8448eb211c80319c",
  "requestId": "req-example-0001",
  "retryable": false
}
```

<!-- example: error-response-not-found.json -->
`error-response-not-found.json` (404):

```json
{
  "error": "EVIDENCE_NOT_FOUND",
  "message": "no such evidence",
  "traceId": "trace-0af7651916cd43dd8448eb211c80319c",
  "requestId": "req-example-0001",
  "retryable": false
}
```

<!-- example: health-response.json -->
`health-response.json` (200):

```json
{
  "status": "UP"
}
```

<!-- example: readiness-response.json -->
`readiness-response.json` (200; `store-capacity` added in repair 02; `required` on every check and `breaker-model`
added in Phase 11 repair 03, P11-R1-08 and P11-R1-09):

```json
{
  "status": "READY",
  "checks": [
    {
      "name": "runtime-data",
      "ok": true,
      "required": true
    },
    {
      "name": "token-source",
      "ok": true,
      "required": true
    },
    {
      "name": "workers",
      "ok": true,
      "required": true
    },
    {
      "name": "store-capacity",
      "ok": true,
      "required": true
    },
    {
      "name": "breaker-graph",
      "ok": true,
      "required": true
    },
    {
      "name": "breaker-key-value",
      "ok": true,
      "required": true
    },
    {
      "name": "breaker-semantic",
      "ok": true,
      "required": false
    },
    {
      "name": "breaker-model",
      "ok": true,
      "required": false
    }
  ]
}
```

The `/v1/jobs/{jobId}/result`, `/v1/queries/{queryId}/evidence` and `/metrics` routes have no contract example.

## 18. Known limits and deferred items

| Item | State | Source |
|---|---|---|
| Live AWS (Neptune, DynamoDB, S3 Vectors, S3, Bedrock) | not used; every port is in memory and seeded from fixtures, in both startup modes | D4, [run-status]; [comp] |
| Secrets Manager | `SecretsManagerTokenSource` is a stub: the deployed `/v1` and `/metrics` answer 503 `AUTH_UNAVAILABLE`, `/readyz` 503. An AWS SDK client needs a human approval record, then `dependency-updater` and `build-engineer` | [auth]; [r03] BLOCKED-ON OWNER |
| Container smoke test | not run; the Docker image was not built or run. Whether the pinned Temurin 17 JRE image contains `jdk.httpserver` is "very likely" from source reading, not checked; a container check needs the human's approval | [r03] RISKS and BLOCKED-ON EVIDENCE; [run-status] orchestrator note on D1 |
| Run of `Main` | no recorded run; `Main-Class` is expected from sbt-assembly finding the single main, not shown | [r03] RISKS |
| Load test of the services | not run | [r03] BLOCKED-ON EVIDENCE |
| Physical table names | config-v1 `DynamoDbConfig` has no names for `QueryJob` and `IdempotencyKey`; the services use fixed local names. Before live DynamoDB, domain-engineer adds the names, storage-engineer moves the tables into the config-backed set, and infra-engineer writes the Terraform | [r02] BLOCKED-ON OWNER; [run-status] routing decision |
| SQS or Step Functions | not used; in-process bounded queue only (D3) | [run-status] |
| Job stages | coarse (`GRAPH_RAG_WORKFLOW`, `RESULT_STORE`); no stage-progress callback in rag | [r03] RISKS and BLOCKED-ON OWNER (rag-engineer, optional) |
| Explain fields | no metadata filters, no indexes queried; `cacheHits` always 0 | [r03] RISKS; [reads] |
| Evidence index | in-process, bounded and keyed by caller; lost on restart; evidence is unreachable by ID once its job's TTL has passed; a durable index needs a storage table | [r03] Assumption 7; [rr01] Assumption 3 |
| Expired idempotency keys | decided: "Accept the sweep (Recommended)". 409 `IDEMPOTENCY_KEY_EXPIRED` only until the sweep purges the item, then the key is free; about 60 s with steady traffic or probes, longer in a store without writes or readiness checks (section 7) | [run-status] "Human decisions, review round 2"; [rr02] finding 6 row and RISKS |
| `/metrics` authenticated | service-engineer's choice, for the human at the gate | [run-status]; [rr01] MANUAL ACTION REQUIRED |
| Replay of a failed, timed-out or cancelled job | decided: "Say 'new key' up front (Recommended)"; replays `retryable: false`, "send a new Idempotency-Key"; the first keyed failure carries a suffix (section 7) | [run-status] "Human decisions, review round 2"; [rr02] finding 4 row |
| Scope of the "new key" wording | decided: "Split by case (Recommended)"; the sync-timeout pending case says "new key", the reconcile-pending case keeps the same-key wording; implemented in repair 03 (section 7). The two timeout-related cases that still said "same key" (R4-1, R4-2): the human chose "Fix both now (Recommended)", fixed in repair 04, with tests. Code review round 5 closes R4-1 and R4-2. One same-key case remains, an unexpected worker exception (section 7, case 1; R5-1), for the human: accept as residual (round 5's recommendation) or route round 5's fix, not the offered one-line change | [run-status] "Human decisions, review round 3" and "Human decision, review round 4"; [rr03] R3-3 rows; [rr04] R4-1 and R4-2 rows; [rev5] section 1, section 5 and R5-1 |
| Graph timeout | decided: "No retry on timeout (Recommended)"; one 4,500 ms budget, a timeout never retried (section 13) | [run-status] "Human decisions, review round 2"; [rr02] finding 3 row |
| Probes on the main port | a higher threshold, not isolation: 64 or more stalled connections can still delay probes up to `maxReqTime`; the probe listener isolates probes only if clients cannot reach its port. Repair 03 added the probe bind host, the equal-port refusal and typed bind failures; the deployment part (health check on the probe port, port off the client security group) is for the human and infra-engineer (section 3; listed below) | [rev3] R3-2 and C2; [rr03] R3-2 rows and BLOCKED-ON OWNER |
| `HEAD` probes | since repair 03 `HEAD /healthz` and `HEAD /readyz` are answered like `GET` without a body, on both listeners, except that the probe listener closes a `HEAD` that announces a body without a response; `HEAD` of any other route is 405 (section 3); since repair 04 the [host] comment says so | [router]; [routes]; [rr03] R3-1 row; `ReviewRound3Spec`; [rev4] R4-5; [rr04] R4-5 row |
| Probe host and port edges | `SCHOLARCHAIN_SERVICES_PROBE_HOST` without a probe port is silently ignored; equal probe and main ports are refused even on different hosts (section 3) | [main] class comment; [rev4] R4-4 |
| Slow request bodies | "a `SERVER_BUSY` rejection of a request with a body drains up to 64 KiB on a front thread; dribbled bodies can hold work threads up to 30 s (slows the API, not probes)" | [rr02] RISKS |
| Store outage longer than the job TTL | the job stays non-terminal; reconcile stops after the TTL (section 8) | [rr01] RISKS |
| Store cap and retention | since repair 02 bundles and audit records are removed one job TTL after they were written, so a full store recovers without a restart, and readiness reports `store-capacity` false above 90 %. Since repair 03 a shorter retention, or a job TTL not above the async deadline plus 60 s, is refused, and one sweep removes at most 10,000 entries, with a backlog continued at once. The byte cap and the 256-byte overhead are estimates, not measured heap (R3-7, listed below). A store with neither writes nor readiness checks does not sweep. With a backlog and a full store, a refused write can still be refused while expired items remain beyond the cap ([rr03] RISKS) (sections 9 and 13) | [rr02] finding 2 row, Assumptions 2 and 3, RISKS; [rr03] R3-6 and R3-8 rows, RISKS; [rev3] R3-7 |
| Timing-based tests | generous margins, not proven on slower machines. The R4-1 tests use a 30 s grace and require answers under 10 s; the shutdown-watchdog test starts shutdown about 1.4 s before a 1.5 s deadline | [rr01] RISKS; [rr02] RISKS; [rr04] RISKS |
| rag-owned items (optional) | `BoundedGraph` unbounded cached pool; `withTimeout` does not catch `InterruptedException` (section 13) | [rr01] RISKS and BLOCKED-ON OWNER |
| Read amplification | up to 9 port calls per logical read | [r03] RISKS |
| Local run procedure | documented from [example-token] and [main], not replayed here | section 4 |
| Guard notes during Phase 10 | blocks quoted verbatim in the owner reports; no guard change routed. Repair 01 reports no hook or permission block on a command; the Stop hook refused to stop once, "the test marker is older than your source changes", before the real `sbt check` ran. Repair 02 reports "no guard or permission block", and so do repair 03 ("No guard or permission block") and repair 04 ("no guard or permission block") | [r01] RISKS 4; [r02] RISKS; [r03] RISKS; [rr01] RISKS; [rr02] RISKS; [rr03] RISKS; [rr04] RISKS |
| Host network during repair 02 | two full runs failed with a Spark `sparkDriver` `BindException`; the third passed with no change (section 16). The repair-03 and repair-04 gate runs passed the first time, with no `BindException` line | [run-status]; [rr02] TEST RESULTS; [vr03]; [vr04] |

**Open items for the human gate.** Drawn only from the recorded reviews and [run-status]. Code review round 5
section 7, "Overall Phase 10 code verdict and what the human must accept", "replaces round 4 section 5" ([rev5]
section 7). Its verdict for the Phase 10 code (`modules/core`, `modules/storage-api`, `modules/services`) is
**APPROVE WITH CONDITIONS**, and "The only condition: the human accepts section 7." ([rev5] verdict). Its six items
are restated here with nothing added; the parenthesised pointers lead to this document's detail. Round 5's list:

1. R5-1: accept as residual (recommended), or route the FAILED `INTERNAL_ERROR` plus `keyed` fix (not the offered
   one-line change). R4-1, R4-2 closed. (Detail 6; section 7, case 1.)
2. R5-2, R5-3, R5-4 and round-4 R4-3, R4-4, R4-6 (record only). (R5-2 to R5-4: detail 7. R4-3: section 6, the
   R3-4 residual under "A locally refused graph call". R4-4: section 19 item 29. R4-6: section 5, the R3-5 test.)
3. R3-7: unmeasured byte cap; a full store not ready for up to 24 h; in-memory audit records 24 h instead of 30
   days; heap measurement (experiment-engineer) before deployment. (Detail 1.)
4. R3-2 deployment part and loose ends: main-port probe protection a 64-connection threshold, not isolation;
   front-queue time not counted; bodies drained on the closing thread; before deployment infra-engineer sets
   `PROBE_PORT` and `PROBE_HOST`, points the health check at the probe port, keeps it off the client security
   group. (Detail 2; section 3.)
5. Still open from rounds 1-3: 409 `IDEMPOTENCY_KEY_EXPIRED` transient (until purge); `/metrics` authenticated;
   one graph attempt of about 4.5 s; deployed `SecretsManagerTokenSource` a stub (deployed mode always
   `AUTH_UNAVAILABLE`); follow-ups (physical table names, a durable evidence index, a Secrets Manager SDK approval
   record); round-1 finding 13 (rag `configDigest`), record only; the host-network explanation of the two failed
   repair-02 runs; container check of `jdk.httpserver` not run. (Details 3 and 4; sections 4, 13 and 16; rows
   above.)
6. Docs pass 5: the agent's "Changes for the docs pass" and "`syncWaitGraceMs` is not configuration"; the docs
   review is separate. (The agent is service-engineer, [rr04]; sections 6, 7 and 16. The docs review is
   [drev1].)

Detail of the points this document covers:

1. **R3-7: the store's byte cap is an unmeasured estimate, and a full store stays unready long.** The 256-byte
   overhead per item excludes the expiry-index entries and per-attribute objects; heap / 8 gives a margin that
   was not measured. Above 90 % fill, readiness stays 503 until items expire, up to the job TTL of 24 h; the
   review estimates that "a few hundred to a few thousand queries fill a 1.5 GiB-heap task". Local retention shortens the `QuerySession`
   audit records (30-day contract) to 24 h in the in-memory store. The review names the human (accept) and
   experiment-engineer (heap measurement or load test before deployment) ([rev3] R3-7; [run-status], repair 03
   routing: R3-7 and the deployment part of R3-2 "stay for the human at the gate").
2. **R3-2, deployment part.** The review asks the human to accept R3-2 as residual risk for this local-only phase,
   with a precondition: before any deployment, `infra-engineer` puts the health check on the probe port or behind
   a header-buffering proxy ([rev3] condition C2; [run-status], repair 03 routing). Section 3 has the residual risk.
3. **409 `IDEMPOTENCY_KEY_EXPIRED`.** service-engineer chose this status for an expired key that is not yet
   purged; "both are for the human at the gate" ([run-status], P10-WO-03 entry). The round-2 decision "Accept the
   sweep (Recommended)" settled how long the 409 lasts (section 7). Code review round 3 still lists the status as
   open: "still open: 409 `IDEMPOTENCY_KEY_EXPIRED`, authenticated `/metrics`" ([rev3] Reviewer notes, MANUAL
   ACTION REQUIRED).
4. **Authenticated `/metrics`.** service-engineer's choice ([run-status], P10-WO-03 entry; [rev3] Reviewer notes,
   MANUAL ACTION REQUIRED). Section 12.
5. **The failed-job-read wording (closed by round 5; no gate item).** The R3-3 decision names the sync-timeout and
   reconcile-pending cases. In the repair-03 code a failed read of the job in `first` kept the same-key wording in
   every case, which round 4 calls "the orchestrator's choice, not the human's" ([rev3] section 2; [rr03] R3-3
   row; [rev4] section 2 and R4-2). The human then decided "Fix both now (Recommended)": after a sync timeout the
   failed read says "new key", outside a sync timeout it keeps the same-key wording ([run-status], "Human
   decision, review round 4"). Repair 04 does exactly that (section 7, table "Keyed synchronous request";
   `ReviewRound4Spec` R4-2 tests; R4-M48, R4-M49). Code review round 5 closes R4-2, with tests that fail on the
   original defect ([rev5] section 1, R4-2 row), and its gate list says "R4-1, R4-2 closed" ([rev5] section 7 item
   1). Round 5's list has no item to confirm this wording, so nothing is left for the human here.
6. **R5-1: same-key wording after an unexpected worker exception.** A keyed synchronous request whose worker
   throws something `execute` does not catch (a fatal throwable such as `OutOfMemoryError`, or a defect outside
   the `runWorkflow` try) answers 409 `REQUEST_IN_PROGRESS` with `OutcomePendingSuffix`, while its job stays
   QUEUED or RUNNING until the watchdog moves it to TIMED_OUT; a client that follows the wording gets 409, then a
   replayed TIMED_OUT. service-engineer calls the wording misleading there ([rr04] "Can a keyed sync request still
   get the same-key wording?" case 1 and RISKS; section 7, case 1), and code review round 5 confirms the case as
   R5-1, LOW, a human decision, service-engineer's if routed ([rev5] section 5 and finding 1).
   - **The offered change must not be applied.** service-engineer offers a one-line change (`case _:
     ExecutionException => true`, or a separate flag), "not made, not asked" ([rr04]). Round 5: it "should not be
     applied as written: it stores TIMED_OUT 'the workflow did not finish within its deadline' before the deadline
     for a crash (false job error, false provenance) and answers 504 instead of an internal error" ([rev5] section
     5; [run-status], code review round 5 entry: "not the agent's offered one-line change, which would store a
     false TIMED_OUT").
   - **Round 5's fix, if routed** (service-engineer): on `ExecutionException`, settle the job to FAILED
     `INTERNAL_ERROR` "the workflow failed unexpectedly", the move `execute` uses ([qs] lines 754 to 758 [was 600
     to 604]), and
     answer with `keyed`. Wording-only alternative: pass `keyed` to `first` on that path ([rev5] section 5).
   - **Round 5's recommendation:** ask the human only as accept-or-route, and accept as residual, because it
     "needs a JVM fatal error or a code defect; the client is not trapped: 409 until the deadline, then a
     non-retryable replay saying 'send a new Idempotency-Key'" ([rev5] section 5).
   - The human decides: accept as residual (recommended), or route round 5's fix to service-engineer ([rev5]
     section 7 item 1). The orchestrator also lists it as a residual for the human at the gate ([rr04]
     "Orchestrator verification").
7. **R5-2, R5-3, R5-4 (record only)** ([rev5] Findings 2 to 4). R5-2: the timeout path ignores `writeFailure`, so
   a refused terminal write followed by a watchdog cancellation in the short window before the task is done
   answers 504 "new key" although the reconciled outcome may be SUCCEEDED (one unnecessary rerun); the waiter-wins
   path behaves the same; round 5: "Accept". **Changed by Phase 11 repair 21:** the timeout's TIMED_OUT now
   replaces the refused answer, so the recorded outcome in that window is TIMED_OUT, unless the answer's write
   was already sent to the store and lands first; the "new key" answer then matches the recorded outcome except
   in that case (section 8; [p11spec21] R21-3). R5-3: the `syncWaitGraceMs` test seam is a public main-scope field;
   no main-scope caller sets it, and the docs must not present it as a setting (section 16 describes it only as a
   test seam). R5-4: `before-fix-run.log` ran an earlier 4-test `ReviewRound4Spec`, so "fails before the fix" for
   the final spec rests on mutations R4-M44, R4-M44r, R4-M45 and R4-M48; round 5: "Adequate".

Code review round 3 also lists for the human "the orchestrator's host-network attribution of the two failed runs"
of repair 02 ([rev3] Reviewer notes, MANUAL ACTION REQUIRED; section 16); round 4 repeats it ([rev4] section 5), and
so does round 5 ([rev5] section 7 item 5).

**Phase 11 services item for the human gate (P11-REPAIR-21).** Phase 11 code review round 3 asks the human to
confirm "the repair-21 behaviour (a TIMED_OUT or NOT_READY decision is final even when the worker's answer was
computed before the deadline but not yet recorded)" ([p11rev3] MANUAL ACTION REQUIRED); the orchestrator lists it
among the open human items ([p11run-status], "Open human items for the gate", "Added on resume"). Residuals of
the rule, from the same review: a write already sent to the store can still land first (section 8); at process
end, a `decisions` entry claimed for a job that leaves `active` at the same moment is not removed ([p11rev3]
"P11-REPAIR-21: decision-in-force rule", shutdown bullet); nothing tests that the `decisions` map is empty after
jobs end ([p11rev3] G2). The timing-based R4-1 tests failed under load before repair 21 and passed 20 of 20 runs
under load after it (section 19, item 33).

## 19. Differences between the reports and the code

Each item was checked against the code or a log on 2026-11-15. Items 1 to 6 are the draft pass's list, with their
state after repair 01. Items 7 to 15 compare the repair 01 report ([rr01]) with the code and evidence; pass 3 adds
each item's state after repair 02. Items 16 to 23 compare the repair 02 report ([rr02]) with the repaired code and
evidence; pass 4 adds each item's state after repair 03. Items 24 and 25 compare the repair 03 report ([rr03]) with
the code and evidence. Items 26 to 29 are code review round 4 findings that concern the text of this document.
Items 30 to 32 compare the repair 04 report ([rr04]) with the code and evidence (pass 5). Item 33 compares the
Phase 11 repair 21 report ([p11rr21]) with the code and evidence (P11-REPAIR-DOCS-6, 2026-11-16).

**Closed by repair 04** ([rr04] per-finding table; checked in the code on 2026-11-15, check V): item 26 (R4-1,
the watchdog-wins sync timeout), item 27 (R4-2, the failed job read after a sync timeout), item 21 (the store
comment's read order; an orchestrator addition to repair 04), and item 28 (the `HEAD` comment, R4-5). Item 29 is
record only. Item 30 is the open point for the human.

**Closed by repair 03** (review round 3 findings, and pass 3 items the orchestrator forwarded, [run-status] pass 3
entry): item 19 (`HEAD` probes, R3-1), item 20 (one `Retry-After` table, R3-5, with `AUTH_UNAVAILABLE`), and item 21
for the route names in the store comment. Items 16 and 17 are history for repair 02, and repair 03 now saves its
sha256 lists and tree comparisons as files. Item 18 still holds. Item 21 still held for the read order of one
route after repair 03; repair 04 closed it.

**Closed by repair 02** (pass 2 items forwarded by the orchestrator, [run-status] pass 2 entry; or review round 2
findings): item 9 (job result `retryable`), item 12 (stored `CAPACITY_EXCEEDED` Retry-After), item 14 (sync-wait
permit before the idempotency decision), item 15 (no eviction for EvidenceBundle), and item 10 (the exception is now
stated in the message itself). Item 13 still holds (the front queue is still 1,024), with a larger front pool.

**Draft items, after repair 01:**

1. **Route count. Resolved by the orchestrator.** The draft found "12 routes" in the orchestrator's P10-WO-03 note.
   [run-status] now reads "11 routes (8 under `/v1` plus `/healthz`, `/readyz`, `/metrics`; corrected from "12",
   an orchestrator miscount found by P10-WO-04)". `Routes.all` and the `UnitSpec` route-table assertion have 11
   routes (section 2; check E). Repair 01 did not change the route table ([rr01] "Changes for the docs pass").
2. **"Byte for byte". Open, wording only; repair 01 did not touch it.** [r03] says "ContractExamplesSpec
   byte-for-byte (only explain latency fields normalized)". The spec compares the response re-serialized with
   two-space indentation against the file with its trailing line end removed. That is exact equality of the
   pretty-printed form, not of the compact bytes on the wire (section 17).
3. **Explorer timeout default. Resolved by repair 01.** The case-class default of `explorerTimeoutMs` is now
   10,000 ms, and that of `graphTimeoutMs` was 1,480 ms after repair 01 and is 4,500 ms after repair 02. Both
   equal what `ServiceSettings.from` derives locally, and `ResilienceSpec` asserts this (section 13; check G).
4. **Example generation switch. Resolved by repair 01.** Write mode now fails by design (section 17;
   [m23fix], [m23nofix]). The repair-01 gate run therefore cannot have been in write mode: its
   `ContractExamplesSpec` line reads 0 failed, 3 total ([vr01]; check C). This replaces the draft's file-time
   inference.
5. **"Import no ... storage ... code". Resolved by repair 01.** The test title now names the storage-api limit,
   and the test enforces it: only `GraphValue`, `JobState` and `QueryJobRecord`, with no wildcard and no fully
   qualified use (section 2; R-M22).
6. **Evidence items are not owned by a caller. Resolved by repair 01 for evidence.** `GET
   /v1/evidence/{evidenceId}` is scoped to the caller, and `LifecycleSpec` covers a second caller (sections 4 and
   9; R-M17). The graph routes stay unscoped, as the review accepted ([rev1] finding 10).

**Repair 01 report versus the code and evidence:**

7. **`TREE-IDENTICAL` is not in the saved evidence.** [rr01] TEST RESULTS says that a whole-tree sha256
   comparison against `pre-mutation-sha256.txt` "printed TREE-IDENTICAL". No file under
   `verification/p10-repair-01/` contains that line (check O). Checked independently: 69 of the 70 listed files
   match today, and only `GraphApiSpec.scala` differs. That fits the R-M18 test change, which came after the list
   was taken. The orchestrator's own check was different, and it holds: no services source is newer than the gate
   log ([rr01] "Orchestrator verification"; check K). The repair's baseline copy also differs from the current
   tree in exactly the 13 main and 7 test files the report lists, plus the 2 new specs (checked with `diff -rq`).
8. **Replayed CANCELLED message.** [rr01] gives one replay message, for FAILED and TIMED_OUT. A replayed CANCELLED
   job has its own message: "the original request with this Idempotency-Key was cancelled and is not run again;
   send a new Idempotency-Key to try again" ([qs] `ReplayedCancelMessage`; section 7). The report's text is
   otherwise exact.
9. **The replay rule covers same-key `POST` replays of synchronous records only. Closed by repair 02 (item a)
   for the result route.** An asynchronous same-key replay is still 202 with the job's current state. Pass 2 found
   that `GET /v1/jobs/{jobId}/result` for a FAILED or TIMED_OUT job answered with the code's `retryable` and
   `Retry-After: 2`. Since repair 02 it answers `retryable: false`, no `Retry-After`, and `FinalFailureSuffix`
   for FAILED, TIMED_OUT and CANCELLED (section 8; R2-M23).
10. **"`retryable: true` means retry with a new key" has one exception. Closed by repair 02 (finding 4).** The
    exception (a refused result write, where the same key replays the reconciled outcome) is now stated in the
    response itself: such a message ends with the "outcome is still being recorded" suffix, while a used-up key
    gets the "used up" suffix (section 7).
11. **Shutdown wording.** [rr01] finding 12 says "queued cancelled". The workflow tasks are cancelled. The job
    records of every job still QUEUED or RUNNING become FAILED with `NOT_READY`, not CANCELLED, as [rr01]
    Assumption 2 says and `JobLifecycleSpec` asserts (section 8).
12. **Stored error codes after a refused start. Closed by repair 02 (item b).** A refused start stores whatever
    code the store error maps to (since repair 02 also `SERVER_BUSY`). Pass 2 found a stored `CAPACITY_EXCEEDED`
    answered with `Retry-After: 2`; since repair 02 it is 30, from `Downstream.retryAfter` (section 5; R2-M24).
13. **Front pool queue. Still holds.** The front pool now has 64 threads (was 2), and its queue is still 1,024
    tasks; beyond that the JDK closes the connection ([host]; section 3; code reading). [rr02] does not mention
    the queue.
14. **The sync-wait permit comes before the idempotency decision. Closed by repair 02 (item c).** The idempotency
    decision now comes first, and a synchronous same-key replay never takes a permit (section 6; R2-M25).
15. **No eviction for EvidenceBundle. Closed by repair 02 (finding 2).** Local retention removes bundles and
    audit records one job TTL after they were written, and `HardeningSpec` shows a full store recovering after the
    TTL (sections 9 and 13; R2-M06).

**Repair 02 report versus the code and evidence:**

16. **`TREE-IDENTICAL` is again not in the saved evidence.** [rr02] COMMANDS RUN says "whole-tree sha256 diff after
    each mutation run TREE-IDENTICAL", and VALIDATION RESULTS says the tree was "identical to
    `pre-mutation-sha256-rerun.txt` (71 files)". No file under `verification/p10-repair-02/` contains that line
    (check P). Checked independently in pass 3: all 71 entries of `pre-mutation-sha256-rerun.txt` matched the
    repair-02 tree, and no services source was newer than service-engineer's gate log. **After repair 03:**
    history for repair 02. Repair 03 saves its sha256 lists and its comparison output as files: four lists
    (`baseline`, `pre-mutation`, `post-mutation`, `final`), and `pre-vs-post-mutation.diff` and
    `pre-mutation-vs-final.diff`, which each hold `TREE-IDENTICAL`, plus `baseline-vs-pre-mutation.diff` (check R;
    section 16). The orchestrator had asked for this after pass 3 ([run-status], pass 3 entry).
17. **The R2-M10 fix changed a main file.** [rr02] says the two surviving mutations were "test gaps, fixed". The
    two pre-mutation lists differ in `HardeningSpec.scala` and also in the main file `ServiceSettings.scala`, and
    the R2-M10 rerun row records a different `sha256_before` for `ServiceSettings.scala` than the first row (check
    P; [mutr02]). This fits [rr02] Assumption 5 ("`ServiceSettings.from` gained a `maxHeapBytes` parameter
    (default `Runtime.maxMemory`) for testability"): R2-M10 removes the derived byte cap from `from`, and a test can
    tell the difference only when it passes a heap size. The intermediate file is not saved, so what changed was
    not checked. The gate run is of the final tree. **After repair 03:** the repair-02 intermediate file is still
    not saved, so this stays history. Repair 03 saves a `baseline-src/` copy and a sha256 list at each step, so a
    change between steps can now be traced. Review round 3 R3-9 asked for the R2-M02, R2-M13 and R2-M14 verdicts
    to be re-established on the final files; the repair 03 reruns did that (`sha256_before` `615cdfb1...`, the
    final `ServiceSettings.scala`; section 16; check S).
18. **The queue-wait bound acts when a worker takes the exchange.** [rr02] says an "exchange waiting longer than
    `httpQueueWaitMs` (10 s) gets 503 `SERVER_BUSY`". In the code the wait is measured when a worker takes the
    exchange; an exchange still in the queue is not answered at 10 s ([host] `fromQueue`; code reading;
    section 3). **After repair 03: still holds.** Review round 3 makes the same point: front-queue time is not in
    `httpQueueWaitMs` ([rev3] R3-2); it is part of the R3-2 residual risk (section 3).
19. **`HEAD` probes were not supported (comment versus code). Closed by repair 03 (R3-1).** In the repair-02 tree
    the comments and [rr02] said bodyless `GET` or `HEAD` probes were answered, but the router matched methods
    exactly, so `HEAD /healthz` and `HEAD /readyz` got 405 with `Allow: GET` ([rev3] R3-1). Since repair 03 the
    router answers `HEAD` of those two routes with their `GET` handler, `Allow` lists `GET, HEAD`, and
    `ReviewRound3Spec` sends `HEAD` on both listeners (section 3; R3-M28, R3-M29; checks Q and T). The `HEAD`
    wording in the comments of [host], [settings], [router] and [routes] now matches the code (code reading).
20. **"One Retry-After per code" was not what the code sent for every code. Closed by repair 03 (R3-5).** In the
    repair-02 tree `Downstream.retryAfter` said 2 for `JOB_NOT_FINISHED` and `AUTH_UNAVAILABLE`, while the answers
    sent 1 and 30, and `QUEUE_FULL` came from `settings.retryAfterSeconds`. Since repair 03 `RetryHints.of` is the
    only table, `JOB_NOT_FINISHED` is 1 and `AUTH_UNAVAILABLE` 30 in it, the setting is gone, every direct hint goes
    through `ApiError.hinted`, and `ReviewRound3Spec` checks direct answers and scans the sources for literal hints
    (section 5; R3-M35 to R3-M38; check T).
21. **A store comment named a route that does not exist. Closed by repair 03 for the route names; closed by
    repair 04 for the read order.** The [memkv] class comment names `/v1/evidence/{evidenceId}`,
    `/v1/queries/{queryId}/evidence` and `/v1/explain/{queryId}` ([rr03] docs item (2) row). In the repair-03 tree it
    said that every route that reaches a bundle or audit record "reads the job first", while `GET
    /v1/evidence/{evidenceId}` reads the bundle before the job ([reads] `EvidenceService.item`). Since repair 04 the
    comment states each route's read order: the query-evidence and explain routes "read the job first (404
    `QUERY_NOT_FOUND`)", and the evidence route reads the caller's index, "reads the bundle, then reads the bundle's
    job", answering 404 `EVIDENCE_NOT_FOUND` when the bundle is gone or its job is absent ([rr04] "Orchestrator
    addition" row; check V). That matches [reads] `item`, `ofQuery` and `audit` (code reading). Comment only; no
    behaviour changed.
22. **Readers of `maxWorkflowRetries`.** [rr02] lists core main, `ServiceSettings.from`, `services-local.conf`,
    "test fixtures in core and spark", this document and `README.md`, and "None in rag". The search in section 13
    also finds core `LocaleSpec` (the environment name) and services `HardeningSpec`. No rag code reads the field by
    name, but rag's `configDigest` hashes the whole configuration, so the value reaches the query run ID
    indirectly (section 13; code reading). The report's line references into this document (`docs/rest-api.md:751`,
    `:1564-1589`) point at the pass 2 text; pass 3 moved those lines.
23. **Causes of the two failed runs.** The logs show the `BindException` lines and the failed specs (section 16).
    The cause, a host network change, is the orchestrator's recorded diagnosis ([run-status]), which
    service-engineer's report repeats ("host network churn", [rr02] RISKS). No log in the evidence shows the
    network state. Recorded here so that the cause is not read as shown by the logs.

**Repair 03 report versus the code and evidence:**

24. **Gate log line count.** [rr03] TEST RESULTS gives `sbt-check.log` "2,325 lines". The saved log and
    service-engineer's copy have 2,332 lines; 2,325 is the count of the repair-02 gate log. The sha256 in [rr03],
    `ab98dc6b...61b36`, is the sha256 of the 2,332-line file (checks C and K). Report wording only; the log itself
    is the evidence.
25. **Store comment and the sweep cap.** [rr03] says "one sweep removes at most 10,000 items". In the code the cap
    counts expired index entries visited (`visited < maxSweepRemovals`); each entry normally names one stored item,
    so at most 10,000 items are removed ([memkv] `sweep`; code reading). The two agree; recorded because the code
    comment says "index entries" and the report says "items".

**Code review round 4 versus the repair-03 code** ([rev4]), with each item's state after repair 04:

26. **R4-1: the watchdog-wins sync timeout said "same key". Closed by repair 04.** [rr03] said the sync-timeout
    pending case uses `KeyUsedUpSuffix`. That held when the waiter's own timeout fired first; when the watchdog
    settled and cancelled first, the answer was 409 `REQUEST_IN_PROGRESS` with `OutcomePendingSuffix` ([rev4] R4-1).
    [rr03] Assumption 1 ("not the timeout case") did not hold for that path, per [rev4] section 2. Human decision
    "Fix both now (Recommended)" ([run-status]). **After repair 04:** the watchdog sets `cancelledAtDeadline`
    before it cancels the slot, and the waiter treats that cancellation as its own timeout, so both paths answer
    504 `WORKFLOW_TIMEOUT` with `KeyUsedUpSuffix`; shutdown's own cancellation sets no flag and still answers 503
    ([qs] `deadlineReached` and the `CancellationException` case; section 6; check V). Before the fix the
    watchdog-wins test got `409 != 504` ([rr04-before]); R4-M44, R4-M44r, R4-M45, R4-M46 and R4-M47 were caught
    (section 16).
27. **R4-2: a failed job read after a sync timeout said "same key". Closed by repair 04.** In the repair-03 code
    `first` had `case Left(e) => Left(pending(e))`, and `ReviewRound3Spec` pinned it ([rev4] R4-2). **After repair
    04:** `case Left(e) => Left(unrecorded(e))`, with `keyed` on the timeout path and `pending` on the
    `REQUEST_IN_PROGRESS` path; the `ReviewRound3Spec` test now expects "new key", and `ReviewRound4Spec` covers
    the watchdog-wins variant and the case outside a timeout, which keeps the same-key wording ([qs] `first`;
    section 7; check V; R4-M48, R4-M49).
28. **R4-5: the `HEAD` comment was broader than the code. Closed by repair 04.** The repair-03 [host] class
    comment said `HEAD` of a probe is answered "on every path", but on the probe listener a `HEAD` that announces a
    body is closed without a response ([host] `probeOnly`; [rev4] R4-5). Since repair 04 the comment names the
    front thread, the work pool and a bodyless `HEAD` on the probe listener, and says that on the probe listener a
    `HEAD` announcing a body "is closed without a response, like any probe listener request with a body" ([rr04]
    R4-5 row; check V). Comment only.
29. **R4-4: probe host and port edges.** `SCHOLARCHAIN_SERVICES_PROBE_HOST` without a probe port is silently
    ignored, and equal ports are refused even on different hosts. The [main] class comment says the host is "Only
    read together with a probe port" and that "A probe port equal to the main port (other than 0, an ephemeral
    port) is refused at startup"; round 4 counts that as documented ([rev4] R4-4). This document states both
    consequences explicitly (section 3). Record only.

**Repair 04 report versus the code and evidence** (pass 5):

30. **Same-key wording that remains for a keyed synchronous request. Open point (case 1) for the human.** [rr04]
    answers "Yes, only in these cases" and lists four (section 7, "When a keyed synchronous request can still get
    the same-key wording"). Each matches [qs] by code reading: case 1, an `ExecutionException` from the worker
    gives `timedOut = false` and then `first(..., pending)`, so a readable non-terminal job answers 409
    `REQUEST_IN_PROGRESS` with `OutcomePendingSuffix`; case 2 needs a store that can return a stale copy, which the
    in-memory store does not; case 3 is the kept "outcome unknown" 502; case 4, the contended-key 409 and the
    running-job replay carry no suffix. No test shows cases 1 to 3 with a real fatal throwable or stale read.
    Case 1 is code review round 5's R5-1, listed for the human (section 18, round 5 item 1 and detail 6). The
    report's offered one-line change (`case _: ExecutionException => true`) must not be applied: round 5 says it
    would store a false TIMED_OUT before the deadline and answer 504 instead of an internal error ([rev5] section
    5). The round-5 fix, if routed, is service-engineer's: FAILED `INTERNAL_ERROR` "the workflow failed
    unexpectedly" plus `keyed` (or, wording only, `keyed` passed to `first`); round 5 recommends accepting the case
    as residual.
31. **The failed-read message is the store error's, not always "the job store failed".** [rr04] "Changes for the
    docs pass" gives the failed-read answers as 502 `DOWNSTREAM_FAILURE`, "the job store failed; ...". That is the
    answer for a generic transient store failure, which is what the tests inject. In the code the read error goes
    through `Downstream.error(e, "the job store")`, so a read that times out, meets an open breaker or a full local
    pool answers `DOWNSTREAM_TIMEOUT`, `DOWNSTREAM_UNAVAILABLE` or `SERVER_BUSY` with that mapping's text, plus the
    same suffix ([jobstore] `Downstream.error`; [qs] `first`; code reading). Report wording only; section 7 states
    the general rule.
32. **A sync timeout whose job already landed terminal.** [rr04] gives the timeout answer for a job "not terminal
    or already TIMED_OUT". By code reading, `timeOutDecide` moves only a non-terminal job, and `first` then answers
    a terminal job from its record: a job that landed SUCCEEDED or FAILED just before the waiter's settle is
    answered with that outcome (200, or its error with `KeyUsedUpSuffix`), not 504 ([qs] `timeOutDecide`,
    `first`, `resultOf`). This is a completeness note on the report's wording, not a defect; no evidence cited here
    shows that race.

**Phase 11 repair 21 report versus the code and evidence** (P11-REPAIR-DOCS-6, checked on 2026-11-16):

33. **The R4-1 failure of P11-WO-05b was a production race. Fixed by P11-REPAIR-21.** In the orchestrator's full
    run P11-WO-05b, `ReviewRound4Spec` R4-1 failed at `ReviewRound4Spec.scala:122`: one of its jobs ended FAILED
    `DOWNSTREAM_TIMEOUT` ("a downstream store did not answer in time") instead of TIMED_OUT ([p11wo05b] line 1648),
    and services ended "Failed: Total 140, Failed 1" (line 2519). The orchestrator's five reruns of
    `ReviewRound4Spec` alone each passed 5 of 5 ([p11wo05brerun] `r4-rerun-1.log` to `r4-rerun-5.log`;
    [p11run-status] row P11-WO-05b). service-engineer diagnosed "a real production race. After a job deadline two
    reconcile paths compete: the watchdog writes TIMED_OUT, and the worker's late FAILED (DOWNSTREAM_TIMEOUT) could
    land after it and replace it. Not a test-only timing artifact; CPU load only widens the window" ([p11rr21]
    DIAGNOSIS, "per the agent's summary"). The code comment says the same ([qs] lines 561 to 563).
    - **Before and after, under load** (12x CPU load, `hw.ncpu=12`, 20 runs each): with the pre-fix
      `QueryService`, `ReviewRound4Spec` gave "RESULT pass=11 fail=9 of 20", every failure R4-1 ([p11prefix21]
      line 23; failed runs 2, 5, 6, 8, 12, 14, 15, 16 and 18); with the fix, `ReviewRound4Spec`,
      `P11Repair21Spec` and `JobLifecycleSpec` (19 tests per run) gave "RESULT pass=20 fail=0 of 20"
      ([p11fixed21] line 22). Code review round 3 notes that both load runs ran before the final scalafmt rewrite
      of `QueryService.scala` and `P11Repair21Spec.scala`, and that only the single gate run ([p11gate21], line
      88 `GATE_EXIT=0`) covers the final bytes ([p11rev3] P11-R3-05). The failed first gate attempt (scalafmt) is
      in `target/`, not in the saved evidence ([p11rr21] COMMANDS RUN; [p11rev3] P11-R3-05).
    - **Fail-before test:** `P11Repair21Spec`, 5 of 5 failed before the fix ([p11before21] lines 74 and 75); for
      R21-1 the job ended FAILED `DOWNSTREAM_TIMEOUT` after the attempts `TIMED_OUT, TIMED_OUT, TIMED_OUT,
      TIMED_OUT, FAILED` (line 11).
    - **The report is an orchestrator summary.** The agent's full final report was not kept; the saved report is
      built from [p11run-status] and the saved evidence, and marks the lines not in that evidence "per the
      agent's summary" ([p11rr21] header). Code review round 3 found that the evidence supports its diagnosis,
      fix, test and gate claims ([p11rev3] gate condition G5). The report's disclosures: one python edit of
      `QueryService.scala` to swap in the pre-fix file for the load run, then restored, and three scratch files
      outside the repository (Known gap 1A) ([p11rr21] RISKS / DISCLOSURES).
    - **Comments versus code (P11-R3-03, fixed by P11-REPAIR-23).** After repair 21 some `QueryService` comments
      still said "almost always TIMED_OUT" or that the first decision before the deadline stands ([p11rev3]
      P11-R3-03). P11-REPAIR-23 changed comment text only ("CODE IDENTICAL" in all 4 files after stripping
      comments, [p11rr23] VALIDATION RESULTS; [p11diff23]); this document uses its wording. The P11-REPAIR-21
      evidence copy of `P11Repair21Spec.scala` therefore differs from today's file in the class comment only
      (lines 16 to 21; check X).

Checked and consistent with [rr04] (pass 5, against today's tree):

- the test counts: 3,813 in total, services 118, `ReviewRound4Spec` 5, `ReviewRound3Spec` still 13; the gate log's
  sha256 `925b3a8b...899a`, 2,334 lines, exit line, 0 `[error]` and 0 `BindException` lines; no source newer than
  the log (checks C, K);
- the 7 changed files of `changed-files.txt` and `baseline-vs-final.diff`, equal to `diff -rq` of the baseline
  copy against today's tree; `local/` unchanged (so `local/api-token.example` too); nothing outside
  `modules/services/**` changed in repair 04 (the core and storage-api Phase 10 changes predate it); no contract
  example changed (checks B, K, U);
- the four sha256 lists (73, 74, 74, 74 entries), the three equal lists with sha256 `3435f711...6e02`, the three
  `TREE-IDENTICAL` comparisons, and all 74 `final-sha256.txt` entries matching today (check U);
- the per-finding table: the `cancelledAtDeadline` flag set in `deadlineReached` before `slot.cancel(true)`, the
  `CancellationException` case, `first(unsettled, unrecorded)` with `keyed` and `pending`, the `syncWaitGraceMs`
  seam defaulted to 0 and never set by `Main`, the [host] `HEAD` comment and the [memkv] read-order comment, at
  the file lines the report gives (checks V, T);
- the 7 mutation rows, all CAUGHT and RESTORED with `sha256_before` = `sha256_after` = `dff2bff4...1753`, the
  summary sha256 `504ebe00...47a4`, `MUTATE_EXIT=0`, and each mutation's text once in today's source (check W);
- the 100 copied evidence files under `verification/p10-repair-04/` (check D).

Checked and consistent with [rr03] (pass 4, against the repair-03 tree):

- the test counts: 3,808 in total, services 113, `ReviewRound3Spec` 13, `HardeningSpec` still 20; the gate log's
  sha256, exit line, 0 `[error]` and 0 `BindException` lines; no source newer than the log (checks C, K);
- the 13 main files and 2 test files in FILES MODIFIED and FILES CREATED, and `baseline-vs-pre-mutation.diff`
  listing 15 files; nothing outside `modules/services/**` changed in repair 03 (the core and storage-api Phase 10
  changes predate it); no contract example changed (checks B, R);
- the four sha256 lists (72, 73, 73, 73 entries), the three equal lists with sha256 `47b4388f...d091`, the two
  `TREE-IDENTICAL` comparisons, and all 73 `final-sha256.txt` entries matching the tree in pass 4 (check R; 67
  since repair 04);
- the per-finding table: `headAsGet` with `Routes.HeadAsGet`, `Allow: GET, HEAD`, the equal-port refusal, the
  probe host, the probe bound first and `BindRefused` with its two fixed messages, `classify` without
  `graphErrors == 0`, `RetryHints` and its values, the 20 `ApiError.hinted` calls, `retryAfterSeconds` removed,
  `JobTtlMarginMs` 60,000 ms and its settings check, `localRetention` and `retentionProblems`,
  `DefaultMaxSweepRemovals` 10,000 with the backlog, the R3-3 wording by case, and the store comment's route
  names (checks G, Q, T);
- the 20 mutation rows, all CAUGHT and RESTORED, the summary sha256 `e80519c9...050d`, `MUTATE_EXIT=0`, each
  mutation's text once in the pass-4 source (R3-M27's 0 since repair 04), and the R3-9 reruns on the final `ServiceSettings.scala` (check S);
- the 110 copied evidence files under `verification/p10-repair-03/` (check D).

Checked and consistent with [rr02]:

- the test counts: 3,795 in total; services 100, with the per-spec counts in section 16; 20 new `HardeningSpec`
  tests; the three logs' sha256, line counts, exit lines and failed specs (checks C, D, K and P);
- the 12 main files, the 6 changed test files, the new `HardeningSpec.scala` and the one contract example in FILES
  MODIFIED (`diff -rq` against the baseline copy, check B for the example); nothing changed outside
  `modules/services/**` in repair 02 (the core and storage-api Phase 10 changes predate it);
- the per-finding table: the front pool of 64 with idle timeout, bodyless probes on front threads, the probe
  listener with 4 threads and 404 for other bodyless requests, the 10 s queue wait and its settings checks, the
  expiry-ordered index, the refusal that sweeps only when something expired, local retention, the byte cap
  `min(512 MiB, maxMemory / 8)` with 256 bytes per item, readiness `store-capacity` at 90 %, the three store
  gauges, `GraphBudget.of`, no retry on timeout, the half-budget rule, `graphAttempts` 3, the three suffixes,
  `rejected` as trouble, the LOW 8 stop check, the split schedulers with `setRemoveOnCancelPolicy(true)`, the
  ticket, `FinalFailureSuffix`, `Downstream.retryAfter`, and the idempotency decision before the permit (checks G,
  N and Q);
- the graph breaker's lease of 10,000 ms and the unchanged key-value and semantic policy (section 13);
- the 27 mutation rows and their outcomes, one failing test per mutation log, and every mutation text still
  present once (checks J and P).

Checked and consistent with [rr01] (pass 2, against the repair-01 tree; repair 02 changed the graph timeout, the
front pool and the byte cap listed here):

- the test counts: 3,775 in total; services 80, with the per-spec counts in section 16; 9 new
  `JobLifecycleSpec` tests and 6 new `CapacitySpec` tests (check C);
- the gate log sha256, the 2,326 lines, the 0 `[error]` lines and the end lines (checks C and K);
- the new error codes, their statuses, `retryable` defaults and `Retry-After` values (checks F and N);
- the policy values: per-attempt 1,480 ms, the 4,500 ms budget, reconcile 200 ms to 30 s, drain 10 s, HTTP grace
  2 s, 16 workers, queue 64, 2 front threads, 12 sync waits, 256 downstream threads, 500,000 items or 512 MiB,
  and the sweep at most every 60 s (check G);
- the `/readyz` 503 fields and readiness during a half-open trial (sections 12 and 20);
- the evidence scoping, the cursor cap and the UnitSpec import rule;
- the 23 mutation rows and their outcomes (check J);
- the two write-mode logs (check O), and the regenerated examples equal to the contract files (check B);
- the file lists in FILES CREATED and FILES MODIFIED (`diff -rq` against the baseline copy);
- the rag-owned risks, read in rag's `GraphTemplates.scala` (section 13).

The draft pass's checks of [r01], [r02] and [r03] still hold where repair 01 did not change the code: the
authentication behaviour, the fixtures (check H), the storage-api contract, and the `apiTokenSecretId` reference.
Claims that no report shows as run stay unverified: a container, a run of `Main`, and a load test.

## 20. Read-only checks replayed by `documentation-engineer`

These checks were run from the repository root on 2026-11-15 with `bash`. They use no sbt, write nothing and run
no service. Each check's expected output follows it as comment lines starting with `# `. The whole block was
replayed, and its output was compared line by line with those comments before this document was reported. The
comparison command is at the end. Pass 2 (after repair 01) re-pointed checks B, C, D, G, J and K at the repair-01
evidence, updated check F, and added checks N and O. Pass 3 (after repair 02) re-points checks C, J and K at the
repair-02 gate log and evidence (`R`; the repair-01 evidence is `R1`), adds the repair-02 lines to checks B, C, D
and J, rewrites check G for the repair-02 settings, updates N and O, and adds checks P (repair 02 evidence) and Q
(repair 02 behaviour in the source). Pass 4 (after repair 03) re-points checks B, C and K at the repair-03 gate log
and evidence (`R`; the repair-02 evidence is now `R2`, the repair-01 evidence `R1`), adds the repair-03 lines to
checks C and D, updates G, N, O, P and Q where repair 03 changed the code (Q now prints the repair-02 lines that
still hold, with the lines repair 03 replaced moved to check T), and adds checks R (repair 03 sha256 lists and tree
comparisons), S (repair 03 mutations) and T (repair 03 behaviour in the source). Pass 5 (after repair 04)
re-points checks B, C and K at the repair-04 gate log and evidence (`R` is now the repair-04 evidence and `R3` the
repair-03 evidence), adds the repair-04 lines to checks C, D and K, moves checks R and S to `R3` and records what
repair 04 changed in them (R: 67 entries match and 6 differ; S: R3-M27's text is gone), updates P (56 of 71
match), moves the repair-03 lines that repair 04 replaced out of check T, and adds checks U (repair 04 sha256
lists and tree comparisons), V (repair 04 behaviour in the source) and W (repair 04 mutations). Check K and the
second part of check B read service-engineer's `modules/services/target/` directory, so `sbt clean` or a later source edit changes
their output, not the evidence cited. Check G runs one `python3 -I -c` line for the budget arithmetic and reads no
file. Checks P, S and W each run one `python3 -I` line that loads the mutation table of a saved `mutate.py` with
`runpy` under a module name other than `__main__`, so its `main` does not run, and counts each mutation's exact
original text in today's source; they write nothing.

**Pass 4 replay (history).** The block printed `REPLAY-MATCH` on 2026-11-15 against the repair-03 tree (272 output
lines). Repair 04 then edited services files, and a pass-4 replay at 15:08 differed in checks B, K, P and R.

**Pass 5 replay.** Before re-pointing, the pass-4 block replayed on today's tree differed in exactly the checks
that repair 04 explains: B (the repair-03 baseline comparison lists `ReviewRound4Spec.scala` and `TestKit.scala`
too), C (`ReviewRound4Spec 5`), K (`7` files newer than the repair-03 log instead of `0`), P (`56 71`), R (`67
6`), S (`M27:0`) and T (the `pending(e)` line gone, the store comment's new route order). After re-pointing, the
whole block, and the comparison command below, printed `REPLAY-MATCH` on 2026-11-15 at 15:50 local time against
today's tree, the repair-04 tree (314 output lines, equal to the 314 comment lines).

**Pass 6 replay.** Pass 6 (the docs fix pass after docs review round 1, [drev1]) changed prose only and no check or
expected line. The whole block, run with the comparison command below, printed `REPLAY-MATCH` on 2026-11-15 at
16:08 local time against today's tree, and again at 16:09 after this note was added (314 output lines, equal to
the 314 comment lines, both times).

**Phase 11 repair 03 replay (not re-pointed).** The block's expected lines still describe the Phase 10 repair-04
tree; P11-REPAIR-03-DOC did not re-point them. Replayed on 2026-11-15 with the comparison command below against
the uncommitted Phase 11 tree, after this pass updated the readiness example, it does not print `REPLAY-MATCH`.
Check A matches (the readiness block equals the regenerated file). These checks differ: B (`13 13` instead of `13
12`, and the repair-04 baseline comparison now also lists `Routes.scala`, `Operations.scala`,
`ServiceSettings.scala`, `HttpTypes.scala`, `Resilience.scala`, `readiness-response.json`, `OperationsSpec.scala`
and `new:P11Repair03Spec.scala`), C (`P11Repair03Spec 18`), F (the three `MODEL_*` codes), G
(`modelTimeoutMs=10000L modelThreads=128`; the `math.min(3, 1 + c.operations.maxWorkflowRetries)` line gone), K
(`11` files newer than the repair-04 log instead of `0`), M (`214-  .dependsOn(core, rag)` instead of `209-`, and
`2` changed files under `build.sbt` and `project` instead of `0`; the services edge itself is still `core, rag`),
N (the old `Check(...)` and `if (!ok)` lines gone), P (`52 71`), R (`60 13`), T (two new `RetryHints` lines) and U
(`64 10`). Every difference except M follows from the services diff in [p11diff03]; M follows from the uncommitted
`build.sbt` and `project/` changes, which are not part of P11-REPAIR-03.

**Phase 11 repair 14 replay (P11-REPAIR-DOCS-4; only check H re-pointed).** This pass changed one expected line:
check H now expects `services-fixture-load/2` ([p11rr14] BLOCKED-ON OWNER item (d)). It also replaced the evidence
block in section 17. Every other expected line still describes the Phase 10 repair-04 tree. Replayed on 2026-11-16 at
08:23 local time with the comparison command below against the uncommitted Phase 11 tree, the block printed 323
output lines against 314 comment lines and did not print `REPLAY-MATCH`. Checks A and H now match. These checks
differ:

- B: `DIFF` lines for `evidence-response.json`, `explain-response.json` and `query-response-sync.json` as well as
  `readiness-response.json` against the P10-WO-03 copies; `13 13` instead of `13 12`; the repair-04 baseline
  comparison also lists `SOURCE.txt`, `Routes.scala`, `Operations.scala`, `ServiceSettings.scala`,
  `HttpTypes.scala`, `FixtureLoader.scala`, `Resilience.scala`, the four changed contract files,
  `OperationsSpec.scala`, `new:P11Repair03Spec.scala` and `new:P11Repair14Spec.scala`.
- C: `P11Repair03Spec 18` and `P11Repair14Spec 4`.
- F, G, M, N and T: the same differences as in the repair 03 note above.
- K: `35` files newer than the repair-04 log instead of `0`.
- O: `41` and `29` instead of `46` and `24`.
- P, R and U: `47 71`, `55 18` and `59 15`.

The new lines in B and C come from P11-REPAIR-14 ([p11rr14] FILES CREATED and FILES MODIFIED). The counts in K, O,
P, R and U also changed; this pass did not attribute them file by file. The block is to be re-pointed in full once
the Phase 11 tree is final.

**Replay after code repair round 2 (P11-REPAIR-DOCS-5; docs review P11-D1-09, [p11drev1]; not re-pointed).**
Replayed read-only on 2026-11-16 at 10:41 local time with the comparison command below, after P11-REPAIR-17 to -20,
the block again printed 323 output lines against 314 comment lines and did not print `REPLAY-MATCH`. The differing
checks and values are the ones listed in the repair 14 note above (for example `13 13`, K `35`, O `41` and `29`, P,
R and U `47 71`, `55 18` and `59 15`). The block was not re-pointed, because the services tree is not final:
the full run on the round 2 tree failed on one services test and service-engineer's P11-REPAIR-21 is diagnosing it
([p11run-status] rows P11-WO-05b and P11-REPAIR-21). Re-pointing is left for the final docs pass; until then the
gap stays disclosed here.

**Phase 11 re-point (P11-REPAIR-DOCS-6; docs review P11-D1-09, [p11drev1]).** The services, rag and storage
production code is final for Phase 11 ([p11run-status] repair round 3 routing). Before re-pointing, the block
printed 324 output lines against 314 comment lines. This pass changed the expected lines of these checks to the
output on the Phase 11 tree; every change follows from a recorded Phase 11 change:

- A: unchanged (every example block equals its contract file).
- B: the P10-WO-03 copies now also differ from `evidence-response.json`, `explain-response.json` and
  `query-response-sync.json` (regenerated by P11-REPAIR-14, [p11rr14]); the write-mode directory holds `13 13`
  (13 files, all equal to the contract, instead of `13 12`); the repair-04 baseline comparison also lists the files
  Phase 11 changed in services: `SOURCE.txt`, `Routes.scala`, `Operations.scala`, `ServiceSettings.scala`,
  `HttpTypes.scala`, `FixtureLoader.scala`, `Resilience.scala`, the four contract files and `OperationsSpec.scala`
  (P11-REPAIR-03 and -14, [p11diff03], [p11rr14]), `WorkflowRunner.scala` (P11-REPAIR-21, [p11rr21] FILES
  MODIFIED), and the new `P11Repair03Spec.scala`, `P11Repair14Spec.scala` and `P11Repair21Spec.scala`.
- C: `P11Repair03Spec 18`, `P11Repair14Spec 4` and `P11Repair21Spec 5` added (section 16). The per-spec lines of
  the Phase 10 repair-04 log are unchanged; they describe that log.
- F: the three `MODEL_*` codes (P11-REPAIR-03).
- G: `modelTimeoutMs=10000L modelThreads=128` added, and the `math.min(3, 1 + c.operations.maxWorkflowRetries)`
  line gone (P11-REPAIR-03, P11-R1-10: the value is copied, not clamped; section 13).
- K: `37` source files newer than the repair-04 log, instead of `0`: the Phase 11 changes under
  `modules/services/src`, `modules/storage-api/src` and `modules/core/src`. Not attributed file by file.
- M: `214-  .dependsOn(core, rag)` instead of `209-`, and `2` changed paths under `build.sbt` and `project`
  instead of `0`; the services edge itself is still `core, rag`. These are the uncommitted Phase 11 build changes,
  not services changes.
- N: the `Check(s"breaker-${b.name}", !b.refusing)` and `if (!ok) ...` lines gone (P11-REPAIR-03, readiness).
- O, P, R and U: `41` and `29`, `46 71`, `54 19` and `58 16`: the Phase 10 sha256 lists against the Phase 11
  services tree; the drop follows from the services files that Phase 11 changed. Not attributed file by file.
- T: the two `RetryHints` lines for `MODEL_TRANSIENT_FAILURE` and `MODEL_TIMEOUT` (P11-REPAIR-03).
- X (new): the Phase 11 repair 21 and 23 evidence and source lines that sections 6 to 8, 13, 16, 18 and 19 cite.

Every other check prints its old comments. The checks that read Phase 10 evidence (C's log lines, D, J, P's
logs, S, W) still describe the Phase 10 tree and its evidence, as before. Check K and the second part of check B
still read `modules/services/target/`; check K also reads file times, so a later edit of a source file under the
three directories changes its count. No check reads `tests/**`. Replayed read-only on 2026-11-16 with the
comparison command below after this re-point: the block printed `REPLAY-MATCH` (359 output lines, equal to the 359
comment lines). That replay ran at 15:11 local time, while P11-WO-07 was running ([p11run-status] row
P11-REPAIR-DOCS-6). **P11-WO-07 is the run of record for Phase 11** (`SBT_CHECK_EXIT=0`, [p11wo07] line 2538;
services 145, line 2520; adversarial 1267, line 2522; 4,105 tests, 0 failed, [p11run-status] row P11-WO-07);
P11-WO-05 and P11-WO-06 predate later repairs. P11-WO-07 rebuilt `modules/services/target/`, which the second part
of check B reads. Replayed again read-only on 2026-11-16 at 15:18 local time, after the run, with the comparison
command below, and again at 15:20 after this note was added: the block printed `REPLAY-MATCH` both times (359
output lines, equal to the 359 comment lines), so no expected line changed.

```sh
D=docs/rest-api.md
C=modules/services/src/test/resources/contract
X=docs/agent-runs/phase-10/verification
R=$X/p10-repair-04
R3=$X/p10-repair-03
R2=$X/p10-repair-02
R1=$X/p10-repair-01
S=modules/services/src/main/scala/org/scholarchain/services
T=modules/services/src/test/scala/org/scholarchain/services

## A. every example block in this document equals its contract file (section 17)
for n in $(grep -o '^<!-- example: [a-z-]*\.json -->$' $D | sed 's/<!-- example: //; s/ -->//'); do
  doc=$(awk -v m="<!-- example: $n -->" '$0==m{s=1;next} s&&/^```json$/{f=1;next} f&&/^```$/{exit} f' $D)
  [ "$doc" = "$(cat $C/$n)" ] && echo "same $n" || echo "DIFF $n"
done
# same query-request.json
# same query-request-async.json
# same query-response-async.json
# same job-response.json
# same evidence-response.json
# same node-response.json
# same neighbors-response.json
# same error-response-malformed-json.json
# same error-response-unauthenticated.json
# same error-response-unsupported-constraint.json
# same error-response-not-found.json
# same health-response.json
# same readiness-response.json

## B. contract files: 2 requests, 13 responses; the P10-WO-03 verification copies equal the test resources except
## the example repair 02 changed; the repair-01 write-mode output (service-engineer's target directory): files, and
## files equal to the contract; the files that differ from the repair-04 baseline copy (sections 16, 17)
ls $C | grep -c request
ls $C | grep -c response
for f in $X/p10-wo-03/examples/*.json; do cmp -s $f $C/$(basename $f) || echo "DIFF $(basename $f)"; done; echo cmp-done
W=modules/services/target/contract-examples
echo "$(ls $W | wc -l | tr -d ' ') $(for f in $W/*.json; do cmp -s $f $C/$(basename $f) && echo same; done | grep -c same)"
diff -rq $R/baseline-src/local modules/services/local && echo local-same
diff -rq $R/baseline-src/src modules/services/src | sed -E 's/^Files .*\/([^/]+) and .*$/\1/; s/^Only in .*: (.*)$/new:\1/' \
  | paste -sd' ' - | fold -w 112 -s | sed 's/ *$//'
# 2
# 13
# DIFF evidence-response.json
# DIFF explain-response.json
# DIFF query-response-sync.json
# DIFF readiness-response.json
# cmp-done
# 13 13
# local-same
# SOURCE.txt ServiceComposition.scala Routes.scala Operations.scala QueryService.scala ServiceSettings.scala
# WorkflowRunner.scala HttpHost.scala HttpTypes.scala FixtureLoader.scala MemoryKeyValueStore.scala
# Resilience.scala evidence-response.json explain-response.json query-response-sync.json readiness-response.json
# OperationsSpec.scala new:P11Repair03Spec.scala new:P11Repair14Spec.scala new:P11Repair21Spec.scala
# ReviewRound3Spec.scala new:ReviewRound4Spec.scala TestKit.scala

## C. gate logs: exit line, [error] count, sum of totals; per-project totals, line count, BindException lines and
## services per spec in the repair-04 log; test( counts in the sources
for w in p10-wo-01 p10-wo-02 p10-wo-03 p10-repair-01 p10-repair-02 p10-repair-03 p10-repair-04; do
  echo "$w $(tail -1 $X/$w/sbt-check.log) $(grep -c '\[error\]' $X/$w/sbt-check.log)" \
    "$(grep -o 'Passed: Total [0-9]*' $X/$w/sbt-check.log | awk '{s+=$3} END{print s}')"
done
grep -o 'Passed: Total [0-9]*' $R/sbt-check.log | awk '{printf "%s ", $3} END{print ""}' | sed 's/ $//'
echo "$(wc -l < $R/sbt-check.log | tr -d ' ') $(grep -c BindException $R/sbt-check.log)"
sed 's/\x1b\[[0-9;]*m//g' $R/sbt-check.log | grep -o 'services\.[A-Za-z0-9]*Spec finished: .* total' \
  | sed 's/services\.//; s/ finished: 0 failed, 0 ignored,//'
for f in $T/*Spec.scala; do printf '%s ' "$(basename $f .scala)"; grep -c '^ *test(' $f; done
grep -c '^ *test(' modules/storage-api/src/test/scala/org/scholarchain/storage/api/QueryRuntimeTablesSpec.scala \
  modules/core/src/test/scala/org/scholarchain/core/config/ApiTokenReferenceSpec.scala | sed 's|.*/||'
# p10-wo-01 SBT_CHECK_EXIT=0 0 3677
# p10-wo-02 SBT_CHECK_EXIT=0 0 3695
# p10-wo-03 SBT_CHECK_EXIT=0 0 3752
# p10-repair-01 SBT_CHECK_EXIT=0 0 3775
# p10-repair-02 SBT_CHECK_EXIT=0 0 3795
# p10-repair-03 SBT_CHECK_EXIT=0 0 3808
# p10-repair-04 SBT_CHECK_EXIT=0 0 3813
# 886 88 43 682 118 168 292 267 1176 93
# 2334 0
# HardeningSpec 20 total
# JobLifecycleSpec 9 total
# ReviewRound4Spec 5 total
# ContractExamplesSpec 3 total
# PortsSpec 8 total
# ReviewRound3Spec 13 total
# AuthSpec 7 total
# ResilienceSpec 15 total
# OperationsSpec 4 total
# LifecycleSpec 3 total
# QueryApiSpec 11 total
# GraphApiSpec 6 total
# UnitSpec 8 total
# CapacitySpec 6 total
# AuthSpec 7
# CapacitySpec 6
# ContractExamplesSpec 3
# GraphApiSpec 6
# HardeningSpec 20
# JobLifecycleSpec 9
# LifecycleSpec 3
# OperationsSpec 4
# P11Repair03Spec 18
# P11Repair14Spec 4
# P11Repair21Spec 5
# PortsSpec 8
# QueryApiSpec 11
# ResilienceSpec 15
# ReviewRound3Spec 13
# ReviewRound4Spec 5
# UnitSpec 8
# QueryRuntimeTablesSpec.scala:18
# ApiTokenReferenceSpec.scala:19

## D. copied evidence checksums: entries that verify / entries
for w in p10-wo-01 p10-wo-02 p10-wo-03 p10-repair-01 p10-repair-02 p10-repair-03 p10-repair-04; do
  echo "$w $(cd $X/$w && shasum -a 256 -c SHA256SUMS 2>/dev/null | grep -c ': OK$') $(wc -l < $X/$w/SHA256SUMS | tr -d ' ')"
done
# p10-wo-01 4 4
# p10-wo-02 3 3
# p10-wo-03 46 46
# p10-repair-01 105 105
# p10-repair-02 114 114
# p10-repair-03 110 110
# p10-repair-04 100 100

## E. route table: method, path pattern, route ID, scope (section 2)
grep -A4 '^    Route($' $S/api/Routes.scala | grep -o '"[A-Za-z0-9./{}:-]*"\|Some(Scope\.[A-Z]*)\|None,' | paste -sd' ' - \
  | awk '{gsub(/ "GET"/, "\n\"GET\""); print}'
# "POST" "/v1/query" Some(Scope.QUERY)
# "GET" "/v1/jobs/{jobId}" "jobs.get.v1" Some(Scope.READ)
# "GET" "/v1/jobs/{jobId}/result" "jobs.result.v1" Some(Scope.READ)
# "GET" "/v1/queries/{queryId}/evidence" "queries.evidence.v1" Some(Scope.READ)
# "GET" "/v1/evidence/{evidenceId}" "evidence.get.v1" Some(Scope.READ)
# "GET" "/v1/graph/nodes/{nodeId}" "graph.node.v1" Some(Scope.GRAPH)
# "GET" "/v1/graph/nodes/{nodeId}/neighbors" "graph.neighbors.v1" Some(Scope.GRAPH)
# "GET" "/v1/explain/{queryId}" "explain.v1" Some(Scope.AUDIT)
# "GET" "/healthz" "healthz" None,
# "GET" "/readyz" "readyz" None,
# "GET" "/metrics" "metrics" Some(Scope.METRICS)
grep -o 'val QueryRoute: String = "[a-z.0-9]*"' $S/api/Routes.scala
grep -o 'case [A-Z]* extends Scope("[a-z:]*")' $S/auth/Auth.scala | sed 's/case //; s/ extends Scope//'
# val QueryRoute: String = "query.v1"
# QUERY("query:write")
# READ("results:read")
# GRAPH("graph:read")
# AUDIT("audit:read")
# METRICS("metrics:read")

## F. error codes: name, status, retryable (section 5)
grep -o 'case [A-Z_]* extends ErrorCode([0-9]*, [a-z]*)' $S/http/HttpTypes.scala | sed 's/case //; s/ extends ErrorCode(/ /; s/,//; s/)//' | paste -sd' ' - | fold -w 112 -s | sed 's/ *$//'
# MALFORMED_JSON 400 false INVALID_FIELD 400 false INVALID_PARAMETER 400 false INVALID_ID 400 false
# INVALID_IDEMPOTENCY_KEY 400 false INVALID_CURSOR 400 false UNAUTHENTICATED 401 false FORBIDDEN 403 false
# ROUTE_NOT_FOUND 404 false QUERY_NOT_FOUND 404 false JOB_NOT_FOUND 404 false EVIDENCE_NOT_FOUND 404 false
# NODE_NOT_FOUND 404 false METHOD_NOT_ALLOWED 405 false IDEMPOTENCY_CONFLICT 409 false IDEMPOTENCY_KEY_EXPIRED
# 409 false REQUEST_IN_PROGRESS 409 true JOB_NOT_FINISHED 409 true JOB_CANCELLED 409 false PAYLOAD_TOO_LARGE 413
# false UNSUPPORTED_MEDIA_TYPE 415 false UNSUPPORTED_CONSTRAINT 422 false UNSUPPORTED_RETRIEVAL_PLAN 422 false
# UNSUPPORTED_NODE_TYPE 422 false UNSUPPORTED_EDGE_TYPE 422 false QUEUE_FULL 429 true INTERNAL_ERROR 500 false
# DOWNSTREAM_FAILURE 502 true NOT_READY 503 true AUTH_UNAVAILABLE 503 true DOWNSTREAM_UNAVAILABLE 503 true
# SERVER_BUSY 503 true CAPACITY_EXCEEDED 503 true WORKFLOW_TIMEOUT 504 true DOWNSTREAM_TIMEOUT 504 true
# MODEL_FAILURE 502 false MODEL_TRANSIENT_FAILURE 503 true MODEL_TIMEOUT 504 true

## G. policy values (repair 03): service defaults (no retryAfterSeconds; JobTtlMarginMs new), derived settings and
## settings checks, the graph guard, breaker lease, HTTP grace, readiness fill, sweep interval, sweep cap and item
## overhead, timers, HTTP pools and backlogs (the probe listener on its own host), local config, JDK property
## names, explorer bounds; arithmetic: graph budget, half budget, graph lease, key-value lease, byte cap at a 4 GiB
## heap, shortest local job TTL (s)
grep -o '[a-zA-Z]*: [A-Za-z]* = [0-9][0-9 *L]*' $S/app/ServiceSettings.scala | sed 's/: [A-Za-z]* = /=/; s/ //g' \
  | paste -sd' ' - | fold -w 112 -s | sed 's/ *$//'
grep -o 'graphTimeoutMs: Long = GraphBudget.of(5000L)\|storeMaxBytes: Long = StoreBudget.bytes(Runtime.getRuntime.maxMemory)\|math.max(1L, ragTimeoutMs - math.max(10L, ragTimeoutMs / 10))\|math.max(1L, math.min(ceiling, maxHeapBytes / HeapDivisor))\|def graphBudgetMs: Long = graphTimeoutMs\|asyncDeadlineMs = math.min(600000L, sync \* 4)\|queueCapacity = 32\|math.min(3, 1 + c.operations.maxWorkflowRetries)\|explorerTimeoutMs = math.max(1000L, 2L \* c.neptune.queryTimeoutMs)\|graphBudgetMs >= ragQueryTimeoutMs.toLong\|httpQueueWaitMs \* 2 > httpMaxRequestSeconds \* 1000L' $S/app/ServiceSettings.scala
grep -o 'trialLeaseMs = math.max(settings.breakerOpenMs, 2 \* timeoutMs + 1000)\|budgetMs = Some(settings.graphTimeoutMs)\|retryTimeouts = false' $S/app/QueryService.scala
grep -o 'stop(math.min(2000L, inputs.settings.shutdownDrainMs))\|store.fill \* 100.0 <= s.storeReadyFillPercent.toDouble' $S/ServiceComposition.scala
grep -o 'sweepIntervalMs: Long = [0-9L]*\|DefaultMaxSweepRemovals: Int = [0-9]*\|ItemOverheadBytes: Long = [0-9L]*' $S/ports/MemoryKeyValueStore.scala
grep -o 'timerThreads: Int = [0-9]*\|setRemoveOnCancelPolicy(true)' $S/app/WorkflowRunner.scala
grep -o 'bounded(4, "services-http-probe")\|new ArrayBlockingQueue\[Runnable\](1024)\|new InetSocketAddress(host, port), 64)\|new InetSocketAddress(probeHost.getOrElse(host), p), 16)' $S/http/HttpHost.scala
grep -E '^ *(synchronousDeadlineMs|maxWorkflowRetries|maxConcurrentLlmCalls|queryTimeoutMs) =' modules/services/src/main/resources/services-local.conf | sed 's/^ *//'
grep -o 'sun.net.httpserver.[a-zA-Z]*" -> [a-zA-Z]*' $S/http/HttpHost.scala
grep -o 'MaxDepth: Int = [0-9]*\|MaxLimit: Int = [0-9]*\|DefaultLimit: Int = [0-9]*\|Batch: Int = [0-9]*' $S/app/GraphExplorer.scala | paste -sd';' -
python3 -I -c 'r=5000; b=max(1,r-max(10,r//10)); print(b, b//2, max(5000,2*b+1000), max(5000,2*2000+1000), min(512<<20, (4<<30)//8), (min(600000,4*15000)+60000)//1000+1)'
# httpThreads=16 httpQueue=64 httpQueueWaitMs=10000L httpMaxRequestSeconds=30 httpMaxResponseSeconds=120
# httpIdleSeconds=30 frontThreads=64 maxSyncWaits=12 maxBodyBytes=64*1024 jobTtlSeconds=24L*3600
# idempotencyTtlSeconds=24L*3600 kvTimeoutMs=2000L graphAttempts=3 readAttempts=3 backoffMs=20L maxBackoffMs=200L
# breakerFailures=5 breakerOpenMs=5000L explorerTimeoutMs=10000L explorerMaxVisited=500 explorerMaxCalls=16
# evidenceIndexEntries=100000 reconcileBaseMs=200L reconcileMaxMs=30000L shutdownDrainMs=10000L timedThreads=256
# storeMaxItems=500000 storeReadyFillPercent=90 modelTimeoutMs=10000L modelThreads=128
# CeilingBytes=512L*1024*1024 HeapDivisor=8L JobTtlMarginMs=60000L
# graphTimeoutMs: Long = GraphBudget.of(5000L)
# storeMaxBytes: Long = StoreBudget.bytes(Runtime.getRuntime.maxMemory)
# def graphBudgetMs: Long = graphTimeoutMs
# httpQueueWaitMs * 2 > httpMaxRequestSeconds * 1000L
# graphBudgetMs >= ragQueryTimeoutMs.toLong
# math.max(1L, ragTimeoutMs - math.max(10L, ragTimeoutMs / 10))
# math.max(1L, math.min(ceiling, maxHeapBytes / HeapDivisor))
# asyncDeadlineMs = math.min(600000L, sync * 4)
# queueCapacity = 32
# explorerTimeoutMs = math.max(1000L, 2L * c.neptune.queryTimeoutMs)
# trialLeaseMs = math.max(settings.breakerOpenMs, 2 * timeoutMs + 1000)
# budgetMs = Some(settings.graphTimeoutMs)
# retryTimeouts = false
# stop(math.min(2000L, inputs.settings.shutdownDrainMs))
# store.fill * 100.0 <= s.storeReadyFillPercent.toDouble
# sweepIntervalMs: Long = 60000L
# DefaultMaxSweepRemovals: Int = 10000
# ItemOverheadBytes: Long = 256L
# setRemoveOnCancelPolicy(true)
# timerThreads: Int = 2
# setRemoveOnCancelPolicy(true)
# new ArrayBlockingQueue[Runnable](1024)
# bounded(4, "services-http-probe")
# new InetSocketAddress(probeHost.getOrElse(host), p), 16)
# new InetSocketAddress(host, port), 64)
# queryTimeoutMs = 5000
# synchronousDeadlineMs = 15000
# maxWorkflowRetries = 2
# maxConcurrentLlmCalls = 4
# sun.net.httpserver.maxReqTime" -> maxRequestSeconds
# sun.net.httpserver.maxRspTime" -> maxResponseSeconds
# sun.net.httpserver.idleInterval" -> idleSeconds
# MaxDepth: Int = 3;MaxLimit: Int = 200;DefaultLimit: Int = 50;Batch: Int = 100
# 4500 2250 10000 5000 536870912 121

## H. fixtures: sha256 listed in SOURCE.txt verify; 17 files; total bytes (section 14)
F=modules/services/src/main/resources/fixtures
(cd $F && awk 'NF==3 && $1 ~ /^[0-9a-f]+$/ && length($1)==64 {print $1 "  p7-wo-02b/" $2}' SOURCE.txt | shasum -a 256 -c - | grep -c ': OK$')
find $F/p7-wo-02b -type f | wc -l | tr -d ' '
find $F/p7-wo-02b -type f -exec cat {} + | wc -c | tr -d ' '
grep -o 'RuleVersion: String = "[a-z/0-9-]*"' $S/ports/FixtureLoader.scala $S/ports/SemanticFixtures.scala | sed 's|^.*/ports/||'
# 17
# 17
# 2324852
# FixtureLoader.scala:RuleVersion: String = "services-fixture-load/2"
# SemanticFixtures.scala:RuleVersion: String = "services-semantic-load/1"

## I. the approved local placeholder: its only non-comment line; the placeholder prefix refused by the code
grep -v '^#' modules/services/local/api-token.example | grep -v '^$'
grep -o 'PlaceholderPrefix: String = "[A-Z_]*"' $S/auth/Auth.scala
# REPLACE_WITH_A_LOCAL_RANDOM_TOKEN
# PlaceholderPrefix: String = "REPLACE_WITH"

## J. services mutation summaries: rows, rows with exit=1, rows RESTORED; the P10-WO-03 IDs; the repair-01
## row that is not exit=1; the repair-01 IDs; per repair-01 mutation log: failed/total of the targeted spec;
## repair 02: data rows, CAUGHT rows, RESTORED rows, the rows not caught, the IDs, and per log failed/total
for w in p10-wo-03 p10-repair-01; do
  M=$X/$w/mutation/summary.tsv
  echo "$w $(grep -c . $M) $(grep -c 'exit=1' $M) $(grep -c 'RESTORED' $M)"
done
cut -f1 $X/p10-wo-03/mutation/summary.tsv | sed 's/-.*//' | paste -sd' ' -
cut -f1,5,6 $R1/mutation/summary.tsv | grep -v 'exit=1' | tr '\t' ' '
cut -f1 $R1/mutation/summary.tsv | paste -sd' ' - | fold -w 112 -s | sed 's/ *$//'
fl() { for f in "$1"/mutation/M*.log; do
  printf '%s %s/%s\n' "$(basename $f .log)" \
    "$(sed 's/\x1b\[[0-9;]*m//g' $f | grep -o 'finished: [0-9]* failed' | tail -1 | grep -o '[0-9]*')" \
    "$(sed 's/\x1b\[[0-9;]*m//g' $f | grep -o 'ignored, [0-9]* total' | tail -1 | grep -o '[0-9]*')"
done | paste -sd' ' - | fold -w 112 -s | sed 's/ *$//'; }
fl $R1
M=$R2/mutation/summary.tsv
echo "p10-repair-02 $(tail -n +2 $M | grep -c .) $(grep -c 'CAUGHT' $M) $(grep -c 'RESTORED$' $M)"
tail -n +2 $M | cut -f1,5,6 | grep -v CAUGHT | tr '\t' ' '
tail -n +2 $M | cut -f1 | paste -sd' ' - | fold -w 112 -s | sed 's/ *$//'
fl $R2
# p10-wo-03 12 12 12
# p10-repair-01 23 22 23
# M01 M02 M03 M04 M05 M06 M07 M08 M09 M10 M11 M12
# M18 exit=0 TEST PASSED (mutation survived)
# M01 M02 M03 M04 M05 M06 M07 M08 M09 M10 M11 M12 M13 M14 M15 M16 M17 M18 M19 M20 M21 M22 M18
# M01 1/15 M02 1/15 M03 1/9 M04 1/9 M05 1/9 M06 1/9 M07 2/15 M08 1/9 M09 1/9 M10 1/6 M11 1/6 M12 2/6 M13 2/6 M14
# 3/6 M15 1/9 M16 1/9 M17 1/3 M18 1/6 M19 1/4 M20 1/9 M21 1/15 M22 1/8
# p10-repair-02 27 25 27
# M10 SURVIVED (targeted test passed) sbt exit 0
# M11 SURVIVED (targeted test passed) sbt exit 0
# M01 M02 M03 M04 M05 M06 M07 M08 M09 M10 M11 M12 M13 M14 M15 M16 M17 M18 M19 M20 M21 M22 M23 M24 M25 M10 M11
# M01 1/20 M02 1/20 M03 1/20 M04 1/20 M05 1/20 M06 1/20 M07 1/20 M08 1/20 M09 1/11 M10 1/20 M11 1/20 M12 1/20 M13
# 1/20 M14 1/20 M15 1/20 M16 1/20 M17 1/9 M18 1/20 M19 1/20 M20 1/20 M21 1/20 M22 1/20 M23 1/20 M24 1/20 M25 1/20

## K. source files newer than service-engineer's repair-04 gate log (0 on the Phase 10 tree; 37 on the Phase 11
## tree, P11-REPAIR-DOCS-6); that log and the saved copy have one sha256 (count, hash); the repair-03, repair-02
## and repair-01 pairs, likewise
find modules/services/src modules/services/local modules/storage-api/src modules/core/src -type f \
  -newer modules/services/target/p10-repair-04/sbt-check.log | wc -l | tr -d ' '
for w in p10-repair-04 p10-repair-03 p10-repair-02 p10-repair-01; do
  shasum -a 256 modules/services/target/$w/sbt-check.log $X/$w/sbt-check.log | cut -d' ' -f1 | uniq -c \
    | tr -s ' ' | sed 's/^ //'
done
# 37
# 2 925b3a8bcab79f551d8e6c91b180c355a5d92e55327ec0fd8a96576113c2899a
# 2 ab98dc6b97314107d926b9b41b03895eb50767e652e8a8d1088320dfdf661b36
# 2 a83eb160ff66d5031f03d43e43e66fb35a2c92bb068546521fffad7f7647fb0b
# 2 eabd2e9dc9d8fe0f4b99e199ed6dbe142858364ec0e480c6467c9ec0a23b09ec

## L. Phase 9 human gate record exists (runtime-agents.md check AH, Phase 9 gate condition 4)
ls docs/agent-runs/phase-09 | grep -ci 'human-gate'
grep -c '^- \[x\] ACCEPT WITH CONDITIONS' docs/agent-runs/phase-09/human-gate.md
# 1
# 1

## M. build edge of services unchanged; no storage implementation import in services
grep -n 'lazy val services' -A1 build.sbt | tail -1
git diff --name-only -- build.sbt project | wc -l | tr -d ' '
grep -rh '^import org.scholarchain.storage' modules/services/src | grep -vc 'storage\.api'
# 214-  .dependsOn(core, rag)
# 2
# 0

## N. repair 01 behaviour in the source: SERVER_BUSY (host, explorer; the hint from the table since repair 03),
## CAPACITY_EXCEEDED, the sync-wait 429 message, the replayed-failure flags and message, no caller-runs, readiness
## on refusing breakers, the /readyz 503 fields, caller-keyed evidence index, cursor cap (sections 3, 5, 7, 9, 11, 12)
grep -o 'hinted(ErrorCode.SERVER_BUSY, "[a-z ;]*")' $S/http/HttpHost.scala $S/app/GraphExplorer.scala | sed 's|^.*/||'
grep -o 'of(ErrorCode.CAPACITY_EXCEEDED, s"$what is full; retry later")' $S/app/JobStore.scala
grep -o '"too many synchronous queries are waiting; retry later or use asynchronous mode"' $S/app/QueryService.scala
grep -o 'retryAfterSeconds = None,\|retryableOverride = Some(false),\|headers = Vector("Idempotency-Replayed" -> "true")' $S/app/QueryService.scala
grep -A2 'val ReplayedFailureMessage: String =' $S/app/QueryService.scala | tail -2 | sed 's/^ *//'
grep -c 'CallerRunsPolicy' $S/http/HttpHost.scala
grep -o 'Check(s"breaker-${b.name}", !b.refusing)' $S/app/Operations.scala
grep -o 'if (!ok) { body("traceId") = req.traceId; body("requestId") = req.requestId }' $S/api/Routes.scala
grep -o 'evidence.put(job.principal, i.evidenceId, b.bundleId)' $S/app/QueryService.scala
grep -o 'val from = math.min(q.offset, all.size)' $S/app/GraphExplorer.scala
# HttpHost.scala:hinted(ErrorCode.SERVER_BUSY, "the service is busy; retry later")
# GraphExplorer.scala:hinted(ErrorCode.SERVER_BUSY, "the service was too busy to reach the graph")
# GraphExplorer.scala:hinted(ErrorCode.SERVER_BUSY, "the graph exploration capacity is in use")
# of(ErrorCode.CAPACITY_EXCEEDED, s"$what is full; retry later")
# "too many synchronous queries are waiting; retry later or use asynchronous mode"
# retryAfterSeconds = None,
# retryAfterSeconds = None,
# retryableOverride = Some(false),
# headers = Vector("Idempotency-Replayed" -> "true")
# "the original request with this Idempotency-Key did not succeed and is not run again; " +
# "send a new Idempotency-Key to try again"
# 0
# evidence.put(job.principal, i.evidenceId, b.bundleId)
# val from = math.min(q.offset, all.size)

## O. repair 01 evidence: the write-mode logs (with the fix it fails by design; with the verdict line removed it
## passes); the repair-01 pre-mutation list against today's tree: entries that match, entries that do not (pass 2:
## 69 and 1; pass 3: 50 and 20; repair 03 changed 4 more of the listed files); files holding "TREE-IDENTICAL"
sed 's/\x1b\[[0-9;]*m//g' $R1/m23-write-mode-with-fix.log | grep -o 'fails by design\|Failed: Total 3, Failed 1, Errors 0, Passed 2' | uniq
sed 's/\x1b\[[0-9;]*m//g' $R1/m23-write-mode-without-fix.log | grep -o 'Passed: Total 3, Failed 0, Errors 0, Passed 3'
(cd modules/services && shasum -a 256 -c ../../$R1/pre-mutation-sha256.txt 2>/dev/null | grep -c ': OK$')
(cd modules/services && shasum -a 256 -c ../../$R1/pre-mutation-sha256.txt 2>/dev/null | grep -vc ': OK$')
grep -rl 'TREE-IDENTICAL' $R1 | wc -l | tr -d ' '
# fails by design
# Failed: Total 3, Failed 1, Errors 0, Passed 2
# Passed: Total 3, Failed 0, Errors 0, Passed 3
# 41
# 29
# 0

## P. repair 02 evidence: the two failed runs (lines, exit line, sparkDriver BindException lines, meta-build lines;
## the services and failed project lines; the failed specs); the rerun pre-mutation list against today's tree
## (entries that match, entries; pass 3: 71 and 71; repair 03 changed 14 of the listed files, repair 04 one more,
## TestKit.scala); the entries in which
## the two lists differ; files holding "TREE-IDENTICAL"; the two R2-M10 rows' sha256_before (first 8 hex); each
## mutation's exact text, occurrences in today's source (pass 3: each 1; repair 03 rewrote the retention text that
## R2-M06 looks for, so R2-M06 prints 0)
for f in sbt-check-1-network-outage sbt-check-2-stale-host-address; do L=$R2/$f.log
  echo "$f $(wc -l < $L | tr -d ' ') $(tail -1 $L) $(grep -c 'BindException: Can.t assign requested address: Service .sparkDriver. failed after 16 retries' $L) $(grep -c 'Total 93' $L)"
  sed 's/\x1b\[[0-9;]*m//g' $L | grep -o 'Failed: Total [0-9]*, Failed [0-9]*\|Passed: Total 100,' | paste -sd' ' -
  sed 's/\x1b\[[0-9;]*m//g' $L | grep -o 'adversarial\.[a-z]*\.[A-Za-z0-9]*Spec$' | sed 's/.*\.//' | paste -sd' ' - \
    | fold -w 112 -s | sed 's/ *$//'
done
(cd modules/services/src && echo "$(shasum -a 256 -c ../../../$R2/pre-mutation-sha256-rerun.txt 2>/dev/null | grep -c ': OK$') $(wc -l < ../../../$R2/pre-mutation-sha256-rerun.txt | tr -d ' ')")
diff $R2/pre-mutation-sha256.txt $R2/pre-mutation-sha256-rerun.txt | grep '^>' | sed 's|.*/||'
grep -rl 'TREE-IDENTICAL' $R2 | wc -l | tr -d ' '
cut -f1,7 $R2/mutation/summary.tsv | grep '^M10' | cut -c1-12 | tr '\t' ' '
python3 -I -c '
import runpy, sys
m = runpy.run_path(sys.argv[1], run_name="docs_replay")
print(" ".join("%s:%d" % (i, open("modules/services/" + f, encoding="utf-8").read().count(o))
               for i, _, f, o, _, _, _ in m["MUTATIONS"]))' $R2/mutate.py | fold -w 112 -s | sed 's/ *$//'
# sbt-check-1-network-outage 2536 SBT_CHECK_EXIT=1 8 0
# Passed: Total 100, Failed: Total 1142, Failed 4
# P7AffiliationAdversarialSpec SparkEndToEndAdversarialSpec SparkIdentityAdversarialSpec P7LoaderContentionSpec
# sbt-check-2-stale-host-address 2716 SBT_CHECK_EXIT=1 14 0
# Passed: Total 100, Failed: Total 1106, Failed 7
# SparkGraphAdversarialSpec P7VectorMetadataSpec P7ExportToLoaderSpec P7AffiliationAdversarialSpec
# SparkEndToEndAdversarialSpec SparkIdentityAdversarialSpec P7LoaderContentionSpec
# 46 71
# ServiceSettings.scala
# HardeningSpec.scala
# 0
# M10 a700a477
# M10 22c1b924
# M01:1 M02:1 M03:1 M04:1 M05:1 M06:0 M07:1 M08:1 M09:1 M10:1 M11:1 M12:1 M13:1 M14:1 M15:1 M16:1 M17:1 M18:1
# M19:1 M20:1 M21:1 M22:1 M23:1 M24:1 M25:1

## Q. repair 02 behaviour in the source that repair 03 kept: bodyless probe filter (GET and HEAD), queue-wait bound,
## probe-listener 404 text; the probe routes and their methods, the probe-port variable; readiness store-capacity,
## store gauges; refusal sweeps only when expired; ticket, rejected as trouble, no retry on timeout, half-budget
## rule; the four suffixes; replay before the permit, LOW 8 stop check, SERVER_BUSY abstention, errorOf hint; job
## result final; the split schedulers (sections 3, 5 to 9, 11 to 13). Pass 3 also printed the exact method match,
## the inline retention map and the literal hints, which repair 03 replaced (check T)
grep -o '(m == "GET" || m == "HEAD") && isProbePath(x) && bodyless(x)\|if ((t0 - handedAt) / 1000000L > queueWaitMs) busy(x, t0)\|"the probe listener serves /healthz and /readyz"' $S/http/HttpHost.scala
grep -c 'Route.pattern("/healthz")\|Route.pattern("/readyz")' $S/api/Routes.scala
grep -B2 'Route.pattern("/healthz")\|Route.pattern("/readyz")' $S/api/Routes.scala | grep -o '"[A-Z]*"' | paste -sd' ' -
grep -o 'env.get("SCHOLARCHAIN_SERVICES_PROBE_PORT")' $S/Main.scala
grep -o 'Check("store-capacity", { store.maintain(); storeHasRoom(store, in.settings) })\|"scholarchain_store_[a-z_]*"' $S/ServiceComposition.scala
grep -o 'if (earliestExpiry.exists(_ <= now().getEpochSecond)) { sweep(); () }' $S/ports/MemoryKeyValueStore.scala
grep -o '(retryTimeouts || !timedOut)\|(deadline.isEmpty || leftMs - retry.backoff(n) >= timeoutMs / 2)\|refusedOpen.get > 0 || rejected.get > 0\|ticket >= 1 && ticket == trialGeneration' $S/resilience/Resilience.scala
grep -o '"; this [^"]*"\|"; the outcome [^"]*"\|"once recorded"\|"used)"' $S/app/QueryService.scala
grep -o 'Some(k) => withKey(cmd, principal, routeId, digest, k, 1, permitHeld = false)\|if (stopping.get) { slot.cancel(false); Created.Failed(stoppedError, false) }\|failed("SERVER_BUSY", "the service was too busy to reach a downstream store")\|ApiError(code, msg, Downstream.retryAfter(code))' $S/app/QueryService.scala
grep -o 'Left(QueryService.finalFailure(j))' $S/app/ReadServices.scala
grep -o 'on(reconciler, delayMs, body)\|on(watchdog, delayMs, body)' $S/app/WorkflowRunner.scala
# (m == "GET" || m == "HEAD") && isProbePath(x) && bodyless(x)
# if ((t0 - handedAt) / 1000000L > queueWaitMs) busy(x, t0)
# "the probe listener serves /healthz and /readyz"
# 2
# "GET" "GET"
# env.get("SCHOLARCHAIN_SERVICES_PROBE_PORT")
# Check("store-capacity", { store.maintain(); storeHasRoom(store, in.settings) })
# "scholarchain_store_purged"
# "scholarchain_store_fill_percent"
# "scholarchain_store_bytes"
# "scholarchain_store_capacity_bytes"
# if (earliestExpiry.exists(_ <= now().getEpochSecond)) { sweep(); () }
# ticket >= 1 && ticket == trialGeneration
# refusedOpen.get > 0 || rejected.get > 0
# (retryTimeouts || !timedOut)
# (deadline.isEmpty || leftMs - retry.backoff(n) >= timeoutMs / 2)
# "; this Idempotency-Key is used up: retry with a new Idempotency-Key"
# "; this Idempotency-Key may be used up: retry with a new Idempotency-Key"
# "; the outcome is still being recorded: a retry with the same Idempotency-Key returns it "
# "once recorded"
# "; this job's failure is final: submit a new query (with a new Idempotency-Key if one was "
# "used)"
# Some(k) => withKey(cmd, principal, routeId, digest, k, 1, permitHeld = false)
# if (stopping.get) { slot.cancel(false); Created.Failed(stoppedError, false) }
# failed("SERVER_BUSY", "the service was too busy to reach a downstream store")
# ApiError(code, msg, Downstream.retryAfter(code))
# Left(QueryService.finalFailure(j))
# on(watchdog, delayMs, body)
# on(reconciler, delayMs, body)

## R. repair 03 sha256 lists and tree comparisons: entries in the baseline, pre-mutation, post-mutation and final
## lists; the three later lists share one sha256 (count, hash); the two comparison files; files in the baseline
## comparison; final list against today's services tree (entries OK, entries not OK; pass 4: 73 and 0; repair 04
## changed 6 of the listed files) (section 16)
for f in baseline pre-mutation post-mutation final; do printf '%s ' "$(wc -l < $R3/$f-sha256.txt | tr -d ' ')"; done | sed 's/ $//'; echo
shasum -a 256 $R3/pre-mutation-sha256.txt $R3/post-mutation-sha256.txt $R3/final-sha256.txt | cut -d' ' -f1 | uniq -c \
  | tr -s ' ' | sed 's/^ //'
cat $R3/pre-vs-post-mutation.diff $R3/pre-mutation-vs-final.diff
grep '^[<>]' $R3/baseline-vs-pre-mutation.diff | awk '{print $3}' | sort -u | wc -l | tr -d ' '
(cd modules/services && echo "$(shasum -a 256 -c ../../$R3/final-sha256.txt 2>/dev/null | grep -c ': OK$') $(shasum -a 256 -c ../../$R3/final-sha256.txt 2>/dev/null | grep -vc ': OK$')")
# 72 73 73 73
# 3 47b4388f0ff6835bc7a8b152d8f21b314e7d45eae890e2baac3dca406252d091
# TREE-IDENTICAL
# TREE-IDENTICAL
# 15
# 54 19

## S. repair 03 mutations: data rows, CAUGHT rows, RESTORED rows, rows with sha256_before = sha256_after, the run
## log's last line; the IDs; per log failed/total; the three reruns' sha256_before of ServiceSettings.scala and its
## final-list entry (first 8 hex, R3-9); each mutation's exact original texts, occurrences in today's source (pass
## 4: each 1; repair 04 replaced the failed-read line R3-M27 looks for, so M27 prints 0)
M=$R3/mutation/summary.tsv
echo "p10-repair-03 $(tail -n +2 $M | grep -c .) $(grep -c 'CAUGHT (targeted test failed)' $M) $(grep -c 'RESTORED$' $M) $(tail -n +2 $M | awk -F'\t' '$7==$8' | grep -c .) $(tail -1 $R3/mutation-run.log)"
tail -n +2 $M | cut -f1 | paste -sd' ' -
fl $R3
tail -n +2 $M | awk -F'\t' '$1=="M02"||$1=="M13"||$1=="M14"{print $1, substr($7,1,8)}' | paste -sd' ' -
grep 'ServiceSettings.scala' $R3/final-sha256.txt | cut -c1-8
python3 -I -c '
import runpy, sys
m = runpy.run_path(sys.argv[1], run_name="docs_replay")
print(" ".join("%s:%s" % (i, ",".join(str(open("modules/services/" + f, encoding="utf-8").read().count(o)) for o, _ in p))
               for i, _, f, p, _, _ in m["MUTATIONS"]))' $R3/mutate.py | fold -w 112 -s | sed 's/ *$//'
# p10-repair-03 20 20 20 20 MUTATE_EXIT=0
# M26 M27 M28 M29 M30 M31 M32 M34 M35 M36 M37 M38 M39 M40 M41 M42 M43 M02 M13 M14
# M02 1/20 M13 1/20 M14 1/20 M26 1/13 M27 1/13 M28 2/13 M29 2/13 M30 1/13 M31 1/13 M32 1/13 M34 1/13 M35 2/13 M36
# 2/13 M37 2/13 M38 2/13 M39 1/13 M40 10/13 M41 2/13 M42 1/13 M43 1/13
# M02 615cdfb1 M13 615cdfb1 M14 615cdfb1
# 615cdfb1
# M26:1 M27:0 M28:1 M29:1 M30:1 M31:1 M32:1 M34:1 M35:1 M36:1 M37:1 M38:1 M39:1 M40:1 M41:1,1 M42:1 M43:1 M02:1
# M13:1 M14:1

## T. repair 03 behaviour in the source: HEAD for the probes (route IDs, router rule, composition; no body for HEAD,
## probe-listener close of a request with a body, bind refusal text); probe-port equality and probe host; the R3-4
## rule, the R3-3 timeout wording (keyed); the one Retry-After table and its delegate; ApiError.hinted calls per
## file; main files with a literal Some(<n>); retryAfterSeconds gone from the settings and the local config; the
## TTL margin check; local retention and its validation; sweep cap and backlog (sections 3 to 9, 13, 19). Pass 4
## also printed the failed-read pending line and the store comment's "reads the job first", which repair 04
## replaced (check V)
grep -o 'HeadAsGet: Set\[String\] = Set("healthz", "readyz")' $S/api/Routes.scala
grep -o 'r.method == method || (method == "HEAD" && r.method == "GET" && headAsGet(r.routeId))' $S/http/Router.scala
grep -o 'new Router(Routes.all(services), auth, Routes.HeadAsGet)' $S/ServiceComposition.scala
grep -o 'if (method == "HEAD") { x.sendResponseHeaders(status, -1) }\|else if (!bodyless(x)) x.close()\|s"the $listener listener could not be bound"' $S/http/HttpHost.scala
grep -o '"SCHOLARCHAIN_SERVICES_PROBE_PORT must differ from SCHOLARCHAIN_SERVICES_PORT"\|case Some(p) if p != 0 && p == mainPort\|env.get("SCHOLARCHAIN_SERVICES_PROBE_HOST").filter(_.nonEmpty)' $S/Main.scala
grep -o 'else if (m.rejected.get > 0 && m.failures.get == 0)\|first(QueryService.timeoutApiError, keyed)' $S/app/QueryService.scala
sed -n '/^object RetryHints/,/^}/p' $S/http/HttpTypes.scala | grep -o 'case .*=> [A-Za-z0-9()]*' | sed 's/  */ /g'
grep -o 'def retryAfter(code: ErrorCode): Option\[Int\] = RetryHints.of(code)' $S/app/JobStore.scala
grep -rc 'ApiError.hinted(' $S --include=*.scala | grep -v ':0$' | sed 's|^.*/||' | sort | paste -sd' ' -
grep -rl 'Some([0-9]' $S | sed 's|^.*/||'
grep -c 'retryAfterSeconds' $S/app/ServiceSettings.scala modules/services/src/main/resources/services-local.conf | sed 's|^.*/||'
grep -o 'jobTtlSeconds \* 1000L <= asyncDeadlineMs + ServiceSettings.JobTtlMarginMs' $S/app/ServiceSettings.scala
grep -o 'Map(bundleTable -> s.jobTtlSeconds, sessionTable -> s.jobTtlSeconds)\|retention.values.exists(_ < s.jobTtlSeconds)\|retention = localRetention(in.settings, bundleTable, sessionTable)' $S/ServiceComposition.scala
grep -o 'while (visited < maxSweepRemovals && byExpiry.headOption.exists(_._1 <= nowS))\|if (backlog || lastSweepMs == Long.MinValue || ms - lastSweepMs >= sweepIntervalMs)' $S/ports/MemoryKeyValueStore.scala
# HeadAsGet: Set[String] = Set("healthz", "readyz")
# r.method == method || (method == "HEAD" && r.method == "GET" && headAsGet(r.routeId))
# new Router(Routes.all(services), auth, Routes.HeadAsGet)
# else if (!bodyless(x)) x.close()
# if (method == "HEAD") { x.sendResponseHeaders(status, -1) }
# s"the $listener listener could not be bound"
# case Some(p) if p != 0 && p == mainPort
# "SCHOLARCHAIN_SERVICES_PROBE_PORT must differ from SCHOLARCHAIN_SERVICES_PORT"
# env.get("SCHOLARCHAIN_SERVICES_PROBE_HOST").filter(_.nonEmpty)
# first(QueryService.timeoutApiError, keyed)
# else if (m.rejected.get > 0 && m.failures.get == 0)
# case ErrorCode.CAPACITY_EXCEEDED | ErrorCode.AUTH_UNAVAILABLE => Some(30)
# case ErrorCode.DOWNSTREAM_UNAVAILABLE | ErrorCode.NOT_READY => Some(5)
# case ErrorCode.MODEL_TRANSIENT_FAILURE => Some(5)
# case ErrorCode.MODEL_TIMEOUT => Some(2)
# case ErrorCode.SERVER_BUSY | ErrorCode.REQUEST_IN_PROGRESS => Some(1)
# case ErrorCode.JOB_NOT_FINISHED => Some(1)
# case ErrorCode.QUEUE_FULL | ErrorCode.DOWNSTREAM_FAILURE => Some(2)
# case ErrorCode.DOWNSTREAM_TIMEOUT | ErrorCode.WORKFLOW_TIMEOUT => Some(2)
# case other if other.retryable => Some(2)
# case _ => None
# def retryAfter(code: ErrorCode): Option[Int] = RetryHints.of(code)
# Auth.scala:1 GraphExplorer.scala:6 HttpHost.scala:1 QueryService.scala:8 ReadServices.scala:3 Routes.scala:1
# HttpTypes.scala
# ServiceSettings.scala:0
# services-local.conf:0
# jobTtlSeconds * 1000L <= asyncDeadlineMs + ServiceSettings.JobTtlMarginMs
# Map(bundleTable -> s.jobTtlSeconds, sessionTable -> s.jobTtlSeconds)
# retention.values.exists(_ < s.jobTtlSeconds)
# retention = localRetention(in.settings, bundleTable, sessionTable)
# while (visited < maxSweepRemovals && byExpiry.headOption.exists(_._1 <= nowS))
# if (backlog || lastSweepMs == Long.MinValue || ms - lastSweepMs >= sweepIntervalMs)

## U. repair 04 sha256 lists and tree comparisons: entries in the baseline, pre-mutation, post-mutation and final
## lists; the three later lists share one sha256 (count, hash); the three comparison files (the start tree equals
## the repair-03 final tree; pre against post mutation; pre-mutation against final); files in the baseline-to-final
## comparison, and that they are changed-files.txt; final list against today's services tree (OK, not OK; 74 and
## 0 on the Phase 10 tree, 58 and 16 on the Phase 11 tree)
for f in baseline pre-mutation post-mutation final; do printf '%s ' "$(wc -l < $R/$f-sha256.txt | tr -d ' ')"; done | sed 's/ $//'; echo
shasum -a 256 $R/pre-mutation-sha256.txt $R/post-mutation-sha256.txt $R/final-sha256.txt | cut -d' ' -f1 | uniq -c \
  | tr -s ' ' | sed 's/^ //'
cat $R/repair03-final-vs-baseline.diff $R/pre-vs-post-mutation.diff $R/pre-mutation-vs-final.diff
grep '^[<>]' $R/baseline-vs-final.diff | awk '{print $3}' | sort -u | wc -l | tr -d ' '
grep '^[<>]' $R/baseline-vs-final.diff | awk '{print $3}' | sort -u | diff - <(sort $R/changed-files.txt) && echo changed-files-same
(cd modules/services && echo "$(shasum -a 256 -c ../../$R/final-sha256.txt 2>/dev/null | grep -c ': OK$') $(shasum -a 256 -c ../../$R/final-sha256.txt 2>/dev/null | grep -vc ': OK$')")
# 73 74 74 74
# 3 3435f711c24cab64ef76d49b5c4f1b90fb05738da91fcad93fb0d118b8fa6e02
# TREE-IDENTICAL
# TREE-IDENTICAL
# TREE-IDENTICAL
# 7
# changed-files-same
# 58 16

## V. repair 04 behaviour in the source: the wording parameter of first and the failed-read line (R4-2), the
## watchdog flag, the cancellation and ExecutionException cases, the flag set before the cancel (R4-1); the
## repair-03 failed-read line gone; the REQUEST_IN_PROGRESS path passes pending; the test seam defaulted to 0 and
## absent from Main, the settings and the local config; the HEAD comment (R4-5); the store comment's read order
## (sections 6, 7, 9, 16, 19)
grep -o 'val cancelledAtDeadline = new AtomicBoolean(false)\|case _: CancellationException => cancelledAtDeadline.get\|case _: ExecutionException    => false\|if (!slot.isDone) { cancelled.set(true); slot.cancel(true) }\|case Left(e)     => Left(unrecorded(e))\|unrecorded: ApiError => ApiError' $S/app/QueryService.scala
grep -c 'case Left(e)     => Left(pending(e))' $S/app/QueryService.scala
grep -A6 'ErrorCode.REQUEST_IN_PROGRESS,$' $S/app/QueryService.scala | grep -c '^ *pending$'
grep -o 'syncWaitGraceMs: Long = 0L' $S/app/QueryService.scala $S/ServiceComposition.scala | sed 's|^.*/||'
grep -c 'syncWaitGraceMs' $S/Main.scala $S/app/ServiceSettings.scala modules/services/src/main/resources/services-local.conf | sed 's|^.*/||'
grep -o 'is closed without a response' $S/http/HttpHost.scala
grep -c 'on every path' $S/http/HttpHost.scala
grep -o 'read the job first (404 `QUERY_NOT_FOUND`)\|reads the bundle, then reads the bundle.s job\|`EVIDENCE_NOT_FOUND` when the' $S/ports/MemoryKeyValueStore.scala
grep -c 'reads the job first' $S/ports/MemoryKeyValueStore.scala
# unrecorded: ApiError => ApiError
# case Left(e)     => Left(unrecorded(e))
# val cancelledAtDeadline = new AtomicBoolean(false)
# case _: CancellationException => cancelledAtDeadline.get
# case _: ExecutionException    => false
# if (!slot.isDone) { cancelled.set(true); slot.cancel(true) }
# 0
# 1
# QueryService.scala:syncWaitGraceMs: Long = 0L
# ServiceComposition.scala:syncWaitGraceMs: Long = 0L
# Main.scala:0
# ServiceSettings.scala:0
# services-local.conf:0
# is closed without a response
# 0
# read the job first (404 `QUERY_NOT_FOUND`)
# reads the bundle, then reads the bundle's job
# `EVIDENCE_NOT_FOUND` when the
# 0

## W. repair 04 mutations: data rows, CAUGHT rows, RESTORED rows, rows with sha256_before = sha256_after, the run
## log's last line; the IDs; the distinct sha256_before (count, first 8 hex) and QueryService.scala's final-list
## entry; the summary's sha256; per log and spec failed/total; each mutation's exact original texts, occurrences
## in today's source (section 16)
M=$R/mutation/summary.tsv
echo "p10-repair-04 $(tail -n +2 $M | grep -c .) $(grep -c 'CAUGHT (all' $M) $(grep -c 'RESTORED$' $M) $(tail -n +2 $M | awk -F'\t' '$7==$8' | grep -c .) $(tail -1 $R/mutation-run.log)"
tail -n +2 $M | cut -f1 | paste -sd' ' -
tail -n +2 $M | cut -f7 | uniq -c | tr -s ' ' | sed 's/^ //' | cut -c1-10
grep 'app/QueryService.scala' $R/final-sha256.txt | cut -c1-8
shasum -a 256 $M | cut -c1-64
for f in $R/mutation/M*.log; do printf '%s %s\n' "$(basename $f .log)" "$(sed 's/\x1b\[[0-9;]*m//g' $f \
  | grep -o '[A-Za-z0-9]*Spec finished: [0-9]* failed, [0-9]* ignored, [0-9]* total' \
  | sed -E 's/ finished: ([0-9]*) failed, [0-9]* ignored, ([0-9]*) total/ \1\/\2/' | paste -sd' ' -)"; done
python3 -I -c '
import runpy, sys
m = runpy.run_path(sys.argv[1], run_name="docs_replay")
print(" ".join("%s:%s" % (i, ",".join(str(open("modules/services/" + f, encoding="utf-8").read().count(o)) for o, _ in p))
               for i, _, f, p, _, _ in m["MUTATIONS"]))' $R/mutate.py | fold -w 112 -s | sed 's/ *$//'
# p10-repair-04 7 7 7 7 MUTATE_EXIT=0
# M44 M44r M45 M46 M47 M48 M49
# 7 dff2bff4
# dff2bff4
# 504ebe00ab65e84f401b7c187347151f5a6f79ce14f45daeb1bc8bc26a4f47a4
# M44 ReviewRound4Spec 3/5
# M44r ReviewRound4Spec 3/5
# M45 ReviewRound4Spec 3/5
# M46 ReviewRound4Spec 1/5
# M47 ReviewRound4Spec 1/5
# M48 ReviewRound3Spec 1/13 ReviewRound4Spec 2/5
# M49 ReviewRound4Spec 1/5
# M44:1 M44r:1 M45:1 M46:1 M47:1 M48:1 M49:1

## X. Phase 11 repairs 21 and 23 (P11-REPAIR-DOCS-6; sections 6 to 8, 13, 16, 18, 19): the repair-21, P11-WO-05b
## and P11-WO-06 evidence checksums (entries that verify / entries); repair 21's fail-before lines and R21-1's
## job; its gate lines; the two load summaries and the pre-fix runs that failed R4-1; P11-WO-05b's R4-1 failure,
## services and exit lines, and its five rerun logs (passing lines each); P11-WO-06's lines, [error],
## BindException and gate-marker counts, and its P11Repair21Spec, services, adversarial, meta-build and exit
## lines; the rule in the source (two overriding TIMED_OUT settles, claim, the reconcile guards, shutdown's drain
## with its claim, drain's hook); "almost always" gone; the repair-21 evidence copy of P11Repair21Spec against
## today's file (hunk headers); the sha256 of repair 23's comment diff
P11=docs/agent-runs/phase-11/verification
for w in p11-repair-21 p11-wo-05b p11-wo-06; do
  echo "$w $(cd $P11/$w && shasum -a 256 -c SHA256SUMS 2>/dev/null | grep -c ': OK$') $(wc -l < $P11/$w/SHA256SUMS | tr -d ' ')"
done
sed -n '74,75p' $P11/p11-repair-21/before-fix-r21-v3.plain.log | sed 's/ [0-9.]*s$//'
sed -n '11p' $P11/p11-repair-21/before-fix-r21-v3.plain.log \
  | grep -o 'R21-1\|JobError(DOWNSTREAM_TIMEOUT\|Vector(TIMED_OUT, TIMED_OUT, TIMED_OUT, TIMED_OUT, FAILED)' | paste -sd' ' -
sed -n '42p;61p;86p;88p' $P11/p11-repair-21/gate.plain.log | sed 's/ [0-9.]*s$//'
for f in prefix-r4-load-summary fixed-load-summary; do echo "$f $(tail -1 $P11/p11-repair-21/$f.txt | grep -o 'RESULT.*')"; done
grep 'failed=\[R4-1|\]' $P11/p11-repair-21/prefix-r4-load-summary.txt | sed 's/^run=\([0-9]*\).*/\1/' | paste -sd' ' -
L=$P11/p11-wo-05b/sbt-check.plain.log
sed -n '1648p' $L | grep -o 'R4-1\|ReviewRound4Spec.scala:122\|JobError(DOWNSTREAM_TIMEOUT' | paste -sd' ' -
sed -n '2519p;2525p' $L
for f in $P11/p11-wo-05b/r4-rerun-*.log; do grep -c 'Passed: Total 5, Failed 0' $f; done | paste -sd' ' -
L=$P11/p11-wo-06/sbt-check.plain.log
echo "$(wc -l < $L | tr -d ' ') $(grep -c '\[error\]' $L) $(grep -c BindException $L) $(grep -c 'Recorded passing gate' $L)"
sed 's/\x1b\[[0-9;]*m//g' $L | sed -n '1674p' | sed 's/ [0-9.]*s$//'
sed -n '2518p;2519p;2527p;2535p' $L
grep -o 'decisions.compute(jobId, (_, cur) => if (cur != null && cur.overriding) cur else mine)\|else Option(decisions.putIfAbsent(jobId, mine)).getOrElse(mine)\|if ((inForce eq mine) && (decisions.get(jobId) eq mine))\|if (decisions.get(jobId) eq d)\|settle(jobId, timeOutDecide, overriding = true)\|runner.drain(settings.shutdownDrainMs, () => decideShutdown())' $S/app/QueryService.scala
grep -o 'def drain(boundMs: Long, beforeInterrupt: () => Unit = () => ()): Boolean = {\|try beforeInterrupt()' $S/app/WorkflowRunner.scala
grep -c 'almost always' $S/app/QueryService.scala
diff $P11/p11-repair-21/P11Repair21Spec.scala $T/P11Repair21Spec.scala | grep -v '^[<>-]'
shasum -a 256 $P11/p11-repair-23/comments.diff | cut -c1-64
# p11-repair-21 6 6
# p11-wo-05b 10 10
# p11-wo-06 6 6
# Test run org.scholarchain.services.P11Repair21Spec finished: 5 failed, 0 ignored, 5 total
# [error] Failed: Total 5, Failed 5, Errors 0, Passed 0
# R21-1 JobError(DOWNSTREAM_TIMEOUT Vector(TIMED_OUT, TIMED_OUT, TIMED_OUT, TIMED_OUT, FAILED)
# Test run org.scholarchain.services.P11Repair21Spec finished: 0 failed, 0 ignored, 5 total
# [info] Passed: Total 145, Failed 0, Errors 0, Passed 145
# [info] Passed: Total 16, Failed 0, Errors 0, Passed 16
# GATE_EXIT=0
# prefix-r4-load-summary RESULT pass=11 fail=9 of 20
# fixed-load-summary RESULT pass=20 fail=0 of 20
# 2 5 6 8 12 14 15 16 18
# R4-1 ReviewRound4Spec.scala:122 JobError(DOWNSTREAM_TIMEOUT
# [error] Failed: Total 140, Failed 1, Errors 0, Passed 139
# SBT_CHECK_EXIT=1
# 1 1 1 1 1
# 2535 0 0 1
# Test run org.scholarchain.services.P11Repair21Spec finished: 0 failed, 0 ignored, 5 total
# [info] Passed: Total 145, Failed 0, Errors 0, Passed 145
# [info] Passed: Total 1267, Failed 0, Errors 0, Passed 1267
# [info] Passed: Total 93, Failed 0, Errors 0, Passed 93
# SBT_CHECK_EXIT=0
# settle(jobId, timeOutDecide, overriding = true)
# settle(jobId, timeOutDecide, overriding = true)
# decisions.compute(jobId, (_, cur) => if (cur != null && cur.overriding) cur else mine)
# else Option(decisions.putIfAbsent(jobId, mine)).getOrElse(mine)
# if ((inForce eq mine) && (decisions.get(jobId) eq mine))
# if (decisions.get(jobId) eq d)
# runner.drain(settings.shutdownDrainMs, () => decideShutdown())
# def drain(boundMs: Long, beforeInterrupt: () => Unit = () => ()): Boolean = {
# try beforeInterrupt()
# 0
# 16,18c16,21
# d9aff3b74b8b6768a6b12bd40586b90c25d686e8880a562f53996828264a6441
```

The comparison: the block above, run with `bash`, prints exactly the `# ` lines of the block (without the `# `
prefix) in order:

```sh
B=$(awk '/^## 20\./{s=1} s&&/^```sh$/{f=1;next} f&&/^```$/{exit} f' docs/rest-api.md)
diff <(printf '%s\n' "$B" | bash 2>&1) <(printf '%s\n' "$B" | sed -n 's/^# //p') && echo REPLAY-MATCH
# REPLAY-MATCH
```

**Phase 13b note (P13B-B10-DOCS, 2026-11-18).** The section 20 block was not replayed in this pass, and at least
one of its expected lines no longer holds: check M expects `214-  .dependsOn(core, rag)`, but the services edge is
now `.dependsOn(core, rag, storage, entityResolution)` at `build.sbt` line 238 (P13B-B2, decision 11; check 21.8).
That edge differs from the `CLAUDE.md` text `services -> core, rag`; the `CLAUDE.md` text awaits a ratified
amendment (Part B gate item G1; [p13bv10] "Earlier findings still open", R1-01). Expect REPLAY-MATCH to fail until
the block is re-pointed.

**Check M is SUPERSEDED (P13B-B10-DOCS-02, 2026-11-18).** Its title ("build edge of services unchanged; no storage
implementation import in services") and its three expected lines (`214-  .dependsOn(core, rag)`, `2`, `0`) describe
the Phase 10 and Phase 11 trees. Part B changed the services edge on purpose (P13B-B2, decision 11), so check M no
longer describes the build; do not use it. The current module graph is the `.dependsOn(...)` lines of `build.sbt`,
replayed below. The block above was not edited and was not replayed in this pass: it uses pipes and subshells
(`|`, `$(...)`, `<(...)`), which this pass's host rules forbid, so it cannot be replayed under them, and
REPLAY-MATCH is still expected to fail until a later pass with those allowed re-points it. Plain replacement
commands, one plain command each, no pipe and no subshell, replayed on 2026-11-18 with the absolute path of
`build.sbt` (no `cd`); both exited 0 and printed the lines shown:

```bash
grep -n -A1 "lazy val services" build.sbt
# 237:lazy val services = (project in file("modules/services"))
# 238-  .dependsOn(core, rag, storage, entityResolution)
grep -n "\.dependsOn(" build.sbt
# 153:  .dependsOn(core)
# 166:  .dependsOn(core)
# 173:  .dependsOn(
# 195:  .dependsOn(core)
# 204:  .dependsOn(core)
# 211:  .dependsOn(core, storageApi)
# 227:  .dependsOn(core, storageApi)
# 238:  .dependsOn(core, rag, storage, entityResolution)
```

The second command prints each edge's line only; the project each line belongs to is the `lazy val` above it in
`build.sbt`, and line 173 continues on the following lines. Check M's other two lines have no replacement here: its
`git diff --name-only -- build.sbt project` count depends on what is committed, and its "no storage implementation
import in services" line no longer holds as a rule, because services now depends on `storage`. The services edge
`core, rag, storage, entityResolution` differs from the `CLAUDE.md` text `services -> core, rag`; the `CLAUDE.md`
text awaits a ratified amendment (Part B gate item G1).

## 21. Deployed mode (Phase 13b Part B)

Written by `documentation-engineer` on 2026-11-18 under work order P13B-B10-DOCS (prose only, no sbt). Sources:
service-engineer's reports P13B-B6 ([p13b6]), P13B-B6-REPAIR-01 ([p13b6r1]) and P13B-B6-ER-01 ([p13b6er]); code
review rounds 7 and 10 ([p13bv7]; [p13bv10]); the Part B run log with the human's decisions ([p13bstatus]); the
models page ([models4]); `scripts/README.md` ([scriptsreadme]); and the code lines replayed in section 21.8.
Statements marked **(code reading)** were checked only by reading the code. Updated on 2026-11-18 under work order
P13B-B10-DOCS-05 (prose only, no sbt) with section 21.9, from test-engineer's P13B-B8-REPAIR-01 report ([p13b8r1]).

**Nothing in this section has been called live.** The deployed end-to-end test runs the real storage and model
factories against stubs on 127.0.0.1 that bridge to in-memory ports; the real wire behaviour of DynamoDB, Neptune,
S3 Vectors, Anthropic and Voyage is not verified, and the first deployed run is Phase 14 ([p13b6] RISKS;
[p13bstatus] "Cost rule for Part B").

### 21.1 Deployed and local mode

In deployed mode `Main` builds the service through `DeployedComposition`, over the storage factory
`LiveClients.deployed` and the model factory `ModelClients.deployed`, with every deployed refusal applied before any
client is built (rule `services-deployed-refusals/2`): an `awsEndpoints.*` override, a non-default or loopback
model base URL, an `http://` or loopback queue URL, a local language or embedding provider, a missing
`apiTokenSecretId`, `queryJob` table or `neptune.endpoint` are each refused, and the message names the key, never
the value ([p13b6] VALIDATION RESULTS, "Deployed refusals"; [p13b6r1] items 4, 5 and 8 (b)). Local mode is
unchanged: no hand-off (`syncHandOff` defaults to false), the job deadline stays 4 × the synchronous deadline, and the
goldens and `ContractExamplesSpec` are unchanged ([p13b6] TEST RESULTS; [p13b6r1] item 2; check 21.8).

### 21.2 The synchronous-to-202 hand-off (review P13B-R6-05; contract text for P13B-R7-02)

- **When.** In deployed mode a synchronous `POST /v1/query` that is not answered within
  `operations.synchronousDeadlineMs` is handed off: the HTTP wait ends at that deadline, the response is **202** with
  the job, and the job keeps running to its asynchronous deadline (section 21.3) ([p13bv7] R6-05; `QueryService`
  lines 318 to 324 and 419 to 449, by code reading). The 202 carries the same accepted-job answer as an
  asynchronous query: `queryId`, `mode`, `jobId`, `status`, `statusUrl` and `Location: /v1/jobs/{jobId}` (section 6;
  `QueryResult.Accepted`, by code reading). If the job is already terminal when the wait ends, its real outcome is
  read back and returned instead of a 202 ([p13bv7] R6-05). A query answered within the deadline is a normal 200.
- **Why.** No client connection outlives the CloudFront (30 s) and ALB (60 s) timeouts;
  `operations.synchronousDeadlineMs` must stay below 30000 ms, and its Terraform default is 15000 ms ([p13b6] RISKS;
  `DeployedComposition.settings` scaladoc; [p13bv7] R7-01 "Where").
- **How to poll.** Poll `GET /v1/jobs/{jobId}` until the state is terminal: `SUCCEEDED`, or `FAILED`, `TIMED_OUT`
  or `CANCELLED` with the job's error code (section 8). Then read the answer with `GET /v1/jobs/{jobId}/result`. The
  deployed smoke test does exactly this: it checks the 202 body and `Location`, polls every 3 s for at most
  `--job-max-seconds` (default 420 s: the 360 s job deadline below plus 60 s), then reads and checks the result like
  a 200 answer ([scriptsreadme] `smoke-test.sh`, "202 hand-off").
- **Tested** (synthetic, stubs only): with a 300 ms synchronous deadline and a 1.2 s Anthropic stub call, the 202
  came back in under 1.2 s and the job reached SUCCEEDED (`DeployedCompositionSpec`, "R6-05: a synchronous query not
  answered by the sync deadline is handed off (202), then finishes") ([p13b6] VALIDATION RESULTS).
- **Gate.** The human decides at the Part B gate whether to accept the hand-off contract with its replay behaviour
  ([p13bv7] MANUAL ACTION REQUIRED).

### 21.3 The deployed job deadline

- **Rule** (human decision of 2026-11-18 on review P13B-R7-01, "Derive from model budget (Recommended)";
  [p13bstatus] "reviews and repairs after B6"): `asyncDeadlineMs = min(600 s, max(4 × operations.synchronousDeadlineMs,
  3 × models.requestTimeoutMs))` (`DeployedComposition.asyncDeadlineMs`; `JobModelCalls` = 3, room for planner,
  synthesis and verification; check 21.8). At a 15 s synchronous deadline and a 120 s request timeout it is
  `min(600 s, max(60 s, 360 s))` = **360 s**; at the 30000 ms default request timeout it is 90 s
  ([p13b6r1] item 2; [tfreadme] "Model output budget" row). The 120 s request timeout on the services task is itself
  a GATE DECISION pending at the Part B gate (P13B-R5-01; [tfreadme] "Model output budget" row; [models4] "Deployed
  token cap and timeout"). The `jobTtlSeconds` rule still applies to the derived deadline.
- **Per model call** (by code reading of `DeployedComposition.settings`, and the arithmetic test in
  `DeployedCompositionSpec`): `modelTimeoutMs` = `models.requestTimeoutMs` + 5 s (125 s at 120 s, at most 600 s), and
  each call ends at min(`modelTimeoutMs`, the job time left less a 200 ms margin,
  `QueryService.ModelDeadlineMarginMs`). So a whole query, every StructuredCall attempt and every HTTP retry included,
  ends by the job deadline; two full 120 s calls plus a third of up to 119.8 s fit in one 360 s job ([p13b6r1]
  item 2, which corrects the "125 s per call" of [p13b6]).
- Tested: sync 15000 with request 120000 gives 360000; also 60000, 119996 and the 600000 cap; and a scaled-down run
  (sync 300 ms, request 3 s, every stub call 1.3 s) gets a 9000 ms deadline and ends SUCCEEDED, where the old rule
  gave 1200 ms ([p13b6r1] item 2; `DeployedCompositionSpec` "R7-01" tests).

### 21.4 Replay after the hand-off (P13B-R7-02)

A replay of the same `Idempotency-Key` after a 202 hand-off (tested in `DeployedCompositionSpec`, "R7-02: replay of
a SYNC key after the hand-off"; [p13b6r1] item 3):

1. While the job is `QUEUED` or `RUNNING`, the replay answers **409 `REQUEST_IN_PROGRESS`** (retryable; error shape
   checked). It does not wait for the job.
2. Once the job is `SUCCEEDED`, the replay answers **200** with `Idempotency-Replayed: true`, and its body equals
   `GET /v1/jobs/{jobId}/result`. A second replay gives the same body.
3. No replay starts a workflow, and there is one job item.

So a client that got a 202 polls the job (section 21.2) rather than replaying, or replays only after the job ended.
The smoke test's replay step runs after the job finished, so it expects 200 ([scriptsreadme] `smoke-test.sh`).

### 21.5 Deployed `/readyz`

Deployed readiness reports the checks `token-source`, `workers`, `storage-clients` and `model-clients`; local
readiness reports `runtime-data`, `token-source`, `workers` and `store-capacity` ([p13b6] RISKS, "Deployed /readyz
checks differ from local"; `ServiceComposition` lines 413 to 427 and `DeployedComposition` lines 326 and 327, check
21.8). The deployed checks are in-process only: a probe makes no call to any service, Secrets Manager included
(code comment "law 12: no call to any service on a probe"; [p13b6] VALIDATION RESULTS). `storage-clients` and
`model-clients` test only that the client holders are not closed (the exact conditions are the two `Check` lines in
check 21.8; by code reading). `/readyz` stays 503 with `token-source` false until the first token read succeeds (section 21.6).

### 21.6 Token authentication through the Secrets Manager refresher

- **Source** (`SecretsManagerTokenSource`, rule `services-token-refresh/1`; [p13b6] VALIDATION RESULTS, item 1;
  `Auth.scala` lines 155 to 262). The API token is read from `secrets.apiTokenSecretId` through storage's
  `SecretReader` (`SecretsManagerReader`: `GetSecretValue` of the `AWSCURRENT` version only; [`storage.md`](storage.md)
  section 16.1). The value is the bare token; it authenticates principal `api-client` with every scope ([p13b6]
  ASSUMPTIONS 1).
- **Refresh.** One daemon refresher thread reads the secret; probes and requests never read Secrets Manager. After a
  good read the next read is due 300 s later; after a failed read, 15 s later. A throttled or retryable failure keeps
  the last good token for at most 900 s after that good read, then fails closed. `NotFound`, `AccessDenied`, a
  non-retryable failure or a value that is not a well-formed token fail closed at once (check 21.8).
- **Fail closed.** Until a read succeeds, `/readyz` reports `token-source` false (503) and every authenticated route
  answers 503 `AUTH_UNAVAILABLE`. No log line, message or `toString` contains the token or the secret ID ([p13b6]
  VALIDATION RESULTS; `Auth.scala` scaladoc).
- **Tests** (`SecretsManagerTokenSourceSpec`, 8 tests): success, NotFound, AccessDenied, throttled then ok, refresh and
  rotation, the stale fallback bounded by `maxStale`, an invalid value, a reader that throws or returns null, and a
  service that is 503 until the secret reads, then 200 ([p13b6] FILES CREATED and VALIDATION RESULTS).

### 21.7 Token rotation procedure (review P13B-R7-06)

Only the `AWSCURRENT` version is read, and only every 300 s ([p13bv7] P13B-R7-06; check 21.8). So after a rotation
in Secrets Manager the new token gets 401 and the old one keeps working, each for up to 300 s, until the next
refresh of each running task ([p13bv7] P13B-R7-06). The procedure:

1. Rotate the token in Secrets Manager (a human action; agents never write or read the value).
2. Wait at least 5 minutes, so that every running services task has refreshed.
3. Then switch the clients (the smoke test, any caller) to the new token.

By code reading, if the refresh reads after the rotation fail with a throttled or retryable error, a task keeps the
old token for up to 900 s after its last good read (the stale bound in section 21.6), so the old token can work for
longer than 5 minutes in that case. The alternative named by the reviewer, accepting `AWSPREVIOUS` for a bounded
window, is not implemented. The rotation procedure is a human decision at the Part B gate ([p13bv7] MANUAL ACTION
REQUIRED; [p13bv10] "Earlier findings still open", R7-06).

### 21.8 Read-only checks replayed by `documentation-engineer`

Replayed on 2026-11-18 against the uncommitted working tree, one plain command each, with the absolute form of each
repository-relative path (no `cd`); every command exited 0 and printed the lines shown (the two-file grep printed
absolute file names, shown here relative to the repository root).

```bash
grep -n "val JobModelCalls\|def asyncDeadlineMs\|syncHandOff = true\|Check(\"storage-clients\"\|Check(\"model-clients\"" modules/services/src/main/scala/org/scholarchain/services/deployed/DeployedComposition.scala
# 232:  val JobModelCalls: Long = 3L
# 238:  def asyncDeadlineMs(config: ScholarChainConfig): Long =
# 274:      syncHandOff = true
# 326:            Check("storage-clients", !clients.isClosed && !clients.storage.isClosed),
# 327:            Check("model-clients", !clients.isClosed)
grep -n "val ModelDeadlineMarginMs\|syncHandOff: Boolean" modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala modules/services/src/main/scala/org/scholarchain/services/app/ServiceSettings.scala
# modules/services/src/main/scala/org/scholarchain/services/app/ServiceSettings.scala:145:    syncHandOff: Boolean = false
# modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala:857:  val ModelDeadlineMarginMs: Long = 200L
grep -n "val DefaultRefreshSeconds\|val DefaultRetrySeconds\|val DefaultMaxStaleSeconds\|val RuleVersion: String = \"services-token-refresh" modules/services/src/main/scala/org/scholarchain/services/auth/Auth.scala
# 252:  val RuleVersion: String = "services-token-refresh/1"
# 254:  val DefaultRefreshSeconds: Long = 300L
# 255:  val DefaultRetrySeconds: Long = 15L
# 256:  val DefaultMaxStaleSeconds: Long = 900L
grep -n "AWSCURRENT" modules/storage/src/main/scala/org/scholarchain/storage/aws/SecretsManagerReader.scala
# 19:  * SDK operation: `GetSecretValue` of the `AWSCURRENT` version (no version stage or ID is sent).
grep -n "\.dependsOn(core, rag, storage, entityResolution)" build.sbt
# 238:  .dependsOn(core, rag, storage, entityResolution)
```

### 21.9 Where a degraded semantic retrieval shows (P13B-B8-REPAIR-01, review P13B-R12-02)

Added on 2026-11-18 under work order P13B-B10-DOCS-05 (prose only, no sbt), from test-engineer's P13B-B8-REPAIR-01
report ([p13b8r1] TEST RESULTS and RISKS) and its archived check log ([p13bchk8r1]). Tested in the deployed
composition against stubs on 127.0.0.1 only; nothing has been called live.

- **In the answer summary: yes.** When semantic retrieval degrades, the gap note `No semantic context: ...` is in
  the answer's `summary`. test-engineer's `P13bDeployedQuerySpec` shows it for the Voyage-mismatch case ("No
  semantic context: the query was not embedded: the embedder is unavailable.") and for a throttled S3 Vectors call
  ("No semantic context: the vector index call failed (retryable).") ([p13bchk8r1] lines 2739 and 2742; [p13b8r1]
  TEST RESULTS, "Output from the check"). The note is written by rag's workflow
  (`modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala`, the `GapNote` with
  `s"No semantic context: ${f.text}."`).
- **In `GET /v1/explain/{queryId}`: no.** The explain record does not carry the gap note ("in explain=false" in both
  cases). There the degradation shows only as `retrievalModes=graph` and, by code reading, the port-failure rule
  version ([p13b8r1] RISKS, INFO item). The test's baseline, with semantic retrieval working, also shows
  `retrievalModes=graph` and no gap note ([p13bchk8r1] line 2735, "R12-02 baseline: no semantic gap note; explain
  retrievalModes=graph"). So from `/v1/explain` alone a degraded semantic retrieval looks the same as one that found
  no semantic hits; read the answer summary to tell them apart ([p13b8r1] RISKS).
- This is recorded as INFO for the human, service-engineer and rag-engineer, not as a failure; no change was made
  to the explain record ([p13b8r1] RISKS).

[p13b8r1]: agent-runs/phase-13b/agent-reports/p13b-b8-repair-01-test-engineer-report.md
[p13bchk8r1]: agent-runs/phase-13b/part-b/verification/p13b-b8-repair-01-sbt-check.txt

[p13b6]: agent-runs/phase-13b/agent-reports/p13b-b6-service-engineer-report.md
[p13b6r1]: agent-runs/phase-13b/agent-reports/p13b-b6-repair-01-service-engineer-report.md
[p13b6er]: agent-runs/phase-13b/agent-reports/p13b-b6-er-01-service-engineer-report.md
[p13bv7]: agent-runs/phase-13b/reviews/part-b-round-07-b6-code-reviewer.md
[p13bv10]: agent-runs/phase-13b/reviews/part-b-round-10-repairs-code-reviewer.md
[p13bstatus]: agent-runs/phase-13b/part-b/run-status.md
[models4]: ../prompts/models/models-v4.md
[scriptsreadme]: ../scripts/README.md
[tfreadme]: ../infra/terraform/README.md

[prompt]: agent-runs/phase-10/work-orders/prompt.md
[assign]: agent-runs/phase-10/work-orders/assignments.md
[run-status]: agent-runs/phase-10/run-status.md
[r01]: agent-runs/phase-10/agent-reports/p10-wo-01-domain-engineer-report.md
[r02]: agent-runs/phase-10/agent-reports/p10-wo-02-storage-engineer-report.md
[r03]: agent-runs/phase-10/agent-reports/p10-wo-03-service-engineer-report.md
[rr01]: agent-runs/phase-10/agent-reports/p10-repair-01-service-engineer-report.md
[rev1]: agent-runs/phase-10/reviews/round-01-p10-wo-05-code-reviewer.md
[rev2]: agent-runs/phase-10/reviews/round-02-p10-wo-05-code-reviewer.md
[rr02]: agent-runs/phase-10/agent-reports/p10-repair-02-service-engineer-report.md
[rev3]: agent-runs/phase-10/reviews/round-03-p10-wo-05-code-reviewer.md
[rev4]: agent-runs/phase-10/reviews/round-04-p10-wo-05-code-reviewer.md
[rev5]: agent-runs/phase-10/reviews/round-05-p10-wo-05-code-reviewer.md
[drev1]: agent-runs/phase-10/reviews/docs-round-01-p10-wo-05-code-reviewer.md
[drev2]: agent-runs/phase-10/reviews/docs-round-02-p10-wo-05-code-reviewer.md
[rr03]: agent-runs/phase-10/agent-reports/p10-repair-03-service-engineer-report.md
[rr04]: agent-runs/phase-10/agent-reports/p10-repair-04-service-engineer-report.md
[vr04]: agent-runs/phase-10/verification/p10-repair-04/sbt-check.log
[rr04-before]: agent-runs/phase-10/verification/p10-repair-04/before-fix-run.log
[mutr04]: agent-runs/phase-10/verification/p10-repair-04/mutation/summary.tsv
[mutate04]: agent-runs/phase-10/verification/p10-repair-04/mutate.py
[vr03]: agent-runs/phase-10/verification/p10-repair-03/sbt-check.log
[mutr03]: agent-runs/phase-10/verification/p10-repair-03/mutation/summary.tsv
[mutate03]: agent-runs/phase-10/verification/p10-repair-03/mutate.py
[vr02]: agent-runs/phase-10/verification/p10-repair-02/sbt-check.log
[vr02f1]: agent-runs/phase-10/verification/p10-repair-02/sbt-check-1-network-outage.log
[vr02f2]: agent-runs/phase-10/verification/p10-repair-02/sbt-check-2-stale-host-address.log
[mutr02]: agent-runs/phase-10/verification/p10-repair-02/mutation/summary.tsv
[mutr02rr]: agent-runs/phase-10/verification/p10-repair-02/mutation-run-M10-M11-rerun.log
[mutate02]: agent-runs/phase-10/verification/p10-repair-02/mutate.py
[ragsettings]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala
[ragwf]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala
[v01]: agent-runs/phase-10/verification/p10-wo-01/sbt-check.log
[v02]: agent-runs/phase-10/verification/p10-wo-02/sbt-check.log
[v03]: agent-runs/phase-10/verification/p10-wo-03/sbt-check.log
[vr01]: agent-runs/phase-10/verification/p10-repair-01/sbt-check.log
[mutr01]: agent-runs/phase-10/verification/p10-repair-01/mutation/summary.tsv
[mutr01M18]: agent-runs/phase-10/verification/p10-repair-01/mutation-run-M18-rerun.log
[mutate]: agent-runs/phase-10/verification/p10-repair-01/mutate.py
[m23fix]: agent-runs/phase-10/verification/p10-repair-01/m23-write-mode-with-fix.log
[m23nofix]: agent-runs/phase-10/verification/p10-repair-01/m23-write-mode-without-fix.log
[mut01]: agent-runs/phase-10/verification/p10-wo-01/mutation-no-validator.log
[mut02]: agent-runs/phase-10/verification/p10-wo-02/mutation.log
[mut03]: agent-runs/phase-10/verification/p10-wo-03/mutation/summary.tsv
[ex]: agent-runs/phase-10/verification/p10-wo-03/examples/
[contract]: ../modules/services/src/test/resources/contract/
[cspec]: ../modules/services/src/test/scala/org/scholarchain/services/ContractExamplesSpec.scala
[testkit]: ../modules/services/src/test/scala/org/scholarchain/services/TestKit.scala
[unitspec]: ../modules/services/src/test/scala/org/scholarchain/services/UnitSpec.scala
[routes]: ../modules/services/src/main/scala/org/scholarchain/services/api/Routes.scala
[views]: ../modules/services/src/main/scala/org/scholarchain/services/api/Views.scala
[httptypes]: ../modules/services/src/main/scala/org/scholarchain/services/http/HttpTypes.scala
[router]: ../modules/services/src/main/scala/org/scholarchain/services/http/Router.scala
[host]: ../modules/services/src/main/scala/org/scholarchain/services/http/HttpHost.scala
[paths]: ../modules/services/src/main/scala/org/scholarchain/services/http/Paths.scala
[auth]: ../modules/services/src/main/scala/org/scholarchain/services/auth/Auth.scala
[main]: ../modules/services/src/main/scala/org/scholarchain/services/Main.scala
[p10late01a]: agent-runs/phase-10/agent-reports/P10-LATE-01a-service-engineer.md
[p10late01b]: agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md
[p10late01rev]: agent-runs/phase-10/reviews/P10-LATE-01-code-reviewer.md
[roledeployedspec]: ../modules/services/src/test/scala/org/scholarchain/services/ServiceRoleDeployedSpec.scala
[tf-runtime]: ../infra/terraform/modules/runtime/main.tf
[comp]: ../modules/services/src/main/scala/org/scholarchain/services/ServiceComposition.scala
[settings]: ../modules/services/src/main/scala/org/scholarchain/services/app/ServiceSettings.scala
[cmd]: ../modules/services/src/main/scala/org/scholarchain/services/app/QueryCommand.scala
[qs]: ../modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala
[jobstore]: ../modules/services/src/main/scala/org/scholarchain/services/app/JobStore.scala
[runner]: ../modules/services/src/main/scala/org/scholarchain/services/app/WorkflowRunner.scala
[reads]: ../modules/services/src/main/scala/org/scholarchain/services/app/ReadServices.scala
[explorer]: ../modules/services/src/main/scala/org/scholarchain/services/app/GraphExplorer.scala
[ops]: ../modules/services/src/main/scala/org/scholarchain/services/app/Operations.scala
[res]: ../modules/services/src/main/scala/org/scholarchain/services/resilience/Resilience.scala
[memkv]: ../modules/services/src/main/scala/org/scholarchain/services/ports/MemoryKeyValueStore.scala
[fxload]: ../modules/services/src/main/scala/org/scholarchain/services/ports/FixtureLoader.scala
[semfx]: ../modules/services/src/main/scala/org/scholarchain/services/ports/SemanticFixtures.scala
[source]: ../modules/services/src/main/resources/fixtures/SOURCE.txt
[localconf]: ../modules/services/src/main/resources/services-local.conf
[example-token]: ../modules/services/local/api-token.example
[jobs]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/QueryJobs.scala
[idem]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/IdempotencyKeys.scala
[configmodel]: ../modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala
[build]: ../build.sbt
[p11rev1]: agent-runs/phase-11/reviews/round-01-p11-wo-03-code-reviewer.md
[p11rr03]: agent-runs/phase-11/agent-reports/p11-repair-03-service-engineer-report.md
[p11run-status]: agent-runs/phase-11/run-status.md
[p11vr03]: agent-runs/phase-11/verification/p11-repair-03/gate.log
[p11before03]: agent-runs/phase-11/verification/p11-repair-03/before.log
[p11diff03]: agent-runs/phase-11/verification/p11-repair-03/diff.patch
[p11spec03]: ../modules/services/src/test/scala/org/scholarchain/services/P11Repair03Spec.scala
[p11rr13]: agent-runs/phase-11/agent-reports/p11-repair-13-rag-engineer-report.md
[p11rr14]: agent-runs/phase-11/agent-reports/p11-repair-14-service-engineer-report.md
[p14wo03]: agent-runs/phase-14/agent-reports/p14-wo-03-service-engineer-report.md
[p14wo05]: agent-runs/phase-14/agent-reports/p14-wo-05-pin-updates-reports.md
[p11vr14]: agent-runs/phase-11/verification/p11-repair-14/gate.log
[p11drev1]: agent-runs/phase-11/reviews/docs-round-01-p11-wo-03-code-reviewer.md
[p11wo05]: agent-runs/phase-11/verification/p11-wo-05/sbt-check.plain.log
[p11wo05end]: agent-runs/phase-11/verification/p11-wo-05/end.txt
[p11rr08]: agent-runs/phase-11/agent-reports/p11-repair-08-test-engineer-report.md
[p11cfg]: ../tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11ConfigSpec.scala
[modelfailure]: ../modules/rag/src/main/scala/org/scholarchain/rag/llm/LanguageModel.scala
[p11rev3]: agent-runs/phase-11/reviews/round-03-p11-wo-03-code-reviewer.md
[p11rr21]: agent-runs/phase-11/agent-reports/p11-repair-21-service-engineer-report.md
[p11rr23]: agent-runs/phase-11/agent-reports/p11-repair-23-service-engineer-report.md
[p11diff23]: agent-runs/phase-11/verification/p11-repair-23/comments.diff
[p11spec21]: ../modules/services/src/test/scala/org/scholarchain/services/P11Repair21Spec.scala
[p11before21]: agent-runs/phase-11/verification/p11-repair-21/before-fix-r21-v3.plain.log
[p11gate21]: agent-runs/phase-11/verification/p11-repair-21/gate.plain.log
[p11prefix21]: agent-runs/phase-11/verification/p11-repair-21/prefix-r4-load-summary.txt
[p11fixed21]: agent-runs/phase-11/verification/p11-repair-21/fixed-load-summary.txt
[p11wo05b]: agent-runs/phase-11/verification/p11-wo-05b/sbt-check.plain.log
[p11wo05bstart]: agent-runs/phase-11/verification/p11-wo-05b/start.txt
[p11wo05bend]: agent-runs/phase-11/verification/p11-wo-05b/end.txt
[p11wo05brerun]: agent-runs/phase-11/verification/p11-wo-05b/
[p11wo06]: agent-runs/phase-11/verification/p11-wo-06/sbt-check.plain.log
[p11wo06start]: agent-runs/phase-11/verification/p11-wo-06/start.txt
[p11wo06end]: agent-runs/phase-11/verification/p11-wo-06/end.txt
[p11wo07]: agent-runs/phase-11/verification/p11-wo-07/sbt-check.plain.log
[p11wo07start]: agent-runs/phase-11/verification/p11-wo-07/start.txt
[p11wo07end]: agent-runs/phase-11/verification/p11-wo-07/end.txt
[p11wo07diff]: agent-runs/phase-11/verification/p11-wo-07/code-diff-sha256.txt
