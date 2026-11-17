# P12-WO-04 round 2: code-reviewer report (saved by the orchestrator, verbatim)

**Verdict: REQUEST_CHANGES.** One MAJOR finding (P12-R2-01) blocks approval: under item 26, `deploy.sh` and `rollback.sh` are supposed to run under the deployment role, and they can't. On top of that, the role's widened ECS-write and PassRole grants (which reverse P12-R1-07) aren't used by any script. Apart from that the repairs hold:
- 15 of the 17 round-1 findings are closed; R1-17 is documented and needs the human to accept it; R1-07 is reopened as R2-01.
- Most of items 13-32 are met.
- The real plan you sent (`verification/plan-course-20261117T035619Z/`) is clean: `Plan: 2 to import, 234 to add, 0 to change, 0 to destroy`. Both imports are no-op. There is no secret value and no secret-version resource.

`sbt check` is still incomplete (see "Could not verify").

## Round-1 findings

| # | Status | Evidence |
|---|---|---|
| R1-01 | closed | `scripts/lib/common.sh:98-117` `require_source_sha` (ancestor check, `--no-renames`, docs/agent-runs-only diff); `deploy.sh:111,144` compare the plan's image_tag with the record SHA; positive dry run and `--execute` covered in test-deploy (orchestrator log: 38 checks, PASS) |
| R1-02 | closed | `smoke-test.sh:200` sends all three `output` booleans; `test-smoke-test.sh:17-24,42-47` checks the body against a contract extracted from `QueryCommand.scala` |
| R1-03 | closed | 7 new test files plus the terraform-offline runner; `orchestrator-rerun-checks.log`: 11 test files, 0 failed. JSONata is still checked structurally only (justified: no evaluator without a new dependency) |
| R1-04 | closed (superseded by item 29) | `variables.tf:134-152`: `api_min_tasks` default 1, from 1 to `api_max_tasks`; the 0-task switch is gone; `deploy.sh:139-142` keeps the scale-down refusal; bootstrap order in `deploy.sh:155-162,209-213` |
| R1-05 | closed | `data-lake/main.tf:47-55`: no expiry on `curated/hadoop/` |
| R1-06 | closed in code; live check pending | `workflow/main.tf:185-190,211`: Delete only on committer temporaries and pre-rename part names |
| R1-07 | **reopened as R2-01** | `runtime/main.tf:702-704` passes the runtime role again; `identity/main.tf:165-174` |
| R1-08 | closed in code; live check pending | `workflow/main.tf:288-304`: ResourceTag condition. The RequestTag statement can't reach other clusters (Put*Policy takes no tags) |
| R1-09 | closed | `cleanup.sh:180-197`: blockers and the count check run before any `state rm` (:199-204); the real plan must match the preview (:213-214) |
| R1-10 | closed | `foundation/main.tf:167-180` `prevent_destroy`; `common.sh:193-197` matches by value; the real plan shows both imports as no-op (plan log :3362-3402) |
| R1-11 | closed | `workflow/main.tf:400` `price-capacity-optimized` |
| R1-12 | closed | `common.sh:227-236`, `deploy.sh:131` |
| R1-13 | closed | `common.sh:218-223` `-lockfile=readonly`, used by every script |
| R1-14 | closed (superseded) | `variables.tf:134-162` validations, tested in `envs/course/tests/offline.tftest.hcl:82-121` |
| R1-15 | closed in code; live check pending | `observability/main.tf:206`: unquoted SEARCH token |
| R1-16 | closed | `run-bounded-pipeline.sh` workflow_main: attempt 1..99, snapshot of at most 64 characters, `.` segment refused |
| R1-17 | documented; the human must accept it | `infra/terraform/README.md:89-90` |

## New findings, by severity

**P12-R2-01 MAJOR** (owner: infra-engineer; human decision needed). Item 26 isn't met in practice, and the R1-07 reversal has nothing to justify it.
- **Where:**
  - `identity/main.tf:110-129,165-174`
  - `deploy.sh:52-54,216-218`
  - `rollback.sh:100-102,127-129`
  - `README.md:251-254`
