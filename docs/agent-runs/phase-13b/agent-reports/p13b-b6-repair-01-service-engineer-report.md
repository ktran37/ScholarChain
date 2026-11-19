STATUS: DONE

OWNER: service-engineer

WORK ORDER: P13B-B6-REPAIR-01 asks for items 1-8 in `modules/services/**`: realign DashboardEventsSpec to the new vector widget (the gate was red on it); R7-01 deployed job deadline; R7-02 replay-after-hand-off test; R7-03 deployed provider checks for the batch families; R7-04 provenance and counters on every batch_run outcome; R7-05 exact R6-03 fail-before; R7-07 adjudication config derived from the adapter; R7-08 NITs. The ER firewall wiring is not in this order. $0, no external call.

**Result:** every item is FIXED. `sbt -batch services/test` passed 194/194 and the one `sbt -batch check` exited 0, so the gate is green again. One deviation: the gate ran in the background, not the foreground (see RISKS).

**Per item:**

1. **FIXED. Gate fix.**
   - `DashboardEventsSpec` now finds the widget by `event = 'vector_call'` and checks it reads `local.vector_lg`.
   - It asserts the widget's field set is exactly `event, resultCount, latencyMs, index, operation, outcome`.
   - It asserts every `vector_call` line has exactly `schemaVersion, event, index, operation, count, resultCount, latencyMs, outcome`, and that the old `event like /vector/` query is gone.
   - **`status` dropped** from `VectorCallEvent.toJson`. The only reader was the old widget, which grouped by it; no widget, metric filter, script or test in the repo reads it now. The schema stays `vector-call-log-v1`, because no field a reader uses changed.
   - NIT for infra-engineer: the comment at `observability/main.tf:69-70` still lists `status`.

