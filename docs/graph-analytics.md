# Graph analytics (Phase 6)

**STATUS: REPAIR PASS R13 (review round 3: the documentation parts of findings 1, 2 and 5, and finding 6),
awaiting review round 4.** Written by `documentation-engineer` on 2026-11-11.

- **Basis.** The current tree after repair R11, which applies the human's option (b), "Drop and count it"
  ([`run-status.md`](agent-runs/phase-06/run-status.md)), plus the R11 run evidence.
- **Current gate.** The current gate is the round-4 gate record
  [`verification/p6-wo-09-gate-round4.md`](agent-runs/phase-06/verification/p6-wo-09-gate-round4.md). The
  orchestrator writes it after test-engineer's repair R12 (adversarial cases 1 and 2). This document does not
  restate that gate's test totals; read them in the record.
- **Gate claims.** No gate claim is made here. The code review and the human gate decide.
- **Sources.** Every number cites a manifest, counter, log or report, or a replayable read-only command.
  Values that this document computes from recorded numbers are marked **derived**.
- **History.** Older evidence (P6-WO-02 to P6-WO-04, R2, R3, R8, and the round-2 and round-3 gates) is cited
  only for history, and is labelled as such.
- **Phase 11 update (finding P11-R1-12; uncommitted working tree).** Phase 11 changed the analytics contracts
  and Spark code so that a flagged merge (a LINKED researcher whose resolver cluster contains a REJECTED pair)
  counts as uncertain, and changed the label rule of the pass-through links table. Section 16 describes these
  changes, written by `documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-3 (prose only, no
  sbt). Sections 1 to 15 still describe the Phase 6 R11 tree and run. Where a Phase 11 change makes one of
  their statements no longer current, the statement is kept as history and points to section 16. This
  document makes no Phase 11 gate claim.

Tree read: HEAD `3321533f1be6d77ea619df1e6882357c5c7ab836` plus the uncommitted Phase 6 working tree after
R11. Spark code is cited by file and symbol, not by line number.

## Contents

1. Evidence
2. Pipeline and versions
3. Collaboration metrics (`P/C/T/A/M/W`)
4. Identity rules and node handling
5. Graph analytics: definitions and limitations (jobs 4 to 9)
6. Semantic summaries (job 10)
7. Export, pass-through tables, load manifest and run manifest (job 11)
8. Partitioning, shuffles and driver actions
9. Determinism and run identity
10. Results on the real sample (R11 run)
11. Uncertainty disclosures (R11 run manifest)
12. Limitations
13. Reproduction
14. Read-only checks replayed by `documentation-engineer`
15. Command replay status
16. Phase 11 update: flagged merges and the pass-through label (P11-R1-12)

## 1. Evidence

Paths are relative to `docs/agent-runs/phase-06/` unless they start with `modules/` or `docs/`.

| Evidence | Path |
|---|---|
| **Current gate**: the round-4 gate record. It is written by the orchestrator after R12, and holds the `sbt check` totals, the tree identity and the determinism replay for review round 4 | [`verification/p6-wo-09-gate-round4.md`](agent-runs/phase-06/verification/p6-wo-09-gate-round4.md) |
| **Current real run (R11)**: `target/phase6/spark-r11/run-9e35908d2405e70f02d7e11b7fb56137` (log ends `[success]`). It has the same run ID, `configHash`, record counts and `recordDigest`s as R8 | [`verification/r11-real-run.log`](agent-runs/phase-06/verification/r11-real-run.log) |
| **Current sidecars (R11)** | [`_run-manifest.json`](agent-runs/phase-06/verification/r11-run-manifests/_run-manifest.json), [`_load-manifest.json`](agent-runs/phase-06/verification/r11-run-manifests/_load-manifest.json), [`_table-digests.json`](agent-runs/phase-06/verification/r11-run-manifests/_table-digests.json), [`_spark-metrics.json`](agent-runs/phase-06/verification/r11-run-manifests/_spark-metrics.json) |
| R11 mutation evidence: six mutations, each `sbt exit 1; restored=yes` | [`verification/r11-mutations.out`](agent-runs/phase-06/verification/r11-mutations.out) |
| R11 pre-R12 `sbt check`: Spark `Passed: Total 67` (line 1472); EXIT 1 overall, with 2 expected adversarial failures | [`verification/r11-spark-engineer-sbt-check-expected-2-failures.log`](agent-runs/phase-06/verification/r11-spark-engineer-sbt-check-expected-2-failures.log) |
| Round-3 gate (history): `sbt check` EXIT 0 on the R8 tree (log line 1404), plus the R8 determinism double run into `target/phase6/spark-gate-r3` (`DIGESTS_EQUAL_IGNORING_CONTENTHASH True`, log line 1422) | [`verification/p6-wo-09-gate-round3.md`](agent-runs/phase-06/verification/p6-wo-09-gate-round3.md), [`verification/p6-wo-09-orchestrator-gate-round3.log`](agent-runs/phase-06/verification/p6-wo-09-orchestrator-gate-round3.log), [`p6-wo-09-gate-r3-run-manifests/`](agent-runs/phase-06/verification/p6-wo-09-gate-r3-run-manifests/_table-digests.json) |
| R8 run and mutations (history) | [`verification/r8-real-run.log`](agent-runs/phase-06/verification/r8-real-run.log), [`r8-run-manifests/`](agent-runs/phase-06/verification/r8-run-manifests/_table-digests.json), [`verification/r8-mutations.out`](agent-runs/phase-06/verification/r8-mutations.out), [`verification/r8-spark-engineer-sbt-check-expected-2-failures.log`](agent-runs/phase-06/verification/r8-spark-engineer-sbt-check-expected-2-failures.log) |
| Reviews | [`reviews/round-01-code-reviewer.md`](agent-runs/phase-06/reviews/round-01-code-reviewer.md), [`reviews/round-02-code-reviewer.md`](agent-runs/phase-06/reviews/round-02-code-reviewer.md), [`reviews/round-03-code-reviewer.md`](agent-runs/phase-06/reviews/round-03-code-reviewer.md) |
| Human decision on round-3 finding 2: "Drop and count it" (option (b)) | [`run-status.md`](agent-runs/phase-06/run-status.md) (P6-WO-09 row) |
| Repairs | [`repair-02` (R2)](agent-runs/phase-06/repairs/repair-02-spark-engineer-adversarial-findings.md), [`repair-03` (R3)](agent-runs/phase-06/repairs/repair-03-spark-engineer-review-round-1.md), [`repair-04` (R4)](agent-runs/phase-06/repairs/repair-04-domain-engineer-bridgerecord-scaladoc.md), [`repair-07` (R7)](agent-runs/phase-06/repairs/repair-07-infra-engineer-script-comments.md), [`repair-08` (R8)](agent-runs/phase-06/repairs/repair-08-spark-engineer-review-round-2.md), [`repair-11` (R11)](agent-runs/phase-06/repairs/repair-11-spark-engineer-review-round-3.md) |
| Round-2 gate (history): `sbt check` EXIT 0 on the R3 tree, plus a replay of the R3 run into `target/phase6/spark-gate-r2` | [`verification/p6-wo-09-gate-round2.md`](agent-runs/phase-06/verification/p6-wo-09-gate-round2.md), [`verification/p6-wo-09-orchestrator-gate-round2.log`](agent-runs/phase-06/verification/p6-wo-09-orchestrator-gate-round2.log), [`p6-wo-09-gate-r2-run-manifests/`](agent-runs/phase-06/verification/p6-wo-09-gate-r2-run-manifests/_table-digests.json) |
| R3 run and gate (history): run `run-faea26b8bc1d943913f12e6e6811c99e` | [`verification/r3-real-run.log`](agent-runs/phase-06/verification/r3-real-run.log), [`r3-run-manifests/`](agent-runs/phase-06/verification/r3-run-manifests/_run-manifest.json) (with `_lineage/`, 32 files), [`verification/r3-spark-engineer-sbt-check.log`](agent-runs/phase-06/verification/r3-spark-engineer-sbt-check.log) |
| Module documentation (owner `spark-engineer`) | [`modules/spark/README.md`](../modules/spark/README.md) |
| Original work-order reports (history) | [`p6-wo-02`](agent-runs/phase-06/agent-reports/p6-wo-02-spark-engineer-report.md), [`p6-wo-03`](agent-runs/phase-06/agent-reports/p6-wo-03-spark-engineer-report.md), [`p6-wo-04`](agent-runs/phase-06/agent-reports/p6-wo-04-spark-engineer-report.md) |
| Core contracts | [`p6-wo-01`](agent-runs/phase-06/agent-reports/p6-wo-01-domain-engineer-report.md), [`p6-wo-01b`](agent-runs/phase-06/agent-reports/p6-wo-01b-domain-engineer-report.md) |
| Build edge (P6-WO-05) and EMR script (P6-WO-06) | [`p6-wo-05`](agent-runs/phase-06/agent-reports/p6-wo-05-build-engineer-report.md), [`p6-wo-06`](agent-runs/phase-06/agent-reports/p6-wo-06-infra-engineer-report.md) |
| Earlier sidecars (history) | [`p6-wo-04-run1-manifests/`](agent-runs/phase-06/verification/p6-wo-04-run1-manifests/_table-digests.json), [`p6-wo-04-run2-manifests/`](agent-runs/phase-06/verification/p6-wo-04-run2-manifests/_table-digests.json), [`r2-run-manifests/`](agent-runs/phase-06/verification/r2-run-manifests/_table-digests.json) |
| Earlier replay by `documentation-engineer` (history, P6-WO-04 tree) | [`p6-wo-08-replay-localrun.log`](agent-runs/phase-06/verification/p6-wo-08-replay-localrun.log), [`p6-wo-08-replay-tabledump.log`](agent-runs/phase-06/verification/p6-wo-08-replay-tabledump.log) |
| Input regeneration and authorization | [`run-status.md`](agent-runs/phase-06/run-status.md), [`verification/p6-wo-00-regenerate-inputs.log`](agent-runs/phase-06/verification/p6-wo-00-regenerate-inputs.log) |
| Phase 5 handoff and evaluation | [`phase-05/handoff-phase6.md`](agent-runs/phase-05/handoff-phase6.md), [`phase-05/evaluation-summary.md`](agent-runs/phase-05/evaluation-summary.md) |

Main sources: `modules/spark/src/main/scala/org/scholarchain/spark/` (`Pipeline`, `LocalRun` with
`AnalyticsRunner` and `SparkAnalyticsMain`, `RunOutputs`, `Export`, `SparkMetrics`, `SparkSupport`) and
`.../spark/jobs/` (`CanonicalTablesJob`, `CoauthorGraphJob`, `CollaborationStatsJob`, `WindowGraph` with
`Iterate`, `ComponentsJob` with `KCoreJob`, `CommunitiesJob` with `BridgesJob`, `SampledBfs`, `TemporalJob`,
`SemanticSummariesJob`). The core contracts are in `modules/core/src/main/scala/org/scholarchain/core/`.

## 2. Pipeline and versions

Code version `spark-analytics/1`. Rule and template versions are as recorded in the R11 run manifest
`ruleVersions` (15 entries):

| Job | What | Version | Main outputs |
|---|---|---|---|
| 1 | Canonical researcher, work, AUTHORED, venue, topic and institution tables | `spark-canonical-tables/1` | `researchers`, `researcher-resolution`, `works`, `work-resolution`, `authored`, `venues`, `topics`, `institutions`, `published-in` |
| 2 | Temporal weighted coauthorship graph | `spark-coauthor-graph/1` | `coauthor-edges`, `edge-support` |
| 3 | Breadth and team-size statistics, and the uncertainty table | `spark-collaboration-stats/1`, `collaboration-metrics/1`, `researcher-uncertainty/1` | `collaboration-stats`, `researcher-uncertainty`, `researcher-metrics` |
| 4 | Connected components | `min-label-propagation/1` | `component-membership`, `components`, `component-summaries` |
| 5 | Benchmark paths and distance estimates | `bounded-bfs/1`, `sampled-bfs-distance/1` | `path-evidence`, `distance-estimates` |
| 6 | Communities | `monotone-label-propagation/1` | `community-membership`, `communities`, `cross-community-edges` |
| 7 | Bridge measures, with optional sampled betweenness | `bridge-measures/1`, `sampled-brandes/1` | `bridges` |
| 8 | K-core | `k-core-hindex/1` | `coreness` |
| 9 | Temporal analysis | `temporal-changes/1` | `temporal-changes`, `community-matches`, `window-summaries` |
| 10 | Fact-only semantic summaries | `researcher-profile/1`, `community/1`, `collaboration-path/1`, `paper-or-topic/1` | `semantic-summaries` |
| 11 | Export, pass-through tables, load and run manifests | (`spark-graph-analytics/1` for jobs 4 to 9) | 32 tables, `_run-manifest.json`, `_load-manifest.json`, sidecars |

Every job also writes to `drop-records` (core `DropRecord`, `drop-record-v1`, category `INTEGRITY` or
`POLICY`). Every exported Parquet row is a core contract written through `Contracts.write`. The three
pass-through tables (section 7.2) are raw byte copies of resolver files or resolver lines, made through the
Hadoop FileSystem API (since R8). The code uses the RDD API
throughout, with no GraphFrames and no GraphX, because Scala 3 has no Spark product encoders (module README,
header).

## 3. Collaboration metrics (`collaboration-metrics/1`)

The definitions below come from `CollaborationStatsJob.scala` and the `ResearcherMetrics` scaladoc in
`modules/core/.../CollaborationModel.scala`.

**Coauthor convention.** `T_r`, `A_r` and `M_r` count coauthors: a work with `n` authors contributes
`n - 1` (`ResearcherMetrics.TeamSizeConvention = "coauthors"`). This one definition is used everywhere. The
core validator relies on it: it requires `M_r <= T_r` and `A_r <= M_r`, and author counting breaks both. `n`
is the `teamSize` of the AUTHORED row, which is the author count of the source record.

**Rows.** There is one row per researcher node `r` and configured window `w`, and only where `P_r >= 1`.
`r` is a node ID from job 1 (section 4).

| Symbol | Field | Definition as implemented |
|---|---|---|
| `P_r` | `publicationCount` | Distinct works with an AUTHORED row of `r` whose year falls in `w`. It counts from authorships, not pairs, so single-author works count. Distinctness rests on the job 1 invariant "one AUTHORED row per (researcher, work)". |
| `C_r` | `distinctCoauthorCount` | Coauthor edges of `r` in `w`. There is one edge per canonical pair and window, so this equals the number of distinct coauthor nodes. |
| `T_r` | `totalCoauthorOccurrences` | Sum of `n - 1` over the works counted in `P_r`. |
| `A_r` | `averageCoauthorsPerPaper` | `T_r / P_r`. |
| `M_r` | `maximumCoauthorsOnOnePaper` | Maximum of `n - 1` over the works counted in `P_r`. `maximumTeamWorkIds` lists the smallest `maxRepresentativeWorkIds` works that reach it, sorted. `maximumTeamWorkCount` gives how many works reach it. |
| `W_r` | `weightedDegree` | Sum of `jointPublicationCount` over the edges of `r` in `w`. |

There is no composite score. The full statistics row is core `CollaborationStatsRecord`
(`collaboration-stats-v1`). `ResearcherMetrics` (`researcher-metrics-v1`) adds `componentId`,
`componentSize`, `communityId`, `bridgeScore`, `bridgeAlgorithm` and `coreness`. A statistics row without a
component membership is rejected as `INTEGRITY/METRICS_WITHOUT_COMPONENT`; it never gets a placeholder.

**Edge fields** (core `CoauthorEdge`, `coauthor-edge-v1`):

- `jointPublicationCount`: distinct supporting works of the pair in the window.
- `firstCollaborationYear`, `lastCollaborationYear`: the minimum and maximum of their years.
- `representativeWorkIds`: the `maxRepresentativeWorkIds` smallest work IDs, sorted.
- The full support set is in `edge-support` (`edge-support-v1`). It is pointed to by
  `provenance.sourceRecordId = edge-support/<edgeId>`. The edge ID is `StableIds.coauthorEdgeId`, and every
  edge is built with `CoauthorEdge.build` and then validated.

**`maxTeamSize` guard.** A work with `teamSize` strictly greater than `maxTeamSize` produces no pairs
(`CoauthorGraphJob`, `r.teamSize > maxTeam`). Its candidates are dropped as
`POLICY/TEAM_ABOVE_MAX_TEAM_SIZE`. It still counts in `P_r`, `T_r`, `A_r` and `M_r`, but adds nothing to
`C_r` or `W_r`. The sample config has `maxTeamSize = 100`. `pair-candidates` is Spark's only pair input; Spark never
reads the Hadoop job stream `team-pair/large-team-pairs`, which holds the pairs of teams above `maxTeamSize`
(see [data-lineage.md](data-lineage.md) section 4.6).

**Windows.** Windows come from `config-v1` `graph.windows`. Both ends are inclusive
(`TimeWindow.contains(year) = year >= startYear && year <= endYear`). Windows may overlap. A row or pair
counts in every window that contains its year.

**Works without a year, and dated works outside every window.** Both are counted and left out of every
windowed output:

| Counter | Job |
|---|---|
| `worksWithoutYear` | job 1 |
| `worksOutsideEveryWindow` (repair R3, finding 9) | job 1 |
| `worksWithoutYearExcluded` | job 2 |
| `pairsOutsideEveryWindow` (repair R3, finding 9) | job 2 |
| `authoredWithoutYear` | job 3 |
| `authoredOutsideEveryWindow` (repair R3, finding 9) | job 3 |

All six counters are 0 on the R11 run. **Limitation:** a researcher whose works lack years, or fall outside
the configured windows, is undercounted in the windowed outputs.

**Uncertainty table** (core `ResearcherUncertainty`, `researcher-uncertainty-v1`). It has the same key set
as the statistics. It counts the coauthors and the edge weight whose other endpoint is `UNLINKED`,
`UNRESOLVED` or `CONFLICT`, and the share of `C_r` and `W_r` that rests on them. A share is `None` when its
denominator is 0.

**Phase 11 (P11-R1-12): `researcher-uncertainty-v2`.** The paragraph above describes `researcher-uncertainty-v1`
(the R11 run), and is kept as history. v1 stays readable. v2 adds three last fields,
`researcherFlaggedMerge`, `flaggedLinkedCoauthorCount` and `flaggedLinkedEdgeWeight`, which are present together
or absent together. v2 also counts flagged-merge coauthors in both shares. Job 3 sets the new fields. The
presence rule, the v2 share formula and the new job 3 counters are in section 16.3 and 16.4.

**Job 3 invariants:**

- every edge endpoint has a publication in the window;
- `C <= T`, `M <= T`, `A <= M`, `W >= C` and `P >= 1`;
- per window, `sum C_r = 2|E|` and `sum W_r = 2 sum(weight)`.

## 4. Identity rules and node handling

Sources: module README "Identity rules" and "Rules that remove a position"; `CanonicalTablesJob.scala`;
`CoauthorGraphJob.scala`; repair R3 (round-1 finding 5); repair R8 (round-2 finding 5); repair R11 (round-3
finding 2, human decision option (b)). Spark does not recluster, re-score or re-decide anything.

**Node statuses** (core `ResearcherResolution`, `researcher-resolution-v1`):

| Node status | When | Node ID | Merged? |
|---|---|---|---|
| `LINKED` | the position's identity link is `LINKED`, cites an ACCEPTED decision of the run, and its mapping is not rejected (below) | the link's `canonicalId` | yes |
| `UNLINKED` | `SINGLETON` link, no link, a link the run cannot use, or a rejected mapping (below) | `StableIds.identityId(mentionId)` (`scid-v1:`) | never |
| `UNRESOLVED` | `UNRESOLVED` link | as above | never |
| `CONFLICT` | `CONFLICTED` link | as above | never |

**Phase 11 (P11-R1-12): `researcher-resolution-v2`.** The four statuses and the table above are unchanged;
v1 stays readable. v2 adds a last field, `rejectedPairDecisionIds`. On a LINKED node it holds the REJECTED
decision IDs of a flagged merge. A flagged merge keeps the status `LINKED` and is not split. A consumer must
therefore use `ResearcherResolution.isUncertain` (a non-LINKED status, or a flagged merge), not the status
alone. See section 16.3 for the field's three states and section 16.4 for how job 1 sets it.

**Unusable links and rejected mappings keep the position.** In each case below, the position stays its own
provisional UNLINKED singleton (`MentionState.unlinked`). It keeps its AUTHORED row and its pairs with
other positions, and an INTEGRITY drop row (record kind `identity-link`) names the problem. For a rejected
mapping there is one exception: the mutual pairs are dropped (option (b), below).

- **Unusable links** (repair R3, round-1 finding 5): `MULTIPLE_IDENTITY_LINKS`, `LINK_SOURCE_REF_MISMATCH`,
  `LINK_POLICY_MISMATCH` and `LINKED_WITHOUT_ACCEPTED_DECISION`. The position's `ResearcherResolution`
  lists the unused link ID and no decision.
- **Rule F1, a rejected mapping** (repairs R8 and R11; human decision F1; option (b)):
  - Two or more positions of one source record would map to one LINKED researcher. The mapping is rejected
    and never consolidated, and the positions are **not** removed.
  - Each position becomes its own UNLINKED singleton and is an `INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER`
    row. The row's detail names the rejected canonical ID (`rejectedNodeId`).
  - Each position keeps its AUTHORED row and its pairs with **other** positions of the record.
  - **Option (b), "Drop and count it"** (the human, on round-3 finding 2; `run-status.md`). The mutual pairs
    inside one F1 group would be one researcher, so they are resolution self-pairs. Each is dropped and
    counted as `POLICY/RESOLUTION_SELF_PAIR` (`resolutionSelfPairsDropped`), and is never kept as an edge.
    This replaces this document's earlier statement that each F1 pair "is now an ordinary edge" (the R8
    behaviour).
  - The R8 counter `f1RejectedMappingPairs` is **retired**. It counted C(k, 2) would-be pairs, including
    pairs that are never emitted, for example on a work above `maxTeamSize` or without a year (round-3
    finding 6). The dropped pairs are now counted by `resolutionSelfPairsDropped` (repair R11; module
    README, "F1").
- **Node-ID collision, a rejected mapping** (repairs R8 and R11):
  - A LINKED canonical ID can equal the node ID of a singleton. Using it would merge a linked researcher
    into an unrelated singleton.
  - The mapping is rejected the same way. Each LINKED position on that ID keeps its own singleton, AUTHORED
    row and pairs, and gets an `INTEGRITY/NODE_ID_COLLISION` row. The singleton keeps its node.
  - A rejected position and the colliding singleton on ONE record would be one node under the rejected
    mapping. That pair is therefore also dropped and counted as `POLICY/RESOLUTION_SELF_PAIR` (decided in
    R11). Two rejected positions of one record on one ID cannot reach this check, because F1 catches them
    first.
  - The check runs once, after F1. Anything it leaves inconsistent is caught by `RESEARCHER_INVALID`
    (module README).
- **`POLICY/RESOLUTION_SELF_PAIR`** (job 2, counter `resolutionSelfPairsDropped`; repair R11). This is a pair
  whose two positions WOULD be one node under the resolver's mapping. For an F1 or collision position that
  node is the rejected canonical ID; otherwise it is the node actually used. Only pairs actually emitted for
  the record are counted, so not the pairs of a work above `maxTeamSize`. Both positions keep their
  singleton nodes and their other pairs; only the self-pair is dropped (module README).
- **Effect on coauthors (disclosed).** The rejected positions stay separate singletons, so the record's
  other authors count them as separate coauthors. That is an **overstated** `C_r` and `W_r` for those
  coauthors. The run manifest states this with this run's counts (section 11, disclosure 3, and section 12,
  `knownLimitations[1]`; round-3 finding 1).
- **Tests and mutations** (`r11-mutations.out`):
  - "keep-mutual-pairs" fails 5 tests: the two F1 fixtures in `GraphFixturesSpec`, the collision test, and
    the adversarial case-1 and case-2 shapes in `RepairR8Spec`.
  - The earlier R8 mutations "f1-drops-position" and "collision-drops-position" are in `r8-mutations.out`
    (history).
  - The R3 `r:Q` singleton test covers the unusable links.
- **Real data.** The R11 run has no F1, collision or unusable-link row, and `resolutionSelfPairsDropped = 0`.
  So these rules change no output on the sample.

**Rules that remove a position.** A removed position gets no node and no AUTHORED row, and its pairs are
rejected. The record's team size still counts it. These are exactly the rules, from the module README
"Rules that remove a position", checked against the reason codes and their handling in `CanonicalTablesJob`:

| Rule | Category / reason |
|---|---|
| Non-representative record of a merged work | `POLICY/MERGED_WORK_NON_REPRESENTATIVE_RECORD` |
| Duplicate selected work ID (every record sharing the ID is rejected) | `INTEGRITY/DUPLICATE_SELECTED_WORK_ID` |
| Missing, repeated or inconsistent authorship | `INTEGRITY/POSITION_WITHOUT_AUTHORSHIP`, `DUPLICATE_AUTHORSHIP`, `AUTHORSHIP_INCONSISTENT_WITH_WORK` |
| Invalid researcher node (mixed statuses, or an invalid record) | `INTEGRITY/RESEARCHER_INVALID`, then `AUTHORED_DANGLING_RESEARCHER` per AUTHORED row |
| AUTHORED row on a missing work | `INTEGRITY/AUTHORED_DANGLING_WORK` |

Pairs that touch a removed position are `INTEGRITY/PAIR_ENDPOINT_NOT_AUTHORED`, or the merged-work `POLICY`
row. Unusable links and rejected mappings (F1, `NODE_ID_COLLISION`) never remove a position. This replaces
the earlier claim in this document that "only the F1 case and missing or inconsistent authorships remove a
position", which round-2 finding 4 showed to be wrong.

**Other identity rules:**

- The external `canonicalId` of an `UNRESOLVED` or `CONFLICTED` link is never a node ID.
- Entities come from `CanonicalLink` records, never from the connected components of ACCEPTED decisions
  ([`entity-resolution.md`](entity-resolution.md), "Canonical-link contract for Phase 6").

**Resolver member-key join:**

- Mentions are keyed by `Keys.resolverMentionId = StableIds.resolverMemberMentionId(source, sourceRecordId,
  ordinal + 1)`. That is `mentionId(workId(source.id, sourceRecordId), ordinal)`, with a one-based position.
- WORK links are keyed by `StableIds.workId(source.id, sourceRecordId)` (`Keys.resolverWorkMemberId`).
- Both keys normalize the record ID as the resolver does.
- The link's `sourceQualifiedIds` must also contain `<source>:<sourceRecordId>#<position>`. Otherwise the
  link is not used (`LINK_SOURCE_REF_MISMATCH`) and the position stays UNLINKED.
