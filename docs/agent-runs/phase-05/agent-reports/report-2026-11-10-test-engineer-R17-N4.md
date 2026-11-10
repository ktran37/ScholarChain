# Agent report: test-engineer, P5-WO-R17-N4 and P5-WO-R17-N4b

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript aa72b68730d5e28b0). The text below the rule is the agent's own words, unedited. Saved late: the final review (finding M4) found these reports had not been saved when the work was done.

---

STATUS: DONE
OWNER: test-engineer
WORK ORDER: P5-WO-R17-N4 — replace the disjunctive refusal assertions (`!exists || count == 0`) in the adversarial review-tools spec with explicit exact-exit-code, refusal-message, and output-absence assertions, with discrimination evidence and `sbt check`.

FILES CREATED: none permanent. One temporary file was created for discrimination evidence and deleted after the run: /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/N4DiscriminationTmpSpec.scala (removed; its compiled classes removed; absent from the tree and from the final `sbt check`).

FILES MODIFIED: /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpReviewToolsSpec.scala (the real path; the reviewer's `.../entityresolution/erpipeline/...` does not exist). Nothing outside `tests/**` was touched; `modules/**`, `project/**`, `build.sbt`, and `modules/entity-resolution/review-queue/` are untouched.

State found: the two sites named by N4 (now lines 229-233 and 254-257) already carried non-disjunctive assertions — the file's mtime (Nov 7 17:16) is later than the round-17 report (Nov 7 15:06), so an earlier uncommitted run had already removed the two `!exists || count == 0` disjunctions. `grep "||"` over the file now returns 0 hits. What was still weak, and what I changed:

1. `validate-labels` refusal: `assertEquals(v, 1)` -> `assertEquals(v, 1, vOut)` (exit 1 exactly, with output as the clue); the existing `accepted=0 rejected=2` assertion kept.
2. `freeze-split` over rejected labels: added `assert(fsOut.contains("freeze-split: label file has 2 rejected rows"), fsOut)` next to the existing exact `assertEquals(fs, 2, fsOut)` and `!Files.exists(frozen)`.
3. `check-split` over rejected labels: added `assert(csOut.contains("check-split: label file has 2 rejected rows"), csOut)`.
4. `evaluate` over rejected labels: message assertion tightened from the generic `"rejected rows"` to `"label file has 2 rejected rows"` (pins the count, hence which refusal); exact `assertEquals(ev, 1, evOut)` and `!Files.exists(evalOut)` kept, the latter now with a diagnostic message.
5. `candidate-recall` over rejected labels: diagnostic message added to the non-existence assertion; exact exit 1 and the row-count message already asserted.
6. "evaluate refuses to write inside a review-queue directory": added `assert(out.contains("evaluate: refusing to write inside a review-queue directory"), out)` and a new positive fact — the guard refuses before creating anything, so `!Files.exists(dir.resolve("review-queue"))` is asserted too; the bare `assert(!Files.exists(target))` now carries a message.
7. "evaluate with a missing option is a usage error and writes nothing": the test previously asserted only `code == 2` and passed no `--out-dir`, so its name's "writes nothing" claim was untested. It now passes a concrete `--out-dir`, and asserts, separately: `assertEquals(code, 2, msg)`, `msg.contains("evaluate: missing")`, and `!Files.exists(out)`.

Every assertion is positive and separate; no disjunction of an exit code with a filesystem fact remains. No assertion was weakened or deleted, and no test was removed: `ErpReviewToolsSpec` has 88 tests before and after.

COMMANDS RUN:
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.ErpReviewToolsSpec"` — exit 0
- `sbt -batch "adversarial/testOnly org.scholarchain.adversarial.erpipeline.N4DiscriminationTmpSpec"` — exit 1 (intended: the discrimination run)
- `rm` of the temporary spec and its class files — exit 0
- `sbt -batch check` — exit 0

TEST RESULTS:

(a) Discrimination evidence (the strengthened assertion fails where the weak one passes). A temporary spec ran the same review-queue-guard scenario against a USAGE-ERROR command line (exit 2 instead of the refusal exit 1): one test used the weak replaced form `assert(!Files.exists(target) || Files.list(target).count() == 0L)`, the other the strengthened form. Real output:

```
==> X org.scholarchain.adversarial.erpipeline.N4DiscriminationTmpSpec.STRONG (the replacement) fails under a usage error  0.023s munit.ComparisonFailException: .../N4DiscriminationTmpSpec.scala:34
33:    println(s"[N4] strong form sees exit $code, output: ${out.trim}")
34:    assertEquals(code, 1, out)
35:    assert(out.contains("evaluate: refusing to write inside a review-queue directory"), out)
evaluate: missing --labels, --split-manifest, --run-dir

=> Obtained
2
=> Diff (- expected, + obtained)
-1
+2
Test run ...N4DiscriminationTmpSpec finished: 1 failed, 0 ignored, 2 total 0.064s
[error] Failed: Total 2, Failed 1, Errors 0, Passed 1
```

The WEAK test passed under the usage error (nothing was written, so the disjunction held); the STRONG test failed, exactly the discrimination N4 asked for: a usage-error exit no longer satisfies the refusal case. The temporary spec was then deleted.

(b) Targeted suite after the change: `Test run org.scholarchain.adversarial.erpipeline.ErpReviewToolsSpec finished: 0 failed, 0 ignored, 88 total` / `[info] Passed: Total 88, Failed 0, Errors 0, Passed 88` / `[success]`.

(c) `sbt check` (definition of done), exit 0:

```
[info] Passed: Total 648, Failed 0, Errors 0, Passed 648            (core)
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292            (hadoop)
[info] Passed: Total 661, Failed 0, Errors 0, Passed 660, Skipped 1 (entity-resolution)
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880            (adversarial)
[success] Total time: 296 s (0:04:56.0), completed Nov 10, 2026, 3:13:16 PM
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 83 total 0.135s
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83              (meta-build)
[success] Total time: 1 s, completed Nov 10, 2026, 3:13:17 PM
```

Totals are identical to the reference state (648 / 661 with 1 skipped / 292 / 880 / 83; 0 failed, 0 errors). No total fell; none rose, because the fix adds assertions rather than cases.

VALIDATION RESULTS: `sbt check` includes compile, scalafmt check, and all tests — exit 0, so formatting is clean (the PostToolUse scalafmt hook ran on each edit). `grep -n "||" ErpReviewToolsSpec.scala` returns 0 matches. `git status --porcelain` shows no file newly created or modified by me other than the one spec file (which was already untracked); the temporary discrimination spec is gone from the tree.

ASSUMPTIONS:
1. Verified against production source rather than assumed: `evaluate` refusing a `review-queue` output exits 1 with `evaluate: refusing to write inside a review-queue directory` (EvaluateCli.scala:214), a missing required option exits 2 with `evaluate: missing <flags>` (EvaluateCli.scala:203), and `freeze-split`/`check-split` over rejected labels exit 2 with `<cmd>: label file has N rejected rows; fix them first` (ReviewCli.scala:996 and the `s"$cmd: $e"` sink at 1016). The tool's real guarantee for every case touched here is "the output path is never created", not "an empty file is written", so absence of the path is asserted, not emptiness. No production behaviour differed from what the test assumed, so no production change is needed.
2. `ErpKit.captured` redirects both stdout and stderr, so asserting a `System.err` refusal message from the captured string is valid.
3. The reviewer's line numbers (230-233, 257) map to the same two sites in the real file; the review's path segment `entityresolution/erpipeline` is a typo for `adversarial/erpipeline`.

RISKS:
1. The same disjunctive pattern N4 describes still exists in two sibling files I did not touch, because they are outside this work order's named file (same territory, `tests/**`, so no owner change is needed — only a work order): `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala:696` (`assert(!Files.exists(out) || snapshot(out).isEmpty, s"$why: output written despite refusal")`), `:714` (same form, no clue string), and `:917` (`assert(!Files.exists(outEval) || snapshot(outEval).isEmpty, ...)`). Each is a disjunction that a "nothing happened" run satisfies. Recommend a follow-up work order to me; I did not expand scope unasked.
2. The message assertions pin exact production strings, so a future wording change in `EvaluateCli`/`ReviewCli` will fail these tests. That is the intended trade (it is what makes the refusal identifiable), but it couples the adversarial suite to message text owned by `entity-resolution-engineer`.
3. No hook or permission block occurred during this run.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: `code-reviewer` re-review of N4 (exact pass/fail report delivered above; no production edits), then the Phase 5 human gate.
