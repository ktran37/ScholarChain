# P13-REPAIR-01: infra-engineer report (saved by the orchestrator)

Saved by the orchestrator from the agent's final message (2026-11-17T14:30Z); subagents cannot write report files. Fields as returned, reflowed into Markdown and lightly condensed (no claim added or removed). Orchestrator notes at the end.

STATUS: DONE

OWNER: infra-engineer

WORK ORDER: P13-REPAIR-01 (`work-orders/repair-round-01.md`): code-reviewer round-1 findings P13-R1-01 to R1-11 and documentation-engineer RISKS (a)-(c); a failing-before test for each fix and mutants for R1-01 to R1-03; WO-01 mutants folded into `scripts/test/mutants.sh`; `scripts/check.sh` edited only after `target/p13-wo-04a/check.log` showed `CHECK_EXIT=0`; the N20 survivor fixed.

Summary: every item fixed and tested; run-all 17 files, 0 failed; mutation harness 91 of 91 killed; partial check.sh exit 3 with every step that ran PASSED. A first version of the R1-10 change broke script-tests inside check.sh (INT inherited as ignored); found, fixed, test and mutant added (N23). The full check.sh run of record must be redone on this tree.

FILES CREATED: `scripts/test/test-doc-citations.sh` (755).

FILES MODIFIED: scripts/archive-evidence.sh, scripts/lib/common.sh, scripts/cleanup.sh, scripts/deploy.sh, scripts/check.sh, scripts/package.sh, scripts/run-bounded-pipeline.sh, scripts/run-bounded-spark.sh, scripts/test/smoke-local.sh, scripts/README.md, infra/terraform/README.md, scripts/test/fakes/aws, scripts/test/fakes/docker, scripts/test/mutants.sh, scripts/test/test-archive-evidence.sh, scripts/test/test-check.sh (+x), scripts/test/test-package.sh (+x only), scripts/test/test-cleanup.sh, scripts/test/test-common.sh, scripts/test/test-deploy.sh, scripts/emr/test-run-bounded-spark.sh, scripts/emr/test-run-bounded-pipeline-workflow.sh.

## Items

