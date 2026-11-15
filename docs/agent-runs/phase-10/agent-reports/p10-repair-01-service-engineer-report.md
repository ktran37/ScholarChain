# P10-repair-01 service-engineer report

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: service-engineer

WORK ORDER: P10-repair-01. Code review round 1 findings 1-6 in `modules/services/**`, each with a test failing before and passing after, with fault-injection evidence; LOW findings 7-12; finding 13 no change. Orchestrator scope addition: UnitSpec thin-route title versus its check; `explorerTimeoutMs` default.

Summary: all 13 findings confirmed against the code, none disputed; findings 1-12 fixed (none only justified); `sbt check` 3,775 tests, 0 failures; no rag change needed.

FILES CREATED (under `modules/services/`): `src/test/scala/org/scholarchain/services/JobLifecycleSpec.scala` (9 tests: findings 2, 4, 7, 8, shutdown part of 12); `CapacitySpec.scala` (6 tests: findings 5, 6). Evidence in `target/p10-repair-01/`: `sbt-check.log` (sha256 `eabd2e9dc9d8fe0f4b99e199ed6dbe142858364ec0e480c6467c9ec0a23b09ec`), `mutate.py`, `mutation/M01..M22.log`, `mutation/summary.tsv`, `mutation-run.log`, `mutation-run-M18-rerun.log`, `m23-write-mode-with-fix.log`, `m23-write-mode-without-fix.log`, `baseline-src/`, `baseline-sha256.txt`, `pre-mutation-sha256.txt`, compile, test and format logs.

FILES MODIFIED: main `resilience/Resilience.scala`, `app/ServiceSettings.scala`, `ports/MemoryKeyValueStore.scala`, `http/HttpTypes.scala`, `http/HttpHost.scala`, `app/JobStore.scala`, `app/WorkflowRunner.scala`, `app/QueryService.scala`, `app/ReadServices.scala`, `app/Operations.scala`, `app/GraphExplorer.scala`, `api/Routes.scala`, `ServiceComposition.scala`; tests `TestKit.scala`, `ContractExamplesSpec.scala`, `UnitSpec.scala`, `ResilienceSpec.scala`, `LifecycleSpec.scala`, `GraphApiSpec.scala`, `OperationsSpec.scala`. Not modified: `Main.scala`, `api/Views.scala`, every contract example JSON, everything outside `modules/services/**`.

