# ScholarChain threat model

Scope: the runtime system (API, retrieval, stores, batch jobs) and the build-time agent system that produced it, at `ad262f3`. The AWS stack is torn down ([inventory](agent-runs/phase-15/verification/inventory-after-cleanup/README.md)), so the AWS controls below describe what the Terraform code builds and what was deployed in Phases 14 to 16 and in the Phase 17 redeploy of 2026-11-29, which was torn down on 2026-11-30 ([experiments.md](experiments.md#7-cleanup-and-inventory) section 7).

How to read "shown by":

| Label | Meaning |
|---|---|
| **offline** | an automated test with fixtures, doubles or a mock Terraform provider. `sbt-check`, `terraform-test` and `script-tests` passed at `ad262f3` ([baseline log](agent-runs/phase-17/verification/check-baseline-ad262f3.log)) |
| **AWS** | archived evidence of the deployed stack |
| **prose only** | a written rule with no mechanical check |

No penetration test, fuzzing campaign or external security review was done. "Offline" tests show that a control does what its author intended, not that no bypass exists.

## 1. Assets

| Asset | Why it matters |
|---|---|
| API token, Anthropic key, Voyage key | spend, and full API access |
| AWS account and its budget | a $25 course limit ([course.tfvars](../infra/terraform/envs/course/course.tfvars)) |
| Source snapshots, curated outputs, graph, metrics, vectors | every answer is built from them |
| Evidence bundles, audit records, run manifests and ledgers | they make an answer checkable |
| Human approval records and the agent control plane (`.claude/**`, `CLAUDE.md`, `docs/agents.md`) | they decide who may change what |
| Committed experiment evidence | the grading record |

All corpus data is public bibliographic metadata. The project holds no private personal data set; names and ORCID iDs of researchers come from public sources, and the committed ORCID inputs are synthetic ([evaluation.md](evaluation.md#31-measured-facts)). Since 2026-11-28 the machine of the human also holds 63 minimised real public ORCID records (names, employment organisation and country, work titles, years, journals and DOIs) in the git-ignored cache `datasets/.cache/orcid/real-2026-11-28/`, and local run outputs under the git-ignored `target/` that contain them. None is committed and none was sent to AWS; the human deletes them after the course grade is final, no later than 2026-12-31 ([approval record](agent-runs/phase-17/human-gate-orcid-real-subset.md), [rerun report](agent-runs/phase-17/agent-reports/P17-LATE-04c-spark-engineer.md)).

## 2. Trust boundaries

```mermaid
flowchart LR
  subgraph untrusted["Untrusted"]
    Client["API client<br/>(question text)"]
    Src["DBLP, OpenAlex, Crossref, ORCID files"]
    LLM["Anthropic and Voyage<br/>(model output)"]
  end
  subgraph aws["AWS account (Terraform)"]
    CF["CloudFront<br/>HTTPS"] --> ALB["internal ALB<br/>HTTP, port 80"]
    ALB --> API["API task (ECS)<br/>token, scopes, planner,<br/>claim verifier"]
    API -->|"read only, IAM, 8182"| NEP["Neptune"]
    API --> DDB["DynamoDB"]
    API --> VEC["S3 Vectors"]
    SM["Secrets Manager"] --> API
    EMR["EMR: Hadoop, Spark<br/>no internet route"] --> S3["S3 buckets"]
    S3 --> LOAD["loader task"]
    LOAD --> NEP
    LOAD --> DDB
    LOAD --> VEC
    ER["entity-resolution task"] --> S3
    Q["SQS embedding queue, DLQ"] --> W["embedding worker"]
    W --> VEC
  end
  subgraph build["Build time"]
    Agents["agents with path fences<br/>and the guard hook"]
    Human["human: approval records,<br/>terraform apply, cleanup"]
  end
  Client -->|"B1 bearer token"| CF
  Src -->|"B2 parse, reject, checksum"| EMR
  API <-->|"B3 cleaned input,<br/>checked output"| LLM
  ER <-->|"B3"| LLM
  Agents -->|"B4 plan only"| Human
  Human -->|"B5 reviewed plan file"| aws
```

| Boundary | What crosses it | Main control |
|---|---|---|
| B1 client to API | question, IDs, cursors | bearer token, scopes, strict parsing, bounds |
| B2 source files to pipeline | XML, JSON lines, CSV | hardened parser, counted rejects, pinned checksums |
| B3 system to model providers | cleaned data out, untrusted text back | typed decoding, claim verification, fixed graph templates |
| B4 agent to repository and shell | file writes, commands | ownership fences, guard hook, permission rules |
| B5 human to AWS | one reviewed plan file | approval record bound to a commit and a plan checksum |

## 3. Summary

| Threat | Strongest control | Main residual risk |
|---|---|---|
| Prompt injection | the model never writes a query, and no claim survives unless it equals the rendering of checked assertions | injected text can still cause abstention or a worse plan |
| Data poisoning | identifier conflicts are never merged; every load file is checked against its manifest | a false but well-formed source record is believed |
| Credential exposure | values only in Secrets Manager; digests only in memory | one key was pasted in chat; its deletion is not recorded |
| Over-permission | one IAM role per task with named resources | one API token holds every scope |
| Denial of service | bounded pools, queues, deadlines, breakers | no WAF and no per-client rate limit |
| Destructive commands | humans apply; scripts need a bound record; guard hook | the guard is a text matcher with known gaps |
| Provenance tampering | content hashes checked on read; create-only writes | anyone with admin rights can rewrite both data and hash |

## 4. Threats

### 4.1 Prompt injection

**Attack.** Text in a question, a paper title, a researcher name, a vector excerpt or a source record says "ignore your rules", tries to open a new prompt block, or asks the model to state something false or to run a query.

| Control | Where | Shown by |
|---|---|---|
| Every user or retrieved string is cleaned: invisible characters removed, control characters and line breaks flattened, prompt block markers replaced, length cut | [UntrustedText.scala](../modules/rag/src/main/scala/org/scholarchain/rag/safety/UntrustedText.scala) | offline: [PromptInjectionSpec](../modules/rag/src/test/scala/org/scholarchain/rag/runtime/PromptInjectionSpec.scala), [P9GateInjectionSpec](../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateInjectionSpec.scala) (G5a to G5e2) |
| The prompts say that the data blocks are data, never instructions | [Prompts.scala](../modules/rag/src/main/scala/org/scholarchain/rag/runtime/Prompts.scala), [prompts/](../prompts) | offline: [PromptFilesSpec](../modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala) |
| The model cannot write a query. It picks allowlisted operations; code runs a fixed set of read-only, parameterized graph templates; user text travels only as a parameter | [GraphTemplates.scala](../modules/rag/src/main/scala/org/scholarchain/rag/runtime/GraphTemplates.scala) | offline: [P9GateQuerySafetySpec](../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateQuerySafetySpec.scala) (G1a to G1e), [GraphTemplatesSpec](../modules/rag/src/test/scala/org/scholarchain/rag/runtime/GraphTemplatesSpec.scala) |
| A claim is kept only if its text equals the canonical rendering of its verified assertions | [ClaimVerifier.scala](../modules/rag/src/main/scala/org/scholarchain/rag/runtime/ClaimVerifier.scala) | offline: [ClaimVerifierSpec](../modules/rag/src/test/scala/org/scholarchain/rag/runtime/ClaimVerifierSpec.scala), PromptInjectionSpec "a model that obeys the injection cannot get its claims into the answer"; AWS: 19 of 60 claims removed by this rule in Experiment E ([evaluation.md](evaluation.md#51-measured-facts)) |
| In entity resolution a verdict may name only IDs of its own candidate; malformed output fails closed; calls are capped | [entity-resolution.md](entity-resolution.md) | offline: [ErpLlmBoundarySpec](../tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpLlmBoundarySpec.scala); AWS: 9 malformed verdicts failed closed in A2-r5 and 9 in B2 ([experiments.md](experiments.md#6-limitations), item 4) |

**Residual risk.**

- The tests are hand-written. No injection corpus was run against the live model, so the live resistance rate is not recorded.
- Injection can still make the model plan badly or abstain. That costs a call and gives no answer, but it states nothing false.
- The verifier is strict about wording, and that has a price: 12 of 21 live answers lost a claim ([evaluation.md](evaluation.md#51-measured-facts)).
- Cleaning is a fixed rule (`rag-untrusted-text/1`). It keeps prompt structure intact; it does not judge meaning.

### 4.2 Data poisoning

**Attack.** A hostile or broken source record merges two people, splits one, inflates a metric, or exploits the XML parser. A poison message blocks the embedding queue.

| Control | Where | Shown by |
|---|---|---|
| Parser hardening: DTD and external entities off, DOCTYPE and ENTITY refused, node and depth bounds, a reject instead of an exception | [SecureXml.scala](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/SecureXml.scala) | offline: [SecureXmlHostileSpec](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/SecureXmlHostileSpec.scala), [P11IngestSpec](../tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11IngestSpec.scala) (P11-01a, 01b); AWS: 2,295 of 50,000 records rejected and counted in B1 ([experiments.md](experiments.md#22-experiment-b-hadoop-and-spark-burst-about-50000-works-managed-emr-up-to-3-nodes)) |
| Look-alike names and common names alone never merge two people; conflicting publisher DOIs are a conflict, not a merge; cross-script pairs are held | [entity-resolution.md section 5.1](entity-resolution.md#51-cross-script-safety-guard-introduced-in-er-resolve7-in-force-in-er-resolve9-h3-option-b) | offline: P11IngestSpec (P11-02b, 03b, 04a), [GuardOptionBSpec](../modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/GuardOptionBSpec.scala) |
| Team and block sizes are bounded, with explicit overflow counts | `modules/hadoop` | offline: P11IngestSpec (P11-05a, 09a, 09b) |
| Dataset samples and references are checked against pinned sha256 values | [validate_manifest.py](../datasets/scripts/validate_manifest.py) | offline: step `datasets` of the baseline log |
| Pipeline inputs on AWS need a whole-object SHA-256, and the DBLP object must equal the approved one | [scripts/README.md](../scripts/README.md), `run-bounded-pipeline.sh` and `stage-dblp-prefix.sh` | offline: [test-stage-dblp-prefix.sh](../scripts/test/test-stage-dblp-prefix.sh) |
| A poison message is refused before any model call and dead-lettered after 3 receives | [embedding-worker module](../infra/terraform/modules/embedding-worker/main.tf) | AWS: Experiment F ([experiments.md section 2.7](experiments.md#27-experiment-f-failure-and-recovery-poison-message)) |

**Residual risk.**

- A false but well-formed source record is believed. Provenance lets a reader trace it; nothing detects it.
- Entity resolution is not perfect. Held-out recall is 0.8750 for identities and 0.6364 for works, on a small set ([evaluation.md](evaluation.md#9-negative-results), item 3).
- The measured graph contains a few synthetic ORCID works. Their effect on the orphan rates was not computed ([evaluation.md](evaluation.md#11-threats-to-validity), item 12).
- There is no anomaly detection on new snapshots and no signature from the data publishers.

### 4.3 Credential exposure

**Attack.** A token or key leaks through source, state, logs, error text, an agent's context, or the network.

| Control | Where | Shown by |
|---|---|---|
| Terraform creates Secrets Manager entries as metadata only; the human puts the values in place outside Terraform, so no value is in source, plan or state | [identity module](../infra/terraform/modules/identity/main.tf) | offline: [course offline tests](../infra/terraform/envs/course/tests/offline.tftest.hcl) (`secret_id_in_app_config_refused`) |
| The service keeps only SHA-256 digests, compares all of them in constant time, and fails closed when the secret cannot be read | [Auth.scala](../modules/services/src/main/scala/org/scholarchain/services/auth/Auth.scala) | offline: [AuthSpec](../modules/services/src/test/scala/org/scholarchain/services/AuthSpec.scala), [SecretsManagerTokenSourceSpec](../modules/services/src/test/scala/org/scholarchain/services/SecretsManagerTokenSourceSpec.scala); AWS: 401 without a token ([unauth.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T002614Z/unauth.body)) |
| Logs, stored records and provider error text carry no token, digest or key | `modules/services`, `modules/rag` | offline: [P11RedactionSpec](../tests/adversarial/src/test/scala/org/scholarchain/adversarial/p11/P11RedactionSpec.scala) (P11-20a to 20f) |
| Each task gets only the key IDs its role may read | [runtime module](../infra/terraform/modules/runtime/main.tf) `role_secrets` | offline: [runtime tests](../infra/terraform/modules/runtime/tests/offline.tftest.hcl) (`task_model_env`) |
| Endpoint overrides that could redirect a key to another host are refused | runtime module, [DeployedComposition.scala](../modules/services/src/main/scala/org/scholarchain/services/deployed/DeployedComposition.scala) | offline: `endpoint_override_refused`, `base_url_refused`, `java_tool_options_refused` and others in the runtime tests |
| Evidence archives are redacted and never include state or plan JSON | [archive-evidence.sh](../scripts/archive-evidence.sh) | offline: [test-archive-evidence.sh](../scripts/test/test-archive-evidence.sh) |
| Agents may not read secret paths or call the secret-reading CLI verbs | [guard-dangerous.sh](../.claude/hooks/guard-dangerous.sh), [settings.json](../.claude/settings.json) | offline: 61 synthetic guard inputs in [Phase 1](agent-runs/phase-01/report.md) |

**What went wrong.** In Phase 14 the human pasted one Anthropic key into the chat. A new key replaced it ([run-status.md](agent-runs/phase-14/run-status.md)). The [Phase 14 gate record](agent-runs/phase-14/human-gate.md) leaves the box "I deleted the Anthropic key that was pasted in chat" unticked, and no later record was found that ticks it. Treat it as not recorded: **the human should confirm the deletion.**

**Residual risk.**

- CloudFront reaches the internal ALB over plain HTTP inside AWS, so the bearer token crosses that hop unencrypted ([Terraform README](../infra/terraform/README.md), "Deviations and limitations").
- Encryption uses AWS-managed keys, not a customer KMS key, so there is no key policy to separate duties.
- The guard's secret-path rule is case-sensitive (section 5, F1).
- With `cleanup_mode = true` the entries have no recovery window.

### 4.4 Over-permission

**Attack.** A compromised task, token or agent does more than its job needs.

| Control | Where | Shown by |
|---|---|---|
| One role per task. The API role reads Neptune and cannot write the graph; only the loader writes; task-role S3 writes are listed by prefix | [runtime module](../infra/terraform/modules/runtime/main.tf) | offline: runtime tests (`task_role_s3_writes`, `evidence_lookup_grant`). AWS: the missing grant `rag/semantic-context/*` denied the loader (403) until it was added, which shows the narrow policy at work ([run-status.md](agent-runs/phase-14/run-status.md)) |
| SQS: only the submitter may send, only the worker may consume | [embedding-worker module](../infra/terraform/modules/embedding-worker/main.tf) | offline: [tests](../infra/terraform/modules/embedding-worker/tests/offline.tftest.hcl) (`queue_policies`, `iam_split`) |
| Only the loader role may write the embedding cache | [data-lake module](../infra/terraform/modules/data-lake/main.tf) (`EmbeddingCacheWriterIsTheLoaderOnly`) | Terraform code; no test of this statement was found |
| The deployment role needs MFA, cannot apply, run or stop tasks, or pass roles | [identity module](../infra/terraform/modules/identity/main.tf) | offline: [identity tests](../infra/terraform/modules/identity/tests/offline.tftest.hcl) |
| Plans run under a read-only role; applies refuse to run under it | [plan.sh](../scripts/plan.sh), [deploy.sh](../scripts/deploy.sh) | offline: [test-plan.sh](../scripts/test/test-plan.sh), [test-deploy.sh](../scripts/test/test-deploy.sh); AWS: a full deploy was refused for this reason on 2026-11-19 ([deployment report](../reports/deployments/phase-14-course-2026-11-19.md), F2) |
| Containers run as a non-root user with a read-only root file system; image tags are immutable and scanned on push | runtime module, [Dockerfile](../docker/services/Dockerfile) | Terraform and Dockerfile code |
| API scopes per route; another caller's job is 404 | [Routes.scala](../modules/services/src/main/scala/org/scholarchain/services/api/Routes.scala) | offline: AuthSpec |
| One owner per path; agents do not call each other; reviewers cannot write | [agents.md](agents.md) | offline: validator and guard tests, with the limits in section 5 |

**Residual risk.**

- The deployed service has one token, and it holds **every** scope, audit and metrics included. Per-caller tokens are not implemented.
- Some IAM actions need resource `"*"`, with a condition where AWS offers one ([Terraform README](../infra/terraform/README.md), gate table).
- The account's organization policy was edited by hand so that us-east-1 could be used at all, and that affects the whole organization ([run-status.md](agent-runs/phase-14/run-status.md)).
- API and one-off tasks run in public subnets with public IPs for egress; they accept traffic only from the ALB group, or none.
- Neptune deletion protection is off (`cleanup_mode = true`).
- The graph service added in Terraform by late fix P10-LATE-01 (2026-11-28; deployed only in the Phase 17 redeploy) runs under the runtime task role, so a compromised graph task holds every grant of the API task, although it serves only the graph routes. A narrower role first needs the process to skip the query workflow, job store and model clients in role `graph` ([infra README](../infra/terraform/README.md), scaling table; [review](agent-runs/phase-10/reviews/P10-LATE-01-code-reviewer.md), finding 3). The same change widens the deployment role's `ecs:DescribeServices` from the API service to the API and graph services (read-only; a security change for the human's plan review, finding 2).

### 4.5 Denial of service

**Attack.** Many or expensive requests, slow connections, hung stores, a full queue, or cost exhaustion.

| Control | Where | Shown by |
|---|---|---|
| Bounded HTTP pools, queue and synchronous waits; full means 429 or 503 at once; slow connections do not block probes | [ServiceSettings.scala](../modules/services/src/main/scala/org/scholarchain/services/app/ServiceSettings.scala), [HttpHost.scala](../modules/services/src/main/scala/org/scholarchain/services/http/HttpHost.scala) | offline: [CapacitySpec](../modules/services/src/test/scala/org/scholarchain/services/CapacitySpec.scala), [HardeningSpec](../modules/services/src/test/scala/org/scholarchain/services/HardeningSpec.scala) |
| Deadlines and circuit breakers on graph, key-value, semantic and model calls; a job watchdog | [Resilience.scala](../modules/services/src/main/scala/org/scholarchain/services/resilience/Resilience.scala) | offline: [ResilienceSpec](../modules/services/src/test/scala/org/scholarchain/services/ResilienceSpec.scala), [JobLifecycleSpec](../modules/services/src/test/scala/org/scholarchain/services/JobLifecycleSpec.scala); AWS: a typed, retryable 504 when a store was slow ([query.body](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T000641Z/query.body)) |
| Request bounds: 64 KiB body, 2,000 character question, graph and vector limits, path depth 6, walk of 16 calls and 500 nodes | [QueryCommand.scala](../modules/services/src/main/scala/org/scholarchain/services/app/QueryCommand.scala), [GraphExplorer.scala](../modules/services/src/main/scala/org/scholarchain/services/app/GraphExplorer.scala) | offline: [QueryApiSpec](../modules/services/src/test/scala/org/scholarchain/services/QueryApiSpec.scala), [GraphApiSpec](../modules/services/src/test/scala/org/scholarchain/services/GraphApiSpec.scala) |
| EMR node, step and execution bounds; server-side stop of batch tasks; one embedding worker; API at most 3 tasks | [workflow module](../infra/terraform/modules/workflow), [batch-runner module](../infra/terraform/modules/batch-runner) | offline: Terraform tests (`api_max_tasks_four_refused`, `max_workers_four_refused`); AWS: managed scaling stayed within 3 nodes ([experiments.md section 2.2](experiments.md#22-experiment-b-hadoop-and-spark-burst-about-50000-works-managed-emr-up-to-3-nodes)) |
| Budget alerts at $10, $15 and $20 by the committed defaults. Phase 15 overrode them to $13, $19 and $22 in the gitignored `course.local.tfvars` | [foundation module](../infra/terraform/modules/foundation/main.tf), [course.tfvars](../infra/terraform/envs/course/course.tfvars) | Terraform code; the override is in the plan made at `a41ad5c` ([Phase 15 log](agent-runs/phase-15/run-status.md), [experiments.md section 4.3](experiments.md#43-cap-alerts-bounds-and-stack-hours)) |

**Residual risk.**

- No WAF and no per-client rate limit. One token holder can fill the queue and spend model money. WAF was left out for cost.
- Budgets only alert. Nothing stops spending, and billing data lags by up to about a day.
- The API was load-tested with 1, 3, 5 and 10 clients only, and it never scaled out in that test ([experiments.md](experiments.md#6-limitations), item 7). In Phase 17's Experiment G, a load of about 247 requests per minute, mostly reads and replays, scaled it out 1 to 3 and back; the graph service did not scale ([experiments.md](experiments.md#28-experiment-g-api-and-graph-service-elasticity-phase-17)). Behaviour beyond that is not recorded.
- A stalled-connection attack on the main port can delay probes; the separate probe listener is the mitigation ([rest-api.md section 3](rest-api.md#3-common-http-behaviour)).
- Neptune has one writer and no replica. B4's bulk loads FAILED on `db.t4g.medium`, and one nodes load recorded `OUT_OF_MEMORY_ERROR`. The later load succeeded after the instance class and LOW parallelism changed together, so the fix cannot be attributed to either ([incident record](incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md)).
- Nothing in IAM limits how many pipeline executions the deployment role starts at once ([Terraform README](../infra/terraform/README.md), NIT 17).

### 4.6 Destructive commands

**Attack.** An agent or a tired human destroys data, state, history or evidence.

| Control | Where | Shown by |
|---|---|---|
| Agents may plan, never apply. Deny rules and the guard block apply, destroy, state surgery, forced pushes, recursive deletes and destructive cloud verbs | [settings.json](../.claude/settings.json) (98 deny rules), [guard-dangerous.sh](../.claude/hooks/guard-dangerous.sh) | offline: 61 of 61 synthetic inputs in [Phase 1](agent-runs/phase-01/report.md); later guard blocks are recorded verbatim in the phase reports |
| A deploy applies one reviewed plan file whose sha256 the human's committed record quotes; deletes and scale-downs need explicit lines | [deploy.sh](../scripts/deploy.sh) | offline: [test-deploy.sh](../scripts/test/test-deploy.sh); AWS: Phase 14, 15 and 17 records |
| Cleanup lists everything first, compares the count with the signed record, downloads preserved evidence before any change, and never deletes the read-only role | [cleanup.sh](../scripts/cleanup.sh) | offline: [test-cleanup.sh](../scripts/test/test-cleanup.sh); AWS: 241, 242 and 251 resources destroyed exactly as signed ([runbook.md section 8](runbook.md#8-cleanup)) |
| Rollback changes only what an image tag changes | [rollback.sh](../scripts/rollback.sh) | offline: [test-rollback.sh](../scripts/test/test-rollback.sh); AWS: two legs on 2026-11-29, each with an empty no-drift plan and a plan of task-definition replacements and service updates only, destructive 0 ([runbook.md section 5](runbook.md#5-rollback)) |
| Experiment and batch records are single-use; commands are never retried; raw results are never overwritten | [run-experiment.sh](../scripts/run-experiment.sh), [run-batch-task.sh](../scripts/run-batch-task.sh) | offline: [test-run-experiment.sh](../scripts/test/test-run-experiment.sh), [test-run-batch-task.sh](../scripts/test/test-run-batch-task.sh) |

**Residual risk.** The guard's known gaps (section 5). The human's own credentials can do anything, by design. With `cleanup_mode = true` a signed cleanup destroys data with no snapshot and no recovery window.

### 4.7 Provenance tampering

**Attack.** Someone changes a stored fact, a pipeline output, an evidence bundle, an audit record or a committed result so that a false statement looks supported.

| Control | Where | Shown by |
|---|---|---|
| Runtime records are used only if their content hash and run ID match the active run; otherwise the item is an integrity fault, not a value | [RunScopedStore.scala](../modules/rag/src/main/scala/org/scholarchain/rag/runtime/RunScopedStore.scala) | offline: [P9GateRunScopeSpec](../tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9GateRunScopeSpec.scala) (G8a to G8f) |
| The loader refuses a changed file, a wrong count, a stray file, a tampered edge ID, missing edge evidence, or a manifest of another run | [modules/storage](../modules/storage) | offline: [RefusalSpec](../modules/storage/src/test/scala/org/scholarchain/storage/load/RefusalSpec.scala) |
| Bundles and audits are re-hashed on read; a mismatch is an error, not an answer | [ReadServices.scala](../modules/services/src/main/scala/org/scholarchain/services/app/ReadServices.scala) | described in [rest-api.md section 9](rest-api.md#9-evidence-api) |
| Curated and graph objects are create-only with content-addressed keys; the raw and reports buckets are versioned | [storage.md](storage.md), [data-lake module](../infra/terraform/modules/data-lake/main.tf) | offline: [ObjectStoreContractSpec](../modules/storage/src/test/scala/org/scholarchain/storage/aws/ObjectStoreContractSpec.scala) |
| Images are tagged by commit, immutable, and their digest is read back after the push | [deploy.sh](../scripts/deploy.sh) | AWS: [deployment report](../reports/deployments/phase-14-course-2026-11-19.md) section 1 |
| Experiment results are frozen with checksums before any conclusion | [frozen/](agent-runs/phase-16/verification/frozen) | [Phase 16 gate record](agent-runs/phase-16/human-gate.md) |
| A poisoned model-decision cache entry that names a foreign ID is ignored | `modules/entity-resolution` | offline: ErpLlmBoundarySpec |
| Agents cannot write the human's records with the Write and Edit tools | guard `EVIDENCE_RE` | offline: [Phase 3 probes](agent-runs/phase-03/probe-amendment-A3.log); not for Bash writes (section 5) |

**Residual risk.**

- Hashes are stored beside the data and are not signed. Anyone who can write both can replace both. There is no object lock and no external timestamp.
- Approval records are ordinary git files. They prove what was committed, not who typed it. Four Phase 16 records carry wrong dates, left as signed ([evaluation.md](evaluation.md#11-threats-to-validity), item 7).
- The CloudTrail trail is built but off; the audit record is the free 90-day event history.
- The agents wrote many of the reports that describe them. Review by a separate read-only agent and human gates reduce this, and do not remove it.

## 5. Known gaps of the guard

The guard is a text matcher on tool calls. It is not a shell parser or a sandbox. The authoritative list, with probes, is in [agents.md, "Known gaps"](agents.md#known-gaps). Stated plainly:

| Gap | What it means |
|---|---|
| Bash bypasses path fences (1A) | a shell write such as `sed -i` or `tee` can change a file that the Write and Edit fences protect, approval records included |
| Other quoting (HIGH-1 residual) | quoted or escaped forms of the push, S3 and delete rules are not matched; only the Terraform rules strip quotes |
| Shell expansion (HIGH-2) | Terraform verbs built by variable expansion are not matched |
| Path forms (HIGH-3) | paths with `//` or `/./` are not normalized and can pass a fence |
| `factory-engineer` is not fenced (MEDIUM-5) | by design it has no path territory |
| Secret paths are case-sensitive (F1) | on macOS a case variant of a secret file name is not denied |
| Test marker, case variants (F2) and interpreters (F2b) | a script can forge the "tests ran" marker, so the Stop hook can be satisfied without a test run |
| Second marker writer (F9) | the hook also touches the marker after a passing sbt run |
| Version-ledger split limits | the one-writer rule for the two version files holds for path tools only; several rules are prose only |
| `agent_type` | path fences and the reviewer allowlist work only when the harness names the calling agent. Shown for subagent shell calls; not shown for subagent Write and Edit |
| Human override | a session started with the override variable relaxes the path fences (not the destructive-command or secret rules, and not the dependency-ledger block) |
| DynamoDB writes | item writes other than the listed destructive verbs match no guard rule ([ratification](agent-runs/phase-01/ratification-guard-dynamodb.md)) |
| `terraform -chdir=<dir> state rm` and `import` | a guard and deny gap noted in the [Phase 14 run status](agent-runs/phase-14/run-status.md); no later fix was found |

F1, F2, F2b and F9 are residual risks the human accepted in the [Phase 02 gate](agent-runs/phase-02/human-gate.md). The version-ledger limits were accepted in [Phase 03](agent-runs/phase-03/ratification.md). The guard also has false positives: ordinary words such as "secrets" in text have been blocked ([Phase 15 gate](agent-runs/phase-15/human-gate.md), follow-ups).

The compensating controls are the ones outside the guard: permission deny rules, the read-only AWS role for plans, human-run applies, signed records checked by the scripts, and independent review.

## 6. Not implemented

WAF, per-client rate limits, per-caller API tokens, customer-managed KMS keys, TLS on the CloudFront-to-ALB hop, object lock, signed provenance, an enabled CloudTrail trail, OpenSearch (so no access model for it), and an automated injection benchmark against the live model.
