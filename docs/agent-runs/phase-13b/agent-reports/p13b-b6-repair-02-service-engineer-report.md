STATUS: DONE

OWNER: service-engineer

WORK ORDER: P13B-B6-REPAIR-02. Two changes, inside `modules/services/**` only:
- R10-01 (MEDIUM): stop using the policy's 10000 ms ER timeout for live adjudication. Derive the per-call timeout from the model budget, refuse a `--max-seconds` that cannot hold one call, record the value and its rule in the provenance and the ER manifest, and make sure a finished call is logged before the `GatedLog` closes.
- R10-04: record `llmClient` as `invalid` for a non-local model with no descriptor.
- Limits: $0, synthetic data, local stubs.

**Result:** both items are fixed with no change to entity-resolution or rag, so nothing is blocked on another owner. `services/test` passes 213/213 and the one `sbt -batch check` exited 0.

**The rule** (`ErCallTimeout`, rule `services-er-call-timeout/1`), for the live providers (anthropic, bedrock):

callTimeoutMs = (1 + maxRetries) × (requestTimeoutMs + 10000) + sum over each retry of max(20000, backoff) + 5000

- The 10000 per request covers connect time on top of `requestTimeoutMs`. Anthropic has a separate 5 s connect timeout; Bedrock allows the request timeout plus 10 s per attempt.
- 20000 is the largest wait before a retry: the longest `retry-after` the client honours. Backoff alone is capped at 8000.
- 5000 is a safety margin.
- The retry waits come from the same `RetryPolicy(models.maxRetries)` that rag's client factory builds.
- The local provider keeps the policy's 10000 ms.

**Derived values for the gate record and rag-engineer's models page:**
- **Deployed settings** (16000 tokens, 120000 ms, `maxRetries` = default 2): the per-call timeout is **435000 ms (435 s)**, which is 3 × 130000 + 2 × 20000 + 5000.
- **Minimum `--max-seconds`:** **495 s** (435 s for one call plus a 60 s reserve for reading input, resolving and uploading). The default of 3600 passes.
- **Worst case for a 100-call run:** **300 HTTP requests** (100 × 3). Each request is capped at min(2048, 16000) = 2048 output tokens, so at most **614,400 output tokens**. Input tokens come on top.
- The summary line now carries these as counters: `adjudicationWorstCaseRequests` 300 and `adjudicationWorstCaseOutputTokens` 614400. A test asserts both.
- Separately, in time: at 435 s per call, a 3600 s run stops starting calls once less than 435 s is left.

**What changed:**
1. **Per-call timeout.** The adapter takes the derived value, which replaces the policy's `timeoutMillis`. The adapter's name now ends with `;callTimeoutMs=435000;services-er-call-timeout/1`. That string reaches the ER manifest (`llm.provider` and `llm.descriptor`), the configuration digest and the ER run ID. The adapter rule version is bumped to `services-er-adjudicator/3`.
2. **`--max-seconds` check.** If `--max-seconds` is below the minimum, the job exits **2 (USAGE)**. This happens after the configuration loads and before the firewall check, so no client is built, no input is read and no model call is made. The message reads like "--max-seconds must be at least 495 ...".
3. **No call started that cannot finish.** Right before each model call the job checks two things, and if either holds it sends no request:
   - the job thread has been interrupted (`--max-seconds` passed);
   - less job time is left than one call's timeout.
   Such a pair fails closed as `LLM_UNAVAILABLE: not started`, and new counters `adjudicationModelCallsStarted` and `adjudicationCallsNotStarted` count it.
   - **This closes a cost hole I found on the timeout path.** Before, once the job was interrupted, every remaining pair still started a real model call in the background, up to the budget. The test showed 3 calls started instead of 1.
4. **Provenance.** The summary now records `adjudicationCallTimeoutMs` and `adjudicationCallTimeoutRule` (the static part included, so a TIMEOUT summary has them too), plus the worst-case counters.
   - Version bumps: `services-er-job/2`, `services-batch-main/3` (new `BatchFamily.argumentProblems` hook, exit 2).
   - Test seam: `BatchMain.run(gatedPorts = ...)` lets a test client log through the run's real `GatedLog`. The task's `main` never sets it.
5. **R10-04.** New `LanguageModelAdjudicator.recordedClient`, using rag's rule. `llmClient` is:
   - `none` only for the local model with no descriptor;
   - `invalid` for a non-local, null or empty model ID with no descriptor, a descriptor that throws, or an invalid descriptor;
   - otherwise the descriptor's JSON.

