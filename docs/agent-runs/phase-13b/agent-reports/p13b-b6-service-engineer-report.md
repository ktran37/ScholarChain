STATUS: PARTIAL

The token source, the deployed composition, the batch dispatcher, the dashboard events and both round 6 additions (R6-03, R6-05) are done. The final `sbt -batch check` exited 0. Three things are blocked on other owners: the ER job's held-out firewall, a durable ER cache table, and the services `Main-Class`.

OWNER: service-engineer

WORK ORDER: P13B-B6 items 1-9 plus the orchestrator's round-6 additions R6-03 and R6-05:
- a real SecretsManagerTokenSource over SecretReader;
- the deployed composition over LiveClients and ModelClients, with the deployed-mode refusals;
- the BatchMain dispatcher (loader, embedding, entity-resolution);
- the ER Adjudicator adapter, with R5-02 provenance and the held-out firewall;
- the model-call and vector-call log events;
- the Main-Class question.
$0, no AWS, Anthropic or Voyage call; territory modules/services/** only.

FILES CREATED (all under /Users/ktran/Downloads/cs441/ScholarChain/modules/services/src/):
- main/scala/org/scholarchain/services/deployed/DeployedComposition.scala (Access, DeployedRules, ProcessClients, DeployedComposition)
- main/scala/org/scholarchain/services/batch/BatchMain.scala (BatchMain, BatchExit, BatchArgs, LoaderFamily, EmbeddingFamily, EntityResolutionFamily)
- main/scala/org/scholarchain/services/er/LanguageModelAdjudicator.scala (AdjudicationProvenance, LanguageModelAdjudicator)
- main/scala/org/scholarchain/services/observe/Events.scala (ModelUsageEvents, VectorCallEvent, LoggedVectorIndex)
- test/scala/org/scholarchain/services/: DeployedStubs.scala, DeployedCompositionSpec.scala (7 tests), SecretsManagerTokenSourceSpec.scala (8), BatchMainSpec.scala (11), ErAdjudicatorSpec.scala (6), DashboardEventsSpec.scala (3)

FILES MODIFIED (same root):
- main/scala/org/scholarchain/services/auth/Auth.scala
  - the real SecretsManagerTokenSource;
  - TokenSource gains refreshing, cached and refreshCheckMillis;
  - Authenticator refreshes through a daemon thread and gains close().
- main/scala/org/scholarchain/services/ServiceComposition.scala
  - new LivePorts and RuntimeInputs.live;
  - a live (deployed) branch;
  - ServiceRuntime.store is now a def that throws in a deployed runtime;
  - isLive; stop() also closes the authenticator and the client holders.
- main/scala/org/scholarchain/services/Main.scala
  - the deployed branch goes through DeployedComposition;
  - provider defaults in deployed mode;
  - tokenSource takes an optional SecretReader.
- main/scala/org/scholarchain/services/app/ServiceSettings.scala: new syncHandOff field (default false).
- main/scala/org/scholarchain/services/app/QueryService.scala: the synchronous hand-off path.
- main/scala/org/scholarchain/services/resilience/Resilience.scala: GuardedModel now forwards clientDescriptor (R6-03).
- test/scala/org/scholarchain/services/AuthSpec.scala: the deployed token-source test follows the new signature.

COMMANDS RUN:
- sbt -batch services/compile: exit 0. One warning (non-exhaustive match in BatchMain.parse); fixed afterwards.
- sbt -batch services/Test/compile: exit 0. Only the three existing deprecation warnings in ReviewRound3Spec.
- sbt -batch services/test, three runs:
  - exit 1, "Failed: Total 180, Failed 13". An object-initialisation-order NPE in BatchMain (fixed by moving the shared argument to BatchArgs), plus two test-expectation errors.
  - exit 1, "Failed 1". The test looked for an `evidence` key at the wrong place in the response.
  - exit 0, "Passed: Total 180, Failed 0, Errors 0, Passed 180".
- Fail-before for R6-03. I removed `override` from GuardedModel.clientDescriptor and ran sbt -batch "services/testOnly org.scholarchain.services.DeployedCompositionSpec": exit 1. The audit was "rag-query-audit-v1", expected "rag-query-audit-v2". So the bug was real: the guard dropped the descriptor. Forwarding is restored.
- sbt -batch "show services/Compile/discoveredMainClasses" "show services/assembly/mainClass": exit 0.
  - Discovered: org.scholarchain.services.Main and org.scholarchain.services.batch.BatchMain.
  - assembly/mainClass: None.
- sbt -batch services/scalafmtAll: exit 0 (reformatted 6 main and 7 test files).
- sed -i '' to rename BatchMain.MaxSecondsArg to BatchArgs.MaxSeconds: exit 0.
- sbt -batch check: exit 0. Run once, in the background because it takes about 23 minutes and a foreground call is limited to 10. I waited with `caffeinate -w <pid>` and started no second sbt.
- Read-only: grep, find, ls, wc and pgrep, all exit 0. Two greps failed (exit 1 and 2) on a zsh glob and on a file that does not exist; nothing ran.

TEST RESULTS: sbt -batch check (log /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/b7qcjffed.output):
  [info] httpClientFence: passed
  [info] Passed: Total 69, Failed 0, Errors 0, Passed 69
  [info] Passed: Total 977, Failed 0, Errors 0, Passed 977
  [info] Passed: Total 393, Failed 0, Errors 0, Passed 393
  [info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1
  [info] Passed: Total 321, Failed 0, Errors 0, Passed 321
  [info] Passed: Total 180, Failed 0, Errors 0, Passed 180        (services; was 145)
  [info] Passed: Total 299, Failed 0, Errors 0, Passed 299
  [info] Passed: Total 101, Failed 0, Errors 0, Passed 101
  [info] Passed: Total 1284, Failed 0, Errors 0, Passed 1284
  [success] Total time: 1392 s (0:23:12.0), completed Nov 18, 2026, 7:03:01 AM
  [info] Passed: Total 119, Failed 0, Errors 0, Passed 119
  [info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
  (exit code 0; the gate wrote the marker, not me)
The goldens and ContractExamplesSpec are unchanged (3/3 pass): local mode is unchanged.

VALIDATION RESULTS:
- Token source (item 1). Covered by tests: success, NotFound, AccessDenied, throttled-then-ok (no read before the retry interval), refresh and rotation, a stale fallback bounded by maxStale, an invalid value, a reader that throws or returns null, and a running service that is 503 / not ready until the secret reads, then 200. No log line, message or toString contains the token or the secret ID.
  - Rule services-token-refresh/1: refresh every 300 s; retry 15 s after a failure; a throttled or 5xx read keeps the last good token for at most 900 s; NotFound, AccessDenied or a bad value fail closed at once.
  - Probes and requests never read Secrets Manager; one daemon refresher does (law 12).
- Deployed composition (item 2), end to end on 127.0.0.1 stubs. It goes through the real LiveClients.stubbed (the S3, DynamoDB, S3 Vectors, Neptune and Secrets Manager SDK clients) and ModelClients with ClientAccess.Stub() (Anthropic and Voyage):
  - the stub bridges DynamoDB to the fixture MemoryKeyValueStore and Neptune openCypher to the fixture graph;
  - /readyz is 200 with token-source, workers, storage-clients and model-clients;
  - /v1/query with the token read from Secrets Manager returns 200 with claims and evidence IDs, and the evidence link answers 200;
  - the job and the audit were written through DynamoDB;
  - the audit is rag-query-audit-v2 with client.provider anthropic (R6-03);
  - modelEndpointSecretId read 0 times; the Anthropic and Voyage keys 1 time each;
  - the Anthropic requests carry the key from anthropicApiKeySecretId;
  - Neptune /opencypher and S3 Vectors /QueryVectors were called.
  - The QueryJob and IdempotencyKey tables come from dynamoDb.queryJob and dynamoDb.idempotencyKey, and are required in deployed mode.
- Deployed refusals (items 7 and 9, R2-05 b, R5-12), tested for each case:
  - every awsEndpoints.* field;
  - an Anthropic or Voyage base URL other than the default (http://, a proxy, localhost);
  - an http:// or localhost queue URL;
  - a local LLM or embedding provider;
  - a missing apiTokenSecretId, a missing queryJob table, a missing neptune.endpoint.
  - Every message names the key and never the value.
  - A fully valid deployed environment stops at LiveClients' test-framework guard, which shows no AWS client can be built in tests.
  - When the deployed environment does not set them, the provider switches default to anthropic and voyage.
- R6-05: a synchronous query not answered within operations.synchronousDeadlineMs is handed off and returns 202 with mode async; the job keeps running to its async deadline.
  - Tested with a 300 ms synchronous deadline and a 1.2 s-per-call Anthropic stub: the 202 came back under 1.2 s and the job reached SUCCEEDED.
  - Bound of one structured call: every model call goes through GuardedModel. Each call ends at min(modelTimeoutMs, time left before the job deadline less up to 1/10). In deployed mode modelTimeoutMs = models.requestTimeoutMs + 5 s, so 125 s at 120000.
  - A whole structured call, all attempts and HTTP retries included, therefore ends by the job deadline: asyncDeadlineMs = min(600 s, 4 x synchronousDeadlineMs) after the job started.
  - Local mode keeps the Phase 10 rule (a synchronous job times out at its deadline, 504).
- Dashboard events (item 5, R5-05, R5-07):
  - model_call lines are the rag model-call-log-v2 records, one per provider HTTP request.
  - The test reads the field names from observability/main.tf: inputTokens, outputTokens, estimatedCostUsd, provider, modelId, outcome and event are all present, and no prompt, input or answer field exists.
  - vector_call lines (vector-call-log-v1) carry index (the logical ID; "unknown" otherwise), operation, count, resultCount, latencyMs, outcome, and status (equal to outcome, for the widget's `by event, status`). No vector, key, metadata value or filter is logged.
  - The cost ledger is the sum of estimatedCostUsd over model_call lines, never the audit.
- ER adapter (item 4, R5-02), synthetic pairs only:
  - promptVersion is `rag-er-adjudication-prompt-v1@sha256:<sha256>` and modelVersion is languageModel.modelId;
  - a changed rag prompt text gives a different ER cache key, and a cached verdict is not reused;
  - a response naming another modelId is refused and not cached;
  - model errors and throws fail closed with fixed texts and no provider detail;
  - an identifier conflict is never sent to the model.
  - I did not read the split manifest, any label file or any HELD_OUT pair.
- BatchMain (item 3): usage cases exit 2 (no family, "-Xmx8g", "-cp", an option first, a wrong-case family, unknown, repeated, missing or out-of-range arguments, more than 63 arguments), with nothing built and no value echoed.
  - Other exits tested: configuration 3; deployed refusals before anything is built 3; embedding on in-memory ports 0 (3 written) and 5 (an invalid message); timeout 7; dependency 4; loader with a missing manifest 6 (rule storage-loader/10, the input path kept); entity-resolution 6 before any port is built.
  - Exactly one batch_run summary is the last line, with provenance and counters.
  - The batch test environment holds no API token variable.

Main classes and arguments (for infra-engineer, P13B-B7 check_family_args and run-batch-task.sh):
- HTTP: org.scholarchain.services.Main (java -jar; see BLOCKED-ON OWNER).
- Batch: `-cp services.jar org.scholarchain.services.batch.BatchMain <family> <args...>`. Arguments are `--name value` pairs, each at most once, at most 63 after the family.
- Exit codes: 0 OK, 2 USAGE, 3 CONFIG, 4 DEPENDENCY, 5 INCOMPLETE, 6 REFUSED, 7 TIMEOUT, 8 INTERNAL.

1. loader: `loader --snapshot <S> --run-id <R> [--max-vectors 1..100000, default 10000] [--max-seconds 1..86400, default 3600]`
   - S and R must match `^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$`.
   - Exit: COMPLETED 0, PARTIAL 5, REFUSED 6.
   - Env: the full SCHOLARCHAIN_* config, including SCHOLARCHAIN_NEPTUNE_LOADER_ROLE_ARN, the dynamoDb tables, s3Vectors (bucket, indexes, dimension, metric), SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER=voyage and SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID. No API token, Anthropic key or queue URL.
   - IAM (the B4 adapter list for the calls RunLoader makes):
     - s3:GetObject, s3:PutObject, s3:ListBucket;
     - dynamodb:GetItem, BatchGetItem, Query, PutItem, BatchWriteItem;
     - neptune-db:StartLoaderJob, GetLoaderJobStatus, ListLoaderJobs;
     - s3vectors:GetIndex, PutVectors, GetVectors (and QueryVectors if VectorLoad queries);
     - secretsmanager:GetSecretValue on the Voyage secret.
     - I did not trace RunLoader call by call.
   - Calls VectorIndex.describe: YES (VectorLoad.checkIndexes, so s3vectors:GetIndex; granted by B7-FOLLOW-01).
2. embedding: `embedding --max-receives <1..100000> --max-messages <1..1000000> [--wait-seconds 0..20, default 20] [--visibility-timeout-seconds 30..43200, default 300] [--max-seconds 1..86400, default 3600]`
   - Concurrency is fixed at 1 (R5-09). It runs only as the embedding-worker service and never sends to a queue.
   - Exit: every message handled 0, any failure 5.
   - Env: the full config, plus SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL, SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL, embeddingProvider=voyage and the Voyage key ID.
   - IAM:
     - sqs:ReceiveMessage, sqs:DeleteMessage (sqs:ChangeMessageVisibility only if the B5 worker calls it; I did not check);
     - s3vectors:GetVectors, PutVectors;
     - secretsmanager:GetSecretValue on the Voyage secret.
   - Calls VectorIndex.describe: NO (only get and putBatch; same answer as R5-13).
3. entity-resolution: `entity-resolution --snapshot <S> --run-id <R> [--max-pairs 1..10000, default 100] [--max-seconds 1..86400, default 3600]`
   - Today it exits 6 (REFUSED, held-out firewall not available) before any client is built or input read.
   - IAM used today: none.
   - Once unblocked: secretsmanager:GetSecretValue on the Anthropic secret; s3:GetObject on curated/hadoop/* and curated/entity-resolution/*; s3:PutObject on curated/entity-resolution/*; s3:ListBucket.
   - Needs DynamoDB or S3 Vectors: NO, with the in-run AdjudicationCache. A durable cache over KeyValueStore would need a new DynamoDB table and grants (see BLOCKED-ON OWNER).
   - Calls VectorIndex.describe: NO.
- No family reads or needs secrets.apiTokenSecretId.
- Log groups: every task writes its JSON lines (model_call, vector_call, batch_run, http_request) to stderr, which the awslogs driver ships:
  - services: /<name_prefix>/services
  - loader: /<name_prefix>/loader
  - embedding one-off: /<name_prefix>/embedding (should not run the worker; see RISKS)
  - entity-resolution: /<name_prefix>/entity-resolution
  - embedding-worker: the embedding-worker module's group (I did not read its name).
  - model_call lines come from services (Anthropic and Voyage), loader (Voyage), worker (Voyage) and, once enabled, entity-resolution (Anthropic).
  - vector_call lines come from services, loader and worker.

ASSUMPTIONS:
1. The api-token secret value is one bare token (as scripts/smoke-test.sh reads it). It authenticates principal "api-client" with every scope.
2. In deployed mode the HTTP service refuses local providers, and an unset provider defaults to anthropic or voyage. This applies to the HTTP service only.
3. Deployed refusals apply only to Access.Deployed. Access.Stub (tests) instead requires local endpoints, enforced by the storage and rag factories.
4. The deployed services modelTimeoutMs is requestTimeoutMs + 5 s (at least 10 s, at most 600 s). The total bound comes from the job deadline.
5. The vector_call index field logs the logical index ID, not the physical name (a configuration value).
6. BatchMain loads the whole config with ConfigLoader.fromEnvironment, so batch tasks need every required config field. LiveClients also needs a valid neptune.endpoint even for families that do not use Neptune.

RISKS:
- No guard or permission block happened.
- Host-rule disclosure: some grep patterns contained "Secret" with a capital S (for example SecretsManagerTokenSource, apiTokenSecretId), never the lowercase words "secret", "credentials" or ".key". No secret or credential file was read; stub values are synthetic TEST-MARKER strings.
- Stop hook block, verbatim, while the gate was still running: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. ... Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." It cleared when the gate recorded the marker; I never touched the marker.
- Contract change: in deployed mode a synchronous POST /v1/query can now answer 202 (mode async) instead of 504. scripts/smoke-test.sh and any client expecting 200 must handle 202 and poll the job.
- Deployed /readyz checks differ from local: no runtime-data or store-capacity; adds storage-clients and model-clients.
- operations.synchronousDeadlineMs must stay below the CloudFront 30 s read timeout (B7 already asserts this).
- The embedding one-off ECS task cannot receive from the queue (B7). If it is ever started with the embedding family it gets receive errors (exit 5).
- Dashboard mismatches for infra-engineer:
  - the vector widget queries only the services log group, but the loader and worker also write vector_call lines; suggested: the same multi-SOURCE form as model_lg, grouped by index, operation, outcome;
  - the dashboard comments still say model-call-log-v1 (also review R6-02).
- The deployed e2e test uses stubs that bridge to in-memory ports. The real wire behaviour of DynamoDB, Neptune, S3 Vectors, Anthropic and Voyage is not verified live (Phase 14).
- ServiceRuntime.store throws in a deployed runtime; local tests and tests/** are unaffected (1284 adversarial tests pass).

MANUAL ACTION REQUIRED:
- The human decides at the Part B gate whether to accept the deployed sync-to-202 hand-off contract (R6-05) and the 125 s per-call model timeout.
- Nothing is committed. No AWS, Anthropic or Voyage call was made; $0.

BLOCKED-ON OWNER:
- build-engineer (Main-Class, item 6):
  - The assembly now has no Main-Class, because sbt discovers two mains (Main and BatchMain); evidence: assembly/mainClass prints None.
  - Add to the `services` project settings in build.sbt:
    `Compile / mainClass := Some("org.scholarchain.services.Main")` and
    `assembly / mainClass := Some("org.scholarchain.services.Main")`.
  - Update the stale comment at docker/services/Dockerfile lines 4-5. Then rerun services/assembly and check the manifest.
- entity-resolution-engineer (firewall, item 4 / condition 3). The ER firewall has no API the adjudication job can use:
  - CalibrationInputs.requirePairs needs a StratifiedSplit.VerifiedSplit, which only verifiedFrozen builds, from the repository label files, queue, rule-2 labels and approval record. ApprovalRoot.production anchors on build.sbt, .git and CLAUDE.md, which the batch image does not have. requirePairs also refuses every pair the split does not know, which would include every production pair.
  - Exact need:
    (a) a public firewall entry for the production adjudication job, for example `AdjudicationFirewall.admit(split, pairIds): Either[String, Vector[String]]`, that refuses any HELD_OUT pair, admits pairs outside the gold set, and stays separate from the named held-out evaluation path;
    (b) a way to load a verified split in the container without the label files, for example a sha-pinned firewall artifact (pairId to partition) under curated/entity-resolution/, whose sha256 the approval record names;
    (c) a synthetic test constructor usable from services tests, refusing any real manifest;
    (d) a Resolver entry over in-memory text with outputs that services can upload, because Outputs.write writes a local Path.
- storage-engineer, domain-engineer and infra-engineer, plus the human (IAM): only if a durable AdjudicationCache over KeyValueStore is wanted. That needs an AdjudicationCache table schema (storage-api), a dynamoDb.adjudicationCache config field (core), the table and GetItem/PutItem grants on the entity-resolution role (Terraform), and a human IAM review. Without it, the ER job uses an in-run cache and needs no DynamoDB.
- infra-engineer (P13B-B7 follow-up):
  - finish check_family_args with the argument lists above;
  - set embedding_worker_command to ["embedding", "--max-receives", N, "--max-messages", N, ...];
  - extend the vector widget sources;
  - update the smoke test for a possible 202.

BLOCKED-ON EVIDENCE: no live check of any client (Phase 14, under a human cost approval). No services/assembly run on the final tree (blocked on the Main-Class setting).

NEXT GATE: API tests and sbt check (passed above; I do not pass my own gate), then the code-reviewer B6 review covering R5-02, R5-12, R6-03, R6-05 and R4-02. My main code does not reference org.scholarchain.storage.api.memory; only tests do. Then the Part B human gate.
