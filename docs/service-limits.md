# Service limits and Region availability

The AWS and model-provider limits that ScholarChain's implementation depends on, with their source, where the repository meets them, and how.

Everything here comes from the [limits evidence file][ev] (`infra-engineer`, P17-WO-02, read 2026-11-24 at commit `ad262f3`). Code lines were re-read for this page. No AWS API was called for the evidence or for this page.

## 1. How to read this page

- **Documented values are defaults.** They come from public AWS documentation. The quotas applied to the course account were not read, so they are **not verified** (section 5).
- **Nothing is deployed now.** The stack was removed on 2026-11-23 ([runbook](runbook.md)). "Ran on AWS" means an archived Phase 14 or 15 run with real data.
- **Optional parts not used:** OpenSearch was not built ([experiments, section 6][exp-lim], item 9). Bedrock is off ([course.tfvars:62][tfvars]).
- Source links show the file and line; every link target is the full repository path.

The last column of each table in section 4 says whether the implementation is inside the documented default, and what keeps it there:

| Label | Meaning |
|---|---|
| **code** | application code refuses a larger value |
| **Terraform** or **script** | a Terraform condition or a shell script refuses a larger value |
| **config** | only the configured value is below the limit; nothing refuses a larger one |
| **not verified** | neither shown nor refuted |

## 2. Region and availability

One Region is used: `us-east-1` ([course.tfvars:7][tfvars]). Terraform refuses any other ([variables.tf:20][vars]). The availability zones are pinned by name, `us-east-1a` and `us-east-1b` ([course.tfvars:18][tfvars]).

| Service | us-east-1, as documented (read 2026-11-24) | Ran on AWS in this project | Exception, or not verified |
|---|---|---|---|
| S3 | [endpoint listed][s3-gr] | yes: 15,407 objects written in B4 ([experiments][exp-b]) | none found |
| EMR 7.12.0 on m6g.xlarge | [EMR endpoint listed][emr-gr]; [m6g.xlarge supported in us-east-1][emr-types] | yes ([experiments, 2.3][exp-cmp]) | per-Region availability of release 7.12.0 was not found on a page; it rests on the runs |
| Neptune 1.4.8.1 | [Region listed][nep-lim]; engine ["deploys to all Regions"][nep-eng] | yes ([experiments, 2.3][exp-cmp]) | instance classes per Region **not verified from documentation** (the page refers to pricing); db.t4g.medium and db.r6g.large both ran |
| DynamoDB | [endpoint listed][ddb-gr] | yes: 975,287 items written in B4 ([experiments][exp-b]) | none found |
| S3 Vectors | [Region listed][s3v-reg], `s3vectors.us-east-1.api.aws` | yes: 10,000 vectors, the project cap ([experiments, section 6][exp-lim], item 6) | index mode **not read** (finding 3) |
| SQS | [endpoint listed][sqs-gr] | yes ([experiments, 2.7][exp-f]) | none found |
| ECS on Fargate, Linux ARM64 | [Region listed][fargate-reg] | yes ([experiments, 2.5][exp-d]) | **ARM64 excludes AZ ID `use1-az3`** ([page][ecs-arm]); AZ IDs **not verified** (finding 4) |
| Application Load Balancer | [endpoint listed][elb-gr] | yes ([Phase 14 deployment][dep14]) | none found |
| CloudFront (global), VPC origin | [us-east-1 listed][cf-vpc] | yes ([Phase 14 deployment][dep14]) | **VPC origins exclude AZ ID `use1-az3`**; AZ IDs **not verified** (finding 4) |
| Secrets Manager | [endpoint listed][asm-gr] | yes ([Phase 14 deployment][dep14]) | none found |
| KMS | [endpoint listed][kms-gr] | AWS managed and AWS owned keys only; no customer managed key | none found |
| CloudWatch and Logs | [endpoint listed][cw-gr] | yes ([experiments, 2.5][exp-d]) | some count limits not verified (section 4.10) |
| VPC gateway endpoints | [S3 and DynamoDB, same Region only][vpc-gw] | yes: both endpoints are in the deployed state ([Phase 14 plan log][planlog], lines 78 and 79) | no interface endpoint is used |
| Step Functions | [endpoint listed][sfn-gr] | yes ([experiments, section 3][exp-el]) | applied transition quota not verified |

## 3. Findings that limit the implementation

These are the eight findings of the [evidence file][ev]. They are limitations of the release. No code was changed for them (decision D2 of the [Phase 17 prompt][prompt]).

1. **EC2: the documented default is below what EMR needs.** The default "Running On-Demand Standard" quota is **5 vCPU**. An m6g.xlarge has 4 vCPU, so fixed mode (2 nodes) needs 8 and managed mode (3 nodes) needs 12. Both modes completed on AWS ([experiments, 2.3][exp-cmp], lines 264 to 267), so the applied quota was evidently at least 12 at the time. That is an inference; the quota was never read. In a new account the same configuration may be refused.

2. **Fargate: the default is 6 vCPU, and nothing caps the total.** If everything ran at once, the configuration would need 7.0 vCPU: 3 API tasks at 0.25, 1 embedding worker at 0.25, the loader at 2, entity resolution at 4 ([course.tfvars:33, 36][tfvars], [variables.tf:157][vars], [runtime/main.tf:511-513][tf-run]). That is **outside the default**. With one batch task at a time the peak is 5.0, or 5.75 during a rolling API deployment, which is inside. Nothing found in `run-batch-task.sh` refuses a second batch task; [line 389][rbt] only refuses a second task for the same record. Phase 15 already recorded ["Fargate vCPU quota not checked"][wo39] (line 12).

