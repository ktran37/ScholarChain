# P15-WO-56 documentation-engineer: Phase 15 write-up (final reports, condensed by the orchestrator)

STATUS: DONE (round 1, then the review fixes in round 2).

## Files

- **`docs/experiments.md`** (new; final sha256 `7d2f7db1…3a10`). The Phase 15 report:
  - scope and method, with the regeneration command;
  - results for A to F, including **"Scale comparison: A vs B"** (§2.3), added on the human's "add it";
  - elasticity mapped to the README scaling table;
  - costs: billed $4.41 as a lower bound, plus the estimates and the cap;
  - failures and attempts;
  - 17 limitations;
  - cleanup and inventory;
  - sources.
- **`docs/storage.md`** (final `e4580b79…1c25`):
  - parallelism LOW since storage-loader/14 (line 487);
  - the rule-version row brought up to /14, with the `resubmitFailedLoads = false` wording (line 494);
  - the list item at line 1696;
  - a dated Phase 15 note at the top that marks the old /10 status paragraph as history;
  - line 2486 marked historical.
- **`README.md`** (`a75c25b5…9783`): one line at :202 linking to `docs/experiments.md`.

## Round 1 highlights

- **Replay.** The documented `derive_all` command reproduced the committed derived set (the engineer ran a replay in the scratchpad, `diff -r` identical).
- **Link check:** 58 targets, 0 missing.
- **Privacy:** no account ID, e-mail or emulator mention.
- **Sources:** every number is listed with its source (run-status line numbers, the combined summaries, the derived runs, the redacted copies, the manifests and the records).
- **The engineer corrected the work order** where the evidence disagreed:
  - the combined summaries live under `derived/combined/`;
  - C-r2's exit 3 was a log-filter and parse defect (P15-WO-31), not a timing defect;
  - K=5 held candidate growth to 1.49× and decision growth to 1.24×, but ER input bytes grew 2.55× (pair-candidates 50.65×);
  - observation 1 does not separate its two factors;
  - observation 3 holds within attempt 8;
  - the $3.78 reading was first taken on 2026-11-22;
  - the `statusPolls` citation is at `LoadModel.scala:635` at HEAD.
- **Two limitations were added beyond the list:**
  - B's 428,776 graph edges against the README's 1,000,000 target, which is "subject to course budget";
  - a single embedding worker.

## Round 2: review fixes (human: "Yes, all")

- **C2.** §1.4 now cites `verification/test-logs/derive-all-replay-wo56.log`: 04:23:14Z, HEAD `862c02c`, 34 files and 12 steps, exit 0, "IDENTICAL (diff -r empty)", INDEX `b4e9caed…`.
- **Fix 5.** Every exit code is labelled as either the loader task exit (4, 5 or 0) or the runner/stage exit (3).
- **Fix 6(a).** D's `knownFactors`:
  - about 200 sequential DynamoDB PutItems per answered query;
  - the scaling metric counts POSTs, 202 job polls, and evidence and explain reads;
  - one in-process service.
- **Fix 6(b).** The NoCredentials refusal of the diagnostic pass's first `--execute` (run-status:444).
- **Fix 6(c).** B's attempts start at 6 because the Hadoop output root is keyed by attempt number and A used 1 to 5 (run-status:226-227).
- **Fix 6(d), reworded on evidence.** EMR pending work (ContainerPending, AppsPending, CoreNodesPending) **is** in the raw CloudWatch exports in the redacted copies. It is not in the derived set.
  - Limitation 16 now says "is not in the derived set" and gives the raw one-minute ContainerPending peaks, labelled as not tool-derived: A1-r5 12, A3-r5 16, B1 attempt 7 14, B1 attempt 8 12, B3 32.
- **Fixes 3 and 4.** As listed under Files above.
- **Checks after round 2:**
  - link check: `docs/experiments.md` 59 targets, 0 missing; `docs/storage.md` 6 Phase 15 links, 0 missing; `README.md` 1, 0 missing;
  - privacy scans found nothing.

## Risks and open items

- `docs/experiments.md` links to `work-orders/P15-WO-56.md`, so that file must be committed with it.
- Optional follow-up for experiment-engineer: a derived table and plot of EMR pending work.
- Still to do: the demo video (limitation 14) and a later bill reading before any final total.
- No guard or permission block. No AWS call, sbt run, code change, or write under `docs/agent-runs/**`.
