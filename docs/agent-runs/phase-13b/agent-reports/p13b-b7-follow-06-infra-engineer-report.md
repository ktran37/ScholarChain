STATUS: DONE

OWNER: infra-engineer

WORK ORDER: P13B-B7-FOLLOW-06. Three changes:
1. Add an entity-resolution run-time floor to `scripts/run-batch-task.sh` `check_family_args`: refuse a run whose BatchMain `--max-seconds` would be below 495, before any AWS call, citing P13B-B6-REPAIR-02. Add tests and mutants.
2. Fix the ER cost line in `scripts/README.md` (614400 output tokens, about $0.31, input tokens on top) and state the floor and the 435 s per-call timeout.
3. Add the floor to the ER rows of `infra/terraform/README.md`.

**Result:** all three changes are made. The script now refuses an entity-resolution run below the floor before any AWS call. All 17 script test files pass and all 42 mutants are killed. Nothing is blocked on another owner.

**The floor:**
- **Rule.** BatchMain's `--max-seconds` is either the value given in `--args-json` or, when none is given, the value the script appends: `--max-minutes` x 60 - 120 (the stop margin). If that value is below 495, the run is refused.
  - To use the real rule, the stop-margin calculation now runs before `check_family_args`. The function gets two new arguments, the value that would be appended and `--max-minutes`.
  - The argument checks still run first, so `--max-seconds 0` still gets the "integer within 1..86400" message.
- **What it means in practice.** For entity-resolution, `--max-minutes` must be at least 11 (BatchMain then gets 540 s), and a given `--max-seconds` must be at least 495. The loader has no floor.
- **Constants.** `ER_CALL_TIMEOUT_SECONDS=435`, `ER_MIN_BATCH_MAX_SECONDS=495` and the derived `ER_MIN_MAX_MINUTES` (11) sit next to `ER_HTTP_REQUESTS_PER_CALL`.
  - Their comment cites P13B-B6-REPAIR-02 and rule `services-er-call-timeout/1`, and shows the sum 3 x 130000 + 2 x 20000 + 5000 = 435000 ms, plus the 60 s reserve.
  - It says they hold only for the deployed settings (`SCHOLARCHAIN_MODELS_REQUEST_TIMEOUT_MS` 120000, in `modules/runtime` `task_model_limits`, and `maxRetries` 2) and must change with them.
