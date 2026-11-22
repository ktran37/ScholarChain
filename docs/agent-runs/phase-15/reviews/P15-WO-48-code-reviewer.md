# P15-WO-48 code-reviewer: durable Neptune failure detail (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**.

The design holds up. Once written, a failure step is never written again by the loader. A failed write stops the resubmit. Ledgers written by /12 still read, and the COMPLETED path is unchanged. No correctness defect blocks the change.

## Conditions

- **C1 (evidence).** Paste the NeptuneFailureSpec result line, the `P15-WO-48 PROVENANCE` line and the engineer's mutation results.
  - **Closed by the orchestrator.** From `sbt-check-wo48.log`, with ANSI colour codes stripped:
    - "Test run org.scholarchain.storage.load.NeptuneFailureSpec finished: 0 failed, 0 ignored, 10 total"
    - "Test run org.scholarchain.storage.aws.NeptuneGraphSpec finished: 0 failed, 0 ignored, 8 total"
    - "P15-WO-48 PROVENANCE test=failed-detail-kept source=dblp-derived Phase 7 sample run run-9e35908d2405e70f02d7e11b7fb56137 rule=storage-loader/13 output=in-memory fakes only counters=submits=3 failureSteps=1 events=1"
    - `[error]` lines: 0; `FAILED ***` lines: 0.
  - The mutation results are in `agent-reports/P15-WO-48-storage-engineer.md`: `recordFailure` returning `Right(true)` without writing made 7 of 10 NeptuneFailureSpec tests fail.
- **C2 (finding 2).** Before step 3 (deploy and diagnostic run), either service-engineer routes `LoadEvents` through the GatedLog with a test, or the human accepts finding 2 knowingly.

## Findings (most severe first)

1. **LOW: test gaps.**
   - No direct test of `RunLedger.create` (`RunLedger.scala:175-200`): a second create with different content, a ConditionFailed race, or recognising a retried write of its own.
   - A likely surviving mutant: replacing `ledger.create` with `ledger.record` in `recordFailure` (`RunLoader.scala:122-137`). No test re-records the same load's failure with different content.
   - Untested branches: the failure step written but the Neptune step record failing (`RunLoader.scala:1638-1640`), and a sink that throws.
2. **LOW: the event bypasses the GatedLog** (`RunLoader.scala:100-105`; `BatchMain.scala:822-826` builds the RunLoader without the gated `log`).
   - Scenario: `--max-seconds` expires while the loader thread is blocked in a DynamoDB put inside `failed()`, so it outlives `StopWaitMs`. A `neptune_load_failed` line can then print after the `batch_run` summary, which breaks the "last line is ONE batch_run" contract (`BatchMain.scala:334, 343-345`).
   - Not serious: on the normal path every event comes before the summary. The collector picks `batch_run` lines by substring (`sc_summarize.py:140-152`). The ledger step is the durable record.
   - The proposed service-engineer follow-up is right: pass the gated log, and add a test that the event comes before `batch_run` and is dropped after `close`.
3. **LOW: `emit` guards only the sink, not building the event** (`RunLoader.scala:115-117`, `NeptuneFailure.scala:174`). An exception while building the event would crash the pass after the failure step is written. No data is lost, and no input that throws was found.
4. **LOW: a /12 FAILED step is not re-polled** (`failedBefore`, `RunLoader.scala:1708-1738`). Its record is built from stored text only (`detail = None`). This does not matter for attempt 8, whose steps are SUBMITTED, so a /13 pass polls them and gets the full detail.
5. **LOW: the event can be suppressed after a lost response** (`logFailure`, `RunLoader.scala:143-152`). If pass 1's put is applied but its response is lost (so it logs `recorded:false`), pass 2 finds the step and logs nothing. The ledger is still correct.
6. **INFO: every status poll now sends the detail and error parameters** (`NeptuneGraph.scala:122-134`). The stub server with the real SDK shows exactly `details=true&errors=true&page=1&errorsPerPage=10`. This is unverified on live Neptune until step 3.
7. **INFO: the size bound is safe.** The record is about 19k characters; the worst case on the wire is about 115 KB with every character escaped, well under DynamoDB's 400 KB item limit. The event line is about 20 KB.
8. **INFO: `clip` can split a surrogate pair** (`Graph.scala`). Cosmetic.
9. **INFO (security): no secret-like data is added.** The submit request JSON (with `iamRoleArn`) is not copied. Neptune error text may hold S3 URIs, bucket names, row values and, for S3 access errors, possibly a role ARN or account ID; it stays in the account's DynamoDB and CloudWatch. Advice: experiment-engineer confirms that `redact_raw.py` value-checks `neptune_load_failed` lines before any repository copy.

## Checks that passed

- **The record cannot be overwritten.**
  - Only `RunLedger.create` writes the `neptune-failure#` prefix, and the key includes the load ID.
  - `IfAbsent` is `attribute_not_exists(#pk)` (`DynamoKeyValueStore.scala:18, 139-141`), and `ConditionalPut` re-reads after a retried refusal.
  - The run lease prevents two concurrent passes.
- **A write failure blocks the resubmit** (`RunLoader.scala:1621-1627, 1725-1729`; test 7, including the recovery on the next pass).
- **/12 compatibility.** `entryOf` is unchanged, and rolling back to /12 is safe.
- **COMPLETED path unchanged** (test 4: identical ledgers with the switch on and off).
- **Neptune parse.** The fields match the cited docs. Null or missing fields are guarded. Bounds apply in the adapter and in `NeptuneFailure.record`.
- **Module boundaries.** Only storage and storageApi changed, and the port change is additive. services and tests/adversarial recompiled and passed; rag was not affected.
- **sbt check evidence.** The header names HEAD `b514bb7` with the same dirty files. `[success] Total time: 1583 s`; every module Failed 0. File mtimes come before the run start.

## Guard blocks (quoted in the review, not worked around)

- Compound or escaping-command blocks for two `grep -n` patterns.
- "piped command not allowed for code-reviewer: Prefix".
- "command not on the code-reviewer read-only allowlist" for `git grep`, `git ls-files` and `tail -40`.
- A compound-command block for a `grep -c -e ...` count.

## Follow-ups (not blocking)

- **storage-engineer:**
  - tests for `RunLedger.create` and for `RunLoader.scala:1638-1640`;
  - build the event inside `emit`'s try;
  - optionally re-poll a /12 FAILED step.
- **service-engineer:** route `LoadEvents` through the gated `log` in `LoaderFamily.run`, with an ordering test (this is C2).
- **experiment-engineer:** confirm that `redact_raw.py` covers `neptune_load_failed` lines.
