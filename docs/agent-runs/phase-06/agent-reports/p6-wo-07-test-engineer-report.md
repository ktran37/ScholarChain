# P6-WO-07 test-engineer final report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. Gate logs copied to `../verification/`: `p6-wo-07-test-engineer-sbt-check-FAILED-4.log` (sha256 `95cee001ce77448dd47f6cde4196d1c1db4dc1fb41d34b0b90406f2b214c7cd5`, matches the agent's stated hash) and the orchestrator's independent run `p6-wo-07-orchestrator-sbt-check-FAILED-4.log` (EXIT 1, the same 4 failures in `SparkEndToEndAdversarialSpec`: 9a, 9d, 12, 13b).

Orchestrator routing (2026-11-11): F3 contract side → domain-engineer first; then F1, F2, the F3 Spark side and F4 → spark-engineer. F4 is treated as a defect against the work order ("empty graph: all jobs complete"); the human may overrule this at the gate.

---

P6-WO-07 is partly done. I wrote 23 adversarial Spark tests covering all 13 required cases and both optional extras. 19 pass and 4 fail. The 4 failures are production defects or spec gaps, and I left them in place, not marked ignored. So `sbt -batch check` exits 1, and its only failures are these 4 tests. Recommended next step: send findings F1 to F4 below to spark-engineer, and F3 also to domain-engineer. A human should decide F4 (should a fully empty run refuse or complete?).

STATUS: PARTIAL
OWNER: test-engineer
WORK ORDER: P6-WO-07. Independent adversarial Spark tests under `tests/**` (adversarial project): cases 1 to 13, plus the normalization case and a Parquet round trip. Run them and `sbt check`, and report defects with the owner. No production edits.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkAdvKit.scala (shared kit: fixture mutation on disk, views, config writers, end-to-end runner, Parquet read-back)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkIdentityAdversarialSpec.scala (cases 1 to 5, 5b, normalization)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkWindowTeamAdversarialSpec.scala (cases 6, 7, 7b, 8)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkGraphAdversarialSpec.scala (cases 10, 10b, 11, 11b)
- /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/SparkEndToEndAdversarialSpec.scala (cases 9a to 9d, 12, 13, 13b, Parquet round trip)

No test resource files: every fixture is generated inside the test. The sha256 of each file is in the header of the final gate log.

FILES MODIFIED: none. Nothing outside `tests/adversarial/src/test/scala/org/scholarchain/adversarial/spark/` was touched.

COMMANDS RUN:
1. `sbt -batch "adversarial/testOnly ...SparkIdentityAdversarialSpec"`: exit 0 (7/7)
2. `sbt -batch "adversarial/testOnly ...SparkWindowTeamAdversarialSpec ...SparkGraphAdversarialSpec"`: exit 0 (8/8)
3. `sbt -batch "adversarial/testOnly ...SparkEndToEndAdversarialSpec"`: exit 1, run 4 times while developing.
   - The first run failed 6 of 7 tests. 5 of those failures came from my fixture: its minimal resolver manifest had no `counters` and it had no WORK decisions. I made the fixtures realistic (resolver-style `counters`, and one ACCEPTED WORK merge each), then isolated the zero-WORK condition as case 9d.
   - The later runs fail the same 4 tests each time.
   - One `-- *case?12*` filter attempt matched no test (exit 0, 0 run).
4. `sbt -batch adversarial/Test/scalafmt`: exit 0 (5 files reformatted)
5. `sbt -batch adversarial/Test/scalafmtCheck "adversarial/testOnly ...SparkEndToEndAdversarialSpec"`: exit 1 (the same 4 failures)
6. `sbt -batch check` (first run): EXIT=1. Log: agent scratchpad `p6-wo-07-sbt-check.log`
7. `sbt -batch check` (final tree, after a one-line `println` to `System.err.println` change): EXIT=1. Log: agent scratchpad `p6-wo-07-sbt-check-final.log` (sha256 95cee001ce77448dd47f6cde4196d1c1db4dc1fb41d34b0b90406f2b214c7cd5)
8. Read-only `grep` of modules/spark/src/main for driver actions, plus a read-only `python3 -I` look at the real resolver manifest's `counters` shape.

