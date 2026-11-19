STATUS: DONE

OWNER: storage-engineer

WORK ORDER: P13B-B4. Add `SecretReader` and `MessageQueue` to storage-api with in-memory implementations. Add live S3, DynamoDB, S3 Vectors, Neptune (neptunedata), SQS and Secrets Manager adapters in storage, on the synchronous SDK v2 clients with `UrlConnectionHttpClient` set explicitly. Build them all from one factory over the config. Add the `curated/entity-resolution/` prefix to S3Layout, settle P11-R4-01 (fix or design note), and enforce secret hygiene. Test everything offline against 127.0.0.1 stubs. Budget $0, no AWS call.

All work is done and the final `sbt -batch check` exited 0. P11-R4-01 is fixed, not deferred. Two things need action outside my territory: the loader role lacks `s3vectors:GetIndex` (infra-engineer), and docs still name `storage-loader/9` (documentation-engineer).

FILES CREATED (all under /Users/ktran/Downloads/cs441/ScholarChain/):
- storage-api main:
  - modules/storage-api/src/main/scala/org/scholarchain/storage/api/SecretReader.scala (Redacted, SecretError, SecretReader)
  - modules/storage-api/src/main/scala/org/scholarchain/storage/api/MessageQueue.scala (MessageAttribute, OutgoingMessage, ReceivedMessage, MessageQueue and its SQS input rules)
  - modules/storage-api/src/main/scala/org/scholarchain/storage/api/memory/InMemorySecretReader.scala
  - modules/storage-api/src/main/scala/org/scholarchain/storage/api/memory/InMemoryMessageQueue.scala
- storage-api tests:
  - modules/storage-api/src/test/scala/org/scholarchain/storage/api/RedactionSpec.scala
  - modules/storage-api/src/test/scala/org/scholarchain/storage/api/MessageQueuePortSpec.scala
  - modules/storage-api/src/test/scala/org/scholarchain/storage/api/EntityResolutionLayoutSpec.scala
- storage main, package `org.scholarchain.storage.aws`, under modules/storage/src/main/scala/org/scholarchain/storage/aws/: AwsErrors.scala, S3ObjectStore.scala, DynamoKeyValueStore.scala, S3VectorsIndex.scala, NeptuneGraph.scala (NeptuneGraphQuery and NeptuneBulkLoader), SqsMessageQueue.scala, SecretsManagerReader.scala, LiveClients.scala
- storage tests, under modules/storage/src/test/scala/org/scholarchain/storage/aws/: StubKit.scala, LiveClientsFactorySpec.scala, ObjectStoreContractSpec.scala, S3ObjectStoreRequestSpec.scala, KeyValueStoreContractSpec.scala, DynamoKeyValueStoreSpec.scala, VectorIndexContractSpec.scala, S3VectorsIndexSpec.scala, NeptuneGraphSpec.scala, MessageQueueContractSpec.scala, SqsMessageQueueRequestSpec.scala, ManagedValueReaderSpec.scala
- P11-R4-01 test: modules/storage/src/test/scala/org/scholarchain/storage/load/DirectAcceptKnownSpec.scala

FILES MODIFIED:
- modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/S3Layout.scala: adds `curatedEntityResolutionRun` and `curatedEntityResolution`.
- modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneSubmit.scala: `SubmitAttemptRecord` gains the optional `acceptedAfter` and `ownLoadIds`.
- modules/storage/src/main/scala/org/scholarchain/storage/load/RunLoader.scala: the known IDs now include `ownLoadIds`; `lateCheck` returns the NOT_ACCEPTED attempts it left open; new `noteAccepted`.
- modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala: `LoaderRuleVersion` is now `storage-loader/10`.
- The `ruleVersion` assertion changed from /9 to /10 in five specs: LateScanSpec, LateKnownLoadSpec (2 places), NeptuneLateSweepSpec, NeptuneSubmitOutcomeSpec, NeptuneLateAcceptanceSpec.

The factory service-engineer calls (P13B-B6):
```scala
// org.scholarchain.storage.aws
LiveClients.deployed(config: ScholarChainConfig): Either[StorageError, LiveClients]
LiveClients.stubbed(config: ScholarChainConfig, credentials: AwsCredentialsProvider): Either[StorageError, LiveClients] // tests
LiveClients.build(config, access: AwsAccess /* Deployed | Stub(credentials) */)
final class LiveClients extends AutoCloseable {
  val objects: ObjectStore; val keyValues: KeyValueStore; val vectors: VectorIndex
  val graph: GraphQuery; val bulkLoader: GraphBulkLoader; val queue: MessageQueue
  val secrets: SecretReader; val queueUrls: Map[String, String] // embeddingQueueUrl, embeddingDlqUrl
  def close(): Unit // idempotent: closes every SDK client, the shared HTTP client, the default credentials provider
}
```

