# Review round 3, P13B-A1-TEST-01 (code-reviewer)

Saved verbatim by the orchestrator on 2026-11-17 from the agent's final message (the reviewer has no write tools).

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Review round 3 of P13B-A1-TEST-01. This is the test-engineer update of `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala` to the `/6` HELD_OUT-only contract (`er-evaluation/6`, `er-candidate-recall/6`). Check that no test was weakened or deleted, that the absence helpers really test something, that the `HeldOutRowsPin = 20` pin is acceptable, that the `--sensitivity-partition` refusal test is correct, and that only `tests/**` changed. Give a verdict.

VERDICT: APPROVE WITH CONDITIONS
- Condition A (blocking): the orchestrator's full `sbt check` must finish green, with its real output pasted. It must show `ErpRound11BindingSpec ... finished: 0 failed, 0 ignored, 84 total` and an overall `[success]`. When I read `docs/agent-runs/phase-13b/verification/p13b-a1-test-01-sbt-check.txt` it was still growing (234263 bytes at 18:37) and had no final result. My allowlist cannot grep a file, so I could not find the spec's line in it.
- Findings 1-3 are non-blocking.

WHAT I VERIFIED (by reading the code and the diff)
- Scope. `git diff --stat -- tests` shows 1 file changed, 144 insertions and 15 deletions, in the target spec only. There are no untracked files under `tests/`. The `modules/**` changes in the tree predate this order (REPAIR-01, reviewed in round 2), so git alone cannot prove which order made them. The implementer says it did not edit `modules/**`, and nothing in this diff touches them.
- No test deleted. The diff removes only the loop body and the line-count lines inside `refuseThenDiagnose`, plus 3 `val ... = ujson.read(read(...))` lines, each split into a text read plus a parse. One test was added (83 to 84).
- No rule weakened.
  - `refuseThenDiagnose` (spec :313-381) keeps the whole refusal leg: exit 1, `REFUSED`, the flag hint, nothing written, no directory created.
  - It also keeps: diagnostic exit 3; the two `.INVALID` names only; top-level `status` and `invalidReasons`; `!passesGate`; the per-task HELD_OUT `status` INVALID and reasons (:341-345); "no metrics node without status" over the whole report (:349-353); the `withDecision == 46` pin (:361); and the per-line INVALID marks (:375-379).
  - The old CALIBRATION loop was replaced by structural absence checks: `partitionsOf(results) == Set("HELD_OUT")` and `!contains("CALIBRATION")` (:261-262). These would have failed against the `/5` module, which wrote `results.CALIBRATION`.
  - New: `calibrationThresholdSensitivity` must carry `status` INVALID (:347-348). This matches `markInvalid(report, ...)` in `Evaluation.scala:945`.
  - `assertHeldOutInvalid` (:385-397) and every binding test (:445-564: other labels, another split, both, missing block, no hashes, one hash, empty or non-string hashes, per-task, unknown or case-variant status, no policies) are unchanged. They still assert HELD_OUT `valid`, `invalidReason`, `bindingMatchesInputs`, warnings and stderr.
  - Determinism (:627-642) is unchanged and still compares whole reports and bytes.
  - Candidate-recall (:644-719) keeps its full per-partition INVALID walk (`sections > 0`) and `sameExceptReportPath`, and adds the withheld checks.
- The absence helpers discriminate.
  - The tool versions are `/6` in `Evaluation.scala:61` and `CandidateRecallTool.scala:69`.
  - `withheldJson` has exactly the keys `withheld`, `splitVersion` and `note`, and the note contains "HISTORY" (`Evaluation.scala:400-401`).
  - Prediction lines are filtered to HELD_OUT (`Evaluation.scala:815`), and the header carries `tool` (`:846`).
  - Against the old module, the predictions check (:270-271) would fail, because the old file had a line for each CALIBRATION pair.
  - `calibrationIds` is read from the fixture split manifest, independently of the report.
- The `--sensitivity-partition` test (spec :594-625) matches the module.
  - `prepare` runs `heldOutMetricsRefusal` (None for a pre-/7 manifest) and then `sensitivityPartition.map(sensitivityRefusal)` before any binding check (`Evaluation.scala:446-449`). So both a valid and an invalid binding are refused with or without `--allow-invalid-held-out`, through `case Left(e) => ...; 1` (`EvaluateCli.scala:278`). Nothing is written, because `write` is never reached.
  - Each expected substring matches its source: `CalibrationLabels.requirePartition` (`Evaluation.scala:282-291`) and `sensitivityRefusal` (`:406-413`).
  - The empty-string value reaches `prepare`, because `CliArgs.parse` (`CliArgs.scala:24`) rejects only a missing value or one that starts with `--`.
  - `o.get` is used (`EvaluateCli.scala:267`), so an absent flag means None. The other tests do not pass the flag, so they are unaffected.

FINDINGS (most severe first)

