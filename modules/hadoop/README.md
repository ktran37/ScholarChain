# ScholarChain Hadoop module (first-stage batch pipeline)

Owner: `hadoop-engineer`. Package `org.scholarchain.hadoop`. Scala 3.3.9, Hadoop 3.4.1
(`org.apache.hadoop.mapreduce` API), core contracts only through `Contracts.read` / `Contracts.write`
(`CoauthorPairCandidate.canonical`, `MatchCandidate.canonical`, `StableIds`, `Doi.canonical`,
`PairOrder`). The module turns raw DBLP XML, OpenAlex, Crossref and (synthetic) ORCID samples into
curated, provenance-tagged intermediate records for Phase 5 (entity resolution) and Phase 6 (Spark).
It makes no identity decision.

## Job graph

```text
dblp XML ----------------> [1 dblp-extract] ----------+
openalex works/authors ---> [2 source-normalize] -----+--> works, mentions, venues, topics,
crossref works ----------->                           |    institutions, enrichment,
orcid synthetic XML ------>                           |    work-topic-links
                                                      v
        works + institutions + enrichment --> [3 identifier-join] --> identifier-links
        works                             --> [4 team-pair]       --> teams, author-papers,
                                                                      pair-candidates,
                                                                      team-overflow, selected-works
        team-pair/selected-works          --> [5 blocking]        --> match-candidates,
                                                                      block-overflow
```

The numbers are the order of execution in `PipelineDriver` (the work-order job numbers are
different: team-pair runs before blocking because blocking reads `selected-works`). A job whose
input streams are all empty is skipped and listed under `skippedJobs` in the run manifest.

| Job | Input | Map key / value | Shuffle key | Reducer |
|---|---|---|---|---|
| `dblp-extract` | DBLP XML via `XmlRecordInputFormat` (byte-level record scan, whole records, key = byte offset) | `works\u0001<workId>` -> work JSON; `venues\u0001<venueId>` -> venue JSON; rejects and evidence written map-side | `<stream>\u0001<id>` | `GroupResolver`: duplicates (equal content), conflicts (different content, deterministic winner), then winner -> `works` + one `mentions` row per author, or `venues` |
| `source-normalize` | OpenAlex works / authors (JSON lines), Crossref works (JSON lines), ORCID XML (whole file per record) via `MultipleInputs` | as above, plus `topics`, `institutions`, `enrichment`, `work-topic-links` | `<stream>\u0001<source>\u0002<id>` (grouping per source and id, so the same DOI in two sources is not a conflict) | `GroupResolver` |
| `identifier-join` | `SequenceFile` streams `works`, `institutions`, `enrichment` | `id\u0001<scheme:value>` -> member row; `work\u0001<workId>`, `mention\u0001<mentionId>` -> key list; `srckey\u0001<source>:<sourceRecordId>` -> work ID | the same | `IdentifierJoinLogic.reduce` |
| `team-pair` | `SequenceFile` stream `works` | identity (workId -> work JSON) | workId | `TeamLogic.resolve` |
| `blocking` | `team-pair/selected-works` | `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>` -> compact member JSON | full key; partitioned and grouped by the first three parts | `BlockingLogic.reduce` (streams, at most `maxBlockSize` members in memory) |

## Streams and schemas

Entity streams are `SequenceFile<Text, Text>` (key = id, value = one JSON record), BLOCK compressed
with Gzip. Audit streams are gzip JSON text lines (`TextOutputFormat`, no key). Every JSON record
that is a core contract is written by `Contracts.write` and reads back with `Contracts.read`.