How every client is built:
- One shared `UrlConnectionHttpClient`: connect timeout 5 s; socket timeout is the larger of 30 s and `neptune.queryTimeoutMs` + 5 s.
- Region is `application.region`.
- SDK retries are off (`AwsRetryStrategy.doNotRetry`). Callers retry idempotent calls with `load/Retry`. Retrying in the SDK would also let a timed-out `StartLoaderJob` start a second load.
- The SDK profile file is an empty in-memory file, so `~/.aws` is not read for client settings.
- S3 uses path style when an override is set, and checksum calculation `WHEN_REQUIRED`. The adapter sends its own `x-amz-checksum-sha256`.
- Neptune connects to `https://<neptune.endpoint>:<port>`, or to `awsEndpoints.neptuneData` when set.
- DynamoDB schemas are keyed by the physical names in config (16 tables plus `queryJob` and `idempotencyKey`). No table name or endpoint is a literal.

Port / live class / SDK operations / tests:

| Port | Live class | SDK operations | Tests (stub on 127.0.0.1) |
|---|---|---|---|
| ObjectStore | S3ObjectStore | PutObject (`If-None-Match: *`, x-amz-checksum-sha256, x-amz-meta-sha256/source-ref/run-id/schema-version), GetObject, HeadObject (checksum mode ENABLED), ListObjectsV2 | S3ObjectStoreRequestSpec (9); shared ObjectStoreContract against InMemoryObjectStore and a stateful S3 stub (5 + 5) |
| KeyValueStore | DynamoKeyValueStore | PutItem (`attribute_not_exists(#pk)`, ALL_OLD on refusal, `#v = :expected`), GetItem, BatchGetItem, BatchWriteItem (puts only), Query; every read with ConsistentRead=true | DynamoKeyValueStoreSpec (11); shared KeyValueStoreContract against InMemoryKeyValueStore and a stateful DynamoDB stub (6 + 6) |
| VectorIndex | S3VectorsIndex | GetIndex, PutVectors, GetVectors (returnData and returnMetadata), QueryVectors (returnMetadata, returnDistance, filter, nextToken capped at 10 pages) | S3VectorsIndexSpec (7); shared VectorIndexContract on a 256-dimension cosine index against InMemoryVectorIndex and a stateful stub (4 + 4) |
| GraphQuery | NeptuneGraphQuery | ExecuteOpenCypherQuery (POST /opencypher, parameters as JSON) | NeptuneGraphSpec |
| GraphBulkLoader | NeptuneBulkLoader | StartLoaderJob, GetLoaderJobStatus, ListLoaderJobs (includeQueuedLoads=true) | NeptuneGraphSpec (7 tests cover both Neptune ports) |
| MessageQueue | SqsMessageQueue | SendMessage, ReceiveMessage (All attributes, ApproximateReceiveCount), DeleteMessage, ChangeMessageVisibility; the SDK's MD5 checks stay on | SqsMessageQueueRequestSpec (5); shared MessageQueueContract against InMemoryMessageQueue and a stateful SQS stub (5 + 5) |
| SecretReader | SecretsManagerReader | GetSecretValue (AWSCURRENT, SecretString only) | SmReaderRequestSpec (4); shared ReaderContract against InMemorySecretReader and a stateful stub (3 + 3) |
| Factory and guard | LiveClients | — | LiveClientsFactorySpec (9) |

Every request spec checks the method and path or `X-Amz-Target`, the body shape, and a SigV4 `Authorization` header. That header carries the fake key ID and the configured region, and its scope names the right signing service: s3, dynamodb, s3vectors, neptune-db, sqs or secretsmanager. Each spec also parses a recorded-shape response and checks the error mapping: 404 is NotFound, 400 validation or access is Invalid, and 429, throttling codes and 5xx are Transient (retryable). A client-side failure is Transient too.

Ports that stay fixture-only:
- No storage port. All seven now have a live class.
- Behaviourally, GraphQuery and GraphBulkLoader have request/response contract tests only. No shared suite runs against both sides, because the in-memory loader fake depends on the object store.
- Embedder and DocumentRenderer are rag-engineer's ports (Voyage in P13B-B5). They are not storage ports.
- The in-memory implementations live in storage-api MAIN sources (`org.scholarchain.storage.api.memory`), so rag, services and the tests tree can use them without a build change. They must never be wired into a deployed composition.

