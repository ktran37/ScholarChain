# P13-WO-05 round 3: code-reviewer report (saved by the orchestrator)

Saved by the orchestrator from the reviewer's final message (2026-11-17T15:50Z); the reviewer has no write tools. Text as returned, in Markdown; the report contract is lightly condensed.

**Verdict: APPROVE, on one condition (C1 below).** I checked R2-01, R2-02, R2-04 (a)(b) and R2-05 in the code, the text and the tests, and all are closed. R2-03 is closed in the text, but its link target does not exist yet. All 10 new mutants, N24 to N33, are in `scripts/test/mutants.sh` and were killed: 101 of 101 in total, every baseline PASS. REPAIR-02 adds no MAJOR defect. It adds one MINOR, P13-R3-01: `archive-evidence.sh` wrongly excludes a real test log from every archive of a check run. That exclusion fails closed (nothing secret is copied), has no effect in Phase 13, and the human should decide when it is fixed, because a fix invalidates the run of record again.

**C1.** I could not see the result of the P13-WO-04c run. When I last looked (about 15:42Z), `target/check/20261117T153905Z/` showed agent-files, json-config, shell-syntax and shell-lint PASSED, and sbt-check still running (`05-sbt-check.log` growing). The `--in-step` shell-lint log holds the real shellcheck output. The approval holds only if that run ends with `CHECK_EXIT=0` and `check.sh: ALL GATES PASSED (13 steps; logs target/check/20261117T153905Z)`, with `smoke-local/sbt-assembly.log` and `smoke-local.json` under that directory. The code files must also still match `target/p13-wo-04c/code-files-at-start.sha256` after the run. After that, `docs/agent-runs/phase-13/verification/p13-wo-04c/` must be created, because `README.md:859` and `scripts/README.md:72,140` already link to it.

## Closure of the round-2 findings

| ID | Status | Evidence |
|---|---|---|
| R2-01 MINOR | closed (D14 exception, text) | `scripts/README.md:16`, `:188`; `archive-evidence.sh:78-82`; `README.md:855`, `:867`. All four say the same thing: `--upload` is the one AWS-changing action without a record, adds objects only under a new `evidence/` prefix, refuses a non-empty prefix, needs `--profile`, and is unused in Phase 13 (O5). This matches run-status D14. The code is unchanged and the prefix refusal is still there (`:445-453`; mutant A8 killed). |
| R2-02 NIT | closed | `check.sh:93-94`, `:141`, `:148/159/170/215`. All 13 steps now have a bound. `test-check.sh:130-150` checks a 13-row bound table in step order, exactly 13 timeout calls, and no `--foreground`. `:152-154` checks one log directory per run. `:227-245` checks that `--in-step` usage errors exit 2. Header `:68-75` and `scripts/README.md:12,66` are now accurate. Mutants N24, N25, N26 and N33 killed (g1). |
| R2-03 NIT | closed in text; the link target is pending (C1) | `README.md:855` now names the review-only plan as the only AWS read. `README.md:859` and `:864` name P13-WO-04c, consistent with `scripts/README.md:72,140,217,221,231,232,235`. |
| R2-04 (a) NIT | closed | `test-common.sh:300-320` sends a real INT to the script while it waits in `run_timed`. It expects exit 143 within 15 s, the child gone, and the caller's INT trap restored. Mutant N27 (INT dropped from the trap list) is killed: "exit 124 after 20 s, expected 143 at once". |
| R2-04 (b) NIT | closed | Mutant N28 (`deploy.sh:253` dirty-label condition) is killed by the existing refusal test (g2). |
| R2-05 NIT | closed (but see R3-01) | `archive-evidence.sh:163-169`: `is_text` reads the whole file in 64 KiB blocks with perl. A read error counts as not text (exit 2) and an open failure gives a non-zero status, so both are excluded; it fails closed. `:174-177` and `:204-207`: `holds_tf_json_text`, listed in INDEX.md. Tests at `test-archive-evidence.sh:80-95,174-181,193-197`. Mutants N29 to N32 killed (g4). |

Mutant summary files: `target/p13-repair-02/mutants/g1..g5/summary.txt` show 23 + 16 + 12 + 30 + 20 = 101 mutants, all killed, every baseline PASS, and "problems: 0" in each group.

## Review of the REPAIR-02 code

