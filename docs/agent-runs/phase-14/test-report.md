# Phase 14 test report (deterministic command output, assembled by the orchestrator)

Raw outputs are under `verification/` and in the evidence archive `verification/evidence-20261119T130329Z/` (`INDEX.md`, `SHA256SUMS`, made by `scripts/archive-evidence.sh`, redacted). Chronology and every live result: `run-status.md`.

## Offline gates

| Run | Command | Result | Evidence |
|---|---|---|---|
| Phase 13b clean package at `8e3e748` | `bash scripts/package.sh` | `PACKAGE_EXIT=0`, dirty false, 3 jars match SHA256SUMS | `docs/agent-runs/phase-13b/part-b/verification/h4-package-8e3e748/` |
| Phase 13b fresh-clone check at `8e3e748` | `bash scripts/check.sh` (fresh clone) | ALL GATES PASSED (13 steps), 4,514 + 127 tests, 0 failed | `docs/agent-runs/phase-13b/part-b/verification/h4-fresh-clone-8e3e748/` |
| P14-WO-01 fix | `bash scripts/check.sh` | ALL GATES PASSED (13 steps), 4,641 tests, 0 failed, 0 `[error]`; "PASS: 98 terraform test runs"; `task_role_s3_writes ... pass` | `verification/p14-wo-01-check/` |
| P14-WO-01 fail-before | `scripts/test/test-terraform-offline.sh` (test added, fix absent) | exit 1, "Failure! 23 passed, 1 failed" | `agent-reports/p14-wo-01-infra-engineer-report.md` |
| P14-WO-02 fail-before | `sbt -batch "rag/testOnly …P14Wo02ConformanceSpec"` | "Failed: Total 11, Failed 4" | `verification/p14-wo-02-03/p14-wo-02-conformance-before.log` |
| P14-WO-03 fail-before | `sbt -batch "services/testOnly …P14Wo03Spec"` | "Failed: Total 5, Failed 4" | `verification/p14-wo-02-03/p14-wo-03-services-fail-before.log` |
| P14-WO-04 fail-before | `sbt -batch "rag/testOnly …P14Wo04ConformanceSpec"` | "Failed: Total 10, Failed 4" | `verification/p14-wo-02-05-check/p14-wo-04-conformance-before.log` |
| P14-WO-02..06 full tree | `bash scripts/check.sh` | ALL GATES PASSED (13 steps); sbt 4,546 module tests + 127 meta-build, 0 failed, 0 `[error]` (rag 426, services 220, adversarial 1,317) | `verification/p14-wo-02-05-check/` |
| P14-WO-07 fail-before | the new smoke test cases against the pre-fix script | FAIL: "the 202 body does not follow the hand-off contract {queryId, mode: async, …}"; the old script accepted `async` | `verification/p14-wo-07/fail-before-mode.log` |
| P14-WO-07 after | `bash scripts/test/test-smoke-test.sh`; `bash scripts/test/run-all.sh`; `bash -n`; `shellcheck -x` | "PASS: 85 checks"; 17 files, "script test files failed: 0"; both exit 0 | `verification/p14-wo-07/` |

## Live runs (course environment, us-east-1, account `********8009`)

| Run | Result | Evidence |
|---|---|---|
| Bootstrap applies 1-3 | 1 and 2 denied by the organization region SCP (nothing created); 3 applied (4 added) | `run-status.md`, "bootstrap" |
| Full applies 1-2 | 1 stopped by an expired session (most of the stack created; 2 resources tainted); 2 applied (9 added, 3 changed, 7 destroyed: 2 approved replacements + 5 task definitions) | `run-status.md`, "full deploy" |
| P14-WO-01 fix apply | applied (5 added, 4 changed, 5 destroyed: task definitions only; loader policy updated) | `run-status.md` |
| Loader attempts 1-6 | 1 TIMEOUT (Voyage 429); 2-3 REFUSED (lease, nothing written); 4-5 INCOMPLETE (429, then 403 on `semantic-context/`); 6 SUCCEEDED | `run-status.md`, "loader attempts" |
| Prompts deploy `54260c8` | applied (5 added, 3 changed, 5 destroyed: task definitions only); revision `services:4` verified; `deployment.json` | `target/deployments/course-20261119T123806Z/` (archived) |
| Smoke 05:41Z, 07:59Z | abstained (no data loaded yet) | `run-status.md` |
| Smoke 08:03Z | HTTP 502 `MODEL_INVALID_OUTPUT` (planner v1 refused 3 times) | `run-status.md` |
| Smoke 12:42Z | HTTP 504 `DOWNSTREAM_TIMEOUT` (planner v2 OK; a store answered late) | `run-status.md` |
| Smoke 12:43Z | API 202 hand-off correct; script refused `"asynchronous"` (fixed by P14-WO-07) | `run-status.md` |
| **Smoke of record 13:01:55Z** | **PASSED**: redirect 301; healthz UP; readyz READY (8 checks); query 202 → job SUCCEEDED; 3 claims, all VERIFIED, with evidence; evidence 200; replay `Idempotency-Replayed: true`; no token 401 | `target/smoke/course-20261119T130155Z/` (archived under `test-reports/target/smoke/`) |
| Alarm check after the smoke | 11 of 12 OK; `embedding-queue-empty` ALARM = designed scale-in alarm | `run-status.md`; `human-gate.md` |
