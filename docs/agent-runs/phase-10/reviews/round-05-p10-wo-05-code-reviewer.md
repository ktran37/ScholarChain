# Phase 10 code review, round 5 (repair 04 only)

Saved by the orchestrator from the `code-reviewer` hand-back (2026-11-15). Content as reported; layout condensed. Scope: the 7 repair-04 files in `modules/services/**` (`verification/p10-repair-04/changed-files.txt`) against `baseline-src/` (the repair-03 final tree).

**Verdict: APPROVE WITH CONDITIONS.** No HIGH or MEDIUM. R4-1, R4-2, R4-5 and the retention comment closed, each with a test failing on the original defect; 7 mutations caught and restored. Four new LOW: R5-1 human decision, R5-2 to R5-4 record only. The only condition: the human accepts section 7.

## 1. Round-4 items (final-file lines)

| Item | Status | Evidence | Fails on original? |
|---|---|---|---|
| R4-1 watchdog-wins says "same key" | closed | `QueryService.scala:348-351` (per-job flag to the watchdog), `:470` (`if (!slot.isDone) { cancelled.set(true); slot.cancel(true) }`), `:368` (`case _: CancellationException => cancelledAtDeadline.get`), `:373-379` (same `settle(timeOutDecide)` and `first(timeoutApiError, keyed)` as waiter-wins); `ReviewRound4Spec.scala:86-128` (under 10 s against a 30 s grace; `shape(r) == shape(waiterWins)`; replay non-retryable TIMED_OUT) | yes: `before-fix-run.log:26` `409 != 504`; M44, M44r, M45 same 409 (`failing-tests.txt:2,6,10`) |
| R4-1 shutdown 503 | holds | drain (`WorkflowRunner.scala:133`, `cancel(false)`) never sets the flag → `first(...)` → `:288-289` `keyed(stoppingApiError)`; `ReviewRound4Spec.scala:130-170` | M46 `504 != 503` |
| R4-2 failed read after timeout | closed | `QueryService.scala:280-292` `first(unsettled, unrecorded)`, `:285` `Left(unrecorded(e))`; timeout path `keyed` (`:379`), others `pending` (`:388-394`); `ReviewRound3Spec.scala:131-147`, `ReviewRound4Spec.scala:221-243` (deterministic), `:245-278` (outside a timeout same-key kept, same-key retry replays 200) | yes: `before-fix-run.log:30,39`; M48 fails 3 tests; M49 fails `:267` |
| R4-5 HEAD comment | closed | `HttpHost.scala:61-65` | comment |
| Retention comment | closed | `MemoryKeyValueStore.scala:32-37` matches `ReadServices.scala` (`ofQuery` `:108-119`, `audit` `:160-171` job first → 404 QUERY_NOT_FOUND; `item` `:86-95` index, bundle (`:58` EVIDENCE_NOT_FOUND), job (JOB_NOT_FOUND → EVIDENCE_NOT_FOUND)) | comment |

`mutate.py` sound (exact unique replacements, named tests checked, original bytes restored, sha256 compared); all 7 rows `sha256_before = sha256_after = dff2bff4…1753` (final `QueryService.scala`).

## 2. Races on the per-job flag (code reading)

- Flag set, cancel misses (task finishes between `isDone` and `cancel`): `cancel` false, waiter's `get` returns or throws `ExecutionException`, flag never read; no wrong answer.
- Visibility: flag written before the cancel that wakes the waiter.
- Normal completion and watchdog both act: terminal write lands, watchdog cancels before done; waiter takes the timeout path, `settle` no-op (terminal), `first` reads the terminal job (SUCCEEDED → 200; FAILED → `keyed(errorOf)`); correct; one sub-case ignores `writeFailure` (R5-2).
- Deadline past before the wait (`untilDeadline = 0`): watchdog cancels at once, flag set, answered as a timeout; now handled.
- Lifetime: local captured by the watchdog closure and the waiter's stack; `setRemoveOnCancelPolicy(true)` (`WorkflowRunner.scala:49`); `landed` cancels the watchdog (`QueryService.scala:476`); no leak.
- Shutdown: watchdog sets the flag and drain wins the cancel → answered as a timeout; every branch of `first` still says "new key" (503, 504, stored FAILED NOT_READY, or 502); acceptable. After `runner.shutdown()` stops the watchdog pool, sync waiters end on their own timer (grace 0 in service).
- Reconcile: with the watchdog winning and writes refused, watchdog and waiter both `settle(timeOutDecide)`; two idempotent reconcile loops, harmless; `reconcilingJobs` can read 2 (as already on the waiter-wins path).

