# Phase 6 orchestrator summary: temporal coauthorship graph and Spark analytics

**STATUS: AWAITING HUMAN APPROVAL.** Code review round 4 returned **APPROVE** on 2026-11-11 (`reviews/round-04-code-reviewer.md`). Nothing is committed. Phase 7 has not been started.

Assembled by the orchestrator on 2026-11-11. Every claim below links to a record under `docs/agent-runs/phase-06/`. The prepared gate worksheet is `drafts/gate-worksheet.md`.

## 1. What was built

| Area | Owner | Result |
|---|---|---|
| Core contracts (`modules/core`) | domain-engineer | Versioned records for components, communities, cross-community edges, path evidence, bridge, coreness, resolution status, uncertainty, semantic summaries, nine export tables, the Spark run manifest, the load manifest, and a separate `spark-analytics-config-v1` document. `SchemaVersions.all` is unchanged, so the Hadoop run IDs do not change (`agent-reports/p6-wo-01*`, `repairs/repair-01`, `repair-04`) |
| Spark jobs 1 to 11 (`modules/spark`) | spark-engineer | Canonical tables; a temporal weighted coauthorship graph; P/C/T/A/M/W metrics; hash-min components; bounded BFS paths with a sampled distance estimate; communities (monotone label propagation); participation coefficient, cross-community degree and sampled betweenness; h-index k-core; temporal comparison; fact-only semantic summaries; partitioned Parquet export; byte-copy pass-through of the resolver's UNRESOLVED and CONFLICT records; run and load manifests; a local entry point and a cluster entry point (`SparkAnalyticsMain`). RDD API only, no new library |
| Adversarial tests (`tests/adversarial`) | test-engineer | 29 Spark adversarial tests. They found 4 production defects (F1 to F4), all fixed in production code. They include a property test pinning the core member-key helper to the resolver (465,080 comparisons, 0 disagreements, with a negative control) |
| Build (`build.sbt`) | build-engineer | A test-scope edge `adversarial -> sparkAnalytics`, human-approved in chat. No new coordinate, no production `dependsOn` change |
| EMR script (`scripts/`) | infra-engineer | `scripts/run-bounded-spark.sh`: dry-run by default, needs the exact committed approval record, hard caps, no delete or overwrite. Offline test: 58 checks, 0 AWS calls. **Not run** |
| Docs | documentation-engineer | `docs/graph-analytics.md` (metric and bridge definitions with limitations, partitioning and shuffles, disclosures quoted verbatim from the manifest, reproduction commands); `docs/entity-resolution.md` (four-file export fix, member-key note) |

## 2. Current evidence (the approved tree)

| Item | Value | Record |
|---|---|---|
| Tree identity | HEAD `3321533`; tracked-diff `7d3823e5…`; 73 untracked files `df986d24…`; identical before and after the gate | `verification/p6-wo-09-gate-round4.md` |
| `sbt check` | EXIT 0: core 769, hadoop 682 (1 skipped), entityResolution 292, sparkAnalytics 67, adversarial 912, meta-build 83 | `verification/p6-wo-09-orchestrator-gate-round4.log` line 1406 |
| Real-sample run | `run-9e35908d2405e70f02d7e11b7fb56137`, configHash `sha256:8cca54b5…`; 32 tables; 57 invariants, 0 failures; 297 bounded driver actions | `verification/r11-run-manifests/`, `p6-wo-09-gate-r4-run-manifests/` |
| Determinism | The replay gives the same run ID and configHash, and all 32 record digests are equal (`DIGESTS_EQUAL_IGNORING_CONTENTHASH True`). The reviewer compared them independently | gate log line 1424; review round 4 |
| Stage DAG and shuffle metrics | `_lineage/` (32 files) and `_spark-metrics.json` (stages, tasks, shuffle bytes and records per job group) | `p6-wo-09-gate-r4-run-manifests/` |
| Inputs | Phase 4 Hadoop run `run-b0a79192…` and resolver run `run-0109b636…`, regenerated from committed samples with the recorded commands | `run-status.md`, `verification/p6-wo-00-regenerate-inputs.log` |

