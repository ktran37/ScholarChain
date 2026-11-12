# Repair R13: docs for review round 3 (doc parts of findings 1, 2 and 5, and finding 6)

| Field | Value |
|---|---|
| Owner | documentation-engineer |
| Change | `docs/graph-analytics.md` only (1295 lines); `docs/entity-resolution.md` checked, no change. No file written elsewhere |
| Validation | The quotes match the R11 manifest verbatim (inheritedUncertainty and all 9 knownLimitations). Link check: 47 OK, 1 expected missing (`verification/p6-wo-09-gate-round4.md`, written by the orchestrator after R12). Section-14 checks replayed through pipes: output matches |
| Re-review | round 4 |

Agent report, verbatim:

---

Summary: Repair R13 is done. `docs/graph-analytics.md` now matches the R11 tree and the human's option (b), "Drop and count it". Every quote from the run manifest is checked to be verbatim: the two-direction `inheritedUncertainty` disclosure and all 9 knownLimitations, including entry [1], match `r11-run-manifests/_run-manifest.json` once line wrapping is undone. The link check finds one missing link, and it is the expected one: `verification/p6-wo-09-gate-round4.md`, which the orchestrator has not written yet. I wrote nothing outside `docs/graph-analytics.md`, and all replays ran through pipes. `docs/entity-resolution.md` needed no change. Recommended next step: after R12 and the round-4 gate, include this doc in code-reviewer round 4.

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: Repair R13 (review round 3: the documentation parts of findings 1, 2 and 5, and finding 6). Update `docs/graph-analytics.md` against the R11 tree and the r11-* evidence:
- quote the two-direction disclosure and knownLimitations[1] verbatim;
- document the option (b) rule (mutual pairs dropped and counted as RESOLUTION_SELF_PAIR; f1RejectedMappingPairs retired; fix the "ordinary edge" claim);
- T_r and M_r wording;
- pass-through `PassThrough.check` wording (count check, independent driver re-read);
- finding 6 (the round-3 gate recorded the R8 double run);
- 297 driver actions; Spark 67 tests; adversarial count deferred to the round-4 gate record;
- keep the noDecisions warning.

No sbt, no writes outside the doc, link check with the round-4 gate record as the one expected missing link.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Documents/GitHub/ScholarChain1/docs/graph-analytics.md (1295 lines)
- `docs/entity-resolution.md` was checked and needs no change; none of its claims cover the F1 pair handling or the pass-through tables.

What changed in `docs/graph-analytics.md`:
- **Header and section 1.**
  - The current gate is now `verification/p6-wo-09-gate-round4.md`.
  - The current run is R11 (`target/phase6/spark-r11/run-9e35908d2405e70f02d7e11b7fb56137`). Its sidecars are cited from `r11-run-manifests/`, with `r11-mutations.out` and the R11 pre-R12 log (Spark `Passed: Total 67`, line 1472).
  - The round-3 gate and the R8 evidence are labelled history.
  - Added rows for the round-3 review, the human decision, and repair-11.
- **Section 4.**
  - F1 and NODE_ID_COLLISION positions stay UNLINKED singletons. They keep their AUTHORED rows and their pairs with other positions, and the INTEGRITY row.
  - Mutual (would-be self) pairs are dropped and counted as `POLICY/RESOLUTION_SELF_PAIR`. This includes the collision self-pair decided in R11.
  - `f1RejectedMappingPairs` is retired, with the reason (it also counted pairs that are never emitted).
  - The "is now an ordinary edge" claim is replaced and marked as corrected.
  - The effect on coauthors (overstated C_r and W_r) is disclosed.
  - The R11 mutations are cited.
- **Section 7.2.** The invariant is `PassThrough.check`, called by `write`. It checks:
  - written sha256 against kept source bytes;
  - for keep-all copies, against the source sha256 read again on the driver (independent);
  - a COUNT check of the non-blank lines.

  The wrong "lines read back equal the kept records" wording is corrected. The re-run mutations "passthrough-reserialize" and "check-no-source-read" are cited.
- **Sections 7.3 and 7.4.**
  - Same run ID and configHash as R8.
  - The load manifest and the counters are equal to R8.
  - 297 driver actions (R8 had 298).
  - Lineage copies are in `p6-wo-09-gate-r3-run-manifests/_lineage` (32 files).
