# Phase 14 (apply and deploy through human approval): run status

Orchestrator log for Phase 14. Work order: `README.md`, "Phase 14: apply and deploy through human approval". Account IDs are masked here (`********8009` for the ScholarChain project account; the management account and organization are named by role only). Raw logs stay in gitignored `target/`; `scripts/archive-evidence.sh` produces the redacted evidence directory at the end of the phase.

## Evidence layout (format: `docs/agent-runs/README.md`; same structure as Phase 13)

| Format item | Phase 14 file(s) |
|---|---|
| `prompt.md` (work order: purpose, exact text, inputs, acceptance tests) | `work-orders/prompt.md`: README.md lines 2004-2047 ("Phase 14: apply and deploy through human approval", including "Before starting" inputs and the "Gate" acceptance tests), copied verbatim; sha256 `62163c3c813322f775f7fbf2339013d136d348915d136706074badb3acc957dd`. Repair work orders: `work-orders/P14-WO-*.md` |
| `<agent>-report.md` | `agent-reports/` (infra-engineer P14-WO-01; deploy-engineer deployment report to come) |
| `verification.md` (deterministic output) | `verification/` (check runs) and the per-step results quoted in this file; raw plan and deploy logs stay in gitignored `target/` until `scripts/archive-evidence.sh` writes the redacted archive |
| `review.md` | `reviews/` |
| `repair-NN.md` | the repair sections of this file (cause, owner, fix commit, re-review), e.g. P14-WO-01 |
| `human-gate.md` | the phase gate record (human-written, at the end); the per-action approval records `human-gate-deploy-*.md` and `human-gate-batch-*.md` are the human's step approvals |
| `commit.txt` | the accepted commit hash (human, after the gate commit) |

No chain-of-thought, scratch reasoning or secret is stored here; key values were checked by prefix only.

## 2026-11-18: prerequisites

- Phase 13b post-commit evidence (clean-commit `package.sh` and fresh-clone `check.sh` at `8e3e748`, ALL GATES PASSED) committed as `a65e9df`.
- Human: account upgraded to the Paid Plan in AWS Settings (payment method added).
- Human: `infra/terraform/envs/course/course.local.tfvars` (gitignored) holds `budget_alert_emails` (one address, chosen by the human in chat). Every full plan and every rollback passes `--var-file infra/terraform/envs/course/course.local.tfvars`.

## 2026-11-18/19: bootstrap (ECR repositories only)

| Attempt | Plan (sha256, source commit) | Record | Result |
|---|---|---|---|
| 1 | `aa35f7b8…bcb7` at `a65e9df`, 4 to add | `human-gate-deploy-bootstrap-a65e9df.md` (`02871ee`) | `deploy.sh --execute` 2026-11-19T03:58Z: both `ecr:CreateRepository` calls denied by an explicit deny in organization SCP `p-ig7uevns`. Nothing created; the local state was rewritten (0 resources), so the plan became stale. |
| 2 | `6002ed79…6dbb` at `02871ee`, 4 to add | `human-gate-deploy-bootstrap-02871ee.md` (`50822d1`) | `deploy.sh --execute` 2026-11-19T04:14Z: denied again, now by SCP `p-3wxhh0vz`. Nothing created; plan stale. |
| 3 | `721fcd99…abba` at `50822d1`, 4 to add | `human-gate-deploy-bootstrap-50822d1.md` (`2b3ebe3`) | `deploy.sh --execute` 2026-11-19T04:29:57Z: **Apply complete, 4 added** (`scholarchain-course/services`, `scholarchain-course/batch`, two lifecycle policies). `target/deployments/course-20261119T042951Z/deployment.json` (planKind bootstrap). |

Cause and fix of the denials:

- Wrong first diagnosis (orchestrator): the $20 project spend limit, because the published spend-limit SCP is the only published new-experience policy that names `ecr:CreateRepository`. The human set the limit in AWS Settings, then activated advanced features (irreversible; it removes every spend limit and makes the human the organization administrator). The second attempt was still denied, so that diagnosis was wrong; record 2's statement about the spend limit is corrected in record 3.
- Actual cause (IAM authorization details of the second failure, read by the human now that advanced features allow it): SCP `p-3wxhh0vz` = `AdvancedModeRegionRestrictionSecurityControlPolicy`, attached to the organization Root; request context `aws:RequestedRegion = us-east-1`. Its statement `UsEast1Partitional` denied every action except a list of global services in us-east-1, because the ScholarChain project's home Region is **us-east-2** while the Terraform (Phase 12 decision 1) deploys to us-east-1. The same statement explains the read-only describe denials recorded on 2026-11-16 (`infra/terraform/README.md`, "Running a plan").
- Human decision (chat, 2026-11-18): edit the policy rather than move the deployment to us-east-2. Security change made by the human in the AWS Organizations console (management account): removed only the `UsEast1Partitional` statement from `p-3wxhh0vz`. Unchanged: `UsWest2Partitional` (us-west-2 limited to 35 global actions) and `RegionFloor` (deny every Region except us-east-1, us-east-2, us-west-2); the policy stays attached to the Root. The saved policy was pasted back and checked by the orchestrator: two statements, 35 and 14 NotAction entries, `RegionFloor` condition unchanged.
- Checked by the human: `BudgetsSpendLimitDenyNewWorkloads` (and the other spend-limit SCPs) have no targets.

Cost so far: the two empty repositories only (about $0).

## 2026-11-18: runtime values prepared (human, local files only)

- The human prepared the three values as local files outside the repository (mode 600): the API token (64 hex characters, generated with `openssl rand -hex 32`), an Anthropic key, and a Voyage key. Only prefixes were checked in chat (`sk-ant-`, `pa-`).
- Incident (handled): the first Anthropic key was pasted in full into the chat. The orchestrator asked for rotation; the human created a new key (a different key, checked by its first 14 characters) and was asked to delete the exposed one. No key value is in this repository.
- The new Anthropic key returned HTTP 200 from `GET https://api.anthropic.com/v1/models` (not billed; run by the human). The key is a user key (`sk-ant-usr-` prefix); the client sends it unchanged in `x-api-key` (`AnthropicLanguageModel.scala:112`).

## 2026-11-19: full deploy

| Attempt | Plan (sha256, source) | Record | Result |
|---|---|---|---|
| 1 | `4abe63e3…c312` at `3b59a0c`: 2 import, 237 add, 0 destroy | `human-gate-deploy-full-3b59a0c.md` (`8758b71`) | Images built and pushed at `3b59a0c`; the apply stopped after about 7 minutes with `ExpiredToken`: the human's exported session (about 1 hour) expired while Terraform waited for the Neptune writer and the CloudFront VPC origin. Both finished in AWS but were tainted in state; the CloudFront distribution and the runtime dashboard were not created. The background value loader put the API token in place but not the two model keys; the human put those in place afterwards (`put-secret-value`, names only). The API task could not start (0 of 1). |
| 2 | `f4b331db…02c4` at `8758b71`: 9 add, 3 change, 7 destroy (2 tainted replacements + 5 task-definition replacements) | `human-gate-deploy-full-8758b71.md` (`d75140f`), `allow-destructive: yes` for exactly the 2 tainted resources | First run refused before any change: the persistent terminal still held the read-only role's exported keys, so Terraform would have run as `ScholarChainReadOnly` (guard P12-R3-09). Rerun with those variables unset and `AWS_PROFILE=scholarchain-tf`: images built and pushed at `8758b71` (services `sha256:7eedeb21…dc37`, batch `sha256:3ccad3d8…6119`; services jar sha256 `386beb64…a4f1`, the same as the `8e3e748` package), **apply complete**, deployed revision verified (`scholarchain-course-services:2`, image `8758b71`). Smoke test 2026-11-19T05:41Z through CloudFront: HTTP→HTTPS 301, `/healthz` UP, `/readyz` READY (token source, workers, storage clients, model clients, all breakers ok), `POST /v1/query` answered but **abstained**: "no active run pointer: no run has completed loading" (no data loaded). `deploy.sh` stopped at the smoke failure, so no `deployment.json` was written for this run (`target/deployments/course-20261119T052143Z/` has the plan and apply logs). |

Hand changes by the human during the full deploy (recorded in record 2): a self-renewing CLI profile `scholarchain-tf` (`credential_process`) in `~/.aws/config`; inline policy `ScholarChainPlanReadS3Vectors` (six s3vectors read-metadata actions) on `ScholarChainReadOnly`, because the AWS-managed `ReadOnlyAccess` lacks `s3vectors:ListTagsForResource`, which the refreshing plan needs.

Gate status: services healthy and ready, revision verified; the smoke query needs loaded data ("bounded fixtures or loaded sample data").