- **Defect:**
  - Item 26 says the deployment role is "assumed by the human for deploy.sh and rollback.sh (ECS service and task-definition updates ...)". Both scripts make those updates only through `terraform plan -refresh=true` and `terraform apply`, all in one process with one set of credentials.
  - Refreshing the roughly 236 resources needs read access on every service: S3, IAM, EC2, Neptune, DynamoDB, CloudFront, SQS, and so on. The deployer has none of it.
  - Registering a task definition with tags needs `ecs:TagResource` (default tags), which the deployer also lacks.
  - `deploy.sh:52-54` itself says the infrastructure apply uses "the human's own credentials".
  - So no script ever uses `RegisterTaskDefinition`, `UpdateService`, or PassRole on the runtime role under the deployer. They only widen what the role can do.
- **Failure:**
  - The human assumes the deployer and runs `rollback.sh --execute`. The `terraform plan` fails at refresh with AccessDenied on the first non-ECS resource. Item 26's workflow is impossible.
  - Meanwhile the role can do this: register a new revision of a batch or service family with any image, under any task role (runtime: the Anthropic, Voyage and api-token secrets plus writes to the query tables; loader: writes to Neptune and `curated/embeddings/`). It can then `RunTask` or `UpdateService` to that revision.
- **Fix (pick one, with the human):**
  - (a) Add a deployer-capable image-only path, for example a targeted `-refresh=false` plan of the task definitions and services, applied under the deployer with `ecs:TagResource`, `DescribeTaskDefinition` and `ListTagsForResource` added. Tests must show it runs with deployer-only permissions.
  - (b) Drop `RegisterTaskDefinition`, `UpdateService` and the runtime-role PassRole from the deployer. Record with the human that service and task-definition updates go through the human's Terraform apply, as a deviation from item 26.

**P12-R2-02 MINOR** (owner: infra-engineer). The worker is scaled from 2 to 1 while messages are still being processed.
- **Where:** `embedding-worker/main.tf:379-401,422-435`; the real plan confirms it at plan log :2617-2632.
- **Defect:**
  - The scale-out alarm stays in ALARM while any message is visible. CloudWatch re-invokes the scaling action about once a minute while an alarm stays in ALARM (my knowledge, not checked live).
  - The step from 0 to `scale_out_backlog`, with ExactCapacity, then sets exactly 1. So once the backlog drops below 100 with 2 workers running, the policy lowers the service to 1 while the queue is not empty.
  - Item 23 asks for 0→1, 1→2 and back to 0 only when the queue is empty.
- **Failure:** a backlog of 150 brings up 2 workers. When it drains to 99, ECS stops one task mid-batch (stopTimeout 30 s). Its in-flight message comes back after 300 s with a higher receive count. A backlog hovering around 100 flaps 1↔2, and after 3 receives messages land in the DLQ. That produces false Experiment F evidence and duplicate embedding calls, which cost Voyage money.
- **Fix:** use a policy that never lowers capacity on the scale-out alarm, or require ECS task scale-in protection in the worker contract. Either way, add a test.

**P12-R2-03 MINOR** (owner: infra-engineer). A plan made from a dirty tree can still be approved and applied.
- **Where:** `plan.sh:85-87,135-137`; `deploy.sh:104-115`.
- **Defect:**
  - `plan.sh` only prints a note when the tree is dirty.
  - A saved plan file carries its own copy of the configuration.
  - `deploy.sh` checks that the tree is clean at deploy time, and that the record's `git-sha` equals the plan's `image_tag`. It never checks that the plan was made from a clean tree.
- **Failure:** at commit C, someone edits a tracked `.tf` file and runs `plan.sh`; the plan's image_tag is C. They revert the edit, and the human signs the record (git-sha C, plan-sha256). `deploy.sh --execute` then applies infrastructure that no commit contains. Today's review plan is exactly this kind of plan (dirty tree, `image_tag` = HEAD).
- **Fix:** make `plan.sh` refuse a dirty tree unless run in a review-only mode whose plan `deploy.sh` rejects, for example by passing the tree state as a variable that `deploy.sh` checks in `.variables`.

