# Phase 13 preparation (orchestrator draft)

Assembled by the orchestrator on 2026-11-17. A proposal for the human, not a gate claim. Nothing was run against AWS while it was being prepared.

**Human acceptance (2026-11-17, in chat, verbatim):** "accept all". Decisions 1-12 below are accepted as written; the start prompt at the end is the one to use.

## Work order

- `work-orders/prompt.md`: README "Phase 13: create reproducible build, deployment, and experiment automation", lines 1873-1954 at HEAD `a460bb8`, copied with `sed -n '1873,1954p' README.md`. sha256 `c173f7358295041d64dfa70e12e5fcdbbe62f9bdf9ce99c705aee6a607f276c9` (the file and the README range match).
- Owner: `infra-engineer` (`scripts/**`, optional `.github/workflows/**`). Review: `code-reviewer`. Gate: the human.

## Baseline

| Item | State |
|---|---|
| HEAD | `a460bb8` on `main` ("phase-12 human: record accepted commit hash"). Tree clean before this draft. Not pushed. |
| Phase 12 gate | ACCEPT WITH CONDITIONS (`phase-12/human-gate.md`). Nothing applied. Carries the follow-ups P12-R6-01 to -05 to Phase 13 (condition 9). |
| Scripts in place (Phase 12) | `plan.sh`, `deploy.sh` (builds and pushes the services image, `--execute`, `--skip-smoke`), `rollback.sh`, `smoke-test.sh`, `cleanup.sh`, `run-bounded-pipeline.sh`, `run-bounded-spark.sh`, `run-batch-task.sh`, `lib/common.sh`, `scripts/test/` (12 test files, fakes) |
| Scripts missing (required by the work order) | `check.sh`, `package.sh`, `run-experiment.sh`, `archive-evidence.sh` |
| `experiments/`, `load-tests/` | do not exist (experiment-engineer, Phase 15) |
| `.github/workflows/` | none |
| Host tools | Docker 29.1.3 (daemon NOT running), sbt 1.12.15, Terraform 1.16.5, shellcheck, trivy 0.76.2, jq 1.7.1, Java 17.0.20.1, `/usr/bin/timeout` |
| MCP this session | `aws-docs` connected; `aws-api`, `github`, `terraform` failed to connect (CONNECTION_CLOSED) |

## Gap that Phase 13 does not close: the deployed app has no live clients

Read from the source, 2026-11-17:

- No AWS SDK, Anthropic or Voyage client exists in any module. `project/Dependencies.scala` declares only Hadoop MapReduce client and Typesafe Config.
- `SecretsManagerTokenSource` is a stub that always fails (`modules/services/.../auth/Auth.scala:146`), so a deployed service stays not ready and every `/v1` route answers 503 (Phase 12 condition 8).
- The services composition defaults to `LocalLanguageModel` and the local hash embedder. The storage module has loaders and models, not Neptune, DynamoDB, S3 or S3 Vectors adapters.

So Phase 13 can write and test the automation, but `smoke-test.sh` cannot pass against AWS, and Phase 14 cannot deploy a working service, until this is built. The Phase 12 follow-ups already name the owners: service-engineer (token source, log events), rag-engineer (embedding worker, Anthropic and Voyage clients), domain-engineer (config fields), build-engineer (batch image), storage-engineer (`curated/entity-resolution/` prefix, live adapters, P11-R4-01).

A new AWS SDK module is a new library, so each one needs a human-written approval record `docs/agent-runs/<phase>/human-gate-library-<constant>[-<artifact>].md` (amendment A). Likely set (versions to be looked up on Maven Central when the records are written): AWS SDK for Java v2 `s3`, `dynamodb`, `secretsmanager`, `sqs`, `s3vectors`, `neptunedata`, one HTTP client module, under one constant `Versions.awsSdk`. Anthropic and Voyage can use the JDK `java.net.http` client, which needs no library.

## Decisions proposed (recommendation first)

