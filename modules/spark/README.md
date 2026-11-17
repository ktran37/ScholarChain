# ScholarChain Spark module (Phase 6 graph analytics)

Owner: `spark-engineer`. sbt project `sparkAnalytics` (directory `modules/spark`), package
`org.scholarchain.spark`. Scala 3.3.9 with Spark 3.5.9 (`spark-core`, `spark-sql`, `Provided`, Scala
2.13 artifacts through `CrossVersion.for3Use2_13`). The module depends on `core` only. It reads the
Hadoop and entity-resolution outputs as files and imports no `hadoop` or `entity-resolution` code.
No GraphFrames and no GraphX. Jobs use the RDD API with explicit mapping to core records, because
Scala 3 has no Spark product encoders.

Status: jobs 1 to 11 (P6-WO-02 to P6-WO-04): canonical tables, coauthorship graph, statistics,
graph analytics, fact-only semantic summaries, partitioned Parquet export, load and run manifests,
the local (`LocalRun`) and cluster (`SparkAnalyticsMain`) entry points, and a determinism double
run. Every exported table is a core contract written through `Contracts.write`. Phase 7
(P7-WO-02): job 12 (`LoaderEdgesJob`, HAS_TOPIC and AFFILIATED_WITH tables) and job 13
(`LoaderExport`, loader-ready Neptune openCypher CSV and JSON-lines files); repair 02 step B:
graph-backed AFFILIATED_WITH joins with the join basis on every edge, HAS_TOPIC on the
representative work; see "Phase 7: loader-ready exports".

## Partitioning and shuffle boundaries per job

