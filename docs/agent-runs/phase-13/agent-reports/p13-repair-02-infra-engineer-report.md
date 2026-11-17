# P13-REPAIR-02: infra-engineer report (saved by the orchestrator)

Saved by the orchestrator from the agent's final message (2026-11-17T15:20Z); subagents cannot write report files. Fields as returned, reflowed and lightly condensed (no claim added or removed).

STATUS: DONE

OWNER: infra-engineer

WORK ORDER: P13-REPAIR-02 (`work-orders/repair-round-02.md`): code-reviewer round-2 findings R2-01 (documented exception, no code change; human decision D14), R2-02, R2-04 (a)+(b), R2-05; run-all, full mutants.sh, partial check.sh. $0 AWS, no apply, no docker, no `sbt check`.

Summary: every item fixed. run-all 17 files, 0 failed. Mutation harness 101 mutants, 101 killed (91 before plus N24-N33), every baseline PASS. Partial check.sh exit 3, every step that ran PASSED. `check.sh` changed after the P13-WO-04b run of record, so that run no longer matches the tree and must be redone.

FILES MODIFIED: scripts/check.sh, scripts/archive-evidence.sh, scripts/README.md, scripts/test/test-check.sh, scripts/test/test-common.sh, scripts/test/test-archive-evidence.sh, scripts/test/mutants.sh. FILES CREATED: none (logs under `target/p13-repair-02/`).