- **`--in-step` in `check.sh`: sound.** Cannot skip a gate or fake a pass: `--in-step` accepts only the four steps in `IN_STEPS` (`:109`) and cannot be combined with `--skip` or `--only` (`:119`). It dispatches at `:268-271`, before the runner, so it never creates `LOG_DIR` or `summary.txt` and never prints "ALL GATES PASSED". The runner always calls the in-step bodies through `in_step_timed`. An `--in-step` call exits 0, but so do `--list` and `--help` already. The pass signal of record is the "ALL GATES PASSED" line together with exit 0, as both READMEs say. A failing step still stops the run with exit 1: the body is called as a plain command under `set -e`; its first failing command, its `return 1`, or a false final `((...))` ends the child process with a non-zero status; `run_timed` returns that status, the step subshell returns it, and the runner exits 1 (`:302-308`). Every one of the four steps has a fail case (`test-check.sh:181-183,187,197,200`), and `:198` shows that the line after a failing `terraform fmt` is not printed (N33). One log directory per run, tested at `:152-154`. No nesting: no in-step body calls `run_timed` itself; sourcing `common.sh` again has no side effects (`common.sh:14-40`).
- **The INT test (`test-common.sh:300-320`)** is sound. The script is started through perl with INT at its default, so the trap can be installed, and the restored trap is checked through `trap -p INT`.
- **`is_text`** is correct, including for an empty file (read returns 0, so it counts as text) and for a NUL byte anywhere in the file.
- **`holds_tf_json_text`** fails closed: a read error falls through to `is_text`, which excludes the file. However, it falsely excludes real evidence (R3-01).

## New finding

**P13-R3-01 MINOR (owner infra-engineer): `holds_tf_json_text` excludes the archive script's own test log from every check-run archive.**
- Where: `scripts/archive-evidence.sh:174-177` uses a fixed-string match on `"prior_state"`, or on `"format_version"` together with `"resource_changes"`. `scripts/test/test-archive-evidence.sh:181` prints an `ok` line that contains those quoted keys verbatim. The fail messages at `:176-180` contain them too.
- Evidence: `target/check/20261117T151252Z/script-tests/test-archive-evidence.log`, line 9: `ok - P13-R2-05: a log holding terraform show -json output ("prior_state", or "format_version" with "resource_changes") is never copied ...`. That test file is unchanged since that run, so the P13-WO-04c run will write the same line.
- Failure scenario: in Phase 14, `archive-evidence.sh --out ...` gathers `target/check/` (`:294`). Every check run's `script-tests/test-archive-evidence.log` is then left out of the archive with the misleading rule "Terraform plan or state JSON inside a text file". So the passing test log of the archive script itself is missing from every evidence archive. The same happens for `target/script-tests/`.
- Impact: it fails closed, nothing secret is copied, and the row appears in INDEX.md. Phase 13 is not affected, because its `verification/` copies are made with `cp` (run-status H8). The fixture has no case where a genuine log, which only mentions the keys in prose, must still be gathered, so tests and mutants cannot catch this.
- Fix: (a) match the keys as JSON keys, followed by a colon (ERE `"prior_state"[[:space:]]*:`, and `"format_version"[[:space:]]*:` together with `"resource_changes"[[:space:]]*:`; `terraform show -json` and `jq` output always have the colon; prose does not); and/or (b) reword the test's ok and fail messages so they do not quote the keys; plus (c) a fixture: a log line that names the keys in prose with no colon must be gathered, with a mutant that drops the colon requirement.
- Cost of fixing now: it changes code hashed for P13-WO-04c, so the run of record would have to be redone.

No other new defects.

## README.md:842-878 and scripts/README.md

- They agree with each other and with run-status.md: the prerequisite set; the last line and exit codes; the D14 exception, worded the same in both; P13-WO-04c for both the check.sh and the smoke run of record; H4 (`README.md:860`, `scripts/README.md:83`); H1 (the review-only plan commands are the same in `README.md:873-874`, `scripts/README.md:54-55` and run-status H1); O1 to O7 (`README.md:855,864,866,867`).
- Anchors resolve to the run-status headings ("Human decisions during the run (2026-11-17, in chat, question card)", "Overrides of the work order (with justification)") and to the scripts/README.md "Review-only plan" heading.
- One owner per change: `git diff -U0 -- README.md` shows one hunk (`@@ -841,0 +842,37`). `git status --porcelain` on `.claude CLAUDE.md docs/agents.md .mcp.json modules build.sbt project` is empty.
- One open item: the link target `verification/p13-wo-04c/` does not exist yet (C1).
- `scripts/README.md:189` describes the R2-05 rule accurately. Once R3-01 is fixed it should say "as JSON keys (followed by `:`)".

