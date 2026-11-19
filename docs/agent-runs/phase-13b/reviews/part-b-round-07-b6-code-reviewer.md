## Verdict: APPROVE WITH CONDITIONS

Nothing in P13B-B6 has to be redone. I checked every item in the work order by reading the code and the saved logs.
- **Token source:** fails closed, and the request and probe paths never read the secret.
- **Deployed composition:** it uses `LiveClients.deployed` and `ModelClients.deployed`, and every deployed refusal is in place.
- **Boundaries:** services main code has no `storage.api.memory` reference and no `software.amazon.awssdk` reference.
- **BatchMain:** the allowlist, the `-` refusal and the exit codes are correct; no family needs the API token; embedding runs at concurrency 1; one summary line is written.
- **ER adapter:** R5-02 provenance is done, and `entity-resolution` stops with exit 6 before any port is built.
- **Sync-to-202 hand-off:** done.
- **Dashboard events:** field names match `observability/main.tf`.
- **GuardedModel:** it forwards the client descriptor.
- **`ServiceRuntime.store`:** throws in deployed mode, and no main code calls it.
- **Local mode:** the golden files are unchanged since 01:55 (B3-FOLLOW-01).

**Conditions:**
- **Human, at the Part B gate (before any live query):** P13B-R7-01. The "125 s per model call" in the B6 report never applies. The whole query must finish within the job deadline, which is 4 x the synchronous deadline: 60 s at the Terraform default. So the R5-01 budget (16000 tokens, 120 s) cannot be used as approved.
- **Before the Phase 14 smoke test:** P13B-R7-02. `scripts/smoke-test.sh` treats a 202 from `POST /v1/query` as a failure.
- **Before any live batch run:** P13B-R7-03 (batch families do not refuse local providers) and P13B-R7-04 (provenance is lost on exit 7 and 8).
- **Still outstanding:** a fresh `sbt check` of the final combined tree (R2-03). `build.sbt` (07:10:24) and `docker/services/Dockerfile` (07:09:23) changed after the B6 check finished at 07:03:01.

## Earlier findings

- **R4-02 CLOSED for service-engineer; OPEN for test-engineer (B8).**
  - I read all four new main files in full. None references `org.scholarchain.storage.api.memory`.
  - `git diff -- modules/services/src/main | grep -e api.memory -e awssdk -e InMemory`: no output.
  - `git log -S "storage.api.memory"`: no commit has ever contained it.
  - Only `AuthSpec` and `BatchMainSpec` (tests) use the in-memory types.
  - The mechanical source-boundary test is still B8's job.
- **R1-02 (asked): no SDK type in services main.** Same evidence; `git log -S awssdk -- modules/services` is empty. B8's mechanical test is still open.
- **R5-02 CLOSED** (see NIT R7-07).
  - `LanguageModelAdjudicator.scala:23,31`: `promptVersion` is `<id>@sha256:<sha>` and `modelVersion` is `model.modelId`.
  - `:85-88`: a response naming another model is refused.
  - `ErAdjudicatorSpec:101-130`: a changed rag prompt text changes the ER cache key, the cached verdict is not reused, and the prompt sent is the prompt named. `:132-141`: a mismatched model is refused and nothing is cached.
  - The B8 cross-module test is still open.
- **R5-05 CLOSED.** `Events.scala:12-20`: the cost ledger is the sum of `estimatedCostUsd` over `model_call` records.
  - `DeployedCompositionSpec:231-234`: the number of `model_call` lines equals the number of Anthropic plus Voyage HTTP requests, all `model-call-log-v2`.
- **R5-07 CLOSED for service-engineer.**
  - `DashboardEventsSpec` takes the field names from the real dashboard query in `observability/main.tf:199`: `event`, `provider`, `modelId`, `outcome`, `inputTokens`, `outputTokens`, `estimatedCostUsd`.
  - Still with infra-engineer: the vector widget queries only the services log group (`main.tf:206`), and the comments still say "v1" (`:24-30`, `:56-58`; that is R6-02).
