STATUS: DONE

OWNER: rag-engineer

WORK ORDER: P13B-B5-REPAIR-01 (review round 5, findings R5-03, -04, -05, -06, -08, -09, -10, -11), plus the coordinator's addition that the models page record the deployed token cap and timeout (16000 and 120000) as pending the gate. Territory modules/rag/** and prompts/**; $0; no external call.

All eight items are done and `sbt -batch check` passed (exit code 0). The local audit and run ID are unchanged, and services still passes 145 of 145. I did not show fail-before runs on the old code (see RISKS).

## Per finding

- R5-03 (item 1): FIXED (option for the human gate).
  - What a live client records: `LanguageModel` has a new `clientDescriptor: Option[ClientDescriptor] = None`. The Anthropic and Bedrock clients report one under `rag-client-descriptor/1`. Its fields are provider, apiVersion, effort, structuredOutputs, turnsRule (`model-turns/1`), repairHintVersion (`repair-hint-v1`, new constant `ModelTurns.RepairHintVersion`), baseUrlRule (`base-url-join/1`, only when a base URL is joined), and embeddingProvider/embeddingModel when the embedding provider is not local.
  - New audit format: a query answered by a live client is written as `rag-query-audit-v2`, which is v1 plus a required `client` object (new file prompts/schemas/rag-query-audit-v2.schema.json). Its `schemaVersions` lists v2 instead of v1.
  - Local model: there is no descriptor, so the audit stays v1. The `client` key is left out of the JSON, so the bytes are the same as before; tests check this and `QueryAudit.read` refuses a mismatched schema version and client.
  - Run ID: my choice is YES, the descriptor enters the run ID for live providers. The answer's provenance carries only the run ID, so without it two answers made with effort low and high would have the same provenance, which breaks CLAUDE.md rule 3. Local run IDs do not change.
  - A descriptor that breaks the token rule, or a client that throws, is recorded as a fixed `invalid` descriptor.
  - rag-workflow/11 is not bumped, because the local path did not change.
- R5-04 (item 2): FIXED.
  - `ModelError.Transient(detail, reattempt: Boolean = true)`: StructuredCall stops at once with MODEL_TRANSIENT when `reattempt` is false.
  - When Anthropic's retries end on a retry-after it did not wait out, it sets `reattempt = false`, so a 429 with retry-after 60 now makes 1 request, not 3.
  - TIMEOUT is retried at most once (`MaxTimeoutRetries = 1`), and a chain that had a timeout is not re-attempted.
  - Rule version model-retry/2. Worst case documented and tested: 9 requests per structured call (3 attempts x 3), of which at most 4 timed out.
- R5-05 (item 3): FIXED. The models page and the ModelCallLog scaladoc state that the $25 ledger is the sum of `estimatedCostUsd` over the call-log records (one per HTTP request), never the query audit.
- R5-06 (item 4): FIXED.
  - model-price-table/2 adds voyage-4-lite at $0.02 per million tokens, with the source and dates from the work order. The 200 million free tokens are a note only; estimates stay at list price, so the ledger is an upper bound.
  - Claude Haiku 5.5 cache creation is now counted at 2x the input rate (the 1-hour cache-write multiplier, as an upper bound), with its source stated.
  - Bedrock stays unpriced (null), and the reason is stated.
  - The model-call-log-v1 schema fixed the price table to model-price-table/1. Rather than edit a pinned file, I added model-call-log-v2 and froze v1, which was never written outside tests.
- R5-08 (item 5): FIXED. When a batch is refused as InvalidInput, the worker embeds each text alone. Only the refused message stays on the queue (new counter `embedRefused`) and its healthy batchmates are written and deleted. rag-embedding-worker/2.
- R5-09 (item 6): FIXED.
  - Documented in the worker and on the models page: look-up-then-write is not atomic (S3 Vectors has no conditional put), and the course runs ONE worker task at concurrency 1.
  - `stoppedBy` is now atomic and keeps the most severe stop reason across loops.
- R5-10 (item 7): FIXED. `ClientAccess.Stub(identity: StubIdentity = StubIdentity.Default)` takes rag's own StubIdentity, matching storage's shape: private constructor, `^AKIDSTUB[A-Z0-9]{12}$`, `Default`, and signing text derived from the key ID. ModelClients builds the StaticCredentialsProvider itself in a private method. A reflection test finds no AWS SDK type in the public API of ModelClients, ClientAccess, StubIdentity or ModelClientOptions. A stub test checks that Bedrock signs with the given key ID.
- R5-11 (item 8): FIXED. The `create` methods of AnthropicLanguageModel, VoyageEmbedder and BedrockLanguageModel are `private[clients]`, and `BedrockLanguageModel.converseRequest` too. The two specs outside the package (AdjudicationRequestsSpec, EmbeddingWorkerSpec) now build their clients through `ModelClients.build(..., ClientAccess.Stub(), ...)`.
- Coordinator addition: DONE. models-v2.md has a table of the deployed values on the services and entity-resolution tasks only (16000 and 120000, PENDING the Part B gate), and says the defaults stay 1024 and 30000. It states that the request-count bounds hold at the deployed values, and gives the cost bound as a calculation: at most $0.010 per request for a 20K-token prompt, so at most $0.090 per structured call. Defaults unchanged; a test asserts them.

