STATUS: DONE
OWNER: infra-engineer
WORK ORDER: P13B-B7-FOLLOW-05. Fix R10-02: the entity-resolution dry-run cost line in `scripts/run-batch-task.sh` now states N counted calls, up to 3 HTTP requests each, at most N x 3 x 2048 output tokens, with input tokens on top. The test and mutants are updated to match. Fix R10-03: README step 7 no longer lists `embedding` as a one-off family.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-05/commands.txt
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-05/run-all.out (the console output of run-all.sh, copied verbatim with the Write tool because redirects are not allowed)
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-05/SHA256SUMS
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-05/run-all-logs/ (17 logs, written by run-all.sh)
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/evidence/p13b-b7-follow-05/mutants-scripts/ (baseline, V9-V40 logs and summary.txt, written by mutants.sh)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/run-batch-task.sh
  - New constant `readonly ER_HTTP_REQUESTS_PER_CALL=3` (1 + maxRetries 2), with a provenance comment citing R10-01/02, the human decision of 2026-11-18 and P13B-B6-REPAIR-02.
  - The header comment is updated.
  - The dry-run line is now: `ER call budget   : at most <N> counted Anthropic adjudication calls (min(100 llm.maxCalls, --max-pairs <P>)), up to 3 HTTP requests each (1 + maxRetries), each request with up to 2048 output tokens: at most <N*3*2048> output tokens (<N> x 3 x 2048), input tokens on top`. At the default that is 614400.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/test-run-batch-task.sh: the exact-text assertion for the default run (614400) and the `er_budget` helper (`$3 * 3 * 2048`, used at 1, 99, 100, 101 and 10000 pairs) are updated, and so is the ok message.
- /Users/ktran/Downloads/cs441/ScholarChain/scripts/test/mutants.sh: the header lists FOLLOW-05. New mutants:
  - V38: requests per call 3 -> 1.
  - V39: the total drops the request factor.
  - V40: the "input tokens on top" qualifier is removed.
- /Users/ktran/Downloads/cs441/ScholarChain/infra/terraform/README.md
  - R10-03, step 7: now reads "loader or entity-resolution". It says `embedding` is not a one-off family: it runs only as the embedding-worker service, and `run-batch-task.sh` refuses it (P13B-R3-04 b, P13B-R10-03).
  - Line 89, the ER cost row: changed to match the new dry-run line, which the work order asks for ("match the README rows"). It now says counted calls of up to 3 HTTP requests each, 100 x 3 x 2048 = 614400 output tokens, $0.31 at $0.50 per million (the price is from `model-price-table/2`, not re-verified), input tokens on top.

COMMANDS RUN (all from the repo root, one plain command each):
- `bash -n scripts/run-batch-task.sh`: exit 0
- `bash -n scripts/test/test-run-batch-task.sh`: exit 0
- `bash -n scripts/test/mutants.sh`: exit 0
- `shellcheck -x scripts/run-batch-task.sh scripts/test/test-run-batch-task.sh scripts/test/mutants.sh`: exit 0, no output
- `bash scripts/test/test-run-batch-task.sh`: exit 0, "PASS: 90 checks"
- `terraform -chdir=infra/terraform fmt -check -recursive`: exit 0, no output
- `terraform -chdir=infra/terraform/envs/course validate -no-color`: exit 0, "Success! The configuration is valid."
- `bash scripts/test/run-all.sh scripts/test/evidence/p13b-b7-follow-05/run-all-logs`: exit 0, "script test files failed: 0"
- `bash scripts/test/mutants.sh --log-dir scripts/test/evidence/p13b-b7-follow-05/mutants-scripts test-run-batch-task.sh`: exit 0, "mutants: 32; killed: 32; problems ...: 0"
- `grep -r -n -o -E "(^|[^0-9])[0-9]{12}([^0-9]|$)" scripts/test/evidence/p13b-b7-follow-05`: the account-ID check, run before hashing
- `find scripts/test/evidence/p13b-b7-follow-05 -type f ! -name SHA256SUMS -exec shasum -a 256 {} +`: exit 0
- `shasum -a 256 -c scripts/test/evidence/p13b-b7-follow-05/SHA256SUMS`: every entry OK