- **R5-12 and R2-05 (b) CLOSED.**
  - `DeployedComposition.scala:61-85` refuses:
    - every `awsEndpoints.*` override;
    - an Anthropic or Voyage base URL other than the default;
    - an `http://` or localhost queue URL.
  - These rules run before any client is built: `:225-228` for the HTTP service, `BatchMain.scala:262-266` for batch.
  - Tests: `DeployedCompositionSpec:57-104` and `:115-166`. The messages name the key and never the value.
  - Keys come only from `anthropicApiKeySecretId` and `voyageApiKeySecretId`; `modelEndpointSecretId` is read 0 times (`:215-221`).
- **R6-03 CLOSED for service-engineer; OPEN for rag-engineer.**
  - `Resilience.scala` (diff): `override val clientDescriptor` forwards the descriptor, or reports `Invalid` if it throws.
  - `DeployedCompositionSpec:206-207`: an end-to-end query through the composition is audited as `rag-query-audit-v2` with `client.provider` anthropic.
  - The fail-before as described cannot be what ran (R7-05).
  - The rag-side fix (record `Invalid` for a live model that gives no descriptor) is not done: `CollaborationWorkflow.scala` was last changed 05:33:35 and `LanguageModel.scala` 05:42:14, both before B6.
- **R6-05 CLOSED for the hand-off; OPEN through R7-01 and R7-02.**
  - `QueryService.scala:318-324`: a hand-off job runs under the async deadline.
  - `:419-449`: the HTTP wait is bounded by `syncDeadlineMs`. If the answer is not ready by then, the response is 202 with the job state. A job that turns out to be terminal is read back through `first`, which returns its real result.
  - Local mode is unchanged (`syncHandOff` defaults to false, `ServiceSettings.scala`).
  - The hand-off test is `DeployedCompositionSpec:252-278`.

## New findings, most severe first

**P13B-R7-01 MEDIUM (human decision at the gate, before live use). Owner: the human decides; then service-engineer (deployed settings and report text) or domain-engineer plus infra-engineer (a config field and its environment variable).**
- **Where:**
  - `ServiceSettings.scala:288`: `asyncDeadlineMs = min(600000, 4 x synchronousDeadlineMs)`.
  - `DeployedComposition.scala:193-215`: per-call `modelTimeoutMs = requestTimeoutMs + 5 s`.
  - `QueryService.scala:783-785`: each model call ends before the job deadline.
  - `infra/terraform/envs/course/variables.tf:299-306` (HEAD): `operations_synchronous_deadline_ms` defaults to 15000 and must be below 30000.
- **Problem:**
  - Every call of a job, including every StructuredCall attempt, ends by the job deadline. That deadline is at most 4 x 29.999 s ≈ 120 s, and 60 s at the default.
  - So the 125 s per-call timeout can never apply, and planner, synthesis and verification share 60 s per query.
  - A 16000-token synthesis under the approved R5-01 budget probably cannot finish in that time. The query would end TIMED_OUT, or the model call would time out.
  - The B6 report's MANUAL ACTION asks the human to accept "the 125 s per-call model timeout", which states the bound wrongly.
- **Fix:**
  - The human chooses the job budget.
  - Option A: `DeployedComposition.settings` sets `asyncDeadlineMs` from the model budget, for example `min(600000, max(4 x sync, k x requestTimeoutMs))`. The `jobTtlSeconds` check stays.
  - Option B: domain-engineer adds `operations.asynchronousDeadlineMs` and infra-engineer sets it.
  - Either way, add a test that the default deployed settings let one call of `requestTimeoutMs` finish, and correct the report text.

