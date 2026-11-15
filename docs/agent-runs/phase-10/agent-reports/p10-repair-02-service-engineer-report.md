# P10-repair-02 service-engineer report

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: service-engineer

WORK ORDER: P10-repair-02. Code review round 2 findings 1 and 2 (MEDIUM, C1) and LOW 5, 7, 8, 9, 10 in `modules/services/**`; the human decisions on findings 3 ("No retry on timeout"), 4 ("Say 'new key' up front", including sub-point d) and 6 ("Accept the sweep"); docs follow-up items a, b, c. Each fix with a failing-before test and mutation evidence; full `sbt check`.

Summary: every finding checked against the code and the JDK 17.0.20 sources; all hold (three refinements under ASSUMPTIONS); every item fixed; 20 new tests; 25 of 25 mutations caught with sha256-checked byte-for-byte restores. `sbt check` run three times: runs 1 and 2 failed only on a Spark `sparkDriver` BindException from the host network change; run 3 passed, `SBT_CHECK_EXIT=0`, 3,795 tests.

FILES CREATED: `modules/services/src/test/scala/org/scholarchain/services/HardeningSpec.scala` (20 tests). Evidence in `modules/services/target/p10-repair-02/`: `sbt-check.log` (run 3), `sbt-check-1-network-outage.log`, `sbt-check-2-stale-host-address.log`, `mutate.py`, `mutation/M01..M25.log`, `mutation/summary.tsv` (27 rows), `mutation-run.log`, `mutation-run-M10-M11-rerun.log`, `baseline-src/`, `baseline-sha256.txt`, `pre-mutation-sha256.txt`, `pre-mutation-sha256-rerun.txt`, `jdk17-src/` (extracted `jdk.httpserver` sources), compile, format, hardening-run and services-test logs.

FILES MODIFIED (under `modules/services/`): main `http/HttpHost.scala`, `app/ServiceSettings.scala`, `ports/MemoryKeyValueStore.scala`, `ServiceComposition.scala`, `Main.scala`, `resilience/Resilience.scala`, `app/QueryService.scala`, `app/JobStore.scala`, `app/ReadServices.scala`, `app/GraphExplorer.scala`, `app/WorkflowRunner.scala`, `app/Operations.scala`; tests `TestKit.scala`, `CapacitySpec.scala`, `ResilienceSpec.scala`, `JobLifecycleSpec.scala`, `QueryApiSpec.scala`, `OperationsSpec.scala`; contract example `src/test/resources/contract/readiness-response.json` (adds `{"name":"store-capacity","ok":true}` after `workers`; the only example changed). Nothing outside `modules/services/**`; no build change, no new library, no module-graph change.

COMMANDS RUN: `services/Test/compile` exit 0; `testOnly ...HardeningSpec` run 1 exit 1 (19/20), runs 2-3 exit 0 (20/20); `services/test` run 1 exit 1, 98/100 (expected contract consequences: readiness body; hung-graph test assumed 3 failures per call), runs 2-3 exit 0, 100/100; scalafmt and scalafmtCheck exit 0; `mutate.py` (25 mutations) exit 0, 23 caught, M10 and M11 survived (test gaps, fixed); `mutate.py M10 M11` both caught; whole-tree sha256 diff after each mutation run TREE-IDENTICAL; `sbt -batch check` three times: 1, 1, 0; read-only `grep`, `sed`, `shasum`, `unzip`, `pgrep`, `caffeinate -w <pid>` to wait; `mv` renamed the two failed logs.

