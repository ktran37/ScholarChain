# ScholarChain data lineage

This page traces data from the source files to an answer claim. Section 2 follows one real coauthor edge the whole way. Sections 4 and 6 give the contract of every Hadoop and Spark job. Depth is in [`modules/hadoop/README.md`](../modules/hadoop/README.md), [entity-resolution.md](entity-resolution.md), [graph-analytics.md](graph-analytics.md), [storage.md](storage.md) and [runtime-agents.md](runtime-agents.md).

Runs named here are Experiment A (10,500 DBLP records, snapshot `snapshot-2026-11-20`) and Experiment B (50,000 records, `snapshot-2026-11-25`), both on AWS ([experiments.md](experiments.md)). The short source names in square brackets are listed in section 10.

## 1. The chain

```mermaid
flowchart LR
  S["Source snapshot: file sha256, version"] --> H["Hadoop run: WorkRecord, AuthorMention, pairs, candidates"]
  H --> E["ER run: decisions and canonical links"]
  H --> K["Spark run: researchers, edges, metrics"]
  E --> K
  K --> L["Loader: ledger, active pointer"]
  L --> N[("Neptune, DynamoDB, S3 Vectors, S3")]
  N --> V["Evidence items and bundle"]
  V --> A["Verified claims and answer"]
  A --> U["Audit record"]
```

Each arrow carries the same `Provenance` record ([`Provenance.scala`](../modules/core/src/main/scala/org/scholarchain/core/Provenance.scala)):

| Field | Meaning |
|---|---|
| `schemaVersion` | contract and version of this record, for example `work-v1` |
| `sourceDataset`, `sourceVersion` | `dblp` and release `2026-11-01`, or `derived` and the snapshot |
| `sourceRecordId` | the key in the source, for example a DBLP key or an edge-support pointer |
| `inputPath`, `outputPath` | where it was read; where it was written, when known |
| `ruleVersion` | the code rule, for example `hadoop-team-pair/2` |
| `runId` | hash of job, code version, input digest, configuration digest and attempt; no clock |
| `counters`, `textHash` | step counters for the record; `sha256:` of any text it carries |

## 2. One real trace

Question **g11** of Experiment E-r2, asked of the live service on 2026-11-22: *"Who are the coauthors of Dimiter Vakarelov between 1996 and 2009?"* The answer returned three coauthors, the same three as the question's label ([queryset]). This trace follows one of them, Ruaan Kellerman.

| Step | What exists | Evidence |
|---|---|---|
| **Source** | DBLP release 2026-11-01, extract `dblp-2026-11-01-head-496732.xml`, sha256 `8fbededa…61280`. Record `reference/spatial/BalbianiGKV07`, 2007, four authors | [A1 manifest] `sourceInputs`; [queryset] `g11`; the record check in [audit] |
| **Hadoop** `run-ffb7ec3c87d530292ca763cd9bc0b418` | `dblp-extract` makes work `doi:10.1007/978-1-4020-5587-4_7` with four mentions (rule `hadoop-dblp-extract/1`); `team-pair` makes the pair (`scid-v1:6cd19763…`, `scid-v1:d0a2c537…`), team size 4, positions 3 and 4 (`hadoop-team-pair/2`) | Records read from the **local** replay P0, which has the same run ID as A1-r5; 81 of 82 compared rows equal, the other being the `config` row ([evaluation.md](evaluation.md) section 3.1). Files pinned in [P0 sums], lines 22 and 23 |
| **Entity resolution** `run-80b09d73f99c855f28fc436be1a48500` | Nothing merged: both researchers are `UNLINKED` (no canonical link). Vakarelov has no decision ID and identity confidence 0 | [E-r2] `IdentityFact` (`resolutionStatus`, `decisionIds`, `nodeIdentityConfidence`); Kellerman's `coauthorIdentityStatus` in the edge fact |
| **Spark** `run-f0ef773361c316dad065439b2b9875f1` | Edge `coedge-v1:9100fcff2f43396229c4bb56fcf8ed5c`, window 1996-2009, 1 joint publication, 2007 to 2007, plus one `edge-support` row naming the work | Values in the [E-r2] edge fact; the run in [A3 manifest]. The same edge ID is in local Spark run `run-1312cff6955d76b0bd27baf2978f972d` ([P0 sums], lines 543 and 583) |
| **Stores** | `COAUTHORED_WITH` in Neptune, `edge-support` in DynamoDB; run COMPLETED by loader pass A4-r5-r2 | [experiments.md](experiments.md) section 2.1 |
| **Retrieval** | Template `coauthor-edges/1`: 3 rows, 96 ms, every row from that Spark run | [E-r2] `explain.graphCalls`, `versions.graphElementRunIds` |
| **Evidence** | `ev-coauthor-edge-bc859b589761b2dc9017366f2b0fefb4` in bundle `eb-12f61baf35b5cf4933a1059fed1189b4`; `inputPath` `neptune:COAUTHORED_WITH;dynamodb:edge-support`; `textHash` `sha256:ecd419d6…4fb82` | [E-r2] `evidence.graphEvidence` |
| **Claim** | `claim-3`, VERIFIED: *"In 1996-2009, Dimiter Vakarelov coauthored 1 publications with scid-v1:6cd1… (2007-2007)"*, citing that item and the identity item | [E-r2] `answer.claims` |
| **Answer and audit** | `qry-17953132814872c87c8be50424894`, `rag-workflow/11`, Claude Haiku 5.5, 2 model calls, answer hash `sha256:caf9cb6e…6d59b` | [E-r2] `explain` |
| **Independent check** | Phase 16 audit: all 8 edge checks true; DBLP record found, year equal, both names among its authors | [audit]. A script against the **local** graph, not Neptune; no person added a verdict |

Three things this trace also shows. The claim text uses the fixed wording "1 publications", because the verifier accepts only the canonical rendering. The answer names the coauthor by ID in the claim and by display name in the evidence. And the identities rest on single mentions, so the edge says that two DBLP author positions are on one paper, not that anyone's identity was resolved.

Replay (offline, repository root, needs `jq`; replayed 2026-11-24):

