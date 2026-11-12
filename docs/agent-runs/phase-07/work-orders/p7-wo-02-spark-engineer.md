# P7-WO-02 work order: spark-engineer, loader-ready exports

Status: SENT 2026-11-12 after P7-WO-01 (review round 2 APPROVE) and P7-WO-01b (review round 3 APPROVE).

Owner: spark-engineer. Paths: `modules/spark/**` only. No new library. Only sbt user while it runs.

Read first: `prompt.md` (README Phase 7); `assignments.md`; `../run-status.md` (human decisions); the core contract reports `../agent-reports/p7-wo-01-domain-engineer-report.md`, `../agent-reports/repair-01-domain-engineer-report.md`, `../agent-reports/p7-wo-01b-domain-engineer-report.md` (section "UPSTREAM FIELDS SPARK-ENGINEER MUST READ"); reviews `../reviews/round-01-...`, `round-02-...`, `round-03-...`; `../verification/p7-wo-00-service-limits.md` (with both addenda); the "For Phase 7" section of `../../phase-06/orchestrator-summary.md`. Core API: `NeptuneCsv` (10 layouts, row renderers, `validateFile(layout, bytes, graphPolicyVersion)`), `AffiliationEdge`, `StableIds.publishedInEdgeId`, `hasTopicEdgeId`, `affiliatedWithEdgeId`, `authoredEdgeId`.

## Deliverables

1. **Neptune openCypher CSV export** for all 10 layouts: Researcher, Work, Venue, Institution, Topic nodes; AUTHORED, PUBLISHED_IN, COAUTHORED_WITH, HAS_TOPIC, AFFILIATED_WITH relationships. Render rows only through the `NeptuneCsv` functions; write the core header line at the top of every part file; run the core file check on each written part file (bytes overload, run graph policy) inside the job and fail the run on any violation. CSV entries go in `_load-manifest.json` and `_run-manifest.json` with format CSV, the layout version, layout name, content hash and record count, at a path disjoint from every PARQUET table (not `root/<name>`; the core path rule enforces this).
2. **JSON-lines export** (core `Contracts` encoding) for every DYNAMODB and S3_VECTORS load entry, also at disjoint paths.
3. **HAS_TOPIC table** from the Hadoop `work-topic-links` export, dropping links whose endpoint is not an exported Work or Topic node, with a drop record and counter. If a link must move to a representative merged work, keep the original `sourceDataset` (never `derived`) and de-duplicate by `:ID` (review round 3 finding 2).
4. **AFFILIATED_WITH table** (`AffiliationEdge`, basis AUTHOR_ENRICHMENT) from the Hadoop `enrichment` export. Join rule (review round 3 finding 1), using only identity decisions that already exist: an enrichment author (source, sourceAuthorId) joins to a researcher when that researcher's canonical ID is that source author ID, or when an accepted resolver identity link maps a mention carrying that source author ID to the researcher. No new merges and no new match rule. An author mapping to more than one researcher, or to none, is dropped and counted. The institution endpoint must be an exported Institution node ID (use the institutions table's external-ID mapping where it exists); otherwise drop and count. If a correct join needs a new identity rule, stop and return BLOCKED-ON EVIDENCE with the exact question; that is a human decision. RESEARCHER_RECORD rows come from `CanonicalResearcher.affiliationIds`, de-duplicated (round 3 NIT 5); report that this is 0 rows today.
5. **Evidence targets** (review round 3 finding 3): export `affiliation-edges` and `work-topic-links` (the exported HAS_TOPIC source records) as S3 tables and as DYNAMODB JSON-lines load entries, so the AFFILIATED_WITH `sourceEvidence` pointer and each HAS_TOPIC edge resolve to a stored record keyed by edge ID. Report the key you propose; storage-engineer defines the table in P7-WO-05.
6. **PUBLISHED_IN ID**: compute it with `StableIds.publishedInEdgeId` instead of the inline formula (review round 1 finding 7). IDs must not change; show the Phase 6 PUBLISHED_IN digests are equal.
7. **Distributed only**: no driver collection beyond the bounded `Ledger` limits; add partitioning and shuffle for each new step to the module README.

## Tests

- CSV node and edge IDs equal the Parquet IDs on the fixtures; every written part file passes the core file check; AUTHORED `:ID` equals `authoredEdgeId` recomputed with the manifest policy and (`:START_ID`, `:END_ID`, mentionId) equal the Parquet row (review round 1 finding 8); every COAUTHORED_WITH row's `representativeWorkIdsRef` resolves to edge-support rows.
- HAS_TOPIC and AFFILIATED_WITH fixtures with hand-derived expectations, including join drops, ambiguous authors, unmatched institutions, and duplicate links.
- Determinism: double run gives the same run ID and equal record digests for every new table.
- Each behaviour change has a test that fails without it (temporary mutations, logs kept under `modules/spark/target/p7-wo-02/`, reverted, files shown identical).

## Real-sample run and gate

Re-run the Phase 6 reproduction command (`../../phase-06/orchestrator-summary.md` section 6; regenerate inputs under `target/phase6/` if missing) into a new output root. Report the run ID, every new manifest entry with record counts, join and drop counters, and whether every Phase 6 Parquet `recordDigest` is unchanged. Then `sbt -batch check`: it takes about 700 s (above the 600 s foreground limit), so run it in the background with output to a log under `modules/spark/target/p7-wo-02/` ending with an exit-code line; the build records the passing gate itself. The Stop hook will block your stops meanwhile; wait, do not work around it. Use only Edit and Write for source changes. Report any guard block verbatim. Never edit `docs/agent-runs/**`. Finish with the exact report contract.