TEST RESULTS:
- Run 1 (`sbt-check-1-network-outage.log`, sha256 `e0d69de3e0d5a51317e7638a1d5e5b4b4a25e36afffff27c8b72ce5930739f18`): exit 1, 1:00:08 PM; adversarial `Failed: Total 1142, Failed 4` (P7AffiliationAdversarialSpec, SparkEndToEndAdversarialSpec, SparkIdentityAdversarialSpec, P7LoaderContentionSpec), each in `beforeAll` with `java.net.BindException: Can't assign requested address: Service 'sparkDriver' failed after 16 retries (on a random free port)!`; everything else passed, services 100.
- Run 2 (`sbt-check-2-stale-host-address.log`, sha256 `3291c4a7554fa42f0d2cafb18b24cf050a04f07547b40eee267528d9402b1f90`): exit 1, 1:18:45 PM; adversarial `Failed: Total 1106, Failed 7`, same BindException (14 occurrences): SparkGraphAdversarialSpec, P7VectorMetadataSpec, P7ExportToLoaderSpec and the four above; no SPARK_LOCAL_IP, no workaround.
- Run 3 (`sbt-check.log`, sha256 `a83eb160ff66d5031f03d43e43e66fb35a2c92bb068546521fffad7f7647fb0b`, 2,325 lines): `SBT_CHECK_EXIT=0`, 0 `[error]`, "Recorded passing gate", `[success]` 1:36:28 PM; per project 886, 43, 267, 100 (services), 682 (1 skipped), 292, 168, 88, 1176, 93; total 3,795, 0 failed. No source newer than the log.
- Services 100 = QueryApiSpec 11, ResilienceSpec 15, JobLifecycleSpec 9, PortsSpec 8, UnitSpec 8, AuthSpec 7, CapacitySpec 6, GraphApiSpec 6, OperationsSpec 4, ContractExamplesSpec 3, LifecycleSpec 3, HardeningSpec 20 (new).
- Mutations: each reverts one fix, runs the targeted spec (must fail on the named test), restores and compares sha256; `summary.tsv` keeps the first M10 and M11 rows (SURVIVED) and the rerun rows (CAUGHT).

## JDK httpserver behaviour (JDK 17.0.20 sources, `sun.net.httpserver`)

- Headers: the dispatcher registers a connection without a thread; on the first byte it calls `requestStarted` and `executor.execute(Exchange)` (`ServerImpl.java:565-578`, `:609-624`); `Exchange.run` reads the request line and headers with blocking reads on the executor thread. The reviewer was right.
- `maxReqTime` runs from the first byte until the request is fully read (right after headers with no body, `ServerImpl.java:829`, or at body EOF, `FixedLengthInputStream.java:63`, `ChunkedInputStream.java:122`); then `maxRspTime` applies. A stalled header or dribbled body holds a thread up to 30 s; for a POST the work-queue wait counts against `maxReqTime` (confirms LOW 7); a bodyless GET waits under `maxRspTime` (120 s).
- The timeout task runs every 1 s and closes the connection, freeing a blocked reader (`:1093-1128`).
- A connection that never sends a byte holds no thread; it is closed after the smaller of `idleInterval` and `maxReqTime`.
- A refused execute closes the connection without a response (`:620`).
- `ExchangeImpl.close` drains up to 64 KiB of unread body (`LeftOverInputStream.close`); closing before `sendResponseHeaders` closes without draining (`ExchangeImpl.java:137-143`).

## Per-finding table (tests in `HardeningSpec` unless named)

