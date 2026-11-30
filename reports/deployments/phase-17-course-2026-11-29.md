# Phase 17 deployment report: course environment, redeploy of 2026-11-29 to 2026-11-30

Owner: `deploy-engineer` (work order [P17-RD-WO-07](../../docs/agent-runs/phase-17/work-orders/P17-RD-WO-07-deploy-engineer.md)). Written on 2026-11-30, after the teardown, from committed evidence only. The stack no longer exists. To write this report I ran no script and no `--execute`, and I made no AWS call. The human ran every plan, apply, loader task, rollback, smoke test, inventory and cleanup named below. All of it is documented from archived runs and was not replayed.

Sources and short names used below:

- **RS** is the orchestrator log [`docs/agent-runs/phase-17/run-status.md`](../../docs/agent-runs/phase-17/run-status.md), section "Phase 17 redeploy, 2026-11-29 to 2026-11-30". Line numbers are as of this report (the file is still being edited in the working tree).
- **V** is the redacted evidence folder [`docs/agent-runs/phase-17/verification/p17-redeploy/`](../../docs/agent-runs/phase-17/verification/p17-redeploy/). The orchestrator made the copies and redacted the account ID, e-mail address, home path, AROA IDs and host name in them (RS:40, RS:91). Raw run directories are under the gitignored `target/` folder on the human's machine. I did not read them.
- **R1 to R8** are the signed records in `docs/agent-runs/phase-17/`, listed in section 2.

Masking: no account ID, e-mail address, home path, token or key value appears in this report. ARNs in the evidence carry `<ACCOUNT>`. This report does not repeat them.

## 1. Environment and window

