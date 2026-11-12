# Code review round 7: repair 02 step C (domain-engineer)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** No further edit in modules/core. Round-5 finding 2 (a)-(f), NIT 6 and round-6 NIT 3 all CLOSED. No regression; nothing HIGH, MEDIUM or LOW. Four optional NITs.

## Checklist (all CLOSED)

- (a) AffiliationModel.scala:256-262 (`researcherJoin = None` gives MISSING_FIELD); `refused` helper checks validator, `Contracts.write`, `Contracts.read` (GraphEdgeLayoutsSpec.scala:119-126) on three edges (:329-333), only violation (:335-338); legacy JSON refused by read (:348), parse still yields the record (:349-352); ORCID valid with MENTION_MAPPING (:361-362), refused without join (:363-369) and with CANONICAL_ID (:370-379).
- (b) CSV reuses `joinViolations` (NeptuneCsv.scala:900-910); `affiliatedWithRow` refuses (Spec:781-802); `validateFile` exactly `[(MISSING_FIELD, record[1].researcherJoin)]` (:805-814), `record[2]` (:815-816), emptied mention row refused (:817-837).
- (c) RESEARCHER_RECORD branch unchanged (AffiliationModel.scala:248-253); tests (Spec:388-408, :838-842); g06 fails 6 (mutation-g06.log:110-114).
- (d) Flipped tests (Spec:257-269, :470-474, :507-517, :997-1012); TRANSITION test deleted (test-diff.txt:227-230); TRANSITION text removed (main-diff.txt:17-19, :74-75); full read of both main files finds none.
- (e) g01 restores TRANSITION and fails 6 of 60 (mutation-g01.log:1, :68, :72), revert OK (:78-85); t00 on pre-change sha 16652842 fails 6.
- (f) sbt-check.log:1395-1415 all passed, gate recorded, `SBT_CHECK_EXIT=0`; real sample `VALIDATE_FILE Right(50)`, CANONICAL_ID 23, MENTION_MAPPING 27, 0 without basis (after-change.log:27-39). Sound: `validateFile` stops at the first failing record; the tool also counts empty cells (AffiliatedWithFileReport.scala:39-43); one part file only (mtime before step C); counts match step B; tool writes nothing.
- NIT 6: `presentFormats` (AffiliationModel.scala:241-245, used :262, :264, :270); tests Spec:410-456, :997-1012; g02/g03/g04 fail 2/1/1.
- Null guard correct and needed: `Check.strictlyAscending` uses `compareTo` (Validator.scala:89-91); guard (AffiliationModel.scala:238-240) skips only the order check; g05 shows the NPE (mutation-g05.log:13-22); tests Spec:443-455.
- Round-6 NIT 3: AffiliationModel.scala:190 updated.
- SchemaVersions ee5f72d0, StableIds 4a781faa equal across pre-all, unchanged-ids, baseline, final; mtimes Nov 11 22:27.
- Timing: last edit 07:46:12Z (AffiliationModel.scala), check start 07:46:21Z.

## Findings (NIT, optional)

1. Real-sample run used the baseline AffiliationModel (sha 56e3c04c), not final 27ba364f; the difference is one scaladoc space (line 76). Result holds. The "diff shown" was not in the saved evidence. Owner: orchestrator. **Closed: `verification/p7-wo-01d/baseline-to-final-diff.md`.**
2. With a null in the decision list the whole order check is skipped (AffiliationModel.scala:239-240); record still refused, one diagnostic lost. Recorded, not routed.
3. Pre-existing: a direct validator call with `joinDecisionIds = null` (the list) throws (:226, :239); `Contracts` and the renderer are safe (NeptuneCsv.scala:384-388). Recorded, not routed.
4. AffiliatedWithFileReport prints the file sha256, not the manifest load-entry `contentHash` (a different digest); tie is by path, run ID and counts. Recorded, not routed.

## Blocks (verbatim; not retried)

- "command not on the code-reviewer read-only allowlist: grep -n "Step C" .../repair-02-p7-wo-02-review-round-4.md"
- "command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Documents/GitHub/ScholarChain1 status --short -- modules/core"