1. LOW: the absence check on the report text may test nothing. Spec :244-248, called at :265 and :279.
   - The guard `calibrationIds.nonEmpty` proves only that the fixture split has CALIBRATION pairs. It does not prove that the old report would have listed any of them.
   - In the evaluation report, pair ids appear only in `falsePositives`, `abstainOrConflictMisses` and `falseNegatives` items (`Evaluation.scala:674-746`), and only when such errors occur. In the candidate-recall report they appear only in missed-pair lists.
   - Failure scenario: if this synthetic fixture produces no CALIBRATION errors or misses, the report-text check would pass against the old `/5` module too. In that case only the structural partition check protects the report.
   - The check on `predictions.jsonl` does test something: the old file had CALIBRATION lines with `pairId`.
   - The implementer report's statement that "this check always tests something" is therefore overstated for the report text.
   - Suggested fix: add a positive control, for example that at least one HELD_OUT pair id from the manifest appears in the same text, or say in a comment that the check covers predictions only.
   - Owner: test-engineer. Not blocking.

2. LOW: the pin `HeldOutRowsPin = 20` comes from the module's own output (spec :223-227, :362-373). The implementer says so in ASSUMPTION 3.
   - I accept it as a regression pin. It is bounded by three checks: `20 < 46`, the line count equal to 1 plus the sum of the HELD_OUT section `pairsWithDecision` values, and the pair-id absence check against the manifest.
   - Gap: the line count and the section counts both come from the module. A defect that dropped HELD_OUT rows from both equally would be caught only by the pin.
   - A check independent of the module would be stronger: the set of prediction `pairId`s is a subset of the manifest's HELD_OUT `pairId`s, or the sum of HELD_OUT `labelledPairs` equals the number of HELD_OUT assignments in the manifest.
   - Owner: test-engineer. Advisory.

3. INFO: some refusal messages are now misleading (module wording; the implementer's RISK 1).
   - Source: `Evaluation.scala:287-290`. `--sensitivity-partition HELD_OUT` still advises "use --sensitivity-partition CALIBRATION", and an unknown value says "only CALIBRATION is allowed for tuning". CALIBRATION is now also refused.
   - The test pins only the stable substrings ("HELD_OUT labels are never used", "unknown partition '<v>'"), so a wording fix would not break it unless those substrings change.
   - Owner: entity-resolution-engineer, at their discretion. This is not a defect in this order.

No other defects found. No privilege widened, no secret touched, no infrastructure involved.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git diff -- tests`: exit 0
- `git status --short`: exit 0
- `grep -n "sensitivityRefusal\|..." <Evaluation.scala>`: blocked by the hook (see RISKS)
- `git diff --stat -- tests`: exit 0
- `git diff -- modules/.../review/Evaluation.scala`: exit 0
- `git show HEAD:modules/.../Evaluation.scala | grep -n "requirePartition\|..."`: blocked by the hook (see RISKS)
- `git show HEAD:modules/.../Evaluation.scala | grep -n -e requirePartition -e "unknown partition" -e "never used" -e "object CalibrationLabels"`: exit 0
- `git diff -- modules/.../review/EvaluateCli.scala`: exit 0
- `ls -la .../verification`: exit 0
- `tail -n 15 .../p13b-a1-test-01-sbt-check.txt`: blocked by the hook (see RISKS)
- `git diff -- modules/.../review/CandidateRecallTool.scala`: exit 0
- `ls .../review`: exit 0
- `ls -la .../p13b-a1-test-01-sbt-check.txt`: exit 0, run 4 times while the log was growing
- Read-tool reads of: the work order, the implementer report, the round-2 review, the spec, `Evaluation.scala`, `EvaluateCli.scala`, `CliArgs.scala`, and the partial sbt log

TEST RESULTS: not run; the reviewer may not run sbt (law 14). The orchestrator's full `sbt check` was still running when I read it, with no final result. The implementer's reported targeted runs (84 of 84 in the spec, 623 of 623 in the `erpipeline` package, `scalafmtCheck` success) are their claims; I did not reproduce them.

VALIDATION RESULTS: code reading only. The diff scope is confirmed to be `tests/**` only, with one file changed.

ASSUMPTIONS:
1. The `freeze-split` fixture writes a manifest without a `status` field, so `heldOutMetricsRefusal` returns None. This is consistent with the module code and with the implementer's observed run.
2. `ErpKit.captured` captures stderr. The other refusal tests in this spec already rely on that.

RISKS: three hook blocks, reported verbatim.
- `grep -n "sensitivityRefusal\|withheld\|..." .../Evaluation.scala`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things."
- The same block for `git show HEAD:... | grep -n "requirePartition\|..."`, because of the backslash. I reran it with `-e` patterns, which contain no backslash, as a plain allowed command.
- `tail -n 15 .../p13b-a1-test-01-sbt-check.txt`: "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist ... Instead: Report the needed command as BLOCKED-ON EVIDENCE." I did not try to get around it; the final sbt result is listed under BLOCKED-ON EVIDENCE.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none. Findings 1-2 are optional for test-engineer; finding 3 is optional for entity-resolution-engineer.
BLOCKED-ON EVIDENCE: the final result of the full `sbt check` in `/Users/ktran/Downloads/cs441/ScholarChain/docs/agent-runs/phase-13b/verification/p13b-a1-test-01-sbt-check.txt`. Please paste the `ErpRound11BindingSpec` finished line, the adversarial summary, any `==> X` lines, and the final `[success]` or `[error]` (Condition A).
NEXT GATE: the orchestrator confirms the full `sbt check` is green (Condition A), then the Phase 13b Part A human gate.