```text
jq -c 'select(.queryRef=="g11") | {queryId: .answer.queryId, servedRun, claim: (.answer.claims[2] | {claimId, verificationStatus, evidenceIds}), answerHash: .explain.answerHash, bundleId: .evidence.bundleId}' docs/agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl
{"queryId":"qry-17953132814872c87c8be50424894","servedRun":"run-f0ef773361c316dad065439b2b9875f1","claim":{"claimId":"claim-3","verificationStatus":"VERIFIED","evidenceIds":["ev-identity-resolution-fe898acecec07296c2a0e46c4355a8f8","ev-coauthor-edge-bc859b589761b2dc9017366f2b0fefb4"]},"answerHash":"sha256:caf9cb6ec5d3599b4566eb8fd7d291bce2130d245e8d2f3ef293facbefb6d59b","bundleId":"eb-12f61baf35b5cf4933a1059fed1189b4"}

jq -c '.provenanceAudit.items[] | select(.evidenceId=="ev-coauthor-edge-bc859b589761b2dc9017366f2b0fefb4") | {valid: .graphCheck.valid, works}' docs/agent-runs/phase-16/verification/frozen/p16-evaluation/raw/suite-run-01/2-graph-correctness/graph-correctness.json
{"valid":true,"works":[{"dblpKey":"reference/spatial/BalbianiGKV07","dblpRecordFound":true,"dblpYearEqualsWorkYear":true,"namesInDblpAuthors":true,"researcherDisplayNames":["Dimiter Vakarelov","Ruaan Kellerman"],"workId":"doi:10.1007/978-1-4020-5587-4_7"}]}
```

The DBLP extract is gitignored. `shasum -a 256` of the local copy on 2026-11-24 gave the `8fbededa…61280` above.

## 3. Sources

| Dataset | Version | Used in A and B as | License and role |
|---|---|---|---|
| DBLP | release 2026-11-01 | head prefixes: A 4,446,033 bytes, B 25,315,029 bytes | CC0; seed of works and authors |
| OpenAlex | retrieved 2026-11-04 (`--sv openalex`) | works and authors samples | CC0; topics, institutions, author IDs |
| Crossref | retrieved 2026-11-04 | works sample | CC0 for factual metadata; abstracts stay under publisher or author copyright. DOI metadata |
| ORCID | `SYNTHETIC` | three synthetic files | no real ORCID record is committed |

**ORCID, note of 2026-11-28 (P17-LATE-04).** A and B used the synthetic ORCID files above and were not rerun. Separately, 63 real public ORCID records were fetched anonymously from pub.orcid.org on 2026-11-28 (one run; 138 iDs selected from those the committed samples already publish, rule `orcid-real-by-sample-ids/1`; 64 requests, 63 records kept, the run stopped at request 64 on its byte cap ([fetch counts](agent-runs/phase-17/verification/p17-late-04/orcid-fetch-summary-counts.json))) into the git-ignored cache `datasets/.cache/orcid/real-2026-11-28/` only; no real ORCID record, name or iD list is committed. They were used in one local rerun of the committed-sample pipeline (version label `pub.orcid.org-v3.0-2026-11-28`; Hadoop `run-41dcd1009c1dd90b6cfbde45177e0b26`, resolve `run-260a4cac3ad126a8b4e5f4f89ca56bad`, Spark `run-630387e105a651835929861de261bf21`), not on AWS. Work IDs in several source records went from 40 to 45; ORCID people are not identity-resolved, so the larger researcher count (205 to 3,576) is inflation, not linkage ([graph-analytics.md](graph-analytics.md) section 13, item 6). The human deletes the cache and the local outputs with real ORCID data after the course grade is final, no later than 2026-12-31. Sources: [approval record](agent-runs/phase-17/human-gate-orcid-real-subset.md), [fetch report](agent-runs/phase-17/agent-reports/P17-LATE-04b-dataset-engineer.md), [rerun report](agent-runs/phase-17/agent-reports/P17-LATE-04c-spark-engineer.md), [run files](agent-runs/phase-17/verification/p17-late-04/), manifest `datasets.orcid.subset_rule.integrated_run`.

The manifest [`dataset-manifest.yaml`](../datasets/dataset-manifest.yaml) holds URLs, hashes, licenses and personal-data notes. Both DBLP prefixes hold only `reference/` and `data/` records, a stated skew ([experiments.md](experiments.md) section 6). **Where the inputs sat:** A's manifest reads every input from `<artifact bucket>/bounded-run/course/inputs/`, staged create-only with a sha256 read-back. `raw/<source>/<version>/` is defined in the key layout ([storage.md](storage.md) section 4) but is not where A and B read from.

## 4. Hadoop jobs

### 4.1 Course job names and the jobs that exist

Job names from the course assignment's ["Detailed Hadoop requirements"](course-assignment.md#detailed-hadoop-requirements).

| Course | This repository | Change |
|---|---|---|
| J01 DblpExtractJob | `dblp-extract` | same |
| J02 SourceNormalizeJob | `source-normalize` | OpenAlex works and authors, Crossref, synthetic ORCID. OpenCitations, arXiv, S2 and Papers with Code are **not implemented** |
| J03 ExactIdentifierIndexJob, J04 ExactIdentifierJoinJob | `identifier-join` | **merged**: the map emits the keyed index, the reduce joins and flags conflicts |
| J05 BlockingKeyJob, J06 CandidateJoinJob | `block-size`, `blocking` | **merged**: the map emits block keys, the reduce emits candidate features. A pre-pass job, `block-size` (P04-LATE-02), counts the distinct members of every block key first, so the blocking mapper can split an oversize block into chunk groups of at most the bound before the shuffle (section 4.7) |
| J07 PublicationTeamJob, J08 CoauthorPairExpansionJob | `team-pair` | **merged**: one reduce per work writes teams, author rows and pairs |
| J09 GraphCandidateExportJob | `PipelineDriver` export and `Phase4JsonlExport` | **not a MapReduce job**: the driver copies part files to export folders and writes JSON lines. Match decisions come from entity resolution, so they are not in it |

Order of execution: dblp-extract, source-normalize, identifier-join, team-pair, block-size, blocking (block-size and blocking read `selected-works` from team-pair; every blocking map task also loads `block-size/oversize-keys`). `block-size` was added in P04-LATE-02, so runs A and B had the other five jobs only.

### 4.2 Common to all six jobs

