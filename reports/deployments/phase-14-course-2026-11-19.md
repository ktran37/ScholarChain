# Phase 14 deployment report: course environment, 2026-11-19

Owner: `deploy-engineer` (work order P14-WO-08). Written at 2026-11-19T13:07Z (UTC) from evidence already recorded locally. No AWS call and no `--execute` run was made to write this report. Every fact below names its source. `run-status.md` means `docs/agent-runs/phase-14/run-status.md`, and line numbers refer to that file as of this report. Raw logs are under the gitignored `target/` directory. The redacted archive made by `scripts/archive-evidence.sh` at 2026-11-19T13:04:05Z is `docs/agent-runs/phase-14/verification/evidence-20261119T130329Z/` (`INDEX.md`, `SHA256SUMS`).

Correction (work order P14-WO-08a, 2026-11-19): the image-digest statements in section 1, risk 6 and gate item 2, and the HEAD statement in section 1, were corrected after findings 2 (MEDIUM) and 5 (LOW) of the final gate review `docs/agent-runs/phase-14/reviews/p14-final-gate-code-reviewer.md`. No AWS call and no script was run for the correction.

Masking: the project account is written as `********8009` everywhere, including inside ARNs and the ECR registry host. No account ID, access key, token, key value, e-mail address or IP address appears in this report. The three Secrets Manager entries are named here, but their values and ARN suffixes are not.

## 1. Release of record

| Item | Value | Source |
|---|---|---|
| Environment | `course` | `target/deployments/course-20261119T123806Z/deployment.json` |
| Region | `us-east-1` | same; plan record `target/plans/course/course-54260c808ba8-infra-20261119T123549Z.plan-record.json` |
| Account | `********8009` (masked) | plan record `targetAccount`; approval record "My checks" |
| Deployed commit | `54260c808ba8e92f72faa8afb2a58d7f8dcb4b7e` (`54260c8`) | `deployment.json` `gitSha`; package manifest `commitSha`; apply output `image_tag` |
| HEAD when the package was built | `91d1bc0d447ff98e9807307fe7a88d4dc750c762` (the approval-record commit). `git diff --name-only 54260c8 91d1bc0` lists two files, both under `docs/agent-runs/`: the record `docs/agent-runs/phase-14/human-gate-deploy-prompts-54260c8.md` and the draft `docs/agent-runs/phase-14/drafts/deploy-prompts-p14-wo-02-06-approval-proposal.md` (`git diff --stat`: 2 files changed, 64 insertions). `deploy.sh`'s rule that HEAD may differ from the deployed commit only under `docs/agent-runs/` (`scripts/deploy.sh:17-18`) holds | `deployment.json` `headSha`; `target/package/54260c808ba8e92f72faa8afb2a58d7f8dcb4b7e/manifest.json` (`dirty: false`); `git diff --stat 54260c8 91d1bc0` |
| Services image | `scholarchain-course/services:54260c808ba8e92f72faa8afb2a58d7f8dcb4b7e`, `sha256:d09960dbd5dc11a5c01d35da6da2d062df75991de8c17ef377fa112c50f28d16` (linux/arm64) | `deployment.json` `imageDigest`; manifest `image` |
| Batch image | `scholarchain-course/batch:54260c808ba8e92f72faa8afb2a58d7f8dcb4b7e`, `sha256:8ac36d46669d232d0e4b72778afd8923cb019685043784819dc76ad980e7d817` (linux/arm64) | `deployment.json` `batchImageDigest`; manifest `batchImage` |
| Services jar | `scholarchain-services-assembly-0.1.0-SNAPSHOT.jar`, sha256 `79dfc2646e29a0a518c7da1f2606bed214cef2a099cfa18ea1ead610a04a994d` (the same jar is in both images) | manifest; `target/package/54260c8…/SHA256SUMS` |
| Other jars in the package | hadoop `8fe87a6c…b068`, spark `c18c66d4…a521` | `SHA256SUMS` |
| Build tools | sbt 1.12.15, OpenJDK 17.0.20.1, Docker 29.1.3; built 2026-11-19T12:38:19Z | manifest |
| Plan | `target/plans/course/course-54260c808ba8-infra-20261119T123549Z.tfplan`, sha256 `cd5c23df14492eae8d34acb2c9bed016a893819e778a47438bff4b52a9dab5ff` | plan record; `deployment.json` `planSha256`; archive `plans/plan-checksums.txt` line 9 |
| Approval record | `docs/agent-runs/phase-14/human-gate-deploy-prompts-54260c8.md` (commit `91d1bc0`) | `deployment.json` `approvalRecord`; `run-status.md:103` |
| Apply finished | 2026-11-19T12:41:53Z, "Apply complete! Resources: 5 added, 3 changed, 5 destroyed." | `deployment.json` `finishedAt`; `target/deployments/course-20261119T123806Z/apply.log:28` |