- **Refusal message**, for example: `entity-resolution run-time floor: BatchMain's --max-seconds would be 480 s (appended: --max-minutes 10 x 60 - 120 s stop margin; use --max-minutes 11 or more), below 495 s, one adjudication call's derived timeout of 435 s plus a 60 s reserve at the deployed settings (requestTimeoutMs 120000, maxRetries 2), so BatchMain would exit 2 (USAGE) only after the task started (P13B-B6-REPAIR-02)`.
- **Dry run.** The entity-resolution dry run prints a new line: `ER run-time floor: BatchMain --max-seconds at least 495 s (...; --max-minutes at least 11; P13B-B6-REPAIR-02)`.
- **Headers.** The script's header and the usage line for entity-resolution describe the floor.
- The loader's bounds and the batch-runner bounds are unchanged.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-06/commands.txt
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-06/run-all.out (console output, copied verbatim with Write)
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-06/doc-citations.out (console output, copied verbatim with Write)
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-06/SHA256SUMS
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-06/run-all-logs/ (17 logs, written by run-all.sh)
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-06/mutants-scripts/ (baseline, V9-V50 logs and summary.txt, written by mutants.sh)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/run-batch-task.sh: the floor, constants, dry-run line and header described above.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/test-run-batch-task.sh
  - Two existing stop-margin cases (entity-resolution at 3 min, and entity-resolution with `--max-seconds 1`) are now below the floor, so they use the loader.
  - A new FOLLOW-06 section. Accepted: 495 given at 30 min and at 11 min; 11 min with 540 appended; the dry-run floor line. Refused: 3, 4, 9 and 10 min appended; 494 given (one below the floor); 1 given at 120 min.
  - Also in that section: 495 given at 10 min is refused by the stop margin; `--max-seconds 0` still gets the argument message; the loader at 10 min is accepted with no floor; no AWS calls are made.
  - 99 checks, up from 90.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/mutants.sh: FOLLOW-06 added to the header, and mutants V41-V50:
  - V41: the floor check is removed.
  - V42: the floor is 494.
  - V43: `>=` becomes `>` (495 refused).
  - V44: a given value is ignored.
  - V45: the floor ignores the stop margin.
  - V46: the floor also applies to the loader.
  - V47: the least `--max-minutes` ignores the margin (9).
  - V48: an appended value is ignored.
  - V49: the dry-run floor line is removed.
  - V50: the per-call timeout is 360.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/README.md, the `run-batch-task.sh` section:
  - Calls are now "counted", with up to 3 HTTP requests each.
  - The cost line is now 100 x 3 x 2048 = 614400 output tokens, about $0.31 at $0.50 per million (`model-price-table/2`, not re-verified), input tokens on top. The old 204800 / $0.10 text and "retries ... not bounded" are gone.
  - A new run-time floor passage: 435 s per call, 495 s floor, `--max-minutes` at least 11, a given `--max-seconds` at least 495, valid only for the deployed settings.
  - The stop-margin bullet now says "at least 11 for entity-resolution".
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/README.md
  - The batch image / job entry points row has a floor paragraph, and the dry run is said to print the floor.
  - The "Model output budget" revert sentence notes that 435 s, 495 s and the 11 min minimum come from the 120000 ms timeout and must be recomputed if it is reverted.
  - Step 7 states the floor for entity-resolution.
- Not edited: `infra/terraform/modules/observability/main.tf`. `git diff --stat` shows that file changed against HEAD from earlier Part B follow-ups, not from this run. No `.tf` file was changed.

COMMANDS RUN (one plain command each, absolute paths):
- `bash scripts/test/test-run-batch-task.sh`: exit 1 on the first run. My edit had dropped the space in "ER call budget   : "; I fixed it.
- `bash scripts/test/test-run-batch-task.sh`: exit 0, "PASS: 99 checks".
- `bash -n` on `scripts/run-batch-task.sh`, `scripts/test/test-run-batch-task.sh` and `scripts/test/mutants.sh`: exit 0 each.
- `shellcheck -x` on the same three files: exit 0, no output.
- `bash scripts/test/mutants.sh --log-dir .../p13b-b7-follow-06/mutants-scripts test-run-batch-task.sh`: exit 0.
- `bash scripts/test/run-all.sh .../p13b-b7-follow-06/run-all-logs`: exit 0.
- `bash scripts/test/test-doc-citations.sh`: exit 0.
- `terraform -chdir=infra/terraform fmt -check -recursive`: exit 0.
- `terraform -chdir=infra/terraform/envs/course validate -no-color`: exit 0.
- Read-only greps and seds on the work order, reports, scripts, READMEs and `modules/runtime/main.tf` (the 120000 ms on the entity-resolution task): exit 0. Two greps failed with exit 2 because of bad regex syntax in ugrep; I re-ran them in another form.
- `grep -r -n -o -E "(^|[^0-9])[0-9]{12}([^0-9]|$)"` on the evidence directory (the account-ID check), run before hashing.
- `find scripts/test/evidence/p13b-b7-follow-06 -type f ! -name SHA256SUMS -exec shasum -a 256 {} +`: exit 0.
- `shasum -a 256 -c --quiet scripts/test/evidence/p13b-b7-follow-06/SHA256SUMS`: exit 0, no mismatch.
- `git diff --stat` on the touched files: exit 0.

