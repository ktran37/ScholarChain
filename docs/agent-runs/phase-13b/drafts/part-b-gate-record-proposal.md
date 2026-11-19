# Phase 13b Part B human gate

<!-- Orchestrator draft, 2026-11-18. Not a record. Ticked to the orchestrator's and reviewers'
     recommendations; change any box you disagree with. Copy it to
     docs/agent-runs/phase-13b/human-gate-part-b.md (agents cannot write human-gate* names), fill in
     Reviewer and Date, delete this comment and the "How to make this your record" section, and save.
     Do NOT edit human-gate-er-split-v7.md or any human-gate-library-awsSdk-*.md record. -->

Reviewer: <name>
Date: <date>

## Decision
- [x] ACCEPT WITH CONDITIONS. Part B is accepted as code that has never made a live call. Every AWS, Anthropic and Voyage client was tested only against local HTTP stubs and SDK endpoint overrides. The first live call is a Phase 14 step under its own approval record, with a stated cost bound.
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- Authority:
  - decisions 8-12 of `drafts/preparation.md`, accepted in chat on 2026-11-17 ("accept all decisions, implement bedrock client");
  - the professor's approval `human-gate-professor-approval-2026-11-17.md`, condition 5;
  - my eight library records `human-gate-library-awsSdk-{s3,dynamodb,s3vectors,neptunedata,sqs,secretsmanager,url-connection-client,bedrockruntime}.md` (each `software.amazon.awssdk:<artifact>:2.57.8`, Compile, signed 2026-11-17);
  - my question-card answers recorded in `part-b/run-status.md`:
    - "Yes, update it (Recommended)": the services golden `answerHash`;
    - "Do it in Part B (Recommended)": the ER job scope;
    - "Derive from model budget (Recommended)": the R7-01 job deadline;
    - "Derive from model budget (Recommended)": the R10-01 ER per-call timeout;
    - "Fix it now (Recommended)": R11-01, the ER reserve before starting a call;
    - "Fix all three now": R12-01 to R12-03;
    - "I'll free space now": the full disk;
    - "Accept at gate (Recommended)": R13-01, the ER floor at which no call can start (G6).
- dependency-updater (`project/Versions.scala`, `reports/dependency-updates/**`): `Versions.awsSdk = "2.57.8"`; vulnerability review, OSV `querybatch` over the 51 resolved modules: all `{}`; positive controls returned advisories (B1, B1-REPAIR-01).
- build-engineer (`build.sbt`, `project/**`, `docker/**`):
  - 8 SDK coordinates in `project/Dependencies.scala`;
  - `url-connection-client` is the only HTTP client, checked by the `httpClientFence` gate step, which also reads `META-INF/services` registrations;
  - module graph `services -> core, rag, storage, entityResolution`;
  - services `Main-Class` pinned;
  - batch image `scholarchain-batch` with entrypoint `BatchMain`;
  - `VersionLedgerSpec` extended (B2, B2-REPAIR-01, -02, -03).
- domain-engineer (`modules/core/**`): 25 optional config fields, providers and secret IDs per task, queue settings (B3).
- storage-engineer (`modules/storage/**`, `modules/storage-api/**`):
  - `SecretReader`, `MessageQueue`;
  - live S3, DynamoDB, S3 Vectors, Neptune (query and bulk loader), SQS and Secrets Manager adapters on sync clients, SDK retries off;
  - `LiveClients.deployed` / `stubbed`;
  - P11-R4-01 fixed (rule version `storage-loader/10`);
  - canonical DynamoDB numbers and keys (B4, B4-REPAIR-01, -02).
- rag-engineer (`modules/rag/**`, `prompts/**`):
  - `AnthropicLanguageModel` and `VoyageEmbedder` (JDK HTTP), `BedrockLanguageModel` (Converse, offline only), `ModelClients.deployed`;
  - `EmbeddingWorker` (`embedding-job-v1`);
  - `model-call-log-v2`, `model-price-table/2`;
  - client descriptor `rag-client-descriptor/1` in `rag-query-audit-v2` and in the run ID for live providers;
  - current models page `prompts/models/models-v4.md` (sha256 `e0399dcd…ab54`; v1-v3 kept as pinned history). Its ER bullet states the derived per-call bound, the 495 s admission rule and the current ER versions (B5, B5-REPAIR-01, -02, -03, -04).