| Item | Value |
|---|---|
| Combiner | none (no `setCombinerClass` in `modules/hadoop/src/main`) |
| Partitioner | `HashPartitioner` on the Text key, unless stated ([`JobSupport.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/JobSupport.scala) lines 92 to 121) |
| Reducers | `reducers.<job>`, else `defaultReducers` = 2. A and B used 2 per job ([A1 manifest] `partitionCounts`). `block-size` always uses `defaultReducers`: it is not in `RunConfig.JobNames` ([`RunConfig.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/RunConfig.scala) line 168), so a `reducers.block-size` key is refused |
| S3 input | staged inputs `<artifact>/bounded-run/course/inputs/<source>/`, or an earlier job's stream |
| S3 output | `<artifact>/bounded-run/course/out/attempt-<n>/<snapshot>/<runId>/<job>/<stream>/part-*` |
| Compression | Gzip map output; Gzip BLOCK `SequenceFile<Text,Text>` for entity streams; gzip JSON lines for audit streams |
| Idempotency | a job refuses an existing output directory. The run ID is a function of input bytes, settings, code and attempt. A complete run (`_SUCCESS`) is returned as is; a partial one is refused; nothing is overwritten. Retry means a new `--attempt` |
| Whole-pipeline fixture | [`PipelineSpec.scala`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/PipelineSpec.scala) (harness, simulated shuffle) and [`LocalJobRunnerSpec.scala`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/LocalJobRunnerSpec.scala) (real local job runner) over [`datasets/samples`](../datasets/samples/) |

Every reject is one `reject-v1` line (stage, source, record key, input path, offset, reason code, detail, run ID) and is counted; nothing is dropped silently. Counters are the enum [`Counters.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/Counters.scala). The lists below were read from the job code. Every job also increments `REJECTED` once per reject line, and a counter that stays 0 does not appear in a run manifest. identifier-join, team-pair and blocking also write a `stats` stream (`stats-v1`, one line per reducer), which is kept in the job directory and not exported.

### 4.3 dblp-extract (J01)

Code: [`DblpExtractJob.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/DblpExtractJob.scala) (`configure`, line 130), rule `hadoop-dblp-extract/1`.

| Item | Contract |
|---|---|
| Input format | `XmlRecordInputFormat`: whole top-level records. A record belongs to the split holding its start tag; the reader looks back 8 KiB for comment, CDATA and PI state |
| Input key, value | byte offset; `XmlChunk` (record text and status) |
| Mapper output | `works\u0001<workId>` to work JSON; `venues\u0001<venueId>` to venue JSON. Rejects and identifier evidence are written map-side |
| Partitioner | `HashPartitioner` |
| Reducer | `GroupResolver`: input all versions of one ID; output the deterministic winner to `works` plus one `mentions` row per author, or `venues`; `conflicts` |
| Counters | Map: `INPUT_RECORDS`, `ACCEPTED`, `REJECTED`, `XML_MALFORMED` (every parse failure, and bad encoding), `RECORD_TOO_LARGE`, `TRUNCATED_RECORD`, `MISSING_KEY`, `DBLPNOTE_STUB`, `UNSUPPORTED_RECORD_TYPE`, `EDITORS_NOT_AUTHORS`, `YEAR_INVALID`, `VENUE_ID_INVALID`, `VENUE_UNUSABLE`, `DOI_PERCENT_REJECTED`, `DOI_INVALID`, `ORCID_INVALID`, `EVIDENCE_EMITTED`, `SCHEMA_FAILURE`. Reduce: `DUPLICATE`, `CONFLICT`, `SCHEMA_FAILURE`, `WORKS_EMITTED`, `MENTIONS_EMITTED`, `VENUES_EMITTED` |
| Rejects | Map: `XML_MALFORMED`, `UNKNOWN_ENTITY`, `DTD_NOT_ALLOWED_IN_RECORD`, `BAD_ENCODING`, `RECORD_TOO_LARGE` (1 MiB), `TRUNCATED_RECORD`, `MISSING_KEY`, `DBLPNOTE_STUB`, `UNSUPPORTED_RECORD_TYPE`, `MISSING_TITLE`, `BLANK_AUTHOR_NAME`, `BAD_ID`, `SCHEMA_FAILURE`. Reduce: `SCHEMA_FAILURE`; `JSON_MALFORMED` and `OTHER` guard against an unreadable value or an unknown stream |
| Fixture | [`XmlRecordInputFormatSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/XmlRecordInputFormatSpec.scala) (every split size), [`XmlRecordScannerSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/XmlRecordScannerSpec.scala) (splits at record boundaries), [`DblpRecordParserSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/DblpRecordParserSpec.scala) (entities, pinned DTD), [`EdgeCasesSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/EdgeCasesSpec.scala) (Unicode), [`RepairPassSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/RepairPassSpec.scala) (split at every offset, missing venue, bad year), [`SecureXmlHostileSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/SecureXmlHostileSpec.scala), [`MissingFieldSpec`](../tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/MissingFieldSpec.scala). Repeated authors: [`PairExpansionSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/PairExpansionSpec.scala). Multiline titles: [`UnicodeAdversarialSpec`](../tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/UnicodeAdversarialSpec.scala) line 298 (a title with a line break and a tab becomes one line). Limit: no test puts a multiline title on a split boundary; [`XmlAdversarialSpec`](../tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/XmlAdversarialSpec.scala) reads a file at every split size with line breaks in tags, between elements and between records |

### 4.4 source-normalize (J02)

Code: [`SourceNormalizeJob.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/SourceNormalizeJob.scala) (`configure`, line 278). Rules `hadoop-openalex-works/1`, `hadoop-openalex-authors/1`, `hadoop-crossref-works/1`, `hadoop-orcid-xml/1`.

