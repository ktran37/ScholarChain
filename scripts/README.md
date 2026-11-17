# ScholarChain scripts

Owner: `infra-engineer` (decision D11). These scripts are the repository's reproducibility interface: validation, packaging, Terraform planning, deployment, rollback, smoke testing, bounded pipeline and batch runs, experiments, evidence archiving and cleanup. There is no CI server (decision D8); the scripts are what a grader runs. Every `--help` prints the script's header, which is the authoritative description. This file summarises the headers and adds the cross-cutting rules.

Phase 13 cost rule (decision D2): $0 AWS. In Phase 13 only `check.sh`, `package.sh` and `test/smoke-local.sh` run for real, on a workstation. The human runs `plan.sh` in review-only mode under the read-only role. Every other script, `run-experiment.sh` and `archive-evidence.sh` included, is shown by its offline test against the fakes in `scripts/test/fakes/` (temporary repositories, fixture manifest and fixture evidence) and through its refusal paths; neither of those two has had a real run on this repository's own evidence. The "Shown" line in each section says which is which.

## Conventions (every script)

- Bash strict mode (`set -euo pipefail`), no prompts, `--help`. The scripts run on bash 3.2 (the macOS default) and later.
- Greppable step markers: `::step:: <name>`, then `::ok:: <what>`, `::note:: <what>` or `::fail:: <why>`. `check.sh` also prints one `check.sh: <step> PASSED|FAILED|SKIPPED` line per step.
- Explicit exit codes, listed in each section and in each `--help`.
- Timeouts on every cloud call: `lib/common.sh` `aws_t`, `awsd` (120 s), `awsd_wait` (1200 s), `tf_plan_t` (1800 s); `run-bounded-pipeline.sh` and `run-bounded-spark.sh` wrap every AWS CLI call in their own `aws` function (120 s, or 2400 s for `aws emr wait`). `terraform apply` is not interrupted on purpose: a killed apply leaves resources half-created. A timeout fails the call (exit 124, or 137 when the KILL was needed). Every client-side `timeout` sends KILL 30 s after the TERM (`-k 30`). Only AWS CLI calls keep `--foreground` (`aws_t`, `awsd`, `awsd_wait`, the EMR scripts' `aws` functions, the S3 copies of `cleanup.sh` and `archive-evidence.sh`): a profile that assumes a role with MFA makes the CLI read the code from the terminal. Every other long-running tool (sbt, terraform plan, docker build and push, and every one of the 13 `check.sh` steps, each with the bound stated in its header; the four shell-code steps json-config, shell-syntax, shell-lint and terraform-fmt run as one bounded process each, `check.sh --in-step <step>`, P13-R2-02) runs under `lib/common.sh` `run_timed`, without `--foreground`: the command and its children (java under the sbt launcher) form one process group that is signalled together, and Ctrl-C is forwarded to it. The server-side EMR step bounds keep their own grace period (`timeout --kill-after=<60 or 120>`; the Spark fetch-config step now has one too).
- No retries except where the AWS CLI's own retry mode retries a throttled request. Writes (start-execution, push, apply, upload, an experiment command) are never retried.
- No secret or token in source or output, and no account ID or e-mail address in source or in the evidence archive. Tokens go from their source straight into a mode-600 file and never appear on a command line or in a log. `plan.sh` masks the account to its last four digits in its own lines and in the plan record. `archive-evidence.sh` redacts account IDs, AWS unique IDs and e-mail addresses, and never copies plan or state JSON or files that are not text. Residual (P13-R1-02, a human decision): the full plan and apply text that `plan.sh`, `deploy.sh`, `rollback.sh` and `cleanup.sh` print on purpose (P12-R1-12), on the terminal and in their gitignored logs under `target/` (`*.plan.log`, `plan.txt`, `apply.log`, the cleanup plan logs), and AWS CLI error text, can contain the account ID (in ARNs) and the budget alert e-mail addresses (the `aws_sns_topic_subscription.email` resource addresses). Only the archive is redacted; do not paste those logs elsewhere.
- Environments: `--env` is required where an AWS environment is involved, and only `course` is known (`lib/common.sh` `SC_KNOWN_ENVS`). An unknown environment is refused.
- Human approval: every script that changes AWS needs a human-written, git-tracked, unmodified approval record `docs/agent-runs/<phase>/human-gate*.md` (the guard denies agents writes to that name), with ONE documented exception (P13-R2-01, the human's decision of 2026-11-17): `archive-evidence.sh --upload` needs no record. It only adds objects under a new `evidence/` prefix of the reports bucket, refuses a prefix that already holds an object (evidence is never overwritten), needs `--profile`, and is unused in Phase 13 (override O5). The script checks the record's `key: value` lines, each exactly once. No agent writes a record.
- Generated output goes to gitignored `target/` (and `build/` for the Phase 4 and 6 EMR scripts). Nothing is written elsewhere except the `--out` of `archive-evidence.sh`.

## Clean checkout

Prerequisites (versions used in Phase 13 on macOS 27, arm64):

| Tool | Version used | Needed by |
|---|---|---|
| bash | 3.2.57 (any 3.2 or later) | every script |
| git | any recent | every script |
| jq | 1.7.1 | every script |
| perl | 5.34 | every script that uses `lib/common.sh` `run_timed` (`check.sh`, `package.sh`, `deploy.sh`, and `plan.sh`, `rollback.sh`, `cleanup.sh` through `tf_plan_t`: it restores INT and QUIT for the timed command), `archive-evidence.sh`, `test/smoke-local.sh`, `test/mutants.sh` |
| timeout | macOS `/usr/bin/timeout` or GNU coreutils | every script that calls a cloud API or a long-running tool |
| curl | 8.7 | `smoke-test.sh`, `test/smoke-local.sh` (`check.sh` step smoke-local) |
| Java | 17 (17.0.20.1) | sbt, `test/smoke-local.sh` |
| sbt | 1.12.15 (`project/build.properties`) | `check.sh`, `package.sh` |
| python3 | 3.x | `check.sh` step datasets (`datasets/scripts/validate_manifest.py`) |
| shellcheck | 0.11.0 | `check.sh` step shell-lint |
| Terraform | 1.16.5 | `check.sh`, `plan.sh`, `deploy.sh`, `rollback.sh`, `cleanup.sh` |
| trivy | 0.76.2 | `check.sh` step trivy |
| Docker | 29.1.3 (daemon running) | `package.sh` |
| AWS CLI v2 | (live runs only) | `plan.sh`, `deploy.sh`, `rollback.sh`, `smoke-test.sh --env`, `run-*.sh --execute`, `cleanup.sh`, `archive-evidence.sh --upload` |

Then, from the repository root:

```bash
scripts/check.sh      # every non-cloud gate; last line "check.sh: ALL GATES PASSED (13 steps; ...)"
scripts/package.sh    # jars, services image and manifest of HEAD under target/package/<sha>/ (clean tree)
```

`check.sh` needs network only for sbt dependency resolution and `terraform init` (the pinned provider). `package.sh` also needs what `docker build` fetches (the pinned base image). Neither calls AWS.

## Review-only plan (the human, Phase 13)

The only AWS use in Phase 13. The human runs it in their own terminal under the read-only role (`infra/terraform/README.md`, "Running a plan"):

```bash
eval "$(aws configure export-credentials --profile scholarchain-readonly --format env)"
AWS_REGION=us-east-1 scripts/plan.sh --env course --review-only
```

`--review-only` is needed while the tree is dirty; from a clean commit, omit it. The plan is never applied. Keep the printed `plan sha256` and the plan record `target/plans/course/<...>.plan-record.json`. Run `scripts/archive-evidence.sh --out docs/agent-runs/phase-13/verification/evidence-<UTC>/` afterwards to archive the plan checksum and summary.

## Scripts

### check.sh

- Purpose: every non-cloud gate, in order, stopping at the first failure (decision D3). Steps: agent-files, json-config, shell-syntax, shell-lint (the hooks at severity warning: they have info-level findings, which belong to factory-engineer), sbt-check, smoke-local (`test/smoke-local.sh --build`), datasets, terraform-fmt, terraform-init (`-backend=false -lockfile=readonly`), terraform-validate, terraform-test (offline mock provider), trivy (`config --exit-code 1 --skip-check-update`), script-tests (`test/run-all.sh`).
- Command line: `scripts/check.sh [--skip <step>]... | [--only <step>]... | --list | --help` (`--in-step <step>` is internal: the runner's bounded process for a shell-code step).
- Timeouts: every step is bounded (sbt-check 5400 s, smoke-local 2400 s, terraform-test and script-tests 1800 s, terraform-init 900 s, every other step 600 s); a timeout is a failed gate (P13-R2-02).
- Environment variables: none.
- Human approval: none (no AWS, no apply).
- Evidence: `target/check/<UTC>/NN-<step>.log`, `summary.txt`, and the smoke evidence in `target/check/<UTC>/smoke-local/`. The datasets step fails when `datasets/scripts/validate_manifest.py` is tracked at HEAD but missing on disk (P13-R1-06).
- Exit codes: 0 all gates passed (full run only); 1 a gate failed (the run stopped there); 2 usage error; 3 partial run (a step was skipped; never a pass).
- Rollback: not applicable (read-only apart from logs; sbt check itself records the test marker by design).
- Shown offline: `test/test-check.sh` (fakes and stubs; every step's failure stops the run, partial mode exits 3). Real runs: partial runs in P13-WO-01 and -02; the full run of record is the orchestrator's P13-WO-04d, archived at `docs/agent-runs/phase-13/verification/p13-wo-04d/`.

### package.sh

- Purpose: build the Hadoop, Spark and services assembly jars and the services image of one commit, tagged with the full Git SHA, with a manifest and checksums (decision D4). The batch image is Phase 13b's (override O3).
- Command line: `scripts/package.sh [--source-sha <40-hex>] [--platform linux/arm64|linux/amd64] [--allow-dirty]`
- Environment variables (optional): `SC_PACKAGE_SBT_TIMEOUT`, `SC_PACKAGE_DOCKER_TIMEOUT`.
- Human approval: none (local only, no push).
- Evidence: `target/package/<tag>/manifest.json` (commit, dirty flag, UTC time, tool versions, each jar with size and sha256, image tag and local image ID), `SHA256SUMS`, `jars/`, `sbt.log`, `docker-build.log`.
- Exit codes: 0 built; 1 refused or failed (no package directory left).
- Rollback: not applicable; rebuilding a tag replaces `target/package/<tag>/`.
- Shown offline: `test/test-package.sh`. Real run: P13-WO-01 (`--allow-dirty`); a clean-commit run can only come after the human's Phase 13 commit (agents do not commit; `run-status.md` item H4).

### plan.sh

- Purpose: a non-destructive Terraform plan for one environment, saved to a file, shown in full and summarised. It never applies (README work order item 3).
- Command line: `scripts/plan.sh --env course [--image-tag <40-hex>] [--bootstrap] [--destroy] [--review-only] [--var-file <x>.local.tfvars] [--out-dir <dir>]`
- Environment variables: the caller's standard AWS environment (`AWS_PROFILE` or exported session variables, `AWS_REGION`). Refused: `TF_VAR_*`, `TF_CLI_ARGS*`, `TF_WORKSPACE`, `TF_CLI_CONFIG_FILE`, `TERRAFORM_CONFIG`, `TF_DATA_DIR`.
- Human approval: none to plan. The caller must be the `ScholarChainReadOnly` role.
- Evidence: `target/plans/<env>/<env>-<sha12>-<kind>-<UTC>.tfplan`, `.plan.json`, `.plan.log` (full plan text), `.init.log`, and `.plan-record.json` (schema `plan-record-v1`: plan file and sha256, git-sha, HEAD, tree state, target account masked to `********<last 4>`, Region, counts of create, update, replace, delete and import, destructive and scale-down counts, IAM changes and stateful-resource changes with addresses and actions, `applied: false`).
- Exit codes: 0 plan written, nothing applied; 1 refused or failed.
- Rollback: not applicable (no change is made).
- Shown offline: `test/test-plan.sh`. Needs a live run: the human's review-only plan above.

### deploy.sh

- Purpose: apply ONE reviewed plan file and verify the deployed revision (README work order item 4). It is executed by the human or by deploy-engineer, never by another agent.
- Command line: `scripts/deploy.sh --env course --plan-file <x>.tfplan --approval-record docs/agent-runs/<phase>/human-gate-deploy-<...>.md [--push-image [--package-manifest target/package/<sha>/manifest.json]] [--skip-smoke] [--deployer-profile <profile>] [--report-dir <dir>] [--execute]` (a dry run without `--execute`).
- Environment variables: the human's own AWS credentials for Terraform; `--deployer-profile` names the AWS CLI profile of the deployment role for the non-Terraform calls. The same Terraform inputs as `plan.sh` are refused.
- Human approval: the record keys `approval: deploy`, `environment`, `git-sha`, `plan-sha256`, `allow-destructive`, `allow-scale-down`, `estimated-cost-usd`, `max-cost-usd`. The record must quote the plan file's sha256, and the commit must be HEAD or differ from HEAD only under `docs/agent-runs/`.
- Evidence: `target/deployments/<env>-<UTC>/deployment.json` (environment, Region, plan kind, git-sha, HEAD, plan sha256, task-definition revision, ECR image digest of the immutable tag, record path, package manifest and local image ID), `plan.json`, `plan.txt`, `init.log`, `apply.log`.
- Exit codes: 0 dry run passed or deployment recorded; 1 refused or failed.
- Rollback: `scripts/rollback.sh` (below). The ECS deployment circuit breaker rolls back a failed deployment itself.
- Shown offline: `test/test-deploy.sh` (dirty tree, checksum, record, destructive, scale-down, dirty package, image-ID and image-label refusals, the full execute path against fakes). Before a push the local image's own labels must say `org.scholarchain.dirty=false` and `org.opencontainers.image.revision=<git-sha>` (P13-R1-11; labels can be forged by whoever controls the local Docker daemon, so this is a consistency check, not a signature). Needs a live run: Phase 14.

### rollback.sh

- Purpose: roll the ECS service back to an earlier Git-SHA image.
- Command line: `scripts/rollback.sh --env course --to-sha <40-hex> --approval-record docs/agent-runs/<phase>/human-gate-rollback-<...>.md [--var-file <x>.local.tfvars] [--skip-smoke] [--deployer-profile <profile>] [--report-dir <dir>] [--execute]`
- Environment variables: as `deploy.sh`.
- Human approval: the record keys `approval: rollback`, `environment`, `target-sha`, `estimated-cost-usd`, `max-cost-usd`. It runs only from deploy-engineer (default) or incident-responder (during an OPEN incident).
- Evidence: `target/rollbacks/<env>-<UTC>/rollback.json` (target SHA, previous image tag, HEAD, task definition, image digest, record), the plans and logs.
- Exit codes: 0 dry run passed or rollback recorded; 1 refused or failed.
- Rollback: roll forward with `plan.sh` and `deploy.sh`.
- Shown offline: `test/test-rollback.sh` and the offline `terraform test` (`image_tag_change.tftest.hcl`: no-drift plan, then the eight image-tag changes). Needs a live run: Phase 14; the first real rollback must start with an empty no-drift plan.

### smoke-test.sh

- Purpose: health, readiness, a bounded collaboration query, evidence for one returned claim, an Idempotency-Key replay and the 401 error path (README work order item 5). There are two targets:
  - deployed: `scripts/smoke-test.sh --env course [--secret-id <arn>] [--deployer-profile <profile>] [--base-url https://<id>.cloudfront.net] [--max-seconds 20] [--report-dir <dir>]`. The token is read from Secrets Manager; step 0 checks the CloudFront HTTP-to-HTTPS redirect.
  - local (decision D10): `scripts/smoke-test.sh --local-base-url http://127.0.0.1:<port> --local-token-file <copy of api-token.example outside the repository>`, without AWS or Terraform. Step 0 is SKIPPED.
  - query options (both targets): `--question`, `--year-from`, `--year-to`, `--topic` (repeatable), `--no-topic`. Retrieval is always bounded (graphLimit 10, vectorLimit 5, maxPathDepth 2).
- Environment variables: none beyond the AWS environment of the deployed target.
- Human approval: none (it is read-only apart from the query itself).
- Evidence: `target/smoke/<target>-<UTC>/` (every response body and header file, with Authorization redacted).
- Exit codes: 0 every check passed; 1 a check failed or an input was refused.
- Rollback: not applicable.
- Shown offline: `test/test-smoke-test.sh` (a fake service that enforces the `QueryCommand.scala` request contract; token never on argv, in output or in the report; every refusal). Real run against the real services process: `test/smoke-local.sh` below. The deployed run cannot pass until the `SecretsManagerTokenSource` stub is implemented (Phase 12 condition 8; Phase 13b); its live run is Phase 14 (override O2).

### test/smoke-local.sh

- Purpose: the local smoke test (decision D10). It starts the REAL services assembly in `SCHOLARCHAIN_SERVICES_MODE=local` on 127.0.0.1 (ephemeral port, shipped fixtures, `env -i`), with a throw-away token file outside the repository, and runs `smoke-test.sh` against it. It always stops the process (trap; TERM, then KILL after 15 s), bounds every wait, and fails if the token appears in any evidence file. It is not run by `run-all.sh` (it needs a JVM and the jar); `check.sh` runs it as the step smoke-local.
- Command line: `scripts/test/smoke-local.sh [--jar <jar> | --build] [--report-dir <dir>] [--question <q> --year-from <y> --year-to <y>] [--start-timeout <s>]`. Default question: "Who are the coauthors of Randal E. Bryant between 1996 and 2009?" (in the fixtures).
- Environment variables: none (`JAVA_HOME` is passed through when set).
- Human approval: none.
- Evidence: `<report dir>/server.log` (the service's JSON log: fixture_load with rule, runId, sourceVersion and counts), `smoke-test.out`, `responses/`, `smoke-local.json` (jar path and sha256, package tag, HEAD, tree state, fixture provenance, query, UTC times, result).
- Exit codes: 0 passed; 1 the service did not start or become ready, the smoke test failed, or the token leaked; 2 usage error; 4 prerequisite missing (no jar, java or perl).
- Rollback: not applicable.
- Shown: offline, nothing (it needs a JVM and the jar). The run of record of the current script is the smoke-local step (`--build`) of the full `check.sh` run in P13-WO-04d, whose evidence is in that run's `target/check/<UTC>/smoke-local/`, archived at `docs/agent-runs/phase-13/verification/p13-wo-04d/`; the orchestrator cites it. The earlier P13-WO-02 run used a previous version of this script.

### run-bounded-pipeline.sh

- Purpose: the bounded Hadoop (and optionally Spark) pipeline run (README work order item 6). Engines: `direct` (Phase 4: the script creates and polls one auto-terminating EMR cluster) and `workflow` (Phase 12: one execution of the Terraform-defined Step Functions state machine, polled read-only).
- Command line: `scripts/run-bounded-pipeline.sh [--engine direct|workflow] --env <env> --snapshot <id> [--attempt n] [--max-instances n] [--max-minutes n] [--instance-type t] [--report-dir d] [--execute --approval-record docs/agent-runs/<phase>/human-gate-<...>.md]` (a dry run by default).
- Environment variables: direct `SC_ARTIFACT_BUCKET`, `SC_EMR_SERVICE_ROLE`, `SC_EMR_INSTANCE_PROFILE`, `SC_EMR_SUBNET_ID`, `SC_EMR_LOG_URI`, `SC_AWS_REGION` (or `AWS_REGION`), optional `SC_S3_PREFIX`, `SC_EMR_RELEASE`, `SC_EMR_SECURITY_CONFIG`, `SC_HADOOP_JAR_KEY`; workflow `SC_PIPELINE_STATE_MACHINE_ARN`, `SC_ARTIFACT_BUCKET`, `SC_EMR_INSTANCE_TYPE`, `SC_EMR_MAX_NODES`, `SC_PIPELINE_MAX_SECONDS`, `SC_AWS_REGION`.
- Human approval: the record keys `approval: bounded-pipeline-run`, `environment`, `max-instances`, `max-minutes`, `instance-type`, `estimated-cost-usd`, `max-cost-usd` (and `engine: workflow`).
- Evidence: `build/bounded-run-report/<env>-<UTC>/run-summary.json`. The workflow summary holds engine, gitSha, environment, Region, state machine, dataset snapshot, attempt, configuration (instance type, nodes, minutes, execution timeout, steps, jar keys, input file), run IDs (execution ARN, Hadoop run ID), outputs (output root, Hadoop run URI, manifest) and the execution status. Also `execution-input.json`, `execution.json` and `_run-manifest.json`. The direct summary holds gitSha, snapshot, run ID, cluster ID, output URI, Region, bounds and the jar object, plus `counters.json`.
- Exit codes: 0 dry run or SUCCEEDED; 1 refused or failed.
- Rollback: not applicable. Nothing is deleted or overwritten; a new attempt writes a new output root. The state machine (or the script's trap) terminates the cluster.
- Shown offline: `emr/test-run-bounded-pipeline.sh`, `emr/test-run-bounded-pipeline-workflow.sh` (including the item 6 fields and that every AWS call runs under timeout), `emr/test-timeout-cleanup.sh`. Needs a live run: Phase 14 or later, under a human cost approval.

### run-bounded-spark.sh

- Purpose: the bounded EMR run of the Phase 6 Spark analytics (direct engine).
- Command line: see `--help` (all bounds are required options; a dry run by default).
- Human approval: exactly `docs/agent-runs/phase-06/human-gate-emr-spark-run.md`, with the account, Region, environment, instance and cost bounds.
- Evidence: `build/bounded-spark-report/<env>-<UTC>/` (`run-summary.json`, the plan, the manifests).
- Exit codes: 0 dry run or SUCCEEDED; 1 refused or failed.
- Shown offline: `emr/test-run-bounded-spark.sh` (including the AWS call timeouts).

### run-batch-task.sh

- Purpose: one bounded one-off Fargate task (loader, embedding, entity-resolution) through the batch-task state machine. The bound is enforced server-side.
- Command line: `scripts/run-batch-task.sh --env course --family <f> --command-json '<argv JSON>' [--max-minutes 30] [--deployer-profile <profile>] [--report-dir <dir>] [--approval-record docs/agent-runs/<phase>/human-gate-batch-<...>.md --execute]`
- Human approval: a record named `docs/agent-runs/<phase>/human-gate-batch-<...>.md` (the name its `--help` uses; the script accepts any git-tracked, unmodified `docs/agent-runs/**/human-gate*.md`, as every record check in `lib/common.sh` `check_record_file` does), with the keys `approval: batch-task`, `environment`, `task-definition`, `command-sha256`, `attempt`, `max-minutes`, `estimated-cost-usd`, `max-cost-usd`.
- Evidence: `target/batch-tasks/<env>-<family>-<UTC>/batch-task.json`.
- Exit codes: 0 dry run or SUCCEEDED; 1 refused or failed.
- Shown offline: `test/test-run-batch-task.sh`. Needs a live run: Phase 14 or later.

### run-experiment.sh

- Purpose: run ONE approved experiment manifest, once, under its bounds (decision D5; README work order item 7). Phase 13 ships the runner, the schema `experiment-manifest.schema.json` (validated by `lib/json-schema-subset.jq`, jq only) and a test fixture. Real manifests are experiment-engineer's in Phase 15 (override O4).
- Command line: `scripts/run-experiment.sh --manifest <repo-relative manifest.json> --approval-record docs/agent-runs/<phase>/human-gate-experiment-<id>.md [--report-dir <dir>] [--execute]` (a dry run by default).
- Manifest (all fields required): `schemaVersion`, `id`, `description`, `region`, `costBoundUsd` (0 < x <= 25), `wallClockBoundSeconds`, `maxTotalQueries` (the LLM-cost bound at 50 and 100 clients), `resourceLimits` (with `maxClients` 1..100), `command` (argv), `metricLocations`, `outputDir` (under `target/` or `experiments/`; must be new or empty).
- Environment variables: none needed. The command receives `SC_EXPERIMENT_ID`, `SC_EXPERIMENT_OUTPUT_DIR`, `SC_EXPERIMENT_MAX_TOTAL_QUERIES`, `SC_EXPERIMENT_MAX_CLIENTS`, `SC_EXPERIMENT_WALL_CLOCK_SECONDS`, `SC_EXPERIMENT_COST_BOUND_USD`, `SC_EXPERIMENT_REGION` and `AWS_REGION`.
- Human approval: a clean tree, the manifest committed at HEAD, and the record keys `approval: experiment`, `experiment-id`, `manifest`, `manifest-sha256` (of the manifest blob at HEAD), `git-sha` (HEAD, or an ancestor that differs from HEAD only under `docs/agent-runs/`) and `max-cost-usd` (at least `costBoundUsd`).
- Evidence: `target/experiments/<id>/<UTC>/run-record.json` (schema `experiment-run-v1`: commit, manifest path and sha256, record path and sha256, Region, bounds, resource limits, command, UTC start and end, elapsed time, exit code, timeout flag, reported totalQueries and whether the bound held, `retried: false`, metric and output locations, status), `command.log`, `manifest.json`.
- Exit codes: 0 dry run passed or the command succeeded within every bound; 1 refused (nothing run); 2 usage error; 3 the command failed; 4 wall-clock timeout; 5 the query count is missing or above the bound.
- Rollback: not applicable. The command runs once and is never retried; raw results are never overwritten.
- Shown offline: `test/test-run-experiment.sh` (each refusal condition, the run record, exit codes 3, 4 and 5, no retry; a fixture manifest and approval record in a temporary repository). No dry run on this repository yet (there is no real manifest until Phase 15). Needs a live run: Phase 15.

### archive-evidence.sh

- Purpose: gather the evidence of a run into one versioned, checksummed, redacted directory (decision D6; README work order item 8). It collects test reports, the plan checksum and plan record, package manifests and image IDs, deployment, rollback and cleanup records, run manifests (pipeline, batch, experiment), experiment outputs, CloudWatch metric exports (`--metrics`) and release metadata.
- Command line: `scripts/archive-evidence.sh --out <new or empty dir> [--metrics <file>]... [--upload s3://<reports bucket>/evidence/<path>/ --profile <profile>]`. The documented `--out` is `docs/agent-runs/<phase>/verification/evidence-<UTC>/`, assembled by the orchestrator or the human.
- Environment variables: none. `--upload` uses the named AWS CLI profile.
- Human approval: none locally, and none for `--upload` either: it is the one documented exception to the approval-record rule under Conventions (P13-R2-01). `--upload` only adds objects under a new `evidence/` prefix of the reports bucket (the prefix `cleanup.sh` preserves), refuses a non-empty prefix, needs `--profile`, and is used from Phase 14 on (unused in Phase 13, override O5).
- Evidence: `<out>/INDEX.md` (source, destination, sha256, redaction count and e-mail redaction count of each file; checksum-only plan files; absent items; excluded files with their rule) and `<out>/SHA256SUMS`. It never copies state (`*.tfstate*`), plan files, plan JSON by name (`*.plan.json`, `*.tfplan.json`, `plan.json`, `no-drift.json`: the files that `deploy.sh`, `plan.sh`, `rollback.sh` and `cleanup.sh` write), plan or state JSON under any other name (by content: `format_version` with `prior_state`, `planned_values` or `values`; or `terraform_version`, `lineage` and `resources`), a text file such as a log that holds `terraform show -json` output next to other lines (it contains `"prior_state"`, or `"format_version"` together with `"resource_changes"`, as JSON keys, followed by `:`; a log that only names these keys in prose, with no colon after them, is gathered; P13-R2-05, P13-R3-01), `.env*`, token, key, secret or credential files, `.terraform/` contents, symlinks, or files that are not text (compressed or archive names such as `*.gz`, and any file with a NUL byte anywhere, the whole file being read, P13-R2-05: listed as "not redactable" with their sha256, for a human to review and archive by hand; excluded rather than decompressed, so the archive holds only bytes the redaction read as text). It redacts 12-digit account IDs (keeping AWS's public ELB account 127311923021 and the documentation example 111122223333), AROA, AIDA, AKIA and ASIA IDs, and e-mail addresses (`<EMAIL>`), in contents and destination paths.
- Exit codes: 0 archived (and uploaded); 1 refused or failed; 2 usage error; 3 the local archive is complete but the upload was refused (a non-empty prefix) or failed.
- Rollback: not applicable. A non-empty `--out` or S3 prefix is refused, never overwritten.
- Shown offline: `test/test-archive-evidence.sh` (fixture evidence in a temporary repository: redaction of account IDs, unique IDs and e-mail addresses, every exclusion rule, absent items, `--upload` against the fake aws). Not yet run on this repository's own evidence. Needs a live run: `--upload`, Phase 14.

### cleanup.sh

- Purpose: explicit course-environment teardown, run by a human only. List mode by default.
- Command line: `scripts/cleanup.sh --env course` (list mode); `scripts/cleanup.sh --env course --execute --approval-record docs/agent-runs/<phase>/human-gate-cleanup-<...>.md`.
- Human approval: the Phase 12 record (`approval: cleanup`, `environment`, the destroy count it signed, and the other keys in `--help`).
- Kept (decision D7): the local Terraform state; `s3://<reports bucket>/evidence/` and `log-exports/` (downloaded to `target/cleanup/<run>/preserved/` and counted before any change; the count reads the JSON key list, so keys with spaces count once, and folder markers, keys ending in `/`, count neither as objects nor as files, P13-R1-09); the run's own logs; the hand-made read-only role.
- Removed: exactly the DESTROY list printed by list mode.
- Exit codes: 0 listed or cleaned; 1 refused or failed.
- Rollback: none. Teardown destroys data. Rebuilding is `plan.sh` plus `deploy.sh` from the bootstrap step.
- Shown offline: `test/test-cleanup.sh`. Needs a live run: the final teardown.

### Test tooling

- `test/run-all.sh [log dir]`: every offline test (`scripts/test/test-*.sh`, `scripts/emr/test-*.sh`). It is sbt-free and network-free. Exit 0 when none fail.
- `test/mutants.sh [--log-dir <dir>] [<test file>...]`: the mutation runs of P13-WO-01, P13-WO-02, P13-REPAIR-01, P13-REPAIR-02 and P13-REPAIR-04. Each mutant is a literal one-place change in a copy of `scripts/` (or, for the two `terraform test` mutants, of `infra/terraform/envs/course/tests/image_tag_change.tftest.hcl` in a copy of `infra/terraform`), run against the guarding test. Exit 0 when every baseline passes and every mutant is killed. It is not part of `run-all.sh` or `check.sh` (it reruns the tests once per mutant).
- `test/test-doc-citations.sh` (run by `run-all.sh`): every row of the deployment-role least-privilege table in `infra/terraform/README.md` cites a script step or function and the call text, and the call text occurs inside that step or function (P13-R1-04), so the table cannot drift silently.
- `test/lib.sh`, `test/fakes/` (aws, terraform, curl, docker, sbt, sleep): the harness. The fakes never call the real tools.
- `emr/fetch-dtd.sh`: the EMR bootstrap action of the Phase 4 pipeline (fetches the pinned DBLP DTD on the cluster).

## README Phase 13 work order and gate mapping

| README Phase 13 item | Script | Offline test (and real run) |
|---|---|---|
| 1. check.sh: constitution and JSON, hooks, scalafmt, Test/compile, test, contract and schema validation, shell syntax, Terraform fmt and validate, nonzero on failure | `check.sh` (sbt-check covers scalafmt, Test/compile and test, override O7) | `test/test-check.sh`; partial real runs P13-WO-01 and -02; full run P13-WO-04d |
| 2. package.sh: Hadoop and Spark artifacts, service images, checksums and SHA tags | `package.sh` | `test/test-package.sh`; real run P13-WO-01 |
| 3. plan.sh: plan file, checksum, commit SHA, account and Region, add/change/destroy, IAM and stateful summary, never applies | `plan.sh` (plan record), `lib/common.sh` `plan_summary`, `plan_sensitive_changes` | `test/test-plan.sh`; the human's review-only plan |
| 4. deploy.sh: refuses a dirty tree, approved checksum, documented path, image digests and revisions | `deploy.sh` | `test/test-deploy.sh` |
| 5. smoke-test.sh: health, readiness, bounded query, evidence, idempotency, error path | `smoke-test.sh`, `test/smoke-local.sh` | `test/test-smoke-test.sh`; real local run: the smoke-local step of the full `check.sh` run, P13-WO-04d |
| 6. run-bounded-pipeline.sh: snapshot, run IDs, configuration, output locations | `run-bounded-pipeline.sh` | `emr/test-run-bounded-pipeline-workflow.sh`, `emr/test-run-bounded-pipeline.sh` |
| 7. run-experiment.sh: approved manifests only; commit, limits, times, Region, metric locations | `run-experiment.sh`, `experiment-manifest.schema.json`, `lib/json-schema-subset.jq` | `test/test-run-experiment.sh` |
| 8. archive-evidence.sh: test reports, plan checksum, image digests, run manifests, metric exports, experiment outputs, release metadata | `archive-evidence.sh` | `test/test-archive-evidence.sh` |
| 9. cleanup.sh: lists targets, human confirmation, preserve policy | `cleanup.sh` | `test/test-cleanup.sh` |
| Strict mode | every script (`set -euo pipefail`) | `check.sh` shell-syntax and shell-lint |
| No secrets in source or output | token handling in `smoke-test.sh` and `test/smoke-local.sh`; redaction in `archive-evidence.sh`; masked account in `plan.sh` | `test/test-smoke-test.sh`, `test/test-archive-evidence.sh`, `test/test-plan.sh` |
| Timeouts on cloud operations | `lib/common.sh` wrappers and `run_timed`; the `aws` wrappers of `run-bounded-pipeline.sh` and `run-bounded-spark.sh` | `test/test-common.sh` (including a real `run_timed` that stops a child and forwards TERM), `test/test-deploy.sh`, `test/test-check.sh`, `emr/test-run-bounded-pipeline-workflow.sh`, `emr/test-run-bounded-spark.sh` |
| Retry only safe idempotent actions | no script retries a write | `test/test-run-experiment.sh` (no retry), `test/test-archive-evidence.sh` (upload not retried), `test/test-run-batch-task.sh` |
| Greppable step markers, explicit exit codes | every script | every test file |
| Works from a clean checkout | "Clean checkout" above | `check.sh` full run of record (P13-WO-04d) |
| Gate: a clean checkout runs all non-cloud validation through the documented script | `check.sh` | P13-WO-04d |
| Gate: Terraform planning is reproducible and the plan checksum is archived | `plan.sh` (plan record), `archive-evidence.sh` (plans/plan-checksums.txt) | `test/test-plan.sh`, `test/test-archive-evidence.sh`; the human's review-only plan |
| Gate: deployment cannot proceed without the documented human approval | `deploy.sh`, `rollback.sh`, `cleanup.sh`, `run-*.sh --execute` | `test/test-deploy.sh`, `test/test-rollback.sh`, `test/test-cleanup.sh`, `test/test-run-experiment.sh`, `test/test-run-batch-task.sh` |
| Gate: smoke tests exercise a real bounded collaboration query | `test/smoke-local.sh` + `smoke-test.sh` (local, override O2) | the smoke-local step of the full `check.sh` run, P13-WO-04d; deployed run Phase 14 |
| Gate: the same scripts are used in the README reproduction instructions and the final demonstration | this file; the root README subsection (documentation-engineer, P13-WO-03) | review |
