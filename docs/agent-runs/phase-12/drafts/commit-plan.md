# Phase 12 commit plan (orchestrator draft)

Run only after the human writes and signs `docs/agent-runs/phase-12/human-gate.md` and says "Commit now". One commit, staged BY PATH (never `git add -A` or `git add .`). README "Git logistics": one phase per commit; the message names the phase and the owning agents; no secrets, `.env`, Terraform state, plan files, `.terraform/` provider caches, `target/` or large raw logs.

## Paths to stage

Tracked, modified:
- `.gitignore` (build-engineer, P12-WO-01)
- `scripts/run-bounded-pipeline.sh`, `scripts/emr/test-run-bounded-pipeline.sh`, `scripts/emr/README.md` (infra-engineer)

New, infra-engineer:
- `infra/terraform/` (README.md; `envs/course/` main.tf, variables.tf, outputs.tf, providers.tf, versions.tf, course.tfvars, `.terraform.lock.hcl`, `tests/*.tftest.hcl`; `modules/{foundation,network,identity,data-lake,dynamodb,neptune,vectors,runtime,embedding-worker,batch-runner,workflow,observability}/main.tf` and their `tests/*.tftest.hcl`). Staged as the directory: `.gitignore` excludes `.terraform/`, state, plan files, overrides and local tfvars, and `git status --ignored` shows the provider cache under `.terraform/` as ignored.
- `scripts/plan.sh`, `scripts/deploy.sh`, `scripts/rollback.sh`, `scripts/smoke-test.sh`, `scripts/cleanup.sh`, `scripts/run-batch-task.sh`, `scripts/lib/common.sh`
- `scripts/emr/test-run-bounded-pipeline-workflow.sh`
- `scripts/test/` (run-all.sh, lib.sh, test-*.sh, fakes/, fixtures/, query-contract.sh, query-validate.jq, normalize-plan-changes.jq)

Evidence, orchestrator-assembled plus the human's records:
- `docs/agent-runs/phase-12/` (run-status.md, work-orders/, agent-reports/, reviews/, verification/, drafts/, `human-gate-aws-profile.md`, and the human's `human-gate.md`)

## Commands (orchestrator, after "Commit now")

```bash
git add -- .gitignore scripts/run-bounded-pipeline.sh scripts/emr/test-run-bounded-pipeline.sh scripts/emr/README.md
```

```bash
git add -- infra/terraform scripts/plan.sh scripts/deploy.sh scripts/rollback.sh scripts/smoke-test.sh scripts/cleanup.sh scripts/run-batch-task.sh scripts/lib/common.sh scripts/emr/test-run-bounded-pipeline-workflow.sh scripts/test
```

```bash
git add -- docs/agent-runs/phase-12
```

Pre-commit checks (orchestrator): `git diff --cached --name-only` lists no path under `.terraform/`, no `*.tfstate*`, `*.tfplan`, `*.auto.tfvars`, `*.local.tfvars` or `target/`; a fixed-string search of the staged files for the raw account IDs from the gitignored raw plan log finds nothing; the staged code tree is byte-identical to the tree of the final `sbt check` and rerun.

Message:

```text
phase-12 infra-engineer, build-engineer, code-reviewer: AWS infrastructure in Terraform and operational scripts

infra-engineer: infra/terraform (course env, 12 modules, offline terraform tests),
scripts plan/deploy/rollback/smoke-test/cleanup/run-batch-task, workflow engine for
run-bounded-pipeline, shell tests with fakes; repairs P12-REPAIR-01..05.
build-engineer: Terraform entries in .gitignore (P12-WO-01).
code-reviewer: six read-only review rounds; round 6 APPROVE.
Plan only: nothing applied. Evidence and the human gate: docs/agent-runs/phase-12/.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

Then the human records the hash in `docs/agent-runs/phase-12/commit.txt` and commits it as `phase-12 human: record accepted commit hash`.