| Stream | Format | Record | Key |
|---|---|---|---|
| `works` | SequenceFile | core `WorkRecord` (authors and their mentions inside, in order) | workId |
| `mentions` | SequenceFile | core `AuthorMention` | mentionId |
| `venues`, `topics`, `institutions` | SequenceFile | core `Venue`, `Topic`, `Institution` | their id |
| `enrichment` | SequenceFile | core `AuthorEnrichment` (OpenAlex authors) | `A<digits>` |
| `work-topic-links` | SequenceFile | core `WorkTopicLink` (rank = position in the source list) | `workId\|topicId` |
| `teams` | SequenceFile | core `PublicationTeam` | workId |
| `author-papers` | SequenceFile | core `AuthorshipRecord` | `mentionId\|workId` |
| `pair-candidates` | SequenceFile | core `CoauthorPairCandidate` v2 (canonical order, `PairOrder`; 1-based `authorPositionA/B`) | `researcherA\|researcherB\|workId` |
| `selected-works` | SequenceFile | core `WorkRecord`, the one representation per work ID | workId |
| `match-candidates` | SequenceFile | core `MatchCandidate` | candidateId |
| `identifier-links` | SequenceFile | `identifier-link-v1` (below) | `scheme:value` |
| `rejects` | gzip text | `reject-v1` (below) | |
| `conflicts` | gzip text | `conflict-v1` (below) | |
| `overflow` (`team-overflow`, `block-overflow`) | gzip text | `overflow-v1` (below) | |
| `invalid-orcid-evidence`, `identifier-evidence` | gzip text | `identifier-evidence-v1` | |
| `stats` | gzip text | `stats-v1`, one line per reducer (job directories only, not exported) | |

### Reject format `reject-v1`

One JSON line, fixed field order: `rejectSchemaVersion`, `stage`, `source`, `recordKey`,
`inputPath`, `offset` (a JSON number; byte offset for XML and JSON lines, -1 if unknown),
`reasonCode`, `detail` (cut to 300 characters), `runId`. A malformed record is counted and written
here; it is never dropped silently. Reason codes: `MISSING_KEY`, `MISSING_TITLE`,
`BLANK_AUTHOR_NAME`, `XML_MALFORMED`, `DTD_NOT_ALLOWED_IN_RECORD`, `UNKNOWN_ENTITY`,
`DBLPNOTE_STUB`, `UNSUPPORTED_RECORD_TYPE` (`www`, `person`), `RECORD_TOO_LARGE`,
`TRUNCATED_RECORD`, `BAD_ENCODING` (invalid bytes in a JSON line or an ORCID file),
`SCHEMA_FAILURE` (a core `Left`), `JSON_MALFORMED`,
`MISSING_ID`, `BAD_ID`, `OVERSIZED_TEAM`, `OTHER`. A code is part of the output contract.

### `conflict-v1`

Same id with different content (`GroupResolver`): `stream`, `source`, `id`, `rule`
(`min(sourceRecordId, contentHash)`), `winnerContentHash`, `winnerSourceRecordId`, `losers[]`,
`untrackedContents`, `valuesSeen`, `runId`. Team source selection (`team-pair`, rule
`team-source-selection`) and identifier checks (`kind`: `SAME_KEY_DIFFERENT_ENTITIES`,
`SAME_WORK_DIFFERENT_IDS`, `SAME_MENTION_DIFFERENT_IDS`, `SAME_SOURCE_KEY_DIFFERENT_IDS`) use the
same envelope. `SAME_SOURCE_KEY_DIFFERENT_IDS` (`identifier-join`, stream `works`): one source record
key (`id` = `<source>:<sourceRecordId>`, e.g. `dblp:a/b/1`) appears in works with different work IDs
(a repeated DBLP key with different DOIs); `workIds[]` lists them (smallest 64) and `rowsSeen` counts
the rows. It is evidence only: no work ID is changed or dropped.

### `overflow-v1`