Image digest note: the registry-side digest of each image IS recorded locally. After the push and before the apply, `scripts/deploy.sh:376-383` reads `imageDigest` and `batchImageDigest` from ECR (`aws ecr describe-images … --query 'imageDetails[0].imageDigest'` for the tag `54260c8…`), and `scripts/deploy.sh:420-427` writes both to `target/deployments/course-20261119T123806Z/deployment.json`. The recorded registry digests equal the image IDs of the clean `54260c8` package: `imageDigest` = `localImageId` = manifest `image.localImageId` (`sha256:d09960db…8d16`), and `batchImageDigest` = `batchLocalImageId` = manifest `batchImage.localImageId` (`sha256:8ac36d46…7d817`); the manifest records `dirty: false`. ECR tags are immutable (`infra/terraform/modules/runtime/main.tf:94`, `image_tag_mutability = "IMMUTABLE"`). `deploy.sh` then checked the deployed revision (`scripts/deploy.sh:396-411`: service task definition, image tag `:54260c8…`, every running task on that task definition; `run-status.md:103`, "revision `54260c8` (`services:4`) verified"). What is not recorded locally is the digest that each running task actually resolved (risk 6). I did not query ECR or ECS, because this work order forbids AWS calls.

## 2. Applies in order

Every plan was made by `scripts/plan.sh` as the read-only role `ScholarChainReadOnly` from a clean tree (`tree: clean` in each plan record). Every sha256 below matches the archived checksum list `verification/evidence-20261119T130329Z/plans/plan-checksums.txt`, which `scripts/archive-evidence.sh` wrote. Every apply was run by the human with `scripts/deploy.sh --execute` under the named record.

| # | Kind | Commit | Plan sha256 | Plan counts (record) | Approval record | Deployment dir | Outcome |
|---|---|---|---|---|---|---|---|
| B1 | bootstrap | `a65e9df` | `aa35f7b8cbe61185bc57b6b2205785745be170828bc82f05df433cced4f6bcb7` | create 4 | `human-gate-deploy-bootstrap-a65e9df.md` (`02871ee`) | `course-20261119T035812Z` | FAILED, nothing created. Both `ecr:CreateRepository` calls were denied by "an explicit deny in a service control policy" `p-ig7uevns` (`apply.log:17,24`). The state was rewritten with 0 resources, so the plan became stale (`run-status.md:29`). |
| B2 | bootstrap | `02871ee` | `6002ed79b54cc240a6e56f510d5d9b448c351835be2a61a96169ee3b5a406dbb` | create 4 | `human-gate-deploy-bootstrap-02871ee.md` (`50822d1`) | `course-20261119T041411Z` | FAILED, nothing created. Denied again, now by SCP `p-3wxhh0vz` (`apply.log:17,24`); the plan became stale (`run-status.md:30`). |
| B3 | bootstrap | `50822d1` | `721fcd99c6972b552a71d695359919e26129e5d02d66a3b18ae844517ab8abba` | create 4 | `human-gate-deploy-bootstrap-50822d1.md` (`2b3ebe3`) | `course-20261119T042951Z` | SUCCEEDED 2026-11-19T04:29:57Z: "Apply complete! Resources: 4 added" (2 ECR repositories and 2 lifecycle policies; `apply.log:23`; `deployment.json` planKind bootstrap). |
| F1 | full | `3b59a0c` | `4abe63e3b3dc5bfd8644f07bcf5c70ef31d0fa53ff394ae40d7f3587b238c312` | create 237, import 2 | `human-gate-deploy-full-3b59a0c.md` (`8758b71`) | `course-20261119T044845Z` | FAILED partway, after about 7 minutes. `ExpiredToken` occurred while Terraform waited for the Neptune writer `scholarchain-course-graph-1` and the CloudFront VPC origin (`apply.log`, last lines). Both resources finished in AWS but were tainted in state. The CloudFront distribution and the runtime dashboard were not created. The API task could not start (0 of 1) until the two model keys were in place (`run-status.md:52`; `human-gate-deploy-full-8758b71.md`, "What happened"). |
| F2 | full | `8758b71` | `f4b331db7fc543a536e2aa8560b782ff04f05e1a973bf1b74805917a45d502c4` | create 2, update 3, replace 7; destructive 2 | `human-gate-deploy-full-8758b71.md` (`d75140f`), `allow-destructive: yes` for exactly the 2 tainted resources | `course-20261119T052143Z` | SUCCEEDED: "Apply complete! Resources: 9 added, 3 changed, 7 destroyed." (`apply.log:262`); `services:2`, image `8758b71`. The first run was refused before any change because exported read-only keys would have run Terraform as `ScholarChainReadOnly` (guard P12-R3-09; `run-status.md:53`). The built-in smoke ran at 05:41Z and the query abstained (no data loaded), so `deploy.sh` wrote no `deployment.json` (`run-status.md:53`). |
| X1 | full | `0f7a9e8` | `662acf5d8a522ba3c66ce61f32f210903ba99eab9b8ae6f2b6ff49ae5907a23e` | update 4, replace 5; destructive 0 | `human-gate-deploy-fix-0f7a9e8.md` (`30874a7`) | `course-20261119T075654Z` | SUCCEEDED: "Apply complete! Resources: 5 added, 4 changed, 5 destroyed." (`apply.log:30`); `services:3`, image `0f7a9e8`. This applied the P14-WO-01 loader `rag/semantic-context/*` write grant (the only IAM change). The built-in smoke query abstained because no run was active yet (`run-status.md:87`). No `deployment.json` exists in this directory. |
| P1 | full | `54260c8` | `cd5c23df14492eae8d34acb2c9bed016a893819e778a47438bff4b52a9dab5ff` | update 3, replace 5; destructive 0; IAM 0 | `human-gate-deploy-prompts-54260c8.md` (`91d1bc0`) | `course-20261119T123806Z` | SUCCEEDED: "Apply complete! Resources: 5 added, 3 changed, 5 destroyed." (`apply.log:28`). Only the image tag changed: 5 task-definition replacements plus in-place updates of the API service, the embedding-worker service and the batch-task state machine (`apply.log:1-26`). `services:4` verified; `deployment.json` written. **This is the deployed revision of record.** |