- service-engineer (`modules/services/**`):
  - deployed composition, `SecretsManagerTokenSource`;
  - `BatchMain` (loader, embedding, entity-resolution; exit codes 0/2/3/4/5/6/7/8);
  - `model_call` / `vector_call` events;
  - sync-to-202 hand-off with replay;
  - `EntityResolutionJob` over the Phase 4 export with the firewall;
  - ER per-call timeout derived from the model budget (`ErCallTimeout`, `services-er-call-timeout/1`), the `--max-seconds` floor, and pre-call checks (no call after an interrupt, or without time for one call plus the reserve);
  - versions `services-er-adjudicator/4`, `services-er-job/3`, `services-batch-main/3`;
  - the ER `promptVersion` with a single `sha256:` prefix (B6-REPAIR-04). This changes the ER cache key, the config digest and the ER run ID; nothing persists them yet;
  - golden run IDs updated (B3-FOLLOW-01, B6, B6-REPAIR-01 to -04, B6-ER-01).
- entity-resolution-engineer (`modules/entity-resolution/**`):
  - bundled `AdjudicationFirewall` artifact (sha256 `5d9c8052…2caf`; 169 CALIBRATION, 114 HELD_OUT);
  - `BoundedAdjudicator.firewalled`, `ResolveEntry.runInMemory`;
  - endpoint-key agreement tests;
  - the CLI adjudicator accepts test doubles only (ER1, ER1-REPAIR-01).
- infra-engineer (`infra/terraform/**`, `scripts/**`):
  - per-task env and IAM from `role_secrets`;
  - batch ECR repository, image build and push;
  - per-family batch arguments with `--run-id` validation;
  - worker command bounds;
  - dashboard `model_call` / `vector_call` widgets;
  - smoke test accepts 202 and polls;
  - rollback guard for a missing batch image;
  - the ER dry-run cost line (N × 3 × 2048 output tokens, input tokens on top) and the ER run-time floor (`--max-minutes` at least 11) (B7, B7-REPAIR-01, FOLLOW-01 to -06).
- test-engineer (`tests/**`): 33 cross-module tests in `tests/adversarial/.../p13b/` (B8, B8-REPAIR-01), covering:
  - the source boundary (R1-02, R4-02, R5-11, R12-01):
    - only `storage` and rag's `bedrockruntime` name the AWS SDK;
    - no in-memory port is wired into a deployed composition;
    - no live host in test sources or test resources outside an exact (file, host, count) allowlist;
  - an offline deployed query through the real SDK clients against 127.0.0.1 stubs, under a loopback guard;
  - failure paths (429, 529, 400, refusal, Voyage dimension mismatch, Secrets Manager access denied, S3 Vectors throttling). A degraded semantic retrieval shows in the answer summary but not in `/v1/explain` (R12-02);
  - the batch dispatcher's exit codes and the ER run-time floor;
  - the ER firewall over the production path: HELD_OUT pairs make 0 provider calls against a non-vacuous baseline (R9-06; mutant coverage by code reading);
  - the R5-02 cache key, and the single-prefix `promptVersion` (R12-03).
- documentation-engineer (`docs/**`, `README.md`):
  - `docs/storage.md`: `storage-loader/10`, the rollback limit, the live adapters;
  - `docs/rest-api.md`: the 202 hand-off, deployed `/readyz`, the token rotation procedure, the superseded check M;
  - `docs/embeddings.md`, `docs/runtime-agents.md`, `docs/entity-resolution.md`: the live clients, the ER firewall path and per-call timeout, `/6` marked as Phase 5 history;
  - `README.md`: the live-client section, which states the open `CLAUDE.md` difference;
  - later passes: the ER versions and the 495 s admission rule, the models-v4 sha replay, the check evidence and its provenance, and `rest-api.md` 21.9 (where a degraded retrieval shows) (B10-DOCS, -02 to -05).