## Final signatures for service-engineer

```scala
enum ClientAccess { case Deployed; case Stub(identity: StubIdentity = StubIdentity.Default) }
final class StubIdentity private (val keyId: String)
object StubIdentity { val KeyIdPattern: String; val Default: StubIdentity; def of(keyId: String): Either[String, StubIdentity] }
ModelClients.build(config: ScholarChainConfig, secrets: SecretReader, access: ClientAccess, sink: ModelCallSink, options: ModelClientOptions = ModelClientOptions()): Either[String, ModelClients]
ModelClients.deployed(config, secrets, sink, options = ModelClientOptions()): Either[String, ModelClients]
ModelClients#clientDescriptor: Option[ClientDescriptor]
ModelClientOptions(effort = "low", structuredOutputs = false, prices = PriceTable.entries, sleep)
LanguageModel.clientDescriptor: Option[ClientDescriptor] = None
ModelError.Transient(detail: String, reattempt: Boolean = true)
QueryAudit(..., answerHash, client: Option[ClientDescriptor] = None)
EmbeddingWorkerReport(..., embedFailed, embedRefused, writeFailed, ...)
```

EmbeddingWorkerReport gained the positional field `embedRefused`. B6 tests can call `ClientAccess.Stub()` with no SDK import.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/modules/rag/src/main/scala/org/scholarchain/rag/clients/StubIdentity.scala
- /Users/ktran/Downloads/cs441/ScholarChain/modules/rag/src/test/scala/org/scholarchain/rag/runtime/P13BRepair01ClientDescriptorSpec.scala
- /Users/ktran/Downloads/cs441/ScholarChain/prompts/models/models-v2.md
- /Users/ktran/Downloads/cs441/ScholarChain/prompts/schemas/rag-query-audit-v2.schema.json
- /Users/ktran/Downloads/cs441/ScholarChain/prompts/schemas/model-call-log-v2.schema.json

FILES MODIFIED (all under /Users/ktran/Downloads/cs441/ScholarChain/modules/rag/src/):
- main/scala/org/scholarchain/rag/llm/LanguageModel.scala
- main/scala/org/scholarchain/rag/clients/ModelClients.scala
- main/scala/org/scholarchain/rag/clients/AnthropicLanguageModel.scala
- main/scala/org/scholarchain/rag/clients/BedrockLanguageModel.scala
- main/scala/org/scholarchain/rag/clients/VoyageEmbedder.scala
- main/scala/org/scholarchain/rag/clients/Http.scala
- main/scala/org/scholarchain/rag/clients/ModelTurns.scala
- main/scala/org/scholarchain/rag/clients/ModelCallLog.scala
- main/scala/org/scholarchain/rag/runtime/QueryAudit.scala
- main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala
- main/scala/org/scholarchain/rag/runtime/RagSettings.scala
- main/scala/org/scholarchain/rag/worker/EmbeddingWorker.scala
- test/scala/org/scholarchain/rag/PromptFilesSpec.scala
- test/scala/org/scholarchain/rag/clients/ModelClientsSpec.scala
- test/scala/org/scholarchain/rag/clients/AnthropicLanguageModelSpec.scala
- test/scala/org/scholarchain/rag/clients/VoyageEmbedderSpec.scala
- test/scala/org/scholarchain/rag/llm/LanguageModelSpec.scala
- test/scala/org/scholarchain/rag/llm/AdjudicationRequestsSpec.scala
- test/scala/org/scholarchain/rag/worker/EmbeddingWorkerSpec.scala

models-v1.md, model-call-log-v1.schema.json and rag-query-audit-v1.schema.json are unchanged and sha-pinned.

COMMANDS RUN:
- Reads: `git status --porcelain -- modules/rag prompts`, find, grep, cp of the v1 schemas to the v2 files, one `sed -i ''` rename inside ModelCallLog.scala, python3 -I edits of two test files, `shasum -a 256` of six prompt/schema files, tail/ls/date on the background output: all exit 0. One grep with `--include=*.scala` failed with a zsh "no matches found" (exit 1, nothing ran); I reran it without the flag. One grep was BLOCKED (see RISKS).
- `sbt -batch rag/test` (first run): exit 1, one wrong expectation in my own test (1M cache-creation tokens fall in the over-100K price tier). Fixed the test.
- `sbt -batch "rag/testOnly <PromptFilesSpec, clients.*, llm.*, worker.*, P13BRepair01ClientDescriptorSpec>"`: exit 0.
- `sbt -batch rag/scalafmtAll rag/test`: exit 0.
- `sbt -batch services/test`: exit 0.
- `sbt -batch check`: exit 0. The harness moved it to the background after 180 s (task bvms3ekbv); I started no other sbt while it ran.

