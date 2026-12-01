# ScholarChain architecture

ScholarChain turns bibliographic records into a temporal coauthorship graph and answers collaboration questions from it, with every answer claim tied to stored evidence. This page describes two systems: the **build-time** system (agents, hooks and gates that wrote the repository) and the **runtime** system (the batch pipeline and the query service that the repository deploys). [data-lineage.md](data-lineage.md) follows one record through the runtime.

Each claim is marked with how far it was shown:

| Mark | Meaning |
|---|---|
| **[AWS]** | Shown on the live course stack in us-east-1 with real data, 2026-11-21 to 2026-11-23 ([experiments.md](experiments.md)) |
| **[LOCAL]** | Shown by tests, fixtures or a local run only |
| **[DESIGN]** | Built or configured, but not exercised |
| **[NOT BUILT]** | Optional or planned, and absent |

There is no live stack today. It was torn down on 2026-11-23 (242 resources destroyed) and the Phase 16 model-key store was removed on 2026-11-24 ([experiments.md](experiments.md) section 7; [evaluation.md](evaluation.md)). The Phase 17 redeploy of 2026-11-29 ran the three-service shape below and was torn down on 2026-11-30, "251 destroyed" ([experiments.md](experiments.md) sections 2.8 and 7; [run log](agent-runs/phase-17/run-status.md)).

## 1. Build-time architecture

The main Claude Code session is the **orchestrator**. It holds no role file and does no specialist work. It sends each work order to one of 18 subagents ([`.claude/agents/`](../.claude/agents/)), and the subagents never call one another. The ownership map, routing and escalation rules are in [agents.md](agents.md); this page does not restate them.

```mermaid
flowchart TB
  H["Human architect"] -->|"work order, decisions"| O["Orchestrator (main session)"]
  O -->|"one work order, fresh context"| W["Implementing agents: build, domain, dataset, hadoop, entity-resolution, spark, storage, rag, service, infra, experiment, documentation, dependency"]
  O -->|"work order"| T["test-engineer"]
  O -->|"work order"| R["code-reviewer (no write tools)"]
  W -->|"report contract"| O
  T -->|"report contract"| O
  R -->|"verdict"| O
  W -->|"tool call"| G{"guard-dangerous.sh (PreToolUse)"}
  G -->|"allowed"| REPO["Versioned repository"]
  G -->|"blocked: reported, never rephrased"| O
  REPO --> C["sbt check and scripts/check.sh"]
  C --> O
  O -->|"evidence under docs/agent-runs/phase-NN"| H
  H -->|"human-gate.md, commit.txt"| REPO
  H -->|"signed approval record, then runs it"| A["plan apply, deploy, experiment, cleanup"]
```

| Control | What it does | Where |
|---|---|---|
| One owner per artifact | An agent asked to edit another agent's file declines and names the owner | [agents.md](agents.md), ownership map |
| `guard-dangerous.sh` | Before each tool call: blocks destructive commands, secret reads, constitutional and evidence writes, and writes outside an agent's territory | [hook](../.claude/hooks/guard-dangerous.sh) |
| `format-scala.sh` | After a Scala edit: formats the file | [hook](../.claude/hooks/format-scala.sh) |
| `verify-tests-ran.sh` | Refuses to end a turn when source files are newer than the last passing `sbt check` | [hook](../.claude/hooks/verify-tests-ran.sh) |
| `validate-agent-files.sh` | Checks agent files, tool fences and hook settings | [hook](../.claude/hooks/validate-agent-files.sh) |
| Definition of done | `sbt check`: format, compile, dependency fence, all module tests, meta-build tests (`gateCommands` in [`build.sbt`](../build.sbt)). `scripts/check.sh` adds 12 more steps | Baseline at `ad262f3`: "ALL GATES PASSED (13 steps)" ([log](agent-runs/phase-17/verification/check-baseline-ad262f3.log)) |
| Independent review | `code-reviewer` has no write tools and gives a verdict; no agent approves its own work | `docs/agent-runs/phase-*/reviews/` |
| Human gates | Agents plan. Only the human applied plans, deployed, ran paid experiments and cleaned up, each under a signed record | for example [phase-15](agent-runs/phase-15/human-gate.md) |