| Finding | Change | file:line | Test | Mutation |
|---|---|---|---|---|
| 1 MEDIUM probe starvation | front thread answers only bodyless GET/HEAD `/healthz`, `/readyz`, never reads a body; all else to the work pool; front pool 2 → 64 threads with idle timeout; optional probe listener (4 threads, bodyless probes only, others 404 `ROUTE_NOT_FOUND`, a body closed unread) via `SCHOLARCHAIN_SERVICES_PROBE_PORT` | `HttpHost.scala:168`, `:175`, `:184`, `:217`, `:133`; `ServiceSettings.scala:96`; `Main.scala:74`, `:126` | `:105` (16 partial-header connections + 6 dribbled bodies; probes answer under 1.5 s), `:136`, `:166` | M01-M03 |
| LOW 7 silent cut | exchange waiting longer than `httpQueueWaitMs` (10 s) gets 503 `SERVER_BUSY` with trace ID; JDK limits from settings, validated 2 × queue wait ≤ `maxReqTime` and queue wait + longest deadline < `maxRspTime` | `HttpHost.scala:192-194`, `:358`; `ServiceSettings.scala:92`, `:141`; `Main.scala:124` | `:179`, `:248` | M04 |
| 2 MEDIUM store never recovers | expiry-ordered index (sweep visits only expired items; refusal sweeps only when something expired); local retention removes `EvidenceBundle` and `QuerySession` items one job TTL after write; byte cap min(512 MiB, `maxMemory`/8) with 256 bytes overhead per item; readiness check `store-capacity` (not ready above 90 %), readiness runs a due sweep; gauges `scholarchain_store_fill_percent`, `_store_bytes`, `_store_capacity_bytes` | `MemoryKeyValueStore.scala:55`, `:88`, `:119`, `:145`, `:151-155`, `:161`, `:329`; `ServiceComposition.scala:147`, `:219`, `:304`, `:331`; `ServiceSettings.scala:119`, `:207-233` | `:274`, `:302`, `:325` (full store 503 and `store-capacity` false; after 61 s swept, next query 200) | M05-M08, M10 (rerun) |
| 3 human decision graph timeout | one 4,500 ms budget per graph call (`GraphBudget.of` = rag timeout − 10 %); timed-out attempt never retried; fast failure retried only if at least half the attempt timeout remains after backoff; `graphAttempts` fixed at 3, no longer from `maxWorkflowRetries`; hung-graph test uses `breakerFailures = 1` | `Resilience.scala:233`, `:287-289`; `QueryService.scala:61`; `ServiceSettings.scala:102-103`, `:197` | `:376`, `:402`, `:434`; `ResilienceSpec:312` | M11 (rerun), M12-M14 |
| 4 human decision "new key" | first keyed failure whose key now replays it ends with `KeyUsedUpSuffix` (`retryable`, Retry-After unchanged); sub-point (d) re-read failure ends with `KeyMayBeUsedSuffix`; replays unchanged | `QueryService.scala:268-284`, `:323`, `:420`, `:690` | `:452`, `:472`; `JobLifecycleSpec:66`, `:132` | M15-M17 |
| 6 human decision sweep | behaviour unchanged; comments and tests state it: a 409 lasts until the first write or readiness check at least 60 s after the last sweep, then the key is free | `MemoryKeyValueStore.scala` doc; `QueryService.scala:228-230` | `QueryApiSpec:282` (409, purged by `/readyz`, same key runs fresh) | M09 |
| LOW 5 rejected uncounted | `DownstreamMonitor.rejected` counts as trouble; abstention from local rejections becomes FAILED `SERVER_BUSY`; `Downstream.error` maps local capacity to `SERVER_BUSY`; explorer too | `Resilience.scala:147`, `:150`, `:274`; `QueryService.scala:644-660`; `JobStore.scala:36`; `GraphExplorer.scala:234` | `:512` | M18 |
| LOW 8 shutdown race | after `active.put` check `stopping`; if set, cancel slot, move own job to FAILED `NOT_READY`, answer 503 | `QueryService.scala:315`, `:323` | `:590` | M19 |
| LOW 9 single watchdog | separate deadline and reconcile schedulers, 2 threads each, `setRemoveOnCancelPolicy(true)` | `WorkflowRunner.scala:49`, `:92-96`; `QueryService.scala:476` | `:613` | M20, M21 |
| LOW 10 stale release | `admit()` returns a ticket (trial generation); `release(ticket)` clears only the current trial | `Resilience.scala:82`, `:114` | `:638`; `ResilienceSpec` | M22 |
| item a job result | `/v1/jobs/{id}/result` for FAILED, TIMED_OUT, CANCELLED: `retryable: false`, no Retry-After, message ends with `FinalFailureSuffix` | `ReadServices.scala:37`; `QueryService.scala:714` | `:658` | M23 |
| item b retry hints | one `Downstream.retryAfter(code)` for direct and stored errors: CAPACITY_EXCEEDED 30; DOWNSTREAM_UNAVAILABLE, NOT_READY 5; SERVER_BUSY, REQUEST_IN_PROGRESS 1; other retryable 2; non-retryable none; refused start stores the store's code | `JobStore.scala:20`; `QueryService.scala:683`, `:606` | `:678` | M24 |
| item c replay without permit | idempotency decision before the sync-wait permit; only starting a workflow takes the permit; a lost key race re-decides while holding it | `QueryService.scala:183`, `:239` | `:710` | M25 |

## Changes for the docs pass