## 3. The agent's reasons (agree with both)

- `!stopping`: proposed only to protect shutdown's own cancellation, which the flag already does; with it, a watchdog cancellation during shutdown would go to `first(REQUEST_IN_PROGRESS, pending)` and, with a failed read, answer same-key while the waiter's own timeout answers "new key" (M47).
- Clock check: `untilDeadline` rounded down to whole ms (`:346`), so the watchdog can fire up to about 1 ms early and `nanoTime() >= deadline` could be false; the clock is an injected seam (`ManualClock` moves 1 ms per call); the flag records the cause.

## 4. `syncWaitGraceMs` seam

Not reachable from config or `Main` (`Startup.compose` builds `RuntimeInputs(c, settings, tokens, log = log)`, `Main.scala:142`, default 0; not in `ServiceSettings`, hash unchanged; no environment variable; passed only at `ServiceComposition.scala:47`, `:330`). No production timing change (`remaining = max(1, …) + max(0, 0)`, `QueryService.scala:358-359`; negatives clamped). Residual: public main-scope field (R5-3).

## 5. Case 1 (unexpected worker exception)

Confirmed: a fatal error escapes `runWorkflow`'s `NonFatal` catch (`:598`), or a defect throws outside that try; the waiter gets `ExecutionException` → `first(REQUEST_IN_PROGRESS, pending)` → 409 with the same-key suffix; the job stays RUNNING until the watchdog moves it to TIMED_OUT. The offered `case _: ExecutionException => true` should not be applied as written: it stores TIMED_OUT "the workflow did not finish within its deadline" before the deadline for a crash (false job error, false provenance) and answers 504 instead of an internal error. If wanted, the right fix: on `ExecutionException` settle the job to FAILED INTERNAL_ERROR "the workflow failed unexpectedly" (the move `execute` uses at `:600-604`) and answer with `keyed`; wording-only alternative: pass `keyed` to `first` on that path. Recommendation: ask the human only as accept-or-route and accept as residual (needs a JVM fatal error or a code defect; the client is not trapped: 409 until the deadline, then a non-retryable replay saying "send a new Idempotency-Key").

## 6. Gate tree, gate bullets, secrets

- `sbt-check.plain.txt:2310-2334`: per-project 886, 88, 43, 682 (1 skipped), 118, 168, 292, 267, 1176; `[success] Total time: 898 s … 3:30:30 PM`; VersionLedgerSpec 93; "Recorded passing gate"; `SBT_CHECK_EXIT=0`; run started about 15:15:32.
- The 7 changed files last written at or before 15:15:11 (`QueryService.scala`, M49 restore); `sbt-check.log` written 15:30:31.
- `repair03-final-vs-baseline.diff` TREE-IDENTICAL; `baseline-vs-final.diff` lists exactly the 7 files.
- Not checked by the reviewer: `shasum` (not on the allowlist); a recursive file-time scan was blocked; "final tree = gate tree" also rests on the orchestrator's `shasum -c final-sha256.txt` and `find -newer`.
- Gate bullets hold: `Routes.scala`, `Router.scala`, `UnitSpec`, `LifecycleSpec`, `ContractExamplesSpec`, `src/test/resources/contract/*` hashes unchanged; error bodies carry `traceId` (`before-fix-run.log:26`); health checks unchanged.
- Secrets: `local/api-token.example` hash unchanged (`0c2906c0…`); no token or secret in new code or tests (TestKit fixture tokens); no `.env*`.

## Findings

1. **R5-1 (LOW; human decision; service-engineer if routed): case 1.** `QueryService.scala:369`, `:388-394`, `:598`: an OutOfMemoryError or a defect outside the workflow try during a keyed sync query gives 409 REQUEST_IN_PROGRESS with "a retry with the same Idempotency-Key returns it once recorded"; the outcome is TIMED_OUT, replayed as "send a new key". Fix if routed: FAILED INTERNAL_ERROR plus `keyed` on `ExecutionException`, not the offered `=> true`.
2. **R5-2 (LOW, record): the timeout path ignores `writeFailure`.** `QueryService.scala:373-379` vs `:381-386`: terminal write refused (`writeFailure = Some(e, true)`) and the watchdog cancels in the short window before the task is done: 504 "new key" although the reconciled outcome may be SUCCEEDED (one unnecessary rerun); the waiter-wins path behaves the same, as "same answer either way" requires. Accept.
3. **R5-3 (LOW, record): the test seam is a public main-scope field.** `ServiceComposition.scala:47`, `QueryService.scala:136`: a future main-scope caller setting it would let sync waits outlive their deadline, holding a sync permit and an HTTP worker; no such caller; docs must not present it as a setting.
4. **R5-4 (LOW, record, evidence): `before-fix-run.log` ran an earlier 4-test `ReviewRound4Spec`.** Its failure at `:183` is not the final file's line; for the final spec "fails before the fix" rests on M44, M44r, M45, M48 (M44 + M48 = the full revert). Adequate.