**Limits of the controls.** The guard matches text. It is not a sandbox, and the fences cover the file tools better than `Bash`. The known bypasses are listed, not hidden, in [agents.md](agents.md) ("Known gaps"), and the human accepted them in writing. The factory's measured results (blocks, repairs, reproducibility) are section 7 of [evaluation.md](evaluation.md).

## 2. Runtime architecture

### 2.1 Batch path [AWS]

```mermaid
flowchart LR
  SRC["DBLP XML prefix, OpenAlex and Crossref samples, synthetic ORCID"] --> ART[("S3 artifact bucket: staged inputs, sha256 checked")]
  ART --> HAD["EMR: 5 MapReduce jobs"]
  HAD -->|"run directory (SequenceFile)"| ART2[("S3 artifact bucket: out/attempt-n")]
  HAD -->|"phase4-jsonl export"| CUR[("S3 curated: curated/hadoop")]
  CUR --> ER["Fargate task: entity resolution"]
  ER -->|"bounded, optional"| LLM["Claude Haiku 5.5"]
  ER --> CUR2[("S3 curated: curated/entity-resolution")]
  ART2 --> SP["EMR: 13 Spark jobs"]
  CUR2 --> SP
  SP --> GR[("S3 graph: graph/spark")]
  GR --> LD["Fargate task: loader"]
  LD --> NEP[("Neptune")]
  LD --> DDB[("DynamoDB")]
  LD -->|"Voyage embeddings, capped"| VEC[("S3 Vectors")]
  LD --> S3T[("S3: text, reports, staging")]
```

1. **Hadoop** parses, normalises, joins identifiers, expands publication teams into coauthor pairs and blocks match candidates. It makes no identity decision ([module README](../modules/hadoop/README.md)).
2. **Entity resolution** runs as a one-off Fargate task between two EMR executions, so no cluster idles while it works ([infra README](../infra/terraform/README.md)). Exact-identifier conflicts veto a match. Ambiguous pairs may go to the model, at most 100 calls per run in Experiments A and B, and a malformed reply fails closed ([entity-resolution.md](entity-resolution.md)).
3. **Spark** builds canonical researchers, the windowed coauthorship graph and its metrics, then writes files ready for each store ([graph-analytics.md](graph-analytics.md)).
4. **The loader** validates every file, writes each store idempotently and moves the active-run pointer only when the run is COMPLETED ([storage.md](storage.md) sections 5 and 9).

EMR is started by a Step Functions state machine (`scholarchain-course-bounded-pipeline`), which validates its input, picks fixed or managed capacity, runs the steps under time bounds and terminates the cluster on success and on failure; if the execution itself times out, EMR idle auto-termination ends it ([workflow module](../infra/terraform/modules/workflow/main.tf)). Loader and entity-resolution tasks run under a second state machine that stops a task at its deadline ([batch-runner module](../infra/terraform/modules/batch-runner/main.tf)).

A separate SQS queue, dead-letter queue and scale-to-zero ECS worker embed queued text. They served Experiments C and F. The loader embeds its own summaries and does not use the queue.

### 2.2 Query path [AWS]

```mermaid
flowchart TB
  CL["Client with bearer token"] --> CF["CloudFront (HTTPS)"]
  CF -->|"VPC origin"| ALB["Internal ALB"]
  ALB --> API["ECS service: REST API and all runtime agents in one process"]
  subgraph WF["rag-workflow/11, one query"]
    P["1 Planner (model call)"] --> RES["2 Researcher resolver, then coverage check"]
    RES --> M["3 Metrics"]
    RES --> PF["4 Paths and coauthors"]
    RES --> CO["5 Communities, bridges, k-core"]
    RES --> SEM["6 Semantic context"]
    M --> EV["7 Evidence builder"]
    PF --> EV
    CO --> EV
    SEM --> EV
    EV --> SY["8 Synthesis (model call)"]
    SY --> VR["9 Claim verifier (no model)"]
    VR --> AU["10 Audit"]
  end
  API --> P
  RES --- NEP[("Neptune: 9 fixed templates")]
  PF --- NEP
  M --- DDB[("DynamoDB: metrics, support, jobs, audit")]
  CO --- DDB
  SEM --- VEC[("S3 Vectors, text in S3")]
  AU --> DDB
```

The diagram shows data dependencies. The code runs the stages in order, and only those the plan asks for ([runtime-agents.md](runtime-agents.md) section 4). The design rests on four rules:

- **The model never writes a query.** The planner returns a bounded plan over an allowlist. Nine fixed, parameterised openCypher templates read the graph ([runtime-agents.md](runtime-agents.md) section 9).
- **Numbers come from stores, not from the model.** Counts, paths, communities and bridge values are read from Neptune and DynamoDB. Vector hits only explain, and they are kept apart from graph facts ([runtime-agents.md](runtime-agents.md) section 11).
- **Every claim is checked by code.** A claim must be the canonical rendering of assertions that match its cited evidence. Otherwise it is removed, or the answer abstains ([runtime-agents.md](runtime-agents.md) section 12). In the frozen E-r2 run the verifier accepted 41 of 60 claims. All 19 rejections were wording mismatches, and 3 of 24 graph-style questions abstained wrongly ([evaluation.md](evaluation.md) section 5).
- **Slow queries become jobs.** A query past the synchronous deadline (15 s in [`course.tfvars`](../infra/terraform/envs/course/course.tfvars)) returns 202 with a job ID. The job queue is in-process, backed by DynamoDB job and idempotency records ([rest-api.md](rest-api.md) sections 7 and 8).

## 3. Module graph

As declared by `dependsOn` in [`build.sbt`](../build.sbt):

```mermaid
flowchart BT
  hadoop --> core
  entityResolution --> core
  sparkAnalytics --> core
  storageApi --> core
  storage --> core
  storage --> storageApi
  rag --> core
  rag --> storageApi
  services --> core
  services --> rag
  services --> storage
  services --> entityResolution
```

`tests/adversarial` (test only) depends on every module except `storageApi` directly. The batch modules share no code: they exchange files whose records are `core` contracts. `rag` sees only the storage interfaces, so it can be tested without AWS.

**Known difference.** `CLAUDE.md` still says `services -> core, rag`. The code adds `storage` and `entityResolution`, because `services` is the composition root for the HTTP service and the batch entry points. The human accepted the drift until a `CLAUDE.md` amendment is ratified ([phase-13b Part B gate](agent-runs/phase-13b/human-gate-part-b.md), G1). At the time of writing the amendment is not applied. Only `storage` and `rag` declare AWS SDK artifacts; the `httpClientFence` gate step checks the resolved runtime classpaths (one AWS HTTP client).

## 4. Deployed AWS topology

Terraform, one root ([`envs/course`](../infra/terraform/envs/course/)) and 12 modules ([infra README](../infra/terraform/README.md)). Applied, used and destroyed [AWS].

```mermaid
flowchart TB
  NET["Internet"] --> CF["CloudFront"]
  subgraph VPC["VPC 10.40.0.0/16, 2 AZs, no NAT gateway"]
    subgraph PRIV["Private subnets"]
      ALB["Internal ALB"]
      NEP["Neptune writer"]
      EMR["EMR nodes (S3 gateway only)"]
    end
    subgraph PUB["Public subnets (public IP for egress only)"]
      SVC["API service 1 to 3 tasks"]
      WK["Embedding worker 0 to 1"]
      ONE["One-off tasks: loader, embedding, entity resolution"]
    end
    GW["Gateway endpoints: S3, DynamoDB"]
  end
  CF -->|"VPC origin, HTTP 80"| ALB
  ALB --> SVC
  SVC -->|"8182"| NEP
  ONE -->|"8182, loader only"| NEP
  SVC --> EXT["Anthropic, Voyage"]
  SFN["Step Functions: pipeline, batch task"] --> EMR
  SFN --> ONE
  SQS["SQS queue and DLQ"] --> WK
  GW --- DATA[("7 S3 buckets, 19 DynamoDB tables")]
  VEC[("S3 Vectors: 5 indexes")]
  OBS["CloudWatch: 3 dashboards, alarms, logs"]
```

