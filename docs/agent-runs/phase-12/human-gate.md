# Phase 12 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-17

## Decision
- [x] ACCEPT WITH CONDITIONS. Plan only: the Terraform and scripts are accepted as code; nothing is applied. Any apply needs the bootstrap plan and then the full plan, each made from a clean commit and signed by me (conditions 12-14).
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- Work order: README "Phase 12: create the AWS infrastructure in Terraform" (`work-orders/prompt.md`, lines 1748-1871 verbatim), with my decisions 1-12 from the start prompt and my second correction, items 13-32 (`run-status.md`; the first correction is kept there as history).
- infra-engineer: `infra/terraform/**` (course environment, 12 modules, offline `terraform test` files, provider `hashicorp/aws` 6.73.0 pinned with its lock file) and `scripts/**` (plan, deploy, rollback, smoke-test, cleanup, run-batch-task, `lib/common.sh`, the workflow engine in `run-bounded-pipeline.sh`, shell tests with fakes). Work orders P12-WO-02, P12-WO-02b and repairs P12-REPAIR-01 to -05.
- build-engineer: Terraform entries in `.gitignore` (P12-WO-01).
- code-reviewer: six read-only rounds (`reviews/round-01` to `round-06`).
- AWS: only the `scholarchain-readonly` role. Read-only calls by infra-engineer in P12-WO-02 (listed in `run-status.md`); one review-only `terraform plan` that I ran myself. No apply, destroy, import execution or AWS write. No change to `README.md`, `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, the build or any Scala source.

## Gate evidence
- Final full `sbt check` of record: P12-WO-03f, `verification/p12-wo-03f/sbt-check.log`, `SBT_CHECK_EXIT=0`, 4,105 tests, 0 failed (1 skipped, pre-existing), "Recorded passing gate". Code tree hash `ff9a22df…b8ba` over 59 files, unchanged during and after the run.
- Offline infrastructure checks (orchestrator rerun, `verification/p12-repair-05/orchestrator-rerun-checks.log`), all exit 0: `terraform fmt -check`, `init -lockfile=readonly` (lock file unchanged), `validate`, `bash -n` and `shellcheck -x` on 31 files, `trivy config --exit-code 1` (0 misconfigurations; each inline ignore justified in code), `scripts/test/run-all.sh` (12 test files, 47 offline `terraform test` runs, 0 failed), hygiene 0/0/0/0/0.
- Real plan of the final code (review-only; I ran it on 2026-11-17 at 06:43:40Z under the read-only role, on the tree of the final `sbt check`): "Plan: 2 to import, 240 to add, 0 to change, 0 to destroy"; both imports no-op; 0 destructive, 0 scale-down; no secret-version resource; `plan_review_only = true`, so `deploy.sh` refuses it (`verification/plan-course-review-20261117T064340Z/`, account ID redacted). It equals the mock plan of the final code. An earlier review-only plan (234 to add, before REPAIR-02 to -05) is in `verification/plan-course-20261117T035619Z/`.
- Code review round 6: APPROVE (with conditions), no CRITICAL, MAJOR or MINOR; its condition (final `sbt check` green) is met.
- Cost estimate (`verification/cost-estimate.md`, public prices, several marked unverified): about $0.145/hour, about $3.5 per idle day while up; EMR about $0.40 per bounded run; $0 when nothing is deployed. High-cost resources: Neptune, the ALB, EMR runs.
- Agent control plane: `validate-agent-files.sh --all` VALIDATION PASSED; no control-plane change.

## README gate items
| Gate item | My finding |
|---|---|
| Terraform plan contains no unexplained destroy or replacement of stateful resources | [x] met: the real review-only plan of the final code has 0 destroy and 0 replacement; each later plan is reviewed before I sign it |
| IAM policies are scoped to actual resources and actions | [x] met with conditions (residuals in conditions 2 and 4) |
| Buckets and databases are not public | [x] met |
| Default capacity is bounded | [x] met (API 1-3 tasks, worker 0-2, EMR at most 3 nodes and 60 min per run, one db.t4g.medium, batch tasks at most 120 min each, server-side); concurrency of runs not bounded (condition 1) |
| Secrets do not appear in source or plan output | [x] met (metadata-only secrets; token read at run time and never printed) |
| Human reviews and signs the plan before any apply | [x] accepted as a condition: no apply until I sign the bootstrap plan and then the full plan, each from a clean commit (condition 12) |
| Code reviewer approves the infrastructure diff | [x] met (round 6 APPROVE) |

## Confirmations
- [x] Phase 12 authorized in chat on 2026-11-16 (start prompt); my AWS profile record `human-gate-aws-profile.md` (sha256 `4962e9a5…6883`) and both corrections are as I meant them.
- [x] My decisions in `run-status.md`: "Narrow the role (Recommended)" (P12-R2-01, option b: Terraform under my own credentials; deviation from item 26) and "Fix it, one more round (Recommended)" (P12-R5-01). Item 29 (`api_min_tasks` default 1) answered P12-R1-04, so the 0-task default was withdrawn.
- [x] Orchestrator choices I confirm: R3-02 keeps item 23 literally (one message starts one worker; a 300 s start cooldown that rests on an assumed 240 s live delay, measured in Experiment C); R3-04 adds the server-side batch-task state machine (about +$0.009 per task-hour, $0 idle).
- [x] Overrides O1-O10 and the deviation table in `infra/terraform/README.md` (public ECS subnets, one API service plus the embedding worker, in-process query queue with SQS only for the embedding backlog, no OpenSearch, CloudFront to origin over HTTP inside AWS with no custom domain, local state, remote-state design documented, deployment role narrowed per option b).

## Conditions I accept
1. [x] R1-17: nothing bounds concurrent pipeline or batch-task executions; EMR has no SecurityConfiguration (AWS-managed encryption, O6).
2. [x] Batch-task residuals: the record binding (command-sha256, task-definition revision, single-use execution name) is enforced by the script only; a StopExecution, the execution backstop timeout or a StopTaskFailed path leaves the task running (stop it by hand); a task none of the 4 lookups sees runs without the server bound (README action 8); every deploy invalidates the batch records.
3. [x] The deployment-role deviation text (README, item 26 row), including that the batch state machine's role may pass the 3 batch roles.
4. [x] `aws:SourceArn` on the ECS-events log policy is unverified live (remove it first if no events arrive); `LiveTaskCount` must be confirmed at the first apply; the DLQ send side is IAM-only and a redrive needs a policy change.
5. [x] `name_suffix` narrows the account ID to a few hundred candidates; it only keeps the literal ID out of committed files.
6. [x] Terraform environment residuals: `~/.terraformrc` (I keep it free of `provider_installation` and `dev_overrides`) and `TF_PLUGIN_CACHE_DIR` are not refused.
7. [x] Rollback operating rule: when HEAD has unapplied changes, `rollback.sh` refuses; I deploy HEAD first, or roll back from a branch at the deployed commit with the record committed on that branch.
8. [x] The deployed service cannot authenticate yet (`SecretsManagerTokenSource` stub), so the smoke test fails at the query step until service-engineer implements it; the first deploy needs `--skip-smoke` or that follow-up.
9. [x] Review NITs P12-R6-01 to -05 accepted now and carried as Phase 13 follow-ups (stale header and README text; an offline run and a live check that the no-drift plan is empty; a check that the selected workspace is `default`; `headSha` and `previousImageTag` in `rollback.json`; import-only entries counted as drift).
10. [x] CloudTrail: the management-events trail stays off until I check that no other trail logs this account.
11. [x] Live checks at the first approved apply (none can be shown offline): the batch-runner JSONata definition and `aws-sdk:ecs:runTask` parameters; ListTasks by StartedBy; one bounded batch run stopped at its deadline; one message starts one worker; the VPC origin and its prefix-list rule; target-tracking scale-in; the first real rollback (empty no-drift plan, then the 8 fixture changes); the EMR delete scope (R1-06), the RunJobFlow request-tag condition (R1-08) and the DynamoDB dashboard search (R1-15); the Phase 11 carry-overs (Neptune listing order and registration delay; EMR step timeout and idle termination).
12. [x] Before any apply: the account moves to the Paid Plan (or the SCP is changed); then I make, review and sign the bootstrap plan, apply it under my own credentials, push the image, and make, review and sign the full plan (about 240 to add), each from a clean commit, per README "Deploy order".
13. [x] Item 31 actions before or right after the first apply: put the API token, Anthropic key and Voyage key into their Secrets Manager entries; activate cost-allocation tags in Billing (management account); set up a local CLI profile that assumes the deployment role with MFA; stage the pipeline inputs under `bounded-run/course/inputs/` with my own credentials (again after the 14-day expiry); budget e-mails only in a gitignored `course.local.tfvars`.
14. [x] Cost: an idle stack is about $3.5 per day against the $25 cap; I run short live windows and `cleanup.sh` between them.

## Follow-ups (owner)
- P12-R6-01 to -05 (infra-engineer, Phase 13).
- `SecretsManagerTokenSource`; model-usage and vector-client log events for the dashboards (service-engineer).
- Embedding worker program and the `EMBEDDING_QUEUE_URL` / `EMBEDDING_DLQ_URL` contract (rag-engineer).
- Config fields for the Voyage secret, queue names and the QueryJob and IdempotencyKey tables (domain-engineer; interpretation I3).
- A batch image for the loader, embedding and entity-resolution jobs (build-engineer).
- `curated/entity-resolution/` prefix in `S3Layout` (storage-engineer).
- P11-R4-01 fix or design note before live Neptune (storage-engineer), carried from Phase 11.

## Process notes accepted
- [x] Guard blocks recorded verbatim in the reports and not worked around: python heredoc edits whose text contained Terraform apply or destroy wording, "secret" or "credentials" were redone with the Edit or Write tool inside the owner's own territory; greps were replaced by Read; no Terraform command ran.
- [x] infra-engineer's read-only AWS probe in P12-WO-02 (about 23 describe, list and get calls under `scholarchain-readonly`, inside my profile record, $0); AccessDenied messages printed the account IDs into the agent's session output, not into any file.
- [x] The orchestrator's first plan redaction used BSD `sed` with `\b`; for a few seconds an unredacted copy existed under `verification/`; it was overwritten with a perl redaction, and later corrected (R2-08) to keep AWS's public ELB account; a fixed-string search finds the raw account ID in no file.
- [x] One Claude Code safety prompt on an unneeded `rm -rf` under `target/` in P12-REPAIR-04: not run.

## Manual changes made
- None. (Edit if you changed anything by hand.)

## Remaining risks
- Nothing is deployed: every runtime behaviour is shown offline (mock provider, fakes), not on AWS.
- The account's SCP denies many describe calls today; the apply and later refreshing plans need the Paid Plan or an SCP change.
- Several prices in the cost estimate are unverified (Neptune db.t4g.medium, the EMR fee, interface-endpoint and alarm rates).
- The items under "Conditions I accept".

## Commit
- One commit, staged by path (`drafts/commit-plan.md`), then I record the hash in `commit.txt`.

Accepted commit: `a2e262c1df57d757e5f3acabe333175f57543a6e` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