- code-reviewer: rounds 1-12 and the final round 13 (`reviews/part-b-round-*.md`).
- $0: no AWS, Anthropic or Voyage call. No change to `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`. No `terraform apply`. No image push.

## Gate evidence
- Check of record: `scripts/check.sh`, a full run on the final tree from 19:30:18 to about 19:57 on 2026-11-18. The orchestrator ran it with no other sbt process running. Result: `check.sh: ALL GATES PASSED (13 steps)`.
  - Steps: agent-files, json-config, shell-syntax, shell-lint, sbt-check (1461 s), smoke-local, datasets, terraform-fmt, terraform-init, terraform-validate, terraform-test, trivy, script-tests (122 s).
  - sbt totals: core 977, storageApi 69, hadoop 101, spark 299, storage 323, rag 399, services 215, entityResolution 814 (1 skipped, pre-existing), adversarial 1317. That is 4,514 tests, 0 failed. `httpClientFence: passed`; meta-build (`VersionLedgerSpec`) 127/127.
  - No Scala, build, Docker, script or Terraform file changed after the run started. The DOCS-05 prose edits ended at about 19:33; no test reads `docs/*.md`.
  - Logs: `part-b/verification/p13b-b10-check/` (13 step logs plus `console.txt`). sha256: `console.txt` `713559f0…93a6`, `05-sbt-check.log` `8ccd2f84…ecd1`.
- Package of record: `scripts/package.sh --allow-dirty`, with no push. A `--allow-dirty` build is required because the tree is uncommitted; `deploy.sh` refuses a `-dirty` tag.
  - Tag `208f6070…57c-dirty`.
  - Jars: hadoop 12,574,131 bytes, spark 12,763,588 bytes, services 40,139,663 bytes (sha256 `386beb64…a4f1`).
  - Images, both linux/arm64: `scholarchain-services` `sha256:06e95953…3913` and `scholarchain-batch` `sha256:55455d33…25e8`.
  - The services jar contains no `io/netty`, `org/apache/http`, `org/apache/hc`, SDK Apache or Netty client, or native CRT (`software/amazon/awssdk/crt/`) classes. Only the SDK's pure-Java `crt-core` configuration module is present.
  - Evidence: `part-b/verification/p13b-b10-package/` (`manifest.json` sha256 `b48fe605…f298`, `SHA256SUMS`, both docker build logs, and `console.txt` sha256 `0b466b40…484f`).
  - A clean-commit package and a fresh-clone check run after the commit (follow-up).
- A grep of every Part B verification log for credential-like strings (`sk-ant`, `AKIA…`, private-key headers, `pa-…`) found 0 files.
- Per-step `sbt check` logs are in `part-b/verification/*-sbt-check.txt`. These non-final runs did not pass:
  - B3: the golden `runId`; repaired.
  - B2-REPAIR-02: `DashboardEventsSpec`, after a concurrent infra edit; repaired.
  - B6-REPAIR-04: its own check failed because the disk was full (`p13b-b6-repair-04-sbt-check-enospc-failed.txt`, sha256 `65bfd724…8cd9`). There were 112 adversarial failures, all ENOSPC; the p13b suites passed.
  - B5-REPAIR-04: its own check (JVM 13229) was cut off by the restart. Its outcome is unknown and it is not cited.
- B6-REPAIR-04 and B5-REPAIR-04 are covered by B8-REPAIR-01's check (19:03:32 to 19:27:59, exit 0, adversarial 1317, all Failed 0, `p13b-b8-repair-01-sbt-check.txt`, sha256 `e3395c26…7df7`), which a Part B agent ran with no other sbt running. They are also covered by B10.
- A pass at 18:42:02 by a process that was not part of Part B is archived as corroboration only (`p13b-b5-repair-04-b6-repair-04-sbt-check.txt`, sha256 `32d41733…f704`). Another Claude process on this machine started it, and its log was copied from that session's scratchpad (R13-05).
- Infra evidence:
  - `scripts/test/evidence/p13b-b7*/`, each with SHA256SUMS; the orchestrator re-ran `shasum -a 256 -c` on each, exit 0;
  - offline Terraform tests (mock provider) 97 runs, script tests, mutants killed, trivy 0 misconfigurations.
