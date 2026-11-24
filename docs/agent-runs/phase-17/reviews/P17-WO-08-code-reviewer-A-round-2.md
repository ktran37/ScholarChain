# P17-WO-08 code-reviewer, review A round 2 (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE (re-review A, round 2)
OWNER: code-reviewer
WORK ORDER: P17-WO-08 review A, round 2. Re-read the repaired README.md submission part, reports/final/final-report.md, docs/demo-script.md and docs/evaluation.md against evidence, and state each of findings 1 to 22 as closed, open or accepted limitation.

## VERDICT: APPROVE WITH CONDITIONS
- No BLOCKER. The repairs are faithful, and the two new tables match the evidence number for number.
- Checking the linkage table further showed one claim is still too generous (R2-1).
- I also found two false sentences that I missed in round 1 (R2-2, R2-3).
- All conditions are text edits of a few lines, plus the pending evidence. With C1 to C4 done, I expect a plain APPROVE from a re-read of those lines.

Paths are relative to <repository>.

## 1. Status of findings 1 to 22

| # | Status | Note |
|---|---|---|
| 1 authorship | CLOSED | README:20 and :278, final-report:139 |
| 2 datasets | OPEN in part | Shortfall and D05 "partial" are right; "few linked" is not (R2-1) |
| 3 G1 (a), 92 of 114 | CLOSED in documents | README:271; final-report:178 and 190-195; evaluation section 9 item 14 and section 11 item 13. The human still records it at the gate |
| 4 ER coverage | CLOSED | Table recomputed, all 4 rows match |
| 5 no ranking on AWS | CLOSED | README:248 and :272; the default question matches scripts/smoke-test.sh:125-128 |
| 6 replays | CLOSED for the commands that were run; the printed API block waits for the final WO-09 | 17/78 then 78/78, the same 17 tests, 404/404; Hadoop twice; package.sh; API 200s and 401 |
| 7 B4 wording | CLOSED | README:249 and :274; final-report:253, 312, 322, 398, 448 |
| 8 verifier lesson | CLOSED | final-report:450 |
| 9 reference frame | CLOSED | final-report:21 and 337-345 match suite.json definitions |
| 10 "deterministic" | CLOSED | final-report:45 |
| 11 uncited local answers | CLOSED, with a new caveat needed (R2-4) | Responses archived |
| 12 synthetic works | CLOSED | README:243; final-report:9, 227, 413 |
| 13 placeholders, D14/D17/D18 | WAITS for WO-10 and the human | |
| 14 pasted key | WAITS for the human | Confirm at the provider |
| 15 demo item 17 | CLOSED | The local clean-checkout run is filmed; its limits are stated. No live stack: accepted limitation |
| 16 repair counts | CLOSED | final-report:128 |
| 17 EMR release times | CLOSED | evaluation 6.1 and 6.2; times match capacity.csv for B1 attempt 8 |
| 18 throughput definitions | CLOSED | Matches load-tests/query_load.py and performance.py |
| 19 "performance" | CLOSED | final-report:300 and :438; now an honest limit |
| 20 explain and neighbours | CLOSED | README:202 |
| 21 replay work order text | CLOSED | README:370 |
| 22 teardown 241, manifest DRAFT | CLOSED in text | The manifest edit itself is an accepted limitation |

## 2. The two new tables
- **Coverage (final-report:199-204):** every input, invalid, overflow and decided value equals `er.decisionsPerTask` in combined A and B. The shares 48.7 / 21.5 / 13.9 / 99.99 % and 2.2 / 2.4 / 9.7 / 15.2 % recompute. 91 decided, 9 failed closed, and 24,693 and 23,440 skipped all match.
- **Linkage (final-report:82-90):** every counter equals the A3 and B3 manifests and `er.decisionsPerTask.WORK`; 53 is right by subtraction. The numbers are right; the meaning of "32" is not stated (R2-1).

## 3. New findings