| Item | Contract |
|---|---|
| Input format | `MultipleInputs`: `BoundedLineInputFormat` (JSON lines, 8 MiB bound) for three sources; `WholeFileInputFormat` for ORCID XML |
| Input key, value | byte offset; `XmlChunk` |
| Mapper output | `<stream>\u0001<source>\u0002<id>` to record JSON, so one DOI in two sources is not a conflict |
| Partitioner | `HashPartitioner` |
| Reducer | `GroupResolver`; output `works`, `mentions`, `venues`, `topics`, `institutions`, `enrichment`, `work-topic-links`, `conflicts` |
| Counters | Map: `INPUT_RECORDS`, `ACCEPTED`, `REJECTED`, `MISSING_KEY`, `XML_MALFORMED` (ORCID), `BAD_ENCODING`, `RECORD_TOO_LARGE`, `DOI_PERCENT_REJECTED`, `DOI_INVALID`, `ORCID_INVALID`, `ROR_NORMALIZED`, `ROR_INVALID`, `YEAR_INVALID`, `VENUE_ID_INVALID`, `EVIDENCE_EMITTED`, `NO_AUTHOR_NAME`, `INSTITUTION_NO_ID`, `TOPIC_NO_ID`, `SCORE_INVALID`, `DUPLICATE` (a repeated topic), `SCHEMA_FAILURE`. Reduce: `DUPLICATE`, `CONFLICT`, `SCHEMA_FAILURE`, `WORKS_EMITTED`, `MENTIONS_EMITTED`, `VENUES_EMITTED`, `TOPICS_EMITTED`, `INSTITUTIONS_EMITTED`, `AUTHOR_ENRICHMENT_EMITTED`, `WORK_TOPIC_LINKS_EMITTED` |
| Rejects | Map: `JSON_MALFORMED`, `MISSING_ID`, `BAD_ID`, `MISSING_TITLE`, `BLANK_AUTHOR_NAME`, `RECORD_TOO_LARGE`, `BAD_ENCODING`, `OTHER` (an institution without a name), `SCHEMA_FAILURE`; ORCID XML also `XML_MALFORMED`, `DTD_NOT_ALLOWED_IN_RECORD`, `UNKNOWN_ENTITY`. Reduce: as 4.3 |
| Fixture | [`SamplesLogicSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/SamplesLogicSpec.scala), [`EnrichmentLinksSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/EnrichmentLinksSpec.scala), [`BoundedInputSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/BoundedInputSpec.scala), [`LocalJobRunnerSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/LocalJobRunnerSpec.scala) |

### 4.5 identifier-join (J03 and J04)

Code: [`IdentifierJoinJob.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/IdentifierJoinJob.scala) (`configure`, line 122), rule `hadoop-identifier-join/1`.

| Item | Contract |
|---|---|
| Input format | `MultipleInputs` of `SequenceFileInputFormat`: `works`, `institutions`, `enrichment` |
| Input key, value | record ID; record JSON |
| Mapper output | `id\u0001<scheme:value>` to a member row (doi, arxiv, orcid, openalex, s2, ror); `work\u0001<workId>` and `mention\u0001<mentionId>` to key lists; `srckey\u0001<source>:<sourceRecordId>` to work ID |
| Partitioner | `HashPartitioner` |
| Reducer | all members of one key; output `identifier-links` (2 or more members, at most 1,000 listed), `conflicts` and `stats` |
| Counters | Map: `INPUT_RECORDS`, `ACCEPTED`, `REJECTED`, `IDENTIFIER_KEYS_SEEN`, `SCHEMA_FAILURE`. Reduce: `IDENTIFIER_KEYS_SINGLETON`, `IDENTIFIER_LINKS_EMITTED`, `CONFLICT`, `DUPLICATE` |
| Rejects | Map: `SCHEMA_FAILURE`. Reduce: none; a conflict is an output, not a reject |
| Fixture | [`IdentifierJoinLogicSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/IdentifierJoinLogicSpec.scala), [`StageBJobsSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/StageBJobsSpec.scala) |

### 4.6 team-pair (J07 and J08)

Code: [`TeamPairJob.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/TeamPairJob.scala) (`configure`, line 86), rule `hadoop-team-pair/2`.

