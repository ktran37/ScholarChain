# P6-WO-03 spark-engineer final report

Saved by the orchestrator, verbatim, from the agent's hand-back on 2026-11-11. Evidence copied to `../verification/`: `p6-wo-03-spark-engineer-sbt-check.log`, `p6-wo-03-real-run.log`, `p6-wo-03-real-run-counters.json`.

Orchestrator check: an independent `sbt -batch check` run by the orchestrator on the same tree, 2026-11-11T04:52:38Z to 04:58:25Z, EXIT 0, 34 Spark tests passed, gate marker recorded (`../verification/p6-wo-03-orchestrator-sbt-check.log`).

Orchestrator notes for review (not findings): (1) on the real sample, communities equal components in every window and no researcher appears in two consecutive windows, so the community, bridge and temporal behaviour is shown only on the hand-checkable fixtures; (2) the monotone label-propagation rule (decision 3) departs from plain label propagation and depends on ID order, which the reviewer should assess; (3) the benchmark pair is trivial (distance 1).

---

Jobs 4 to 9 are built and tested: components, paths, communities, bridge measures, k-core and temporal analysis. All 34 Spark tests pass, the real-input run exits 0 with 24 invariants checked and 0 failures, and `sbt check` passes (EXIT=0). The main finding: on the real sample the communities equal the components in every window, and no researcher appears in two consecutive windows. So bridge and temporal results there say little beyond connectivity, although the code works on the hand-checkable graphs. Recommended next step: send the modules/spark diff to `code-reviewer`. I'm flagging one design choice for review: community detection uses a monotone label-propagation rule instead of the plain one (decision 3).

STATUS: DONE
OWNER: spark-engineer
WORK ORDER: P6-WO-03. Spark jobs 4 to 9 (components, bounded BFS paths with a sampled distance estimate, label-propagation communities, bridge measures with optional sampled betweenness, k-core, per-window temporal analysis). Every iterative job checkpoints, the bounded driver-action discipline is kept, and each part has hand-checkable fixture tests. Includes a re-run on the real inputs, README extension and `sbt check`.

KEY DECISIONS
1. One per-window graph and one fixed-point loop.
   - All windows are processed at once, with state keyed by (window, researcher) and the single `RunContext` partitioner, so joining state with the adjacency is narrow and each round has one message shuffle.
   - Each round is persisted and reliably checkpointed to `checkpointDir`, then the changed keys are counted per window.
   - A window converges at its first round with no change. At the cap it is recorded as `converged=false` with `iterationsRun` equal to the cap.
   - Nodes per window are researchers with P_r >= 1 in that window, so isolated researchers are included.
2. Components (job 4): min-label propagation (hash-min). The anchor is the smallest member, giving the `comp-v1` ID.
   - A window that does not converge publishes no component rows (the contract requires convergence). This is an invariant failure, and its `ResearcherMetrics` rows are rejected as `METRICS_WITHOUT_COMPONENT`.
   - `ComponentSummary` per window: researchers, components, singletons, largest component and its fraction.
3. Communities (job 6): weighted synchronous label propagation (`monotone-label-propagation/1`).
   - Votes sum `jointPublicationCount` per label, ties go to the smallest label, and a node moves only to a smaller label. It always converges.
   - Reason: plain synchronous label propagation oscillates forever on every isolated coauthor pair, a two-node bipartite case that is common in this data. The plain rule (`label-propagation/1`) is kept so a test can show the oscillation, the cap and the recorded `converged=false`.
   - Limitation: the result depends on ID order, because a label can only spread to larger IDs.
   - Non-converged community assignments are published with the flag set in every record.
4. Bridges (job 7, `bridge-measures/1`): degree, cross-community degree and other communities touched are exact given the communities.
   - Participation coefficient is unweighted: `1 - sum_s (k_s/k)^2` over coauthor counts, and `None` when degree is 0.
   - `ResearcherMetrics.bridgeScore` holds the participation coefficient; `bridgeAlgorithm` is `participation-coefficient/1`.
   - Optional sampled betweenness (`sampled-brandes/1`) runs when `config-v1` `bridge.algorithm` is `approxBetweenness`. It uses `bridge.sampleSize` seeded sources per window and `bridge.randomSeed`, caps BFS depth at `bridge.maxIterations`, and scales by n/k/2.
   - Caveat (stated in the code and README): the estimate is unbiased only if the BFS is not truncated, its relative error is about 1/sqrt(k), and no per-researcher error is reported.