## 2026-11-19: bounded sample load for the smoke test

- Read-only subagent check (key claims spot-checked by the orchestrator): the active-run pointer (ArtifactRegistry `active`/`spark-run`) is set only by a loader run that reaches COMPLETED. The shortest supported path is one `loader` batch task over the committed Phase 7 sample Spark run `run-9e35908d2405e70f02d7e11b7fb56137` (`snapshot-2026-11-05`; real local pipeline output, `modules/storage/src/test/resources/fixtures/SOURCE.txt`) plus its enrichment input `run-b0a79192d40ed5333bdd078e11be8650`. The default smoke question ("distributed systems") would still abstain on this data; the smoke test uses the local smoke question (Randal E. Bryant, 1996-2009, no topic).
- Human: uploaded both folders with their own credentials (`aws s3 cp --recursive --exclude "*.crc"`, `UPLOAD-OK`) to `graph/spark/snapshot-2026-11-05/run-9e35908d2405e70f02d7e11b7fb56137/` (graph bucket) and `curated/hadoop/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/enrichment/` (curated bucket).
- Dry run (no AWS call): task definition `scholarchain-course-loader:2`, command-sha256 `73d67629…42d3` (`--max-seconds 1680` appended). Record `human-gate-batch-loader-a1.md` signed by the human.
- Phase 15 risk found on the way: the EMR chain cannot yet produce loader input (entity resolution needs `curated/hadoop/<S>/<R>/phase4-jsonl/`, which nothing stages; the workflow's Hadoop output goes to `bounded-run/course/out/attempt-N`, not `curated/hadoop/`; scripts/README.md:169), and Phase 15 runs must use a snapshot later than `snapshot-2026-11-05` (run order).

## 2026-11-19: loader attempts 1-5

| Attempt | Record (commit) | Result |
|---|---|---|
| 1 | `human-gate-batch-loader-a1.md` (`eae7b4c`) | 05:56-06:24Z TIMEOUT (exit 7): almost every Voyage call HTTP 429 (account without a payment method); 2 Neptune loads, 2048 items, 0 vectors. Human added a Voyage payment method. |
| 2 | `-a2.md` (`b28c683`) | 06:30Z REFUSED (exit 6), nothing written: `LOAD_IN_PROGRESS_ELSEWHERE`, attempt 1's run lease held until 06:36:57Z (the loader does not release its 900 s lease on exit). |
| 3 | `-a3.md` (`e5fbdf2`) | 06:34Z REFUSED, same lease (started too early). |
| 4 | `-a4.md` (`f7df80a`) | 06:38-06:50Z INCOMPLETE (exit 5): 21 entries done (11 already, 10 loaded), 1 FAILED (vectors), 57 not selected; 224 Voyage 200, 871 Voyage 429. Human checked the Voyage dashboard: limits raised. |
| 5 | `-a5.md` (`bcea448`) | 07:06-07:09Z INCOMPLETE (exit 5): Voyage 49 of 49 calls 200; 21 entries already loaded, the vector entry FAILED again, 0 vectors. Rejection report `reports/load-rejections/run-9e35…/S3_VECTORS/semantic-summaries.JSON_LINES.5137596cde7f1c31.jsonl` (reports bucket): every record `TEXT_STORE_FAILED`, "s3.PutObject: AccessDenied (HTTP 403)". |

Root cause (orchestrator, by code reading): the loader stores each summary's text at `semantic-context/<index>/<run>/<summary>.json` in the rag bucket before the vector put (`S3Layout.scala:30`, `VectorLoad.scala:595-612`), but the loader task role grants `s3:PutObject` only on `graph/neptune-load/*`, `curated/embeddings/*` and `reports/load-{rejections,reports}/*` (`infra/terraform/modules/runtime/main.tf` `s3_put.loader`); `rag/semantic-context/*` is in its get and list maps only. Offline tests use stubs and never evaluated IAM, so the gap shipped. Retrying cannot fix it: an infra-engineer Terraform change, review, plan and apply are needed before loader attempt 6.

## 2026-11-19: P14-WO-01 (loader write permission)

- Human decision (chat): "Yes, fix it". Work order `work-orders/P14-WO-01-infra-engineer.md`.
- infra-engineer DONE (`agent-reports/p14-wo-01-infra-engineer-report.md`): `s3_put.loader` gains `rag/semantic-context/*`; new offline test run `task_role_s3_writes` (fails before: "Failure! 23 passed, 1 failed"; passes after); audit of every task-role S3 write against the code found no other gap.
- code-reviewer: APPROVE WITH CONDITIONS (`reviews/p14-wo-01-code-reviewer.md`); C1 check.sh output before commit, C2 the real plan shows only the loader policy update besides the image change. Two optional LOW hardening follow-ups (reject `s3:Put*`/`s3:*` in the test; a rag-bucket conditional-write Deny).
- C1 met: `scripts/check.sh` at the uncommitted fix, 2026-11-19T07:22:57Z, ALL GATES PASSED (13 steps); sbt 4,514 module tests + meta-build 127, 0 failed, 0 `[error]`; terraform-test "PASS: 98 terraform test runs", `task_role_s3_writes ... pass`; script tests PASS. Evidence: `verification/p14-wo-01-check/`.

## 2026-11-19: P14-WO-01 applied, sample loaded, smoke query 502

- Plan `662acf5d…a23e` at `0f7a9e8` (0 destructive; loader policy update + 5 task-definition replacements; review condition C2 met). Record `human-gate-deploy-fix-0f7a9e8.md` (`30874a7`). `deploy.sh --execute`: images `services sha256:22d37695…d602`, `batch sha256:f668f80d…a227`; apply complete (5 added, 4 changed, 5 destroyed: task definitions only); revision `0f7a9e8` (`services:3`) verified; smoke: redirect 301, healthz UP, readyz READY; default query abstained (no active run yet).
- Loader attempt 6 (`human-gate-batch-loader-a6.md`, `fe0b6cd`, `scholarchain-course-loader:3`): **SUCCEEDED** 08:01:16-08:03:19Z (exit 0). Active run set.
- Smoke test with the sample question (`--question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic`), 2026-11-19T08:03:43Z: redirect, healthz, readyz pass; `POST /v1/query` **HTTP 502** `MODEL_FAILURE` "the language model gave no usable output (MODEL_INVALID_OUTPUT)". Services log: three `PLAN_QUERY` calls to `claude-haiku-5-5`, each HTTP 200, `stopReason end_turn`, 294-407 output tokens; every reply rejected by `QueryPlanner.decode` (structured-call MALFORMED, 3 attempts). The violation codes are not logged for a failed query. First real-model pass through the planner's decode; offline tests use the local model. Human decision (chat): fix it with the stack up. Work order P14-WO-02 (rag-engineer).

## 2026-11-19: P14-WO-02 to P14-WO-06 (planner and synthesis prompts, failure log)

- P14-WO-02 (rag-engineer, PARTIAL; `agent-reports/p14-wo-02-rag-engineer-report.md`): the work order's premise was wrong: the deployed client sends no JSON schema (`structuredOutputs = false`, `DeployedComposition.scala:199`, `ModelClients.scala:53`, `AnthropicLanguageModel.scala:89-94`), so the model sees only the system prompt. Planner prompt v1 never named `limit` nor stated the full 9-key format; planner prompt `rag-planner-prompt-v2` adds rule 9; `limit` accepted up to 100 (lowered later); new `ModelFailureLog` (`rag-model-failure-log-v1`, safe codes only). Root cause inferred (consistent with three refusals), not proven live.
- P14-WO-03 (service-engineer, DONE): `explain-response.json` pin for planner v2; the failure line is written on the service log sink for a failed query (sync, async, handed-off). Services test fails before, passes after.
- code-reviewer (`reviews/p14-wo-02-03-code-reviewer.md`): APPROVE WITH CONDITIONS; finding 1 MEDIUM: synthesis prompt v7 never states its output format (gap S1, wider than reported), likely the next live 502. Human decision (chat): "Yes, fix S1 first".
- P14-WO-04 (rag-engineer, PARTIAL in-path done; `agent-reports/p14-wo-04-rag-engineer-report.md`): synthesis prompt `rag-synthesis-prompt-v8` (v7 plus a rewritten rule 3 and rule 11 stating the whole `rag-synthesis-output-v1` format; v7 pinned as history); stricter `FormatStatements` check (fails on v7 and planner v1, passes on v8 and planner v2); synthesis fixtures; findings F1-F3 (decoder unchanged, recommendations accepted by review). About +1057 estimated tokens per synthesis attempt.
- P14-WO-05a (service-engineer) and P14-WO-05b (test-engineer) (`agent-reports/p14-wo-05-pin-updates-reports.md`): the synthesis v8 pins in `explain-response.json` and adversarial `P9Repair06Spec` R06-0 (plus an audit assertion).
- code-reviewer (`reviews/p14-wo-04-05-code-reviewer.md`): APPROVE WITH CONDITIONS. C1 full-tree check (met below); C2 docs (met by P14-WO-06, `agent-reports/p14-wo-06-documentation-engineer-report.md`: `docs/rest-api.md`, `docs/runtime-agents.md`); C3 record the failure-log line if the next live smoke fails.
- `scripts/check.sh` over the full working tree, 2026-11-19T10:40:48Z: ALL GATES PASSED (13 steps); sbt 4,546 module tests + meta-build 127, 0 failed, 0 `[error]`. Evidence: `verification/p14-wo-02-05-check/` (also `verification/p14-wo-02-03/` raw fail-before logs).

## 2026-11-19: prompts deployed; live smoke reaches the 202 hand-off

- Plan `cd5c23df…b5ff` at `54260c8` (image tag only: 5 task-definition replacements, 0 destructive, 0 IAM; a first attempt at 12:34Z stopped on a local DNS failure for `budgets.amazonaws.com`). Record `human-gate-deploy-prompts-54260c8.md` (`91d1bc0`). `deploy.sh --push-image --skip-smoke --execute` (the built-in smoke uses the default question, which this sample cannot answer): images services `sha256:d09960db…8d16`, batch `sha256:8ac36d46…d817`; apply complete (5 added, 3 changed, 5 destroyed); revision `54260c8` (`services:4`) verified; `target/deployments/course-20261119T123806Z/deployment.json`.
- Smoke 1 (12:42:05Z, sample question): redirect, healthz, readyz pass; query HTTP 504 `DOWNSTREAM_TIMEOUT` (retryable). Services log: one `PLAN_QUERY` OK in 1.9 s (planner v2 accepted first time; v1 had failed 3 of 3), then a request of about 10.3 s with no vector or model call after the plan: a graph or key-value store answered too late, most likely a cold Neptune right after the writer replacement (not proven; to watch).
- Smoke 2 (12:43:07Z): `PLAN_QUERY` OK 0.9 s, `EMBED_QUERY` OK 0.4 s, vector search OK 0.5 s, `SYNTHESIZE_ANSWER` OK 12.0 s (synthesis v8 accepted first time; no `rag-model-failure-log-v1` line); the 15 s synchronous deadline handed the query off with HTTP 202 `{"queryId","mode":"asynchronous","jobId","status":"RUNNING","statusUrl":"/v1/jobs/…"}`, the documented contract. The smoke script failed because it expects `"mode": "async"` (`scripts/smoke-test.sh:25, 345`) while the code (`QueryCommand.scala:10`) and `docs/rest-api.md:596` say `"asynchronous"`. Work order P14-WO-07 (infra-engineer). Review condition C3 (record a failure-log line) did not trigger: no model failure.

## 2026-11-19: smoke test PASSED

- P14-WO-07 (infra-engineer) fixed the smoke script's hand-off check (`"asynchronous"`); code-reviewer APPROVE WITH CONDITIONS (`reviews/p14-wo-07-code-reviewer.md`; raw logs `verification/p14-wo-07/`); committed `b0a51ff`. No stack change.
- `scripts/smoke-test.sh --env course --question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic`, 2026-11-19T13:01:55Z, deployed revision `54260c8`: HTTP→HTTPS 301; healthz UP; readyz READY (all checks ok); `POST /v1/query` 202 hand-off (mode asynchronous), job `job-1795093317166cc99068c8d070629` SUCCEEDED on poll 2; answer `qry-1795093317166cc99068c8d070629` with 3 claims, each with evidence IDs (1, 2, 2), summary beginning "Randal E. Bryant is researcher orcid:0000-0001-5024-6613 (resolution LINKED). In 1996-2009, Randal E. Bryant coauthored 1 publications with Sanjit A. Seshia (2003-2003) …"; `GET /v1/evidence/ev-identity-resolution-21b51d64…` fetched; Idempotency-Key replay returned the same query with `Idempotency-Replayed: true`; no token 401 UNAUTHENTICATED; "smoke test passed". Responses: `target/smoke/course-20261119T130155Z/`.
- Gate status (README Phase 14 Gate): services healthy and ready (met); deployed image digests match the commit (met: `deploy.sh` revision check, `deployment.json` of 12:38Z); smoke query returns an evidence-backed response using loaded sample data (met); no critical alarm active (met, below); deployment report archived (to do: deploy-engineer, evidence archive).
- Alarm check (human, read-only `aws cloudwatch describe-alarms --alarm-name-prefix scholarchain-course`, 2026-11-19 after the smoke): 11 of 12 alarms OK (api-5xx, api-latency-p95, api-unhealthy-targets, ecs-cpu, ecs-memory, embedding-backlog, embedding-dlq-not-empty, embedding-start, neptune-cpu, pipeline-failed, pipeline-timed-out). `scholarchain-course-embedding-queue-empty` is in ALARM ("no datapoints … treated as [Breaching]"): this is the designed scale-in control alarm, not a fault: it holds the embedding worker at 0 tasks while the queue is empty (`infra/terraform/README.md:150`, "Empty: … -> ExactCapacity 0 (missing data counts as empty)"; `modules/embedding-worker/main.tf:608-613`, `treat_missing_data = "breaching"`). No critical alarm is active.

## Open

- Follow-up (infra-engineer): codify the `ScholarChainReadOnly` s3vectors read policy in `modules/foundation`; document the `credential_process` profile for long applies and the persistent-terminal pitfall (exported keys override `AWS_PROFILE`).

- Full deploy, value order (read-only subagent check, citations spot-checked by the orchestrator): the services read the Anthropic and Voyage keys once at startup and exit with code 2 when either is missing (`DeployedComposition.scala:199-206`, `Main.scala:176-179`); a missing API token keeps the process up but `/readyz` and every `/v1` route return 503 until about 15 s after the value appears (`Auth.scala`). The entries `scholarchain-course/{api-token,anthropic,voyage}` are created only by the full apply (`modules/identity/main.tf:57-62`; the bootstrap targets ECR only), so README "Deploy order" step 2 (values before the full plan) cannot be done as written. The ECS container has no health check, the ALB checks `/healthz`, the circuit breaker (rollback on) is enabled, and `deploy.sh` waits about 600 s for services-stable. Plan: the entries have no dependencies and are created at the start of the apply, while the API task definition depends on the Neptune cluster endpoint (`envs/course/main.tf:155`), so the service is created minutes later; the human puts the three values in place from local files during the apply, from a second terminal, as soon as the entries exist.
- Docs follow-up (infra-engineer / documentation-engineer): `infra/terraform/README.md` "Running a plan" note on the SCP and "Required human actions" item 1 should record the region-SCP cause and the edit; "Deploy order" step 2 places the values before the full plan, but the entries do not exist until the full apply.

## 2026-11-19: teardown preparation (after the gate)

- First read-only list-mode preview (13:36Z) failed: `terraform plan -destroy` hit `prevent_destroy` on the read-only role attachment, because the state copy still held both role addresses. Cause (proven offline on Terraform 1.16.5 by infra-engineer): `terraform state list | grep -q` under `pipefail` died of SIGPIPE (141), so the `state rm` was skipped; the execute path had the same bug. Real state untouched.
- P14-WO-09 (infra-engineer): state list to a file, verified `state rm`, fatal list failures. code-reviewer APPROVE WITH CONDITIONS (`reviews/p14-wo-09-code-reviewer.md`).
- P14-WO-09a (infra-engineer): rerun test, "Teardown recovery" in `infra/terraform/README.md`, distinct failure messages, `refuse_protected` on both plans, fail-closed test checks, after-list failure tests, deletion of every preview state copy and backup. The real-Terraform scratch replay was dropped (the classifier refused it; the human's list mode runs the same sequence). Tests: `test-cleanup.sh` PASS 58 checks, `run-all.sh` 17 files 0 failed, shellcheck clean (`verification/p14-wo-09a/`, hashes in `orchestrator-hashes.txt`). code-reviewer re-review APPROVE WITH CONDITIONS (`reviews/p14-wo-09a-code-reviewer.md`): C1 list-mode evidence (exit status, DESTROY count, `ls -la` of the run directory and of `infra/terraform/envs/course`), C2 delete the stale `target/cleanup/course-20261119T133622Z/preview.tfstate`, C3 the human reads "Teardown recovery". Carried: README sentence on `terraform import` (infra-engineer, finding 1), README case list and backup names (findings 2, 3); guard/deny gap for `terraform -chdir=<dir> state rm|import` (factory-engineer, older than this change).