| Area | Deployed shape | Source |
|---|---|---|
| Ingress | CloudFront to an internal ALB through a VPC origin. The hop inside AWS is plain HTTP, so the bearer token crosses it unencrypted (stated deviation) | [infra README](../infra/terraform/README.md), "Deviations" |
| Compute | One ARM64 API service; an embedding worker that starts at 0; one-off tasks; EMR 7.12.0 on m6g.xlarge, at most 3 nodes | [`course.tfvars`](../infra/terraform/envs/course/course.tfvars) |
| Neptune | One writer. A ran on `db.t4g.medium`. B's bulk loads FAILED there (one nodes load recorded `OUT_OF_MEMORY_ERROR`). They completed after the class (`db.r6g.large`) and LOW parallelism changed together, so the fix cannot be attributed to either; the committed class is `db.t4g.medium` again | [experiments.md](experiments.md) section 2.2; [incident record](incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md) |
| Identity | One role per task; each task gets only the secret ARNs it reads; no secret value is in state. Encryption uses AWS-managed keys | [infra README](../infra/terraform/README.md) |
| Cost guards | Two $25 monthly budgets (cost before credits, charges after credits). Alerts as deployed in Phase 15: **$13, $19 and $22**, set by the human in the gitignored `course.local.tfvars`. The committed defaults are $10, $15 and $20, and the Phase 14 full plan used those. Time bounds on every EMR run and batch task | Phase 15 [plan log](agent-runs/phase-15/verification/plan-full-a41ad5c/course-a41ad5c276ce-infra-20261121T135256Z.plan.log) lines 3420 to 3510; [run log](agent-runs/phase-15/run-status.md) line 93; [experiments.md](experiments.md) section 4.3; [`course.tfvars`](../infra/terraform/envs/course/course.tfvars) line 15; Phase 14 [plan log](agent-runs/phase-14/verification/evidence-20261119T130329Z/plans/target/plans/course/course-3b59a0c62740-infra-20261119T044342Z.plan.log) lines 3363 to 3453 |

**Defined in Terraform since 2026-11-28; deployed only in the Phase 17 redeploy [AWS, 2026-11-29].** Late fix P10-LATE-01, made after Phases 15 and 16, adds a third long-running ECS service, `graph` ([runtime module](../infra/terraform/modules/runtime/main.tf), resources `aws_ecs_service.graph`, `aws_lb_listener_rule.graph`, `aws_lb_target_group.graph`). It runs the same services image with `SCHOLARCHAIN_SERVICES_ROLE=graph` and serves only `GET /v1/graph/nodes/{nodeId}`, `GET /v1/graph/nodes/{nodeId}/neighbors` and the probes and metrics; the API task gets `SCHOLARCHAIN_SERVICES_ROLE=api` and no longer serves the graph routes. An ALB listener rule, priority 10, forwards `/v1/graph/*` to the graph target group; the default action stays on the API. Course values: 0.25 vCPU and 1 GB ARM64, 1 to 2 tasks ([`course.tfvars`](../infra/terraform/envs/course/course.tfvars)). Vector retrieval and synthesis stay in the API service. Tested offline (mock-provider Terraform tests and script tests, [infra report](agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md); role tests, [service report](agent-runs/phase-10/agent-reports/P10-LATE-01a-service-engineer.md)). In the Phase 17 redeploy it was planned, applied and smoke-tested on AWS: `services` 1/1, `graph` 1/1 and `embedding-worker` 0/0 ([describe-services](agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt)); smoke step 4b fetched a researcher node through the graph route ([smoke bodies](agent-runs/phase-17/verification/p17-redeploy/live/smoke/)); Experiment G sent it 14,041 requests, all 200, and it did not scale ([experiments.md](experiments.md) section 2.8). The API's 404 for the graph routes is shown by offline tests only. Unless marked Phase 17, the [AWS] marks on this page refer to the two-service shape of Phases 14 and 15. Known limit: the graph task runs under the runtime task role and holds all of the API's grants ([infra README](../infra/terraform/README.md), scaling table).

Optional or planned components:

| Component | State |
|---|---|
| OpenSearch hybrid tier | [NOT BUILT] ([Phase 12 gate](agent-runs/phase-12/human-gate.md)) |
| Separate retriever, ranking and synthesis services | Graph retrieval: its own service since 2026-11-28 (P10-LATE-01, above), [AWS] only in the Phase 17 redeploy. Vector retrieval, ranking and synthesis: [NOT BUILT]: in-process in the API service ([experiments.md](experiments.md) section 6, item 8) |
| Bedrock | [DESIGN]: client tested offline, `enable_bedrock_invoke = false`; Claude and Voyage are called through their own APIs |
| OpenTelemetry, X-Ray | [NOT BUILT]: no such library in [`Dependencies.scala`](../project/Dependencies.scala); see section 6 |
| NAT gateway, WAF, customer-managed KMS keys, remote Terraform state, deletion protection | [NOT BUILT], for cost or course scope ([infra README](../infra/terraform/README.md), "Deviations") |

