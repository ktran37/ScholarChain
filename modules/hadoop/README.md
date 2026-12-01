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
                                                                      large-team-pairs,
                                                                      team-overflow, selected-works
        team-pair/selected-works          --> [5 block-size]      --> oversize-keys (pre-pass,
                                                                      not exported)
        team-pair/selected-works
          + block-size/oversize-keys      --> [6 blocking]        --> match-candidates,
                                                                      block-overflow
```

The numbers are the order of execution in `PipelineDriver` (the work-order job numbers are
different: team-pair runs before blocking because blocking reads `selected-works`). A job whose
input streams are all empty is skipped and listed under `skippedJobs` in the run manifest.
`block-size` (P04-LATE-02) is the blocking pre-pass; see "Block size bound before the reducer"
below.

| Job | Input | Map key / value | Shuffle key | Reducer |
|---|---|---|---|---|
| `dblp-extract` | DBLP XML via `XmlRecordInputFormat` (byte-level record scan, whole records, key = byte offset) | `works\u0001<workId>` -> work JSON; `venues\u0001<venueId>` -> venue JSON; rejects and evidence written map-side | `<stream>\u0001<id>` | `GroupResolver`: duplicates (equal content), conflicts (different content, deterministic winner), then winner -> `works` + one `mentions` row per author, or `venues` |
| `source-normalize` | OpenAlex works / authors (JSON lines), Crossref works (JSON lines), ORCID XML (whole file per record) via `MultipleInputs` | as above, plus `topics`, `institutions`, `enrichment`, `work-topic-links` | `<stream>\u0001<source>\u0002<id>` (grouping per source and id, so the same DOI in two sources is not a conflict) | `GroupResolver` |
| `identifier-join` | `SequenceFile` streams `works`, `institutions`, `enrichment` | `id\u0001<scheme:value>` -> member row; `work\u0001<workId>`, `mention\u0001<mentionId>` -> key list; `srckey\u0001<source>:<sourceRecordId>` -> work ID | the same | `IdentifierJoinLogic.reduce` |
| `team-pair` | `SequenceFile` stream `works` | identity (workId -> work JSON) | workId | `TeamLogic.resolve` |
| `block-size` | `team-pair/selected-works` | `BlockingLogic.mapWork` (the blocking key rules, shared code): `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>` -> member JSON; nothing else is written | as `blocking` (`BlockPartitioner`, `BlockGroupingComparator`) | `BlockSizeLogic.reduce`: exact distinct-member count per key, O(1) state plus at most `MaxIndexEntries` boundary IDs; writes `oversize-keys` lines for keys above their bound only |
| `blocking` | `team-pair/selected-works`; loads `block-size/oversize-keys` in every map task | plain key `block\u0001<type>\u0001<key>\u0001<memberId>\u0001<valueHash>`; for an oversize key `blockchunk\u0001<type>\u0001<key>\u0001<chunk>/<chunks>/<size>\u0001<memberId>\u0001<valueHash>` (same value) | full key; partitioned and grouped by the first three parts (four for `blockchunk`) | `BlockingLogic.reduce` (plain block, at most `maxBlockSize` members in memory) or `BlockingLogic.reduceChunk` (one chunk of an oversize block, at most the bound) |

## Streams and schemas

Entity streams are `SequenceFile<Text, Text>` (key = id, value = one JSON record), BLOCK compressed
with Gzip. Audit streams are gzip JSON text lines (`TextOutputFormat`, no key). Every JSON record
that is a core contract is written by `Contracts.write` and reads back with `Contracts.read`.

| Stream | Format | Record | Key |
|---|---|---|---|
| `works` | SequenceFile | core `WorkRecord` (authors and their mentions inside, in order); ALL-SOURCE: one record per (source, work ID), so a cross-source work appears once per source | workId |
| `mentions` | SequenceFile | core `AuthorMention` | mentionId |
| `venues`, `topics`, `institutions` | SequenceFile | core `Venue`, `Topic`, `Institution` | their id |
| `enrichment` | SequenceFile | core `AuthorEnrichment` (OpenAlex authors) | `A<digits>` |
| `work-topic-links` | SequenceFile | core `WorkTopicLink` (rank = position in the source list) | `workId\|topicId` |
| `teams` | SequenceFile | core `PublicationTeam` | workId |
| `author-papers` | SequenceFile | core `AuthorshipRecord` | `mentionId\|workId` |
| `pair-candidates` | SequenceFile | core `CoauthorPairCandidate` v2 (canonical order, `PairOrder`; 1-based `authorPositionA/B`); teams with at most `maxTeamSize` distinct members only | `researcherA\|researcherB\|workId` |
| `large-team-pairs` | SequenceFile | the same record, key, provenance and order as `pair-candidates`, for teams ABOVE `maxTeamSize` (P04-LATE-01); job directory `team-pair/large-team-pairs` only, not exported, not read by Spark | `researcherA\|researcherB\|workId` |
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
`pairsEmitted: 0` (rows in `pair-candidates`), and since P04-LATE-01 `largeTeamPairsStream`
(`large-team-pairs`, where the team's pairs are), `largeTeamPairsEmitted` (rows written there,
`wouldEmitPairs` unless skipped), `largeTeamPairsSkipped` (true only above the ceiling),
`largeTeamMemberCeiling` (10,000) and `largeTeamRuleVersion` (`hadoop-large-team-pairs/1`, the
rule that wrote the large-team rows). The added fields are additive; the schema stays
`overflow-v1`. `kind` `BLOCK_TYPE_SKIPPED` (in `block-overflow`, written by the blocking
mapper): `reasonCode` `OVERSIZED_TEAM_CONTEXT_SKIPPED`, `blockType` `COAUTHOR_CONTEXT`, `workId`,
`teamSize`, `maxTeamSize`: the work's COAUTHOR_CONTEXT blocks were not built because the team is
above `maxTeamSize`. `kind` `BLOCK_CHUNK`: `blockType`, `blockKey`, `memberKind`, `chunkIndex`,
`memberIds[]` (at most `maxBlockSize` ids per chunk). `kind` `BLOCK_SUMMARY`: `blockType`,
`blockKey`, `size` (members seen, adjacent duplicates removed), `maxBlockSize`, `chunks`,
`candidatesEmitted: 0`, `reasonCode` `BLOCK_EXCEEDS_MAX_BLOCK_SIZE`, `fallback`, and since
P04-LATE-02 `boundStage` (last field; additive, the schema stays `overflow-v1`): `pre-pass` when
the `block-size` pre-pass found the block and the blocking mapper split it into chunks before the
shuffle, `reducer` when the block reached one reducer whole (no pre-pass directory given, or the
oversize list was above its ceiling).

### `block-oversize-v1` (`block-size/oversize-keys`, P04-LATE-02; not exported)

One gzip JSON line per block key whose DISTINCT member count is above its bound:
`oversizeSchemaVersion`, `blockType`, `blockKey`, `size` (distinct members), `bound`
(`maxBlockSize`, or `min(maxBlockSize, 200)` for `NAME_CJK_FIRST1_LEN`), `chunks`
(`ceil(size / bound)`), `boundaries[]` (the member IDs at distinct ranks `bound, 2 * bound, ...` in
the reducer's sort order), `ruleVersion` (`hadoop-block-prepass/1`), `runId`, `inputPath`. A key
whose boundaries would exceed the ceiling has `overCeiling: true` and no `boundaries`.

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
`CROSS_SOURCE_WORK`, `SELECTED_WORKS_EMITTED`, `LARGE_TEAM_PAIRS_EMITTED` (rows in
`large-team-pairs`), `LARGE_TEAM_PAIRS_SKIPPED` (teams above the large-team ceiling),
`BLOCKS_SEEN`, `BLOCK_SINGLETON`, `BLOCK_MEMBERS`, `MATCH_CANDIDATES_EMITTED`, `PAIR_DEDUP_SKIPPED`, `BLOCK_OVERFLOW_MEMBERS`,
`BLOCKING_KEYS_EMITTED`, `OVERSIZED_TEAM_CONTEXT_SKIPPED`, `IDENTIFIER_LINKS_EMITTED`,
`IDENTIFIER_KEYS_SINGLETON`, `IDENTIFIER_KEYS_SEEN`, `VENUE_UNUSABLE`, `MENTIONS_WITHOUT_NAME_KEY`,
`MENTIONS_WITHOUT_ANY_KEY`, `NAME_KEYS_CJK_EMITTED`, `NAME_CJK_NAME_TOO_LONG`,
`NAME_CJK_INVALID_TEXT`, `NAME_CJK_COARSE_BLOCKS_DROPPED`, and (only when the candidate cap is on,
see "Per-block candidate cap" below) `CAP_BLOCKS_CAPPED`, `CAP_MEMBERS_CAPPED`,
`CAP_CANDIDATES_DROPPED`, `CAP_CANDIDATES_KEPT`. The `*_EMITTED` counters of reducer-written
streams equal the number of rows in the stream. Per-job counters are in `<job>/_job-manifest.json` and in
`_run-manifest.json`.

P04-LATE-02 adds a second group, `ScholarChainBlockPrePass` (string group; `ScholarChainCounters`
lives in `core` and is not extended), reported in the same `counters` maps
(`JobSupport.counterMap`, non-zero values only). `block-size`: `PREPASS_INPUT_RECORDS`,
`PREPASS_SCHEMA_FAILURE`, `PREPASS_KEYS` (block keys seen), `PREPASS_MEMBERS` (distinct members
summed over keys), `PREPASS_OVERSIZE_KEYS` (lines in `oversize-keys`), `PREPASS_BOUNDARIES`,
`PREPASS_KEYS_OVER_CEILING`. `blocking` (zero, so absent, in a normal run):
`PREPASS_INDEX_OVER_CEILING` (map tasks that found the list above the ceiling and did not load
it), `PREPASS_CHUNK_OVER_BOUND` (chunk groups larger than the bound; only if the blocking input
differed from the pre-pass input). The `blocking` job's `ScholarChainCounters` values are the same
as before the pre-pass for the same input (checked against goldens, see below).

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
- Bounds (`RunConfig`): `maxTeamSize` 100 (4,950 pairs; a larger team gets NO `pair-candidates`
  row and is NOT dropped: the team and author-papers rows are written, an explicit
  `team-overflow` line records the size and the pair count, `OVERSIZED_TEAM` is counted, and the
  team's full pair set is streamed to `large-team-pairs`, counted `LARGE_TEAM_PAIRS_EMITTED`),
  `maxBlockSize` 500 (a block of more members is `OVERSIZED_BLOCK`: its member ids are streamed to
  `block-overflow` in chunks, no candidate is emitted, nothing is dropped; the fallback is a
  second-level key in Phase 5 or a rerun with a larger bound; the reducer never holds more than
  `maxBlockSize` members; since P04-LATE-02 the `block-size` pre-pass finds such a block first and
  the blocking mapper splits it into chunk groups of at most the bound before the shuffle, so the
  whole group no longer reaches one reducer), `maxRecordBytes` 1 MiB (XML record buffer),
  `maxLinkMembers` 1000. The pre-pass oversize list has its own ceiling,
  `BlockSizeLogic.MaxIndexEntries` 100,000 entries (above it: reducer-side bound only).
  A block at the bound emits up to `maxBlockSize*(maxBlockSize-1)/2` = 124,750 candidates.
- Hard ceilings (`RunConfig.problems` refuses a run above them): `maxTeamSize` 1,000 and
  `maxBlockSize` 20,000. The ceiling is the memory bound: `team-pair` builds all `pair-candidates`
  rows of one work in memory (not streamed), 1,000 authors = 499,500 rows (roughly 0.3 to 0.5 GB of
  JSON before object overhead), so give reducers a heap to match when raising `maxTeamSize`.
  Teams above `maxTeamSize` are streamed instead (`PairExpansion.foreachPair` into the reducer's
  `HadoopSink`): memory is the member list, not the pair count. Their remaining bound is
  `TeamLogic.LargeTeamMemberCeiling` = 10,000 distinct members (49,995,000 rows from one work); it
  is an output-volume bound, not a memory bound, and a code constant (not a `RunConfig` field, so
  run IDs do not change). Above it only the `team-overflow` line is written
  (`largeTeamPairsSkipped: true`) and `LARGE_TEAM_PAIRS_SKIPPED` is counted. While a large team
  is written the reducer reports progress to Hadoop every `TeamLogic.ProgressEvery` = 100,000
  rows (`Sink.progress`, `context.progress()`), so `mapreduce.task.timeout` does not kill a long
  reduce call.
- Rule version (P04-LATE-01 decision): the `team-pair` rule stays `hadoop-team-pair/2` on
  purpose. Every pair record carries `ruleVersion` and `runId`, and the run ID is derived from the
  rule versions, so a bump would change the run ID and therefore every `pair-candidates` byte,
  which the change must leave identical. The large-team behaviour is named instead in each
  `team-overflow` TEAM record: `largeTeamRuleVersion` = `hadoop-large-team-pairs/1`
  (`TeamLogic.LargeTeamRuleVersion`). The `large-team-pairs` rows themselves carry the
  `pair-candidates` provenance unchanged (`ruleVersion` `hadoop-team-pair/2`). The `blocking`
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

### Block size bound before the reducer (P04-LATE-02, `hadoop-block-prepass/1`)

Before P04-LATE-02 the bound took effect in the reducer only: the whole oversize group reached
one reducer, which streamed it into `BLOCK_CHUNK` rows. Now a pre-pass applies it before the
blocking shuffle:

1. `block-size` maps the blocking input with the SAME code (`BlockingLogic.mapWork` with
   `OversizeIndex.Empty`), partitions, sorts and groups exactly like `blocking`, and counts the
   DISTINCT members of each block key (a repeated member ID is counted once, so duplicates never
   make a block oversize). It writes `oversize-keys` (`block-oversize-v1`) for the keys above their
   bound only, with the size and the chunk boundaries (the IDs at distinct ranks `bound`,
   `2 * bound`, ...).
2. Every `blocking` map task loads that list (`BlockSizeJob.loadIndex`; the directory must hold
   `_SUCCESS`, else the task fails; when it has part files, `block-size/oversize-keys` is listed
   with sha256 among the `blocking` inputs of its job manifest and `jobGraph` entry; the blocking
   run config, and so `inputPath` in the candidates' provenance, is unchanged). A member of an oversize key is NOT sent under the plain key:
   it goes to `blockchunk\u0001<type>\u0001<key>\u0001<chunk>/<chunks>/<size>`, where `chunk` is
   found by binary search of its ID over the boundaries (UTF-8 byte order of `<id>\u0001`, the
   order the Text sort comparator gives). Each chunk is its own reduce group, partitioned by its
   own key, so the chunks of one block are spread over the reducers and no reduce group holds more
   than the bound of distinct members (exact chunks, no salt spread). Normal blocks are emitted
   exactly as before.
3. `BlockingLogic.reduceChunk` writes the chunk's `BLOCK_CHUNK` row (not for a coarse CJK block,
   which is dropped) and counts `BLOCK_MEMBERS`, `DUPLICATE` and `CONFLICT` as the plain reducer
   does (all copies of one member ID are in one chunk). The reducer of chunk 0 also counts
   `BLOCKS_SEEN` and `OVERSIZED_BLOCK` (or `NAME_CJK_COARSE_BLOCKS_DROPPED`) and writes the
   block's ONE `BLOCK_SUMMARY`, with the pre-pass size and chunk count and `boundStage:
   "pre-pass"`.

Ceiling: the blocking mapper holds at most `BlockSizeLogic.MaxIndexEntries` = 100,000 entries
(one per oversize key plus one per boundary; at bound 500 that is, for example, 10,000 keys
holding 45 million member entries). Above it the list is NOT loaded: no key is re-keyed, every
oversize block takes the reducer-side bound as before, `PREPASS_INDEX_OVER_CEILING` counts the
map tasks, and every summary says `boundStage: "reducer"`. The output stays correct.

What is unchanged (checked by `BlockPrePassSpec` against goldens captured on `7931eeb`, before
the change, by `BlockPrePassGolden`): `match-candidates` byte for byte (rows in part-file order,
the output root normalized) for the fixture runs at `maxBlockSize` 500, 3, 2 and 5 and a
synthetic run with duplicates, conflicts, oversize and coarse CJK blocks; the `blocking` job's
counters (all of them, including `OVERSIZED_BLOCK`, `NAME_CJK_COARSE_BLOCKS_DROPPED`,
`BLOCK_MEMBERS`, `DUPLICATE`, `CONFLICT`, `BLOCKS_SEEN`, `BLOCK_OVERFLOW_MEMBERS`); the `stats`
lines' `oversizedBlocks`, `largestBlockSize` and `peakBufferedMembers`; every other exported stream;
`PipelineDriver.ExportMap`, `Phase4JsonlExport`, the run manifest's top-level `ruleVersions`.

What changed, exactly: (a) the `BLOCK_CHUNK` rows of an oversize block now come from one reducer
per chunk, so their ORDER in `block-overflow` (and in the exported `overflow`) and the part files
they land in changed; the chunk boundaries, `chunkIndex` values, `memberIds` and the row bytes are
the same as before (chunk `c` is still distinct ranks `[c * bound, (c + 1) * bound)`); (b) the
`BLOCK_SUMMARY` row has the added last field `boundStage`, and it is written by the chunk-0 reducer
(it no longer follows its block's chunk rows in the same part file); (c) the run has one more job,
`block-size` (job directory, `_job-manifest.json`, an entry in `jobGraph`, `partitionCounts` and
`frameworkCounters`; its reducer count is the default, `reducers.block-size` is not a settable
key); (d) the new counter group above.

Run ID and provenance: `BlockingLogic.RuleVersion` (`hadoop-blocking/2`) and
`PipelineDriver.ProducerVersions` are NOT changed, so run IDs are the same as before for the same
inputs and settings. Both feed the run-id digest; bumping them would change every run ID and every
golden although `match-candidates` is byte-identical. This follows the P04-LATE-01 precedent
(`TeamLogic.RuleVersion` scaladoc). The new rule is recorded as `BlockingLogic.
BlockPrePassRuleVersion` = `hadoop-block-prepass/1`: the `ruleVersion` of the `block-size` job
(job manifest, `jobGraph`), in every `oversize-keys` line, and as `boundStage: "pre-pass"` in the
summaries. It is not in `PipelineDriver.RuleVersions`, so the run manifest's `ruleVersions` and the
JSON-lines export manifest are unchanged.

### CJK name keys (H2, `name-keys-cjk/1`)

Semantics copied from the entity-resolution reference (`CjkNameKeys`); there is no code dependency
(`CjkNameKeys.scala` in this module). For every mention whose RAW name (`rawName`, not the
NFKD-folded `normalizedName`, which decomposes Hangul and strips kana voicing marks) contains a CJK
code point (Han, Hiragana, Katakana, Hangul, U+30FC the prolonged sound mark, and U+FF70 the halfwidth
prolonged sound mark, which `isCjkCp` in `CjkNameKeys.scala` also accepts): NFKC; keep only CJK letters (interpuncts
U+30FB, U+00B7, U+FF65, whitespace, controls, format and Latin text are dropped); n = code points
kept.

| blockType | key | when |
|---|---|---|
| `NAME_CJK_WHOLE` | the whole kept string | 1 <= n <= 16 |
| `NAME_CJK_PREFIX2` | first 2 code points | n >= 3 |
| `NAME_CJK_SUFFIX2` | last 2 code points | n >= 3 |
| `NAME_CJK_FIRST1_LEN` | `<first code point>:<n>` | n >= 2, COARSE |

At most 4 keys per name, each at most 64 UTF-16 units (a valid core `MatchCandidate` block type,
uppercase and at most 64; key far below 512). n > 16 emits no key; a raw name above 512 UTF-16 units
is refused before normalization (bounds the work); an unpaired surrogate is refused. These run in
addition to the Latin keys of the same mention (a mixed name `Wang 王小明` gets both). A spaced and
a spaceless spelling of one name share the WHOLE key. Each member of a CJK block carries its single
key, so the pair-dedup rule (smallest common key within a block type) is unchanged.

Coarse block: the reducer buffers at most `min(maxBlockSize, 200)` members of a
`NAME_CJK_FIRST1_LEN` block. A block of more than that bound (200 with the default `maxBlockSize`
of 500) is DROPPED, not chunked (since P04-LATE-02 the pre-pass finds it and its members are
routed to chunk groups of at most the bound, which only count them and write no `BLOCK_CHUNK`
row): no candidate is emitted, `NAME_CJK_COARSE_BLOCKS_DROPPED` is
counted (not `OVERSIZED_BLOCK`), and one `BLOCK_SUMMARY` row with `reasonCode`
`COARSE_BLOCK_DROPPED`, the size and `candidatesEmitted: 0` is written to `block-overflow`. A block
of exactly the bound is kept. The drop is counted, but its candidate pairs are LOST: the
WHOLE/PREFIX2/SUFFIX2 blocks still stand, yet a pair that only the coarse key links gets no
candidate from any CJK block (it can still come from another block type such as
`AFFILIATION_SURNAME`, `COAUTHOR_CONTEXT`, or a Latin key of a mixed name). Two cases:
(1) a 2-code-point name has no PREFIX2 or SUFFIX2 key (`n >= 3` only), so the coarse key is its
only CJK link to a differently spelled name of the same first character, for example the
simplified/traditional pair 王伟 / 王偉 listed under Known limits below; (2) names of 3 or more code
points that share only the first code point and the length (for example 王小明 and 王大红) share no
WHOLE, PREFIX2 or SUFFIX2 key and are linked only by the coarse key. For common surnames (王, 李,
张) at real DBLP or OpenAlex scale a `<first>:<n>` block will very likely exceed the bound, so the
coarse key will rarely produce candidates there. How many pairs this loses is unmeasured (see
"recall on real data is unmeasured" below; the committed samples contain no CJK author names).

Counters: `NAME_KEYS_CJK_EMITTED` (CJK keys emitted at map side, also included in
`BLOCKING_KEYS_EMITTED`), `NAME_CJK_NAME_TOO_LONG` (n > 16 or raw > 512 units),
`NAME_CJK_INVALID_TEXT` (unpaired surrogate), `NAME_CJK_COARSE_BLOCKS_DROPPED`.
`MENTIONS_WITHOUT_NAME_KEY` now means no `NAME_INITIALS`, `NAME_TOKEN` or CJK key (a keyed CJK
mention is not counted); `MENTIONS_WITHOUT_ANY_KEY` is unchanged in meaning.

Known limits: simplified and traditional forms (王伟 / 王偉), romanised spellings and kana
spellings of a kanji name are different keys; names above 16 code points get no key; recall on real
data is unmeasured (the committed samples contain no CJK author names, so the committed-sample
outputs are byte-identical to before); a dropped coarse block loses the pairs only it links (see
"Coarse block" above); `CjkNameKeys.Version` (`name-keys-cjk/1`) appears in no provenance field
or run-manifest entry (the blocking job records only `BlockingLogic.RuleVersion`
`hadoop-blocking/2`), so the CJK key-policy version of an output is implied by the blocking rule
version, not recorded on its own.

Downstream impact: `match-candidates` (`MatchCandidate` v unchanged, `featureVersion`
`blocking-features-v1` unchanged, features unchanged) gain new `blockType` values; consumers that
switch on `blockType` must accept the four new ones. The H4 pair contract (`coauthor-pair-candidate-v2`)
is untouched.

### Rule version `hadoop-blocking/2` (F7, human decision 2026-11-06)

`BlockingLogic.RuleVersion` is `hadoop-blocking/2` (was `hadoop-blocking/1`). Why: the CJK name keys
add `NAME_CJK_*` block types and change the meaning of `MENTIONS_WITHOUT_NAME_KEY`, so the same rule
version would have named two different behaviours (provenance rule 3). The review finding F7 asked
for a bump or a written acceptance; the human decided to bump.

- `FeatureVersion` stays `blocking-features-v1`: the feature set, the feature names, their order and
  the `MatchCandidate` record shape are unchanged; only the set of `blockType` values grew. The
  version names the feature vector, not the blocking rule.
- Effect on run IDs: the rule version is a line of the run-id configuration digest
  (`producer.rule.blocking=hadoop-blocking/N`, `PipelineDriver.ProducerVersions`), so EVERY run ID
  changes, not only runs over CJK data, and the provenance `ruleVersion` of every `match-candidates`
  record changes. The input digest (sha256 of each input file) is unchanged.
- Committed samples (snapshot `snapshot-2026-11-05`, `--attempt 1`, reducers 2, max-team-size 100,
  max-block-size 500):

  | | rule | run ID |
  |---|---|---|
  | before | `hadoop-blocking/1` | `run-c9388290e8065f09adda6c98c98a9af5` |
  | after | `hadoop-blocking/2` | `run-b0a79192d40ed5333bdd078e11be8650` |

  Both were produced by the local job runner on 2026-11-06 with the commands in "Local run". After
  masking the run ID, the input path and the rule version string, the exported `selected-works`,
  `match-candidates` and `pair-candidates` are byte-identical before and after (86, 133 and 370
  lines; the samples have no CJK author names). What differs: `provenance.runId` and
  `provenance.inputPath` of every record, and `provenance.ruleVersion` `hadoop-blocking/1` -> `/2` in
  all 133 `match-candidates` records.
- Superseded: every Phase 4 output made by `hadoop-blocking/1` (including run
  `run-c9388290e8065f09adda6c98c98a9af5` and anything derived from it, such as fixtures that carry
  its run ID or `hadoop-blocking/1` in provenance) is superseded by a run of `hadoop-blocking/2`.
  Regenerate; do not mix the two in one downstream evaluation.
- `PipelineSpec` ("F7: blocking rule version ...") pins the version strings and that the old version
  derives a different run ID.

### Per-block candidate cap (`--max-candidates-per-member K`, P15-WO-38)

Proposed in P15-WO-29 for Experiment B (about 50,000 works), where the uncapped blocking output
(3,967,228 candidate lines on the B prefix) is too large for the entity-resolution task. It is a
stated policy deviation from "every pair within the bound is a candidate"; the human re-approves it
with B's records.

- Flag: `PipelineDriver --max-candidates-per-member K`, an integer from 0 to 10,000
  (`BlockingLogic.MaxCandidatesPerMemberCeiling`). `0` is off and the default. A non-integer value is a
  usage error; a negative value or one above the ceiling is refused before any job runs.
- `K = 0` changes nothing: the run property `maxCandidatesPerMember` is not written, so the
  configuration digest and run ID are those of before the cap existed, and the blocking rule version
  stays `hadoop-blocking/2`. Shown by `CandidateCapSpec` (digests and a run ID printed by the code
  before the change are pinned) and by a local run on the A prefix (same run ID
  `run-f206576961cfa2f0fbbafc426157d10e` as A1-r3, same counters, byte-identical `phase4-jsonl`
  files). The run manifest's `config` now always records `maxCandidatesPerMember` (`0`) and
  `candidateCapRule` (`off`).
- Rule `blocking-candidate-cap/1` (`K > 0`): a block of `n` distinct members with `n - 1 <= 2K` keeps
  every pair. A larger block puts its members on a ring ordered by
  `(sha256(blockType \u0001 blockKey \u0001 memberId), memberId)` and keeps a pair only when the
  two members are at most `K` ring steps apart: every member has exactly `2K` ring neighbours in
  that block and the block has `n * K` ring pairs. Because the smallest-common-key rule runs first
  (next item), a ring pair whose smallest common key is another block is not emitted in this one,
  so a member keeps AT MOST `2K` candidates per block and a capped block emits AT MOST `n * K` pairs.
  The kept set depends only on
  the block's type, key and member IDs and on `K`: no randomness, no arrival or task order.
  Oversized blocks (above `maxBlockSize`) are unchanged (overflow stream, no candidates).
- The smallest-common-key rule runs first and is unchanged, so `PAIR_DEDUP_SKIPPED` does not depend
  on `K`. A pair assigned to a capped block that is not a ring pair there is dropped, not moved to
  another block. Dropped pairs are counted, not written anywhere.
- Provenance: with `K > 0` the blocking rule version is `hadoop-blocking/2+blocking-candidate-cap/1`
  (run manifest `ruleVersions.blocking` and `jobGraph[].ruleVersion`, `_job-manifest.json`, the
  export manifest's `blockingRuleVersion`, every candidate's `provenance.ruleVersion`); every
  candidate also has `provenance.counters.max_candidates_per_member = K` (about 55 more bytes per
  line); the run ID changes with `K` (config line plus the capped rule version as a producer line);
  the run manifest's `config` has `maxCandidatesPerMember` and `candidateCapRule`.
- Counters (only with `K > 0`): `CAP_BLOCKS_CAPPED` (blocks with `n - 1 > 2K`), `CAP_MEMBERS_CAPPED`
  (member-block entries of those blocks, the sum of their `n`: a member in several capped blocks is
  counted once per block, so it is not a count of distinct members), `CAP_CANDIDATES_DROPPED` (pairs the uncapped rule would have emitted),
  `CAP_CANDIDATES_KEPT` (= `MATCH_CANDIDATES_EMITTED`). For the same input,
  `CAP_CANDIDATES_KEPT + CAP_CANDIDATES_DROPPED` = the uncapped `MATCH_CANDIDATES_EMITTED`.
- Measured locally on the B prefix (`dblp-2026-11-01-head-4340672.xml`, 2026-11-21, `K = 5`, attempt
  1, run `run-884f3626447d31e42ff0e679c7ce037c`): 47,757 selected works; 774,173 candidate lines
  (uncapped 3,967,228 = 774,173 kept + 3,193,055 dropped); 9,011 blocks capped with 214,859
  member-block entries (so at most 214,859 x 5 = 1,074,295 ring pairs; 774,173 were kept after the
  smallest-common-key rule);
  `PAIR_DEDUP_SKIPPED` 3,926,863 as uncapped; all other job counters equal to the uncapped run. A
  second run (attempt 2, 3 reducers) gave equal counters and equal export files after masking the run
  ID and output root.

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
`variable` (timings and, since P15-WO-01, `frameworkCounters`: per job the Hadoop `TaskCounter`
values `MAP_INPUT_RECORDS`, `MAP_OUTPUT_RECORDS`, `MAP_OUTPUT_BYTES`, `MAP_OUTPUT_MATERIALIZED_BYTES`,
`SPLIT_RAW_BYTES`, `COMBINE_INPUT_RECORDS`, `REDUCE_INPUT_GROUPS`, `REDUCE_INPUT_RECORDS`,
`REDUCE_OUTPUT_RECORDS`, `REDUCE_SHUFFLE_BYTES`, `SHUFFLED_MAPS`, `FAILED_SHUFFLE`, `SPILLED_RECORDS`,
`CPU_MILLISECONDS`, `GC_TIME_MILLIS`, `PHYSICAL_MEMORY_BYTES`, the `JobCounter` values
`TOTAL_LAUNCHED_MAPS`, `TOTAL_LAUNCHED_REDUCES`, `NUM_FAILED_MAPS`, `NUM_FAILED_REDUCES`,
`NUM_KILLED_MAPS`, `NUM_KILLED_REDUCES`, `DATA_LOCAL_MAPS`, `RACK_LOCAL_MAPS`, `OTHER_LOCAL_MAPS`,
`MILLIS_MAPS`, `MILLIS_REDUCES`, `VCORES_MILLIS_*`, `MB_MILLIS_*` (zeros kept) and every non-zero
`FileSystemCounter` as `fs.<NAME>`; empty objects for the harness; the only part that differs
between runs). `frameworkCounters` is provenance only: it never enters `jobGraph[].counters` (the
ScholarChain group), the run ID or the outputs. `REDUCE_OUTPUT_RECORDS` is 0 because the streams are
written through `MultipleOutputs`; output record counts are the `*_EMITTED` counters. The local job
runner reports the `JobCounter` values (task counts, task time) as 0; YARN reports them. Each job
directory also has `_job-manifest.json` with input sha256 and counters.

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
  `block-overflow` and `team-overflow` list the work that was deferred (an oversized team's pairs
  are in the job stream `team-pair/large-team-pairs`, not in the `pair-candidates` export), `identifier-links` are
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
dependency; EMR runs go through approved scripts, not this README). Run it from the repository
root. sbt forks the job with `modules/hadoop` as its working directory, so every relative input
path starts with `../../`; sbt keeps quotes, so the `--orcid-xml` glob is passed UNQUOTED (a quoted
glob reaches the job with the quote characters and matches 0 files). `--output-root` must be a new
scratch directory outside committed data (`/tmp/scholarchain-out` here). Replayed 2026-11-06 with
this exact form: `complete: .../snapshot-2026-11-05/run-b0a79192d40ed5333bdd078e11be8650/_run-manifest.json`,
exit 0. The previous form (paths without `../../`, quoted glob) failed with
`InvalidInputException: Input path does not exist: file:/.../modules/hadoop/datasets/samples/dblp/...`
(exit 2).

```text
sbt "hadoop/Test/runMain org.scholarchain.hadoop.PipelineDriver --local \
  --output-root /tmp/scholarchain-out --snapshot snapshot-2026-11-05 \
  --dtd ../../datasets/schemas/dblp/dblp-2023-06-28.dtd \
  --dblp ../../datasets/samples/dblp/dblp-2026-11-01-sample.xml \
  --openalex-works ../../datasets/samples/openalex/openalex-works-sample.jsonl \
  --openalex-authors ../../datasets/samples/openalex/openalex-authors-sample.jsonl \
  --crossref-works ../../datasets/samples/crossref/crossref-works-sample.jsonl \
  --orcid-xml ../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml \
  --sv dblp=2026-11-01 --sv openalex=2026-11-04 --sv crossref=2026-11-04 --sv orcid=SYNTHETIC \
  --reducers 2 --max-team-size 100 --max-block-size 500 --attempt 1"