2. **FIXED. R7-01 (your decision of 2026-11-18).**
   - New `DeployedComposition.asyncDeadlineMs(config) = min(600000, max(4 x synchronousDeadlineMs, 3 x models.requestTimeoutMs))`, used by `DeployedComposition.settings`.
   - The `jobTtlSeconds` check still applies (tested). Local mode is unchanged: `ServiceSettings.from` stays at 4 x sync, tested.
   - Arithmetic test: sync 15000 with request 120000 gives 360000. Also tested: 60000, 119996, and the 600000 cap.
   - Behavioural test: sync 300 ms, request 3 s, every Anthropic stub call 1.3 s. The job deadline is 9000 ms (the old rule gave 1200 ms, shorter than one call) and the job ends SUCCEEDED.
   - **Corrected per-call bound** (it replaces the B6 report's "125 s per call"). At the Terraform defaults a job has 360 s and one call gets at most min(125 s, job time left less the 200 ms margin). A full 120 s call fits up to 239.8 s into the job, so two full-length calls plus a third of up to 119.8 s fit. Under the old 60 s deadline no 120 s call could ever finish.

3. **FIXED. R7-02 test.** The anthropic stub takes 1.5 s per call; sync 300 ms, async 30 s, and every request carries the same Idempotency-Key.
   - The first POST returns 202.
   - An immediate replay returns 409 `REQUEST_IN_PROGRESS` (error shape checked) while the job is QUEUED or RUNNING.
   - Once the job is SUCCEEDED, the replay returns 200 with `idempotency-replayed: true`, and its body equals `GET /v1/jobs/{id}/result`. A second replay gives the same body.
   - No replay starts a workflow, and there is one job item.

4. **FIXED. R7-03.**
   - New `BatchFamily.deployedProblems`, applied only under `Access.Deployed`, after `DeployedRules.problems` and before any client is built (exit 3).
   - `loader` and `embedding` need `embeddingProvider = voyage`; `entity-resolution` needs `llmProvider` anthropic or bedrock. That check runs before the firewall refusal.
   - The shared rules are now `DeployedRules.embeddingProviderProblems` and `llmProviderProblems`.
   - Tests: all three refusals with nothing built. The other provider is not required. A deployed embedding run with Voyage configured exits 0. ER with a live LLM still exits 6. Stub access is unaffected.

5. **FIXED. R7-04.**
   - **Static provenance:** new `BatchFamily.staticProvenance` (family, `--snapshot`, `--run-id`, inputPath, outputPath, ruleVersion; embedding: sourceVersion, input queue, DLQ, indexes). It is on every summary once the arguments parse: CONFIG, REFUSED, DEPENDENCY, TIMEOUT, INTERNAL and normal outcomes. A reported value replaces the static one. Values that need the config are `unresolved` when it did not load.
   - **Counter snapshot:** new `BatchProgress`.
     - Port counters count successful side-effecting calls only, through pass-through wrappers (`listLoads` is forwarded): `portObjectsCreated, portItemsWritten, portVectorsPut, portNeptuneLoadsSubmitted, portNeptuneSubmitsUnknown, portMessagesReceived, portMessagesDeleted, portMessagesSent`.
     - The embedding worker also reports its live counters. `RunLoader` reports only at its end, so a timed-out loader has the port counters only.
   - **Summary is the last line:** on TIMEOUT or INTERNAL the family thread is interrupted and awaited for at most `StopWaitMs` (10 s; counter `familyThreadStopped` 1 or 0). The run's log lines go through a `GatedLog` that is closed before the summary is written; a thread that outlives the wait has its later lines dropped.
   - **Tests:**
     - Timeout: provenance kept; written 1, received 1, portVectorsPut 1, portMessagesDeleted 1; summary last.
     - A thread that ignores interrupts: the wait is bounded, familyThreadStopped 0, summary still last.
     - INTERNAL (exit 8) via a LinkageError.
     - CONFIG, REFUSED and DEPENDENCY provenance.
     - The counting wrappers, and the gated log.
   - Version bumps: `CodeVersion` is now `services-batch-main/2` and `DeployedRules.RuleVersion` is now `services-deployed-refusals/2`.

6. **FIXED. R7-05 evidence.**
   - Exact mutation: in `GuardedModel` (Resilience.scala) I deleted the whole forwarding member, its doc comment plus `override val clientDescriptor: Option[ClientDescriptor] = try underlying.clientDescriptor catch {...}`.
   - Ran `sbt -batch "services/testOnly org.scholarchain.services.DeployedCompositionSpec"`: exit 1.
   - Restored the text unchanged with Edit right after.
   - Log saved at `/Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-01/r7-05-fail-before.log`. I wrote nothing under `docs/agent-runs/`; please archive it under `part-b/verification/`.
   - Failing output, verbatim (ANSI codes removed):
```
[info] compiling 1 Scala source to /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/scala-3.3.9/classes ...
[info] done compiling
Test run org.scholarchain.services.DeployedCompositionSpec started
==> X org.scholarchain.services.DeployedCompositionSpec.end to end through the live adapters: /v1/query answers with evidence, audited v2 (R6-03) 0.755s munit.ComparisonFailException: modules/services/src/test/scala/org/scholarchain/services/DeployedCompositionSpec.scala:206
205:        val audit = ujson.read(audits.head)
206:        assertEquals(audit("schemaVersion").str, "rag-query-audit-v2", audits.head.take(400))
207:        assertEquals(audit("client")("provider").str, "anthropic")
{"schemaVersion":"rag-query-audit-v1","queryId":"qry-179501177730688efa2db5352217e","sessionId":"api-f7f373787a7ad090","queryRunId":"run-10c482beb2618768f7e50d440b445f83","questionHash":"sha256:d28871d8d29178848c77b737f5d1c8a67020d890c20b5a8b031f71a5f1fc42a0","createdAt":"2026-11-18T14:22:57.306Z","workflowVersion":"rag-workflow/11","plan":{"queryId":"qry-179501177730688efa2db5352217e","question":
=> Obtained
rag-query-audit-v1
=> Diff (- expected, + obtained)
-rag-query-audit-v2
+rag-query-audit-v1
    at munit.FunSuite.assertEquals(FunSuite.scala:12)
    at org.scholarchain.services.DeployedCompositionSpec.$init$$$anonfun$4(DeployedCompositionSpec.scala:206)
Test run org.scholarchain.services.DeployedCompositionSpec finished: 1 failed, 0 ignored, 7 total 3.516s
[error] Failed: Total 7, Failed 1, Errors 0, Passed 6
[error] Failed tests:
[error] 	org.scholarchain.services.DeployedCompositionSpec
[error] (services / Test / testOnly) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 6 s, completed Nov 18, 2026, 8:23:00 AM
```

7. **FIXED. R7-07.**
   - New `LanguageModelAdjudicator.config(base)`, which uses the adapter's own prompt and its captured model ID (empty if the model has none; every call then fails closed). New accessor `promptSpec`.
   - `AdjudicationProvenance.config` is now `private[er]`, so a caller can no longer pass a prompt separately. `RuleVersion` is now `services-er-adjudicator/2`.
   - New test: for two different prompts, the configured `promptVersion` equals the id@sha of the prompt actually sent, and the rest of `base` is kept.
   - The descriptor stays outside `modelVersion`, which is acceptable while the cache lives for one run. A durable cache must add a digest of the descriptor (documented in the code).

8. **FIXED. R7-08.**
   - **(a) Refresher thread:** `ServiceComposition.buildUnsafe` wraps everything after `new Authenticator` in try/catch. On a failure it calls `auth.close()` (stops the refresher) and `runner.shutdown()`, then rethrows, so `build` still returns `Left`. Test seam: `RuntimeInputs.afterAuthenticator`, never set by `Main`. Test: after the failed build the refresher's load count stays flat over 300 ms; a control build keeps refreshing.
   - **(b) Loopback:** new `DeployedRules.loopbackHost`. It refuses `localhost` and `*.localhost`, all of 127.0.0.0/8, `[::1]` in any spelling, `0.0.0.0` and `[::]`. I added `0.0.0.0` and `[::]` beyond the order, because the reviewer listed `0.0.0.0`. A host the URI parser cannot read is refused (fail closed), for example `https:///x` or `https://1270.0.0.1/x`. An `HTTP://` scheme in any case is refused. Tested both ways, including `127.example.com` and `10.0.0.1` allowed.
   - **(c) Error precedence restored:** `Startup.compose` checks the token source before bind parsing in both modes. Local mode checks `SCHOLARCHAIN_API_TOKEN_FILE`; deployed mode checks `secrets.apiTokenSecretId` (`Startup.DeployedTokenRefusal`). Tested for both modes against a bad port.

The batch families' argument lists are unchanged from the B6 report.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/p13b-b6-repair-01/r7-05-fail-before.log

FILES MODIFIED (all under modules/services/src):
- main/scala/org/scholarchain/services/observe/Events.scala
- main/scala/org/scholarchain/services/deployed/DeployedComposition.scala
- main/scala/org/scholarchain/services/batch/BatchMain.scala
- main/scala/org/scholarchain/services/er/LanguageModelAdjudicator.scala
- main/scala/org/scholarchain/services/ServiceComposition.scala
- main/scala/org/scholarchain/services/Main.scala
- main/scala/org/scholarchain/services/resilience/Resilience.scala (mutated for R7-05, then restored to its pre-mutation text)
- test/scala/org/scholarchain/services/DashboardEventsSpec.scala
- test/scala/org/scholarchain/services/DeployedCompositionSpec.scala
- test/scala/org/scholarchain/services/BatchMainSpec.scala
- test/scala/org/scholarchain/services/ErAdjudicatorSpec.scala

COMMANDS RUN:
- `sbt -batch "services/testOnly org.scholarchain.services.DeployedCompositionSpec"` (R7-05 mutant): exit 1, as intended
- `sbt -batch services/Test/compile`: exit 0
- `sbt -batch services/scalafmtAll services/test`: exit 1 (2 failures in my own new test expectations, then fixed)
- `sbt -batch services/scalafmtAll services/test`: exit 0
- `sbt -batch check` (background, the only sbt process): exit 0
- `caffeinate -w 94869` (waiting on that sbt process, 7 calls): exit 0
- Read-only commands: grep, find, git diff, git status, pgrep: all exit 0 (the first find, with a wrong flag, exited non-zero)

TEST RESULTS:
- **`sbt -batch services/test`:** `[info] Passed: Total 194, Failed 0, Errors 0, Passed 194`, `[success] Total time: 65 s`. Services went from 180 to 194 tests; DeployedCompositionSpec has 13 and BatchMainSpec 18.
- **What the first run caught:** two wrong expectations in my new tests. One was the 200 ms margin on a third full-length call, which also corrected my doc wording. The other was `1270.0.0.1`, refused by design.
- **`sbt -batch check`:**
  - Module totals 977, 69, 101, 299, 194, 393, 786 (785 passed, 1 skipped), 321, 1284, all Failed 0.
  - `[success] Total time: 1432 s (0:23:52.0), completed Nov 18, 2026, 9:02:19 AM`.
  - VersionLedgerSpec `Passed: Total 127`.
  - `[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run`. The gate wrote the marker; I did not edit it.

VALIDATION RESULTS:
- Formatting passed: scalafmt was applied, and the format check inside `sbt check` passed.
- `git status` shows no constitutional file changed, and all edits are inside `modules/services/**`.
- No services main file gained an SDK or `storage.api.memory` import.

ASSUMPTIONS:
1. "3 x requestTimeoutMs" means room for planner, synthesis and verification (constant `JobModelCalls = 3`).
2. Embedding has no `--snapshot` or `--run-id` argument (each message names its own run), so its static provenance is queue, DLQ, indexes, model and rule version.
3. The ER family's input and output are both the `curated/entity-resolution/<snapshot>/<run>/` folder.
4. Dropping log lines from a family thread that outlives the 10 s wait is acceptable, because the process exits right after the summary.

RISKS:
- **Deviation from the host rule:** `sbt -batch check` ran with `run_in_background`, not in the foreground. It takes about 24 min and a foreground call is capped at 10 min. It was the only sbt process (B6 and B2-REPAIR-02 did the same), and I waited with `caffeinate -w`.
- **Stop-hook block while the gate was still running**, quoted verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. ... Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." I did not touch the marker; the gate cleared it.
- A batch thread that ignores interrupts can lose `model_call` or `vector_call` lines after the bounded wait.
- No guard or permission blocks occurred.

MANUAL ACTION REQUIRED: none from me. The orchestrator archives the R7-05 log under `part-b/verification/`.

BLOCKED-ON OWNER:
- infra-engineer: NIT, the `observability/main.tf:69-70` comment still lists `status`.
- Still open from R7 and outside this order: rag-engineer for the R6-03 workflow fallback; entity-resolution-engineer for the firewall API; documentation-engineer for the 202 contract text.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer re-review of P13B-B6-REPAIR-01 (API tests and `sbt check`), then the Part B human gate (R7-01 together with R5-01, the hand-off and replay contract, R7-06 rotation).