`kind` `TEAM`: `workId`, `teamSize`, `wouldEmitPairs`, `maxTeamSize`, `teamEmitted: true`,
`pairsEmitted: 0`. `kind` `BLOCK_TYPE_SKIPPED` (in `block-overflow`, written by the blocking
mapper): `reasonCode` `OVERSIZED_TEAM_CONTEXT_SKIPPED`, `blockType` `COAUTHOR_CONTEXT`, `workId`,
`teamSize`, `maxTeamSize`: the work's COAUTHOR_CONTEXT blocks were not built because the team is
above `maxTeamSize`. `kind` `BLOCK_CHUNK`: `blockType`, `blockKey`, `memberKind`, `chunkIndex`,
`memberIds[]` (at most `maxBlockSize` ids per chunk). `kind` `BLOCK_SUMMARY`: `blockType`,
`blockKey`, `size` (members seen, adjacent duplicates removed), `maxBlockSize`, `chunks`,
`candidatesEmitted: 0`, `reasonCode` `BLOCK_EXCEEDS_MAX_BLOCK_SIZE`, `fallback`.

### `identifier-link-v1`

`linkSchemaVersion`, `key`, `scheme` (`doi`, `arxiv`, `orcid`, `openalex`, `s2`, `ror`),
`members[]` (`type` `work` / `mention` / `institution` / `author-enrichment`, `id`, `source`,
`count`), `memberCount`, `valuesSeen`, `truncated` (more than `maxLinkMembers` members: the
smallest are kept), `conflict`, `ruleVersion`, `runId`. A key with one member is counted
(`IDENTIFIER_KEYS_SINGLETON`) and not written.

## Counters

One group, enum `ScholarChainCounters` (Hadoop group name is the enum class name). Required:
`INPUT_RECORDS`, `ACCEPTED`, `REJECTED`, `DUPLICATE`, `CONFLICT`, `OVERSIZED_BLOCK`,
`OVERSIZED_TEAM`, `EMITTED_PAIRS`, `MISSING_KEY`, `SCHEMA_FAILURE`. Source and rule specific:
`DBLPNOTE_STUB`, `UNSUPPORTED_RECORD_TYPE`, `EDITORS_NOT_AUTHORS`, `XML_MALFORMED`,
`BAD_ENCODING`, `RECORD_TOO_LARGE`, `TRUNCATED_RECORD`, `DOI_PERCENT_REJECTED`, `DOI_INVALID`, `ORCID_INVALID`,
`ROR_NORMALIZED`, `ROR_INVALID`, `YEAR_INVALID`, `VENUE_ID_INVALID`, `EVIDENCE_EMITTED`,
`WORKS_EMITTED`, `MENTIONS_EMITTED`, `TOPICS_EMITTED`, `INSTITUTIONS_EMITTED`, `VENUES_EMITTED`,
`AUTHOR_ENRICHMENT_EMITTED`, `WORK_TOPIC_LINKS_EMITTED`, `SCORE_INVALID`, `INSTITUTION_NO_ID`,
`TOPIC_NO_ID`, `NO_AUTHOR_NAME`, `TEAMS_EMITTED`, `AUTHOR_PAPERS_EMITTED`, `EMPTY_TEAM`,
`CROSS_SOURCE_WORK`, `SELECTED_WORKS_EMITTED`, `BLOCKS_SEEN`, `BLOCK_SINGLETON`, `BLOCK_MEMBERS`,
`MATCH_CANDIDATES_EMITTED`, `PAIR_DEDUP_SKIPPED`, `BLOCK_OVERFLOW_MEMBERS`,
`BLOCKING_KEYS_EMITTED`, `OVERSIZED_TEAM_CONTEXT_SKIPPED`, `IDENTIFIER_LINKS_EMITTED`,
`IDENTIFIER_KEYS_SINGLETON`, `IDENTIFIER_KEYS_SEEN`, `VENUE_UNUSABLE`, `MENTIONS_WITHOUT_NAME_KEY`,
`MENTIONS_WITHOUT_ANY_KEY`. The `*_EMITTED` counters of reducer-written streams equal the number of
rows in the stream. Per-job counters are in `<job>/_job-manifest.json` and in
`_run-manifest.json`.

`VENUE_UNUSABLE` (DBLP): the record has a venue name that cannot be a valid Venue (for example
`<journal>★</journal>`, punctuation only, so the folded name is empty). The Venue is validated
before anything is emitted; there is no reject and no `SCHEMA_FAILURE`. The work is accepted once
without a `venueId`, so `ACCEPTED + REJECTED == INPUT_RECORDS` holds.

