# Phase 13b preparation (orchestrator draft)

Assembled by the orchestrator on 2026-11-17, after Phase 13 was accepted (`f0a1f84`, hash record `1a82592`, post-commit evidence `cd05e3f`). A proposal for the human, not a gate claim. Nothing was run against AWS, Anthropic or Voyage while it was being prepared; the only network reads were public Maven Central metadata (library versions and release dates).

**Human acceptance (2026-11-17, in chat, verbatim):** "accept all decisions, implement bedrock client". Decisions 1-12 below are accepted as written; decision 10 is taken as its recommended option (a `BedrockLanguageModel` behind the switch, `bedrockruntime` included in the library records).

Phase 13b is not a README phase. It was proposed in Phase 13 decision D1 ("the live-client work runs as a separate Phase 13b with its own work orders and gate, after Phase 13 and before Phase 14") and is now shaped by the professor's approval of 2026-11-17 (draft record: `drafts/professor-approval-record-proposal.md`; the human's copy will be `human-gate-professor-approval-2026-11-17.md`).

## Purpose

1. **Part A: ER stratified re-split.** Replace the Phase 5 calibration/held-out split with one that meets the professor's condition 3 (stratified 60/40 by positive, negative and hard negative; about 113 held-out, 75 positive, 38 negative), freeze it before any calibration, threshold or prompt work, and add the label-correction audit trail of condition 4.
2. **Part B: live clients.** Give the deployed system the clients it lacks, so Phase 14 can deploy a service that becomes ready and answers a real query: AWS SDK adapters, a real `SecretsManagerTokenSource`, the Anthropic (Claude Haiku 5.5) and Voyage (voyage-4-lite, 256 dims) clients with Bedrock kept configurable (condition 5), the batch image and the batch entry points.

Both parts are offline and $0: no AWS, Anthropic or Voyage call; every client is tested against local stubs.

## Baseline (read from the repository, 2026-11-17)

| Item | State |
|---|---|
| HEAD | `cd05e3f` on `main`, clean, not pushed |
| Gold set | 283 labels (`phase-05/verification/rule2-evaluation/combined-labels-283.csv`): 200-pair stratified batch plus 83 rule-2 labels (`rule2-labels-approved.csv`); 187 MATCH, 96 NON_MATCH |
| Current split | `split-manifest-283.json`, `entity-work-grouped-split/6`, seed `scholarchain-er-split-seed/v1`, 60 % by component hash, "not stratified" (`modules/entity-resolution/.../review/Split.scala`). Result: 260 CALIBRATION, **23 HELD_OUT** (identity 18, all MATCH, 0 NON_MATCH; work 5) |
| Why so few held-out | Components join every pair that shares a group key (`work:`, `orcid:`, `oaauthor:`, `name:` folded name + DBLP suffix) across the whole queue. One component holds **184 of 283 pairs** (65 %), keyed by a `name:` key; the next largest holds 19. The 20 components assign as wholes, so the hash put the giant one in CALIBRATION |
| Thresholds | Still UNCALIBRATED (Phase 5). No calibration, threshold selection or prompt optimization has used either partition. Phase 5 *reported* metrics on the 23 held-out pairs; nothing was tuned on them |
| Libraries | `project/Versions.scala` and `project/Dependencies.scala`: Hadoop MapReduce client and Typesafe Config only. No AWS SDK, Anthropic or Voyage client anywhere |
| Stubs | `SecretsManagerTokenSource` always fails (`modules/services/.../auth/Auth.scala:146`); services default to `LocalLanguageModel` and the local hash embedder; `storage` has loaders but no live S3, DynamoDB, S3 Vectors or Neptune adapters |
| Interfaces in place | `storage-api`: `ObjectStore`, `KeyValueStore`, `VectorIndex`, `Graph`, `Embedding`, `ServiceLimits`; `rag`: `LanguageModel.complete`, `EmbeddingModels.embedderFor`; `entity-resolution`: `Adjudicator`, `AdjudicationCache` (`adjudicate/Adjudication.scala`) |
| Secrets at run time | The Phase 12 task roles hold `secretsmanager:GetSecretValue` on the named secrets (`infra/terraform/modules/runtime/main.tf`, `embedding-worker/main.tf`); the task definitions do not inject secret values, so the programs read them at run time and need a Secrets Manager client |