- R11 counters: `identityLinksRead = 464`, `identityLinksOnSelectedPositions = 184`, and
  `positionsWithoutResolverKey = 5` (synthetic ORCID records; `orcid` is a reserved namespace in
  `StableIds.workId`).
- See also [`entity-resolution.md`](entity-resolution.md), "Resolver member-key convention (observed)".

**Works sharing a canonical work.** A `LINKED` WORK link backed by an ACCEPTED work decision sets the
canonical work ID.

- Only the representative record produces AUTHORED rows and pairs: the most authors first, then the
  smallest work ID (`sortBy(w => (-w.authors.size, w.workId))`).
- The other records are dropped as `POLICY/MERGED_WORK_NON_REPRESENTATIVE_RECORD`. This is the reason every
  metric also depends on WORK-link precision (section 11, disclosure 4).
- R11 run: `worksMergedAway = 0`.
- The all-source `works` stream is used only for the endpoint check, for `workIdsInSeveralSourceRecords`
  (40), and for the WORK CONFLICT facts of the known limitations. It is never loaded as a map keyed by work ID
  alone.

**Effect on the R11 run** (canonical-tables counters):

- 220 positions: LINKED 150, UNLINKED 37, UNRESOLVED 33.
- They become 205 nodes: LINKED 135, UNLINKED 37, UNRESOLVED 33, CONFLICT 0.

## 5. Graph analytics: definitions and limitations (jobs 4 to 9)

Sources: module README "Jobs 4 to 9" and "Definitions and limitations"; the scaladoc of `Iterate`,
`ComponentsJob`, `KCoreJob`, `CommunitiesJob`, `BridgesJob`, `SampledBfs` and `TemporalJob`; core
`BridgeRecord` (repair R4).

### 5.1 Window graph and fixed-point loop

The window graph:

- The nodes of a window are the researchers with `P_r >= 1` in it, so isolated researchers are included.
- The adjacency holds each edge in both directions, keyed `((window, u), (v, weight))`.
- All windows are processed together. State is keyed by `(window, researcher)` with the one `RunContext`
  partitioner, so `state.join(adjacency)` is narrow and each round has one message shuffle.

`Iterate.fixedPoint` is used by jobs 4, 6 and 8:

- Each round's state is persisted, reliably checkpointed to `checkpointDir`, and the previous round is then
  unpersisted.
- Changed keys are counted per window.
- A window converges at its first round with no change; that round is its `iterationsRun`.
- At the cap, a window that is still changing has `converged = false` and `iterationsRun = cap`.
- The parameters (name, cap, iterations, convergence, and the seed and sample size when sampling) go into the
  core records and into the run manifest `algorithms` (12 entries on the R11 run).

### 5.2 Components (job 4, `min-label-propagation/1`)