5. K-core (job 8): distributed h-index iteration (Montresor et al. 2013). It is not literal round-by-round peeling, but its fixed point equals sequential peeling. Tests check it against hand peeling, and the real run against a Python peel.
6. Paths (job 5):
   - Benchmark pairs: bounded BFS by frontier joins per (pair, window). Each node's parent is the smallest predecessor ID (the documented tie-break). Paths are rebuilt by at most `depthBound` joins.
   - Statuses: FOUND, NO_PATH, BEYOND_DEPTH_BOUND, ENDPOINT_NOT_IN_GRAPH.
   - Distance estimate: per component of 2 or more members, multi-source BFS from up to `distanceSampleSize` sources chosen by seeded rank. Reports mean path length, effective diameter (90%, no interpolation), maximum observed distance, and an exact flag.
   - No all-pairs computation and no graph collected to the driver.
7. Temporal (job 9): compares consecutive windows in configuration order.
   - Communities are matched by member overlap: each later community gets its best predecessor by Jaccard (ties: larger shared count, then smallest ID).
   - Per-researcher `TemporalChange` rows carry deltas and a `communityContinued` flag. `WindowSummary` gives per-window aggregates.
   - Limitation: overlapping configured windows share works, so their changes are not independent.
8. `ResearcherMetrics` are now assembled with componentId and componentSize, communityId, the participation coefficient as bridgeScore, and coreness.
9. Test fixture person IDs are now `openalex:A<3 digits per character>`, so ID order equals label order and every tie-break can be followed by hand. The UNRESOLVED and CONFLICTED canonical IDs changed to `s2author:` and `scid-v1` accordingly. All P6-WO-02 tests still pass.

REAL-INPUT RUN (local, SequenceFile parts; jobs 1 to 9)
- Command, from the repository root with R set to it:
  `sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun --hadoop-run-dir $R/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 --hadoop-format sequencefile --resolution-run-dir $R/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 --config $R/modules/spark/src/test/resources/config/local-sample-application.conf --spark-config $R/modules/spark/src/test/resources/config/local-sample-spark-analytics.conf --output-root $R/target/phase6/spark-p6-wo-03"`
- Exit 0. Output: /Users/ktran/Documents/GitHub/ScholarChain1/target/phase6/spark-p6-wo-03/run-95c4ab5d269ea0b4d456ad802237f630/
- The Spark run ID is the same as in P6-WO-02, because it depends only on inputs and configuration.
- Log: agent scratchpad `run-wo03.log` (copied to `../verification/p6-wo-03-real-run.log`)
- 24 invariants checked, 0 failures; 125 bounded driver actions; 0 rejected-integrity rows.

| Window | Researchers | Components | Singletons | Largest (fraction) | Communities | Coreness (value:count) |
|---|---|---|---|---|---|---|
| 1960-1999 | 56 | 15 | 2 | 8 (0.143) | 15 | 0:2 1:11 2:11 3:11 4:14 6:7 |
| 2000-2009 | 33 | 14 | 4 | 6 (0.182) | 14 | 0:4 1:12 2:6 3:6 4:5 |
| 2010-2019 | 27 | 14 | 6 | 4 (0.148) | 14 | 0:6 1:10 2:3 3:8 |
| 2020-2029 | 90 | 22 | 6 | 9 (0.100) | 22 | 0:6 1:4 2:9 3:4 4:10 5:18 6:14 7:16 8:9 |

- Community size distribution (size bucket: count):
  - 1960-1999: 1:2, 2:5, 3-5:4, 6-10:4
  - 2000-2009: 1:4, 2:6, 3-5:3, 6-10:1
  - 2010-2019: 1:6, 2:5, 3-5:3
  - 2020-2029: 1:6, 2:2, 3-5:6, 6-10:8
- Communities equal the components in every window: 0 cross-community edges, so the participation coefficient is 0 wherever it is defined.
- Convergence and iterations per algorithm (every window converged):

| Algorithm | Rounds per window (1960s, 2000s, 2010s, 2020s) | Cap |
|---|---|---|
| components | 2, 2, 2, 2 | 30 |
| communities | 2, 2, 2, 2 | 20 |
| k-core | 2, 2, 1, 1 | 50 |
| betweenness BFS (levels) | 3, 3, 2, 2 | 10 |