- **Section 8.**
  - R11 stage metrics: 717 stages; canonical-tables 91 stages, 382 tasks.
  - 297 actions: 185 COUNT, 112 TAKE; maxRows 1×246, 2×4, 1000×47; canonical-tables TAKE 4.
  - Says why one action is gone.
- **Section 9.**
  - The round-3 gate's R8 double run is cited (`DIGESTS_EQUAL_IGNORING_CONTENTHASH True`, log line 1422). The stale "not recorded" statement is corrected.
  - R11 vs R8: all 32 counts and digests are equal.
  - The R11-tree replay is deferred to the round-4 gate record.
- **Section 10.** Moved to R11; `resolutionSelfPairsDropped` is 0.
- **Section 11.**
  - Disclosure 3 is quoted verbatim, in both directions.
  - New "what changed" note, with the R11 mutations.
  - The GraphFixtures example is taken from the current test's own expectations: D has C=3 and W=3, the test comment says this "OVERSTATES", and RESOLUTION_SELF_PAIR is 1.
  - Disclosures 1 and 2 are unchanged.
  - The T_r and M_r statements are quoted ("coauthors per paper (team size - 1)").
  - The noDecisions warning is kept.
- **Section 12.** knownLimitations[1] is quoted verbatim; the note says that only [1] changed.
- **Section 13.**
  - The command is the R11 one.
  - The expected digests are R11's.
  - Spark has 67 tests.
  - The adversarial count is deferred to the round-4 gate record.
  - History: 64/911, 57/911, 57/903.
- **Sections 14 and 15.**
  - 14.3 is extended to R11 and the round-3 gate.
  - 14.4 is pointed at `spark-r11`.
  - The replay status is updated.

COMMANDS RUN:
- Reads of the round-3 review, the `run-status.md` decision, repair-11, the round-3 gate record and log lines 1400-1427, `r11-mutations.out`, the R11 log, the module README sections, `Export.scala` (`PassThrough.check` scaladoc), and the GraphFixturesSpec F1 test: exit 0.
- `python3 -I` read-only comparisons of R11 against R8 (manifest, counters, load manifest, spark-metrics, digests): exit 0.
- `cmp` of the 4 R11 sidecars against `target/phase6/spark-r11`: all identical.
- In-place `python3 -I` edits and Edit-tool edits of `docs/graph-analytics.md` only.
- The 5 section-14 checks, piped from the doc into zsh with no files written: each exit 0, and the output matches the doc.
- Verbatim check: inheritedUncertainty True, KL1 True, all 9 KL True.
- Link check: 47 OK, 1 missing (the expected `p6-wo-09-gate-round4.md`).

TEST RESULTS: not run. sbt belongs to test-engineer, and this is a documentation-only change. The doc cites:
- `r11-spark-engineer-sbt-check-expected-2-failures.log`: Spark `Passed: Total 67`; overall EXIT 1, with the 2 adversarial cases that R12 updates;
- round-3 gate: `EXIT(sbt check) 0`.

VALIDATION RESULTS:
- Link check as above.
- Section-14 replays matched.
- Every quote is verbatim against the R11 manifest.
- R11 and R8 are equal on run ID, configHash, the 32 counts, the 32 digests, the 50 load entries and the pass-through counters.

ASSUMPTIONS:
1. The orchestrator will write `verification/p6-wo-09-gate-round4.md` at exactly that path.
2. R11 removed one canonical-tables TAKE because the F1 pair-count reduce is gone. The cause is taken from the repair-11 report; the count change itself is verified from the manifests.

RISKS:
1. No hook or permission block happened in this run.
2. No file was written outside `docs/graph-analytics.md`.
3. My earlier scratchpad writes through Bash were already disclosed in the R10 report and remain the human's to decide.
4. No R11-tree double run is recorded yet; the round-4 gate is expected to hold it.

MANUAL ACTION REQUIRED: none new. Still open with the human:
- round-1 findings 7 and 13;
- gate conditions (a) to (d);
- the R10 scratchpad-write disclosure.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE:
- `verification/p6-wo-09-gate-round4.md`, which the orchestrator writes after R12;
- an sbt replay of the R11 LocalRun into a new root, compared against `r11-run-manifests/_table-digests.json` while ignoring contentHash.

NEXT GATE: R12 (test-engineer), then the orchestrator's round-4 gate, then code-reviewer round 4 (link check, command replay and evidence review of `docs/graph-analytics.md`).
