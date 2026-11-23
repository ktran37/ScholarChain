# P15-WO-56 code-reviewer: Phase 15 write-up (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. There is no HIGH finding.
- The report matches the evidence checked.
- B is reported honestly.
- Costs are stated as a lower bound, with no invented total.
- Every listed limitation is present.

## Spot-checks

About 90 values were checked, with 0 mismatches.

- **A:** works, candidates, decisions, model calls, Hadoop counters, loader counts, stage windows, EMR instance-hours, the $0.1695 estimate and start-up time.
- **B:** works, rejected records, candidates, ER bytes, decisions, windows, instance-hours and the $0.4083 estimate.
- **EMR capacity times:** B1 attempt 7, attempt 8 and B3.
- **Scale comparison:** all 16 ratios, recomputed.
- **B4 and its fix:** 975,287 items; 8,397 vectors and 155,674 withheld; Neptune 455,790 and 4,158,154 records, COMPLETED at 00:39:18; the OOM text.
- **C:** throughput and drain time for C-r2 and C-r3, and the scaling-activity times.
- **D:** every `levels.csv` column, the ALB peak of 174 per minute, and desired and running at 1.
- **E:** nDCG@10 0.927 / 0.926 / 0.654 and the abstention groups.
- **F:** the timeline times.
- **Costs:** every bill reading, $4.41, the record bounds, $17.50 and $17.78, +$0.2357/h and $0.55/h.
- **Not verified:** D's consumed write capacity, ECS LiveTaskCount and F's CloudWatch sums.

## Checks

1. **Numbers:** see the spot-checks above.
2. **B is honest.** It is reported as FAILED at B4, with the OOM cause cited. The fix is a separate follow-up run. The departure and the instance-class difference are stated.
3. **Costs:** $4.41 is given as a lower bound because of billing lag, and no final total is stated. The estimates are labelled as estimates.
4. **Failures and limitations:**
   - D's missing scale-out, the single ECS service, no OpenSearch, the missed before-cleanup inventory and the demo video are all present.
   - Small gaps remain; see finding 6.
5. **Privacy:** no account ID, e-mail, name or emulator mention in all 651 lines.
6. **Links:** every target exists, and nothing links to `approval-records-index.md`. `[wo56]` points to an untracked file (finding 1).
7. **`docs/storage.md`:** the three edits are correct against `LoadModel.scala`. See findings 3 and 4.
8. **`README.md`:** exactly one line changed.

## Findings

1. **MEDIUM (condition C1): untracked work order.** `docs/experiments.md:615` links to `work-orders/P15-WO-56.md`, the only source for the 2026-11-23 reading. Commit it with the write-up, and keep `approval-records-index.md` out.
   - *Orchestrator:* it will be staged by path in the same commit.
2. **LOW (condition C2): replay claim without evidence** (`docs/experiments.md:71-73`).
   - *Closed by the orchestrator:* `verification/test-logs/derive-all-replay-wo56.log` records a replay at 2026-11-23T04:23:14Z at HEAD `862c02c` into a scratchpad directory outside the repository.
     - It printed "derived set: 34 files, 12 steps, combine chain problems: none", with exit 0.
     - `diff -r` against `verification/derived` reported "IDENTICAL (diff -r empty)".
     - INDEX.json `b4e9caed…` and SHA256SUMS `43b417b6…` both match.
   - documentation-engineer was asked to cite that log.
3. **LOW: stale `storage-loader/10` wording** in `docs/storage.md`.
   - `:6-8` says the rule version is /10 and that "nothing has been called live yet", which is misleading after Phase 15.
   - `:2480` cites "LoadModel.scala line 67" for the rule version, which is stale.
   - `:2619` is a dated transcript and is acceptable as history.
4. **LOW:** `docs/storage.md:488` says "opt-in `resubmitFailedLoads`". The opt-in is `resubmitFailedLoads = false`; the default `true` keeps resubmission on.
5. **LOW: two exit codes for the same passes.** `docs/experiments.md:98` and `:119` give the task exit code (5); `:508` and `:524` give the runner exit code (3). Say which one each line means.
6. **INFO: completeness gaps.**
   - (a) D's known factors: about 200 sequential DynamoDB PutItems per answered query, and job polls counted in the scaling metric.
   - (b) The diagnostic pass's first `--execute`, refused with NoCredentials.
   - (c) Why B's attempt numbers start at 6.
   - (d) EMR pending work, recorded as "not recorded", is missing from the Limitations list.

**Routing:** the human said "Yes, all". Findings 2 to 6 were sent to documentation-engineer.

## Guard blocks (reported, not worked around)

- "command not on the code-reviewer read-only allowlist" for a `grep -n -E '"(at…'`, `git -C … log`, `git grep -n -i "1,000,000"`, `grep -n "storage-loader/1"` and `grep -n -e "23:36:5" … timeline.csv`.
- "piped command not allowed for code-reviewer: statusPolls" (a regex alternation).
- In each case the reviewer used Read or a plain allowlisted form instead.

## Re-review after the fixes: APPROVE WITH CONDITIONS (condition about what goes in the commit only)

- **C2: verified.** The reviewer read `derive-all-replay-wo56.log` and confirmed HEAD `862c02c`, 04:23:14Z, exit 0, "IDENTICAL (diff -r empty)" and INDEX `b4e9caed…`. `docs/experiments.md:71-74` quotes it correctly.
- **Fix 3: verified.** `docs/storage.md:3-7` has a dated note that the loader is now /14 (line 142) and ran live. Lines 2486-2487 are marked historical. The transcript at 2619 is acceptable as history.
- **Fix 4: verified.** Line 494 reads `resubmitFailedLoads = false`, default true, which matches `LoadModel.scala`.
- **Fix 5: verified** for every exit 3, 4 and 5. INFO: a few "exit 0" values are unlabelled, but each is unambiguous in context.
- **Fix 6: verified** for (a), (b) and (c).
  - For (d), the reviewer matched 3 of the 5 ContainerPending peaks against the committed exports (A1-r5 12, B3 32, B1 attempt 7 14).
  - The two unchecked values are labelled in the text as read by hand.
- **No regressions** in either file. Limitations renumbered, with 16 now pending work and 17 the single embedding worker.
- **Privacy clean.** One existing absolute home path appears in an old replay transcript at `docs/storage.md:2648`; it predates this work order.
- **README.md:** still one changed line.
- **Condition C1 (commit set).** Commit by path: `docs/experiments.md`, `docs/storage.md`, `README.md`, `work-orders/P15-WO-56.md` and `verification/test-logs/derive-all-replay-wo56.log`. Exclude `approval-records-index.md`.
