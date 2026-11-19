# BONUS-EMU-WO-01 Part 1: code-reviewer report

Saved by the orchestrator, 2026-11-19 (the reviewer has no write tools). Read-only review of `experiments/aws-emulator/**` before the human runs anything.

**VERDICT: APPROVE WITH CONDITIONS.** No script or Terraform root, run as `README.md` and `demo-checklist.md` document, can reach real AWS or touch `infra/terraform/envs/course/`. Every rail R1-R7 is present. The conditions are correctness and reporting defects, not safety gaps.

## Rail verification (reviewer's own checks)

- R1 account: `terraform/providers.tf:28` `allowed_account_ids = ["000000000000"]`; no `skip_requesting_account_id`, `skip_credentials_validation` or credential setting in `terraform/*.tf`; `skip_metadata_api_check = true` (line 33) blocks IMDS credentials only.
- R1 endpoints: resource and data types read independently from all 12 module sources (`git show HEAD:infra/terraform/modules/*/main.tf`); every service has an `endpoints {}` entry at `providers.tf:35-60`, all `var.emulator_endpoint`: sts, iam, s3, s3vectors, dynamodb, sqs, sns, budgets, ce, cloudtrail, ec2, elbv2, elb, cloudfront, ecr, ecs, appautoscaling, cloudwatch, logs, events, sfn, neptune, secretsmanager, plus rds. No module declares its own provider, `configuration_aliases`, `local-exec` or `external`. `test/run-tests.sh:426-469` derives the same list.
- R1 validation: `variables.tf:5-12`, no default, `^https://127\.0\.0\.1:[0-9]{1,5}$`.
- R2 preflight order P01 tools, P02 exact endpoint, P03 per-service endpoint variables and ignore flag, P04 real-credential variables and AWS_PROFILE, P05 emulator file paths, P04 key comparison (never printed), P06 IMDS off, P07 region, P08 health (127.0.0.1 only), P09 `sts get-caller-identity --endpoint-url`. Sourced with `|| exit 3` before the first aws/terraform call: `stage1-apply.sh:86`, `stage1-iam-probe.sh:40`, `c-enqueue.sh:63`, `c-depth-collector.sh:56`, `c-standin-consumer.sh:62`, `f-poison.sh:68`.
- R1 CLI: every `aws` call passes `--endpoint-url "$EMU_ENDPOINT"` (`stage1-apply.sh:112,188`; `stage1-iam-probe.sh:64,110`; `preflight.sh:146`; `common.sh:236`).
- R3 state: `stage1-apply.sh:91-97,128-129` under `target/aws-emulator/<UTC>/`; `EMU_RUN_UTC` format-checked (`common.sh:137`); modules by `../../../` source only; lock file byte copy, init `-lockfile=readonly`.
- R4: budget e-mails `[]`; generated dummy secret values never recorded; all raw output through `emu_redact` (EMULATOR key format, AKIA/ASIA, 40 upper-hex, JSON/ini credential fields, SigV4 `Credential=`, home path).
- R6: every `docker run` passes `--telemetry off` and `-e EMULATOR_TELEMETRY=off` (`README.md:66,78`; `demo-checklist.md:14,15`).
- R7: no `-auto-approve`; `stage1-apply.sh` applies only the saved plan it made.
- Git status: only `docs/agent-runs/bonus-aws-emulator/` and `experiments/aws-emulator/` new; no tracked file modified.

## Findings

