# P12-WO-04 round 1, code-reviewer (saved by the orchestrator, verbatim)

**Verdict: REQUEST_CHANGES.** The infrastructure code is mostly sound, but three MAJOR defects block approval: the deploy path can never run, the smoke test cannot pass, and the five new scripts have no committed tests.

The Terraform is generally well built and matches the code sources of truth:
- 7 buckets per `S3Layout`.
- 18 tables whose keys and TTL match `Tables.scala`, `QueryJobs.scala` (`jobId`) and `IdempotencyKeys.scala` (`scopedKey`).
- The `dynamoDb.*` config keys equal `ConfigSchema`.
- The 5 index names and 4 non-filterable keys equal the README and `VectorIndexes.scala`.
- Ports 8080/8081 and the `SCHOLARCHAIN_SERVICES_*` names match `Main.scala`.
- The ALB health check's `/healthz` is also served on the main port (`HttpHost`).
- The services don't reject the extra `SCHOLARCHAIN_SERVICES_*` variables: `ConfigResolver` checks unknown keys only in documents.

Nothing is public, no secret value exists anywhere, and there is no account ID or e-mail in the files I read (all Terraform and all new scripts, in full). infra-engineer wrote only under `infra/terraform/**` and `scripts/**`. The plan and `sbt check` are pending.

## Findings (by severity)

**P12-R1-01 MAJOR** (owner: infra-engineer). `scripts/deploy.sh:89` and `:110-111`, with `scripts/lib/common.sh:85-88` and `deploy.sh:83`. The approval record can never be valid.
- **Defect:** the record must be git-tracked and equal to HEAD (`git diff --quiet HEAD`), and the tree must be clean. So the record has to be committed in HEAD. But it must also contain `git-sha: <HEAD>`, and a commit cannot contain its own hash. On top of that, the plan's `image_tag` must equal HEAD, while the plan's sha256 must already be in the record before that record is committed.
- **Failure:** the human writes the record for plan P made at commit C and commits it, so HEAD becomes C+1. `deploy.sh --execute` then always dies: "record git-sha differs from HEAD", or "plan image_tag C is not HEAD C+1".
- **Fix:** bind the record to the deployed source SHA. Accept a HEAD whose only diff from that SHA is under `docs/agent-runs/**`, and compare the plan's `image_tag` to the record SHA.

**P12-R1-02 MAJOR** (owner: infra-engineer). `scripts/smoke-test.sh:130-136` sends `output: {includeEvidence: true}`.
- **Defect:** `QueryCommand.scala:261-268` requires all three `output` booleans when the section is present (`bool(..., None)` returns "is required").
- **Failure:** step 3 always gets 400 `INVALID_FIELD` "$.output.includeScores: is required", so decision 21 can never pass, and `deploy.sh` and `rollback.sh` report a failed deploy.
- **Fix:** send all three booleans, or omit the section.

**P12-R1-03 MAJOR** (owner: infra-engineer). Rule 2 (feature tests for behaviour changes) is not met.
- `plan.sh`, `deploy.sh`, `rollback.sh`, `smoke-test.sh`, `cleanup.sh` and `lib/common.sh` have no committed test. The "11 of 11 refusals" in the owner's report were ad hoc.
- In `run-bounded-pipeline.sh`, the workflow `--execute` path (start-execution, polling, output checks) has no shell-double test. The direct engine's widening (`--env course`, `m6g.xlarge`; lines 127-128) is untested.
- The input-contract test (`test-run-bounded-pipeline.sh:229-237`) checks a jq copy of the contract, not the JSONata `Validate` state.
- **Failure:** positive-path tests with fake `aws`/`terraform`/`curl` would have caught 01 and 02.

