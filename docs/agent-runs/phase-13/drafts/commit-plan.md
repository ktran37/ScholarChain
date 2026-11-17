# Phase 13 commit plan (orchestrator draft)

Run only after the human writes and signs `docs/agent-runs/phase-13/human-gate.md` and says "Commit now". One commit, staged BY PATH (never `git add -A` or `git add .`). README "Git logistics": one phase per commit; the message names the phase and the owning agents; no secrets, `.env`, Terraform state, plan files, `.terraform/` provider caches, `target/` or large raw logs.

## Paths to stage (44 code and documentation paths, plus the evidence directory)

Tracked, modified:
- `README.md` (documentation-engineer; one hunk, the Phase 13 subsection at :842-878)
- `infra/terraform/README.md`, `infra/terraform/envs/course/tests/image_tag_change.tftest.hcl` (infra-engineer)
- `scripts/cleanup.sh`, `scripts/deploy.sh`, `scripts/plan.sh`, `scripts/rollback.sh`, `scripts/run-batch-task.sh`, `scripts/run-bounded-pipeline.sh`, `scripts/run-bounded-spark.sh`, `scripts/smoke-test.sh`, `scripts/lib/common.sh` (infra-engineer)
- `scripts/emr/test-run-bounded-pipeline-workflow.sh`, `scripts/emr/test-run-bounded-spark.sh` (infra-engineer)
- `scripts/test/` modified files: `fakes/aws`, `fakes/curl`, `fakes/docker`, `fakes/sbt`, `fakes/terraform`, `lib.sh`, `normalize-plan-changes.jq`, `test-cleanup.sh`, `test-common.sh`, `test-deploy.sh`, `test-plan.sh`, `test-rollback.sh`, `test-smoke-test.sh`, `test-terraform-offline.sh` (infra-engineer)

New, infra-engineer:
- `scripts/README.md`, `scripts/check.sh`, `scripts/package.sh`, `scripts/run-experiment.sh`, `scripts/archive-evidence.sh`, `scripts/experiment-manifest.schema.json`, `scripts/lib/json-schema-subset.jq`
- `scripts/test/smoke-local.sh`, `scripts/test/mutants.sh`, `scripts/test/test-check.sh`, `scripts/test/test-package.sh`, `scripts/test/test-run-experiment.sh`, `scripts/test/test-archive-evidence.sh`, `scripts/test/test-doc-citations.sh`, `scripts/test/fixtures/experiment-manifest.fixture.json`, `scripts/test/fixtures/experiment-fixture-command.sh`

Evidence, orchestrator-assembled plus the human's record:
- `docs/agent-runs/phase-13/` (run-status.md, work-orders/, agent-reports/, reviews/, verification/, drafts/, and the human's `human-gate.md`)

## Commands (orchestrator, after "Commit now")

```bash
git add -- README.md infra/terraform/README.md infra/terraform/envs/course/tests/image_tag_change.tftest.hcl
```

```bash
git add -- scripts
```

```bash
git add -- docs/agent-runs/phase-13
```

`git add -- scripts` is safe as a directory: `git status --ignored scripts` shows nothing ignored under it, and every modified or untracked path under it is in the list above (checked before staging with `git status --porcelain --untracked-files=all -- scripts`).

## Pre-commit checks (orchestrator)

- `git diff --cached --name-only` lists exactly the 44 paths above plus `docs/agent-runs/phase-13/**`, and no path under `.terraform/`, no `*.tfstate*`, `*.tfplan`, `*.auto.tfvars`, `*.local.tfvars`, `.env*` or `target/`.
- `shasum -a 256 -c docs/agent-runs/phase-13/verification/p13-wo-04d/code-files-at-start.sha256` prints OK for every file: the staged code is byte-identical to the tree of the run of record.
- A search of the staged files for 12-digit numbers finds only the documentation example 111122223333, AWS's public ELB account 127311923021, the test value 000000000000, and fragments of query IDs, hashes and temp paths; a search for e-mail addresses finds only the `local@domain.tld` comment in `archive-evidence.sh`.

## Message

```text
phase-13 infra-engineer, documentation-engineer, code-reviewer: reproducible build, deployment and experiment automation

infra-engineer: scripts/check.sh (13 gates), package.sh, run-experiment.sh,
archive-evidence.sh, scripts/README.md, local smoke test against the real
services process; plan/deploy/rollback/cleanup/smoke-test updates (P12-R6-01..05,
decisions 4, 7, 10); timeouts with kill-after on every client-side call; offline
tests and a committed mutation harness; repairs P13-REPAIR-01..04.
documentation-engineer: README subsection "Reproducible build and deployment
automation (Phase 13)" (P13-WO-03, P13-DOCS-02, P13-DOCS-03).
code-reviewer: four read-only review rounds; round 4 APPROVE.
$0 AWS: nothing applied or deployed. Evidence and the human gate:
docs/agent-runs/phase-13/.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

Then the human records the hash in `docs/agent-runs/phase-13/commit.txt` and commits it as `phase-13 human: record accepted commit hash`. After that commit: `scripts/package.sh` (no `--allow-dirty`) and `scripts/check.sh` from a fresh `git clone` (H4); the orchestrator archives their outputs as Phase 13 post-commit evidence or as the first Phase 14 evidence (the human chooses).
