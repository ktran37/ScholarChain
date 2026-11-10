# Agent report: entity-resolution-engineer, P5-WO-B1-NEGATIVES

Saved verbatim by the orchestrator on 2026-11-10 from the agent's final hand-back message (transcript a8dbb63732d3d41f0). The text below the rule is the agent's own words, unedited. Saved late: the final review (finding M4) found these reports had not been saved when the work was done.

---

STATUS: DONE
OWNER: entity-resolution-engineer
WORK ORDER: P5-WO-B1-NEGATIVES - add hard-negative candidate-generation rules for BOTH tasks (identity and work), bump `ruleVersion` to `review-queue-rules/2`, preserve every existing pairId/feature, add tests, do not label or regenerate the committed queue.

FILES CREATED:
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/ReviewPairsNegativesSpec.scala (16 tests)
- (temporary, created and deleted during the run) .../review/ProbeTmpSpec.scala - measurement probe only; not in the tree now

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/review/ReviewPairs.scala (new rules, thresholds, rule version bump)
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/ExpansionQueueSpec.scala (re-measured pins)
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/review/Wo29ReviewSpec.scala (round 20 NEW-5 now asserts the guard refusal; see RISKS)
- /Users/ktran/Documents/GitHub/ScholarChain1/modules/entity-resolution/README.md (rule table, thresholds and justification, measured yields, regeneration note)

Nothing outside `modules/entity-resolution/**` was touched. No label file, no CSV in `review-queue/`, no `review-queue.jsonl`, nothing under `docs/agent-runs/**` was written (queue directory timestamps unchanged: Nov 6 / Nov 8).

RULES ADDED (`review-queue-rules/2`; names in the existing style)
- `R5_CROSS_WORK_SURNAME_DIFFERENT_GIVEN` (RESEARCHER_IDENTITY): representative mentions, same non-empty folded surname, different work keys, `NameRelation.DIFFERENT` with given names present on BOTH sides, NO shared ORCID and NO shared OpenAlex author id, AND corroborating context (same folded venue OR `|yearDelta| <= HardNegativeMaxYearDelta = 5`).
- `W3_TITLE_BAND_BELOW_THRESHOLD` (WORK_RESOLUTION): different work keys, title Jaccard in `[HardNegativeTitleMin = 0.2, SimilarTitleMin = 0.5)`.
- `W4_SAME_VENUE_YEAR_PARTIAL_TITLE` (WORK_RESOLUTION): different work keys, same folded venue, same year, `0 < titleJaccard < 0.5`.
- `W5_SHARED_AUTHORS_DIFFERENT_TITLE` (WORK_RESOLUTION): different work keys sharing at least `SharedAuthorMin = 2` folded author names, `titleJaccard < 0.5` ("same team, different paper").
New machine-only categories: `GIVEN_NAMES_INCOMPATIBLE` (R5), `SAME_AUTHORS_DIFFERENT_TITLE` (W5); `HARD_NEGATIVE` is tagged on the new pairs. Each new pair carries one extra evidence line naming the corroboration (R5) or the shared author names (W5). No existing pair's categories, features, evidence, sides or group keys change.

THRESHOLD CALIBRATION EVIDENCE (measured on the committed samples, 2026-11-10, via the deleted probe spec using the production loaders)
- Work title bands over the 3916 representative work pairs: Jaccard 0 for 2748; `(0,0.2)` 1149 (276 in `[0,0.05)`, 741 in `[0.05,0.10)`, 125 in `[0.10,0.15)`, 7 in `[0.15,0.20)`); `[0.2,0.5)` 11 representative pairs (9 non-synthetic); `>=0.9` 8. Floor 0.2 keeps the substantive overlaps (e.g. two different DAC proceedings volumes) and excludes the 1149 one-generic-token pairs that would flood the queue.
- Identity: 74 cross-work same-surname pairs with incompatible given names exist on the samples (0 of them share an ORCID or OpenAlex author id; 0 have a surname-only mention). 56 are corroborated by venue, 42 by `yearDelta <= 5`, 59 by either; the 15 uncorroborated are not proposed. Window 5 adds 3 beyond venue alone; a wider window would add nothing on these samples.
- `SharedAuthorMin = 2`: shared-folded-author histogram over representative pairs is 0:3901, 1:7, 2:5, 3:2, 4:1. With `>=2` shared authors and title below 0.5 exactly 1 pair exists; `>=1` would add 7 weak pairs.