| Item | Contract |
|---|---|
| Input format | `SequenceFileInputFormat` on the `works` streams of J01 and J02 |
| Input key, value | work ID; work JSON |
| Mapper output | identity |
| Partitioner | `HashPartitioner` on work ID, so every source of one work meets in one reducer |
| Reducer | picks one record per work (most authors, then source, then hash); output `selected-works`, `teams`, `author-papers`, `pair-candidates` (canonical order, 1-based positions), `large-team-pairs`, `team-overflow`, `conflicts`, `stats`. A team above `maxTeamSize` (default 100) distinct members is written but gets no `pair-candidates` row: it still goes to `team-overflow`, and its full pair set (same record, key and provenance as `pair-candidates`) is streamed to `large-team-pairs`, up to 10,000 members (`TeamLogic.LargeTeamMemberCeiling`); above that only the `team-overflow` record is written |
| Counters | Map: `INPUT_RECORDS`. Reduce: `SELECTED_WORKS_EMITTED`, `CROSS_SOURCE_WORK`, `TEAMS_EMITTED`, `EMPTY_TEAM`, `AUTHOR_PAPERS_EMITTED`, `EMITTED_PAIRS`, `OVERSIZED_TEAM`, `LARGE_TEAM_PAIRS_EMITTED` (rows in `large-team-pairs`), `LARGE_TEAM_PAIRS_SKIPPED` (teams above 10,000 members), `DUPLICATE`, `SCHEMA_FAILURE`, `REJECTED` |
| Rejects | Map: none (identity). Reduce: `SCHEMA_FAILURE` (an invalid work, author row, team or pair). `OVERSIZED_TEAM` is an overflow reason, not a reject; the pairs of an oversized team are in `large-team-pairs` |
| Fixture | [`TeamLogicSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/TeamLogicSpec.scala), [`PairExpansionSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/PairExpansionSpec.scala), [`StageBJobsSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/StageBJobsSpec.scala) |

Researcher IDs here are provisional: one `scid-v1` per mention, making no identity claim.

### 4.7 blocking (J05 and J06)

Code: [`BlockingJob.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJob.scala) (`configure`, line 184), rule `hadoop-blocking/2`, with the cap `hadoop-blocking/2+blocking-candidate-cap/1`. Pre-pass: [`BlockSizeJob.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockSizeJob.scala) (`configure`, line 277), rule `hadoop-block-prepass/1` (`BlockingLogic.BlockPrePassRuleVersion`). The pre-pass rule is the `ruleVersion` of the `block-size` job manifest and its `jobGraph` entry and is in every `oversize-keys` line. It is not in `PipelineDriver.RuleVersions`, so run IDs, the run manifest's top-level `ruleVersions` and the export manifest are unchanged ([module README](../modules/hadoop/README.md), "Block size bound before the reducer").

**block-size (pre-pass, P04-LATE-02).** Runs just before `blocking`, over the same input.

| Item | Contract |
|---|---|
| Input format | `SequenceFileInputFormat` on `team-pair/selected-works` |
| Mapper output | `BlockingLogic.mapWork` with `OversizeIndex.Empty`: the same `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>` keys and member JSON as `blocking` (one key rule for both jobs); nothing else is written |
| Partitioner | `BlockPartitioner` with `BlockGroupingComparator`, as `blocking` |
| Reducer | `BlockSizeLogic.reduce`: the exact count of DISTINCT members per block key (a repeated member ID counts once), O(1) state plus at most `MaxIndexEntries` boundary IDs. Output `oversize-keys` (`block-oversize-v1`, gzip JSON lines, not exported): one line per key above its bound (`maxBlockSize`, or `min(maxBlockSize, 200)` for `NAME_CJK_FIRST1_LEN`) with `size`, `bound`, `chunks`, `boundaries` (the member IDs at distinct ranks `bound, 2 * bound, ...`), `ruleVersion`, `runId`, `inputPath` |
| Counters | Group `ScholarChainBlockPrePass`, in the job and run manifests: `PREPASS_INPUT_RECORDS`, `PREPASS_SCHEMA_FAILURE`, `PREPASS_KEYS`, `PREPASS_MEMBERS`, `PREPASS_OVERSIZE_KEYS`, `PREPASS_BOUNDARIES`, `PREPASS_KEYS_OVER_CEILING` |
| Rejects | none: an invalid work is only counted (`PREPASS_SCHEMA_FAILURE`); `blocking` rejects the same record |

**blocking.**

| Item | Contract |
|---|---|
| Input format | `SequenceFileInputFormat` on `team-pair/selected-works`; every map task also loads `block-size/oversize-keys` (`BlockSizeJob.loadIndex`; the directory must hold `_SUCCESS`, else the task fails) |
| Input key, value | work ID; work JSON |
| Mapper output | `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>` to compact member JSON. A member of an oversize key goes instead to `blockchunk\u0001<type>\u0001<key>\u0001<chunk>/<chunks>/<size>\u0001<memberId>\u0001<valueHash>` (same value), where `chunk` is found by binary search of the member ID over the key's boundaries. Normal blocks are emitted as before |
| Partitioner | `BlockPartitioner` on the block part (the first three key parts; four for `blockchunk`), with `BlockGroupingComparator`: a secondary sort that streams one block, or one chunk, in a fixed order |
| Reducer | `BlockingLogic.reduce` for a plain block, at most `maxBlockSize` 500 members in memory; `BlockingLogic.reduceChunk` for one chunk of an oversize block, at most the bound. Output `match-candidates` (features in [0, 1]), `block-overflow` and `stats` |
| Giant groups | a block above 500 emits no candidate: its members go to `block-overflow`. Since P04-LATE-02 the pre-pass finds such a block first and the mapper splits it into chunk groups of at most the bound, so the whole group no longer reaches one reducer; the reducer of chunk 0 writes the block's one `BLOCK_SUMMARY`, with `boundStage: "pre-pass"`. Above `BlockSizeLogic.MaxIndexEntries` (100,000 entries: one per oversize key plus one per boundary) the list is not loaded, the reducer-side bound applies as before (`boundStage: "reducer"`), and `PREPASS_INDEX_OVER_CEILING` is counted. Coarse CJK blocks above 200 are dropped and counted (with the pre-pass, their chunk groups only count and write no `BLOCK_CHUNK` row). B also used the cap K = 5 (a hash ring, no randomness): 774,173 kept, 3,193,055 dropped. B ran before the pre-pass existed |
| Counters | Map: `INPUT_RECORDS`, `ACCEPTED`, `REJECTED`, `SCHEMA_FAILURE`, `BLOCKING_KEYS_EMITTED`, `MENTIONS_WITHOUT_NAME_KEY`, `MENTIONS_WITHOUT_ANY_KEY`, `OVERSIZED_TEAM_CONTEXT_SKIPPED`, `NAME_KEYS_CJK_EMITTED`, `NAME_CJK_NAME_TOO_LONG`, `NAME_CJK_INVALID_TEXT`. Reduce: `BLOCKS_SEEN`, `BLOCK_MEMBERS`, `BLOCK_SINGLETON`, `OVERSIZED_BLOCK`, `BLOCK_OVERFLOW_MEMBERS`, `NAME_CJK_COARSE_BLOCKS_DROPPED`, `MATCH_CANDIDATES_EMITTED`, `PAIR_DEDUP_SKIPPED`, `DUPLICATE`, `CONFLICT`, `SCHEMA_FAILURE`, `REJECTED`; with the cap on, `CAP_BLOCKS_CAPPED`, `CAP_MEMBERS_CAPPED`, `CAP_CANDIDATES_DROPPED`, `CAP_CANDIDATES_KEPT`. Group `ScholarChainBlockPrePass` (zero, so absent, in a normal run): `PREPASS_INDEX_OVER_CEILING` (map tasks that did not load the list), `PREPASS_CHUNK_OVER_BOUND` (chunk groups above the bound; only if the blocking input differed from the pre-pass input) |
| Rejects | Map: `SCHEMA_FAILURE` (an invalid work). Reduce: `JSON_MALFORMED` (an unreadable member), `SCHEMA_FAILURE` (an invalid candidate). `BLOCK_EXCEEDS_MAX_BLOCK_SIZE`, `COARSE_BLOCK_DROPPED` and `OVERSIZED_TEAM_CONTEXT_SKIPPED` are overflow reasons, not rejects |
| Fixture | [`BlockingLogicSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/BlockingLogicSpec.scala), [`CandidateCapSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/CandidateCapSpec.scala), [`CjkBlockingSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/CjkBlockingSpec.scala), [`StageBJobsSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/StageBJobsSpec.scala), [`BlockPrePassSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/BlockPrePassSpec.scala) (pre-pass and chunk re-keying; goldens in [`p04-late-02/`](../modules/hadoop/src/test/resources/p04-late-02/), captured on `7931eeb` before the change by [`BlockPrePassGolden`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/BlockPrePassGolden.scala), sha256 pinned) |