- Reviews: rounds 1-12 and the final round 13 all returned APPROVE WITH CONDITIONS.
  - Round 13's last open condition was the B10 check and package; both are met above.
  - Every other blocking condition is met, or is a decision in this record (R13-01 under G6).
  - Round 9: "no production path where a HELD_OUT gold pair reaches a model call or cache read".
- Counts-only run of the real firewall over `phase4-sample`:
  - 82 candidate pairs;
  - 1 CALIBRATION and 1 HELD_OUT endpoint match;
  - the HELD_OUT one was refused.
  - No label read, no metric (H1 kept).

## Professor condition 5
| Condition 5 part | My finding |
|---|---|
| Claude Haiku 5.5 through the Anthropic API for synthesis and ER adjudication | [x] met in code: `AnthropicLanguageModel`, model `claude-haiku-5-5`, used for synthesis, verification and ER adjudication. Not called live |
| Voyage voyage-4-lite for embeddings (256 dims) | [x] met in code: `VoyageEmbedder`, `voyage-4-lite`, 256, matching the S3 Vectors indexes. Not called live |
| Bedrock kept configurable | [x] `BedrockLanguageModel` behind the provider switch, tested offline only. Not to be enabled before its timeout and reattempt rules exist (G9) |
| Models and configurations documented | [x] `prompts/models/models-v4.md` (current), config contract, `infra/terraform/README.md` |
| External API costs count toward $25 | [x] every model call logs tokens and an estimated cost (`model-call-log-v2`, `model-price-table/2`: Haiku 5.5 $0.10 / $0.50 per M input / output; voyage-4-lite $0.02 per M). Bedrock is unpriced (unused). Audit tokens are not billed tokens (R5-05) |

## Decisions at this gate
- **G1 (R1-01, module graph).** `build.sbt` now has `services -> core, rag, storage, entityResolution` (decision 11). `CLAUDE.md` "Module dependency boundaries" still says `services -> core, rag`.
  - [x] (b) I reviewed the seven flipped `VersionLedgerSpec` assertions (B2 report) and accept the drift until (a) is ratified.
  - [x] (a) factory-engineer drafts a PROPOSED `CLAUDE.md` amendment (graph line only) for my ratification and a restart, as a follow-up.
- **G2 (R5-01, model budget).** Services and entity-resolution tasks set `SCHOLARCHAIN_MODELS_MAX_OUTPUT_TOKENS=16000` and `SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS=120000`. The worst-case output cost of one Haiku call is $0.008. The 120000 ms timeout also sets three derived values:
  - the deployed async job deadline, `min(600 s, max(4 × sync, 3 × requestTimeoutMs))` = 360 s (my R7-01 choice);
  - the ER per-call timeout, 435 s (my R10-01 choice);
  - the ER run-time floor: `--max-seconds` at least 495, `--max-minutes` at least 11.

  Revert path: `infra/terraform/README.md`. A revert must also recompute the `run-batch-task.sh` constants `ER_CALL_TIMEOUT_SECONDS` and `ER_MIN_BATCH_MAX_SECONDS` (165 s and 225 s at 30000 ms). Until they are recomputed they are too strict, not unsafe.
  - [x] Accept.
  - [ ] Revert to the 1024 / 30 s defaults.
- **G3 (R5-03).** For live providers, the client descriptor (effort, structured outputs, API version, turn rules) goes into the audit (`rag-query-audit-v2`) and into the run ID. The local run IDs and audit are byte-identical to before.
  - [x] Accept.
  - [ ] Use config fields instead.
- **G4 (R6-01, R3-04 c).**
  - [x] `max_workers = 1` for the embedding worker.
  - [x] Worker command `embedding --max-receives 500 --max-messages 2000 --max-seconds 3600`.
  - [x] No ECS task produces embedding jobs yet.
