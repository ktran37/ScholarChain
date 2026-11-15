# P10-repair-03 service-engineer report

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: service-engineer

WORK ORDER: P10-repair-03. Review round 3 findings in `modules/services/**`: R3-3 (human decision "Split by case"), R3-1, R3-4, R3-5 (with AUTH_UNAVAILABLE, orchestrator addition), R3-6, R3-2 code part, R3-8, R3-9 reruns; the `MemoryKeyValueStore.scala` comment route name (orchestrator addition). Each fix with a failing-before test and mutation evidence; every sha256 list saved as a file; full `sbt check`.

Summary: every finding checked and holds; one extra issue (AUTH_UNAVAILABLE answered directly with 30 s while the table said 2, the orchestrator's item 1). 13 new tests (services 100 → 113). 20 mutations caught (17 new plus M02, M13, M14 reruns), each restored byte for byte (sha256). `sbt check` passed first run: `SBT_CHECK_EXIT=0`, 3,808 tests, 0 failed, 0 BindException.

FILES CREATED: `modules/services/src/test/scala/org/scholarchain/services/ReviewRound3Spec.scala` (13 tests). Evidence in `modules/services/target/p10-repair-03/`: sha256 lists `baseline-sha256.txt` (72 files), `pre-mutation-sha256.txt`, `post-mutation-sha256.txt`, `final-sha256.txt` (73 each); comparisons `baseline-vs-pre-mutation.diff`, `pre-vs-post-mutation.diff` (TREE-IDENTICAL), `pre-mutation-vs-final.diff` (TREE-IDENTICAL); `changed-files.txt`, `evidence-sha256.txt`, `baseline-src/`; `mutate.py`, `mutation/M*.log` (20), `mutation/summary.tsv` (20 rows), `mutation/failing-tests.txt`, `mutation-run.log`; `compile-1.log`, `round3-run-1.log`, `services-test-1.log`, `format.log`, `sbt-check.log`; `jdk17-src/java.base/sun/nio/ch/ServerSocketChannelImpl.java` (third-party GPL, not for `docs/`).

FILES MODIFIED (under `modules/services/`): main `Main.scala`, `ServiceComposition.scala`, `api/Routes.scala`, `app/GraphExplorer.scala`, `app/JobStore.scala`, `app/QueryService.scala`, `app/ReadServices.scala`, `app/ServiceSettings.scala`, `auth/Auth.scala`, `http/HttpHost.scala`, `http/HttpTypes.scala`, `http/Router.scala`, `ports/MemoryKeyValueStore.scala`; test `HardeningSpec.scala`. Nothing outside `modules/services/**`; no library, build or module-graph change; no contract example changed.

COMMANDS RUN: `services/Test/compile` exit 0; `testOnly ...ReviewRound3Spec` exit 0, 13/13; `services/test` exit 0, 113/113; `services/scalafmtAll services/scalafmtCheckAll` exit 0 (5 files reformatted); `python3 -I .../mutate.py` `MUTATE_EXIT=0`, 20/20 caught and restored; `sbt -batch check` exit 0; `shasum -a 256` lists and `diff` saved as files; `unzip` of one JDK source file; read-only `grep`, `sed`, `pgrep`, `ps`; `caffeinate -w <pid>` / `-t 170` to wait.

TEST RESULTS: `sbt-check.log` (sha256 `ab98dc6b97314107d926b9b41b03895eb50767e652e8a8d1088320dfdf661b36`, 2,325 lines) ends `SBT_CHECK_EXIT=0`; `[success] Total time: 882 s, completed Nov 15, 2026, 2:38:38 PM`; 0 `[error]`, 0 BindException; per project 886, 292, 43, 682 (1 skipped), 88, 168, 113 (services), 267, 1176, 93 = 3,808, 0 failed; no source newer than the log; "Recorded passing gate" written by the hook (F9), marker not read, listed or written. Services 113 = 100 + ReviewRound3Spec 13 (HardeningSpec still 20: two edited, none removed). Mutations (`summary.tsv` sha256 `e80519c926301a34886d52ef1d533ee1bdce7d07efe29531de3dadefdb55050d`): every row "CAUGHT (targeted test failed)" and RESTORED, sha256 before = after; `pre-vs-post-mutation.diff` TREE-IDENTICAL; no `cp -p`.

## Per-finding table (tests in `ReviewRound3Spec.scala` unless named)

| Finding | Change | file:line | Test | Evidence |
|---|---|---|---|---|
| R3-3 sync-timeout pending | `first` picks wording for a non-terminal job; the sync-timeout call uses `keyed` (`KeyUsedUpSuffix`); REQUEST_IN_PROGRESS keeps `pending`; `retryable`, Retry-After unchanged | `app/QueryService.scala:273-284`, `:361`, `:375`; suffix docs `:699`, `:709` | `:102` | M26 (puts `pending` back) caught; before "...deadline; the outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded"; now 504, `KeyUsedUpSuffix`, retryable true, Retry-After 2; unkeyed message unchanged; after reconcile the same key replays a non-retryable failure |
| R3-3 failed job read (kept) | `Left(pending(e))` kept (outcome unknown, may be the answer) | `QueryService.scala:278` | `:130` | M27 caught; now 502 DOWNSTREAM_FAILURE with `OutcomePendingSuffix` |
| R3-3 reconcile-pending (unchanged) | `Some((e, true)) => Left(pending(e))` | `QueryService.scala:367` | `JobLifecycleSpec:49` | passes |
| R3-1 HEAD probes | Router `headAsGet`: a listed GET route also answers HEAD with the same handler, `Allow: GET, HEAD`; `Routes.HeadAsGet = {healthz, readyz}` passed by composition; `respond` sends no body for HEAD; comments match | `http/Router.scala:62-91`; `api/Routes.scala:28`; `ServiceComposition.scala:392`; `http/HttpHost.scala:56-64` | `:179` | before 405 `Allow: GET`; M28, M29 caught; now HEAD `/healthz`, `/readyz` 200 empty body on the front path, work pool (raw HEAD with `Content-Length: 2`) and probe listener; HEAD `/readyz` 503 after shutdown; `POST /healthz` 405 `Allow: GET, HEAD`; HEAD `/metrics`, `/v1/query` still 405 |
| R3-2 equal ports | `Startup.probeListener` refuses probe port = main port (0 ephemeral allowed), fixed text | `Main.scala:91-104` | `:222` | M30 caught |
| R3-2 probe bind host | `SCHOLARCHAIN_SERVICES_PROBE_HOST` (optional, default main host) to `HttpHost(probeHost)` | `Main.scala:25`, `:103`; `HttpHost.scala:90`, `:144`; `ServiceComposition.scala:87` | `:222`, `:276` | no mutation (both hosts can only be 127.0.0.1 in a test) |
| R3-2 typed bind failure | probe binds first; failure on either throws `HttpHost.BindRefused` (fixed message, no stack trace); `ServiceRuntime.bind` returns `Left`; `Startup.serve` stops the runtime; `Main.refuse` logs `startup_refused`, exit 2; if main bind fails after probe bound, probe started then stopped to release its port | `HttpHost.scala:136-162`, `:386`; `ServiceComposition.scala:78-151`; `Main.scala:105-115`, `:148-164` | `:276`, `:298` | M31 (main first) caught; M32 (stop without start) caught at `:307` "the probe port was released" (the JDK closes a registered, never-started channel only when its selector runs, `ServerSocketChannelImpl.tryClose`, `!isRegistered()`); now `Left("the probe listener could not be bound")` with main port free, `Left("the main listener could not be bound")` with probe port released |
| R3-4 local graph refusal | `classify`: `m.rejected > 0 && m.failures == 0` → SERVER_BUSY (`graphErrors == 0` dropped) | `QueryService.scala:660-666` | `:314` | M34 caught; saturated `GuardedGraph` → STORE_ERROR call, `rejected > 0`, `failures == 0`, FAILED `SERVER_BUSY`; a real graph failure still DOWNSTREAM_FAILURE |
| R3-5 one table | `http.RetryHints.of` the only table; `ApiError.hinted(code, msg)`; `Downstream.retryAfter` delegates; all 20 literal hints replaced (ReadServices ×3, GraphExplorer ×6, QueryService ×8, Auth, HttpHost, Routes); `ServiceSettings.retryAfterSeconds` removed; QUEUE_FULL from the table | `http/HttpTypes.scala:60-80`, `:95-104`; `app/JobStore.scala:17-21`; `app/ServiceSettings.scala` | `:427` (every code vs pinned values plus a source scan: no main file except HttpTypes contains `Some(<n>)`), `:451` (JOB_NOT_FINISHED on result, query evidence, explain = 1; QUEUE_FULL sync permit and runner gate = 2; NOT_READY = 5), `:483` (AUTH_UNAVAILABLE 30; host SERVER_BUSY 1); tautological HardeningSpec item-b loop removed | M35-M38 caught; before JOB_NOT_FINISHED answered 1, table 2 |
| R3-6 TTL and retention | settings check `jobTtlSeconds*1000 > asyncDeadlineMs + JobTtlMarginMs (60 s)`; `ServiceComposition.localRetention` and `retentionProblems` (each retention ≥ job TTL) checked in `build` | `app/ServiceSettings.scala:28`, `:165-169`; `ServiceComposition.scala:172-185`, `:251-256` | `:554` (60 and 120 s refused, 121 s accepted with 60 s async deadline; build with 60 s TTL refused), `:589` (default 24 h TTL, sweep forced at TTL − 2 s: job result, explain, query evidence, evidence item all 200, bundle and audit present; 3 s later explain 404, sweep removes both) | M39, M40 (composition refuses), M41 (sweep test fails at `:608`) caught |
| R3-8 sweep cap | `maxSweepRemovals` (10,000) per sweep; a capped sweep sets `backlog` so the next write or readiness check sweeps at once | `ports/MemoryKeyValueStore.scala:38-41`, `:60-69`, `:122-156`, `:340-347` | `:623` (cap 10, 25 expired: 10 → 20 → 25 over three calls; then interval; visited 25) | M42, M43 caught |
| R3-9 reruns | none | `ServiceSettings.scala:101`, `:207`, `:248` | HardeningSpec | M02, M13, M14 caught on final files |
| docs item (2) | comment names `/v1/evidence/{evidenceId}`, `/v1/queries/{queryId}/evidence`, `/v1/explain/{queryId}` | `MemoryKeyValueStore.scala:31-35` | none | n/a |
| Round-2 item 10, docs item c, R3-7 | no change | n/a | n/a | n/a |

No M33 (the probe-host mutation is unobservable with loopback addresses only).

## Changes for the docs pass

- Status mapping: HEAD `/healthz`, `/readyz` supported on main port and probe listener (same status and headers as GET, no body; `Allow: GET, HEAD`); HEAD elsewhere 405. Workflow with a locally refused graph call → FAILED `SERVER_BUSY` (503). New startup refusals: probe port = main port; listener cannot be bound ("the probe listener could not be bound" / "the main listener could not be bound"); both `startup_refused`, exit 2.
- Retry-After, one table (`RetryHints`): 1 s SERVER_BUSY, REQUEST_IN_PROGRESS, JOB_NOT_FINISHED; 2 s QUEUE_FULL, DOWNSTREAM_FAILURE, DOWNSTREAM_TIMEOUT, WORKFLOW_TIMEOUT; 5 s NOT_READY, DOWNSTREAM_UNAVAILABLE; 30 s CAPACITY_EXCEEDED, AUTH_UNAVAILABLE; none for non-retryable codes, final job results, replays. The `retryAfterSeconds` setting no longer exists (never read from config).
- Messages: a keyed sync timeout whose job is not terminal ends with `KeyUsedUpSuffix` ("; this Idempotency-Key is used up: retry with a new Idempotency-Key"); `OutcomePendingSuffix` only for a refused terminal write being reconciled and a job that could not be read.
- Policy: `jobTtlSeconds` > async deadline + 60 s (locally > 120 s with the 60 s async deadline); local retention of bundles and audit records = job TTL, shorter refused; one sweep removes at most 10,000 items, a backlog continues on the next write or readiness check; optional `SCHOLARCHAIN_SERVICES_PROBE_HOST`; retention text route names corrected.
- Contract examples: none changed.

VALIDATION RESULTS: `scalafmtCheckAll`, `scalafmtSbtCheck` pass in `sbt check`; `pre-mutation-sha256.txt` = `post-mutation-sha256.txt` = `final-sha256.txt` (sha256 `47b4388f…091`); `baseline-vs-pre-mutation.diff` lists the 15 changed files; no secrets, no `.env*`; `local/api-token.example` unchanged (baseline and final sha256 equal).

ASSUMPTIONS: (1) R3-3: the REQUEST_IN_PROGRESS path of `first` keeps the same-key wording (non-terminal job without a refused write, not the timeout case). (2) AUTH_UNAVAILABLE = 30 s: `Authenticator` loads the token source once and never reloads, so the error lasts until the task is replaced (readiness `token-source` false); wire unchanged, only the stored-error path changes (2 → 30). (3) QUEUE_FULL stays 2 s from the table; setting removed. (4) 60 s TTL margin covers two reconcile rounds at the 30 s maximum delay. (5) Retention = job TTL is safe because the job's `expiresAt` is fixed at creation (storage-api `transition` keeps it) and bundles and audit records are written after creation.

RISKS: R3-4 residual: a non-transient graph answer (e.g. `Invalid`, counted as success) together with a local refusal elsewhere in the same workflow classifies SERVER_BUSY, not DOWNSTREAM_FAILURE (rare). `uniqueInstant` can run ahead of wall time only above 1,000 queries per millisecond window (negligible, untested). With a backlog and a full store, a refused write can still be refused while expired items remain beyond the cap. Probe-host isolation in deployment is infra-engineer's. Timing tests have wide margins. No guard or permission block.

MANUAL ACTION REQUIRED: none for repair 03; R3-7 and the deployment part of R3-2 remain with the human.

BLOCKED-ON OWNER: none. Information: documentation-engineer (changes above); infra-engineer before deployment (`SCHOLARCHAIN_SERVICES_PROBE_PORT`, `SCHOLARCHAIN_SERVICES_PROBE_HOST` in the task definition, target-group health check on the probe port, port off the client security group).

BLOCKED-ON EVIDENCE: none; no live AWS, container run, or load test.

NEXT GATE: `code-reviewer` round 4, final docs touch-up, human gate.

## Orchestrator verification (2026-11-15)

- sha256 of `sbt-check.log` and `mutation/summary.tsv` match the report. The log ends `SBT_CHECK_EXIT=0`; 0 `[error]` and 0 BindException lines; `Passed: Total` lines sum to 3808. `find modules/services/src -newer sbt-check.log`: no file.
- `summary.tsv`: 20 data rows, 20 CAUGHT, 20 RESTORED. `pre-vs-post-mutation.diff` and `pre-mutation-vs-final.diff` both read TREE-IDENTICAL.
- Independent check: `shasum -a 256 -c target/p10-repair-03/final-sha256.txt` run from `modules/services`: every entry OK (0 non-OK lines), so the current tree is the tree the gate ran on.
- No file changed outside `modules/services/**` besides the earlier P10 work and the docs.
- Evidence copied to `verification/p10-repair-03/` with `SHA256SUMS` (110 files), excluding `jdk17-src/` (third-party GPL source; stays in `modules/services/target/`, gitignored).
