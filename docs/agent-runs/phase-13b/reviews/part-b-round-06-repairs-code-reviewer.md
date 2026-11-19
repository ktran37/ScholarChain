## Verdict: APPROVE WITH CONDITIONS

None of the three changes needs to be redone. Of the 16 findings in scope, 12 are CLOSED outright. Four are CLOSED for the owner reviewed here but keep a part open for another owner or the human: R4-05 (docs/storage.md), R5-01 (the human decides), R5-07 (B6 events) and R5-11 (the B8 test). I raise eight new findings: four LOW, one NIT and three INFO.

**Conditions:**
- **Human decisions at the Part B gate:**
  - R5-01: accept or revert the 16000-token / 120 s budget.
  - R5-03: accept the descriptor-in-run-ID option.
  - Review the IAM widening in R4-01 (loader `GetIndex`).
- **Before live embedding:** P13B-R6-01. The worker can scale to 2 tasks, which breaks the "one worker task" contract that R5-09 relies on.
- **Before the gate:** P13B-R6-02. The infra README cost rows have gone stale; the human reads them for the cost review.
- **Before the B6 review:** P13B-R6-03. A wrapper around the language model silently drops the client descriptor.
- **Still outstanding:** a fresh `sbt check` of the final combined tree after B6 (R2-03).

## Listed findings

**B4-REPAIR-01 (storage-engineer)**
- **R4-03 CLOSED.**
  - `modules/storage/src/main/scala/org/scholarchain/storage/aws/StubIdentity.scala` has a private constructor and accepts only `^AKIDSTUB[A-Z0-9]{12}$`. Its error message does not echo the input, and the signing text is `private[aws]`.
  - `LiveClients.scala:50-53,217-223`: `AwsAccess.Stub(identity)` builds the `StaticCredentialsProvider` itself. Stub mode can no longer be handed `DefaultCredentialsProvider`.
  - `LiveClientsFactorySpec.scala:96-134`: a reflection test finds no SDK type on the public methods, constructors or fields of 8 classes. `:157-188` checks that the requests sign with the given key ID.
  - The R1-02 scope part stays with test-engineer (B8).
- **R4-04 CLOSED.**
  - `RunLoader.scala:1339-1365`: `noteHeld` runs first for each set (`:1536`). It notes the held ID in every open NOT_ACCEPTED attempt of the same kind and set hash. It is idempotent through `noteIn` (`:1306-1323`), renews the leases first, and fails the set on a ledger error.
  - The scan's known set is every attempt's `ownLoadIds` (`ownLoadIds = loadIds ++ acceptedAfter`). So once one attempt notes an ID, no other attempt can take it as a late load, even after a partial multi-attempt write.
  - `DirectAcceptKnownSpec.scala:103-174` injects a fault on the note write over three passes; `:176-206` tests idempotence.
- **R4-06 CLOSED.**
  - `KeyValueStore.scala`: `canonicalNumber` trims zeroes and writes plain notation. Text outside DynamoDB's 38 digits or its exponent range passes unchanged, so the service refuses it as before.
  - `DynamoKeyValueStore.scala:53` canonicalises every N sent, keys included. `:132-136` compares IfAbsentOrEqual in canonical form; `:154` checks IfVersion on the canonical item.
  - `ConditionalPut` compares `stored.canonical == item.canonical`.
  - Normalisation of exponent forms and a leading "+" is assumed, not verified against the service (the report says so too).

**B5-REPAIR-01 (rag-engineer)**
- **R5-03 CLOSED (the human decides the option).**
  - `LanguageModel.scala`: `ClientDescriptor` (`rag-client-descriptor/1`) with a token-rule check, plus a fixed `Invalid` descriptor.
  - `CollaborationWorkflow.scala:233-257`: the run digest is `sha256(configDigest + canonical descriptor)` for a live client only.
  - Byte identity of the local audit and run ID: `QueryAudit.scala:102-124` drops `,"client":null}` only when `client` is None and the text ends with that tail. This depends on `client` staying the last field and on compact output. The spec guards both (`P13BRepair01ClientDescriptorSpec.scala:43-63`: no `client` key, generic codec gives the same bytes, same run ID). The services goldens were last changed at 01:55, before this repair, and services still passes 145 of 145.
  - **My view on the run ID: agree.** The answer's provenance carries only the run ID, so without the descriptor rule 3 is not met. No live run IDs exist yet, so changing the derivation for the live path without bumping `rag-workflow/11` breaks nothing. Its weak point is R6-03.