TEST RESULTS:
- `run-all.sh`: 17 files, 0 failed. Counts per file:

| Test file | Result |
|---|---|
| archive-evidence | 24 |
| check | 34 |
| cleanup | 39 |
| common | 76 |
| deploy | 88 |
| doc-citations | 3 |
| package | 28 |
| plan | 41 |
| rollback | 61 |
| run-batch-task | 90 |
| run-experiment | 33 |
| smoke-test | 80 |
| terraform-offline | 97 runs |
| bounded-pipeline-workflow | 31 |
| bounded-pipeline | 36 |
| bounded-spark | 59 |
| timeout-cleanup | PASS |

- Mutants for `test-run-batch-task.sh`: the baseline passes and 32/32 are killed. V38-V40 are new. V34-V37 are killed against the new line, for example "V38 ... FAIL: expected 'ER call budget   : at most 100 counted Anthropic adjudication calls ... up to 3 HTTP requests each (1 + ma...".
- `sbt check`: not run. The host rules forbid sbt, and no Scala or build file was changed.

VALIDATION RESULTS:
- `fmt -check`: clean. `validate`: valid. Offline mock-provider tests: 97 runs pass.
- `bash -n` and `shellcheck -x`: clean on all three changed scripts.
- Account-ID check: the only 12-digit numbers are the doc example 111122223333 and the archive-evidence fixture 127311923021. No real account ID.
- SHA256SUMS verifies.
- trivy: not run. No Terraform configuration changed, only `infra/terraform/README.md` and scripts. FOLLOW-05 does not list a scan.
- `terraform plan`: not run against AWS, as the host rules require. There is no plan delta: no `.tf` file changed.

ASSUMPTIONS:
1. One counted ER call sends up to 3 HTTP requests (1 + maxRetries 2). This comes from R10-01's code reading of the Anthropic client and the work order's context line. The script constant `ER_HTTP_REQUESTS_PER_CALL=3` is not tied mechanically to the client's retry setting.
2. The derived per-call timeout from P13B-B6-REPAIR-02 is taken as the human's decision and the routed work. No B6-REPAIR-02 report existed in `agent-reports/` when I checked, so I have not verified that it is implemented.
3. The $0.31 figure in the README row uses the $0.50 per million Haiku output price already cited elsewhere in the same README (`model-price-table/2`). I did not re-verify it.

RISKS:
- No guard or permission block occurred.
- B6-REPAIR-02 tells BatchMain to refuse an ER run whose `--max-seconds` cannot fit one call, about 120000 ms x 3 plus backoff (roughly 360 s or more). `run-batch-task.sh` still accepts entity-resolution with `--max-minutes` as low as 3 (BatchMain gets 60 s) up to about 8, and BatchMain would then refuse only after the task has started. The fix is to raise the script's lower bound for entity-resolution, and it needs the derived value from service-engineer's report. I did not change this because it is outside this work order.
- The dry-run bound counts output tokens only. Input tokens, and any request that runs past an abandoned per-call timeout, are stated as being on top and are not counted.

MANUAL ACTION REQUIRED: none for this change, which is scripts and README only, with no apply. When writing an ER approval record, the human copies the new dry-run cost line: 614400 output tokens at the default, input tokens on top.

BLOCKED-ON OWNER: none for this work order. The orchestrator should route the ER `--max-minutes` lower-bound follow-up above to infra-engineer once service-engineer reports the derived ER timeout value from P13B-B6-REPAIR-02.

BLOCKED-ON EVIDENCE: none for this change. The B10 `sbt check` of record on the final tree is still pending, and it belongs to the orchestrator.

NEXT GATE: code-reviewer re-review of R10-02 and R10-03, then the Part B human gate. That gate covers format, validate, the script tests and mutants, and human approval.