Plans that were made but never applied (no approval record cites them):

- `course-8758b710e2a1-infra-20261119T051406Z` (sha256 `b8c75ab3…d7d6`) failed during refresh with "s3vectors:ListTagsForResource … because no identity-based policy allows" (`target/plans/course/…051406Z.plan.log`, tail). The human then added the inline read policy (section 8).
- `course-54260c808ba8-infra-20261119T123436Z` (sha256 `65c6ea22…0836`) stopped on "lookup budgets.amazonaws.com: no such host", a local DNS failure (`…123436Z.plan.log`, tail; `run-status.md:103`).

Deployment directories that have `plan.txt` but no `apply.log` (`course-20261119T035732Z`, `040505Z`, `042938Z`, `044800Z`, `051940Z`, `052104Z`, `075639Z`, `123745Z`) show the plan without an apply. They are consistent with `deploy.sh` runs without `--execute` and with the refused F2 first run (`run-status.md:53`). The local files do not show which directory is which.

Deviation note for P1: `run-status.md:103` records the command as `deploy.sh --push-image --skip-smoke --execute`, but the record's "Apply path" check says `scripts/deploy.sh --push-image --execute`. The same record's next check says the human runs the smoke test with the sample question after the apply, and that smoke test passed (section 5). The human should confirm whether the record covers `--skip-smoke`.

## 3. Terraform outputs relevant to operation (after P1)

Source: `target/deployments/course-20261119T123806Z/apply.log:30-166`.