What the pre-pass changes, per the [module README](../modules/hadoop/README.md) ("Block size bound before the reducer"): `match-candidates` and the `blocking` job's `ScholarChainCounters` values are the same as before for the same input (checked by `BlockPrePassSpec` against the goldens at `maxBlockSize` 500, 3, 2 and 5 and a synthetic case). The `BLOCK_CHUNK` rows of an oversize block now come from one reducer per chunk, so their order in `block-overflow` and the part files they land in changed; their bytes did not. `BLOCK_SUMMARY` gains the last field `boundStage` (schema still `overflow-v1`).

### 4.8 Export (J09)

Code: [`PipelineDriver.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/PipelineDriver.scala) and [`Phase4JsonlExport.scala`](../modules/hadoop/src/main/scala/org/scholarchain/hadoop/Phase4JsonlExport.scala), version `hadoop-jsonl-export/2`. No mapper, reducer or partitioner: it runs in the driver's JVM after the jobs.

| Item | Contract |
|---|---|
| Input | the finished run's part files; `SequenceFile` key and value as above |
| Output | `<run>/<stream>/` copies for Spark, then `_run-manifest.json`, then `_SUCCESS`; and `<curated>/curated/hadoop/<snapshot>/<runId>/phase4-jsonl/`: `selected-works`, `match-candidates`, `pair-candidates`, `works` (`.jsonl`) and `export-manifest.json`, written last |
| Ordering, memory | bounded external sort by key, then JSON text |
| Compression | copies keep their codec; JSON lines are uncompressed |
| Rejects | one value that fails its contract fails the whole export before anything is written |
| Idempotency | create-only. A folder that already holds the same bytes is accepted; anything else is refused |
| Counters | lines and sha256 per file in the manifest |
| Fixture | [`Phase4JsonlExportSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/Phase4JsonlExportSpec.scala), [`PipelineDriverExportSpec`](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/PipelineDriverExportSpec.scala) |

## 5. Entity resolution

| Item | Value |
|---|---|
| Input | `curated/hadoop/<snapshot>/<hadoopRun>/phase4-jsonl/`; every file is checked against the manifest's sha256 and line count |
| Output | `curated/entity-resolution/<snapshot>/<erRunId>/`: decisions by task and outcome, canonical links, review queue, invalid and overflow lines, adjudications, `manifest.json` last |
| Schemas | `resolution-decision-v1`, `canonical-link-v2`, `resolution-review-v1` |
| Invariant | input = accepted + rejected + unresolved + conflict + overflow + invalid, per task |
| Idempotency | same input and settings give the same run ID and bytes; an existing key with other bytes is refused |
| Model provenance | model, prompt ID and prompt sha256 on each adjudicated decision. Malformed replies fail closed to UNRESOLVED |

Details: [entity-resolution.md](entity-resolution.md) sections 9 and 14. Its sentence that no producer stages the input predates Phase 15: the Hadoop step wrote it in A and B.

## 6. Spark jobs

Code under [`modules/spark`](../modules/spark/README.md); code version `spark-analytics/1`. Spark reads Hadoop and entity-resolution outputs only, never raw sources.

### 6.1 Common to all jobs

| Item | Value |
|---|---|
| Snapshot and windows | one snapshot per run. Inclusive windows 1960-1995, 1996-2009 and 2010-2029; a record counts in each window that holds its year |
| Partitions | course settings `graph` 8, `output` 1, `shuffle` 8 ([`spark-analytics.conf`](../modules/spark/conf/course/spark-analytics.conf)). Every keyed shuffle of jobs 1 to 12 names one `HashPartitioner(partitions.graph)` |
| Joins | RDD shuffle joins (`join`, `cogroup`, `leftOuterJoin`); co-partitioned sides stay narrow |
| Broadcast | none: no broadcast join and no broadcast variable. Only the configuration-sized window list is captured in closures |
| Coalesce | none. The only repartitions are in jobs 11 and 13 |
| Persistence | `MEMORY_AND_DISK` for an RDD read more than once; each fixed-point round unpersists the previous one |
| Checkpoints | reliable, to HDFS `checkpointDir`, every round or level of jobs 4 to 8 where iterative; none elsewhere |
| Driver memory | 4 GB, client mode ([workflow module](../infra/terraform/modules/workflow/main.tf) line 530). The driver holds settings, manifests and at most `driverRowLimit` 1,000 rows per action. No node, edge or pair table is collected. A3-r5: 426 driver actions, largest 1,000 rows |
| Invariants | A3-r5 checked 110, 0 failures ([A3 manifest]). A failed invariant is recorded, and the loader refuses the run |
| Output root | `<graph>/graph/spark/<snapshot>/<runId>/<table>/`; an existing run directory is refused |
| Drops | `drop-records` (`drop-record-v1`): stage, `INTEGRITY` or `POLICY`, reason, key, source |

### 6.2 Inputs, outputs and partition columns