- Status mapping: readiness check `store-capacity`; local pool refusal 503 `SERVER_BUSY` (Retry-After 1) instead of 502 `DOWNSTREAM_FAILURE`, stored code `SERVER_BUSY`; request queued over 10 s → 503 `SERVER_BUSY`; code-consistent Retry-After for stored errors; job result endpoint per item a; keyed first-failure suffixes per finding 4; sync same-key replay never 429; probe listener 404 for non-probes.
- Timeout and pool policy: graph one 4,500 ms budget, no retry on timeout, at most 3 attempts for fast failures, graph breaker trial lease 10 s; KV and semantic unchanged (2,000 ms per attempt, timeouts retried, `1 + maxWorkflowRetries` attempts); HTTP 64 front threads, 16 workers, queue 64, queue wait 10 s, JDK limits 30/120/30 s from settings, optional probe listener 4 threads; timers 2 + 2 threads; store min(512 MiB, heap/8), not ready above 90 %, local retention of bundles and audit records equal to the job TTL.
- Readers of `operations.maxWorkflowRetries`: core `ConfigModel.scala:259`, `ConfigSchema.scala:158`, `ConfigValidator.scala:289` (≥ 0); services `ServiceSettings.from` (KV and semantic `readAttempts` only), `services-local.conf:71`; test fixtures in core and spark; `docs/rest-api.md:751`, `:1564-1589`; `README.md:2688`. None in rag, storage, hadoop, entity-resolution, spark main code, infra, scripts.
- Contract examples: only `readiness-response.json`.

VALIDATION RESULTS: `scalafmtCheckAll`, `scalafmtSbtCheck` pass in `sbt check`; no compile warnings; tree identical to `pre-mutation-sha256-rerun.txt` (71 files) after mutation runs; restores wrote original bytes (no `cp -p`); no secret, no `.env*`; `local/api-token.example` and fixtures untouched; test marker never read or written.

ASSUMPTIONS:
1. Finding-4 wording scope (the agent disagrees in part; for human review): the "new key" suffix is added only where a same-key retry would replay the failure. Failures that leave no stored key (queue full, refused creation, refused key write whose re-read finds no key) keep their message, since the same key still works. Where the outcome is not yet recorded (refused terminal write being reconciled, failed job read, timeout write reconciling), the message says a same-key retry returns the recorded outcome, which may be the answer (`JobLifecycleSpec:49` replays a 200). Narrower than the literal decision text.
2. Local retention also covers `QuerySession` (30-day audit TTL, 300 KB-bounded audit records; bundles bounded by the 400 KB item limit; the reviewer attributed 300 KB to bundles). Done in the store, the only place that frees memory; a durable store keeps the contract TTLs.
3. The 256-byte per-item overhead and heap/8 cap are estimates, not measured heap.
4. LOW 7's silent close applies only to requests with a body; finding 1's diagnosis confirmed.
5. `ServiceSettings.from` gained a `maxHeapBytes` parameter (default `Runtime.maxMemory`) for testability.

RISKS: runs 1 and 2 failed on Spark `sparkDriver` binding from host network churn; run 3 passed with no change; no guard or permission block. Probes on the main port can still be starved by 64 or more concurrent stalled connections (only the probe listener isolates them, if its port is not client-exposed); a `SERVER_BUSY` rejection of a request with a body drains up to 64 KiB on a front thread; dribbled bodies can hold work threads up to 30 s (slows the API, not probes). A store with neither writes nor readiness checks does not sweep. Timing-dependent tests with generous margins.

MANUAL ACTION REQUIRED: human reviews assumption 1 (finding-4 message scope); optionally use the probe listener in deployment.

BLOCKED-ON OWNER: none. Optional: infra-engineer (`SCHOLARCHAIN_SERVICES_PROBE_PORT` in the ECS task definition, target-group health check on it); build-engineer (`docker/services/Dockerfile` HEALTHCHECK on the probe port if added); documentation-engineer (changes above).

BLOCKED-ON EVIDENCE: none; no live AWS, container run, or load test.

NEXT GATE: `code-reviewer` round 3, then the human gate.

## Orchestrator verification (2026-11-15)

- sha256 of all three logs match the report. `sbt-check.log` ends `SBT_CHECK_EXIT=0`, 0 `[error]` lines, totals sum to 3795. `find modules/services/src -newer sbt-check.log`: no file.
- `mutation/summary.tsv`: 27 rows, 27 RESTORED; the two SURVIVED rows are M10 and M11 first runs, both caught on rerun.
- No file changed outside `modules/services/**` besides the earlier P10 work and the docs.
- Evidence copied to `verification/p10-repair-02/` with `SHA256SUMS` (114 files). `jdk17-src/` (extracted OpenJDK sources, third-party GPL code) was NOT copied into the repository evidence; it stays in `modules/services/target/p10-repair-02/` (gitignored). The JDK line references above can be re-checked against the OpenJDK 17.0.20 `jdk.httpserver` sources.