| Output | Value |
|---|---|
| `cloudfront_url` | `https://dyixl71492p4.cloudfront.net` |
| `alb_dns_name` (internal; `alb_internal = true`) | `internal-scholarchain-course-alb-1950230554.us-east-1.elb.amazonaws.com` |
| `ecs_cluster_name` / `ecs_service_name` | `scholarchain-course` / `services` |
| `embedding_worker_service_name` | `embedding-worker` |
| `services_task_definition_arn` | `arn:aws:ecs:us-east-1:********8009:task-definition/scholarchain-course-services:4` |
| `batch_task_definition_arns` | `scholarchain-course-embedding:4`, `scholarchain-course-entity-resolution:4`, `scholarchain-course-loader:4` |
| Embedding-worker task definition | replaced from `scholarchain-course-embedding-worker:3` (`plan.txt:285,309`). The new revision is not a Terraform output and is not recorded locally. |
| `image_tag` | `54260c808ba8e92f72faa8afb2a58d7f8dcb4b7e` |
| `batch_task_state_machine_arn` | `arn:aws:states:us-east-1:********8009:stateMachine:scholarchain-course-batch-task` |
| `pipeline_state_machine_arn` | `arn:aws:states:us-east-1:********8009:stateMachine:scholarchain-course-bounded-pipeline` |
| `neptune_cluster_identifier` | `scholarchain-course-graph` |
| `neptune_endpoint` / `neptune_reader_endpoint` (port 8182) | `scholarchain-course-graph.cluster-cgpsgy0ew6hs.us-east-1.neptune.amazonaws.com` / `scholarchain-course-graph.cluster-ro-cgpsgy0ew6hs.us-east-1.neptune.amazonaws.com` |
| `ecr_repository_urls` | `********8009.dkr.ecr.us-east-1.amazonaws.com/scholarchain-course/{services,batch}` |
| `bucket_names` | `scholarchain-course-dd22322b-{artifact,curated,graph,logs,rag,raw,reports}`; vectors `scholarchain-course-dd22322b-vectors` |
| `vector_index_names` | `collaboration-community-v1`, `collaboration-path-v1`, `paper-abstract-v1`, `researcher-profile-v1`, `topic-institution-summary-v1` |
| DynamoDB | 18 tables `scholarchain-course-*` (`dynamodb_table_names`) |
| Secrets Manager entries (names only) | `scholarchain-course/api-token`, `scholarchain-course/anthropic`, `scholarchain-course/voyage` |
| `embedding_queue_url` / DLQ | queues `scholarchain-course-embedding-jobs` / `scholarchain-course-embedding-jobs-dlq` |
| `dashboard_names` | `scholarchain-course-runtime`, `scholarchain-course-data`, `scholarchain-course-pipeline` |
| `budget_names` | `scholarchain-course-cost-before-credits`, `scholarchain-course-charges-after-credits` (alerts at $10/$15/$20, `human-gate-deploy-full-3b59a0c.md` "Budgets") |
| `alerts_topic_arn` | `arn:aws:sns:us-east-1:********8009:scholarchain-course-alerts` |
| `batch_task_bounds` | max task 7200 s, execution timeout 7800 s, poll 30 s |
| `emr_bounds` | `emr-7.12.0`, `m6g.xlarge`, 1 core node, max 2 nodes, 0 spot task nodes, execution timeout 3600 s (EMR roles only; no cluster) |

## 4. Health and readiness

Source: `target/smoke/course-20261119T130155Z/`, the passing smoke run at 2026-11-19T13:01:55Z against `54260c8`.

- HTTP to HTTPS redirect: 301 (`run-status.md:110`; this smoke directory contains no redirect file).
- `GET /healthz`: HTTP/2 200, `{"status":"UP"}` (`healthz.headers`, `healthz.body`).
- `GET /readyz`: HTTP/2 200, `{"status":"READY"}`. Every check was `ok: true`: `token-source`, `workers`, `storage-clients`, `model-clients`, `breaker-graph`, `breaker-key-value` (required), and `breaker-semantic`, `breaker-model` (not required) (`readyz.body`).
- Service stabilisation: `deploy.sh` waited for services-stable and checked the revision (`run-status.md:103`; it waits about 600 s, `run-status.md:118`). The ECS deployment circuit breaker (rollback on) is enabled (`run-status.md:118`).

## 5. Smoke results

Command (run by the human; recorded in `run-status.md:110`): `scripts/smoke-test.sh --env course --question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic`. It ran at 2026-11-19T13:01:55Z with smoke-script commit `b0a51ff` (P14-WO-07) against deployed revision `54260c8`. Result: "smoke test passed".