**P12-R2-04 NIT** (owner: infra-engineer; unverified). `observability/main.tf:68-72`:
- As far as I know, "ECS Deployment State Change" events have no `detail.clusterArn` (the service ARN is in `resources`). If so, the `detail.clusterArn` filter drops every deployment event.
- A related point: the worker widget (:249-255) counts starts and stops per minute, not the task count item 23 asks for.
- Suggestion: match deployment events on `resources` with a prefix; consider `AWS/ECS CPUUtilization` SampleCount per service as a free task count (unverified).

**P12-R2-05 NIT** (owner: infra-engineer). The offline tests miss the queue policies.
- `embedding-worker/tests/offline.tftest.hcl:23-25` mocks `aws_iam_policy_document` as `{}`. So the jobs-queue Deny statements (`SendOnlyBySubmitter`, `ConsumeOnlyByWorker`, TLS), which back the claim that "the split holds even for broader identities", are untested.
- The DLQ has no resource-policy split at all (IAM only).

**P12-R2-06 NIT** (owner: infra-engineer). Stale or overstated text:
- `README.md:34-35` still says "real plan pending".
- `envs/course/main.tf:8-11` says the 8-hex `name_suffix` "does not reveal the account ID". A 32-bit truncated hash over about 10^12 IDs narrows the account to a few hundred candidates offline, and the suffix appears in plan outputs (`scholarchain-course-dd22322b-*`).

**P12-R2-07 NIT** (owner: infra-engineer).
- `observability/main.tf:80-95`: the log resource policy has no `aws:SourceArn` condition for the events rule.
- `smoke-test.sh:128-137`: running it under `bash -x` would trace the token through `printf`. Add `set +x` in that subshell.

**P12-R2-08 NIT** (owner: orchestrator; evidence hygiene). In `plan.redacted.log`:
- Line 7 and the `AlbAccessLogs` principal (:95) also turned the public us-east-1 ELB service account into `<account>`. A reader would think the bucket policy grants the project's own root.
- Line 3394 keeps the role `unique_id` (`AROA…`). As far as I know, IAM unique IDs can encode the account ID. Consider redacting it.
- `p12-wo-02b/orchestrator-rerun-checks.log:27-29` prints the hygiene counts with no labels.

## README Phase 12 gate

| Gate item | Status | Evidence |
|---|---|---|
| No unexplained destroy or replacement of stateful resources | met (this plan) | `summary.txt`: 234 create, 2 no-op, 0 update, 0 delete; `plan.sh` reports 0 destructive and 0 scale-down entries. Later bootstrap and full plans each need their own review |
| IAM scoped to actual resources and actions | not met (R2-01) | The deployer document is in the plan as coded (:3439-3670), and the other policies match the code; most jsonencode policies show as "(known after apply)", so they were checked against code only |
| Buckets and databases not public | met (code; plan consistent) | Public access block and TLS policies on all 7 buckets; internal ALB with a VPC origin (offline tests: runtime `vpc_origin_internal_alb` and the root `alb_internal`); Neptune private |
| Default capacity bounded | met | Plan outputs `emr_bounds` (max_nodes 2, 3600 s); API 1..3, worker 0..2; one `db.t4g.medium`. R2-02 affects behaviour, not the bounds |
| Secrets not in source or plan | met | 3 `aws_secretsmanager_secret` resources with metadata only (plan :3725-3786), no version resource in `create-by-type.txt`; account ID redacted in the copy (caveats in R2-08) |
| Human reviews and signs the plan | pending | This plan was made from a dirty tree and can't be approved. The deploy order needs a bootstrap plan, then a full plan |
| Code reviewer approves | not met | This review |
| fmt, validate, `bash -n`, shellcheck, trivy | met | `p12-wo-02b/orchestrator-rerun-checks.log`: all exit 0 (29 files) |
| Non-destructive plan and its summary | met | `plan-course-20261117T035619Z/summary.txt`, `create-by-type.txt` |

## Items 13-32