**P13B-R7-02 LOW (before the Phase 14 smoke test). Owner: infra-engineer (`scripts/**`); service-engineer adds a test; documentation-engineer updates the REST contract text.**
- **Where:**
  - `scripts/smoke-test.sh` (HEAD) `:316-317` and `:331-332` expect 200 for the synchronous query and for its same-key replay.
  - `QueryService.scala:436`: the hand-off answers 202.
  - Replay of a SYNC key: `resultOf` (HEAD `:653-656`) answers 409 `REQUEST_IN_PROGRESS` while the job is running.
- **Problem:** against live Haiku, a query that takes longer than 15 s makes the smoke test fail at step 3 (202). The replay at step 5 then returns 409 until the job ends. No test covers a same-key replay after a hand-off.
- **Fix:**
  - The smoke test accepts 202, polls `GET /v1/jobs/{jobId}` until the job is terminal, then expects 200 on the replay.
  - service-engineer adds a test that pins the replay answers after a hand-off: 409 while running, then 200.
  - Document the 202 contract for synchronous queries in deployed mode.

**P13B-R7-03 LOW (before a live batch run). Owner: service-engineer.**
- **Where:**
  - `BatchMain.scala:367-371` (`LoaderFamily.configProblems`) and `:456-462` (`EmbeddingFamily.configProblems`) do not check the providers.
  - `DeployedComposition.scala:43-53,88-103`: the provider defaults and the provider refusals apply to the HTTP service only.
- **Problem:**
  - Suppose a deployed loader or worker task lacks `SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER`, which is possible after a Terraform regression or a manual run. Then `ModelClients.deployed` builds the local hash embedder in production.
  - The loader or worker could then write local-hash vectors into the live indexes.
  - It may still fail closed on the model-ID check; no test shows it. Terraform sets `voyage` today (`runtime/main.tf` diff, `secret_provider_env`).
- **Fix:**
  - Under `Access.Deployed`, `loader` and `embedding` require `embeddingProvider = voyage`, and fail with exit 3 otherwise.
  - `entity-resolution`, once enabled, requires `llmProvider` anthropic or bedrock.
  - Add tests.

**P13B-R7-04 LOW (CLAUDE.md rule 3; before a live batch run). Owner: service-engineer.**
- **Where:** `BatchMain.scala:305-321`. TIMEOUT (7) and INTERNAL (8) return empty provenance and counters.
- **Problem:**
  - A timed-out loader may already have submitted Neptune loads and written DynamoDB items and vectors. A timed-out worker may have written vectors and deleted messages. The summary records none of it.
  - After `fut.cancel(true)`, the family thread can still write `model_call` or `vector_call` lines after the summary, so the summary may not be the last line.
- **Fix:**
  - Put the family's static provenance on every outcome: family, `--snapshot` and `--run-id`, input path, output target, rule version.
  - Add a counter snapshot taken at the timeout.
  - Write the summary after the family thread has stopped, or bound that wait.
  - Test the timeout case for provenance.

**P13B-R7-05 LOW (evidence accuracy). Owner: service-engineer; the orchestrator saves the log.**
- **Where:** B6 report, COMMANDS RUN: "I removed `override` from GuardedModel.clientDescriptor ... exit 1 ... rag-query-audit-v1".
- **Problem:**
  - `LanguageModel.clientDescriptor` is a concrete member (`LanguageModel.scala` diff: `def clientDescriptor: Option[ClientDescriptor] = None`). In Scala 3, removing only `override` is a compile error, not the quoted assertion failure.
  - The output quoted implies the forwarding member was deleted.
  - No log was saved.
- **Fix:** state the exact mutation (delete the member) and save its failing output under `part-b/verification/`. The R6-07 precedent applies if the human accepts it.

**P13B-R7-06 INFO (secret rotation). Owner: the human (rotation procedure); optionally service-engineer and storage-engineer.**
- **Where:** `Auth.scala:203-236`. Only `AWSCURRENT` is read, every 300 s.
- **Problem:** after a rotation, the new token gets 401 and the old one keeps working, each for up to 300 s.
- **Fix:** document the procedure (rotate, wait 5 minutes, then switch clients), or accept `AWSPREVIOUS` for a bounded window.