**P12-R1-04 MINOR** (owner: infra-engineer for the code; orchestrator/human for an override record). The default of 0 service tasks conflicts with decision 6 ("autoscaling 1-3"): `variables.tf:117-121`, `course.tfvars:29`, `runtime/main.tf:567,597,607-608`, `plan.sh:102`.
- **Assessment:** the two-stage bootstrap (apply infra, push the image, then `--enable-service` for 1..3) is a reasonable way to handle immutable SHA tags. But it deviates from a binding decision and is missing from the decision 22 deviation table and from O1-O10.
- **Failure:** once the service is running, any later `plan.sh` without `--enable-service` sets the autoscaling min/max to 0. App Auto Scaling then scales the service to 0. That is an "update", so `allow-destructive` does not catch it and the outage is silent.
- **Fix:** record the override; make `deploy.sh` refuse a plan that lowers `min_capacity` on a running service unless the record says so.

**P12-R1-05 MINOR** (owner: infra-engineer). `data-lake/main.tf:35` expires `curated/hadoop/` after 30 days.
- **Defect:** `S3Layout.scala:36-41` says this prefix keeps the Hadoop enrichment export that `AFFILIATED_WITH` evidence pointers resolve to, and the runtime reads it (`runtime/main.tf:187`).
- **Failure:** a run loaded in week 1 of the window (expires 2026-12-30) loses its evidence objects by week 5; evidence fetch returns 404. This is a provenance (rule 3) concern.

**P12-R1-06 MINOR** (owner: infra-engineer). `workflow/main.tf:162-166,184`: the EMR instance role has `s3:DeleteObject` on all of `curated/hadoop/*` and `graph/spark/*`.
- **Defect:** this contradicts S3Layout's "never overwrites an old one".
- **Failure:** any step, or a bad `--output-root`, can delete earlier runs.
- **Fix:** scope Delete to `*/_temporary/*`, or justify the wider grant.

**P12-R1-07 MINOR** (owner: infra-engineer). `identity/main.tf:104-123` with `runtime/main.tf:637`: the deployer role may pass all 5 roles, including `runtime-task`.
- `ecs:RunTask` overrides allow both `taskRoleArn` and `command`. So the deployer can run the batch image under the runtime role, or any command under the loader role (the only writer of `curated/embeddings/`).
- **Fix:** drop `runtime-task` from the passable roles (the deployer never updates the service), or add a condition that ties each role to its task family.

**P12-R1-08 MINOR** (owner: infra-engineer). `workflow/main.tf:259-264`: `PutAutoTerminationPolicy` and `PutManagedScalingPolicy` on `cluster/*` have no `ManagedBy=step-functions` tag condition.
- **Failure:** the Step Functions role can change the idle timeout or scaling of any EMR cluster in the account, including direct-engine clusters.

**P12-R1-09 MINOR** (owner: infra-engineer). `scripts/cleanup.sh:110-124` has two problems:
- It runs `state rm` of the read-only role before checking the destroy count against the record. On a mismatch it dies with state already changed, and the next list-mode count differs.
- Neither mode checks for resources outside state: a RUNNING execution, an EMR cluster after a StopExecution, or running one-off tasks.
- **Failure:** the destroy deletes the data (force_destroy) and then fails on the VPC, subnets or security groups, leaving a half-destroyed environment.

**P12-R1-10 MINOR** (owner: infra-engineer). `foundation/main.tf:139-157` with `envs/course/main.tf:29-37`: once the read-only role is imported, only `cleanup.sh` discipline protects it.
- **Failure:** a human running `terraform destroy` directly, or a refactor that removes the resource, deletes ScholarChainReadOnly.
- **Fix:** document a Terraform `removed { lifecycle { destroy = false } }` step instead of relying on `state rm` alone.

**P12-R1-11 MINOR** (owner: infra-engineer). `workflow/main.tf:358`: `AllocationStrategy = "PRICE_CAPACITY_OPTIMIZED"`.
- I believe the EMR API accepts only lowercase hyphenated values (`price-capacity-optimized`). I could not check this here.
- **Failure:** with `emr_spot_task_max_nodes > 0`, createCluster fails validation, so the documented Spot path never works. It fails closed and costs nothing.

**P12-R1-12 NIT.** `deploy.sh:101-106,161-163` shows only the summary, never the full plan (`terraform show <planfile>`), before the apply. The plan was shown earlier by `plan.sh`.