## 7. Overall Phase 10 code verdict and what the human must accept (replaces round 4 section 5)

Phase 10 code (`modules/core`, `modules/storage-api`, `modules/services`): **APPROVE WITH CONDITIONS**. The human must accept:
1. R5-1: accept as residual (recommended), or route the FAILED INTERNAL_ERROR plus `keyed` fix (not the offered one-line change). R4-1, R4-2 closed.
2. R5-2, R5-3, R5-4 and round-4 R4-3, R4-4, R4-6 (record only).
3. R3-7: unmeasured byte cap; a full store not ready for up to 24 h; in-memory audit records 24 h instead of 30 days; heap measurement (experiment-engineer) before deployment.
4. R3-2 deployment part and loose ends: main-port probe protection a 64-connection threshold, not isolation; front-queue time not counted; bodies drained on the closing thread; before deployment infra-engineer sets `PROBE_PORT` and `PROBE_HOST`, points the health check at the probe port, keeps it off the client security group.
5. Still open from rounds 1-3: 409 `IDEMPOTENCY_KEY_EXPIRED` transient (until purge); `/metrics` authenticated; one graph attempt of about 4.5 s; deployed `SecretsManagerTokenSource` a stub (deployed mode always `AUTH_UNAVAILABLE`); follow-ups (physical table names, a durable evidence index, a Secrets Manager SDK approval record); round-1 finding 13 (rag `configDigest`), record only; the host-network explanation of the two failed repair-02 runs; container check of `jdk.httpserver` not run.
6. Docs pass 5: the agent's "Changes for the docs pass" and "`syncWaitGraceMs` is not configuration"; the docs review is separate.

## Reviewer notes

- Commands: `ls -R .../verification/p10-repair-04`, `ls -la` on the two TestKit copies, `ls -lT` on the 7 files and the log, `git show HEAD:README.md | grep -n "Phase 10"`, `ls -l .../phase-10/reviews` (exit 0). Read: the repair-04 report, run-status, final and baseline `QueryService.scala`, `ServiceComposition.scala` (1-80, 300-349), `Main.scala`, `WorkflowRunner.scala`, `ReadServices.scala`, `HttpHost.scala` 50-74 (both), `MemoryKeyValueStore.scala` (both), `ReviewRound4Spec.scala`, `ReviewRound3Spec.scala` 95-154 (both), `TestKit.scala` 1-140, `summary.tsv`, `mutate.py`, `failing-tests.txt`, `before-fix-run.log`, `sbt-check.plain.txt` 2300-2335, `final-sha256.txt`, `baseline-vs-final.diff`, `changed-files.txt`, `repair03-final-vs-baseline.diff`, README Phase 10, round-4 review.
- Assumptions: file times and saved diffs stand in for hashing (orchestrator's `shasum -c`, `find -newer` relied on); race analysis by code reading of FutureTask and ScheduledThreadPoolExecutor semantics, no JDK source read, no race reproduced; `probeOnly` behaviour from round 4 (code unchanged); docs out of scope.
- Guard blocks (verbatim, none retried in another form to bypass): (a) "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n -A60 "Human decision, review round 4" /Users/ktran/Downloads/cs441/ScholarChain/docs/agent-runs/phase-10/run-status.md Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." (b) "BLOCKED by .claude/hooks/guard-dangerous.sh What: git option that writes files, runs external programs, or reads outside the repository: git diff --no-index --stat .../baseline-src/src .../modules/services/src Why: Options such as --output, --ext-diff, --textconv, and --no-index can write files, run external drivers, or read paths outside the repository." (the reviewer's own error against its role rule; compared by reading instead). (c) "BLOCKED by .claude/hooks/guard-dangerous.sh What: piped command not allowed for code-reviewer: [2-5][0-9]) Why: Pipes are limited to read-only filters." (the guard read a regex alternation `|` as a pipe; false positive). (d) "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain show HEAD:README.md Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all."