**Billed calls and the cost log:**
- **Normal path:** each call is waited for until its whole HTTP chain ends, and no call starts unless it fits before the deadline. So every `model_call` line is written before the job ends and before the `GatedLog` closes. Tested with a 10.5 s stub: the call is decided, and its one `model_call` line (outcome OK) comes before the summary. In the deployed-settings test, `model_call` lines equal the stub's requests.
- **What still happens to a call abandoned at the derived bound** (by code reading; not tested):
  - This should only happen if a response body stalls after its headers arrive (the JDK request timeout does not cover the body) or the host stalls.
  - The ER module records `LLM_TIMEOUT` and cancels without interrupting, so the HTTP request keeps running in the background and may be billed.
  - Its lines are logged while the job is still running. Once the adjudicator closes at the end of the resolve step, its pool threads are interrupted and the client logs that request as CONNECTION_ERROR with no usage. Any line written after the `GatedLog` closes is dropped.
  - Whether the JDK HTTP client cancels an interrupted request on the server side was not verified.
- **Hard kill:** a task killed more than 10 s after `--max-seconds` can still lose lines (unchanged from the R7-04 design).

**Fail-before evidence**, with the job still unchanged:
- Run 1: the slow-stub test failed with `llm.LLM_TIMEOUT: 1` after 10.1 s.
- Run 2: the slow-stub test again; the interrupt test got 3 calls where 1 was expected; R10-04 got `none` where `invalid` was expected.
- Logs: `/Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-02/r10-01-fail-before.log` and `/Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-02/r10-01-r10-04-fail-before-2.log`.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/main/scala/org/scholarchain/services/er/ErCallTimeout.scala
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-02/r10-01-fail-before.log
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-02/r10-01-r10-04-fail-before-2.log
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-02/sbt-check.log (a copy of the check log)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/main/scala/org/scholarchain/services/batch/BatchMain.scala
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/main/scala/org/scholarchain/services/er/LanguageModelAdjudicator.scala
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/test/scala/org/scholarchain/services/ErBatchJobSpec.scala (7 new tests)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/test/scala/org/scholarchain/services/ErAdjudicatorSpec.scala (3 new tests)
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/test/scala/org/scholarchain/services/BatchMainSpec.scala (rule-version literal changed from /2 to /3)

COMMANDS RUN:
- `sbt -batch "services/testOnly org.scholarchain.services.ErBatchJobSpec"`: exit 1 (fail-before run 1, intended).
- The same command: exit 1 (one compile error in my code, then fixed).
- The same command: exit 1 (fail-before run 2, intended; 5 of 12 failed).
- `sed -i '' ... services-er-adjudicator/2 -> /3` on the two specs: exit 0.
- `sbt -batch services/scalafmtAll "services/testOnly org.scholarchain.services.ErBatchJobSpec"`: exit 0 (12/12).
- `sbt -batch services/scalafmtAll services/test`: exit 0.
- `sbt -batch check`, run in the background: exit 0.
- `caffeinate -w 4589`, used to wait on that sbt process (several calls, all exit 0).
- `cp` of the check log into `modules/services/target/`: exit 0.
- Read-only commands (grep, git status, pgrep, tail): exit 0, except one pgrep (exit 1, no match) and one grep on a wrong path (exit 2).

TEST RESULTS:
- `sbt -batch services/test`: `[info] Passed: Total 213, Failed 0, Errors 0, Passed 213`, `[success] Total time: 79 s`. Before this order it was 203. ErBatchJobSpec is 16/16 and ErAdjudicatorSpec 10/10.
- `sbt -batch check`: exit code 0, completed Nov 18, 2026 at 1:28:11 PM.
  - `[success] Total time: 1484 s (0:24:44.0)`.
  - Module totals: 977 / 69 / 101 / 299 / 814 (813 passed, 1 skipped) / 323 / 213 / 398 / 1284, all `Failed 0`.
  - VersionLedgerSpec `Passed: Total 127`. `httpClientFence: passed`.
  - The gate itself printed "[info] Recorded passing gate: .../.claude/.last-test-run"; I did not touch the marker.
  - Full log: /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bb4wxdqkh.output. That location is temporary; the copy is at /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-02/sbt-check.log.