**P13B-R7-07 NIT. Owner: service-engineer.**
- **Where:** `LanguageModelAdjudicator.scala:26-31` and `:54-57`.
- **Problem:**
  - `AdjudicationProvenance.config(base, model, prompt)` and `new LanguageModelAdjudicator(model, prompt)` each take `prompt` on its own, so a caller can name one prompt and send another.
  - `modelVersion` is the model ID only. The client descriptor (effort, structured outputs, API version) is outside the ER cache key. That does not matter today, because the cache lives only for one run.
- **Fix:** derive the config from the adapter, for example `adapter.config(base)`. If a durable cache is added, include a digest of the descriptor in `modelVersion`.

**P13B-R7-08 NIT. Owner: service-engineer.**
- **Startup failure leaves a thread running:** if `ServiceComposition.build` throws after the `Authenticator` is built (`ServiceComposition.scala` around `:401`), the refresher thread is never stopped. Every 5 s it calls a closed `SecretReader`. It is a daemon thread, and `Main` exits on a startup failure.
- **Local-mode error precedence moved:** in `Main.scala` (diff, `Startup.compose`), the local token-source check now runs after the bind and probe-port parsing. A local start that fails both now reports the bind error first.
- **Loopback check is narrow:** `DeployedComposition.scala:55-58` treats only `localhost` and `127.0.0.1` as local. `[::1]`, `127.0.0.2` and `0.0.0.0` pass. This is defense in depth only.

**P13B-R7-09 INFO.**
- **ER job blocked on entity-resolution-engineer:** the firewall API in the B6 BLOCKED-ON OWNER, items (a) to (d). Condition 3 holds through the refusal at `BatchMain.scala:538-554`. Its test (`BatchMainSpec:300-309`) shows no port is built.
- **Main-Class is now in `build.sbt`:** the working tree has `Compile / mainClass` and `assembly / mainClass`, written after the B6 check. That is build-engineer's change, outside this review; it needs an assembly manifest check.
- **Embedding one-off task:** it cannot receive from the queue, so it exits 5 if it is ever started. This is already a gate item.