| Step | HTTP | Result | Source |
|---|---|---|---|
| `POST /v1/query` | 202 (`location: /v1/jobs/job-1795093317166cc99068c8d070629`) | `queryId qry-1795093317166cc99068c8d070629`, `mode "asynchronous"`, `status RUNNING` | `query.headers`, `query.body` |
| `GET /v1/jobs/{jobId}` | 200 | `job-1795093317166cc99068c8d070629` `SUCCEEDED`, stage `RESULT_STORE`, created 13:01:57.166Z, finished 13:02:13.797Z; SUCCEEDED on poll 2 (`run-status.md:110`) | `job.body` |
| `GET` result | 200 | 3 claims, all `VERIFIED`; evidence IDs per claim: 1, 2, 2 | `result.body` |
| `GET /v1/evidence/{id}` | 200 | `ev-identity-resolution-21b51d6454d2f79520434307e3af9d33`, type `IDENTITY_RESOLUTION`, snapshot `snapshot-2026-11-05`, graph run `run-9e35908d2405e70f02d7e11b7fb56137`, rule `rag-evidence-builder/2+rag-evidence-fact-v4`, text hash `sha256:83995448…eaaa` | `evidence.body` |
| Idempotency-Key replay | 200, `idempotency-replayed: true` | same `queryId`, same claims and evidence IDs (compared with `jq`) | `replay.headers`, `replay.body` |
| No token | 401 | `UNAUTHENTICATED`, `retryable: false` | `unauth.headers`, `unauth.body` |

Claims (from `result.body`):

| Claim | Text (abridged) | Evidence IDs |
|---|---|---|
| `claim-1` | Randal E. Bryant is researcher `orcid:0000-0001-5024-6613` (resolution LINKED). | `ev-identity-resolution-21b51d64…9d33` |
| `claim-2` | In 1996-2009, coauthored 1 publication with Sanjit A. Seshia (2003-2003). | `ev-identity-resolution-21b51d64…9d33`, `ev-coauthor-edge-d6d61083…577a` |
| `claim-3` | In 1996-2009, coauthored 1 publication with Shuvendu K. Lahiri (2003-2003). | `ev-identity-resolution-21b51d64…9d33`, `ev-coauthor-edge-6a68767b…5998` |

Answer provenance: `answer-response-v1`, source `derived`, version `snapshot-2026-11-05`, rule `rag-workflow/11`, workflow run `run-93d7b531520da322cf8aa62c6574e549` (`result.body`). The answer comes from **loaded sample data** (section 6). It is not a Phase 15 EMR result on real DBLP (`human-gate-batch-loader-a6.md`, "What is loaded").

Earlier smoke runs, kept for the record:

| Run | Revision | Outcome | Source |
|---|---|---|---|
| `course-20261119T054134Z` | `8758b71` | Health and readiness pass; query ABSTAINED: "no active run pointer: no run has completed loading" | `query.body`; `run-status.md:53` |
| `course-20261119T075958Z` | `0f7a9e8` | Default question abstained (no active run yet) | `run-status.md:87` |
| `course-20261119T080343Z` | `0f7a9e8` | HTTP 502 `MODEL_FAILURE` "the language model gave no usable output (MODEL_INVALID_OUTPUT)". The planner v1 decode rejected all 3 replies; fixed forward by P14-WO-02..06 | `query.body`; `run-status.md:89` |
| `course-20261119T124205Z` | `54260c8` | HTTP 504 `DOWNSTREAM_TIMEOUT` (retryable), "a downstream store did not answer in time" | `query.body`; `run-status.md:104` |
| `course-20261119T124307Z` | `54260c8` | Correct 202 hand-off, but the old script expected `"async"`; script fixed by P14-WO-07 | `run-status.md:105`; `reviews/p14-wo-07-code-reviewer.md` |

## 6. Loader runs (bounded sample data)

The data loaded was Spark run `run-9e35908d2405e70f02d7e11b7fb56137` (`snapshot-2026-11-05`, rule `spark-analytics/1`, graph policy `coauthor-v1`) plus its Hadoop enrichment input `run-b0a79192d40ed5333bdd078e11be8650`. This is the committed Phase 7 local pipeline output (`modules/storage/src/test/resources/fixtures/SOURCE.txt`), which the human uploaded with their own credentials (`run-status.md:61-62`; `human-gate-batch-loader-a6.md`, "What is loaded"). Every attempt ran the command `loader --snapshot snapshot-2026-11-05 --run-id run-9e35908d2405e70f02d7e11b7fb56137 --max-seconds 1680`, command-sha256 `73d67629e3f0d2a3c82930308966a3ebea9ef6750299ffaf290ae1b9f37142d3`, through `scripts/run-batch-task.sh` (`target/batch-tasks/*/batch-task.json`).