## Open items for the human (consolidated)

1. C1: confirm that P13-WO-04c ends with `CHECK_EXIT=0` and "ALL GATES PASSED (13 steps; …)", with smoke-local `--build` evidence and the start-of-run hashes unchanged; then the orchestrator creates `verification/p13-wo-04c/`.
2. P13-R3-01: either fix it now (keeping D13's "nothing carried to Phase 14", at the cost of a new full run of record, P13-WO-04d), or carry it as a named item that must be closed before the first real `archive-evidence.sh` run in Phase 14.
3. H1: run the review-only `plan.sh` after approval.
4. H2: confirm what D7's preserve list means.
5. H3: accept that `terraform apply` runs without a timeout.
6. H4: run `package.sh` from the clean commit, and `check.sh` from a fresh clone after the commit.
7. H5: accept the masked account `********<last 4>` as "target account".
8. H6: accept that the dataset `--xml-checks` stay NOT-RUN.
9. H7: accept the residual: plan and apply text on the terminal and in the gitignored logs.
10. H8: accept the absolute local paths (including the OS user name) in the committed evidence logs, or ask for them to be redacted.
11. The plan-JSON-in-text rule is a heuristic: plain `terraform show` text is not caught (infra-engineer RISKS). Accept it as a residual.

## Report contract (condensed)

STATUS: DONE. OWNER: code-reviewer. WORK ORDER: P13-WO-05 round 3. FILES CREATED/MODIFIED: none.

COMMANDS RUN: exit 0: `git diff --stat`; `ls -la` on target/p13-repair-02/ and mutants/, target/check/, target/p13-wo-04c/, target/check/20261117T153905Z (three times), target/check/20261117T151252Z and script-tests/; `git status --porcelain -- .claude CLAUDE.md docs/agents.md .mcp.json modules build.sbt project` (empty); `git diff -U0 -- README.md`; `.claude/hooks/validate-agent-files.sh --all` (VALIDATION PASSED, 18 agents). Blocked: `grep -n "run_timed" …/scripts/lib/common.sh` (own error; redone with Read). Read tool on the round-2 review, repair-round-02.md, the REPAIR-02 report, run-status.md, check.sh, common.sh, test-common.sh:255-336, test-check.sh, mutants.sh:270-300, archive-evidence.sh, test-archive-evidence.sh:70-204, README.md:838-882, scripts/README.md, the g1..g5 summary files, several 151252Z script-test logs, the 04c check.log, start.txt and 04-shell-lint.log.

TEST RESULTS: not run (outside the allowlist). From the evidence: REPAIR-02 run-all 17 files, 0 failed; mutants 101 of 101; partial check.sh 151252Z exit 3, every step that ran PASSED; P13-WO-04c in sbt-check at about 15:42Z.

VALIDATION RESULTS: VALIDATION PASSED; no constitutional or module path changed; README.md has one hunk.

ASSUMPTIONS: target/ and phase-13 files faithful; the P13-WO-04c script-tests log will contain the same test-archive-evidence ok line as 151252Z; the reviewer could not search 05-sbt-check.log for the R3-01 strings and judged them unlikely.

RISKS: one guard block (own error), verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: grep -n "run_timed" /Users/ktran/Downloads/cs441/ScholarChain/scripts/lib/common.sh Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." R3-01 as above.

MANUAL ACTION REQUIRED: the human decides R3-01 and open items 3-11; the orchestrator creates verification/p13-wo-04c/ after C1.

BLOCKED-ON OWNER: infra-engineer for R3-01 if fixed now (`archive-evidence.sh:174-177`, `test-archive-evidence.sh:176-181`, `scripts/README.md:189`).

BLOCKED-ON EVIDENCE: the final P13-WO-04c result.

NEXT GATE: P13-WO-04c ALL GATES PASSED and archived; the human's decision on R3-01; then the human gate and the commit.