3. **S3 Vectors: the code uses CLASSIC metadata limits, and the index mode was not read.** Vector buckets created on or after 2026-09-30 default to `ENHANCED` and cannot use `CLASSIC` ([indexes page][s3v-idx]). The first recorded course deployments are of 2026-11-19 ([report][dep14]), so by that rule the indexes were ENHANCED. That is an inference. ENHANCED allows 100 KB of metadata, 40 KB of it filterable. The code enforces the stricter CLASSIC values, 40 KB and 2 KB ([ServiceLimits.scala:46, 49][sl]), so writes stay inside either way. The open part is queries: ENHANCED allows at most **100 filter constraints per query**, and no code checks that. The filter lists the resolved researchers ([EvidenceBuilder.scala:41, 60][eb]); the upper bound of that list was not verified.

4. **Availability zone exception.** Fargate ARM64 and CloudFront VPC origins both exclude AZ ID `use1-az3`. The repository pins zone *names*, and the name-to-ID mapping differs per account. The mapping was not read. A stack ran in Phases 14 and 15 with these names, but another account may map one of them to `use1-az3`.

5. **Neptune queue order: closed on paper, not exercised.** [storage.md section 11][st11] still lists "whether Neptune runs queued loads first in, first out" as unverified. The [loader page][nep-load] now states that the order is FIFO. The order of listed jobs that are *not* queued is still not documented.

6. **Neptune out of memory: a negative result.** Experiment B's bulk loads FAILED on db.t4g.medium. B4's own passes kept no error text; the later diagnostic pass recorded `OUT_OF_MEMORY_ERROR` for one nodes load (Researcher file of 86,395 rows), and the relationships load ended `LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED`. B loaded only in a separate follow-up run, after the class (db.r6g.large) and parallelism LOW changed together, so the fix cannot be attributed to either ([experiments, 2.2][exp-b]; [failure steps][b4d]; [rerun ledger][b4r]; [incident record][inc]). The committed class is back to db.t4g.medium ([course.tfvars:68][tfvars]). **A load of B's size on db.t4g.medium at LOW, the committed setting, was never tested, so a redeploy as committed should not be relied on to hold one.** AWS documents no size limit; it advises scaling the writer up for a load and down afterwards ([page][nep-opt]).

7. **`vectorLimit` accepts more than the adapter can return.** The API accepts up to 10,000 ([QueryCommand.scala:295, 329][qc]). The adapter reads at most 10 pages ([S3VectorsIndex.scala:42, 232][s3v]) and AWS returns at most 100 results per page, so about 1,000. No query reaches this today, because `rag` caps the search at 64 ([SemanticContext.scala:142][sc], [EvidenceBuilder.scala:103][eb]).

8. **EMR step text length is not checked.** AWS allows 10,240 characters in total per step. The workflow limits the argument count to 64 ([run-bounded-pipeline.sh:251][rbp]), not the total length, and the length was not measured. The archived steps ran.

## 4. Limits per service

The limits that matter to the implementation are kept here. The rest (for example load balancers per Region, CloudFront request rate, RDS shared quotas) are in the [evidence file][ev]. Every linked AWS page was read on **2026-11-24**.

### 4.1 Amazon S3

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Buckets per account | 10,000 | [endpoints and quotas][s3-gr] | 7 buckets, [data-lake/main.tf:28, 60][tf-dl] | yes, config |
| Object key | 1,024 bytes | [object keys][s3-keys] | [ServiceLimits.scala:104][sl], [ObjectStore.scala:26][os] | yes, code |
| Single PUT | 5 GB | [upload objects][s3-up] | [S3ObjectStore.scala:114][s3os]; loader file limit 1 GiB, [LoadModel.scala:801][lm] | loader input: yes, code. The PUT call itself has no size check |
| Request rate per prefix | at least 3,500 writes and 11,000 reads per second | [performance][s3-perf] | no limiter found | not measured |

Project limit, not AWS: entity resolution reads at most heap / 8, with a ceiling of 2,147,483,639 bytes ([EntityResolutionJob.scala:686-713][erj], code). Experiment B read about 58 % of it ([record][b2gate], line 18). `docs/experiments.md` gives two close input sizes for B: 1,249,222,210 bytes read (line 154) and 1,249,220,325 as the sum of `er.inputBytes` (line 241). Both are 58 %.

### 4.2 Amazon EMR and EC2

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Release 7.12.0 | released 2025-11-21; standard support to 2027-11-21 | [release page][emr-rel] | [course.tfvars:84][tfvars] | yes, config |
| On-Demand Standard vCPU | **5** (adjustable) | [EC2 On-Demand][ec2-od] | 2 nodes = 8, 3 nodes = 12; node cap 3 in [workflow/main.tf:106, 116][tf-wf] | **outside the default** (finding 1); node count: Terraform |
| Instances per group | 2,000 | [quotas][emr-gr] | fleets, not groups; node cap 3, [run-bounded-pipeline.sh:228][rbp] | yes, script |
| Instance fleets | one per node type; up to 5 types each (30 with an allocation strategy) | [instance fleets][emr-fleet] | one type each, [workflow/main.tf:551-552][tf-wf] | yes, config |
| Fleet target | Spot or On-Demand above 0 | [API][emr-fleetapi] | [workflow/main.tf:42-45, 551-557][tf-wf] | yes, config. **Broken once:** a Spot-only task fleet at target 0 was refused, then removed |
| Managed scaling | supported in us-east-1 from 5.30.0 / 6.1.0; YARN only | [managed scaling][emr-ms] | core 1 to 2, [workflow/main.tf:573-580][tf-wf] | yes; 2 to 3 nodes seen on AWS ([experiments, section 3][exp-el]) |
| Idle timeout | 1 minute to 7 days | [auto-termination][emr-idle] | 600 s, [course.tfvars:88][tfvars]; 60 to 3,600 in [workflow/main.tf:120][tf-wf] | yes, Terraform |
| Steps per cluster | 256 | [AddJobFlowSteps][emr-steps] | at most 2; concurrency 1, [workflow/main.tf:657][tf-wf] | yes, config |
| Step strings | 10,240 characters in total | [AddJobFlowSteps][emr-steps] | argument count 64, [run-bounded-pipeline.sh:251][rbp] | **not verified** (finding 8) |
| Active clusters | 500 | [quotas][emr-gr] | one per execution, [workflow/main.tf:3][tf-wf] | yes, config; concurrent executions are not bounded by the module |