| Job | Input tables (schema) | Output tables (schema) | Partition columns |
|---|---|---|---|
| read-inputs | Hadoop and ER run directories; manifests checked | validated RDDs | none |
| 1 [canonical tables](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/CanonicalTablesJob.scala) | `selected-works`, `works` (`work-v1`); `author-papers` (`authorship-v1`); `venues`, `topics`, `institutions` (`-v1`); links (`canonical-link-v1` or `v2`); decisions (`resolution-decision-v1`) | `researchers` (`researcher-v1`), `researcher-resolution` (`-v2`), `works` (`work-v1`), `work-resolution` (`-v1`), `authored` (`authorship-v1`), `published-in` (`graph-edge-v1`), `venues`, `topics`, `institutions` (`-v1`) | none |
| 2 [coauthor graph](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/CoauthorGraphJob.scala) | `pair-candidates` (`coauthor-pair-candidate-v2`); job 1 tables | `coauthor-edges` (`coauthor-edge-v1`), `edge-support` (`-v1`) | `window_label` |
| 3 [statistics](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/CollaborationStatsJob.scala) | `authored`, `coauthor-edges`, resolution | `collaboration-stats` (`-v1`), `researcher-uncertainty` (`-v2`); after jobs 4 to 8, `researcher-metrics` (`-v1`) | `window_label` |
| 4 [components](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/ComponentsJob.scala) | window graph: stats nodes and edges | `component-membership`, `components` (`component-v1`), `component-summaries` (`component-summary-v1`) | `window_label` |
| 5 [paths and distances](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/SampledBfs.scala) | window graph; configured pairs | `path-evidence` (`-v1`), `distance-estimates` (`distance-estimate-v1`) | `window_label` |
| 6 [communities](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/CommunitiesJob.scala) | window graph | `community-membership`, `communities` (`community-v1`), `cross-community-edges` (`-v1`) | `window_label` |
| 7 [bridges](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/CommunitiesJob.scala) (line 256) | window graph, job 6 | `bridges` (`bridge-v1`) | `window_label` |
| 8 [k-core](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/ComponentsJob.scala) (line 197) | window graph | `coreness` (`-v1`) | `window_label` |
| 9 [temporal](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/TemporalJob.scala) | metrics and memberships of consecutive windows | `temporal-changes`, `community-matches`, `window-summaries` (`-v1`) | `window_pair`; `window_label` |
| 10 [summaries](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/SemanticSummariesJob.scala) | stats, metrics, communities, paths, works, venues | `semantic-summaries` (`semantic-summary-v1`), no model call | `summary_kind`, `window_label` |
| 11 [export](../modules/spark/src/main/scala/org/scholarchain/spark/Export.scala) | every table above; resolver files | Parquet tables, three byte-copied resolver tables, manifests | per table; `drop_category`; `task` |
| 12 [loader edges](../modules/spark/src/main/scala/org/scholarchain/spark/jobs/LoaderEdgesJob.scala) | `work-topic-links`, `enrichment`, job 1 tables | HAS_TOPIC `work-topic-links` (`work-topic-link-v1`), `affiliation-edges` (`affiliation-edge-v1`), `loader-drop-records` | none; `drop_category` |
| 13 [loader export](../modules/spark/src/main/scala/org/scholarchain/spark/LoaderExport.scala) | job 11 and 12 tables | 10 Neptune CSV layouts (`neptune-opencypher-csv-v1`), 12 JSON-lines tables | none |

A schema written `-v1` or `-v2` is the table's singular name with that version; the exact string of all 57 A3-r5 outputs is in [A3 manifest] `outputs`. Two edge kinds there are small or empty: HAS_TOPIC 120 rows, AFFILIATED_WITH 0.

### 6.3 Shuffles, state and checks

| Job | Shuffle boundaries and join strategy | Repartition | Cache; checkpoint | Invariants (A3-r5) and main counters |
|---|---|---|---|---|
| read-inputs | one `distinct` (policy versions) | none | rejects persisted; none | manifest checks; records read per stream, decisions by path |
| 1 | 15 stages: `groupByKey`, `join`, `leftOuterJoin`, `cogroup`, `reduceByKey` by work, link, member, node or mention ID | none | works, positions, nodes, AUTHORED; none | 7; `nodes/<status>`, `positions/<status>`, `workLink/<status>`, `worksWithoutYear` |
| 2 | `cogroup` by work; `aggregateByKey` by (A, B, window) | none | per-work outcome, pairs, edges; none | 7 (pair completeness, no self-loop, canonical order, one edge per pair and window); `edges/<window>`, `supportRows/<window>` |
| 3 | `join` twice, `aggregateByKey`, `reduceByKey` by researcher and window; final join narrow | none | statistics; none | 3 (metric relations, degree sums); `researchers/<window>`, `uncertainCoauthorRows` |
| 4 | one `union` + `reduceByKey` per round | none | round state; every round | 3 (converged, size); `components`, `singletons`, `iterations` |
| 5 | `join` with adjacency, `reduceByKey`, `subtractByKey` per level | none | level state; every level | 1 (path valid); `pathQueries/<status>`, `distanceEstimates` |
| 6 | two `reduceByKey` per round | none | round state; every round | 1; `communities`, `communitySize/<bucket>`, `changedInLastRound` |
| 7 | `join`, `reduceByKey`, `groupByKey`; sampled Brandes adds one BFS and one backward step per level | none | sources, levels; every level | 1; `betweennessSources`, `bridgingResearchers` |
| 8 | `join` + `groupByKey` per round | none | round state; every round | 2 (converged, bounds); `coreness/<bucket>` |
| 9 | `leftOuterJoin`, self-join, `reduceByKey`, `fullOuterJoin` | none | windows and matches; none | 0 recorded; `communityContinued`, `communityMatches` |
| 10 | `leftOuterJoin`, `join`, `groupByKey` by researcher, anchor, path, work | none | summaries; none | 1 (validator); `summaries/<kind>` |
| 11 | one `repartition(partitions.output, …)` per Parquet table | yes | none | 35 (round trip of every table, byte copies); rows per table |
| 12 | `leftOuterJoin`, `join`, `cogroup`, `groupByKey`, `reduceByKey` (13 steps) | none | links, authors, references, edges; none | 6; `hasTopic`, `affiliatedWith`, `authorsJoined` |
| 13 | one `repartitionAndSortWithinPartitions` per table, keyed by `:ID`; `fullOuterJoin` key check | yes | rows; none | 43 (file validation, keys equal); `rows/<layout>` |

Hot keys are bounded: a work holds at most `maxTeamSize` 100 expanded authors, and edge aggregates keep at most 20 work IDs. This holds for `pair-candidates`, Spark's only pair input; the pairs of larger teams, up to 10,000 members, exist only in the Hadoop job stream `team-pair/large-team-pairs`, which is not exported and not read by Spark. Definitions and algorithm limits are in [graph-analytics.md](graph-analytics.md) section 5; step tables are in the [module README](../modules/spark/README.md). Stage metrics of the real run are in `_spark-metrics.json` beside [A3 manifest].

**Hand-checkable graphs** (triangle plus pendant, two cliques with a bridge, star, disconnected graph): [`AnalyticsFixturesSpec`](../modules/spark/src/test/scala/org/scholarchain/spark/AnalyticsFixturesSpec.scala) and [`GraphFixturesSpec`](../modules/spark/src/test/scala/org/scholarchain/spark/GraphFixturesSpec.scala).

## 7. Stores