| Item | Value | Source |
|---|---|---|
| Environment / Region | `course` / `us-east-1` | every `deployment.json` and plan record in V |
| Source commit of the redeploy | `da9fe953fb80d7a055ca9d3f69fa50565547cb29` (`da9fe95`), `main` = `origin/main`, clean tree on 2026-11-29 | [`redeploy-plan.md`](../../docs/agent-runs/phase-17/redeploy-plan.md) section 1 |
| Rollback target | `188caf218b81acdd4dc3d9f68e61c3dfa45fdb32` (`188caf2`). `git diff 188caf2 da9fe95` changes only `docs/agent-runs/phase-17/commit.txt`, so the two commits have the same code | R2 "What this approves"; `redeploy-plan.md` section 1 |
| Human decisions | "Approve D1-D3, go" (D1: first full deploy at image `188caf2`, then an image-only deploy to `da9fe95`, then a rollback to `188caf2` and a roll forward to `da9fe95`) | RS:43; `redeploy-plan.md` section 3 |
| Window start | 2026-11-29T09:31:30Z, the bootstrap `--execute` (run directory `course-20261129T093130Z`; `finishedAt` 09:31:37Z) | RS:54; [`deployment.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T093130Z/deployment.json) |
| Planned latest end | 2026-11-29T15:31Z (start + 6 h), cleanup finished | R1 "Live window"; R2 "Live window" |
| Window extended | at about 12:40Z, by the human in chat ("until i done the demo") | RS:77 |
| Teardown decision | 2026-11-30 about 06:20Z, in chat: "tear down now" (no live recording) | RS:82 |
| Window end | the cleanup `--execute` finished at about 2026-11-30T06:47Z. The next logged step ran at 06:47:38Z | RS:87-88 |
| Stack up | about 21.3 h (09:31:30Z to about 06:47Z the next day) | RS:82 (states "about 21 h") |

## 2. Approval records

| # | Record | Kind | Key values |
|---|---|---|---|
| R1 | [`human-gate-deploy-bootstrap-da9fe95.md`](../../docs/agent-runs/phase-17/human-gate-deploy-bootstrap-da9fe95.md) | deploy, bootstrap | git-sha `da9fe95`, plan-sha256 `c4ec6335…2158`, max $0.05 |
| R2 | [`human-gate-deploy-full-188caf2.md`](../../docs/agent-runs/phase-17/human-gate-deploy-full-188caf2.md) | deploy, full | git-sha `188caf2`, plan-sha256 `b2bfec58…4347`, max $3.00, accepts the security change `ReadRuntimeServices` |
| R3 | [`human-gate-batch-loader-p17.md`](../../docs/agent-runs/phase-17/human-gate-batch-loader-p17.md) | batch-task, attempt 1 | `scholarchain-course-loader:16`, command-sha256 `73d67629…42d3`, max 30 min, max $0.10 |
| R3b | [`human-gate-batch-loader-p17-a2.md`](../../docs/agent-runs/phase-17/human-gate-batch-loader-p17-a2.md) | batch-task, attempt 2 | the same task definition and command, attempt 2 |
| R4 | [`human-gate-deploy-image-da9fe95.md`](../../docs/agent-runs/phase-17/human-gate-deploy-image-da9fe95.md) | deploy, image-only | git-sha `da9fe95`, plan-sha256 `6372d95a…c2c3c4`, max $0.50 |
| R5 | [`human-gate-rollback-course-188caf2.md`](../../docs/agent-runs/phase-17/human-gate-rollback-course-188caf2.md) | rollback | target-sha `188caf2`, `allow-missing-batch-image: no` |
| R6 | [`human-gate-rollback-course-da9fe95.md`](../../docs/agent-runs/phase-17/human-gate-rollback-course-da9fe95.md) | rollback (roll forward) | target-sha `da9fe95`, `allow-missing-batch-image: no` |
| R8 | [`human-gate-cleanup-course-2026-11-29.md`](../../docs/agent-runs/phase-17/human-gate-cleanup-course-2026-11-29.md) | cleanup | destroy-count 251, `data-loss-acknowledged: yes` |

RS records that each record was committed before its `--execute`: c1 `a0eecec` R1 (RS:81), c2 `f3c95f2` R2 (RS:56), c3 `86b69d7` R3 to R6 and R8 (RS:62), `a3f97a2` R3b (RS:64). The experiment records (R7, R7b) are not deployment records. They belong to the experiment report.

## 3. Plans

Every plan was made by `scripts/plan.sh` as the read-only role `ScholarChainReadOnly` from a clean tree. In each plan record, `planSha256` equals the plan-sha256 of the signed record that cites it.

| Plan | Image / commit | HEAD at plan | sha256 | Counts (plan record) | Plan log summary line | Evidence |
|---|---|---|---|---|---|---|
| bootstrap | `da9fe95` | `da9fe95` | `c4ec6335ae83821c600b786dd409e765050e03a9aab7e7baf271da2ce78f2158` | create 4 (2 ECR repositories, 2 lifecycle policies); 0 update, replace, delete, import | "Plan: 4 to add, 0 to change, 0 to destroy." (`plan.log:144`) | [plan-bootstrap-da9fe95/](../../docs/agent-runs/phase-17/verification/p17-redeploy/plan-bootstrap-da9fe95/) |
| full | `188caf2` | `a0eecec` | `b2bfec58dce5280b39d4a5cf4ffb1c645c02ec545124fc87af4c9a18918c4347` | create 247, import 3 (the kept read-only role, its attachment, its inline policy); 0 update, replace, delete; 31 IAM creates; 48 stateful creates | "Plan: 3 to import, 247 to add, 0 to change, 0 to destroy." (`plan.log:7594`) | [plan-full-188caf2/](../../docs/agent-runs/phase-17/verification/p17-redeploy/plan-full-188caf2/), [`plan-review.md`](../../docs/agent-runs/phase-17/verification/p17-redeploy/plan-full-188caf2/plan-review.md) |
| image-only | `da9fe95` | `f3c95f2` | `6372d95a3e76b0891da17df569b40d8466a0cb7722a6eca23675b19c1ec2c3c4` | 0 create, 4 update, 6 replace (task definitions), 0 delete, 0 import; destructive 0; IAM 0; stateful 0 | "Plan: 6 to add, 4 to change, 6 to destroy." (`plan.log:835`) | [plan-image-da9fe95/](../../docs/agent-runs/phase-17/verification/p17-redeploy/plan-image-da9fe95/) |

Cleanup preview, list mode, 2026-11-29T10:12:36Z, read-only: "Plan: 0 to add, 0 to change, 251 to destroy." (`preview.plan.log:14362`). It lists 3 KEEP addresses (`keep-addresses.txt`, 3 lines), 269 state addresses before and 266 expected after the KEEP removal ([cleanup-list-20261129T101236Z/](../../docs/agent-runs/phase-17/verification/p17-redeploy/cleanup-list-20261129T101236Z/); R8 "Preview").

## 4. Deployments in order

| # | When (UTC) | Kind | Approval | Result | Evidence |
|---|---|---|---|---|---|
| D1 | 2026-11-29T09:31:30Z, finished 09:31:37Z | bootstrap `da9fe95` | R1 | SUCCEEDED: "Apply complete! Resources: 4 added". `deployment.json` written: `planKind` bootstrap, `gitSha` `da9fe95`, `headSha` `a0eecec`, plan `c4ec6335…2158`, no image | [`course-20261129T093130Z/deployment.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T093130Z/deployment.json); RS:54 |
| D2 | started after c2 `f3c95f2`; apply complete about 10:05Z | full, image `188caf2` (`--push-image --skip-smoke`) | R2 | APPLY SUCCEEDED, DEPLOY FAILED. Apply: "Apply complete! Resources: 3 imported, 247 added, 0 changed, 0 destroyed." `services` verified at `188caf2` (`scholarchain-course-services:16`). Then `deploy.sh` stopped: "Waiter ServicesStable failed: Max attempts exceeded / ::fail:: service graph did not become stable". No `deployment.json` was written | [`course-20261129T093943Z/apply.summary.txt`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T093943Z/apply.summary.txt) (line 4); RS:59 |
| D3 | 2026-11-29T10:25:42Z, finished 10:29:21Z | image-only `da9fe95` (`--push-image`, built-in smoke with the sample question) | R4 | SUCCEEDED: "Apply complete! Resources: 6 added, 4 changed, 6 destroyed". Revision verified: `services:17`, `graph:2`. Smoke passed (section 8, S1). `deployment.json` written | [`course-20261129T102542Z/deployment.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T102542Z/deployment.json); RS:65 |

In D3, "6 destroyed" means the six replaced task-definition revisions (plan record: `taskDefinitionReplacements` 6, `destructive` 0). No data store was destroyed.

### 4.1 The failed graph rollout in D2 and how D3 recovered it

Recorded diagnosis (read-only, by the human; RS:59; R4 "The graph service before this deploy"):

- The graph service had desired 1, running 0. Its rollout was FAILED with "ECS deployment circuit breaker: tasks failed to start", after 4 failed tasks.
- Three stopped tasks show "Essential container in task exited", exit 2, at 09:46:49Z, 09:48:34Z and 09:49:45Z. The model keys were not in place yet; the services exit with code 2 when a key is missing at startup.
- While the apply was running, the human's `aws login` session expired and was renewed. The three secret values were put in place from local files, and no value was printed (RS:57).
- The `services` (API) service recovered by itself: rollout COMPLETED, 1 running.

Recovery: no manual `update-service` was run. The image-only deploy D3 replaced the graph task definition, so ECS started a new graph deployment with the keys present. D3's revision check verified `graph:2`, and `describe-services` at about 10:32Z shows graph 1 of 1 with rollout COMPLETED (section 5).

### 4.2 Images (only the digests that the committed files state)

| Commit | Services image digest | Batch image digest | Source |
|---|---|---|---|
| `da9fe95` | `sha256:af7b69852adbb897f8a3663a716521d603f5f336a31b08b99ffea475782f0290` | `sha256:af60830d7121157a18849a84f580b1c2297f055e42040acf4acae77fa49f5325` | D3 `deployment.json` (`imageDigest`, `batchImageDigest`; `localImageId` and `batchLocalImageId` hold the same values); the same pair is in the roll-forward `rollback.json` |
| `188caf2` | `sha256:b700af8739ccdd5393219abb3cc338a404da02ce38d864816f89a3a7ee035cc6` | `sha256:d04d68b6f4c6d372389c161e344d4587d4e2495968ac87aff958740f9b5c9855` | rollback-to-`188caf2` [`rollback.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103216Z/rollback.json). D2 wrote no `deployment.json`, so this is the only committed record of the `188caf2` digests |