EMR 7.12.0 bundles Spark 3.5.6 on Scala 2.12.18. The Spark step brings its own Spark 3.5.9 on Scala 2.13 ([workflow/main.tf:445-460][tf-wf]). That is a stated deviation, not a limit.

### 4.3 Amazon Neptune

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Engine 1.4.8.1 | active; released 2026-10-06; 1.5.0.0 and 1.5.0.1 are newer | [engine page][nep-eng] | [course.tfvars:69][tfvars] | yes, config |
| t4g class | medium only; not intended for production; not recommended for performance tests | [instance types][nep-types] | [course.tfvars:68][tfvars] | yes; **a limitation of every Neptune latency number measured on it** |
| Load memory | no documented size limit | [load optimization][nep-opt] | [course.tfvars:64-68][tfvars] | **exceeded in practice** (finding 6) |
| Subnet group | at least 2 AZs; 3 or more recommended | [limits][nep-lim] | 2 private subnets, [network/main.tf:66][tf-net], [neptune/main.tf:31][tf-nep] | yes, config; below the recommendation |
| Access | VPC only, TLS 1.2 | [limits][nep-lim] | IAM authentication, [neptune/main.tf:110][tf-nep] | yes, config |
| Query timeout | 10 to 2,147,483,647 ms; default 120,000; change needs a reboot | [parameters][nep-par] | 5,000 ms, [course.tfvars:101][tfvars], [neptune/main.tf:50][tf-nep] | yes, config |
| HTTP request | below 150 MB for Gremlin and SPARQL; openCypher not stated | [limits][nep-lim] | query text at most 16 KiB, at most 10,000 rows, [Graph.scala:33-34, 48-50][graph] | yes, code; openCypher limit not verified |
| Queued loads | 64, FIFO | [limits][nep-lim], [load API][nep-load] | `queueRequest` true, [NeptuneLoad.scala:482-486][nl] | yes: 2 loads per run ([experiments][exp-b]). The constant at [ServiceLimits.scala:92][sl] is declared but no main code reads it, so nothing enforces 64 |
| Load listing | 1 to 100 per call | [status API][nep-status] | [ServiceLimits.scala:99][sl], [NeptuneGraph.scala:164][ng] | yes, code |
| Load parallelism | HIGH is the AWS default; high values can deadlock a load | [load API][nep-load] | LOW, [LoadModel.scala:629][lm] | yes, config |
| Property or label | 55 MB; no null characters | [limits][nep-lim] | loader CSV | size: yes; null-character check not verified |
| Loader source | S3 bucket in the same Region; SSE-S3 or SSE-KMS | [load API][nep-load] | SSE-S3, [data-lake/main.tf:87][tf-dl]; role, [neptune/main.tf:64-77][tf-nep] | yes, config |

### 4.4 Amazon DynamoDB (on-demand)

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Tables per Region | 2,500 | [quotas][ddb-q] | 19 tables, [dynamodb/main.tf:30-53][tf-ddb] | yes, config |
| Throughput per table | 40,000 read and 40,000 write units per second (adjustable) | [quotas][ddb-q] | on-demand, [dynamodb/main.tf:70][tf-ddb] | yes in Experiment D: no throttle data points ([experiments, 2.5][exp-d]) |
| Item size | 400 KB | [constraints][ddb-c] | [ServiceLimits.scala:78][sl], [LoaderItems.scala:179][li]; audit items at most 300 KiB, [QueryAudit.scala:126][qa] | yes, code |
| Partition key, sort key | 2,048 and 1,024 bytes | [constraints][ddb-c] | [ServiceLimits.scala:81, 84][sl], [LoaderItems.scala:165, 172][li] | yes, code |
| BatchGetItem | 100 items, 16 MB | [constraints][ddb-c] | [ServiceLimits.scala:67, 72][sl], [DynamoKeyValueStore.scala:272][dkv] | 100 items: yes, code. 16 MB: no client check; above it AWS returns the rest as unprocessed keys ([ServiceLimits.scala:69-71][sl]) |
| BatchWriteItem | 25 requests, 16 MB | [constraints][ddb-c] | [ServiceLimits.scala:64, 75][sl], [DynamoKeyValueStore.scala:306-308][dkv] | yes, code |
| Table name | 3 to 255 characters | [constraints][ddb-c] | [ConfigValidator.scala:25][cv] | yes, code |
| Time to live | epoch seconds; deletion within a few days | [TTL][ddb-ttl] | 5 tables, [dynamodb/main.tf:31, 32, 46, 47, 53, 88-91][tf-ddb] | yes, config |
| Query or Scan page, expression size | 1 MB; 4 KB | [constraints][ddb-c] | not traced in code | not verified |