- **Hash-min.** Each node starts with its own ID. Each round, it takes the smallest label among itself and
  its neighbours. At the fixed point, every node holds the smallest member ID of its component. This takes
  at most `diameter + 1` rounds. The cap is `iterations.components` (30 in the sample config).
- **IDs.** `componentId = StableIds.componentId(window, policy, anchor)` (`comp-v1`), where the anchor is the
  smallest member. `edgeCount` counts the edges inside the component.
- **Summary** (`ComponentSummaryRecord`): per window, the researchers, components, singletons, the largest
  component, and `largestComponentFraction = largest / researchers` (`None` when there are no researchers).
- **Cap behaviour.** Components require convergence. A window that does not converge publishes no
  component rows. It is recorded as the invariant failure "components converged within
  iterations.components", and its `ResearcherMetrics` are rejected as `METRICS_WITHOUT_COMPONENT`. Its
  `ComponentSummaryRecord` is still written, with `algorithm.converged = false`.
- **Limitation.** A person split into several unmerged nodes can be spread over several components.

### 5.3 Benchmark paths (job 5, `bounded-bfs/1`)

- **Search.** A bounded BFS runs per configured pair and window, by frontier joins with the adjacency, for at
  most `paths.depthBound` levels (6 in the sample config). Every level is checkpointed.
- **Tie-break.** A newly reached node's parent is its smallest predecessor ID at the previous level
  (`reduceByKey(Iterate.minId)`). A FOUND path is rebuilt by following parents, in at most `depthBound` joins.
- **Statuses** (core `PathStatus`):

  | Status | Meaning |
  |---|---|
  | `FOUND` | the target was reached. The record has `distance` and every hop's edge ID, weight, supporting works and years |
  | `NO_PATH` | the frontier became empty before the target was reached (proved within the window) |
  | `BEYOND_DEPTH_BOUND` | the bound was reached while the frontier was not empty |
  | `ENDPOINT_NOT_IN_GRAPH` | an endpoint is not a node of the window |

- Only configured pairs are searched. There is no all-pairs computation.
- **ID.** `path-v1:hash32("path-evidence/v1", source, target, window, policy, depthBound)`. The query is
  ordered, so this ID is not canonicalized (P6-WO-01 report).

### 5.4 Distance estimates (job 5, `sampled-bfs-distance/1`)

- **Scope.** One `DistanceEstimateRecord` per component of 2 or more members, per window.
- **Sources.** At most `sampling.distanceSampleSize` members per component, chosen by the smallest seeded
  rank `hash32("sample/v1", sampling.distanceSeed, window label, researcher)` (`Iterate.sampleRank`). The
  sample config uses seed 7 and size 16. `exact = true` when every member is a source.
- **Algorithm.** A multi-source BFS with shortest-path counts, capped by `iterations.bfs` (8), with every
  level checkpointed.
- **Outputs:**
  - `averagePathLength`: the mean distance over (source, reached member) pairs.
  - `effectiveDiameter`: the smallest `d` that covers at least 90% of those pairs, with no interpolation
    (`cumulative * 10 >= pairs * 9`).
  - `maxObservedDistance`: a lower bound on the component's diameter.
- **Limitation.** A sampled estimate has no confidence interval.

### 5.5 Communities (job 6, `monotone-label-propagation/1`)

- **Rule.** Weighted synchronous label propagation.
  - Each node sums `jointPublicationCount` per neighbour label and picks the largest sum. Ties go to the
    smallest label.
  - An isolated node keeps its own label.
  - The cap is `iterations.labelPropagation` (20 in the sample config).
- **Monotone rule.** A node moves only to a label smaller than its current one. Labels can only decrease, so
  the run always converges.
- **Why not plain `label-propagation/1`.** Plain synchronous LPA always adopts the best neighbour label. It
  oscillates on bipartite structure, and every isolated coauthor pair is bipartite. `LabelRule.Plain` is kept
  in the code so that a fixture can show this: with cap 5 it ends `converged = false`, recorded in every
  record, while the monotone rule converges in 2 rounds (P6-WO-03 report).
- **ID-order dependence (limitation).** A label can spread only to larger IDs. So communities depend on the
  researcher ID order, and they are a structural summary, not a validated grouping (`CommunitiesJob`
  scaladoc). The reviewer judged the rule an acceptable reading of the work order but not standard LPA; the
  human decides whether to accept it (review round 1, finding 13).
- **Convergence.** A non-converged assignment is published with `converged = false` in every
  `CommunityRecord.algorithm`.
- **IDs.** `communityId = StableIds.communityId(window, policy, algorithm name, anchor)` (`comm-v1`). The hash
  includes the window, so IDs of two windows are never equal and must be matched (section 5.8).
- **Cross-community edges** (`CrossCommunityEdge`) are edges whose endpoints are in different communities.

### 5.6 Bridge measures (job 7, `bridge-measures/1`)

**`ResearcherMetrics.bridgeScore` stores the participation coefficient, with `bridgeAlgorithm =
participation-coefficient/1`. Both fields are absent when the participation coefficient is undefined**
(module README). Sampled betweenness is stored only in `BridgeRecord`.

| Measure | Definition | Limitations |
|---|---|---|
| `degree` | `C_r`, distinct coauthors | inherits resolution splits |
| `crossCommunityDegree` | coauthors in a community other than the researcher's own; exact, given the communities | only as meaningful as the job 6 communities |
| `otherCommunitiesTouched` | distinct other communities among the coauthors; exact, given the communities | as above |
| `participationCoefficient` | `1 - sum_s (k_s / k)^2`, **unweighted**. `k_s` counts the coauthors in community `s`, including the researcher's own; `k = degree`. Since R2 it is computed as `1 - Σk_s² / k²` with integer sums and one division. Bounded by `1 - 1/n` (core validator). **`None` when `degree = 0`: undefined, not 0** | weights are deliberately ignored, so repeated collaboration is invisible. It is 0 whenever every coauthor shares the researcher's community |
| `sampledBetweenness` (optional, `sampled-brandes/1`) | Brandes dependencies from `bridge.sampleSize` sources per window, chosen by a seeded rank on `bridge.randomSeed`. BFS depth is capped by `bridge.maxIterations`, and the total is scaled by `n / k / 2` (undirected; `n` nodes, `k` sources). Exact sums since R2. It runs only when `config-v1` `bridge.algorithm = approxBetweenness`. Sample config: `approxBetweenness`, sample size 64, cap 10, seed 42 | **Exactness:** it equals exact (total, unnormalised) betweenness only when every node of the window is a source and no BFS was truncated (`converged = true`); otherwise it is an estimate. **Error caveat:** the relative sampling error is of order `1 / sqrt(k)` and is not reported per researcher. **Truncation caveat:** a BFS truncated by `bridge.maxIterations` biases it, recorded as `converged = false` |

The exactness wording now agrees across the `BridgesJob` scaladoc (`CommunitiesJob.scala`, repair R2), the
core `BridgeRecord` scaladoc (repair R4), the module README and the R11 manifest `knownLimitations[5]`. The
earlier "never exact" contradiction is gone. Every bridge measure depends on the job 6 communities and on
resolution: a person split into unmerged nodes has their bridge role split too.

### 5.7 K-core (job 8, `k-core-hindex/1`)

- **Definition.** Coreness is the largest `k` such that the researcher is in the window graph's `k`-core,
  counting distinct coauthors and ignoring weights.
- **Algorithm.** This is the distributed h-index iteration (Montresor, De Pellegrini and Miorandi, 2013).
  - Each node starts at its degree.
  - Each round it takes `min(own estimate, h-index of its neighbours' estimates)`.
  - There is one `groupByKey` per round, every round is checkpointed, and the cap is `iterations.kCore` (50).
- **Equivalence to peeling.** This is not literal round-by-round peeling, but its fixed point equals
  sequential peeling. The fixtures compare it with hand peeling, and a mutation that puts the h-index off by
  one fails 3 of 9 tests. On the P6-WO-03 run, a Python peel reproduced every coreness (P6-WO-03 report).
- **Cap behaviour.** A non-converged window publishes no coreness rows, and this is an invariant failure. The
  invariants are "k-core converged within iterations.kCore" and "coreness within `[0, degree]`".
- **Counters** (since R2, review finding F1): the coreness distribution is bucketed as
  `coreness/<window>/<bucket>` with fixed buckets 0, 1, 2, 3-5, 6-10, 11-50 and >50 (`Buckets`, shared with
  the community-size counters). There is also one `maxCoreness/<window>` counter. The key space is therefore
  windows × 7, whatever the graph.

### 5.8 Temporal analysis (job 9, `temporal-changes/1`)

- Job 9 compares **consecutive** windows in configuration order.
- `TemporalChangeRecord`: the features in both windows and the deltas (`to - from`) of `C_r`, `W_r`, `A_r`,
  `M_r`, component size, participation coefficient and coreness. A delta is present only when both sides
  have the value.
- `CommunityMatchRecord`: each community of the later window gets its best predecessor by Jaccard overlap of
  members. Ties go first to the larger shared count, then to the smallest ID. A community with no shared
  member has no predecessor.
- `communityContinued`: the researcher's later community has their earlier community as its predecessor.
- `WindowSummaryRecord`: per-window aggregates. Means are computed with exact sums since R2.
- **Non-comparability.** Community IDs are never equal across windows. Compare them only through
  `community-matches`.
- **Overlapping-window limitation.** Overlapping windows share works, so their changes are not independent.
  The R11 manifest states, from the configured windows, that "The configured windows do not overlap; a work
  counts in at most one window" (`knownLimitations[8]`).

## 6. Semantic summaries (job 10)

Core `SemanticSummary` (`semantic-summary-v1`) records are rendered by versioned, deterministic templates
from computed values and source fields only. **No model is called** (`SemanticSummariesJob` scaladoc: "it
calls no model").

- Every stated value is a `SummaryFact`, and every non-identifier value appears in the text as a whole token.
- `provenance.textHash` hashes the text.
- A record that fails the validator becomes `INTEGRITY/SUMMARY_INVALID`.
- The invariant "every summary passes the semantic-summary validator" has 0 violations on the R11 run.

| Kind | Template | Built from |
|---|---|---|
| `RESEARCHER_PROFILE` | `researcher-profile/1` | `CollaborationStatsRecord`, display name, status, `ResearcherMetrics` |
| `COMMUNITY` | `community/1` | `CommunityRecord`, anchor display name |
| `COLLABORATION_PATH` | `collaboration-path/1` | `PathEvidence` and display names |
| `PAPER_OR_TOPIC` | `paper-or-topic/1` | representative `WorkRecord` and its `Venue` (works only) |

The exact text patterns are in the module README, "Job 10". Known wording defect: `collaboration-path/1`
says "1 joint publications" when the count is one. Fixing it needs `collaboration-path/2`.

**Phase 11 (P11-R1-12): the `RESEARCHER_PROFILE` row.** `researcher-profile/1` now also reads the
researcher's `ResearcherResolution.uncertaintyReasons` (job 10 left-joins them). For a flagged merge only, it
renders the optional clause `, flagged merge CLUSTER_CONTAINS_REJECTED_PAIR` after the status, so the text
reads `(LINKED, flagged merge CLUSTER_CONTAINS_REJECTED_PAIR)` and never a bare `(LINKED)`. It also adds the fact
`mergeUncertainty` (origin `ResearcherResolution.rejectedPairDecisionIds`). Every other profile text is
unchanged, so the template stays at version 1 (section 16.4).

## 7. Export, pass-through tables, load manifest and run manifest (job 11)

### 7.1 Parquet export (29 tables)

- Each record is written with `Contracts.write`, then converted to a row through an explicit schema with
  `option("mode","FAILFAST")`.
- Each table is repartitioned into `partitions.output` tasks, either by its partition columns or by the
  canonical JSON, then sorted within each task.
- Tables are written with `SaveMode.ErrorIfExists`. The job UUID is removed from part names.
- The round trip is checked: the record digest (`RecordDigest`, `msum-v1`) before writing must equal the
  digest read back. That is one invariant per Parquet table.

| Partition columns | Tables |
|---|---|
| `window_label` | `coauthor-edges`, `edge-support`, `collaboration-stats`, `researcher-uncertainty`, `researcher-metrics`, `component-membership`, `components`, `component-summaries`, `path-evidence`, `distance-estimates`, `community-membership`, `communities`, `cross-community-edges`, `bridges`, `coreness`, `window-summaries` |
| `window_pair` | `temporal-changes`, `community-matches` |
| `summary_kind`, `window_label` | `semantic-summaries` |
| `drop_category` | `drop-records` |
| none | `researchers`, `researcher-resolution`, `works`, `work-resolution`, `venues`, `topics`, `institutions`, `authored`, `published-in` |

### 7.2 Pass-through tables (repair R3, round-1 finding 4; byte copies since repair R8, round-2 finding 2)

These tables implement the work-order rule "conflict and unresolved records pass through to separate
outputs, unchanged". They are JSON lines, partitioned by `task`, and listed in run manifest `outputs` (format
`JSON_LINES`) and in the load manifest (target `S3`).

**How they are copied** (since R8; `Export.scala`, module README):

- One executor task per resolver file copies it through the **Hadoop FileSystem API** as raw bytes. It splits
  at `\n` and keeps each line's own ending. Nothing is parsed or re-serialized.
- **Decision tables keep the whole file.** Each copy therefore has the same sha256 as its resolver file.
- **The links table keeps only lines that are non-blank and not LINKED**, byte for byte.
- **Invariant**, one per table: "pass-through <table> files are byte copies of the kept source lines
  (sha256)". It is implemented by `PassThrough.check`, which `PassThrough.write` calls (since R11; the
  `Export.scala` scaladoc and the module README). It counts one violation for each of the following:
  - a copy whose written file's sha256 (read back from the output) differs from the sha256 of its kept
    source bytes, computed while copying;
  - a keep-all copy, that is a decision file, whose sha256 differs from the **source file's sha256 read again
    on the driver**. This is a second, independent read, added in R11;
  - a mismatch between the **number** of non-blank lines read back and the number of kept records. This
    part is a **count check, not a record-by-record comparison**. Record fidelity rests on the byte
    comparisons above.

  This corrects this document's earlier wording, "the lines read back equal the kept records" (round-3
  finding 5). The R11 run has 0 violations.
- **Counters:** `passThrough/<table>/task=<TASK>/sourceLines` and `.../keptRecords` (job `export`).
- Before R8, the invariant compared parsed JSON (`RecordDigest`), not bytes. Line endings were normalized and
  blank lines were dropped, so "byte for byte" was not true then (round-2 finding 2).