- **R5-04 CLOSED.**
  - `AnthropicLanguageModel.scala:171-187`: a TIMEOUT is retried at most once, and a chain that had a timeout ends with `reattempt = false`.
  - `:231-245`: a `retry-after` the client did not wait out also gives `reattempt = false`.
  - `LanguageModel.scala` (the StructuredCall hunk) stops at once on `reattempt = false`.
  - I traced the stated worst case, 9 requests of which at most 4 timed out (`models-v2.md:79`), and it is correct: malformed 200 answers start fresh chains. The marks apply to Anthropic only (R6-08).
- **R5-05 CLOSED for rag.** `models-v2.md:104-106` and the `ModelCallLog` scaladoc. The B6 ledger part stays with service-engineer.
- **R5-06 CLOSED.**
  - `model-price-table/2` (`ModelCallLog.scala:193-231`): Voyage at $0.02/M with its URL and date, and Haiku cache creation at 2x as an upper bound. Bedrock stays null, with the reason stated.
  - `model-call-log-v2` replaces v1, and v1 is frozen. It is never emitted outside tests, so it is safe to retire.
  - I could not check either price source; the human confirms them.
- **R5-08 CLOSED.** `EmbeddingWorker.scala:391-416`: on `InvalidInput` with more than one text, each text is embedded alone. Only the refused one stays on the queue (`embedRefused`); the rest are written and deleted. A bad batch costs at most 11 requests, and 400s are normally not billed.
- **R5-09 CLOSED for rag** (documented at `:159-166` and `models-v2.md:124`; `stoppedBy` is now atomic at `:198-206`). The infrastructure does not yet honour the contract: see R6-01.
- **R5-10 CLOSED.** `clients/StubIdentity.scala` mirrors storage's type, and `ModelClients.scala:174-178,282-285` builds the provider itself. I relied on the report for the rag reflection test; the rag suite passed 393 of 393.
- **R5-11 CLOSED for rag.** `create` is `private[clients]` in Anthropic (`:305`), Voyage (`:238`) and Bedrock (`:312`), and so is `converseRequest` (`:103`). The source-boundary test stays with test-engineer (B8).
- **Fail-before was shown by code reading only:** accepted, see R6-07.

**B7-FOLLOW-01 (infra-engineer)**
- **R4-01 CLOSED (the human reviews the IAM change).**
  - `runtime/main.tf`: `LoadVectors` adds `s3vectors:GetIndex` on `local.index_arns` only. The embedding task's and the worker's `WriteVectors` are unchanged.
  - The `loader_get_index` run asserts that no other runtime role has GetIndex. Mutants TX9 and TX10 are killed.
- **R4-05 CLOSED for infra-engineer** (the `scripts/README.md` rollback bullet). **OPEN for documentation-engineer:** `docs/storage.md` is unchanged and has no mention of `storage-loader/10` or `acceptedAfter`.
- **R4-07 CLOSED.** `identity/main.tf:107-109`.
- **R5-01 CLOSED for the implementation; OPEN as the human's gate decision.**
  - `task_model_limits` covers `runtime` and `entity-resolution` only and is merged into `task_model_env`, not `common_env`. The worker gets `task_model_env["embedding"]`, which has no limits.
  - The `task_model_limits_win_over_common_env` run and mutants TX11-TX14 confirm this.
  - The core bounds (64000 tokens, 600000 ms) admit the values.
  - **My view:** the values are coherent for synthesis. They do not cover the planner and adjudication budgets (R6-04), or the edge timeouts (R6-05).
