# P15-WO-47 code-reviewer: B4 loader resume manifest r3 (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. The r3 manifest, its retryReason, the tests, the mutants and the log are correct. The condition is the commit and run sequence in finding 1, the same as for WO-46.

## Checks

1. **Manifest diff: correct.** Compared with `git show HEAD:experiments/p15-b4-loader-50k-r2/manifest.json`. They differ only in:
   - `id` (line 3);
   - `--record` (line 79) and `approvalRecordStage` (line 14): `human-gate-batch-p15-b-loader-r3.md`, which matches `RECORD_RE`;
   - `outputDir` (line 98) and `metricLocations[0]` (line 92): `target/experiments/p15-b4-loader-50k-r3/raw-run-01`, which matches `OUT_RE`; the directory does not exist yet;
   - `retryReason` (line 58).

   `retryOf` stays `p15-b4-loader-50k`, and every bound and flag is unchanged. `test_retry_b4_r3.py:94-97` checks the exact set of differing fields against r2, r1 and B4.
2. **retryReason facts: all match.**
   - The B4 and r1 part is r2's text verbatim, with "second" changed to "third".
   - The r2 facts match the committed redacted evidence: run record, stage result, input-checksum check, batch task, command logs, batch-run events and collected summary.
   - The diagnosis matches the last `run-status.md` entry in `f12c7e0`. The FAILED finding is labelled "A READING FROM THE RUN LEDGER AND FROM CODE, NOT AN OBSERVED LOAD STATUS", and the label comes before the claim. `test_retry_b4_r3.py:174-175` and mutant M205 check this.
   - Code citations are correct at HEAD: `RunLoader.scala:1571-1588`, `:1608-1623`, `:1617`, `:2404-2416`; `LoadModel.scala:582-583`; `run-experiment.sh:141`; `RunOrder.scala:51`; `stage_run.py:513-516`. `modules/storage` is unchanged since `7adf538`.
3. **Retry rule, attempt check and ledger: accepted, by code reading.**
   - `retry_rule_problems` returns `[]` for `[A r1, A r2, A r3]`.
   - The attempt check passes: attempt 8 equals B3's.
   - `counted()` on r2's real raw directory returns `(("loader-run", run-6754…), 8397, …)`, not 0. That is correct, and it cannot double count: `ledger()` keeps one maximum per `("loader-run", sparkRunId)` key (`sc_vectors.py:190-196`), so B4 and r2 count 8,397 once, and r1 counts 0. The total is 1,603 + 8,397 = 10,000. `pinned_cap` is 8,397, `loader_cap` returns 8,397, and `writing_pass` is still B4's directory.
4. **Tests and mutants: adequate.**
   - The log header records HEAD `f12c7e0` and the UTC time 2026-11-22T19:48:45Z.
   - 344 tests OK; mutants 210, killed 210, problems 0. M210, M211 and M212 cover the per-run ledger key, the zero-put writing pass and the outputDir prefix rule.
   - `place_r2_evidence` (`test_retry_b4_r3.py:72-88`) copies into a temporary sandbox with `copytree` and rewrites only that copy. The committed evidence is never opened for writing: `git status` shows it clean, and its mtimes come before the test run.
5. **Commit order: confirmed** (finding 1).

## Findings

1. **MEDIUM (condition): commit and run sequence** (as WO-46 finding 1).
   - Failure scenario: any of the three test files or the `mutants.py` hunk in `3ef9398..HEAD` makes stage_run refuse with exit 3 before its script runs (`stage_run.py:288,291,479-482`). r3's outputDir is then used, and an r4 would be needed. Leaving those files uncommitted in the tree fails `require_clean_tree` (`run-experiment.sh:107`).
   - Required sequence:
     - (a) commit only the r3 manifest, plus `docs/agent-runs/` files;
     - (b) take the three test files and the `mutants.py` change out of the tree;
     - (c) the human signs and commits the r3 batch and experiment records;
     - (d) run a fresh `aws login` right before the pass;
     - (e) keep `target/experiments/**` (no `sbt clean`);
     - (f) restore and commit the tests only after B's loader reports COMPLETED.
   - Until (f), the committed wo47 log names files that are not in the repository.
2. **LOW: code-line citations are checked only by hand.** `test_retry_b4_r3.py:157-164` checks that each citation string is present, not that the cited lines hold that code; that is how r1's `:511` got through. The reviewer checked every r3 citation by hand. Follow-up for experiment-engineer at step (f): a test that reads the cited lines.
3. **LOW: could not verify that `test_retry_b4_r1.py` changed only on line 5** (untracked; the stash was dropped).
   - **Closed by the orchestrator.** The dropped stash commit `ae26c6ba…` still holds the WO-46 copy, read with `git show ae26c6ba…^3:experiments/tests/test_retry_b4_r1.py`, and its sha256 is `b07a17f0…`, which matches the reviewed value.
   - `diff` against the current file shows one changed line, line 5 (`LoadModel.scala:511` → `:517`).
4. **INFO: "resubmitted once with RESUME" means once per pass.** Every pass polls a SUBMITTED step with `resubmitted = false` (`RunLoader.scala:1617`). So each pass that finds FAILED resubmits again and repeats Neptune bulk-load I/O, with no limit across passes. The manifest states this correctly later in the text. The total Neptune I/O over B4, r2 and r3 is a cost decision for the human before signing r3.
5. **INFO: the r3 batch record attempt.** By the one-number-per-record precedent (r2's execution used `a3`), r3 carries `attempt: 4`. The human decides.
6. **INFO:** the LOADED r3 outcome used in the fakes is labelled an assumed shape, not a prediction. The INCOMPLETE case is also tested (`test_retry_b4_r3.py:401-414`).

## Guard blocks (reported, not worked around; the reviewer used Read afterwards)

- "command not on the code-reviewer read-only allowlist: git ls-tree -r --name-only HEAD modules/storage/src/main"
- "compound, substituting, redirecting, or escaping command for code-reviewer" (twice: a `grep -n` with a `\|` pattern over `stage_run.py`, and a `grep -n` over the two test files)

## Sha256 (orchestrator, `shasum -a 256`)

- `experiments/p15-b4-loader-50k-r3/manifest.json`: `d36c9cfebbba41104b74f41ba95f1db872987d6b33f9ff2b56abdefe642b2668`
- `experiments/p15-b4-loader-50k-r2/manifest.json`: `f25a11e1a44dc9c1bcfc42165f80b420cb25a8f17b6d12afeda49806cb1a7917` (unchanged)
- `experiments/tests/test_retry_b4_r1.py`: `4ec35a1bf325311530e8b2b328c447b7e4ce26e86587168db511274641e06853` (was `b07a17f0…366f`; line 5 only)
- `experiments/tests/test_retry_b4_r2.py`: `129dd627d3173004c60417822b6093cbce1c66b5c919e95b85e54275f361783d` (unchanged)
- `experiments/tests/test_retry_b4_r3.py`: `6969d50ba460c49c26e35964da34bbe091eb737d043993a402ac58e0bc18afad`
- `experiments/tests/mutants.py`: `80c3a08fa39a0e6730695f34ac61f026f30eb68c4a9cb90c25c0aff356fe57a9`
- `docs/agent-runs/phase-15/verification/test-logs/experiment-tests-wo47.log`: `5ef47c4baf3b2bf5a4dc7d01feb7f72e9f4bb8d53e3255da35130c0199e6f8df`
