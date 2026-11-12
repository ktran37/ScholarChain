# Code review round 1: P7-WO-01 (domain-engineer core contract)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (the reviewer has no write tools). Condensed only in layout; findings, verdict and blocks are as returned.

**VERDICT: APPROVE WITH CONDITIONS** (in APPROVE/REQUEST CHANGES terms: REQUEST CHANGES limited to findings 1 and 2). No HIGH finding.

## Confirmed

- Check 1, layout vs AWS rules: system columns and `name:Type` headers correct (NeptuneCsv.scala:116-117, :9-15, :26); header names clean (NeptuneCsvSpec.scala:113-131); RFC 4180 quoting (:258-261); BOM and unpaired surrogates refused (:498-499, :537, :557); parser behaviour correct (:555-604; tests :330-351); validateFile checks header, field count, ID formats, label/type, typed values (:612-627).
- Check 2, ID equality: node `:ID` is the record's own ID; COAUTHORED_WITH and PUBLISHED_IN IDs are recomputed by their validators (Validator.scala:347-360, :687-700); `StableIds.publishedInEdgeId` (StableIds.scala:435) has the same arguments as Spark's inline code (RunOutputs.scala:51-52, policy from RunOutputs.scala:343); `authoredEdgeId` (StableIds.scala:391-412) unique per mention, deterministic. StableIds and SchemaVersions diffs only add; `all` unchanged (23, SchemaVersions.scala:104-128, asserted NeptuneCsvSpec.scala:457); Spark run IDs exclude schema versions (SparkSupport.scala:165-172). Hadoop and Spark run IDs unchanged.
- Check 3, manifest validator: the Phase 6 manifest still validates by code reading; wire shape unchanged; keeping `load-manifest-v1` sound (see finding 6).
- Check 4, COAUTHORED_WITH properties present (NeptuneCsv.scala:218-234, 421-439); pointer leads to edge-support rows (AnalyticsTablesModel.scala:177-204), provided the file is checked (finding 1).
- Check 5, boundaries and tests: no AWS, Spark, Hadoop or CSV library; only modules/core/** and orchestrator phase-07 files changed; sbt check log started 21:09:26 after the last edit 21:08:45, all modules pass. New tests depend on the change (NeptuneCsvSpec.scala:499-521, :523-547, :549-571; AnalyticsFixtures.scala:312-333). python3 edits via Bash: process issue only (known gap 1A); verdict based on the full diff. Going forward use Edit/Write.
- Check 6, no ID spaces: sound by IdFormat.scala:85-115, :144-219 (the five label grammars cannot overlap). Caveat: the test (NeptuneCsvSpec.scala:422-448) checks samples only.

## Findings

1. **MEDIUM.** NeptuneCsv.scala:455-506 (`idOk`, `rowViolations`), :612-627 (`validateFile`). The file check tests each value's format, never cross-field agreement. A COAUTHORED_WITH row passes with an `:ID` that is a valid coedge-v1 hash of another pair, window or policy; `:START_ID` > `:END_ID` or a self-loop; any non-empty `evidencePointer`; a `windowLabel` not matching start-end; first year > last; non-work entries in representativeWorkIds. AUTHORED and PUBLISHED_IN `:ID` are not recomputed either. Failure: an export bug or tampered file loads silently and the gates "COAUTHORED_WITH edges can be traced to supporting work evidence" and "Neptune coauthor-edge endpoint and evidence validation" fail without error. Owner: domain-engineer (additive per-layout row checks using StableIds and PairOrder), or storage-engineer; in one place only.
2. **MEDIUM, evidence.** NeptuneCsv.scala:68-83, 114; report ASSUMPTION 1. Four v1 format choices not covered by the P7-WO-00 capture: empty field for Int/Double; LF terminators; CR/LF inside quoted values; `Double.toString` exponent form. Owner: orchestrator (capture from AWS docs); domain-engineer amends if any differs.
3. **LOW.** NeptuneCsv.scala:231, 435 vs AnalyticsTablesModel.scala:201-202, GraphModel.scala:21-24, Validator.scala:661-665. Core docs name the support pointer property `representativeWorkIdsRef`; the CSV calls it `evidencePointer`. Owner: domain-engineer.
4. **LOW.** NeptuneCsv.scala:612. `validateFile` takes a String; UTF-8 bytes are never checked (a replacing decoder turns bad bytes into U+FFFD). Owner: domain-engineer (byte-array overload with a strict CharsetDecoder, java.nio only) or storage-engineer.
5. **LOW.** NeptuneCsv.scala:612-627. Duplicate `:ID` values in one file not detected; Neptune merges or picks non-deterministically. Owner: domain-engineer (optional) or storage-engineer across part files.
6. **LOW.** SparkManifestModel.scala:581, 688. Key includes format but paths need not be distinct; `entries.find` by (target, name) picks the first; Spark writes `root/<name>` (Export.scala:142), so same-name CSV collides on disk. Owners: spark-engineer (P7-WO-02), storage-engineer (select by format); domain-engineer may add a distinct-path rule.
7. **LOW.** RunOutputs.scala:51-52. Spark still computes the PUBLISHED_IN ID inline instead of `StableIds.publishedInEdgeId`. Owner: spark-engineer, P7-WO-02.
8. **LOW.** The `authored` Parquet table has no edge ID; "Neptune IDs equal Spark IDs" needs a defined meaning for AUTHORED: (`:START_ID`, `:END_ID`, mentionId) equal the Parquet row and `:ID` equals `authoredEdgeId` with the manifest policy. Owner: orchestrator, in P7-WO-06.
9. **NIT.** NeptuneCsv.scala:495. Required property checked with `_.nonEmpty`, not trim. Owner: domain-engineer.
10. **NIT.** NeptuneCsv.scala:535-539 vs :617. `checkHeader(line)` refuses quoted header names; `validateFile` accepts them. Owner: domain-engineer.
11. **NIT.** NeptuneCsv.scala:372. `authoredRow` reports every `authoredEdgeId` failure at path `graphPolicyVersion`. Owner: domain-engineer.
12. **NIT.** NeptuneCsvSpec.scala gaps: `1.0E-4` and `-0.0` accepted; Int overflow `2147483648` refused; AUTHORED and PUBLISHED_IN endpoint negatives. The Python script behind the ge-v1 literals (:12, :20-21) was not kept (mitigated by Scala cross-checks at :193-196, :25-33, :269). Owner: domain-engineer; orchestrator if the script should be kept.

## Commands and blocks (verbatim from the reviewer)

Allowed: git diff --stat; ls -R docs/agent-runs/phase-07; git diff; ls -R modules/spark/src/main; ls core dirs; git show HEAD:...Validator.scala | grep -n -e ...; ls -la verification; ls -la -T on changed files; git status --porcelain --untracked-files=all; git show HEAD:...AnalyticsFixtures.scala | grep -n -e ...; reissued AnalyticsTablesModel grep with -e options.

Blocked by `.claude/hooks/guard-dangerous.sh` (read with the Read tool instead; not rephrased to get past the guard):
- "command not on the code-reviewer read-only allowlist: grep -n "P7-WO-01" .../assignments.md"
- "command not on the code-reviewer read-only allowlist: git grep -n "PUBLISHED_IN" -- modules/spark"
- "command not on the code-reviewer read-only allowlist: jq -c ".entries[]"
- "compound, substituting, redirecting, or escaping command for code-reviewer" (twice)

Tests: not run (sbt outside the allowlist); relied on `verification/p7-wo-01-domain-engineer-sbt-check.log` (1416 lines).

NEXT GATE: orchestrator routes findings 1 and 2; re-review of the domain-engineer repair; then P7-WO-02 and P7-WO-05.