IAM actions each adapter needs (for infra-engineer to compare in P13B-B7; I edited no Terraform):
- S3ObjectStore: s3:PutObject, s3:GetObject (also used by HeadObject), s3:ListBucket. Add kms:Decrypt / kms:GenerateDataKey if the buckets use a customer-managed KMS key.
- DynamoKeyValueStore: dynamodb:PutItem, dynamodb:GetItem, dynamodb:BatchGetItem, dynamodb:BatchWriteItem, dynamodb:Query. I have not verified whether ReturnValuesOnConditionCheckFailure=ALL_OLD needs anything beyond PutItem.
- S3VectorsIndex: s3vectors:GetIndex (describe), s3vectors:PutVectors, s3vectors:GetVectors, s3vectors:QueryVectors. A query that returns metadata or filters also needs GetVectors.
  - **Gap:** the Phase 12 loader role has no `s3vectors:GetIndex`, but VectorLoad.scala:446 calls `describe`.
- NeptuneGraphQuery: neptune-db:ReadDataViaQuery.
- NeptuneBulkLoader: neptune-db:StartLoaderJob, neptune-db:GetLoaderJobStatus, neptune-db:ListLoaderJobs.
- SqsMessageQueue: sqs:SendMessage for producers; sqs:ReceiveMessage, sqs:DeleteMessage and sqs:ChangeMessageVisibility for the worker. Add KMS actions if the queue uses a KMS key.
- SecretsManagerReader: secretsmanager:GetSecretValue, plus kms:Decrypt on the secret's key.

COMMANDS RUN:
1. `sbt -batch "storage/testOnly org.scholarchain.storage.load.DirectAcceptKnownSpec"`: exit 0 (2/2). Then the fail-before probe: I made `noteAccepted` a no-op and ran it twice. First run, exit 1, failed at the `acceptedAfter` assertion. Second run, exit 1, after moving that assertion last: "obtained RECONCILED, expected NOT_ACCEPTED" for neptune-submit#nodes#001, which is the R4-01 failure itself. The probe edit is reverted.
2. `sbt -batch storageApi/test`: exit 1 twice (scaladoc `/*` nested-comment compile errors, fixed), then exit 0 (63 passed).
3. `sbt -batch storage/compile`: exit 0.
4. `sbt -batch "storage/testOnly org.scholarchain.storage.aws.*"`: exit 1 once (4 failures; the stub did not decode aws-chunked S3 bodies, fixed in StubKit), then exit 0 with 77, then 90.
5. `sbt -batch "storage/testOnly ...*VectorIndex*"`: exit 0 (4). `sbt -batch "storage/testOnly ...S3VectorsIndexContractSpec"`: exit 0 (4).
6. `sbt -batch storageApi/scalafmtAll storage/scalafmtAll`: exit 0.
7. `sbt -batch storageApi/test storage/test`: exit 0 (63 and 309).
8. `sbt -batch check`: exit 0. The harness moved it to the background after 180 s and I started no second sbt.
9. Read-only commands, all exit 0: javap on the SDK jars, grep, find, ls, unzip -l, tail, pgrep, ps, plus `caffeinate -w` and `lsof +r` used only to wait for sbt.

TEST RESULTS:
`sbt -batch check`, log /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bl7rol2vg.output:
```
[info] scalafmt: Checking 5 Scala sources ... / Checking 2 Scala sources ...
[info] httpClientFence: passed
[info] Passed: Total 977, Failed 0, Errors 0, Passed 977
[info] Passed: Total 63, Failed 0, Errors 0, Passed 63
[info] Passed: Total 101, Failed 0, Errors 0, Passed 101
[info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1
[info] Passed: Total 299, Failed 0, Errors 0, Passed 299
[info] Passed: Total 309, Failed 0, Errors 0, Passed 309
[info] Passed: Total 319, Failed 0, Errors 0, Passed 319
[info] Passed: Total 145, Failed 0, Errors 0, Passed 145
[info] Passed: Total 1284, Failed 0, Errors 0, Passed 1284
[success] Total time: 1491 s (0:24:51.0), completed Nov 18, 2026, 3:50:15 AM
[info] Passed: Total 119, Failed 0, Errors 0, Passed 119
[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
[exited with code 0]
```
- storageApi went from 47 to 63 tests and storage from 209 to 309.
- All other module totals and the meta-build total of 119 match the B2-REPAIR-01 run.
- Services passes 145 of 145, so the B3 golden-file failure is no longer present.