`OVERSIZED_TEAM` is counted by `team-pair` only. The blocking mapper counts the same condition
(a work whose team is above `maxTeamSize`) as `OVERSIZED_TEAM_CONTEXT_SKIPPED`, so a work is not
counted twice under one name across jobs. `DUPLICATE` in `blocking` is an identical repeated member;
the same member ID with different content is a `CONFLICT` (the member that sorts first is kept).

## Partitioning, compression, sizes

- Reducers are explicit: `RunConfig.reducersFor(job)` (`reducers.<job>`, else `defaultReducers`,
  default 2). Partitioner: `HashPartitioner` on the Text shuffle key (a byte hash, so a key always
  reaches the same reducer for a fixed reducer count); `blocking` uses `BlockPartitioner`
  (`String.hashCode` of the block part of the key) with `BlockGroupingComparator`, so every member
  of a block reaches one reducer, sorted by (member id, value hash): a secondary sort.
- Map output and job output are Gzip compressed (`GzipCodec`, no native library needed; Snappy can
  replace it by changing `JobSupport.Codec` where the native library is guaranteed). Entity
  streams: `SequenceFile` BLOCK compression.
- Bounds (`RunConfig`): `maxTeamSize` 100 (4,950 pairs; a larger team is NOT expanded and NOT
  dropped: the team and author-papers rows are written, an explicit `team-overflow` line records
  the size and the pair count that would have been emitted, `OVERSIZED_TEAM` is counted),
  `maxBlockSize` 500 (a block of more members is `OVERSIZED_BLOCK`: its member ids are streamed to
  `block-overflow` in chunks, no candidate is emitted, nothing is dropped; the fallback is a
  second-level key in Phase 5 or a rerun with a larger bound; the reducer never holds more than
  `maxBlockSize` members), `maxRecordBytes` 1 MiB (XML record buffer), `maxLinkMembers` 1000.
  A block at the bound emits up to `maxBlockSize*(maxBlockSize-1)/2` = 124,750 candidates.
- Hard ceilings (`RunConfig.problems` refuses a run above them): `maxTeamSize` 1,000 and
  `maxBlockSize` 20,000. The ceiling is the memory bound: `team-pair` builds all pair rows of one
  work in memory (not streamed), 1,000 authors = 499,500 rows (roughly 0.3 to 0.5 GB of JSON before
  object overhead), so give reducers a heap to match when raising `maxTeamSize`. The `blocking`
  reducer streams its pairs and holds only the member buffer (20,000 members is about 10 MB).
- Order independence above the tracking bound: `GroupResolver` (64 distinct contents per id),
  `TeamLogic` (64 per work ID) and `IdentifierJoinLogic` (`maxLinkMembers`) keep the SMALLEST keys
  of the winner rule (evicting larger ones), so the winner, the listed losers, `DUPLICATE` and
  `untrackedContents` are identical for every arrival order. Values outside the tracked set are
  counted in `untrackedContents` (or `valuesSeen`), not listed.