## 5. Why each technology

| Technology | Why it is here | What it costs or limits |
|---|---|---|
| **Hadoop MapReduce** | The work is record-at-a-time parsing followed by grouping on a key (identifier, work, block). A custom input format keeps XML records whole across splits. The secondary sort lets a block be streamed with at most 500 members in memory; since P04-LATE-02 a `block-size` pre-pass also splits an oversize block into chunk groups of at most the bound before the shuffle ([data-lineage.md](data-lineage.md) section 4.7). Counters and reject files come with the model | Each job reads and writes S3; five jobs took about 4.5 minutes of job time for 10,500 works (A1-r5 job times sum to 269 s, [experiments.md](experiments.md) section 2.1) |
| **Spark (RDD API)** | Components, communities and k-core are fixed-point loops over the same adjacency. Keeping it partitioned in memory avoids one MapReduce job per round | Scala 3 has no Spark product encoders, so the code uses RDDs. EMR's own Spark is Scala 2.12, so the run ships its own Spark 3.5.9 for Scala 2.13 ([infra README](../infra/terraform/README.md), "Spark runtime on EMR") |
| **EMR** | Clusters exist only during a step, and managed scaling adds a node under YARN pressure | Start-up takes minutes; the added node arrived late in B (section 7) |
| **S3** | Immutable, run-keyed files are the contract between modules and the source of truth for text. Create-only writes make reruns safe | No append or rename, hence staged folders and manifests written last |
| **Neptune** | Coauthor, path and neighbour questions are edge traversals with a window filter | The bulk loader is asynchronous. B4's loads FAILED on `db.t4g.medium` (one nodes load recorded `OUT_OF_MEMORY_ERROR`); the later load succeeded after the class and LOW parallelism changed together, so the fix cannot be attributed to either |
| **DynamoDB** | Metrics, edge support, jobs and audit are single-key reads and conditional writes. A lease and ledger need compare-and-set | Each access pattern is designed ahead: one GetItem or one Query per read ([storage.md](storage.md) section 6) |
| **S3 Vectors** | Low-cost durable vectors with metadata filters, no cluster to keep running | Context only, never a source of counts. At most 10,000 vectors were allowed; A loaded 1,000 of 28,976 |
| **Fargate** | The API waits on other services (ECS CPU peaked at 33 % under 10 clients, D); batch tasks run for minutes (A2 379 s, B2 561 s) | Start-up delay on each scale-out; the public-subnet egress deviation |
| **Step Functions** | Bounded, inspectable cloud runs that always stop the cluster or task | Not used for queries, which are in-process |
| **SQS** | A backlog signal to scale on, redelivery and a dead-letter queue | One worker only, because its look-up-then-write assumes one writer |
| **Claude Haiku 5.5, Voyage** | Understand a question; phrase verified facts; adjudicate ambiguous pairs; embed short text | Non-deterministic, so every output is schema-checked and verified by code |
| **Terraform** | The whole stack can be reviewed as a plan and removed | Local state in this course setup |

## 6. Run, query and trace identifiers; observability

| ID | Form | Derived from | Answers |
|---|---|---|---|
| Run ID | `run-<32 hex>` | job name, code version, input digest, configuration digest, attempt; no clock ([`StableIds.scala`](../modules/core/src/main/scala/org/scholarchain/core/StableIds.scala)) | Which code, inputs and settings made this record? |
| Work, mention, researcher, edge | `doi:…`, `am-v1:…`, `scid-v1:…`, `coedge-v1:…` | content and policy version, same file | Is this the same thing in another run? |
| Query ID, job ID | `qry-…`; `job-` plus the same body | epoch milliseconds, then a hash of session, question and time ([`CollaborationWorkflow.scala`](../modules/rag/src/main/scala/org/scholarchain/rag/runtime/CollaborationWorkflow.scala) line 941) | Which request? |
| Query run ID | `run-<32 hex>` | workflow version; session, query ID and question; settings and model-client digest (same file, lines 254 to 266) | Which rules and client answered it? |
| Bundle, evidence | `eb-…`, `ev-<type>-…` | content hashes | What does this claim rest on? |
| Request ID, trace ID | `req-<32 hex>`, `trace-<32 hex>` | `X-Request-Id`, W3C `traceparent` or `X-Trace-Id`, else generated | Which HTTP call? |

