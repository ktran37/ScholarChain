# Phase 9 repair 02, test-engineer final report

Saved by the orchestrator from the agent's final report (2026-11-14). Orchestrator check: `tests/adversarial/target/p9-repair-02/sbt-check.log` ends `SBT_CHECK_EXIT=1`; the only `==> X` lines are R02-1 (P9-F18) and R02-2 (P9-F19); `shasum -c SHA256SUMS` OK for all 5 entries (log, results, known-failures v1 and v2, queries v1). Outputs copied to `../verification/p9-repair-02/` (relative entries in the copied `SHA256SUMS` resolve only from the original directory).

STATUS: PARTIAL
OWNER: test-engineer
WORK ORDER: Phase 9 repair 02: (1) known-failures v2 (remove BQ-19, BQ-30, BQ-32, BQ-40 only after each passes against its unchanged label; keep BQ-13, BQ-33; re-pin; change no label); (2) adversarial re-test of repair 01 (recombined claim text under `rag-claim-text/1`, QuestionCoverage over-abstention, ties, affiliation years, ranking split, no callers of removed `retrieve`); (3) one full `sbt check`.

## Summary
- Tolerated list updated; BQ-19, BQ-30, BQ-32, BQ-40 pass against unchanged labels.
- Benchmark 44/46 (graph retrieval 44/46, answer 44/46); semantic mean recall 0.739 on 23 items (18/23 at least one relevant summary).
- `sbt check` SBT_CHECK_EXIT=1; only 2 failures, both new DEFECT tests: P9-F18 (HIGH), P9-F19 (MEDIUM).
- All 5 earlier DEFECT tests (G4b, G4c, G2c, G5f, G7e) pass. Ties, affiliation-year rule and ranking split match the oracle with 0 problems; `retrieve` has 0 callers.

## Tolerated list
v1 kept frozen (pin `4a27aaf7aa8893db74fc13b2bf7e0ead1c515cd7b6de9480599e85d8164cbc40`, still tested). New `tests/adversarial/src/test/resources/benchmark/benchmark-known-failures-v2.jsonl`, sha256 `85a5d2088b65b539c928c321cd5a58fd5b30b748140156cd53f9b4022d398694`, pinned in `P9BenchmarkLabelsSpec`; header names v1 and its sha and lists the 4 removed items with findings (F04, F03, F05, F02). Holds BQ-13 and BQ-33 only, byte-identical to v1 (tested). `benchmark-queries-v1.jsonl` still `21dd9f4f…2963`.

## Per-category benchmark
| Category | Items | Pass | Graph retrieval | Answer | Semantic mean recall (items scored) |
|---|---|---|---|---|---|
| coauthor-breadth | 6 | 6 | 6 | 6 | 1.00 (1) |
| maximum-team-size | 3 | 3 | 3 | 3 | 1.00 (2) |
| direct-collaboration | 4 | 3 | 3 | 3 | 0.75 (4) |
| shortest-path | 5 | 5 | 5 | 5 | 1.00 (3) |
| components | 2 | 2 | 2 | 2 | 1.00 (2) |
| communities | 2 | 2 | 2 | 2 | 0.75 (2) |
| bridge-researchers | 4 | 4 | 4 | 4 | 1.00 (3) |
| temporal-change | 2 | 2 | 2 | 2 | 0.25 (2) |
| topics | 3 | 3 | 3 | 3 | 0.00 (3) |
| institutions | 2 | 1 | 1 | 1 | n/a |
| evidence | 2 | 2 | 2 | 2 | 1.00 (1) |
| abstention-ambiguous | 5 | 5 | 5 | 5 | n/a |
| abstention-unknown | 2 | 2 | 2 | 2 | n/a |
| abstention-out-of-window | 3 | 3 | 3 | 3 | n/a |
| abstention-identity-uncertain | 1 | 1 | 1 | 1 | n/a |

Failing: BQ-13, BQ-33 (known, P9-F07).