## Report contract

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 7. A read-only review of P13B-B6 (service-engineer), uncommitted: the SecretsManagerTokenSource, the deployed composition and its refusals, BatchMain, the ER adjudicator adapter and its fail-closed firewall, the sync-to-202 hand-off, the dashboard events, and GuardedModel forwarding the descriptor. Earlier findings R4-02, R5-02, R5-05, R5-07, R5-12, R6-03 and R6-05.

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN (exit status):
- `ls` of phase-13b, work-orders, agent-reports, part-b and verification: 0
- `git -C /Users/ktran/Downloads/cs441/ScholarChain status --short`: BLOCKED (see RISKS)
- `git status --short`: 0
- `grep -n -i "round 6\|R6-03\|R6-05\|B6" <run-status.md>`: BLOCKED; read with Read instead
- `grep -n -A 12 "R5-02 \|..." <round-05 review>`: BLOCKED; read with Read instead
- `ls -la` of the services main subfolders and the services test folder: 0
- `git diff -- Main.scala`: 0
- `git diff -- ServiceComposition.scala`: 0
- `git diff -- QueryService.scala ServiceSettings.scala`: 0
- `grep -n -i -e asyncDeadlineMs ... ServiceSettings.scala`: BLOCKED
- `git show HEAD:ServiceSettings.scala | grep ...`: 0
- `git grep -n -i -e SYNCHRONOUS_DEADLINE ...`: BLOCKED
- `git diff -- runtime/main.tf | grep ...` (2 calls): 0
- `git show HEAD:runtime/main.tf | grep ...`: 0
- `git show HEAD:envs/course/variables.tf | grep -A 12 ...`: 0
- `git diff -- Resilience.scala AuthSpec.scala`: 0
- `git log -S "extends LanguageModel" --oneline --name-only`: 0
- `git show HEAD:Adjudication.scala | grep ...`: 0
- `git show HEAD:Adjudication.scala | head -215 | tail -30`: 0
- `ls` of the storage-api, memory and observability folders: 0
- `git show HEAD:VectorIndex.scala | grep ...`: 0
- `grep ... observability/main.tf`: BLOCKED; read with Read instead
- `git diff -- LanguageModel.scala | grep -B 3 -A 12 ...`: 0
- `git diff -- modules/services/src/main | grep -e api.memory -e awssdk -e InMemory`: 0, no output
- `git log -S "storage.api.memory" --oneline --name-only`: 0, no output
- `git log -S "awssdk" --oneline --name-only -- modules/services`: 0, no output
- `git status --short --untracked-files=all -- modules/services`: 0
- `ls -lT` of the contract goldens, the marker and the B6 log: 0
- `ls -lTt` of the services main folders: 0
- `ls -l <B6 log>`: 0
- `git show HEAD:scripts/smoke-test.sh | grep ...`: 0
- `git show HEAD:QueryService.scala | grep -n -A 40 "private def replay("`: 0
- `git show HEAD:QueryService.scala | grep -n -A 22 "def resultOf"`: 0
- `git show HEAD:QueryService.scala | grep ...` (deadline margin): 0
- `git show HEAD:QueryService.scala | sed -n 100,130p`: BLOCKED (pipe to sed); read with Read instead
- `git show HEAD:Resilience.scala | grep ...`: 0
- `git diff --no-color -- LanguageModel.scala | grep -i interrupt`: 0, no output
- `git diff -- CollaborationWorkflow.scala | grep ...`: 0
- `ls -lT` of the rag CollaborationWorkflow.scala and LanguageModel.scala: 0
- `git show HEAD:Main.scala | grep ...`: 0
- `git log -S ".store." -- modules/services/src/main`: 0, no output
- `git log -S "store.maintain" -- modules/services/src/main`: 0
- `git diff -- build.sbt | grep -i -e mainClass -e Main-Class`: 0
- `ls -la docker/batch docker/services`: 0
- `ls -lT build.sbt` and both Dockerfiles: 0
- `.claude/hooks/validate-agent-files.sh --all`: 0
- `git status --short -- CLAUDE.md docs/agents.md .claude .mcp.json`: 0, no output
- Read was used for:
  - the R7 and B6 work orders, the B6 report, part-b `run-status.md`, the round 5 and round 6 reviews, and the professor record;
  - services main: `DeployedComposition`, `BatchMain`, `LanguageModelAdjudicator`, `Events`, `Auth`, `ServiceComposition` (`:70-304`), `QueryService` (`:100-134`, `:200-549`, `:760-804`), `ServiceSettings` (`:265-304`);
  - services tests: `DeployedCompositionSpec`, `BatchMainSpec`, `ErAdjudicatorSpec`, `SecretsManagerTokenSourceSpec`, `DashboardEventsSpec`, `DeployedStubs` (`:1-120`);
  - other code: storage-api `SecretReader`; rag `ModelClients`, `Http`, `AnthropicLanguageModel` (`:150-249`); `observability/main.tf`; `docker/batch/Dockerfile`;
  - the B6 check log (head and `:2930-2982`).

TEST RESULTS: not run. sbt is outside my allowlist, and the work order forbids it while build-engineer's sbt runs. What the saved log `docs/agent-runs/phase-13b/part-b/verification/p13b-b6-sbt-check.txt` shows:
- Started 6:39:42 AM. The last services source edit was 06:39:36.
- Module totals 69/977/393/786 (1 skipped)/321/180/299/101/1284, all Failed 0. Services is 180 of 180.
- `[success] Total time: 1392 s`, completed 7:03:01 AM. VersionLedgerSpec 119 of 119.
- "Recorded passing gate", `[exited with code 0]`.