**R2-1. HIGH. At the work-identifier level no enrichment record joined a DBLP work on AWS. "Few" is an overclaim.**
- The text: README:20 ("joins them by exact identifiers where one matches (few do...)"), README:267 ("Linkage is thin"), final-report:23 ("few records linked") and :80 ("overlap little with the DBLP prefixes").
- Evidence:
  - Both samples were requested for the same first 40 DOIs of the DBLP *sample* (`selection_rule` in openalex-works-sample.provenance.json and crossref-works-sample.provenance.json). I listed both: all are `10.1145/…` or `10.1109/dac…` papers. The AWS DBLP prefixes hold only `reference/` and `data/` records.
  - The OpenAlex provenance says 32 DOIs matched by primary DOI and 8 by alias. So the "32 work IDs in several source records" are OpenAlex-Crossref pairs.
  - Arithmetic: 40 + 40 + 5 = 85 enrichment rows; 85 - 32 = 53 distinct; 10,500 + 53 = 10,553 and 47,704 + 53 = 47,757. That leaves 0 overlap with DBLP, in A and in B.
  - The 120 topic links are 40 OpenAlex works times 3, so on AWS topics attach only to those non-DBLP works.
- With 0 of 30 authors joined and 0 ER WORK acceptances in A, A shows no link of any recorded kind between DBLP and the enrichment sources. In B, 113 WORK pairs were accepted; which sources they join is not recorded.
- This makes the course's "three linked datasets" shortfall larger than now stated.
- What can be claimed: linking to DBLP is visible locally on the committed sample. The WO-09a comparison has 158 works and 86 selected, so 40 shared work IDs, derived.
- My own round 1 text gave these counters without seeing this.
- Fix: say "none by work identifier on AWS" in the four places; label the 32 row "all OpenAlex with Crossref; none with DBLP (derived)"; add the topic sentence. Relabel docs/data-lineage.md:305 "(32 cross-source)" the same way.
- Owner: documentation-engineer.

**R2-2. MEDIUM. False sentence, final-report:286.** It says `package.sh`, `plan.sh`, `smoke-test.sh` and `archive-evidence.sh`, with the others, "are dry by default and refuse without a matching record". scripts/README.md lines 79, 90, 128 and 246 say "Human approval: none" for these four, and WO-09a ran `package.sh` with no record. Keep the sentence for deploy, rollback, the pipeline and experiment runners, and cleanup. `cleanup.sh` without `--execute` is list mode. Owner: documentation-engineer.

**R2-3. MEDIUM. Overclaim, final-report:116.** "nothing that touched AWS ran without a signed record committed before the run" is false:
- Plans and smoke tests need no record.
- The human ran extra smoke queries with paid model calls, "exploration, not a recorded experiment" (phase-15/run-status.md:196).
- Read-only reads and the Phase 14 hand changes (final-report:282) also ran outside this pattern.
- Fix: limit the claim to applies, staging, pipeline, batch, experiment and cleanup `--execute` runs, and name the exceptions. Owner: documentation-engineer.

**R2-4. MEDIUM. The local ranking needs the same caveat as the bridge answer** (README:204, demo-script:174).
- In 08-ranking.json the top nine researchers each have "2 publications" that are the ACM and IEEE DOI of one paper. For example, `10.1109/dac.1999.781365` and `10.1145/309847.309985` are row 24 of the two samples; the other pairs are among the 8 alias matches.
- The top two have 7 distinct coauthors with at most 4 per paper. The ranking therefore rests on duplicate works that were not merged. VERIFIED means "equal to stored values", not a correct ranking.
- Fix: one sentence in each place, linking final-report:233 (conflicts stay two works). Owner: documentation-engineer.

**R2-5. LOW. Agent catalog.** README:411, 412, 415, 416, 419, 421 and 427 use placeholders (`<record>`, `<core work order>`, `<ER work order>`, `<metric>`, `<read operation>`, `<work order>`, `<library>`). The course asks for "an exact example orchestrator instruction". Name a committed work order or a concrete task in each. I missed this in round 1. Owner: documentation-engineer.