For the `da9fe95` images, RS:65 records the image labels `dirty=false` and `revision da9fe95`. The package manifest `target/package/da9fe95…/manifest.json` that D3's `deployment.json` names is not committed. Not recorded in the committed files: the image platform, and the digest that each running task resolved.

### 4.3 Task-definition revisions seen

| State | services | graph | embedding-worker | loader | Source |
|---|---|---|---|---|---|
| after D2 (`188caf2`) | `services:16` | not recorded | not recorded | `loader:16` | RS:59; R3 |
| after D3 (`da9fe95`) | `services:17` | `graph:2` | `embedding-worker:17` | not recorded | D3 `deployment.json`; `describe-services` |
| after the rollback (`188caf2`) | `services:18` | `graph:3` | not recorded | not recorded | `rollback.json` 103216Z |
| after the roll forward (`da9fe95`) | `services:19` | `graph:4` | not recorded | not recorded | `rollback.json` 103641Z |

The inventory after the cleanup is consistent with these numbers: it lists 19 inactive `services` revisions and 4 inactive `graph` revisions (RS:89).

## 5. The three ECS services seen live

From [`describe-services-20261129T1032Z.txt`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/describe-services-20261129T1032Z.txt) (read-only, by the human, about 10:32Z, after D3 and before the rollback):

