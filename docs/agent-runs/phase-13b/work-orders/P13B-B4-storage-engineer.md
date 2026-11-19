# Work order P13B-B4: live storage adapters (storage-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part B. Basis: `docs/agent-runs/phase-13b/drafts/preparation.md` decisions 8, 9, 11 (accepted by the human 2026-11-17); Phase 12 follow-ups in `docs/agent-runs/phase-12/human-gate.md` lines 59-66; libraries approved in `docs/agent-runs/phase-13b/human-gate-library-awsSdk-*.md` and wired by P13B-B2; configuration fields from P13B-B3 (read its agent report under `docs/agent-runs/phase-13b/agent-reports/` for the exact field names and env names).

**$0: no AWS call of any kind.** Every adapter is tested against a local HTTP stub (for example the JDK `com.sun.net.httpserver.HttpServer` on `127.0.0.1` with an ephemeral port) through the SDK endpoint override, with static fake credentials and a fixed region. No test may resolve a real AWS endpoint, read `~/.aws`, or use the default credentials chain. A test that would reach AWS is a defect, not an `aws`-tagged test.

Territory: `modules/storage/**` and `modules/storage-api/**`. Do not edit `modules/core/**` (domain-engineer), `build.sbt`/`project/**` (build-engineer), or any other module. If you need a config field or a library that B2/B3 did not provide, return `BLOCKED-ON OWNER` with the exact change.

## Changes

1. **`storage-api` (decision 9): two small interfaces**, depending on `core` only, no SDK types:
   - `SecretReader`: read one secret string by ID (name or ARN). The value comes back in a type whose `toString`, `equals`-based printing and any JSON pickler never reveal it (for example `Redacted("…")` printing as `<redacted>`); only an explicit accessor exposes the string. Errors distinguish not-found, access-denied, throttled (retryable) and other, and never include the value.
   - `MessageQueue`: send (with optional deduplication/group fields only if the queue type needs them; the embedding queue is a standard queue per `infra/terraform/modules/embedding-worker/main.tf`), receive up to N with a wait time and visibility timeout, delete by receipt handle, change visibility. Message bodies are strings; attributes are a small typed map.
   - In-memory implementations of both for tests (in `storage-api` test sources or a test-helper location that other modules' tests can use; say which).
2. **Live adapters in `storage`**, one class per port, all on the AWS SDK v2 **synchronous** clients (review P13B-R1-09: `url-connection-client` is sync only and no async HTTP client is on the classpath, so no `*AsyncClient`) with `UrlConnectionHttpClient` set explicitly as the only HTTP client, region and optional endpoint override from the B3 config, credentials from `DefaultCredentialsProvider` in deployed use and injectable for tests:
   - `ObjectStore` over S3 (`s3`): get, put (respect `PutOutcome` and the existing conditional-put semantics in `load/ConditionalPut.scala`), head/meta and checksum check (`ObjectMeta.check`), list with paging.
   - `KeyValueStore` over DynamoDB (`dynamodb`), including the conditional writes the loaders and `RunLedger` rely on.
   - `VectorIndex` over S3 Vectors (`s3vectors`): put vectors in batches (respect `VectorBatches.scala` limits), query top-k with the 256-dimension cosine index contract.
   - `Graph` over Neptune openCypher (`neptunedata`, IAM SigV4 by the SDK), and the bulk-loader calls `NeptuneSubmit.scala` / `NeptuneLoad.scala` need (start, status), if a port exists for them; list which ports you implemented live and which remain fixture-only.
   - `MessageQueue` over SQS (`sqs`).
   - `SecretReader` over Secrets Manager (`secretsmanager`, `GetSecretValue`, string secrets only).
   - Map SDK exceptions onto the existing `StorageError` (or equivalent) cases; throttling and 5xx are retryable, 4xx validation is not; reuse `load/Retry.scala` rules (idempotent operations only).
   - One small factory that builds every live client from config (the composition in `services` calls it in P13B-B6). Clients are closed on shutdown.
3. **`curated/entity-resolution/` prefix** in `S3Layout` (Phase 12 follow-up), with a test.
4. **P11-R4-01** (Phase 11 residual, "fix or design note before live Neptune"; read `docs/agent-runs/phase-11/reviews/round-04-p11-wo-03-code-reviewer.md` section P11-R4-01): fix it (the `SubmitAttemptRecord` schema change or the load-report alternative) with a test, or write a design note in your report explaining why it stays a residual for Phase 14. Your call, stated; a fix is preferred if it is small.
5. **Secret hygiene.** No secret value in any log line, exception message, `toString`, test name or test output. A test asserts that a `SecretReader` failure and a successful read both print without the value.

## Tests (module tests, offline)

- Per adapter, a contract test against the local stub: the request the SDK sends (method, path or `X-Amz-Target`, required headers, a SigV4 `Authorization` header present, body shape for the main operations), parsing of a recorded-shape response, and error mapping (404/not-found, 400 validation, 429/throttling retryable, 500 retryable). Where an in-memory implementation of the same port already exists, run the same behavioural contract suite against both.
- The factory refuses an endpoint override that is not `http://127.0.0.1`, `http://localhost` or `https://` (or relies on the B3 validation; say which), and in tests always gets one.
- A guard test: building any live client in a test without an endpoint override fails (so no test can silently reach AWS).

## Verification and report

`sbt -batch storageApi/test` and `sbt -batch storage/test` while you work; one final `sbt -batch check` in the foreground (one sbt at a time). Paste real counts and exit codes. Report contract (STATUS ... NEXT GATE) with a table: port, live class, SDK operations used, tests, and which ports stay fixture-only. List the IAM actions each adapter needs (for infra-engineer to compare with the Phase 12 task-role policies in P13B-B7; do not edit Terraform).

## Host rules

One plain Bash command per call: no `;`, `&&`, `|` or redirects. sbt in the foreground, one at a time. Never set `dangerouslyDisableSandbox`. Bash commands containing "secret", "credentials" or ".key" are blocked by the guard: name files and run tests so that the Bash command line does not contain those words (for example run the whole module test task rather than `testOnly *SecretReader*`), use Read, Grep and Glob for such files, and do not work around the guard by encoding or indirection. If a test port bind fails, use an ephemeral port (0) and report.
