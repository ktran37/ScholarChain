# Phase 16 test report (assembled by the orchestrator)

Phase 16 test runs were offline. The single live actions (the key store and the held-out run) were the human's under signed records.

## `sbt check` (the repository definition of done)

| When | What it gated | Result |
|---|---|---|
| 2026-11-23, orchestrator | WO-01, WO-01b, WO-01c on the tree | exit 0, `[success] Total time: 1661 s`, 0 `[error]` lines |
| 2026-11-23 and 24, agents | WO-01b, WO-01d rounds (entity-resolution, services) | final runs exit 0; one earlier orchestrator run exit 1 at scalafmtCheck only, then fixed |
| 2026-11-24 03:44 and 04:16 local | WO-01e storage and WO-01d round 3 (the last `modules/**` change) | exit 0, 0 `[error]` lines, "Recorded passing gate" |
| 2026-11-24 15:02Z to 16:07Z | inside `p16-evaluation`: the fresh clone `sbt clean check` | exit 0; the last module lines are "Passed: Total 1317, Failed 0, Errors 0" and "Total 127, Failed 0"; "[success] Total time: 1661 s" (frozen log `frozen/p16-evaluation/raw/logs/fresh-clone-sbt-clean-check.stdout`) |

Later commits change only `experiments/**` and `docs/**`; no Scala or build file changed after the 04:16 run.

## Fresh clone

`scripts/check.sh` in the fresh clone: "ALL GATES PASSED (13 steps)" (frozen). It installed the Terraform AWS provider; download or cache not determined.

## Evaluation suite (`experiments/p16-evaluation/tests/run_tests.sh`)

| When | Result |
|---|---|
| Commit 1 (`a7ac013`) | 65 tests OK |
| Commit 1b (`dbd4633`) | 68 tests OK (orchestrator rerun) |
| Before 03b, baseline after the claim | 75 tests: 1 failure, 2 skips (claim-dependent) |
| 03b rounds 1-4 | fail-before 7 failures and 2 errors; 11 and 3; 2; after: 88, 99, 100, 100 OK, 0 skipped; the orchestrator's rerun at round 4: 100 OK |
| 03c | fail-before 9 of 9; after "Ran 109 tests ... OK"; the orchestrator's rerun: "Ran 109 tests in 46.467s OK" |

Experiment tests (`experiments/tests/run_tests.sh`): "Ran 420 tests ... OK" (round 2 of 03b). Script tests (WO-01c): plan 54, deploy 104, cleanup 81, common 83 checks, 125 Terraform test runs, "failed: 0".

## Runs

| Run | Result |
|---|---|
| `p16-er-held-out` | SUCCEEDED, exit 0, 48 of at most 114 calls; run by the human, once |
| `p16-evaluation` | FAILED, command exit 1, 12 of 14 steps exit 0; not retried |
| `p16-replay` | SUCCEEDED, exit 0, 344 s; once |

Fail-before and pass-after lines per work order are in `agent-reports/` and `reviews/`.