| Attempt | Task definition | Record | Batch-task dir | Status (batch-task.json) | Outcome and cause (`run-status.md:70-76, 88`) |
|---|---|---|---|---|---|
| 1 | `loader:2` | `human-gate-batch-loader-a1.md` (`eae7b4c`) | `course-loader-20261119T055623Z` | FAILED, "exit code 7", finished 06:25:42Z | TIMEOUT. Voyage returned HTTP 429 on almost every call (no payment method). 2 Neptune loads, 2048 items, 0 vectors. |
| 2 | `loader:2` | `-a2.md` (`b28c683`) | `course-loader-20261119T062956Z` | FAILED, "exit code 6", 06:31:31Z | REFUSED, nothing written: `LOAD_IN_PROGRESS_ELSEWHERE`. Attempt 1's 900 s lease was held until 06:36:57Z. |
| 3 | `loader:2` | `-a3.md` (`e5fbdf2`) | `course-loader-20261119T063422Z` | FAILED, "exit code 6", 06:35:58Z | REFUSED, same lease (started too early). |
| 4 | `loader:2` | `-a4.md` (`f7df80a`) | `course-loader-20261119T063813Z` | FAILED, "exit code 5", 06:50:34Z | INCOMPLETE: 21 entries done, 1 FAILED (vectors), 57 not selected. Voyage 224 HTTP 200 and 871 HTTP 429. |
| (none) | `loader:2` | none | `course-loader-20261119T065043Z` | `input.json` only, no `batch-task.json` | No execution record. Consistent with a dry run before attempt 5 (inference). |
| 5 | `loader:2` | `-a5.md` (`bcea448`) | `course-loader-20261119T070633Z` | FAILED, "exit code 5", 07:09:09Z | INCOMPLETE: Voyage 49 of 49 HTTP 200, but every summary was rejected with `TEXT_STORE_FAILED` "s3.PutObject: AccessDenied (HTTP 403)". The loader role could not write `rag/semantic-context/*`. Fixed by P14-WO-01, applied as X1. |
| 6 | `loader:3` | `-a6.md` (`fe0b6cd`) | `course-loader-20261119T080114Z` | **SUCCEEDED**, exit code 0, finished 08:03:20Z | Loaded; active-run pointer set (`run-status.md:88`). Execution `loader-a6-729332e4…fe77`. |

Note: attempt 6 ran on `loader:3` (image `0f7a9e8`). The P1 apply later moved the loader family to `loader:4` (image `54260c8`). The loaded data and the active-run pointer carried over; the passing smoke at 13:01:55Z read them. The local records do not show the attempt-6 counters (items, vectors). Only `SUCCEEDED`/exit 0 is recorded.

## 7. Alarms

Source: `run-status.md:112`. The human ran a read-only `aws cloudwatch describe-alarms --alarm-name-prefix scholarchain-course` after the smoke on 2026-11-19. I made no AWS call.

- OK (11 of 12): `api-5xx`, `api-latency-p95`, `api-unhealthy-targets`, `ecs-cpu`, `ecs-memory`, `embedding-backlog`, `embedding-dlq-not-empty`, `embedding-start`, `neptune-cpu`, `pipeline-failed`, `pipeline-timed-out`.
- ALARM (1, by design): `scholarchain-course-embedding-queue-empty` reported "no datapoints … treated as [Breaching]". This alarm is the designed scale-in control, not a fault. It holds the embedding worker at 0 tasks while the queue is empty. Citations: `infra/terraform/README.md:150` ("Empty: visible + in flight = 0 for `embedding_scale_in_minutes` (5) -> ExactCapacity 0 (missing data counts as empty)") and `infra/terraform/modules/embedding-worker/main.tf:607-614` (`alarm_name = "${var.name_prefix}-embedding-queue-empty"`, `treat_missing_data = "breaching"`, `alarm_actions = [aws_appautoscaling_policy.scale_in.arn]`). I re-read both locations for this report.
- No critical alarm is active.

## 8. Rollback actions

**None was performed.** No phase approval record contains rollback approval, and `scripts/rollback.sh` was never run (no rollback evidence under `target/`, and none recorded in `run-status.md`). The local evidence records no ECS circuit-breaker rollback. No rollback was needed for these reasons:

- B1 and B2 created nothing (SCP deny before any resource), so there was nothing to roll back to or from (`run-status.md:29-30`).
- F1 stopped partway, before any service was serving. The human repaired it forward with F2 under a new plan and record that allowed exactly the 2 tainted replacements (`human-gate-deploy-full-8758b71.md`).
- The failed smokes at 05:41Z, 07:59Z, 08:03Z, 12:42Z and 12:43Z were not regressions from an earlier passing release. No revision had yet passed the evidence-backed smoke, so a rollback would only have returned to a revision with the same or an earlier defect. Each cause was fixed forward by human decision (chat): loading data, P14-WO-01, P14-WO-02..06 and P14-WO-07 (`run-status.md:80, 89, 95, 105`).
- The final revision `54260c8` passed the smoke test, so no rollback trigger exists.

## 9. Hand changes by the human during the phase (as recorded)

| Change | Where recorded |
|---|---|
| Account moved to the Paid Plan (payment method added) | `run-status.md:22` |
| Gitignored `infra/terraform/envs/course/course.local.tfvars` with `budget_alert_emails` (value not reproduced) | `run-status.md:23` |
| Project spend limit set, then removed. Organization advanced features activated (irreversible; removes every spend limit; the human becomes organization administrator) | `run-status.md:35`; `human-gate-deploy-bootstrap-02871ee.md`; `human-gate-deploy-bootstrap-50822d1.md` |
| Region SCP edit (security change, AWS Organizations console, management account): removed only statement `UsEast1Partitional` from `p-3wxhh0vz` (`AdvancedModeRegionRestrictionSecurityControlPolicy`, attached to Root). `UsWest2Partitional` and `RegionFloor` unchanged. The cause was that the project's home Region is us-east-2 while Terraform deploys to us-east-1 | `run-status.md:36-37`; `human-gate-deploy-bootstrap-50822d1.md` |
| Three runtime values prepared as local files outside the repository (mode 600). An exposed Anthropic key was rotated. Model keys put in place with `put-secret-value` after F1 (names only) | `run-status.md:44-46, 52`; `human-gate-deploy-full-8758b71.md` |
| Self-renewing CLI profile `scholarchain-tf` (`credential_process`) in the human's `~/.aws/config` | `run-status.md:55`; `human-gate-deploy-full-8758b71.md` |
| Inline policy `ScholarChainPlanReadS3Vectors` (six `s3vectors` read-metadata actions on `*`) on `ScholarChainReadOnly`, because AWS-managed `ReadOnlyAccess` lacks `s3vectors:ListTagsForResource`. Not managed by Terraform | `run-status.md:55`; `human-gate-deploy-full-8758b71.md` |
| Voyage payment method added, and rate limits raised (paid tier) | `run-status.md:70, 73`; `human-gate-batch-loader-a6.md` |
| Sample run folders uploaded to the graph and curated buckets with the human's own credentials | `run-status.md:62` |

## 10. Open follow-ups

From `run-status.md` "Open" (lines 114-119) and the phase reviews. The deploy-engineer owns none of them; owners are as recorded.

1. infra-engineer: codify the `ScholarChainReadOnly` s3vectors read policy in `modules/foundation`. Document the `credential_process` profile for long applies and the persistent-terminal pitfall (exported keys override `AWS_PROFILE`) (`run-status.md:116`).
2. infra-engineer / documentation-engineer: in `infra/terraform/README.md`, record the region-SCP cause and the edit ("Running a plan" note; "Required human actions" item 1). Correct "Deploy order" step 2, because the secret entries exist only after the full apply (`run-status.md:118-119`).
3. Phase 15 risk: the EMR chain cannot yet produce loader input. Nothing stages `curated/hadoop/<S>/<R>/phase4-jsonl/`, and the Hadoop output goes to `bounded-run/course/out/attempt-N`. Phase 15 runs must use a snapshot later than `snapshot-2026-11-05` (`run-status.md:64`).
4. The loader does not release its 900 s run lease on exit (`run-status.md:72`; `human-gate-batch-loader-a6.md`, `LoadModel.scala:460`). This was observed, but no owner or work order is recorded.
5. P14-WO-01 review (`reviews/p14-wo-01-code-reviewer.md`): LOW 1, the `task_role_s3_writes` test should also reject `s3:Put*`/`s3:*` (infra-engineer, optional). LOW 2, a rag-bucket conditional-write Deny (human decision, optional).
6. P14-WO-02/03 review (`reviews/p14-wo-02-03-code-reviewer.md`): LOW 2, a reply wrapped in prose or a fence is not addressed by planner v2. LOW 3, a lowered `limit` is not disclosed. INFO 5-9 (path segment `?.?`, failure line without timestamp or correlation key, `structuredOutputs` unverified, planner thinking-truncation risk, `MiniJsonSchema` keywords beside `$ref`).
7. P14-WO-04/05 review (`reviews/p14-wo-04-05-code-reviewer.md`): INFO 4 (`FormatStatements` heuristics for future schemas), INFO 5 (placeholders in the rule 11 example). C2 (docs) was met by P14-WO-06 (`run-status.md:98`).
8. P14-WO-07 review (`reviews/p14-wo-07-code-reviewer.md`): LOW 1, the `Views.scala` drift check is a substring grep. LOW 2, no new mutant for the mode check. LOW 3 (service-engineer / infra-engineer), the evidence index is held in memory per task (risk 2 below).
9. Observation (mine, no owner assigned): `deploy.sh`'s built-in smoke uses the default question, which this sample cannot answer, so P1 used `--skip-smoke` and a separate sample-question smoke (`run-status.md:61, 103`).
10. Phase gate: deliver this report to the orchestrator for the evidence archive. The human writes `human-gate.md` and `commit.txt` (`run-status.md:14-15, 111`).

