<!-- Final report of P17-WO-02 (infra-engineer), saved unchanged by the orchestrator on 2026-11-24. Orchestrator finding added to run-status, not here. -->

# P17-WO-02 service limits evidence (infra-engineer)

- Repository HEAD `ad262f3`. Region us-east-1 (`infra/terraform/envs/course/course.tfvars:7`; any other Region is refused, `infra/terraform/envs/course/variables.tf:20`).
- Source: public AWS documentation through the aws-docs MCP tools, read 2026-11-24. No AWS API call.
- Paths are repository-relative (P17-COMMON rule 5). Every documentation value is a **default**. The quota values applied to this account were not read, so they are **not verified**.
- "Inside?" compares configuration or code with the documented default. "Enforced" means code or a Terraform check refuses a larger value. "By configuration" means only that the configured value is below the limit.
- Shorthand:
  - TF = `infra/terraform/modules`; tfvars = `infra/terraform/envs/course/course.tfvars`; vars = `infra/terraform/envs/course/variables.tf`
  - SL = `modules/storage-api/src/main/scala/org/scholarchain/storage/api/ServiceLimits.scala`
  - VI = `modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/VectorIndexes.scala`
  - S3V = `modules/storage/src/main/scala/org/scholarchain/storage/aws/S3VectorsIndex.scala`
  - LM = `modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala`
  - exp = `docs/experiments.md`

## Findings the documentation author must not miss

1. **EC2 on-demand vCPU default is below what EMR uses.** Default "Running On-Demand Standard" is **5 vCPU**. m6g.xlarge is 4 vCPU, so fixed mode (2 nodes) needs 8 and managed mode (3 nodes) needs 12. Two- and three-node runs completed (exp:264-267), so the applied quota was evidently at least 12 then. That is an inference; the quota was not read.
2. **Fargate on-demand vCPU default is 6, and nothing in Terraform caps the total.** Configured maximum if everything runs at once: API 3 x 0.25, worker 0.25, loader 2, ER 4 = **7.0 (outside)**. One batch task at a time: at most 5.0 (5.75 during a rolling API deployment, inside). I found no check in `scripts/run-batch-task.sh` that refuses a second batch task; :389 only limits one task per record. `docs/agent-runs/phase-15/agent-reports/P15-WO-39-infra-engineer.md:12` already records "Fargate vCPU quota not checked".
3. **S3 Vectors changed since the Phase 7 capture.** Vector buckets created on or after 2026-09-30 default to index mode `ENHANCED` and cannot use `CLASSIC`. The first recorded course deployments are 2026-11-19, so by that rule the indexes were ENHANCED; the mode was not read from an index. ENHANCED allows 100 KB total and 40 KB filterable metadata. The code and `docs/storage.md` section 11 use the CLASSIC values (40 KB and 2 KB), which are stricter, so still inside. New on ENHANCED: at most 100 filter constraints per query. The code has no check for that.
4. **AZ exception.** Fargate ARM64 and CloudFront VPC origins both exclude AZ ID `use1-az3`. The repository pins AZ *names* us-east-1a and us-east-1b (tfvars:18), and the name-to-ID mapping is per account: **not verified**.
5. **Open item closed.** `docs/storage.md` section 11 lists "whether Neptune runs queued loads first in, first out" as unverified. The loader page now states the queue order is FIFO.
6. **Negative result to keep.** B's bulk load failed with `OUT_OF_MEMORY_ERROR` on db.t4g.medium and loaded on db.r6g.large (exp:162-186, 277-279). tfvars:68 is back to db.t4g.medium, so a redeploy as committed would not be expected to hold a B-scale load.
7. **`maxVectorLimit` accepts more than the adapter returns.** The API accepts `vectorLimit` up to 10,000, but S3V reads at most 10 pages (S3V:42, 232) and AWS returns at most 100 results per page, so about 1,000. Not reachable by a query today: rag caps topK at 64 (`modules/rag/.../context/SemanticContext.scala:142`, `.../runtime/EvidenceBuilder.scala:103`).
8. **EMR step string limit (10,240 characters) has no code check.** The workflow bounds the argument count (64), not total length. The archived steps ran.

## Amazon S3

