# P7-WO-05 work order: storage-engineer, ports, adapters, loaders (DRAFT)

Status: DRAFT. Part A (ports, fakes, schemas) may start after repair 01 and P7-WO-01b pass re-review. Part B (AWS SDK adapters) starts only after P7-WO-03 and P7-WO-04, which need the four human-written `human-gate-library-awsSdk-*.md` records.

Owner: storage-engineer. Paths: `modules/storage-api/**`, `modules/storage/**`. Only sbt user while it runs. No Terraform; table, bucket, cluster and index names and endpoints come from configuration, never literals.

Inputs: `prompt.md` (README Phase 7, the required adapters, indexes and tests), `assignments.md`, `../run-status.md` (human decisions: SDK 2.57.4; Spark exports loader files; AWS suite written and NOT RUN; no OpenSearch), `../verification/p7-wo-00-service-limits.md` (cite these URLs; re-check any value relied on, and add the DynamoDB 400 KB item limit, key length limits and TTL behaviour from https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Constraints.html), the P7-WO-01, repair 01, P7-WO-01b and P7-WO-02 reports, and review round 1 findings 4, 5, 6 (loader side).

## Part A: no SDK

1. `modules/storage-api`: ports (traits) for an object store (versioned keys, run manifests, content hashes, source references), a graph bulk loader and a read-only parameterized openCypher query port, key-value tables with conditional put, and a vector index (put batch, get, query with metadata filter). Only core types; `rag` depends on this module, so no AWS types here.
2. Schemas: S3 prefixes (raw, curated, graph, semantic-context, reports, logs) and the versioned key layout; DynamoDB tables RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry (and ResearcherMetricCache only if justified) with explicit partition and sort keys per stated access pattern, conditional-write rules, and TTL only on disposable data; the five vector indexes `researcher-profile-v1`, `collaboration-community-v1`, `paper-abstract-v1`, `collaboration-path-v1`, `topic-institution-summary-v1` with dimension, distance metric, filterable keys (researcher, year window, source, topic, institution, community, document type) and non-filterable keys within the 2 KB / 40 KB / 50-key / 10-non-filterable limits. Long text goes to ordinary S3; vector metadata keeps only references.
3. Loader logic over the ports: read `_load-manifest.json`, select entries by target and format, validate Neptune CSV with the core file check (strict UTF-8 bytes; duplicate `:ID` across part files), build Neptune loader requests (format `opencypher`, `userProvidedEdgeIds` TRUE, explicit mode, `failOnError`, parallelism, `updateSingleCardinalityProperties` decision), batch DynamoDB and vector writes within the documented limits, retry transient failures with bounded exponential backoff, record rejected items and vectors.
4. In-memory fakes for every port and contract tests: serialization round-trip; idempotent reload (second load changes nothing); missing and malformed metadata; duplicate vector keys; long text refused in vector metadata; Neptune coauthor-edge endpoint and evidence validation; DynamoDB conditional-write behaviour.

## Conditions before Part B and any live load (review round 12)

- Round 12 finding 1: count the worst retried-call path (up to 8 calls plus latency) in the lease settings check, or cap the retry policy relative to `leaseSeconds`.
- Round 12 finding 2: qualify the "a load never reverts newer values" wording in NeptuneLoad.scala; after each submit, re-read the graph-writer item and cancel the load if the holder changed; verify Neptune loader-queue FIFO order in the bounded suite.
- Round 12 finding 3: state the unique-`loaderId` precondition in ConditionalPut.scala; the composition root appends a random nonce to `loaderId`.
- Round 12 findings 4 and 7 (wording): UNREGISTERED doc; Tables.scala pointer attributes list.
- Round 8 finding 6 / round 11: whole-run memory bound; streaming or set-based checks before full scale.
- Round 10 finding 2: narrow the job-12 author-position shuffle (Spark side) before full scale.
- P7-WO-06b-1 (LOW, found by test-engineer; widened by review round 15 finding 2): a loader whose run lease was taken over mid-entry still stores a load-report object saying COMPLETED; in a narrow ordering (the late loader reaches `register` before the taker) that report becomes the registry record while the taker activates with its own report reference, so the registry and the active pointer name different reports (provenance error; data correct). Fix: renew the run lease (or re-read the run step) before `register` and stop on LEASE_LOST (covers both orderings). Route together with test-engineer: a regression test for the taker-paused-before-register ordering, and review round 15 finding 1 (`registryNamesTaker` must assert the report is the taker's).
- Round 14 finding 1 (LOW): any run ledger written before storage-loader/4 must be reset or inspected by a human before resuming.
- Round 13 finding 7 / P7-WO-06b documented limit: BatchWriteItem silently overwrites a foreign item written between BatchGet and the write; "never overwritten" rests on the run lease. Re-check against real DynamoDB in the bounded suite. Any conditional-write fix must be routed together with test-engineer (review round 15 finding 3): P7LoaderContentionSpec pins the current overwrite as expected behaviour, so a storage-only fix would turn the adversarial suite red in a check storage-engineer cannot repair.

## Part B: AWS SDK adapters (after P7-WO-04)

5. `modules/storage` adapters on AWS SDK 2.57.4 (`s3`, `dynamodb`, `s3vectors`, `neptunedata`) implementing the ports; runtime graph access uses read-only credentials and parameterized openCypher only.
6. Bounded AWS integration tests tagged `aws`, enabled only by an explicit opt-in profile, with explicit item counts and a cost estimate. NOT RUN in Phase 7 (no AWS resources exist; live AWS deferred by the human to Phase 11).

## Report

Schemas, keys, indexes, metadata fields, batch sizes, retry policy, idempotency strategy, service limits with URLs, and cleanup procedures (no deletes run). Gate: `sbt -batch check` EXIT 0 with real output; report contract.

## Additions from reviews (2026-11-12)

- Review round 4 finding 4: refuse to load a run whose run manifest has non-empty `invariantFailures`.
- Review round 4 finding 5: the S3 curated prefix keeps the Hadoop enrichment export so an AFFILIATED_WITH `sourceEvidence` pointer (`author-enrichment/<source>/<id>`) resolves.
- Review round 4 finding 6 and orchestrator check: Spark leaves `_SUCCESS`, `._SUCCESS.crc` and `.part-*.crc` files in every `neptune/<layout>/` and `jsonl/<table>/` directory. Load Neptune and DynamoDB from an explicit list of `part-*` data files (or a prefix that matches only them), never the bare directory prefix. Compute the `work-topic-links` key with core `StableIds.hasTopicEdgeId`, not a copy of the rule.
- Review round 5 finding 3: re-check across files at load time that each AFFILIATED_WITH MENTION_MAPPING row's `joinMentionId` has an AUTHORED row from its `:START_ID` (Spark already checks this in job 12).
- Spark P7-WO-02 repair 02: proposed DynamoDB keys: `affiliation-edges` partition key `edgeId`; `work-topic-links` partition key = HAS_TOPIC `:ID`. Select load entries by target and format.
- Review round 6 finding 1 (LOW): in the same load-time re-check, confirm that the `works` position named by each MENTION_MAPPING row's `joinMentionId` carries `externalIds(source) == sourceAuthorId` (Spark's job-12 invariant does not check this yet).
