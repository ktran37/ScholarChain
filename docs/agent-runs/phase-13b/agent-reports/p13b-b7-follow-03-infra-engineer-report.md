STATUS: DONE

All five items are done. Everything was offline: no AWS call of any kind, no Terraform plan, no sbt.

OWNER: infra-engineer

WORK ORDER: P13B-B7-FOLLOW-03 (from review round 8: R8-01, R8-02, R8-03, R8-04, R8-07 Problem 1).
1. Keep BatchMain's `--max-seconds` at least 120 s below the state machine's `maxSeconds` in `run-batch-task.sh`.
2. Make 420 the smoke-test `--job-max-seconds` default and fix the rationale text.
3. and 4. The two comment fixes.
5. Make the README gate row name the 360 s derived job deadline.
Evidence goes under `scripts/test/evidence/p13b-b7-follow-03/` with a SHA256SUMS.

**Per item:**
- **Item 1 (R8-01): FIXED.** In `scripts/run-batch-task.sh`:
  - New constant `STOP_MARGIN_SECONDS=120`. `MAX_SECONDS` (`--max-minutes` x 60) is now computed before the arguments are checked.
  - `--max-minutes` below 3 is refused, because BatchMain would get less than 60 s.
  - A `--max-seconds` above `maxSeconds - 120` is refused, with the bound and the reason in the message.
  - When `--args-json` has no `--max-seconds`, the script appends `--max-seconds <maxSeconds - 120>` (1680 at the default 30 min). That value becomes part of the command and of its command-sha256.
  - The dry run prints a new line, `BatchMain bound  : --max-seconds ... (appended|given ...)`.
  - The margin is documented in the script header, in `scripts/README.md` (run-batch-task.sh section) and in `infra/terraform/README.md` (batch image row).
  - All of these checks run before any AWS call.
- **Item 2 (R8-02): FIXED.**
  - `scripts/smoke-test.sh` now has `JOB_MAX_SECONDS=420`. The help text says `default 420` and gives the 360 s deadline: min(600 s, max(4 x 15000 ms, 3 x 120000 ms)) = 360 s, plus a 60 s margin. Both usage lines say `[--job-max-seconds 420]`.
  - `scripts/README.md` has the same corrections (usage line and the 202 hand-off text).
  - Test fixtures changed from 40 polls / 120 s to 140 polls / 420 s, and a new help-text check was added.
- **Item 3 (R8-03): FIXED.** The comment at `infra/terraform/envs/course/main.tf` around lines 257-261 now says:
  - BatchMain exits 0 at the first empty receive, or at `--max-receives` or `--max-messages` with every message handled.
  - It exits 7 (TIMEOUT) when `--max-seconds` passes first.
  - ECS starts a new task either way.
  - The same wrong claim was also in `infra/terraform/README.md` (batch image row), so I corrected it there too.
- **Item 4 (R8-04): FIXED.** `status` is removed from the `vector_call` field list in the comment in `infra/terraform/modules/observability/main.tf` (lines 69-70). The query text is unchanged.
- **Item 5 (R8-07 Problem 1): FIXED.** The "Model output budget" row in `infra/terraform/README.md` now states:
  - the derived deployed job deadline, `min(600 s, max(4 x synchronousDeadlineMs, 3 x requestTimeoutMs))` = 360 s at 120 s request timeout and 15 s sync deadline (human decision of 2026-11-18);
  - that reverting the row gives 90 s at the 30000 ms default;
  - that the smoke-test default of 420 s covers it.

FILES CREATED:
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-03/` (whole directory):
  - commands.txt
  - SHA256SUMS
  - terraform-fmt-check.log
  - terraform-validate-envs-course.log
  - shellcheck.log
  - test-terraform-offline.log
  - run-all.out and run-all-logs/ (17 logs)
  - trivy-config.log
  - mutants-scripts.out and mutants-scripts/ (summary.txt, 2 baseline logs, 37 mutant logs)

FILES MODIFIED (this order's hunks only; the tree also carries earlier uncommitted Part B changes):
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/run-batch-task.sh`
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/smoke-test.sh`
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/README.md`
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/test/test-run-batch-task.sh`:
  - CMD now has `--max-seconds 1680` appended; new `ARGS_EXPLICIT`.
  - Per-family fixtures changed from 86400/3600 to 1680.
  - New stop-margin section.
  - The poll test moved to `--max-minutes 3`: 26 polls, maxSeconds 180, BatchMain 60.
  - The "bound above the record" test now uses explicit args.
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/test/test-smoke-test.sh`
- `/Users/ktran/Downloads/cs441/ScholarChain/scripts/test/mutants.sh` (new mutants V21-V27 and S16-S18; header updated)
- `/Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/envs/course/main.tf` (comment only)
- `/Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/modules/observability/main.tf` (comment only)
- `/Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/README.md`

COMMANDS RUN (exit status):
- `bash scripts/test/test-run-batch-task.sh`: 0 (PASS: 71 checks)
- `bash scripts/test/test-smoke-test.sh`: 0 (PASS: 80 checks)
- `terraform fmt -check -recursive` (infra/terraform): 0, no output (run twice; the second run went into the log)
- `terraform validate -no-color` (envs/course): 0, "Success! The configuration is valid." (run twice)
- `shellcheck -x` on the 5 changed scripts: 0, no output (run twice)
- `bash -n` on each of the 5 scripts, one call per file: 0 each. My first `bash -n` call passed all five files at once, which checks only the first file, so I re-ran it per file.
- `bash scripts/test/test-terraform-offline.sh`: 0 (97 terraform test runs pass)
- `bash scripts/test/run-all.sh <evidence>/run-all-logs`: 0 (17 files PASS, "script test files failed: 0")
- `trivy config --exit-code 1 --skip-check-update infra/terraform`: 0
- `bash scripts/test/mutants.sh --log-dir ... test-run-batch-task.sh test-smoke-test.sh`: 0 ("mutants: 37; killed: 37; problems ...: 0")
- `bash scripts/test/test-doc-citations.sh`: 0 (3 checks). I re-ran it because I edited `scripts/README.md` while run-all was running; this test reads only `infra/terraform/README.md`.
- Account-ID grep of the evidence directory: 0. The only 12-digit numbers are 111122223333 and the `test-archive-evidence.sh` fixture 127311923021, which is also in the p13b-b7-follow-02 evidence. No real account ID.
- `find ... -exec shasum -a 256 {} + > SHA256SUMS`: 0. Then `shasum -a 256 -c SHA256SUMS`: 0, every line OK.
- Read-only inspection (`ls`, `grep`, `sed -n`, `cat`, `git diff --stat`): 0.