- **Tests** (`RepairR8Spec`):
  - An end-to-end test copies a CRLF file with a blank line, reversed key order and extra spaces, and
    expects equal bytes.
  - A test calls `PassThrough.check` directly. It expects one violation for a re-serialized copy, one for a
    changed source, and one for a count mismatch.
  - In `r11-mutations.out` the "passthrough-reserialize" mutation fails both tests, and
    "check-no-source-read" fails the `PassThrough.check` test. This re-runs the R8 mutation against the
    current file (round-3 finding 3).

| Table | Content | Schema | R11 counters (`sourceLines` / `keptRecords`), identity; work |
|---|---|---|---|
| `resolution-unresolved-decisions` | every UNRESOLVED decision file, both tasks | `resolution-decision-v1` | 123 / 123; 3 / 3 (126 records) |
| `resolution-conflict-decisions` | every CONFLICT decision file, both tasks | `resolution-decision-v1` | 5 / 5; 25 / 25 (30 records) |
| `resolution-non-linked-links` | the non-blank lines with `linkStatus != LINKED` of each links file | `canonical-link-v1` | 464 / 57; 130 / 18 (75 records) |

**Phase 11 (P11-REPAIR-09): the label of `resolution-non-linked-links`.** The `canonical-link-v1` in the table
above is the R11 label. It is history and still the label for those resolver files. Since `canonical-link-v2`
became core's current version (P11-REPAIR-04), this table's label is the version of the records it copies,
not the reader's current version. Copied records of two versions refuse the run. The rule and its counters
are in section 16.2.

`documentation-engineer` checked the R11 copies against the resolver files at the byte level (section 14.4):

- each of the 4 decision copies has the sha256 of its resolver file;
- each links copy has the sha256 of the kept source lines.

The 3 pass-through tables have the same `recordDigest` and `contentHash` in R3, R8 and R11. The real
resolver files use `\n` and contain no blank lines (repair R8).

### 7.3 Load manifest (`_load-manifest.json`, `load-manifest-v1`)

**This target mapping is spark-engineer's proposal. `storage-engineer` may refine it in Phase 7**
(P6-WO-04 assumption 2; module README). The R11 load manifest has 50 entries. Their targets, names, partition
columns and counts are the same as in R3 and R8:

| Target | Entries (R11 record counts) |
|---|---|
| `NEPTUNE` (8) | vertices `Researcher` 205, `Work` 86, `Venue` 33, `Topic` 101, `Institution` 239; edges `AUTHORED` 220, `PUBLISHED_IN` 68, `COAUTHORED_WITH` 360 (per `window_label`) |
| `DYNAMODB` (9) | `researcher-metrics` 207, `researcher-resolution` 205, `researcher-uncertainty` 207, `component-membership` 207, `community-membership` 207, `bridges` 207, `coreness` 207, `path-evidence` 9, `edge-support` 370 |
| `S3_VECTORS` (1) | `semantic-summaries` 368 |
| `S3` (32) | all 32 tables, including the three pass-through tables (format `JSON_LINES`) |

### 7.4 Run manifest (`_run-manifest.json`, `spark-run-manifest-v1`)

R11 run manifest, `run-9e35908d2405e70f02d7e11b7fb56137`. This is the same run ID and `configHash` as R8,
because R11 changed no input or configuration.

- `runId` and `provenance.runId` both equal the directory name.
- **`configHash`** is `sha256:8cca54b54397b3deb34ce06f2fa4e71bec3982df7e498fa5e0207a985b6764b3`.
- **What the configuration digest covers** (`Pipeline.configDigest`, `AnalyticsRunner.configExtras`):
  - `config-v1` `graph`;
  - the Spark settings;
  - the extras `bridge` (the whole block) and `entityResolution.policyVersion`, since R3.
- **What it excludes: `checkpointDir`** (since R8, round-2 finding 3).
  - It is a scratch location for iterative state and changes no output, so its value is replaced by the
    fixed placeholder `UnhashedCheckpointDir` before hashing.
  - Runs that differ only in `checkpointDir` therefore share the run ID and `configHash`.
  - The directory is still recorded as the manifest input `spark-checkpoint-dir` (path `target/spark-checkpoints`,
    with a content hash). It is also part of the hashed `spark-analytics-config-v1` document input.
- **Tests.** Two `RepairR3Spec` tests cover the digest:
  - an end-to-end test through `AnalyticsRunner.execute` with one shared `checkpointDir`, where only
    `bridge.randomSeed` or `bridge.sampleSize` changes;
  - a test that runs differing only in `checkpointDir` share the run ID.

  They fail under the mutations "configExtras-no-bridge" and "checkpoint-hashed" (`r8-mutations.out`,
  history; R11 did not change this code).
- **Run-ID history:** R3 `run-faea26b8…` / `sha256:24df3187…`; R2 and P6-WO-04 `run-7a0477f6…` /
  `sha256:7380bf9c…`.
- 15 `inputs`: 7 Hadoop streams, the Hadoop manifest, identity links (464), work links (130), decisions
  (651), the resolver manifest, both configuration documents, and `spark-checkpoint-dir`.
- 15 `ruleVersions`.
- `windows`: 1960-1995, 1996-2009 and 2010-2029.
- `seeds`: `sampling.distanceSeed = 7`, `bridge.randomSeed = 42`.
- `driverRowLimit`: 1000.
- 32 `outputs`, 13 `jobs`, 12 `algorithms`.
- 57 `invariantsChecked`, 0 `invariantFailures`.
- 297 `driverActions` (R8 had 298).
- The four `disclosures` (section 11; 18 `metricSupport` entries) and 9 `knownLimitations` (section 12).
- **Preflight** (repair R2): `Preflight.check` validates the run and load manifests (with counts 0) before
  any table is written. An invalid disclosure therefore refuses the run without creating a run directory.

**Sidecars** (not core contracts):

- `_table-digests.json`: `recordCount`, `recordDigest` and `contentHash` per table.
- `_spark-metrics.json`: a `SparkListener` capture per job group and stage, with `complete = true`. Its
  `outputFiles` map (renamed from `outputPartitions` in R3, round-1 finding 11) reports the data files
  actually written per table. Examples: `semantic-summaries` 10, `coauthor-edges` 3, `authored` 1, and 0 for
  the two empty tables. The R11 map equals the R8 and R3 maps.
- `_lineage/<table>.txt`: the RDD lineage, which is the stage DAG with `ShuffledRDD` and `CoGroupedRDD`
  boundaries. Copies with 32 files each are kept in `verification/p6-wo-09-gate-r3-run-manifests/_lineage/`
  (the round-3 gate replay of the R8 tree) and in `verification/r3-run-manifests/_lineage/` (history;
  round-1 finding 12). The R11 run directory under `target/phase6/spark-r11/` also has 32 `_lineage` files,
  but the copy in `verification/r11-run-manifests/` holds only the four sidecars.

## 8. Partitioning, shuffles and driver actions

The authoritative per-stage tables are in [`modules/spark/README.md`](../modules/spark/README.md). This
section is a digest.

**Partitioner.** Every keyed shuffle names the one partitioner, `HashPartitioner(partitions.graph)` from
`spark-analytics-config-v1`. The sample config sets `partitions { graph = 4, output = 1, shuffle = 4 }`.

**Session settings** (corrected after review finding 11):

- `spark.sql.shuffle.partitions` is set to `partitions.shuffle` at run time, and it governs the Spark SQL
  export (`LocalRun.scala`, `spark.conf.set`).
- `spark.default.parallelism` is **not** set from the configuration. `LocalRun` creates its session through
  `SparkSessions.local(..., 4)` before the configuration is read, so locally it is 4.
