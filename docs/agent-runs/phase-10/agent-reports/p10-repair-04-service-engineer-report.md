# P10-repair-04 service-engineer report

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed. Orchestrator verification is at the end.

STATUS: DONE

OWNER: service-engineer

WORK ORDER: P10-repair-04. R4-1: a keyed sync timeout ended by the deadline watchdog answers 504 WORKFLOW_TIMEOUT with `KeyUsedUpSuffix`, as when the waiter's own timeout fires first, with a deterministic watchdog-wins seam, shutdown keeping 503 NOT_READY. R4-2: a failed job read on the sync-timeout path says "new key"; outside it keeps the same-key wording. Check whether REQUEST_IN_PROGRESS can still give the same-key wording. HttpHost HEAD comment (R4-5). Orchestrator addition (comment only): the `MemoryKeyValueStore.scala` retention comment states each route's read order.

Summary: both findings fixed with failing-before tests; services 113 → 118 (5 new); 7 mutations caught and restored byte for byte (sha256); `sbt check` passed first run, `SBT_CHECK_EXIT=0`, 3,813 tests, 0 failed, 0 `[error]`, 0 BindException.

FILES CREATED: `modules/services/src/test/scala/org/scholarchain/services/ReviewRound4Spec.scala` (5 tests). Evidence in `modules/services/target/p10-repair-04/`: `baseline-sha256.txt` (73 files), `pre-mutation-sha256.txt`, `post-mutation-sha256.txt`, `final-sha256.txt` (74 each); `repair03-final-vs-baseline.diff` (TREE-IDENTICAL: start tree = repair-03 final tree), `baseline-vs-pre-mutation.diff`, `pre-vs-post-mutation.diff` (TREE-IDENTICAL), `pre-mutation-vs-final.diff` (TREE-IDENTICAL), `baseline-vs-final.diff`; `changed-files.txt` (7 paths), `baseline-src/`, `evidence-sha256.txt` (26 files); `mutate.py`, `mutation/M*.log` (7), `mutation/summary.tsv` (sha256 `504ebe00ab65e84f401b7c187347151f5a6f79ce14f45daeb1bc8bc26a4f47a4`), `mutation/failing-tests.txt`, `mutation-run.log`; `before-fix-run.log`, `after-fix-run-1.log`, `after-fix-run-2.log`, `sbt-check.log`, `sbt-check.plain.txt` (ANSI removed).

FILES MODIFIED (under `modules/services/`): main `app/QueryService.scala`, `ServiceComposition.scala`, `http/HttpHost.scala` (comment), `ports/MemoryKeyValueStore.scala` (comment); test `ReviewRound3Spec.scala` (R3-3 failed-read test now expects the R4-2 wording), `TestKit.scala` (`running(..., syncWaitGraceMs)`). Nothing outside `modules/services/**`; no library, build, module-graph or contract-example change; `local/api-token.example` sha256 equal in baseline and final lists.

COMMANDS RUN: `testOnly ...ReviewRound4Spec ...ReviewRound3Spec` before the fix (seam in place) exit 1, 17 run, 3 failed as expected; `services/scalafmtAll "services/testOnly R4 R3 JobLifecycleSpec"` exit 0, 26/26, then 27/27 after dropping `!stopping` and adding the shutdown-watchdog test; `python3 -I .../mutate.py` `MUTATE_EXIT=0`, 7/7 caught and restored; `sbt -batch check` `SBT_CHECK_EXIT=0`; `shasum` lists and `diff` saved as files; read-only `grep`, `sed`, `pgrep`, `ps`; `caffeinate -w <pid>` and `caffeinate -t 170 -w <pid>` to wait.

TEST RESULTS: `sbt-check.log` sha256 `925b3a8bcab79f551d8e6c91b180c355a5d92e55327ec0fd8a96576113c2899a`, 2,334 lines, ends `SBT_CHECK_EXIT=0`; `[success] Total time: 898 s (0:14:58.0), completed Nov 15, 2026, 3:30:30 PM`; per project 886, 88, 43, 682 (1 skipped), 118 (services), 168, 292, 267, 1176, VersionLedgerSpec 93; total 3,813 (3,808 + 5), 0 failed; no source newer than the log; "Recorded passing gate" printed by the hook (F9), marker not read, listed or written. Services 118 = 113 + ReviewRound4Spec 5 (ReviewRound3Spec still 13, one edited). Before the fix (`before-fix-run.log`): watchdog-wins test `409 != 504: {"error":"REQUEST_IN_PROGRESS","message":"the original request is still running; the outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded"...}`; the two failed-read-after-timeout tests `502 ... the job store failed; the outcome is still being recorded...`.