- **G5 (R8-07, IAM and plan).** I reviewed the cumulative IAM changes and the expected plan:
  - [x] Loader task role: `s3vectors:GetIndex`.
  - [x] Deployment role: ECR push and DescribeImages on the batch repository.
  - [x] Per-task Secrets Manager grants from `role_secrets`; `apiTokenSecretId` only on services.
  - [x] The shared Bedrock statement also grants `InvokeModelWithResponseStream` (inactive in course; quotas are 0).
  - [x] Unused grants are kept for now (`CancelLoaderJob`, `WriteDataViaQuery`, `UpdateItem`, `ConditionCheckItem`; R4-08). Narrowing them is an optional follow-up.
  - [x] Expected plan by code reading: task definitions replaced, policies, the dashboard and the state machine updated in place, a new batch ECR repository, nothing stateful. A real `scripts/plan.sh` with cost review comes before any apply (Phase 14).
- **G6 (ER job, ER1 assumptions with the round 9 caveats (a)-(c)).**
  - [x] A HELD_OUT pair matches only as a whole pair (rule 1 pair ID, rule 2 endpoint key).
  - [x] A run skips HELD_OUT pairs and continues, never sending them to a model.
  - [x] A live ER run is bounded by `min(100, --max-pairs)` counted Anthropic calls. Each counted call can send up to 3 HTTP requests (1 + maxRetries) of at most 2048 output tokens each, so at most 300 requests and 614,400 output tokens (about $0.31 of output at $0.50/M), with input tokens on top (R10-01, R10-02).
  - [x] My R10-01 choice ("Derive from model budget"): the ER per-call timeout is derived from the model budget (`services-er-call-timeout/1`: 435 s at 120 s and 2 retries), not the policy's 10 s, so a billed call is not abandoned and stays in the cost log. An ER run needs `--max-seconds` of at least 495 (`run-batch-task.sh`: `--max-minutes` at least 11), or it exits 2 before anything is built. No call starts after the job is interrupted, or when less than one call's timeout plus the 60 s reserve is left (my R11-01 choice, "Fix it now"). A call abandoned at 435 s (a stalled body) may still be billed (P13B-B6-REPAIR-02).
  - [x] R13-01, accepted as a known LOW limit (my answer "Accept at gate"):
    - The floor (495 s) equals the time a call needs before it may start. At exactly `--max-seconds 495`, no call starts, yet the job exits 0. Only `adjudicationCallsNotStarted` shows it.
    - At the script minimum (`--max-minutes 11`, 540 s) about 45 s remain for reading input.
    - No money is at risk. Phase 14 ER runs use the default 3600 s.
    - The follow-up is to raise the floor or return non-zero when every call was refused.
  - [x] `--run-id` names the Hadoop Phase 4 input run.
- **G7 (R9-05).** No producer stages the Phase 4 JSON-lines export to `curated/hadoop/<S>/<R>/phase4-jsonl/` in S3. Ownership is unassigned (hadoop-engineer or infra-engineer). It is needed only for a live ER run.
  - [x] I assign it before the Phase 14 ER step: <owner>.
- **G8 (R4-09, process).** dependency-updater queried the `secretsmanager` artifact on OSV through a request-body file, so no Bash line contained the guarded word.
  - [x] I accept this method for a public package lookup and accept the osv-01 result.
  - [ ] I do not accept it; the B1 list-page evidence stands for that artifact.
- **G9 (R6-04, R6-08).**
  - [x] Planner (1000) and adjudication (2048) output budgets are Phase 14 smoke checks; raising them is a versioned change.
  - [x] Bedrock is not enabled before its timeout and reattempt rules exist.
- **G10 (R8-06).** [x] The `vector-call-log` event schema was not bumped after `status` was removed. I accept it (no consumer outside the dashboard query, which was updated).
- **G11 (R2-04).** [x] The whole-config digest moves every run ID when the config shape changes. I accept this; the golden updates were made under my explicit answer.
- **G12.** [x] Commit Part B now as one commit staged by path per `drafts/part-b-commit-plan.md`.

