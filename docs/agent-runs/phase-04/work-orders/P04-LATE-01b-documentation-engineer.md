# P04-LATE-01b documentation-engineer: docs for the large-team pairs change

Issued by the orchestrator on 2026-11-28, on branch `hadoop-late-fix`, after hadoop-engineer's P04-LATE-01 (rounds 1 and 2; work order `P04-LATE-01-hadoop-engineer.md` in this folder). The code change is in `modules/hadoop/**` and is uncommitted; read `git diff modules/hadoop` and `modules/hadoop/README.md` first, and state only what the code shows.

What changed in the code: for a team above `maxTeamSize` (default 100) the `team-pair` job now also writes all n(n-1)/2 canonical pairs to a new stream `team-pair/large-team-pairs` (same `CoauthorPairCandidate` record and provenance as `pair-candidates`), streamed, up to `TeamLogic.LargeTeamMemberCeiling` = 10,000 distinct members; above that only the `team-overflow` record is written and `LARGE_TEAM_PAIRS_SKIPPED` is counted. New counters `LARGE_TEAM_PAIRS_EMITTED`, `LARGE_TEAM_PAIRS_SKIPPED`; the `team-overflow` TEAM record gains `largeTeamPairsStream`, `largeTeamPairsEmitted`, `largeTeamPairsSkipped`, `largeTeamMemberCeiling`, `largeTeamRuleVersion` (`hadoop-large-team-pairs/1`). `pair-candidates`, the export and Spark are unchanged: Spark still reads only `pair-candidates`. `large-team-pairs` is not exported.

Change only these lines (as listed by hadoop-engineer):

- `docs/data-lineage.md:161` (team-pair reducer row): add `large-team-pairs` to the outputs and say a team above 100 still goes to `team-overflow` and its pairs are written to `large-team-pairs`, up to 10,000 members.
- `docs/data-lineage.md:162` (team-pair counters row): add `LARGE_TEAM_PAIRS_EMITTED` and `LARGE_TEAM_PAIRS_SKIPPED`.
- `docs/data-lineage.md:163` (rejects row): optionally note that the pairs of an oversized team are in `large-team-pairs`.
- `docs/data-lineage.md:272`: keep the Spark statement (still true for the Spark input) and add that larger teams' pairs exist only in the Hadoop `large-team-pairs` stream.
- `docs/data-lineage.md:307` (historical results): do NOT change the numbers; add a short dated note that those runs predate this change and their pair counts are `pair-candidates` only.
- `docs/graph-analytics.md:142-145`: optionally add a one-line cross-reference that Spark never reads `large-team-pairs`.

No other file. Do not commit. Check that relative links resolve. No mention of any grading or checking tool. End with the standard report contract and the exact changed lines.