Mutations (`summary.tsv`, all CAUGHT and RESTORED, sha256_before = sha256_after = `dff2bff4…1753`, no `cp -p`): M44, M44r (fix reverted, run twice; watchdog-wins test 409 both times, plus shutdown-watchdog and watchdog-read-failed tests); M45 (watchdog never sets its flag); M46 (every cancellation a timeout; shutdown test `504 != 503`); M47 (the reviewer's `&& !stopping.get` variant; shutdown-watchdog test); M48 (failed read always same-key; R3 `:132`, R4 `:222`, R4 `:173`); M49 (failed read always new-key; R4 `:246`).

## Per-finding table (QueryService lines are final-file lines)

| Finding | Change | file:line | Test | Evidence |
|---|---|---|---|---|
| R4-1 | per-job `cancelledAtDeadline` flag set by the watchdog just before `slot.cancel(true)`; in SYNC, a `CancellationException` with the flag set is the timeout case (`timedOut = true`): `settle(timeOutDecide)`, then `first(timeoutApiError, keyed)` | `app/QueryService.scala:346-351`, `:360-372`, `:461-471` | R4 `:87` (watchdog wins: 504, "the workflow did not finish within its deadline" + `KeyUsedUpSuffix`, retryable true, Retry-After 2, identical to the waiter-wins run, answered under 10 s against a 30 s grace; unkeyed plain message; after reconcile the same key replays a non-retryable TIMED_OUT) | before 409; M44, M44r, M45 |
| R4-1 shutdown | drain cancels a queued slot without setting the flag; answer unchanged | `QueryService.scala:368` | R4 `:131` (keyed sync query queued behind blocked workers, then stop: 503 NOT_READY, `KeyUsedUpSuffix`, Retry-After 5, all jobs FAILED NOT_READY) | M46 |
| R4-1 watchdog during shutdown | no `!stopping` condition: a watchdog cancellation during shutdown is answered like the waiter's own timeout during shutdown | `QueryService.scala:368` | R4 `:173` (502 DOWNSTREAM_FAILURE + `KeyUsedUpSuffix`) | M47 |
| R4 seam | `syncWaitGraceMs` (default 0): extra wait after the deadline; a `RuntimeInputs` field (`Main` never sets it) passed to `QueryService`; tests use 30 s so only the watchdog can end the wait in time | `ServiceComposition.scala:29-31`, `:47`, `:330`; `QueryService.scala:127-136`, `:358-359`; `TestKit.running` | all R4-1 tests | M44, M44r caught twice |
| R4-2 | `first(unsettled, unrecorded)`: one wording parameter for both answers that cannot report a recorded outcome (job not terminal; job read failed); timeout path passes `keyed`, REQUEST_IN_PROGRESS path passes `pending` | `QueryService.scala:275-292`, `:379`, `:388-394` | R3 `:132`, R4 `:222` (502 + `KeyUsedUpSuffix` after waiter-wins and watchdog-wins timeouts); R4 `:246` (outside a timeout: SUCCEEDED write lands, reads fail: 502, `OutcomePendingSuffix`, retryable, Retry-After 2; once reads work the same key replays 200 with `Idempotency-Replayed: true`) | before 2 failures; M48, M49 |
| R4-5 | comment: no body for HEAD on the front thread and work pool and for a bodyless HEAD on the probe listener; a HEAD announcing a body on the probe listener is closed without a response (`probeOnly`) | `http/HttpHost.scala:61-65` | none | n/a |
| Orchestrator addition | retention comment: `/v1/queries/{queryId}/evidence` and `/v1/explain/{queryId}` read the job first (404 `QUERY_NOT_FOUND`); `/v1/evidence/{evidenceId}` reads the caller's index, then the bundle, then the bundle's job (404 `EVIDENCE_NOT_FOUND` when the bundle is gone or the job absent) | `ports/MemoryKeyValueStore.scala:28-38` | none | checked against `ReadServices.scala` `item`, `ofQuery`, `audit` |

## Can a keyed sync request still get the same-key wording?

Yes, only in these cases:
1. REQUEST_IN_PROGRESS with `OutcomePendingSuffix` after `slot.get` throws `ExecutionException`: the job readable, not terminal, no recorded write failure, no shutdown. Only when the worker body throws something `execute` does not catch: a fatal throwable `NonFatal` excludes (OutOfMemoryError, StackOverflowError, LinkageError), or an exception from code outside the `runWorkflow` try (job moves, `classify`, `Contracts.write`, the evidence index), which would be a defect. The job stays QUEUED or RUNNING until its watchdog moves it to TIMED_OUT, so the same-key wording is misleading here (409 until the deadline, then a replayed TIMED_OUT). Cancellation can no longer reach this path.
2. REQUEST_IN_PROGRESS with `OutcomePendingSuffix` after `slot.get` returns normally but the job read returns a stale non-terminal copy after the terminal write landed: needs an eventually consistent store (not the in-memory store); the wording is correct there.
3. 502 with `OutcomePendingSuffix`: a failed job read after a normal return, an `ExecutionException`, or shutdown's drain cancellation: the kept "outcome unknown" case; shutdown variant unchanged.
4. Not affected: other REQUEST_IN_PROGRESS answers carry no key suffix (replay of a running job; a key lost three times in a race, "the Idempotency-Key is contended"); reconcile-pending keeps the same-key wording by the R3-3 decision.

If case 1 should also say "new key", it is a one-line change (`case _: ExecutionException => true`, or a separate flag); not made, not asked.

## Changes for the docs pass (keyed sync requests unless stated)

- Sync timeout, whichever timer ends the wait (waiter or watchdog), job not terminal or already TIMED_OUT: 504 `WORKFLOW_TIMEOUT`, "the workflow did not finish within its deadline; this Idempotency-Key is used up: retry with a new Idempotency-Key", retryable true, Retry-After 2. Unkeyed: "the workflow did not finish within its deadline".
- Sync timeout then a failed job read: 502 `DOWNSTREAM_FAILURE`, "the job store failed; this Idempotency-Key is used up: retry with a new Idempotency-Key", retryable true, Retry-After 2 (new, R4-2).
- Failed job read outside a timeout: 502 `DOWNSTREAM_FAILURE`, "the job store failed; the outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded", retryable true, Retry-After 2 (unchanged).
- Refused terminal write being reconciled: original error + "; the outcome is still being recorded: a retry with the same Idempotency-Key returns it once recorded" (unchanged).
- Shutdown: 503 `NOT_READY`, "the service is shutting down" or "the service shut down before the query finished", + "; this Idempotency-Key is used up: retry with a new Idempotency-Key", Retry-After 5 (unchanged).
- REQUEST_IN_PROGRESS with the same-key suffix now only in the defect or stale-read cases above, not on a timeout.
- `OutcomePendingSuffix`: a refused terminal write being reconciled, or a job not readable outside a sync timeout.
- HEAD on the probe listener: a HEAD announcing a body is closed without a response.
- Retention: each route's read order and 404 code as in the comment.
- `syncWaitGraceMs` is a test seam, not configuration; do not document it as a setting.

VALIDATION RESULTS: `scalafmtCheckAll`, `scalafmtSbtCheck` pass in `sbt check` (scalafmtAll reformatted 1 file each run beforehand); `pre-mutation-sha256.txt` = `post-mutation-sha256.txt` = `final-sha256.txt` (`final-sha256.txt` sha256 `3435f711…6e02`); `baseline-vs-final.diff` lists exactly the 7 changed files; no secrets, no `.env*`; nothing outside `modules/services/**`.

ASSUMPTIONS: (1) a per-job flag set by the watchdog is more robust than the reviewer's clock check: the watchdog delay is rounded down to whole milliseconds, so the watchdog can fire up to about 1 ms before `deadline` and a clock check could miss it; the flag records the actual cause. (2) Shutdown "kept": shutdown's own drain cancellation of a queued slot still gets 503 NOT_READY (tested); a watchdog cancellation during shutdown is still a timeout. (3) In the outside-timeout R4-2 test, a failed job read right after the SUCCEEDED write stands in for "outcome unknown".

RISKS: case 1 above remains; the seam adds a defaulted field to `RuntimeInputs` and the `QueryService` constructor (production 0, old wait); timing tests use wide margins (30 s grace, answers under 10 s; shutdown-watchdog test starts shutdown about 1.4 s before the 1.5 s deadline); no guard or permission block.

MANUAL ACTION REQUIRED: none. BLOCKED-ON OWNER: none (documentation-engineer: the docs changes above). BLOCKED-ON EVIDENCE: none.

Disagreements: the reviewer's `!stopping.get` condition not used: with it, a watchdog cancellation during shutdown followed by a failed job read answers same-key while the waiter's own timeout during shutdown answers "new key", breaking "same answer either way" (M47 catches the difference); without it shutdown's own cancellation still gets 503 because only the watchdog sets the flag (`:131`, M46). The flag replaces the reviewer's deadline clock check (Assumption 1).

NEXT GATE: `code-reviewer` round 5, docs touch-up, human gate.

## Orchestrator verification (2026-11-15)

- sha256 of `sbt-check.log` and `mutation/summary.tsv` match. The log ends `SBT_CHECK_EXIT=0`; 0 `[error]` and 0 BindException lines; `Passed: Total` lines 886, 88, 43, 682, 118, 168, 292, 267, 1176, 93 (sum 3813). `find modules/services/src -newer sbt-check.log`: no file, so the orchestrator's mid-run comment-fix request was applied before the gate run.
- `summary.tsv`: 7 CAUGHT, 7 RESTORED. `pre-mutation-vs-final.diff`: TREE-IDENTICAL. `shasum -a 256 -c final-sha256.txt` from `modules/services`: 0 non-OK lines. `changed-files.txt`: the 7 paths above.
- No file changed outside `modules/services/**` besides the earlier P10 work and the docs.
- Evidence copied to `verification/p10-repair-04/` with `SHA256SUMS` (100 files).
- Case 1 (same-key REQUEST_IN_PROGRESS after an unexpected worker exception) is a residual for the human at the gate; the agent offers a one-line change.