Sample results (86 selected works; windows 1960-1995, 1996-2009 and 2010-2029, inclusive): 205 researchers (135 LINKED, 37 UNLINKED, 33 UNRESOLVED), 220 AUTHORED rows, 360 coauthor edges, 66 components, 66 communities, 0 cross-community edges. Resolution rates disclosed with their denominators: identity 123/516 unresolved and 5/516 conflict; work 3/135 unresolved and 25/135 conflict.

## 3. Review history

| Round | Verdict | Findings | Record |
|---|---|---|---|
| 1 | REQUEST CHANGES | 7 MEDIUM, 6 LOW, 1 NIT | `reviews/round-01-code-reviewer.md` |
| 2 | REQUEST CHANGES | 1 MEDIUM, 4 LOW, 2 NIT | `reviews/round-02-code-reviewer.md` |
| 3 | REQUEST CHANGES | 1 LOW blocking, 1 LOW (human decision), 5 NIT | `reviews/round-03-code-reviewer.md` |
| 4 | **APPROVE** | 3 NIT, each "acceptable as a recorded condition" | `reviews/round-04-code-reviewer.md` |

Repairs R1 to R13 are recorded in `repairs/`. Each production fix has a test that fails when the fix is reverted (mutation logs: `verification/r8-mutations.out`, `r11-mutations.out`).

## 4. Phase 6 Gate (README) against the evidence

| Gate item | Status | Basis |
|---|---|---|
| Spark performs real distributed transformations and graph analytics | MET | RDD jobs with a single partitioner and a checkpointed fixed-point loop; reviewer rounds 1 to 4 |
| No complete graph is collected to the driver | MET | Every driver action goes through `Ledger`'s count-then-take within `driverRowLimit` (297 actions, maxRows ≤ 1000); adversarial case 13 (4,243 edges at limit 50) and 13b; the reviewer read every main file |
| Distinct coauthor counts and pair weights pass small known-graph tests | MET | GraphFixturesSpec plus adversarial cases 1 to 8, with hand-derived tables |
| Components, community assignment, path queries and k-core on hand-checkable fixtures | MET | AnalyticsFixturesSpec; adversarial cases 10, 10b, 11, 11b |
| Every bridge measure is defined and its limitations stated | MET | Code scaladoc, the module README and `docs/graph-analytics.md`; betweenness exactness wording agrees in core, Spark and docs |
| Time windows are explicit in outputs | MET | Window fields and `window_label` partitions; inclusive ends tested |
| Partition and shuffle behaviour documented | MET | Module README and docs, the lineage capture and the metrics sidecar |
| Code review returns APPROVE | MET | Round 4 |
| Bounded EMR Spark run | **NOT RUN**, deferred until Phase 11 by human decision on 2026-11-11 ("Defer live AWS ingestion until phrase 11"); needs the EMR prerequisites before Phase 12/14 and a Scala runtime decision | No `human-gate-emr-spark-run.md`; the Scala runtime question is open (section 5) |

## 5. Residual limits and items for the human

