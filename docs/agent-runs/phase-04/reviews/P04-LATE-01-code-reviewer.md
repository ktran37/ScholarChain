# P04-LATE-01 code-reviewer: review of the large-team pairs change (three rounds)

Saved by the orchestrator on 2026-11-28 from the reviewer's hand-backs (the reviewer has no write tools), condensed; findings and verdicts as returned.

## Round 1 (code, round 1): APPROVE WITH CONDITIONS

No correctness or streaming defect found by reading the code.

- Correctness holds: `foreachPair` and `expand` share one loop over `ids.distinct.sorted`; `TeamLogic.largeTeamPairs` builds the record exactly like the normal branch (same `CoauthorPairCandidate.canonical` arguments, same `pairProv`, same key); a team is skipped only above the ceiling.
- Streaming holds: the reducer uses one `HadoopSink` per task and the 4-argument `resolve`; `HadoopSink.emit` writes straight to `MultipleOutputs`; the 3-argument in-memory forms are used only by tests.
- Byte identity and wiring hold: zero-valued counter increments are not stored; `ExportMap` and `Phase4JsonlExport.Specs` unchanged; Spark reads the exact stream name `pair-candidates`; the named output is registered, so no runtime failure.
- Tests: specific hand-checked values, the job path through the harness and the local runner, determinism, streaming.

Findings: (1) MEDIUM provenance: with no rule-version bump two behaviours share one run ID and rule version; condition: state the non-bump in the `RuleVersion` scaladoc and README, optionally add an overflow marker field, and have the human accept it. (2) MEDIUM cost: the new behaviour is on by default; a 10,000-member work writes 49,995,000 rows in one reduce call; the human acknowledges this before any EMR run. (3) LOW: no `context.progress()` while large-team rows are written; risk of `mapreduce.task.timeout`. (4) LOW: test heap and time of `GiantTeamSpec` and the new spec; needs `sbt check` timings. (5) LOW: the golden capture procedure must be stated. (6) NIT: fail-before evidence. (7) NIT: a test name and README wrapping. (8) NIT: `docs/data-lineage.md` follow-up.

## Round 2 (code, round 2): APPROVE WITH CONDITIONS (code conditions met)

Condition 1 met: the `RuleVersion` scaladoc and README state the deliberate non-bump and the right reason; `LargeTeamRuleVersion` is written only as the additive `largeTeamRuleVersion` field of the TEAM overflow record; tests assert it. Condition 3 met: `Sink.progress()` default no-op, `HadoopSink` calls `ctx.progress()`, `largeTeamPairs` calls it every `progressEvery` rows; tests assert the exact call rows and that normal teams never call it. BlockingLogic output is unchanged (only the empty trait method added; the only `Sink` implementations are `CollectingSink` and `HadoopSink`). Nits mostly met. Evidence items relayed, not verified by the reviewer.

New nits, not taken (they would have required another full `sbt check`): R2-1 the TeamPairJob scaladoc and README say progress keeps the task timeout from killing a long reduce call; the real guarantee is that the timer is reset every 100,000 rows. R2-2 a test comment at `LargeTeamPairsSpec.scala:311` says the HadoopSink forwards to `context.progress()`, which the test does not assert. R2-3 three README lines are still longer than their neighbours.

## Round 3 (docs, P04-LATE-01b): APPROVE WITH CONDITIONS, then fixed

All changed sentences in `docs/data-lineage.md` 161 to 163, 272, 307 and `docs/graph-analytics.md` 145 to 147 match the code; line 307 numbers unchanged; links resolve. D1 (fix): "the Spark input, which is `pair-candidates` only" overstated (Spark reads seven export streams; `pair-candidates` is its only pair input). D2 (nit): line 272 omitted teams above 10,000 members. D3 (nit): line 161 hard-coded 100. documentation-engineer fixed D1 to D3 in round 2; the orchestrator checked the three sentences.

## Orchestrator, after the reviews

`sbt check` on the final tree of `hadoop-late-fix`: exit 0, 4,986 tests, 0 failed, 1 skipped; `LargeTeamPairsSpec` 9 tests in 13.7 s, `GiantTeamSpec` 22 tests in 18.0 s (`../verification/p04-late-01/sbt-check.log`). Open for the human: accept the rule-version non-bump with the `largeTeamRuleVersion` marker; acknowledge the large-team output volume before any EMR run. Not taken: R2-1 to R2-3 (wording nits).
