# P15-WO-45 code-reviewer: B4 loader resume manifest (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. The manifest, tests, mutants and log are correct. The condition is the commit sequence in finding 1.

## Checks

1. **Manifest diff: correct.** `experiments/p15-b4-loader-50k-r1/manifest.json` differs from the unmodified B4 manifest only in:
   - `id`;
   - `--record` and `approvalRecordStage` (`human-gate-batch-p15-b-loader-r1.md`, matches `RECORD_RE`, `stage_run.py:77`);
   - `outputDir` and `metricLocations[0]`;
   - new `retryOf` and `retryReason`.

   This is the same field set as A4-r5 -> r5-r1 -> r5-r2. B4's sha256 `9c78b9e7…84f2` equals the runner's `manifestSha256`. P15-WO-35b also committed its manifest alone (`bce47d7`).
2. **retryReason facts: all match** the redacted B4 evidence (`run-record.json`, `stage-result.json`, `batch-task.json`, `collected-summary.json`, `batch-run-events.json`) and the `run-status.md` B4 entry.
3. **Retry rule, attempt check and ledger: accepted, by code reading.**
   - Retry rule: `git diff --name-status 3ef9398 HEAD` lists only `docs/agent-runs/`, and `retry_rule_problems` (`stage_run.py:276-323`) accepts the manifest.
   - Attempt check: matches B3 (`stage_run.py:474-477`).
   - Ledger: `sc_vectors.py` keys every pass by Spark run and counts it once. The pinned cap is 8,397 and the other runs total 1,603, so the total is 10,000.
4. **Tests and mutants: adequate.** 313 tests OK; 185 of 185 mutants killed.
5. **Engineer's commit-sequence claim: confirmed.**
   - A committed `test_retry_b4_r1.py` is refused as "not an experiment manifest" (line 291).
   - A committed `mutants.py` change is refused with "only added retry manifests are allowed" (line 288).
   - Either one makes `load_previous` refuse with exit 3 (lines 479-482).
   - `run-experiment.sh:107` requires a clean tree, untracked files included (`scripts/lib/common.sh:145-151`).

## Findings

1. **MEDIUM (condition).** The safe sequence is:
   - (a) Commit only the r1 manifest, plus `docs/agent-runs/` files.
   - (b) Take `test_retry_b4_r1.py` and the `mutants.py` change out of the working tree.
   - (c) The human signs and commits the r1 records.
   - (d) Run r1.
   - (e) Restore and commit the tests only after B's loader run reports COMPLETED. If r1 ends PARTIAL, an r2 is again diffed against `3ef9398`.

   Until then, the committed wo45 log names a test file that is not in the repository; record that in run-status.
2. **LOW.** `test_retry_b4_r1.py:44-48,123-136` hand-copies B4's counters and the retryReason substrings, and does not compare them with the committed redacted evidence.
3. **LOW (provenance).** The wo45 log has no header (command, HEAD, dirty files, time). Earlier logs have the same gap.
   - Orchestrator: the log was written by experiment-engineer to the path given in the work order, which named it; the orchestrator assembled it. Sha256 `7cc4d71f…25e3`.
4. **INFO.** The ledger test uses synthetic fixtures. The live check is `next_record.py`, which should print the pinned cap 8,397 and the ledger at 1,603 of 10,000.
5. **INFO (records).**
   - Following the A4-r5-r2 precedent (`attempt: 3` for the third run of one command), the r1 batch record carries `attempt: 2`, with command-sha256 again `0be4840e…f8fe`.
   - The human weighs B4's DynamoDB overrun (975,287 items against the 430,980 allowed) when setting max-cost-usd.
6. **INFO (nit).** At `test_retry_b4_r1.py:226-229` the test name says "above the pinned cap", but the case tests a cap below it.

## Guard blocks (reported, not worked around)

The reviewer used Read or `git show | grep` after each block.

- `grep -n "B4" …/run-status.md`: "command not on the code-reviewer read-only allowlist".
- A compound `git show … | grep` with escapes: "compound, substituting, redirecting, or escaping command for code-reviewer".
- `tail -40 …/experiment-tests-wo45.log`: "command not on the code-reviewer read-only allowlist".

## Sha256 (orchestrator, `shasum -a 256`)

- `experiments/p15-b4-loader-50k-r1/manifest.json`: `10d001cb0429d38e79d9f71aa69bc78286c69c455a3c5e9c40f85f311853ff6e`
- `experiments/tests/test_retry_b4_r1.py`: `b07a17f0a75159daef0b3027781cf3b103d527c4f221ef696204aaea432c366f`
- `experiments/tests/mutants.py`: `c37d85b6821586e615ec54deafd989ed9443cb325fcca9c2eced75a9433887ec`
- `docs/agent-runs/phase-15/verification/test-logs/experiment-tests-wo45.log`: `7cc4d71ff587a0c541de475f4922d2ed6648a38807274c48c5b01494eb7425e3`