1. **R1-01 MAJOR.** `archive-evidence.sh`: header :36-51; name rules in `excluded_rule` (:162): `*.tfstate*`, and `*.plan.json | *.tfplan.json | plan.json | no-drift.json` (:171); content rules (:152-153): JSON with top-level `format_version` plus `prior_state`, `planned_values` or `values`, and raw state JSON (`terraform_version`, `lineage`, `resources`). Every exclusion listed in INDEX.md "Excluded" with its rule. Tests `test-archive-evidence.sh` :53-65, :144-157 (`no-drift.json`, `preview.destroy.tfplan.json`, `destroy.tfplan.json` with non-plan content so only the name rule catches them; `renamed-plan.txt`, `show-state.json`, `state-copy.json` caught by content; `terraform.tfstate-before-cleanup`). Mutants N1-N5; A4, A10 updated.
2. **R1-02 MAJOR.** `REDACT_EMAIL` (:193) applied to contents (`redact_file`) and destination paths (`redact_path`, :204; `EMAIL` in paths). `record_copy` (:211) records two counts per file; INDEX.md has an "E-mail redactions" column and total (:376). Tests :66-73, :113-129 (SNS subscription address in a plan log, a cleanup DESTROY line, an e-mail in a file name; the address is assembled at run time). `scripts/README.md`:14 names the residual (terminal and gitignored `target/` logs, AWS CLI error text; only the archive is redacted). Mutants N6-N8.
3. **R1-03 MINOR.** Exclude, not decompress (the archive holds only bytes the redaction read as text; a recompressed copy would not match the source checksum). Compressed or archive names (:174); `is_text` (:157: empty, or no NUL byte via `grep -I`); listed "not redactable" with the source sha256. Tests :74-78, :158-168 (real gzip, a text file named `.gz`, a binary with NUL, an empty file still copied). Mutants N9-N10.
4. **R1-04 MINOR.** `infra/terraform/README.md` :375-395: each of 12 rows cites script, `::step::` name or function, and the exact call text, no line numbers. New `scripts/test/test-doc-citations.sh` (in run-all) fails if a cited call is not inside the cited step or function, or if any `.sh:<line>` citation remains. Step marker added at `deploy.sh`:312 ("push the services image"). Mutant N11.
5. **R1-05 NIT.** `scripts/README.md`:139 and two mapping rows: the run of record is the smoke-local step of the full `check.sh` run in P13-WO-04.
6. **R1-06 NIT.** `check.sh`:180 fails the datasets step when `git cat-file -e HEAD:datasets/scripts/validate_manifest.py` succeeds but the file is missing; "NOT PRESENT" passes only when HEAD has no validator. `test-check.sh`:235-242. Mutant N12.
7. **R1-07 NIT.** The 28 WO-01 mutants folded in as literal exactly-once edits (W1-W5, B1-B3, K1-K4, G1-G4, D2-D5, C3-C7, T1, F1-F2); new modes `mutant_pairs` and `tf_mutant` (copy of infra/terraform with the provider directory linked); WO-02 find texts updated; new mutants N1-N23.
8. **R1-08 NIT.** `chmod +x` on test-check.sh, test-package.sh (and test-doc-citations.sh).
9. **R1-09 NIT.** `cleanup.sh` `prefix_count` (:252): `--output json` plus jq, keys ending in `/` left out, an unreadable listing refused; `file_count` (:265) NUL-separated. Fake aws gives JSON and creates a directory for a folder marker. `test-cleanup.sh` :56-88, :240-252 (a key with spaces, two folder markers; counts 3 and 1; execute proceeds). Mutants N13-N14.
10. **R1-10 NIT.** Every client-side `timeout` has `-k 30`. `--foreground` kept only for AWS CLI calls (an MFA profile reads the code from the terminal): `aws_t`, `awsd`, `awsd_wait` (`common.sh`:103-105), the EMR scripts' `aws()` (`run-bounded-pipeline.sh`:188, `run-bounded-spark.sh`:187), `cleanup.sh`:291, archive upload calls. Everything else uses new `run_timed` (`common.sh`:112): no `--foreground`, so the command and its children are one process group signalled together; forwards INT and TERM; restores the caller's traps; a perl exec resets INT and QUIT (bash starts background jobs with them ignored). Callers: `tf_plan_t`, every `check.sh` step, `package.sh` sbt and docker build, `deploy.sh` docker push, `smoke-local.sh` sbt build; `docker login` and `docker info` use plain `timeout -k`. EMR Spark fetch-config step gets `--kill-after`. Tests: `test-common.sh`:262-310 with the real `timeout` (child stopped at the bound 124; TERM forwarded 143; a command under `run_timed` still runs its own INT trap); `test-deploy.sh`:193-212; `test-check.sh`:70, :125-134; the two EMR tests. Mutants N15-N20, N23. Regression: the first version did not reset INT; under `run_timed` inside `check.sh`, run-all's descendants inherited INT as ignored and test-run-batch-task.sh's INT case failed (script-tests FAILED in `target/check/20261117T140610Z`); fixed by the perl reset, with its own test and mutant N23. N20 survivor: the spark test's dry run ran the real script, not the mutated copy; a check of the step definition in `SOURCED_SCRIPT` added (`test-run-bounded-spark.sh`:95-103); N20 killed.
11. **R1-11 NIT.** `deploy.sh` `check_image_labels` (:247), called at :317 before login: requires `org.scholarchain.dirty=false` and `org.opencontainers.image.revision=<git-sha>` from `docker image inspect --format '{{json .Config.Labels}}'`. Fake docker stores build labels per image ID. `test-deploy.sh`:288-310 (retagged dirty image under a hand-edited manifest; revision label from another commit; no labels). Mutants N21-N22.
12. **Doc RISKS (a)-(c).** (a) perl in the `check.sh` header (:60) and `scripts/README.md`:28; (b) `scripts/README.md`:5: only `check.sh`, `package.sh`, `smoke-local.sh` ran for real; `run-experiment.sh` and `archive-evidence.sh` offline only; (c) `scripts/README.md`:164-165: `human-gate-batch-<...>.md`, any `human-gate*.md` accepted.