TEST RESULTS:
- `run-all.sh`: "script test files failed: 0".
  - 17 files: archive-evidence 24, check 34, cleanup 39, common 76, deploy 88, doc-citations 3, package 28, plan 41, rollback 61, run-batch-task 99, run-experiment 33, smoke-test 80.
  - Also: terraform-offline 97 runs (mock provider), bounded-pipeline-workflow 31, bounded-pipeline 36, bounded-spark 59, timeout-cleanup PASS.
- Mutants: "mutants: 42; killed: 42; problems (survived, not applied, failed baselines): 0". The baseline passes. V41-V50 are all killed, for example:
  - "KILLED V43 (... entity-resolution --max-seconds 495 (the floor) at 30 min: expected exit 0, got 1 ...)"
  - "KILLED V44 (... --max-seconds 494 at 30 min (one below the floor): expected a refusal, got exit 0 ...)"
  - "KILLED V45 (... without --max-seconds at 10 min (480 appended): expected a refusal, got exit 0 ...)"
  - "KILLED V46 (... loader, every argument at its lower bound ...: expected exit 0, got 1 ...)"
  - V42 and V47 are killed first by the exact dry-run floor line, not by the 494 refusal case or the refusal message.
- `test-doc-citations.sh`: "PASS: 3 checks".
- `sbt check`: not run. The host rules forbid sbt, and no Scala or build file changed.

VALIDATION RESULTS:
- `terraform fmt -check`: clean. `validate`: "Success! The configuration is valid." Offline mock-provider tests: 97 runs pass.
- `bash -n` and `shellcheck -x`: clean on all three changed scripts.
- Account-ID check: the only 12-digit numbers are the doc example 111122223333 and the archive-evidence fixture 127311923021. No real account ID.
- SHA256SUMS verifies.
- trivy: not run, because no Terraform configuration file changed and the work order names no scan.
- `terraform plan`: not run, under the host rules. With no `.tf` change there is no plan delta, no cost change and nothing destroyed or replaced.

ASSUMPTIONS:
1. The values 435 s, 495 s (435 + 60 s reserve), `maxRetries` 2 and the formula come from service-engineer's P13B-B6-REPAIR-02 report. I did not re-derive them from `ErCallTimeout.scala`. I confirmed from `modules/runtime/main.tf` lines 427-430 that the entity-resolution task's `requestTimeoutMs` is 120000.
2. A given `--max-seconds` below 495 is refused under the same rule, because BatchMain would exit 2 on it just as on an appended one.
3. The $0.31 figure uses the $0.50 per million Haiku output price already cited in `infra/terraform/README.md` (`model-price-table/2`). I did not re-verify it.
4. "The ER rows" of `infra/terraform/README.md` means the batch image / job entry points row and step 7. I also added one revert note to the "Model output budget" row, because reverting that row changes the floor.

RISKS:
- No guard, hook or permission block occurred.
- The aws-api MCP server failed to connect at session start ("Connection closed"). I did not use it; this order forbids AWS calls anyway.
- Nothing ties 435, 495 and `ER_HTTP_REQUESTS_PER_CALL` mechanically to the Terraform timeout or to the client's retry default. If the human reverts the "Model output budget" row, or `maxRetries` changes, the script constants go stale.
  - In the revert case the floor would be too strict, not too loose. By the same rule at 30000 ms the per-call timeout would be 165 s and the floor 225 s (my arithmetic, not run).
- The floor guarantees time for one call only. As P13B-B6-REPAIR-02 says, 100 calls at 435 s do not fit a 3600 s run, and BatchMain stops starting calls instead.

MANUAL ACTION REQUIRED: none for this change, which touches scripts and READMEs only, with no apply. For an entity-resolution approval record, the human uses `--max-minutes` of at least 11 and copies the dry-run cost line: 614400 output tokens at the default, input tokens on top.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: none for this change. The B10 `sbt check` of record on the final tree is still pending and belongs to the orchestrator.

NEXT GATE: code-reviewer re-review of P13B-B7-FOLLOW-06, then the Part B human gate (format, validate, script tests and mutants, human approval). I do not pass my own gate.