### Gold-set strata (exact counts from the split manifest and the rule-2 label file)

| Task | Label | Source | In the 184-pair component | Elsewhere | Total | 40 % target |
|---|---|---|---|---|---|---|
| RESEARCHER_IDENTITY | MATCH | 200-batch | 95 | 64 | 159 | 64 |
| RESEARCHER_IDENTITY | NON_MATCH | 200-batch | 6 | 8 | 14 | 6 |
| RESEARCHER_IDENTITY | NON_MATCH | rule-2 hard negative | **59** | 0 | 59 | 24 |
| WORK_RESOLUTION | MATCH | 200-batch | 13 | 14 | 27 | 11 (with the next row) |
| WORK_RESOLUTION | MATCH | rule-2 | 1 | 0 | 1 | |
| WORK_RESOLUTION | NON_MATCH | rule-2 hard negative | 10 | 13 | 23 | 9 |
| **All** | | | **184** | **99** | **283** | **≈114 (75 positive, 39 negative)** |

Counting note: the "83 hard negatives" in the approval are the 83 rule-2 labels; one of them is a work MATCH, so 82 are NON_MATCH. The split strata use the labels as they are; the report says this once.

So: (a) every identity hard negative is inside the giant component, and (b) outside it there are only 99 pairs with 8 identity non-matches. **No split that keeps whole components together can meet condition 3.** The giant component has to be divided, which lets some entities appear on both sides; the decision is how to do that honestly.

## Decisions proposed (recommendation first)

1. **Structure.** Phase 13b has two parts with separate gates and commits: Part A (re-split; one owner, small, can start at once) and Part B (live clients; needs library records first). Alternative: one phase, one gate.
2. **Cost: $0.** No AWS, Anthropic or Voyage call in Phase 13b. Clients are tested against local HTTP stubs and SDK endpoint overrides. A first live call (a few cents) is a Phase 14 step under a human approval record.

### Part A: stratified re-split (entity-resolution-engineer)

3. **Split design: stratified, leakage-minimising, measured.** A new split version (`entity-work-grouped-split/7`, new seed `scholarchain-er-split-seed/v2`):
   - Strata: task × label × source (the six rows above; the single rule-2 work MATCH joins the work MATCH stratum).
   - Components that do not include the giant one stay whole and are assigned to approach 40 % HELD_OUT per stratum.
   - The giant component is divided by a deterministic, seeded assignment that meets the per-stratum 40 % targets while **minimising the number of entities (group keys) that appear in both splits**.
   - Every shared entity is listed in the manifest. Held-out metrics are reported twice: on all held-out pairs, and on the **leak-free subset** (held-out pairs with no entity in calibration). The README of the split states the trade-off.
   - Alternatives: (b) pair-level stratified split with no grouping (simplest; more leakage, reported the same way); (c) keep grouping and accept about 99 held-out with 8 identity negatives (does not meet condition 3); (d) put the giant component in HELD_OUT (65 % held-out, inverts the design).
4. **Dry run before freezing.** entity-resolution-engineer first produces the split as a **dry run** (manifest, per-stratum counts, shared-entity list, leak-free subset size), with no evaluation and no metric on held-out. The human reads it and approves in a record (`human-gate-er-split-v7.md`) before the split is frozen. Only after that does any held-out metric run.
5. **Firewall.** The frozen manifest is the only input that names held-out pairs. Calibration, threshold selection, LLM prompt work and any future recheck tooling read CALIBRATION pairs only; a test proves that a calibration or threshold command refuses a held-out pair. Held-out evaluation is a separate, explicitly named command (condition 3).
6. **Label-correction audit trail (condition 4).** `docs/agent-runs/<phase>/label-corrections.csv` (human-written; columns: pairId, oldLabel, newLabel, justification, evidence, date, reviewer, split). The labels file is never edited in place: corrected labels are a new versioned file derived from the original plus the log; evaluation reports give results before and after. A held-out correction must cite evidence that is independent of any model prediction (for example ORCID, DBLP homonym page, DOI); the tool refuses a held-out correction whose justification names a prediction. The deferred recheck of the 39 flagged rows (Phase 5) may use this; it is optional and stays the human's call.
7. **Reporting (condition 3).** The evaluation report gives precision, recall, F1 and the confusion matrix per task and partition, with denominators, Wilson intervals, the leak-free subset, and a sample-size limitations paragraph. Phase 5 results on the old 23-pair held-out set are kept as history and labelled as from the old split.

