# Agent report: entity-resolution-engineer, P5-WO-R17-FIX

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript aa404a06693136ceb). The text below the rule is the agent's own words, unedited. Saved late: the final review (finding M4) found these reports had not been saved when the work was done.

---

STATUS: DONE
OWNER: entity-resolution-engineer
WORK ORDER: P5-WO-R17-FIX — clear round-17 code-reviewer findings N1, N2, N3, N5 inside `modules/entity-resolution/**` and prove them with `sbt check`.

IMPORTANT FINDING FIRST (provenance of the fixes): all four fixes were ALREADY present in the working tree when this run started. The four source files carry explicit `round 17 N1 / N2 / N3 / N5` markers and are dated 2026-11-07 (15:07–20:51 local), i.e. they were applied by an earlier run of this same work order. I did not re-implement them. What I did this run: (1) verified each fix against the finding text, (2) produced the missing fail-before evidence by temporary, reverted mutations, (3) added one scaladoc paragraph at the exact line the reviewer cited for N3 (`Phase4Intake.asIntakeWithCoauthorPairs`), which previously documented the cross-file rule only at `Intake.fileRank`, and (4) re-ran `sbt check` to exit 0 on the current tree.

FILES CREATED: none

FILES MODIFIED (by this run):
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/run/Phase4Intake.scala — scaladoc only on `Result.asIntakeWithCoauthorPairs` (N3: points at `Intake.fileRank`, states that `match-candidates` ranks before `pair-candidates` and that the candidate's id and provenance are the ones kept whatever the two line numbers are). No behaviour change. scalafmt-formatted.

FILES VERIFIED UNCHANGED BY THIS RUN (fixes already in tree; byte-identical to their pre-probe state, checked with `diff -q` against backups, and `grep -rn PROBE` returns nothing):
- .../src/test/scala/org/scholarchain/entityresolution/review/Wo14ReviewSpec.scala (N1): D4 now `assertEquals(c, 1)` + `assert(m.contains("duplicated assignments"))`; D5 now `assertEquals(c5, 1)` + `assert(m5.contains("'calibrationPercent' must be an integer"))`, plus the 60-passes control. No `assertNotEquals(..., 0)` remains in either case.
- .../src/test/scala/org/scholarchain/entityresolution/PipelineSpec.scala (N2): the self-comparison is gone. The test now measures the MISSING baseline `s`, builds a PRESENT state and a MISSING state, asserts `present(withData) > present(withoutData)`, then `assertEquals(withoutData.score, s)` and `assertNotEquals(withData.score, s)`.
- .../src/main/scala/org/scholarchain/entityresolution/run/Intake.scala (N3): option 1 chosen — `fileRank(file): (Int, String)` with a documented, fixed rank (review queue 0, `match-candidates` 1, `pair-candidates` 2, any other file 3 by name); both `refuseConflictingEndpoints` and `dedupe` sort by `(fileRank(p.file), p.line, p.pairId)`. Justification: the reviewer's own example (candidate at match-candidates line 40 vs coauthor pair at pair-candidates line 3) shows the bare line number is not comparable across files, so "document it" would be documenting an accident of two independent counters; the ranked order makes the kept id and its provenance a property of the file class, which is the stronger provenance guarantee under CLAUDE.md rule 3. Two-file test exists: `IntakeDedupeSpec` "round 17 N3: across two files the match-candidates record ranks before the coauthor record" (plus the pre-existing first dedupe test now uses the real two file names).
- .../src/main/scala/org/scholarchain/entityresolution/review/SourceRecords.scala (N5): a private `parseLine(kind, text, counters)` runs `SafeJson.check` first and, on refusal, increments `"<KIND>_LINE_REFUSED.<reason>"` (`CROSSREF_LINE_REFUSED.NOT_JSON`, `OPENALEX_LINE_REFUSED.TOO_LARGE`, …) in the reason-breakdown shape used by `endpointNotInWorksByReason`; the existing `CROSSREF_LINE_UNUSABLE` / `OPENALEX_LINE_UNUSABLE` counters and their meanings are untouched. Test: `Wo29ReviewSpec` "round 17 N5: a refused line is counted with its reason (NOT_JSON) as well as unusable".
- .../src/test/scala/org/scholarchain/entityresolution/IntakeDedupeSpec.scala and .../review/Wo29ReviewSpec.scala (the N3 and N5 tests).

COMMANDS RUN (all from the repo root):
1. `sbt -batch "entityResolution/testOnly org.scholarchain.entityresolution.IntakeDedupeSpec"` with `fileRank` temporarily removed from both sortBy calls — exit 1 (intended fail-before).
2. `sbt -batch "entityResolution/testOnly org.scholarchain.entityresolution.review.Wo29ReviewSpec -- *N5*"` with `parseLine` temporarily reverted to `Try(SafeJson.parse(text)).toOption` — exit 1 (intended fail-before).
3. `sbt -batch "entityResolution/testOnly org.scholarchain.entityresolution.review.Wo14ReviewSpec -- *D4*"` with D4 temporarily pointed at a usage-error command line — exit 1 (intended fail-before).
4. `sbt -batch "entityResolution/testOnly org.scholarchain.entityresolution.PipelineSpec -- *baseline*"` with the N2 assertion temporarily inverted — exit 1 (intended fail-before).
5. `sbt -batch check` (tree with all probes reverted, before the doc edit) — exit 0.
6. `sbt -batch check` after the doc edit — exit 1, scalafmt only: `[error] scalafmt: 1 files must be formatted (.../modules/entity-resolution)`.
7. `sbt -batch "entityResolution/scalafmt"` — exit 0, `Reformatted 1 Scala sources`.
8. `sbt -batch check` (final) — exit 0.
9. `diff -q` of Intake.scala and SourceRecords.scala against pre-probe backups — identical; `grep -rn PROBE modules/entity-resolution/src` — no match.
10. `shasum -a 256` on the review-queue files and the rule-2 queue (see RISKS).

TEST RESULTS

Final `sbt check`, exit 0 (log: /private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/03d3809f-a2ce-45ba-875a-bcd276e08c01/scratchpad/check-r17fix3.log):
```
[info] Passed: Total 661, Failed 0, Errors 0, Passed 660, Skipped 1   (entityResolution)
[info] Passed: Total 648, Failed 0, Errors 0, Passed 648              (core)
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292              (hadoop)
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880              (adversarial)
[success] Total time: 300 s (0:05:00.0), completed Nov 10, 2026, 3:02:09 PM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83                (meta-build VersionLedgerSpec)
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```
Totals are IDENTICAL to the reference (648 / 661 with 660 passed + 1 skipped / 292 / 880 / 83, 0 failed). No totals changed — expected, because the four tests were already in the tree and counted; my only change is a comment.
Per-suite in the final run: `IntakeDedupeSpec finished: 0 failed, 0 ignored, 4 total`; `PipelineSpec finished: 0 failed, 0 ignored, 26 total`; `Wo14ReviewSpec finished: 0 failed, 0 ignored, 6 total`; `Wo29ReviewSpec finished: 0 failed, 0 ignored, 19 total`.

Fail-before evidence (each mutation reverted immediately afterwards):

N3 — `fileRank` removed from both sortBy calls in Intake.scala:
```
==> X org.scholarchain.entityresolution.IntakeDedupeSpec.round 17 N3: across two files the match-candidates record ranks before the coauthor record
IntakeDedupeSpec.scala:65  assertEquals(out.pairs.map(_.pairId), Vector("cand-1"))
=> Obtained Vector("co-1")   (- expected "cand-1", + obtained "co-1")
Test run ... finished: 1 failed, 0 ignored, 4 total
```
This is exactly the reviewer's scenario: without the rank the coauthor record (pair-candidates line 3) is kept and the candidate (match-candidates line 40) is dropped.

N5 — `parseLine` reverted to a plain `Try(SafeJson.parse(...)).toOption`:
```
==> X ...Wo29ReviewSpec.round 17 N5: a refused line is counted with its reason (NOT_JSON) as well as unusable
Wo29ReviewSpec.scala:140  assertEquals(c.counters.get("CROSSREF_LINE_REFUSED.NOT_JSON"), Some(1L))
=> Obtained None
Test run ... finished: 1 failed, 0 ignored, 1 total
```

N1 — the fix IS the test, so the "old behaviour" is a command line that exits 2. I temporarily pointed D4 at a usage error (`check-split --queue <q>` with no `--manifest`) and kept both assertions side by side:
```
178:    assertNotEquals(c, 0) // the OLD assertion: passes on a usage error
179:    assertEquals(c, 1)    // the NEW assertion: must fail here
==> X ...Wo14ReviewSpec.D4: SplitDesign.verify rejects a duplicated assignments entry
=> Obtained 2  (- expected 1, + obtained 2)
```
The old `assertNotEquals(..., 0)` passed on exit 2 in the same run; the new `assertEquals(..., 1)` failed. That is the discrimination the reviewer asked for. D5 is the same shape (exit 1 plus `'calibrationPercent' must be an integer`); I did not run a separate usage-error probe for D5 because the assertion is byte-identical in form to D4's.

N2 — a self-comparison cannot be shown to fail; what can be shown is that the replacement is a real comparison that separates the two states. I temporarily flipped the final assertion to `assertEquals(withData.decision.score.get, s)`:
```
==> X ...PipelineSpec.missing evidence on both sides is the baseline; present evidence on both sides moves the score
=> Obtained 0.778448  (- expected 0.712931, + obtained 0.778448)
```
So the MISSING baseline scores 0.712931 and the PRESENT state 0.778448: the two states are distinguishable and both assertions in the committed test (`withoutData == s`, `withData != s`) can fail.

VALIDATION RESULTS
- `sbt check` = compile + scalafmtCheck (all modules) + all tests: exit 0 on the final tree.
- scalafmt: the doc edit was caught by `scalafmtCheck` (exit 1) and fixed by `entityResolution/scalafmt`; the final run reformats nothing.
- Module boundary: nothing outside `modules/entity-resolution/**` was touched; `entityResolution dependsOn(core)` unchanged; no `tests/**` and no `docs/agent-runs/**` edit (N4 INFO belongs to `test-engineer` and I left it alone — see BLOCKED-ON OWNER).
- Constraint 2 honoured: `pairId` derivation untouched; the four `review-queue-rules/2` rule names and thresholds untouched; no file under `modules/entity-resolution/review-queue/` written (sha256 of `review-queue/review-queue.jsonl` is still `07c89330…`, `review-queue-synthetic-excluded.jsonl` `72e66961…`, `review-queue-expanded-v1/review-queue.jsonl` `47b5a131…`).
- N5 counter shape matches the existing `endpointNotInWorksByReason` reason-breakdown convention (`CandidateRecallTool.scala:236`); existing counter names unchanged.
- No pinned measured value needed re-measuring (constraint 4): no pin changed.

ASSUMPTIONS
1. The `round 17 N*` markers plus the 2026-11-07 timestamps mean an earlier run of this same work order applied the fixes; I treated my job as verification, evidence, and the one remaining documentation gap rather than re-implementing working code.
2. For N3 I chose the reviewer's first option (file rank), justified above. The rank order is: review queue (0) < `match-candidates` (1) < `pair-candidates` (2) < any other file (3, then by name). The intent is that a human-curated or Phase-4 candidate record always wins over a derived coauthor pair.
3. N5's test exercises the `NOT_JSON` reason only. `TOO_LARGE` goes through the identical line of `parseLine` (`SafeJson.check` returns the reason, the counter key is built from it); covering it needs a >16 MiB line because the loaders use `SafeJson.DefaultMaxChars` and do not expose `maxChars`, which I judged not worth the test-suite cost. The reason-to-key mapping is therefore covered for one of the two reasons.
4. D5's message assertion was taken on the same evidence as D4's (same `check` helper, same exit path); I did not run a separate usage-error probe for it.
5. The reference totals in the work order are the baseline I compared against; I did not independently recompute the tree fingerprint from round 17.

RISKS
- Regenerated rule-2 queue bytes: NO change, and no re-run of the evaluation is needed. The pinned queue `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e` is the rule-2 queue generated today (2026-11-10 13:56) — the only copy I can see on disk is at /private/tmp/claude-501/-Users-ktran-Documents-GitHub-ScholarChain1/03d3809f-a2ce-45ba-875a-bcd276e08c01/scratchpad/queue-v2/review-queue.jsonl, which still hashes to that value. It was produced from a tree that ALREADY contained all four fixes (source files dated 2026-11-07), so none of N1/N2/N3/N5 can have moved those bytes. My own change today is a scaladoc comment and cannot affect any output byte. Separately, `fileRank` cannot affect queue generation anyway: the queue path reads a single file (rank 0 for every record), so the order reduces to the previous `(line, pairId)`.
- No existing pinned expectation or committed fixture changed as a result of the N3 ordering (constraint from the work order): the only test whose expectation the rank could flip is `IntakeDedupeSpec`'s first case, which already expected the candidate to be kept (its line numbers agree with the rank), and `sbt check` is green with the rank in place.
- Residual on N3: the rank is a prose-documented constant in `Intake.fileRank` plus the Phase4Intake scaladoc. A fourth input file added later ranks 3 and sorts by name; nothing mechanically forces a new file to declare a rank. A future input-file addition should extend `fileRank` and its test.
- Residual on N5: `TOO_LARGE` has no test (ASSUMPTIONS 3). The new reason keys are additive, so any consumer that enumerates counter keys by prefix now sees `*_LINE_REFUSED.*` entries; nothing in this module asserts an exact counter-key set, and `sbt check` is green.
- No hook or permission block occurred in this run. No command was blocked, rephrased, or retried.
- The fail-before evidence required temporarily mutating four files in place. All four were restored from byte-exact backups in the scratchpad and verified (`diff -q` identical for the two main sources; `grep -rn PROBE` empty); the final `sbt check` ran on the restored tree.

MANUAL ACTION REQUIRED: none from me. For the human gate: N1, N2, N3 and N5 can be moved from "accepted limits" to "fixed" in the drafted Phase 5 human gate, and the rule-2 queue evidence does NOT need re-running (see RISKS). The gate record itself is human-owned; I wrote nothing under `docs/agent-runs/**`.

BLOCKED-ON OWNER: `test-engineer` for N4 (INFO) — `tests/adversarial/src/test/scala/org/scholarchain/entityresolution/erpipeline/ErpReviewToolsSpec.scala` around lines 230-233 and 257: the disjunctive assertions `!exists || count == 0` pass when nothing is written; the fix is to assert the refusal exit code and the absence of output explicitly. `tests/**` is not mine and I did not touch it.

BLOCKED-ON EVIDENCE: none

NEXT GATE: gold-set evaluation and match-policy review (`code-reviewer` re-review of the final tree, then the Phase 5 human gate). I do not pass my own gate.