| Service | Desired | Running | Status | Rollout | Task definition |
|---|---|---|---|---|---|
| `services` | 1 | 1 | ACTIVE | COMPLETED | `scholarchain-course-services:17` |
| `graph` | 1 | 1 | ACTIVE | COMPLETED | `scholarchain-course-graph:2` |
| `embedding-worker` | 0 | 0 | ACTIVE | COMPLETED | `scholarchain-course-embedding-worker:17` |

The same file says that the graph log stream has no `graph/nodes` event, because the services process does not log request paths. The routing proof is therefore the 200 on `/v1/graph/nodes/{id}` (section 8) together with the ALB listener rule. R4 also expected the API service to answer `/v1/graph/*` with 404. That was **not shown live**: the API service cannot be reached on that path from outside by design, and only offline tests of the API route table cover it (RS:65).

## 6. Loader runs (bounded sample data)

Data: Spark run `run-9e35908d2405e70f02d7e11b7fb56137` (`snapshot-2026-11-05`, rule `spark-analytics/1`, graph policy `coauthor-v1`) and its enrichment run `run-b0a79192d40ed5333bdd078e11be8650`. This is the committed Phase 7 laptop sample. Its ORCID input is SYNTHETIC. The human uploaded it with their own credentials (UPLOAD-1-OK, UPLOAD-2-OK; R3 "What is loaded"; RS:58). It is not Phase 15 EMR output. Both attempts ran on `scholarchain-course-loader:16` (image `188caf2`) with the command `loader --snapshot snapshot-2026-11-05 --run-id run-9e35908d2405e70f02d7e11b7fb56137 --max-seconds 1680`, command-sha256 `73d67629e3f0d2a3c82930308966a3ebea9ef6750299ffaf290ae1b9f37142d3`. That value equals the 10:11Z dry run and Phase 14 attempt 6 (RS:60).

| Attempt | Record | Execution | Status (`batch-task.json`) | Finished | Outcome |
|---|---|---|---|---|---|
| 1 | R3 | `loader-a1-e338dca7…d6a2` | FAILED, `TaskFailed`, "exit code 5: Essential container in task exited" | 10:20:09Z | INCOMPLETE, as R3 anticipated. The human's read-only log fetch (RS:63) gives: rule `storage-loader/14`; 79 entries (LOADED 12, SUBMITTED 10, NOT_SELECTED 57, FAILED 0); `neptuneLoads` 2, `rejectionObjects` 0, `portItemsWritten` 2060, `portObjectsCreated` 735, `portVectorsPut` 368, `vectorsWithheldByCap` 0; provenance status PARTIAL. It was waiting on the two Neptune bulk loads. These counters are in RS only; the committed `batch-task.json` holds the exit status alone |
| 2 | R3b | `loader-a2-554a24d0…5f95` | SUCCEEDED, `exitCode` 0 | 10:25:15Z | Loaded; active run set (RS:64). Run ledger: run COMPLETED at 10:24:08Z, `neptune#nodes` and `neptune#relationships` LOADED (read-only check, RS:76). Attempt-2 counters: not recorded |

