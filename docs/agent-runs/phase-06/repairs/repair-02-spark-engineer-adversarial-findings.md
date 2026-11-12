# Repair R2: adversarial findings F1 to F4, the driver bound, and the docs-pass items

| Field | Value |
|---|---|
| Defects | P6-WO-07 findings F1 (case 13b), F2 (case 12), F3 Spark side (case 9d), F4 (case 9a), the driver bound (test-engineer RISKS 2), and documentation-engineer final-pass RISKS 1 to 4 |
| Sources | `../agent-reports/p6-wo-07-test-engineer-report.md`, `../agent-reports/p6-wo-08-documentation-engineer-final-report.md`, `repair-01-domain-engineer-zero-denominator.md` |
| Owner | spark-engineer |
| Commit | none (no commits in Phase 6 until the human gate) |
| Validation | `../verification/r2-spark-engineer-sbt-check.log`: EXIT 0; core 769, Spark 48, adversarial 903 (all 23 adversarial Spark tests pass), meta-build 83; gate marker recorded. Real re-run log: `../verification/r2-real-run.log`; sidecars in `../verification/r2-run-manifests/` |
| Orchestrator checks | No file under `modules/`, `tests/`, `project/`, `build.sbt` or `docs/graph-analytics.md` is newer than the gate log. No file under `tests/**` changed after the R1 log, so the failing tests were fixed by production changes only. The R2 run's `_table-digests.json` equals P6-WO-04 run1 once `contentHash` is ignored (`python3 -I`: `True`) |
| Decision recorded for the human | F4 is implemented as "an empty input completes", following the work order. The human may overrule this at the gate |
| Re-review | pending: code-reviewer round 1 |

Agent report, verbatim:

---

Repair R2 is done. All four adversarial failures (9a, 9d, 12, 13b) now pass without any change to `tests/**`, and so do the other 19 adversarial Spark tests (23 of 23). `sbt check` exits 0 with every project green. The real-input re-run changed no table: all 29 tables have the same record counts and digests as p6-wo-04-run1. I found no test whose expectation was wrong. Recommended next step: a fresh `code-reviewer` round on the current tree.

STATUS: DONE
OWNER: spark-engineer
WORK ORDER: Repair R2. In modules/spark only, fix F1 (13b), F2 (12), the F3 Spark side (9d, plus manifest validation before any output), F4 (9a) and the Ledger driver bound, with module-local tests that fail before and pass after. Fix the four documentation items, re-run the real inputs into a new output root and compare digests, then `sbt check`.

FIXES
1. F1: the coreness distribution counter is bucketed.
   - Keys are now `coreness/<window>/<bucket>`, using fixed buckets (0, 1, 2, 3-5, 6-10, 11-50, >50) in a shared `Buckets` object, also used for community sizes. The key space is windows × 7 whatever the graph.
   - A per-window `maxCoreness/<window>` counter is added (one row per window, through `takeAll`).
   - Location: KCoreJob in jobs/ComponentsJob.scala.
2. F2: order-independent aggregation.
   - New `ExactSum`: each double is converted to its exact `java.math.BigDecimal` value and added without rounding; only the final division rounds.
   - Window-summary means: A_r and PC means use exact sums; C_r and M_r use Long sums; one division each (jobs/TemporalJob.scala).
   - Searched every job for floating-point aggregation. Two more fixed:
     - Participation coefficient (jobs/CommunitiesJob.scala, BridgesJob): it summed `(k_s/k)^2` in `groupByKey` iteration order; now `1 - Σk_s² / k²` with integer sums and one division.
     - Sampled betweenness (jobs/SampledBfs.scala): dependency pushes, the level merges and the final per-node sum now use exact sums.
   - Checked and fine as they were: path counts (integer-valued doubles, exact below 2^53), distance means (computed from sorted histogram bins), component fraction, uncertainty shares, Jaccard, A_r per researcher (each a single division of exact counts).
3. F3, Spark side (RunOutputs.scala):
   - A task whose resolver counters show `input = 0` is now emitted as `ResolutionRate(task, scope, 0, 0, 0, 0.0, 0.0, "<ref> counters.<task>", noDecisions = true)`, not skipped. The rate from the decisions read does the same when it sees 0 decisions.
   - New `Preflight.check` validates the run manifest (with no outputs yet) and the load manifest (every table at its final path, count 0, empty hash) BEFORE any table is written. `AnalyticsRunner.write` calls it first, so an invalid disclosure throws "preflight refused the run before writing anything" with no run directory created.
   - The final manifests are still validated after writing.
4. F4 (Pipeline.scala; signature compatible). `Pipeline.run` gets a trailing `identityPolicyFallback: Option[String] = None`.
   - With no identity link at all, the policy comes from the resolver manifest's `policies.RESEARCHER_IDENTITY.version`, else from the fallback.
   - `AnalyticsRunner` passes `config-v1` `entityResolution.policyVersion` as the fallback.
   - Two different link policy versions are still refused (tested).