## Conditions I accept
1. [x] No live call in Part B. Each first live call (Anthropic, Voyage, every AWS service) is a Phase 14 step under its own approval record with a cost bound inside the $25 cap.
2. [x] Before any apply: a real `scripts/plan.sh` plan and a cost review (CLAUDE.md rule 6).
3. [x] Rolling back across `storage-loader/10` blocks open loader runs (fail-closed; R4-05, documented). `rollback.sh` refuses a target without a batch image unless `--allow-missing-batch-image` is given.
4. [x] R8-07 (3): jobs can now run up to 6 times longer (360 s deadline), so a services deployment (`shutdownDrainMs` 10 s) can cut more running async jobs. Deploy outside a live query window.
5. [x] Deployed `POST /v1/query` may answer 202 (async) instead of 504, with replay (409 then 200). Deployed `/readyz` checks differ from local. Both are documented in `docs/rest-api.md`.
6. [x] R7-06 API token rotation: only `AWSCURRENT` is read, every 300 s. After a rotation the new token gets 401 and the old one keeps working, each for up to 300 s. Procedure (documented in `docs/rest-api.md`): rotate, wait at least 5 minutes, then switch clients.
7. [x] Third-party SDK transitives were reviewed by OSV `querybatch` only (51 modules, `{}`); no licence audit beyond the POM headers.
8. [x] R3-07: turning Bedrock on is a Terraform change (`enable_bedrock_invoke`), not only a config value; it goes through plan, review and apply like any other.
9. [x] The ER firewall protects the production path. The ER CLI adjudicator accepts test doubles only. The held-out evaluation stays a separate, single, later run (Part A H1).

## Process notes accepted
- [x] Orchestrator error: an infra edit to `observability/main.tf` ran during an sbt gate and turned it red (`DashboardEventsSpec`). Repaired in B6-REPAIR-01. Since then, infra edits to files that Scala tests read run only between gates.
- [x] The auto-mode classifier denied:
  - the first `answerHash` edit (then done under my answer);
  - one infra grep;
  - the ER1 mutation fail-before runs (they are covered by B8 item 9).
  None was worked around.
- [x] infra-engineer ran one Bash grep containing "secret" (one mock ARN line printed, no value), wrote scratch files with Bash redirects after a Write was refused (known gap 1A), and captured logs with `script -q`.
- [x] rag-engineer ran one `cd … && sbt`. Several agents' long sbt runs were moved to the background by the harness. No two Part B sbt runs overlapped. However, from 17:48 to 18:42, `sbt check` runs started by other Claude processes on this machine (PIDs 10026, 10816, and the 18:17:57 run) overlapped rag-engineer's runs. The 18:42:03 test marker was written by a run that no Part B agent started (R13-06).
- [x] The disk filled during B6-REPAIR-04's check (120 MiB free). No agent deleted anything; I freed the space myself. I also restarted the app mid-run, and the run resumed from the PAUSED entry.
- [x] The classifier denied rag-engineer's `kill` of its own check; it was not retried. test-engineer stopped a mistaken `caffeinate -w 1` with `pkill`. service-engineer edited three of its own specs with `sed -i` (a Bash write, known gap 1A, inside its territory). Both B6-REPAIR-03/04 fail-before logs were transcribed by hand from the console.
- [x] `models-v4.md` was edited in place before its first commit (B5-REPAIR-04). Older reports and reviews cite its earlier sha `a2e16c29…cd44`, which is correct for their time.
- [x] Fail-before for the B5-REPAIR-01 repairs was shown by code reading only (R6-07).
- [x] documentation-engineer ran Bash lines containing file or identifier names with a capital-S "Secret" (for example `SecretReader.scala`). None contained the lowercase guarded words, and no secret file was read.

## Manual changes made
- None. (Edit if you changed anything by hand.)