### 4.5 Amazon S3 Vectors

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Dimension | 1 to 4,096, fixed at creation | [limits][s3v-lim], [create index][s3v-create] | 256, [course.tfvars:72][tfvars], [vectors/main.tf:45][tf-vec]; [VectorIndexes.scala:130][vi] | yes, code |
| Distance metric | cosine or euclidean, fixed | [create index][s3v-create] | cosine, [vectors/main.tf:46][tf-vec], [ConfigModel.scala:262][cm] | yes, code |
| Index mode | bucket created on or after 2026-09-30: ENHANCED | [indexes][s3v-idx] | not set in [vectors/main.tf][tf-vec] | **not read** (finding 3) |
| Total metadata | 100 KB ENHANCED, 40 KB CLASSIC | [limits][s3v-lim] | 40 KB, [ServiceLimits.scala:49][sl], [VectorIndexes.scala:291][vi] | yes, code (the stricter value) |
| Filterable metadata | 40 KB ENHANCED, 2 KB CLASSIC | [limits][s3v-lim] | 2 KB, [ServiceLimits.scala:46][sl], [VectorIndexes.scala:228, 289][vi] | yes, code (the stricter value) |
| Metadata keys | 50; 10 non-filterable per index | [limits][s3v-lim] | 4 non-filterable, [vectors/main.tf:28][tf-vec]; [VectorIndexes.scala:211, 214, 268][vi] | yes, code |
| PutVectors | 500 vectors; 20 MiB | [limits][s3v-lim] | count, [S3VectorsIndex.scala:134][s3v]; bytes, [VectorLoad.scala:592-594][vl] | count: yes, code. Bytes: the loader only; the adapter does not check them |
| GetVectors | 100 keys | [limits][s3v-lim] | [S3VectorsIndex.scala:169][s3v], [EmbeddingWorker.scala:347][ew] | yes, code |
| Top-K | 10,000 | [limits][s3v-lim] | [S3VectorsIndex.scala:197][s3v]; configured 30, [course.tfvars:115][tfvars]; cap 64, [SemanticContext.scala:142][sc] | yes, code |
| Results per page | 100 | [limits][s3v-lim] | 10 pages, [S3VectorsIndex.scala:42, 232][s3v] | yes at 64 (finding 7) |
| Filter constraints (ENHANCED) | 100 per query | [limits][s3v-lim], [filtering][s3v-filter] | [EvidenceBuilder.scala:41, 60][eb], [SemanticRetriever.scala:159][sr] | **not enforced, not verified** (finding 3) |
| Write rate per index | 1,000 requests and 2,500 vectors per second | [limits][s3v-lim] | no limiter found | not measured |
| Vector key length | not on the limits page | not found | 1,024 characters, [S3VectorsIndex.scala:141][s3v] | not verified |

### 4.6 Amazon SQS (standard queues)

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Message size | 1 MiB | [message quotas][sqs-m] | 256 KiB, [MessageQueue.scala:93, 134][mq] | yes, code (stricter) |
| Receive batch | 10 | [ReceiveMessage][sqs-rcv] | [MessageQueue.scala:90, 172][mq], [EmbeddingWorker.scala:53][ew] | yes, code |
| Long poll | 20 s | [queue quotas][sqs-q] | [MessageQueue.scala:91, 174][mq], [embedding-worker/main.tf:177][tf-ew] | yes, code |
| Visibility timeout | 0 to 12 h | [message quotas][sqs-m] | 300 s, [course.tfvars:49][tfvars]; [MessageQueue.scala:92, 176][mq]; [variables.tf:246][vars] | yes, code and Terraform |
| Retention | 60 s to 14 days | [message quotas][sqs-m] | queue 4 days, dead-letter queue 14 days, [embedding-worker/main.tf:175, 169][tf-ew] | yes, config |
| Attributes | 10 | [message quotas][sqs-m] | [MessageQueue.scala:94, 136][mq] | yes, code |
| In flight | about 120,000 | [queue quotas][sqs-q] | one worker, [variables.tf:157][vars] | yes, config |

`maxReceiveCount` is 3 ([embedding-worker/main.tf:180][tf-ew]); no documented bound for it was read. The scaladoc at [MessageQueue.scala:85][mq] calls the 256 KiB body limit "long-standing"; the documented maximum is now 1 MiB, so the code is stricter than AWS.

### 4.7 ECS on Fargate, load balancer, CloudFront

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Fargate On-Demand vCPU | **6** (adjustable) | [ECS quotas][ecs-q] | [course.tfvars:33, 36][tfvars], [runtime/main.tf:510-513][tf-run] | **inside with one batch task at a time, outside if everything runs** (finding 2) |
| ARM64 | Linux, platform 1.4.0 or later; not in `use1-az3` | [ARM64][ecs-arm] | [course.tfvars:42, 18][tfvars] | AZ IDs not verified (finding 4) |
| Task sizes | 0.25 vCPU: 0.5 to 2 GB; 2 vCPU: 4 to 16 GB; 4 vCPU: 8 to 30 GB | [task sizes][ecs-size] | API 256/1024, loader 2048/16384, worker 256/1024, entity resolution 4096/30720, [runtime/main.tf:511-513][tf-run] | yes; loader and entity resolution use the largest memory of their row |
| Ephemeral storage | 20 GiB default | [task storage][ecs-stor] | default, [runtime/main.tf:545, 588][tf-run] | usage not measured |
| Task definition | 64 KB | [ECS quotas][ecs-q] | [runtime/main.tf:531, 573][tf-run] | size not measured; registered on AWS |
| Tasks per service | 5,000 | [ECS quotas][ecs-q] | at most 3, [runtime/main.tf:810][tf-run], [variables.tf:149][vars] | yes, Terraform |
| ALB targets per group | 1,000 | [ALB quotas][alb-q] | 3, or 6 in a rolling deployment, [runtime/main.tf:771][tf-run] | yes, config |
| ALB single header | 16 K | [ALB quotas][alb-q] | bearer token at most 4,096 characters, [Auth.scala:65][auth] | yes, code |
| ALB idle timeout | range not read | not read | 60 s, [runtime/main.tf:629][tf-run] | range not verified |
| CloudFront VPC origins | 25 per account; not in `use1-az3` | [quotas][cf-q], [VPC origins][cf-vpc] | 1, [runtime/main.tf:689][tf-run] | count: yes, config; AZ IDs not verified |
| CloudFront origin timeout | 1 to 120 s | [quotas][cf-q] | 30 s, [runtime/main.tf:723][tf-run]; API deadline 15 s, below 30 s by [variables.tf:311][vars] | yes, Terraform |