TEST RESULTS:
- rag/testOnly (targeted): "Passed: Total 89, Failed 0, Errors 0, Passed 89".
- rag/test: "Passed: Total 393, Failed 0, Errors 0, Passed 393" (was 376).
- services/test: "Passed: Total 145, Failed 0, Errors 0, Passed 145". No services file or golden was edited, so the goldens are unchanged.
- sbt -batch check:
  - "httpClientFence: passed".
  - Module totals, all "Failed 0, Errors 0": 977 / 69 / 299 / 786 (785 passed, 1 skipped) / 145 / 101 / 393 / 321 / 1284.
  - "[success] Total time: 1385 s (0:23:05.0), completed Nov 18, 2026, 6:07:17 AM".
  - VersionLedgerSpec "Passed: Total 119, Failed 0".
  - "[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run" (written by the gate, not by me); exit code 0.

VALIDATION RESULTS:
- scalafmtCheck passed inside sbt check.
- The sha256 pins in PromptFilesSpec were updated for the three new files. The v1 files are pinned as history (models-v1 2197f828..., model-call-log-v1 34466451...).
- The schema-set test covers rag-query-audit-v2 and model-call-log-v2. v2 is shown to be exactly v1 plus `client`.
- The models page holds no credential-like string.
- rag still depends on core and storageApi only; nothing imports storage.

Retrieval and groundedness numbers: none reported, because this change does not alter retrieval or synthesis on the local path. Local answers, audits and run IDs are byte-identical, and the retrieval and groundedness specs in rag/test (393) and adversarial (1284) all pass. No improvement is claimed.

ASSUMPTIONS:
1. The descriptor is written only when llmProvider != local, as the order says. With a local LLM and Voyage embeddings there is no descriptor; that choice is covered by the configuration digest.
2. "TIMEOUT retried at most once" is applied per call and through the `reattempt` mark across StructuredCall. It applies to Anthropic Messages only, not Bedrock, as the order names Messages.
3. A retry-after left unwaited when retries run out (not only one above the bound) also marks reattempt = false, so the server's wait is respected across layers.
4. model-call-log-v2 replaces v1 instead of editing the pinned v1 schema. The ledger statement names v2 and says v1 had the same fields.
5. The 2x cache-write multiplier and the Voyage price are as quoted in the work order. I did not fetch either source.

RISKS:
- Guard block, quoted exactly. It hit `grep -n "Passed: Total\|..." /Users/ktran/.claude/projects/.../tool-results/bmvvo8hx5.txt` (the saved rag/test output, under ~/.claude/): "BLOCKED by .claude/hooks/guard-dangerous.sh What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need." I did not rephrase the command; I read the file with the Read tool instead.
- Fail-before is not shown by a run on the old code. The new tests use new API symbols (reattempt, clientDescriptor, StubIdentity, embedRefused, QueryAuditSchemaV2), so they cannot compile against it. The behaviour claims (1 request instead of 3, 2 timed-out requests instead of up to 9, 3 written instead of 0) rest on reading the old code.
- The local-audit byte identity depends on a custom QueryAudit writer that drops a trailing `,"client":null`. It is proven by the unchanged services goldens and by a test that the generic codec gives the same bytes.
- ModelError.Transient gained a parameter. Tests outside rag that construct it with one argument still compile and pass, but a future pattern match `Transient(x)` would need updating.
- The worst-case retry count is still 9 requests per structured call for 503s with no retry-after. Only retry-after and timeout chains are cut short.

MANUAL ACTION REQUIRED: The human decides at the Part B gate whether to accept the R5-03 option (descriptor in the audit and in the run ID for live providers) and the deployed 16000 / 120000 values recorded on models-v2 (R5-01).

BLOCKED-ON OWNER: none for this work order. Routed follow-ups, for the orchestrator:
- service-engineer (B6): use ClientAccess.Stub() or StubIdentity.of, read ModelClients#clientDescriptor, and keep the embedding worker at one task, concurrency 1 (R5-09). The ledger sums model-call-log-v2 estimatedCostUsd.
- test-engineer: the R5-11 source-boundary test (no test source passes the public base URLs).

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer re-review of R5-03, -04, -05, -06, -08, -09, -10 and -11, then the Part B human gate. My primary gate is retrieval and groundedness evaluation, and I do not pass it myself.