VALIDATION RESULTS:
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents).
- No constitutional file is changed.
- B6 edits are inside `modules/services/**`, all dated 06:19-06:39 (the `sed -i` was inside its own territory; this is Bash residual 1A).
- The golden files are unchanged since 01:26 and 01:55 (B3-FOLLOW-01).
- No services main file references `storage.api.memory` or `software.amazon.awssdk`.
- No main code calls `ServiceRuntime.store`; `Main` uses only `rt.stop()`.

ASSUMPTIONS:
1. The services task gets the Terraform default `SCHOLARCHAIN_OPERATIONS_SYNCHRONOUS_DEADLINE_MS` of 15000. That gives the 60 s figure in R7-01.
2. Haiku cannot produce a 16000-token synthesis in about 54 s. This is a judgement from typical output speeds; I did not measure it.
3. Under `Access.Deployed`, the JDK HTTP client stops on interrupt as `Http.scala:70-71` and the retry `sleep` suggest. An abandoned request may still be billed (R5-04).
4. The four untracked services main files are all of B6's new main code, per `git status --untracked-files=all`.

RISKS:
- Guard blocks, quoted verbatim. I did not rephrase any of them to get around the block; I used Read or a `git show | grep` pipe instead.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short"
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." This hit the two greps with `\|`.
  - "What: command not on the code-reviewer read-only allowlist: grep -n -i -e "asyncDeadlineMs" ..." (and the same for `git grep` and the observability grep)
  - "What: piped command not allowed for code-reviewer: sed -n 100,130p Why: Pipes are limited to read-only filters."
- The Grep and Glob tools were not available. Claims about untracked files rest on reading every new services main file in full.
- No Bash command I ran contained "secret", "credentials" or ".key".
- Residual risks:
  - live queries time out under the approved token budget (R7-01);
  - the smoke test fails on 202 (R7-02);
  - wrong-provider vectors in a misconfigured batch task (R7-03);
  - rag still silently falls back to a v1 audit for any wrapper other than GuardedModel (R6-03, rag part).

MANUAL ACTION REQUIRED:
- At the Part B gate the human decides the deployed job budget (R7-01), knowing that the 120 s request timeout is capped by the job deadline (60 s at the default).
- The human accepts the 202 hand-off contract (R6-05) with its replay behaviour (R7-02).
- The human decides whether the R7-05 fail-before evidence is acceptable, and the rotation procedure (R7-06).

BLOCKED-ON OWNER:
- service-engineer: R7-01 (deployed async deadline or report text, after the human decides), the R7-02 test, R7-03, R7-04, R7-05 (evidence), R7-07, R7-08.
- infra-engineer: R7-02 (smoke test); the vector widget sources (R5-07 remainder); R6-02 (comments still say v1).
- domain-engineer: R7-01, only if option B (a config field) is chosen.
- rag-engineer: the R6-03 workflow fallback.
- test-engineer (B8): the mechanical tests for R4-02, R1-02 and the R5-02 cross-module test.
- entity-resolution-engineer: the firewall API (B6 report items (a) to (d)).
- documentation-engineer: the 202 contract for synchronous queries in deployed mode.

BLOCKED-ON EVIDENCE: a fresh `sbt check` of the final combined tree (R2-03); `build.sbt` and `docker/services/Dockerfile` changed after the B6 check. The saved output of the R6-03 fail-before (R7-05).

NEXT GATE: the orchestrator routes R7-01 (human decision first), R7-02, R7-03 and R7-04, then B8 and the final check of record. After that comes the Part B human gate: the IAM review, R5-01 together with R7-01, R5-03, the hand-off contract, the plan and cost review, the vulnerability sign-off and the fresh `sbt check`.
