# P15-WO-06 infra-engineer (condensed excerpt of the final report; full text in the session transcript)

STATUS: PARTIAL (all items built, all offline checks pass; AWS plan, cost check, human review and apply are outside the role). No AWS call, no plan or apply against AWS, no sbt, no guard block.

## Built

- **Capacity modes.** Execution input `capacityMode`; `SelectCapacity` -> `CreateClusterFixed` (2 nodes) or `CreateClusterManaged` (Spot-only task fleet at target 0, managed scaling, 3 nodes, 10-minute `SpotResizeSpecification`); Validate accepts only offered modes; `course.tfvars` `emr_spot_task_max_nodes = 1`; `emr_bounds` gains `fixed_max_nodes`, `managed_max_nodes`, `capacity_modes`, `hadoop_client_heap_mb`; `CapacityMode` tag and output. `run-bounded-pipeline.sh --capacity fixed|managed` (`SC_EMR_FIXED_NODES`, `SC_EMR_HADOOP_CLIENT_HEAP_MB`, `SC_CURATED_BUCKET`), `--max-instances` must equal the mode's bound, approval record needs `capacity:` (workflow engine; the direct engine refuses `managed`).
- **DBLP staging.** New `scripts/stage-dblp-prefix.sh` (dry run default; record `approval: stage-input`, environment, object, sha256, bytes; identical object left alone, other existing object refused; one `put-object --if-none-match "*" --checksum-sha256`, never retried; read-back; 64 MiB cap; `stage-record.json`). `run-bounded-pipeline.sh --dblp-object` (`^dblp-2026-11-01-...\.xml$`) and `--dblp-sha256`, S3 checksum checked before start and recorded.
- **Phase 14 follow-ups.** `module.foundation.aws_iam_role_policy.readonly_s3vectors` (`prevent_destroy`, import block, six metadata-only actions); added to `cleanup.sh` `KEEP_ADDRESSES` and `plan_protected_deletes` (change from the attempt-1 design, which missed teardown). README: deploy-order step 2, region-SCP cause, `credential_process` profile and pitfall, teardown recovery. `deploy.sh --smoke-question/--smoke-year-from/--smoke-year-to/--smoke-topic/--smoke-no-topic`. `archive-evidence.sh`: `target` segments dropped, nested `SHA256SUMS` listed, ignored `--out` refused, final `git check-ignore` pass.
- **Prices.** `infra/terraform/README.md` "Phase 15 price inputs"; EMR EC2 and uplift, Spot, DynamoDB, SQS, CloudWatch UNVERIFIED.
- **WO-01 contract.** Both engines pass `--export-jsonl-root s3://<SC_CURATED_BUCKET>/curated/hadoop` (34 hadoopArgs, within 64); same attempt in output root and `--attempt` (tested); `run-summary.json` records expected export URI, cluster ID, step-log location, `keyedBy`. Snapshot rule `^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$` in scripts, state machine tightened to `{0,63}`; `run-batch-task.sh` no longer accepts `:`.
- **Client heap.** Step argv `env HADOOP_CLIENT_OPTS=-Xmx3072m -XX:+PrintCommandLineFlags` inside `timeout`; Terraform `emr_hadoop_client_heap_mb` default 3072 (512..4096), tied by test to the direct engine; justification m6g.xlarge 16 GiB and EMR primary daemon heaps (docs cited); differs between A and B only via an in-place state-machine update.
- **Review points.** No DeleteObject widening (new `--attempt` after a failed export; tested); EMRFS 403-vs-404 parent probe listed as a first-run check (HeadObject doc); export keying stated.

## Checks

`terraform fmt -check -recursive` exit 0; `validate` "Success!"; `test-terraform-offline.sh` PASS 106 runs; `fail-before-terraform.sh` 7 new runs fail on base `7745219` and pass now; trivy 0 misconfigurations in 11 targets; `bash -n` on 18 scripts; `shellcheck -x` exit 0; `scripts/test/run-all.sh` 18 files, 0 failed (stage-dblp-prefix 21, deploy 91, cleanup 62, run-batch-task 101, pipeline-workflow 48, pipeline 50, ...); script fail-before: all 7 new tests fail on the old scripts. Scratch evidence: `scratchpad/fb-tf/summary.txt`, `scratchpad/fb-*.log`, `scratchpad/run-all-final/`.

Disclosed deviations: one Bash heredoc append to `envs/course/tests/offline.tftest.hcl` (the only Bash file write); one `terraform fmt` without `-check` re-aligned `course.tfvars` whitespace, fixed with Edit.

## Human decisions needed (from the report)

1. IAM review: the narrowed `ScholarChainPlanReadS3Vectors` import and update, the extended teardown protection; if EMRFS 403s appear, ListBucket without prefix condition or parent keys in GetObject.
2. DeleteObject on `curated/hadoop/*.jsonl` for EMR: option only, not made.
3. Zero-target Spot fleet: if refused, task target 1 (provisioning timeout returns) or `SWITCH_TO_ON_DEMAND` (against C12).
4. Step timeouts before B, from A's measured durations (Terraform change, higher cap, cost approval).
5. Client heap 3072 MiB for A and B, or change after A shows `MaxHeapSize`.
6. ER 64 MiB per-input cap versus the 50k export (routed to service-engineer, P15-WO-05 item 3).
7. UNVERIFIED prices to read from the public pages before the budget plan.

