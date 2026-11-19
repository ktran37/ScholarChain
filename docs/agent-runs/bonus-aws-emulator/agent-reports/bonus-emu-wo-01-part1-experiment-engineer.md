# BONUS-EMU-WO-01 Part 1: experiment-engineer final report

Saved by the orchestrator, 2026-11-19 (the agent cannot write outside `experiments/`). Orchestrator verification after hand-back: `bash experiments/aws-emulator/test/run-tests.sh` rerun, "194 passed, 0 failed"; `git status --short` shows only `docs/agent-runs/bonus-aws-emulator/` and `experiments/` untracked; spot check `experiments/aws-emulator/terraform/providers.tf:28` `allowed_account_ids = ["000000000000"]`, `versions.tf:21` `backend "local" {}` with the path passed at init.

---

STATUS: DONE

OWNER: experiment-engineer

WORK ORDER: BONUS-EMU-WO-01 Part 1, items 1-10 (README, pinned Dockerfile, Stage 1 Terraform root with rails R1 and R3, Stage 1 apply/inventory and IAM-probe scripts, Stage 3 C and F scripts, analysis script, offline tests, demo checklist). Nothing run against an emulator, AWS, Docker or Terraform apply.

FILES CREATED (all under `experiments/aws-emulator/`): README.md, Dockerfile, demo-checklist.md, results/README.md; manifests/{stage1-apply,stage1-iam-probe,c-backlog,f-poison}.json; terraform/{versions,providers,variables,main,outputs}.tf and terraform/.terraform.lock.hcl (byte copy of the course lock file); bin/lib/common.sh, bin/{preflight,stage1-apply,stage1-inventory,stage1-iam-probe,c-enqueue,c-depth-collector,c-standin-consumer,f-poison,analyse,redact-check}.sh; test/run-tests.sh, test/stubs/{aws,curl}; test/fixtures/stage1/* and test/fixtures/session/20261119T000000Z/*.

FILES MODIFIED: none outside the new folder.

COMMANDS RUN: read-only inspection of infra/terraform, envs/course `*.tf`, course.tfvars, the lock file, run-status.md and the Scala sources named in the report; git log/show/rev-parse/check-ignore/status; public web reads (AWS emulator docs, aws/aws-emulator GitHub releases and README, the v1.0.523 `scores.json.gz` asset, the terraform-provider-aws v6.73.0 custom endpoints guide); tool versions; `chmod +x`, `sed -i` and `python3 -I` edits in its folder; `bash -n`, `shellcheck -S warning` (exit 0 after fixes), `terraform fmt -check -recursive -diff`, `bash test/run-tests.sh` (first 193/194 from a wrong test assertion, fixed; then 194/194 twice), `jq empty`, `shasum -a 256`.

TEST RESULTS: "194 passed, 0 failed" (exit 0, about 17 s). Covers every preflight refusal P01-P09 (32 cases, each with a "nothing ran" check), the enqueue cap (1001 refused, 1000 accepted), argument checks (`--target aws` and AWS-host queue URLs refused), the embedding-job-v1 body format, the collector, stand-in consumer and F script against stateful stubs, the Stage 1 inventory on fixtures (CREATED, FAILED 501, NOT ATTEMPTED, plan failed, tainted, created after failure), byte-reproducible analysis, redaction, and static checks for R1, R2 order, R3, R6, R7. Runs under `env -i` without the real AWS CLI or terraform on PATH. `sbt check` not run (no Scala or build file changed).

VALIDATION RESULTS: `bash -n` OK on 14 shell files; shellcheck 0.11.0 `-S warning` exit 0 (10 SC2015 info notes kept); `terraform fmt -check -recursive` exit 0; `terraform init -backend=false` + `validate` NOT RUN (needs the hashicorp/aws 6.73.0 download); all JSON parses.

R1 coverage: explicit `endpoints {}` entries, each `var.emulator_endpoint` (validated `^https://127.0.0.1:<port>$`), for sts, iam, s3, s3vectors, dynamodb, sqs, sns, budgets, ce, cloudtrail, ec2, elbv2, elb, cloudfront, ecr, ecs, appautoscaling, cloudwatch, logs, events, sfn, neptune, rds, secretsmanager; a test derives the list from the module sources. Second layer `AWS_ENDPOINT_URL` (preflight P02; P03 refuses `AWS_ENDPOINT_URL_<SVC>` and `AWS_IGNORE_CONFIGURED_ENDPOINT_URLS`); third layer the emulator config file; every script CLI call passes `--endpoint-url`. Terraform MCP docs unavailable; used the provider's v6.73.0 guide.

ASSUMPTIONS: (1) Dockerfile under `experiments/` is a harness, not `docker/**` packaging. (2) Emulator pinned to 1.0.523 (newest release 2026-11-19T12:09:08Z), aarch64 default; not checked against `versions.json`. (3) Base image pinned by tag, not digest. (4) Ordered 14-step module-by-module apply, 600 s per step. (5) Deviations D1 no imports, D2 environment `emulator`, no e-mail, synthetic image tag, D3 CloudFront prefix list looked up or a labelled stand-in, D4 visibility timeout 10 s. (6) IAM probe role trusts `arn:aws:iam::000000000000:root`; policy is exactly the pre-fix c6668b9 statements. (7) `--target` required, only `emulator` accepted; queue URLs must be on `https://127.0.0.1:<port>/`. (8) course.tfvars read to mirror values, not referenced. (9) Raw results written once through a redaction filter.

RISKS: (1) Guard block on a `python3` edit of f-poison.sh containing the SQS delete verb ("destructive AWS CLI verb"); the cosmetic change was not made; c-standin-consumer.sh and f-poison.sh contain `aws sqs delete-message`, run by the human against emulator-only synthetic messages. (2) Guard block on a Write to the session scratchpad (outside territory); docs then read to stdout only. (3) Bash writes outside territory before that block (1A gap): public AWS docs index.html and toc-contents.json in the session scratchpad, and one test output at /private/tmp/claude-501/emu-tests.out; no secrets; not deleted. (4) Network: public docs and GitHub reads; `terraform version` contacted HashiCorp's version check before `CHECKPOINT_DISABLE`; no AWS, Anthropic or Voyage call. (5) Untested against a real emulator: IAM probe happy path, real CLI flags (`--message-system-attribute-names`, `start-message-move-task`), the emulator's queue-URL form; the Terraform root never planned or validated. (6) Stage 1 may take up to about 14 x 600 s.

MANUAL ACTION REQUIRED: (1) Human runs `terraform -chdir=experiments/aws-emulator/terraform init -backend=false -lockfile=readonly` and `validate` (downloads hashicorp/aws 6.73.0), or lets stage1-apply.sh's init do it. (2) Human checks 1.0.523 is in versions.json before `docker build` and records `aws-emulator -v`. (3) Part 2 per README.md and demo-checklist.md; confirm the commit prefix `bonus-emulator experiment-engineer: ...`.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: `terraform validate` of the emulator root (human download); no emulator run evidence yet (Part 2).

NEXT GATE: code-reviewer reviews Part 1 (rails R1 to R7 first) before the human runs anything.
