# Phase 14 repair 03: the smoke test refused the documented 202 hand-off mode

**Defect (live evidence).** Smoke test 2026-11-19T12:43:07Z (image `54260c8`): the query exceeded the 15 s synchronous deadline (planner 0.9 s, embedding 0.4 s, vector search 0.5 s, synthesis 12.0 s, all OK) and the API handed it off with HTTP 202 `{"queryId":"qry-…","mode":"asynchronous","jobId":"job-…","status":"RUNNING","statusUrl":"/v1/jobs/job-…"}`. `scripts/smoke-test.sh` failed: "the 202 body does not follow the hand-off contract {queryId, mode: async, …}".

**Diagnosis (orchestrator).** The script expected `"async"` (`scripts/smoke-test.sh:25, 345`); the API (`QueryCommand.scala:10`, `Views.scala`) and the documented contract (`docs/rest-api.md:596, 2084`) say `"asynchronous"`. The offline test's fake answered `"async"`, so the offline tests passed. A script bug, not an API bug: recorded as BLOCKED on an infra-engineer change (`run-status.md`).

**Routed to.** infra-engineer, `work-orders/P14-WO-07-infra-engineer.md` (scope `scripts/**`; no AWS call).

**Fix.** The hand-off check requires exactly `"asynchronous"`; the fake reads the wire value from `QueryCommand.scala` and the test asserts `Views.scala` writes it, so they cannot drift; new cases refuse `async`, `synchronous`, `ASYNCHRONOUS` and a missing mode (`agent-reports/p14-wo-07-infra-engineer-report.md`). Fail-before reproduces the live failure (`verification/p14-wo-07/fail-before-mode.log`); after: 85 smoke checks, 17 script test files pass, `bash -n` and `shellcheck` clean.

**Validated by.** code-reviewer APPROVE WITH CONDITIONS (`reviews/p14-wo-07-code-reviewer.md`), which also checked the never-run job-following path (job route, job view, states, result, replay) against the services code.

**Fix commit.** `b0a51ff` ("phase-14 infra-engineer: smoke test accepts the documented 202 mode \"asynchronous\""). No stack change, so no plan or apply.

**Re-run in a fresh context (live).** Smoke test 2026-11-19T13:01:55Z: **PASSED**: 202 hand-off (mode asynchronous), job `job-1795093317166cc99068c8d070629` SUCCEEDED on poll 2, 3 claims all VERIFIED with evidence IDs, evidence 200, replay `Idempotency-Replayed: true`, no token 401 (`target/smoke/course-20261119T130155Z/`, archived).
