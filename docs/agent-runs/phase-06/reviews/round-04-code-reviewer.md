# Phase 6 code review, round 4 (schedule-guard round): APPROVE

Reviewer: `code-reviewer` (fresh, independent, read-only). Tree: HEAD `3321533` plus the uncommitted working tree as identified in `../verification/p6-wo-09-gate-round4.md` (tracked-diff `7d3823e5…`, 73 untracked files `df986d24…`). Saved by the orchestrator verbatim on 2026-11-11.

Orchestrator note: after this APPROVE, no source, test or doc file was changed, so the approved tree is the round-4 gate tree. The three NITs are carried to the human gate as proposed recorded conditions, not fixed, because a fix would change the approved tree and need a new gate and review.

---

VERDICT: APPROVE

**Summary.** All 7 round-3 findings are fixed in the current tree, and none of the round-1 or round-2 fixes has regressed. The human's option (b), "Drop and count it", is implemented correctly. I checked it line by line in `CanonicalTablesJob` and `CoauthorGraphJob`. I also worked adversarial cases 1, 2 and 2b, the RepairR8Spec shapes and the two GraphFixtures F1 tests out by hand, and every value matches. The disclosure and knownLimitations[1] now state both directions of the bias, with counts read from the ledger, and a test asserts that text. The gate-r4 replay matches the R11 run on all 32 record counts and recordDigests (I compared each one). Three NITs remain, none blocking, plus the existing human-decision items.

**Recommended next step.** Take the gate to the human with the NITs below as recorded conditions, or have documentation-engineer make the two doc NIT fixes (1, 2) during closeout. The doc is part of the untracked tree digest, so the orchestrator would then need to record tree identity again.

## Findings (most severe first)

**1. NIT. A summary bullet in the doc still gives only one direction of the identity bias.**
- Where: `docs/graph-analytics.md:1015` (heading "Known undercounts and the known overcount", singular) and `:1021-1023` ("Unmerged identities (entry 1). They can understate `C_r` and `W_r`.").
- Owner: documentation-engineer.
- Problem: this is what's left of round-3 finding 1, which was about the manifest. The verbatim quotes are correct:
  - section 4, `:223-226`;
  - disclosure 3, `:923-936`;
  - knownLimitations[1], `:1039-1048`.
  This paraphrase was not updated. Since R8 and R11 the run also has a coauthor overcount from rejected mappings, so "the known overcount" is no longer one.
- Failure scenario: a reader of section 11 who stops at the summary list would take unmerged identities as an undercount only. In the GraphFixtures f1 case, D's C_r of 3 is actually overstated.
- Evidence to accept: the bullet says "understate one person's C_r/W_r and overstate their coauthors' C_r/W_r", and the heading is pluralized. Or the human accepts it as is.
- Decision: acceptable as a recorded condition. It is a paraphrase that points to the correct verbatim text in section 12, runtime outputs never consume it, and Phase 9 quotes the manifest, which is correct and tested. Fixing it is a two-line doc change.

**2. NIT. The lineage-copy pointer in the doc is out of date.**
- Where: `docs/graph-analytics.md:591-595`.
- Owner: documentation-engineer.
- Problem: it lists the `_lineage` copies only in `p6-wo-09-gate-r3-run-manifests/` and `r3-run-manifests/`. The current-tree copy, `p6-wo-09-gate-r4-run-manifests/_lineage/` (32 files, no `.crc`), was written after R13.
- Failure scenario: a reader is sent to an older tree's lineage.
- Decision: acceptable as a recorded condition. The doc says elsewhere that the round-4 gate record is authoritative, and that record names the copy.

**3. NIT. The rejected-mapping sentence overstates the effect for node-ID collisions.**
- Where: `modules/spark/src/main/scala/org/scholarchain/spark/RunOutputs.scala:1029` (`RejectedMappings.sentence`).
- Owner: spark-engineer.
- Problem: the sentence says rejected positions "stay separate UNLINKED singletons, so the record's other authors count them as separate coauthors (an OVERSTATED C_r and W_r…)". That is exact for F1. For a NODE_ID_COLLISION position on a record that does not hold the colliding singleton, the effect is a split of the person, not a coauthor overcount.
- Failure scenario: in adversarial case 2b, B on n2 sees one node, M0, so B's C_r = 1 is not overstated, but the sentence implies it is.
- On the sample both counts are 0, so no manifest states a false number today. The general split/understate direction is already in the same disclosure.
- Evidence to accept: wording such as "the F1 positions' coauthors on the record count them separately (overstated); collision-rejected positions are split from the colliding singleton". Or the human accepts it.
- Decision: acceptable as a recorded condition. Fixing it would change manifest text, the RepairR11Spec fragments and the doc quotes, and would need a new gate run. That is not worth it before the gate, given the counts are 0 on the sample.

