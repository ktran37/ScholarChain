# Phase 13b Part B commit plan (orchestrator draft)

Run this only after the human writes and signs `docs/agent-runs/phase-13b/human-gate-part-b.md` and says "Commit now".

Commit rules:
- One commit, staged BY PATH. Never use `git add -A` or `git add .`.
- README "Git logistics": one phase per commit (Part A is already committed as `9835ea9`). The message names the phase and the owning agents.
- Nothing under `target/` or `.terraform/`, no secrets, no `.env`.

## Paths to stage

Orchestrator listing at B10, 2026-11-18 about 20:00: `git status --short --untracked-files=all` lists 945 paths. All of them fall under the commands below, and nothing outside them is changed or untracked. The human's `human-gate-part-b.md` makes 946. If the run log or the drafts are edited again, the count stays the same.

build-engineer:
- `build.sbt`
- `project/Dependencies.scala`
- `project/ClasspathFence.scala` (new)
- `project/src/test/scala/VersionLedgerSpec.scala`
- `docker/services/Dockerfile`
- `docker/batch/Dockerfile` (new)

dependency-updater:
- `project/Versions.scala`
- `reports/dependency-updates/aws-sdk-2.57.8.md`
- `reports/dependency-updates/aws-sdk-2.57.8-osv/` (raw OSV requests and responses with sha256)

domain-engineer: `modules/core/src/` (modified and new config files and specs).

storage-engineer: `modules/storage-api/src/` and `modules/storage/src/`.

rag-engineer:
- `modules/rag/src/`
- `prompts/adjudication/er-adjudication-v1.md`
- `prompts/models/models-v1.md`, `models-v2.md`, `models-v3.md`, `models-v4.md` (current)
- `prompts/schemas/`: `embedding-job-v1`, `er-adjudication-input-v1`, `er-adjudication-response-v1`, `model-call-log-v1`, `model-call-log-v2`, `rag-query-audit-v2` (`*.schema.json`)

service-engineer: `modules/services/src/` (including the updated golden files).

entity-resolution-engineer:
- `modules/entity-resolution/README.md`
- `modules/entity-resolution/src/`
- **The firewall artifact `modules/entity-resolution/src/main/resources/firewall/adjudication-firewall-split-v7.json` (R9-07, untracked; staged with `src/`; checked by name below).**

infra-engineer:
- `infra/terraform/README.md`
- `infra/terraform/envs/course/`: `course.tfvars`, `main.tf`, `variables.tf`, `tests/offline.tftest.hcl`, `tests/deployment_env.tftest.hcl` (new)
- `infra/terraform/modules/`: `batch-runner/`, `dynamodb/`, `embedding-worker/`, `identity/`, `observability/`, `runtime/` (each `main.tf` and, where changed, `tests/offline.tftest.hcl`)
- `scripts/`: `README.md`, `deploy.sh`, `package.sh`, `rollback.sh`, `run-batch-task.sh`, `smoke-test.sh`
- `scripts/test/`: `lib.sh`, `mutants.sh`, `fakes/`, `fail-before-terraform.sh` (new), and `test-{deploy,package,rollback,run-batch-task,smoke-test,terraform-offline}.sh`
- `scripts/test/evidence/p13b-b7/`, `p13b-b7-follow-01/` to `p13b-b7-follow-06/` (each folder with SHA256SUMS)

test-engineer: `tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b/` (B8 and B8-REPAIR-01: `P13bKit`, `P13bSourceBoundarySpec`, `P13bDeployedQuerySpec`, `P13bBatchDispatchSpec`, `P13bErFirewallSpec`).

documentation-engineer: `README.md`, `docs/storage.md`, `docs/runtime-agents.md`, `docs/rest-api.md`, `docs/embeddings.md`, `docs/entity-resolution.md`.