**Late fix P10-LATE-01 (2026-11-28; deployed only in the Phase 17 redeploy).** The table above is of the two-service shape that ran on AWS in Phases 14 and 15, and its line citations are to `runtime/main.tf` and `course.tfvars` as committed at `0571b51`; the uncommitted late fix moves some of those lines. It adds a third ECS service, `graph`, with its own target group and an ALB listener rule for `/v1/graph/*` ([runtime/main.tf][tf-run], resources `aws_ecs_service.graph`, `aws_lb_target_group.graph`, `aws_lb_listener_rule.graph`). Course values: 0.25 vCPU and 1 GB ARM64 per task (inside the 0.25 vCPU row of task sizes), 1 to 2 tasks, at most 3 by variable check ([course.tfvars][tfvars]; [infra report][p10l01b]). So the Fargate figures of finding 2 rise by up to 0.5 vCPU at two graph tasks (derived: 7.5 if everything runs at once); a rolling deployment of the graph service was not counted. Tasks per service and ALB targets per group stay far below their quotas. The shape was planned against the account and applied once, in the Phase 17 redeploy of 2026-11-29 (full plan 247 creates, destructive 0, [plan record](agent-runs/phase-17/verification/p17-redeploy/plan-full-188caf2/course-188caf218b81-infra-20261129T093400Z.plan-record.json)). Peak tasks in that window, from Experiment G: API 3 and graph 1 ([summary](agent-runs/phase-17/verification/experiments/p17-g-elasticity-r1/raw-run-01/summary.json), LiveTaskCount); no quota error is recorded in the [run log](agent-runs/phase-17/run-status.md). A reading of the applied quota values before the redeploy is not recorded ([redeploy plan](agent-runs/phase-17/redeploy-plan.md), section 1).

Project limit, not AWS: the API refuses a request body above 64 KiB by default (1 KiB to 1 MiB configurable, [ServiceSettings.scala:121, 188][ss], code).

### 4.8 Secrets Manager and KMS

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Secret value | 65,536 bytes | [quotas][asm-q] | API token at most 4,096 characters, [Auth.scala:65][auth] | yes, code |
| Secrets per Region | 500,000 | [quotas][asm-q] | 3 entries, metadata only, [identity/main.tf:57][tf-id] | yes, config |
| GetSecretValue | 10,000 per second | [quotas][asm-q] | API token refresh 300 s, [Auth.scala:254][auth]; model keys once per process | yes |
| Customer managed keys | 100,000 per Region | [KMS resources][kms-res] | **none created** | yes |
| Symmetric requests | 100,000 per second in us-east-1; AWS owned keys do not count | [KMS requests][kms-req] | AWS managed keys for Neptune ([neptune/main.tf:109][tf-nep]) and Secrets Manager | yes |

### 4.9 VPC

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| VPCs, internet gateways per Region | 5 and 5 | [VPC quotas][vpc-q] | 1 and 1, [network/main.tf:39, 52][tf-net] | yes for this stack; other VPCs in the account were not read |
| Gateway endpoints | 20 per Region | [VPC quotas][vpc-q] | 2, [network/main.tf:108, 116][tf-net] | yes, config |
| Interface endpoints | 50 per VPC | [VPC quotas][vpc-q] | **none**, a cost choice: S3 Vectors, Secrets Manager, SQS and the model APIs are reached over 443 from public subnets | not applicable |
| Rules per security group | 60 in, 60 out | [VPC quotas][vpc-q] | 9 groups, [network/main.tf:142][tf-net] onward | yes, config |
| CloudFront prefix list weight | 55 rules | [managed prefix lists][vpc-pl] | one rule in the ALB group, [network/main.tf:172-178][tf-net] | yes, config; do not add a second CloudFront list to that group |

### 4.10 CloudWatch and Step Functions

| Limit | Documented value | Documentation, read 2026-11-24 | Used at | Inside, and how |
|---|---|---|---|---|
| Metrics per metric-math alarm | 10 | [alarm limits][cw-alarm] | 2, [embedding-worker/main.tf:577, 631][tf-ew] | yes, config |
| Standard alarms per Region | not found | [quotas page searched][cw-q] | 12: [observability/main.tf:342-371][tf-obs] (8) and [embedding-worker/main.tf:577, 614, 631, 669][tf-ew] (4); Auto Scaling adds its own | not verified |
| Dashboards | name 255 characters; count not read | [PutDashboard][cw-dash] | 3, [observability/main.tf:324, 329, 334][tf-obs] | name: yes; count not verified |
| Log retention | allowed values not read | not read | 3 days, [course.tfvars:94][tfvars] | not verified; applied on AWS |
| Step Functions execution | 1 year | [quotas][sfn-q] | 9,000 s cap, [workflow/main.tf:126, 418][tf-wf]; batch at most 7,200 s per task, [batch-runner/main.tf:80][tf-br] | yes, Terraform |
| Step Functions history | 25,000 events | [quotas][sfn-q] | polls every 30 s, [workflow/main.tf:409][tf-wf], [batch-runner/main.tf:88][tf-br] | yes by estimate; not counted from a history |
| Step Functions input | 256 KiB | [quotas][sfn-q] | 64 arguments, 64-character snapshot, [run-bounded-pipeline.sh:250-251][rbp] | yes by estimate |
| New accounts | reduced transition quotas | [quotas][sfn-q] | not applicable | applied value not verified |