## Round-3 findings

| # | Status | Basis (current tree) |
|---|---|---|
| 1 LOW, two-direction disclosure | RESOLVED | Both directions are stated:<br>- `inheritedUncertainty`, `RunOutputs.scala:653-656`: "in BOTH directions… OVERSTATES the coauthor's C_r and W_r";<br>- knownLimitations[1], `:716`.<br>Both append `RejectedMappings.of(e).sentence` (`:1018-1044`), with counts from `droppedValue` (F1, NODE_ID_COLLISION) and `resolutionSelfPairsDropped`; no literals.<br>Tests: `RepairR11Spec.scala:34-75` covers the end-to-end F1 fixture with counts 2/0/1 and a zero-count run.<br>Mutations "disclosure-one-direction" and "limitation-one-direction" fail at `:62` and `:72`, which match the current file.<br>Doc quotes at `:923-936` and `:1039-1048` match the code strings word for word. The leftover paraphrase is NIT 1. |
| 2 LOW, human decision (b) | RESOLVED | Job 1: F1 and collision positions keep UNLINKED singletons, with `rejectedNodeId` set from the pre-unlink `rawNodeId` (`CanonicalTablesJob.scala:349-386`).<br>Job 2: `wouldBe = rejectedNodeId.orElse(rawNodeId)` drops and counts would-be self-pairs before the AUTHORED check (`CoauthorGraphJob.scala:433-452`). The counter comes from `byReason` (`:270-275`). `f1RejectedMappingPairs` is gone; adversarial cases 1 and 2 assert it is absent.<br>Hand derivations all match: case 1 (B 1,2,2,2.0,2,2; S0 and S2 1,1,2,2.0,2,1; 3 edges; self-pair 1), case 2 (F 1,0,1,1.0,1,0; G 1,2,3,3.0,3,2; 5 edges; self-pairs 3), case 2b, the RepairR8Spec collision test, and the GraphFixtures sp and f1 tests. |
| 3 NIT, stale mutation evidence | RESOLVED | `r11-mutations.out` was re-run. "passthrough-reserialize" fails at `RepairR8Spec.scala:244` and `:287`, and "check-no-source-read" at `:327`. All three lines match the current file (end lines of munit assertions). |
| 4 NIT, T_r/M_r wording | RESOLVED | `RunOutputs.scala:999` and `:1001` now say "coauthors per paper (team size - 1)". The test is at `RepairR11Spec.scala:77-89`, including no "team sizes" anywhere, and the "team-sizes" mutation fails it. |
| 5 NIT, pass-through overclaims | RESOLVED | The invariant moved to `PassThrough.check` (`Export.scala:573-591`), which `write` calls (`:553`):<br>- sha256 of written vs kept bytes;<br>- for keep-all copies, the source sha256 re-read on the driver (`:512-519`);<br>- the count part is now described as a count check.<br>`RepairR8Spec.scala:278-328` calls `check` directly: clean (0), count mismatch (1), re-serialized copy (1, "some"), changed source (1, "all"). R3b (`SparkR3AdversarialSpec.scala:182-230`) now compares raw sha256 with a CRLF source. Doc 7.2 (`:493-505`) is corrected. |
| 6 NIT, stale doc statements | RESOLVED | The R8 double run is cited in doc `:707-712` and `:1280-1284`. The "ordinary edge" claim is replaced and marked as corrected (`:198-206`). |
| 7 NIT, evidence housekeeping | RESOLVED / human item | No `.crc` files (checked with `ls -la`) in gate-r3, r3 or gate-r4 `_lineage`. Code and rule versions stay `/1` through R8 and R11 behaviour changes; that is acceptable before the first commit and stays a human item. |

## Regressions of earlier rounds

None.
- Round 2:
  - **Finding 1:** `MetricPartitions.Metrics` still has 18 entries naming both partitions (`RunOutputs.scala:996-1015`), and `RepairR3Spec` is unchanged.
  - **Finding 2:** the byte copy is still used.
  - **Finding 3:** `Pipeline.scala` is unchanged since R8.
  - **Finding 5:** it moved on to the human's option (b).