VALIDATION RESULTS:
- No test resolved a real AWS endpoint, and no test used the default credentials chain, read ~/.aws or used the network beyond 127.0.0.1. Stub mode requires all six storage overrides set to an http://127.0.0.1 or http://localhost URL. The deployed factory refuses to build while MUnit is on the classpath; LiveClientsFactorySpec covers both guards.
- The factory spec also shows:
  - every client signs through the stub only;
  - there is exactly one request per call, even on a 500 (no SDK retries);
  - every request's User-Agent names UrlConnection.
- Retry reuse: the real `load/Retry` over the live S3 adapter turned two 503s and then a 200 into one result after 3 attempts, with waits of 100 and 200 ms.
- Secret hygiene: RedactionSpec, ReaderContract and SmReaderRequestSpec assert that a successful read and every failure print without the value, through toString, interpolation, collections and the JSON writer. Error texts carry only the service error code, never the service message or the ID. The values used are synthetic markers ("TEST-MARKER-...-not-a-real-value").
- P11-R4-01 provenance line from DirectAcceptKnownSpec: `source=dblp-derived Phase 7 sample run run-9e35908d2405e70f02d7e11b7fb56137 (TestKit.realFiles) rule=storage-loader/10 output=in-memory fakes only counters=passes=PARTIAL,COMPLETED submitsAccepted=3 listings=6`.

ASSUMPTIONS:
1. P11-R4-01 is fixed rather than given a design note.
   - The fix: when a submit returns a load ID directly while the folder has NOT_ACCEPTED attempts that the pre-submit check left open, that ID is written into each of those attempt records, in the optional `acceptedAfter`. Every later scan then treats the ID as the run's own.
   - Older records read the field as `None`.
   - The write happens after the Neptune step holds the ID. If that write fails, the set is reported FAILED and the run stays PARTIAL; the next pass polls the load the Neptune step holds.
   - This bumps the rule version to `storage-loader/10`.
2. The endpoint rule uses B3's `ConfigValidator.endpointUrlAllowed`, applied again in the factory. Stub mode adds a stricter rule on top: local http only.
3. `head` on an object not written through the port reports `sha256 = ""` (unknown) unless S3 returns a full-object SHA-256 checksum. `get` reports the SHA-256 of the bytes it read. Callers that need a hash recompute it, as RunFiles already does.
4. The SQS limits (256 KiB body, 10 messages per receive, 20 s wait, 43,200 s visibility, 10 attributes) are well-known values. I have no aws-docs MCP grant, so they were not checked through it.
5. If `s3Vectors.distanceMetric` is unset, the all-zero-vector check uses cosine, the stricter rule. B3 validation rejects any metric other than cosine.
6. Neptune "load not found" is mapped by HTTP 404 or an error code ending in NotFound. The real code Neptune returns for an unknown load ID is unverified and could come back as Invalid.
7. A null HTTP response body or a missing load or message ID on a 200 is treated as Transient (unknown outcome).

RISKS:
- No guard or permission block happened.
- The loader role cannot call `describe`, because Terraform does not grant `s3vectors:GetIndex`. A live load would fail at the index check.
- Over plain HTTP, the S3 SDK signs the payload in aws-chunked framing. The stub decodes it. Deployed HTTPS behaviour is not exercised offline.
- Two items wait for Phase 14 live checks: whether Neptune lists loads most recent first (already a Phase 12 carry-over), and the exact error codes Neptune and S3 Vectors return.
- `send` on a standard queue is not idempotent. A Transient send may deliver the message twice, as the port documents.
- Documentation (docs/storage.md, runtime-agents.md) still says `storage-loader/9`. tests/adversarial/.../P11LateAcceptanceSpec.scala names /9 in a comment only.
- `AwsAccess.Stub` exposes the SDK type `AwsCredentialsProvider` in storage's public API. services can see it because services depends on storage.

MANUAL ACTION REQUIRED: none. Nothing is committed and no AWS call was made.

BLOCKED-ON OWNER (none blocks B4):
- infra-engineer (P13B-B7): add `s3vectors:GetIndex` to the loader task role's LoadVectors statement in infra/terraform/modules/runtime/main.tf. Then compare the other task-role policies against the IAM list above.
- documentation-engineer: record `storage-loader/10` and `SubmitAttemptRecord.acceptedAfter` in docs/storage.md, and mark P11-R4-01 closed by P13B-B4.
- service-engineer (P13B-B6): build the deployed composition with `LiveClients.deployed(config)`, close it on shutdown, and back `SecretsManagerTokenSource` with `clients.secrets`.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: contract tests and bounded load test (storage-engineer gate). Contract tests pass offline. No bounded load test was run, because the work order is $0 with no AWS call: there is no bounded-load evidence. After that, code-reviewer review (P13B-B9), then the human Part B gate.