## New findings
| ID | Severity | Owner | Finding | Test |
|---|---|---|---|---|
| P9-F18 | HIGH | rag-engineer | Words are checked, not what they say together: a false sentence built only from licensed names, IDs, numbers and phrases is VERIFIED; 6/6 cases VERIFIED and stated, each false by the raw sample: (1) local ranking claim with two names swapped (Tianshu Hou 8, Quan Chen 7; text puts Quan Chen at 8); (2) "In 2010-2029, Quan Chen has 8 distinct coauthors and Tianshu Hou has 7 distinct coauthors." (values swapped); (3) "In 2010-2029, Quan Chen has 8 distinct coauthors." (other researcher's value); (4) "In 1996-2009, Alberto Sangiovanni-Vincentelli coauthored 1 publications with A. Mehrotra (1999-1999)." (no edge joins them; count from the R.K. Brayton edge); (5) "Randal E. Bryant is researcher orcid:0000-0001-6190-8707 (resolution LINKED)." (Seshia's ID); (6) "The name Randal E. Bryant may refer to Sanjit A. Seshia." Same threat as P9-F01 (a live model writes the claim). | `P9Repair02ClaimTextSpec` R02-1 DEFECT (fails) |
| P9-F19 | MEDIUM | rag-engineer | Phrases licensed by assertion kind, not stored value: (1) "no sampled betweenness" VERIFIED for S.P. Khatri (1996-2009), whose bridges record stores a sampled betweenness; (2) "(the ranking is incomplete)" VERIFIED on a ranking whose fact says complete = true. 2/2 stated. | `P9Repair02ClaimTextSpec` R02-2 DEFECT (fails) |
| P9-F20 | LOW, obs. | rag-engineer | QuestionCoverage over-abstains: benchmark 0/35 answerable items abstained from coverage (only BQ-40 "Liu" had unread words, correctly). Ordinary questions with a capitalised common word that is also a sample surname: 5/8 abstained from coverage (Six, Example, Man, Brown, Newton, AMBIGUOUS), 0/8 answered; both controls answered. Safe direction. | `P9Repair02OracleSpec` R02-5 OBSERVATION (passes) |
| P9-F21 | LOW, obs. | rag-engineer | The P9-F03 fix reads a place after "in" as a topic ("in Korea", "in Hong Kong", "in New York", "Research Park", "in Wolf territory"); ranking finds nobody and abstains "insufficient evidence"; covers the other 3/8 surname questions and 2/2 place-only questions. Safe direction; the gap note states the applied filter. | R02-5 |

Caught by the rule (R02-3 controls, pass): a second name without an IDENTITY assertion (UNSUPPORTED), an added "not" (UNSUPPORTED), the no-path phrase against a found path (CONFLICTING).

## Oracle re-checks (all pass)
- Ties BQ-23 / P9-F14 (R02-6): 11 answered rankings, 0 problems; ties stated with stored value, tied researchers in ID order; cut-through-tie note exactly when the stored tie runs past the cut; summary tie note exactly when a tie is listed. BQ-23: all 58 valued researchers tied at 0; lowest 10 IDs listed with cut note and a gap note that 5 have no value. P9-F14 closed.
- Affiliation years BQ-32 / P9-F05 (R02-7): 39 institution names × windows, 117 pairs via typed constraints; pool size, top-10 entries and values, filter string match the overlap rule, 0 problems; the rule changes the pool in 13 pairs; 6 pairs touch a window edge (inclusive); no affiliation without years in the sample. P9-F05 closed.
- Ranking split P9-F12 (R02-8): top-16 and top-20 for 2010-2029 match stored order; every ranking claim VERIFIED; largest 46 assertions (limit 48). P9-F12 closed. Note: a tie crossing the 15-entry boundary is stated as two true tie ranges.
- Removed `retrieve` (R02-9): reflection shows no `retrieve`, `retrieveInRun` present; 0 callers in 59 Scala files under `tests/adversarial/src`; whole-word grep of `tests/` empty.

## FILES CREATED
`benchmark-known-failures-v2.jsonl`; `runtime/P9Repair02ClaimTextSpec.scala` (3 tests); `runtime/P9Repair02OracleSpec.scala` (6 tests); gitignored outputs in `tests/adversarial/target/p9-repair-02/` (sbt-check.log sha256 `a9b6747c8fd889dce2d2f5bc5da0067a6e6d1085c426c3687c269ff520fb410a`, benchmark-results-v1.jsonl sha256 `4a58cccaa8c5e9b96d01c5c8e31340d2ec295916b05acad3ec38f7f7c543ed35`, SHA256SUMS, adversarial-runtime.log, explore logs).