- Betweenness used 56, 33, 27 and 64 sources (seed 42, sample size 64). The highest sampled betweenness is 15, in 1960-1999.
- Benchmark pair (orcid:0000-0001-5024-6613 to orcid:0000-0001-6190-8707): FOUND at distance 1 in 2000-2009 (direct coauthors); ENDPOINT_NOT_IN_GRAPH in the other three windows. The pair is trivial; you may want a better one for later work.
- Distance estimates: 47, all exact (every component has at most the 16 sampled members). Mean path length at most 1.536; effective diameter at most 2.
- ResearcherMetrics: 206 rows.
- Per-window changes: no researcher appears in two consecutive windows of the sample. The 266 TemporalChange rows are all one-sided:
  - 1960-1999 to 2000-2009: 56 left, 33 entered;
  - 2000-2009 to 2010-2019: 33 left, 27 entered;
  - 2010-2019 to 2020-2029: 27 left, 90 entered.
  That gives 0 community matches and no deltas.
  Window means: C_r 3.25, 2.00, 1.48, 4.80; A_r 2.92, 1.88, 1.48, 4.80; largest component fraction 0.143, 0.182, 0.148, 0.100.
- Independent cross-check: a Python computation from the written edges and nodes reproduces every component membership and every coreness (by sequential peeling), and confirms community size equals component size for every node.

FILES CREATED (all under /Users/ktran/Documents/GitHub/ScholarChain1/modules/spark/)
- src/main/scala/org/scholarchain/spark/jobs/{WindowGraph.scala, ComponentsJob.scala (also holds KCoreJob), CommunitiesJob.scala (also holds BridgesJob), SampledBfs.scala, TemporalJob.scala}
- src/test/scala/org/scholarchain/spark/AnalyticsFixturesSpec.scala

