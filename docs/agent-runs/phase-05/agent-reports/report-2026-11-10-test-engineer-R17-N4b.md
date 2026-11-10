# Agent report: test-engineer, P5-WO-R17-N4 and P5-WO-R17-N4b

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript aa72b68730d5e28b0). The text below the rule is the agent's own words, unedited. Saved late: the final review (finding M4) found these reports had not been saved when the work was done.

---

STATUS: DONE
OWNER: test-engineer
WORK ORDER: P5-WO-R17-N4b — replace the three sibling disjunctive refusal assertions in `ErpRound11BindingSpec.scala` (lines 696, 714, 917) with separate positive assertions (exact exit code, refusal message, output fact), with discrimination evidence and `sbt check`; list any further instances of the pattern under `tests/**` rather than fixing them.

FILES CREATED: none permanent. One temporary discrimination spec was created and deleted after its run: /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/N4bDiscriminationTmpSpec.scala (removed, with its compiled classes; absent from the tree and from the final `sbt check`).

FILES MODIFIED: /Users/ktran/Documents/GitHub/ScholarChain1/tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala only. `modules/**`, `project/**`, `build.sbt`, and `modules/entity-resolution/review-queue/` untouched; no production edit of any kind.

What changed, per site (all three disjunctions are gone; the only `||` left in the file is line 643, a JSON-shape assertion listed in RISKS):

1. Old line 696, test "evaluate refuses (exit 1) a different batch manifest than the one the split recorded": the disjunction is replaced by `assert(!Files.exists(out), ...)` on its own, and a refusal-message assertion was added. Running it revealed that the seven variants do NOT all produce the same refusal, so one shared message assertion was wrong: six variants keep a parsable manifest whose sha256 differs from the recorded one and give `the supplied batch manifest (sha256 …) is not the one the split was frozen with (sha256 …)`, while "one byte flipped" (`replaceFirst("pairId", "pairld")`) corrupts the `pairId` key so the manifest no longer parses and `evaluate: batch manifest unreadable: key not found: pairId` fires first. The variant table is now `Seq[(String, String, String)]` carrying the expected refusal per variant, so the assertion pins which refusal occurred for each. Exit 1 exactly was already asserted and is kept. All seven variants retained.

2. Old line 714, test "evaluate refuses an unreadable or non-JSON or pair-less batch manifest": `assertNotEquals(ce, 0, …)` is replaced by `assertEquals(ce, 1, …)` (verified: a readable-but-unparsable manifest is rejected inside `EvaluationTool.prepare`, so the exit is 1, not the input-error 2), plus `assert(te.contains("evaluate: batch manifest unreadable"), …)` and `assert(!Files.exists(out), …)` separately. The trailing missing-file case in the same test, previously `assertNotEquals(ce, 0)` with the output discarded, now binds the output path and captured text and asserts `assertEquals(ce, 2, te)`, `te.contains("evaluate: cannot read input: --batch-manifest")`, and `!Files.exists(missingOut)` — the two failures (unparsable content, exit 1; unreadable path, exit 2) are now distinguished instead of both counting as "non-zero".

3. Old line 917, helper `assertStrictRefusal`: the disjunction and `assertNotEquals(c3, 0, …)` are replaced by the real behaviour, which differs from what the test implied. The existing command line points `--split-manifest` at the split that `freeze-split` had just refused to write, so `EvaluateCli` stops in its input-read phase with exit 2 and `evaluate: cannot read input: --split-manifest: …` and never reaches the strict queue reader the helper claims to exercise. That is now asserted exactly (exit 2, that message, `!Files.exists(outEval)`), and a second evaluate call was added with a readable dummy split manifest (`readable-split.json`, content `{}`, written before the `before` snapshot so the existing "input directory unchanged" check still holds) which does reach the strict queue reader: `assertEquals(c4, 1, …)`, `assert(t4.contains(s"'$key'"), …)`, `assert(!Files.exists(outEval2), …)`. The final `assertEquals(snapshot(dir), before, …)` is unchanged. Line 714's missing clue string and every other bare assertion touched now carry one.

No assertion was weakened or deleted, and no test count fell: `ErpRound11BindingSpec` has 83 tests before and after (the helper changes add assertions inside existing cases, not cases).

