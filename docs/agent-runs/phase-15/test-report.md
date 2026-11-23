# Phase 15 test report (assembled by the orchestrator)

All logs are under [`verification/test-logs/`](verification/test-logs/). Each log is the saved output of the command its name or header gives. Phase 15 test runs were offline: AWS live runs are the experiments themselves, reported in [`docs/experiments.md`](../../experiments.md).

## `sbt check` (the repository definition of done)

Each code change that touched Scala or the build was gated by one full `sbt check`. The test counts below are the sums of the module "Passed: Total" lines in each log.

| Log | Change it gated | Tests | Failed |
|---|---|---|---|
| `wo12-sbt-check.log` | run-ID goldens (WO-12) | 4,757 | 0 |
| `sbt-check-04a.log` | loader lease and Voyage batching (WO-04a) | 4,775 | 0 |
| `sbt-check-05a.log` | shared evidence lookup (WO-05a) | 4,788 | 0 |
| `wo01b-sbt-check.log` | Hadoop export (WO-01b) | 4,795 | 0 |
| `sbt-check-wo14.log` | evidence-lookup writer (WO-14) | 4,813 | 0 |
| `sbt-check-wo15.log` | capped vector load (WO-15) | 4,832 | 0 |
| `sbt-check-wo17-18.log` | Spark configuration and vector-cap wiring (WO-17/18), **first attempt** | 3,405 | **2 failure lines** |
| `sbt-check-final.log` | the offline preparation, after the WO-17/18 repairs | 4,849 | 0 |
| `sbt-check-p15-wo-26-27.log` | Spark `copyFile` FileSystem fix (WO-26); C and F send fixes (WO-27) | 4,852 | 0 |
| `sbt-check-wo32-33.log` | C collector and sender (WO-32/33) | 4,852 | 0 |
| `sbt-check-wo37.log` | D and E preparation (WO-37) | 4,852 | 0 |
| `sbt-check-wo38.log` | Hadoop candidate cap for B (WO-38) | 4,863 | 0 |
| `sbt-check-b.log` | B preparation (WO-39/40) | 4,871 | 0 |
| `sbt-check-er.log` | ER overflow fix (WO-43) | 4,882 | 0 |
| `sbt-check-wo48.log` | storage-loader/13 (WO-48) | 4,893 | 0 |
| `sbt-check-wo49.log` | gated loader events (WO-49), exit code 0 | 4,895 | 0 |
| `sbt-check-wo50.log` | storage-loader/14 (WO-50), exit code 0 | 4,900 | 0 |
| `sbt-check-wo54.log` | `emit` hardening and new tests (WO-54), exit code 0 | **4,910** | 0 |

`sbt-check-wo17-18.log` is a failing run, reported here and not hidden. The WO-15/17/18 review began as REQUEST CHANGES, the failures were repaired in that round, and `sbt-check-final.log` passed.

## Fail-before and pass-after evidence for behaviour changes

| Change | Fail-before | Pass-after |
|---|---|---|
| WO-01b Hadoop export | `wo01b-failbefore.log`, plus a mutation run in `wo01b-mutation.log` | `wo01b-after.log` |
| WO-13 and WO-14 evidence lookup | `wo13-fail-before*.log`, `wo14-fail-before.log` | `wo13-after2.log`, `wo14-services-test.log` |
| WO-15 capped vector load | `wo15-fail-before.log` | in `sbt-check-wo15.log` |
| WO-21a and WO-24 infrastructure | `p15-wo-21a-fail-before-summary.txt`, `p15-wo-24-fail-before-summary.txt`, `p15-wo-24a-fail-before-summary.txt` | the matching `*-check-summary.txt` and Terraform test logs |
| WO-40 and WO-41 | `fail-before-wo40.log`, `fail-before-wo41.log` | `experiment-tests-wo40.log`, `storage-test-wo41.log` |
| WO-49 gated events | `wo49-fail-before.log` (2 of 30 failed) | `wo49-pass-after.log` (30 of 30) |
| WO-50 parallelism LOW | `wo50-fail-before.log` (17 of 78 failed) | `wo50-pass-after.log` (78 of 78) |
| WO-53 stage_run and ledger | `wo53-fail-before.log` (12 failures, 2 errors) | `wo53-pass-after.log` (19 OK) |
| WO-54 `emit` and tests | `wo54-fail-before.log` (2 of 10 failed; a mutation section shows the create→record mutant killed) | `wo54-pass-after.log` (25 of 25) |
| WO-55 derived output | `wo55-fail-before.log` (20 failures, 5 errors) | `wo55-pass-after.log` (27 OK) |
| WO-57 EMR pending work | `wo57-fail-before.log` (14 tests, failures=6, errors=7) | `wo57-pass-after.log` (14 OK) |
| WO-59 EMR CPU, post-gate | `wo59-fail-before.log` (16 tests, 15 failing, failures=60 with subtests) | `wo59-pass-after.log` (16 OK) |