## FILES MODIFIED
`runtime/P9Kit.scala` (`RunTag = "p9-repair-02"`, provenance lines include new rule versions); `P9Bench.scala` (uses v2, reads v1); `P9BenchmarkLabelsSpec.scala` (v2 pin, v1 frozen pin, v1-to-v2 test); `P9BenchmarkRunnerSpec.scala` (comment, output path, rule list). Results file name and format unchanged; header names known-failures v2 and the two added rule versions. `tests/adversarial/target/p9-wo-02/` untouched.

## COMMANDS RUN
`python3 -I` (inspect fixtures, write v2, edit own sources) exit 0; `shasum` exit 0; several `adversarial/testOnly …P9Repair02*` runs exit 1 (own errors fixed; DEFECTs; one control reclassified); `adversarial/Test/scalafmt adversarial/Test/scalafmtCheck "adversarial/testOnly runtime.*"` exit 1, 106 tests, only the 2 DEFECTs failed; `sbt -batch check` SBT_CHECK_EXIT=1; read-only grep, sed, cat, ls, git status.

## TEST RESULTS
`sbt -batch check` (started 2026-11-14T21:59:09Z, 874 s):
```
[info] Passed: Total 867, Failed 0, Errors 0, Passed 867
[info] Passed: Total 25, Failed 0, Errors 0, Passed 25
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[error] Failed: Total 1125, Failed 2, Errors 0, Passed 1123
[error] Failed tests:
[error] 	org.scholarchain.adversarial.runtime.P9Repair02ClaimTextSpec
[error] (adversarial / Test / test) sbt.TestsFailedException: Tests unsuccessful
[error] Total time: 874 s (0:14:34.0), completed Nov 14, 2026, 4:13:48 PM
finished 2026-11-14T22:13:48Z
SBT_CHECK_EXIT=1
```
adversarial 1115 -> 1125; all 46 benchmark item tests pass (including 2 KNOWN-FAILURE); 0 `[warn]`.

## VALIDATION RESULTS
scalafmtCheck passes; ASCII-only sources; suite, v1 and v2 hashes match pins; results header names suite v1, known-failures v2 and rules local-planner-rules/2, local-synthesis-rules/2, rag-identity-resolution/1, rag-claim-verifier/2, rag-claim-text/1, rag-question-coverage/1, rag-graph-templates/2; provenance per test (Phase 7 sample run `run-9e35908d2405e70f02d7e11b7fb56137`, snapshot-2026-11-05, fixtures `modules/rag/src/test/resources/fixtures/p7-wo-02b`, `rag-workflow/2`, local model `local.scholarchain-deterministic-lm-v1`, output `tests/adversarial/target/p9-repair-02`).

## ASSUMPTIONS
1. v1 kept as frozen record. 2. P9-F18 rated HIGH on the P9-F01 threat model. 3. "Ordinary questions" are hand-written global rankings containing sample surnames that are common words. 4. Affiliation sweep uses the documented "institution contains term" match plus the human's inclusive overlap rule. 5. Results format unchanged, name kept v1.

## RISKS
No hook or permission block on tool calls. Stop hook fired 5 times, verbatim: "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. … Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." Marker not touched. R02-1/R02-2 cases build from each bundle and check against the oracle, so a fixture change fails loudly.

MANUAL ACTION REQUIRED: orchestrator copies outputs to `docs/agent-runs/phase-09/verification/` (done: `p9-repair-02/`); human decides whether P9-F20 and P9-F21 (safe-direction over-abstention) are accepted.

BLOCKED-ON OWNER: rag-engineer: P9-F18 (HIGH; bind claim text to assertions by what it says: which name a value, rank, relation or ID sits next to, and phrases like "may refer to"; R02-1 must pass with R02-3 and G4 still green); P9-F19 (MEDIUM; "no sampled betweenness", "no participation coefficient", "the ranking is incomplete" licensed only when the cited fact really lacks the value or is incomplete; R02-2 must pass); optional P9-F20, F21. BQ-13, BQ-33 stay known failures.

BLOCKED-ON EVIDENCE: no green `sbt check`; human spot check of 12 remaining labels pending.

NEXT GATE: rag-engineer repair for P9-F18 and P9-F19, test-engineer full `sbt check`, code-reviewer review, human Phase 9 gate.