**R2-6. LOW.**
- evaluation.md section 9 item 14: "so it was not raised before the run" should be "no record of it being raised was found".
- README:56-66 omits `openssl` and, for the API block, `jq`.
- Owner: documentation-engineer.

## 4. CONDITIONS (must be met before submission)
- **C1.** Fix R2-1 in README, final-report and the data-lineage label.
- **C2.** Fix R2-2 and R2-3.
- **C3.** Fix R2-4.
- **C4.** Final WO-09 executes the printed README API block, fresh-clone `sbt clean check` and `scripts/check.sh`, with evidence archived. Then README:88 and :202 drop "not run again as a whole". If a line fails, it is fixed or relabelled.
- **C5.** WO-10 manifest exists, then D14, D17, D18 and README:433 are updated (finding 13).
- **C6 (human).** Confirm the Phase 14 key is revoked (finding 14). Record the unmet G1 (a) condition and the dataset shortfall, as corrected by R2-1, at the gate. Add tag, video link, privacy and instructor access, and confirm the repository URL.
- Recommended, not blocking: R2-5 and R2-6.

## 5. ACCEPTED LIMITATIONS (stated, not conditions)
- No live stack or live demonstration items; no ranking or bridge answer on AWS.
- Two real enrichment datasets; no instructor approval of that shortfall.
- Two long-running services instead of three.
- Per-source held-out cells not produced, no rerun.
- B FAILED at B4, with the cause a supported hypothesis; API never scaled out; performance not compared at B's scale.
- No final bill; removed claim text not kept.
- Not replayed: the replay exercise's model and review steps, the GitHub clone, the `run-experiment.sh` dry run and the AWS commands.
- Manifest status DRAFT; the one CLAUDE.md graph line; carried Phase 15 and 16 follow-ups.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read on README (1-470), final-report, demo-script, run-status, the WO-09a report and evidence (Hadoop comparison and log, test logs, package log, API responses 02, 05, 08, 09, 10 and status), data-lineage, review A and review B. Bash: `git status --short`, `git diff HEAD` on the changed documents, `git show HEAD:<path>` piped to jq, grep, head, tail or wc, and `ls`. One call blocked and dropped.
TEST RESULTS: not run (outside my allowlist). Read: WO-09a fail-before 17 of 78, pass-after 78 of 78, both from the archived logs; 404 of 404 from its report.
VALIDATION RESULTS: both new tables recomputed, no mismatch. Link check and leak grep are the orchestrator's; the run-status entry names the rerun but gives no count for it.
ASSUMPTIONS:
1. Work IDs are built from DOIs where present, so the 32 equal DOIs are the 32 shared IDs. The OpenAlex provenance count (32 primary matches) and the exact 53 in both A and B support this.
2. The topic count assumes the loader exported the 120 links read from the OpenAlex sample (the sample gives 120 with at most 4 topics per work).
3. I did not re-read the incident records (unchanged) or every unchanged row of the report.
RISKS:
- One guard block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: piped command not allowed for code-reviewer: keys" / Why: Pipes are limited to read-only filters. / Instead: Pipe only to head, tail, grep, wc, cut, or jq." Dropped, not rephrased.
- My round 1 report missed R2-2, R2-3 and R2-5, and undersold R2-1.
- The documents are uncommitted, so line numbers refer to the tree as read.
MANUAL ACTION REQUIRED: C6, by the human.
BLOCKED-ON OWNER: documentation-engineer (C1 to C3, and R2-5, R2-6); test-engineer (C4); deploy-engineer, then documentation-engineer (C5).
BLOCKED-ON EVIDENCE: final WO-09 output; WO-10 release manifest.
NEXT GATE: documentation-engineer text round, final WO-09 and WO-10, a short re-read by code-reviewer of the changed lines for a plain APPROVE, then the human Phase 17 gate.
