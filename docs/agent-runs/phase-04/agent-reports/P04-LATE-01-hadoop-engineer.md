# P04-LATE-01 hadoop-engineer report (rounds 1 and 2)

Saved by the orchestrator on 2026-11-28 from the agent's two hand-backs, condensed to the report contract. Work order: `../work-orders/P04-LATE-01-hadoop-engineer.md`. Branch `hadoop-late-fix`, from `a64db1f`.

STATUS: DONE (both rounds)
OWNER: hadoop-engineer
WORK ORDER: P04-LATE-01. For a team above `maxTeamSize`, also write all n(n-1)/2 canonical coauthor pairs to a new `team-pair` stream `large-team-pairs`, streamed, not materialised; keep `pair-candidates` and all normal-team output byte-identical; keep `OVERSIZED_TEAM` and `team-overflow`; add counters. Round 2: code-reviewer's conditions (rule-version note and marker field, progress reporting, two nits, evidence).

FILES CREATED:
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/LargeTeamPairsSpec.scala`

FILES MODIFIED:
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Records.scala` (`Streams.LargeTeamPairs = "large-team-pairs"`, named output `largeteampairs`)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Counters.scala` (`LARGE_TEAM_PAIRS_EMITTED`, `LARGE_TEAM_PAIRS_SKIPPED`)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/PairExpansion.scala` (`foreachPair(ids)(f): Long` streams the pairs; `expand` uses the same loop, results unchanged)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/TeamLogic.scala` (`TeamParams.largeTeamMemberCeiling` default `LargeTeamMemberCeiling = 10000`; `TeamParams.progressEvery` default `ProgressEvery = 100000`; 4-argument `resolve` and `team` with a `largePairs` sink, 3-argument forms kept for tests; `largeTeamPairs` writes the same `CoauthorPairCandidate`, key and provenance as `pair-candidates`; overflow TEAM record gains `largeTeamPairsStream`, `largeTeamPairsEmitted`, `largeTeamPairsSkipped`, `largeTeamMemberCeiling`, `largeTeamRuleVersion`; `RuleVersion` left at `hadoop-team-pair/2` on purpose, with the reason in its scaladoc; new `LargeTeamRuleVersion = "hadoop-large-team-pairs/1"`)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/TeamPairJob.scala` (`large-team-pairs` in `Streams_`; the reducer passes a `JobSupport.HadoopSink`)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingLogic.scala` (round 2: `Sink.progress()` default no-op; nothing in BlockingLogic calls it)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/JobSupport.scala` (round 2: `HadoopSink.progress()` calls `ctx.progress()`)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/PipelineDriver.scala` (scaladoc only: job graph; `large-team-pairs` deliberately not exported)
- `modules/hadoop/src/main/scala/org/scholarchain/hadoop/RunConfig.scala` (scaladoc only)
- `modules/hadoop/README.md` (job graph, streams table, `overflow-v1` TEAM fields, counters, bounds, rule-version decision)
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/TeamLogicSpec.scala` (header comment; round 2: one test renamed to "no pair-candidates rows")

COMMANDS RUN: golden capture on the unchanged code at `a64db1f` (a temporary spec, deleted after); `sbt "hadoop/testOnly ...LargeTeamPairsSpec"` for each fail-before step and after; `sbt "hadoop/scalafmtAll" "hadoop/scalafmtCheckAll"`; `sbt "hadoop/test"` (both rounds); `sbt "adversarial/testOnly ...GiantTeamSpec ...DuplicateIdSpec ...CrossModuleSpec"` (read-only extra validation). Logs: `../verification/p04-late-01/`.

TEST RESULTS:
- Round 1 `hadoop/test`: Passed 352, Failed 0. Round 2: Passed 353, Failed 0 (`round2-hadoop-test.log`). Adversarial team specs: Passed 46, Failed 0.
- Fail-before, round 1: tests only, 37 compile errors (`round1-fail-before-compile.log`); against a scaffold, 5 of 8 failed (`round1-fail-before-scaffold.log`). Round 2: with the two new lines removed, 4 of 9 failed (`round2-fail-before.log`).
- `LargeTeamPairsSpec` (9 tests): teams of 4 and 5 with `maxTeamSize` 3 give exactly 6 and 10 hand-checked canonical rows in `large-team-pairs`, none in `pair-candidates`, rows byte-equal to the normal path with `maxTeamSize = n`, counters and overflow fields checked; `foreachPair` removes duplicates; normal teams of 1, 2, 3, 5, 10, 100 are byte-identical to before (SHA-256 golden `3836d06e...` captured on the unchanged code); 3,000 members streamed with O(1) state (4,498,500 pairs); a 2,000-member team streams 1,999,000 rows to the sink while the outcome holds none, 19 progress calls; above the ceiling the team is skipped and counted; progress is called at the expected rows for every values 1, 3, 5, 10, 11 and 0; `TeamPairJob` writes `team-pair/large-team-pairs` through the harness and twice through the local job runner, deterministically.

VALIDATION RESULTS: `hadoop/scalafmtCheckAll` success; determinism over two local runs; golden equal before and after; no change to the export map, `Phase4JsonlExport`, core, Spark, scripts or Terraform.
ASSUMPTIONS: `large-team-pairs` is a job-directory stream only, not exported; the rule version is not bumped (a bump changes every `pair-candidates` byte and every run ID), and the large-team behaviour is named by `largeTeamRuleVersion` in the overflow record; the 10,000-member ceiling is an output-volume bound (49,995,000 rows for one work), explicit, counted and documented; 100,000 rows per progress call is enough under the default 600 s task timeout.
RISKS: old and new runs of the same input share a run ID (tell them apart by the counters or the overflow fields); the 3-argument test forms materialise large-team rows; output volume on real oversized teams is not measured (Phase 15 run B had 38 oversized teams); `ctx.progress()` forwarding is one line, checked by reading, not on a cluster. No hook or permission block.
MANUAL ACTION REQUIRED: the human approves before `hadoop-late-fix` is merged into `main`.
BLOCKED-ON OWNER: documentation-engineer for `docs/data-lineage.md` and `docs/graph-analytics.md` (done in P04-LATE-01b).
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer, the orchestrator's `sbt check`, the human's approval.
