# Phase 13 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-17

## Decision
- [x] ACCEPT WITH CONDITIONS. Offline only: the automation is accepted as code and shown on this Mac and against fakes; nothing is applied, deployed or run against AWS except my review-only plan (condition 1).
- [ ] ACCEPT.
- [ ] REJECT (state what must change).

## Scope reviewed
- Work order: README "Phase 13: create reproducible build, deployment, and experiment automation" (`work-orders/prompt.md`, README lines 1873-1954 verbatim, sha256 `c173f735…276c9`), with my decisions D1-D12 (`drafts/preparation.md`, accepted in chat on 2026-11-17, "accept all") and D13-D15 (question cards during the run, `run-status.md`). Overrides O1-O7 in `run-status.md`.
- infra-engineer: `scripts/**` (new `check.sh`, `package.sh`, `run-experiment.sh`, `archive-evidence.sh`, `experiment-manifest.schema.json`, `lib/json-schema-subset.jq`, `README.md`, `test/smoke-local.sh`, `test/mutants.sh` and new tests; changes to `plan.sh`, `deploy.sh`, `rollback.sh`, `cleanup.sh`, `smoke-test.sh`, `run-batch-task.sh`, `run-bounded-pipeline.sh`, `run-bounded-spark.sh`, `lib/common.sh`, fakes and tests) and `infra/terraform/**` (one tftest run and README text only; no resource change). Work orders P13-WO-01, P13-WO-02 and repairs P13-REPAIR-01 to -04.
- documentation-engineer: one README.md subsection, "Reproducible build and deployment automation (Phase 13)" (README.md:842-878; P13-WO-03, P13-DOCS-02, P13-DOCS-03).
- code-reviewer: four read-only rounds (`reviews/round-01` to `round-04`).
- AWS: $0. No agent made any AWS call. No apply, destroy, import, deploy, pipeline, experiment, cleanup or ECR push. No change to `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, `modules/**`, `build.sbt`, `project/**` or any Terraform resource.

## Gate evidence
- Full `scripts/check.sh` of record: P13-WO-04d attempt 2, 2026-11-17 19:10:20Z (`verification/p13-wo-04d/`): `CHECK_EXIT=0`, "check.sh: ALL GATES PASSED (13 steps; logs target/check/20261117T191020Z)"; sbt-check 4,105 tests, 0 failed, 0 `[error]`, "Recorded passing gate"; smoke-local ran the `--build` path and passed; script-tests 17 files, 0 failed; terraform fmt, init, validate, offline test (48 runs) and trivy passed. The 44 changed code paths were hashed before the run and unchanged after it (`verification/p13-wo-04d/code-files-at-start.sha256`, sha256 `2b12aa97…b223`; command in `README.txt`). Attempt 1 on the same code failed only at `terraform init`, which could not reach registry.terraform.io (network timeout; `attempt-1-network-failure/`).
- Earlier full runs, all green, kept as evidence: P13-WO-04a (pre-review), -04b (after REPAIR-01), -04c (after REPAIR-02 and -03), each `CHECK_EXIT=0`, 4,105 tests, 0 failed (`verification/p13-wo-04a/`, `-04b/`, `-04c/`).
- Offline script tests: 17 test files, 0 failed; mutation harness `scripts/test/mutants.sh`: 105 mutants, all killed (101 after REPAIR-02 plus N34-N37 in REPAIR-04; per-group summaries under `target/p13-repair-02/mutants/` and `target/p13-repair-04/mutants/g4/`, gitignored; quoted in the repair reports and checked by the reviewer).
- Local smoke test against the real services process (`local` mode, 127.0.0.1, fixtures): healthz 200, readyz 200, the bounded collaboration query "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" 200 with verified claims, evidence fetch 200, Idempotency-Key replay 200 with `Idempotency-Replayed: true`, no-token request 401; the token appears in no evidence file.
- Real `package.sh --allow-dirty` run (P13-WO-01): 3 jars matching SHA256SUMS, image `scholarchain-services:<sha>-dirty` (`sha256:387c83f7…7508`, linux/arm64). A clean-commit run follows the commit (condition 4).
- Code review round 4: APPROVE, no new finding; its condition C1' (the run of record above green, smoke-local `--build` evidence, code unchanged) is met. Rounds 1-3: REQUEST_CHANGES (2 MAJOR, 2 MINOR, 7 NIT, all fixed), APPROVE WITH CONDITIONS (1 MINOR, 4 NIT, fixed by D13), APPROVE (1 MINOR, R3-01, fixed by D15).
- Agent control plane: `validate-agent-files.sh --all` VALIDATION PASSED (agent-files step of every run); no control-plane change.
- Review-only plan of the final code (I ran it on 2026-11-17 at 19:38:25Z under the read-only role, on the tree of the run of record): "Plan: 2 to import, 240 to add, 0 to change, 0 to destroy"; both imports no-op; 0 destructive, 0 scale-down, 0 task-definition replacements; plan sha256 `2df89a64…2b22`; `plan_review_only = true`, so `deploy.sh` refuses it; account masked by `plan.sh`; nothing applied (`verification/plan-course-review-20261117T193825Z/`, redacted). It equals the Phase 12 review-only plan.

## README gate items
| Gate item | My finding |
|---|---|
| A clean checkout can run all non-cloud validation through the documented script | [x] met on this tree (`scripts/check.sh`, run of record P13-WO-04d); a fresh-clone run after the commit (condition 4) |
| Terraform planning is reproducible and the plan checksum is archived | [x] met: my review-only plan of the final code reproduces the Phase 12 result (2 import, 240 add, 0 change, 0 destroy); the plan record with the plan sha256 is archived, redacted (`verification/plan-course-review-20261117T193825Z/`) |
| Deployment cannot proceed without the documented human approval | [x] met offline: `deploy.sh`, `rollback.sh`, `cleanup.sh`, `run-experiment.sh` refuse without a human-written `human-gate*.md` record; `-dirty` packages, a non-default workspace and refused Terraform inputs are refused (tests and mutants) |
| Smoke tests exercise a real bounded collaboration query | [x] met under O2: real services process in local mode with fixtures; the deployed run is Phase 14 |
| The same scripts are used in the README reproduction instructions and final demonstration | [x] README half met (README.md:842-878 and `scripts/README.md`); the demonstration script is Phase 17 |

## Confirmations
- [x] Decisions D1-D12 accepted as written ("accept all", 2026-11-17); D13 "Fix now" for the round-2 findings; D14 `archive-evidence.sh --upload` is a documented exception with no approval record; D15 "Fix now" for R3-01.
- [x] Overrides O1-O7 (`run-status.md`): offline only ($25 cap, nothing deployed); smoke test against local mode; no batch image yet; no real experiment manifest; local evidence directory with `--upload` from Phase 14; no GitHub Actions; `check.sh` runs `sbt check` for scalafmt, compile and tests.

## Conditions I accept
1. [x] H1, review-only plan: done on the final tree (19:38:25Z), "Plan: 2 to import, 240 to add, 0 to change, 0 to destroy"; the plan is review-only (dirty tree) and cannot be deployed; any apply still needs a plan from a clean commit that I sign (Phase 12 conditions 12-14). The README subsection (README.md:855, :861) and `scripts/README.md` still call this plan "pending": they were frozen with the run of record and are refreshed in the first Phase 14 documentation pass.
2. [x] H2: D7's preserve list means `evidence/` and `log-exports/` in the reports bucket, downloaded to `target/cleanup/<run>/preserved/` (and counted) before any state change, plus the local state file and the run's logs.
3. [x] H3: `terraform apply` in `deploy.sh`, `rollback.sh` and `cleanup.sh` is deliberately not under a timeout (a killed apply leaves resources half-created); every AWS CLI call (120 s, `-k 30`), the ECS waiter (1200 s), `terraform plan` (1800 s), docker push and build, sbt and every `check.sh` step are bounded.
4. [x] H4: after the commit, `scripts/package.sh` (no `--allow-dirty`) and `scripts/check.sh` from a fresh `git clone`; the orchestrator archives the manifest, SHA256SUMS and the check summary.
5. [x] H5: the plan record masks the account as `********<last 4>`; that meets "target account" without printing an account ID.
6. [x] H6: the dataset DTD/XSD checks (`--xml-checks`, network) stay NOT-RUN inside `check.sh`.
7. [x] H7: plan and apply text on my terminal, in gitignored `target/` logs and in AWS CLI error text can contain the account ID and budget e-mail addresses; only `archive-evidence.sh` output is redacted.
8. [x] H8: committed evidence logs keep absolute local paths with my macOS user name (as in Phases 10-12).
9. [x] The plan-JSON-in-text exclusion in `archive-evidence.sh` is a heuristic (plain `terraform show` text is not caught; prose that contains `"prior_state":` is excluded, fail closed).
10. [x] The Phase 13b gap stays open (D1): no AWS SDK, Anthropic or Voyage client and a stub `SecretsManagerTokenSource`, so the deployed smoke test cannot pass until Phase 13b; no batch image (build-engineer, Phase 13b).

## Follow-ups (owner)
- Phase 13b (D1): live clients and approval records for the AWS SDK libraries (service-engineer, rag-engineer, storage-engineer, domain-engineer, build-engineer; human approval records).
- Real experiment manifests (experiment-engineer, Phase 15); first real `archive-evidence.sh --upload` (Phase 14).
- Demonstration script that uses these scripts (documentation-engineer, Phase 17).

## Process notes accepted
- [x] Three subagent Bash calls stalled 15-60 minutes on permission prompts nobody could answer overnight; the orchestrator stopped and resumed each agent, ran the same read-only command itself, and changed no permission setting.
- [x] Guard blocks recorded verbatim in the reports and not worked around (heredoc edits containing apply wording or "credentials" redone with Edit; territory blocks on helper scripts; reviewer allowlist blocks).

## Manual changes made
- None. (Edit if you changed anything by hand.)

## Remaining risks
- Nothing is deployed: every AWS-facing behaviour is shown offline against fakes and the mock provider, not on AWS.
- The macOS `/usr/bin/timeout` and bash 3.2 are the only tested platform; GNU coreutils behaviour is shown by reading only.

## Commit
- One commit, staged by path (`drafts/commit-plan.md`), then I record the hash in `commit.txt`.

Accepted commit: `f0a1f849406101f00b9a56e4d81f97ee2514a584` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