- **From an answer to its run.** `GET /v1/explain/{queryId}` returns the plan, stages with latency, graph templates, prompts with sha256, models, rule versions, the active Spark run and the claim verdicts. Hidden model reasoning is neither recorded nor returned. A full example is in [data-lineage.md](data-lineage.md).
- **Trace IDs stop at HTTP.** They are in response headers, error bodies and the JSON access log ([rest-api.md](rest-api.md) section 3). The `rag` module holds no trace ID, so the audit record is found by query ID, not by trace ID. This is correlation, not distributed tracing.
- **Logs.** Each model request writes a `model_call` record (provider, model, tokens, estimated cost, outcome; [schema](../prompts/schemas/model-call-log-v2.schema.json)). Each batch task ends with one `batch_run` summary. Each vector query writes a `vector_call` event.
- **Metrics.** `GET /metrics` serves Prometheus text ([rest-api.md](rest-api.md) section 12). Three CloudWatch dashboards and eight alarms cover API errors and p95 latency, unhealthy targets, ECS CPU and memory, Neptune CPU and failed or timed-out pipelines ([observability module](../infra/terraform/modules/observability/main.tf)); four more alarms drive the embedding worker. Those counts are of the Phase 14 and 15 stacks. P10-LATE-01 (2026-11-28, deployed in the Phase 17 redeploy) adds three alarms for the graph service in Terraform: `graph-latency-p95` (runtime module) and `graph-ecs-cpu` and `graph-ecs-memory` (observability module) ([infra report](agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md)).
- **Batch evidence.** Every Hadoop, entity-resolution, Spark and loader run writes a manifest with inputs (sha256), versions, configuration and counters.

## 7. What scales, on which signal, and what was measured

| Component | Signal and bounds | Measured [AWS] |
|---|---|---|
| EMR | Managed scaling on YARN load; core 1 to 2, at most 3 nodes | **B1** scaled 2 to 3 and back to 2 (both attempt 7 and 8). **B3** scaled 2 to 3 with no scale-in before the end. A was fixed at 2 nodes |
| Embedding worker | Queue depth: start at 1 message, stop after 5 empty minutes; 0 to 1 | **C-r2, C-r3, F**: 0 to 1 to 0. 300 messages drained in 291.9 s and 267.0 s. Never more than one worker |
| Graph retrieval service (P10-LATE-01, 2026-11-28) | ECS CPU target tracking at 60 %, 1 to 2 tasks; p95 latency alarm at 5 s ([`course.tfvars`](../infra/terraform/envs/course/course.tfvars)) | **G (Phase 17)**: stayed at 1 task, CPU average at most 48.0 % against the 60 % target, 12,823 burst requests all 200. **No scale-out evidence** |
| API service | ALB requests per target, 60 per minute; 1 to 3 tasks | **D**: 1, 3, 5 and 10 clients, 154 of 154 queries, 0 errors. **It never scaled out**; the cause is not verified. Throughput flattened at 0.31 queries/s while p50 rose from 13.8 s (5 clients) to 31.0 s (10 clients). **G (Phase 17)**: at about 247 requests per minute, mostly reads and replays, it scaled out 1 to 3 at 11:34:38 and back in to 1 by 11:59:26 |
| DynamoDB | On demand | D: 0 write throttles. B4: 975,287 items written |
| Neptune | Fixed instance; changed by hand | B4 **FAILED** on `db.t4g.medium` (one nodes load recorded `OUT_OF_MEMORY_ERROR`). Loaded later, outside the experiment, after the class (`db.r6g.large`) and LOW parallelism changed together; the fix cannot be attributed to either |
| Retry and dead letter | SQS maximum receive count 3 | **F**: poison received 3 times, dead-lettered, corrected message processed, duplicate not rewritten |