REPORTED COUNTS (committed samples, default input set, non-synthetic main queue)
- NEW pairs per rule: `R5` 59 (RESEARCHER_IDENTITY) / 0 (WORK); `W3` 9 (WORK); `W4` 14 (WORK); `W5` 1 (WORK). No new rule yields zero for the WORK task: 24 distinct new WORK candidates (the three work rules do not overlap each other here), all tagged `HARD_NEGATIVE`. The WORK task therefore has non-match CANDIDATES for the first time (rule 1 had none: all 111 work pairs were DOI-equal or W2 matches).
- Queue total 568 -> 651 (+83). By task: RESEARCHER_IDENTITY 457 -> 516, WORK_RESOLUTION 111 -> 135.
- Rule-1 yields unchanged: R1 406, R1B 8, R2 42, R3 1, R4 2, W1 104, W2 7. All 568 committed pairIds are still generated (0 missing).
- With the opt-in Crossref expansion: 98 -> 112 expansion-involving pairs (86 identity: 84 R2 + 2 R5; 26 work: 14 W2 + 9 W3 + 4 W4 + 1 W5). Exactly 1 new pair crosses the expansion file and a base file (a W3 pair); rule 1 had none.

COMMANDS RUN
- `sbt -batch "entityResolution/testOnly ...ProbeTmpSpec"` (measurement, 3 runs) - exit 0
- `sbt -batch "entityResolution/testOnly ...ReviewPairsNegativesSpec"` - exit 1 (fail-before demo), exit 0 (after)
- `sbt -batch "entityResolution/test"` - exit 1 (found 1 stale pin), then fixed
- `sbt -batch "entityResolution/scalafmt; entityResolution/Test/scalafmt"` - exit 0
- `sbt -batch check` - exit 0 (final)
- `git status --short`, `ls -l modules/entity-resolution/review-queue/` - exit 0

TEST RESULTS
Fail-before / pass-after (CLAUDE.md rule 2). With the new rule emissions disabled and the version pinned back to `/1` (temporary local edit, then restored from a scratchpad copy):
```
Test run ...ReviewPairsNegativesSpec finished: 11 failed, 0 ignored, 16 total
[error] Failed: Total 16, Failed 11, Errors 0, Passed 16-11=5
```
(the 5 that pass before and after are the stability guards: the pinned `pairId` derivation and the invariants.) After the rules:
```
Test run ...ReviewPairsNegativesSpec finished: 0 failed, 0 ignored, 16 total
```
Final `sbt check` (definition of done), exit 0:
```
[info] scalafmt: Checking 1 Scala sources (.../modules/entity-resolution)...
[info] scalafmt: Checking 4 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
Test run org.scholarchain.entityresolution.review.ReviewPairsNegativesSpec finished: 0 failed, 0 ignored, 16 total 0.134s
Test run org.scholarchain.entityresolution.review.ExpansionQueueSpec finished: 0 failed, 0 ignored, 15 total 0.457s
Test run org.scholarchain.entityresolution.review.Wo29ReviewSpec finished: 0 failed, 0 ignored, 19 total 0.576s
[info] Passed: Total 648, Failed 0, Errors 0, Passed 648
[info] Passed: Total 661, Failed 0, Errors 0, Passed 660, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 880, Failed 0, Errors 0, Passed 880
[success] Total time: 295 s (0:04:55.0), completed Nov 10, 2026, 1:54:29 PM
[info] Passed: Total 83, Failed 0, Errors 0, Passed 83   (meta-build VersionLedgerSpec)
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```

