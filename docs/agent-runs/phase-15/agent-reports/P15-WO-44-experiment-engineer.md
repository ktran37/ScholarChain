# P15-WO-44 experiment-engineer: B to attempt 8 (final report, condensed by the orchestrator)

STATUS: DONE.

## Manifests (in place)

B1-B4 have `command[8]` and `resourceLimits.attempt` 7 -> 8. Per stage:

- **B1:** outputDir and metricLocations[0] raw-run-03 -> raw-run-04.
- **B2:** outputDir and metricLocations[0] raw-run-01 -> raw-run-02; `--previous` B1 raw-run-03 -> raw-run-04.
- **B3:** `--previous` B2 raw-run-01 -> raw-run-02; outputDir stays raw-run-01.
- **B4:** unchanged apart from the attempt; no B3 or B4 folder exists.

A field-level JSON diff shows no other change.

## retryReason

B1 gets a P15-WO-44 paragraph appended (the 40b and 40c text is unchanged, prefix checked). B2 gets a new retryReason. Both record the following:

- B1 attempt 7 SUCCEEDED and is superseded only by the chain rule. Raw output raw-run-03, runner dir 20261122T063838Z, headSha 91a5717, cluster j-07305501IRSX64LOOR87, run-7a83e0dad331461d1d7c784e9f91b3b4.
- B2 attempt 7 refused, exit 6, NegativeArraySizeException. Raw output raw-run-01, runner dir 20261122T070735Z, headSha 804aa7f, kept and labelled FAILED.
- The fix is P15-WO-43 in `3bdbe31`, deployed as entity-resolution:13 and loader:13. The Hadoop jar `ffae77af…` and the Spark jar `2497e6ca…` are unchanged.

## New sha256

| Manifest | New | Old |
|---|---|---|
| B1 | `668a9915b24f5a398b494658eacbca33d2e5ce43d93ef55d6f739bf28321e2f4` | 94476de9… |
| B2 | `39cafde3492bd9d2fef4b9e5eb603159a4171b41356f07cdd067f78ade009cb6` | c8301900… |
| B3 | `1210b501c369045969768f58b4078f2ced732685c28e70363c20d6492a2093e5` | 2a63d837… |
| B4 | `9c78b9e7ea62d58de98eb444647b0561babedb76b6f021cd702a03d3aa6b84f2` | 00f2732a… |

## Tests and other files

- New test file `experiments/tests/test_wo44_attempt8.py` (7 tests).
- Updated to attempt 8: `test_wo40_b_cap.py`, `test_wo40b_attempt.py`, `test_wo40c_attempt7.py` (the attempt-7 preflight tests now replay attempt 7 explicitly), `test_manifests.py`, and `helpers.py` (docstring only).
- `mutants.py`: M154-M159 retargeted; new M166-M174 (B2 outputDir, B3 `--previous`, B2 attempt, B1 runner dir, B2 exit code, er results counted as Hadoop uses, vector cap, K=5, pipeline-max-minutes).
- `experiments/README.md`: the attempt rule now names attempts 7 and 8.

## Results

- `run_tests.sh --mutants`: 299 tests OK; mutants 172, killed 172, problems 0. Log: `verification/test-logs/experiment-tests-wo44.log`.
- Local preflight:
  - attempts 1-7 are used, including attempt 7 at B1 raw-run-03 and in `claims/.../attempt-7.json`;
  - attempt 8 is unused.
- `next_record.py` refused at HEAD, as expected, because HEAD still holds the attempt-7 manifest. It works on attempt 8 once these changes are committed.

## Limits

- No AWS command, live stage_run, or sbt was run.
- The S3 emptiness check in `run-bounded-pipeline.sh` remains the authority for `out/attempt-8/`.
