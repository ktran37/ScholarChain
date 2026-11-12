# Repair 02: P7-WO-02 review round 4 (domain-engineer then spark-engineer)

Routed by the orchestrator on 2026-11-12. Source: `reviews/round-04-p7-wo-02-code-reviewer.md`. Human decisions: `run-status.md`, "AFFILIATED_WITH join rule and join basis".

## Step A: domain-engineer (P7-WO-01c, modules/core only)

| Item | Action |
|---|---|
| Round 4 finding 2 + human "Yes, record it" | Add the join basis to `AffiliationEdge` (still unreleased `affiliation-edge-v1`, changed in place): how the researcher endpoint was reached (canonical-ID match, or a graph mention mapping) and, for a mention mapping, the mention ID and the identity link and decision IDs it rests on; validator, round-trip, and the AFFILIATED_WITH CSV layout and cross-field checks updated to carry it. Edge ID formula unchanged unless the basis must be part of it (justify) |
| Round 3 finding 2 (core part) | Refuse source `derived` for HAS_TOPIC rows |
| Round 3 finding 4 | Reword the `years` scaladoc: observed years, not an interval; several edges per pair, so counts need DISTINCT |
| Round 3 NIT 6 | Fix the stale layout list in SparkManifestModel.scala:674 |

## Step B: spark-engineer (after step A, modules/spark only)

| Item | Action |
|---|---|
| Human "Graph-backed only" | Rule 2 uses only job 1's mention-to-researcher mappings (`MentionState.nodeId` from job 1's `mentions` output), i.e. mentions that also have an AUTHORED edge; plus rule 1 (canonical ID). Remove the all-source-works path |
| Round 4 finding 2 | Fill the new join-basis fields on every edge |
| Round 4 finding 1 (blocking) | Tests for every safety check of the join that remains: a mention with no job 1 mapping, a non-LINKED target, an ambiguous author, F1, canonical-ID match, and the join basis; each shown with a mutation |
| Round 4 finding 3 | Counters and labels match the new rule |
| Round 4 finding 9 | Move HAS_TOPIC links on non-representative merged works to the representative work, keeping the original `sourceDataset`, de-duplicated, counted |
| Round 4 findings 7, 10, 11, 12 | README memory note covering `csvRecords` reads; rename the overstated test; itemize the run-manifest difference; drop categories consistent (optional) |
| Round 4 finding 8 | Edit and Write only |

### Added to step B on 2026-11-12 from review round 5 (sent to the running spark-engineer)

- Round 5 finding 1: the graph-backed mapping requires MentionState status LINKED with ACCEPTED decisions only; test and mutation for a non-LINKED mapping with an AUTHORED row.
- Round 5 finding 3: job-12 cross-file invariant with a counter (joinMentionId has an AUTHORED row from `:START_ID`, its link equals joinLinkId, decisions are that mapping's ACCEPTED ones); test and mutation.
- Round 5 finding 5: call core `AffiliationEdge.canonicalResearcherId`.

## Step C: domain-engineer (after step B review, modules/core only)

Make `researcherJoin` required for AUTHOR_ENRICHMENT edges, with exactly the tests listed in review round 5 finding 2 (a) to (f), plus optional round 5 NIT 6. Must land before P7-WO-05 loads files and before the Phase 7 gate.

## Routed elsewhere

- Round 4 findings 4, 5, 6: storage-engineer in P7-WO-05 (refuse a run with `invariantFailures`; S3 curated prefix keeps the Hadoop enrichment export so the pointer resolves; load by explicit file list or verify `_SUCCESS` handling; compute keys with core `StableIds`).
- Round 4 finding 9 note: rag-engineer in Phase 9.