TEST RESULTS:
Final `sbt -batch check`: start 2026-11-11T07:06:12Z, end 07:14:35Z, HEAD 3321533f1be6d77ea619df1e6882357c5c7ab836 plus the uncommitted working tree.
- scalafmtCheckAll, scalafmtSbtCheck and Test/compile: [success].
- Real tail:
```
[info] Passed: Total 765, Failed 0, Errors 0, Passed 765
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 40, Failed 0, Errors 0, Passed 40
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[error] Failed: Total 903, Failed 4, Errors 0, Passed 899
[error] Failed tests:
[error] 	org.scholarchain.adversarial.spark.SparkEndToEndAdversarialSpec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 499 s (0:08:19.0), completed Nov 11, 2026, 1:14:35 AM
EXIT=1
```
- Adversarial was 880 tests before and is 903 now (+23 new).
- Because `test` failed, the meta-build test (VersionLedgerSpec) did not run, and no gate marker was recorded.

Per-case table (all tests are in package `org.scholarchain.adversarial.spark`; every test states its expected-value table in the code):

| # | Test (prefix "P6-07") | Expected (hand-derived from the spec) | Observed |
|---|---|---|---|
| 1 | case 1: self-pair after resolution (s1: A,B,A) | A has P1 C1 T1 W1; B has P1 C0 T2 M2 W0; only edge A-C. F1 integrity drops = 2 (keys s1#0, s1#2), self-pair = 1, pairs not authored = 2. A's node has only the s2 mention. "no self-loop" invariant = 0 | PASS |
| 2 | case 2: two positions, each with its own ACCEPTED LINKED link (f: A,A; g: B,C,B,C) | Precondition checked on the input: 2 LINKED links to A, both citing ACCEPTED decisions. Nodes = {D,E} only, and no provisional singleton invented. F1 = 6, self-pairs = 3, not authored = 4, 2 AUTHORED rows | PASS |
| 3 | case 3: UNRESOLVED/CONFLICT endpoints, with the resolver rewritten so all UNRESOLVED links share `s2author:4242` and the CONFLICTED link names A's ID | 6 nodes, with labels (X@u1, X@u2, Z: UNRESOLVED; Y: CONFLICT). No node `s2author:4242`, no self-pair, no integrity drop. A: P4 C4 T5 A1.25 M2 W5. Uncertainty for A: 0/2/1 coauthors, shares 0.75 and 0.6. X1 and Y: shares 0.5. Z: shares None | PASS |
| 4 | case 4: one pair from 2 source records of a merged work, plus a duplicated pair-candidate line | W1 A-B weight 2 (not 3 or 4), years 2001..2002. W2 A-B weight 1, one support row. A: P2 T3 W3. DUPLICATE_PAIR_CANDIDATE = 1, worksMergedAway = 2 | PASS |
| 5 | case 5: one work ID in 3 all-source records (Crossref selected, DBLP A,B,C, OpenAlex A,D) | 1 work row (CROSSREF, 2 authors). C and D never become nodes. A: T1 (not 2 or 3). workIdsInSeveralSourceRecords = 1, allSourceWorkRecordsRead = 4 | PASS |
| 5b | case 5b: a selected work removed from the all-source stream | invariant failure "selected work present in all-source works ..." with count 1 and that work's ID as a sample key | PASS |
| 6 | case 6: missing years | W1 has only A-B (y2). C, D, E have no stats rows. worksWithoutYear = 3, remappedPairsWithoutYear = 2, worksWithoutYearExcluded = 2, authoredWithoutYear = 5. Year-exclusion drops = 2 (keys y1, y4) | PASS |
| 7 | case 7: inclusive ends, adjacent windows, years 1999/2010/2016 outside every window | W1 A-B (2, 2000..2004). W2 A-B (1, 2005) and A-C (1, 2009). The gap window has nothing. 4 support rows | PASS |
| 7b | case 7b: overlapping windows sharing 2004 | the 2004 pair counts in both windows | PASS |
| 8 | case 8: maxTeamSize 5, teams of 6 (above) and 5 (at the bound) | 15 pairs dropped (TEAM_ABOVE_MAX_TEAM_SIZE) and 10 edges kept. A: P3 C4 T10 A10/3 M5 W5, max-team work [t1]. C to F: P1 C0 T5 M5 W0. G to I: P1 C4 T4 W4 | PASS |
| 9a | case 9a: no works at all (empty Hadoop exports, empty resolver run) | every job completes; outputs and manifests valid | **FAIL**: `InputException: .../resolve/run-...: no RESEARCHER_IDENTITY link` |
| 9b | case 9b: works with no pairs (single-author works, plus one pair with no year) | completes. 0 edges, 3 stats/metrics/component rows, uncertainty shares None, W2 fraction and means None, no NaN or Infinity in any table, limitation about years present | PASS |
| 9c | case 9c: no selected works, but the resolver still links unselected records | completes, all tables empty, manifests valid | PASS |
| 9d | case 9d: resolver run with zero WORK decisions (`counters.WORK.input = 0`) | completes; disclosure lists WORK | **FAIL**: `IllegalStateException: invalid run manifest: INCONSISTENT_RECORD@disclosures.resolutionRates: must list the WORK task`. Thrown after every table, `_lineage`, `_load-manifest.json` and `_spark-metrics.json` were written; no `_SUCCESS` |
| 10 | case 10: disconnected graph (11 researchers) | 5 components (3, 2, 4, 1, 1), 2 singletons, largest 4, fraction 4/11. W2 has 0 researchers, fraction None. A->C FOUND 2 and H->K FOUND 3, with every hop's edge ID, weight, work and year matching the job 2 edges. A->D, A->F, F->G: NO_PATH. A->Z: ENDPOINT_NOT_IN_GRAPH. All 6 queries in W2: ENDPOINT_NOT_IN_GRAPH | PASS |
| 10b | case 10b: depth bound 2 | H->K, A->D and A->F: BEYOND_DEPTH_BOUND (not proved absent). F->G: NO_PATH | PASS |
| 11 | case 11: plain label propagation, cap 5 | pair window: outcome (5, false, 2), and every record has converged=false, iterationsRun 5, name label-propagation/1. Triangle window converges at round 3. Memberships still published. The monotone rule converges at round 2 | PASS |
| 11b | case 11b: components cap 2, k-core cap 1 on a 5-chain | the chain window publishes 0 component and coreness rows. Invariant failures "components converged within iterations.components" and "k-core converged within iterations.kCore", each with sample [2000-2004]. 5 METRICS_WITHOUT_COMPONENT drops. The pair window publishes normally | PASS |
| 12 | case 12: 1/1/1, 3/2/3 and 8/3/8 (graph/output/shuffle) partitions, compared table by table with run ID and root masked | identical sorted canonical JSON in every table | **FAIL**: `window-summaries` W1 `meanAverageCoauthorsPerPaper` is 1.8214285714285714 (1 partition) vs 1.8214285714285712 (8 partitions). Every other table is equal |
| 13 | case 13: generated graph (seed 20261111; 500 works, 600 people), driverRowLimit 50, full run | completes, every recorded driver action has maxRows <= 50, no invariant failure | PASS. 579 researchers, 4,243 coauthor edges, 1,003 metrics rows, 333 driver actions, largest recorded maxRows 50 |
| 13b | case 13b: clique ladder (sizes 1 to 27 in each of 2 windows: 378 people, 6,552 edges), driverRowLimit 50 | completes | **FAIL**: `IllegalStateException: k-core: 'coreness distribution per window' has more than 50 distinct keys; refusing to bring them to the driver` |
| extra | normalization: OpenAlex record IDs `HTTP://OPENALEX.ORG/W...` and `\thttps://openalex.org/W... \n` | A stays one LINKED node over 3 records (P3 C3). 0 positions without a resolver key, 0 LINK_SOURCE_REF_MISMATCH | PASS |
| extra | Parquet round trip of 8 tables (uncertainty, metrics, edges, path evidence, drop records, component summaries, distance estimates, researcher resolution) back through `Contracts.read` | equal sets of core records after the round trip | PASS |

Totals: 23 tests, 19 passed, 4 failed (9a, 9d, 12, 13b), 0 ignored.

Findings (defects; failing tests kept):
- **F1 (MEDIUM, spark-engineer), case 13b.** In `modules/spark/src/main/scala/org/scholarchain/spark/jobs/ComponentsJob.scala` (object KCoreJob, the `countByKey` near line 256), the keys are `coreness/<window>/<coreness>`. So there is one key per window per distinct coreness value. When that exceeds `driverRowLimit`, the Ledger refuses and the whole run aborts on a valid graph. Nothing unbounded reached the driver, but the run cannot complete. Possible fixes: bucket the values (as the community-size counter already does), or put the distribution in a table.
- **F2 (LOW-MEDIUM, spark-engineer), case 12.** In `TemporalJob.scala` (window summaries, `agg` near lines 167 to 197), the per-window means are built by summing doubles with `reduceByKey`. The result depends on partition order, so outputs are not logically identical under repartitioning. Fix: an order-independent sum, for example sorted or exact arithmetic per window.
- **F3 (MEDIUM, spark-engineer and domain-engineer), case 9d.** Two parts:
  - The core `SparkRunManifest` validator (`modules/core/.../SparkManifestModel.scala`, about lines 368 to 399) requires both tasks, each with `denominator >= 1`.
  - `RunOutputs.resolutionRates` (about lines 466 to 505) skips a task with input 0.
  - So any resolver run with zero WORK decisions can never produce a valid manifest. The failure comes after all outputs are written, which leaves a run directory without `_SUCCESS`. Because existing directories are refused, a rerun then needs a new `--attempt`.
  - Needed: a contract for disclosing a zero-denominator rate (domain-engineer), and the Spark side emitting it and checking disclosures before writing any output (spark-engineer).
- **F4 (LOW, or a human decision; spark-engineer), case 9a.** `Pipeline.run` requires exactly one identity-link policy version and throws `InputException` when there is no link at all. The work order says the empty-graph case should complete. Either Spark changes, or the human amends case 9. Even if F4 is fixed, 9a would then hit F3 for both tasks.

VALIDATION RESULTS:
- scalafmtCheckAll and scalafmtSbtCheck: [success], and the adversarial project compiles.
- No `NoSuchMethodError` or other Hadoop classpath problem appeared in any run. The two-Hadoop-lines risk did not show up.
- Driver-collection evidence: a grep of modules/spark/src/main finds no RDD `collect()`, `toLocalIterator`, `collectAsMap`, `countByValue` or broadcast outside `Ledger`. The remaining `collect {` and `.take(` hits are Scala collection methods.
- Expected values were derived by hand, not copied from spark-engineer's tests. Where my fixture resembles theirs (the disconnected graph), I changed its shape (11 researchers, fraction 4/11).

ASSUMPTIONS:
1. Using the Spark test helpers `InputFixture` and `SparkSuite` is allowed (the work order says so). Where the fixture could not express an adversarial input, I edited its written files on disk: rewritten canonical IDs with re-derived link IDs, duplicated or removed lines, extra all-source records, and resolver `counters`.
2. A realistic resolver manifest carries `counters.<task>.input/accepted/rejected/unresolved/conflict`, with `input = 0` for a task that had no decisions. This follows the shape of `run-0109b636.../manifest.json`.
3. For case 4, which work ID backs the merged edge (canonical or representative record) is a design choice. I only assert that it is one of the two and that it counts once.
4. In case 1, B's T = 2 follows the README rule that a record's team size still counts the rejected positions.
5. Case 12 compares logical content with the run ID and output root masked, because the run ID hashes the partition counts by design.

RISKS:
1. `sbt check` fails (EXIT=1) because of the 4 kept failing tests. I did not mark anything ignored.
2. In `Ledger.takeAll` and `countByKey`, `take(n + 1)` can bring `driverRowLimit + 1` rows to the driver before refusing, while the recorded `DriverAction` says `maxRows = n`. This is a low-severity observation, not a test failure.
3. Case 13 checks the recorded driver actions and that the run completes. An unrecorded collect would not show up in the manifest, which is why the grep evidence above matters.
4. No hook or permission block occurred.
5. Provenance:
   - Inputs are synthetic fixtures written to JVM temp dirs (`scholarchain-spark-*`), not kept. The generator seed is 20261111.
   - The configs are the Spark module's `config/local-sample-application.conf` with its `graph` block replaced, plus spark-analytics-config-v1 documents written by the test.
   - Code: HEAD 3321533 plus the uncommitted working tree.
   - Output: test temp dirs only.

MANUAL ACTION REQUIRED: The human decides F4: should an empty resolver run (zero identity links) refuse, or complete with empty outputs? If refusal is intended, case 9a needs amending.

BLOCKED-ON OWNER:
- spark-engineer: F1 (k-core coreness histogram key space), F2 (order-independent window-summary means), F3 Spark side (emit a zero-denominator disclosure and validate disclosures before writing output), F4 (empty resolver run). Reproduce with `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.spark.SparkEndToEndAdversarialSpec"`.
- domain-engineer: F3 contract side (how a rate with denominator 0 is disclosed in `SparkRunManifest`).

BLOCKED-ON EVIDENCE: A passing `sbt check` on the final tree. That needs the F1 to F4 fixes, or a human decision on F4. The meta-build test did not run in this gate.

NEXT GATE: Owner fixes for F1 to F4 and a rerun of `sbt -batch check` with the adversarial suite passing. Then code-reviewer reviews these test files and the fixes.