FILES MODIFIED
- src/main/scala/org/scholarchain/spark/SparkSupport.scala: algorithm versions, `Ledger.takeAll`.
- Pipeline.scala: `GraphAnalytics.run`, `GraphAnalyticsResult`.
- LocalRun.scala: runs jobs 4 to 9; new tables; `algorithmRuns`, `componentSummaries` and `windowSummaries` in `_counters.json`.
- jobs/CollaborationStatsJob.scala: `toMetrics` takes `MetricExtras`.
- src/test/scala/org/scholarchain/spark/SparkSuite.scala: settings parameters, temporary checkpoint directory, `runAll`, `bridgeConfig`.
- InputFixture.scala: order-preserving person IDs.
- GraphFixturesSpec.scala: one assertion changed from `openalex:` to `s2author:`.
- README.md: jobs 4 to 9, partitioning and shuffle table per job, checkpoints, definitions and limitations, driver actions, tests, real-run results, known limits.
- Nothing outside modules/spark/**. The `docs/` and `scripts/` changes in git status belong to other agents; I did not touch them.

COMMANDS RUN
- `sbt -batch sparkAnalytics/compile`: exit 0.
- `sbt -batch sparkAnalytics/test`, after the fixture ID change: 25/25 passed.
- `sbt -batch "sparkAnalytics/testOnly org.scholarchain.spark.AnalyticsFixturesSpec"`: first run 7 of 9 passed. One failure was a test closure capturing the suite. The other was my wrong expected value (the default sample of 4 sources on a 5-node star; fixed by setting the sample to 5). Both fixed; then 9/9.
- Mutation checks, each reverted (confirmed by grep):
  - h-index off by one: 3 of 9 failed;
  - monotone rule removed: 7 of 9 failed.
- `sbt -batch sparkAnalytics/Test/compile`: exit 0, no warnings.
- `sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun …"` (above): exit 0.
- `python3 -I …/crosscheck3.py target/phase6/spark-p6-wo-03`: exit 0, read-only.
- `sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/test`: exit 0, 34/34.
- `sbt -batch check`: EXIT=0.

TEST RESULTS
`sbt -batch check` on tree HEAD 3321533f1be6d77ea619df1e6882357c5c7ab836 plus the uncommitted modules/core (P6-WO-01) and modules/spark (P6-WO-02/03) work. Started 2026-11-11T04:46:28Z, finished 04:52:19Z, EXIT=0. Raw log: agent scratchpad `sbt-check-wo03.log` (copied to `../verification/p6-wo-03-spark-engineer-sbt-check.log`). Tail:
```
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 730, Failed 0, Errors 0, Passed 730
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 34, Failed 0, Errors 0, Passed 34
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[success] Total time: 346 s (0:05:46.0), completed Nov 10, 2026, 10:52:18 PM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
EXIT=0
```
The 34 are the Spark module. The marker was written by the build's `markTestRun`. The only modules/spark file newer than the log is a macOS `.DS_Store`, which I did not create.

AnalyticsFixturesSpec cases, each with an expected-value table in the code:
- Triangle plus pendant: component size 4 with 4 edges; coreness 2/2/2/1; one community after 3 rounds; PC 0; path A-C-D with hop weights, works and years; exact betweenness (C = 2); exact distances (12 pairs, mean 1.3333, effective diameter 2); assembled ResearcherMetrics.
- Two cliques joined by bridge researcher X: communities {A,B,C,X} with 6 internal and 3 cross edges, and {E,F,G} with 3 internal and 3 cross; PC 0.5 for X and 4/9 for E, F, G; cross degree; betweenness of X = 9; coreness 3.
- Disconnected graph with singletons: 4 components, 2 singletons, largest fraction 3/7; NO_PATH twice; ENDPOINT_NOT_IN_GRAPH; PC undefined and no bridge score for isolated researchers; distance estimates only for components of 2 or more.
- Star: one community after 3 rounds; betweenness of the centre = 6; mean distance 1.6.
- Plain label propagation on a coauthor pair: cap 5, `converged=false`, 2 nodes changing in the last round, recorded in every record; the monotone rule converges in 2 rounds on the same pair.
- Caps below the rounds needed: label propagation is published with `converged=false`; components publish 0 rows, record an invariant failure, and 6 metrics rows are rejected.
- Checkpoint check: `ReliableCheckpointRDD` appears in the lineage.
- Temporal: Jaccard 2/3 match, deltas, continuity flags, window summaries, community IDs never equal across windows.
- Determinism: identical outputs with 1 and 5 graph partitions.

VALIDATION RESULTS
- Job 4 to 9 invariants, all 0 violations on the real run: component records valid, member count equals componentSize, components and k-core converged, coreness within [0, degree], path evidence valid, community records and cross-community edges valid, bridge records valid. The P6-WO-02 invariants also still hold.
- Every core record written (ComponentMembership, ComponentRecord, PathEvidence, CommunityMembership, CommunityRecord, CrossCommunityEdge, BridgeRecord, CorenessRecord, ResearcherMetrics) passes `Contracts.write`.
- Python cross-check as above.

ASSUMPTIONS
1. Using the monotone label-propagation rule instead of the plain one is within "label propagation with a deterministic tie-break". The plain rule is kept and tested to show oscillation.
2. The h-index k-core is acceptable as the distributed peeling method, since its fixed point equals peeling and the tests confirm it.
3. The participation coefficient is unweighted and is the measure stored in `bridgeScore`. Betweenness is optional and recorded only in BridgeRecord.
4. Sampled betweenness runs only when `bridge.algorithm` is `approxBetweenness`; any other value is recorded as not computed.
5. Temporal comparison uses consecutive windows in configuration order.
6. Interim JSON lines and Spark-internal rows (`ComponentSummary`, `DistanceEstimate`, `TemporalChange`, `CommunityMatch`, `WindowSummary`, `WindowFeatures`) remain until P6-WO-04.

RISKS
1. No new hook or permission blocks in this order. The earlier P6-WO-02 blocks (in its RISKS) still apply, including block 1b for your review.
2. On the real sample, communities equal components and no researcher spans two windows. Bridge, community and temporal results on that data say little beyond connectivity.
3. Communities depend on ID order (a property of the monotone rule).
4. Checkpoint files collect under `checkpointDir`. For the local config that is modules/spark/target/spark-checkpoints (ignored by git; nothing is deleted). Tests use temporary directories.
5. Sampled betweenness has no per-researcher error bound.
6. Scale is unverified: local run only, no cluster.

MANUAL ACTION REQUIRED: none. The open question on P6-WO-02 block 1b still stands.

BLOCKED-ON OWNER: none for this order. The domain-engineer recommendations from P6-WO-02 still stand. Core contracts may also be wanted for `DistanceEstimate`, `TemporalChange`, `CommunityMatch` and `WindowSummary` before the P6-WO-04 export.

BLOCKED-ON EVIDENCE: none. The bounded EMR Spark run is not in this order and was not run.

NEXT GATE: `code-reviewer` verdict on the modules/spark diff (Spark tests, sample run, output invariants: the spark-engineer primary gate); then P6-WO-04.
