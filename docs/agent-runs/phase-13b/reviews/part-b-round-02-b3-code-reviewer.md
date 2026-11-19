## Verdict: APPROVE WITH CONDITIONS

There is no blocking defect in P13B-B3 or P13B-B3-FOLLOW-01. Every check in the work order passed. The conditions are about evidence and later work: R2-01 and R2-05 shape what P13B-B7, B5 and B6 must do, and R2-02 and R2-03 must be closed before the commit.

## What I verified

- **Backwards compatibility holds.** `LiveClientConfigSpec.scala:124-202` builds a Terraform-shaped Phase 12 environment that matches `course.tfvars` `app_config` lines 83-103 and `envs/course/main.tf:143-183`. It loads with local providers and the defaults. `sampleJson` loads unchanged (204-217), and so does a `dynamoDb` section without the two new tables (219-227). Every new field is optional, and the new rules only switch on when a provider is selected.
- **Secret IDs are identifiers only, and core reads no secret.** The two new fields use the existing `secretRef` rule (`ConfigValidator.scala:280-292`). `toString` prints `<set>` or `<unset>` (tested at `LiveClientConfigSpec.scala:785-796`). Core has no AWS SDK: the `build.sbt` `httpClientFence` lists `core` as AWS-free.
- **`modelEndpointSecretId` cannot hand one provider the other's key.** It is not an alias and not a fallback (`ConfigModel.scala:570-576`). The missing-key message says it is not used (`ConfigValidator.scala:175-181`), and two tests show it is no fallback (`LiveClientConfigSpec.scala:601-627`). The only places that set it are Terraform; `git log -S` finds no application code that reads it.
- **The URL rule is correct.** Plain `http` is allowed only for exact `localhost` or `127.0.0.1`. User information, query, fragment and trailing `/` are refused (`ConfigValidator.scala:97-123`). It is tested with 10 good and 23 bad URLs on all 9 paths (`LiveClientConfigSpec.scala:536-589`), including `localhost.example.invalid`, `127.0.0.2` and `user:pw@`.
- **Queue env names.** Core now reads `SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL` and `..._DLQ_URL`. The old `EMBEDDING_QUEUE_URL` and `EMBEDDING_DLQ_URL` are no longer read, and a test pins this (line 196). No current code reads the old names (the worker program is B5's), so nothing breaks today. The Terraform changes are in R2-01.
- **Dimension rule.** The default is 256 through `effectiveEmbeddingDimension`. It must equal `s3Vectors.dimension` when it is set, or when the provider is `voyage`. It is skipped when either dimension is itself invalid. Tested at 711-738. The course `vector_dimension` is 256, so it matches.
- **The B3 assumptions add no hidden change for earlier configurations:**
  - The rules for one `llmProvider` and "recorded ID = called ID" only switch on for `anthropic`, `bedrock` or `voyage`. The course config (`claude-haiku-5-5` twice, `voyage-4-lite`) already satisfies them.
  - "Recorded ID = called ID" also means one model for synthesis and verification under a live provider. That is a design limit, not a defect.
  - `null` means unset, and this changes nothing for `Option` fields: `get` already filtered `Null` at `ConfigResolver.scala:198-204`, and a required field set to null is already `MISSING_FIELD` at line 111. The only real change is `secrets = null`: it used to crash with an NPE and now gives an empty `SecretsConfig`.
  - Spark analytics fields are all required, so `withoutNulls` does not affect them.
  - The one real change is the config digest (R2-04).
- **`withoutNulls` has a fail-before test.** The tests at 403-439 cover it. The B3 report records the probe: with the call removed, 3 tests failed (NullPointerExceptions), with counts given. The raw output is not saved (R2-02).
- **The golden-file diff is exactly the 9 digest-derived lines.** `git diff -- modules/services` shows 9 changed lines in total:
  - `query-response-sync.json`: 6 `runId` lines.
  - `explain-response.json`: `queryRunId` at line 7, `plan.provenance.runId` at line 50, and `answerHash` at line 321. The `answerHash` values match Amendment 1 exactly.
  - Nothing else changed. The Spark run ID `run-9e35908d…` is untouched.
- **Where the digest comes from.** `RagSettings.scala:332` (HEAD) is `Hashing.textHash(ScholarPickler.write(config))`, so the whole config is hashed.
- **The passing `sbt check` is real.** I read the end of `/private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/be4a085ei.output`, lines 2656-2681:
  - core 977, and 47 / 299 / 101 / 786 (1 skipped) / 209 / services 145 / 319 / 1284, all with Failed 0;
  - `[success] Total time: 1477 s`, completed 2:21:14 AM;
  - `VersionLedgerSpec` 111 passed;
  - "Recorded passing gate", exit 0.
  - Every in-scope file was last changed before the marker time of 02:21:16 (the latest is `explain-response.json` at 01:55:36).

## Findings (by severity)

**P13B-R2-01 (MEDIUM). Owner: infra-engineer, in P13B-B7.**
Terraform must match the new contract. B3 does not change Terraform; these are what B7 must do.
- Files: `infra/terraform/modules/runtime/main.tf:347,355-367`, `infra/terraform/envs/course/main.tf:165`, `infra/terraform/modules/embedding-worker/main.tf:282-289`, `infra/terraform/modules/dynamodb/main.tf:7-8,40-41`.
- **The problem:**
  - `ConfigValidator.scala:226-258` refuses to start a task that selects `anthropic` or `voyage` without the matching key ID.
  - Secrets Manager IAM is granted per task (`runtime/main.tf:257-278`): services can read api-token, anthropic and voyage; loader and embedding can read voyage; entity-resolution can read anthropic.
  - If the provider switches go into `app_config` (the common env), every task needs both key IDs, which does not match its IAM.
- **Fix:**
  1. Set the provider switches and key IDs per task:
     - services: `llmProvider=anthropic`, `embeddingProvider=voyage`, both key IDs;
     - loader and embedding: `embeddingProvider=voyage` and the Voyage key ID only;
     - entity-resolution: `llmProvider=anthropic` and the Anthropic key ID only.
  2. Replace `EMBEDDING_QUEUE_URL` and `EMBEDDING_DLQ_URL` with the `SCHOLARCHAIN_QUEUES_*` names. Give the queue URL to every producer task, not only the worker.
  3. Set `config_key = "queryJob"` and `config_key = "idempotencyKey"` in `modules/dynamodb`. The table names would be `scholarchain-course-query-job` and `scholarchain-course-idempotency-key`. Setting either one makes the section present, so the other 16 names are then required; they already flow through `config_table_names`.
  4. Stop setting `SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID`. Today it is the Anthropic ARN in the common env and the Voyage ARN in loader, embedding and the worker, which is exactly the cross-key hazard that B3 avoids.
  5. Update the stale comments (runtime 355-356, embedding-worker 282-284, dynamodb 7-8).
  6. Extend the `AVD-AWS-0036` trivy ignore to the new `*_SECRET_ID` names.
  7. Never set `SCHOLARCHAIN_AWS_ENDPOINTS_*`, `*_BASE_URL` or a localhost queue URL in a deployment.

**P13B-R2-02 (LOW). Owner: orchestrator. Provenance.**
The only copy of the passing `sbt check` log is under `/private/tmp/.../tasks/be4a085ei.output`, which a reboot or cleanup can delete. The output of the `withoutNulls` fail-before probe is in the B3 report only as counts.
Fix: copy the check log, and the probe output if it still exists, into `docs/agent-runs/phase-13b/verification/` with sha256 entries before the gate, as Part A did with `p13b-a3-sbt-check.txt`.

**P13B-R2-03 (LOW). Owner: orchestrator, then build-engineer.**
`project/ClasspathFence.scala` was changed at 02:25:38, after the 02:21:16 marker (this is B2-REPAIR-01 territory, outside my scope). The passing check therefore does not cover the tree as it will be committed.
Fix: run one fresh foreground `sbt check` on the final combined tree before the commit, and paste its output.

**P13B-R2-04 (LOW). Owner: the human gate; rag-engineer if the human chooses to change it.**
`RagSettings.scala:332` hashes the whole serialized config, with defaults included. Every additive config field therefore moves every query `runId` and `answerHash`. The decision to update the golden files instead of changing the digest was the orchestrator's (FOLLOW-01 work order, line 7); only the `answerHash` edit was the human's.
Fix: the human gate states that it accepts this knowingly. Optionally, a later rag-engineer change could define the digest over a canonical form that leaves out unset defaults.

**P13B-R2-05 (LOW). Owners: rag-engineer (B5) and service-engineer (B6). Consumer rules that core cannot enforce.**
- (a) The Anthropic and Voyage clients must take their key only from `anthropicApiKeySecretId` or `voyageApiKeySecretId`. A B5/B6 test should show that `modelEndpointSecretId` is never read.
- (b) The URL and queue rules accept `http://localhost` in any configuration (`ConfigValidator.scala:97-98`). The deployed composition should refuse any `awsEndpoints.*` override, any `http://` base URL, and any localhost queue URL.
- (c) A `baseUrl` may carry a path (`https://proxy/v1`), and "the client appends the API path" (`ConfigModel.scala`, `AnthropicModelConfig` scaladoc). The client must define how the two join, so the result is not `/v1/v1/messages`.
- (d) For the local provider the dimension rule does not fire. `effectiveEmbeddingDimension` (`ConfigModel.scala:423-424`) can then be 256 while the index is, for example, 1024, so the local embedder must not size its vectors from it.

**P13B-R2-06 (LOW, optional hardening). Owner: domain-engineer.**
The secret-reference rule accepts a pasted key value that uses only name characters (an `sk-ant-…` string passes). `ConfigModel.scala:549-555` documents this limit. The distinctness check (`ConfigValidator.scala:283-291`) compares strings, so a name and the ARN of the same entry both pass.
Fix: reject known key-value prefixes in the two new fields, with a test, and either document the name-versus-ARN limit or normalize before comparing.

**P13B-R2-07 (INFO). Owner: rag-engineer.**
`embeddingDimension` accepts any value in 1..4096. I did not check which output dimensions Voyage supports (B3 ASSUMPTIONS item 4 says the same). The Voyage client should reject an unsupported dimension when it starts.

**P13B-R2-08 (INFO). Owner: the human; outside this scope.**
`docs/agent-runs/phase-13b/human-gate-professor-approval-2026-11-17.md:53-61` still holds the "How to make this your record" section, which the file itself says to delete. Only the human can edit it.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P13B-B9-R2, a read-only review of P13B-B3 (additive live-client config fields in modules/core) and P13B-B3-FOLLOW-01 (9 config-digest-derived golden values in two services contract files, one of them authorized by the human), uncommitted in the working tree.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git diff --stat` (exit 0)
- `git diff -- modules/services` (exit 0)
- `git status --porcelain --untracked-files=all -- modules` (exit 0)
- `git diff -- <ConfigModel.scala>` (exit 0)
- `git diff -- <ConfigValidator.scala>` (exit 0)
- `git diff -- <ConfigResolver.scala> <ConfigSchema.scala>` (exit 0)
- `git diff -- <ConfigResolverSpec, ConfigSchemaSpec, ApiTokenReferenceSpec>` (exit 0)
- `git diff -- <StorageLoadConfigSpec, ConfigFixtures>` (exit 0)
- `git diff -- build.sbt` (exit 0)
- `git log -S modelEndpointSecretId --name-only --oneline` (exit 0)
- `git show HEAD:infra/terraform/envs/course/variables.tf | grep -n -A40 "app_config"` (exit 0)
- `git show HEAD:infra/terraform/envs/course/course.tfvars | grep -n -A30 "app_config"` (exit 0)
- `git show HEAD:infra/terraform/envs/course/course.tfvars | grep -n -i "dimension"` (exit 0)
- `git show HEAD:infra/terraform/modules/runtime/main.tf | grep -n "secret_arns"` (exit 0)
- `git show HEAD:modules/core/.../SparkAnalyticsConfig.scala | grep -n " = "` (exit 0)
- `git show HEAD:modules/rag/.../RagSettings.scala | grep -n "configDigest"` (exit 0)
- `git show HEAD:modules/rag/.../RagSettings.scala | grep -n "ScholarPickler.write"` (exit 0)
- `git show HEAD:docs/agent-runs/phase-13b/drafts/preparation.md | grep -n -i "decision"` (exit 0)
- `git status --porcelain --untracked-files=all -- docs/agent-runs/phase-13b` (exit 0)
- `ls -R docs/agent-runs/phase-13b` (exit 0)
- `ls -lT <core config dirs, contract dir, .claude/.last-test-run>` (exit 0)
- `ls -lT build.sbt project/...` (exit 0)
- `ls infra/terraform/envs/course` (exit 0)
- `ls -l /private/tmp/.../tasks` (exit 0)
- `.claude/hooks/validate-agent-files.sh --all` (exit 0, VALIDATION PASSED)
- Six commands were blocked by the guard (quoted under RISKS).
- With Read: the work orders, the three reports, the professor record, preparation.md lines 60-104, LiveClientConfigSpec.scala in full, parts of ConfigResolver, ConfigSchema, ConfigValidator and ConfigModel, the Terraform excerpts, .claude/.last-test-run, and lines 2600-2682 of be4a085ei.output.
TEST RESULTS: Not run by me; sbt is outside the reviewer allowlist and the work order forbids it. I read the real output in be4a085ei.output, lines 2656-2681: every module Failed 0 (core 977, services 145, adversarial 1284, the others as listed above), `[success] Total time: 1477 s`, VersionLedgerSpec 111 passed, "Recorded passing gate", exited with code 0. The marker reads 2026-11-18T08:21:16Z.
VALIDATION RESULTS: The golden diff is exactly 9 lines (6 + 2 + 1), and the `answerHash` values match Amendment 1. Every in-scope file predates the passing marker. validate-agent-files.sh --all: VALIDATION PASSED. There are no constitutional changes in the working tree.
ASSUMPTIONS:
1. The test totals the reports cite are the ones in be4a085ei.output; I checked them there.
2. The `withoutNulls` fail-before probe happened as the B3 report describes; there is no saved log of it.
3. ER adjudication records its model through rag's `LanguageModel`, so it is covered by the same `llmProvider` rules (decision 11).
RISKS:
- Blocked, quoted exactly: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain diff --stat". The same block hit `git -C ... diff -- modules/services`. I reran both as plain `git diff`.
- Blocked, quoted exactly: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer". This hit four commands: a standalone `grep` on ConfigResolver.scala, a `grep` with `\|` on the professor record, `git show ... | grep -E` with `\|` on preparation.md, and `grep -E` on the task output. I did not rephrase them to get around the block; I used Read instead.
- The Grep tool was not available in this session.
- Residual risk: the combined tree has changed since the passing check (R2-03).
MANUAL ACTION REQUIRED: At the gate, the human accepts R2-04 knowingly (every additive config change moves every query runId and answerHash). Optionally, the human removes the leftover instruction section from the professor record (R2-08).
BLOCKED-ON OWNER: none for B3 or FOLLOW-01. Routed follow-ups: infra-engineer (R2-01, in B7), rag-engineer and service-engineer (R2-05, R2-07, in B5 and B6), domain-engineer (R2-06, optional).
BLOCKED-ON EVIDENCE: none for this verdict. Before the commit: the check log preserved under verification/ (R2-02), and a fresh `sbt check` of the final combined tree (R2-03).
NEXT GATE: The orchestrator closes R2-02 and R2-03, then the Part B human gate for B3 and FOLLOW-01. B7, B5 and B6 must show how they handled R2-01 and R2-05 in their own review rounds.