## Remaining risks
- Nothing has been verified against a live endpoint. Request shapes, auth, quotas and prices are checked against stubs and documentation only.
- Retries can multiply with `StructuredCall` attempts (bounded and documented, `model-retry/2`).
- The Bash write gap (1A), path-form normalisation (HIGH-3) and the other standing control-plane gaps in `docs/agents.md` Known gaps.
- Part B evidence logs keep absolute local paths with my macOS user name (as in Part A, G3 there).
- The firewall covers whole pairs by pair ID or endpoint key. A gold pair outside the frozen split is not protected (there is none by construction).
- No bounded load test for storage yet ($0 rule; Phase 14).
- The `run-batch-task.sh` ER constants (435 s, 495 s, 3 requests per call) are tied to the Terraform timeout and `maxRetries` only by a comment.
- The ER manifest field `policies.<task>.llm.timeoutMillis` still shows the policy's 10000. The 435000 actually in effect is recorded in `llm.provider`, `llm.descriptor` and the run summary.
- A stalled response body after its headers can hold a call until the derived per-call bound. The abandoned request may still be billed.
- R12-05, limits of the loopback guard:
  - it covers only the adversarial JVM during 3 suites;
  - it fails loudly on JDK 18 or later;
  - it does not refuse subprocesses (`checkExec`), a loopback proxy, or native sockets.
  The static scans back it up.
- R12-01 residuals:
  - the live-host scan skips `.jsonl`, `.csv`, `.xml`, `.sql`, `.sh`, `.md`, `.hcl`, files with no extension, and `src/main/resources`;
  - it misses hosts split by string concatenation;
  - a literal moved from a refused-input use to a live use at the same count passes.
  Runtime refusals still block live endpoints in tests.
- A degraded semantic retrieval is visible in the answer summary but not in `/v1/explain`, where it looks the same as no semantic hits (`docs/rest-api.md` 21.9).
- `docs/rest-api.md` section 20 keeps a Phase 10 replay block that cannot be re-run without pipes. It is marked superseded, and Phase 10 prose there still says `dependsOn(core, rag)`, as history.

## Follow-ups (owner)
- `CLAUDE.md` module-graph amendment (factory-engineer; my ratification; restart). G1 (a).
- Phase 4 export staging to S3 (owner per G7).
- Optional: narrow the unused IAM grants (infra-engineer).
- Optional: reject pasted key values in secret-reference fields (R2-06, domain-engineer).
- Optional: the Temurin scaladoc in `project/Versions.scala` (dependency-updater). The decision 8 table lists `url-connection-client` for storage only; my library record ("storage, rag") governs (R1-10).
- Optional: a SIGTERM hook so a stopped batch task still writes its summary (R8-01 remainder, service-engineer).
- Optional: record the effective ER `timeoutMillis` in the ER manifest (entity-resolution-engineer).
- Optional: tie the `run-batch-task.sh` ER constants mechanically to the Terraform timeout and `maxRetries` (infra-engineer).
- Optional: repoint the older models-page citations in `scripts/` and `infra/` to `models-v4.md` (R11-06, infra-engineer).
- Optional: a docs pass, with pipes allowed, to replay or retire the `docs/rest-api.md` section 20 block (documentation-engineer).
- Optional: remove the leftover "How to make this your record" section in the professor record (me; R2-08).
- R13-01: raise the ER floor by an input-read allowance, or return non-zero when every call was refused (service-engineer and infra-engineer). Do this before an ER run with a short `--max-seconds`.
- Optional: R13-02, a scaladoc in `LanguageModelAdjudicator` should name the reserve (service-engineer).
- Optional: carry the semantic gap note into `/v1/explain` (rag-engineer or service-engineer).
- Optional: R13-05 wording. The docs should lead with the 19:27:59 check, not the 18:42 one (documentation-engineer).
- After the commit: a clean-commit `scripts/package.sh` and a fresh-clone `scripts/check.sh`, as in Phase 13 H4. The B10 package is a `-dirty` build of the uncommitted tree.
- Part A G1 (a): per-source cells in the held-out report (entity-resolution-engineer) before the held-out run.
- Phase 14: plan and cost review, first live calls under their own records, bounded load test.

## Commit
- One commit, staged by path (`drafts/part-b-commit-plan.md`). Then I record the hash in `docs/agent-runs/phase-13b/part-b/commit.txt`.

---

How to make this your record:

```bash
cp docs/agent-runs/phase-13b/drafts/part-b-gate-record-proposal.md docs/agent-runs/phase-13b/human-gate-part-b.md
```

Then open it, check every box against your own view, fill in Reviewer, Date and the G7 owner, delete the HTML comment and this last section, and save.