VALIDATION RESULTS (hard constraints)
1. `pairId` derivation unchanged: pinned by test, including `ReviewPair.IdTag == "review-pair/v1"`, the explicit formula `"pair-" + Hashing.hash32(IdTag, task.toString, refA, refB)`, two literal values (`pair-c62dbf87ad380ab036f9a8244ad430ae`, `pair-fc6a639329e84455a34dfff2dde74720`), task and side-order sensitivity, and recomputation of all 568 committed pairIds from their task and side references.
2. Existing rules unchanged: for each of the 568 committed queue lines the rebuilt line is compared field by field; every field is byte-identical except `ruleVersion` (`/1` -> `/2`, asserted) and `generationRules` (asserted to be exactly the same set - no existing pair gained a rule). Subset test: committed pairIds subset of new; `651 - 568 = 83`.
3. Nothing labelled: all 83 new lines asserted `state=UNREVIEWED`, empty `label`, `reviewer`, `reviewedAt`, `adjudicationStatus`, `agentSuggestionUnreviewed = null` by default, `categoriesStatus` unchanged. No label file written or read for writing.
4. No tool suggestion or category in human sheets: `review-sheet.csv` header is still `pairId,task,sideA,sideB,evidence`, and every row is asserted to contain none of the category names (required vocabulary plus every category actually produced) and none of `LIKELY_MATCH`, `LIKELY_NON_MATCH`, `NO_SUGGESTION`, `agentSuggestion`. `labels-template.csv` still carries pairIds only. Sheet generation code itself was not changed.
5. No edits to `review-queue/*.csv`, the committed labels, or `docs/agent-runs/**`.
6. Tests cover: each new rule fires on the committed samples with pinned counts; R5 excludes shared-ORCID and shared-OpenAlex-author-id pairs (fixtures: both fall back to R2/R3 or R4); R5 requires corroboration and given names on both sides; the W3 floor and the W2 boundary; W4 needs same venue AND same year AND overlap; W5 needs 2 shared authors; determinism (two `QueueBuilder.run` builds give identical files and manifest) and input-order independence; the subset and pairId-stability properties.
7. Ordering unchanged (`sortBy(p => (p.task.ordinal, p.pairId))`), asserted.

Provenance of the measurements: inputs `datasets/samples/dblp/dblp-2026-11-01-sample.xml` (+ pinned DTD), `datasets/samples/crossref/crossref-works-sample.jsonl`, `datasets/samples/openalex/openalex-works-sample.jsonl`, `datasets/samples/orcid/orcid-synthetic-*.xml` (3, synthetic, excluded from the main queue), read through `SourceRecords` (156 non-synthetic works, 89 work-key representatives); rule version `review-queue-rules/2`, text norm `review-text-norm/1`, surnames `common-surnames/1`; no output path written by me. Rule-2 builder output hashes, for the orchestrator's regeneration evidence (measured 2026-11-10, now pinned in `ExpansionQueueSpec`): review-queue.jsonl `33532e28d658b3068037e0a90242784e4ded067a187518283c2a02124366bc2e`, manifest `cbf280b0602a3e5c3df21250d017eff8c8e64be0ecbe8d8acd5d20d55b122024`, labels-template.csv `d7500ced8a7aa867882ad5069a2548dd2371a33619dac894b3222642a08f5cdc`, review-sheet.csv `365f35627fef35c1c6c7c36281050564033a455e12dad5a9582f754c8a9d3357`.

ASSUMPTIONS
1. The committed `modules/entity-resolution/review-queue/review-queue.jsonl` is the rule-1 baseline and stays in place during this work order; my stability test reads it as the baseline (it asserts `ruleVersion == review-queue-rules/1` on it).
2. Updating measured pins in my own module tests (expansion counts, flag-off builder hashes, the round-20 NEW-5 regeneration expectation) is in scope, since rule 2 necessarily changes the builder's output bytes; the committed-file hashes in `HistoricalFixturesSpec` were NOT touched.
3. Category tags are machine-only hints; adding `HARD_NEGATIVE`, `GIVEN_NAMES_INCOMPATIBLE` and `SAME_AUTHORS_DIFFERENT_TITLE` to new pairs only is not labelling and is excluded from sheets (asserted).
4. "At least 2 shared folded author names" is a better operational reading of "same author set" than strict set equality, which fires 0 times on these samples with a low title similarity.
5. Suggestions remain off in the committed queue (`withSuggestions = false`); the R5 suggestion value is only reachable with `--with-suggestions` and never reaches a sheet.

