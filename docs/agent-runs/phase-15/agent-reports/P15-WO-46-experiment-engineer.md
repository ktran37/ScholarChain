# P15-WO-46 experiment-engineer: B4 loader resume manifest r2 (final report, condensed by the orchestrator)

STATUS: DONE.

## Files

- Created `experiments/p15-b4-loader-50k-r2/manifest.json` (sha256 `f25a11e1…7917`).
  - It was written by a scratchpad script that loads r1, sets the four fields, and writes r2 with create-only mode, formatted like r1.
  - `diff r1 r2` shows only lines 3 (id), 14 (approvalRecordStage), 58 (retryReason), 79 (`--record`), 92 (metricLocations[0]) and 98 (outputDir).
  - `retryOf` stays `p15-b4-loader-50k`. The B4 and r1 manifests are unchanged (`9c78b9e7…84f2`, `10d001cb…ff6e`).
- Created `experiments/tests/test_retry_b4_r2.py` (14 tests, sha256 `129dd627…783d`).
- Modified `experiments/tests/mutants.py` (`5e768dc2…8110`): added M188-M198 after M187. The uncommitted WO-45 entries M175-M187 are unchanged, and `test_retry_b4_r1.py` is untouched (`b07a17f0…366f`).
- Log `docs/agent-runs/phase-15/verification/test-logs/experiment-tests-wo46.log` (`557d5732…9bf7`), with a header line naming the command, HEAD `26703e9`, the dirty files and the UTC time 2026-11-22T19:05:57Z.

## Results

- `run_tests.sh --mutants`: 327 tests OK; mutants 196, killed 196, problems 0.
- New mutants:
  - M188-M194 change the r2 manifest: attempt 9; retryOf `-r1`; r1's outputDir; r1's record; id without a suffix; 15 reads instead of 16; vector cap 8396.
  - M195 edits the r1 manifest.
  - M196 removes the 0 count for a loader refused before its script ran (`sc_vectors.counted`).
  - M197 makes the retry rule accept non-"A" statuses.
  - M198 makes `RETRY_SUFFIX_RE` accept only `-r1`.
- r1 facts in retryReason are tested against r1's committed redacted evidence (`test_the_r1_facts_match_its_committed_evidence`).
- Offline check against the real repository (read-only):
  - **Chain.** The real `stage_run.changes_since("3ef9398")` returns `[A r1 manifest]`. With `A r2` appended to simulate the committed state, `retry_rule_problems` returns `[]`. With the WO-45 and WO-46 test files and `mutants.py` added, it returns the 3 expected refusals.
  - **Attempt.** r2 parses as (8, `snapshot-2026-11-25`, managed), equal to B3. A fake end-to-end pass SUCCEEDED with `--attempt 8` and was REFUSED with `--attempt 9`.
  - **Ledger.** `used` is 10,000, with B4's Spark run counted once at 8,397. r1 counts 0 ("loader stage refused before its script ran"). `pinned_cap` is 8,397. `loader_cap` for r2 is 8,397, with 1,603 used by the other runs.

## Assumptions and risks reported

1. r2's retryReason cites `LoadModel.scala:517`, where the pending-load text sits at HEAD. r1 cites :511 and is committed, so it was not edited. code-reviewer confirmed that :517 is right.
2. B4's facts are carried over from r1 as written. r1's facts were added from its committed evidence.
3. Commit sequence: the r2 manifest must be committed without the two test files and the `mutants.py` change, as for r1.
4. r2 needs a valid AWS session. If it expires again, r2 fails the same way as r1.

## Limits

No AWS command, no live stage_run, no commit. No change to `experiments/pipeline/**` or `experiments/lib/**`. No guard block occurred.
