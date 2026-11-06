# hadoop-engineer report, repair pass 2 (P4-WO-06, test-engineer defects)

Assembled by the orchestrator from the agent's final message. CONDENSED; numbers are the agent's claims until the orchestrator's own `sbt check` (see the summary).

STATUS: PARTIAL. Defects 1-5, 7-9, 11 fixed; 6 documented only; 10 is core (domain-engineer).

Files: new `modules/hadoop/src/test/scala/org/scholarchain/hadoop/RepairPassSpec.scala` (26 tests); modified main XmlRecordScanner, XmlRecordInputFormat, DblpExtractJob, BoundedLineInputFormat, SourceNormalizeJob, TextNorm, BlockingLogic, Rejects, DblpMapLogic, IdentifierJoinLogic; README.md.

## Fixes

1. Phantom records: scanner skips comments, CDATA and PIs (bounded state, between and inside records). Splits: `XmlRecordReader` scans `scholarchain.xml.splitLookbackBytes` (default 8 KiB) before the split start for markup state only; ownership still by the offset of the record-start `<`. Documented limit: markup that began more than the lookback before a split start is not seen, so a tag inside such a very long comment/CDATA/PI after a boundary can still become a record (a test pins it). 64 KiB lookback made the adversarial 150 KB fixture exceed its 180 s timeout, so it is 8 KiB.
2. Wrong end tag: new `ScanResult.Malformed` / `XmlChunk.Malformed = 4`; consumes through the mismatched end tag (or stops before a nested record start); the next record is returned; XML_MALFORMED reject plus counter.
3. UTF-16/32 without declaration: `XmlCharset.detect` refuses by BOM and NUL-padded start with a BAD_ENCODING message; the DBLP reader fails the task with IOException (kept consistent with the pinned adversarial test for a declared UTF-16 file), the ORCID path writes a BAD_ENCODING reject. Never silently zero records.
4. `TextNorm.fold` deletes category Cf code points (soft hyphen, ZWSP/ZWNJ/ZWJ, word joiner, BOM, directional marks).
5. Surrogate-safe cuts: `TextNorm.cut`/`firstCodePoint` used for initials, `capKey`, affiliation/title cuts and `RejectRecord.bound`; `first_initial_equal` and `given_prefix_compatible` use code points.
6. CJK spaceless names: documented under "Known limits" as a DESIGN DECISION for entity-resolution-engineer; no code change.
7. Dangling venues: `venueId` is set only when the record has a non-blank `journal`/`booktitle` and a valid Venue (a key-derived Venue was rejected because it would invent a name). Consequence documented: `VENUE_YEAR` / `venue_equal` do not cover those works.
8. Unparseable DBLP year: counted `YEAR_INVALID`, work emitted without year (year is now trimmed).
9. JSON lines: strict UTF-8 decoding; an invalid line is a `BAD_ENCODING` reject (counted under the existing XML_MALFORMED counter, no new enum case).
11. New identifier-join group `srckey`: more than one workId for one `<source>:<sourceRecordId>` writes a `SAME_SOURCE_KEY_DIFFERENT_IDS` conflict-v1 line (one extra shuffle row per work); ids unchanged.

## Tests (agent-executed)

`sbt check`: hadoop 209 total (206 passed, 3 skipped = LocalJobRunnerSpec), core 592, build 81. STRICT adversarial XmlAdversarialSpec on final code: `OK (43 tests)`, 175 s (close to the 180 s timeout of the 150 KB fixture test). A 168-test STRICT run at the older 64 KiB lookback had 4 failures: the 150 KB timeout (led to the 8 KiB change), CJK (by design), Doi control characters (core), and MissingFieldSpec line 76 (below). The other five suites were not re-run after the 8 KiB change. The "fails before" claim for RepairPassSpec rests on the earlier strict failures, not a pre-fix run.

## For test-engineer

Remove EXPECTED-FAIL markers (flip): XmlAdversarialSpec: comment phantom, CDATA, mismatched END tag, UTF-16 BOM; UnicodeAdversarialSpec: invisible intra-word char in a name, in a title, supplementary-plane given name, `first_initial_equal` code points; DefectsSpec: long blocking keys, `RejectRecord.bound`, invalid UTF-8 JSON line; MissingFieldSpec: unparseable year; DuplicateIdSpec: one key two work ids; CrossModuleSpec: every `venueId` resolves. Not flipping: CJK (6), Doi control characters (10). Breaking pinned test: MissingFieldSpec line 76 asserts `venueId == Some("dblp-venue:a/b")` for a record with no journal/booktitle; it must now expect `None`.

## Risks

Lookback multiplies scan cost for many tiny splits (adversarial XML suite about 60 s slower); an unterminated comment/CDATA/PI at EOF outside a record yields no record and no reject; the `venueRow` for-comprehension can now give a SCHEMA_FAILURE reject for a record that is not accepted when a Venue write fails (rare). One empty `python3` heredoc was run by mistake (wrote nothing).

## Blocked

domain-engineer: defect 10 (`Doi` accepts control characters). entity-resolution-engineer: defect 6 design decision. test-engineer: flips above.
