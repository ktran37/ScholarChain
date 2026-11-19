# P14-WO-07 (infra-engineer): smoke test expects mode "async"; the API contract says "asynchronous"

Owner: infra-engineer. Paths: `scripts/**` only.

## Evidence (live, Phase 14, image `54260c8`)

`scripts/smoke-test.sh --env course --question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic` (2026-11-19T12:43:07Z): the query exceeded the 15 s synchronous deadline (planner 0.9 s, query embedding 0.4 s, vector search 0.5 s, synthesis 12.0 s, all OK) and the API handed it off with HTTP 202 and body `{"queryId":"qry-…","mode":"asynchronous","jobId":"job-…","status":"RUNNING","statusUrl":"/v1/jobs/job-…"}` (`target/smoke/course-20261119T124307Z/query.body`). The script failed: "the 202 body does not follow the hand-off contract {queryId, mode: async, jobId, status, statusUrl: /v1/jobs/<jobId>}". `scripts/smoke-test.sh:25` and `:345` expect `"async"`; the API (`modules/services/.../app/QueryCommand.scala:10`, `ASYNC extends ResponseMode("asynchronous")`) and the documented contract (`docs/rest-api.md:596`, `:2074`, `:2084`) say `"asynchronous"`. The offline script tests did not catch it (their fake presumably answers `"async"`).

## Do

1. Make `scripts/smoke-test.sh` check the hand-off body against the documented contract: `mode == "asynchronous"` (only that value), plus the existing queryId/jobId/status/statusUrl checks; fix the header comment and the failure message to name `asynchronous`.
2. Fix the offline test and its fake so they produce the real contract value, and add a case showing that a 202 body with `mode "async"` is now refused and `"asynchronous"` accepted (fail-before shown).
3. Grep `scripts/**` (and its fixtures and fakes) for any other place that assumes `"async"` as a mode value, and fix confirmed ones the same way. Do not touch `modules/**` or `docs/**`.
4. Run `bash -n` and shellcheck on the changed scripts and `scripts/test/run-all.sh` in the foreground with real output.

## Do not

- No AWS, network or model call; no credentials; no `deploy.sh`/`plan.sh`; no change outside `scripts/**`.

## Report

The structured contract (STATUS ... NEXT GATE).