**P12-R1-13 NIT.** `deploy.sh:104`, `rollback.sh:86` and `cleanup.sh:66` run `terraform init` without `-lockfile=readonly` after the clean-tree check, so they can change the committed `.terraform.lock.hcl`.

**P12-R1-14 NIT.** `variables.tf:139-143`: `service_min_tasks` has no validation (it can be 0 or larger than the max).

**P12-R1-15 NIT (unverified).** `observability/main.tf:146`: the quoted `TableName="scholarchain-course-"` in SEARCH may be an exact match, which would leave the DynamoDB widgets empty.

**P12-R1-16 NIT.** `run-bounded-pipeline.sh:223` accepts any `--attempt`, but the state machine refuses values above 99 (`workflow/main.tf:387`). It fails after start-execution, with no cluster.

**P12-R1-17 NIT.**
- Nothing bounds concurrent executions or one-off tasks; the 3-node bound is per cluster, and the deployer can start many.
- EMR has no SecurityConfiguration (local disk and in-transit encryption), which is consistent with O6.

## README Phase 12 gate items

| Gate item | Status | Evidence |
|---|---|---|
| No unexplained destroy or replacement of stateful resources | pending | No plan output. By code, the first apply only creates, plus 2 imports. `plan.sh` lists deletes and replacements; `deploy.sh` refuses them without `allow-destructive: yes` |
| IAM scoped to actual resources and actions | met with conditions | Resources and prefixes are named throughout; the `*` resources have no resource-level permission. Widenings in 06, 07, 08 |
| Buckets and databases not public | met (code) | Public access block, BucketOwnerEnforced and TLS-only on all 7 buckets; Neptune private with `publicly_accessible=false` and security-group chained; no S3 Vectors or ECR policy; ALB security group allows only the CloudFront prefix list |
| Default capacity bounded | met (code) | 1 db.t4g.medium; ECS 0, or 1..3 when enabled; EMR at most 3 nodes and 3600 s worst case (precondition); on-demand DynamoDB. Notes in 04 and 17 |
| Secrets not in source or plan | source met; plan pending | `aws_secretsmanager_secret` only, no version resource, tasks get ARNs. The plan will contain the account ID (`SCHOLARCHAIN_APPLICATION_AWS_ACCOUNT_ID`, ARNs) and any e-mail from a local tfvars; redact per I4/I5 |
| Human reviews and signs the plan before apply | not met (mechanism) | The `deploy.sh` signing check cannot be satisfied (01). The human signing itself is pending |
| Code reviewer approves | not met | This review |
| Checks: fmt, validate, `bash -n`, shellcheck, trivy | met | `target/p12-wo-03/infra-checks.log`: fmt and validate exit 0. `infra-checks-shell2.log`: `bash -n` and `shellcheck -x` on 12 files exit 0. `infra-checks-shell.log`: trivy `--exit-code 1` exit 0, the 3 EMR tests exit 0. The first shellcheck attempt in `infra-checks.log` (exit 2) was a file-list quoting error in the run itself |
| Check: non-destructive plan and its summary | pending | Human run |

## Decisions 1-22