Region: endpoint `s3.us-east-1.amazonaws.com` listed, https://docs.aws.amazon.com/general/latest/gr/s3.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| General purpose buckets | 10,000 per account | https://docs.aws.amazon.com/general/latest/gr/s3.html | 2026-11-24 | 7 buckets, TF/data-lake/main.tf:28, 60 | Yes (by configuration) |
| Object key | 1,024 bytes UTF-8 | https://docs.aws.amazon.com/AmazonS3/latest/userguide/object-keys.html | 2026-11-24 | SL:104; `modules/storage-api/.../api/ObjectStore.scala:26` | Yes (enforced) |
| Single PUT | 5 GB | https://docs.aws.amazon.com/AmazonS3/latest/userguide/upload-objects.html | 2026-11-24 | `modules/storage/.../aws/S3ObjectStore.scala:114`. Loader file read limit 1 GiB, LM:800. ER input ceiling 2,147,483,639 bytes, `modules/services/.../batch/EntityResolutionJob.scala:691` | Yes for those inputs (enforced); the PUT itself has no size check |
| Object size, multipart | 48.8 TiB; 10,000 parts of 5 MiB to 5 GiB (the upload page says 50 TB) | https://docs.aws.amazon.com/AmazonS3/latest/userguide/qfacts.html | 2026-11-24 | Incomplete uploads aborted after 1 day, TF/data-lake/main.tf:108 (resource) | Yes |
| Request rate | at least 3,500 PUT/COPY/POST/DELETE and 11,000 GET/HEAD per second per partitioned prefix | https://docs.aws.amazon.com/AmazonS3/latest/userguide/optimizing-performance.html | 2026-11-24 | no limiter found | Not measured |

## Amazon EMR and EC2 nodes