## Experiment suite (`experiments/tests/run_tests.sh --mutants`)

| Log | Tests | Mutants killed |
|---|---|---|
| `p15-wo-22-experiment-tests.log` | 126 | 59 / 59 |
| `p15-wo-25-experiment-tests.log` | 141 | 64 / 64 |
| `p15-wo-27-experiment-tests.log` | 165 | 75 / 75 |
| `experiment-tests-wo33.log` | 209 | 94 / 94 |
| `experiment-tests-wo37.log`, `-wo37c`, `-wo37d` | 236, 247, 247 | 118, 124, 125 (all killed) |
| `experiment-tests-wo40.log`, `-wo40a`, `-wo40b`, `-wo40c` | 268, 272, 285, 292 | 138, 144, 154, 163 (all killed) |
| `experiment-tests-wo44.log` | 299 | 172 / 172 |
| `experiment-tests-wo45.log`, `-wo46`, `-wo47` | 313, 327, 344 | 185, 196, 210 (all killed) |
| `experiment-tests-b-tests-commit.log` | 344 | 210 / 210 |
| `experiment-tests-wo53.log` | 363 | 219 / 219 |
| `experiment-tests-wo55.log` | 390 | 250 / 250 |
| `experiment-tests-wo57.log` | 404 | 269 / 269 |
| `experiment-tests-wo59.log` (post-gate) | **420** | **329 / 329** |

## Terraform (offline)

| Log | Result |
|---|---|
| `terraform-checks-wo51.log` | fmt exit 0; validate exit 0; offline suite "PASS: 124 terraform test runs" |
| `terraform-checks-wo52.log` | fmt exit 0; validate exit 0; offline suite "PASS: 124" |
| `p15-wo-21a-terraform-test.log`, `p15-wo-24a-terraform-test.log` | infrastructure repair tests |

## Reproducibility

`derive-all-replay-wo56.log`: the orchestrator replayed `derive_all.py` into a directory outside the repository, at HEAD `862c02c` and 2026-11-23T04:23:14Z. The result was "34 files, 12 steps, combine chain problems: none", exit 0, and `diff -r` against `verification/derived/` was empty. The INDEX.json sha256 is `b4e9caed…` (experiment-derive/2).

`derive-all-final-wo57.log`: after P15-WO-57 (experiment-derive/3) and its review, the orchestrator generated the final set at 2026-11-23T05:58:40Z. The result was "44 files, 12 steps, combine chain problems: none", exit 0. `diff -r` against the reviewed trial was empty, `shasum -c` reported 0 failures, and the INDEX.json sha256 is `f977e799…`. This set replaced `verification/derived/`; the 34 experiment-derive/2 data files are byte-identical.

`derive-all-final-wo59.log` (post-gate, P15-WO-59, experiment-derive/4): the orchestrator generated the set at 2026-11-23T21:33Z. It wrote 56 files (54 indexed), exit 0. `diff -r` against the reviewed trial was empty, `shasum -c` reported 0 failures, and the INDEX.json sha256 is `d68055a2…`. It replaced `verification/derived/`, where the 34 existing data files are byte-identical and 10 `emr-cpu` files are new. The gate record cites the earlier set, `f977e799…`.