1. **Scope.** Phase 13 stays as the work order says: infra-engineer automation only. The live-client work runs as a separate Phase 13b with its own work orders and gate, after Phase 13 and before Phase 14. (Alternative: fold it into Phase 13; that makes one very large phase with six owners.)
2. **Cost: $0 AWS.** No apply, no deploy, no pipeline or experiment run, no AWS writes. "Run every non-destructive script in the bounded non-production environment" is met offline: `check.sh` and `package.sh` run for real on this Mac; the human runs `plan.sh` review-only under `scholarchain-readonly` (as in Phase 12); the other scripts run against the fakes in `scripts/test/` and through their refusal paths. This is an override, recorded with its reason (nothing is deployed; $25 cap).
3. **`check.sh`.** One command that runs: `validate-agent-files.sh --all`; `jq` parse of `.claude/settings.json` and `.mcp.json`; `bash -n` and `shellcheck -x` on `scripts/**` and `.claude/hooks/*`; `sbt check` (compile, scalafmt check, all tests); dataset manifest and schema validation that already exist; `terraform fmt -check`, `init -backend=false -lockfile=readonly`, `validate`, and the offline `terraform test`; `trivy config`; `scripts/test/run-all.sh`. No network beyond what sbt and `terraform init` already fetch. Exit nonzero on the first failed gate, with greppable `STEP` markers. It never writes the test marker itself.
4. **`package.sh`.** Builds the Hadoop, Spark and services assembly jars and the services image locally (Docker must be running), tags by the Git SHA, refuses a dirty tree (a `--allow-dirty` build gets a `-dirty` tag that `deploy.sh` refuses), and writes a manifest with jar sha256s, image ID and tag to a gitignored output directory. No ECR push: pushing stays in `deploy.sh`. `deploy.sh --push-image` is changed to reuse `package.sh` so there is one build path. The batch image is added when build-engineer creates it (Phase 13b).
5. **`run-experiment.sh`.** Manifest-driven. It runs a manifest only when a human-written record `docs/agent-runs/<phase>/human-gate-experiment-<id>.md` exists and quotes the manifest's sha256 (the `human-gate*` name is guard-protected). The manifest states a cost bound, a wall-clock bound, a total-query cap (the LLM-cost risk at 50 and 100 clients), the Region and the metric locations. Phase 13 ships the runner and a schema with a fixture manifest under `scripts/test/`; the real manifests are experiment-engineer's in Phase 15.
6. **`archive-evidence.sh`.** `--out <dir>` is required; the documented location is `docs/agent-runs/<phase>/verification/evidence-<utc>/` (human-owned evidence the orchestrator may assemble). It gathers test reports, plan checksum, image digests, run manifests, experiment outputs and release metadata, redacts the account ID with perl (keeping AWS's public ELB account), and writes a sha256 index. Uploading to the reports bucket is an optional `--upload` that needs the deployment profile, so it is used from Phase 14 on.
7. **`cleanup.sh`.** Keep the Phase 12 confirmation mechanism; finalize the preserve list (local Terraform state, the reports bucket evidence prefix, final log exports) and say in `--help` what is kept.
8. **GitHub Actions: none.** The repository is not pushed and has no runner. The scripts are the interface.
9. **Phase 12 follow-ups P12-R6-01 to -05:** all five fixed by infra-engineer in Phase 13.
10. **Smoke test against a real query, offline.** Add a test that starts the services in `local` mode with fixtures on localhost and runs `smoke-test.sh` against it (health, readiness, a bounded collaboration query, evidence fetch, Idempotency-Key replay, one error path). The AWS run is Phase 14.
11. **README reproduction.** infra-engineer writes `scripts/README.md` (command lines, environment variables by name, approval points, evidence produced, rollback behaviour). documentation-engineer then adds a short root README subsection that points to those scripts, so the gate item "the same scripts are used in the README reproduction instructions" is met now, not in Phase 17.
12. **Review and commit.** code-reviewer rounds until APPROVE; a final `sbt check` and `scripts/check.sh` of record; one commit `phase-13 infra-engineer, documentation-engineer, code-reviewer: reproducible build, deployment and experiment automation`, staged by path; then the human's hash record.

## Draft start prompt (for a fresh session, after the human accepts the decisions)

```text
Start Phase 13 (reproducible build, deployment, and experiment automation). The work order is README.md "Phase 13: create reproducible build, deployment, and experiment automation" (lines 1873-1954), copied VERBATIM into docs/agent-runs/phase-13/work-orders/prompt.md (sha256 c173f735…276c9). Everything in it applies unless a decision below overrides it; record every override with its justification in docs/agent-runs/phase-13/run-status.md. $0 AWS: no terraform apply/destroy, no deploy, no pipeline or experiment run, no AWS writes; the only AWS use is a review-only plan.sh that I run myself under scholarchain-readonly.

Human decisions: 1-12 as written in docs/agent-runs/phase-13/drafts/preparation.md "Decisions proposed", accepted as written.

Deliverables: scripts/check.sh, package.sh, run-experiment.sh, archive-evidence.sh; updates to plan.sh, deploy.sh, smoke-test.sh, cleanup.sh for P12-R6-01..05 and decisions 4, 7, 10; offline tests for every script; scripts/README.md; the README subsection; code-reviewer APPROVE; green sbt check and scripts/check.sh of record; a gate proposal in drafts/ and a commit plan.
```