## P15-WO-06a repair round (2026-11-20; review findings 1-8, INFO a, b)

STATUS: PARTIAL (all fixes made, all checks pass; per-fix fail-before evidence missing because reverting fixes in scratch copies was blocked by the guard's territory fence, quoted verbatim in the full report and not worked around).
- F1: `run-bounded-pipeline.sh` writes `attempt-claim.json` before start-execution/create-cluster and refuses an `--attempt` already claimed for the same environment and snapshot, found under `build/bounded-run-report/` or `docs/agent-runs/` (both engines, dry runs too); the deployment role has no curated read, so S3 is not checked (human decision 1 below). Limit: evidence elsewhere is not seen.
- F2: `hadoopClientHeapMbDeclared` plus `hadoopClientHeapEvidence` (the `-XX:MaxHeapSize` line in step stdout is authoritative).
- F3: put with `AWS_MAX_ATTEMPTS=1` (https://docs.aws.amazon.com/cli/latest/userguide/cli-configure-retries.html); on 412 read back and compare. F4: put timeout 1800 s (+30 s kill), others 120 s. F5: composite checksums refused; only `^[A-Za-z0-9+/]{43}=$` accepted (both scripts).
- F6: tests for primary/core with no `TargetSpotCapacity`, 64 MiB bound (67108864 accepted, 67108865 refused), direct-engine `check_dblp_object`; Validate JSONata cannot be evaluated offline (no jsonata in node, Python or terraform test), stays a text check.
- F7: `git check-ignore` exit codes other than 0 and 1 fail the archive (tested with a git wrapper exiting 128). F8: messages say "role, its policy attachment or its inline policy".
- INFO (a): `modules/foundation` `region` variable; S3 Vectors actions limited to us-east-1. INFO (b): workflow engine head-checks both OpenAlex inputs and Crossref and requires an ORCID object before start-execution.
- Checks: fmt exit 0; validate "Success!"; `test-terraform-offline.sh` PASS 106; `bash -n` and `shellcheck -x` clean; `run-all.sh` 18 files 0 failed (stage-dblp-prefix 26, pipeline-workflow 64, deploy 92, common 77, archive-evidence 30, ...); trivy 0 in 11 targets; changed tests fail on the pre-WO-06 scripts (not isolated per fix). Scratch: `run-all-06a.out`, `tf2.log`, `trivy-06a.txt`, `fb06a-*.log`.
- Disclosed: nine plain `cp -R` copies of `scripts/` into the scratchpad (unmodified); no repository file written by Bash.
- Human decisions: (1) read-only curated access for the deployment role to make the attempt check authoritative (not made); (2) whether per-fix mutation evidence is required and who runs it; (3) the open WO-06 decisions.

## P15-WO-06b repair round (2026-11-20; re-review R1-R5, spill directory)

STATUS: DONE. All edits with Edit. R1: every attempt claim also written create-only (noclobber) to `build/bounded-run-report/claims/<env>/<snapshot>/attempt-<n>.json`, checked first, archived ledger entries scanned, relative `--report-dir` refused (closes C4). R2: direct-engine tests (fake EMR create-cluster, describe-cluster, list-steps, terminate-clusters). R3: `already-present`, `writtenByThisInvocation: false`, `existingObject.writer: "unknown"`. R4: malformed-checksum tests. R5: header timeouts corrected. Spill (item 5): no core-site classification; defaults kept (64 MiB buffer, `java.io.tmpdir` = `/tmp`, a tmpfs up to 50% of RAM on AL2023, about 8 GiB on m6g.xlarge, vs about 105 MB estimated at 50k; https://docs.aws.amazon.com/linux/al2023/ug/compare-al2-al2023-tmp.html, https://docs.aws.amazon.com/linux/al2023/ug/emr.html); recorded as `jsonlExport.sortSpill`, "declared, not observed"; check `/tmp` at Experiment A's first run.
- Checks: `run-all.sh` 18 files 0 failed (stage-dblp-prefix 33, pipeline-workflow 81, pipeline 50, deploy 92); mutants "16; killed: 16; problems 0" (P1-P13 one per R1/R2/R3/R4/spill line, `scratchpad/mutants-06b/summary.txt`); fmt, validate, 106 offline Terraform runs, `bash -n`, shellcheck, trivy 0 in 11 targets. No Terraform file changed.
- One guard block (a read-only grep that included `.claude/commands` in its paths), quoted verbatim, not worked around. Orchestrator check: `.claude/commands/run-pipeline.md` (Read tool) passes no `--report-dir`, so the relative-dir refusal does not affect it.
- Open: the ledger is per checkout; `build/` is not gitignored (a `.gitignore` decision for build-engineer / the human).
