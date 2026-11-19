STATUS: DONE

OWNER: service-engineer

WORK ORDER: P13B-B6-ER-01. Wire the services `entity-resolution` batch family to the production firewall:
- AdjudicationFirewall.load() runs first and exits 6 on Left, before anything is built.
- BoundedAdjudicator.firewalled wraps the B5 LanguageModel through LanguageModelAdjudicator.config.
- ResolveEntry.runInMemory(..., llmPolicyOverride = true) runs on inputs read through ObjectStore, and InMemoryRun.files are uploaded to curated/entity-resolution/<snapshot>/<run>/.
- The FirewallUnavailable refusal is removed.
- The R7-03 provider check, the R7-04 provenance and counters (now with firewall skip counts), --max-pairs and --max-seconds are kept.
- Synthetic tests only. $0, no external call.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala
  - `class EntityResolutionJob(firewall, clock)` and `object EntityResolutionFamily extends EntityResolutionJob(() => AdjudicationFirewall.load())`.
  - Constants: InputTable, MaxInputBytes, IamActions.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/test/scala/org/scholarchain/services/ErBatchJobSpec.scala (9 tests)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/main/scala/org/scholarchain/services/batch/BatchMain.scala
  - `BatchPorts` has a new last field, `languageModel: Option[LanguageModel] = None`, filled from `ModelClients.languageModel` in `livePorts`.
  - `BatchMain.run` has a new parameter, `familySet` (default `families`). It runs only when the names are exactly `FamilyNames` = loader, embedding, entity-resolution; any other set exits 8 with nothing built. This lets tests swap in a synthetic-firewall job.
  - A `refusal` that throws is turned into a refusal.
  - The REFUSED doc text is updated.
  - The old `EntityResolutionFamily` object and `FirewallUnavailable` are removed.
- /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/test/scala/org/scholarchain/services/BatchMainSpec.scala
  - Its ER family is `new EntityResolutionJob(() => Left("synthetic: no firewall artifact in this spec"))`.
  - The old "refused: no API" test now checks that a firewall that does not load exits 6 with nothing built.

COMMANDS RUN:
- Read-only commands (grep, sed -n, find, git status --short, pgrep, tail): all exit 0, except two greps that exited 2 on a missing directory or an unsupported option. Those were reissued.
- sbt -batch services/compile: exit 0.
- sbt -batch services/test: exit 1 (test compile error: an unclosed comment, because `/*` inside a scaladoc opened a nested comment). Fixed.
- sbt -batch services/test: exit 0.
- sbt -batch services/scalafmtCheckAll: exit 1 (3 files not formatted).
- sbt -batch services/scalafmtAll services/scalafmtCheckAll: exit 0.
- sbt -batch check: exit 0. It ran once, as a background job (br6f2hw9b), because it takes about 24 minutes and a foreground call is capped at 10 minutes. No other sbt ran while it did.
- caffeinate -w 82783: used to wait on that sbt process. Several calls were moved to the background by the harness at their timeout; all exit 0.

TEST RESULTS:
- `sbt -batch services/test`:
  - "[info] Passed: Total 203, Failed 0, Errors 0, Passed 203"
  - ErBatchJobSpec 9/9, BatchMainSpec 18/18.
- `sbt -batch check` (exit 0):
  - "[info] httpClientFence: passed"
  - Passed totals: 977; 69; 803 (Passed 802, Skipped 1); 299; 203; 393; 321; 101; 1284, all with Failed 0.
  - "[success] Total time: 1458 s (0:24:18.0)"
  - "[info] Passed: Total 127, Failed 0"
  - "[info] Recorded passing gate: .../.claude/.last-test-run". The gate wrote this marker, not me.
- Only one check run was needed; the infra-file rerun clause did not apply.
- What ErBatchJobSpec covers:
  1. **Synthetic Phase 4 export, exit 0.** All files land under `curated/entity-resolution/2026-11-01/<erRunId>/`, manifest.json included. objectsCreated equals outputFiles. The uploaded ER manifest shows `llm.policyOverride = true` and a TEST-ONLY firewall provider. erManifestSha256 matches the stored bytes. Provider calls are above 0, so the test is not vacuous.
  2. **All synthetic pairs HELD_OUT.**
     - 0 provider calls.
     - pairsSkippedHeldOutFirewall, llm.HELD_OUT_FIREWALL, the HELD_OUT_FIREWALL rows in the uploaded adjudication/adjudications.jsonl, and manifest llm.counts all equal the baseline call count.
     - Nothing is accepted; the unresolved count is the same as the baseline.
     - With one pair HELD_OUT, skips plus calls equal the baseline.
  3. **Firewall fails to load (Left, an invalid artifact via syntheticFromText, a throwing loader, null).** Exit 6, no client built, zero port calls, 0 model calls, nothing written. Static provenance is kept.
  4. **--max-pairs bound.**
     - With --max-pairs 1 there is exactly 1 provider call, and llm.LLM_CALL_BUDGET_EXHAUSTED equals the remaining pairs.
     - The default 100 gives a budget of 100; --max-pairs 5000 is capped to 100 by the policy.
     - --max-pairs 0 is a usage error (exit 2) with nothing built.
  5. **--max-seconds 1 with a slow model.** Exit 7, static provenance kept, no manifest.json written.
  6. **Input refusals, all exit 6 with nothing written:** unparseable manifest, sha256 mismatch, wrong inputRunId, wrong datasetSnapshot, a listed file missing, the manifest missing.
  7. **Output conflicts.** No language model gives exit 4. A pre-existing output key with other bytes gives exit 6 with nothing overwritten and no manifest. A rerun into a finished folder gives exit 0 with every object Unchanged.
  8. **IAM facts, from recorded port calls.** Only HeadObject/GetObject under `curated/hadoop/<snap>/<run>/phase4-jsonl/` and PutObject under `curated/entity-resolution/`. No list, DynamoDB, S3 Vectors or Neptune call.
  9. **Production wiring.** The task family is `EntityResolutionJob`; a non-allowlist family set exits 8.