Every keyed shuffle in jobs 1 to 3 uses the one partitioner `RunContext.partitioner`, which is
`HashPartitioner(partitions.graph)` from `spark-analytics-config-v1`. `spark.sql.shuffle.partitions`
is set to `partitions.shuffle` at run time (it governs the Spark SQL export). `spark.default.parallelism`
is NOT set from the configuration: `LocalRun` builds its session (`SparkSessions.local`) with a fixed
4 for it before the configuration is read, and `SparkAnalyticsMain` takes whatever `spark-submit` gives. No graph job depends on it, because every keyed
shuffle names `RunContext.partitioner`; only small bounded counter reductions use the default. Input RDDs keep the partitioning
of their part files (`minPartitions = partitions.graph`). All joins are RDD shuffle joins (`cogroup`).
There is no broadcast join and no broadcast variable. The window list (configuration-sized) is the
only value captured in task closures. The run
writes the lineage it actually built to `_lineage/<table>.txt` (`RDD.toDebugString`, see "Local
sample run"), where `ShuffledRDD` and `CoGroupedRDD` mark the boundaries.

### Read inputs (`AnalyticsInputs.read`)

- No shuffle. Each export is read from `<run>/<export>/`, using every file whose name does not start
  with `_` or `.`. SequenceFile parts go through `sc.sequenceFile[Text, Text]` (the value is copied
  to a `String` at once). JSON-lines parts go through `sc.textFile`. Every record passes through
  `Contracts.read`, and a `Left` becomes an `INTEGRITY/SCHEMA_INVALID` row.
- One tiny shuffle: `distinct()` of the identity-link policy versions, followed by a `takeOrdered`
  of at most 2. Exactly one policy version is required.

### Job 1, canonical tables (`CanonicalTablesJob`)

| # | Operation | Partition key | Why |
|---|---|---|---|
| 1.1 | `groupByKey` of selected works | work ID | one record per work ID; duplicates are rejected |
| 1.2 | `distinct`, then `subtractByKey` | (work ID, source, source record ID) | endpoint check against the all-source `works`; never a map by work ID alone |
| 1.3 | `join` of link decisions with ACCEPTED decisions, then `aggregateByKey` | decision ID, then link ID | which links are backed by an ACCEPTED decision (done for both tasks) |
| 1.4 | `leftOuterJoin` and `groupByKey` of WORK links | link ID, then member key | count of links per record |
| 1.5 | `leftOuterJoin` of works with WORK links | resolver WORK member ID `StableIds.workId(source, sourceRecordId)` (`Keys.resolverWorkMemberId`, normalized record ID) | canonical work ID |
| 1.6 | `groupByKey` | canonical work ID | one representative record per canonical work |
| 1.7 | `join` of works with the work resolution | work ID | positions of every record |
| 1.8 | `leftOuterJoin` and `groupByKey` of identity links | link ID, then member ID | count of links per position |
| 1.9 | `leftOuterJoin` of positions with identity links | resolver member ID | identity mapping |
| 1.10 | `reduceByKey`, then `leftOuterJoin` | (work ID, node ID) | F1 check: two positions of one record on one researcher |
| 1.11 | `distinct`, `join`, `leftOuterJoin` | node ID | a LINKED canonical ID must not equal a singleton node ID |
| 1.12 | `cogroup` of author-papers with positions | mention ID | AUTHORED rows and their consistency |
| 1.13 | `groupByKey` | researcher ID | `CanonicalResearcher` and `ResearcherResolution` per node |
| 1.14 | `leftOuterJoin` twice | researcher ID, then work ID | every AUTHORED row points to an existing node |
| 1.15 | `groupByKey` and `leftOuterJoin` | venue, topic and institution ID | one row per ID; PUBLISHED_IN and topic-parent references |

### Job 2, coauthorship graph (`CoauthorGraphJob`)

| # | Operation | Partition key | Why |
|---|---|---|---|
| 2.1 | `cogroup` of pair candidates, positions, AUTHORED rows and work resolution | work ID | all checks and the remap of one work run in one task |
| 2.2 | `reduceByKey` | work ID | one dropped row per work without a year |
| 2.3 | `aggregateByKey` | (researcherA, researcherB, window index) | one edge per canonical pair and window, with bounded memory per key |

The invariant checks add `reduceByKey` (edge ID; edge and work) and `fullOuterJoin` (edge ID)
shuffles.

### Job 3, statistics (`CollaborationStatsJob`)

| # | Operation | Partition key | Why |
|---|---|---|---|
| 3.1 | `join` of AUTHORED rows with node statuses | researcher ID | status of the researcher |
| 3.2 | `aggregateByKey` | (researcher ID, window index) | `P_r`, `T_r`, `M_r` and the works at `M_r` |
| 3.3 | `join` of edges with statuses, twice | researcherA, then researcherB | status of the other endpoint |
| 3.4 | `reduceByKey` | (researcher ID, window index) | `C_r`, `W_r` and the uncertain-coauthor split |
| 3.5 | `leftOuterJoin` of 3.2 with 3.4 | (researcher ID, window index) | narrow: both sides already use the same partitioner |

The invariant checks add a `subtractByKey` (narrow, co-partitioned), plus `reduceByKey` and
`fullOuterJoin` on the window label for the degree sums.

### Jobs 10 and 11

- Job 10 (`SemanticSummariesJob`):
  - profiles: `leftOuterJoin` by (researcher, window label) with `ResearcherMetrics`, then `join`
    by researcher with the display names;
  - communities: `join` by anchor researcher;
  - paths: `leftOuterJoin` by researcher, then `groupByKey` and `leftOuterJoin` by path ID (bounded
    by the benchmark queries);
  - papers: `join` by work ID with the representative records, then `leftOuterJoin` by venue ID.
- Job 11 (`ParquetExport.write`, per table): the JSON-to-row read is narrow. Then:
  - `repartition(partitions.output, partition columns or the canonical JSON)` is one shuffle;
  - `sortWithinPartitions` is local;
  - the write is local;
  - the read-back count and the two record digests are one Spark job each, folding to one row.

### Jobs 12 and 13 (Phase 7, P7-WO-02)

Every keyed shuffle of job 12 names `RunContext.partitioner` (`partitions.graph`); job 13 uses
`HashPartitioner(partitions.output)` for the files and `RunContext.partitioner` for its checks.
Nothing is broadcast; only the graph policy, the identity policy and the export paths are captured
in closures.

- Job 12 reads `<run>/work-topic-links/` and `<run>/enrichment/` like the other exports (no
  shuffle; `Contracts.read`, `SCHEMA_INVALID` rows for a `Left`). Then:

| Step | Operation | Partition key | Why |
|---|---|---|---|
| 12.1 | `leftOuterJoin` links with the `work-resolution` table | work ID | drop links whose work is not a Work node; find the representative work |
| 12.2 | `leftOuterJoin` with the `topics` table | topic ID | drop links whose topic is not a Topic node |
| 12.3 | `groupByKey` | HAS_TOPIC `:ID` | de-duplicate (a link on its own work first, then the smallest canonical JSON) |
| 12.4 | `groupByKey` enrichments | `<source>/<sourceAuthorId>` | one record per enrichment key |
| 12.5 | `join` canonical-ID candidates with the researchers | researcher ID | rule 1 |
| 12.6 | `join` the author IDs carried by positions of the `works` table with the enrichment keys | author key | graph positions carrying an enrichment author ID |
| 12.7 | `cogroup` with job 1's `mentions` and the `authored` rows | mention ID | job 1's state and AUTHORED row of each such position |
| 12.8 | `join` decisions with links, `aggregateByKey` (`AcceptedLinks.perLink`), then `leftOuterJoin` | decision ID, link ID | the ACCEPTED decisions behind the position's link |
| 12.9 | `leftOuterJoin` with the researcher resolutions | researcher ID | the target must be an exported LINKED node; `graphMapping` |
| 12.10 | `union`, `groupByKey` candidates; `leftOuterJoin` with the enrichments | author key | `chooseJoin`: unmatched, ambiguous or joined, with the join basis |
| 12.11 | `leftOuterJoin` institution references with the Institution IDs, then with the `externalIds` mapping (`distinct`, `groupByKey`) | institution reference | endpoint, direct or by external ID |
| 12.12 | `reduceByKey` | (researcher, institution, pointer) | one edge per asserting record and institution |
| 12.13 | invariants: `reduceByKey` by `:ID`; `leftOuterJoin` by work, researcher and institution; `cogroup` by mention and `leftOuterJoin` by link (MENTION_MAPPING cross-check) | edge ID, work ID, endpoint ID, mention ID, link ID | uniqueness, representative work, endpoints, join basis |

  Hot keys: a prolific researcher in 12.9 and a large institution in 12.11 (bounded by its
  references); an enrichment author in 12.10 groups the graph positions carrying its ID (at most
  its publication count). Persisted (`MEMORY_AND_DISK`): the links, the de-duplication groups and
  their outcomes, the enrichments, the position outcomes, the author outcomes, the joined authors,
  the references, the resolved references, the built edges and the MENTION_MAPPING edges.
- Job 13, per table:
  - `repartitionAndSortWithinPartitions(HashPartitioner(partitions.output))` keyed by the CSV `:ID`
    (or the JSON line) is one shuffle; within a partition rows are sorted by that key. Keying by
    `:ID` puts every row of one `:ID` in one part file, so the per-file check also proves `:ID`
    unique across the part files of a layout;
  - `mapPartitions` prepends the layout header (local), `saveAsTextFile` writes `part-NNNNN`
    (Hadoop output committer, no overwrite), then the parts are renamed to `.csv` or `.jsonl`;
  - the file check is one task per part file (`parallelize` of the file list): read the bytes,
    `NeptuneCsv.validateFile(layout, bytes, graph policy)`, one result row per file (bounded by
    `partitions.output`, counted and summed through `Ledger`);
  - the key check parses every part file again (one task per file) and compares the keys with the
    source records' keys: `reduceByKey` and `fullOuterJoin` by key on
    `HashPartitioner(partitions.output)` (one shuffle each side);
  - the COAUTHORED_WITH support check: `distinct` of the edge-support (edge ID, work) pairs and a
    `subtractByKey` against the CSV rows' (`:ID`, representative work) pairs;
  - the record digests fold to one row each.
  Memory (review round 4 finding 7): one task holds ONE whole part file at a time, never more, in
  each of these per-file reads:
  - `validateFile` (`LoaderExport.checkFiles`): the file's bytes (`readAllBytes`) and what the
    check parses from them;
  - `csvRecords` (`LoaderExport.csvRecords`): the bytes, the decoded text and the whole file parsed
    into a `Vector` of records before the first one is emitted. It runs once for the key check,
    once for the record-digest read-back (`ParquetExport.readJson` of a CSV table) and, for
    COAUTHORED_WITH only, once more for the support check. With `validateFile` that is 3 full reads
    per CSV part file (4 for COAUTHORED_WITH);
  - the content hash is a streamed sha256 on the driver (`ParquetExport.sha256`, 64 KiB buffer),
    one more sequential read per file in constant memory.
  So the largest part file, about the table size over `partitions.output`, must fit in one
  executor task about three times over (bytes, text, parsed records); raise `partitions.output`
  for large tables.

### Skew and memory

- Hot keys: a work ID with a large team (stage 2.1 holds at most `maxTeamSize * (maxTeamSize - 1) / 2`
  candidates for one work). Also a prolific researcher (1.13, 3.1, 3.2) and a frequent pair (2.3).
  Per-key aggregates are bounded: `EdgeAggregate` and `AuthorshipAggregate` keep at most
  `maxRepresentativeWorkIds` work IDs. Stage 1.13 groups all positions of one researcher
  (`groupByKey`); that is bounded by the researcher's publication count.
- Persistence: `MEMORY_AND_DISK` for every RDD that is read more than once (works, work resolution,
  mapped positions, the AUTHORED outcome, nodes, AUTHORED rows, the dropped rows, the per-work
  outcome of job 2, remapped pairs, built edges, statistics). The fixed-point loops unpersist each
  previous round's state and `Ledger` unpersists what it persisted for a bounded take; the other
  persisted RDDs are kept until the session ends (one run is one Spark application).
- Checkpointing: none in jobs 1 to 3, which are not iterative. The lineage depth grows with every
  job (the captured `coauthor-edges` lineage has about 200 shuffled-RDD lines). Every round of the
  iterative jobs 4 to 8 is checkpointed to `checkpointDir` (see "Jobs 4 to 9"), so their lineage
  starts at the last checkpoint.
- Driver memory: the driver holds the configuration, the two run manifests, directory listings,
  counts, and at most `driverRowLimit` rows per bounded action. Nothing collects a node, edge,
  authorship or pair table.

## Driver actions (no-collect discipline)

Only `Ledger` runs actions that return data to the driver. `count` returns one number.
`takeOrdered(n)` requires `n <= driverRowLimit`. `countByKey` (a `reduceByKey` on a small key
space) and `takeAll` first COUNT the rows, refuse when the count exceeds `driverRowLimit`, and only
then `take(driverRowLimit)`. So at most `driverRowLimit` rows ever reach the driver, which equals the
recorded `maxRows` (repair R2; before it, `take(n + 1)` could bring one row more than recorded).
Distribution counters use fixed buckets (`Buckets`: 0, 1, 2, 3-5, 6-10, 11-50, >50), so their key
space is `windows x 7` whatever the graph. Each
action is recorded as a core `DriverAction` (job, kind, maxRows, purpose) in the run manifest
(`driverActions`). On the real sample run of P6-WO-02 (four decade windows), jobs 1 to 3 had 60:

- read-inputs: TAKE 2 (identity policy versions); TAKE (dropped by reason).
- canonical-tables: 30 COUNTs (inputs, tables, the counters listed below, 6 invariants) and 4 TAKEs
  (work-link status counts, nodes by status, positions by status, dropped by reason).
- coauthor-graph: 12 COUNTs (inputs, remapped pairs, works without year, edges, 7 invariants) and 3
  TAKEs (dropped by reason, edges per window, support rows per window).
- collaboration-stats: 6 COUNTs (inputs, rows, AUTHORED rows without year, 3 invariants) and 3 TAKEs
  (dropped by reason, rows per window, rows with an uncertain coauthor per window).
- A failing invariant adds one `takeOrdered(min(20, driverRowLimit))` for its sample keys.

Jobs 4 to 9 add 65 more on the real run (125 in total). Every round of an iterative job has one
COUNT to materialize its checkpoint and one bounded `countByKey` of changed keys per window. The
rest are per-window or per-query summaries (`takeAll`, at most `driverRowLimit` rows) and invariant
counts. By job: components 5 COUNT and 4 TAKE; paths 12 COUNT and 6 TAKE; communities 5 COUNT and 4
TAKE; bridges 9 COUNT and 6 TAKE (with betweenness); k-core 4 COUNT and 3 TAKE; metrics 1 COUNT and 1
TAKE; temporal 1 COUNT and 4 TAKE.

P6-WO-04 adds, per run: 10 COUNTs and one `countByKey` of the records read (`read-inputs`), the job 10
counts, and per exported table one COUNT of the rows read back and two `reduceOne` digests (a fold
to ONE row, recorded as TAKE 1). The P6-WO-04 real run (three windows, three benchmark pairs)
records 229 bounded driver actions (126 COUNT, 103 TAKE), all in its run manifest.

Other driver work outside `Ledger`: `HadoopRunInput.check` and `ResolutionRunInput.check` read the
two manifests; `Inputs.partFiles` and the export list directories and hash files (file metadata,
not data); the stage-metrics listener keeps one metadata row per stage. Test code,
`MinimizedFixtureTool` (at most 2,000 rows) and `TableDump` (test tooling, a bounded `take`)
collect small fixture or inspection results only.

## Identity rules (Phase 6 work order; not negotiable)

- **Resolver member key.** The reference resolver run identifies a mention by its source record,
  not by the Phase 4 work ID. Its member ID is `StableIds.resolverMemberMentionId(source,
  sourceRecordId, position)` (core; one-based position; it equals entity-resolution
  `MentionIds.mentionId`, which is `mentionId(StableIds.workId(source, recordId), ordinal)`, so the
  record ID is normalized, for example an `https://openalex.org/` prefix or surrounding whitespace).
  The Phase 4 mention ID is `StableIds.mentionId(workId, ordinal)`. Spark joins on the resolver member
  ID, computed per position of a selected record (`Keys.resolverMentionId`). A WORK link's member is
  `StableIds.workId(source, sourceRecordId)` (`Keys.resolverWorkMemberId`). It
  also checks that the link's `sourceQualifiedIds` contains `<source>:<raw sourceRecordId>#<position>`
  (`Keys.sourceQualifiedRef`); if not, the link is not used (`LINK_SOURCE_REF_MISMATCH`, below). On
  `run-0109b636da94fba846cb97d3dc893c64` all 464 identity links match this formula. Only the 184
  links on selected records are used, so the other 280 (records that lost the Phase 4 source
  selection) never become nodes.
- **ACCEPTED links only.** A position maps to a canonical researcher only through a `LINKED`
  identity link whose `decisionIds` include an ACCEPTED decision of the run. Otherwise the link is
  not used (`LINKED_WITHOUT_ACCEPTED_DECISION`, below). Entities come from links, never from the
  connected components of decisions (docs/entity-resolution.md, "Canonical-link contract for
  Phase 6").
- **A link the run cannot use is not a reason to drop the position** (repair R3). For
  `MULTIPLE_IDENTITY_LINKS`, `LINK_SOURCE_REF_MISMATCH`, `LINK_POLICY_MISMATCH` and
  `LINKED_WITHOUT_ACCEPTED_DECISION`, the position keeps its provisional singleton node
  `identityId(mentionId)`, labelled UNLINKED (its `ResearcherResolution` lists the unused link ID, no
  decision). It keeps its AUTHORED row and pairs, and an INTEGRITY drop row (record kind
  `identity-link`) names the issue. Since repair R8 the same holds for the two rejected MAPPINGS
  below (F1 and `NODE_ID_COLLISION`). The exact rules that remove a position are listed under
  "Rules that remove a position".
- **Singletons.** Every other position is the node `StableIds.identityId(mentionId)`, the Hadoop
  provisional ID, with status `UNLINKED` (SINGLETON link or no link), `UNRESOLVED` or `CONFLICT`
  (`ResearcherResolutionStatus.fromLinkStatus`). Such a node is never merged. The external
  `canonicalId` of an UNRESOLVED or CONFLICTED link is never a node ID.
- **F1 (repairs R8 and R11).** Two positions of one record that would map to one researcher: the
  MAPPING is rejected (human decision F1), never consolidated, and the positions are not removed.
  Each keeps its provisional singleton node `identityId(mentionId)`, labelled UNLINKED, with its
  AUTHORED row and its pairs with OTHER positions, and each is an
  `INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER` row (record kind `identity-link`) whose detail
  names the rejected canonical ID. The mutual pairs WITHIN one group (C(k, 2) for k positions, when
  the record's pairs are expanded) would be one researcher, so they are resolution self-pairs:
  dropped and counted as `POLICY/RESOLUTION_SELF_PAIR` (human decision on review round 3 finding 2,
  "Drop and count it"). The R8 counter `f1RejectedMappingPairs` is retired: the dropped pairs are
  `resolutionSelfPairsDropped`.
- **Node-ID collision (repair R8).** A LINKED canonical ID equal to the node ID of a singleton
  (after F1) would merge a linked researcher into an unrelated singleton. The mapping is rejected
  the same way: each LINKED position on that ID keeps its own singleton, AUTHORED row and pairs,
  plus an `INTEGRITY/NODE_ID_COLLISION` row; the singleton keeps its node. A collision can create
  a would-be self-pair: a rejected position and the colliding singleton on ONE record would be one
  node under the rejected mapping, so that pair is dropped and counted as
  `POLICY/RESOLUTION_SELF_PAIR` too (decided in R11; `RepairR8Spec` covers it). Two rejected
  positions of one record on one ID cannot occur here, because F1 catches them first. The check
  runs once, after F1; anything it leaves inconsistent (a node with mixed statuses) is caught by
  `RESEARCHER_INVALID`.
- **`RESOLUTION_SELF_PAIR`** (job 2, `POLICY`, counter `resolutionSelfPairsDropped`): a pair whose
  two positions WOULD be one node under the resolver's mapping: the rejected canonical ID of an F1
  or collision position, otherwise the node used (repair R11). It counts only pairs actually
  emitted for the record (not pairs of a work above `maxTeamSize`). Both positions keep their
  singleton nodes and their other pairs; only the self-pair is dropped. The disclosures report it
  with the F1 and collision row counts.
- **One record per work.** `selected-works` gives one record per work ID. A `LINKED` WORK link
  backed by an ACCEPTED work decision sets the record's canonical work ID. When several selected
  records share one canonical work, only the representative (most authors, then the smallest work
  ID) produces AUTHORED rows and pairs. The others are `POLICY/MERGED_WORK_NON_REPRESENTATIVE_RECORD`.
  The all-source `works` stream is used only for the endpoint check keyed by (work ID, source,
  source record ID), for the counter `workIdsInSeveralSourceRecords`, and for the WORK CONFLICT
  facts of the known limitations.

### Rules that remove a position

A position is removed (no node, no AUTHORED row, its pairs rejected) by exactly these rules, each
with a drop row; the record's team size still counts it:

| Rule | Category / reason | Why it is removed |
|---|---|---|
| Non-representative record of a merged work | `POLICY/MERGED_WORK_NON_REPRESENTATIVE_RECORD` (per record, per position, per pair) | an accepted WORK link made it the same work as the representative record, which carries the work's positions; counting both would count the paper twice |
| Duplicate selected work ID | `INTEGRITY/DUPLICATE_SELECTED_WORK_ID` | every record sharing the ID is rejected, so its positions do not exist |
| Missing or inconsistent authorship | `INTEGRITY/POSITION_WITHOUT_AUTHORSHIP`, `DUPLICATE_AUTHORSHIP`, `AUTHORSHIP_INCONSISTENT_WITH_WORK` | the `author-papers` row that would be the AUTHORED row is absent, repeated or contradicts the work |
| Invalid researcher node | `INTEGRITY/RESEARCHER_INVALID`, then `AUTHORED_DANGLING_RESEARCHER` per AUTHORED row | the node's group fails validation (mixed statuses, or an invalid `CanonicalResearcher` or `ResearcherResolution`); every position on that node loses its AUTHORED row |
| AUTHORED row on a missing work | `INTEGRITY/AUTHORED_DANGLING_WORK` | the referenced work row does not exist |

Pairs touching a removed position are `INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED` (or the merged-work
`POLICY` row). Unusable links (`MULTIPLE_IDENTITY_LINKS`, `LINK_SOURCE_REF_MISMATCH`,
`LINK_POLICY_MISMATCH`, `LINKED_WITHOUT_ACCEPTED_DECISION`) and rejected mappings
(`SAME_RECORD_POSITIONS_ONE_RESEARCHER`, `NODE_ID_COLLISION`) never remove a position.
- No threshold, policy or decision is changed. No LLM path is used.

## Jobs, inputs and outputs

Inputs (schema versions are checked by `Contracts.read`). From the Hadoop run directory:
`selected-works` and `works` (`work-v1`), `author-papers` (`authorship-v1`), `pair-candidates`
(`coauthor-pair-candidate-v2`, one-based positions), `venues` (`venue-v1`), `topics` (`topic-v1`),
`institutions` (`institution-v1`); `_SUCCESS` is required, and `_run-manifest.json` must have `runId`
equal to the directory name. From the resolver run directory: `links/task=*/canonical-links.jsonl`
(`canonical-link-v1` or `canonical-link-v2`; both are readable after the additive Phase 11 bump, a
v1 record reads with `uncertainty` empty, meaning not assessed; since P11-REPAIR-12 job 1 reads the
`CLUSTER_CONTAINS_REJECTED_PAIR` entries of the LINKED identity links it merges through, see
"Flagged merges" below), `decisions/task=*/outcome=*/decisions.jsonl` (`resolution-decision-v1`) and
`manifest.json`. Configuration: `config-v1` `graph` (policy version and windows) and
`spark-analytics-config-v1` (partitions, `maxRepresentativeWorkIds`, `maxTeamSize`,
`driverRowLimit`).

| Job | Output | Record |
|---|---|---|
| 1 | `researchers` | core `CanonicalResearcher` (`researcher-v1`) |
| 1 | `researcher-resolution` | core `ResearcherResolution` (`researcher-resolution-v2`; v1 stays readable), one per node, with `rejectedPairDecisionIds` (flagged merges, below) |
| 1 | `works` | core `WorkRecord` (`work-v1`), one per selected work ID |
| 1 | `work-resolution` | core `WorkResolutionRecord` (`work-resolution-v1`): canonical work ID, WORK link, representative flag |
| 1 | `authored` | core `AuthorshipRecord` (`authorship-v1`) with the node ID as `researcherId` |
| 1 | `venues`, `topics`, `institutions` | core `Venue`, `Topic`, `Institution`, one per ID (smallest JSON kept) |
| 1 | `published-in` | core `GraphEdge` (`graph-edge-v1`) `PUBLISHED_IN` work to venue, for references that resolve |
| 2 | `coauthor-edges` | core `CoauthorEdge` (`coauthor-edge-v1`) per canonical pair and window |
| 2 | `edge-support` | core `EdgeSupportRecord` (`edge-support-v1`): the full support set, one row per (edge, work) |
| 3 | `collaboration-stats` | core `CollaborationStatsRecord` (`collaboration-stats-v1`): P, C, T, A, M, W per researcher and window |
| 3 | `researcher-uncertainty` | core `ResearcherUncertainty` (`researcher-uncertainty-v2`; v1 stays readable), with the three flagged-merge fields |
| all | `drop-records` | core `DropRecord` (`drop-record-v1`): stage, category (`INTEGRITY` or `POLICY`), reason code, key, detail, source reference |

Edge fields: `jointPublicationCount` is the number of distinct supporting works in the window.
`firstCollaborationYear` and `lastCollaborationYear` are the minimum and maximum of their years.
`representativeWorkIds` holds the `maxRepresentativeWorkIds` smallest work IDs, sorted. The edge ID
is `StableIds.coauthorEdgeId`. Every edge is built with `CoauthorEdge.build` and then validated;
the throwing constructor is never called on unchecked IDs. `provenance.sourceRecordId` is the stable
pointer `edge-support/<edgeId>` to the full support set. `provenance.counters` holds
`jointPublicationCount`, `representativeWorkIdsListed` and `supportSetSize`.

Windows come from `config-v1` `graph.windows`. They are inclusive at both ends and may overlap: a
pair counts in every window that contains its year. A work without a year is counted
(`worksWithoutYear`, `worksWithoutYearExcluded`, `authoredWithoutYear`) and left out of every
window. **Limitation:** those works are in no windowed edge or metric, so a researcher whose works
lack years is undercounted in every window.

### Metric definitions (README "What must be measured"; `collaboration-metrics/1`)

Per researcher `r` and window `w`, a row exists only when `P_r >= 1`. **Coauthor convention**
(`ResearcherMetrics.TeamSizeConvention = "coauthors"`, used everywhere): a work with `n` authors
contributes `n - 1`.

- `P_r`: distinct works with an AUTHORED row of `r` and a year in `w`. It comes from authorships,
  not pairs, so single-author works count.
- `C_r`: number of coauthor edges of `r` in `w`, which is the number of distinct coauthor nodes.
- `T_r`: sum of `n - 1` over those works.
- `A_r = T_r / P_r`.
- `M_r`: the maximum of `n - 1`. `maximumTeamWorkIds` are the smallest `maxRepresentativeWorkIds`
  works reaching it, sorted. `maximumTeamWorkCount` says how many reach it.
- `W_r`: sum of `jointPublicationCount` over `r`'s edges in `w`.
- No composite score.

A work above `maxTeamSize` counts in `P_r`, `T_r`, `A_r` and `M_r` but has no pairs
(`POLICY/TEAM_ABOVE_MAX_TEAM_SIZE`), so it adds nothing to `C_r` or `W_r`. `ResearcherMetrics` also
needs `componentId` and `componentSize` (job 4). `CollaborationStatsJob.toMetrics` assembles it from
a `CollaborationStatsRecord` and the `ComponentMembership` of the same researcher and window. A row
without a membership is rejected (`METRICS_WITHOUT_COMPONENT`); it never gets a placeholder.

`ResearcherUncertainty` (`researcher-uncertainty/1`, record `researcher-uncertainty-v2`) has the
same key set. It counts the coauthors and edge weight whose other endpoint is `UNLINKED`,
`UNRESOLVED` or `CONFLICT`, and (v2) whose other endpoint is a `LINKED` flagged merge
(`flaggedLinkedCoauthorCount`, `flaggedLinkedEdgeWeight`), and the share of `C_r` and `W_r` resting
on all of them: `uncertainCoauthorShare = uncertainCoauthorCount / C_r` and
`uncertainWeightShare = uncertainEdgeWeight / W_r` (unlinked + unresolved + conflict + flagged).
A share is `None` when its denominator is 0. One consolidated edge per coauthor means the edge count
equals the coauthor count. See "Flagged merges" for when the three v2 fields are present.

### Flagged merges (P11-REPAIR-12, contract P11-REPAIR-10 sections C to E)

A `canonical-link-v2` LINKED identity link can carry `CLUSTER_CONTAINS_REJECTED_PAIR`: the resolver
cluster it belongs to contains a pair it decided REJECTED. Spark keeps the merge (the status stays
`LINKED`, the node is not split, job 12 keeps its edges, `collaboration-stats-v1` keeps `LINKED`),
but no longer presents it as certain.

- Job 1. Each position keeps the flag of the LINKED link it is merged through
  (`MentionState.linkUncertaintyAssessed`, `linkRejectedPairDecisionIds`); a demoted position
  (every `MentionState.unlinked` case: link issues, F1, `NODE_ID_COLLISION`) carries none.
  `ResearcherResolution.rejectedPairDecisionIds` is `None` for every non-LINKED node; for a LINKED
  node it is `MentionState.mergeUncertaintyOf` over its positions, the rule of
  `ResearcherResolution.rejectedPairDecisionIdsOf` over the node's links: `Some(union of the REJECTED
  decision IDs, ascending)` if any link is flagged, `Some(empty)` if every link is
  `canonical-link-v2`, else `None` (not assessed). Consumers use `isUncertain` (non-LINKED, or a
  flagged merge), `isFlaggedMerge` and `mergeUncertaintyAssessed`.
- Job 3. `researcherFlaggedMerge`, `flaggedLinkedCoauthorCount` and `flaggedLinkedEdgeWeight` are
  present together exactly when the researcher's own node (if LINKED) and every LINKED coauthor in
  the window were assessed; otherwise all three are absent and the shares are the v1 formula. A
  non-LINKED researcher with only non-LINKED coauthors is therefore assessed (`false`, 0, 0) even on
  a `canonical-link-v1` run.
- Counters (job `canonical-tables`): `nodes/LINKED/CLUSTER_CONTAINS_REJECTED_PAIR` and
  `positions/LINKED/CLUSTER_CONTAINS_REJECTED_PAIR` (a position counts by its node's record), and
  `nodes/LINKED/mergeUncertaintyNotAssessed` and `positions/LINKED/mergeUncertaintyNotAssessed`;
  all are subsets of `nodes/LINKED` and `positions/LINKED` and are always recorded (0 included).
  Job `collaboration-stats`: `uncertainCoauthorRows/<window>` now includes flagged-merge coauthors,
  `flaggedCoauthorRows/<window>` and `mergeUncertaintyNotAssessedRows/<window>`. Invariant (job 1):
  a non-LINKED node carries no merge assessment.
- Disclosure 3 counts the flagged LINKED positions as uncertain ("N of M graph positions are
  uncertain: X are not LINKED (...) and Y are LINKED positions of flagged merges") and names the
  LINKED positions on `canonical-link-v1` links as not assessed. The known limitation on the 0.0
  confidences says "use ResearcherResolution.isUncertain / rejectedPairDecisionIds".
- `researcher-profile/1` renders a flagged merge as `(LINKED, flagged merge
  CLUSTER_CONTAINS_REJECTED_PAIR)`, with the fact `mergeUncertainty`. This is an optional clause
  like the component and coreness clauses; every other profile text is unchanged, so the template
  version stays 1.
- On `canonical-link-v1` input (the `real-minimized` fixture) every LINKED node is not assessed,
  nothing is flagged, and every v1-era number is unchanged (`RepairP11R12Spec`; local sample run
  P11-REPAIR-12: 15 of 15 LINKED positions not assessed, 0 flagged).

### Counters and invariants

Counters are per job (`Ledger.jobCounters`, the core `JobCounters`): inputs read, rows per table,
nodes and positions by resolution status, WORK link statuses, works without year, works merged
away, positions without a resolver key, duplicate venue, topic and institution IDs, remapped pairs,
edges and support rows per window, statistics rows per window, rows with an uncertain coauthor per
window, works, AUTHORED rows and pairs whose year lies outside every configured window
(`worksOutsideEveryWindow`, `authoredOutsideEveryWindow`, `pairsOutsideEveryWindow`; repair R3),
and dropped rows by `category/reason`. Invariants (`Ledger.invariant`; a failure keeps up
to 20 sample keys as a core `InvariantFailure`):

- job 1: each selected work is present in all-source works; each AUTHORED row points to an existing
  researcher and to an existing work; one AUTHORED row per (researcher, work); each non-LINKED node
  is the provisional singleton of one position; each non-LINKED node carries no merge assessment
  (`rejectedPairDecisionIds` absent; P11-REPAIR-12); each topic parent exists;
- job 2: pair expansion is complete for every representative work with 2 to `maxTeamSize` authors;
  no self-loop; canonical pair order; positive weight; one edge per (pair, window);
  `jointPublicationCount` equals the support-set size; support rows are distinct per (edge, work);
- job 3: every edge endpoint has a publication in the window; `C <= T`, `M <= T`, `A <= M`,
  `W >= C`, `P >= 1`; degree sums `sum C_r = 2|E|` and `sum W_r = 2 sum(weight)` per window
  (undirected edges are stored once, and the symmetric adjacency counts each edge at both ends).

Dropped-row reasons. `INTEGRITY` reasons:

- input and identity links: `SCHEMA_INVALID`, `LINK_TASK_MISMATCH`, `MULTIPLE_IDENTITY_LINKS`,
  `MULTIPLE_WORK_LINKS`, `LINK_SOURCE_REF_MISMATCH`, `LINK_POLICY_MISMATCH`,
  `LINKED_WITHOUT_ACCEPTED_DECISION`, `SAME_RECORD_POSITIONS_ONE_RESEARCHER`, `NODE_ID_COLLISION`;
- works and authorships: `DUPLICATE_SELECTED_WORK_ID`, `AUTHORSHIP_NOT_IN_SELECTED_WORKS`,
  `POSITION_WITHOUT_AUTHORSHIP`, `DUPLICATE_AUTHORSHIP`, `AUTHORSHIP_INCONSISTENT_WITH_WORK`,
  `AUTHORED_DANGLING_RESEARCHER`, `AUTHORED_DANGLING_WORK`, `RESEARCHER_INVALID`,
  `DANGLING_VENUE_REFERENCE`;
- pairs and edges: `PAIR_WORK_NOT_SELECTED`, `PAIR_ENDPOINT_NOT_ON_WORK`, `PAIR_ENDPOINT_MISMATCH`,
  `PAIR_INCONSISTENT_WITH_WORK`, `PAIR_ENDPOINT_NOT_AUTHORED`, `EDGE_BUILD_FAILED`, `EDGE_INVALID`;
- statistics and metrics: `UNCERTAINTY_INVALID`, `METRICS_WITHOUT_COMPONENT`, `METRICS_INVALID`.

`POLICY` reasons: `MERGED_WORK_NON_REPRESENTATIVE_RECORD`, `RESOLUTION_SELF_PAIR`,
`DUPLICATE_PAIR_CANDIDATE`, `SAME_PAIR_TWICE_ON_WORK`, `TEAM_ABOVE_MAX_TEAM_SIZE`,
`WORK_WITHOUT_YEAR_EXCLUDED_FROM_WINDOWS`.

## Jobs 4 to 9 (graph analytics, `GraphAnalytics.run`)

All six jobs work on `WindowGraph`, every window at once:

- nodes: every researcher with `P_r >= 1` in the window, so isolated researchers are nodes too;
- `adjacency`: each job 2 edge in both directions, `((window, u), (v, weight))`.

All state is keyed by `(window, researcher)` and hash-partitioned with the one `RunContext`
partitioner. So `state.join(adjacency)` is narrow (co-partitioned), and each round has exactly one
message shuffle. `sc.setCheckpointDir(sparkAnalytics.checkpointDir)` is set before job 4.

Fixed-point loop (`Iterate.fixedPoint`, used by jobs 4, 6 and 8). Each round computes the next
state, persists and **checkpoints** it (a reliable checkpoint, so the lineage never grows across
rounds), and counts the changed keys per window.

- A window converges at its first round with no change; that round is its `iterationsRun`.
- At the cap, a window still changing has `converged = false`, `iterationsRun = cap` and its
  `changedInLastRound` count.
- Every window's `AlgorithmParameters` (name, cap, iterations run, convergence, plus seed and sample
  size when sampling) go into the core records and into the run manifest `algorithms` as core
  `AlgorithmRun` values.

| Job | Algorithm (`name`) | Shuffles per round / step | Checkpoint | Cap |
|---|---|---|---|---|
| 4 components | min-label propagation (`min-label-propagation/1`): each node takes the smallest label among itself and its neighbours | `union` + `reduceByKey` by `(window, node)` | every round | `iterations.components` |
| 5 paths | bounded BFS (`bounded-bfs/1`) per (benchmark pair, window); parent = smallest predecessor ID | `frontier.join(adjacency)` (frontier re-keyed by `(window, node)`), `reduceByKey` by `(query, node)`, `subtractByKey` visited | every level (new level and visited set) | `paths.depthBound` |
| 5 distances | multi-source BFS with path counts (`sampled-bfs-distance/1`) from `sampling.distanceSampleSize` seeded sources per component of size 2 or more | `join(adjacency)`, `reduceByKey` by `(window, source, node)`, `subtractByKey` | every level | `iterations.bfs` |
| 6 communities | weighted synchronous label propagation, monotone rule (`monotone-label-propagation/1`) | `reduceByKey` by `((window, node), label)`, then by `(window, node)` | every round | `iterations.labelPropagation` |
| 7 bridges | exact counts given the communities; optional sampled Brandes (`sampled-brandes/1`) | `join` by `(window, neighbour)`, `reduceByKey` by `(window, node, community)`, `groupByKey` by `(window, node)`; betweenness: multi-source BFS as above, then one backward step per BFS level | betweenness: every level, and the dependencies every level | `bridge.maxIterations` (BFS depth) |
| 8 k-core | neighbour h-index iteration (`k-core-hindex/1`) | `join` + `groupByKey` of neighbour estimates by `(window, node)` | every round | `iterations.kCore` |
| 9 temporal | consecutive-window comparison (`temporal-changes/1`) | `leftOuterJoin`s by `(window, researcher)`; self-join of community memberships by researcher; `reduceByKey` by community pair; `fullOuterJoin` by `(window pair, researcher)` | none (not iterative) | none |

Rules for convergence and publication:

- Components and coreness require convergence (core contracts). A window that does not converge
  publishes **no** component or coreness rows. It is recorded as an invariant failure (`components
  converged within iterations.components`, `k-core converged within iterations.kCore`), and its
  `ResearcherMetrics` are rejected as `METRICS_WITHOUT_COMPONENT`.
- A non-converged community assignment is published, with `converged = false` in every
  `CommunityRecord.algorithm`.

### Definitions and limitations

- **Components** (`ComponentMembership`, `ComponentRecord`). The anchor is the smallest member ID,
  and `componentId = StableIds.componentId(window, policy, anchor)`. `edgeCount` counts the edges
  inside the component. Per window, `ComponentSummary` gives the researchers, the components, the
  singletons, and the size and fraction of the largest component (the fraction is undefined when
  the window has no researcher or did not converge).
- **Paths** (`PathEvidence`). Statuses:
  - `FOUND`, with `distance` and every hop's edge ID, weight, representative works and years (the
    full support set is behind the edge ID, in `edge-support`);
  - `NO_PATH` when the frontier empties (proved);
  - `BEYOND_DEPTH_BOUND` when the bound is reached with a non-empty frontier;
  - `ENDPOINT_NOT_IN_GRAPH` when an endpoint is not a node of the window.

  Tie-break among equal-length paths: each node's parent is its smallest predecessor ID at the
  previous level. There is no all-pairs computation; only configured pairs are searched.
- **Distance estimates** (core `DistanceEstimateRecord`, per component of 2 or more members). The
  sources are the members with the smallest seeded rank `hash32("sample/v1", seed, window,
  researcher)`, at most `distanceSampleSize`; `exact = true` when every member is a source.
  - `averagePathLength` is the mean distance over (source, reached member) pairs.
  - `effectiveDiameter` is the smallest `d` covering at least 90% of those pairs, with no
    interpolation.
  - `maxObservedDistance` is a lower bound of the diameter.
  - When a component is larger than the sample, these are sample estimates, with no confidence
    interval.
- **Communities** (`CommunityMembership`, `CommunityRecord`, `CrossCommunityEdge`). The label vote
  of a node is the sum of `jointPublicationCount` per neighbour label; ties go to the smallest
  label.
  - **Monotone rule:** a node moves to the winning label only if it is smaller than its current
    label. Labels can only decrease, so the run always converges.
  - Why not plain synchronous label propagation: it oscillates on bipartite structure, and every
    isolated coauthor pair is one. Both nodes swap labels every round. `LabelRule.Plain` is kept so
    a test can show this.
  - Limitations: the result depends on the ID order (a label spreads only to larger IDs). On sparse
    coauthorship data it often equals the components (on the real sample it does in every
    window).
  - The anchor is the smallest member, and
    `communityId = StableIds.communityId(window, policy, algorithm name, anchor)`. IDs of two
    windows are never equal, so they are not comparable unless matched (job 9).
- **Bridge measures** (`BridgeRecord`, `measureVersion = bridge-measures/1`):
  - `degree` = `C_r`;
  - `crossCommunityDegree`: coauthors in other communities (exact);
  - `otherCommunitiesTouched`: distinct other communities among the coauthors (exact);
  - `participationCoefficient = 1 - sum_s (k_s / k)^2`, **unweighted**. `k_s` is the number of
    coauthors in community `s`, the own community included. It is `None` when `degree = 0`
    (undefined, not 0). Weights are not used, so one prolific collaborator does not dominate.
  - `ResearcherMetrics.bridgeScore` stores the participation coefficient, and `bridgeAlgorithm` is
    `participation-coefficient/1`; both are absent when PC is undefined.
  - Optional `sampledBetweenness`, run when `config-v1` `bridge.algorithm = approxBetweenness`:
    Brandes dependencies from `bridge.sampleSize` seeded sources per window
    (`bridge.randomSeed`), BFS depth capped by `bridge.maxIterations`, scaled by `n / k / 2`.
    - It is unbiased for total (unnormalised) betweenness when the BFS is not truncated. Its
      relative sampling error is of order `1 / sqrt(k)` and is not reported per researcher.
    - It equals exact (total, unnormalised) betweenness only when every node of the window is a
      source and no BFS was truncated (`converged = true`); otherwise it is an estimate. It is
      recorded with seed and sample size in
      `betweennessAlgorithm`.
  - Limitation: every measure depends on the job 6 communities and on resolution. A researcher
    split into several unmerged nodes has their bridge role split too.
- **Coreness** (`CorenessRecord`). The largest `k` such that the researcher is in the `k`-core of
  the window graph (distinct coauthors, weights ignored).
  - Computed by the distributed h-index iteration (Montresor, De Pellegrini and Miorandi, 2013):
    start from the degree; each round, `min(own, h-index of the neighbours' estimates)`. Its fixed
    point equals sequential peeling. Tests check it against hand peeling, and the real-run check
    against a Python peel.
- **Temporal** (job 9). It compares **consecutive** windows in configuration order; every job 3 to
  8 output is already per window.
  - `TemporalChange` per researcher: the features in both windows and the deltas (`to - from`) of
    `C_r`, `W_r`, `A_r`, `M_r`, component size, PC and coreness.
  - `CommunityMatch`: for each community of the later window, its best predecessor by member
    overlap. Jaccard over researchers; ties go to the larger shared count, then the smallest
    community ID. A community with no shared member has none.
  - `communityContinued`: the researcher's later community has the researcher's earlier community
    as its predecessor.
  - `WindowSummary` per window: researchers, edges, components, singletons, largest fraction,
    communities, label-propagation convergence and iterations, mean `C_r`, `A_r`, `M_r` and PC,
    researchers with a cross-community coauthor, and the largest coreness.
  - Limitations: overlapping configured windows share works, so their changes are not
    independent. Researchers present in only one window have no deltas.

New outputs written by `LocalRun`: `component-membership`, `components`, `path-evidence`,
`distance-estimates`, `community-membership`, `communities`, `cross-community-edges`, `bridges`,
`coreness`, `researcher-metrics`, `temporal-changes`, `community-matches`, `component-summaries` and
`window-summaries` (core `*Record` contracts since P6-WO-04). Job 4 to 9 invariants:

- component records valid, member count equals `componentSize`;
- convergence of components and k-core;
- coreness within `[0, degree]`;
- path evidence valid;
- community records and cross-community edges valid;
- bridge records valid.

## Tests

`sbt sparkAnalytics/test` runs Spark in `local[4]` with `spark.sql.shuffle.partitions` set to 4. The
build already forks tests with the Java 17 `--add-opens` options.

- `AnalyticsFixturesSpec` covers jobs 4 to 9. Person IDs sort in label order, so the tie-breaks are
  hand-checkable, and every round is traced in the comments. Each case has an expected-value table:
  - a triangle plus a pendant: component, coreness, community, PC, path A-C-D, exact betweenness,
    exact distances, `ResearcherMetrics`;
  - two cliques joined by one bridge researcher: PC 0.5 and 4/9, cross-community degree, community
    sizes and edges, betweenness 9;
  - a disconnected graph with singletons: 4 components, 2 singletons, fraction 3/7, `NO_PATH`,
    `ENDPOINT_NOT_IN_GRAPH`, undefined PC;
  - a star: betweenness 6, mean distance 1.6;
  - plain label propagation oscillating on a coauthor pair: cap 5, `converged = false`, recorded in
    every record; the monotone rule converges on the same pair;
  - caps below the needed rounds: label propagation records non-convergence; components publish
    nothing, record an invariant failure and reject the metrics;
  - checkpointing (`ReliableCheckpointRDD` in the lineage);
  - temporal changes and overlap matching (Jaccard 2/3);
  - determinism across 1 and 5 graph partitions.

- `GraphFixturesSpec` holds hand-checkable graphs, each with an expected-value table:
  - a triangle plus a pendant (with a repeated pair);
  - a star with a single-author work;
  - a 12-author paper, with and without the `maxTeamSize` guard;
  - a repeated pair across years spanning two windows (inclusive ends, plus an overlapping
    window), and bounded `representativeWorkIds` with the full support set;
  - an F1 self-pair, and the F1 case with three positions: since repair R8 the positions stay
    UNLINKED singletons with AUTHORED rows and pairs (`RepairR8Spec` adds the node-ID collision);
  - an unresolved endpoint; conflict, singleton and unlinked endpoints with the uncertainty table;
  - a work without a year;
  - a work ID in several sources plus a resolver-merged work;
  - dangling references (venue, author-paper, a LINKED link without an ACCEPTED decision, two
    links for one position);
  - a schema-invalid input line;
  - `ResearcherMetrics` assembly;
  - determinism across 1 and 7 graph partitions.
- `RealMinimizedSpec` runs end to end through the file reader on
  `src/test/resources/fixtures/real-minimized/`: 9 real works with their links and decisions,
  provenance in `SOURCE.txt`, and expected values computed independently in Python.
- `InputsSpec` covers SequenceFile parts, `_` and `.` files, refused run directories, Scala 3 enum
  identity across a shuffle, the sample configuration documents, and strict `LocalRun` arguments.
- `ExportSpec` (P6-WO-04) covers:
  - a record ID that normalization changes (an `https://openalex.org/` prefix and whitespace), still
    LINKED;
  - explicit schemas against the JSON keys;
  - a Parquet round trip of every table back into the same core records, with deterministic part
    names and the partition directories;
  - semantic summaries with exact expected texts and validator checks;
  - the end-to-end runner on the minimized real copy, run twice: run and load manifests valid,
    content hashes recomputed, identical outputs and digests, all four load targets, the metrics
    sidecar, and an existing directory refused;
  - strict cluster flags.
- `InputFixture` builds fixtures from author labels: `A` is a LINKED person; `u:`, `c:`, `s:` and
  `n:` give UNRESOLVED, CONFLICTED, SINGLETON and no link; `r:` gives LINKED without an ACCEPTED
  decision. It writes both run directories with `Contracts.write`. Since P7-WO-02 it also writes
  topics, institutions, `work-topic-links` and `enrichment` (empty unless a test adds them),
  mention `externalIds`, and links for the positions of a non-selected copy (`linkOtherCopy`).
- `LoaderEdgesSpec` (P7-WO-02 and repair 02 step B, job 12), with hand-derived expectations:
  - HAS_TOPIC: 13 links, 7 kept (two sources of one pair stay two links; one moved from a
    non-representative merged record to its representative), 1 on an unexported work, 1 on an
    unexported topic, 3 duplicates (identical, same key with another score, and a moved copy of
    the representative's own link, dropped although its JSON is smaller), 1 derived; the kept
    links keep their own provenance; move counters; the representative-work invariant;
  - AFFILIATED_WITH end to end: joins by canonical ID only (E), canonical ID with precedence over
    the author's own mention (A), and graph mention mappings (B on two works, K on the
    representative of a merged work); unmatched: an UNRESOLVED position with its AUTHORED row
    (u:X), mentions only on a non-selected copy, a canonical ID that is no node, F1, a position on
    the non-representative merged record, LINKED without an ACCEPTED decision (r:), no link (n:);
    ambiguous: one author ID on two people, and a canonical ID carried by another researcher's
    mention; a duplicate enrichment key; an institution matched by external ID, an unmatched and an
    ambiguous one; counters by mention outcome, rules and basis; invariants; 0 `RESEARCHER_RECORD`;
  - the join basis of every edge: CANONICAL_ID with no join fields; MENTION_MAPPING names the
    smallest mention, equal to job 1's state (LINKED, link, ACCEPTED decisions) with an AUTHORED
    row from the researcher; the in-run cross-check ran;
  - on crafted inputs: `graphMapping` refuses each failing check on its own with its reason (15
    cases), including a non-LINKED position as job 1 writes it; `chooseJoin` (unmatched, two kinds
    of ambiguity, precedence, smallest mention in any order); `mentionMappingViolations` (each of
    9 failing edges flagged, a correct edge not; P7-WO-02b: an edge naming a LINKED mention of the
    same researcher whose Work position does not carry the author ID, carries another value,
    sits on another work than job 1's state, or carries it under another source, and an edge with
    no source, each flagged `|authorId`; the correct edge not);
  - end to end (P7-WO-02b): a producer bug that names B's other LINKED mention, with that
    mention's own link, its ACCEPTED decisions and its AUTHORED row, fails the check with one
    `|authorId` violation, and as a ledger invariant gives an `InvariantFailure` with count 1; the
    correct run's edge passes.
- `LoaderExportSpec` (P7-WO-02, job 13) runs `AnalyticsRunner.execute` twice on one fixture with
  `partitions.output = 2`: same run ID, equal record digests (every table) and content hashes (CSV
  and JSON lines); every part file starts with its header and passes `NeptuneCsv.validateFile`;
  CSV IDs equal the Parquet IDs for all 10 layouts; AUTHORED `:ID` equals `authoredEdgeId` with
  the manifest policy and (`:START_ID`, `:END_ID`, mentionId) equal the Parquet rows;
  COAUTHORED_WITH pointers resolve to edge-support rows; PUBLISHED_IN IDs equal the Phase 6 inline
  formula; JSON-lines copies equal the Parquet records and the evidence tables are keyed by edge
  ID; load-manifest entry counts per (target, format), layout version, disjoint paths and content
  hashes; quoting (comma, edge spaces, inner quotes); a CSV with two rows of one `:ID` fails the
  write.

## Job 10, semantic-context preparation (`SemanticSummariesJob`)

Core `SemanticSummary` (`semantic-summary-v1`) records. Each is rendered by a versioned,
deterministic template (`SummaryTemplates`) from computed values and source fields only. No model
is called, and no metric is invented.

- Every stated value is a `SummaryFact`: key, type, value, and the origin contract field.
- Every non-identifier value appears in the text as a whole token; identifiers appear in
  `subjectIds` or `sourceEvidenceIds`.
- `provenance.textHash` is the hash of the text.
- A record that fails the core validator is dropped as `INTEGRITY/SUMMARY_INVALID`, never
  published.
- A wording change is a new template version.

| Kind | Template | Built from | Text pattern |
|---|---|---|---|
| `RESEARCHER_PROFILE` | `researcher-profile/1` | `CollaborationStatsRecord`, `CanonicalResearcher.displayName`, `ResearcherResolution.status` and (P11-REPAIR-12) `ResearcherResolution.rejectedPairDecisionIds`, `ResearcherMetrics` (component size, coreness) | "Researcher {name} ({status}[, flagged merge {reason}]) in window {w}: {P} publications, {C} distinct coauthors, weighted degree {W}, {A} average coauthors per paper, at most {M} coauthors on one paper[, component of {n} researchers][, coreness {k}]." |
| `COMMUNITY` | `community/1` | `CommunityRecord`, anchor display name | "Community of {size} researchers in window {w}, found by {algorithm} (converged {true or false} after {n} rounds): {internal} internal coauthor edges and {cross} edges to other communities; smallest member {name}." |
| `COLLABORATION_PATH` | `collaboration-path/1` | `PathEvidence` and the display names of its researchers | "Collaboration path in window {w} from {source} to {target}: {status}, bound {b} hops[, distance {d}]. [Hop {i}: {from} to {to}, {n} joint publications, {first} to {last}.]" |
| `PAPER_OR_TOPIC` | `paper-or-topic/1` | representative `WorkRecord` and its `Venue` (works only; topics not summarized in this version) | "Work \"{title}\"[ ({year})], {n} authors[, venue {venue}], source {dataset}." |

`A_r` is rendered with four decimals. A researcher with no node in a window is named by its ID.

## Job 11, export (`ParquetExport`, `RunOutputs.tables`)

Every table is a core contract, written with `Contracts.write` (validated) and converted to Spark
rows through an **explicit** schema (`SparkType` and `SparkSchema`). The schema is derived at
compile time from the case class fields, in declaration order, with explicit instances for every
nested record and enum; nothing is inferred from data.

- Mapping: `String`, `Int`, `Long`, `Double`, `Boolean` to the Spark types; enums to their wire
  string; `Option` to nullable; `Vector` to array; `Map[String, V]` to map; records to structs.
- JSON goes to rows with `spark.read.schema(...).option("mode", "FAILFAST").json`, so a mismatch
  fails the run instead of becoming null.
- The Parquet round trip is checked on every write: an order-independent record digest
  (`RecordDigest`, `msum-v1`) of the records before writing must equal that of the records read
  back (invariant `Parquet round trip preserves every record of <table>`).
- Tests also read tables back into core records with `Contracts.read`.

Partitioning (`OutputTable.partitionColumns` and `LoadEntry.partitionColumns`):

- `window_label` (`TimeWindow.label`) for every window-scoped table: `coauthor-edges`,
  `edge-support`, `collaboration-stats`, `researcher-uncertainty`, `researcher-metrics` (from
  `windowStartYear` and `windowEndYear`), `component-membership`, `components`,
  `component-summaries`, `path-evidence`, `distance-estimates`, `community-membership`,
  `communities`, `cross-community-edges`, `bridges`, `coreness`, `window-summaries`;
- `window_pair` (`<from>_<to>`) for `temporal-changes` and `community-matches`;
- `summary_kind` then `window_label` (`none` for an unwindowed kind) for `semantic-summaries`;
- `drop_category` for `drop-records`;
- none for `researchers`, `researcher-resolution`, `works`, `work-resolution`, `venues`, `topics`,
  `institutions`, `authored`, `published-in`.

How tables are written:

- Each table is repartitioned into `partitions.output` tasks, by its partition columns (or by the
  hash of the canonical JSON for an unpartitioned table).
- Within a task, rows are sorted by the partition columns and the canonical JSON, then written with
  `SaveMode.ErrorIfExists`.
- Spark's job UUID is removed from part names (`part-NNNNN[.-]cNNN.snappy.parquet`), inside this
  run's own new directory, so names are stable.
- The output root is a parameter: a local path now, any Hadoop file-system URI (for example S3)
  later. Small files (manifests, sidecars) are written with the Hadoop `FileSystem` API.

### Pass-through tables (resolver records, unchanged)

prompt.md Identity rules: "Conflict and unresolved records pass through to separate outputs,
unchanged". Since repair R8 the copy is byte-level: one executor task per resolver file streams it
through the Hadoop `FileSystem` API, splits it at `\n` keeping each line's own terminator (`\n`,
`\r\n`, or none on a last line), and writes the kept lines' raw bytes in source order to
`<table>/task=<TASK>/part-00000`. No line is decoded into a record and re-encoded:

| Table | Lines | Contract |
|---|---|---|
| `resolution-unresolved-decisions` | every line of `decisions/task=*/outcome=UNRESOLVED/decisions.jsonl` | `resolution-decision-v1` |
| `resolution-conflict-decisions` | every line of `decisions/task=*/outcome=CONFLICT/decisions.jsonl` | `resolution-decision-v1` |
| `resolution-non-linked-links` | the lines of `links/task=*/canonical-links.jsonl` whose `linkStatus` is SINGLETON, UNRESOLVED or CONFLICTED | the version of the copied records: `canonical-link-v1` or `canonical-link-v2` (label rule below) |

- The two decision tables keep the WHOLE file (blank lines and terminators included), so each
  `part-00000` has the same sha256 as the resolver file it copies; Phase 7 can compare the file
  hashes in `files` with the resolver's.
- The links table keeps the non-blank lines whose `linkStatus` is not LINKED, each byte for byte with
  its terminator. Blank lines are not records and are not kept.
- `recordCount` counts records (non-blank lines). Counters
  `passThrough/<table>/task=<TASK>/sourceLines` and `.../keptRecords` are in the `export` job.
- Label rule (P11-REPAIR-09). A byte copy keeps each record's `provenance.schemaVersion`, so the
  table's `schemaVersion` in the run and load manifests is the version of the records it copies,
  not the reader's current version. The decision tables are always `resolution-decision-v1` (the
  only readable version). For `resolution-non-linked-links` (`PassThroughTables.linkLabel`): the
  one version that every copied non-LINKED link carries; with no link to copy, the one version of
  every valid link record in the two link files; with no link record at all, the current version
  (`canonical-link-v2`). Copied records (or, with none, the records read) of two versions are
  refused with an input error (exit 2) before the preflight and before anything is written; the
  table is not split by version. A resolver run written before the bump (for example the
  `real-minimized` fixture, resolver run `run-0109b636da94fba846cb97d3dc893c64`) therefore gives a
  `canonical-link-v1` table. Counters `passThrough/resolution-non-linked-links/copiedSchemaVersion/<v>`
  and `.../inputSchemaVersion/<v>` (job `export`) record the counts per version.
- Flagged links (the P11-REPAIR-09 limitation; resolved for identity links by P11-REPAIR-12).
  LINKED links are still never copied, so a LINKED link that carries a `canonical-link-v2`
  uncertainty (`CLUSTER_CONTAINS_REJECTED_PAIR`) is in none of these tables, and REJECTED decisions
  are not passed through either. The flag now reaches the analytics outputs instead: the mention is
  still merged into the link's `canonicalId` (status `LINKED`), and its `researcher-resolution`
  row lists the REJECTED decision IDs in `rejectedPairDecisionIds` (`isUncertain` true); it counts
  as uncertain in disclosure 3 and in its coauthors' `researcher-uncertainty` rows, and
  `researcher-profile/1` renders it as `(LINKED, flagged merge CLUSTER_CONTAINS_REJECTED_PAIR)`
  (see "Flagged merges"). Still open: the Neptune researcher node carries no status or flag column
  (its `identityConfidence` is 0.0 for every node, disclosed in the known limitations), and a
  flagged WORK link merges its record like any LINKED WORK link (the contract covers researcher
  identity only).

They are in the run manifest `outputs` (format `JSON_LINES`) and in the load manifest under `S3`.
Invariant `pass-through <table> files are byte copies of the kept source lines (sha256)`: per file,
the sha256 of the written file (read back) equals the sha256 of the kept source bytes computed while
copying; a keep-all copy's sha256 also equals the source file's sha256 read again on the driver (an
independent read); and the NUMBER of non-blank lines read back equals the number of kept records
(a count check, not a record comparison). `PassThrough.check` is that invariant; `RepairR8Spec`
calls it directly (a re-serialized copy, a changed source and a count mismatch each count as one
violation) and checks end to end that the written bytes equal the source bytes for CRLF
terminators, a blank line, and reversed key order with extra spaces.

### Load manifests (`_load-manifest.json`, core `LoadManifest`)

One entry per (target, name), each with paths, partition columns, record count, content hash
(`ContentHash.ofFiles` over the data files; the hash of the empty string for an empty table) and
schema version. Phase 7 (`storage-engineer`) consumes it and may refine the mapping.

| Target | Entries | Why |
|---|---|---|
| `NEPTUNE` | vertex labels `Researcher`, `Work`, `Venue`, `Topic`, `Institution`; edge labels `AUTHORED`, `PUBLISHED_IN`, `COAUTHORED_WITH` (per window), `HAS_TOPIC`, `AFFILIATED_WITH` (P7-WO-02) | the property graph that path and neighbour queries traverse |
| `DYNAMODB` | `researcher-metrics`, `researcher-resolution`, `researcher-uncertainty`, `component-membership`, `community-membership`, `bridges`, `coreness`, `path-evidence`, `edge-support`, `affiliation-edges`, `work-topic-links` (P7-WO-02) | per-key lookups the runtime answers from: a researcher's values in a window, a path's evidence, the support set behind `edge-support/<edgeId>`, and the evidence record behind a HAS_TOPIC or AFFILIATED_WITH edge, keyed by edge ID |
| `S3_VECTORS` | `semantic-summaries` | the only text to embed |
| `S3` | every Parquet and pass-through table | the curated analytical and audit copy (Athena) |

Since P7-WO-02 every NEPTUNE, DYNAMODB and S3_VECTORS entry is listed twice: the PARQUET entry (as
in Phase 6, kept) and a loader-format entry of the same target and name, CSV
(`neptune-opencypher-csv-v1`, path `<run>/neptune/<layout>`) for NEPTUNE and JSON_LINES (the
record's own schema version, path `<run>/jsonl/<table>`) for DYNAMODB and S3_VECTORS. Order: the
PARQUET target entries, then the loader entries, then S3. See "Phase 7: loader-ready exports".

### Run manifest (`_run-manifest.json`, core `SparkRunManifest`)

`runId` and `provenance.runId` equal the run directory name (`scripts/run-bounded-spark.sh` relies
on both). It records:

- the inputs: every Hadoop export stream, the Hadoop and resolver manifests, the link and decision
  files, and both configuration documents, each with path, run ID, content hash and record count;
- the configuration hash, the code version and every rule and template version, the windows, and
  the seeds (`sampling.distanceSeed`, `bridge.randomSeed`);
- every output table (path, format, schema version, partition columns, count, content hash);
- the per-job counters, every algorithm run, every invariant checked and every failure, and every
  bounded driver action;
- the four disclosures:
  - threshold sensitivity: each task's policy version, status and accept and reject thresholds READ
    FROM the resolver run manifest `policies` (path named as the source; "not available" when a value
    is missing), and the PROBABILISTIC accept counts from the decisions read. The `config-v1`
    `entityResolution` thresholds are not used: the resolver run that produced the inputs decides;
  - unresolved and conflict rates with denominators for both tasks (from the resolver manifest's
    counters, from the decisions read, and over the graph's positions; a task with no decisions is a
    `noDecisions` row);
  - inherited uncertainty in both directions (repair R11): an unmerged person's own metrics can be
    split or understated, and each of that person's coauthors sees several nodes, which OVERSTATES
    the coauthor's C_r and W_r. Stated with this run's count of non-LINKED positions and of
    rejected mappings (F1 and `NODE_ID_COLLISION` rows, and the `RESOLUTION_SELF_PAIR` drops); the
    second known limitation ("Unmerged identities") says the same;
  - `MetricSupport` per metric: since repair R8 EVERY metric names both `CALIBRATION /
    RESEARCHER_IDENTITY` and `CALIBRATION / WORK`. Identity links decide which positions are one
    node. Accepted WORK links decide the representative record of a merged work, and positions on
    the other records get no node and their pairs are excluded, so the included works and with them
    the coauthor graph rest on work-link precision too. This covers P, C, T, A, M, W, edge weights,
    components and their sizes, communities and their sizes, cross-community degree, participation
    coefficient, sampled betweenness, coreness, path distances, distance estimates and temporal
    changes (`MetricPartitions.Metrics`). Precision values are not inputs of this run, and the
    statement says so (with the resolver manifest's `labelsRead`);
- the known limitations, each stated with this run's own numbers (`RunFacts`): WORK CONFLICT
  decisions, the distinct pairs of two different selected works they join, and the edges and
  benchmark paths resting on both works of such a pair. A decision endpoint is a source record; it
  is mapped to its work ID through the all-source `works` stream, because the resolver often pairs a
  NON-selected copy (for example the DBLP record carrying one DOI) with the other DOI's record. Two
  records of one work ID are not a pair; UNRESOLVED
  identity decisions; identity links not on selected records; works without a year or outside every
  window; windows in which communities equal components; non-exact distance estimates; whether the
  configured windows overlap. No sample-specific text is hard-coded.

Sidecars:

- `_table-digests.json`: per table, the record count, `recordDigest` and `contentHash`;
- `_spark-metrics.json`: a `SparkListener` capture with, per pipeline job (Spark job group) and per
  stage, tasks (partition counts), input records and shuffle read/write bytes and records, plus
  `complete`, and `outputFiles` (data files actually written per table); no timings;
- `_lineage/<table>.txt`: the RDD lineage (`toDebugString`) of each exported table, which is the
  stage DAG with its `ShuffledRDD` and `CoGroupedRDD` boundaries.

## Phase 7: loader-ready exports (P7-WO-02)

Human decision (Phase 7 run status, 2026-11-12): Spark writes the loader files, so storage needs no
Parquet or Hadoop jar. No new library: the CSV layout, row renderers, parser and file check are core
`NeptuneCsv` (`neptune-opencypher-csv-v1`); records are written by core `Contracts`.

### Job 12, HAS_TOPIC and AFFILIATED_WITH (`LoaderEdgesJob`, `spark-loader-edges/2`)

Version 2 (repair 02 step B, 2026-11-12) replaced version 1's join rule 2 (which read links on
every all-source record) with the graph-backed rule below, records the join basis on every
AUTHOR_ENRICHMENT edge, and moves HAS_TOPIC links to the representative work. The rule version is
not part of the run ID.

Inputs: the Hadoop exports `work-topic-links` (core `WorkTopicLink`) and `enrichment` (core
`AuthorEnrichment`), both required (a run directory without them is an input error), plus job 1's
tables (`works`, `work-resolution`, `researchers`, `researcher-resolution`, `authored`, the
`mentions` states, `topics`, `institutions`) and the resolver links and decisions (only to
recompute the ACCEPTED decisions per link, `AcceptedLinks.perLink`). Outputs (Parquet,
unpartitioned unless noted):

| Table | Records | Notes |
|---|---|---|
| `work-topic-links` | Hadoop `WorkTopicLink`s; only `workId` changes, for a link moved to the representative work | one per HAS_TOPIC `:ID` = `StableIds.hasTopicEdgeId(workId, topicId, provenance.sourceDataset, graph policy)` |
| `affiliation-edges` | core `AffiliationEdge` (`affiliation-edge-v1`) | `edgeId` = `StableIds.affiliatedWithEdgeId(researcher, institution, sourceEvidence pointer, graph policy)` |
| `loader-drop-records` | core `DropRecord`, partitioned by `drop_category` | job 12's drops, kept apart so the Phase 6 `drop-records` table is unchanged |

HAS_TOPIC rules: a link on a work that is not a Work node (`POLICY/HAS_TOPIC_WORK_NOT_EXPORTED`) or
a topic that is not a Topic node (`INTEGRITY/HAS_TOPIC_TOPIC_NOT_EXPORTED`), a link with source
`derived` (`INTEGRITY/HAS_TOPIC_SOURCE_DERIVED`), and every copy of a duplicated `:ID` but one
(`INTEGRITY/DUPLICATE_WORK_TOPIC_LINK`) are dropped. A link on a non-representative record of a
merged work moves to the representative work (`WorkResolutionRecord.representativeWorkId`; review
round 4 finding 9), because only the representative has AUTHORED edges, so researcher -> AUTHORED
-> Work -> HAS_TOPIC reaches it. Only `workId` changes: the source dataset and the whole Hadoop
provenance are kept (its `sourceRecordId` still names the original record; never `derived`). The
`:ID` is computed after the move, so a moved link that repeats one of the representative's own
links is a duplicate: the link on its own work is kept before a moved one, then the smallest
canonical JSON; the drop record's key and detail name the original work. Counters `hasTopic/moved`,
`hasTopic/movedExported`, `hasTopic/movedDuplicates`.

AFFILIATED_WITH join rule (human decision of 2026-11-12, "Graph-backed only"; existing identity
decisions only, no new merge, no new match rule). An enrichment author `(source, sourceAuthorId)`
joins researcher R when:

1. R's canonical ID is that author ID (core `AffiliationEdge.canonicalResearcherId`:
   `openalex:<A...>`, OpenAlex only) and R is a researcher node; or
2. a position of a Work record of the graph (the `works` table) carries the author ID
   (`externalIds(<source id>)`) and job 1 put its mapping in the graph (`LoaderEdgesJob.graphMapping`
   on its `MentionState`): it has a node, no reject reason, status LINKED, no link issue (so job 1's
   four link checks, F1 and the node-ID collision rule held), a link whose decisions are exactly its
   ACCEPTED decisions of the run, an AUTHORED row of that mention and work to the node, and the
   node is a LINKED researcher.

So a position that job 1 did not map never joins: a non-representative record of a merged work, a
singleton (no link, UNRESOLVED, CONFLICTED, SINGLETON; job 1 keeps their link ID, the link's
decisions of any outcome and an AUTHORED row to the provisional node, so the status and the
ACCEPTED-decision checks are both needed), an F1 or collision reject, and any record that is not a
Work node (the version 1 path through non-selected all-source records is removed). No researcher:
`POLICY/ENRICHMENT_AUTHOR_UNMATCHED`; several (two mappings, or a canonical ID and a mapping to
another researcher): `POLICY/ENRICHMENT_AUTHOR_AMBIGUOUS`; a repeated enrichment key:
`INTEGRITY/DUPLICATE_ENRICHMENT_KEY`.

Join basis (human decision "Yes, record it"; core `AffiliationEdge.researcherJoin`, `joinMentionId`,
`joinLinkId`, `joinDecisionIds`, also columns of the AFFILIATED_WITH CSV): `CANONICAL_ID` when rule 1
reaches the researcher (precedence; no mention, link or decision); otherwise `MENTION_MAPPING` with
the graph mapping of the smallest mention ID (`LoaderEdgesJob.chooseJoin`): the mention
(`AuthorshipRecord.mentionId`), its canonical link (`MentionState.linkId`) and that link's ACCEPTED
decisions (`MentionState.decisionIds`). `RESEARCHER_RECORD` edges carry no join.

Institution endpoint: an exported Institution ID, else the one exported institution whose
`externalIds(<ns>)` equals the reference's value (`<ns>:<value>`); none:
`POLICY/AFFILIATION_INSTITUTION_UNMATCHED`; several: `POLICY/AFFILIATION_INSTITUTION_AMBIGUOUS`. Two
references of one enrichment that resolve to one institution give one edge (flags or-ed, years
united). `RESEARCHER_RECORD` edges come from distinct `CanonicalResearcher.affiliationIds`; job 1
fills none, so there are 0 today.

Counters (job `loader-edges`): `records/work-topic-links`, `records/enrichment`, `hasTopic`,
`hasTopic/moved`, `hasTopic/movedExported`, `hasTopic/movedDuplicates`, `enrichmentAuthors`,
`authorMentions` (graph positions carrying an enrichment author ID), `authorMentions/<outcome>`
(`MAPPED` or the first failing check: `NO_GRAPH_NODE`, `POSITION_REJECTED`, `NOT_LINKED`,
`LINK_NOT_USED`, `NO_LINK`, `DECISIONS_NOT_ACCEPTED`, `NO_AUTHORED_ROW`, `TARGET_NOT_LINKED`),
`authorsJoined`, `authorsJoined/<rules>` (`canonical`, `mentionMapping`, joined with `+`: the
rules that reach the author's one researcher), `authorsJoined/basis/<CANONICAL_ID|MENTION_MAPPING>`
(the basis recorded), `institutionReferences`, `institutions/direct`, `institutions/externalId`,
`institutions/<drop reason>`, `affiliatedWith`, `affiliatedWith/<basis>`,
`affiliatedWith/join/<researcherJoin>`, `affiliatedWith/mentionMappingChecked`. Invariants (6): one
exported link per HAS_TOPIC `:ID`; a HAS_TOPIC work is the representative record of its work; one
AFFILIATED_WITH edge per edge ID; AFFILIATED_WITH endpoints are exported researcher and institution
nodes; every AUTHOR_ENRICHMENT edge records its join basis; every MENTION_MAPPING edge is
cross-checked (`LoaderEdgesJob.mentionMappingViolations`): `joinMentionId` has an AUTHORED row from
the edge's researcher (the CSV `:START_ID`), job 1 mapped that mention LINKED to it through
`joinLinkId`, `joinDecisionIds` are exactly that link's ACCEPTED decisions of the run, and
(P7-WO-02b, human decision "Spark checks it") the Work position that `joinMentionId` names (the
`works` table's author position, keyed by mention ID and the work ID of job 1's LINKED state, as
rule 2 keys it; `LoaderEdgesJob.authorPositions`) carries `externalIds(source.id) ==
sourceAuthorId` (violation key `<edgeId>|authorId`). A violation is counted in
`invariantsChecked` and listed in `invariantFailures`, so the storage loader refuses the run. No
`works` export is needed for this. The run manifest's known limitations state the job's counts.

Drop categories: `HAS_TOPIC_WORK_NOT_EXPORTED` is POLICY (by design a link on a work that Phase 4
did not select is not exported) and `HAS_TOPIC_TOPIC_NOT_EXPORTED` is INTEGRITY (every topic a
link names should be in the Hadoop `topics` export); kept as they are (review round 4 finding 12,
optional, not changed).

### Job 13, loader files (`LoaderExport`, `spark-loader-export/1`)

| Files | Path | Format and schema version | Rows |
|---|---|---|---|
| Neptune openCypher CSV, one file set per layout (10) | `<run>/neptune/<layout>/part-NNNNN.csv` | `CSV`, `neptune-opencypher-csv-v1`; header `layout.headerLine` first in EVERY part file | rendered only by the core row functions: `researcherRow`, `workRow`, `venueRow`, `institutionRow`, `topicRow`, `authoredRow(a, graph policy)`, `publishedInRow`, `coauthoredWithRow`, `hasTopicRow(l, graph policy)`, `affiliatedWithRow` |
| JSON lines, one per DYNAMODB or S3_VECTORS table (12) | `<run>/jsonl/<table>/part-NNNNN.jsonl` | `JSON_LINES`, the record's schema version | the table's `Contracts.write` lines |

The CSV row sources are the Parquet tables `researchers`, `works`, `venues`, `institutions`,
`topics`, `authored`, `published-in`, `coauthor-edges`, `work-topic-links`, `affiliation-edges`, so
every CSV `:ID` is the ID Spark writes in Parquet (AUTHORED: `StableIds.authoredEdgeId` with the
run's graph policy, one per mention). PUBLISHED_IN IDs now come from `StableIds.publishedInEdgeId`
(review P7-WO-01 round 1 finding 7), equal to the Phase 6 inline formula.

Checks (job `loader-export`; each is an invariant in the run manifest):

- every CSV part file passes `NeptuneCsv.validateFile(layout, bytes, graph policy)` on its
  executor; a failing file FAILS THE RUN before `_SUCCESS`;
- the records counted by the file check equal the rows rendered;
- the keys read back from the files equal the source records' keys: `:ID` for nodes; (`:ID`,
  `:START_ID`, `:END_ID`) for edges, plus `mentionId` for AUTHORED;
- COAUTHORED_WITH: `representativeWorkIdsRef` is `edge-support/<:ID>` and `edge-support` holds
  every (`:ID`, representative work);
- every JSON-lines table has the record digest of its Parquet table.

`ParquetExport.readJson` reads a CSV table back as one header-to-value JSON object per data record
(headers left out), so record digests and record counts work for every format.

Proposed DynamoDB keys for the evidence records (storage-engineer defines the tables in P7-WO-05):

- `affiliation-edges`: partition key `edgeId` (S) = the AFFILIATED_WITH `:ID`; the record also
  holds `sourceEvidence` (`author-enrichment/<source>/<author>`), `source`, `sourceAuthorId`,
  `years` and `provenance.inputPath` (the enrichment export);
- `work-topic-links`: partition key `edgeId` (S) = the HAS_TOPIC `:ID`, which the loader computes
  as `StableIds.hasTopicEdgeId(workId, topicId, provenance.sourceDataset,
  LoadManifest.graphPolicyVersion)` (the record has no ID field; tests show the computed keys equal
  the CSV `:ID` set and are unique).

### Real-sample run (P7-WO-02, 2026-11-12; `spark-loader-edges/1`, superseded)

Kept as history: version 1 of job 12, whose join rule 2 also used links on non-selected records
(replaced in repair 02 step B; see the next section for the current results). The Phase 6
reproduction command ("Local sample run"; Hadoop run `run-b0a79192...`, resolver run
`run-0109b636...`, the two sample configuration documents, `local[4]`), into the new output roots
`modules/spark/target/p7-wo-02/sample-run` and `.../sample-run-2` (logs and comparisons in the same
directory, not committed):

- run ID `run-9e35908d2405e70f02d7e11b7fb56137` and configHash `sha256:8cca54b5...` as in Phase 6;
  57 tables (32 Phase 6, 3 Parquet from job 12, 10 CSV, 12 JSON lines); 79 load-manifest entries
  (NEPTUNE 10 PARQUET + 10 CSV, DYNAMODB 11 + 11 JSON_LINES, S3_VECTORS 1 + 1, S3 32 PARQUET + 3
  JSON_LINES); 106 invariants, 0 failures;
- every Phase 6 `recordDigest` (32 tables, `published-in` included) equals the Phase 6 r11 and
  gate-r4 digests;
- CSV records: Researcher 205, Work 86, Venue 33, Topic 101, Institution 239, AUTHORED 220,
  PUBLISHED_IN 68, COAUTHORED_WITH 360, HAS_TOPIC 120, AFFILIATED_WITH 142;
- job 12: 120 of 120 work-topic links exported (0 dropped); 30 enrichment authors, 19 joined (by
  canonical ID 4, of which 2 also by a selected-record link and 2 also by an other-record link;
  selected-record links only 4; other-record links only 11), 11 unmatched, 0 ambiguous; 142
  institution references, all exported Institution IDs; 142 AFFILIATED_WITH edges (19
  researchers, 110 institutions), 0 `RESEARCHER_RECORD`;
- second run: every record digest of the 57 tables and every CSV and JSON-lines content hash are
  equal; only Parquet content hashes differ (the known footer caveat).

### Real-sample run after repair 02 step B (`spark-loader-edges/2`, 2026-11-12)

Same command, output roots `modules/spark/target/p7-wo-02-r2/sample-run` and `.../sample-run-2`
(logs and `sample-run-compare.txt` in the same directory, not committed):

- run ID `run-9e35908d2405e70f02d7e11b7fb56137` and configHash `sha256:8cca54b5...` unchanged; 57
  tables; 79 load-manifest entries (same targets and formats); 109 invariants, 0 failures;
- every Phase 6 `recordDigest` (32 tables) equals the r11 and gate-r4 digests; against the
  P7-WO-02 run only `affiliation-edges`, `jsonl/affiliation-edges`, `neptune/AFFILIATED_WITH`
  and `loader-drop-records` differ;
- HAS_TOPIC: 120 of 120 links exported, 0 moved (the sample has no merged work,
  `worksMergedAway` 0), the same records and CSV content hash as before;
- AFFILIATED_WITH: 30 enrichment authors, 8 joined (recorded basis CANONICAL_ID 4, of which 2 also
  reached by a mention mapping; MENTION_MAPPING 4), 22 unmatched, 0 ambiguous; 8 graph positions
  carry an enrichment author ID (6 `MAPPED`, 2 `NOT_LINKED`); 50 institution references, all
  direct; 50 edges (23 CANONICAL_ID, 27 MENTION_MAPPING; 8 researchers, 39 institutions);
  `mentionMappingChecked` 27, cross-check 0 violations;
- the 11 authors that version 1 joined only through links on non-selected records are now
  unmatched; the 8 kept authors reach the same researcher with the same edge IDs (all 50 edge IDs
  were in the version 1 output);
- independent checks (Python `csv`): every MENTION_MAPPING row's `joinMentionId` has an AUTHORED
  row from its `:START_ID`, its `joinLinkId` is a LINKED resolver link to that researcher, and its
  `joinDecisionIds` are exactly that link's ACCEPTED decisions in the resolver run; every
  CANONICAL_ID row has `:START_ID` = `openalex:<sourceAuthorId>` and no join fields; the JSON-lines
  join fields equal the CSV; HAS_TOPIC rows equal `work-topic-links`;
- second run: equal record digests for all 57 tables and equal content hashes for all 22 CSV and
  JSON-lines tables. With the output root masked, the two run manifests differ in exactly 30 leaf
  fields, all `outputs[i].contentHash` of PARQUET tables (the footer caveat; review round 4
  finding 11).

### Real-sample run after P7-WO-02b (Work-position check, 2026-11-12)

Same command, output roots `modules/spark/target/p7-wo-02b/sample-run` and `.../sample-run-2`
(logs, `compare_02b.py`, `sample-run-compare.txt` and `sample-run-explain*.txt` in the same
directory, not committed). `LoaderEdgesRule` stays `spark-loader-edges/2`: no output record
changes, only the invariant does.

- run ID `run-9e35908d2405e70f02d7e11b7fb56137` and configHash `sha256:8cca54b5...` unchanged; 109
  invariants, 0 failures; the extended MENTION_MAPPING invariant checked 27 edges
  (`mentionMappingChecked` 27) with 0 violations; job 12 counters and drops equal the repair 02
  step B run;
- all 57 `recordDigest` values (the 32 Phase 6 ones included) and all 22 CSV and JSON-lines
  content hashes equal the repair 02 step B run;
- against that run, with the output root masked: the run manifest differs only in the invariant
  name (`invariantsChecked[30]`, `driverActions[228].purpose`) plus the Parquet
  `outputs[i].contentHash` values that differ on every run (footer caveat); `_load-manifest.json`
  and `_table-digests.json` differ only in Parquet content hashes; `_lineage/*` differ only in RDD
  IDs and `LoaderEdgesJob.scala` line numbers; `_spark-metrics.json` has 3 more stages (the new
  shuffle);
- second run: equal record digests (57) and text content hashes (22); run manifests differ in 30
  Parquet `contentHash` leaves only.

## Entry points

- **Local** (`LocalRun`, Test classpath because Spark is `Provided`). The default master is
  `local[4]`; `spark.sql.shuffle.partitions` is set from `partitions.shuffle`.
- **Cluster** (`SparkAnalyticsMain`, in `src/main`). For `spark-submit`, for example
  `scripts/run-bounded-spark.sh`. The flags are the same without `--master`: `--hadoop-run-dir
  --hadoop-format --resolution-run-dir --config --spark-config --output-root [--attempt]`.
  - Master and resources come from `spark-submit`; nothing is hard-coded.
  - Configuration documents are read on the driver through the Hadoop file system (a local path or
    a URI).
  - The jar targets **Spark 3.5 on Scala 2.13** (Scala 3 through `for3Use2_13`). The EMR Scala
    2.12 runtime question is a human decision, deferred (P6-WO-06 RISKS 2).

Exit code 0 on success, 2 on a usage, configuration or input error. An existing run directory is
refused; nothing is overwritten or deleted. The Spark run ID is
`StableIds.runId("spark-analytics", "spark-analytics/1", inputDigest, configDigest, attempt)`:
`inputDigest` hashes the sha256 of the two input manifests, and `configDigest` hashes `graph` plus
the Spark settings, partition counts included. Since repair R3 `configDigest` also covers every other `config-v1`
value the run reads: `bridge` (algorithm, sample size, seed, iteration cap of sampled betweenness)
and `entityResolution.policyVersion` (the identity-policy fallback). A change to any of them gives a
new run ID and `configHash` (tested through `AnalyticsRunner.configExtras`, the code `LocalRun` and
`SparkAnalyticsMain` use, with one checkpoint directory for all runs).

`sparkAnalytics.checkpointDir` is NOT in `configDigest` (repair R8): it is a scratch location for
iterative state and changes no output, so two runs that differ only in it share a run ID and
`configHash`. It is still recorded: the run manifest input `spark-checkpoint-dir` names the path
(its `contentHash` is over the path text, not over checkpoint files), and the hashed
`spark-analytics-config-v1` document input contains it.

## Local sample run (jobs 1 to 11)

```text
R=$(pwd)   # repository root
sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun \
  --hadoop-run-dir $R/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 \
  --hadoop-format sequencefile \
  --resolution-run-dir $R/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 \
  --config $R/modules/spark/src/test/resources/config/local-sample-application.conf \
  --spark-config $R/modules/spark/src/test/resources/config/local-sample-spark-analytics.conf \
  --output-root $R/target/phase6/spark-p6-wo-04-run1 --master local[4]"
```

Paths are absolute because the forked JVM's working directory is `modules/spark`. Inspect a table
with `sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.TableDump <table dir> <limit>
[partition columns]"`.

Sample configuration (P6-WO-04):

- **Windows.** 1960-1995, 1996-2009 and 2010-2029: inclusive and not overlapping.
  - On the sample only two researchers publish in more than one year (1995 and 1997; 2000 and
    2025). These boundaries put each of them in two consecutive windows, so the temporal comparison
    has something to compare.
  - Decade windows left nobody in two consecutive windows.
- **Benchmark pairs.**
  - A distance-2 pair: the sample's largest distance is 2, and every distance-2 pair joins two
    unmerged singleton nodes (`scid-v1`).
  - The earlier direct-coauthor pair (distance 1).
  - The two multi-window researchers (`openalex:A5104065501`, `orcid:0000-0002-0564-5719`).

Result of the real double run (P6-WO-04, `run-7a0477f66d182b620ea0bbb8ce822db3`, output roots
`target/phase6/spark-p6-wo-04-run1` and `-run2`, `local[4]`, shuffle partitions 4, exit 0 both):

- 29 tables. Selected counts: 205 researchers, 220 AUTHORED, 360 coauthor edges, 207 metrics rows,
  66 components, 66 communities, 0 cross-community edges, 9 path queries, 48 distance estimates,
  268 temporal changes, 2 community matches, 368 summaries, 0 drop records.
  - Summaries by kind: 207 `RESEARCHER_PROFILE`, 66 `COMMUNITY`, 9 `COLLABORATION_PATH`, 86
    `PAPER_OR_TOPIC`.
- Paths in 1996-2009: the distance-2 pair is `FOUND` at distance 2; the ORCID pair is `FOUND` at
  distance 1; Borriello to Chang is `NO_PATH`. The other 6 queries are `ENDPOINT_NOT_IN_GRAPH`.
- Temporal: one researcher spans each window pair; 2 community matches, both continued.
- 54 invariants checked, 0 failures. 229 bounded driver actions.
- Resolution rates: identity 123/516 unresolved and 5/516 conflict; work 3/135 unresolved and
  25/135 conflict; graph positions 33/220 unresolved.
- Comparison of the two runs (262 files each, same names):
  - Every table's record count and `recordDigest` are equal.
  - The run and load manifests are equal after masking the output root and the file content
    hashes.
  - The Parquet data pages are equal. The files differ only in the footer's per-column list of
    encodings, whose order parquet-mr takes from a hash set of enums (identity hash codes) and so
    varies between JVMs. `contentHash`, which is defined over file bytes, therefore differs across
    JVMs, except for the 2 empty tables. Two runs in one JVM (the `ExportSpec` double run) give
    identical file bytes and content hashes.
  - `_spark-metrics.json` group totals (stages, tasks, shuffle bytes and records) are equal. Stage
    IDs and order differ, because the scheduler submits independent stages concurrently.

Result of the repair R3 run (`run-faea26b8bc1d943913f12e6e6811c99e`, `configHash`
`sha256:24df3187…`, output root `target/phase6/spark-r3b`, same inputs and command; exit 0):

- 32 tables: the 29 above plus the pass-through tables `resolution-unresolved-decisions` (126),
  `resolution-conflict-decisions` (30) and `resolution-non-linked-links` (75).
- Every one of the 29 earlier tables has the same record count and, after masking the run ID, the
  same rows as the P6-WO-04 run. 23 `recordDigest`s differ only because the run ID (now covering
  `bridge` and `entityResolution.policyVersion`) is in each record's provenance. The 6 tables
  without a run ID in their records keep their digest (`works`, `venues`, `topics`,
  `institutions`, `cross-community-edges`, `drop-records`).
- 57 invariants (the 3 pass-through byte-equality checks added), 0 failures. 297 bounded driver
  actions.
- Disclosures are read from the data: thresholds 0.8 and 0.3 from the resolver run manifest; 0 of
  123 identity and 0 of 3 work PROBABILISTIC decisions accepted; 70 of 220 positions not LINKED.
- New counters: 184 identity links on selected positions; 0 works, pairs and AUTHORED rows outside
  every window. Repair R3 finding 5 changes nothing on the sample (no position has a rejected
  link).
- The first R3 run (`target/phase6/spark-r3`) mapped CONFLICT endpoints through the selected
  records only and reported 4 pairs and 0 edges; that missed the non-selected twin copies. The
  `spark-r3b` run differs from it only in that limitation text and one driver-action purpose.

Result of the repair R8 run (`run-9e35908d2405e70f02d7e11b7fb56137`, `configHash`
`sha256:8cca54b5…`, output root `target/phase6/spark-r8`, same inputs and command; exit 0):

- The run ID and `configHash` changed only because `checkpointDir` is no longer hashed (finding 3);
  the manifest gained the input `spark-checkpoint-dir`.
- 32 tables, every record count equal to R3. With the run ID masked, every table is row-for-row
  equal to the R3 run (23 `recordDigest`s differ only by the run ID in provenance). The F1 and
  collision change (finding 5) changes nothing on the sample: no
  `SAME_RECORD_POSITIONS_ONE_RESEARCHER` or `NODE_ID_COLLISION` row.
- The pass-through tables are byte copies: each decision copy has the sha256 of its resolver file,
  and their content hashes equal R3's (the resolver files use `\n` and have no blank lines).
  Counters: identity links 57 kept of 464 lines, work links 18 of 130.
- 57 invariants (the 3 pass-through checks renamed to the byte rule), 0 failures; 298 bounded
  driver actions (the per-table copy is one bounded `takeOrdered` over the source files).
- `metricSupport` lists 18 metrics, each naming both partitions (was 13, structural ones identity
  only).

Earlier local runs (history; four decade windows, one benchmark pair):

- P6-WO-02, `run-95c4ab5d269ea0b4d456ad802237f630`:
  - 205 nodes (135 LINKED, 37 UNLINKED, 33 UNRESOLVED);
  - 220 AUTHORED; 370 pairs in; 0 self-pairs; 360 edges (91 / 33 / 20 / 216);
  - an independent Python reading reproduced all 206 statistics rows and all 360 edges.
- P6-WO-03 (same run ID):
  - per window, components 15 / 14 / 14 / 22; largest fractions 0.143 / 0.182 / 0.148 / 0.100;
    singletons 2 / 4 / 6 / 6; communities equal to components;
  - every algorithm converged in at most 3 rounds;
  - a Python peel reproduced every coreness.

## Known limits

- Resolution uncertainty is carried, not removed. The thresholds are uncalibrated, and graph
  metrics inherit the resolution's uncertainty (Phase 5 handoff). See `researcher-uncertainty` and
  the run manifest disclosures.
- Known over-count from a missed work merge: on the sample, every edge with weight 2 comes from an
  IEEE and an ACM DOI of one paper. The resolver raised the WORK pair as CONFLICT (a resolution
  undercount: the merge is missed), so Spark keeps them as two works, by the identity rules, and
  joint publications and `P_r` count the paper twice.
- Known undercounts: initials-only names that abstain, and the 280 resolver links on records not
  selected by Phase 4.
- `AuthorshipRecord.resolutionConfidence` and `CanonicalResearcher.identityConfidence` are 0.0. The
  resolver produces no calibrated confidence, so status lives in `ResearcherResolution`, not in a
  number. Use `ResearcherResolution.isUncertain` / `rejectedPairDecisionIds`, not the status
  alone: a flagged merge keeps the status `LINKED` (P11-REPAIR-12).
- Merged works: only the representative record counts; the others are `POLICY` drop records. The
  sample has 0 such merges.
- Communities use a monotone label-propagation rule that depends on the ID order. On this sparse
  sample they equal the components, so community and bridge results add little beyond
  connectivity.
- Sampled betweenness has no per-researcher error bound. A BFS truncated by `bridge.maxIterations`
  biases it (recorded as `converged = false`).
- The only distance-2 benchmark pairs on the sample join unmerged singleton nodes. The configured
  one (1996-2009) runs from a singleton position on doi:10.1109/dac.2005.193824, through one LINKED
  researcher, to a singleton position on doi:10.1145/1065579.1065662. Those are the IEEE and ACM
  records of ONE paper, raised as CONFLICT, so the path shows the path machinery, not a two-step
  collaboration. It is kept because it is the sample's only distance-2 option. The run manifest
  states it from the data, not as text: on the R3 run, "25 WORK decision(s) as CONFLICT; they join
  25 distinct pair(s) ... 10 coauthor edge(s) rest on both records ... 1 benchmark path(s)
  (path-v1:d788c9a005d86954b27ce0ca6134a615)".
- Parquet file bytes, and with them `contentHash`, are not identical across JVMs (footer encoding
  order). Use `recordDigest` (`_table-digests.json`) to compare runs.
- The `collaboration-path/1` wording says "1 joint publications" for a count of one. Changing it is
  a new template version.