COMMANDS RUN: `services/compile` exit 0 (no warnings); `services/scalafmt services/Test/scalafmt services/Test/compile` exit 1 (helper `eventually` clashed with munit's; renamed `waitFor`); `services/Test/compile` exit 0; `services/test` exit 1, 79/80 (finding-10 test `limit=2` with only 2 neighbours; changed to `limit=1`); `testOnly ...GraphApiSpec` exit 0, 6/6; scalafmt and scalafmtCheck exit 0; `python3 -I .../mutate.py` (22 mutations) exit 0, M18 survived first; `mutate.py M18` after setting the test offset to `Int.MaxValue`: targeted test failed; `SERVICES_WRITE_EXAMPLES=1 ... ContractExamplesSpec` exit 1 with the fix, exit 0 with the verdict line removed, file restored (sha256 equal); `sbt -batch check > .../sbt-check.log; echo SBT_CHECK_EXIT=$? >> ...`: `SBT_CHECK_EXIT=0`; read-only `shasum`, `grep`, `diff`, `cp -p` exit 0; two wait loops ended exit 144 (`pkill`; one spun the CPU, never touched sbt).

TEST RESULTS: `[success] Total time: 897 s (0:14:57.0), completed Nov 15, 2026, 11:49:55 AM`, "Recorded passing gate", `SBT_CHECK_EXIT=0`; 2,326 lines, 0 `[error]`. Per project 886, 43, 168, 267, 292, 682 (1 skipped, pre-existing), 88, 80 (services), 1176, 93; total 3,775, 0 failed, 0 errors. Services 80: QueryApiSpec 11, ResilienceSpec 15 (+5), JobLifecycleSpec 9 (new), PortsSpec 8, UnitSpec 8, AuthSpec 7, CapacitySpec 6 (new), GraphApiSpec 6 (+1), OperationsSpec 4 (assertions added), ContractExamplesSpec 3 (+1), LifecycleSpec 3 (+1). No source newer than the log. Fault injection: each mutation restores pre-repair behaviour, runs the targeted spec, expects the named test to fail, restores byte for byte with sha256 compared; whole-tree sha256 diff against `pre-mutation-sha256.txt` printed TREE-IDENTICAL; M01-M22 all caught and RESTORED after the M18 fix; `summary.tsv` keeps both M18 rows.

## Per-finding table

| Finding | Change | Test | Mutation |
|---|---|---|---|
| 1 HIGH stuck half-open trial | `Resilience.scala:223` releases the trial on `Interrupted`; `:237` `finally` resolves every acquired call once; `:99` `release()`; `:56` `refusing`; trial lease reclaims a lost trial; `Operations.scala:59` readiness uses `!b.refusing` | ResilienceSpec:241, :268 | M01, M02 |
| 2 HIGH non-terminal jobs | `QueryService.scala:387` watchdog decides from stored record; `:302` every job (sync too) has a watchdog; `:399`, `:413` refused write settled then reconciled (200 ms doubling to 30 s, until terminal or past TTL); `:555` refused start fails the job | JobLifecycleSpec:49 (SUCCEEDED put refused twice: sync 502, job SUCCEEDED, same-key retry replays 200), :81 (always refused: sync and async TIMED_OUT), :102 | M03-M06 |
| 3 MEDIUM graph timeouts uncounted | `ServiceSettings.scala:140` `GraphBudget`: per-attempt = (rag `queryTimeoutMs` − 10% − backoffs) / attempts = 1,480 ms locally, 3 attempts ≈ 4,500 ms < 5,000; `:127` `graphProblems`; `ServiceComposition.scala:183` refuses settings that do not fit | ResilienceSpec:296, :308 (graph hung 20 s, rag timeout 1,000: breaker opens, `/readyz` breaker-graph false, next read 503) | M07 |
| 4 MEDIUM replay semantics | `QueryService.scala:454`, `:643` `replayedFailure`: original code and status, `retryable: false`, no `Retry-After`, fixed message, `Idempotency-Replayed: true`; `:340-375` ambiguous `createKey` re-read (ours → Ready, absent → cancel, other → re-decide) | JobLifecycleSpec:114, :143, :160 | M08, M09 |
| 5 MEDIUM probe starvation | `HttpHost.scala:125` front pool (`probeThreads`) answers `/healthz`, `/readyz`, hands the rest to the work pool; AbortPolicy → 503 `SERVER_BUSY`; caller-runs removed; `QueryService.scala:182` `maxSyncWaits` 12 < `httpThreads` 16 | CapacitySpec:51, :118, :152 | M10, M11, M12 |
| 6 MEDIUM unbounded store | `MemoryKeyValueStore.scala:75` TTL sweep (`<= now`, on write at most every 60 s and before a capacity refusal); `:101` cap 500,000 items or 512 MiB → `LimitExceeded("MemoryStoreCapacity")`; `JobStore.scala:18` → 503 `CAPACITY_EXCEEDED`, `Retry-After: 30` | CapacitySpec:159, :187, :223 | M13, M14 |
| 7 LOW cancel owned only | `JobStore.scala:189` `CreateError(ambiguous)`; taken job ID never cancelled; `QueryService.scala:270-274` cancels only a job matching this request's queryId, principal, digest, createdAt | JobLifecycleSpec:188 | M15 |
| 8 LOW latch | `QueryService.scala:287` `countDown` in `finally`; `await` bounded by async deadline; slot cancelled on throw | JobLifecycleSpec:212 | M16 |
| 9 LOW evidence scoping | `EvidenceIndex` keyed by (principal, evidenceId), filled at `QueryService.scala:544`; `ReadServices.scala:79` checks bundle → query → job → principal | LifecycleSpec:199 | M17 |
| 10 LOW cursor overflow | `GraphExplorer.scala:440` offset capped at total; end in Long | GraphApiSpec:139 | M18 (rerun) |
| 11 LOW write mode, readyz | `TestKit` `ExampleMode`: write mode writes to `target/contract-examples/` and fails by design; ContractExamplesSpec asserts 13 comparisons; `Routes.scala:162` `/readyz` 503 body adds `traceId`, `requestId` | ContractExamplesSpec:139; OperationsSpec:90 | write mode exit 0 before / 1 after; M19 |
| 12 LOW shutdown, pools | `ServiceComposition.scala:123` idempotent graceful stop (`/v1` 503 `NOT_READY`; queued cancelled, running given 10 s then interrupted; remaining FAILED `NOT_READY`; `HttpHost.scala:111` 2 s grace); `Resilience.scala:137` `TimedPool` bounded at 256, overflow `Rejected` (not counted by breaker) | JobLifecycleSpec:264; ResilienceSpec:340 | M20, M21 |
| 13 | none | none | none |
| Scope addition | `UnitSpec:211` storage-api imports in `api/` and `http/` limited to `GraphValue`, `JobState`, `QueryJobRecord` (other symbol, wildcard or fully qualified use fails; title says so); `explorerTimeoutMs` default 3,000 → 10,000 and `graphTimeoutMs` default 5,000 → 1,480, equal to `ServiceSettings.from` locally (ResilienceSpec:296 asserts) | UnitSpec | M22 |

## Changes for the docs pass

- Route table unchanged.
- Status mapping: new 503 `SERVER_BUSY` (retryable, `Retry-After: 1`; work pool full; also graph explorer when the downstream pool refuses); new 503 `CAPACITY_EXCEEDED` (retryable, `Retry-After: 30`); 429 `QUEUE_FULL` also covers the sync-wait bound; same-key replay of FAILED or TIMED_OUT returns the original code and status with `retryable: false`, no `Retry-After`, message "the original request with this Idempotency-Key did not succeed and is not run again; send a new Idempotency-Key to try again", `Idempotency-Replayed: true`; replayed CANCELLED gives 409 `JOB_CANCELLED`; a sync request whose result write was refused gets the store's typed 5xx (retryable) and a same-key retry replays the reconciled outcome; stored job error codes may now include `NOT_READY` (shutdown) and `DOWNSTREAM_*` (refused start); `/readyz` 503 body adds `traceId`, `requestId`; HALF_OPEN with trial in flight shows not ready.
- Timeout policy: graph per attempt 1,480 ms locally (was 5,000), 3 attempts + 60 ms backoff, below rag's 5,000; sync deadline also has a watchdog; refused job writes reconciled 200 ms doubling to 30 s until terminal or past TTL; shutdown 10 s drain + 2 s HTTP grace; pools HTTP 16 workers, queue 64 (beyond → 503), 2 front/probe threads, at most 12 concurrent sync waits, 256 downstream threads; store 500,000 items or 512 MiB, sweep at most every 60 s.
- Contract examples unchanged; write-mode regeneration identical.

VALIDATION RESULTS: `scalafmtCheckAll`, `scalafmtSbtCheck` pass in `sbt check`; compile no warnings; no build change, no new library, no module-graph change; rag only read; no `.env*`, no secret, nothing outside `modules/services/**`; fixtures and `local/api-token.example` untouched.

ASSUMPTIONS: (1) finding-4 replay rule follows the orchestrator's reversible default; the first, non-replay failure stays `retryable: true` with `Retry-After` (meaning retry with a new key). (2) A job not settled before shutdown becomes FAILED `NOT_READY`, not CANCELLED. (3) After a job's 24 h TTL its evidence is unreachable by ID (principal check goes through the job); the bundle is kept. (4) New codes `SERVER_BUSY`, `CAPACITY_EXCEEDED` rather than reusing `NOT_READY`. (5) A capacity refusal counts as an answer for the breaker.

RISKS: no hook or permission block; Stop hook reported "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes." during the run, then the real `sbt check` logged "Recorded passing gate" (marker never read or written). Trade-off: per-attempt graph timeout 1,480 ms, so a healthy Neptune query over about 1.5 s fails and counts against the breaker (alternative: fewer attempts, a human call). Rag-owned, optional: `BoundedGraph` unbounded cached pool; `withTimeout` does not catch `InterruptedException` (`NonFatal` excludes it), so services treats it as "no outcome" and the watchdog or shutdown settles the job. Timing-based tests have generous margins, not proven on slower machines. A store down longer than the job TTL leaves the job non-terminal.

MANUAL ACTION REQUIRED: human decides at the gate on the finding-4 replay semantics and the graph-timeout trade-off; previously listed items stay open (409 `IDEMPOTENCY_KEY_EXPIRED`, authenticated `/metrics`, no takeover of expired keys).

BLOCKED-ON OWNER: none. Optional: rag-engineer (bounded pool in `BoundedGraph`, `InterruptedException` in `withTimeout`); documentation-engineer (new codes, replay rule, readyz fields, timeout and pool policy).

BLOCKED-ON EVIDENCE: none for this repair; no live AWS, container run, or load test.

NEXT GATE: `code-reviewer` round 2, then the human gate.

## Orchestrator verification (2026-11-15)

- `target/p10-repair-01/sbt-check.log` ends `SBT_CHECK_EXIT=0`, 0 `[error]` lines, `Passed: Total` lines sum to 3775, sha256 matches. `find modules/services/src -newer` the log: no file.
- `mutation/summary.tsv`: 23 rows, 23 RESTORED, 22 "targeted test failed"; the one other row is M18's first run ("TEST PASSED (mutation survived)"), as reported; the M18 rerun row is caught.
- No file changed outside `modules/services/**` besides P10-WO-01, 02 and the docs pass.
- Evidence directory copied to `verification/p10-repair-01/` with `SHA256SUMS` (105 files).