- `SparkAnalyticsMain` takes whatever `spark-submit` gives.
- No graph job depends on `spark.default.parallelism`, because every keyed shuffle names the partitioner.
  Only small bounded counter reductions use the default (module README, "Partitioning and shuffle
  boundaries").

**Joins, persistence and checkpoints.**

- All joins are RDD shuffle joins (`cogroup`), with no broadcast.
- `MEMORY_AND_DISK` persistence is used for RDDs that are read more than once.
- The fixed-point loops unpersist each previous round. `Ledger` unpersists only what it persisted. Other
  persisted RDDs live until the session ends (repair R2, documentation item 4).
- Jobs 1 to 3 are not checkpointed. Every round or level of jobs 4 to 8 is reliably checkpointed to
  `checkpointDir`; for the local run that is `modules/spark/target/spark-checkpoints` (P6-WO-03 RISKS 4).

| Job | Partition keys | Shuffle boundaries |
|---|---|---|
| Read inputs | none | one `distinct` of identity-link policy versions |
| 1 Canonical tables | work ID; (work ID, source, source record ID); decision ID, link ID; resolver record key; canonical work ID; resolver member ID; (work ID, node ID); node ID; mention ID; researcher ID; venue, topic and institution ID | 15 stages (1.1 to 1.15) |
| 2 Coauthor graph | work ID; (researcherA, researcherB, window index) | `cogroup` per work; `aggregateByKey` per pair and window |
| 3 Statistics | researcher ID; (researcher ID, window index) | `join` twice, `aggregateByKey`, `reduceByKey`; 3.5 is narrow |
| 4 Components | (window, node) | `union` + `reduceByKey` per round |
| 5 Paths | (window, node); (query, node) | `frontier.join(adjacency)`, `reduceByKey`, `subtractByKey` per level |
| 5 Distances | (window, node); (window, source, node) | `join(adjacency)`, `reduceByKey`, `subtractByKey` per level |
| 6 Communities | ((window, node), label); (window, node) | two `reduceByKey` per round |
| 7 Bridges | (window, neighbour); (window, node, community); (window, node) | `join`, `reduceByKey`, `groupByKey`; betweenness adds a BFS and one backward step per level |
| 8 K-core | (window, node) | `join` + `groupByKey` per round |
| 9 Temporal | (window, researcher); researcher; community pair; (window pair, researcher) | `leftOuterJoin`s, a self-join, `reduceByKey`, `fullOuterJoin` |
| 10 Summaries | (researcher, window label); researcher; anchor; path ID; work ID; venue ID | `leftOuterJoin`, `join`, `groupByKey` |
| 11 Export | partition columns or canonical JSON | one `repartition` per Parquet table |

**Measured stage metrics** (R11 `_spark-metrics.json` `groups`, 717 stages; R8 had 718). Byte counts depend on the
execution and are not part of the logical output.

| Spark job group | Stages | Tasks | Input records | Shuffle read records | Shuffle write bytes |
|---|---:|---:|---:|---:|---:|
| read-inputs | 22 | 124 | 6818 | 24 | 2432 |
| canonical-tables | 91 | 382 | 8740 | 11569 | 1513593 |
| coauthor-graph | 35 | 132 | 6490 | 2750 | 221601 |
| collaboration-stats | 29 | 104 | 3445 | 2374 | 248453 |
| components | 37 | 140 | 5100 | 3599 | 162146 |
| paths | 84 | 325 | 16564 | 6401 | 320634 |
| communities | 37 | 136 | 5841 | 3560 | 300835 |
| bridges | 57 | 204 | 13638 | 4575 | 249293 |
| k-core | 26 | 88 | 5283 | 1710 | 45214 |
| researcher-metrics | 11 | 40 | 1035 | 2343 | 109178 |
| temporal | 30 | 104 | 2006 | 2309 | 222008 |
| semantic-summaries | 24 | 138 | 2393 | 1689 | 349582 |
| export | 232 | 835 | 20731 | 9651 | 1335916 |
| none | 2 | 8 | 464 | 4 | 292 |

**Driver actions: the count-then-take rule** (repair R2).

- Only `Ledger` returns data to the driver.
- `countByKey` and `takeAll` share `boundedTake`. It first runs a COUNT and refuses when the count exceeds
  `driverRowLimit`. Only then does it run `take(driverRowLimit)`. So at most `driverRowLimit` rows reach the
  driver, and the recorded `maxRows` is never above the limit.
- Nothing collects a node, edge, authorship or pair table.
- On the R11 run, `driverActions` holds **297** actions: 185 COUNT and 112 TAKE.
- Their `maxRows` values are 1 (246 actions), 2 (4 actions) and 1000 (47 actions). The largest is 1000, which
  equals `driverRowLimit`.
- R11 has one action fewer than R8, a canonical-tables TAKE. Repair R11 removed the F1 pair-count reduce
  ("pairs between positions of one F1 group") together with `f1RejectedMappingPairs`. R8 had added one
  bounded `takeOrdered`, which collects the pass-through copy results (repair R8).

| Job | COUNT | TAKE | Job | COUNT | TAKE |
|---|---:|---:|---|---:|---:|
| read-inputs | 13 | 4 | communities | 9 | 4 |
| canonical-tables | 35 | 4 | bridges | 15 | 6 |
| coauthor-graph | 16 | 3 | k-core | 8 | 4 |
| collaboration-stats | 10 | 3 | researcher-metrics | 3 | 1 |
| components | 9 | 4 | temporal | 5 | 4 |
| paths | 22 | 8 | semantic-summaries | 4 | 2 |
| export | 30 | 64 | run-facts | 6 | 1 |

History: P6-WO-04 recorded 229 actions, R2 275, R3 297 and R8 298.

## 9. Determinism and run identity

- **Run ID.** It is `StableIds.runId("spark-analytics", "spark-analytics/1", inputDigest, configDigest,
  attempt)`.
  - The config digest covers `bridge` and `entityResolution.policyVersion` (since R3).
  - It excludes `checkpointDir` (since R8; section 7.4).
  - The same inputs and logical configuration give the same run ID. For example, the superseded `spark-r3`
    run, `spark-r3b`, and the round-2 gate replay `spark-gate-r2` all share `run-faea26b8…` on the R3 tree
    (repair R3; round-2 gate record).
- **`recordDigest` is the comparison key.** `contentHash` (`ContentHash.ofFiles` over Parquet bytes) is not
  reproducible across JVMs, because parquet-mr writes each column chunk's encoding list in an order that
  varies between JVMs. Within one JVM (the `ExportSpec` double run) the bytes are identical. The
  pass-through tables are raw byte copies, so their `contentHash` is stable (equal in R3, R8 and R11).
- **Determinism double runs:**
  - **Round-2 gate, R3 tree (history).** The orchestrator replayed the documented LocalRun into
    `target/phase6/spark-gate-r2`. The replay exited 0 with the same run ID and `configHash` as R3, and its
    `_table-digests.json` equals `r3-run-manifests/_table-digests.json` once `contentHash` is ignored
    (`p6-wo-09-gate-round2.md`). The round-2 reviewer compared all 32 `recordDigest`s and found them equal.
    `documentation-engineer` repeated the comparison in section 14.3: `True`.
  - **P6-WO-04 run 1 against run 2** (history): all 29 tables are equal once `contentHash` is ignored.
  - **Round-3 gate, R8 tree.** The orchestrator replayed the documented LocalRun into
    `target/phase6/spark-gate-r3`. It printed `EXIT(replay) 0` with the R8 run ID and `configHash`, and
    `DIGESTS_EQUAL_IGNORING_CONTENTHASH True` against `r8-run-manifests/_table-digests.json`
    (`p6-wo-09-orchestrator-gate-round3.log`, line 1422; `p6-wo-09-gate-round3.md`). This corrects the
    earlier statement in this document that no R8 double run was recorded (round-3 finding 6).
    `documentation-engineer` repeated the digest comparison in section 14.3.
  - **R11 tree.** This tree has a new rule (option (b)) but the same outputs on the sample. Its determinism
    replay belongs to the round-4 gate record
    ([`p6-wo-09-gate-round4.md`](agent-runs/phase-06/verification/p6-wo-09-gate-round4.md)).
- **R11 against R8:** the same run ID and `configHash`. All 32 record counts and all 32 `recordDigest`s are
  equal (section 14.3), so R11 changed no table on the sample. `contentHash` is equal only for the 3
  pass-through tables and the 2 empty tables, because Parquet bytes differ across JVMs. Only the disclosure
  and limitation texts changed (section 11).
- **R8 against R3** (history):
  - All 32 record counts are equal (section 14.3).
  - 9 `recordDigest`s are equal: `works`, `venues`, `topics`, `institutions`, `cross-community-edges`,
    `drop-records`, and the 3 pass-through tables.
  - The other 23 differ only because the new run ID is in each record's provenance.
  - spark-engineer's pyarrow row diff with the run ID masked found every table row-equal (repair R8). That
    row diff was **not** replayed by `documentation-engineer`.
- **Partition and order independence.** The reviewer calls the partition-equality tests meaningful at 1/3/8
  and 1/5/7 partitions (round-1 review, "Verified correct"). Repair R2 adds `ExactSum` (exact `BigDecimal`
  sums with one rounding), an exact-sum test over 200 permutations, an integer participation coefficient,
  and exact betweenness sums.

## 10. Results on the real sample (R11 run)

Run `run-9e35908d2405e70f02d7e11b7fb56137` (`target/phase6/spark-r11`), `local[4]`, shuffle partitions 4, exit
`[success]` (`r11-real-run.log`). Inputs: Hadoop
`run-b0a79192d40ed5333bdd078e11be8650` and resolver `run-0109b636da94fba846cb97d3dc893c64`, with 86 selected
works. Unless stated otherwise, every value comes from the R11 run manifest (`jobs[*].counters`,
`algorithms`, `outputs`). I compared the manifests with `python3 -I`:
- Against R8: every job counter, algorithm entry, output count and pass-through counter is the same, except
  that `f1RejectedMappingPairs` (0 in R8) is retired.
- Against R3: the same, except for the counters added in R8.

**Read this first.** On this 86-work sample:

- **Communities equal components in every window, and there are 0 cross-community edges** (counters, and
  `knownLimitations[4]`: "communities equal components in 3 of 3 window(s)"). So the participation
  coefficient is 0 wherever it is defined, and the community and bridge results add little beyond
  connectivity.
- **The temporal results rest on one researcher per window pair** (`researchers/<pair>/both = 1` for both
  pairs).

Community, bridge and temporal behaviour is therefore shown mainly on the hand-checkable fixtures in
`AnalyticsFixturesSpec` (P6-WO-03 report), for example:

- two cliques joined by a bridge researcher X: participation coefficient 0.5 for X and 4/9 for E, F and G;
  betweenness of X is 9;
- a star: betweenness of the centre is 6, and the mean distance is 1.6;
- plain label propagation oscillating until it hits its cap;
- a Jaccard 2/3 community match.

| Window | Researchers (`P_r >= 1`) | Edges | Components | Singletons | Largest | Largest fraction (derived) | Communities | Max coreness |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 1960-1995 | 27 | 36 | 10 | 1 | 7 | 0.259 (7/27) | 10 | 6 |
| 1996-2009 | 63 | 88 | 20 | 5 | 8 | 0.127 (8/63) | 20 | 4 |
| 2010-2029 | 117 | 236 | 36 | 12 | 9 | 0.077 (9/117) | 36 | 8 |
| Total | 207 rows | 360 | 66 | 18 | | | 66 | |

Counter sources for the table: researchers from `collaboration-stats` `researchers/<w>`; edges from
`coauthor-graph` `edges/<w>`; components, singletons and the largest component from `components`;
communities from `communities`; max coreness from `k-core` `maxCoreness/<w>`. The fractions agree with the
recorded `largestComponentFraction` values (0.2593, 0.1270, 0.0769), which `documentation-engineer` read
from the P6-WO-04 tree replay (`p6-wo-08-replay-tabledump.log`; history, same rows per the R3 and R8 row
diffs and the equal R11 digests).

**Convergence.** Every algorithm converged in every window (`algorithms`). Iterations per window, in the
order 1960-1995, 1996-2009, 2010-2029:

- components: 2, 2, 2 (cap 30);
- communities: 2, 2, 2 (cap 20);
- k-core: 1, 2, 1 (cap 50);
- sampled-betweenness BFS: 2, 3, 2 (cap 10);
- distance BFS levels: 2, 3, 2.

**Coreness buckets** (bucket: count, `k-core` counters):

| Window | Distribution |
|---|---|
| 1960-1995 | 0:1, 1:12, 2:3, 3-5:4, 6-10:7 |
| 1996-2009 | 0:5, 1:12, 2:14, 3-5:32 |
| 2010-2029 | 0:12, 1:14, 2:12, 3-5:40, 6-10:39 |

**Community sizes** (bucket: count):

| Window | Distribution |
|---|---|
| 1960-1995 | 1:1, 2:6, 3-5:2, 6-10:1 |
| 1996-2009 | 1:5, 2:6, 3-5:5, 6-10:4 |
| 2010-2029 | 1:12, 2:7, 3-5:9, 6-10:8 |

**Sampled betweenness.** The sources used per window were 27, 63 and 64 (`betweennessSources`).
**Derived:** with a sample size of 64, every node was a source in 1960-1995 and in 1996-2009, and every BFS
converged, so those values are exact betweenness (section 5.6). In 2010-2029, 64 of 117 nodes were sources,
so that window's values are estimates.

**Paths.** There are 9 `path-evidence` rows (3 pairs × 3 windows). Counters: 2 FOUND, 1 NO_PATH,
6 ENDPOINT_NOT_IN_GRAPH.

- In 1996-2009, the distance-2 pair (`scid-v1:b97f9f06…` to `scid-v1:f0ba2cb1…`) is FOUND at distance 2.
  The ORCID pair (`orcid:0000-0001-5024-6613` to `orcid:0000-0001-6190-8707`) is FOUND at distance 1.
  Borriello to Chang (`openalex:A5104065501` to `orcid:0000-0002-0564-5719`) is NO_PATH. Sources: module
  README, and the earlier replay of the P6-WO-04 tree.
- The FOUND distance-2 path runs through both records of one WORK CONFLICT pair. The R11 manifest states this
  from the data (`knownLimitations[0]`, path `path-v1:d788c9a005d86954b27ce0ca6134a615`).
- The earlier replay showed the hops: `doi:10.1109/dac.2005.193824`, then `doi:10.1145/1065579.1065662`,
  each with weight 1 in 2005. Those are the IEEE and ACM records of what spark-engineer identified as one
  paper. So the path shows the path machinery, not a two-step collaboration (repair R2, item 3). Whether its
  two singleton endpoints are one person is not established.

**Distance estimates.** There are 48 rows. **Derived:** 66 components minus 18 singletons = 48. From the R11
manifest `knownLimitations[6]`: "0 of 48 component estimate(s) come from a sample of sources", so all 48
are exact. Values from the earlier replay of the P6-WO-04 tree (history):

| Window | Maximum `averagePathLength` | Maximum `effectiveDiameter` | Maximum `maxObservedDistance` |
|---|---:|---:|---:|
| 1960-1995 | 1.0 | 1 | 1 |
| 1996-2009 | 1.4286 | 2 | 2 |
| 2010-2029 | 1.0 | 1 | 1 |

**Window-summary means** (history, same source). The means of `C_r`, `A_r` and `M_r` are:

| Window | Mean `C_r` | Mean `A_r` | Mean `M_r` |
|---|---:|---:|---:|
| 1960-1995 | 2.6667 | 2.6667 | 2.6667 |
| 1996-2009 | 2.7937 | 2.4603 | 2.4603 |
| 2010-2029 | 4.0342 | 4.0342 | 4.0342 |

The mean participation coefficient is 0.0 in every window, and no researcher has a cross-community coauthor.

**Temporal.**

| Window pair | In both windows | Left | Entered |
|---|---:|---:|---:|
| 1960-1995 to 1996-2009 | 1 | 26 | 62 |
| 1996-2009 to 2010-2029 | 1 | 62 | 116 |

This gives 268 `temporal-changes` rows (**derived:** 89 + 179) and 2 `community-matches`, and
`communityContinued = true` for both multi-window researchers.

**Edges and support.** Edges per window are 36, 88 and 236; support rows are 36, 98 and 236. **Derived:**
only 1996-2009 has more support rows than edges, by 10. That matches `knownLimitations[0]`: "10 coauthor
edge(s) rest on both records of such a CONFLICT pair".

**Other counts.**

- 205 researchers, 220 AUTHORED rows, 86 works, 68 PUBLISHED_IN rows, 207 `researcher-metrics` rows.
- 368 summaries: 207 profiles, 66 communities, 9 paths, 86 works.
- 0 drop records.
- Pass-through tables: 126, 30 and 75 rows.
- 57 invariants with 0 failures; `resolutionSelfPairsDropped` = 0.
- Uncertain-coauthor rows per window: 14, 30 and 19.

The windows and benchmark pairs were chosen in P6-WO-04 so that the temporal comparison has something to
compare; with decade windows, nobody fell in two consecutive windows (P6-WO-04 decision 9).

## 11. Uncertainty disclosures (R11 run manifest)

These are the four disclosures the Phase 5 handoff requires
([`handoff-phase6.md`](agent-runs/phase-05/handoff-phase6.md), section 4). Since repair R3 (review finding
2), they are **derived from the data**: thresholds and policies come from the resolver run manifest
`policies`, and the PROBABILISTIC counts come from the `decisionPaths` counters. No sample-specific text is
built in. The values below are from `disclosures` in `r11-run-manifests/_run-manifest.json`. A `python3 -I`
comparison with R8 shows the following:
- disclosures 1 and 2 are unchanged;
- disclosure 3 changed in R11 (round-3 finding 1);
- in disclosure 4, only the `T_r` and `M_r` statements changed in R11 (round-3 finding 4).

Note that the
sample `config-v1` sets `entityResolution.acceptThreshold = 0.93` and `rejectThreshold = 0.35`
(`local-sample-application.conf`). Those are **not** the thresholds the resolver run used, and they are not
disclosed.

1. **Threshold sensitivity** (`thresholdSensitivity`, verbatim): "Results depend on the entity-resolution
   policies and thresholds of the resolver run that produced the inputs (source:
   …/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64/manifest.json policies):
   RESEARCHER_IDENTITY: policy researcher-identity-policy/2, status UNCALIBRATED, accept threshold 0.8,
   reject threshold 0.3; WORK: policy work-policy/2, status UNCALIBRATED, accept threshold 0.8, reject
   threshold 0.3. In the decisions read: RESEARCHER_IDENTITY: 0 of 123 PROBABILISTIC decisions accepted;
   WORK: 0 of 3 PROBABILISTIC decisions accepted. A different threshold would change which positions merge
   and therefore every graph metric." The resolver manifest's `policies` hold exactly these thresholds
   (section 14.5). The `decisionPaths` counters show `PROBABILISTIC/UNRESOLVED` at 123 (identity) and 3
   (work), and no PROBABILISTIC ACCEPTED key.

2. **Unresolved and conflict rates, both tasks, with denominators** (`resolutionRates`, 5 entries, all with
   `noDecisions = false`):

   | Task | Scope | Denominator | Unresolved | Conflict |
   |---|---|---:|---|---|
   | RESEARCHER_IDENTITY | resolver manifest counters | 516 | 123 (0.2384) | 5 (0.0097) |
   | WORK | resolver manifest counters | 135 | 3 (0.0222) | 25 (0.1852) |
   | RESEARCHER_IDENTITY | decisions read | 516 | 123 (0.2384) | 5 (0.0097) |
   | WORK | decisions read | 135 | 3 (0.0222) | 25 (0.1852) |
   | RESEARCHER_IDENTITY | graph positions (selected works, AUTHORED rows) | 220 | 33 (0.15) | 0 (0) |

   The rates are rounded to four decimals here.

   > **Never read a `noDecisions` rate as 0%.** When a task has no decisions in a scope, the entry has
   > `denominator = 0`, `noDecisions = true`, both counts 0, and both rates 0.0. Those zeros are
   > **placeholders, not measured rates** (0/0 is undefined). Check `noDecisions` (or `denominator`) before
   > quoting a rate, and report "no decisions", never "0%" (core `ResolutionRate` scaladoc, repair R1;
   > `RepairR2Spec`). The R11 run has no such entry.

   These are decision counts over queue pairs. The Phase 5 gold-set rates use labelled pairs as their
   denominator and are not in the run manifest
   ([`evaluation-summary.md`](agent-runs/phase-05/evaluation-summary.md), section 2):

   | Partition / task | Unresolved | Conflict |
   |---|---|---|
   | CALIBRATION / RESEARCHER_IDENTITY | 0.4159 (89/214) | 0.014 (3/214) |
   | CALIBRATION / WORK | 0.0652 (3/46) | 0.4783 (22/46) |
   | HELD_OUT / RESEARCHER_IDENTITY | 0.2222 (4/18) | 0 (0/18) |
   | HELD_OUT / WORK | 0 (0/5) | 0.6 (3/5) |

3. **Inherited uncertainty, in both directions** (`inheritedUncertainty`, verbatim; repair R11 for round-3
   finding 1). **Historical: this is the R11 run's text.** Since P11-REPAIR-12 the code writes a longer
   text. It names flagged merges and counts their LINKED positions as uncertain. Section 16.4 quotes it from
   the Phase 11 sample run. The R11 text: "Graph metrics inherit the uncertainty of entity resolution in BOTH directions. UNLINKED,
   UNRESOLVED and CONFLICT positions stay unmerged singleton nodes, so one person can appear as several nodes:
   that person's own C_r, W_r, components, communities, paths, bridges and coreness can be split or
   understated, AND each coauthor of that person sees several coauthor nodes for one person, which OVERSTATES
   the coauthor's C_r and W_r (and can add edges and paths between nodes of one person). In this run 70 of 220
   graph positions are not LINKED (UNLINKED 37, UNRESOLVED 33, CONFLICT 0). Rejected mappings: 0 position(s)
   had their identity mapping rejected because it put two positions of one record on one researcher (F1,
   INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER) and 0 because their canonical ID equals a singleton's node
   ID (INTEGRITY/NODE_ID_COLLISION); they stay separate UNLINKED singletons, so the record's other authors
   count them as separate coauthors (an OVERSTATED C_r and W_r for those coauthors), and 0 mutual pair(s)
   between positions that would be one researcher were dropped and counted as POLICY/RESOLUTION_SELF_PAIR,
   never kept as edges. The researcher-uncertainty table states, per researcher and window, the share of C_r
   and W_r resting on such coauthors."

   **What changed in R11.** Before R11 this disclosure named only one direction: "split or understated". It
   now also states that each coauthor of an unmerged person sees several coauthor nodes for one person, which
   **overstates** that coauthor's `C_r` and `W_r`. It also gives this run's rejected-mapping counts. The
   counts are read from the ledger, not written as literals: F1 rows, `NODE_ID_COLLISION` rows, and the
   `RESOLUTION_SELF_PAIR` drops. All three are 0 on the sample. `RepairR11Spec` asserts both texts and the
   counts, and fails under the mutations "disclosure-one-direction" and "limitation-one-direction"
   (`r11-mutations.out`).

   Example: the `GraphFixturesSpec` test "F1 (R8, R11)". Work f1 (2001) has authors A, A, D and work f2
   (2002) has A, D.
   - The test expects `INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER` 2 and `POLICY/RESOLUTION_SELF_PAIR` 1.
     The mutual A-A pair is dropped.
   - The edges are `A-D`, `A@f1#0-D` and `A@f1#1-D`.
   - D has `C_r = 3` and `W_r = 3`. Under the resolver's reading, D has one coauthor A, so the test's own
     comment says that `C = 3` "OVERSTATES D's breadth (disclosed)".

4. **Supporting partition per metric** (`metricSupport`, **18 entries**; repair R3 for round-1 finding 3,
   then repair R8 for round-2 finding 1). **Every entry names both CALIBRATION partitions:**
   `CALIBRATION / RESEARCHER_IDENTITY; CALIBRATION / WORK`. The list comes from `MetricPartitions.Metrics`.

   | # | Metric | Supporting partitions |
   |---:|---|---|
   | 1 | `publicationCount` (P) | CALIBRATION / RESEARCHER_IDENTITY; CALIBRATION / WORK |
   | 2 | `distinctCoauthorCount` (C) | both |
   | 3 | `totalCoauthorOccurrences` (T) | both |
   | 4 | `averageCoauthorsPerPaper` (A) | both |
   | 5 | `maximumCoauthorsOnOnePaper` (M) | both |
   | 6 | `weightedDegree` (W) | both |
   | 7 | `jointPublicationCount` | both |
   | 8 | `componentId` | both |
   | 9 | `componentSize` | both |
   | 10 | `communityId` | both |
   | 11 | `communitySize` | both |
   | 12 | `crossCommunityDegree` | both |
   | 13 | `participationCoefficient` | both |
   | 14 | `sampledBetweenness` | both |
   | 15 | `coreness` | both |
   | 16 | `pathDistance` | both |
   | 17 | `distanceEstimate` | both |
   | 18 | `temporalChange` | both |

   **Statement format.** Each statement begins "Rests on accepted links whose precision is measured only on
   the CALIBRATION / RESEARCHER_IDENTITY; CALIBRATION / WORK partition(s) of the Phase 5 evaluation; the
   measured value is not an input of this run (labelsRead=false in …/manifest.json)". The resolver manifest
   has `labelsRead: false` (section 14.5).

   **Why WORK matters for every metric.** Each statement then gives a metric-specific clause and ends with
   the reason, verbatim: "Accepted WORK links choose the representative record of a merged work; positions on
   the other records get no node and their pairs are excluded, so this metric also depends on work-link
   precision." The same mechanism is the merged-work rule in section 4.

   **Why identity matters.** Every metric is computed per canonical researcher node, or on the graph of such
   nodes, so accepted identity links decide which positions are merged. On this sample, 150 LINKED positions
   merged into 135 nodes.

   **`T_r` and `M_r` wording** (repair R11, round-3 finding 4). The two statements now read, verbatim
   after the common prefix:
   - `T_r`: "T_r sums the coauthors per paper (team size - 1) over the representative works of a canonical
     researcher."
   - `M_r`: "M_r maximises the coauthors per paper (team size - 1) over the representative works of a
     canonical researcher."

   Both statements then carry the WORK reason. This matches the coauthor convention in section 3. Before
   R11 the two said "sums team sizes" and "maximises team sizes". `RepairR11Spec` fails under the mutation
   "team-sizes" (`r11-mutations.out`).

   **History.** In R3 there were 13 entries. `distinctCoauthorCount` and the six structural metrics named
   only the identity partition, which round-2 finding 1 found wrong. R8 adds `componentSize`,
   `communitySize`, `crossCommunityDegree`, `distanceEstimate` and `temporalChange`. The new `RepairR3Spec`
   test requires both partitions for exactly these 18 metrics, with the WORK wording. It fails under the
   mutation "metric-identity-only" (`r8-mutations.out`).

   **Precision values for reference.** The Phase 5 calibration precision was RESEARCHER_IDENTITY 1.0
   (103/103) and WORK 1.0 (18/18). HELD_OUT precision is not informative: identity has no NON_MATCH label,
   and the one work negative was decided CONFLICT (evaluation summary, sections 2 and 7.1). The run manifest
   states no precision value.

**Known undercounts and the known overcount.** These are in `knownLimitations`, quoted in section 12:

- Missed work merges (entry 0). Two records of one paper raised as CONFLICT stay two works. That is an
  undercount of merges, and its effect on the graph is an **overcount** of joint publications and `P_r`. On
  the R11 run, 10 coauthor edges rest on both records of such a pair. By the definitions in section 3, the
  double count also reaches `W_r` and `T_r` of those endpoints (derived, not measured).
- Unmerged identities (entry 1). They can understate `C_r` and `W_r`. In Phase 5, cause B (14 misses) was
  same-paper, same-position names that are not exact or are initials only; it was inferred from outcomes
  (evaluation summary, section 6).
- Links on non-selected records never become nodes (entry 2).
- Works without a year, or outside every window, are excluded (entry 3).
- Independent check from an earlier tree (history, section 14.2): on the P6-WO-02 output, 10 edges have
  weight 2, over 5 pairs of supporting works, each a `doi:10.1109/...` paired with a `doi:10.1145/...`.

## 12. Limitations

**The R11 run manifest `knownLimitations`: 9 entries, verbatim.** Entry [1] changed in R11 (round-3 finding
1). The other 8 are identical to R8 and R3 (`python3 -I` comparison).

- [0] "Missed work merges: the resolver run raised 25 WORK decision(s) as CONFLICT; they join 25 distinct
  pair(s) of two different works of this run. Two records of one paper raised as CONFLICT (for example an
  ACM and an IEEE DOI) stay two works, which OVERCOUNTS joint publications and P_r. In this run 10 coauthor
  edge(s) rest on both records of such a CONFLICT pair, and 1 benchmark path(s) run through both records of
  one (path-v1:d788c9a005d86954b27ce0ca6134a615)."
- [1] "Unmerged identities: the resolver run left 123 RESEARCHER_IDENTITY decision(s) UNRESOLVED (for example
  same-paper, same-position names that are not exact or are initials only); those positions stay singleton
  nodes, which can understate C_r and W_r of one person and OVERSTATE C_r and W_r of that person's coauthors
  (each coauthor sees several nodes for one person). Rejected mappings: 0 position(s) had their identity
  mapping rejected because it put two positions of one record on one researcher (F1,
  INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER) and 0 because their canonical ID equals a singleton's node
  ID (INTEGRITY/NODE_ID_COLLISION); they stay separate UNLINKED singletons, so the record's other authors
  count them as separate coauthors (an OVERSTATED C_r and W_r for those coauthors), and 0 mutual pair(s)
  between positions that would be one researcher were dropped and counted as POLICY/RESOLUTION_SELF_PAIR,
  never kept as edges."