Evidence: [`course-loader-20261129T101803Z/batch-task.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/course-loader-20261129T101803Z/batch-task.json), [`course-loader-20261129T102339Z/batch-task.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/course-loader-20261129T102339Z/batch-task.json).

Both loads ran before D3, as R3 required. D3 replaced the loader task definition.

## 7. Live rollback and roll forward

`scripts/rollback.sh` had run offline only before this (R5, README D14). These two runs are the project's first live rollback. Because `188caf2` and `da9fe95` have the same code, the runs prove the mechanism and do not test a change in behaviour (R5).

| Leg | When (UTC) | Command (as recorded) | No-drift check | Rollback plan | Apply | Revision after | Images (`rollback.json`) | Smoke after |
|---|---|---|---|---|---|---|---|---|
| L1 rollback | 10:32:16Z, finished 10:35:24Z | `rollback.sh --to-sha 188caf2 --skip-smoke --execute` (R5) | empty: "No changes. Your infrastructure matches the configuration." ([`no-drift.log`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103216Z/no-drift.log), line 286) | 0 create, 4 update, 6 replace, 0 delete; destructive 0 (RS:66) | "Apply complete! Resources: 6 added, 4 changed, 6 destroyed" (RS:66) | `services:18`, `graph:3` at `188caf2`; `previousImageTag` `da9fe95`; `headSha` `a3f97a2` | services `sha256:b700af87…5cc6`, batch present `sha256:d04d68b6…9855` | S2 PASSED, 10:35:42Z |
| L2 roll forward | 10:36:41Z, finished 10:39:49Z | `rollback.sh --to-sha da9fe95 --skip-smoke --execute` (R6) | empty: same text ([`no-drift.log`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103641Z/no-drift.log), line 286) | 0 create, 4 update, 6 replace, 0 delete; destructive 0 (RS:67) | "Apply complete! Resources: 6 added, 4 changed, 6 destroyed" (RS:67) | `services:19`, `graph:4` at `da9fe95`; `previousImageTag` `188caf2`; `headSha` `a3f97a2` | services `sha256:af7b6985…0290`, batch present `sha256:af60830d…5325` (equal to D3) | S3 PASSED, 10:41:10Z |

Evidence: [`rollbacks/course-20261129T103216Z/rollback.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103216Z/rollback.json), [`rollbacks/course-20261129T103641Z/rollback.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103641Z/rollback.json). The rollback plan logs and apply logs are not committed; their counts come from RS. RS records the commands in shortened form. Each record names the full command, with `--approval-record` and `--var-file`.

## 8. Smoke results

Each smoke test went through CloudFront with the question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" and the options `--year-from 1996 --year-to 2009 --no-topic`. S1 ran inside D3's `deploy.sh`; the arguments are in D3's `deployment.json` under `smoke.arguments`. The human ran S2 and S3 by hand with `scripts/smoke-test.sh` (R5, R6). Only the response bodies are archived; the headers are not. The HTTP codes and the replay header therefore come from RS:65-67.