VALIDATION RESULTS:
- scalafmtCheckAll passed, both in services and inside `sbt check`.
- httpClientFence passed.
- **Condition 3:**
  - I never opened the split manifest, a label file, the bundled firewall artifact or any HELD_OUT pair.
  - Every test pair, work and firewall entry is synthetic (Example/Fixture names, 10.9999/fx.N DOIs).
  - Every test firewall comes from `AdjudicationFirewall.synthetic` / `syntheticFromText`.
  - `AdjudicationFirewall.load()` runs only in the production `EntityResolutionFamily`, which no test runs.
  - Note: ER's own `synthetic()` loads the bundled artifact internally to refuse real IDs. That is ER's design, and nothing from it is printed.
- **The family as built:**
  - **Arguments (unchanged list):** `entity-resolution --snapshot <S> --run-id <R> [--max-pairs 1..10000, default 100] [--max-seconds 1..86400, default 3600]`.
  - **Changed meaning of `--run-id`:** it is now the Hadoop run whose Phase 4 export is read. It must be a `run-<32 hex>` ID; any other value is refused at runtime.
  - **Input path:** `s3://<curatedBucket>/curated/hadoop/<snapshot>/<run-id>/phase4-jsonl/`.
    - Files: `export-manifest.json` (`jsonl-export-v1`, from hadoop `Phase4JsonlExport`), `selected-works.jsonl`, `match-candidates.jsonl`, and `pair-candidates.jsonl` if listed. Coauthor pairs are validated but not resolved, as in the CLI default.
    - Each object is at most 64 MiB.
    - The manifest's inputRunId must equal --run-id and its datasetSnapshot must equal --snapshot. Every file is checked against the manifest's sha256 and line count.
  - **Output path:** `s3://<curatedBucket>/curated/entity-resolution/<snapshot>/<ER run ID>/<InMemoryRun file path>`.
    - The ER run ID is the resolver's; it is derived from the input digest, the adjudicator and firewall descriptors, and decidedAt (the task clock, to the second).
    - Writes are create-only `putIfAbsent`, with manifest.json written last.
    - Exit 5 means a transient upload failure; exit 6 means an existing key holds other bytes. In both cases manifest.json is not written. Writing stops once the thread is interrupted at --max-seconds.
  - **Exit codes:** 0 OK; 2 usage; 3 config, R7-03 llmProvider, or the policies do not load; 4 ports not built or no language model; 5 transient read or upload failure; 6 firewall, input, resolver or output conflict; 7 timeout; 8 internal.
  - **Call budget:** `min(policy llm.maxCalls = 100, --max-pairs)`. The cache lives for one run, in memory only.
  - **Summary provenance:**
    - The R7-04 static values: snapshot, runId, inputPath, outputPath, ruleVersion services-er-adjudicator/2, jobVersion services-er-job/1, resolverVersion er-resolve-entry/1.
    - Added after a run: sourceDataset ("hadoop phase-4 JSON-lines export (<exportVersion>)"), sourceVersion, inputRunId, inputRunManifestSha256, exportManifestSha256, decidedAt, llmPolicyOverride, adjudicator, modelVersion, promptVersion (R5-02), llmClient descriptor, firewall descriptor, firewallSplitVersion, erRunId, erManifestSha256.
  - **Summary counters:** inputBytesRead, inputWorkLines, inputCandidateLines, inputPairLines, maxPairs, adjudicationCallBudget, adjudicationProviderCalls (also live, for a timeout), pairsSkippedHeldOutFirewall, firewallPairs, firewallHeldOutPairs, llm.<every BoundedAdjudicator count>, decisions, canonicalLinks, reviewItems, invalidInputs, overflowPairs, <TASK>.input/accepted/rejected/unresolved/conflict/overflow/invalid, outputFiles, objectsCreated, objectsUnchanged, outputBytesWritten, uploadFailures, plus the port counters.
  - **IAM actions** (`EntityResolutionJob.IamActions`; no change from the current role in runtime/main.tf):
    - s3:GetObject on curated/hadoop/* and curated/entity-resolution/*. The second is for the adapter's sha256 read after a 412.
    - s3:PutObject on curated/entity-resolution/*.
    - s3:ListBucket on those two prefixes. The job never lists, but without it S3 returns 403 instead of 404 for a missing input.
    - secretsmanager:GetSecretValue on the Anthropic secret only.
    - bedrock:InvokeModel only when llmProvider is bedrock.
    - No DynamoDB, no S3 Vectors (no VectorIndex.describe or GetIndex), no SQS, no Neptune.
  - **Env:** the common SCHOLARCHAIN_* config (storage buckets), plus SCHOLARCHAIN_MODELS_LLM_PROVIDER=anthropic, SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID, SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS and SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS. No API token reference.
  - **Log group:** `entity-resolution`. It gets `model_call` lines (model-call-log-v2 mapped by ModelUsageEvents) and one `batch_run` summary as the last line. There are no `vector_call` lines.

ASSUMPTIONS:
1. Whole-run policy follows ER1 assumption 2: a HELD_OUT pair is skipped for adjudication, recorded, and stays UNRESOLVED, and the run continues. `admit` and `admitPairs` are never called, because this job is given no explicit pair-ID set. This is a gate item for the human.
2. The input is the Phase 4 JSON-lines export, not the raw `curated/hadoop/.../<table>/part-*`. Those part files are gzip SequenceFiles (`JobSupport`), which services cannot parse without a Hadoop dependency (a build-graph change). The table name `phase4-jsonl` is my choice.
3. `--run-id` now means the Hadoop run ID (input). The ER output folder is keyed by the resolver's run ID. The argument list itself is unchanged.
4. `--max-pairs` is capped by the shipped task policies' `llm.maxCalls` (100). Values above 100 have no further effect. Raising the cap is an entity-resolution-engineer policy change.
5. A missing or invalid input is REFUSED (6), consistent with the loader. A transient storage failure is INCOMPLETE (5).

RISKS:
- No hook or permission block happened in this run.
- **No producer stages the input yet.** Nothing writes `curated/hadoop/<snapshot>/<run>/phase4-jsonl/` to S3 today. `Phase4JsonlExport` writes to a local directory only, so a live run needs that export staged first (see MANUAL ACTION and BLOCKED-ON OWNER).
- **Infra text is now out of date.** scripts/run-batch-task.sh (around lines 29-32 and 211-212) and scripts/README.md (line 169) still say entity-resolution "exits 6 ... firewall not available yet".
- **Partial output on a hard kill.** A task stopped hard mid-upload (SIGKILL, past the 10 s stop wait) can leave a folder without manifest.json. Consumers must treat manifest.json as the completion marker.
- **Cache key and client descriptor.** The ER cache key still leaves out the client descriptor; this is acceptable only because the cache lives for one run.
- **Synthetic firewall wiring.** A production caller could still hand-wire a synthetic firewall. The descriptor would then say TEST-ONLY in the provenance and the ER manifest, and code review is the backstop.
- **No mutation-based fail-before.** The new tests "failed before" only in the sense that the job did not exist: before this change, `entity-resolution` always exited 6.
- **sbt check ran in the background.** Required, because it takes about 24 minutes against the 10-minute foreground limit. It was the only sbt process.

MANUAL ACTION REQUIRED:
- At the Part B gate the human decides whether "skip HELD_OUT pairs and continue" (assumption 1) is the intended whole-run policy.
- The human decides who stages the Phase 4 JSON-lines export into `curated/hadoop/<snapshot>/<run>/phase4-jsonl/` before any live ER run, and approves the cost bound for a live run (default 100 Anthropic calls).
- Nothing is committed.

BLOCKED-ON OWNER:
- infra-engineer:
  - In scripts/run-batch-task.sh and scripts/README.md, remove the "BatchMain exits 6 today" note.
  - State that `--run-id` is the Hadoop run whose `phase4-jsonl` export is read.
  - Check that the entity-resolution role keeps s3:GetObject and s3:ListBucket on curated/hadoop/* and curated/entity-resolution/*, s3:PutObject on curated/entity-resolution/*, and GetSecretValue on the Anthropic secret. No new action is needed.
- hadoop-engineer or infra-engineer (the orchestrator to route; the owner is not settled): a step that writes `Phase4JsonlExport` output (export-manifest.json plus the jsonl files) to `curated/hadoop/<snapshot>/<run>/phase4-jsonl/`. This is needed only for a live run, not for this order.

BLOCKED-ON EVIDENCE: none

NEXT GATE: API tests and `sbt check` (passed above, real output pasted), then code-reviewer review of P13B-B6-ER-01, then the Part B human gate. I do not pass my own gate.