| # | Status | Evidence |
|---|---|---|
| 1 | met | Region validation; budgets; tags Project, Environment, Owner, ExpiresOn; cost-allocation tags behind a variable (O9) |
| 2 | met (code) | 2 AZs; no NAT; Neptune and EMR private; ALB and ECS public with public IP; S3 and DynamoDB gateway endpoints. EMR placement docs cited, not verified |
| 3 | met (code) | Default certificate, CachingDisabled, all methods, http-only origin, prefix-list security group. The prefix-list ID is unverified |
| 4 | met | AWS-managed keys; 3 secrets, metadata only |
| 5 | met | `neptune/main.tf`; loader role reads only `graph/neptune-load/*`; 1-day backups; no final snapshot or deletion protection in cleanup mode |
| 6 | partial | One service, 256/512 CPU, probe health check, circuit breaker, ECR immutable tags with scan on push. Autoscaling 1-3 only with `--enable-service`; the default is 0 (04) |
| 7 | met with exception | Buckets, versioning and the loader-only write to embeddings all met; the lifecycle hits evidence (05) |
| 8 | met | 18 tables, PITR on the 14 without TTL, name outputs |
| 9 | met | 1 vector bucket, 5 indexes, 256, cosine, 4 non-filterable keys; provider `= 6.73.0` |
| 10 | met with conditions | createCluster, Hadoop then Spark `addStep.sync`, Catch to terminate on every task, step and task timeouts, IdleTimeout backstop, at most 3 nodes, StepConcurrencyLevel 1, outputs. Spot path broken (11); the execution-level timeout relies on IdleTimeout (documented) |
| 11 | met | Log groups at 3 days, 3 dashboards, 8 alarms; budget alerts via Budgets to SNS |
| 12 | met (code); plan pending | Import blocks; local state; remote-state design in `README.md`. That the import changes nothing (`Condition {}`) is not shown |
| 13 | met | Anthropic and Voyage secrets; Bedrock statement off by default, restricted to Haiku and Titan V2 |
| 14 | met | 443 plus 8182 to the Neptune security group; `batch_internet` allows 443 only |
| 15 | met | `Course` in the default tags and on EMR clusters |
| 16 | met | Two $25 budgets, `include_credit` false and true, ACTUAL alerts at 10/15/20 |
| 17 | met | Entity-resolution task, role reads the Anthropic secret only, egress 443; EMR has no default route |
| 18 | met (infra) | IAM database authentication on; runtime role has read actions only, loader has write. The future Neptune client must sign requests (SigV4) |
| 19 | met (default) | Instance fleets within 3 nodes; managed scaling only on the Spot path (11) |
| 20 | met (structure) | Vended metrics plus Logs Insights; the LLM and vector widgets stay empty until the services log those events (documented); no custom metrics |
| 21 | not met | Script structure is right, but step 3 always returns 400 (02) |
| 22 | mostly met | `infra/terraform/README.md` deviation table and remote-state design; the 0-task default is missing (04) |

## Could not verify

- **Plan-dependent items:** the plan itself, an import of the read-only role with zero changes, stateful replacements, IAM as planned, and whether `ReadOnlyAccess` plus the account SCP allow a refreshing plan after the first apply.
- **AWS facts not checked live or in docs:**
  - that `pl-3b927c52` is the origin-facing prefix list;
  - Neptune 1.4.8.1 / `neptune1.4` and db.t4g.medium availability in us-east-1a/b;
  - JSONata state machine validity (checked only at create);
  - EMR 7.12 in a private subnet with only the S3 endpoint, whether the minimal instance-role policy is enough, and whether EMRFS `_$folder$` markers fall outside the granted prefixes;
  - whether CloudFront forwards `Authorization` on GET with CachingDisabled plus AllViewerExceptHostHeader (it affects smoke step 4 and every GET route);
  - whether default tags apply to S3 Vectors resources.
- **Script assumptions:** whether the last line of `sbt "print services/assembly"` is the jar path; and whether the answer JSON carries a `qry-` `queryId` and `claims[].evidenceIds`.
- **`sbt check`:** `target/p12-wo-03/sbt-check.log` was incomplete when I read it (1665 lines, ending at "P11Repair03Spec started").
- **Searching:** my shell allowlist cannot grep untracked files, so the account-ID and e-mail check was done by reading every new file in full.

