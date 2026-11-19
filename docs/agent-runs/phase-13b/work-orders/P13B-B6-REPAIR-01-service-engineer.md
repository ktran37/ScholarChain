# Work order P13B-B6-REPAIR-01: dashboard test alignment, job deadline, batch safety, evidence (service-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources: `reviews/part-b-round-07-b6-code-reviewer.md` (P13B-R7-01 to R7-08); `agent-reports/p13b-b2-repair-02-build-engineer-report.md` (the gate is red on `DashboardEventsSpec`); `agent-reports/p13b-b7-follow-02-infra-engineer-report.md` (new vector widget query). All limits and host rules of `work-orders/P13B-B6-service-engineer.md` apply ($0, no external call, territory `modules/services/**`, one plain Bash command per call with no `cd ... &&`, sbt in the foreground one at a time, never `dangerouslyDisableSandbox`, no Bash command containing "secret", "credentials" or ".key").

The ER firewall wiring is **not** in this order (entity-resolution-engineer builds the API first; a later order wires it).

## Changes

1. **Gate fix (red now).** `DashboardEventsSpec` looks for `event like /vector/` in `infra/terraform/modules/observability/main.tf`; infra-engineer changed the vector widget to `filter event = 'vector_call' | stats count(*) as calls, sum(resultCount) as results, avg(latencyMs) as avgMs, pct(latencyMs, 95) as p95Ms by index, operation, outcome` over the services, loader and worker log groups (read the file). Align the test to the new query and check that every field the widget uses (`event`, `index`, `operation`, `outcome`, `resultCount`, `latencyMs`) is present in `vector_call` lines; drop the `status` field from the event if nothing uses it any more (say which).
2. **R7-01 (human decision, 2026-11-18, chat answer "Derive from model budget (Recommended)").** In deployed mode set the async job deadline to `min(600000, max(4 × synchronousDeadlineMs, 3 × models.requestTimeoutMs))` (360 s at 120 s), keeping the `jobTtlSeconds` check; local mode unchanged. A test that the default deployed settings let one model call of `requestTimeoutMs` finish inside a job. Correct the per-call bound statement (the B6 report's "125 s per call" never applied under the old deadline).
3. **R7-02 (test).** Pin the replay answers after a sync-to-202 hand-off: 409 `REQUEST_IN_PROGRESS` while the job runs, then 200 with the same answer once it has SUCCEEDED. (infra-engineer already made `smoke-test.sh` accept 202 and poll.)
4. **R7-03.** Under `Access.Deployed`, `loader` and `embedding` require `embeddingProvider = voyage` (exit 3 otherwise); `entity-resolution` will require `llmProvider` anthropic or bedrock (put the check in now). Tests.
5. **R7-04.** Every `batch_run` outcome, including TIMEOUT (7) and INTERNAL (8), carries the family's static provenance (family, `--snapshot`, `--run-id`, input path, output target, rule version) and a counter snapshot; the summary is written after the family thread has stopped or after a bounded wait, so it is the last line. Test the timeout case.
6. **R7-05 (evidence).** Redo the R6-03 fail-before exactly: delete the forwarding member from `GuardedModel` (not just `override`), run `sbt -batch "services/testOnly org.scholarchain.services.DeployedCompositionSpec"`, keep the failing output, restore. Paste the failing lines in your report (the orchestrator archives them).
7. **R7-07 (NIT).** Derive the adjudication config from the adapter (`adapter.config(base)`) so a caller cannot name one prompt and send another.
8. **R7-08 (NIT).** Stop the token refresher thread if composition fails after the `Authenticator` is built; treat `[::1]` and all of `127.0.0.0/8` as loopback in the deployed refusal; restore the local-mode error precedence (token-source check before bind parsing) or say why not.

## Verification and report

`sbt -batch services/test`, then one `sbt -batch check` (must pass: this order makes the gate green again). Report contract (STATUS ... NEXT GATE), FIXED / NOT FIXED per item, real counts and exit codes, the R7-05 failing output verbatim.