RISKS
1. Hook block, verbatim (I stopped that path and did the exploration in Scala instead; no rephrasing, splitting or scripting of the blocked command was attempted):
```
PreToolUse:Bash hook error: ["$CLAUDE_PROJECT_DIR"/.claude/hooks/guard-dangerous.sh]: BLOCKED by .claude/hooks/guard-dangerous.sh
  What: command references secret material: x[0].key
  Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context.
  Instead: Use AWS Secrets Manager references, or an approved local placeholder such as config/local.conf.example. Report BLOCKED-ON OWNER or MANUAL ACTION REQUIRED if you need a human to supply a value.
```
(The blocked command was a throwaway Python corpus probe whose text contained the token `.key`; the same measurements were obtained through the production Scala loaders.)
2. Regeneration is refused in place. `ReviewCli queue` with no `--out-dir` (and even with `--force-regenerate`) now exits 1 and writes nothing, because `batch-labels-reviewed.csv` sits beside the queue with 200 labels ("labelling has begun"). I updated `Wo29ReviewSpec` round-20 NEW-5 to assert this refusal plus "nothing changed". The orchestrator must regenerate into a NEW directory (and `--out-dir` refuses any path under a directory named `review-queue`, case-insensitively).
3. Pins that will need re-measuring AFTER the orchestrator regenerates and the human adopts a rule-2 queue (route a follow-up work order to me; I did not pre-change them because the committed file is the current baseline): `HistoricalFixturesSpec` (sha256 of the committed `review-queue.jsonl`, `batch-manifest.json`, `batch-labels-template.csv`), `QueueSplitSpec` (`entries.size == 568` and the labelled-split equality), `ExpansionQueueSpec` "frozen batch bytes" (reads the committed queue), and `ReviewPairsNegativesSpec` itself (its rule-1 baseline would have to point at a frozen copy of the rule-1 queue rather than the replaced file).
4. Sample size limits the negatives available: the WORK task gains only 24 candidates and `W5` only 1, because the default input set is 156 non-synthetic sample works. `datasets/samples/expansion/crossref-works-expansion.jsonl` (30 records) is read only under the opt-in flag and is not in the Phase 4 input set; folding it in needs a `hadoop-engineer` change (`PipelineDriver` takes a single `--crossref-works`) and a human decision. As instructed, I did not act on it.
5. Precision per task will still be unmeasurable until the human labels some of the 83 new pairs: the rules create the possibility of a labelled NON_MATCH, they do not create labels. How many of the 24 work candidates and 59 identity candidates land in the held-out partition depends on the split, which is recomputed from group keys after regeneration.
6. Some of the 83 candidates will genuinely be MATCHes (for example the W5 pair `'ftd'` vs `'ftd: An Exact Frequency to Time Domain Conversion ...'` looks like one truncated title). That is intended: they are questions, and ambiguous examples are the human's to resolve, not mine.

MANUAL ACTION REQUIRED
- The human (not me) decides whether to adopt a rule-2 queue, and labels the new candidates; no agent may label them. Ambiguous examples (for example the W5 truncated-title pair) are for the human architect.
- The orchestrator regenerates the queue into a NEW output directory and records that evidence (the four rule-2 hashes above are the expected values for the default input set).

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: gold-set evaluation and match-policy review (orchestrator regenerates the queue; the human resolves ambiguous examples and labels; precision/recall/F1 are then reported per task with the gold-set version). Code review by `code-reviewer` applies to this change.