- Round 1:
  - No sample literal was added to the new disclosure text.
  - The gate-r4 copy has 32 lineage files.
  - The script comments (`run-bounded-spark.sh`, unchanged since 02:27) name `SparkAnalyticsMain` and keep dry-run by default.
  - Findings 7 and 13 remain human decisions.

## New-defect search on R11 to R13 (nothing above NIT found)

- **Collision cascade.** A position un-linked by a collision exposes a new singleton ID that no later collision check sees. That results in mixed statuses, which `RESEARCHER_INVALID` catches; it is not silent. This behaviour predates R11.
- **Self-pair precedence.** The self-pair check runs before `PAIR_ENDPOINT_NOT_AUTHORED`, so either way the pair is dropped and counted.
- **Pairs not counted.** Pairs on teams above `maxTeamSize` are not counted, as the docs say. Pairs on works without a year are counted.
- **`PassThrough.check` gaps.** It passes silently if `sourceSha` lacks a keep-all source. `write` always fills it, so this is unreachable in production. A count-only violation has empty sample keys, which is acceptable.

## Human-decision items (reported, not blocking)

- Round-1 findings 7 (P6-WO-02 hook workaround) and 13 (monotone label-propagation rule).
- Gate conditions:
  - no `human-gate-authorize.md` (chat authorization only);
  - bounded EMR run NOT RUN, deferred to after Phase 14;
  - Scala 2.12 (EMR) vs 2.13 (jar);
  - two Hadoop versions on the adversarial test classpath;
  - the test-scope `adversarial -> sparkAnalytics` edge (human-approved in chat, still to be confirmed at the gate).
- documentation-engineer's Bash writes:
  - repair-10, scratchpad (disclosed earlier);
  - repair-13, COMMANDS RUN: in-place `python3 -I` edits of its own `docs/graph-analytics.md`, and piping doc-extracted checks into zsh. These stay inside its own territory, but they are Bash writes (Known gap 1A).
- Code and rule versions stay `/1` across behaviour changes (round-3 finding 7).

## What I verified

- **Code:**
  - `CanonicalTablesJob` and `CoauthorGraphJob`, read in full;
  - `RunOutputs`: disclosures, limitations, `MetricPartitions`, `RejectedMappings`, `Preflight`, pass-through specs;
  - `Export.scala`: `PassThrough` (copy, write, check).
- **Tests:**
  - `RepairR11Spec`;
  - `RepairR8Spec`;
  - the GraphFixturesSpec F1 tests;
  - adversarial cases 1, 2, 2b and 3, and R3b.
  I worked out the expected values by hand myself.
- **Docs:** `docs/graph-analytics.md` sections 1-15 against the code and evidence; `modules/spark/README.md` identity rules.
- **Gate log:**
  - same tree identity before and after (lines 3-6 and 1426-1429);
  - `EXIT(sbt check) 0` at line 1406 (Spark 67, core 769, hadoop 682 with 1 skipped, ER 292, adversarial 912, meta-build 83);
  - replay EXIT 0;
  - `DIGESTS_EQUAL_IGNORING_CONTENTHASH True` at line 1424.
- **Determinism:**
  - all 32 recordCount and recordDigest values are equal between `p6-wo-09-gate-r4-run-manifests` and `r11-run-manifests`;
  - the pass-through contentHash values are equal too.
- **Tree:**
  - 73 untracked files outside phase-06, which matches the gate;
  - the tracked diff digest is unchanged from round 3;
  - every main and test source mtime (latest `Export.scala` 09:43:57 local) is before the gate start (16:25:16Z = 10:25 local);
  - R11 log line 1472 shows Spark 67.
- **Boundaries:**
  - no change to constitutional files, README, other modules, infra, `Versions.scala`, `Dependencies.scala` or plugins;
  - the build diff adds only the test-scope edge, with no new coordinate;
  - core, build and scripts have not changed since round 2/3;
  - `validate-agent-files.sh --all`: VALIDATION PASSED.
- **Protected evidence:** no `human-gate*`, `ratification*` or `commit.txt` under phase-06.
- **README Phase 6 Gate items:** every item is covered except the bounded EMR run, which is a recorded human condition.

## What I could not verify

