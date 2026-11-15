# P10-WO-04 documentation-engineer report (pass 5, repair-04 tree)

Saved by the orchestrator from the agent's final hand-back (2026-11-15). Content as reported; layout condensed.

STATUS: DONE

OWNER: documentation-engineer

WORK ORDER: P10-WO-04 pass 5. Bring `docs/rest-api.md` (and `docs/storage.md` where retention text changed) up to the repair-04 code with the exact per-situation wording checked against `QueryService.scala`; close section 19 items 21, 26, 27, 28; add remaining same-key cases with case 1 open for the human; `syncWaitGraceMs` not a setting; update section 16 and the section 18 open items; re-point the replay at repair-04 evidence with REPLAY-MATCH on today's tree.

Summary: both docs match the repair-04 code; replay prints REPLAY-MATCH on today's tree; R4-1, R4-2 and the two comment fixes closed in section 19; case 1 is the open point for the human (section 18 item 6); no code defect found; three report-wording gaps recorded as items 30-32.

FILES CREATED: none.

FILES MODIFIED:
- `docs/rest-api.md` (2,792 → 3,070 lines): header and section 1 (pass 5; gate run of record repair 04, log line 2334, 3,813 tests, services 118, first run; round-4 decision row updated); section 3 (HEAD comment, item 28 closed); section 6 ("whichever timer ends the wait" bullet with the `cancelledAtDeadline` flag: 504 `WORKFLOW_TIMEOUT` "the workflow did not finish within its deadline; this Idempotency-Key is used up: retry with a new Idempotency-Key", retryable true, Retry-After 2, unkeyed plain message; shutdown's own cancellation still 503; R4-2 bullet: failed read after a timeout 502 "the job store failed; this Idempotency-Key is used up: …"); section 7 (suffix table rows; test titles; "Failed job read" paragraph rewritten with a per-situation table: timeout, timeout plus failed read, failed read outside a timeout, reconcile-pending, shutdown; new list "When a keyed synchronous request can still get the same-key wording", cases 1-4, case 1 open); section 9 (read order per route, item 21 closed); section 16 (repair-04 gate run: log lines 2310-2319, 2326, 2333, 2334, sha256 `925b3a8b…899a`; four sha lists 73/74/74/74, the last three one file `3435f711…6e02`; three TREE-IDENTICAL files; 7 changed files; 100 evidence files; repair 03 moved to history; `ReviewRound4Spec` row 5 tests; `syncWaitGraceMs` described only as a test seam, 0 in service, never set by `Main`; mutations R4-M44..R4-M49 and R4-M44r; R3-M27 now counts 0; repair-02 list 56/71); section 17 (repairs 03, 04 changed no contract file); section 18 (rows updated; open items: R4-1, R4-2 fixed, item 5 updated, new item 6 case 1 for the human); section 19 ("Closed by repair 04"; items 21, 26, 27, 28 closed; new items 30-32; "Checked and consistent with [rr04]" list; pass-4 claims re-scoped); section 20 (pass-5 notes; `R` = repair 04, `R3` = repair 03; checks B, C, D, K, P, R, S updated; replaced lines removed from T; new U, V, W); 5 new link definitions.
- `docs/storage.md`: section 6.4 bullet "Store comment in P10-repair-04 (comment only)" (read order per route, no behaviour change, gate run 3,813 tests, storage-api contract unchanged); 2 link definitions.

COMMANDS RUN (read-only; doc edits with the Edit tool only; no Bash redirect or heredoc wrote any file): `cat`, `sed -n`, `grep`, `wc`, `ls`, `diff -rq`, `find -newer`, `shasum -a 256` (`-c` on `p10-repair-04/SHA256SUMS` 0 non-OK; `final-sha256.txt` against `modules/services` 74 OK / 0 not OK); `python3 -I -c` with `runpy` (run_name `docs_replay`) loading the repair-04 and repair-03 `mutate.py` to count mutation texts (writes nothing); pass-4 replay on today's tree before re-pointing exit 1 (B, C, K, P, R, S, T differ from repair-04 edits); re-pointed block and the documented comparison command twice, exit 0 REPLAY-MATCH; link check (bash, system grep) exit 0 (only redirect to `/dev/null`); `type grep`, `grep --version` (interactive grep is a ugrep function; the replay uses bash and system grep); `date`.

TEST RESULTS: not run (no sbt). `verification/p10-repair-04/sbt-check.log` sha256 `925b3a8bcab79f551d8e6c91b180c355a5d92e55327ec0fd8a96576113c2899a`, 2,334 lines; line 2319 `[success] Total time: 898 s (0:14:58.0), completed Nov 15, 2026, 3:30:30 PM`; line 2334 `SBT_CHECK_EXIT=0`; 0 `[error]`, 0 BindException; totals 886 88 43 682 118 168 292 267 1176 93 = 3,813; source `test(` counts agree (`ReviewRound4Spec` 5, `ReviewRound3Spec` 13); target copy same sha256; no source newer than it. Mutations 7 rows, all CAUGHT and RESTORED, sha256 before = after = `dff2bff4…1753`, `MUTATE_EXIT=0`, summary sha256 `504ebe00…47a4`.

VALIDATION RESULTS: replay (documented comparison command, 15:50 local, 2026-11-15) `REPLAY-MATCH`, exit 0, 314 output lines = 314 comment lines. Link check: rest-api.md 74 definitions, 0 missing (code-text false positive `ArrayBlockingQueue[Runnable](1024)`; "undefined labels" are code text); no unused definitions; storage.md 83 definitions, 0 missing. Wording: every message in sections 6-7 checked against `QueryService.scala` (`timeoutApiError`, `stoppingApiError`, `KeyUsedUpSuffix`, `OutcomePendingSuffix`, `first(unsettled, unrecorded)`, the `CancellationException` and `ExecutionException` cases, `deadlineReached`); shutdown texts against `shutDownMove`; "the job store failed" is `JobStore.scala` `Downstream.error`.

ASSUMPTIONS: (1) mutations R4-M44..R4-M49, R4-M44r; bare "R4-n" is a review finding; (2) check B compares against the repair-04 baseline; (3) `syncWaitGraceMs` named only as a test seam in section 16 (no settings row); (4) a storage.md bullet warranted for the retention comment change; (5) section 7 case order follows the repair-04 report.

RISKS: no guard or permission block; the test marker not read, listed or written; checks K and part of B depend on `modules/services/target/`; `docs/runtime-agents.md` not touched or replayed this pass (pass 4 recorded its replay exits 1 as documented).

MANUAL ACTION REQUIRED: human decides section 18 item 6 (case 1) and confirms the failed-read wording (item 5) after round 5.

BLOCKED-ON OWNER: none. Report-vs-code wording gaps (no code defect): item 31, failed-read answers go through `Downstream.error(e, "the job store")`, so a timeout, open breaker or full local pool gives `DOWNSTREAM_TIMEOUT`, `DOWNSTREAM_UNAVAILABLE` or `SERVER_BUSY` with the same suffix, not only 502; item 32, a job that landed SUCCEEDED or FAILED just before the waiter's settle is answered from its record (200, or its error plus `KeyUsedUpSuffix`); item 30, the four remaining same-key cases match by reading, no test exercises cases 1-3 with a real fatal throwable or a stale read.

BLOCKED-ON EVIDENCE: none; still no run of `Main`, container check, load test, or live AWS.

NEXT GATE: docs review by `code-reviewer`, then the human gate.

## Orchestrator notes (2026-11-15)

- First pass in this phase with no write outside `docs/**` reported.
- Section 18 item 6 offers "route the one-line change" for case 1; review round 5 (R5-1) says the offered `case _: ExecutionException => true` must not be applied as written (it would store a false TIMED_OUT) and names the right fix. Flagged to the docs review.