TEST RESULTS:
- `test-run-batch-task.sh`: "PASS: 71 checks". The new stop-margin checks cover:
  - 1680 appended at 30 min, 60 at 3 min, 7080 at 120 min;
  - an explicit 1680 kept and not appended again; a smaller value kept where it was given;
  - refused: 1681, 1800 and 3600 at 30 min; 61 at 3 min; 7081 at 120 min; `--max-minutes` 1 and 2;
  - no AWS call in any of these.
- `test-smoke-test.sh`: "PASS: 80 checks". Default bound: "still RUNNING after 140 polls (--job-max-seconds 420)", plus the help-text check.
- run-all: 17/17 PASS. terraform offline: 97 runs pass.
- Mutants: 37/37 killed. New ones:
  - V21: no append
  - V22: margin 0
  - V23: refusal disabled
  - V24: off by one
  - V25: `--max-minutes` minimum disabled
  - V26: appends maxSeconds
  - V27: margin computed from a fixed 30 min
  - S16: old 120 default
  - S17: wrong deadline in the help
  - S18: old default in the help
- sbt: not run (forbidden by the work order). The changes are scripts, Terraform comments and READMEs only.

VALIDATION RESULTS: fmt clean; validate passes; shellcheck clean; `bash -n` clean on each file; trivy config exit 0; SHA256SUMS verifies.

Evidence sha256 (repo-relative):
- 1439b8b60c015db7e6a1f18142eaf3820fd73351d3d10c593a4848c78549490f  scripts/test/evidence/p13b-b7-follow-03/SHA256SUMS
- d926c89cdc28b6ff62b16527585c62e2a984fa34b50c66f2715031bc35d7d03f  commands.txt
- 58cf9915d1290d63a986513dd9092e0c9a7c67a61d054f4ec60df3028f79e62a  run-all.out
- 90331e443e2b2b4b84a3833533905b0e73a0fc9e57496a3261c80f83cebded8e  mutants-scripts.out (identical to mutants-scripts/summary.txt)
- ed67f52fadec3f67209eb46f1eaa3d6a0611648a33c36239c65d58f3d59684aa  test-terraform-offline.log
- f7997225125835fdd14060ac776d273f394b874f9a481b9e2122c83dc8adc5c1  terraform-validate-envs-course.log
- e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855  terraform-fmt-check.log (empty)
- e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855  shellcheck.log (empty)
- 1c6a5012e25fd278286450c04d2165311f7b47a6c9729045dbcd887daca638a2  trivy-config.log
All other files (run-all-logs/*, mutants-scripts/*) are listed in SHA256SUMS.

ASSUMPTIONS:
1. 120 s is the right margin, as the review suggested: container start, `StopWaitMs` 10 s, closing the clients and flushing the log. It has not been measured live.
2. The script appends the bound at the end of the arguments. BatchMain parses `--name value` pairs in any order, so position does not matter. The family rules allow at most 8 arguments, so appending 2 stays well under `MaxArgs` 63.
3. The 360 s deadline and the 90 s revert value come from the formula as the round-8 review quotes it (`DeployedComposition.scala:232-245`) at sync 15000 ms. The "human decision of 2026-11-18" wording comes from the work order.
4. The account-ID fixture 127311923021 is a test input, not a real account (it is defined in `test-archive-evidence.sh`).

RISKS:
- Guard block, quoted verbatim. I did not work around it. Instead I ran each step as its own plain command with output redirected into the evidence directory:
  "PreToolUse:Write hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh
    What: infra-engineer may not write /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/scratchpad/evidence-f03.sh (outside its owned territory)
    Why: One artifact class has exactly one owning agent; infra-engineer owns only: ^(infra/terraform/|scripts/|\.github/workflows/)
    Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it."
- Behaviour change: a record written before this change for a command without `--max-seconds` no longer matches, because the command-sha256 now includes the appended pair. No such record exists for a live run yet. `--max-minutes` 1 and 2 are now refused.
- Residual risk: when ECS stops the worker service (deployment or scale-in), no summary is written. Only the optional SIGTERM hook in BatchMain would close that, and it belongs to service-engineer.
- No IAM, KMS, network or resource change. The Terraform edits are comments only, so there is no plan delta and no cost change.
- No Bash command contained "secret", "credentials" or ".key".

MANUAL ACTION REQUIRED: none for this order. At the Part B gate the human reads R5-01 together with the 360 s deadline, which is now in one README row.

BLOCKED-ON OWNER:
- Optional, not required for this order: service-engineer, a SIGTERM shutdown hook in BatchMain that writes the `batch_run` summary within the ECS stop timeout (R8-01 option).

BLOCKED-ON EVIDENCE: none.

NEXT GATE: code-reviewer re-checks the R8-01 and R8-02 script changes and the text fixes. Then B8 (test-engineer), the final `sbt check` of record, and the Part B human gate.
