# P15-WO-47 experiment-engineer: B4 loader resume manifest r3 (final report, condensed by the orchestrator)

STATUS: DONE.

## Files

- **Created `experiments/p15-b4-loader-50k-r3/manifest.json`** (sha256 `d36c9cfe…2668`).
  - It was written by a scratchpad script that loads r2, sets the four fields and writes the result create-only (`O_EXCL`) in r2's format.
  - `diff r2 r3` shows only lines 3, 14, 58, 79, 92 and 98.
  - `retryOf` stays `p15-b4-loader-50k`.
  - The B4, r1 and r2 manifests are unchanged.
- **retryReason.**
  - B4 and r1: r2's text verbatim, with "second" changed to "third".
  - r2: the facts from its committed redacted evidence (`f12c7e0`).
  - The diagnosis, labelled "A READING FROM THE RUN LEDGER AND FROM CODE, NOT AN OBSERVED LOAD STATUS" before the FAILED finding.
  - This pass polls the RESUME loads, and their outcome is unknown. A FAILED load is resubmitted, which repeats Neptune I/O. No vectors are written, and the ledger stays at 10,000.
- **Created `experiments/tests/test_retry_b4_r3.py`:** 17 tests, sha256 `6969d50b…afad`.
- **Modified `experiments/tests/mutants.py`:** added M199-M212 (`80c3a08f…7a9`); M175-M198 are unchanged.
- **Modified `experiments/tests/test_retry_b4_r1.py`:** line 5 docstring only, `LoadModel.scala:511` → `:517` (`4ec35a1b…6853`). Line 132 still asserts the frozen r1 manifest text `:511`.
- **Log** `docs/agent-runs/phase-15/verification/test-logs/experiment-tests-wo47.log` (`5ef47c4b…f8df`). Its header names the command, HEAD `f12c7e0`, the dirty files and the UTC time 2026-11-22T19:48:45Z.

## Results

- `run_tests.sh --mutants`: 344 tests OK; mutants 210, killed 210, problems 0.
- The first unit-test run failed 4 pass tests, because the fake chain's Spark run ID differed from the real one, so the placed r2 evidence counted as a second run. The fix: `place_r2_evidence(spark_run=...)` rewrites `sparkRunId` in the sandbox copy only.
- **Offline check against the real repository (read-only; the committed state is simulated by appending `A r3` to the real `changes_since("3ef9398")`):**
  - `retry_rule_problems` returns `[]`. With the three test files and `mutants.py` added, it returns the 4 expected refusals.
  - The attempt check matches B3 (8, `snapshot-2026-11-25`, managed).
  - **Ledger.** `counted()` on r2's real raw directory returns 8,397 ("the run's --vector-cap (total over all passes)"), not 0, under the same key as B4, so it is counted once. `used` is 10,000; `pinned_cap` is 8,397; `writing_pass` is B4's raw directory; `loader_cap` for r3 is 8,397.

## Assumptions and risks reported

1. The diagnosis facts come from `run-status.md` as committed in `f12c7e0`.
2. The r3 LOADED outcome used in the fakes is an assumed test shape, not a prediction; an INCOMPLETE case is also tested.
3. Commit sequence: the test files and the `mutants.py` change must stay out of the commit and out of the tree during the pass.
4. If the RESUME loads failed, r3 resubmits them and repeats Neptune I/O, still with no error text.
5. The log's dirty list includes the log file itself.

## Limits

No AWS command, no live stage_run, no commit, stash, reset or branch switch. No change to `experiments/pipeline/**` or `experiments/lib/**`. No guard block occurred.