- [2] "Only resolver links on Phase 4 selected-works records are used: 280 of 464 identity link(s) are on
  other source records and never become nodes."
- [3] "Works without a year (0) and dated representative works outside every configured window (0) are
  counted and left out of every windowed output."
- [4] "Communities use monotone label propagation (a node moves only to a smaller label), so the result
  depends on the researcher ID order. In this run communities equal components in 3 of 3 window(s); where
  they do, community and bridge results add little beyond connectivity."
- [5] "Sampled betweenness is an estimate with relative sampling error of order 1/sqrt(sampleSize), not
  reported per researcher; it equals exact betweenness only when every node is a source and no BFS was
  truncated (a truncated BFS is recorded as converged=false)."
- [6] "Distance estimates: 0 of 48 component estimate(s) come from a sample of sources (distanceSampleSize)
  and have no confidence interval."
- [7] "AuthorshipRecord.resolutionConfidence and CanonicalResearcher.identityConfidence are 0.0: the resolver
  produces no calibrated confidence; use ResearcherResolution.status." (Historical, the R11 text. Since
  P11-REPAIR-12 the advice ends "use ResearcherResolution.isUncertain / rejectedPairDecisionIds (the status
  alone shows a flagged merge as LINKED)."; section 16.4.)
- [8] "The configured windows do not overlap; a work counts in at most one window."

Repair R3 notes that the twin detection counts only direct WORK CONFLICT decisions. Twins that no direct
CONFLICT decision joins are not detected (repair R3, RISKS 2).

**Further limitations** (not in the manifest; from the module README, the reports and the review):

- **Determinism.** `contentHash` is not reproducible across JVMs; compare runs with `recordDigest`.
- **Bridges.** The participation coefficient is unweighted and is undefined at degree 0.
- **Distances.** `maxObservedDistance` is only a lower bound on the diameter.
- **Communities.** Community IDs can be compared across windows only through `community-matches`. On the
  sample, one researcher spans each window pair.
- **Template wording.** `collaboration-path/1` writes "1 joint publications".
- **Scale is unverified.** Only local runs over 86 selected works were made; there was no cluster run.
- **EMR status: NOT RUN, deferred to after Phase 14.** It runs only if the human writes
  `docs/agent-runs/phase-06/human-gate-emr-spark-run.md` ([`run-status.md`](agent-runs/phase-06/run-status.md)).
  `scripts/run-bounded-spark.sh` exists, is dry-run by default, and names
  `org.scholarchain.spark.SparkAnalyticsMain` as the cluster entry point (repair R7). It passed 58 offline
  checks with no AWS call.
- **Open human decision: the Scala runtime on EMR.** EMR 7.12.0 ships Spark 3.5.6 on Scala 2.12.18 (P6-WO-06
  report, citing the AWS EMR 7.12.0 release page). This jar targets Spark 3.5 on Scala 2.13 (module README,
  "Entry points"), so it will probably not run on EMR's own Spark.
- **Other open human decisions** (review round 1): finding 7 (the P6-WO-02 hook workaround), finding 13 (the
  monotone label-propagation rule), and the gate conditions (a) to (d).
- **Test classpath.** The adversarial test classpath holds two Hadoop lines (3.4.1, and Spark's 3.3.4 client
  jars) (P6-WO-05 report).

## 13. Reproduction

Run every command from the repository root, with `R` set to the absolute root.

**1. Regenerate the inputs.** The arguments are those in
[`p6-wo-00-regenerate-inputs.log`](agent-runs/phase-06/verification/p6-wo-00-regenerate-inputs.log), lines 8,
11 and 18, all exit 0. The Hadoop job forks with `modules/hadoop` as its working directory, so its inputs
start with `../../`, and the `--orcid-xml` glob is passed unquoted
([`entity-resolution.md`](entity-resolution.md), section 9b).

```text
R=$(pwd)
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local --output-root $R/target/phase6/p4-out \
  --snapshot snapshot-2026-11-05 --dtd ../../datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp ../../datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works ../../datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors ../../datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works ../../datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml ../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"
sbt "hadoop/Test/runMain org.scholarchain.hadoop.Phase4JsonlExport \
  --run-dir $R/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 \
  --output $R/target/phase6/p4-jsonl"
sbt "entityResolution/runMain org.scholarchain.entityresolution.run.ResolveCli \
  --queue $R/modules/entity-resolution/review-queue/review-queue.jsonl --out-dir $R/target/phase6/resolve"
```

**2. Spark jobs 1 to 11** (the R11 command, from `r11-real-run.log`). It uses the same flags as R3 and R8,
except the output root. Use a NEW output root: an existing run
directory is refused, and nothing is overwritten.

```text
R=$(pwd)
sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun \
  --hadoop-run-dir $R/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 \
  --hadoop-format sequencefile \
  --resolution-run-dir $R/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 \
  --config $R/modules/spark/src/test/resources/config/local-sample-application.conf \
  --spark-config $R/modules/spark/src/test/resources/config/local-sample-spark-analytics.conf \
  --output-root $R/target/phase6/<new-output-root> --master local[4]"
```

Expected result: exit 0, and `complete: <output-root>/run-9e35908d2405e70f02d7e11b7fb56137`. The new
`_table-digests.json` should equal
[`r11-run-manifests/_table-digests.json`](agent-runs/phase-06/verification/r11-run-manifests/_table-digests.json)
once `contentHash` is ignored. The run ID is the same because the inputs and configuration are the same.

**3. Inspect a table:**
`sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.TableDump <table dir> <limit> [partition columns]"`
(module README).

**4. Tests:** `sbt check`.

- **Current gate result:** see the round-4 gate record
  [`p6-wo-09-gate-round4.md`](agent-runs/phase-06/verification/p6-wo-09-gate-round4.md). It holds the final
  totals after test-engineer's R12 update of adversarial cases 1 and 2, including the adversarial count,
  which this document does not restate.
- **Spark module:** 67 tests. The R11 pre-R12 log `r11-spark-engineer-sbt-check-expected-2-failures.log`
  shows `Passed: Total 67` and `Failed 0` (line 1472). That log's overall `sbt check` is EXIT 1 because of the
  two adversarial cases that R12 updates.
- **History:**
  - round-3 gate: Spark 64 and adversarial 911, `EXIT(sbt check) 0`;
  - round-2 gate: Spark 57 and adversarial 911;
  - R3 log: Spark 57 and adversarial 903.

**5. Cluster entry point:** `SparkAnalyticsMain` takes the same flags without `--master`, through
`spark-submit` and `scripts/run-bounded-spark.sh`. **It has not been run** (section 12).

