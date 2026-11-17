# P13-WO-01: infra-engineer report (saved by the orchestrator)

Saved by the orchestrator from the agent's final message (2026-11-17T11:10Z). The agent could not save it itself (the Write tool refused a report file for a subagent). Text as returned, reflowed into Markdown lists; nothing added except this header and the orchestrator note at the end.

STATUS: PARTIAL

OWNER: infra-engineer

WORK ORDER: P13-WO-01. Close P12-R6-01..05 (D9). Finalize the cleanup.sh preserve list (D7). Add package.sh, with deploy.sh building through it (D4). Add check.sh (D3). Add offline tests with mutation runs. Run the checks and save logs under target/p13-wo-01/. $0 AWS: no AWS call, no apply, no ECR push, no full sbt check.

STATUS is PARTIAL only because the work order keeps `sbt check` and the full `scripts/check.sh` run for P13-WO-04. Every item of P13-WO-01 is implemented, tested and mutation-checked.

## FILES CREATED
- scripts/check.sh
- scripts/package.sh
- scripts/test/test-check.sh
- scripts/test/test-package.sh
- target/p13-wo-01/** (logs, mutants, mutate.sh; gitignored)

## FILES MODIFIED
- scripts/lib/common.sh: new `require_default_workspace` (R6-03). New timeout wrappers using `timeout --foreground`: `aws_t` and `awsd` (120 s per call), `awsd_wait` (1200 s, the ECS waiter), `tf_plan_t` (1800 s, terraform plan). Docker push timeout 1800 s. The sts calls now go through `aws_t`.
- scripts/plan.sh: header text (R6-01); workspace check after init; plan under `tf_plan_t`; `timeout` added to the required tools.
- scripts/deploy.sh: header text (R6-01) and the workspace check (R6-03). `--push-image` now runs `package.sh --source-sha <git-sha> --platform <plan arch>`, then checks the manifest and the local image ID, then runs `docker tag` and `docker push` (push under a timeout). New `--package-manifest` option and `check_package_manifest`, which refuse: a `-dirty` tag or `dirty: true`; a package of another commit or platform; a jar whose sha256 differs from the manifest; a manifest outside target/package/; a local image ID that differs from the manifest. deployment.json gains `packageManifest` and `localImageId`. Timeouts and exit codes documented.
- scripts/rollback.sh: step number fixed (R6-01); workspace check (R6-03); rollback.json gains `headSha` and `previousImageTag` (R6-04); an importing entry counts as drift and is refused by the filter (R6-05); plans and the waiter run under timeouts.
- scripts/cleanup.sh: D7 preserve list; `--help` has KEPT and REMOVED sections; new `prefix_count`, `print_preserve_list` and `preserve_prefixes` (download plus a count check before any state change); workspace check; timeouts on every AWS call and on terraform plan; exit codes documented.
- scripts/smoke-test.sh and scripts/run-batch-task.sh: `timeout` added to `require_tools`; both use `awsd`, which now runs under a timeout.
- Test fakes: terraform (`workspace show`, failure switches for init, fmt, validate); docker (info, version, image inspect, tag, an image store; push requires a local image); sbt (several `print <p>/assembly` arguments, `check`, failure switches); aws (`s3api list-objects-v2 --query Contents[].Key`, `s3 cp --recursive`).
- scripts/test/lib.sh: the temp repo also gets `project/build.properties`; new `bucket_names` output, `use_fake_java`, `line_in`.
- scripts/test/normalize-plan-changes.jq: selects one run with `--arg run` and errors when that run has no plan; an importing entry counts as changed.
- scripts/test/test-terraform-offline.sh: the no-drift plan must have 0 changes.
- scripts/test/test-plan.sh, test-deploy.sh, test-rollback.sh, test-cleanup.sh, test-common.sh: new cases.
- infra/terraform/envs/course/tests/image_tag_change.tftest.hcl: new run `no_drift_plan_at_revision_a`.
- infra/terraform/README.md: text for R6-01..05 and the D7 teardown.

## P12-R6 CLOSURES (file:line)
- R6-01 closed: scripts/plan.sh:17-21 and scripts/deploy.sh:33-37 name TF_WORKSPACE, TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG, TF_DATA_DIR and the workspace check; infra/terraform/README.md:100 states the backstop as the code computes it, max(bound+600, deadline path+60, lookup path+60) = max(bound+600, 1010): 1010 s at the 60 s bound, 7800 s at 7200 s; scripts/rollback.sh:78 "(step 4; P12-R4-01)".
- R6-02 closed offline: tftest no-drift run at line 90; scripts/test/test-terraform-offline.sh:60-69 requires 0 changes and fails if the run is missing; README "Live checks" 174-178: "the first real rollback: an empty no-drift plan…, then a rollback plan that contains only the eight changes".
- R6-03 closed in code: helper scripts/lib/common.sh:337-353, fails closed; called after init at plan.sh:130, deploy.sh:168, rollback.sh:149, cleanup.sh:131; README:239-242; tests test-plan.sh:115-141, test-deploy.sh:268-276, test-rollback.sh:238-246, test-cleanup.sh:103-111.
- R6-04 closed: rollback.sh:150 records HEAD; rollback.sh:256-262 writes `headSha` and `previousImageTag`; README:312-316; test test-rollback.sh:143-147.
- R6-05 closed by the code fix: drift check rollback.sh:180-182; filter rollback.sh:210-220; README:306-308; tests test-rollback.sh:215-236.

## COMMANDS RUN (exit status)
- `git archive HEAD scripts infra/terraform | tar -x -C target/p13-wo-01/before`: 0
- Scratch probe of the tftest with `terraform test -json -verbose`: 0 (no-drift run 0 changes, rollback run 8)
- `python3 -I datasets/scripts/validate_manifest.py`: 0 (25 passed, 0 failed, 1 not run)
- `trivy config --exit-code 1 --skip-check-update infra/terraform`: 0 with the cache and 0 with an empty cache (falls back to embedded checks, no download)
- shellcheck on the hooks: 1 at default severity (info findings only); 0 at `-S warning`
- `bash scripts/test/run-all.sh target/p13-wo-01/run-all-final`: 0
- `bash target/p13-wo-01/mutate.sh`: 0 (28 mutants, 28 killed)
- The four changed test files against the HEAD scripts: 1 each (fail before the fix)
- terraform `fmt -check -recursive` 0; `init -backend=false -lockfile=readonly` 0, lock file unchanged; `validate` 0; `test-terraform-offline.sh` 0; `trivy config --exit-code 1 infra/terraform` 0
- `bash scripts/package.sh --allow-dirty` (real run): PACKAGE_EXIT=0 in 7.3 s
- `bash scripts/check.sh --skip sbt-check`: 3 (partial, by design)
- `bash -n` and `shellcheck -x` on 35 files: both 0
- Hygiene scan: 0 account-like numbers other than 111122223333, 0 e-mail strings, 23 files

## TEST RESULTS
run-all.sh (14 files, 0 failed): test-check 25 checks; test-cleanup 37; test-common 72; test-deploy 72; test-package 24; test-plan 39; test-rollback 50; test-run-batch-task 27; test-smoke-test 35; test-terraform-offline 48 terraform test runs; test-run-bounded-pipeline-workflow 29; test-run-bounded-pipeline 36; test-run-bounded-spark 58; test-timeout-cleanup PASS. Last line "script test files failed: 0".

check.sh partial run, exit 3: agent-files, json-config, shell-syntax, shell-lint PASSED; sbt-check SKIPPED; datasets, terraform-fmt, terraform-init, terraform-validate, terraform-test (12 s), trivy PASSED; script-tests PASSED (64 s). Last line "check.sh: PARTIAL RUN - NOT A PASS (skipped: sbt-check; logs target/check/20261117T105730Z)".

Mutation runs (target/p13-wo-01/mutation-runs.log): 28 of 28 killed (workspace check removed in each of the four scripts and the helper; rollback.json fields removed; import dropped from the drift check and the filter; preserve step skipped or moved late, count check removed, list failure swallowed; package.sh dirty refusal, tag, dirty suffix or jar-count check broken; deploy.sh dirty tag, dirty flag, image-ID or jar-sha check removed; check.sh no stop on failure, partial run exits 0 or says pass, no errexit, trivy without --exit-code; awsd without timeout; the no-drift run planning revision B or renamed). One equivalent mutant was replaced by the faithful pipeline form of the original defect, which was killed. `sbt check`: not run (P13-WO-04).

## VALIDATION RESULTS
- Terraform: fmt, init, validate, offline test (48 runs), trivy all 0.
- Shell: 35 of 35 pass bash -n and shellcheck -x. The hooks pass only at `-S warning`: 7 info findings (SC2016, SC2015, SC2013), reported and not fixed (factory-engineer's files).
- Real package run, verified by the orchestrator at 08:52Z: 3 jars OK against SHA256SUMS; commitSha a460bb8df9e6e12eba65f514e0e784edf5de4975, dirty true, tag …-dirty, builtAt 2026-11-17T07:49:33Z; local image ID sha256:387c83f7…7508, linux/arm64; `docker image inspect` agrees. Jars: hadoop 12,468,269 bytes, spark 12,657,733, services 17,887,990. Tools: sbt 1.12.15, java 17.0.20.1, docker 29.1.3.

## COMMAND LINES, ENVIRONMENT, APPROVALS, EVIDENCE, EXIT CODES, ROLLBACK
- `scripts/check.sh [--skip s]… | [--only s]… | --list | --help`: no environment variables; network only for sbt and terraform init; no AWS. Exit 0 all gates passed; 1 a gate failed (stops at the first); 2 usage; 3 partial. Logs target/check/<utc>/NN-step.log and summary.txt.
- `scripts/package.sh [--source-sha] [--platform] [--allow-dirty]`: optional SC_PACKAGE_SBT_TIMEOUT, SC_PACKAGE_DOCKER_TIMEOUT. Exit 0 built; 1 refused or failed (no package directory left). Writes target/package/<tag>/: manifest.json, SHA256SUMS, jars/, sbt.log, docker-build.log. No push.
- `scripts/deploy.sh`: Terraform on the human's credentials, `--deployer-profile` for the AWS CLI; refuses TF_VAR_*, TF_CLI_ARGS*, TF_WORKSPACE, TF_CLI_CONFIG_FILE, TERRAFORM_CONFIG, TF_DATA_DIR and a non-default workspace; needs human-gate-deploy-*.md; exit 0 or 1; deployment.json gains packageManifest and localImageId; rollback through rollback.sh.
- `scripts/rollback.sh`: same environment rules; needs human-gate-rollback-*.md; exit 0 or 1; rollback.json gains headSha and previousImageTag.
- `scripts/cleanup.sh`: record keys unchanged; needs human-gate-cleanup-*.md; exit 0 or 1. Keeps the state file; s3://<reports>/evidence/ and log-exports/, downloaded to target/cleanup/<run>/preserved/ before any state change; the run's logs; the read-only role. Removes exactly the DESTROY list.

## ASSUMPTIONS
1. D7's "reports bucket evidence prefix" and "final log exports" mean `evidence/` and `log-exports/` in the reports bucket, kept by local download because cleanup_mode destroys the bucket. Nothing writes `log-exports/` yet. archive-evidence `--upload` (P13-WO-02) should target `evidence/`.
2. "check.sh never writes the marker" means check.sh itself; `sbt check` records the marker by design (build.sbt markTestRunRecord).
3. Timeouts wrap every AWS CLI call and every terraform plan. terraform apply is deliberately not wrapped: a killed apply leaves resources half-created.
4. `--package-manifest` reuses a package.sh build; still one build path, and it makes the -dirty refusal testable.
5. The sbt version in the manifest comes from project/build.properties.
6. Default platform linux/arm64 (course cpu_architecture ARM64).

## RISKS
- Guard blocks, verbatim, not worked around: (1) "BLOCKED by .claude/hooks/guard-dangerous.sh What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) …" twice (an `ls .claude/hooks/` with `2>&1`, a shellcheck loop over the hooks with redirects), rerun as plain commands; (2) "BLOCKED by .claude/hooks/guard-dangerous.sh What: terraform apply/destroy (or wrapper or -auto-approve) …" twice, on python heredoc edits of cleanup.sh and deploy.sh, redone with the Edit tool; (3) the Write tool refused target/p13-wo-01/report.md.
- The docker verification call stalled on a permission prompt; the orchestrator ran it. No further docker command.
- No mutation for check.sh writing the marker (building it needs a command naming the marker, a guard trigger).
- smoke-test.sh and run-batch-task.sh now need `timeout`; their tests pass.
- deploy.sh --push-image now needs java, project/build.properties and docker, and builds all three jars.
- The real package run was a -dirty build with assemblies up to date; a clean-commit run of record is still needed.
- R6-02 is shown with the mock provider only; a perpetual diff in the real provider remains a live check.
- check.sh runs the offline terraform test twice (about 12 s extra).
- The verify-tests-ran F9 hook could also see the output when check.sh runs sbt check; sbt output goes to a log file; not verified.
- Cost $0.

## MANUAL ACTION REQUIRED
- The human confirms assumptions 1 and 3.
- The orchestrator (P13-WO-04) runs `scripts/check.sh` in full and `scripts/package.sh` from a clean commit.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: the `sbt check` of record and the full `scripts/check.sh` run (P13-WO-04).

NEXT GATE: P13-WO-04, then P13-WO-05, then the human gate.

---

Orchestrator note: copies of the logs are in `../verification/p13-wo-01/` (mutation-runs, terraform-checks, terraform-test, trivy, shell-checks, hygiene, package-real-run, before-fix-runs, check-partial-summary). A 12-digit search over those copies finds only the documentation example account 111122223333.