## Items
1. **R2-01 MINOR (documented exception, text only).** `scripts/README.md:16` (Conventions) names `archive-evidence.sh --upload` as the one AWS-changing action without an approval record (adds objects under a new `evidence/` prefix of the reports bucket, refuses a non-empty prefix, needs `--profile`, unused in Phase 13, O5; cites the human's decision of 2026-11-17); same at `scripts/README.md:188` and the `archive-evidence.sh` header `:78-82`. No code change. Root `README.md:855` is documentation-engineer's.
2. **R2-02 NIT, all 13 check.sh steps bounded.** `check.sh:93-94` `IN_STEPS=(json-config shell-syntax shell-lint terraform-fmt)`, `IN_STEP_TIMEOUT=600`; `:107-119` internal `--in-step <step>` (only those four; not combinable with `--skip`/`--only`); `:141` `in_step_timed() { run_timed 600 bash scripts/check.sh --in-step "$1"; }`; `:148, :159, :170, :215` the four steps call it, old bodies are `body_*`; `:268` dispatch runs the body under errexit with no log directory; log directory created at `:274`. Header `:10-13`, `:68-75`; `scripts/README.md:12`, `:66`. Tests: `test-check.sh:128-154` (13-row bound table in step order, exactly 13 timeout calls, no `--foreground`, exactly one log directory per full run); `:227-235` (four `--in-step` usage errors, exit 2). Mutant C6 survived the first g1 run (the four steps no longer run in the runner's subshell); fixed by `test-check.sh:192-194` (a failing `trivy --version` fails the trivy step, kills C6) and `:195-198` (a terraform-fmt failure must not print "formatted"; guards the dispatch errexit, N33). Failed before the fix (`target/p13-repair-02/before-check.log`). Mutants N24 (no bound), N25 (`--in-step` accepts any step), N26 (`--in-step` with `--skip`), N33 (dispatch errexit), `mutants.sh:282-286`.
3. **R2-04 NIT.** (a) `test-common.sh:300-320`: a real INT to a bash running `run_timed 20` with a child (started with INT at default through perl); expects 143 at once (under 15 s), the caller's INT trap restored, the child gone. Mutant N27 (`mutants.sh:288`, INT removed from the trap list) killed: "exit 124 after 20 s, expected 143 at once". (b) Mutant N28 (`mutants.sh:289`, `[[ "$dirty" == "false" ]] ||` → `true ||` at `deploy.sh:253`) killed by the existing dirty-label refusal.
4. **R2-05 NIT.** (a) `archive-evidence.sh:171-177` `holds_tf_json_text` (quoted `"prior_state"`, or `"format_version"` together with `"resource_changes"`); `:204-207` excluded as "Terraform plan or state JSON inside a text file", listed in INDEX.md. (b) `:163-169` `is_text`: perl reads the whole file in 64 KiB blocks, a NUL anywhere means not text, a read error counts as not text (fail closed); replaces `grep -I`. Host probe: BSD `grep -Iq ''` returned 0 (text) for a 289 KB file with a trailing NUL and for 1.1 MB and 3 MB single-line files with a late NUL. Header `:44-52`, `scripts/README.md:189`. False-exclusion check: the strings occur only in `target/plans/**` plan JSON (already excluded); no check, script-test or smoke log has them. Tests `test-archive-evidence.sh` fixture `:80-94`; checks `:174-181` (two logs with show-json output excluded; a log that only names `"format_version"` still copied) and `:193-197` (late-NUL file excluded as "not redactable" with its sha256); both failed before the fix. Mutants N29 (prior_state rule removed), N30 (format_version+resource_changes rule removed), N31 (widened to format_version alone, over-excludes), N32 (`while (1)` → `for (1)`, first 64 KiB only), `mutants.sh:291-295`.

## COMMANDS RUN (offline)
`grep -I` probes (0, 1, 0, 0 as above); grep of target/ for the new strings (only target/plans plan JSON); test files before each fix (`before-*.log`, 1 each as intended); dev runs (`dev-*.log`, 0); `shellcheck -x` on 6 changed shell files: 0; `bash scripts/test/run-all.sh target/p13-repair-02/run-all`: 0, twice (the second after the last edit); `mutants.sh` g1 (test-common, test-check, test-package): 1 (C6), then 0 after the fix; g2 (test-deploy, test-plan): 0; g3 (test-rollback, test-cleanup, test-doc-citations): 0; g4 (test-archive-evidence, test-smoke-test): 0; g5 (test-run-experiment, pipeline-workflow, spark, terraform-offline): 0; `bash scripts/check.sh --skip sbt-check --skip smoke-local`: 3.

## TEST RESULTS
run-all (final): "script test files failed: 0"; 17 files PASS: test-archive-evidence 23; test-check 34; test-cleanup 39; test-common 76; test-deploy 77; test-doc-citations 3; test-package 24; test-plan 41; test-rollback 50; test-run-batch-task 27; test-run-experiment 33; test-smoke-test 56; test-terraform-offline 48 terraform test runs; test-run-bounded-pipeline-workflow 31; test-run-bounded-pipeline 36; test-run-bounded-spark 59; test-timeout-cleanup PASS.

mutants.sh (`target/p13-repair-02/mutants/g1..g5/summary.txt`): g1 23/23, g2 16/16, g3 12/12, g4 30/30, g5 20/20; total 101 of 101, all 14 baselines PASS; no source edited after the final g1 run.

## VALIDATION RESULTS
Partial check.sh (`target/p13-repair-02/check-partial.log`; logs `target/check/20261117T151252Z`): agent-files, json-config, shell-syntax ("bash -n: 48 file(s), 0 failed"), shell-lint ("shellcheck: passed"), datasets, terraform-fmt, terraform-init, terraform-validate, terraform-test (12 s), trivy, script-tests (85 s) PASSED; sbt-check, smoke-local SKIPPED; "check.sh: PARTIAL RUN - NOT A PASS (skipped: sbt-check smoke-local; logs target/check/20261117T151252Z)"; CHECK_EXIT=3. The `--in-step` logs contain the real step output; exactly one new directory under `target/check/`.

## ASSUMPTIONS
1. The four shell-code steps are bounded at 600 s each as one process per step, rather than a timeout on every command inside them (matches "others 600 s").
2. Exact quoted-key matching is the right trade-off; a log naming `format_version` without quotes or without `resource_changes` is still archived (tested, N31).
3. A trivy that cannot print its version fails the gate.
4. The macOS bash 3.2 on PATH was used for every run (not recorded separately).

## RISKS
No hook or permission block. The P13-WO-04b run of record predates this repair. The plan-JSON-in-text rule is a heuristic (plain `terraform show` text is not caught; open item for the human). Nested `run_timed` at the outer KILL stage unchanged.

MANUAL ACTION REQUIRED: full `scripts/check.sh` run of record on this tree; then documentation-engineer updates README.md (R2-01 at :855, R2-03); the human decides open item 10 (absolute local paths in archived logs).

BLOCKED-ON OWNER: documentation-engineer (R2-01 `README.md:855`; R2-03). BLOCKED-ON EVIDENCE: the full check.sh run of the current tree. NEXT GATE: full check.sh rerun (C1), documentation-engineer refresh (C2), code-reviewer re-review of the R2-02, R2-04 and R2-05 code changes, the human gate.