### Part B: live clients (several owners)

8. **Libraries: AWS SDK for Java v2, version 2.57.8** (released 2026-10-30, 18 days old; the newest, 2.59.2, is from 2026-11-16). One constant `Versions.awsSdk = "2.57.8"`, one record per artifact (amendment A, `docs/agents.md`), all scope Compile, group `software.amazon.awssdk`:

   | Artifact | For | Module |
   |---|---|---|
   | `s3` | ObjectStore | storage |
   | `dynamodb` | KeyValueStore | storage |
   | `s3vectors` | VectorIndex | storage |
   | `neptunedata` | Graph (openCypher over HTTPS with IAM SigV4) | storage |
   | `sqs` | embedding queue | storage |
   | `secretsmanager` | API token, Anthropic and Voyage keys | storage |
   | `url-connection-client` | the one HTTP client (no Netty, no Apache) | storage |
   | `bedrockruntime` (optional, decision 10) | Bedrock switch | rag |

   Each, including `bedrockruntime`, was checked to exist at 2.57.8 on Maven Central (HTTP 200 for the POM, 2026-11-17). Anthropic and Voyage use the JDK `java.net.http` client: no library.
9. **Who talks to AWS.** (Clarified 2026-11-17 after acceptance, to remove a contradiction with decision 10; no change of intent: "All AWS SDK use" below means the data stores, queue and secrets; the one AWS SDK use outside `storage` is `bedrockruntime` in `rag`, decision 10, which CLAUDE.md permits because Bedrock is not one of the storage-only services.) All AWS SDK use stays in `storage` (CLAUDE.md: only `storage` talks to S3, Neptune, DynamoDB, S3 Vectors). `storage-api` gains two small interfaces, `SecretReader` and `MessageQueue`, implemented in `storage`.
10. **Bedrock: configurable, implemented.** rag-engineer adds a `BedrockLanguageModel` behind the existing switch, using `bedrockruntime` (one more record). It is tested offline only (Bedrock quotas are 0). Alternative: keep only the configuration switch and document that no Bedrock client exists (weaker against condition 5).
11. **Composition root: `services`.** The services module already does "runtime composition". It becomes the composition root for the HTTP service **and** the batch entry points (loader, embedding worker, ER adjudication), so it needs `services -> storage` and `services -> entity-resolution`. That is a module-graph change: `build-engineer`, human review (CLAUDE.md). `rag` keeps depending on `storageApi` only; `entity-resolution` keeps depending on `core` only; the ER `Adjudicator` backed by Claude is an adapter in `services` over rag's `LanguageModel`. Alternative: a new composition module (new owner, a constitutional change via factory-engineer and ratification).
12. **Models (condition 5).** Synthesis and ER adjudication `claude-haiku-5-5` (Anthropic Messages API); embeddings `voyage-4-lite`, 256 dimensions, cosine (matches the S3 Vectors indexes); Bedrock model and inference-profile IDs as configuration only. Exact request parameters, timeouts, retry rules (idempotent only), token caps and the per-call cost fields are written down in `prompts/**` and the config contract; every model call is logged with tokens for the cost ledger.

Work orders (draft; the routed text is written after the human accepts the decisions):

