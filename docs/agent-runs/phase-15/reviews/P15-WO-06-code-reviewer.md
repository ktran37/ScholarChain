# P15-WO-06 code review (condensed excerpt of the code-reviewer report; full text in the session transcript)

VERDICT: APPROVE WITH CONDITIONS. No CRITICAL, HIGH or MEDIUM defect. Holds by code reading: C12 in both cluster shapes (`modules/workflow/main.tf:431-468`; precondition :110-113 unchanged); Validate fails closed (:484-485); `readonly_s3vectors` metadata only, narrower than the hand-made policy; teardown keeps it (`cleanup.sh:119-123`, `lib/common.sh` `plan_protected_deletes`); `stage-dblp-prefix.sh` create-only, checksum-checked, refuses on doubt, reads no credential; export root and `--attempt` in both engines (`run-bounded-pipeline.sh:381`), new attempt = new run ID (`PipelineDriver.scala:157-189`); heap env inside the server-side timeout (`run-bounded-pipeline.sh:399-403`, `main.tf:413-417`); tests fail before and pass after (`scratchpad/fb-tf/summary.txt`, `fb-*.log`, `run-all-final.out` 18 files 0 failed, 106 Terraform runs; trivy 0).

Conditions: C1 human security review of the `ScholarChainPlanReadS3Vectors` import and narrowing (`envs/course/main.tf:55-58`, `modules/foundation/main.tf:195-214`) before the first full apply. C2 Experiment A's first live run records: no 403/AccessDenied under `curated/hadoop/` and `export-manifest.json` present; the `MaxHeapSize` line in step stdout; for the first B run, whether RunJobFlow accepts a task fleet at target 0. C3 `sbt check` on the combined tree before commit.

Findings (all LOW):
1. The emptiness check covers only `bounded-run/<env>/out/attempt-N/` (expires after 14 days), not `curated/hadoop/<S>/<R>/` (no expiry): rerunning a used attempt after 16 days provisions a cluster that the driver then refuses (wasted provisioning, no loss). Fix: check `curated/hadoop/<S>/` read-only, or document.
2. `hadoopClientHeapMb` in `run-summary.json` is copied from the caller's environment, not the deployed stack (false provenance if stale). Fix: label as declared; take `MaxHeapSize` from step stdout as authoritative.
3. "Never retried" is not strictly true: the AWS CLI retry mode is on; a lost response leads to a 412 on retry and a misleading failure message. Fix: `AWS_MAX_ATTEMPTS=1` for the put, or reword and compare on 412.
4. Upload timeout 120 s vs 64 MiB cap; below about 4.5 Mbit/s a large file never finishes (fails closed). Fix: longer put timeout or document.
5. A composite (`-N`) checksum makes `base64 --decode` fail and the script exit silently (before any cost). Fix: validate the checksum form and refuse clearly.
6. Test gaps: Validate JSONata checked by text only; no assertion that primary/core carry no `TargetSpotCapacity`; the 64 MiB cap untested; `check_dblp_object` direct-engine path untested.
7. `archive-evidence.sh:473` `|| true` hides `git check-ignore` exit 128. Fix: fail on exit codes other than 0 and 1.
8. `plan_protected_deletes` message still says "role or its attachment" for an inline-policy deletion.

INFO: (a) policy uses Region `*` (could be `var.region`); (b) workflow engine does not head-check the openalex, crossref and orcid inputs (pre-existing); (c) one disclosed Bash heredoc file write (gap 1A).

Guard blocks hit by the reviewer (quoted verbatim in the full report): `git -C ... diff --stat`, a standalone `grep` and a `\|` grep, a piped `sed -n`; replaced by Read and plain `grep -e`.

## Re-review of P15-WO-06a (2026-11-20)

VERDICT: APPROVE WITH CONDITIONS. Findings 1-8 and INFO (a), (b) closed (F1 within a stated limit); no new defect above LOW; nothing widens access or adds cost. Conditions C1-C3 stand; new C4: every Phase 15 `run-bounded-pipeline.sh` run uses the default `--report-dir` or one under `build/bounded-run-report/` or `docs/agent-runs/` (or R1 is fixed).
- (a) F1 claim design: no costly wrong refusals (a new `--attempt` fixes any); missed collisions only after the 14-day output-root expiry and only for report dirs outside the scanned trees (R1). (b) `AWS_MAX_ATTEMPTS=1` put and 412 read-back correct. (c) the region variable only narrows (`arn:...:s3vectors:${var.region}:...`). (d) per-fix revert adequacy by code reading: yes for F1 workflow, F2 workflow, F3, F4, F5, F7, F8, INFO (a), (b); F6 are regression guards; NO for F1 and F2 on the direct engine (R2).
- R1 LOW `run-bounded-pipeline.sh:275` claim scan covers only two trees; fix with a fixed claim ledger or by scanning `experiments/` and `target/`. R2 LOW direct-engine claim write (:980), filter (:281) and heap fields (~:1071) untested. R3 LOW `stage-dblp-prefix.sh:214` an own timed-out-but-completed upload is recorded as `already-present`, `objectsWritten: 0`. R4 INFO malformed non-composite checksum untested. R5 INFO `stage-dblp-prefix.sh:60` still says every AWS call has 120 s.

## Re-review of P15-WO-06b (2026-11-20)

VERDICT: APPROVE WITH CONDITIONS. R1-R5 closed; C4 removed (every claim also in the fixed ledger `build/bounded-run-report/claims/<env>/<snapshot>/attempt-<n>.json`, create-only, checked first; archived entries scanned; relative `--report-dir` refused before any engine work). Mutants 16/16 killed (`scratchpad/mutants-06b/summary.txt`), so per-fix adequacy is shown. Spill defaults accepted (about 105 MB at 50k fits tmpfs or the 15 GiB root volume; first-run check under C2). C1-C3 stand. New C5: `build/` is not gitignored, so after a pipeline run `require_clean_tree` (deploy.sh) refuses on `?? build/`, and removing `build/` would silently drop the ledger; fix by gitignoring `build/` (build-engineer) or moving the ledger. INFO: a committed manifest cannot pass a relative `--report-dir` (must omit it); a noclobber write failure is reported as "already used"; `counters.objectsWritten` renamed without a schema bump (no consumer).