- **R5-07 CLOSED for infra-engineer.**
  - The query `SOURCE 'g1' | ... | filter event = 'model_call' | stats ... by provider, modelId, outcome` fits the multi-SOURCE dashboard form and Logs Insights syntax by my reading. It was not run live, so check it once in the console after apply.
  - It covers all 5 model-calling log groups: 4 from `module.runtime.log_group_names` plus the worker's `log_group_name` (envs/course `main.tf`). Mutants TX15-TX18 are killed.
  - The B6 part (writing top-level JSON `model_call` lines to the task logs) stays with service-engineer.
- **Expected plan changes:** I agree by code reading.
  - Loader role policy: update in place.
  - Services task definition: replaced, so the services service updates in place.
  - Entity-resolution task definition: replaced, so the state machine updates in place.
  - Dashboard: update in place.
  - No change to the loader, embedding or worker task definitions, and no stateful resource is touched.
- **Evidence:** the logs are newer than the last source edit (`mutants.sh` at 05:30:05; `run-all.out` at 05:33:12 and `mutants.out` at 05:33:53 both include the 87-run suite). I could not recompute the sha256 values (not on my allowlist).

## New findings

- **P13B-R6-01 LOW (condition before live embedding). Owner: the human decides; then infra-engineer.**
  - **Where:** `infra/terraform/envs/course/variables.tf`, variable `max_workers` (default 2, HEAD `:154-157`); `modules/embedding-worker/main.tf:377,457` (HEAD) scales 1 → `max_workers` at a backlog of 100.
  - **Problem:** R5-09 rests on "ONE worker task at concurrency 1" (`EmbeddingWorker.scala:163-164`, `models-v2.md:124`). With the default, two worker tasks run on one queue during a large load. Two jobs for the same key with different texts can then both see "not stored", and the later write wins.
  - **Fix:** default `max_workers = 1` (the validation already allows it), or the human records the acceptance.
- **P13B-R6-02 LOW (condition before the gate). Owner: infra-engineer.** Facts went stale because the infra and rag changes ran in parallel:
  - `infra/terraform/README.md`, "LLM usage" row: says "`model-call-log-v1`" (it is now v2), and "Voyage calls log `estimatedCostUsd: null` … the cost column covers Anthropic only". That is now false, because `model-price-table/2` prices voyage-4-lite.
  - `infra/terraform/README.md`, "Model output budget" row: says "recorded in `models-v1` by rag-engineer" and cites `models-v1.md` as the price source. It is `models-v2.md`.
  - `modules/observability/main.tf`: the header comment (~`:24-25`), the `model_call_log_groups` comment (~`:56-57`) and the widget comment all say `model-call-log-v1`.
  - **Fix:** correct the text. The infra report's routed item "rag-engineer: record in models-v1" is already done in models-v2.
- **P13B-R6-03 LOW (condition before the B6 review). Owner: rag-engineer; service-engineer adds a B6 test.**
  - **Where:** `LanguageModel.scala`, trait default `def clientDescriptor = None`; `CollaborationWorkflow.scala:233-243`.
  - **Problem:** any wrapper of `LanguageModel` that does not forward `clientDescriptor` (for example a B6 limiter for `maxConcurrentLlmCalls`) turns a live query back into a `rag-query-audit-v1` record with the local-style run ID, and nothing fails.
  - **Fix:** when `model.modelId` is not `LocalLanguageModel.ModelId` and there is no descriptor, record `ClientDescriptor.Invalid` (or refuse). Add a B6 test that the composed model's audit is v2.
