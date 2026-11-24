# Phase 14 agent report (assembled by the orchestrator from the agents' final reports)

This is the phase's combined report in the report contract. Each work order's own final report is under `agent-reports/` (condensed excerpts; the full texts are in the session transcript). The deployment itself was executed by the human through the approved scripts (agents hold no AWS credentials and may not apply, CLAUDE.md rule 6); deploy-engineer wrote the deployment report from the recorded evidence.

STATUS: COMPLETE

OWNER: deploy-engineer, infra-engineer, rag-engineer, service-engineer, test-engineer, documentation-engineer

WORK ORDER: README "Phase 14: apply and deploy through human approval" (`prompt.md`), with repair work orders P14-WO-01 to P14-WO-08a (`work-orders/`): deploy the exact approved ScholarChain commit and Terraform plan to the approved course environment, verify revisions and digests, run the smoke test, and return a deployment report. Repairs found live: the loader task role's missing S3 write (P14-WO-01, `repair-01.md`), the prompts that did not state the full output formats (P14-WO-02 to -06, `repair-02.md`), the smoke script's hand-off mode check (P14-WO-07, `repair-03.md`).

FILES CREATED:
- `reports/deployments/phase-14-course-2026-11-19.md` (deploy-engineer, P14-WO-08, 08a)
- `releases/course-54260c8.json` (deploy-engineer, P14-WO-08, 08a)
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/ModelFailureLog.scala` (rag-engineer, P14-WO-02)
- `modules/rag/src/test/scala/org/scholarchain/rag/MiniJsonSchema.scala` (rag-engineer, P14-WO-02)
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P14Wo02ConformanceSpec.scala` (rag-engineer, P14-WO-02)
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P14Wo02FailureLogSpec.scala` (rag-engineer, P14-WO-02)
- `modules/rag/src/test/scala/org/scholarchain/rag/FormatStatements.scala` (rag-engineer, P14-WO-04)
- `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P14Wo04ConformanceSpec.scala` (rag-engineer, P14-WO-04)
- `prompts/planner/query-plan-v2.md` (rag-engineer, P14-WO-02)
- `prompts/schemas/rag-model-failure-log-v1.schema.json` (rag-engineer, P14-WO-02)
- `prompts/synthesis/answer-synthesis-v8.md` (rag-engineer, P14-WO-04)
- `modules/services/src/test/scala/org/scholarchain/services/P14Wo03Spec.scala` (service-engineer, P14-WO-03)

FILES MODIFIED:
- `infra/terraform/modules/runtime/main.tf` (infra-engineer, P14-WO-01: `s3_put.loader` gains `rag/semantic-context/*`)
- `infra/terraform/modules/runtime/tests/offline.tftest.hcl` (infra-engineer, P14-WO-01: run `task_role_s3_writes`)
- `scripts/smoke-test.sh`, `scripts/test/fakes/curl`, `scripts/test/test-smoke-test.sh`, `scripts/README.md` (infra-engineer, P14-WO-07)
- `modules/rag/src/main/scala/org/scholarchain/rag/runtime/Prompts.scala`, `modules/rag/src/main/scala/org/scholarchain/rag/runtime/QueryPlanner.scala`, `modules/rag/src/main/scala/org/scholarchain/rag/runtime/RagSettings.scala` (rag-engineer, P14-WO-02, -04)
- `modules/rag/src/test/scala/org/scholarchain/rag/PromptFilesSpec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/llm/LanguageModelSpec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/CollaborationWorkflowSpec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P11Repair13TypedSpec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/P13BRepair02DescriptorFallbackSpec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair09Spec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair11Spec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair13Spec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair15Spec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair17Spec.scala`, `modules/rag/src/test/scala/org/scholarchain/rag/runtime/Repair19Spec.scala` (rag-engineer, P14-WO-02, -04: pins and expected prompt ids)
- `modules/services/src/main/scala/org/scholarchain/services/app/QueryService.scala`, `modules/services/src/main/scala/org/scholarchain/services/ServiceComposition.scala` (service-engineer, P14-WO-03: failure-log line)
- `modules/services/src/test/resources/contract/explain-response.json` (service-engineer, P14-WO-03, -05a: prompt pins)
- `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Repair06Spec.scala`, `tests/adversarial/src/test/scala/org/scholarchain/adversarial/runtime/P9Kit.scala` (test-engineer, P14-WO-05b)
- `docs/rest-api.md`, `docs/runtime-agents.md` (documentation-engineer, P14-WO-06)

COMMANDS RUN:
By the human through the approved scripts, and by the orchestrator and agents locally; details in `test-report.md` and `run-status.md`.
- `scripts/plan.sh --env course --bootstrap` (3 times) and `scripts/plan.sh --env course --var-file infra/terraform/envs/course/course.local.tfvars` (4 applied full plans plus 2 that stopped), as the read-only role `ScholarChainReadOnly`.
- `scripts/deploy.sh … --execute` under each signed record (3 bootstrap attempts, 2 full attempts, the P14-WO-01 fix, the prompts deploy with `--push-image --skip-smoke`).
- `scripts/run-batch-task.sh --env course --family loader … --execute` (attempts 1-6 under `human-gate-batch-loader-a1..a6.md`).
- `scripts/smoke-test.sh --env course --question "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" --year-from 1996 --year-to 2009 --no-topic` (passed 2026-11-19T13:01:55Z).
- `scripts/check.sh` (after P14-WO-01 and after P14-WO-02..06), `sbt -batch check`, `rag/test`, `services/test`, targeted `adversarial/testOnly`, `scripts/test/run-all.sh`, `terraform fmt/validate/test`, `trivy config`, `bash -n`, `shellcheck`, `scripts/archive-evidence.sh --out docs/agent-runs/phase-14/verification/evidence-20261119T130329Z`.
- Read-only checks by the human: `aws logs tail` (task logs), `aws cloudwatch describe-alarms`, `aws ecs describe-services`, `aws neptune describe-db-instances`, `aws secretsmanager describe-secret` (names and version counts only).

TEST RESULTS:
- `scripts/check.sh` after P14-WO-01: ALL GATES PASSED (13 steps), 4,641 tests, 0 failed; `task_role_s3_writes` pass; 98 terraform test runs.
- `scripts/check.sh` after P14-WO-02..06: ALL GATES PASSED (13 steps), 4,673 tests (4,546 module + 127 meta-build), 0 failed, 0 `[error]`.
- Fail-before shown for each repair: `task_role_s3_writes` (23 passed, 1 failed), P14-WO-02 conformance (4 of 11), P14-WO-03 services spec (4 of 5), P14-WO-04 conformance (4 of 10), P14-WO-07 smoke mode cases.
- `scripts/test/run-all.sh` after P14-WO-07: 17 files, 0 failed (85 smoke checks).
- Live smoke test 2026-11-19T13:01:55Z: PASSED (healthz, readyz, 202 hand-off, job SUCCEEDED, 3 verified claims with evidence, evidence 200, replay, 401).

VALIDATION RESULTS:
- Every applied plan's sha256 equals its signed record (7 plans; final review).
- Deployed revision `54260c8` (`services:4`); ECR digests services `sha256:d09960db…8d16`, batch `sha256:8ac36d46…d817` equal the clean package's image IDs; tags immutable.
- Alarms: 11 of 12 OK; `embedding-queue-empty` ALARM is the designed scale-in alarm.
- Evidence archive: 987 files, 952 redactions; scan of the archive and documents: no public IP, unredacted account ID, e-mail address, access key, Anthropic or Voyage key, or private key.
- code-reviewer: five reviews, all APPROVE WITH CONDITIONS, conditions met or carried (`review-report.md`).

ASSUMPTIONS:
- The loaded data is the Phase 7 sample run (`snapshot-2026-11-05`); the gate allows "bounded fixtures or loaded sample data". Phase 15 replaces it with the real pipeline at the approved scales.
- The human executes all credential-bearing script runs; agents never held AWS credentials.

RISKS:
- A cold store answered after about 10 s on the first query after the Neptune writer replacement (HTTP 504, retryable); not proven; to watch.
- The evidence index is held in memory per API task (404 risk with more than one task).
- The stack costs about $0.14/hour while up; advanced features removed every spend limit; the region-SCP edit applies to the whole organization.
- The planner and synthesis prompts are confirmed live on one question only.

MANUAL ACTION REQUIRED:
- Human: account Paid Plan and advanced features; the organization region SCP edit; the `ScholarChainPlanReadS3Vectors` inline policy; the `scholarchain-tf` CLI profile; the three runtime values in Secrets Manager; the sample upload to S3; every plan, approval record and `--execute` run (recorded in `human-gate.md`).
- Human: commit `commit.txt`; tear down with `scripts/cleanup.sh` under its own record (decision in `human-gate.md`).

BLOCKED-ON OWNER: none for this phase. Follow-ups with owners are listed in `human-gate.md` ("Follow-ups").

BLOCKED-ON EVIDENCE: none for the gate. Not recorded locally: the running-task resolved digest, the embedding-worker's new task-definition revision, loader attempt 6's counters.

NEXT GATE: the human Phase 14 gate (`human-gate.md`, the accepted commit hash, `commit.txt`), then teardown and Phase 15 preparation.

## Late commit `c582b2f` (P14-WO-09, 09a; added 2026-11-24)

`c582b2f` (`phase-14 infra-engineer: cleanup.sh removes the read-only role from state reliably`) was committed on 2026-11-19, after this report was written. Its work orders and reports are `work-orders/P14-WO-09-infra-engineer.md`, `work-orders/P14-WO-09a-infra-engineer.md`, `agent-reports/p14-wo-09-infra-engineer-report.md` and `agent-reports/p14-wo-09a-infra-engineer-report.md`, with reviews under `reviews/`. The files it changed outside `docs/agent-runs/`:

FILES MODIFIED:
- `scripts/cleanup.sh` (infra-engineer, P14-WO-09, 09a)
- `scripts/test/test-cleanup.sh` (infra-engineer, P14-WO-09, 09a)
- `scripts/test/fakes/terraform` (infra-engineer, P14-WO-09, 09a)
- `infra/terraform/README.md` (infra-engineer, P14-WO-09a)