1. **Authorization.** Phase 6 was authorized in chat; `human-gate-authorize.md` does not exist (`run-status.md`).
2. **Test-scope build edge** `adversarial -> sparkAnalytics`: approved in chat ("i go with yes"), to be confirmed at the gate. The adversarial classpath carries two Hadoop lines (3.4.1 and Spark's 3.3.4 client jars); no problem was observed.
3. **Human decision recorded:** F1 mutual pairs are dropped and counted ("Drop and count it").
4. **Empty input completes** with empty outputs (F4), as the work order reads; the human may overrule.
5. **Round-1 finding 7 (rule 7):** after a keyword block, spark-engineer re-created two placeholder-only config files with the Write tool. **Repair-10 and repair-13:** documentation-engineer disclosed Bash writes (scratch files in the session scratchpad; in-place edits of its own doc). Decide whether these count as workarounds.
6. **Round-1 finding 13:** the monotone label-propagation rule (always converges; depends on ID order; disclosed). The reviewer judged it an acceptable reading of the work order; it needs your acceptance.
7. **Round-4 NITs, proposed as recorded conditions:** (1) a one-direction summary bullet in `docs/graph-analytics.md:1015-1023`; (2) a stale lineage pointer at `:591-595`; (3) the rejected-mapping sentence overstates the effect for node-ID collisions (`RunOutputs.scala:1029`; 0 cases on the sample).
8. **EMR:** NOT RUN. EMR 7.12 runs Spark on Scala 2.12, while this jar is Scala 3 on Spark's Scala 2.13 build, so it probably cannot run on EMR's own Spark. That needs a decision before any cluster run. Also, the `deploy-engineer` guard allowlist does not cover the bounded-run scripts, and `run-bounded-pipeline.sh:408` has a bash 3.2 empty-array defect (Phase 4 script, untouched).
9. **Sample weakness.** On 86 works, communities equal components and there are 0 cross-community edges. The temporal comparison rests on one researcher per window pair. The only distance-2 benchmark path rests on an unmerged IEEE/ACM twin pair (disclosed from the data). Community, bridge and temporal behaviour is shown mainly on the fixtures. Scale is unverified.
10. **Determinism caveat.** Parquet `contentHash` is not reproducible across JVMs (footer encoding order). Compare runs by `recordDigest`.
11. **Versions.** Code and rule versions stay `/1` through the repairs; `/1` means the tree as committed.
12. **Repository location.** The repo is in iCloud-synced `~/Documents`. Git integrity was checked at the start (fsck exit 0); moving the repo before committing is advisable.

## 6. Reproduction

```text
# 1. Inputs (Phase 4 Hadoop run, JSON-lines export, Phase 5 resolver run): run-status.md, "Inputs regenerated"
# 2. Gate:
sbt -batch check
# 3. Real-sample run (R is the repository root):
sbt -batch "sparkAnalytics/Test/runMain org.scholarchain.spark.LocalRun \
  --hadoop-run-dir $R/target/phase6/p4-out/snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650 \
  --hadoop-format sequencefile \
  --resolution-run-dir $R/target/phase6/resolve/run-0109b636da94fba846cb97d3dc893c64 \
  --config $R/modules/spark/src/test/resources/config/local-sample-application.conf \
  --spark-config $R/modules/spark/src/test/resources/config/local-sample-spark-analytics.conf \
  --output-root $R/target/phase6/<new-root> --master local[4]"
# Expected: run-9e35908d2405e70f02d7e11b7fb56137, table digests equal to
# verification/r11-run-manifests/_table-digests.json ignoring contentHash.
```

## For Phase 7

**What storage may consume.** The run directory `<outputRoot>/<runId>/`:
- 29 partitioned Parquet tables plus 3 pass-through JSON-lines tables;
- `_run-manifest.json` (core `SparkRunManifest`, `spark-run-manifest-v1`);
- `_load-manifest.json` (core `LoadManifest`, `load-manifest-v1`): 50 entries, S3 32, DYNAMODB 9, NEPTUNE 8, S3_VECTORS 1, each with path, partition columns, record count, content hash and schema version;
- `_table-digests.json`.

The target mapping is spark-engineer's proposal; storage-engineer may refine it.

**Which ID and manifest contracts to trust.**
- Record IDs come from `StableIds`: `coedge-v1`, `comp-v1`, `comm-v1`, `path-v1`, `sum-v1`, researcher IDs, and `scid-v1` provisional singletons for non-LINKED mentions.
- Resolver member keys come from `StableIds.resolverMemberMentionId` (pinned to the resolver by a property test).
- Every exported record round-trips through core `Contracts`.
- The run ID is a function of inputs and logical configuration only (`checkpointDir` excluded).
- `EdgeSupportRecord.pointer(edgeId)` addresses the full support set behind each edge.

**What it must not assume.**
- `contentHash` is not equal across runs; use `recordDigest` to compare.
- Disclosures with `noDecisions = true` have placeholder rates of 0.0; never read them as 0%.
- No metric is validated outside the two CALIBRATION partitions; every graph metric depends on both the identity and the work partitions.
- UNRESOLVED and CONFLICT records are separate pass-through tables, not edges or merges.
- Communities are not comparable across windows except through `community-matches`.
- Community IDs depend on ID order (monotone rule).
- Nothing has run on EMR or at scale.
- The manifest's rejected-mapping sentence slightly overstates the collision case (round-4 NIT 3).
