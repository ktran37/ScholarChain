# code-reviewer round 2 (re-review after repairs)

Assembled by the orchestrator from the reviewer's final message. CONDENSED (the reviewer's evidence section, per-finding detail and risks are kept in short form). The round 1 review (REQUEST CHANGES) was not saved by the reviewer (read-only role) and is represented only by the F-labels in `../agent-reports/hadoop-engineer-fix-pass-report.md`.

## Verdicts

(a) Code quality as it stands: APPROVE WITH CHANGES. No blocking code defect.
(b) Phase 4 gate as a whole: REQUEST CHANGES, because of findings 1 and 2.

Evidence base: read-only `git status/diff/ls`; no sbt (orchestrator's `sbt check` taken as given: hadoop 209/206/3 skipped, core 594, build 81). Everything else is code reading. The reviewer's allowlist blocked `grep` and calls with `\|`; it could not scan `tests/adversarial/**` for `.fail`/`expectedFail` markers.

## Earlier findings

FIXED (code reading): F3 scanner look-ahead cap (`XmlRecordScanner.scala:31-35`, `endTagAt` 293-297); F4 executor field (declared in `PipelineDriver.scala:19-24`; manifest writer not read by the reviewer, rests on reports and PipelineSpec); F5 order-independent winner (`GroupResolver.scala:40-61`, `IdentifierJoinLogic.reduceId` 202-225; TeamLogic report-only); F6 (`BlockingLogic.scala:199-222`); F12 (`BoundedLineInputFormat.scala:78-128`); F13 (`TextNorm.scala:68`). PARTLY: F7 (ceilings enforced, pair rows of one team still materialised: 499,500 rows at 1,000 authors, documented). OPEN: F8 (pair records carry no author position; README 330-334). F9 accepted as not a defect. F14 left and documented. F10, F11, F15 and TeamLogic: report-only, not read.

## New code reviewed: no defects except finding 3

Scanner markup skipping, Malformed resume, `ownFrom` + 8 KiB lookback (traced at boundaries; limit documented and pinned), XmlCharset BOM refusal (loud IOException kills the whole task for that file), TextNorm Cf deletion and surrogate-safe `cut`, srckey conflict, core `Doi` Cc/Cf rejection, WorkTopicLink / AuthorEnrichment / AuthorAffiliation / MatchCandidate validators (null-safe).

## Scripts and adversarial tests

`scripts/run-bounded-pipeline.sh`: dry-run default (`exit 0` at line 267 before any `aws` call), `--execute` needs a matching approval record, hard caps 3 instances / 60 min, allowlists, read-only S3 calls plus `aws s3 cp` to local, no delete / `--force` / terraform / secrets; terminates only its own cluster. Adversarial tests read: XmlAdversarialSpec, DefectsSpec, UnicodeAdversarialSpec 60-180: assertions honest (exact counters and reason codes); one remaining `expectedFail` seen (CJK, line 111); the documented-limit pin (XmlAdversarialSpec 581-596) deliberately asserts the phantom; weakest assertion: the JSON-lines BOM test accepts either outcome (DefectsSpec 68-77). Not read: MissingFieldSpec, DuplicateIdSpec, CrossModuleSpec, CommonNameSpec, GiantTeamSpec, Kit, rest of UnicodeAdversarialSpec.

## Ownership

Changed paths: modules/core, modules/hadoop, tests/, scripts/, docs/agent-runs/phase-04/** (plus untracked Phase 3 captures, intentionally preserved). `build.sbt`, `project/`, `datasets/` unchanged; no constitutional file, secret or `.bak`. `docs/agent-runs/phase-03/human-gate.md` is modified (reviewer attribution changed from Codex to Kim Ngan Tran; already modified at session start); it is human-owned and must not be staged by accident. Earlier Bash-edit deviations: resulting code judged correct.

## Gate honesty

Reports and README state faithfully that "at least two real MapReduce jobs execute" is NOT MET; manifests are tagged `in-memory-harness`; nowhere is harness output presented as a real run.

## Findings

1. BLOCKING (gate): no real MapReduce execution; `LocalJobRunnerSpec` 3 tests skipped; `hadoop-mapreduce-client-common` not in the build. Untested under a real shuffle: Text/value-iterator object reuse, merge order, spill, `MultipleOutputs` commit. Needs the human approval record, then build-engineer, then the 3 tests green with output pasted.
2. BLOCKING (gate): adversarial suite outside `sbt check` and not re-run by the orchestrator; numbers agent-reported only; no one ran a full STRICT pass. Needs build-engineer wiring (module-graph change, human review) or at least an orchestrator-run runner log plus a marker scan.
3. MEDIUM: `DblpMapLogic.scala:74-90`: a venue name that folds to empty (e.g. `<journal>★</journal>`) makes the Venue write fail; a SCHEMA_FAILURE reject is emitted but the work is still accepted with `venueId = None`, so the record is counted both ACCEPTED and REJECTED and `ACCEPTED + REJECTED == INPUT_RECORDS` breaks. Fix: skip the venue with a dedicated counter and no reject; add a test.
4. LOW-MEDIUM: `scripts/run-bounded-pipeline.sh`: lines 318-323 the "output prefix empty" check ends in `|| echo 0`, so an AWS error reads as empty (make it fail closed); line 201 approval-record regex unanchored and not required to be git-tracked; lines 213-218 `estimated-cost-usd` numeric but never compared to a ceiling; runtime bound client-side only; record format needs human confirmation.
5. LOW: `modules/hadoop/README.md:361-362` still says core `Doi.canonical` accepts control characters (stale after WO-07); a README line is over-long.
6. LOW: `Doi.scala:63-66` `trim` drops edge control characters (documented only in tests/reports, not in the scaladoc); `Shape` `[^\s%]` is ASCII-only `\s`, so NBSP / U+2028 / U+2029 (Zs, Zl, Zp) are accepted in the middle of a DOI (code reading, not run; decide if intended); DoiSpec appears to hold raw invisible characters as literals (prefer `\u` escapes).
7. LOW: JSON lines: a UTF-8 BOM makes the first line a JSON_MALFORMED reject (visible); invalid UTF-8 is counted under XML_MALFORMED (disclosed in README 184-186).
8. LOW: scanner limits and the IOException for wide-encoding files are documented and pinned; a CDATA body containing `<!--` beyond the lookback can misparse; an unterminated comment/CDATA/PI at EOF outside a record yields no reject.
9. PROCESS: do not stage `docs/agent-runs/phase-03/human-gate.md` unless the human intends to.

## Open items from the reviewer

Human: approval record for `hadoop-mapreduce-client-common`; whether the Phase 4 commit may include the Phase 3 human-gate change; confirm the EMR approval-record format. Owners: domain-engineer (F8; `trim` scaladoc note), hadoop-engineer (3, 5, 7), infra-engineer (4), entity-resolution-engineer (CJK design), build-engineer (dependency after the record; wiring of `tests/adversarial`). Evidence: real local-runner output; orchestrator-run adversarial log plus marker scan.