```

Options: `--max-link-members`, `--max-candidates-per-member` (0 = off, the default; see "Per-block
candidate cap"), `--code-version`, `--attempt`. Arguments are parsed strictly (as
`Phase4JsonlExport`): the accepted flags are `--local`, `--output-root`, `--snapshot`, `--dtd`,
`--dblp`, `--openalex-works`, `--openalex-authors`, `--crossref-works`, `--orcid-xml`, `--sv`,
`--reducers`, `--max-team-size`, `--max-block-size`, `--max-link-members`,
`--max-candidates-per-member`, `--code-version`,
`--attempt`, `--export-jsonl-root` (below). An unknown flag (also the `--name=value` form), a stray argument, a flag without a
value (last, or followed by another `--` flag), a malformed `--sv` (not `<dataset>=<version>`, empty
part), a repeated flag, or an `--sv` dataset given twice is a usage error: `usage error: <why>` and
the usage line on stderr, exit 2, nothing written. Exit code 0 on success (also when the
run was already complete), 2 on failure. On success the last line printed is
`complete: <outputRoot>/<snapshot>/<runId>/_run-manifest.json`; the run directory is the parent of
that file.

### JSON-lines export in the same run (`--export-jsonl-root`, P15-WO-01)

`PipelineDriver ... --export-jsonl-root <root>` runs the export below inside the same JVM and the
same EMR step, after `_run-manifest.json` and `_SUCCESS` are written, into

```text
<root>/<snapshot>/<runId>/phase4-jsonl/
```

through the Hadoop `FileSystem` API (`s3://` through EMRFS on EMR, local paths or `file:` URIs with
`--local`). The files and bytes are those of the standalone command for the same run directory
(`PipelineDriverExportSpec` compares them; the export version stays `hadoop-jsonl-export/2`). A
local target is written through the raw local file system, so it holds exactly the five files (no
`.crc`). Rules, in addition to the standalone rules:

