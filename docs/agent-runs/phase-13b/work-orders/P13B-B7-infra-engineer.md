# Work order P13B-B7: Terraform and scripts follow the new config contract and batch image (infra-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Basis: `docs/agent-runs/phase-13b/drafts/preparation.md` work order P13B-B7 ("only if needed: batch task-definition commands and image name to match B2/B6; `package.sh` builds the batch image"); review `docs/agent-runs/phase-13b/reviews/part-b-round-02-b3-code-reviewer.md` finding P13B-R2-01 (read it in full); the B3 env-name table in `docs/agent-runs/phase-13b/agent-reports/p13b-b3-domain-engineer-report.md` ("Env names infra-engineer must set in P13B-B7"); the batch image `docker/batch/Dockerfile` (B2, read only; after P13B-B2-REPAIR-01 its ENTRYPOINT runs the fixed class `org.scholarchain.services.batch.BatchMain`, and the container `command` is `[<family>, <args>...]` with family `loader` | `embedding` | `entity-resolution`).

**$0 and no AWS call of any kind.** No `terraform plan` against AWS, no `terraform apply`, no AWS CLI, no MCP AWS call. Allowed: `terraform fmt`, `terraform validate`, the offline mock-provider tests (`scripts/test/test-terraform-offline.sh`, `terraform test` with `mock_provider "aws"`), the script test suite under `scripts/test/` with its fakes, `shellcheck`/`bash -n`, and a local `docker build` only if the daemon is already running (no push).

Territory: `infra/terraform/**`, `scripts/**`. Do not edit `modules/**`, `build.sbt`, `project/**`, `docker/**`, `docs/**` or any constitutional file. Do not run sbt (another agent runs sbt now; `package.sh` is exercised with its test fakes only).

## Changes (P13B-R2-01 items 1-7, plus the batch image)

1. **Per-task provider switches and key IDs**, matching each task role's Secrets Manager grant (`infra/terraform/modules/runtime/main.tf` around lines 257-278 and 342-370; `modules/embedding-worker/main.tf` around 282-289):
   - services: `SCHOLARCHAIN_MODELS_LLM_PROVIDER=anthropic`, `SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER=voyage`, `SCHOLARCHAIN_SECRETS_ANTHROPIC_API_KEY_SECRET_ID`, `SCHOLARCHAIN_SECRETS_VOYAGE_API_KEY_SECRET_ID`;
   - loader and embedding (and the embedding worker): `SCHOLARCHAIN_MODELS_EMBEDDING_PROVIDER=voyage` and the Voyage key ID only;
   - entity-resolution: `SCHOLARCHAIN_MODELS_LLM_PROVIDER=anthropic` and the Anthropic key ID only.
   Do not put the provider switches in the common env. Add offline tests that pin each task's env keys and that no task carries a key ID its role cannot read.
2. Replace `EMBEDDING_QUEUE_URL` / `EMBEDDING_DLQ_URL` with `SCHOLARCHAIN_QUEUES_EMBEDDING_QUEUE_URL` / `SCHOLARCHAIN_QUEUES_EMBEDDING_DLQ_URL`; give the queue URL to every producer task, not only the worker (say which tasks produce).
3. Set `config_key = "queryJob"` and `config_key = "idempotencyKey"` in `modules/dynamodb` so `SCHOLARCHAIN_DYNAMO_DB_QUERY_JOB` and `SCHOLARCHAIN_DYNAMO_DB_IDEMPOTENCY_KEY` flow through `config_table_names`; confirm the other 16 names are still all set (the section becomes required as a whole).
4. Stop setting `SCHOLARCHAIN_SECRETS_MODEL_ENDPOINT_SECRET_ID` anywhere.
5. Update the stale comments (runtime 355-356, embedding-worker 282-284, dynamodb 7-8).
6. Extend the `AVD-AWS-0036` trivy ignore to the new `*_SECRET_ID` names (values are ARNs, not secrets); run the repository's security scan as Phase 13 did, offline.
7. A test that no deployment sets `SCHOLARCHAIN_AWS_ENDPOINTS_*`, any `*_BASE_URL`, or a localhost queue URL.
8. **Batch image in `scripts/package.sh`**: build `docker/batch/Dockerfile` with the same services assembly jar as `services.jar`, for the same platform, tagged `scholarchain-batch:<tag>`, and record it in the package manifest next to the services image (name, tag, platform, local image ID, Dockerfile sha256). Update the header comment that says the batch image does not exist yet, and `scripts/test/test-package.sh` with fakes. If the deploy or rollback scripts push images, make them push both, with tests; say exactly which scripts changed.
9. **Batch commands**: `scripts/run-batch-task.sh` (and its tests) build `command` as `[<family>, <args>...]` for the fixed dispatcher; the per-family argument lists come from service-engineer in P13B-B6. If B6 is not done when you reach this item, implement the family allowlist and leave the argument lists as a documented TODO for a B7 follow-up; say so in the report.

## Verification and report

`terraform fmt -check -recursive`, `terraform validate` in `envs/course`, `scripts/test/test-terraform-offline.sh`, `scripts/test/run-all.sh` (or the individual script tests you touched), the security scan; paste real output and exit codes. Report contract (STATUS ... NEXT GATE) with the per-task env table after your change and the IAM comparison against the actions the B4 adapters need (read `docs/agent-runs/phase-13b/agent-reports/p13b-b4-storage-engineer-report.md` if it exists; otherwise say it was not available).

## Host rules

One plain Bash command per call: no `;`, `&&`, `|` or redirects. Never set `dangerouslyDisableSandbox`. Bash commands containing "secret", "credentials" or ".key" are blocked by the guard: edit such files with Read and Edit (the Phase 12 process note: guard-blocked heredoc edits were redone with Edit), grep with the Grep tool, and do not work around the guard. Never run `terraform apply`, `terraform destroy`, or any `terraform plan` that contacts AWS.