COMMANDS RUN:
- `sbt -batch "adversarial/testOnly …ErpRound11BindingSpec"` — exit 1 (first attempt; it exposed the per-variant refusal difference described above)
- `sbt -batch "adversarial/testOnly …ErpRound11BindingSpec"` — exit 0 after the variant table fix
- `sbt -batch "adversarial/testOnly …N4bDiscriminationTmpSpec"` — exit 1 (intended: the discrimination run)
- `rm` of the temporary spec and its class files — exit 0
- `sbt -batch check` — exit 0

TEST RESULTS:

(a) Discrimination evidence. A temporary spec ran an evaluate batch-manifest refusal case against a command line that fails for a DIFFERENT reason (a usage error, exit 2, nothing written). One test used the weak replaced form, the other the strengthened one. Real output:

```
==> X …N4bDiscriminationTmpSpec.STRONG (the replacements) fail under a usage error  0.013s munit.ComparisonFailException: …/N4bDiscriminationTmpSpec.scala:53
52:    println(s"[N4b] strong form sees exit $code, output: ${text.trim}")
53:    assertEquals(code, 1, s"wrong exit: $text")
54:    assert(text.contains("evaluate: batch manifest unreadable"), text)
wrong exit: evaluate: missing --labels, --split-manifest, --run-dir

=> Obtained
2
=> Diff (- expected, + obtained)
-1
+2
Test run …N4bDiscriminationTmpSpec finished: 1 failed, 0 ignored, 2 total 0.049s
[error] Failed: Total 2, Failed 1, Errors 0, Passed 1
```

The WEAK test (`assertNotEquals(code, 0)` plus `!Files.exists(out) || snapshot(out).isEmpty`) passed under the usage error; the STRONG test failed. That is the discrimination N4b asked for: a usage-error exit no longer satisfies a refusal case.

(b) Second, unplanned discrimination from the real file: the strengthened message assertion caught a wrong assumption of mine on the first run, which the old disjunction could never have caught:

```
==> X …ErpRound11BindingSpec.evaluate refuses (exit 1) a different batch manifest than the one the split recorded; writes nothing  0.049s munit.FailException: …/ErpRound11BindingSpec.scala:702
one byte flipped: not the batch-binding refusal: evaluate: batch manifest unreadable: key not found: pairId
Test run …ErpRound11BindingSpec finished: 1 failed, 0 ignored, 83 total 1.591s
[error] Failed: Total 83, Failed 1, Errors 0, Passed 82
```

(c) Targeted suite after the fix: `Test run org.scholarchain.adversarial.erpipeline.ErpRound11BindingSpec finished: 0 failed, 0 ignored, 83 total` / `[info] Passed: Total 83, Failed 0, Errors 0, Passed 83` / `[success]`.

(d) `sbt check` (definition of done), exit 0:

```
Test run org.scholarchain.adversarial.erpipeline.ErpReviewToolsSpec finished: 0 failed, 0 ignored, 88 total 0.247s
Test run org.scholarchain.adversarial.erpipeline.ErpRound11BindingSpec finished: 0 failed, 0 ignored, 83 total 1.023s
[info] Passed: Total 648, Failed 0, Errors 0, Passed 648            (core)
[info] Passed: Total 661, Failed 0, Errors 0, Passed 660, Skipped 1 (entity-resolution)
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292            (hadoop)
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880            (adversarial)
[success] Total time: 296 s (0:04:56.0), completed Nov 10, 2026, 3:23:10 PM
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 83 total 0.141s
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83              (meta-build)
[success] Total time: 1 s, completed Nov 10, 2026, 3:23:11 PM
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```

Totals are identical to the reference state (648 / 661 with 1 skipped / 292 / 880 / 83; 0 failed, 0 errors). Nothing regressed; nothing fell.

VALIDATION RESULTS: `sbt check` exit 0 covers compile, scalafmt check, and all tests, so formatting is clean (the PostToolUse scalafmt hook ran on each edit). `grep -n "||" ErpRound11BindingSpec.scala` now returns one hit (line 643, a JSON-shape assertion, see RISKS) and none of the three target sites. The temporary spec is gone from `ls` of the package directory. No file outside the one spec was created or modified by this run.