1. MEDIUM, `bin/redact-check.sh:27,34-38` (source `infra/terraform/modules/data-lake/main.tf:207,249`): the logs bucket policy contains `data.aws_elb_service_account.this.arn` = `arn:aws:iam::127311923021:root` (public AWS-owned ELB account, us-east-1), so the "other 12-digit account" rule flags every Stage 1 plan and state file and the README says not to commit that run. Tests never run redact-check on a Stage 1-shaped file (`run-tests.sh:403-417`). The rule also misses `"Account":"<12 digits>"`. Fix (experiment-engineer): allow-list named AWS-owned principals as INFO, widen the pattern to quoted JSON values, add a test. Before results are committed.
2. MEDIUM, `infra/terraform/modules/embedding-worker/main.tf:193-207, 220-226` vs `bin/c-enqueue.sh`, `bin/c-standin-consumer.sh`, `bin/f-poison.sh`: the queue policies deny SendMessage except to the submitter role and consume actions except to the worker role; the scripts call SQS as the emulator caller, and the emulator does not evaluate resource policies as AWS does, so a clean emulator run overstates Phase 15 readiness (or, if the emulator enforces the deny, C and F fail). `terraform/outputs.tf:9-10` already exports both role ARNs. Fix (experiment-engineer): at minimum document in README and the REPORT limitations table before Part 3; better, an optional assume-role path.
3. MEDIUM, `bin/f-poison.sh:83-84, 104-106` read by `bin/analyse.sh:142-144`: an early failure (for example a 501) exits before `result.json`, `counters.json`, `SHA256SUMS`, and the analysis says "Experiment F was not rehearsed", dropping a failed run (contradicts WO item 7 and Part 3). Fix (experiment-engineer), before Part 2: always write `result.json` with the failed step and error, plus counters and checksums; `analyse.sh` reports "run started but failed at <step>".
4. LOW, `bin/f-poison.sh:89-90`: a failed DLQ read makes `last` return the job queue's line, so DN shows the job queue depth. Fix: check the line count as step 3 does.
5. LOW, `bin/c-standin-consumer.sh:49-50, 83-84, 119` with `terraform/variables.tf:40` (10 s visibility): a `--rate` below about 1/s makes a 10-message batch outlast the visibility timeout, valid messages reach the DLQ after 3 receives, C is corrupted and F refuses to start (`f-poison.sh:95`). Default 5/s is safe. Fix: cap the batch at `floor(rate x visibility / 2)` (at least 1) or refuse a rate below 10/visibility.
6. LOW, `bin/analyse.sh:14-17, 107, 115-116` vs `README.md:144`: drain time starts at the first sample at peak and so includes the operator's delay before starting the consumer. Fix: start at the first delete in `consumed.csv` (or the last sample at peak) and say which. Before Part 3.
7. LOW, `README.md:13`: a direct `terraform plan`/`apply` in the root skips preflight; endpoints still point at 127.0.0.1, but a role-based profile in the shell might first make a real STS AssumeRole call (unverified). Fix: README line that plan and apply run only through `stage1-apply.sh`.
8. LOW, `Dockerfile:38-48`: build-time `aws-emulator -v` runs with default telemetry; no `ENV EMULATOR_TELEMETRY=off`. Fix: add it before the RUN line.
9. LOW, `demo-checklist.md:15` shot 3: startup output may show the per-run key (local, no AWS authority). Fix (human): one start off camera first; crop if shown.
10. LOW: author's disclosed Bash writes outside its territory (session scratchpad doc files; `/private/tmp/claude-501/emu-tests.out`) via the known 1A gap; no repo path, no secret (test keys are random fakes, `run-tests.sh:50-51`); the guard block was not worked around. No code fix; the human may delete the file.
11. INFO: `aws sqs delete-message` (`c-standin-consumer.sh:115`, `f-poison.sh:195-196`) is acceptable: preflight confirms 000000000000, `--target aws` refused (`common.sh:249-254`), queue URLs must be on `https://127.0.0.1:<port>/` and match AWS_ENDPOINT_URL (`common.sh:198-205`), deletes only valid embedding-job-v1 bodies or F's own poison message. Condition: a Phase 15 work order enabling `--target aws` must not reuse the consumer's delete path against the course queue without a human data-destruction approval.
12. INFO: Dockerfile under `experiments/` acceptable (harness, not `docker/**` packaging); human acknowledges at the commit gate.
13. INFO: message format matches `EmbeddingJob.write` (`EmbeddingJob.scala:105-117`), `Hashing.textHash` (`Hashing.scala:48-51`), `vectorKey` `<runId>/<summaryId>`, `run-` + 32 hex, the `schemaVersion` attribute, `additionalProperties: false`, and `EmbeddingWorkerSpec.scala:56-66`.
14. INFO: F matches documented SQS behaviour (4th receive after maxReceiveCount 3, `embedding-worker/main.tf:159-162`; same MessageId in the DLQ; `start-message-move-task` with explicit destination; `list-message-move-tasks`). Analysis reproducible from raw files only (sorted lists, no clock, sha256 listing, byte-identical rerun tested `run-tests.sh:383-384`).

## Other sections

TEST RESULTS: not run (not on the reviewer allowlist); relied on the orchestrator's "194 passed, 0 failed" and reading `test/run-tests.sh`.

ASSUMPTIONS: provider resolves `aws_elb_service_account` from its static table (127311923021 for us-east-1); local backend lock released on process death; the orchestrator's test result is accurate.

RISKS: six commands blocked by the guard (compound, `git -C`, pipe and allowlist rules), none worked around; Read or plain `git show | grep -e` used instead. Nothing has been run against a real emulator.

MANUAL ACTION REQUIRED (human): `terraform init -backend=false` and `validate` on the root (provider download), or let `stage1-apply.sh` do it; check 1.0.523 in `versions.json`; finding 9 off-camera start; optionally delete `/private/tmp/claude-501/emu-tests.out`; confirm the commit prefix and the Dockerfile location.

BLOCKED-ON OWNER: experiment-engineer. Before Part 2: finding 3 (required), 4, 5, 8 (recommended). Before results are committed: 1. Before Part 3: 2 (at least documented), 6. Finding 7: a README line.

BLOCKED-ON EVIDENCE: `terraform validate` output (human download); `run-tests.sh` output after the fixes.

NEXT GATE: orchestrator routes the fixes to experiment-engineer; code-reviewer re-reviews at least findings 1 and 3; then the human runs Part 2.