- JSON-lines input is bounded by `mapreduce.input.linerecordreader.line.maxlength` (default 8 times
  `maxRecordBytes` = 8 MiB, set by `SourceNormalizeJob.configure` unless already set).
  `BoundedLineInputFormat` (not Hadoop's `LineRecordReader`, which skips a longer line silently)
  hands a longer line to the mapper as a `TooLarge` chunk; it is counted `RECORD_TOO_LARGE` and
  written to `rejects` with the line's byte offset. At most limit + 1 bytes of a line are buffered.
- ORCID XML files are decoded with their declared charset; an unknown or non-ASCII-compatible
  charset, or bytes invalid in it, is rejected `BAD_ENCODING` (no fallback to UTF-8).
- XML record scanner (`XmlRecordScanner`), byte level and ASCII-compatible by design:
  - Comments `<!-- -->`, CDATA sections `<![CDATA[ ]]>` and processing instructions `<? ?>` are
    skipped as markup, between records and inside a record: a `<article` or `</article` in one is
    text, not a record start or end. The state is a constant-size flag plus a run counter; nothing
    is buffered outside a record.
  - Split boundaries: a record belongs to the split that contains the offset of its start `<`. A
    split cannot know from its own bytes whether it starts inside a comment, CDATA section or PI, so
    its reader starts scanning `scholarchain.xml.splitLookbackBytes` (default 8 KiB; the cost is
    that many extra bytes per split) before the split start, reads that stretch only for its markup state (a record that starts before the split
    start belongs to the previous split and is discarded) and returns records that start at or
    after the split start. Limit: markup that began more than the lookback before a split start is
    not seen, and a record-like tag inside such a very long comment/CDATA/PI after the boundary can
    still be taken as a record. DBLP has no such markup.
  - A record whose end tag names another record type (`<article>...</inproceedings>`), or that is
    cut off by a new record start, is `XML_MALFORMED` (reject detail names the end tag and the record
    key). Scanning resumes after that end tag, or AT the nested record start, so the next valid
    record is not lost.
  - A file with a UTF-16 or UTF-32 byte order mark, or NUL-padded UTF-16/32 text with no mark and
    no declaration, is refused like a declared UTF-16 file: the DBLP reader fails the task with an
    `IOException` whose message starts `BAD_ENCODING` (a loud failure, never zero records without an
    error); the ORCID whole-file reader writes a `BAD_ENCODING` reject. A UTF-8 BOM is accepted.
- JSON lines are decoded strictly as UTF-8 in `BoundedLineInputFormat`: a line with invalid bytes is
  not turned into U+FFFD text but rejected `BAD_ENCODING` (counted `BAD_ENCODING` and `REJECTED`),
  with the line's byte offset. Earlier runs counted this under `XML_MALFORMED`, which was
  inaccurate; an ORCID file with bad bytes is now counted `BAD_ENCODING` too. `RepairPassSpec`
  test 9 pins it in this module.
- A UTF-8 byte order mark at the start of a JSON-lines file is stripped by `BoundedLineReader` (the
  first line is parsed normally; offsets and `length` still count the 3 bytes). Pinned in
  `RepairPassSpec` (P4-WO-09).

## Blocking and features

Block types and keys (all from `TextNorm.fold`: NFKD, marks removed, `Locale.ROOT` lower case):
`NAME_INITIALS` (`surname|first initial`), `NAME_TOKEN` (sorted distinct tokens joined by `+`),
`AFFILIATION_SURNAME` (`surname|first affiliation segment`), `COAUTHOR_CONTEXT`
(`surname|initial#coauthor surname|initial`, one key per coauthor), `TITLE_YEAR` (first six title
tokens and the year), `VENUE_YEAR` (venue id and year). A pair that shares several
`COAUTHOR_CONTEXT` keys is emitted once, by the block with the smallest common key
(`PAIR_DEDUP_SKIPPED` counts the skipped copies). A key over 512 characters is cut and made unique
with a hash. The block `blockSize` is the member count.

Features (`featureVersion` `blocking-features-v1`, all finite in [0, 1], symmetric):

- mention pairs: the six `name-features-v1` features of `NameFeatures.pair` (`surname_equal`,
  `first_initial_equal`, `initials_compatible`, `given_prefix_compatible`, `token_jaccard`,
  `edit_similarity`) plus `same_work`, `same_source`, `orcid_match` (both ORCIDs present and
  equal), `orcid_conflict` (both present and different), `affiliation_token_jaccard`;
- work pairs: `title_token_jaccard`, `year_equal`, `venue_equal`, `doi_equal`,
  `author_count_ratio` (smaller / larger), `same_source`.

A candidate says two members share a block. It is not a decision.

## Pre-resolution identity (read this before Phase 5 and 6)

Phase 4 has no resolved researchers, but the core validators require researcher IDs
(`orcid:`, `openalex:A`, `s2author:` or `scid-v1:`) in `PublicationTeam.researcherIds`,
`AuthorshipRecord.researcherId` and `CoauthorPairCandidate.researcherA/B`; a mention ID
(`am-v1:`) is rejected. The provisional researcher ID of a mention is
`StableIds.identityId(mentionId)` (`scid-v1:<hash32>`), the singleton cluster of that one mention
(`ProvisionalIdentity`, policy `singleton-mention/v1`). It makes no identity claim:

- two mentions of one person get two different provisional IDs; an ORCID or OpenAlex author ID is
  deliberately not promoted to a researcher ID here;
- every `AuthorshipRecord` has `resolutionConfidence` 0.0 (no resolution was performed) and
  `PublicationTeam.unresolvedMentionIds` is empty (the provisional IDs are in `researcherIds`);
- the mapping mention -> provisional ID is a pure function, so Phase 5 re-maps teams,
  authorships and pair candidates by joining on the mention ID (`author-papers` has both);
- derived records carry `provenance.sourceDataset` `DERIVED`, `sourceVersion` = the dataset
  snapshot, `inputPath` = the input stream directories, `ruleVersion` of the job, `runId`.

## Work and mention ID collisions across sources

A work ID is derived from the DOI, and a mention ID from (work ID, ordinal), so the same DOI read
from DBLP, OpenAlex and Crossref gives the SAME work ID and the same mention IDs for equal
ordinals, with possibly different name spellings. The `works` and `mentions` exports keep every
source's record (nothing is merged; sources are in `provenance.sourceDataset`), therefore the
`mentions` export can hold several rows with one mention ID. Downstream jobs use one record per
work ID: `team-pair` picks it (most authors, then source ID, then content hash; independent of
order), writes it to `selected-works`, lists the others in a `conflicts` line (`CROSS_SOURCE_WORK`),
and `blocking` reads only `selected-works`. A consumer that joins on mention ID must account for
this; resolving it is a core / Phase 5 decision.

## Run layout, idempotency, run manifest

```text
<outputRoot>/<datasetSnapshot>/<runId>/<job>/<stream>/part-*     one directory per job and stream
<outputRoot>/<datasetSnapshot>/<runId>/<job>/_SUCCESS, _job-manifest.json
<outputRoot>/<datasetSnapshot>/<runId>/<export>/part-<job>-<stream>-<original name>
<outputRoot>/<datasetSnapshot>/<runId>/_run-manifest.json, _SUCCESS
```

Export streams (Spark reads these): `works`, `mentions`, `venues`, `topics`, `institutions`,
`enrichment`, `work-topic-links`, `identifier-links`, `selected-works`, `teams`, `author-papers`,
`pair-candidates`, `match-candidates`, `rejects`, `conflicts`, `overflow`, `invalid-orcid-evidence`,
`identifier-evidence`. The driver copies the part files after the last job (the job directories
stay as the audit trail), then writes `_run-manifest.json`, then `_SUCCESS`; `_SUCCESS` means the
export is complete.

`runId` = `StableIds.runId("pipeline", codeVersion, inputDigest, configDigest, attempt)` from the
content of every input file, the settings and the attempt (`PipelineDriver.deriveRunId`). The
configuration digest also includes the built-in pipeline version, job rule versions and core
schema versions, independently of a custom `--code-version`. Thus schema or producer upgrades
derive a fresh run directory even when the caller keeps that label fixed. The default pipeline
version is `hadoop-pipeline/2`; regenerate v1 pair output with the upgraded pipeline rather than
reusing an old `_SUCCESS` directory. The same inputs, settings and producer versions give the same
run directory. Re-running with the same run ID: if `_SUCCESS`
exists nothing runs and the existing manifest is returned; if the directory exists without
`_SUCCESS` the driver REFUSES and names it. The code never deletes or overwrites. Use a new
`--attempt` (new run ID) or a new output root. There is no shared mutable state: all state is in
the Hadoop `Configuration` and the output directories.

Both manifests record `executor`: `hadoop-job-runner` for a job submitted to Hadoop (local job
runner or YARN, `HadoopExecutor`) and `in-memory-harness` for a test-harness run (real task classes,
SIMULATED shuffle, not MapReduce). A harness result is therefore never indistinguishable from a real
run; `PipelineSpec` asserts it. Do not cite an `in-memory-harness` manifest as evidence of a
MapReduce run.

`_run-manifest.json` (`run-manifest-v1`): `runId`, `executor`, `datasetSnapshot`, `codeVersion`, `ruleVersions`,
`sourceVersions`, `config` (bounds, reducers), `jobGraph[]` (job, input stream directories, output
directory, rule version, reducers, counters), `skippedJobs`, `sourceInputs[]` (path and sha256 of
each input file), `outputs` (per export stream: sources, part files), `partitionCounts`,
`observed` (max team size, largest pair expansion, largest emitted pairs for one work, largest
blocking group with type and key, oversized blocks, peak members buffered in one reducer) and
`variable` (timings; the only part that differs between runs). Each job directory also has
`_job-manifest.json` with input sha256 and counters.

## How Spark should consume it

- Read `<run>/<export>/part-*`. Names beginning with `_` or `.` (`_SUCCESS`, `.crc`) are not data.
- Entity streams: `sc.sequenceFile[Text, Text](path)`; copy the `Text` to a `String` immediately
  (Hadoop reuses the object), then `Contracts.read[T](json)` from `core`; treat a `Left` as a data
  error. Gzip text streams: `spark.read.text` (the codec is chosen by the `.gz` extension).
- Read only the run directory whose `_SUCCESS` exists and whose `_run-manifest.json` you checked
  (counters, input sha256, config).
- The `works` and `mentions` exports hold every source's record (see the collision note); use
  `selected-works` for one record per work ID.
- Nothing here is final: `match-candidates` are candidates, researcher IDs are provisional,
  `block-overflow` and `team-overflow` list the work that was deferred, `identifier-links` are
  exact-key links only.

## Local run

Tests (no cluster):

```text
sbt hadoop/test
sbt check
```

`PipelineSpec` runs the whole driver over the committed samples with a harness executor (Hadoop
task contexts, real mapper, reducer, partitioner and comparator classes, SIMULATED in-memory
shuffle: not a MapReduce run). `LocalJobRunnerSpec` runs the same driver through the Hadoop local
job runner (`Job.waitForCompletion`, `mapreduce.framework.name=local`); it needs
`org.apache.hadoop:hadoop-mapreduce-client-common` on the test classpath. The build supplies it;
absence fails the integration tests. The local-runner repeat test also checks pair positions against
the emitted author-paper rows.

Command line (Hadoop is `Provided`, so use the test classpath; needs the local job runner
dependency; EMR runs go through approved scripts, not this README):

```text
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local \
  --output-root /tmp/scholarchain-out --snapshot snapshot-2026-11-05 \
  --dtd datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml 'datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml' \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"
```

Options: `--max-link-members`, `--code-version`, `--attempt`. Exit code 0 on success (also when the
run was already complete), 2 on failure.

## Known limits

- Pair records use `coauthor-pair-candidate-v2`: `authorPositionA` and `authorPositionB` preserve
  the selected source work's author positions (1-based), associated with the corresponding canonical
  researcher IDs. Author-paper rows retain the core's 0-based `AuthorshipRecord.authorOrdinal`.
  Consumers of v1 pair records must regenerate them; missing positions are not invented on read.
  Convention for Phase 5/6: `authorPositionA/B` are ONE-BASED (= ordinal + 1), while
  `AuthorMention.ordinal` and `AuthorshipRecord.authorOrdinal` are ZERO-BASED. A join between
  mentions/authorship and pair candidates should convert with `AuthorPosition` (core); this is a
  convention no core validator enforces. v1 -> v2 is a breaking change: v1 records are refused
  with `UNSUPPORTED_SCHEMA_VERSION` and positions are not invented. The repo contains no stored v1
  pair output (no committed pair-candidates data); the only in-repo producers and consumers are
  `modules/core`, `modules/hadoop` and the adversarial tests (spark, storage, rag and services are
  stubs). External consumers: none known to the repo; not verified outside it.
- Researcher IDs in `teams`, `author-papers` and `pair-candidates` are provisional singleton
  identities (`scid-v1:` of the mention ID), which pass `IdFormat`; they are not resolved
  researchers (F14, by design for Phase 4).
- `TextNorm.fold` works on code points (supplementary-plane letters are kept). Format characters
  (Unicode category Cf: soft hyphen U+00AD, U+200B..U+200D, U+2060, U+FEFF, directional marks) are
  DELETED, not separators, so `Ann M<U+00AD>üller` folds to `ann muller`. Other non-letters stay
  separators.
- Truncation is by code point: the first initial, the 440-char cut of a long block key, the
  affiliation and title cuts in blocking members and the 300-char reject detail never leave half of
  a surrogate pair (`TextNorm.cut`, `TextNorm.firstCodePoint`); `first_initial_equal` and
  `given_prefix_compatible` compare code points.
- Spaceless names (CJK such as `王小明`) are ONE token: `surnameInitial` needs a given-name initial
  and `nameToken` needs two tokens, so such a name gets no `NAME_INITIALS` or `NAME_TOKEN` key and
  is blocked only by the other keys (`AFFILIATION_SURNAME` needs an affiliation, `COAUTHOR_CONTEXT`
  needs the coauthors' keys and so on). The count is now visible in the blocking job:
  `MENTIONS_WITHOUT_NAME_KEY` (one per mention with neither key, single-token Latin names
  included) and `MENTIONS_WITHOUT_ANY_KEY` (one per mention with no block key of any type).
  Counting only: no key and no candidate changed. The key policy remains a DESIGN DECISION for
  `entity-resolution-engineer` (Phase 5): whether to split native-script names into surname and
  given name (script-aware rule), key on the whole token, or add a character n-gram key.
- Venues: a work gets a `venueId` (`dblp-venue:<key prefix>`) only when the record has a venue name
  (`journal` / `booktitle`) and the Venue row passes the core contract; that Venue row is exported
  with it. Records without a name (book series, reference works, data: 10 works in the committed
  DBLP sample) have NO `venueId`; no venue name is invented from the key. `VENUE_YEAR` blocks and
  `venue_equal` therefore do not cover them.
- A DBLP `year` that is not an integer (`abc`, `20x0`, `2020a`) is counted `YEAR_INVALID` and the
  work is emitted without a year, the same as an out-of-range year.
- A repeated source key with different DOIs yields two work IDs; both are kept and a
  `SAME_SOURCE_KEY_DIFFERENT_IDS` conflict line makes it visible (see `conflict-v1`).
- Not this module (`Doi.canonical` in `core`, owner `domain-engineer`): since WO-07 core rejects
  Unicode Cc and Cf characters inside a DOI, raw or percent-encoded. Edge cases, pinned in
  `RepairPassSpec` (P4-WO-09) as observations, not defect claims: `String.trim` strips edge
  characters at or below U+0020, so an edge NUL or US is dropped rather than rejected; non-ASCII
  spaces (NBSP U+00A0, U+2028, U+2029) inside the suffix are NOT rejected and are kept verbatim
  (verified through `Doi.canonical`). Whether that is intended is a `domain-engineer` decision.

- DBLP `www` / `person` records are rejected `UNSUPPORTED_RECORD_TYPE`; editors are never authors.
- ORCID input is the synthetic sample only; no ORCID bulk data is fetched.
- `abstractTextRef` is never set (no source gives a reference).
- Identifier join uses exact keys; it does not decide identity.
- Oversized teams and blocks are deferred, not solved (see Partitioning, compression, sizes).