## COMMANDS RUN (offline; no AWS, docker or sbt)
- Single test files (`target/p13-repair-01/dev-*.log`): 0 each (test-doc-citations.sh first 1, fixed by the step marker).
- `bash scripts/test/run-all.sh target/p13-repair-01/run-all-final`: 0.
- Full `bash scripts/test/mutants.sh --log-dir target/p13-repair-01/mutants` (background): 1 (90 mutants, N20 survived).
- `mutants.sh … test-run-bounded-spark.sh` after the fix: 0 (3 of 3 killed).
- Final mutants in five foreground groups `target/p13-repair-01/mutants-final/g1`..`g5`: 0 each.
- `bash scripts/check.sh --skip sbt-check --skip smoke-local`, three runs: 1 (shell-lint SC2016 in two test shims, fixed); 1 (script-tests, INT regression, fixed); final 3.
- shellcheck: 0. Two bash probes of signal behaviour (`trap - INT` does not undo an inherited ignore; the perl reset does).
- Hygiene grep for e-mail patterns: only the comment `local@domain.tld` at `archive-evidence.sh`:58.

## TEST RESULTS
run-all (`target/p13-repair-01/run-all-final`): 17 files PASS, "script test files failed: 0": test-archive-evidence 21; test-check 31; test-cleanup 39; test-common 75; test-deploy 77; test-doc-citations 3; test-package 24; test-plan 41; test-rollback 50; test-run-batch-task 27; test-run-experiment 33; test-smoke-test 56; test-terraform-offline 48 terraform test runs; test-run-bounded-pipeline-workflow 31; test-run-bounded-pipeline 36; test-run-bounded-spark 59; test-timeout-cleanup PASS.

mutants.sh: g1 (common, check, package) 18/18; g2 (deploy, plan) 15/15; g3 (rollback, cleanup, doc-citations) 12/12; g4 (archive-evidence, smoke-test) 26/26; g5 (run-experiment, pipeline-workflow, spark, terraform-offline) 20/20. Total 91 of 91, all 14 baselines PASS.

sbt check: not run (forbidden by the order).

## VALIDATION RESULTS
Partial check.sh (`target/p13-repair-01/check-partial.log`, logs `target/check/20261117T141352Z`): PASSED agent-files, json-config, shell-syntax, shell-lint, datasets, terraform-fmt, terraform-init, terraform-validate, terraform-test (12 s), trivy, script-tests (83 s); SKIPPED sbt-check, smoke-local; last line "check.sh: PARTIAL RUN - NOT A PASS (skipped: sbt-check smoke-local; logs target/check/20261117T141352Z)", exit 3.

## ASSUMPTIONS
1. A local path ending in "/" is never a regular file, so a folder-marker key never yields a downloaded file (exact AWS CLI handling not checked).
2. Excluding compressed and binary files, listed with sha256, is preferable to recompressing.
3. Path redactions of e-mail addresses are visible in INDEX.md but not added to the content counts.
4. The label check is a consistency check, not a signature (whoever controls the local Docker daemon can set labels); documented in scripts/README.md.
5. perl is acceptable as a prerequisite of every script that uses `run_timed` (macOS ships it); documented.

## RISKS
- No hook or permission block in this run.
- The orchestrator's full check.sh run (`target/check/20261117T131300Z`, CHECK_EXIT=0) ran its later steps while edits were made; the Edit tool writes a new inode so running bash was not corrupted, but script-tests may have tested a mixed tree; it is not the run of record.
- Residual: a nested `run_timed` group (sbt inside smoke-local inside check.sh) that reaches its outer KILL stage stops the inner group only at its own bound.
- Under `--foreground`, AWS CLI children such as a `credential_process` helper are not signalled.
- `terraform apply` unbounded by design (H3).

MANUAL ACTION REQUIRED: rerun the full `scripts/check.sh` of record on the repaired tree; the human decides review open item 6 (the residual named at scripts/README.md:14).

BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: the full check.sh run with sbt-check and smoke-local `--build` (P13-WO-04). NEXT GATE: full check.sh rerun, code-reviewer round 2, human gate.

---

Orchestrator notes: the first background mutation run finished at 13:58Z but did not wake the agent; the orchestrator sent it the summary line at 14:03Z and asked it to run long commands in the foreground. The agent's statement about the 13:13Z run is consistent with the orchestrator's record: that run's sbt-check step ended at 13:30:45Z (before this repair's edits to tests), its script-tests step at about 13:32Z; it is recorded as pre-review only (`run-status.md`, P13-WO-04a).