Evidence (orchestrator-assembled, plus the human's records):
- `docs/agent-runs/phase-13b/part-b/` (run log `run-status.md`, `verification/`)
- `docs/agent-runs/phase-13b/work-orders/P13B-B*.md`, `P13B-ER1*.md`
- `docs/agent-runs/phase-13b/agent-reports/p13b-b*.md`, `p13b-er1*.md`
- `docs/agent-runs/phase-13b/reviews/part-b-round-*.md`
- `docs/agent-runs/phase-13b/drafts/library-records/` (the 8 drafts), `drafts/part-b-gate-record-proposal.md`, `drafts/part-b-commit-plan.md`
- human: the 8 files `docs/agent-runs/phase-13b/human-gate-library-awsSdk-*.md`, and `docs/agent-runs/phase-13b/human-gate-part-b.md`

NOT staged: anything under `target/` or `.terraform/` (both ignored). Unrelated untracked paths, if any appear by then, are left out.

## Commands (orchestrator, after "Commit now"; one per call)

```bash
git add -- build.sbt project/Dependencies.scala project/ClasspathFence.scala project/Versions.scala project/src/test/scala/VersionLedgerSpec.scala docker/services/Dockerfile docker/batch/Dockerfile
```

```bash
git add -- reports/dependency-updates/aws-sdk-2.57.8.md reports/dependency-updates/aws-sdk-2.57.8-osv
```

```bash
git add -- modules/core/src modules/storage-api/src modules/storage/src modules/rag/src modules/services/src modules/entity-resolution/README.md modules/entity-resolution/src
```

```bash
git add -- prompts/adjudication/er-adjudication-v1.md prompts/models prompts/schemas
```

```bash
git add -- infra/terraform/README.md infra/terraform/envs/course infra/terraform/modules
```

```bash
git add -- scripts/README.md scripts/deploy.sh scripts/package.sh scripts/rollback.sh scripts/run-batch-task.sh scripts/smoke-test.sh scripts/test
```

```bash
git add -- docs/agent-runs/phase-13b/part-b docs/agent-runs/phase-13b/work-orders docs/agent-runs/phase-13b/agent-reports docs/agent-runs/phase-13b/reviews docs/agent-runs/phase-13b/drafts/library-records docs/agent-runs/phase-13b/drafts/part-b-gate-record-proposal.md docs/agent-runs/phase-13b/drafts/part-b-commit-plan.md
```

```bash
git add -- docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3.md docs/agent-runs/phase-13b/human-gate-library-awsSdk-dynamodb.md docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3vectors.md docs/agent-runs/phase-13b/human-gate-library-awsSdk-neptunedata.md docs/agent-runs/phase-13b/human-gate-library-awsSdk-sqs.md docs/agent-runs/phase-13b/human-gate-library-awsSdk-secretsmanager.md docs/agent-runs/phase-13b/human-gate-library-awsSdk-url-connection-client.md docs/agent-runs/phase-13b/human-gate-library-awsSdk-bedrockruntime.md docs/agent-runs/phase-13b/human-gate-part-b.md
```

```bash
git add -- README.md docs/storage.md docs/runtime-agents.md docs/rest-api.md docs/embeddings.md docs/entity-resolution.md
```

```bash
git add -- tests/adversarial/src/test/scala/org/scholarchain/adversarial/p13b
```

## Checks before committing
- `git diff --cached --stat` lists only the paths above.
- `git diff --cached --name-only | grep -c adjudication-firewall-split-v7.json` is 1 (R9-07).
- `git diff --cached --name-only | grep -c -e prompts/models/models-v4.md -e p13b-b7-follow-05/SHA256SUMS -e p13b-b7-follow-06/SHA256SUMS` is 3.
- `git status --short` shows nothing left over from Part B.
- `git diff --cached --name-only | grep -E '(^|/)target/|\.terraform/|\.env'` prints nothing.
- Hashes are unchanged:
  - the split record `439596a8924967e67826f0c4ea3753dd38c94945abc9d388ec0856daec71aad5`;
  - the frozen manifest `5425fc499d638387281773fa46fef554b6629f51bd5da253d441d4c13dbf52bb`;
  - the firewall artifact matches the sha256 pinned in its spec.

## Message

```text
phase-13b dependency-updater, build-engineer, domain-engineer, storage-engineer, rag-engineer, service-engineer, entity-resolution-engineer, infra-engineer, test-engineer, documentation-engineer, code-reviewer: Part B live clients (offline-tested, no live call)

- dependency-updater: Versions.awsSdk 2.57.8; OSV review of the resolved classpath
- build-engineer: 8 SDK coordinates, url-connection-client only (httpClientFence), services -> storage, entityResolution, batch image
- domain-engineer: per-task providers, secret IDs, queue settings in the config contract
- storage-engineer: live S3, DynamoDB, S3 Vectors, Neptune, SQS, Secrets Manager adapters; storage-loader/10 (P11-R4-01)
- rag-engineer: Anthropic (Haiku 5.5), Voyage (voyage-4-lite, 256), Bedrock (offline) clients; model-call-log-v2, model-price-table/2, client descriptor
- service-engineer: deployed composition, BatchMain, 202 hand-off, firewalled ER job; per-call timeout derived from the model budget, a call starts only with time for one call plus a 60 s reserve, single-prefix promptVersion
- entity-resolution-engineer: bundled adjudication firewall over the frozen split /7
- infra-engineer: per-task env and IAM, batch image, per-family arguments, smoke and rollback updates
- test-engineer: cross-module boundary and firewall tests (B8, B8-REPAIR-01)
- documentation-engineer: storage-loader/10, 202 contract, live-client docs
- code-reviewer: Part B rounds 1-13
- human: eight library records human-gate-library-awsSdk-*.md; Part B gate human-gate-part-b.md

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

Afterwards the human records the hash in `docs/agent-runs/phase-13b/part-b/commit.txt` and commits it as `phase-13b human: record accepted Part B commit hash`.
