# Phase 04 late fix P04-LATE-01: human approval

Late fix, made on 2026-11-28 after Phase 17 (branch `hadoop-late-fix`, from `a64db1f`). It is not part of the original Phase 4 work.

Change: for a team above `maxTeamSize` (default 100), the `team-pair` job also writes all of its coauthor pairs to a new stream, `team-pair/large-team-pairs`, up to 10,000 members. `pair-candidates`, the export and Spark are unchanged. Docs: `docs/data-lineage.md`, `docs/graph-analytics.md`.

Evidence: `sbt check` exit 0, 4,986 tests, 0 failed, 1 skipped (`verification/p04-late-01/sbt-check.log`); code-reviewer APPROVE WITH CONDITIONS, conditions met (`reviews/P04-LATE-01-code-reviewer.md`).

Decision: ACCEPTED.
- [x] I accept that `TeamLogic.RuleVersion` stays `hadoop-team-pair/2`; the large-team behaviour is marked by `largeTeamRuleVersion` in the overflow record.
- [x] I acknowledge that a very large team can write tens of millions of pair rows. No EMR run is planned for this fix; any future EMR run needs my cost approval first.
- [x] I accept the three wording nits left unfixed (R2-1 to R2-3).

Name: Kim Ngan Tran   Date: 2026-11-28   Signature: KNT
