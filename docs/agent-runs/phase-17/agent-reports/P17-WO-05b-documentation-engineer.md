# P17-WO-05b documentation-engineer (repair round 1) (final report, saved by the orchestrator; local paths made relative)

STATUS: PARTIAL. Every finding routed to me is applied in text. Finding 15 waits on the P17-WO-09a replay, because the new filmed command is not yet shown at release code.

OWNER: documentation-engineer

WORK ORDER: P17-WO-05b, repair round 1 of review A, for reports/final/final-report.md and docs/demo-script.md only. Review A was missing when I started; I read it once it was saved and edited only after that.

FILES CREATED: none

FILES MODIFIED:
- reports/final/final-report.md
- docs/demo-script.md

PER-FINDING TABLE (each checked against its evidence first; line numbers are the review's):

| # | Result | What changed, and any nuance |
|---|---|---|
| 1 (:122) | fixed | The human-authored row now says Codex wrote the Phase 3 gate record under delegation, without asserting the human's signature. Most other records are stated as copied from orchestrator drafts. |
| 2 | fixed | Section 3 says only OpenAlex and Crossref are real, that the three-real-datasets requirement is not met, and that no instructor approval is recorded. Added a linkage table, a summary row and a limitation. The "53 non-DBLP works" row is marked derived. |
| 3 | fixed | Section 8 says neither part of G1 (a) was implemented. It adds the 30-negative inference, the D-B (a) caveat, Part A condition 5 (92 of 114), the report's own limits, the refused 04:27 launch and a leak-free definition. Also in sections 22, 23 and 23.1. Nuance: the schema string in the file is `held-out-report-v3`, and I used that. I searched the whole frozen run directory for the caveat sentence and found none. |
| 4 | fixed | Input, invalid, capped and decided counts, with shares of decided and of input, plus the 100-call budget and skipped counts. Limitation added. Nuance: B work decided 99.99 % of its input, so the limitation names only B identity and A work. |
| 7 | fixed | Sections 10, 17, 21 and 24, and demo items 12 and 21. One load recorded OUT_OF_MEMORY; class and parallelism changed together; hypothesis, not proven cause. |
| 8 | fixed | Lesson 3 reworded; "prevented false numbers" removed. |
| 9 | fixed | Reference frame stated in the summary and in section 18. Nuance: 11 of 20 sampled evidence items were traced to the pinned DBLP extract (evaluation.md 3.1), so "no outside check" is limited to the validity rows. |
| 10 | fixed | Section 1 now says counts, paths and scores come from batch code, while the identities under them partly depend on model verdicts. |
| 11 | fixed | Removed the local ranking and bridge claims, the whole local column and the demo supplement. Replaced by the Phase 9 gate's 44 of 46 benchmark result. "Not archived" appears nowhere. |
| 12 | fixed | Stated in the "on AWS" definition, sections 9 and 22, and the demo's ARCHIVED mark. B's input checksums also list the three synthetic files. |
| 15 | fixed in text, waits | Item 17 now films the local Hadoop pipeline in a clean clone (Command G1). Fallback: `smoke-local.sh --build` (baseline: smoke-local PASSED, 6 s). The script says what G1 does not show. |
| 16 | fixed | Points to evaluation.md section 7.1 (M5). |
| 18 | fixed | Both throughput definitions stated, confirmed in `load-tests/query_load.py` and `suite.json`. |
| 19 | fixed | "Performance" restored. The report also says query performance was measured on A's data only. |
| 20 (demo side) | fixed | Says D1 to D5 and the neighbour call were sent by hand under WO-05, citing the archived report. The README side is WO-06b's. |

Disagreed: none. Also fixed, not in the review: the demo's smoke-pass citation was run-status line 194 and is now 195.

COMMANDS RUN: read-only `cat`, `sed -n`, `grep`, `jq`, `find`, `ls` and `git status` on the evidence; one inline Python link check (exit 0). No service started, no sbt, no port 8080, no AWS.

TEST RESULTS: not run (common rule 4; text-only change).

VALIDATION RESULTS: final-report.md 79 links, demo-script.md 24 links; 0 missing, 0 bad anchors, 0 undefined or unused references, code fences balanced. Two small demo edits followed (the line number, and a note on the dry run's `--report-dir`); neither adds a link. The leak grep found no home path, 12-digit number or e-mail address. Segment times are unchanged at 9:50, planned and not measured.

ASSUMPTIONS:
1. Derived shares are my arithmetic from `er.decisionsPerTask`: (accepted + rejected) / input, and decided / input.
2. WO-09a's evidence was not under `docs/agent-runs/phase-17/verification/` when I last looked.

RISKS:
1. Command G1, the clone and `sbt hadoop/Test/compile` were not replayed by me. G1's expected line is from 2026-11-06, before later Hadoop changes; the script says to film it only if WO-09a passed.
2. G1 runs the Hadoop stage only. It is a bounded run, not the full chain, and the script says so.
3. The report cites evaluation.md section numbers (2.1, 3.1, 5, 6, 7.1, 8, 11) while WO-06b edits that file. If sections are renumbered, recheck them.
4. No guard block this round. I issued parallel tool calls.

MANUAL ACTION REQUIRED: the human (a) records the unmet Part A G1 (a) condition and the dataset shortfall at the Phase 17 gate; (b) confirms the Phase 14 pasted key was revoked; (c) decides on a redeploy.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: the P17-WO-09a replay of the local Hadoop command. When it lands, the item 17 label and expected line need its result, and if it passes the fallback can go.

NEXT GATE: code-reviewer re-read of the changed lines, then WO-09 and WO-10, then the human Phase 17 gate.