ASSUMPTIONS (each verified against production source and then by running, not assumed):
1. `EvaluateCli` exit semantics: a readable-but-unparsable `--batch-manifest` is a `prepare` Left, so exit 1 with `evaluate: batch manifest unreadable: …` (Bindings.scala:193-201 feeding EvaluateCli.scala:275); an unreadable PATH is an input error, exit 2 with `evaluate: cannot read input: --batch-manifest: …` (EvaluateCli.scala:229-238). The tests now assert these as separate facts.
2. The guarantee for every refusal touched here is that the `--out-dir` path is NEVER created (the writer `write(result.files, out)` is reached only on a valid or `--allow-invalid-held-out` path), not that an empty directory is written. So absence of the path is asserted, not emptiness. Confirmed by the passing run; this is also why the old disjunction was needed at all — `snapshot` throws on a missing directory, so the author short-circuited it with `!Files.exists(out) ||`.
3. In `assertStrictRefusal`, prepare's order is `requirePartition` then `QueueIO.read` (Evaluation.scala:397-399), so with a readable split manifest the strict queue reader is the first refusal and its message carries `'<key>'`. Confirmed by the passing run.
4. The behaviour difference found at site 3 (the original evaluate call never reached the queue check) is asserted as the real behaviour and a second call was added to cover the intended one. No production change is needed, so no BLOCKED-ON OWNER: the tool's guarantees all matched its source; only the test's assumption about which code path it reached was wrong.

RISKS — further instances of this class under `tests/**`, recorded and NOT fixed (no work order for them):
1. `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpCrossScriptGuardSpec.scala:238`: `assert(files.forall((k, v) => !k.contains("outcome=ACCEPTED") || v.trim.isEmpty))` — an implication over a possibly empty match set; it passes when no key contains `outcome=ACCEPTED` at all, i.e. exactly the N4 defect in `forall` form. Strongest remaining instance.
2. `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala:643`: `assert(b("recordedBatchManifestSha256") == ujson.Null || !b.obj.contains("recordedBatchManifestSha256"))` — the second branch is unreachable, because `ujson.Obj.apply` on an absent key throws before the `||` is evaluated; the assertion cannot express the "field absent" case it names. In the same file but not among the three sites named in this work order, so left alone.
3. `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound11BindingSpec.scala:482`: `assertNotEquals(c, 0, text)` plus `assert(text.nonEmpty)` — a non-zero-only exit assertion (a usage error, exit 2, would satisfy a refusal case), same weak-exit class, same file, outside the named sites.
4. `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15EvaluationSpec.scala:477` (`assertNotEquals(c3, 0, t3)`) and `:1364` (`assertNotEquals(runCheck(dup).get.code, 0, …)`) — same weak-exit class.
5. `tests/adversarial/src/test/scala/org/scholarchain/adversarial/erpipeline/ErpRound15EvaluationSpec.scala:736`: `assert(t.contains("usage error") || t.contains("unexpected"), t)` — a message disjunction; it does not pin which failure occurred, though it is not vacuous.
6. `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/MissingFieldSpec.scala:29`: `assert(accepted.nonEmpty || o.rejects.nonEmpty, …)` — forbids a silent drop but cannot distinguish accept from reject.
7. `tests/adversarial/src/test/scala/org/scholarchain/hadoop/adversarial/XmlAdversarialSpec.scala:394` (message disjunction) and `:515` (`assert(r.result.mapTasks > 1 || split > bytes.length)`, where the second branch is a setup fact that can mask the behaviour claim).
Not of this class, for the record: the `||` occurrences inside predicates at `CommonNameSpec.scala:85, 91, 258` are block-key comparisons, not assertion disjunctions.
8. Process risk unchanged from N4b's siblings: the new message assertions pin exact production strings owned by `entity-resolution-engineer`, so a wording change there will fail these adversarial tests. That is the intended trade.
9. No hook or permission block occurred during this run.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: none.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: `code-reviewer` re-review of N4 and N4b (exact pass/fail report above; no production edits), then the Phase 5 human gate. If the orchestrator wants items 1-7 of RISKS closed before the final-tree review, that needs one more work order to me.