## 5. Defaults, and what the human should read before a redeploy

Every value in section 4 is a documented default. An account can have a lower or higher applied quota. These applied values were **never read**:

| Read before a redeploy | Why | Needed |
|---|---|---|
| Applied EC2 Running On-Demand Standard vCPU quota | default 5 is below EMR's need (finding 1) | at least 8 for fixed mode, 12 for managed mode |
| Applied Fargate On-Demand vCPU quota | default 6; nothing caps the total (finding 2) | at least 5.75 with one batch task at a time; 7.0 if everything runs at once (two-service shape; the graph service of P10-LATE-01 adds up to 0.5, section 4.7) |
| AZ IDs behind `us-east-1a` and `us-east-1b` | `use1-az3` is excluded twice (finding 4) | neither zone is `use1-az3` |
| Neptune instance class for the planned data size | B's loads FAILED on db.t4g.medium; one nodes load recorded `OUT_OF_MEMORY_ERROR` (finding 6) | A's scale fitted db.t4g.medium; B's loaded after the class (db.r6g.large) and LOW parallelism changed together, so the fix cannot be attributed to either |
| VPCs already in us-east-1 | default 5 | room for one more |
| Step Functions transition quota | reduced in new accounts | not estimated |
| Index mode of the new S3 Vectors indexes, after creation | decides the 100-constraint rule (finding 3) | recorded, not assumed |
| Provider rate limits for the Voyage and Anthropic accounts | a Voyage limit was met live (section 6) | no number is recorded here |

Reading these is the human's action with read-only access; no agent made these calls (decision D1 of the [Phase 17 prompt][prompt]). The first three come from the evidence file's manual action. The other five restate its "not verified" rows.

## 6. Model provider limits (as recorded, not re-read)

These values are recorded in the repository. **They were not re-read from the providers for Phase 17.** Each row cites the recording file.

| Provider | Limit as recorded | Recorded at |
|---|---|---|
| Voyage `voyage-4-lite` | at most 1,000 inputs and 1M tokens per request; the client splits at 1,000 inputs and 1,000,000 bytes | [VoyageEmbedder.scala:47-51, 210, 213][ve]; [Embedding.scala:191][emb]; [models-v4.md][m4] line 45 |
| Voyage | dimensions 256, 512, 1,024, 2,048; 256 used | [VoyageEmbedder.scala:207][ve] |
| Voyage | **rate limit met live.** Attempt 1: almost all calls HTTP 429. Attempt 4: 224 HTTP 200 and 871 HTTP 429. The human then saw higher limits in the dashboard. **No requests- or tokens-per-minute number is recorded** | [Phase 14 record][a6], lines 14 and 22 |
| Voyage | 200 million free tokens per account (not subtracted in estimates); $0.02 per million tokens | [models-v4.md][m4], "Price table" |
| Anthropic `claude-haiku-5-5` | API version header 2026-10-21; `temperature`, `top_p`, `top_k` return 400; no assistant prefill | [AnthropicLanguageModel.scala:47-50][alm] |
| Anthropic | price tier boundary 100K prompt tokens ($0.10 / $0.50 per million below, $0.50 / $2.50 above). **Rate limits, context window and provider maximum output: not recorded** | [models-v4.md][m4] line 95 and "Price table" |
| Anthropic | retried: connection failures, 408, 409, 429, 500, 502, 503, 504, 529 | [models-v4.md][m4] line 77 |
| Bedrock (optional, off) | quotas recorded as 0 in the course account; never called live | [models-v4.md][m4] line 55; [course.tfvars:62][tfvars] |

Limits the project sets on itself, all in code or configuration:

| Project limit | Value | Where |
|---|---|---|
| Retries | 2; `retry-after` honoured up to 20,000 ms; backoff 500 ms doubling to 8,000 ms | [Http.scala:135-140][http]; [ConfigModel.scala:475][cm] |
| Text per embedding input | 8,192 characters | [SemanticSummaryModel.scala:106][ssm]; [VoyageEmbedder.scala:89][ve] |
| Unknown embedding model | one text per request | [Embedding.scala:197-198][emb] |
| `maxOutputTokens` | 1 to 64,000 ("a contract bound, not a model fact"); deployed 16,000 with a 120,000 ms timeout | [ConfigModel.scala:421, 477][cm]; [runtime/main.tf:437-442][tf-run] |
| Output tokens per stage | planner 1,000; synthesis 16,000; adjudication 2,048 | [RagSettings.scala:260-261][rs]; [AdjudicationRequests.scala:40][ar] |
| Model attempts | 3 | [RagSettings.scala:259, 269][rs] |
| Concurrency and context | 4 concurrent model calls; 12,000-token context budget | [course.tfvars:54, 57][tfvars] |

## 7. Differences from other documents

[storage.md section 11][st11] records the Phase 7 reading of 2026-11-12. It is not edited here.