- **P13B-R6-04 LOW (verify before live use in Phase 14). Owner: rag-engineer; the human decides.**
  - **Where:** `max_tokens` = min(request budget, config cap). The planner budget is 1000 and the adjudication budget 2048 (`models-v2.md:29`; `AdjudicationRequests.scala:40`), and thinking counts against `max_tokens`.
  - **Problem:** the deployed 16000 cap lifts synthesis only. On the entity-resolution task it changes the timeout but not adjudication's `max_tokens`, so the adjudication risk raised in R5-01 is not addressed. A planner call at 1000 tokens with adaptive thinking may hit `TRUNCATED`. This is by code reading and not verified live.
  - **Fix:** check both in the Phase 14 smoke test, or raise the planner and adjudication budgets as a versioned change.
- **P13B-R6-05 INFO, for service-engineer (B6) and the human.**
  - CloudFront `origin_read_timeout = 30` (`runtime/main.tf:669`) and ALB `idle_timeout = 60` (`:575`) are far below a 120 s model request.
  - The sync deadline is already bounded below the CloudFront timeout (test `deadline_above_cloudfront_timeout_refused`). So B6 must hand off to the asynchronous QueryJob path, and should bound the total time of a structured call: up to 9 × 120 s, with no total bound in rag (`models-v2.md:91`).
- **P13B-R6-06 NIT. Owner: storage-engineer.**
  - **Where:** `DynamoKeyValueStore.scala:208,251`.
  - **Problem:** the duplicate-key checks in batchGet and batchPut compare raw N keys, so "1" and "1.0" pass the local check. DynamoDB then refuses the batch with a ValidationException, mapped to `Invalid`. This fails closed.
  - **Fix:** compare canonical keys.
- **P13B-R6-07 INFO, process.**
  - B5's fail-before rests on code reading: the new tests use new symbols and cannot compile on the old code.
  - A fail-before using only the pre-repair API was possible for R5-04 (count stub requests on a 429 with `retry-after: 60` through `ModelClients` and `StructuredCall`) and for R5-08 (count written messages).
  - I accept it: round 5 established the old behaviour by reading, and the new tests pin the new behaviour. The human may want this noted in the gate record.
- **P13B-R6-08 INFO.**
  - **Where:** `BedrockLanguageModel.scala:174-178,267-269`.
  - **Problem:** Bedrock has no timeout-retry limit and no `reattempt` marks, so up to 9 timed-out requests are possible per structured call.
  - **Why only INFO:** Bedrock is unused (its quotas are 0). Apply the same rule if Bedrock is ever enabled.

## Report contract

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 6. A read-only re-review of P13B-B4-REPAIR-01 (R4-03, R4-04, R4-06), P13B-B5-REPAIR-01 (R5-03, R5-04, R5-05, R5-06, R5-08, R5-09, R5-10, R5-11) and P13B-B7-FOLLOW-01 (R4-01, R4-05, R4-07, R5-01, R5-07), all uncommitted.

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN (exit status):
- **Working tree and reports:**
  - `git -C … status --short`: BLOCKED
  - `git status --short`: 0
  - `git status --short <DirectAcceptKnownSpec>`: 0
  - `git status --short docs`: 0
  - `git status --short CLAUDE.md docs/agents.md .claude .mcp.json build.sbt project`: 0
- **Storage (B4-REPAIR-01):**
  - `grep -n … LiveClientsFactorySpec.scala`: BLOCKED; I read the file with Read instead.
  - `git diff RunLoader.scala | grep`: 0
  - `git diff LoadModel.scala`: 0
  - `git diff NeptuneSubmit.scala RunLoader.scala | grep ownLoadIds`: 0
  - `git diff KeyValueStore.scala ConditionalPut.scala`: 0
- **Timestamps and check logs:**
  - `ls -la` of the storage aws and rag clients folders: 0
  - `ls -lT` of the storage sources and both check logs: 0
  - `ls -lTt` of the rag and prompts folders: 0
  - `ls -lT` of the services goldens: 0
  - `ls -lT` of the build files and the test marker: 0
  - `tail -40 <B4 log>`: BLOCKED; I read the log with Read instead.
- **Rag (B5-REPAIR-01):**
  - `git diff RagSettings.scala`: 0
  - `git diff CollaborationWorkflow.scala`: 0
  - `git diff LanguageModel.scala`: 0
  - `git diff --stat -- modules/services`: 0
  - `jq … rag-query-audit-v2.schema.json`: BLOCKED; I used Read instead.