- The snapshot must be one plain S3 key segment (`[A-Za-z0-9._=-]`, as `S3Layout.segment` keeps it),
  and the root must not be blank; otherwise refused before any job runs.
- Before any job runs, the target must be absent or an empty directory under directory ancestors;
  otherwise refused (`jsonl export target refused before any job ran: ...`), nothing run or written.
- A run that is already complete (`_SUCCESS`): an absent or empty target gets the export; a
  non-empty target is accepted only if it holds exactly the five files with the bytes the export
  would write now (`jsonl export already present (verified)`, nothing written), otherwise refused.
- A failed export exits 2 with `jsonl export into <dir> failed; the run itself is complete at
  <runDir>: <why>`. After a failed write the export tries to remove the files it created (only files
  whose create-only open returned, so a file another writer created first is never touched) and the
  directories it created (non-recursive deletes). Where that succeeds (a local target) `<why>` ends
  in `partial output created by this run was removed`, and re-running the same command retries the
  export.
- On S3 that removal is NOT possible. The EMR instance role has `s3:DeleteObject` only on committer
  temporaries (`*/_temporary/*`), EMRFS markers (`*_$folder$`) and two Spark part-name shapes
  (`emr_delete` in `infra/terraform/modules/workflow/main.tf`), never on `*.jsonl` or
  `export-manifest.json`. So after a failed write the partial objects STAY, `<why>` contains
  `PARTIAL OUTPUT REMAINS at <dir> (could not remove: <uris>...)`, the driver appends
  `; recovery: re-run with a new --attempt (a new run ID, so a new export folder), or a human
  removes <dir>`, and the step exits 2. A re-run of the SAME attempt is refused (the folder is not
  empty and does not hold the export; nothing is written). Recovery is a new `--attempt` (a new run
  ID, so a new run directory and a new export folder) or a human cleanup of `<dir>`. Any entry of
  the folder that this run did not create is reported as `not created by this run, left alone`.
  (`FakeObjectStoreFs`, used by `PipelineDriverExportSpec`, denies deletes with the same patterns.)