Region: EMR endpoint listed for us-east-1 (https://docs.aws.amazon.com/general/latest/gr/emr.html). Per-Region availability of release 7.12.0 itself: not verified on a page; it ran in us-east-1 (exp:139, 145).

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Release 7.12.0 lifecycle | released 2025-11-21; standard support to 2027-11-21; end of life 2028-11-21 | https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-7120-release.html | 2026-11-24 | tfvars:84; vars:449-451 | Yes |
| Bundled versions | Hadoop 3.4.1-amzn-4, Spark 3.5.6-amzn-1, Scala 2.12.18 | same | 2026-11-24 | Hadoop 3.4.1 `project/Versions.scala:22`. Spark step brings its own 3.5.9 / Scala 2.13 runtime, TF/workflow/main.tf:445-460 | Stated deviation, not a limit |
| m6g.xlarge in us-east-1 | supported; minimum emr-7.0.0 in 7.x | https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-supported-instance-types.html | 2026-11-24 | tfvars:85; vars:461 | Yes |
| m6g.xlarge size | 4 vCPU, 16 GiB | https://docs.aws.amazon.com/ec2/latest/instancetypes/gp.html | 2026-11-24 | same | n/a |
| Running On-Demand Standard vCPU | **5** (adjustable) | https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-on-demand-instances.html | 2026-11-24 | fixed 2 nodes = 8, managed 3 nodes = 12; bound TF/workflow/main.tf:106, 116 | **Outside the default.** Applied quota not verified; runs at 2 and 3 nodes completed, exp:264-267 |
| Active clusters | 500 | https://docs.aws.amazon.com/general/latest/gr/emr.html | 2026-11-24 | one cluster per execution, TF/workflow/main.tf:3 | Yes; concurrent executions not bounded by this module as read |
| Instances per instance group | 2,000 | same | 2026-11-24 | fleets are used, not groups; node hard cap 3, `scripts/run-bounded-pipeline.sh:228` | Yes (enforced) |
| Instance fleets | one per node type; up to 5 types per fleet (30 with an allocation strategy) | https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-instance-fleet.html | 2026-11-24 | MASTER and CORE, one type each, TF/workflow/main.tf:551-552 | Yes |
| Fleet target | at least one of Spot and On-Demand greater than 0; master exactly 1 | https://docs.aws.amazon.com/emr/latest/APIReference/API_InstanceFleetConfig.html | 2026-11-24 | TF/workflow/main.tf:42-45, 551-557 | Yes. Broken once: an earlier Spot-only task fleet at target 0 was refused, then removed |
| Managed scaling | us-east-1 with 5.30.0 / 6.1.0 and higher; YARN only; primary never scaled | https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-managed-scaling.html | 2026-11-24 | InstanceFleetUnits min 1, max 2, TF/workflow/main.tf:573-580; tfvars:86-87 | Yes; scaled 2 to 3 on AWS, exp:453, 463 |
| Auto-termination idle timeout | us-east-1 supported; 1 minute to 7 days, default 60 minutes | https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-auto-termination-policy.html | 2026-11-24 | 600 s, tfvars:88; 60..3600 check TF/workflow/main.tf:120; set at :659 | Yes (enforced) |
| Steps per cluster | 256 | https://docs.aws.amazon.com/emr/latest/APIReference/API_AddJobFlowSteps.html | 2026-11-24 | at most 2 steps; concurrency 1, TF/workflow/main.tf:657 | Yes |
| HadoopJarStep strings | 10,240 characters in total | same | 2026-11-24 | args count 64, `scripts/run-bounded-pipeline.sh:251`; TF/workflow/main.tf Validate expression | **Not verified** (length not measured, not checked); archived steps ran |
| API rates | DescribeCluster 10/s; AddJobFlowSteps 10/s | https://docs.aws.amazon.com/general/latest/gr/emr.html | 2026-11-24 | poll every 30 s, TF/workflow/main.tf:409 | Yes |

## Amazon Neptune

Region: us-east-1 listed, https://docs.aws.amazon.com/neptune/latest/userguide/limits.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Engine 1.4.8.1 | active; released 2026-10-06; end of life TBD; "deploys to all Regions" | https://docs.aws.amazon.com/neptune/latest/userguide/engine-releases-1.4.8.1.html and engine-releases.html | 2026-11-24 | tfvars:69; TF/neptune/main.tf:105 | Yes. 1.5.0.0 (2026-10-13) and 1.5.0.1 (2026-11-12) are newer |
| Instance classes per Region | page refers to the pricing page | https://docs.aws.amazon.com/neptune/latest/userguide/limits.html | 2026-11-24 | db.t4g.medium tfvars:68; db.r6g.large used in Phase 15 | **Not verified from docs**; both ran in us-east-1, exp:275-279 |
| t4g use | medium only; "not intended for use in a production environment"; not recommended for performance testing | https://docs.aws.amazon.com/neptune/latest/userguide/instance-types.html | 2026-11-24 | tfvars:68 | Within the offer; a stated limitation for any latency number |
| Subnet group | at least 2 AZs; 3 or more recommended | .../limits.html | 2026-11-24 | 2 private subnets, TF/network/main.tf:66; TF/neptune/main.tf:31 | Yes; below the recommendation |
| Access and TLS | VPC only; TLS 1.2 over HTTPS | .../limits.html | 2026-11-24 | `publicly_accessible = false`; IAM auth TF/neptune/main.tf:110 | Yes |
| Cluster volume | 128 TiB | .../limits.html | 2026-11-24 | TF/neptune/main.tf (cluster) | Yes |
| Property or label size | 55 MB; no null characters | .../limits.html | 2026-11-24 | loader CSV | Size inside (file cap 1 GiB is not a per-value check); null-character check not verified |
| HTTP request | less than 150 MB for Gremlin and SPARQL; openCypher not stated | .../limits.html | 2026-11-24 | query text at most 16 KiB, rows at most 10,000: `modules/storage-api/.../api/Graph.scala:33-34, 48-50` | Yes (enforced); openCypher limit not verified |
| `neptune_query_timeout` | 10 to 2,147,483,647 ms; default 120,000; static (reboot) | https://docs.aws.amazon.com/neptune/latest/userguide/parameters.html | 2026-11-24 | 5000 ms, tfvars:101; TF/neptune/main.tf:50 | Yes |
| WebSocket connections | db.t4g.medium 512; db.r6g.large 2,048 | .../limits.html | 2026-11-24 | openCypher through the SDK; no WebSocket use found | n/a |
| Queued load jobs | 64, FIFO, with `queueRequest` TRUE | .../limits.html; https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-load.html | 2026-11-24 | SL:92; `modules/storage/.../load/NeptuneLoad.scala:482-486` | Yes: 2 loads per run (exp:156) |
| Load history | last 1,024 jobs; 10,000 error details per job | .../limits.html | 2026-11-24 | loader status reads | Yes |
| `GET /loader` limit | 1 to 100, default 100 | https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-status-requests.html | 2026-11-24 | SL:99; `modules/storage/.../aws/NeptuneGraph.scala:164` | Yes (enforced). Order of jobs that are not queued: not stated |
| Parallelism | LOW = vCPU/8, MEDIUM = vCPU/2, HIGH = vCPU (default), OVERSUBSCRIBE = vCPU x 2; high values can cause `LOAD_DATA_DEADLOCK` | .../load-api-reference-load.html | 2026-11-24 | LOW default, LM:629 | Yes; rounding on 2 vCPU not stated |
| Loader source | S3 bucket in the cluster's Region; SSE-S3 and SSE-KMS allowed, SSE-C not | .../load-api-reference-load.html | 2026-11-24 | SSE-S3 buckets, TF/data-lake/main.tf:87; loader role TF/neptune/main.tf:64-77 | Yes |
| Load memory | no documented size limit; advice: scale up the writer for a load, then down | https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-optimize.html | 2026-11-24 | tfvars:64-68 | **Exceeded in practice**: B failed OUT_OF_MEMORY on db.t4g.medium, exp:277 |
| openCypher CSV | UTF-8, RFC 4180; `:ID`, `:LABEL`, `:START_ID`, `:END_ID`, `:TYPE`; Bool other than `true` loads as false | https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-tutorial-format-opencypher.html | 2026-11-24 | Neptune CSV output (`docs/storage.md` section 11) | Rows validated before load (NeptuneLoad.scala:426); not re-tested here |
| Shared RDS quotas | 40 clusters, 40 instances, 50 subnet groups, 50 cluster parameter groups, 5 IAM roles per cluster | https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/CHAP_Limits.html | 2026-11-24 | 1 of each, TF/neptune/main.tf | Yes |

## Amazon DynamoDB (on-demand)

Region: endpoint listed, https://docs.aws.amazon.com/general/latest/gr/ddb.html. Constraints = https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Constraints.html ; Quotas = https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/ServiceQuotas.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Tables per Region | 2,500 | Quotas | 2026-11-24 | 19 tables, TF/dynamodb/main.tf:30-53 | Yes |
| On-demand throughput per table | 40,000 read and 40,000 write request units per second (adjustable); no account-level on-demand quota | Quotas | 2026-11-24 | PAY_PER_REQUEST, TF/dynamodb/main.tf:70 | Yes in D: no throttle data points, exp:362, 456. B4 wrote 975,287 items, exp:456 |
| Item size | 400 KB, names included | Constraints | 2026-11-24 | SL:78; `modules/storage/.../load/LoaderItems.scala:179`; audit target 300 KiB `modules/rag/.../runtime/QueryAudit.scala:126` | Yes (enforced) |
| Partition key / sort key | 2,048 / 1,024 bytes | Constraints | 2026-11-24 | SL:81, 84; LoaderItems.scala:165, 172 | Yes (enforced) |
| BatchGetItem | 100 items, 16 MB | Constraints | 2026-11-24 | SL:67, 72; `modules/storage/.../aws/DynamoKeyValueStore.scala:272` | Yes (enforced) |
| BatchWriteItem | 25 requests, 16 MB | Constraints | 2026-11-24 | SL:64, 75; DynamoKeyValueStore.scala:306-308 | Yes (enforced) |
| Query / Scan page | 1 MB | Constraints | 2026-11-24 | not traced in code | Not verified |
| Table name | 3 to 255 characters | Constraints | 2026-11-24 | `modules/core/.../config/ConfigValidator.scala:25` | Yes (enforced) |
| Expressions | 4 KB; 300 operators; IN 100 operands | Constraints | 2026-11-24 | not traced | Not verified |
| Transactions | 100 items, 4 MB | Constraints | 2026-11-24 | no TransactWrite found in storage or storage-api main code | n/a |
| Secondary indexes | 20 GSI, 5 LSI | Quotas | 2026-11-24 | none declared | n/a |
| TTL | Number, epoch seconds; deleted within a few days; one change per table per hour | https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/TTL.html; Constraints | 2026-11-24 | 5 tables on `expiresAt`, TF/dynamodb/main.tf:31, 32, 46, 47, 53, 88-91 | Yes |

## Amazon S3 Vectors

Region: us-east-1 listed, endpoint `s3vectors.us-east-1.api.aws`, https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-regions-quotas.html. Limits = https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-limitations.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Buckets / indexes per bucket | 10,000 / 10,000 | Limits | 2026-11-24 | 1 bucket, 5 indexes, TF/vectors/main.tf:22-26 | Yes |
| Vectors per index | 2 billion | Limits | 2026-11-24 | course cap 10,000 in all, exp:631-633 | Yes |
| Dimension | 1 to 4,096; fixed at creation | Limits; https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-create-index.html | 2026-11-24 | 256, tfvars:72, TF/vectors/main.tf:45; SL:30-31; VI:130 | Yes (enforced) |
| Distance metric | cosine or euclidean; fixed | .../s3-vectors-create-index.html | 2026-11-24 | cosine, TF/vectors/main.tf:46; `modules/core/.../config/ConfigModel.scala:262` | Yes |
| Index mode | bucket created on or after 2026-09-30: ENHANCED, no CLASSIC | https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-indexes.html | 2026-11-24 | not set in TF/vectors/main.tf | Not read from an index (finding 3) |
| Total metadata | 100 KB ENHANCED, 40 KB CLASSIC | Limits | 2026-11-24 | 40 KB, SL:49; VI:291 | Yes (enforced, stricter) |
| Filterable metadata | 40 KB ENHANCED, 2 KB CLASSIC; 2 KB per string value | Limits | 2026-11-24 | 2 KB, SL:46; VI:228, 289; strings 256 bytes VI:97 | Yes (enforced, stricter) |
| Metadata keys | 50 | Limits | 2026-11-24 | SL:52; VI:211, 268 | Yes (enforced) |
| Non-filterable keys | 10 per index; names 1 to 63 characters | Limits; .../s3-vectors-create-index.html | 2026-11-24 | 4, TF/vectors/main.tf:28; SL:55, 58; VI:214-222 | Yes (enforced) |
| PutVectors batch | 500 vectors | Limits | 2026-11-24 | SL:34; S3V:134; loader batch 50 LM:638 and :763; worker `modules/rag/.../worker/EmbeddingWorker.scala:423` | Yes (enforced) |
| Request payload | 20 MiB | Limits | 2026-11-24 | SL:43; `modules/storage/.../load/VectorLoad.scala:592-594` | Loader enforced; S3V itself checks the count, not bytes |
| GetVectors | 100 keys | Limits | 2026-11-24 | SL:37; S3V:169; EmbeddingWorker.scala:347 | Yes (enforced) |
| Top-K | 10,000 | Limits | 2026-11-24 | SL:40; S3V:197; configured 30, tfvars:115; rag cap 64, SemanticContext.scala:142 | Yes (enforced) |
| Results per page | 100 | Limits | 2026-11-24 | pagination, 10 pages, S3V:42, 232 | Yes at 64; see finding 7 |
| Filter constraints (ENHANCED) | 100 per query | Limits; https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-metadata-filtering.html | 2026-11-24 | `In` over resolved researchers, EvidenceBuilder.scala:41, 60; `And` SemanticRetriever.scala:159 | Not enforced; upper bound of the resolved list not verified |
| Put + delete requests / vectors per second per index | 1,000 / 2,500; 140 MBps | Limits | 2026-11-24 | no explicit limiter found | Not measured |
| Vector key length | not on the limitations page | n/a | 2026-11-24 | code refuses more than 1,024 characters, S3V putBatch key check | Not verified |

## Amazon SQS (standard queues)

Region: endpoint listed, https://docs.aws.amazon.com/general/latest/gr/sqs-service.html. M = https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/quotas-messages.html ; Q = https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/quotas-queues.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Message size | 1 MiB (1,048,576 bytes) | M | 2026-11-24 | 256 KiB, `modules/storage-api/.../api/MessageQueue.scala:93` | Yes (enforced, stricter) |
| Receive batch | up to 10 | https://docs.aws.amazon.com/AWSSimpleQueueService/latest/APIReference/API_ReceiveMessage.html | 2026-11-24 | MessageQueue.scala:90, 172; EmbeddingWorker.scala:53 | Yes (enforced) |
| Long poll | 20 s | Q | 2026-11-24 | TF/embedding-worker/main.tf:177; MessageQueue.scala:91 | Yes |
| Visibility timeout | 0 to 12 h | M | 2026-11-24 | 300 s, tfvars:49; 60..43200 check vars:246; MessageQueue.scala:92, 176 | Yes (enforced) |
| Retention | 60 s to 14 days | M | 2026-11-24 | queue 4 days, DLQ 14 days, TF/embedding-worker/main.tf:175, 169 | Yes |
| DLQ retention and receives | DLQ retention should exceed the source's; no maxReceiveCount bound read | https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/sqs-dead-letter-queues.html | 2026-11-24 | maxReceiveCount 3, TF/embedding-worker/main.tf:180 | Yes |
| In flight | about 120,000 | Q | 2026-11-24 | one worker, concurrency 1, vars:157 | Yes |
| Message attributes | 10 | M | 2026-11-24 | MessageQueue.scala:94 | Yes |
| Queue policy | 8,192 bytes, 20 statements, 50 principals, 10 conditions | M | 2026-11-24 | 3 and 2 statements, TF/embedding-worker/main.tf:206, 232 | Statements yes; bytes not measured |

## Amazon ECS on Fargate (ARM64)

Region: Linux Fargate us-east-1 listed, https://docs.aws.amazon.com/AmazonECS/latest/developerguide/AWS_Fargate-Regions.html. ECS = https://docs.aws.amazon.com/general/latest/gr/ecs-service.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| ARM64 | Linux, platform 1.4.0 or later; not in AZ use1-az3 | https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs-arm64.html | 2026-11-24 | ARM64 tfvars:42; AZs tfvars:18 | AZ IDs not verified; tasks ran in Phases 14 and 15 |
| On-Demand vCPU | 6 (adjustable) | ECS | 2026-11-24 | tfvars:33, 35; TF/runtime/main.tf:510-513; vars:157 | See finding 2: inside one batch task at a time, outside if all run |
| Valid sizes | 0.25 vCPU: 0.5, 1, 2 GB; 2 vCPU: 4 to 16 GB; 4 vCPU: 8 to 30 GB | https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-tasks-services.html | 2026-11-24 | services 256/1024 tfvars:33-34; loader 2048/16384, embedding 256/1024, ER 4096/30720 TF/runtime/main.tf:511-513 | Yes; loader and ER are at the top of their vCPU row |
| Launch rate | burst 100, sustained 20 per second | ECS | 2026-11-24 | at most 3 API tasks, vars:149 | Yes |
| Tasks per service / services per cluster | 5,000 / 5,000 | ECS | 2026-11-24 | 3 max, TF/runtime/main.tf:810; 2 services | Yes |
| Target groups per service | 5 | ECS | 2026-11-24 | 1 | Yes |
| Task definition size | 64 KB | ECS | 2026-11-24 | TF/runtime/main.tf:531, 573 | Not measured; registered in Phases 14 and 15 |
| Ephemeral storage | 20 GiB default, 200 GiB max, image included | https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-task-storage.html | 2026-11-24 | default; `/tmp` volume TF/runtime/main.tf:545, 588 | Usage not measured |
| Code limit: ER input | heap / 8, ceiling 2,147,483,639 bytes | n/a (code) | 2026-11-24 | EntityResolutionJob.scala:686-713 | B2 input 1,249,220,325 bytes, 58 % of the ceiling, `docs/agent-runs/phase-15/human-gate-batch-p15-b-er.md:18` |

## Application Load Balancer

Region: endpoint listed, https://docs.aws.amazon.com/general/latest/gr/elb.html. Quotas: https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-limits.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| ALBs per Region | 50 | quotas page | 2026-11-24 | 1, TF/runtime/main.tf:621 | Yes |
| Listeners per ALB | 50 | quotas page | 2026-11-24 | 1, TF/runtime/main.tf:662 | Yes |
| Target groups per ALB; targets per target group | 100; 1,000 | quotas page | 2026-11-24 | 1 group, at most 3 targets (6 in a rolling deploy, TF/runtime/main.tf:771) | Yes |
| HTTP headers | request line 16 K, single header 16 K, request headers 64 K, response headers 32 K | quotas page | 2026-11-24 | bearer token at most 4,096 characters, `modules/services/.../auth/Auth.scala:65` | Yes |
| Idle timeout | 60 s configured; range not read | not read | 2026-11-24 | TF/runtime/main.tf:629 | Range not verified |
| Code limit: request body | 64 KiB default, 1 KiB to 1 MiB | n/a (code) | 2026-11-24 | `modules/services/.../app/ServiceSettings.scala:121, 188` | Enforced |

## Amazon CloudFront

Global service. Quotas: https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/cloudfront-limits.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Distributions per account | 500 | quotas page | 2026-11-24 | 1, TF/runtime/main.tf:708 | Yes |
| VPC origins per account | 25 | quotas page | 2026-11-24 | 1, TF/runtime/main.tf:689 | Yes |
| VPC origin Region | us-east-1 except AZ use1-az3; internet gateway required | https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-vpc-origins.html | 2026-11-24 | internal ALB, tfvars:29; gateway TF/network/main.tf:52 | AZ IDs not verified; a stack ran in Phases 14 and 15 |
| Origin response timeout | 1 to 120 s | quotas page | 2026-11-24 | 30 s, TF/runtime/main.tf:723; API sync deadline 15 s tfvars:55, less than 30 s enforced vars:311 | Yes (enforced) |
| URL / request without body | 8,192 / 32,768 bytes | quotas page | 2026-11-24 | REST paths | Yes |
| Requests per second | 250,000 per distribution | quotas page | 2026-11-24 | n/a | Yes |

## AWS Secrets Manager

Region: endpoint listed, https://docs.aws.amazon.com/general/latest/gr/asm.html. Quotas: https://docs.aws.amazon.com/secretsmanager/latest/userguide/reference_limits.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Secrets per Region | 500,000 | quotas page | 2026-11-24 | 3 entries, metadata only, TF/identity/main.tf:57 | Yes |
| Secret value | 65,536 bytes | quotas page | 2026-11-24 | token at most 4,096 characters, Auth.scala:65 | Yes |
| GetSecretValue | 10,000 per second | quotas page | 2026-11-24 | model keys once per process; API token refresh 300 s, Auth.scala:254 | Yes |
| Versions per secret | 100 | quotas page | 2026-11-24 | human writes values | Yes |

## AWS KMS

Region: endpoint listed, https://docs.aws.amazon.com/general/latest/gr/kms.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Customer managed keys | 100,000 per Region; AWS managed and AWS owned keys do not count | https://docs.aws.amazon.com/kms/latest/developerguide/resource-limits.html | 2026-11-24 | **none created**; no `aws_kms_key` in `infra/terraform` (comments only, for example TF/data-lake/main.tf:84-85) | Yes |
| Symmetric cryptographic requests | 100,000 per second in us-east-1; AWS owned keys do not count | https://docs.aws.amazon.com/kms/latest/developerguide/requests-per-second.html | 2026-11-24 | AWS managed keys for Neptune storage (TF/neptune/main.tf:109) and Secrets Manager; DynamoDB AWS owned key; S3 and S3 Vectors SSE-S3 | Yes |

## Amazon CloudWatch and CloudWatch Logs

Region: endpoint listed, https://docs.aws.amazon.com/general/latest/gr/cw_region.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Standard metric alarms per Region | not found in the quota table searches | https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/cloudwatch_limits.html | 2026-11-24 | 12: 8 at TF/observability/main.tf:342-371, 4 at TF/embedding-worker/main.tf:577, 614, 631, 669; Auto Scaling adds its own | Not verified |
| Metrics per metric-math alarm | 10 | https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/alarm-limits.html | 2026-11-24 | 2, TF/embedding-worker/main.tf:577, 631 | Yes |
| Dashboards | name at most 255 characters; count and widget limits not read | https://docs.aws.amazon.com/AmazonCloudWatch/latest/APIReference/API_PutDashboard.html | 2026-11-24 | 3, TF/observability/main.tf:324, 329, 334 | Name yes; other limits not verified |
| Log groups | 1,000,000 | https://docs.aws.amazon.com/AmazonCloudWatch/latest/logs/cloudwatch_limits_cwl.html | 2026-11-24 | 9: TF/runtime/main.tf:135 (4), embedding-worker:355, neptune:58, batch-runner:341, workflow:403, observability:93 | Yes |
| Log event size | 1,024 KB | same | 2026-11-24 | `model_call` lines | Not measured |
| Retention | 3 days configured; allowed values not read | not read | 2026-11-24 | tfvars:94 | Not verified; applied in Phases 14 and 15 |

## VPC and VPC endpoints

Quotas: https://docs.aws.amazon.com/general/latest/gr/vpc-service.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| VPCs / internet gateways per Region | 5 / 5 | quotas page | 2026-11-24 | 1 / 1, TF/network/main.tf:39, 52 | Yes for this stack; other VPCs in the account not read |
| Subnets per VPC / route tables | 200 / 200 | quotas page | 2026-11-24 | 4 / 2, TF/network/main.tf:57, 66, 74, 86 | Yes |
| Gateway endpoints | 20 per Region; S3 and DynamoDB only; same Region only; no charge | quotas page; https://docs.aws.amazon.com/vpc/latest/privatelink/gateway-endpoints.html | 2026-11-24 | 2, TF/network/main.tf:108, 116 | Yes |
| Interface endpoints per VPC | 50 | quotas page | 2026-11-24 | **none**: S3 Vectors, Secrets Manager, SQS and the model APIs are reached from public subnets over 443 | n/a (cost choice) |
| Rules per security group | 60 inbound, 60 outbound | quotas page | 2026-11-24 | 9 groups, TF/network/main.tf:142 onward | Yes |
| CloudFront prefix list weight | 55 rules, so 5 left in that group | https://docs.aws.amazon.com/vpc/latest/userguide/working-with-aws-managed-prefix-lists.html | 2026-11-24 | ALB group, one inbound rule, TF/network/main.tf:172-178 | Yes (56 would already leave 4; do not add a second CloudFront list) |
| Security groups per interface / per Region | 5 / 2,500 | quotas page | 2026-11-24 | 1 per ECS task | Yes |

## AWS Step Functions (added: the pipeline and batch runner depend on it)

Region: endpoint listed, https://docs.aws.amazon.com/general/latest/gr/step-functions.html. Quotas: https://docs.aws.amazon.com/step-functions/latest/dg/service-quotas.html

| Limit | Value | URL | Read | Used at | Inside? |
|---|---|---|---|---|---|
| Execution time (Standard) | 1 year | quotas page | 2026-11-24 | 9,000 s cap TF/workflow/main.tf:418 and :126 (course 8,940 s, tfvars:82); batch at most 7,200 s per task, TF/batch-runner/main.tf:80 | Yes (enforced) |
| History | 25,000 events | quotas page | 2026-11-24 | 30 s polls: 28 for EMR provisioning (tfvars:89), about 240 for a 2 h batch task (TF/batch-runner/main.tf:88) | Yes by estimate; not counted from a history |
| Input / output | 256 KiB | quotas page | 2026-11-24 | at most 64 args, snapshot at most 64 characters, `scripts/run-bounded-pipeline.sh:250-251` | Yes by estimate |
| Definition size | 1 MB | quotas page | 2026-11-24 | two state machines | Not measured; deployed |
| New accounts | reduced transition quotas, raised by usage | quotas page | 2026-11-24 | n/a | Applied value not verified |

## Model provider limits recorded in the repository (as recorded; not re-read from the providers)

| Provider | Limit as recorded | File:line |
|---|---|---|
| Voyage voyage-4-lite | at most 1,000 inputs and 1M tokens per request; client splits at 1,000 inputs and 1,000,000 UTF-8 bytes | `modules/rag/.../clients/VoyageEmbedder.scala:47-51, 210, 213`; `modules/storage-api/.../api/Embedding.scala:191`; `prompts/models/models-v4.md:45`; `docs/embeddings.md:1709` |
| Voyage | dimensions 256, 512, 1024, 2048 (256 used) | VoyageEmbedder.scala:207; `docs/embeddings.md` section 19.1 |
| Voyage | text at most 8,192 characters per input (project limit) | `modules/core/.../core/SemanticSummaryModel.scala:106`; VoyageEmbedder.scala:89 |
| Voyage | unknown model ID: one text per request | Embedding.scala:197-198 |
| Voyage | **rate limit met live**: attempt 1 almost all HTTP 429; attempt 4 had 224 HTTP 200 and 871 HTTP 429; "very low rate limits to an account without a payment method"; limits raised later. No RPM or TPM number recorded | `docs/agent-runs/phase-14/human-gate-batch-loader-a6.md:14, 22` |
| Voyage | 200 million free tokens per account (not subtracted); $0.02 per M tokens | `prompts/models/models-v4.md` "Price table"; `docs/embeddings.md` section 19.3 |
| Anthropic claude-haiku-5-5 | API version header 2026-10-21; `temperature`, `top_p`, `top_k` each return 400; no assistant prefill | `modules/rag/.../clients/AnthropicLanguageModel.scala` class scaladoc (below line 43) |
| Anthropic | price tier boundary 100K prompt tokens ($0.10/$0.50, above $0.50/$2.50 per M). RPM, TPM, context window and provider maximum output: **not recorded** | `prompts/models/models-v4.md:95` and "Price table" |
| Anthropic | retried: connection failures, 408, 409, 429, 500, 502, 503, 504, 529; not retried: 400, 401, 403, 404, 413 | `prompts/models/models-v4.md:77`; AnthropicLanguageModel.scala:60 |
| Both (client) | 2 retries; `retry-after` honoured up to 20,000 ms; backoff 500 ms doubling to 8,000 ms | `modules/rag/.../clients/Http.scala:122` and the `RetryPolicy` defaults below it; `modules/core/.../config/ConfigModel.scala:475` |
| Project caps | `maxOutputTokens` 1..64,000 ("a contract bound, not a model fact"); deployed 16,000 and 120,000 ms | ConfigModel.scala:421, 477-478; TF/runtime/main.tf:437-442 |
| Project caps | planner 1,000, synthesis 16,000, adjudication 2,048 output tokens; 3 model attempts | `modules/rag/.../runtime/RagSettings.scala:259-261, 269`; `modules/rag/.../llm/AdjudicationRequests.scala:40` |
| Project caps | 4 concurrent model calls; 12,000-token context budget | tfvars:54, 57 |
| Bedrock (optional, off) | quotas recorded as 0 in the course account; never called live | `prompts/models/models-v4.md` "Bedrock"; tfvars:62 |

The header of `models-v4.md` and `docs/embeddings.md` section 19 ("Nothing ... has been called live") is superseded by Phases 14 to 16 (common rule 8).

```text
STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P17-WO-02, verified service limits and us-east-1 availability from public AWS documentation plus code-enforced limits and recorded provider limits (evidence only)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
 - Bash, read-only: cat, sed -n, grep, ls, find, wc, date, tail, jq (one saved tool result), git rev-parse HEAD, git status --short, git log, git stash list, git worktree list. Not every command's exit status was recorded individually.
 - Failed or partial: the first two cat commands for the work-order files (the first call exit 1; files not created yet); five greps ended "no matches found" because zsh globbed an unquoted --include (two were compound commands at the start; three were rerun quoted); one grep pattern held $(...) in double quotes, so the shell tried to run "and|or|in|eq|gte|lte" ("command not found", no effect) and the pattern was not the intended one.
 - aws-docs MCP: read_documentation, read_sections, search_table, search_documentation. Four calls returned an error or no row (secretsmanager.html, a KMS row search, two section-title misses); replaced by other pages where possible.
 - No terraform, sbt, Docker, script or AWS CLI command.
TEST RESULTS: not run (no file change; rule 4)
VALIDATION RESULTS: no Terraform change, so no fmt, validate, plan or scan; no plan means no cost estimate and no destroyed or replaced resources. git status --short for infra, scripts and modules: empty.
ASSUMPTIONS:
 1. Documentation defaults stand in for applied quotas.
 2. "Ran on AWS" statements rest on docs/experiments.md and Phase 14/15 records; raw AWS output was not re-checked.
 3. The vCPU and Step Functions history figures are my arithmetic from configuration.
 4. Elided paths (modules/x/.../File.scala) are under src/main/scala/org/scholarchain/<module package>.
RISKS:
 - Guard or permission blocks: none.
 - Order of work: I started before the work-order files existed and used prompt.md and the task message; on the coordinator's note I read both files and followed them. Before that, several Bash calls were compound (rule 6 asks for one plain command). Nothing was written.
 - Some long pages were read in part, so a limit not listed here may exist. Line numbers are at ad262f3; a few cite a block rather than the exact line.
 - Findings 1, 2, 3, 6, 7 and 8 are known limitations. ServiceLimits.scala and docs/storage.md section 11 state the CLASSIC S3 Vectors values without naming the mode.
MANUAL ACTION REQUIRED: only before a redeploy, the human reads the applied EC2 Standard vCPU and Fargate On-Demand vCPU quotas and the AZ IDs of us-east-1a and us-east-1b.
BLOCKED-ON OWNER: none for this work order. Optional later corrections: storage-engineer (ServiceLimits.scala scaladoc: index mode, ENHANCED values, 100 filter constraints); documentation-engineer (docs/storage.md section 11, FIFO now documented).
BLOCKED-ON EVIDENCE: applied account quotas; AZ name-to-ID mapping; S3 Vectors index mode of the former indexes; Neptune class availability per Region from a documentation page; CloudWatch alarm and dashboard count limits; current Anthropic and Voyage rate limits.
NEXT GATE: orchestrator saves this as verification/service-limits-evidence.md; documentation-engineer writes docs/service-limits.md; code-reviewer (P17-WO-08).
```