**6. Note, 2026-11-28: a local rerun with a bounded real ORCID subset (P17-LATE-04c).** The run above, with
its synthetic ORCID input, is unchanged. spark-engineer reran steps 1 and 2 locally with `--orcid-xml`
pointed at 63 real public ORCID records in the git-ignored cache `datasets/.cache/orcid/real-2026-11-28/`
and `--sv orcid=pub.orcid.org-v3.0-2026-11-28`, with new output roots under `target/p17-late-04c/`. Run IDs:
Hadoop `run-41dcd1009c1dd90b6cfbde45177e0b26`, resolve `run-260a4cac3ad126a8b4e5f4f89ca56bad`, Spark
`run-630387e105a651835929861de261bf21` (110 graph invariants, 0 failures). A synthetic rerun with the same
code reproduced Hadoop `run-b0a79192…` and every count of `run-9e35908d…` (its Spark run ID and digests
differ). Result: work IDs in several source records 40 to 45, that is, 5 sample works became cross-source (18 ORCID work
IDs are shared with DBLP, OpenAlex or Crossref works);
enrichment authors, joins, mapped mentions, affiliation, topic and coauthor-edge counts unchanged. ORCID people
are not identity-resolved: `ResolveCli` reads the committed review queue, which never saw the ORCID mentions, so
each ORCID owner position is its own UNLINKED researcher. Researchers 205 to 3,576 and components 36 to 2,467
(2010-2029 window) are inflation, not better linkage; blocking match candidates 133 to 1,179,518. The run was
local only, not on AWS, and was not replayed by documentation-engineer (it needs the cache, which is never
committed). The cache and the local outputs with real ORCID data are deleted by the human after the course grade
is final, no later than 2026-12-31. Sources: the
[report](agent-runs/phase-17/agent-reports/P17-LATE-04c-spark-engineer.md), the privacy-checked run files and fetch counts in
[`verification/p17-late-04/`](agent-runs/phase-17/verification/p17-late-04/), the
[approval record](agent-runs/phase-17/human-gate-orcid-real-subset.md).

## 14. Read-only checks replayed by `documentation-engineer`

These checks read files only and write nothing. They are run from the repository root with `python3 -I`.
All five were extracted from this file and re-run in this repair pass (2026-11-11); each exited 0 with the
output shown.

### 14.1 Resolver member key

```text
python3 -I - target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 <<'EOF'
import json, hashlib, struct, sys, re, collections
def enc(s):
    b = s.encode("utf-8"); return struct.pack(">I", len(b)) + b
def hash32(tag, *parts):
    h = hashlib.sha256(); h.update(enc(tag))
    for p in parts: h.update(enc(p))
    return h.hexdigest()[:32]
run = sys.argv[1]
L = [json.loads(l) for l in open(f"{run}/links/task=RESEARCHER_IDENTITY/canonical-links.jsonl")]
ok = 0
for l in L:
    key, pos = re.match(r"^(.*)#([0-9]+)$", l["sourceQualifiedIds"][0]).groups()
    ok += l["memberId"] == "am-v1:" + hash32("mention/v1", key, str(int(pos) - 1))
W = [json.loads(l) for l in open(f"{run}/links/task=WORK/canonical-links.jsonl")]
print(len(L), ok, len(W), sum(l["memberId"] == l["sourceQualifiedIds"][0] for l in W))
print(sum(len(l["sourceQualifiedIds"]) == 1 for l in L + W),
      sorted(collections.Counter(l["sourceQualifiedIds"][0].split(":")[0] for l in L).items()))
EOF
```

Output: `464 464 130 130`, then `594 [('crossref', 154), ('dblp', 156), ('openalex', 154)]`.

### 14.2 Edge weights on the P6-WO-02 output (history; JSON lines, decade windows)

```text
python3 -I - target/phase6/spark-p6-wo-02/run-95c4ab5d269ea0b4d456ad802237f630 <<'EOF'
import json, glob, sys, collections
O = sys.argv[1]
E = [json.loads(l) for f in sorted(glob.glob(f"{O}/coauthor-edges/*"))
     if not f.rsplit("/", 1)[1].startswith(("_", ".")) for l in open(f) if l.strip()]
print(len(E), sorted(collections.Counter((e["window"]["startYear"], e["jointPublicationCount"]) for e in E).items()))
print(sorted({tuple(e["representativeWorkIds"]) for e in E if e["jointPublicationCount"] >= 2}))
EOF
```

Output: `360 [((1960, 1), 82), ((1960, 2), 9), ((2000, 1), 32), ((2000, 2), 1), ((2010, 1), 20), ((2020, 1), 216)]`,
then five pairs: `doi:10.1109/dac.1996.545679` with `doi:10.1145/240518.240667`, `doi:10.1109/dac.1998.724517`
with `doi:10.1145/277044.277174`, `doi:10.1109/dac.1999.781365` with `doi:10.1145/309847.309985`,
`doi:10.1109/dac.1999.782107` with `doi:10.1145/309847.310045`, and `doi:10.1109/dac.2005.193824` with
`doi:10.1145/1065579.1065662`.

### 14.3 Digest comparisons (R11, round-3 gate, R8, R3, round-2 gate, R2, P6-WO-04)

```text
python3 -I - docs/agent-runs/phase-06/verification <<'EOF'
import json, sys
V = sys.argv[1]
t = lambda d: json.load(open(f"{V}/{d}/_table-digests.json"))["tables"]
strip = lambda d: {k: {a: b for a, b in v.items() if a != "contentHash"} for k, v in d.items()}
p4, r2, r3, g2, r8, g3, r11 = (t(d) for d in ("p6-wo-04-run1-manifests", "r2-run-manifests", "r3-run-manifests",
    "p6-wo-09-gate-r2-run-manifests", "r8-run-manifests", "p6-wo-09-gate-r3-run-manifests", "r11-run-manifests"))
print(len(r11), strip(r2) == strip(p4), strip(g2) == strip(r3), strip(g3) == strip(r8), strip(r11) == strip(r8))
print(sorted(k for k in r3 if r3[k]["recordDigest"] == r8[k]["recordDigest"]))
print(sorted(k for k in r8 if r8[k]["contentHash"] == r11[k]["contentHash"]))
EOF
```

Output: `32 True True True True`. Then `['cross-community-edges', 'drop-records', 'institutions',
'resolution-conflict-decisions', 'resolution-non-linked-links', 'resolution-unresolved-decisions', 'topics',
'venues', 'works']`, which lists the digests equal between R3 and R8. Then `['cross-community-edges',
'drop-records', 'resolution-conflict-decisions', 'resolution-non-linked-links',
'resolution-unresolved-decisions']`, which lists the contentHashes equal between R8 and R11.

In addition, `cmp` found the four sidecar files in `verification/r11-run-manifests/` byte-identical to those
in `target/phase6/spark-r11/run-9e35908d2405e70f02d7e11b7fb56137/`.

### 14.4 Pass-through tables: byte-level check against the resolver files (R11)

```text
python3 -I - target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 target/phase6/spark-r11/run-9e35908d2405e70f02d7e11b7fb56137 <<'EOF'
import sys, glob, os, hashlib, json
R, O = sys.argv[1], sys.argv[2]
sha = lambda b: hashlib.sha256(b).hexdigest()
data = lambda d: [f for f in sorted(glob.glob(f"{d}/*")) if not os.path.basename(f).startswith(("_", "."))]
for name, outcome in (("resolution-unresolved-decisions", "UNRESOLVED"), ("resolution-conflict-decisions", "CONFLICT")):
    for task in ("RESEARCHER_IDENTITY", "WORK"):
        src = open(f"{R}/decisions/task={task}/outcome={outcome}/decisions.jsonl", "rb").read()
        out = b"".join(open(f, "rb").read() for f in data(f"{O}/{name}/task={task}"))
        print(name, task, sha(src) == sha(out))
for task in ("RESEARCHER_IDENTITY", "WORK"):
    raw = open(f"{R}/links/task={task}/canonical-links.jsonl", "rb").read().split(b"\n")
    kept = b"".join(l + b"\n" for l in raw if l.strip() and json.loads(l)["linkStatus"] != "LINKED")
    out = b"".join(open(f, "rb").read() for f in data(f"{O}/resolution-non-linked-links/task={task}"))
    print("resolution-non-linked-links", task, sha(kept) == sha(out))
EOF
```

Output: six lines, each ending in `True`. The 4 decision copies have the sha256 of their resolver files, and
the 2 links copies have the sha256 of the kept source lines. This check's kept-line rule (non-blank, not
LINKED, each line with its `\n`) is my reading of the documented rule. The real files end every line with
`\n` (repair R8).

### 14.5 Resolver policies and `labelsRead`

```text
python3 -I -c "import json; m=json.load(open('target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64/manifest.json')); print({t: (p['version'], p['status'], p['thresholds']) for t, p in m['policies'].items()}, m.get('labelsRead'))"
```

Output: `RESEARCHER_IDENTITY` is `researcher-identity-policy/2`, `UNCALIBRATED`, `{accept: 0.8, reject: 0.3}`;
`WORK` is `work-policy/2`, `UNCALIBRATED`, with the same thresholds; `labelsRead` is `False`.

## 15. Command replay status

- **R11 tree: not replayed by `documentation-engineer`.** This repair order forbids sbt, because
  test-engineer is the only sbt user right now. Section 13 step 2 has therefore not been replayed against
  the current tree.
  - The recorded R11 result is in `r11-real-run.log`: `[success]`, ending
    `complete: …/spark-r11/run-9e35908d2405e70f02d7e11b7fb56137`.
  - The read-only checks in section 14 were replayed against that run directory and its sidecars.
  - A replay on the current tree is expected in the round-4 gate record
    ([`p6-wo-09-gate-round4.md`](agent-runs/phase-06/verification/p6-wo-09-gate-round4.md)).
- **R8 tree (history).** The orchestrator's round-3 gate replayed LocalRun into
  `target/phase6/spark-gate-r3`. It recorded `EXIT(replay) 0` with the R8 run ID and `configHash`, and
  `DIGESTS_EQUAL_IGNORING_CONTENTHASH True` (`p6-wo-09-orchestrator-gate-round3.log`, line 1422;
  `p6-wo-09-gate-round3.md`). This corrects the earlier statement in this document that the R8 tree had no
  recorded replay (round-3 finding 6).
- **R3 tree (history).** The orchestrator's round-2 gate replayed LocalRun into
  `target/phase6/spark-gate-r2`.
  - Result: `EXIT(replay) 0`, with the same run ID and `configHash` as R3.
  - Its `_table-digests.json` equals R3's once `contentHash` is ignored (`p6-wo-09-gate-round2.md`;
    `p6-wo-09-orchestrator-gate-round2.log`).
  - This corrects the earlier statement in this document that the R3 tree was not replayed.
- **P6-WO-04 tree (history).** `documentation-engineer` replayed LocalRun into
  `target/phase6/spark-p6-wo-08-replay` on 2026-11-11 (EXIT 0, run `run-7a0477f6…`). Its
  `_table-digests.json` equalled P6-WO-04 run 1 on all 29 tables once `contentHash` was ignored. TableDump
  was also replayed on that run (logs: `verification/p6-wo-08-replay-localrun.log`,
  `verification/p6-wo-08-replay-tabledump.log`). That tree is superseded.

## 16. Phase 11 update: flagged merges and the pass-through label (P11-R1-12)

Written by `documentation-engineer` on 2026-11-16 under work order P11-REPAIR-DOCS-3 (prose only, no sbt). It
describes the uncommitted Phase 11 working tree. No Phase 11 gate claim is made: the code review and the human
gate decide.

**Sources.** All paths are relative to `docs/agent-runs/phase-11/`.

- The run status: [`run-status.md`](agent-runs/phase-11/run-status.md), including the human decisions.
- The orchestrator-saved agent reports:
  - [P11-REPAIR-09](agent-runs/phase-11/agent-reports/p11-repair-09-spark-engineer-report.md), spark-engineer;
  - [P11-REPAIR-10](agent-runs/phase-11/agent-reports/p11-repair-10-domain-engineer-report.md), domain-engineer;
  - [P11-REPAIR-12](agent-runs/phase-11/agent-reports/p11-repair-12-spark-engineer-report.md), spark-engineer.
- Their evidence folders `verification/p11-repair-09/`, `verification/p11-repair-10/` and
  `verification/p11-repair-12/`.
- The module README, [`modules/spark/README.md`](../modules/spark/README.md), section "Flagged merges".
- The code, re-read by `documentation-engineer` on 2026-11-16:
  - core `AnalyticsModel.scala` (`ResearcherResolution`, `ResearcherUncertainty`) and `SchemaVersions.scala`;
  - Spark `RunOutputs.scala` (`inheritedUncertainty`, `knownLimitations`, `PassThroughTables`);
  - Spark `jobs/CanonicalTablesJob.scala`, `jobs/CollaborationStatsJob.scala` and
    `jobs/SemanticSummariesJob.scala` (`researcherProfile`).

As in the rest of this document, Spark code is cited by file and symbol.

**Labels.** Test totals come from the agents' logs, read by `documentation-engineer`. Claims that rest only
on an agent report are marked **AGENT-RAN**.

### 16.1 Human decisions

From [`run-status.md`](agent-runs/phase-11/run-status.md). Each answer is the human's selected button label,
verbatim.

- **P11-R1-12** (a transitive merge across a score-rejected pair): "Flag it (Recommended)".
  - entity-resolution-engineer marks the links in such a cluster as uncertain, without changing the
    clustering.
  - The resolver side is in [`entity-resolution.md`](entity-resolution.md), section 6a: `er-resolve/10` and
    `canonical-link-v2`, reason `CLUSTER_CONTAINS_REJECTED_PAIR`.
- **After P11-REPAIR-09 reported that Spark ignores the flag**: "Carry it through (Recommended)".
  - domain-engineer adds a field to the analytics resolution contract (P11-REPAIR-10).
  - spark-engineer then sets it, so that flagged merges count as uncertain in researcher-resolution and
    researcher-uncertainty (P11-REPAIR-12).

The rag side of the same decision is in [`runtime-agents.md`](runtime-agents.md), section 0. That includes
the human's "Abstain (Recommended)" for a question that names a flagged merge.

### 16.2 Pass-through label of `resolution-non-linked-links` (P11-REPAIR-09)

**Before.** The table was always labelled `SchemaVersions.CanonicalLink.current`, which is
`canonical-link-v2` after P11-REPAIR-04. That held even when the table was a byte copy of v1 records. On the
`real-minimized` fixture (resolver run `run-0109b636da94fba846cb97d3dc893c64`, 31 link lines, all v1, 13 not
LINKED), both manifests said `canonical-link-v2` (P11-REPAIR-09 report, BEFORE).

**After** (`PassThroughTables.linkLabel` and `labelOf`; the object comment of `PassThroughTables`). A byte copy
keeps each record's own `provenance.schemaVersion`. The table's label is therefore picked in this order:

1. the one version that every copied (non-LINKED, valid) link carries;
2. if no link is copied, the one version of every valid link record in the two link files;
3. if there is no link record at all, the current version.

If the deciding set holds two versions, the run is refused with an `InputException`. The refusal comes before
the preflight and before any write; the table is not split. The decision tables keep `resolution-decision-v1`,
their only readable version.

**Counters and result.**