| Topic | storage.md section 11 | This page (read 2026-11-24) |
|---|---|---|
| Neptune queued loads | FIFO order unverified | documented as FIFO (finding 5) |
| S3 Vectors metadata | 40 KB total, 2 KB filterable, no mode named | those are the CLASSIC values; ENHANCED is 100 KB and 40 KB (finding 3) |
| S3 Vectors filter constraints | not listed | 100 per query on ENHANCED. The [Phase 7 capture][p7] had recorded it; section 11 left it out |
| S3 Vectors Top-K and results per page | not listed | 10,000 and 100 |
| ListVectors page, Neptune load modes, duplicate-ID rules, line endings | listed | not in the 2026-11-24 evidence, so not repeated; they rest on the 2026-11-12 reading |

Also noted:

- [ServiceLimits.scala:94-98][sl] says the `GET /loader` limit was not captured through the documentation server. The evidence of 2026-11-24 read it: 1 to 100, default 100. The comment is stale; the value is right.
- The [evidence file][ev] is kept unchanged. Four of its points read differently here: its "enforced" for BatchGetItem holds for the 100 items, not for the 16 MB; its `LM:800` is line 801 of `LoadModel.scala`; its "S3 Vectors changed since the Phase 7 capture" is narrower (the capture of 2026-11-12 is later than the 2026-09-30 rule and already had the ENHANCED filter limit); and its record citation for B's input holds only "about 58 %", so the byte counts are cited from `docs/experiments.md`.

<!-- evidence and project documents -->
[ev]: agent-runs/phase-17/verification/service-limits-evidence.md
[prompt]: agent-runs/phase-17/prompt.md
[exp-b]: experiments.md#22-experiment-b-hadoop-and-spark-burst-about-50000-works-managed-emr-up-to-3-nodes
[exp-cmp]: experiments.md#23-scale-comparison-a-vs-b
[exp-d]: experiments.md#25-experiment-d-query-load-1-3-5-and-10-clients
[exp-f]: experiments.md#27-experiment-f-failure-and-recovery-poison-message
[exp-el]: experiments.md#3-elasticity-the-readme-scaling-table-against-what-was-built-and-shown
[exp-lim]: experiments.md#6-limitations
[st11]: storage.md#11-service-limits
[dep14]: ../reports/deployments/phase-14-course-2026-11-19.md
[planlog]: agent-runs/phase-14/verification/evidence-20261119T130329Z/plans/target/plans/course/course-54260c808ba8-infra-20261119T123549Z.plan.log
[b4d]: agent-runs/phase-15/verification/b4-diagnose/neptune-failure-steps.redacted.json
[b4r]: agent-runs/phase-15/verification/b4-rerun/ledger-after-pass-2.redacted.json
[inc]: incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md
[wo39]: agent-runs/phase-15/agent-reports/P15-WO-39-infra-engineer.md
[b2gate]: agent-runs/phase-15/human-gate-batch-p15-b-er.md
[a6]: agent-runs/phase-14/human-gate-batch-loader-a6.md
[p7]: agent-runs/phase-07/verification/p7-wo-00-service-limits.md
[m4]: ../prompts/models/models-v4.md

<!-- code and configuration -->
[tfvars]: ../infra/terraform/envs/course/course.tfvars
[vars]: ../infra/terraform/envs/course/variables.tf
[tf-br]: ../infra/terraform/modules/batch-runner/main.tf
[tf-ddb]: ../infra/terraform/modules/dynamodb/main.tf
[tf-dl]: ../infra/terraform/modules/data-lake/main.tf
[tf-ew]: ../infra/terraform/modules/embedding-worker/main.tf
[tf-id]: ../infra/terraform/modules/identity/main.tf
[tf-nep]: ../infra/terraform/modules/neptune/main.tf
[tf-net]: ../infra/terraform/modules/network/main.tf
[tf-obs]: ../infra/terraform/modules/observability/main.tf
[tf-run]: ../infra/terraform/modules/runtime/main.tf
[p10l01b]: agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md
[tf-vec]: ../infra/terraform/modules/vectors/main.tf
[tf-wf]: ../infra/terraform/modules/workflow/main.tf
[rbp]: ../scripts/run-bounded-pipeline.sh
[rbt]: ../scripts/run-batch-task.sh
[cm]: ../modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala
[cv]: ../modules/core/src/main/scala/org/scholarchain/core/config/ConfigValidator.scala
[ssm]: ../modules/core/src/main/scala/org/scholarchain/core/SemanticSummaryModel.scala
[sl]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/ServiceLimits.scala
[os]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/ObjectStore.scala
[graph]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/Graph.scala
[mq]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/MessageQueue.scala
[emb]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/Embedding.scala
[vi]: ../modules/storage-api/src/main/scala/org/scholarchain/storage/api/schema/VectorIndexes.scala
[s3os]: ../modules/storage/src/main/scala/org/scholarchain/storage/aws/S3ObjectStore.scala
[s3v]: ../modules/storage/src/main/scala/org/scholarchain/storage/aws/S3VectorsIndex.scala
[dkv]: ../modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoKeyValueStore.scala
[ng]: ../modules/storage/src/main/scala/org/scholarchain/storage/aws/NeptuneGraph.scala
[lm]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/LoadModel.scala
[li]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/LoaderItems.scala
[nl]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/NeptuneLoad.scala
[vl]: ../modules/storage/src/main/scala/org/scholarchain/storage/load/VectorLoad.scala
[sc]: ../modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticContext.scala
[sr]: ../modules/rag/src/main/scala/org/scholarchain/rag/context/SemanticRetriever.scala
[eb]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/EvidenceBuilder.scala
[qa]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryAudit.scala
[rs]: ../modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala
[ew]: ../modules/rag/src/main/scala/org/scholarchain/rag/worker/EmbeddingWorker.scala
[ve]: ../modules/rag/src/main/scala/org/scholarchain/rag/clients/VoyageEmbedder.scala
[alm]: ../modules/rag/src/main/scala/org/scholarchain/rag/clients/AnthropicLanguageModel.scala
[http]: ../modules/rag/src/main/scala/org/scholarchain/rag/clients/Http.scala
[ar]: ../modules/rag/src/main/scala/org/scholarchain/rag/llm/AdjudicationRequests.scala
[auth]: ../modules/services/src/main/scala/org/scholarchain/services/auth/Auth.scala
[ss]: ../modules/services/src/main/scala/org/scholarchain/services/app/ServiceSettings.scala
[qc]: ../modules/services/src/main/scala/org/scholarchain/services/app/QueryCommand.scala
[erj]: ../modules/services/src/main/scala/org/scholarchain/services/batch/EntityResolutionJob.scala