5. Driver bound (SparkSupport.scala, `Ledger`).
   - `countByKey` and `takeAll` now share `boundedTake`: a COUNT first, refuse when the count exceeds `driverRowLimit`, then `take(driverRowLimit)`. At most the recorded `maxRows` (= limit) rows can reach the driver.
   - I did not record `n + 1`: cases 13 and 13b assert `maxRows <= limit`, and the core manifest validator rejects `maxRows > driverRowLimit`.
   - It persists only an RDD that has no storage level yet, and unpersists only what it persisted.
6. Documentation items:
   - (1) The BridgesJob scaladoc (jobs/CommunitiesJob.scala) and the README now agree: sampled betweenness equals exact total betweenness only when every node of the window is a source and no BFS was truncated (`converged = true`); otherwise it is an estimate. The core `BridgeRecord` scaladoc still says "never exact betweenness"; that file is domain-engineer's, so I left it, but it is now inconsistent with the Spark docs.
   - (2) `knownLimitations[0]` now reads "Missed work merge (a resolution undercount): … The effect on the graph is an OVERCOUNT: joint publications and P_r count the paper twice …". The README wording matches.
   - (3) Verified from the real path evidence. The FOUND distance-2 path in 1996-2009 runs `scid-v1:b97f…` (J. Singh) → `openalex:A5071709691` (V. Nookala) → `scid-v1:f0ba…` (Zhi-Quan Luo). Hop 1 is supported only by doi:10.1109/dac.2005.193824 and hop 2 only by doi:10.1145/1065579.1065662, the IEEE and ACM records of one paper raised as CONFLICT. This is stated in the README limits and as a new run-manifest `knownLimitations` entry: it shows the path machinery, not a two-step collaboration. The pair is kept.
   - (4) "Nothing is unpersisted yet" was wrong. Corrected: the fixed-point loops unpersist each previous round's state, `Ledger` unpersists what it persisted, and other persisted RDDs live until the session ends.
   - The README driver-action text is updated for the count-then-take rule and the buckets.

REAL-INPUT RE-RUN
- Command, from the repository root with R set to it:
  `sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun --hadoop-run-dir $R/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 --hadoop-format sequencefile --resolution-run-dir $R/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 --config $R/modules/spark/src/test/resources/config/local-sample-application.conf --spark-config $R/modules/spark/src/test/resources/config/local-sample-spark-analytics.conf --output-root $R/target/phase6/spark-r2 --master local[4]"`
- Exit 0. Output: /Users/ktran/Documents/GitHub/ScholarChain1/target/phase6/spark-r2/run-7a0477f66d182b620ea0bbb8ce822db3/
- Log: agent scratchpad `run-r2.log` (copied to `../verification/r2-real-run.log`)
- Compared with docs/agent-runs/phase-06/verification/p6-wo-04-run1-manifests/_table-digests.json:

| What | Result |
|---|---|
| Tables | 29 of 29 have identical record counts and `recordDigest` values |
| Window-summary digest (F2) | unchanged. On this data the exact sums give the same doubles as the old floating-point sums; the 1-ULP divergence needs particular partitionings, as in case 12 |
| PC and betweenness | unchanged |
| `contentHash` | differs, as it does for any two JVMs (Parquet footer encoding order, documented in P6-WO-04) |

- Run-manifest differences, each intended:
  - k-core counters are bucketed, plus `maxCoreness/<window>` (1960-1995: 6, 1996-2009: 4, 2010-2029: 8) (F1);
  - 275 driver actions instead of 229, because a COUNT now precedes every bounded take; the largest `maxRows` is 1000 = `driverRowLimit`;
  - 10 known limitations instead of 9 (the reworded first entry and the new path entry).
- Unchanged in the run manifest: algorithms, invariants checked (54, 0 failures), seeds, windows, config hash, inputs.
- Resolution rates: unchanged (both tasks have decisions on the real data, so no `noDecisions` rows appear).

FILES CREATED
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/src/test/scala/org/scholarchain/spark/RepairR2Spec.scala

