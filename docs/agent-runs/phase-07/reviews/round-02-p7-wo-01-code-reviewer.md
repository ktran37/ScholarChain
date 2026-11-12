# Code review round 2: P7-WO-01 after repair 01

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** All routed findings (1, 2, 3, 4, 5, 6, 9, 10, 11, 12) CLOSED. No regression found. One new LOW and three NIT, none blocking.

## Routed findings

- 1 CLOSED: `crossFieldViolations` NeptuneCsv.scala:593-729, run by `validateFile` (:892-916, :927-970) and the renderers (:318-332). COAUTHORED_WITH `:ID` recompute (:651-661), pair order (:628), support pointer (:662-670), window and label (:629-644), years (:645), representative works (:646-650); AUTHORED `:ID` and mention binding (:675-701); PUBLISHED_IN `:ID` (:703-729); policy equality (:601-609). Tests NeptuneCsvSpec.scala:457-567.
- 2 CLOSED by p7-wo-00-service-limits.md:64-76 (LF "partly evidenced", labelled honestly). Whitespace quoting `needsQuotes` (:299-300), unquoted refusal (:899-910), test :571-587. Core refuses NaN/Infinity, stricter than Neptune, fine.
- 3 CLOSED: column `representativeWorkIdsRef` (:262, docs :242-248); AnalyticsTablesModel.scala:201-203, GraphModel.scala:24-26, Validator.scala:625-628; header literal NeptuneCsvSpec.scala:67.
- 4 CLOSED: `decodeUtf8` REPORT (:866-887), bytes overload (:975-980), test :682-717 incl. replacing-decoder contrast (:707).
- 5 CLOSED: duplicate `:ID` (:941-960), test :638-652.
- 6 CLOSED: `pathsOverlap`/`disjointPaths` wired into LoadManifest and SparkRunManifest; tests :861-898, :900-943. Phase 6 gate-r4 (49 entries, 32 outputs) and r2 (47 entries, 29 outputs) pass; RunOutputs.scala:323-339 builds shared-path entries from one `WrittenTable`.
- 9 CLOSED (:564-566, test :589-605). 10 CLOSED (`checkHeaderCells` :760-787, test :654-680). 11 CLOSED (:417-424, test :719-730). 12 CLOSED (:607-636, :543-545, :563-566).

## Regression checks

- ID formulas match Spark: CoauthorGraphJob.scala:92, :179; RunOutputs.scala:49-52; SparkSupport.scala:432; RunOutputs.scala:343; StableIds.scala:377 (graphEdgeId sorts and de-duplicates keys); Validator.scala:89-91, :309, :347-396.
- No crash paths (`toInt`/`toLong` after typed checks; TimeWindow.scala:30-42). Comma join safe (IdFormat.scala:56).
- SchemaVersions.scala and StableIds.scala untouched by the repair (mtimes before the round-1 check); `all` = 23 (NeptuneCsvSpec.scala:769).
- Only modules/core changed. sbt check log lines 1386-1406: all suites 0 failed, `SBT_CHECK_EXIT=0`, started 21:51:15 after the last edit 21:50:57.
- Mutation rounds not re-run (sbt outside allowlist); each new test asserts a (code, path) pair only the fix produces (:707, :676-677, :726-728, :867-874).

## New findings

1. **LOW.** NeptuneCsv.scala:511-517, :610-613. `validateFile` does not enforce the value ranges the record validators do: confidence in [0, 1] (Validator.scala:65-68); AUTHORED and Work `year` 1000..9999; Work `authorCount` >= 1; `countryCode` format; ID format of Work `venueId` and Topic `parentTopicId`. Failure: a file with `resolutionConfidence` = 7.5 or `year` = 12 loads and is cited. Owner: domain-engineer (core) or storage-engineer.
2. **NIT.** NeptuneCsv.scala:288. Edge-whitespace test uses `isWhitespace || isSpaceChar`; if the loader trims like `String.trim` (chars <= U+0020), U+0001..U+0008 and U+000E..U+001B would be trimmed unquoted. Unverified. Owner: domain-engineer (add `c <= ' '`).
3. **NIT.** SparkManifestModel.scala `pathsOverlap`: plain string match (`s3://` vs `s3a://`, `a//b`, `a/./b`). Owner: storage-engineer when resolving URIs, or domain-engineer.
4. **NIT, provenance.** Mutation logs only in the agent's scratchpad. Owner: orchestrator. **Closed by the orchestrator:** copied to `verification/repair-01-mutations/`.

Still open, routed elsewhere: round-1 finding 7 (spark-engineer, P7-WO-02), finding 8 (orchestrator, P7-WO-06).

## Commands and blocks (verbatim)

Blocked by `.claude/hooks/guard-dangerous.sh` (not rephrased; Read tool used instead):
- "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 diff --stat"
- "command not on the code-reviewer read-only allowlist: grep -n -e "def graphEdgeId" -e "def coauthorEdgeId" -e "def allOf" -e "private def researcher" -e "sorted" -e "distinct" .../StableIds.scala"
- "command not on the code-reviewer read-only allowlist: git grep -n -e "def collaborationYears" ... -- modules"
- "command not on the code-reviewer read-only allowlist: git grep -n "def collaborationYears""
- "command not on the code-reviewer read-only allowlist: tail -30 .../repair-01-domain-engineer-sbt-check.log"

Assumption: Phase 6 manifests not opened (r3, r8, r11, gate-r2/r3, p6-wo-04 run1/run2) come from the same `RunOutputs.loadManifest` code and pass the same way.