- New counters (job `export`): `passThrough/resolution-non-linked-links/copiedSchemaVersion/<v>` and
  `.../inputSchemaVersion/<v>`.
- The `real-minimized` fixture is now labelled `canonical-link-v1` in both manifests: 13 copied v1, 31 input
  v1 (P11-REPAIR-09 report, AFTER).

**Tests.** `RepairP11R09Spec` has 5 tests.

- Before the fix: "Failed: Total 5, Failed 4, Errors 0, Passed 1" (`verification/p11-repair-09/before.log`,
  line 54).
- After the fix: "Passed: Total 5, Failed 0" (`after-spec.log`, line 18).
- In the gate: sparkAnalytics 93/0 (`gate.log`, line 51) and `GATE_EXIT=0` (line 169).

### 16.3 Core contracts (P11-REPAIR-10)

Both are additive, read-compatible bumps (`SchemaVersions.ResearcherResolution` and
`SchemaVersions.ResearcherUncertainty`). Each has v2 as its current version and reads both v1 and v2. A v1
record reads the new fields as absent ("not assessed"). A v1 record that carries them is refused. Both
contracts stay outside `SchemaVersions.all`, so Hadoop run IDs do not change (P11-REPAIR-10 report, VALIDATION
RESULTS).

**`researcher-resolution-v2`** adds a last field, `rejectedPairDecisionIds: Option[Vector[String]]`. It has
three states (`ResearcherResolution` scaladoc):

| Value | Meaning |
|---|---|
| `None` | Not assessed. Required on every non-LINKED node. On a LINKED node it means that the node's canonical links were `canonical-link-v1`. |
| `Some(empty)` | A LINKED node, assessed and certain. |
| `Some(ids)` | A LINKED node that is a flagged merge. `ids` are the REJECTED decisions between members of its cluster: valid, strictly ascending, and none of them in `decisionIds`. |

**The producer's rule** for a LINKED node is `ResearcherResolution.rejectedPairDecisionIdsOf`, applied to the
node's links:

- `Some(the union of the flagged decision IDs)` if any link is flagged;
- `Some(empty)` if every link is `canonical-link-v2`;
- otherwise `None`.

**Derived methods** (none of them serialized):

- `mergeUncertaintyAssessed`;
- `uncertaintyReasons`, which is `CLUSTER_CONTAINS_REJECTED_PAIR` for a flagged LINKED node;
- `isFlaggedMerge`;
- `isUncertain`, which is true for a non-LINKED status or a flagged merge.

`ResearcherResolutionStatus.isUncertain` is still a test of the status alone. The enum and its wire values are
unchanged, so a flagged merge is still `LINKED`.

**`researcher-uncertainty-v2`** adds three last fields:

- `researcherFlaggedMerge: Option[Boolean]`;
- `flaggedLinkedCoauthorCount: Option[Long]`;
- `flaggedLinkedEdgeWeight: Option[Long]`.

The rules (`ResearcherUncertainty` scaladoc):

- **Presence.** The three fields are present together or absent together. They are present exactly when the
  researcher's own `ResearcherResolution` (if LINKED) and that of every LINKED coauthor in the window have
  `mergeUncertaintyAssessed`. Non-LINKED nodes do not affect this. A partial set is refused.
- **Uncertain kinds.** There are four: unlinked, unresolved, conflict and flagged. They are disjoint, because
  flagged coauthors are LINKED. `uncertainCoauthorCount` and `uncertainEdgeWeight` sum all four; an absent
  flagged count is taken as 0.
- **Shares (v2).** `uncertainCoauthorShare = uncertainCoauthorCount / C_r` and `uncertainWeightShare =
  uncertainEdgeWeight / W_r`. A share is `None` when its denominator is 0. When the three fields are absent,
  this is the v1 formula. The validator rejects the v1 formula when the flagged count is above 0
  (P11-REPAIR-10 report, contract D).
- **The researcher itself.** `researcherIsUncertain` is true for a non-LINKED status or the researcher's own
  flagged merge.

`CollaborationStatsRecord` (`collaboration-stats-v1`) is unchanged: its status stays `LINKED`.

**Tests.** `FlaggedMergeContractSpec` has 23 tests.

- Before the fix: "71 errors found" (`verification/p11-repair-10/before.log`, line 685), a compile failure on
  the missing API.
- After the fix: 23 total, 0 failed (`gate.log`, line 90).
- In the gate: core 933/0 (line 112) and `GATE_EXIT=0` (line 1642).

### 16.4 Spark adoption (P11-REPAIR-12)

**What stays the same.** A flagged merge stays merged: the status is `LINKED`, the node is not split, and the
loader edges are kept. What changes is that it is no longer presented as certain (module README, "Flagged
merges").

**Job 1 (`CanonicalTablesJob`).**

- `MentionState` keeps the flag of the LINKED link that each position is merged through
  (`linkUncertaintyAssessed`, `linkRejectedPairDecisionIds`).
- Every demotion through `MentionState.unlinked` clears it: link issues, F1 and `NODE_ID_COLLISION`.
- A non-LINKED node gets `None`. A LINKED node gets `MentionState.mergeUncertaintyOf`, which applies the core
  rule above.

**New job 1 invariant:** "non-LINKED node carries no merge assessment (rejectedPairDecisionIds absent)".

**Job 3 (`CollaborationStatsJob`).**

- `NodeUncertainty(status, flaggedMerge, assessed)` replaces the plain status in both joins.
- A flagged LINKED coauthor now counts as flagged, not as certain: `DegreeAggregate` gains `flagged` and
  `assessed`.
- The three v2 fields follow the presence rule.
- The shares come from the record's `uncertainCoauthorCount` and `uncertainEdgeWeight`. They are unchanged
  when the flagged count is 0.

**Counters.** All are recorded even when 0.

| Job | Counter | Meaning |
|---|---|---|
| `canonical-tables` | `nodes/LINKED/CLUSTER_CONTAINS_REJECTED_PAIR`, `positions/LINKED/CLUSTER_CONTAINS_REJECTED_PAIR` | flagged merges. A position counts by its node's record. |
| `canonical-tables` | `nodes/LINKED/mergeUncertaintyNotAssessed`, `positions/LINKED/mergeUncertaintyNotAssessed` | LINKED nodes on `canonical-link-v1` links |
| `collaboration-stats` | `flaggedCoauthorRows/<window>`, `mergeUncertaintyNotAssessedRows/<window>` | rows with a flagged-merge coauthor; rows that were not assessed |
| `collaboration-stats` | `uncertainCoauthorRows/<window>` (existing) | now also counts flagged-merge coauthors. The R11 values in section 10 predate this. |

The `canonical-tables` counters are subsets of `nodes/LINKED` and `positions/LINKED`.

**Disclosure 3** (`inheritedUncertainty`). It now counts the flagged LINKED positions as uncertain. It names
the LINKED positions on `canonical-link-v1` links as not assessed; that sentence appears only when their
count is above 0. The Phase 11 sample run (below) wrote this text, verbatim from its run manifest:

> "Graph metrics inherit the uncertainty of entity resolution in BOTH directions. UNLINKED, UNRESOLVED and
> CONFLICT positions stay unmerged singleton nodes, so one person can appear as several nodes: that person's
> own C_r, W_r, components, communities, paths, bridges and coreness can be split or understated, AND each
> coauthor of that person sees several coauthor nodes for one person, which OVERSTATES the coauthor's C_r and
> W_r (and can add edges and paths between nodes of one person). A flagged merge (a LINKED node whose resolver
> cluster contains a REJECTED pair, CLUSTER_CONTAINS_REJECTED_PAIR; ResearcherResolution.isFlaggedMerge, its
> REJECTED decisions in rejectedPairDecisionIds) is kept merged, so one node can be two or more people: its
> own C_r, W_r and structural metrics can be OVERSTATED, and it can join coauthors of different people. In
> this run 10 of 25 graph positions are uncertain: 10 are not LINKED (UNLINKED 3, UNRESOLVED 7, CONFLICT 0)
> and 0 are LINKED positions of flagged merges (CLUSTER_CONTAINS_REJECTED_PAIR). 15 LINKED position(s) rest
> on canonical-link-v1 links, which were not assessed for flagged merges
> (ResearcherResolution.rejectedPairDecisionIds absent); they are counted as LINKED and may include flagged
> merges. Rejected mappings: 0 position(s) had their identity mapping rejected because it put two positions
> of one record on one researcher (F1, INTEGRITY/SAME_RECORD_POSITIONS_ONE_RESEARCHER) and 0 because their
> canonical ID equals a singleton's node ID (INTEGRITY/NODE_ID_COLLISION); they stay separate UNLINKED
> singletons, so the record's other authors count them as separate coauthors (an OVERSTATED C_r and W_r for
> those coauthors), and 0 mutual pair(s) between positions that would be one researcher were dropped and
> counted as POLICY/RESOLUTION_SELF_PAIR, never kept as edges. The researcher-uncertainty table states, per
> researcher and window, the share of C_r and W_r resting on such coauthors (non-LINKED coauthors and, where
> assessed, flagged-merge coauthors; researcherFlaggedMerge marks the researcher's own flag)."

**Known limitation [7]**, verbatim from the same manifest: "AuthorshipRecord.resolutionConfidence and
CanonicalResearcher.identityConfidence are 0.0: the resolver produces no calibrated confidence; use
ResearcherResolution.isUncertain / rejectedPairDecisionIds (the status alone shows a flagged merge as
LINKED)." That manifest has 10 `knownLimitations` entries; this document does not describe the tenth.

**`researcher-profile/1`.** A flagged merge renders as `Researcher {name} (LINKED, flagged merge
CLUSTER_CONTAINS_REJECTED_PAIR) in window ...`, with the fact `mergeUncertainty` (section 6). The template
version stays 1. That is spark-engineer's assumption 2. Whether this wording change needs
`researcher-profile/2` is "the human's or reviewer's call" (P11-REPAIR-12 report, ASSUMPTIONS).

**Still open** (P11-REPAIR-12 report, RISKS; module README, "Flagged links"):

- the Neptune researcher node has no status or flag column;
- a flagged WORK link merges its record like any LINKED WORK link, because the contract covers researcher
  identity only;
- LINKED links and REJECTED decisions are still not passed through, so neither pass-through table carries
  the flag.

### 16.5 Evidence

**Tests** (`RepairP11R12Spec`, 8 tests).

- Before the fix: "Failed: Total 7, Failed 6, Errors 0, Passed 1" (`verification/p11-repair-12/before.log`,
  line 275). The 8th test was added after the fix, because it uses the new API.
- After the fix: "Passed: Total 13, Failed 0" (`after-spec.log`, line 27), for this spec and the
  P11-REPAIR-09 spec.
- Gate, from `gate.log`:

  | Suite | Result | Line |
  |---|---|---|
  | sparkAnalytics | 101/0 | 51 |
  | storage | 187/0 | 128 |
  | rag | 279/0 | 309 |
  | adversarial subset (spark, storage, P11GraphSpec, runtime) | 249/0 | 891 |
  | gate exit | `GATE_EXIT=0` | 893 |

- spark-engineer's background `sbt check`, on the tree before P11-REPAIR-13: adversarial "Failed: Total 1248,
  Failed 2" (P11-15c and P11-21j, test-engineer's observation tests) and `CHECK_EXIT=1`
  (`sbt-check-background.log`, lines 2415 and 2421). Per [`run-status.md`](agent-runs/phase-11/run-status.md),
  every other module had 0 failed.

**The flagged fixture** (AGENT-RAN, P11-REPAIR-12 report, VALIDATION RESULTS; `RepairP11R12Spec`).

- Setup: window 2000-2005 with three works, w1 (A, B), w2 (A, s:Z) and w3 (B, C). A's links cite Z's REJECTED
  decision.
- Resolution: A is `Some([rd])` and `isUncertain`. B and C are `Some([])`. Z is `None`.
- Uncertainty rows:
  - B has 1 flagged coauthor and share 0.5/0.5, where the v1 formula gives 0;
  - Z has share 1/1, where the v1 formula gives 0;
  - A has `researcherFlaggedMerge = true`.
- Disclosure 3 reads "3 of 6 graph positions are uncertain".
- A's profile is not a bare "(LINKED)". B's still is.

**The Phase 11 sample run** (AGENT-RAN for the counts; P11-REPAIR-12 report, VALIDATION RESULTS).

- Command: `sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun`, run by spark-engineer.
- Inputs: the committed `real-minimized` fixture, with Hadoop run `run-b0a79192d40ed5333bdd078e11be8650` and
  resolver run `run-0109b636da94fba846cb97d3dc893c64` (`canonical-link-v1`).
- Log: `verification/p11-repair-12/sample-run.log`. It ends `[success]` and `EXIT=0`, and line 10 names the
  output, `target/p11-repair-12/sample-run/run-a9cf28620da5709bd2956512a0d86280`.
- Records: `researcher-resolution-v2` 19 and `researcher-uncertainty-v2` 19.
- Counters: positions/LINKED 15, not assessed 15, flagged 0; invariantFailures 0.

This is not the 86-work R11 sample. Its input links are v1, so nothing in it is flagged. No Spark run on
`er-resolve/10` (`canonical-link-v2`) resolver output is recorded, so a flagged merge is shown on test
fixtures only. The run directory is build output under `target/`, not committed. The quotes in section 16.4
were read from its `_run-manifest.json` (sha256
`4548bef9ef5ddf66a0cd9e1bc1247dfe7848dbecdb8ad2a2ecfbbd57b9e78840` when read on 2026-11-16).

### 16.6 Read-only replay (`documentation-engineer`, 2026-11-16)

Run from the repository root. The manifest exists only while `target/` is kept.

```sh
M=target/p11-repair-12/sample-run/run-a9cf28620da5709bd2956512a0d86280/_run-manifest.json
shasum -a 256 "$M" | cut -c1-64
# 4548bef9ef5ddf66a0cd9e1bc1247dfe7848dbecdb8ad2a2ecfbbd57b9e78840
jq -r '.disclosures.inheritedUncertainty' "$M" | grep -o 'In this run [0-9]* of [0-9]* graph positions are uncertain'
# In this run 10 of 25 graph positions are uncertain
jq -r '.knownLimitations[7]' "$M" | grep -o 'use ResearcherResolution.isUncertain / rejectedPairDecisionIds'
# use ResearcherResolution.isUncertain / rejectedPairDecisionIds
jq '.knownLimitations | length' "$M"
# 10
jq '.invariantFailures | length' "$M"
# 0
grep -c 'carries no merge assessment' modules/spark/src/main/scala/org/scholarchain/spark/jobs/CanonicalTablesJob.scala
# 1
```

One further read was blocked. A `jq` call over the manifest's job counters that used `.key` was refused by
the guard ("command references secret material: .key"), as in P11-REPAIR-12. That path was not retried, and
the counter values above come from the P11-REPAIR-12 report.