VALIDATION RESULTS:
- scalafmt was applied, and the format check inside `sbt check` passed.
- Every edit is under `modules/services/**`. The ER policy files, the ER module, rag, constitutional files and `docs/agent-runs/**` were not touched.
- The tests use only synthetic pairs and synthetic firewalls, a loopback Anthropic stub and an in-memory secret reader with a test marker value. No AWS, Anthropic or Voyage call was made.
- The new tests cover:
  - the formula equals 435000 at the deployed settings, and matches rag's RetryPolicy for request timeouts {1, 12000, 30000, 120000, 600000} × retries 0..10;
  - a 10.5 s stub call is decided, not `LLM_TIMEOUT`, and its `model_call` line comes before the summary;
  - `--max-seconds` 1 and 86 (minimum 87 at 12 s / 0 retries) exit 2 with nothing built, no input read and 0 stub requests; 494 is refused and 495 accepted at the deployed settings;
  - the derived value appears in the provenance, the adjudicator name and the ER manifest, with worst-case counters 300 / 614400;
  - no call starts when too little time is left (simulated clock);
  - no call starts after the interrupt (1 started, not 3);
  - the R10-04 cases.

ASSUMPTIONS:
1. 10 s per request is an upper bound for one request's time beyond `requestTimeoutMs`: Anthropic's connect timeout is at most 5 s; Bedrock's per-attempt limit is the request timeout plus 10 s.
2. The deployed ER task does not set `SCHOLARCHAIN_MODELS_MAX_RETRIES`, so the default of 2 applies. `runtime/main.tf` sets only the token cap and the request timeout.
3. The job's deadline is measured from the start of `run`, a few milliseconds after the dispatcher's timer starts; the 5 s margin absorbs this.
4. Exit 2 (USAGE) is the right class for a `--max-seconds` too small for the configured budget, because the fix is to change the argument.
5. A pair refused by the pre-call check stays UNRESOLVED as `LLM_UNAVAILABLE` and still uses one slot of the call budget, because entity-resolution's `BoundedAdjudicator` counts the slot before calling the adapter.

RISKS:
- No guard, hook or permission block occurred.
- **Host-rule deviation:** `sbt -batch check` ran with `run_in_background` (it takes about 25 min against the 10 min foreground limit). It was the only sbt process, and I waited for it before reporting.
- **The ER manifest still shows the policy value** under `policies.<task>.llm.timeoutMillis` (10000). The derived value appears only in `llm.provider` and `llm.descriptor`, and in the summary. Recording the effective timeout as its own field would be an optional entity-resolution-engineer change (the manifest writer would record `cfg.timeoutMillis`). It is not needed for this fix.
- **Abandoned calls and stalled bodies:** see "Billed calls and the cost log" above.
- **Wall-clock bound:** worst case, 100 calls at 435 s is about 12 h, which does not fit a 3600 s run. The time check stops starting calls instead, and the worst-case token count is unchanged.
- The ER run ID for live providers changes, because the adjudicator's name now includes the timeout. Nothing persists ER run IDs yet.

MANUAL ACTION REQUIRED:
- The orchestrator archives the two fail-before logs and the check log from `modules/services/target/p13b-b6-repair-02/` under `docs/agent-runs/phase-13b/part-b/verification/`. I did not write under `docs/agent-runs/`.
- For the G6 and G2 text: per counted call, up to 3 HTTP requests of up to 2048 output tokens each; at most 300 requests and 614,400 output tokens for 100 calls; per-call timeout 435 s; `--max-seconds` of at least 495.

BLOCKED-ON OWNER: none for this order. Follow-ups for the orchestrator to route:
- rag-engineer: in the next models page version (R10-01 (b)), replace the ER bullet with these facts:
  - per-call timeout 435000 ms (`services-er-call-timeout/1`);
  - up to 3 requests of up to 120 s each per counted call;
  - no new call once the job is interrupted, and none when less than one call's timeout is left;
  - worst case 300 requests and 614,400 output tokens per 100 calls.
- infra-engineer:
  - R10-02 (dry-run line, use 100 × 3 × 2048);
  - optionally make `check_family_args` require `--max-seconds` ≥ 495 for entity-resolution at the deployed settings (BatchMain exits 2 anyway);
  - note that entity-resolution `--max-seconds` below 495 now exits 2.
- entity-resolution-engineer (optional): record the effective `AdjudicationConfig.timeoutMillis` in the ER manifest.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer re-review of P13B-B6-REPAIR-02 (API tests and `sbt check`), then the B10 check of record and the Part B human gate (G2 and G6 restated with the values above). I do not pass my own gate.