| # | Status | Evidence |
|---|---|---|
| 13 | met | `identity/main.tf:40-54`; `runtime/main.tf:179-188`; `variables.tf:347-371` (off by default, regexes limited to Haiku and Titan V2) |
| 14 | met | `network/main.tf:223-241`: 443 plus 8182 for the service and loader; 443 only for the worker (it makes no Neptune call; item 14 is an upper bound) |
| 15 | met | `main.tf:19`; plan `tags_all` includes Course=CS441 |
| 16 | met | Plan :3234-3340: two $25.00 budgets, `include_credit` true and false, ACTUAL alerts at 10, 15 and 20 |
| 17 | met | `runtime/main.tf:275-281,365-367`; `batch_internet` security group |
| 18 | met (code) | `neptune` module (IAM DB auth, per the owner and round 1); runtime role has `neptune-db` read actions only (`runtime/main.tf:256`) |
| 19 | met | `workflow/main.tf:386-415` |
| 20 | met with NIT | SQS widgets and the latency alarm (`observability/main.tf:236-247,290-293`); the worker "task count" is a start/stop rate (R2-04); LLM and vector widgets stay empty until the services log those events |
| 21 | met | `smoke-test.sh:126-144,113-123`: GetSecretValue, mode-600 header file, `--header @file`, redaction; tests at `test-smoke-test.sh:50-60,102-111` |
| 22 | met | `README.md:64-91` |
| 23 | partly met | Queue, DLQ (maxReceiveCount 3, 4 days, SSE), the IAM split, desired 0, image and command variables, DLQ alarm: all met. Scaling: R2-02. Queue-policy test: R2-05 |
| 24 | met | `runtime/main.tf:672-688`: ALBRequestCountPerTarget, 120 s scale-in cooldown (≈15-17 min to the first scale-in; the 15-datapoint figure is unverified); ECS events go to a log group |
| 25 | met (conditional) | `data-lake/main.tf:338-373`: the trail is off by default and the bucket policy is limited to CloudTrail; the human checks for other trails first |
| 26 | **not met** | R2-01 |
| 27 | met | `runtime/main.tf:82-102`; offline test `ecr_lifecycle` |
| 28 | met (doc-cited; live check pending) | `runtime/main.tf:468-473,536-572`; ALB security group uses the prefix list ("Option 1"); the plan includes `aws_cloudfront_vpc_origin` |
| 29 | met | `variables.tf:134-162`; bootstrap order in `plan.sh:110` and `deploy.sh:155-162,209-213` |
| 30 | met | Names match `ConfigSchema.scala:154,159-161`, and `envName` at :93-102 matches the regexp at `main.tf:180` |
| 31 | met | `README.md:256-270` |
| 32 | not triggered | The real plan accepted the VPC origin, S3 Vectors, SQS and App Auto Scaling resources on 6.73.0 |

## Open items needing a human decision

1. R2-01: pick option (a), a deployer-capable path, or (b), narrow the deployer and record the deviation from item 26. Until then, the item 26 / R1-07 residual (`README.md:86`) shouldn't be accepted as written.
2. R1-17: accept the documented residual (no bound on concurrent pipeline executions or one-off tasks; no EMR SecurityConfiguration).
3. CloudTrail: check for other trails before enabling `enable_management_trail`.
4. Account limit: step 3 of the deploy order (the full plan after the bootstrap apply) refreshes the ECR repositories under `ScholarChainReadOnly`. The SCP denied ECR describe calls on 2026-11-16, so the Paid Plan or an SCP change is needed before that step (`README.md:201-207`).
5. Worker semantics (R2-02): either a no-scale-in-while-busy policy or task protection in the worker contract (rag-engineer).

## Could not verify

- **`sbt check`:** `target/p12-wo-03b/sbt-check.log` had 1620 lines and ended in hadoop specs with no result line. No Scala file changed.
- **Live AWS behaviour:**
  - the prefix-list rule for VPC-origin traffic;
  - whether deleting the VPC origin removes its service-managed security group and ENIs, which could block VPC deletion in `cleanup.sh`;
  - step scaling driven by a metric-math alarm, and the step-policy input with missing data treated as breaching;
  - EventBridge-to-Logs delivery, the deployment-event fields, and whether Logs Insights accepts `sum(<boolean>)`;
  - the 15-datapoint scale-in alarm for target tracking;
  - JSONata validity; the RunJobFlow request-tag behaviour; the EMR delete scope.
