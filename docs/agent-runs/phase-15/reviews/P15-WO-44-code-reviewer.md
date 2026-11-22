# P15-WO-44 code-reviewer: B to attempt 8 (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. Nothing is blocking. The conditions are the steps before B1 runs.

## Conditions

- **C1.** Commit the `experiments/**` changes by path before B1 runs, because `next_record.py` and the chain rule read the committed tree.
  - Put the orchestrator's `run-status.md` deploy log entry in a separate commit, or attribute it separately.
- **C2.** All four manifest sha256 values changed, so every signed B record is stale, including the B2 records in `804aa7f`.
  - The human re-signs them against the new values.
  - The orchestrator pastes the `shasum -a 256` output when drafting.
- **C3.** B1 attempt 7 (a 1,350 s cluster) and B2 attempt 7 are already spent, and the restart pays for B1 again.
  - The human re-checks max-cost-usd in each new record against what is left of the $25 cap.

## Findings (all LOW or INFO)

1. **LOW: the preflight output was not in the test log.** The reviewer's `ls` of `build/bounded-run-report/claims/course/` and `target/experiments/` corroborates the claim.
   - Orchestrator: cleared. The raw preflight output for attempts 1-9 is saved in `verification/test-logs/preflight-wo44.txt`.
   - It shows attempts 1-7 used: A's attempts 1-5, B1 raw-run-01 at attempt 1, raw-run-02 at attempt 6, raw-run-03 at attempt 7, and the claims files.
   - Attempts 8 and 9 show `[]`.
2. **LOW: `test_no_other_value_changed` compares against hard-coded values, not a field diff.**
   - It does not cover several prose fields: description, stageCostBoundScope, candidateCapDeviation, erTaskSize, boundsToMatch, vectorCapShare, and `metricLocations[1:]`.
   - A word diff confirms none of those changed (B2's boundsToMatch gained only a trailing comma).
   - Advisory only.
3. **INFO: check (1) passes.** Only the fields the work order permits changed:
   - attempt;
   - outputDir and `metricLocations[0]`;
   - the B2 and B3 `--previous` paths;
   - retryReason in B1 and B2.
4. **INFO: check (2) passes.** The retryReason facts match `run-status.md` and the B2 attempt-7 `stage-result.json`.
   - The facts checked: cluster, run ID, runner dirs, headSha `91a5717` and `804aa7f`, exit 6, revisions `:13`, and the jar hashes.
   - The 40b and 40c text is preserved verbatim.
   - `git log 91a5717..HEAD` confirms the change outside `docs/agent-runs/` (in `3bdbe31`).
5. **INFO: check (3) passes.** `stage_run.py` and `next_record.py` are unchanged. Mutant M171 shows that an er stage result is not counted as a Hadoop use.
6. **INFO: check (4) passes.** Attempts 1, 6 and 7 stay covered, including the new post-run refusal of attempt 7.
   - All 299 tests pass.
   - All 172 mutants are killed.
7. **INFO: check (5) passes.** Every change is under `experiments/**`. The other untracked files are evidence assembled by the orchestrator.

## Guard block (reported, not worked around)

The reviewer's `grep -n -E "j-07305501IRSX64LOOR87 …` on `run-status.md` was blocked because grep is not on the code-reviewer allowlist. The reviewer used Read instead.

## Next gate

1. Commit by path (C1).
2. The human re-signs B's records (C2, C3).
3. B1 runs at attempt 8.