Sources: [experiments.md](experiments.md) sections 2 and 3, which link each raw file and plot. Data sizes: A about 10,500 works, B about 50,000 (B's Neptune edge files hold 428,776 rows). The 1,000,000-edge recommendation of the course assignment (["Required dataset scope"](course-assignment.md#required-dataset-scope)) was not reached.

**Reading of these results.** Query latency is dominated by the synthesis model call (p50 about 10.3 s of 12.2 s at one client), not by Neptune (249 ms) or S3 Vectors (206 ms). So more API tasks help queueing, not single-query latency. In B1 the added node ran at 8.9 to 14.2 % average CPU peak, so a larger node count was not shown to help at 50,000 works.

## 8. Known limits

- On AWS in Phases 14 and 15 one service hosted every runtime agent; its job queue is in-process, so queued work on a lost task depends on the stored job record. Since P10-LATE-01 (2026-11-28; deployed in the Phase 17 redeploy) the graph routes have their own service, but in role `graph` the process still builds the query workflow, the job store and the model clients ([service report](agent-runs/phase-10/agent-reports/P10-LATE-01a-service-engineer.md), RISKS), and it shares the runtime task role.
- `AFFILIATED_WITH` holds 0 edges in A and B, so institution questions cannot be answered from that graph. 30.28 % of works in the local 10k graph have no author ([evaluation.md](evaluation.md) section 3).
- No title-lookup operation exists: all 10 text-style questions abstained ([experiments.md](experiments.md) section 2.6).
- The full list of data, scale and cost limits is in [experiments.md](experiments.md) section 6; the interpretation is in [evaluation.md](evaluation.md).

## 9. Values fixed in code

Deployment settings such as bucket names, the account, the Region and endpoints come from configuration and Terraform outputs. The values below are the exceptions: they are written in code on purpose.

- [`datasets/scripts/validate_manifest.py`](../datasets/scripts/validate_manifest.py), line 1115: `s3://some-bucket/dblp/` is a deliberately invalid input in the validator's self-test (case "bucket name in S3 prefix"). The validator must reject it, because `s3.raw_prefix` must hold no bucket name (line 384).
- [`ConfigModel.scala`](../modules/core/src/main/scala/org/scholarchain/core/config/ConfigModel.scala), lines 343 and 367: `AnthropicModelConfig.DefaultModelId` (`claude-haiku-5-5`) and `VoyageModelConfig.DefaultModelId` (`voyage-4-lite`) are only the defaults of the `modelId` fields. Configuration overrides them, for example through `SCHOLARCHAIN_MODELS_ANTHROPIC_MODEL_ID` and `SCHOLARCHAIN_MODELS_VOYAGE_MODEL_ID`. The base URLs next to them (lines 344 and 368, `https://api.anthropic.com` and `https://api.voyageai.com`) are defaults too, overridden through `SCHOLARCHAIN_MODELS_ANTHROPIC_BASE_URL` and `SCHOLARCHAIN_MODELS_VOYAGE_BASE_URL`.
- [`ModelCallLog.scala`](../modules/rag/src/main/scala/org/scholarchain/rag/clients/ModelCallLog.scala), lines 200 and 217: `claude-haiku-5-5` and `voyage-4-lite` are the model IDs of the two entries in the versioned price table (`model-price-table/2`). A price is found by provider and model ID together (line 246), and it gives the `estimatedCostUsd` of each logged model call.
- [`EmbeddingModels.scala`](../modules/rag/src/main/scala/org/scholarchain/rag/embedding/EmbeddingModels.scala), lines 71 to 73: the three IDs are the entries of the versioned embedding-model registry (`embedding-model-registry/2`). Configuration chooses the entry: `models.embeddingModel`, with `s3Vectors.dimension` and `s3Vectors.distanceMetric` (lines 174 and 175). `models.embeddingProvider` only picks the client path, and it must agree with the model (lines 205 to 264).
- [`HeldOutLlmEvaluationMain.scala`](../modules/services/src/main/scala/org/scholarchain/services/er/HeldOutLlmEvaluationMain.scala), lines 259 and 270, and [`held_out_env.py`](../experiments/p16-evaluation/held_out_env.py), lines 44, 45 and 47: the model, the Region (`us-east-1`) and, in the script, the key store name (`KEY_STORE_NAME`) of the single-use Phase 16 held-out run. The entry refuses the run (exit 3, before any key is read) when an environment value differs from its `Fixed` list; its comment says these are the values of the Phase 15 entity-resolution task. The script refuses when the frozen config or `course.tfvars` names a different model or Region. Its header lists the key store name as a constant of the file.
- [`build_manifest.py`](../experiments/p16-evaluation/build_manifest.py), lines 336, 356 and 357: the Region (`us-east-1`) is recorded in both experiment manifests (`p16-evaluation` and `p16-er-held-out`), and the model in `p16-er-held-out`, as provenance.