- **Infra (B7-FOLLOW-01):**
  - `git diff runtime/main.tf | grep`: 0
  - `git diff runtime/main.tf`: 0
  - `git show HEAD:runtime/main.tf | grep` with escaped quotes: BLOCKED; rerun without the quoted patterns: 0
  - `git show HEAD:ConfigModel.scala | grep` (2 calls): 0
  - `git diff ConfigValidator.scala | grep`: 0
  - `git diff ConfigModel.scala | grep`: 0
  - `git diff observability/main.tf`: 0
  - `git diff envs/course/main.tf | grep`: 0
  - `git show HEAD:embedding-worker/main.tf | grep` (2 calls): 0
  - `git diff embedding-worker/main.tf | grep`: 0, no output
  - `git diff envs/course variables.tf main.tf | grep max_workers`: 0, no output
  - `git show HEAD:envs/course/variables.tf | grep -A 8 max_workers`: 0
  - `git diff runtime/tests/offline.tftest.hcl | grep -A 30`: 0
  - `git show HEAD:embedding-worker/tests/offline.tftest.hcl | grep -A 14`: 0
  - `ls -lT` of the evidence folder: 0
  - `ls -lT` of the infra sources: 0
  - `git diff infra/terraform/README.md | grep`: 0
  - `git diff scripts/README.md | grep`: 0
  - `git show HEAD:docs/storage.md | grep -c`: output "0"
- `.claude/hooks/validate-agent-files.sh --all`: 0
- **Read was used for:**
  - the work order, the round 4 and round 5 reviews, and the three agent reports;
  - storage: StubIdentity, LiveClients, DynamoKeyValueStore, RunLoader `:1240-1389` and `:1500-1569`, LiveClientsFactorySpec, DirectAcceptKnownSpec;
  - rag: StubIdentity, ModelClients, AnthropicLanguageModel, Bedrock `:90-369`, Voyage `:225-274`, Http `:100-190`, ModelCallLog, QueryAudit, EmbeddingWorker `:150-449`, P13BRepair01ClientDescriptorSpec;
  - prompts: models-v2.md, model-call-log-v2 and rag-query-audit-v2 (head);
  - runtime/main.tf `:560-669`, identity/main.tf `:100-113`;
  - the B4 and B5 check logs (head and tail), and the B7 evidence (test-terraform-offline.log, run-all.out, mutants.out).

TEST RESULTS: not run. sbt and terraform are outside my allowlist, and the work order forbids them (service-engineer's sbt is running). What the saved logs show:
- **B4** (`p13b-b4-repair-01-sbt-check.txt`):
  - Started 4:57:46. The last source edit was 04:57:40.
  - Module totals 977/69/786 (1 skipped)/299/321/145/101/376/1284, all Failed 0.
  - `[success] Total time: 1390 s`, completed 5:21:02. VersionLedgerSpec 119/0. "Recorded passing gate", `[exited with code 0]`.
- **B5** (`p13b-b5-repair-01-sbt-check.txt`):
  - Started 5:44:06. The last rag or prompts edit was 05:42:14.
  - Module totals 977/69/299/786 (1 skipped)/145/101/393/321/1284, all Failed 0.
  - `[success] Total time: 1385 s`, completed 6:07:17. VersionLedgerSpec 119/0. "Recorded passing gate" (marker 06:07:18), `[exited with code 0]`.
- **B7-FOLLOW-01:** "PASS: 87 terraform test runs"; "mutants: 20; killed: 20; problems … 0"; "script test files failed: 0" (17 files).

VALIDATION RESULTS:
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents).
- No constitutional file is changed. `build.sbt` and the `project/` files predate these three changes (latest 02:29:55).
- Territories held: storage-engineer in `modules/storage/**` and `modules/storage-api/**`; rag-engineer in `modules/rag/**` and `prompts/**`; infra-engineer in `infra/terraform/**` and `scripts/**`.
- The two Bash-written edits (storage's `sed -i`; rag's `sed -i`, `cp` and `python3 -I`) stayed inside each owner's territory. That is the known Bash residual 1A, not a fence violation.