<!-- AWS documentation, read 2026-11-24 through the aws-docs MCP server (P17-WO-02) -->
[s3-gr]: https://docs.aws.amazon.com/general/latest/gr/s3.html
[s3-keys]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/object-keys.html
[s3-up]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/upload-objects.html
[s3-perf]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/optimizing-performance.html
[emr-gr]: https://docs.aws.amazon.com/general/latest/gr/emr.html
[emr-rel]: https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-7120-release.html
[emr-types]: https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-supported-instance-types.html
[emr-fleet]: https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-instance-fleet.html
[emr-fleetapi]: https://docs.aws.amazon.com/emr/latest/APIReference/API_InstanceFleetConfig.html
[emr-ms]: https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-managed-scaling.html
[emr-idle]: https://docs.aws.amazon.com/emr/latest/ManagementGuide/emr-auto-termination-policy.html
[emr-steps]: https://docs.aws.amazon.com/emr/latest/APIReference/API_AddJobFlowSteps.html
[ec2-od]: https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-on-demand-instances.html
[nep-lim]: https://docs.aws.amazon.com/neptune/latest/userguide/limits.html
[nep-eng]: https://docs.aws.amazon.com/neptune/latest/userguide/engine-releases-1.4.8.1.html
[nep-types]: https://docs.aws.amazon.com/neptune/latest/userguide/instance-types.html
[nep-opt]: https://docs.aws.amazon.com/neptune/latest/userguide/bulk-load-optimize.html
[nep-par]: https://docs.aws.amazon.com/neptune/latest/userguide/parameters.html
[nep-load]: https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-load.html
[nep-status]: https://docs.aws.amazon.com/neptune/latest/userguide/load-api-reference-status-requests.html
[ddb-gr]: https://docs.aws.amazon.com/general/latest/gr/ddb.html
[ddb-c]: https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/Constraints.html
[ddb-q]: https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/ServiceQuotas.html
[ddb-ttl]: https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/TTL.html
[s3v-reg]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-regions-quotas.html
[s3v-lim]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-limitations.html
[s3v-create]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-create-index.html
[s3v-idx]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-indexes.html
[s3v-filter]: https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-metadata-filtering.html
[sqs-gr]: https://docs.aws.amazon.com/general/latest/gr/sqs-service.html
[sqs-m]: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/quotas-messages.html
[sqs-q]: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/quotas-queues.html
[sqs-rcv]: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/APIReference/API_ReceiveMessage.html
[fargate-reg]: https://docs.aws.amazon.com/AmazonECS/latest/developerguide/AWS_Fargate-Regions.html
[ecs-arm]: https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs-arm64.html
[ecs-q]: https://docs.aws.amazon.com/general/latest/gr/ecs-service.html
[ecs-size]: https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-tasks-services.html
[ecs-stor]: https://docs.aws.amazon.com/AmazonECS/latest/developerguide/fargate-task-storage.html
[elb-gr]: https://docs.aws.amazon.com/general/latest/gr/elb.html
[alb-q]: https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-limits.html
[cf-q]: https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/cloudfront-limits.html
[cf-vpc]: https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-vpc-origins.html
[asm-gr]: https://docs.aws.amazon.com/general/latest/gr/asm.html
[asm-q]: https://docs.aws.amazon.com/secretsmanager/latest/userguide/reference_limits.html
[kms-gr]: https://docs.aws.amazon.com/general/latest/gr/kms.html
[kms-res]: https://docs.aws.amazon.com/kms/latest/developerguide/resource-limits.html
[kms-req]: https://docs.aws.amazon.com/kms/latest/developerguide/requests-per-second.html
[cw-gr]: https://docs.aws.amazon.com/general/latest/gr/cw_region.html
[cw-q]: https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/cloudwatch_limits.html
[cw-alarm]: https://docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/alarm-limits.html
[cw-dash]: https://docs.aws.amazon.com/AmazonCloudWatch/latest/APIReference/API_PutDashboard.html
[vpc-q]: https://docs.aws.amazon.com/general/latest/gr/vpc-service.html
[vpc-gw]: https://docs.aws.amazon.com/vpc/latest/privatelink/gateway-endpoints.html
[vpc-pl]: https://docs.aws.amazon.com/vpc/latest/userguide/working-with-aws-managed-prefix-lists.html
[sfn-gr]: https://docs.aws.amazon.com/general/latest/gr/step-functions.html
[sfn-q]: https://docs.aws.amazon.com/step-functions/latest/dg/service-quotas.html
