# P15-WO-45 experiment-engineer: B4 loader resume manifest (final report, condensed by the orchestrator)

STATUS: DONE.

## Files

- Created `experiments/p15-b4-loader-50k-r1/manifest.json` (sha256 `10d001cb…ff6e`). It differs from B4 only in:
  - `id`;
  - `--record` and `approvalRecordStage`: `human-gate-batch-p15-b-loader-r1.md`;
  - `outputDir` and `metricLocations[0]`: `target/experiments/p15-b4-loader-50k-r1/raw-run-01`;
  - new `retryOf` `p15-b4-loader-50k` and `retryReason`.

  Unchanged: `--attempt 8`, `--previous` (B3 `raw-run-01`), `--vector-cap 8397`, `--loader-max-vectors 8397`, `--batch-max-minutes 45`, `costBoundUsd 4.01`, `wallClockBoundSeconds 3600`. The B4 manifest is not changed (still `9c78b9e7…84f2`).
- Created `experiments/tests/test_retry_b4_r1.py`: 14 tests.
- Modified `experiments/tests/mutants.py`: mutants M175-M187.
- Log `docs/agent-runs/phase-15/verification/test-logs/experiment-tests-wo45.log`.

## Results

- `run_tests.sh --mutants`: 313 tests OK; mutants 185, killed 185, problems 0.
- Offline probe against the real repo:
  - `changes_since(3ef9398)` is `[]`;
  - `retry_rule_problems` is `[]` (canonical ID `p15-b4-loader-50k`);
  - the attempt check matches B3 (attempt 8, managed, `snapshot-2026-11-25`);
  - B3 `raw-run-01` sums are OK.
- Vector ledger:
  - 10,000 used: B's Spark run counted once at 8,397, and `loader_cap` for r1 is 8,397, with 1,603 used by the other runs;
  - a simulated 0-vector r1 pass keeps it at 10,000.

## Risks reported

1. **Commit sequencing.** Committing the test file or the `mutants.py` change before the r1 pass makes stage_run refuse it. A test reproduces this. `run-experiment.sh` also needs a clean tree, so they cannot stay uncommitted during the pass either.
2. **E on B.** `p15-e-retrieval-modes` has `--served-run-from` = B4 `raw-run-01`. If r1 completes the run, E may need its own retry manifest. Any manifest added before r1 would also be refused.
3. **Ledger.** The ledger is at 10,000 of 10,000, so any new Spark run's loader is refused.
4. `next_record.py` was not run on the real repo.

## Limits

No AWS command, no live stage_run, no commit. No guard block occurred.
