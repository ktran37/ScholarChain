# ScholarChain runbook

How to deploy, check, repair, roll back and remove the `course` environment. The scripts' own `--help` text is authoritative; [scripts/README.md](../scripts/README.md) summarises it and [infra/terraform/README.md](../infra/terraform/README.md) has the detail.

**Current state: nothing is deployed.** The stack was removed on 2026-11-23 and the Phase 16 key store on 2026-11-24. The Phase 17 redeploy ran from 2026-11-29T09:31:30Z and was removed on 2026-11-30, "251 destroyed" (section 8; [Phase 17 run log](agent-runs/phase-17/run-status.md)).

| Label | Meaning |
|---|---|
| **replayed** | run offline on 2026-11-24 for this page |
| **archived run, not replayed** | needs AWS, a paid model or the live stack; documented from its recorded run |
| **never run on AWS** | shown by offline tests only |

Every replay behind this page was offline: `--help` of `plan.sh`, `deploy.sh`, `rollback.sh`, `smoke-test.sh`, `cleanup.sh`, `package.sh`, `run-batch-task.sh` and `test/smoke-local.sh`, `check.sh --list`, and one local smoke run.

## 1. Who does what

| Step | Who | Why |
|---|---|---|
| plan | human, read-only role | agents may not hold apply rights |
| approval record | human writes and commits it | scripts refuse without it; no agent may write one |
| apply, rollback, cleanup with `--execute` | human (deploy and rollback: or `deploy-engineer` under the record) | [agents.md](agents.md#escalation-rules) |
| secret values | human, from local files | never in Terraform, git or an agent's context |
| incident record | `incident-responder` | section 6 |

Prerequisites and tool versions: [scripts/README.md, "Clean checkout"](../scripts/README.md#clean-checkout).

## 2. Deployment

### 2.1 Check the commit

```bash
scripts/check.sh
```

Runs 13 steps (`check.sh --list`, replayed) and ends with `ALL GATES PASSED`. Baseline at `ad262f3`: [log](agent-runs/phase-17/verification/check-baseline-ad262f3.log). The tree must be clean for a plan or a package.

### 2.2 Package

```bash
scripts/package.sh
```

Builds the three jars and the two images of `HEAD`, with a manifest and checksums under `target/package/<sha>/`. It pushes nothing. Archived run, not replayed (it needs Docker): release `54260c8`, [deployment report](../reports/deployments/phase-14-course-2026-11-19.md) section 1. `deploy.sh --push-image` runs the same build when it needs one.

### 2.3 Bootstrap (once, on an empty account)

The API service needs its image in ECR first, so the two repositories come first. In the **plan terminal** (read-only role):

```bash
eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)"
AWS_REGION=us-east-1 scripts/plan.sh --env course --bootstrap
```

Then write the record (2.5), commit it, and in a **separate apply terminal**:

```bash
AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course \
  --plan-file target/plans/course/<bootstrap plan>.tfplan \
  --approval-record docs/agent-runs/<phase>/human-gate-deploy-<...>.md --execute
```

Archived run, not replayed: "Apply complete! Resources: 4 added" on 2026-11-19 (third attempt; section 4), on 2026-11-21 ([Phase 15 log](agent-runs/phase-15/run-status.md)) and on 2026-11-29 ([deployment record](agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T093130Z/deployment.json), [Phase 17 log](agent-runs/phase-17/run-status.md)).

### 2.4 Full plan

```bash
AWS_REGION=us-east-1 scripts/plan.sh --env course \
  --var-file infra/terraform/envs/course/course.local.tfvars
```

Review the printed plan: deletes, replacements, scale-downs, IAM and stateful changes are listed apart. Keep the `plan sha256` and `git-sha` lines. The gitignored `course.local.tfvars` holds the alert address and, for Phase 15, the alert thresholds $13, $19 and $22 (the committed defaults are $10, $15 and $20; [experiments.md section 4.3](experiments.md#43-cap-alerts-bounds-and-stack-hours)). Pass the same file to every later plan and rollback. Archived run, not replayed: [plan-full-a41ad5c](agent-runs/phase-15/verification/plan-full-a41ad5c/README.md).

### 2.5 Approval record

Write `docs/agent-runs/<phase>/human-gate-deploy-<...>.md` with these lines, each exactly once, and commit it:

```text
approval: deploy
environment: course
git-sha: <40-hex commit the plan was made from>
plan-sha256: <sha256 printed by plan.sh>
allow-destructive: no
allow-scale-down: no
estimated-cost-usd: <n>
max-cost-usd: <n>
```

After the plan, only files under `docs/agent-runs/` may change before the apply. A signed example: [human-gate-deploy-prompts-54260c8.md](agent-runs/phase-14/human-gate-deploy-prompts-54260c8.md).

### 2.6 Apply

Run once without `--execute` (dry run: local checks and the full plan, no AWS call), then:

```bash
AWS_PROFILE=scholarchain-tf scripts/deploy.sh --env course \
  --plan-file target/plans/course/<full plan>.tfplan \
  --approval-record docs/agent-runs/<phase>/human-gate-deploy-<...>.md \
  --push-image --execute
```

During the **first** full apply, from a second terminal, put the three secret values in place as soon as the entries exist ([Terraform README](../infra/terraform/README.md), "Deploy order", step 2). The services read the model keys once at startup and exit with code 2 when one is missing.

The script pushes the images, applies the one plan file, waits for a stable service, checks the running revision and runs the smoke test. Archived runs, not replayed: seven apply attempts in Phase 14, four of them successful ([report, section 2](../reports/deployments/phase-14-course-2026-11-19.md)), the Phase 15 deploys ([records](agent-runs/phase-15/)) and the Phase 17 deploys of 2026-11-29: a full deploy at image `188caf2` that applied but stopped at the graph service (section 4), then an image-only deploy to `da9fe95` with its smoke test passing ([deployment record](agent-runs/phase-17/verification/p17-redeploy/live/deployments/course-20261129T102542Z/deployment.json); [deployment report](../reports/deployments/phase-17-course-2026-11-29.md)).

With an empty store the default smoke question abstains. Load data (2.7) or pass `--smoke-question`, or use `--skip-smoke` and run the smoke test by hand, as Phases 14 and 15 did. Phase 17 used `--skip-smoke` for the full deploy (before the load) and `--smoke-question` for the image-only deploy.

### 2.7 Load data

Order: stage inputs, Hadoop, entity resolution, Spark, loader. Each step has its own record. Commands: [scripts/README.md](../scripts/README.md) sections `stage-dblp-prefix.sh`, `run-bounded-pipeline.sh` and `run-batch-task.sh`, and [Terraform README](../infra/terraform/README.md) "Deploy order" steps 5 to 7. Archived runs, not replayed: Experiments A and B ([experiments.md](experiments.md#2-results-per-experiment)).

The loader often needs more than one pass: each pass polls Neptune once, so a later pass records the load as finished. Experiment A needed three passes ([experiments.md](experiments.md#6-limitations), item 11). An exit 5 (INCOMPLETE) that is waiting on Neptune is not a failure; a load status of FAILED is. The Phase 17 redeploy loaded the committed Phase 7 sample run with one loader task and no EMR run: attempt 1 ended exit 5 INCOMPLETE, attempt 2 under a new record SUCCEEDED ([attempt 1](agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/course-loader-20261129T101803Z/batch-task.json), [attempt 2](agent-runs/phase-17/verification/p17-redeploy/live/batch-tasks/course-loader-20261129T102339Z/batch-task.json)).

## 3. Smoke tests

**Local, replayed.** Needs a JVM and a services jar; no AWS.

```bash
scripts/test/smoke-local.sh            # newest local jar; --build builds it with sbt
```

Result on 2026-11-24 with `--jar` on an existing jar (sha256 `cfd491bf28d1833ba563b96b9c9ef55c218c10254feea5ab1537f470935bc7ed`; not rebuilt, so its source commit is not proven): readiness `READY`, query answered with evidence, replay returned `Idempotency-Replayed: true`, 401 without a token, "local smoke test passed". The same step built from source is `smoke-local PASSED` in the [baseline log](agent-runs/phase-17/verification/check-baseline-ad262f3.log).

**Deployed, archived run, not replayed.**

```bash
AWS_PROFILE=scholarchain-tf scripts/smoke-test.sh --env course \
  --question "Who are the coauthors of John W. Mullennix between 1996 and 2009?" \
  --no-topic --year-from 1996 --year-to 2009
```

Passed at 2026-11-22T00:26:14Z; saved responses in [smoke-after-a4/course-20261122T002614Z](agent-runs/phase-15/verification/smoke-after-a4/course-20261122T002614Z/). Six earlier attempts that night did not pass (one 504, five abstentions) and are kept beside it. Phase 14's passing run is in the [Phase 14 gate record](agent-runs/phase-14/human-gate.md). In Phase 17 the smoke test passed three times on 2026-11-29 on the Phase 7 sample, with the question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" and `--no-topic`: in the image-only deploy at 10:28:50Z, and by hand after each rollback leg, at 10:35:42Z and 10:41:10Z. Each passed every step, step 4b included ([saved bodies](agent-runs/phase-17/verification/p17-redeploy/live/smoke/), [Phase 17 log](agent-runs/phase-17/run-status.md)).

Checks, in order: HTTP redirects to HTTPS, `/healthz`, `/readyz`, one bounded query (200, or 202 and poll), one evidence item, an idempotent replay, and 401 without a token. Since late fix P10-LATE-01 (2026-11-28) the script also sends `GET /v1/graph/nodes/{nodeId}` for the first researcher of the answer (step 4b), which the ALB routes to the graph service, and `deploy.sh` and `rollback.sh` wait for and check the graph service after the API service. The Phase 15 runs above predate these steps; the three Phase 17 runs exercised them on AWS (step 4b: `GET /v1/graph/nodes/orcid:0000-0001-5024-6613`, a Researcher node, HTTP 200 through the graph route, [response](agent-runs/phase-17/verification/p17-redeploy/live/smoke/course-20261129T102850Z/graph-node.body)). The API service's 404 for `/v1/graph/*` cannot be reached from outside and is shown by offline tests only. After the first apply of that shape, `/v1/graph/*` answers 503 until the graph tasks are healthy, and the smoke test fails if the answer lists no researcher ([infra report](agent-runs/phase-10/agent-reports/P10-LATE-01b-infra-engineer.md), RISKS; [review](agent-runs/phase-10/reviews/P10-LATE-01-code-reviewer.md), findings 6 and 8).

## 4. Common failures

Each row happened. Sources: Phase 14 [run status](agent-runs/phase-14/run-status.md) and [report](../reports/deployments/phase-14-course-2026-11-19.md); Phase 15 [run status](agent-runs/phase-15/run-status.md) and [experiments.md section 5](experiments.md#5-failures-and-attempts); Phase 17 [run status](agent-runs/phase-17/run-status.md) (rows marked P17).

### Deploy and access

| Symptom | Cause | Fix |
|---|---|---|
| `ecr:CreateRepository` denied by an explicit deny in a service control policy | the organization's region policy denied most actions in us-east-1. The first diagnosis, a spend limit, was wrong | the human removed one statement of that policy (a security change outside Terraform), made a new plan and record |
| apply stops with `ExpiredToken` after about 7 minutes; two resources tainted | one exported session was too short for Neptune and CloudFront | a self-renewing `scholarchain-tf` profile (`credential_process`); a new plan with `allow-destructive: yes` for exactly the two tainted resources |
| deploy refused: Terraform would run as `ScholarChainReadOnly` | exported read-only keys override `AWS_PROFILE` | a fresh terminal for the apply, or unset the three exported variables |
| plan fails on `s3vectors:ListTagsForResource` | the read-only managed policy lacks that action | the human added an inline policy; it is now in the foundation module |
| plan fails: `lookup budgets.amazonaws.com: no such host` | local DNS failure | rerun the plan |
| "approval record is not tracked by git" | the record was not committed before `--execute` | commit the record, rerun; nothing had changed |
| API task 0 of 1 running | model keys not in place yet | put the values in place; ECS replaces the task |
| full apply: "The field AllocationStrategy is not supported by Step Functions" | first state-machine render with a task fleet | field removed (P15-WO-19) |
| P17: full deploy applies, then "service graph did not become stable"; graph rollout FAILED by the circuit breaker, tasks exit 2 | the graph tasks started before the model keys were in place; the breaker stopped the rollout while the API service recovered by itself | the image-only deploy made a new graph task definition and the service came up; no manual service update |
| P17: during an apply, "Credentials were refreshed, but the refreshed credentials are still expired" | the human's AWS sign-in session expired; separately, an exported read-only session overrode `AWS_PROFILE` | sign in again; unset the exported variables in the apply terminal |
| P17: cleanup list mode with the read-only profile fails at `terraform plan -destroy`: "failed to load assume role" | the Terraform provider cannot use that sign-in | export the read-only keys first, as the [Terraform README](../infra/terraform/README.md) says; nothing had changed |
| P17: every experiment request answers 401 | the API auth header file was written for the previous stack | run `scripts/write-api-auth-header.sh` for the new stack; the G retry stops itself when its first 3 requests answer 401 or 403 |

### Batch and pipeline

| Symptom | Cause | Fix |
|---|---|---|
| loader TIMEOUT (exit 7), Voyage 429 on almost every call | Voyage account had no payment method | human added it and checked the limits |
| loader REFUSED (exit 6) `LOAD_IN_PROGRESS_ELSEWHERE` | the previous run's 900 s lease was still held | wait for the lease to end; later code releases it ([LeaseReleaseSpec](../modules/storage/src/test/scala/org/scholarchain/storage/load/LeaseReleaseSpec.scala)) |
| every vector record `TEXT_STORE_FAILED`, `s3.PutObject: AccessDenied` | loader role lacked `rag/semantic-context/*` | Terraform grant and test (P14-WO-01); retrying could not help |
| entity-resolution exit 4, "voyage-4-lite needs models.embeddingProvider = voyage" | a role without the Voyage key got a Voyage model | Terraform gives it the local model (P15-WO-21a) |
| Spark `NoSuchMethodError` in `ScalaRuntime.wrapRefArray` | Scala 2.13 jar on EMR's Scala 2.12 Spark | staged Apache Spark 3.5.9 for Scala 2.13 (P15-WO-24) |
| Spark "Wrong FS"; then `ClassNotFoundException` for EMR's committer | file system bound to the wrong bucket; committer not on the new classpath | code fix (P15-WO-26); committer setting (P15-WO-32) |
| B1 fails in 2 s, no cluster: Spot fleet "should have a value of one or greater" | a task fleet with target 0 | managed scaling of the core fleet only (P15-WO-42) |
| entity-resolution exit 6, `NegativeArraySizeException` | 32-bit overflow on an 813 million character file | P15-WO-43 |
| **B4: loader exit 5; both Neptune loads later found FAILED** | B4's own passes kept no error text. Only the later diagnostic pass recorded one (for loads the approval record attributes to r3): the nodes load had `OUT_OF_MEMORY_ERROR` on the Researcher file (`db.t4g.medium`), and the relationships load ended `LOAD_FAILED_BECAUSE_DEPENDENCY_NOT_SATISFIED`. The r2 and r3 retries on the same class also FAILED | separate follow-up run: load parallelism LOW and `db.r6g.large` (reviewed plan), then back to `db.t4g.medium`. Class and LOW parallelism changed together, so the fix cannot be attributed to either ([incident record](incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md); [experiments.md section 2.2](experiments.md#22-experiment-b-hadoop-and-spark-burst-about-50000-works-managed-emr-up-to-3-nodes)) |
| loader exit 4, Voyage key not read (`SdkClientException`) | judged intermittent, not proven | retried under a new record |
| stage reports all 16 inputs "changed" | expired AWS sign-in misread as changed inputs | sign in again; the message was fixed (P15-WO-53) |
| every `send-message-batch` exits 252 | input through `/dev/stdin` | P15-WO-27 |

### Queries

| Symptom | Cause | Fix |
|---|---|---|
| 502 `MODEL_FAILURE` (`MODEL_INVALID_OUTPUT`), three attempts | the planner prompt never stated its full output format | planner prompt v2 and synthesis prompt v8 (P14-WO-02, -04) |
| 504 `DOWNSTREAM_TIMEOUT` on the first query after a deploy or load | most likely a cold Neptune; not proven | retry with a **new** Idempotency-Key |
| smoke test fails on a 202 | the script expected `"async"`; the contract says `"asynchronous"` | P14-WO-07 |
| `ABSTAINED: ... no stored graph fact answers the question` | the loaded sample cannot answer it, or the ranking has more than 500 researchers in the window | ask a question the data holds; not an outage |
| `ABSTAINED: ... no claim of the answer is supported` | every claim failed the wording-binding check | open follow-up ([evaluation.md](evaluation.md#51-measured-facts)) |
| alarm `embedding-queue-empty` in ALARM | designed: it holds the idle worker at 0 | none |

## 5. Rollback

**Run twice on AWS, on 2026-11-29 (archived runs, not replayed).** No rollback was needed in Phase 14 ([report, section 8](../reports/deployments/phase-14-course-2026-11-19.md)) or Phase 15. In the Phase 17 redeploy the human ran it as a planned exercise, each leg under its own signed record:

| Leg | Record | No-drift plan | Rollback plan | Result | Smoke test |
|---|---|---|---|---|---|
| 10:32:16Z, `da9fe95` back to `188caf2` | [record](agent-runs/phase-17/human-gate-rollback-course-188caf2.md) | empty, "No changes" ([log](agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103216Z/no-drift.log)) | 0 create, 4 update, 6 replace (task definitions), 0 delete, destructive 0 | "6 added, 4 changed, 6 destroyed"; `services:18` and `graph:3` at `188caf2` ([rollback.json](agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103216Z/rollback.json)) | passed by hand at 10:35:42Z, step 4b included ([bodies](agent-runs/phase-17/verification/p17-redeploy/live/smoke/course-20261129T103542Z/)) |
| 10:36:41Z, `188caf2` forward to `da9fe95` | [record](agent-runs/phase-17/human-gate-rollback-course-da9fe95.md) | empty ([log](agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103641Z/no-drift.log)) | 0 create, 4 update, 6 replace, 0 delete, destructive 0 | "6 added, 4 changed, 6 destroyed"; `services:19` and `graph:4` at `da9fe95` ([rollback.json](agent-runs/phase-17/verification/p17-redeploy/live/rollbacks/course-20261129T103641Z/rollback.json)) | passed by hand at 10:41:10Z ([bodies](agent-runs/phase-17/verification/p17-redeploy/live/smoke/course-20261129T104110Z/)) |

Plan counts and times: [Phase 17 run log](agent-runs/phase-17/run-status.md). Both legs used `--skip-smoke`, and the human ran the smoke test by hand with the sample question, because the script's own smoke test uses its default question, which may abstain on the sample data ([redeploy plan](agent-runs/phase-17/redeploy-plan.md), section 5, step 13). `188caf2` and `da9fe95` run the same code (they differ only in `docs/agent-runs/phase-17/commit.txt`, [redeploy plan](agent-runs/phase-17/redeploy-plan.md), section 1), so the exercise shows the mechanism (new task-definition revisions, image digests, revision check, smoke test), not a change of behaviour. The offline tests are [test-rollback.sh](../scripts/test/test-rollback.sh) and the [image_tag_change test](../infra/terraform/envs/course/tests/image_tag_change.tftest.hcl).

1. Write and commit `human-gate-rollback-<...>.md`:

   ```text
   approval: rollback
   environment: course
   target-sha: <40-hex>
   estimated-cost-usd: <n>
   max-cost-usd: <n>
   ```

2. Dry run, then execute:

   ```bash
   scripts/rollback.sh --env course --to-sha <40-hex> \
     --approval-record docs/agent-runs/<phase>/human-gate-rollback-<...>.md \
     --var-file infra/terraform/envs/course/course.local.tfvars [--execute]
   ```

3. The script refuses if either image is missing, if `HEAD` has drifted from what is deployed, or if the plan touches anything an image tag does not. It then applies, checks the revision and runs the smoke test.

Limits: it rolls back images only. Infrastructure rolls back by planning and deploying an earlier commit. ECR keeps the last 5 images. Data does not roll back. Do not roll the batch image back to a version before loader rule `storage-loader/10` while a loader run is open ([scripts/README.md](../scripts/README.md), `rollback.sh`). The ECS deployment circuit breaker rolls back a failed service deployment by itself. In Phase 17 it stopped the first graph rollout ("tasks failed to start", section 4); a rollback by the breaker is not recorded.

## 6. Incident escalation

1. Open it with the `/incident` command. `incident-responder` diagnoses read-only and writes a record under `docs/incidents/`.
2. Record the fields of the course assignment's ["Incident and rollback requirements"](course-assignment.md#incident-and-rollback-requirements): ID, start and end, detection, user impact, trace and run IDs, timeline, root cause, recovery, data integrity, follow-up owner, preventive control.
3. **Stop and call the human** for: data deletion or repair, schema change, any suspected secret exposure (rotate now, section 7), network or IAM change, and any scale change that costs money.
4. Rollback during an incident needs an OPEN incident record **and** an approval record; otherwise it goes to `deploy-engineer`.
5. Code fixes go to the module owner, infrastructure fixes to `infra-engineer`, then `code-reviewer`.

First things to read: `/readyz` (which check is false), the error body's `traceId` in the service log, the CloudWatch alarms, and the batch task's `batch_run` summary. The planned exercise is Experiment F, a poison message ([experiments.md section 2.7](experiments.md#27-experiment-f-failure-and-recovery-poison-message)); the unplanned failure is B4 (section 4). Records: [poison message](incidents/INC-2026-11-21-embedding-poison-message.md), [Neptune out of memory](incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md).

## 7. Token rotation

The service reads the `AWSCURRENT` value every 300 s, so old and new tokens are never both valid on one task ([rest-api.md section 21.7](rest-api.md#217-token-rotation-procedure-review-p13b-r7-06)).

1. The human puts a new random token (32 to 4,096 characters of `[A-Za-z0-9._~+/-]`) into the `api-token` entry from a local file.
2. Wait at least 5 minutes. After a throttled read a task may keep the old token for up to 900 s.
3. Switch the clients. During the window the new token can get 401.
4. Run the smoke test.

Anthropic and Voyage keys are read once at startup: put the new value in place, then start new tasks. **Exposed key:** create a new key first, put it in place, then delete the old one at the provider and record that you did. Rotation on the live stack was not exercised. The refresh is shown offline by [SecretsManagerTokenSourceSpec](../modules/services/src/test/scala/org/scholarchain/services/SecretsManagerTokenSourceSpec.scala).

## 8. Cleanup

### 8.1 Commands

List mode is read-only and is the inventory before cleanup:

```bash
scripts/cleanup.sh --env course
```

Put the printed DESTROY count in a committed record, then:

```text
approval: cleanup
environment: course
destroy-count: <n>
data-loss-acknowledged: yes
```

```bash
AWS_PROFILE=scholarchain-tf scripts/cleanup.sh --env course --execute \
  --approval-record docs/agent-runs/<phase>/human-gate-cleanup-<...>.md
```

Archived runs, not replayed. If `--execute` fails part way, follow [Terraform README, "Teardown recovery"](../infra/terraform/README.md#teardown-recovery). The safe rehearsal is [test-cleanup.sh](../scripts/test/test-cleanup.sh), part of `script-tests PASSED` in the baseline log. A state that holds only the Anthropic key entry needs `--anthropic-secret` in both commands, and `scope: anthropic-secret` in the record.

| Teardown | Signed count | Result | Record |
|---|---|---|---|
| Phase 14, 2026-11-19 | 241 | 241 destroyed | [record](agent-runs/phase-14/human-gate-cleanup-course-2026-11-19.md), [log](agent-runs/phase-14/run-status.md) |
| Phase 15, 2026-11-23 | 242 | 242 destroyed | [record](agent-runs/phase-15/human-gate-cleanup-course-2026-11-23.md), [inventory](agent-runs/phase-15/verification/inventory-after-cleanup/README.md) |
| Phase 16, 2026-11-24 | 1 | state empty | [record](agent-runs/phase-16/human-gate-cleanup-anthropic-secret.md), [inventory](agent-runs/phase-16/verification/inventory-cleanup/README.md) |
| Phase 17, 2026-11-30 | 251 | 251 destroyed, read-only role kept; then `--anthropic-secret` list mode: "the state holds no resources" | [record](agent-runs/phase-17/human-gate-cleanup-course-2026-11-29.md), [list](agent-runs/phase-17/verification/p17-redeploy/live/cleanup-list-20261130T062508Z.summary.txt), [execute](agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt), [key entry](agent-runs/phase-17/verification/p17-redeploy/live/cleanup-anthropic-list-20261130T064738Z.log) |

The Phase 17 record named a condition, the human's word that the demonstration was recorded; on 2026-11-30 the human decided "tear down now" with no live recording, which took its place, and the signed record was not edited ([Phase 17 log](agent-runs/phase-17/run-status.md)).

### 8.2 Resource classes (course "Cleanup requirements")

Classes from the course assignment's ["Cleanup requirements"](course-assignment.md#cleanup-requirements). State after the Phase 15 teardown. "Destroyed" means it was in the 242 resources of the signed destroy. The Phase 17 teardown left the same classes destroyed, with the Phase 17 counts in 8.3: Neptune (no snapshot), DynamoDB, S3 Vectors, ECR, the 7 S3 buckets (preserve prefixes `evidence/` and `log-exports/` held 0 objects), the three Secrets Manager entries, CloudFront, the load balancer and the VPC are in its destroy log ([execute log](agent-runs/phase-17/verification/p17-redeploy/live/cleanup-execute-20261130T062549Z.summary.txt)).

| Class | Final state | Checked by |
|---|---|---|
| Ephemeral EMR | 12 clusters terminated by their own runs; AWS lists terminated clusters for about two months | `list-clusters --active`: 0 |
| ECS services and tasks | destroyed; cluster INACTIVE. 75 old task definitions and 2 deleted services still listed, no cost | `describe-clusters`: INACTIVE |
| Load balancer and network | ALB, CloudFront, VPC destroyed; 2 stale gateway-endpoint tags | `describe-vpc-endpoints`: none. No separate ALB or CloudFront check is recorded |
| Neptune | destroyed, **no final snapshot** (the loaded A and B graphs are gone) | Terraform state: 0 resources |
| DynamoDB | all tables destroyed | Terraform state |
| S3 Vectors | bucket and 5 indexes destroyed | Terraform state |
| OpenSearch | never built | none needed |
| ECR images | 2 repositories destroyed with their images | Terraform state |
| S3 buckets and evidence | 7 buckets destroyed with their objects | Terraform state. The evidence that counts is committed in git. At the Phase 14 teardown the preserved prefixes held 0 objects; the Phase 15 count is not recorded in a committed file |
| Terraform state | local file kept, gitignored, holds 0 resources; local backups kept | [terraform-state-list.txt](agent-runs/phase-15/verification/inventory-after-cleanup/terraform-state-list.txt) |
| KMS and Secrets Manager | no customer KMS key existed. 3 entries deleted with no recovery window; the Phase 16 entry likewise | Phase 16 [name list](agent-runs/phase-16/verification/inventory-cleanup/secret-names-after.json): `[]` |
| Budgets, alerts, logs, queues | destroyed with the stack, so **no spend alert exists now** | Phase 15 [record](agent-runs/phase-15/human-gate-cleanup-course-2026-11-23.md) |

### 8.3 Inventories

| When | Phase 14 | Phase 15 | Phase 16 | Phase 17 |
|---|---|---|---|---|
| before | list mode, 241, in the [log](agent-runs/phase-14/run-status.md) | list mode, 242; the tagged-resource query was **not run** and cannot be made now | Terraform state lists; account-wide **not run** | list mode, 251; tagged-resource query, 259 entries, including inactive entries of earlier phases ([inventory](agent-runs/phase-17/verification/p17-redeploy/live/inventory-before-20261130T062407Z.json)) |
| after | state empty, in the log; tagged inventory not recorded | [archived](agent-runs/phase-15/verification/inventory-after-cleanup/README.md): 92 tagged entries, each explained, none billable | [archived](agent-runs/phase-16/verification/inventory-cleanup/README.md): Secrets Manager only | `terraform state list` empty ([file](agent-runs/phase-17/verification/p17-redeploy/live/terraform-state-after-cleanup.txt)); 154 tagged entries: ecs 105 (99 INACTIVE task-definition revisions, and services, cluster and tasks destroyed in this run), ec2 37 (security-group rules, the default security group, 2 VPC endpoints and the flow log, destroyed in this run per the log), 12 terminated EMR clusters of earlier phases. No Neptune, load balancer, CloudFront, DynamoDB, S3, S3 Vectors, Secrets Manager, SQS or Step Functions entry ([inventory](agent-runs/phase-17/verification/p17-redeploy/live/inventory-after-20261130T0650Z.json), breakdown in the [Phase 17 log](agent-runs/phase-17/run-status.md)). A later inventory to show the stale entries cleared is not recorded |

### 8.4 Retained, and why

| Retained | Why |
|---|---|
| `ScholarChainReadOnly` role and its policies, in AWS | made by hand for read-only inspection; free; `prevent_destroy` |
| the edited organization region policy | a hand change outside Terraform, needed for us-east-1; the cleanup does not touch it ([Phase 14 log](agent-runs/phase-14/run-status.md)). Whether it was later reverted is not recorded |
| tag-index entries of dead resources | AWS ages them out; no cost |
| local Terraform state, backups, `target/` logs | gitignored, local evidence. A backup is the full pre-teardown state: treat it as sensitive |
| committed evidence under `docs/agent-runs/` | grading; must not be deleted before the instructor approves its archive |

**Planned cleanup date:** done; there is nothing left to remove. The last teardown, of the Phase 17 redeploy, finished on 2026-11-30 at about 06:47Z. Any later redeploy needs its own deploy records and a cleanup record. The human should decide when to delete the read-only role and whether to restore the region policy.
