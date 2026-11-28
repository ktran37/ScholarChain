# Phase 6 human gate

Reviewer: Kim Ngan Tran
Date: 2026-11-11

## Decision
- [x] ACCEPT WITH CONDITIONS

## Confirmations
- [x] Phase 6 authorized in chat on 2026-11-10 (no human-gate-authorize.md); I confirm it.
- [x] Test-scope build edge tests/adversarial -> sparkAnalytics approved.
- [x] F1 mutual pairs dropped and counted as RESOLUTION_SELF_PAIR.

## Decisions
- Round-1 finding 7 (config files re-created with Write after a keyword block): accepted as normal file creation.
- documentation-engineer Bash scratch writes (repair-10, repair-13): accepted; Known gap 1A noted.
- Monotone label propagation: accepted for Phase 6; revisit on larger data.
- Empty input completes with empty outputs: accepted.
- Code and rule versions stay /1: accepted.

## Conditions
1. Bounded EMR Spark run NOT RUN; deferred until Phase 11 (my decision, 2026-11-11). Requires the minimum EMR prerequisites before Phase 12/14 and a Scala 2.12 vs 2.13 runtime decision first.
2. Fix round-4 NITs in a later pass: docs/graph-analytics.md summary bullet and lineage pointer; RunOutputs rejected-mapping wording before any run on data with node-ID collisions.
3. Community, bridge and temporal results must be re-checked on a larger dataset before conclusions are drawn.
4. Track the deploy-engineer guard allowlist gap and the run-bounded-pipeline.sh:408 defect for Phase 12/14.

## Accepted residual risks
Sample is small (communities equal components; 0 cross-community edges); scale unverified;
contentHash not reproducible across JVMs (use recordDigest); results inherit entity-resolution uncertainty.

Accepted commit: `eb65008` (the hash in `commit.txt`, added to this gate by the human on 2026-11-28 because a commit cannot contain its own hash)