| Store | What the loader writes | Key and idempotency |
|---|---|---|
| S3 | source copies, context text, load reports, rejections | create-only, content-addressed |
| Neptune | 5 node labels, 5 relationship types, with `runId` on each element | user `:ID`s; a staged set already loaded with the same hash is not resubmitted |
| DynamoDB | 11 loader tables keyed by entity and `<runId>#<window>` | read first: absent written, equal skipped, different rejected |
| S3 Vectors | up to the vector cap; key `<runId>/<summaryId>` | text stored once per (hash, model, dimension) |
| Ledger, pointer | `RunLedger` steps and lease; pointer `active`/`spark-run` | pointer moves only when the run is COMPLETED |

A re-run of one run ID with different bytes is refused whole (`RUN_CONTENT_CHANGED`) before any write. `RESOLVES_TO`, `DERIVED_FROM` and `SUPPORTED_BY` edges are not loaded: support is reached through `edge-support`. See [storage.md](storage.md) sections 4 to 9.

## 8. Evidence and answer

| Record | Holds | Provenance |
|---|---|---|
| Evidence item (`evidence-v1`) | one graph fact or semantic hit, with its text hash | store read (`neptune:…;dynamodb:…`), Spark run, snapshot, rule `rag-evidence-builder/2` |
| Bundle | items split into `graphEvidence` and `semanticContext` | ID hashes the query and item IDs |
| Claim (`answer-claim-v1`) | canonical text, evidence IDs, verdict, uncertainty | query, workflow version, snapshot |
| Audit (`rag-query-audit-v2`) | plan, prompts (sha256), models, templates, versions, latencies, answer hash | keyed by session and query ID; 30-day default expiry |

A semantic hit can support a labelled description only, never a count or a path. The verifier uses no model ([runtime-agents.md](runtime-agents.md) sections 11 to 13).

## 9. Counts that reconcile

| Step | A | B |
|---|---|---|
| DBLP records in; rejected | 10,500; 0 | 50,000; 2,295 |
| DBLP works + enrichment works | 10,500 + 85 = 10,585 | 47,704 + 85 = 47,789 |
| Selected works (32 work IDs in several sources: all OpenAlex with Crossref, none with DBLP; derived, [DOI check](agent-runs/phase-17/verification/doi-overlap.txt)) | 10,553 | 47,757 |
| Works with a team + without authors | 7,358 + 3,195 | 36,907 + 10,850 |
| Oversized teams; pairs (note 2026-11-28: these runs predate the `large-team-pairs` change, P04-LATE-01; the pair counts are `pair-candidates` only) | 0; 7,250 | 38; 370,176 |
| Match candidates = identity + work input | 518,867 = 52,882 + 465,985 | 774,173 = 718,765 + 55,408 |
| Identity accepted / unresolved / conflict | 983 / 24,603 / 1 | 68,587 / 23,013 / 7,502 |
| Researchers; AUTHORED | 11,090; 11,702 | 86,395; 120,440 |
| Edge-support rows; coauthor edges | 7,250; 6,893 | 370,176 - 1,408 = 368,768; 280,150 |
| Summaries = vectors loaded + withheld | 28,976 = 1,000 + 27,976 | 164,071 = 8,397 + 155,674 |

Sources: [A1 manifest], [B1 manifest], [A3 manifest], [B3 manifest] and the combined summaries [A], [B]. In B, 1,408 pairs and 421 job 1 rows were dropped as `MERGED_WORK_NON_REPRESENTATIVE_RECORD`. B has 120,790 author-paper rows and 120,440 AUTHORED rows; how the 421 split between works and authorships is not recorded here. B's 50,000 in, 47,705 accepted and 47,704 works differ by one between the last two; the manifest does not say which record.

B's loader stage **failed**: its Neptune loads did not complete, and one nodes load recorded `OUT_OF_MEMORY_ERROR`. A separate follow-up completed the load after the instance class and LOW parallelism changed together, so the fix cannot be attributed to either, and B has no loader result comparable with A ([experiments.md](experiments.md) section 2.2; [incident record](incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md)).

**Gaps in the lineage.** (1) A and B's S3 objects and stores were destroyed with the stack; what remains is the committed redacted manifests and the local replay. (2) The local Hadoop and Spark files behind section 2 are gitignored; the repository pins them by sha256 only. (3) The local graph is close to the deployed one, not identical: 11,096 against 11,090 researchers ([evaluation.md](evaluation.md) section 3.1). (4) Model decisions in entity resolution vary between runs (A2-r2 to A2-r5 failed closed 5, 7, 5 and 9 times; [experiments.md](experiments.md) section 6, item 4). (5) The CJK key version is implied by the blocking rule version, not recorded on its own.

## 10. Source names

| Name | Path |
|---|---|
| [A1 manifest] | [`_run-manifest.json`](agent-runs/phase-15/verification/experiments/p15-a1-hadoop-10k-r5/stages/hadoop/report/_run-manifest.json) |
| [B1 manifest] | [`_run-manifest.json`](agent-runs/phase-15/verification/experiments/p15-b1-hadoop-50k/raw-run-04/stages/hadoop/report/_run-manifest.json) |
| [A3 manifest] | [`_run-manifest.json`](agent-runs/phase-15/verification/experiments/p15-a3-spark-10k-r5/stages/spark/candidates/run-f0ef773361c316dad065439b2b9875f1/_run-manifest.json); the `_spark-metrics.json` is [here](agent-runs/phase-15/verification/experiments/p15-a3-spark-10k-r5/spark/_spark-metrics.json) |
| [B3 manifest] | [`_run-manifest.json`](agent-runs/phase-15/verification/experiments/p15-b3-spark-50k/raw-run-01/stages/spark/candidates/run-6754312695924b7e3721448d02a21ed1/_run-manifest.json) |
| [A], [B] | [combined A](agent-runs/phase-15/verification/derived/combined/combined-a/experiment-summary.json), [combined B](agent-runs/phase-15/verification/derived/combined/combined-b/experiment-summary.json) |
| [E-r2] | [`queries.jsonl`](agent-runs/phase-15/verification/experiments/p15-e-retrieval-modes-r2/queries.jsonl), entry `g11` |
| [queryset] | [`queryset.json`](../experiments/p15-e-retrieval-modes-r2/queryset.json) |
| [audit] | [`graph-correctness.json`](agent-runs/phase-16/verification/frozen/p16-evaluation/raw/suite-run-01/2-graph-correctness/graph-correctness.json), `provenanceAudit` |
| [P0 sums] | [`SHA256SUMS`](agent-runs/phase-16/verification/p0-local-preflight/SHA256SUMS) |