- I could not run sbt, Spark, mutations, `shasum` or the tree-digest script (outside my allowlist).
- I could not read the run manifest JSON: it is one line of about 38k tokens, too large for Read. The manifest text therefore rests on the code, the RepairR11Spec end-to-end assertions and R13's stated verbatim check.
- I could not search untracked files with grep (blocked; see RISKS), so I read them in full instead.
- I could not check per-suite Spark test names in the gate log; I relied on the totals.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: Phase 6 code review round 4 (schedule-guard round) of the full uncommitted tree against HEAD 3321533: verdict, findings with gate handling, round-3 resolution table, regression check.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `git status --porcelain` (0)
- `ls -R .../docs/agent-runs/phase-06` (0)
- `ls -laTR .../modules/spark/src` (0)
- `ls -laT .../phase-06/verification` (0)
- `grep -n "RejectedMappings\|…" .../RunOutputs.scala` (BLOCKED, see RISKS)
- `ls -laT .../tests/adversarial/.../spark` (0)
- `ls -la` of the spark README, `graph-analytics.md` and the two scripts (0)
- `ls -laTR .../modules/core/src` (0)
- `ls -laT` of `build.sbt`, `VersionLedgerSpec`, `entity-resolution.md`, `scripts/emr/README.md`, the tree-digest script (0)
- `git status --porcelain --untracked-files=all | grep "^??" | grep -v "docs/agent-runs/phase-06/" | wc -l` (0; 73)
- `git status --porcelain --untracked-files=all -- docs/agent-runs/phase-06 | grep -i -e human-gate -e ratification -e commit.txt` (no match)
- `git status --porcelain --` on the constitutional, README, other-module, infra and project ledger paths (0, empty)
- `.claude/hooks/validate-agent-files.sh --all` (0, VALIDATION PASSED)
- `git diff HEAD -- build.sbt` (0)
- `ls -la` of the gate-r4 `_lineage` (0)
- `ls -laR` of the gate-r3, r3 and r11 manifests (0)
- `git status --short --` on the gate log (0)
- `git show HEAD:README.md | grep -n -e "^## " -e "^### " -e "Phase 6"` (0)
- `git show HEAD:README.md | head -1350 | tail -102` (0)
TEST RESULTS: not run (sbt is outside my allowlist). I relied on `verification/p6-wo-09-orchestrator-gate-round4.log`: EXIT(sbt check) 0 at line 1406; Passed 67 / 769 / 682 (1 skipped) / 292 / 912 / 83; gate marker recorded at line 1405; replay EXIT 0 at line 1419; DIGESTS_EQUAL_IGNORING_CONTENTHASH True at line 1424.
VALIDATION RESULTS: validate-agent-files PASSED; my own comparison of the 32 recordCount and recordDigest values between the gate-r4 and R11 sidecars (all equal); hand derivations of adversarial cases 1, 2 and 2b, the RepairR8Spec collision, case-1 and case-2 shapes, and the GraphFixtures F1 tests (all match); mutation line numbers checked against the current files (all match).
ASSUMPTIONS:
1. File mtimes reflect the real edit order.
2. The run manifest text equals what `RunOutputs` builds; the JSON is too large to read.
3. The chat authorizations and the human decision quoted in `run-status.md` are accurate.
RISKS:
1. Hook block, verbatim: "PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things. Instead: Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq." The command was `grep -n "RejectedMappings\|resolutionSelfPairsDropped\|f1RejectedMappingPairs\|NODE_ID_COLLISION\|SAME_RECORD_POSITIONS" .../RunOutputs.scala`. I did not rephrase it; I read the file with Read instead.
2. NIT 3 is runtime manifest text. If it is not fixed, a future run with collision rows would state a coauthor overcount that partly does not apply.
MANUAL ACTION REQUIRED:
- The human decides whether to accept NITs 1 to 3 as recorded conditions.
- The human handles the open items: round-1 findings 7 and 13; gate conditions (no `human-gate-authorize.md`, EMR NOT RUN, Scala 2.12 vs 2.13, test classpath, confirming the test-scope edge); documentation-engineer's Bash writes (repair-10 and repair-13); versions staying `/1`.
BLOCKED-ON OWNER: none required for this verdict. Optional repairs:
- documentation-engineer: NITs 1 and 2 (`docs/graph-analytics.md:1015-1023` and `:591-595`);
- spark-engineer: NIT 3 (`RunOutputs.scala:1029`), with matching RepairR11Spec fragments and doc quotes.
BLOCKED-ON EVIDENCE: none
NEXT GATE: the Phase 6 human gate. Any optional doc repair needs a fresh tree-identity record from the orchestrator first.