| Order | Owner | Deliverable |
|---|---|---|
| P13B-A1 | entity-resolution-engineer | Split /7 dry run (decision 3-4), firewall test (5), correction tooling (6), report format (7); offline; `sbt check` of its module |
| P13B-A2 | human | `human-gate-er-split-v7.md` approving the dry-run split; then freeze |
| P13B-A3 | entity-resolution-engineer | Freeze; held-out evaluation on the frozen split (precision, recall, F1, confusion matrix; all and leak-free) |
| P13B-A4 | code-reviewer | Review of Part A; then the human gate and commit |
| P13B-B0 | human | Library records `docs/agent-runs/phase-13b/human-gate-library-awsSdk-<artifact>.md` (decision 8) |
| P13B-B1 | dependency-updater | `Versions.awsSdk = "2.57.8"` plus vulnerability review, citing the records |
| P13B-B2 | build-engineer | Coordinates in `project/Dependencies.scala`; module graph change (decision 11, human review); exclude Netty and Apache clients; assembly merge rules; `VersionLedgerSpec` ledger map; batch image `docker/batch/Dockerfile` |
| P13B-B3 | domain-engineer | Config fields: Anthropic and Voyage secret IDs, queue URLs, QueryJob and IdempotencyKey tables, model IDs, Bedrock switch, timeouts |
| P13B-B4 | storage-engineer | `SecretReader`, `MessageQueue` in storage-api; live S3, DynamoDB, S3 Vectors, Neptune, SQS, Secrets Manager adapters with endpoint-override contract tests; `curated/entity-resolution/` prefix; P11-R4-01 |
| P13B-B5 | rag-engineer | Anthropic and Voyage clients (`java.net.http`), Bedrock client, embedding worker program and queue contract, prompts and schemas |
| P13B-B6 | service-engineer | Real `SecretsManagerTokenSource` over `SecretReader`; deployed composition; batch entry points; ER adjudicator adapter; model-usage and vector-client log events |
| P13B-B7 | infra-engineer | Only if needed: batch task-definition commands and image name to match B2/B6; `package.sh` builds the batch image |
| P13B-B8 | test-engineer | Cross-module contract tests offline (stub servers) |
| P13B-B9 | code-reviewer | Review rounds until APPROVE |
| P13B-B10 | orchestrator | `scripts/check.sh` and `scripts/package.sh` of record; gate proposal and commit plan |

## Library record template (decision 8; one file per artifact, human-written)

File: `docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3.md` (and the same for `dynamodb`, `s3vectors`, `neptunedata`, `sqs`, `secretsmanager`, `url-connection-client`, and `bedrockruntime` if decision 10 is accepted).

```text
# Library approval: software.amazon.awssdk:s3:2.57.8

Approved by: <name>    Date: <date>
Coordinate: software.amazon.awssdk:s3:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (shared by every software.amazon.awssdk artifact in Phase 13b)
Module: storage
Purpose: ObjectStore adapter for S3 (Phase 13b, P13B-B4)
Notes: AWS SDK for Java v2; HTTP client url-connection-client only (Netty and Apache excluded).
```

Interpretation to confirm: amendment A names records `human-gate-library-<constant>[-<artifact>].md`, with the `-<artifact>` form "when several artifacts share one constant". Here the constant is new and shared, so `dependency-updater` adds it citing these records (all name the same version), and `build-engineer` checks each coordinate against its own record.

Draft records for all eight artifacts (`s3`, `dynamodb`, `s3vectors`, `neptunedata`, `sqs`, `secretsmanager`, `url-connection-client`, `bedrockruntime`) are in `drafts/library-records/library-awsSdk-<artifact>.proposal.md`. The human reviews each, copies it to `docs/agent-runs/phase-13b/human-gate-library-awsSdk-<artifact>.md`, and fills in "Approved by" and "Date"; agents cannot write that name.

## Open points for the human

- Decisions 1-12.
- Save the professor's approval as `human-gate-professor-approval-2026-11-17.md` (draft provided).
- Part A needs no library and can start as soon as decisions 1-7 are accepted; Part B starts after the library records exist.

## Draft start prompt (Part A; for a fresh session, after the human accepts the decisions)

```text
Start Phase 13b Part A (ER stratified re-split). Read docs/agent-runs/phase-13b/drafts/preparation.md and my professor-approval record docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md. Human decisions: 1-7 as written in preparation.md "Decisions proposed", accepted as written. $0: no AWS, Anthropic or Voyage call. Route to entity-resolution-engineer: P13B-A1 (dry run only: no held-out metric until I approve the split in docs/agent-runs/phase-13b/human-gate-er-split-v7.md). Record every step in docs/agent-runs/phase-13b/run-status.md. Do not commit; do not write any human-gate*, ratification* or commit.txt.
```