ASSUMPTIONS:
1. The SHA256SUMS of the B7-FOLLOW-01 evidence are correct (the orchestrator's `shasum -a 256 -c` exited 0; I could not recompute them).
2. The Voyage price ($0.02/M) and the Haiku 5.5 2x cache-write multiplier are as the orchestrator read them. I did not check either source.
3. The rag reflection test for R5-10 and the DynamoStub normalisation are as the reports describe. Their suites passed in the logs of record.
4. Logs Insights accepts the single-quoted string literal and the multi-SOURCE form, by my reading of the syntax. Not executed.
5. The async QueryJob path and `operations.synchronousDeadlineMs` are how B6 serves queries that outlast CloudFront's 30 s timeout.

RISKS:
- Guard blocks, quoted verbatim. None was retried in another form; I used Read, or dropped only the quoted patterns from one grep.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short"
  - "What: command not on the code-reviewer read-only allowlist: grep -n -i -e "reflect" -e "awssdk" -e "StubIdentity" -e "test(" /Users/ktran/Downloads/cs441/ScholarChain/modules/storage/src/test/scala/org/scholarchain/storage/aws/LiveClientsFactorySpec.scala"
  - "What: command not on the code-reviewer read-only allowlist: tail -40 /Users/ktran/Downloads/cs441/ScholarChain/docs/agent-runs/phase-13b/part-b/verification/p13b-b4-repair-01-sbt-check.txt"
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." This hit the `git show HEAD:…runtime/main.tf | grep` with escaped quotes.
  - "What: command not on the code-reviewer read-only allowlist: jq -c ".properties.client, .required[-3:], .properties.schemaVersion, .additionalProperties" /Users/ktran/Downloads/cs441/ScholarChain/prompts/schemas/rag-query-audit-v2.schema.json"
- The Grep and Glob tools were not available, so claims about untracked files rest on reading the files listed above.
- No Bash command I ran contained "secret", "credentials" or ".key".
- Residual risks: R6-01 (non-atomic vector writes with 2 workers), R6-03 (provenance silently falls back to local style), R6-04 (planner or adjudication truncation live).

MANUAL ACTION REQUIRED:
- The human decides R5-01 (16000 / 120000 on the services and entity-resolution tasks) and R5-03 (descriptor in the audit and run ID).
- The human reviews the loader `GetIndex` grant (R4-01) and confirms the Voyage and Haiku price sources (R5-06).
- The human decides R6-01 (`max_workers` 1, or accept) and optionally notes R6-07.
- After apply, the human checks the model-call widget query once in the console (R5-07).

BLOCKED-ON OWNER:
- infra-engineer: R6-01 (after the human decides) and R6-02.
- rag-engineer: R6-03 (descriptor fallback) and R6-04 (planner and adjudication budgets, with the human).
- service-engineer (B6): the R6-03 test, R6-05, the R5-07 event lines and the R5-05 ledger.
- storage-engineer: R6-06 (NIT).
- documentation-engineer: R4-05 (`docs/storage.md`: `storage-loader/10`, `acceptedAfter` and the rollback limit).
- test-engineer (B8): the R4-03 and R5-11 source-boundary tests, and R4-02.

BLOCKED-ON EVIDENCE: a fresh `sbt check` of the final combined tree after B6 (R2-03), and an independent sha256 recomputation of the B7-FOLLOW-01 evidence (on the orchestrator's record only).

NEXT GATE: the orchestrator routes R6-01 to R6-04 and R4-05 (documentation), then sends them with B6 to a round-7 re-review. After that comes the Part B human gate: the IAM review, the R5-01 and R5-03 decisions, the plan and cost review, the vulnerability sign-off and the fresh `sbt check`.