## 11. Known risks

1. **Cold-store 504.** At 12:42:05Z, right after P1 (which also followed the F2 Neptune writer replacement), the query returned HTTP 504 `DOWNSTREAM_TIMEOUT` after about 10.3 s. No vector or model call followed the plan step, so a graph or key-value store answered too late. The most likely cause is a cold Neptune, but this is not proven and needs watching. The next attempt one minute later reached the store and the model (`run-status.md:104`; `target/smoke/course-20261119T124205Z/query.body`).
2. **In-memory evidence index with more than one API task.** The evidence index is per task (`QueryService.scala:142-158`, filled after the SUCCEEDED write, :813-819). With more than one API task, `GET /v1/evidence` can reach a task that did not run the job and return 404. The API scales 1..3 (`infra/terraform/README.md:149`). With one task, the window is milliseconds (`reviews/p14-wo-07-code-reviewer.md`, finding 3).
3. **Cost while up.** The stack costs about $0.14/hour (about $3.4/day; Neptune about $0.093/hour of it) until `scripts/cleanup.sh` tears it down. The spend cap is a $25 cumulative ceiling, with budget alerts at $10, $15 and $20 (`human-gate-deploy-full-3b59a0c.md`, Cost; `human-gate-deploy-prompts-54260c8.md`, Cost). Teardown is a human action.
4. **Synchronous deadline.** The sample query is answered only through the 202 asynchronous hand-off: synthesis took 12.0 s against the 15 s synchronous deadline (`run-status.md:105`). This is the documented contract, not a fault.
5. **Sample data only.** The active run is the Phase 7 laptop sample (`snapshot-2026-11-05`), not Phase 15 EMR output (`human-gate-batch-loader-a6.md`).
6. **Running-task digest not recorded (low).** The earlier statement that no registry-side digest is recorded is withdrawn: the registry digests are recorded in `deployment.json` and equal the clean package's image IDs (section 1). What remains unrecorded locally is the digest each running task actually resolved; `deploy.sh` checks the task-definition revision and the image tag of the running tasks (`scripts/deploy.sh:402-410`), not each task's resolved digest. With immutable ECR tags (`infra/terraform/modules/runtime/main.tf:94`), the tag `54260c8…` can name only the recorded digest, so the residual risk is low. Recording the resolved digest is an optional `infra-engineer` follow-up (final gate review, follow-ups).

## 12. Phase 14 gate status (README work order, `docs/agent-runs/phase-14/work-orders/prompt.md`)

| Gate item | Status | Evidence |
|---|---|---|
| Services are healthy and ready | met | section 4 |
| Deployed image digests match the commit | met: the registry digests read by `deploy.sh` from ECR after the push (`scripts/deploy.sh:376-383`) are recorded in `deployment.json` and equal the image IDs of the clean `54260c8` package (manifest `dirty: false`); ECR tags are immutable; the deployed revision check passed. The digest each running task resolved is not recorded (risk 6) | `deployment.json`; package manifest; `run-status.md:103, 111`; final gate review |
| Smoke query returns an evidence-backed response using bounded fixtures or loaded sample data | met (loaded sample data) | section 5 |
| No critical alarm remains active | met | section 7 |
| Deployment report is archived | this report and `releases/course-54260c8.json` are written. Archiving and the gate decision belong to the orchestrator and the human | this file |