FILES MODIFIED (all under /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/)
- src/main/scala/org/scholarchain/spark/SparkSupport.scala: `Ledger.boundedTake`, `Buckets`, `ExactSum`
- src/main/scala/org/scholarchain/spark/Pipeline.scala: identity policy fallback
- src/main/scala/org/scholarchain/spark/RunOutputs.scala: noDecisions rates, `Preflight`, `knownLimitations`
- src/main/scala/org/scholarchain/spark/LocalRun.scala: preflight call, fallback argument
- src/main/scala/org/scholarchain/spark/jobs/ComponentsJob.scala: KCoreJob buckets and `maxCoreness`
- src/main/scala/org/scholarchain/spark/jobs/CommunitiesJob.scala: integer PC, betweenness scaladoc
- src/main/scala/org/scholarchain/spark/jobs/SampledBfs.scala: exact betweenness sums
- src/main/scala/org/scholarchain/spark/jobs/TemporalJob.scala: exact means
- src/test/scala/org/scholarchain/spark/SparkSuite.scala: `settings` gets defaulted `driverRowLimit` and `shufflePartitions`; still usable from tests/adversarial
- README.md
- Nothing under tests/** or outside modules/spark/**.

COMMANDS RUN
- `sbt -batch sparkAnalytics/compile`: exit 0, after each fix.
- `sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.RepairR2Spec"`: first 5 of 8 passed. All three failures were my test errors (a closure capturing a suite field; munit's 3-argument `assertEquals` takes a clue, not a tolerance; the empty-input expectation missed the 9 legitimate ENDPOINT_NOT_IN_GRAPH path summaries). Fixed; then 8/8.
- Mutation checks, each re-introducing the old behaviour and then restored (restoration confirmed by grep):

| Mutation | Result |
|---|---|
| F1: raw coreness keys | 1 of 1 failed |
| F2: floating-point add inside `ExactSum` | 2 of 2 failed (the partition-equality test included) |
| F3: skip zero-input tasks | 1 of 1 failed. The first attempt did not compile; I redid it cleanly |
| F4: no fallback | 1 of 1 failed |
| Driver bound: old `take(n + 1)` | the driver test failed |

- `sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt "adversarial/testOnly org.scholarchain.adversarial.spark.*"`: exit 0, 23/23.
- `sbt -batch sparkAnalytics/test`: exit 0, 48/48.
- The LocalRun re-run above: exit 0.
- `python3 -I` read-only comparisons (digests, manifests): exit 0.
- `sbt -batch check`: EXIT=0.

TEST RESULTS
`sbt -batch check` on tree HEAD 3321533f1be6d77ea619df1e6882357c5c7ab836 plus the uncommitted Phase 6 working tree. Started 2026-11-11T07:57:55Z, finished 08:07:09Z, EXIT=0. Raw log: agent scratchpad `sbt-check-r2.log` (copied to `../verification/r2-spark-engineer-sbt-check.log`)
```
[info] Passed: Total 769, Failed 0, Errors 0, Passed 769
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 48, Failed 0, Errors 0, Passed 48          <- spark
[info] Passed: Total 903, Failed 0, Errors 0, Passed 903        <- adversarial
[success] Total time: 549 s (0:09:09.0), completed Nov 11, 2026, 2:07:08 AM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
- Adversarial Spark specs in that log, all 23 tests:
  - SparkEndToEndAdversarialSpec: 8 total, 0 failed (includes 9a, 9d, 12, 13b)
  - SparkGraphAdversarialSpec: 4 total, 0 failed
  - SparkIdentityAdversarialSpec: 7 total, 0 failed
  - SparkWindowTeamAdversarialSpec: 4 total, 0 failed
- The meta-build test (83) ran this time.
- No modules/spark source is newer than the log, apart from a macOS `.DS_Store`.

VALIDATION RESULTS
- RepairR2Spec covers:
  - F1: 14 distinct corenesses under `driverRowLimit` 10, with an exact bucket table;
  - F2: `ExactSum` gives one result over 200 permutations, and window-summary means, PC and betweenness are equal at 1 and 8 partitions on the case 12 graph shape;
  - F3: WORK with zero decisions completes, with `noDecisions` rows from both the resolver manifest and the decisions read;
  - F3: an inconsistent WORK count is refused by the preflight with an empty output root;
  - F4: an empty input completes with empty tables, 0 invariant failures and valid manifests;
  - F4: two identity policy versions still raise `InputException`;
  - driver bound: exactly the limit passes, limit + 1 is refused, and a COUNT precedes the TAKE.
- On the real re-run: 54 invariants, 0 failures; every driver action has `maxRows <= driverRowLimit`; both manifests are valid.

ASSUMPTIONS
1. For F4, completing on empty input is the behaviour the work order requires (orchestrator routing). If the human decides an empty run should refuse, removing the fallback is a one-line change and the 9a test would need amending by test-engineer.
2. The identity-policy fallback order is: link policy, then resolver manifest `policies`, then `config-v1` `entityResolution.policyVersion`.
3. The preflight cannot check output counts or hashes (they do not exist yet); the final validation after writing remains.

RISKS
1. No hook or permission block in this repair.
2. The core `BridgeRecord` scaladoc ("never exact betweenness") now contradicts the corrected Spark docs; it is a domain-engineer text fix.
3. A configuration whose window count times the fixed buckets exceeds `driverRowLimit` would still be refused. The key space is now bounded by configuration, not by graph shape.
4. Each bounded take now costs one extra Spark job (the COUNT).

MANUAL ACTION REQUIRED: none. The P6-WO-02 block 1b question and the human gate decision on F4 remain with you.

BLOCKED-ON OWNER: none blocking. Optional: domain-engineer could align the `BridgeRecord` scaladoc on betweenness exactness.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: a fresh `code-reviewer` round on the current tree (P6-WO-09), including the 23 adversarial Spark tests now passing.