---
STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P12-WO-04, a read-only review of the Phase 12 infrastructure diff (`infra/terraform/**`, the new and modified `scripts/**`, `.gitignore`) against the README Phase 12 gate, decisions 1-22, O1-O10, I1-I5, assignments and code sources of truth; verdict APPROVE or REQUEST_CHANGES.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `ls` of the modules, `envs/course`, `scripts`, the schema, services and config directories, the storage module and `target/p12-wo-03`: exit 0.
- `git diff --stat` and `git diff` of the 4 modified files: exit 0.
- `git status --porcelain --untracked-files=all --ignored`: exit 0.
- `git show HEAD:<file> | grep -n -e ...` on ConfigResolver, HttpHost, Views, HttpTypes and README: exit 0.
- 11 commands blocked by the guard (quoted under RISKS).
- Files read with the Read tool: every Terraform file, every new script, the changed scripts and tests, the Scala sources of truth, the Dockerfile, the work-order documents and the evidence logs.
TEST RESULTS: not run (outside the reviewer allowlist). The orchestrator's logs show `test-run-bounded-pipeline.sh` "PASS: 36 checks", `test-run-bounded-spark.sh` "PASS: 58 checks", `test-timeout-cleanup.sh` PASS, all exit 0. `sbt check` is incomplete in `target/p12-wo-03/sbt-check.log`.
VALIDATION RESULTS: from orchestrator logs: `terraform fmt -check` exit 0; `terraform validate` "Success!"; `bash -n` 12/12 ok; `shellcheck -x` 12 files exit 0; trivy `--exit-code 1` exit 0. The plan has not been run.
ASSUMPTIONS:
1. The `docs/agent-runs/phase-12/` files and the `target/p12-wo-03` logs are the orchestrator's faithful copies.
2. AWS API value formats cited in findings 11 and 15 come from my knowledge, not from docs fetched this session.
3. Decisions 13-22 supersede the earlier wording where they conflict.
RISKS:
- Guard blocks, reported and not worked around. Several "What:" lines were cut short by the guard at a `|` inside my own regex argument. Reading the files with the Read tool is permitted separately for reviewers. The 11 blocks:
  - "compound, substituting, redirecting, or escaping command for code-reviewer" (`ls -R ... | grep -v "^\.terraform"`).
  - "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain grep -n -E \"val (JobId".
  - "command not on the code-reviewer read-only allowlist: grep -n -E \"JobId".
  - "command not on the code-reviewer read-only allowlist: grep -n -i \"unknown\" .../ConfigResolver.scala".
  - "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain show HEAD:modules/core/.../ConfigResolver.scala".
  - "piped command not allowed for code-reviewer: EnvPrefix".
  - "compound, substituting, redirecting, or escaping command for code-reviewer" (HttpTypes grep with escaped quotes).
  - "compound, substituting, redirecting, or escaping command for code-reviewer" (QueryCommand grep).
  - "command not on the code-reviewer read-only allowlist: grep -n -e BUCKET= ... run-bounded-pipeline.sh".
  - "command not on the code-reviewer read-only allowlist: tail -n 15 .../sbt-check.log".
  - "command not on the code-reviewer read-only allowlist: git ls-files modules/storage/src/main".
- Deployed runtime: the service cannot authenticate yet (`SecretsManagerTokenSource` is not implemented), and no Neptune, S3 or S3 Vectors adapter exists, so a live smoke test fails even after 02 is fixed.
- Plans after the first apply may be blocked by the SCP or `ReadOnlyAccess` limits on the read-only role.
- Per decision 3, any CloudFront distribution can reach the ALB, and the bearer token crosses CloudFront to ALB over HTTP (documented).
MANUAL ACTION REQUIRED:
1. Run the non-destructive plan (`scripts/plan.sh --env course`) and give the reviewer the redacted output: counts, the import diff for ScholarChainReadOnly, and the IAM changes.
2. Decide whether to accept the 0-task default as a recorded override of decision 6 (finding 04).
3. Check `pl-3b927c52` and the Neptune version and family with credentials that are allowed to describe them.
BLOCKED-ON OWNER: infra-engineer must fix findings 01, 02 and 03 (MAJOR) and 04-11 (MINOR, or justify each in `infra/terraform/README.md`); NITs 12-17 are optional. The orchestrator or human must record the decision 6 override if it is accepted.
BLOCKED-ON EVIDENCE: the terraform plan output (gate items 1 and 5, decision 12 import diff); the complete `sbt check` output.
NEXT GATE: P12-WO-05 repair loop (infra-engineer), then a code-reviewer re-review with the plan output and the full `sbt check`, then the human signs the plan before any apply.
