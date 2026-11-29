# P04-LATE-01 hadoop-engineer: coauthor pairs for teams above `maxTeamSize`

Issued by the orchestrator on 2026-11-28, after Phase 17 was committed (`b1425ab`, hashes `a64db1f`), at the human's request ("commit phase 17 first then fix hadoop"). A late fix to Phase 4's pair preparation, made on branch `hadoop-late-fix`; it reaches `main` only after review and the human's approval, and is dropped otherwise.

## Problem

`PairExpansion.expand` returns no pairs for a team with more than `maxTeamSize` distinct members (default 100, ceiling 1000); `TeamLogic` counts `OVERSIZED_TEAM` and writes a `team-overflow` record. So coauthor pairs are never produced for large teams. The README Phase 4 work order asks for "candidate unordered coauthor pairs for every paper with at least two authors" and to "count and report unusually large author teams".

## Required change (owner: hadoop-engineer; `modules/hadoop/**` only)

1. For a team above `maxTeamSize`, also produce all `n * (n - 1) / 2` canonical pairs, with the same pair record (`CoauthorPairCandidate`, same fields and provenance as `pair-candidates`), into a NEW stream `large-team-pairs` of the `team-pair` job (`<root>/<snapshot>/<runId>/team-pair/large-team-pairs/part-*`).
2. Keep the existing behaviour for normal teams and for `pair-candidates` byte-identical: Spark reads only `pair-candidates`, so the coauthorship graph and every Spark metric stay unchanged. Do not change Spark, core contracts, the export (`Phase4JsonlExport`), scripts or Terraform.
3. Keep `OVERSIZED_TEAM` and the `team-overflow` record for such a team (the large team is still counted and reported); state in the record or its schema notes that its pairs are in `large-team-pairs`. Add a counter for the pairs written there (for example `LARGE_TEAM_PAIRS_EMITTED`) in `ScholarChainCounters`.
4. Memory: do not materialise a large team's pairs. Stream them to the output one at a time (for example through a sink like `BlockingLogic`'s `Sink`), so memory stays bounded by the team's member list, not by its pair count. State any remaining bound you keep (for example a hard ceiling above which a team still gets only the overflow record) and why; if you keep one, it must be explicit, counted and documented, never silent.
5. Deterministic output: same canonical order (`PairOrder.canonical`, sorted) as `PairExpansion`.
6. Update the scaladoc of `PairExpansion`, `TeamLogic` and `TeamPairJob` (stream list, bound policy) and the module README if it lists streams or the bound policy. `docs/**` is not yours: list in your report the exact lines of `docs/data-lineage.md` (and any other doc) that name the team-pair streams or the oversized-team policy, for a documentation-engineer follow-up.

## Acceptance tests (module tests, yours; each must fail before and pass after)

- A team of `maxTeamSize + 1` members (use a small `maxTeamSize`, for example 3 with 4 and 5 members): `pair-candidates` gets nothing for it, `large-team-pairs` gets exactly `n * (n - 1) / 2` pairs, hand-checked, canonical, no self pair, duplicates removed; `OVERSIZED_TEAM` and the new counter have the expected values; the `team-overflow` record is still written.
- A normal team: output identical to before (no row in `large-team-pairs`).
- A streaming test that shows the large-team path does not build the full pair vector (for example a team of a few thousand members with a counting sink, asserting the count and that no `Vector` of pairs is returned).
- A local job-runner or harness test of `TeamPairJob` that shows the `large-team-pairs` directory is written with the expected rows.
- The existing Hadoop tests stay green.

Run `sbt "hadoop/test"` and paste the real summary. Do not run `sbt check` (the orchestrator runs it). No AWS call. Do not commit.

## Report

End with the standard report contract, with the exact files changed, the tests added (names, and what each asserts), the fail-before evidence, and the doc lines for the follow-up.

## Round 2 (2026-11-28, code-reviewer findings on round 1: APPROVE WITH CONDITIONS)

Same branch and owner (`modules/hadoop/**` only); no commit, no AWS, do not run `sbt check`.

1. Finding 1 (provenance): `TeamLogic.RuleVersion` stays unchanged, on purpose. State that decision and its reason (a bump changes the run ID and so every `pair-candidates` byte) in the `RuleVersion` scaladoc and in the module README. Add an additive field to the `team-overflow` record that names the large-team rule, for example `largeTeamRuleVersion` (a new constant such as `hadoop-large-team-pairs/1`), so a record shows which behaviour produced it. Do not touch `pair-candidates`.
2. Finding 3 (task timeout): while a large team's rows are written, report progress to the framework every N rows (for example every 100,000) so `mapreduce.task.timeout` does not kill a long reduce call. Keep `TeamLogic` free of Hadoop types if it is now (for example a progress callback on the sink, or a `Sink` method that `HadoopSink` implements with `context.progress()`). Add a unit test that the callback is called the expected number of times for a team of known size.
3. Finding 7 (nits): rename the `TeamLogicSpec.scala:122` test so it says no `pair-candidates`, not no pairs; rewrap the README lines in the overflow-v1 paragraph and the counters list like their neighbours.
4. Finding 5 and 6 (evidence): in your report, give the exact procedure and command of the golden capture against the unchanged code (`a64db1f`), and quote the fail-before outputs (the logs are in the session scratch folder: `fail-before-1.log`, `fail-before-2.log`).

Run `sbt "hadoop/test"` and paste the real summary. End with the report contract and the exact changed lines.
