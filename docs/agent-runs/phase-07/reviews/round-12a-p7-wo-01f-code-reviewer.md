# Code review round 12a: P7-WO-01f (domain-engineer core NIT cleanup)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** All five items CLOSED. No regression; nothing HIGH, MEDIUM or LOW. Two optional NITs, three INFO.

## Items (all CLOSED)

1. Round 9 finding 1: ConfigModel.scala:183-188 (cosine or euclidean, immutable at creation, cosine-only stricter; matches addendum 4, service-limits :100-102); `SupportedDistanceMetrics` still `Vector("cosine")` (:189); scaladoc only.
2. Round 9 finding 5a: StorageLoadConfigSpec.scala:259-261 asserts "section dynamoDb" in all 16 messages; the round-9 surviving mutation now fails at :261 (mutation-M2.log:17-19).
3. Round 9 finding 5b: ConfigModel.scala:164-165 page name on one line.
4. Round 7 NIT 2: AffiliationModel.scala:281-283 `strictlyAscending(..., joinDecisionIds.filter(_ != null))`. Cannot accept a previously refused record (no null: unchanged; null: `Check.ids` still reports MALFORMED_ID, Validator.scala:57-63); list-path reporting, no index shift (Validator.scala:89-91); only direct validator calls change (Contracts NullScan first, Contracts.scala:37-40, 50-53; CSV cells never null, NeptuneCsv.scala:908). Tests GraphEdgeLayoutsSpec.scala:458-482.
5. Round 7 NIT 3: AffiliationModel.scala:221-245; reports once (rules run with `Vector.empty`, filtered at the exact path; only the MENTION_MAPPING "at least one" MISSING_FIELD can land there, :350-357, :269); Contracts cannot double-report; previously threw, now always refused. Tests :484-509.
6. Round 7 NIT 4: AffiliatedWithFileReport.scala:47-73, 96-138, 168-179; existing output lines unchanged (compared with the baseline copy).

HASHES_CORRESPOND sound: FILE_SHA256 = the one part file's bytes (same as validateFile, :142-147); ENTRY_CONTENT_HASH = ContentHash.ofFiles over sorted `name\tsha256` (SparkManifestModel.scala:42-74); listing rule (:82-91) identical to the producer's Export.dataFiles (Export.scala:221-230, HEAD); `corresponds` (:61) requires `fileInEntry` and `entryHashMatches`; fails closed (outside entry, S3 or several paths, missing or duplicate entry). Real sample (report-real-sample.log:18-25): recomputed equals manifest, FILE_IN_ENTRY true, HASHES_CORRESPOND true, VALIDATE_FILE Right(50); run 11:11:40Z after the last edit 11:11:14Z.

Mutations: M2 3/26 (incl. :261); M3 1/30 (:467); M4 NPE (mutation-M4.log:11-15); M5 at Spec:99. Unmutated cases caught by reading (no `filterNot` gives two MISSING_FIELD, fails Spec:495; no null filter throws in `compareTo`; `entryHashMatches` only fails ReportSpec:109, :116). Reverts confirmed (post-check-sha256-check.log, 7 files OK; ConfigResolver.scala baseline hash bcd097cf).

No wire, ID or SchemaVersions change (no field, codec, layout or edgeId change; AffiliationModel.scala:447-499 still calls `StableIds.affiliatedWithEdgeId`; SchemaVersions.scala and StableIds.scala mtime Nov 11 22:27, sizes 9047 and 30835, hashes ee5f72d0 and 4a781faa).

Gate: sbt-check.log:1427-1449 all passed; core 859 -> 867 (2 + 6 new tests); `[success] Total time: 872 s`; `Recorded passing gate`; `SBT_CHECK_EXIT=0`; check started 11:11:49Z after the last edit.

## Findings

1. **NIT (optional).** AffiliatedWithFileReport.scala:131-134, :97-98, :173 read manifest fields unguarded; a manifest missing `entries`, `name`, `paths` or `contentHash` throws before VALIDATE_FILE prints (test-scope tool, fails loudly). Recorded, not routed.
2. **NIT (evidence).** GraphEdgeLayoutsSpec.scala had no baseline copy or saved diff; "2 new tests only" rests on the report, the +8 count and :458-509. Recorded.
3. **INFO.** `dataFiles` + `readAllBytes` (:108) loads every entry file into memory (test-scope).
4. **INFO.** Parallel storage edits: P7-WO-08 still needs a fresh combined-tree `sbt check`.
5. **INFO.** sha256 not recomputed by the reviewer (allowlist); rests on saved logs, mtimes, sizes.

## Blocks (verbatim; not retried)

- "command not on the code-reviewer read-only allowlist: grep -n "P7-WO-01f" .../assignments.md"
- "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff --stat -- modules/core"
- "compound, substituting, redirecting, or escaping command for code-reviewer" (a piped grep with `\|`)