- On an object store (`s3`, `s3a`, `s3n`) no directory is created or removed.
- The export folder is keyed by (snapshot, run ID) ONLY. Neither `--output-root` nor the export root
  is part of the run ID, so two runs with different output roots and the same run ID (same inputs,
  settings and `--attempt`) name the same folder `<root>/<S>/<R>/phase4-jsonl/`. The second is
  refused (before any job runs, as the folder is not empty; for an already complete run, by the byte
  check, since `export-manifest.json` records the run directory). Use a distinct `--attempt` per
  output root that shares an export root.

Memory (P15-WO-01a): the export does not hold a stream, a file or the run in memory, so its heap
does not grow with the corpus. Pass 1, per stream in file order: the parts are read into a bounded
external sort (`ExternalRowSort`: a sort buffer of 64 MiB of estimated heap per stream,
`scholarchain.jsonl-export.sort-buffer-bytes`; when it fills, it is sorted and spilled as a
deflate-compressed run file into a private temporary directory under
`scholarchain.jsonl-export.spill-dir`, default `java.io.tmpdir`; runs are merged at most 64 at a
time); the merged rows are validated in sorted order and the file's line count and sha256 computed.
Pass 2 writes each file by streaming the merged rows again, then the manifest. Re-run verification
(`verifyExportFs`) runs pass 1 and compares each existing file by a streamed sha256. The temporary
directory is deleted when the export ends, also on failure (P15-WO-01b): every run file of every
stream is attempted, also after a failed delete, then the directory; whatever cannot be removed is
reported by path as `TEMPORARY FILES REMAIN: could not remove <paths> (remove by hand)`, appended to
the failure message, or on stderr when the export succeeded (the export is not turned into a
failure; stdout is unchanged). Pass 2 checks each file's line count and sha256 against pass 1; a
difference fails the export before `export-manifest.json` is written (`the write pass differs from
the validation pass`). Each run file is read to its end: the zlib Adler-32 trailer is always
checked, and any byte after the end marker, inside the compressed stream or after it, is an error
(`ExternalRowSortSpec`). Order and bytes: the merge uses the same
total order as before (key, then value, `String.compareTo`); two rows that compare equal are equal
strings, so the merged sequence equals the earlier in-memory `sortBy` for any buffer size
(`ExternalRowSortSpec`, and `Phase4JsonlExportSpec` with a 2 KiB buffer and fan-in 2 compares all
five files with the default export). The SequenceFile key order of the parts is NOT used: parts of
different reducers are not ordered against each other, values under one key are not sorted, and
Hadoop orders `Text` by UTF-8 bytes, which differs from `compareTo` for characters above U+FFFF.
Heap need: about the sort buffer (64 MiB estimated, plus the sort's temporary array) while a stream
is read, and up to 64 x about 130 KiB of merge buffers while it is merged, plus one row; measured
peaks are in the P15-WO-01a report (`Phase4JsonlExportSpec` runs the export in a child JVM with
`-Xmx64m`, also over a synthetic stream larger than that heap). Local disk need in the spill
directory: about the compressed size of the four streams (pass 1 keeps each stream's runs for
pass 2).

Output on success: one `jsonl <file> lines=<n> sha256=<hex>` line per file, then
`jsonl export: <dir>/export-manifest.json`, and the LAST line stays
`complete: <runDir>/_run-manifest.json`.

Location for the workflow (the entity-resolution batch job reads
`curated/hadoop/<S>/<R>/phase4-jsonl/` of the curated bucket, `S3Layout.curatedHadoopTable`):
keep `--output-root s3://<artifact bucket>/bounded-run/<env>/out/attempt-<n>` (the run directory
`<output-root>/<S>/<R>/` is where `run-bounded-pipeline.sh` finds and checks the run and where the
Spark step's `--hadoop-run-dir` points), and add
`--export-jsonl-root s3://<curated bucket>/curated/hadoop`, so the export lands at
`s3://<curated bucket>/curated/hadoop/<S>/<R>/phase4-jsonl/` with `<R>` the Hadoop run ID
(`run-<32 hex>`, the run directory's name) that ER's `--run-id` takes.

### JSON-lines export (`Phase4JsonlExport`)

`SequenceFile` parts are not read by the entity-resolution intake (`Phase4Intake` reads JSON lines).
This command turns the finished run into bare JSON lines, one core-contract object per line (no
`key<TAB>` prefix), locally, with no cluster, no new library and only Hadoop client classes already on
the classpath:

```text
sbt "hadoop/Test/runMain org.scholarchain.hadoop.Phase4JsonlExport \
  --run-dir /tmp/scholarchain-out/snapshot-2026-11-05/<runId> --output /tmp/scholarchain-jsonl"
```

Empty streams (L3): a stream that is valid but has zero records (every part file is a valid
`SequenceFile<Text,Text>` with no rows, for example zero match-candidates; tested with a
hand-written zero-row SequenceFile, not with a pipeline run that really produces none) is exported as an EMPTY `.jsonl` file (0 lines, sha256
of the empty string) and the run succeeds. A stream directory with no part files at all is still
refused (`<dir>: no part files`, exit 2, nothing written): Hadoop's output format is expected to
write one part file per reducer even with no rows (not verified here), so zero part files is read as
a damaged or foreign run, and treating it as empty would hide the damage. Both cases are tested (`Phase4JsonlExportSpec`).

End to end (the two commands in order; `<runId>` is printed by the first one):

1. `PipelineDriver --local ...` as above, writing `/tmp/scholarchain-out/snapshot-2026-11-05/<runId>`.
2. `Phase4JsonlExport --run-dir <that directory> --output <new or empty directory>`.

Output directory:

| File | From export stream | Contract | Sorted by |
|---|---|---|---|
| `selected-works.jsonl` | `selected-works` | `WorkRecord` | workId |
| `match-candidates.jsonl` | `match-candidates` | `MatchCandidate` | candidateId |
| `pair-candidates.jsonl` | `pair-candidates` | `CoauthorPairCandidate` v2 | `researcherA\|researcherB\|workId` |
| `works.jsonl` | `works` | `WorkRecord`, ALL-SOURCE (one per (source, work ID)) | workId, then the JSON text |
| `export-manifest.json` | | `jsonl-export-v1` (export `hadoop-jsonl-export/2`) | written last |

`works.jsonl` (added by P5-WO-P3-EXPORT) is the ALL-SOURCE works stream, the fourth exported file.
`selected-works.jsonl` keeps ONE winner per work ID, so for a cross-source work (a DBLP record and
an OpenAlex or Crossref record for the same DOI) only one side survives there and the other endpoint
is absent. A consumer that needs an endpoint lookup covering every source - entity-resolution's
`CandidateRecallTool --all-source-works` - reads `works.jsonl`. Consequence of the all-source
semantics: two or more lines of `works.jsonl` may share a `workId` (on the committed samples 158
lines against 86 winners); they are ordered by the SequenceFile key (the work ID) and then by the
JSON text, so the order is still deterministic. Every line is validated with `Contracts.read` like
the other streams, and one invalid value fails the whole export before anything is written.

Version decision for the added file (P5-WO-P3-EXPORT): the manifest SCHEMA stays `jsonl-export-v1`
and the exporter version is bumped to `hadoop-jsonl-export/2`. The manifest's field names, types and
meanings are unchanged; `files` gains one entry, appended last, and the three earlier entries keep
their order and content. A consumer that reads the three earlier files, or looks a file up in
`files` by name, is unaffected, which is why this is an additive change and not a schema break; the
output SET did change, which is what the bumped `exportVersion` records. An export made before this
change is recognisable by `exportVersion` `hadoop-jsonl-export/1` and by having three files.

Sort order is the SequenceFile key (`String.compareTo`), then the JSON text; each line is the stored
value unchanged. The manifest holds `inputRunId`, `inputRunDirectory`, `inputRunManifestSha256`,
`datasetSnapshot`, `pipelineExecutor`, all `ruleVersions`, `blockingRuleVersion`, `featureVersion`,
the sort rule and, per file, `lines` and `sha256`. There is no clock, host name or random value: the same
run directory at the same absolute path always gives the same bytes.

Known limitation: the manifest's `inputRunDirectory` is the local absolute path of the run directory
(`toAbsolutePath.normalize`; for a run on another file system, for example through
`--export-jsonl-root` on EMR, the qualified URI such as `s3://<bucket>/.../<runId>`), and the exported records carry `provenance.inputPath` as written by the
pipeline run, also a local absolute path. So `export-manifest.json` and the four `.jsonl` files are
byte-identical only for the same run directory under the same root; the same run copied or generated
under another root gives different bytes and different `sha256` values (and a different manifest
hash). The manifest FORMAT is deliberately unchanged (entity-resolution fixtures and documented
hashes depend on it): adding `works.jsonl` added one entry at the end of `files` and left the three
earlier files byte-identical and the three earlier `files` entries unchanged (pinned by
`Phase4JsonlExportSpec`, "works.jsonl is additive"). (Two different pipeline runs differ in `provenance.runId`
and `provenance.inputPath` inside the records, because those are run-specific.)

Rules: the run directory needs `_SUCCESS` and a `_run-manifest.json` (`run-manifest-v1`) whose
`runId` equals the directory name; every value is parsed with `Contracts.read` and one invalid value
fails the whole export before anything is written; the output directory must not exist or be empty
(nothing is overwritten or deleted). Exit code 0 on success, 2 on failure with a message.
Arguments are strict: exactly `--run-dir <v>` and `--output <v>`, each once, space-separated. An unknown flag
(including `--output=<v>`), a stray argument, a flag without a value or a repeated flag prints
`usage error: ...` plus the usage line on stderr, exits 2 and writes nothing. If a write fails after this run
created the output, only the files and directories this run created are removed (a file counts as created
by this run only after its create-only open returned; a directory that existed before is kept; nothing else
is touched) and the message ends `partial output created by this run was removed`;
if a removal itself fails, or the folder holds an entry this run did not create, the message says
`PARTIAL OUTPUT REMAINS at <dir> (could not remove: ...; not created by this run, left alone: ...)` and
the leftovers stay for a human. Failure messages:
(`not a directory`, `no _SUCCESS`, `no _run-manifest.json`, `foreign manifest`, `does not match the
directory name`, `exists and is not empty`, `exists and is not a directory` (a regular file as `--output`), `has a parent that is not a directory`, `cannot read or write` (unreadable input or other I/O failure), `write failed`, `invalid <contract>`). `Phase4JsonlExportSpec` is the
golden test (86 / 133 / 370 / 158 lines and key digests over the committed samples, byte-identical
twice, manifest checks, the all-source and additive checks for `works.jsonl`, failure cases).

Result for the committed samples (run `run-b0a79192d40ed5333bdd078e11be8650`, `hadoop-blocking/2`,
local job runner; 2026-11-06):

```text
selected-works.jsonl   86 lines  sha256=864958fb720ad124241be1f768c2ce4a4c6c22e96f936c236700acadcc4abc86
match-candidates.jsonl 133 lines sha256=7355cddd71a7fae6132aebdc9f007ebb767b5fc2851e25c3d6daa2273eca33b5
pair-candidates.jsonl  370 lines sha256=088fedd9a7be1c85eb9e4da329f45699190b393a9caf19a8eb211cb8f195fdf7
```

That run predates `works.jsonl`; no sha256 for it is recorded here. Its line count on the committed
samples is 158 (harness run, `Phase4JsonlExportSpec`), and its path-independent key digest
(`workId|source` per line) is
`6f07e9489b94ee708ccb3755009be8dedc39f948f5a19b0133a790239a6ab70c`. The local sha256 of the file
comes from the Phase 5 pipeline run evidence, not from this module's tests.

These hashes include the local `provenance.inputPath` of the run that produced them, so they match
only a run made under the same output root; the line counts and the key digests in the spec do not
depend on the path.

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
  pair output. The committed pair-candidates data is v2 only:
  `modules/entity-resolution/src/test/resources/phase4-sample/pair-candidates.jsonl` (370 lines),
  a copy of this module's export of run `run-b0a79192d40ed5333bdd078e11be8650`, which
  entity-resolution's `Phase4Intake` (`ResolveCli --phase4-pair-candidates`) reads. The in-repo
  producers and consumers are `modules/core`, `modules/hadoop`, `modules/entity-resolution`
  (`Phase4Intake`) and the adversarial tests (spark, storage, rag and services are stubs). External consumers: none known to the repo; not verified outside it.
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
  Superseded by P5-WO-04: spaceless CJK names now get the `NAME_CJK_*` keys (see "CJK name keys"),
  so such a mention is no longer counted in `MENTIONS_WITHOUT_NAME_KEY`; single-token Latin names
  still are.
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
