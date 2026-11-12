# Repair R6: docs re-derived against the R3 tree (review round 1, finding 6 and the doc part of finding 3)

| Field | Value |
|---|---|
| Owner | documentation-engineer |
| Change | `docs/graph-analytics.md` rewritten for R3 (1033 lines). `docs/entity-resolution.md` unchanged in this repair |
| Validation | Link check: 29 links, 0 missing. Section-14 snippets replayed: output matches. The four R3 sidecars match the run directory (`cmp`). The pass-through tables were checked against the resolver files (126/126, 30/30, 75/75) |
| Open evidence | The R3 LocalRun replay was not run (sbt was reserved for test-engineer). The orchestrator runs it in the final P6-WO-09 gate as the R3 double run |
| Re-review | round 2 |

Agent report, verbatim:

---

Summary: Repair R6 is done. `docs/graph-analytics.md` now describes the R3 tree and the R3 evidence, and I re-derived every cited number from `r3-run-manifests/` and `target/phase6/spark-r3b/run-faea26b8bc1d943913f12e6e6811c99e`. I took the stale notes out and kept older evidence only where it is labelled as history. `docs/entity-resolution.md` did not need another change: its member-key note from the earlier pass already matches the current code, and its cross-reference still resolves. I did not run sbt, as this order required, so the LocalRun replay on the R3 tree is still outstanding (BLOCKED-ON EVIDENCE). Recommended next step: include both docs in code-reviewer round 2.

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: Repair R6 (review round 1, finding 6 and the doc part of finding 3). Update `docs/graph-analytics.md` (and `docs/entity-resolution.md` if affected) against the current tree and the R3 evidence: run ID and configHash, 32 tables with the pass-through tables, data-derived disclosures, MetricSupport, knownLimitations quoted verbatim, driver actions, `outputFiles`, `spark.default.parallelism`, UNLINKED handling of rejected links, outside-every-window counters, the Spark test count, betweenness wording, removal of stale notes, the noDecisions warning. No sbt; link check at the end.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/graph-analytics.md (rewritten for R3, 1033 lines)
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/entity-resolution.md: no change in this repair. Checked; the earlier edits in this session still hold.

What changed in `docs/graph-analytics.md`:
- Run identity:
  - run `run-faea26b8bc1d943913f12e6e6811c99e`; configHash `sha256:24df3187…`.
  - configDigest now covers `bridge` and `entityResolution.policyVersion`, checked in `Pipeline.configDigest` and `AnalyticsRunner.configExtras`.
- Tables and manifests:
  - 32 tables. The three pass-through tables are described: 126 / 30 / 75 rows, JSON lines, partitioned by `task`, with byte-equality invariants.
  - 50 load-manifest entries (S3 32, DYNAMODB 9, NEPTUNE 8, S3_VECTORS 1).
  - 57 invariants; 297 driver actions (185 COUNT, 112 TAKE; maxRows 1×249, 2×1, 1000×47), with a per-job table.
  - The count-then-take rule.
  - Bucketed k-core counters plus `maxCoreness` (6 / 4 / 8).
  - `outputFiles` replaces `outputPartitions`.
  - R3 stage metrics: 723 stages.
- Disclosures, quoted verbatim from the R3 manifest:
  - thresholds 0.8 / 0.3 from the resolver `policies`;
  - 0 of 123 and 0 of 3 PROBABILISTIC decisions accepted;
  - 70 of 220 positions not LINKED;
  - MetricSupport names both CALIBRATION partitions for P, T, A, M, W and jointPublicationCount (13 entries tabulated).
  - The sample config-v1 values 0.93 / 0.35 are stated as not disclosed.
- A boxed warning that noDecisions placeholder rates must never be read as 0%.
- All 9 knownLimitations quoted verbatim (indexed 0 to 8), including the data-derived twin-CONFLICT text and the benchmark-path text.
- The runner does not set `spark.default.parallelism` (finding 11).
- Positions with rejected links stay UNLINKED singletons and also get an INTEGRITY row (finding 5).
- The six outside-every-window and no-year counters, all 0.
- Spark tests: 57.
- Betweenness exactness wording now agrees across BridgesJob, BridgeRecord (R4), the README and KL[5].
- Removed: the "never exact" contradiction, the "Undercount" label note, and the old 9-limitation, 229-action and 40-test counts. These appear now only as labelled history.

COMMANDS RUN:
- Reads of the review, repairs R2, R3, R4 and R7, the R3 sidecars, the gate log, the Spark and core sources, and the module README: exit 0.
- `python3 -I` read-only summaries of the R3 manifest, load manifest, spark-metrics and digests, plus comparisons against r2 and p6-wo-04: exit 0.
- `cmp` of the four sidecars in r3-run-manifests against the spark-r3b run directory: all identical.
- Independent pass-through check against the resolver files: 126/126, 30/30 and 75/75 lines, equal as sorted sets.
- Resolver manifest `policies` and `labelsRead` read: thresholds 0.8 / 0.3 for both tasks, UNCALIBRATED, `labelsRead` False.
- All five section-14 snippets extracted from the doc and re-run into the agent scratchpad directory `replay-r6`: each exit 0, and the output matches the doc.
- Link check: 29 relative links, 0 missing.
- Grep for stale strings: only the labelled history mentions remain.

TEST RESULTS: not run (this order forbids sbt; the change is documentation only). Cited from `verification/r3-spark-engineer-sbt-check.log` lines 1366-1379:
- `Passed: Total 769`, `292`, `57`, `903`, `682 (Skipped 1)` and `83`, each `Failed 0`;
- `[success]` and "Recorded passing gate".
- The log has no literal `EXIT=` line; EXIT 0 is stated in the repair-03 record.

VALIDATION RESULTS: link check passed; section-14 replays matched; numbers were cross-checked against each other (66 = 10+20+36, 48 = 66−18, 268 = 89+179, 50 load entries, 126 = 123+3, 30 = 5+25).

ASSUMPTIONS:
1. Values that only Parquet holds were not re-read for R3: distance maxima, window-summary means, path hops and recorded fractions. They are cited from my earlier P6-WO-04-tree TableDump replay (now `verification/p6-wo-08-replay-tabledump.log`) and labelled history. That rests on spark-engineer's R3 row diff, which found the rows equal once the run ID is masked; I did not replay that diff because I have no pyarrow.
2. "Exact betweenness in 1960-1995 and 1996-2009" is derived from 27 of 27 and 63 of 63 sources plus converged BFS, under the rule stated in KL[5].

RISKS:
1. No hook or permission block happened in this run.
2. There is no R3 double run. Determinism for the R3 tree rests on the R2-vs-P6-WO-04 equality, the R3-vs-R2 counts and 6 equal digests, spark-engineer's masked row diff (not replayed by me), and the partition-equality tests.
3. The R3 gate log lacks an explicit EXIT line and a tree digest (review finding 12 belongs to the orchestrator).

MANUAL ACTION REQUIRED: none. The open human decisions are listed in the doc: findings 7 and 13, gate conditions (a) to (d), EMR NOT RUN, and the Scala 2.12/2.13 question.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: replay of the documented R3 LocalRun command (section 13 step 2) into a new output root, compared with `r3-run-manifests/_table-digests.json` ignoring contentHash. This needs sbt, which is reserved for test-engineer in this order.

NEXT GATE: code-reviewer round 2 (link check, command replay, evidence review of `docs/graph-analytics.md` against the R3 tree), then the Phase 6 human gate.