| Step | S1 `course-20261129T102850Z` (`da9fe95`, D3) | S2 `course-20261129T103542Z` (`188caf2`, after L1) | S3 `course-20261129T104110Z` (`da9fe95`, after L2) |
|---|---|---|---|
| HTTP to HTTPS | 301 (RS:65) | not recorded separately ("all steps", RS:66) | not recorded separately ("all steps", RS:67) |
| `GET /healthz` | `{"status":"UP"}` | same | same |
| `GET /readyz` | `READY`, all 8 checks `ok: true` | same | same |
| `POST /v1/query` | 202 hand-off, `mode` "asynchronous", `qry-17959481320456548fb82e8a5670c` | `qry-17959485444542b7cfd2953cfa509`, asynchronous | `qry-17959488724528af93bf46bf758b2`, asynchronous |
| Job | SUCCEEDED, stage `RESULT_STORE`, 10:28:52.045Z to 10:29:17.854Z (poll 5, RS:65) | SUCCEEDED, 10:35:44.454Z to 10:36:04.961Z | SUCCEEDED, 10:41:12.452Z to 10:41:34.143Z |
| Result claims | 3 claims: **claim-1 UNSUPPORTED** (removed: "claim text not bound to its assertions … (rag-claim-render/4)"); claim-2 (Sanjit A. Seshia) and claim-3 (Shuvendu K. Lahiri) VERIFIED | 2 claims (Seshia, Lahiri), both VERIFIED; no identity claim | 3 claims, all VERIFIED (identity LINKED, Seshia, Lahiri) |
| Workflow run (`provenance.runId`) | `run-1889ae88bff394dd25bb4b0a08e00f7d` | `run-a6017120db25c7d533081b729805868a` | `run-73ce945a10b8b41300aa0f0a65463330` |
| `GET /v1/evidence/{id}` | `ev-identity-resolution-21b51d64…9d33`, `IDENTITY_RESOLUTION`, `snapshot-2026-11-05`, rule `rag-evidence-builder/2+rag-evidence-fact-v4`, text hash `sha256:83995448…eaaa` | same evidence ID | same evidence ID |
| Step 4b `GET /v1/graph/nodes/orcid:0000-0001-5024-6613` | 200 (RS:65): `Researcher`, "Randal E. Bryant", `runId` `run-9e35908d…6137` | same body | same body |
| Idempotency replay | `Idempotency-Replayed: true` (RS:65). `replay.body` has the same size as `result.body` (4557 bytes) | sizes equal (3785 bytes) | sizes equal (4630 bytes) |
| No token | 401 `UNAUTHENTICATED`, `retryable: false` | same | same |
| Recorded outcome | PASSED (RS:65) | PASSED (RS:66) | PASSED (RS:67) |

Every row above that is not marked RS comes from the body files in V `live/smoke/<run>/`. I compared the replay and result bodies by size only; the guard blocked a byte comparison (section 12). S1 counts as passed even though one of its three claims was UNSUPPORTED and was removed from the answer. The archived run does not let me check whether `smoke-test.sh` requires every claim to be VERIFIED. The claim verifier removing an unsupported claim is the designed behaviour (RS:80 records another live UNSUPPORTED claim in the rehearsal on 2026-11-29). The answers come from the loaded sample data (section 6). They are not results on real DBLP.

## 9. Use of the stack between the roll forward and the teardown

This section only points to the records. Those artifacts are not mine.

- Elasticity experiment `p17-g-elasticity`, attempt 1, FAILED: it sent a stale authentication header, and all requests got HTTP 401 (RS:70). The retry `p17-g-elasticity-r1` SUCCEEDED: the API scaled out from 1 to 3 tasks and back in to 1; the graph service did not scale (RS:74). Owner: `experiment-engineer` (`experiments/**`).
- Demo checks through CloudFront (RS:75) and a rehearsal of the demo runner (RS:80). Real LLM queries in the window: 20 of the 30 the plan allowed, as of the rehearsal (RS:80). No recording followed (RS:82).

## 10. Cleanup and inventories