- **IAM content of jsonencode policies in the plan:** shown as "(known after apply)", so I checked them against the code only.
- **Hygiene:** my allowlist can't grep untracked files. I relied on the orchestrator's counts plus reading every infra and new-script file I reviewed in full. I read the plan log only in parts: head, tail, the foundation and identity sections, and the worker scaling section.

---
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P12-WO-04 round 2. Read-only re-review of the Phase 12 working tree (infra/terraform/**, scripts/**, .gitignore) after P12-REPAIR-01 and P12-WO-02b: close or reopen R1-01..17, check items 13-32 and the README gate (now with the real plan evidence), report new defects, and give a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain --untracked-files=all`: exit 0
- `git diff --stat`, `git diff .gitignore`, `git diff scripts/run-bounded-pipeline.sh`: exit 0
- `ls -R` of docs/agent-runs/phase-12, and `ls -la` of the plan evidence directory, scripts/test, scripts/test/fakes and target/p12-wo-03b: exit 0
- Two commands blocked by the guard (quoted under RISKS)
- Read tool: the run status, amendment, prompt and owner reports; the round-1 review; every module main.tf except dynamodb, neptune and vectors (workflow lines 1-430); envs/course main, variables, tfvars and outputs; three tftest files; deploy, rollback, smoke-test, plan, cleanup and lib/common; test-smoke-test and test-terraform-offline; ConfigSchema.scala:80-180; infra/terraform/README.md; plan evidence (summary, create-by-type, init, parts of the plan log); sbt-check.log tail
TEST RESULTS: not run (outside the reviewer allowlist). Orchestrator evidence: `scripts/test/run-all.sh` ran 11 files with 0 failed, including 23 offline `terraform test` runs. The full `sbt check` was incomplete in target/p12-wo-03b/sbt-check.log (1620 lines, no result line).
VALIDATION RESULTS: from `verification/p12-wo-02b/orchestrator-rerun-checks.log`: fmt -check, validate, bash -n and shellcheck -x on 29 files, and trivy --exit-code 1 all exit 0. Real plan (human, read-only role, 2026-11-17T03:56:19Z): 2 import, 234 add, 0 change, 0 destroy; both imports no-op.
ASSUMPTIONS:
1. The files under docs/agent-runs/phase-12/ and target/ are faithful orchestrator copies; the plan copy differs from the raw plan only by account-ID redaction.
2. AWS behaviours cited in R2-01, R2-02 and R2-04 (refresh permissions, alarm re-invocation, ECS event fields) come from my knowledge, not from docs fetched this session.
3. Items 13-32 supersede the earlier decision text where they conflict.
RISKS:
- Guard blocks, verbatim, not worked around:
  - "What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --porcelain --untracked-files=all" (rerun without -C, allowed).
  - "What: command not on the code-reviewer read-only allowlist: git grep -n -e maxConcurrentLlmCalls -e synchronousDeadlineMs -e maxWorkflowRetries -e contextTokenBudget -e \"def envName\" modules/core/src/main/scala/org/scholarchain/core/config/ConfigSchema.scala" (read with the Read tool instead).
- The deployed service still cannot authenticate (SecretsManagerTokenSource stub), so a live smoke test fails at the query step.
- The full plan after the bootstrap may fail at ECR refresh under the read-only role because of the SCP.
MANUAL ACTION REQUIRED:
1. Decide R2-01 (option a or b) and the remaining open items above.
2. After the repairs: run the bootstrap plan on a clean commit, sign it, apply it, then run, sign and apply the full plan (deploy order).
3. Check other CloudTrail trails; lift the SCP or move to the Paid Plan before the post-bootstrap plan.
BLOCKED-ON OWNER: infra-engineer must fix P12-R2-01 (MAJOR, after the human picks a or b) and R2-02 and R2-03 (MINOR); R2-04 to R2-07 are NITs. Orchestrator: R2-08 (plan-copy redaction notes).
BLOCKED-ON EVIDENCE: complete `sbt check` output (target/p12-wo-03b); live confirmation of the VPC origin, scaling alarms and EventBridge delivery at the first approved apply.
NEXT GATE: P12 repair round 2 (infra-engineer), then a code-reviewer round-3 re-review with the full `sbt check`, then the human signs the bootstrap plan and then the full plan, each from a clean commit, before any apply.