| When (UTC, 2026-11-30) | Step | Result | Evidence |
|---|---|---|---|
| 06:24:07Z | Inventory before: `resourcegroupstaggingapi get-resources` with tags Project=ScholarChain and Environment=course, as `scholarchain-readonly` | 259 tagged entries: ecs 105, ec2 56, dynamodb 19, cloudwatch 15, elasticmapreduce 12, logs 9, s3 7, s3vectors 6, rds 6, elasticloadbalancing 5, secretsmanager 3, application-autoscaling 3, states 2, sqs 2, ecr 2, cloudfront 2, budgets 2, sns 1, iam 1, events 1. They include inactive entries of earlier phases | [`inventory-before-20261130T062407Z.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-before-20261130T062407Z.json); RS:83. I recounted the total and the per-service counts from the file (section 12, item 8) |
| 06:24:17Z, 06:24:51Z | List mode with `AWS_PROFILE=scholarchain-readonly` | FAILED twice at `terraform plan -destroy` ("failed to load assume role"). The command had left out the read-only key export step. The real state was not changed | RS:84 (no committed file) |
| 06:25:08Z | List mode (read-only keys exported) | blockers 0; preserved prefixes `evidence/` and `log-exports/` hold 0 objects each; 3 KEEP; "DESTROY count: 251", equal to R8; "nothing changed" | [`cleanup-list-20261130T062508Z.summary.txt`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/cleanup-list-20261130T062508Z.summary.txt) lines 14, 20, 21 |
| 06:25:49Z to about 06:47Z | `cleanup.sh --execute` by the human under R8 | Identity is neither the read-only role nor the deployment role; preserved 0 + 0 objects; the read-only role was removed from state (266 addresses left); "DESTROY count: 251"; "Apply complete! Resources: 0 added, 0 changed, 251 destroyed."; "::ok:: cleanup complete; ScholarChainReadOnly kept" | [`cleanup-execute-20261130T062549Z.summary.txt`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt) lines 5, 17, 25-28, 33, 286, 289; RS:86-87 |
| 06:47:38Z | `cleanup.sh --env course --anthropic-secret`, list mode | "the state holds no resources: nothing to do (nothing was changed)". The anthropic entry had already been destroyed by the full cleanup (execute summary, line 223) | [`cleanup-anthropic-list-20261130T064738Z.log`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/cleanup-anthropic-list-20261130T064738Z.log) line 12 |
| after the cleanup | `terraform state list` | 0 addresses (the archived file is empty) | [`terraform-state-after-cleanup.txt`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/terraform-state-after-cleanup.txt); RS:89 |
| about 06:50Z | Inventory after (same query) | 154 tagged entries: ecs 105, ec2 37, elasticmapreduce 12. Nothing for rds, elasticloadbalancing, cloudfront, dynamodb, s3, s3vectors, secretsmanager, sqs or states | [`inventory-after-20261130T0650Z.json`](../../docs/agent-runs/phase-17/verification/p17-redeploy/live/inventory-after-20261130T0650Z.json); RS:89 |

All three Secrets Manager entries were destroyed: voyage (line 212), anthropic (line 223) and api-token (line 226) of the execute summary. The human then removed the local API auth header file (RS:90).

Every remaining entry in the 154 is explained in RS:89. I recounted the types from the file:

| Service | Count | Types in the file | Explanation (RS:89) |
|---|---|---|---|
| ecs | 105 | 99 `task-definition`, 3 `service`, 1 `cluster`, 2 `task` | 99 deregistered task-definition revisions (embedding 19, embedding-worker 19, entity-resolution 19, loader 19, services 19, graph 4). ECS keeps INACTIVE revisions listed and charges nothing for them. The 3 services, the cluster and the 2 tasks were destroyed in this run (execute summary lines 167, 193, 195, 197); ECS keeps INACTIVE entries listed for a while (tag-index lag) |
| ec2 | 37 | 33 `security-group-rule`, 1 `security-group`, 2 `vpc-endpoint`, 1 `vpc-flow-log` | Destroyed in this run per the log: endpoints at lines 155-156, flow log at line 62, default security group at line 123, VPC at line 285. AWS refuses to delete a VPC while endpoints or subnets remain, so these are stale tag-index entries |
| elasticmapreduce | 12 | 12 entries (types not recounted) | Terminated clusters of earlier phases. AWS lists them for about two months; they cost nothing |

Kept on purpose: the IAM role `ScholarChainReadOnly`, its attachment and its inline policy (removed from state, left in AWS; execute summary lines 13-15, 289); the local state file (no resources); and the local cleanup run directory. RS:89 suggests a second inventory about an hour later to show that the stale EC2 and ECS entries have cleared. None is recorded.

## 11. Gate status (deploy-engineer primary gate)

| Gate item | Status | Evidence |
|---|---|---|
| Approved plan | met for D1, D2 and D3: each plan record's sha256 equals its signed record. Each record states that the human recomputed the plan checksum | sections 2 and 3 |
| Clean tree | met as recorded: every plan record says `tree: clean`. HEAD differed from the source commit only by record commits (`a0eecec`, `f3c95f2`, `a3f97a2`); `deploy.sh` allows that only under `docs/agent-runs/` (R2, R4). I did not run `git diff` (section 12, item 8) | plan records; `deployment.json` `headSha` |
| Smoke tests | met: S1, S2 and S3 PASSED as recorded. S1 had one UNSUPPORTED claim, which the answer removed | section 8 |
| Rollback gate | met and exercised live: R5 and R6 cover the environment and the target SHA; the no-drift checks were empty; both legs passed the smoke test | section 7 |
| Goal 1 (three services, smoke through CloudFront with step 4b) | met, except the API-side 404 on `/v1/graph/*`, which was not shown live | sections 5 and 8 |
| Teardown | met: 251 destroyed, state 0, inventory after explained | section 10 |

I do not pass my own gate. The orchestrator and the human decide.

## 12. Deviations, risks and open items

1. **The cleanup ran outside the time bound of its signed record.** R8 approves `--execute` "ONLY after I have said in chat that the demonstration is recorded, and before the window's latest end (2026-11-29T15:31Z)". The cleanup ran on 2026-11-30 from 06:25:49Z, about 15 h after that bound. No live recording was made. Both changes rest on chat decisions that only the orchestrator log records: the extension "until i done the demo" (RS:77) and "tear down now" (RS:82). RS:77 and RS:82 state that the signed records were not edited. The R1 and R2 window ("latest end 15:31Z") was likewise exceeded. **The human should confirm at the gate that these chat decisions cover the cleanup run.** No new record was written.
2. **Cost against the bounds.** The signed bounds assumed a 6 h window (R1: "at most about $4.80" for the whole window). The stack was up about 21.3 h. At the idle rates of R2 ($0.16/h, planned $0.20/h), that is about $3.4 to $4.3 of idle stack time. That figure is my arithmetic, not a billing value. RS:79 records the orchestrator's estimates during the window. No actual billing figure is recorded in the repository.
3. **D2 left the graph service with 0 running tasks and wrote no `deployment.json`.** That lasted from the first failed task at 09:46:49Z until D3 (10:25:42Z to 10:29:21Z). The cause recorded is that the model keys were missing at task start, partly because the `aws login` session expired during the apply (RS:57, RS:59). D3 recovered it. The `188caf2` image digests come only from the L1 `rollback.json`.
4. **Evidence that is only in RS:** the D2, D3, L1 and L2 apply lines; the rollback plan counts; the HTTP codes and the replay header of the smoke tests; the loader attempt 1 counters; the run ledger state. The underlying logs are in the gitignored `target/` folder and are not committed.
5. **The API-side 404 on `/v1/graph/*` was not shown live** (section 5).
6. **The second inventory, to show the stale tag-index entries cleared, was not run** (section 10).
7. **Not recorded in committed files:** the CloudFront URL (redacted as `<cloudfront>` in RS), the image platform, the digest each running task resolved, a full alarm check during the window, the loader attempt 2 counters, and the revisions of the embedding, entity-resolution and loader families after D3.
8. **Guard blocks in this run** (reported, not worked around): `find` (allowlist); `jq` with a `|` inside its filter (pipe rule); `cmp` (allowlist); `git -C … log` (allowlist); three `grep` calls whose regex alternation `|` was read as a pipe. To fill the gaps I used the Read tool and plain single-pattern `grep -c` and `grep -o … | sort | uniq -c` calls. They recount the inventories and give the same totals and per-service counts as RS:83 and RS:89. Those calls are disclosed here for the human to judge.
9. **`releases/README.md` is now stale.** It still says that only the Phase 15 and 16 cleanups happened and does not list `course-da9fe95.json`. The work order does not name it, so I did not edit it.

Release record: [`releases/course-da9fe95.json`](../../releases/course-da9fe95.json). Manifest entry: `phase17Redeploy` in [`releases/release-manifest.json`](../../releases/release-manifest.json).
