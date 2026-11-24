# P17-WO-08 code-reviewer, review A round 3 (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE (re-review A, round 3)
OWNER: code-reviewer
WORK ORDER: P17-WO-08 review A, round 3. Re-read the lines changed for R2-1 to R2-6 and check review B's condition C1. State whether A's C1 to C3 and B's C1 are met, and whether anything must be fixed before the documentation commit.

## VERDICT: APPROVE WITH CONDITIONS
- **My C1, C2 and C3 are met. Review B's C1 is met.**
- **I found nothing in the text that must be fixed before the documentation commit.**
- I did not verify one set of figures, README:269 (see section 3). Please paste the counters before the commit. It is a check, not a known defect.
- C4, C5 and C6 stay open, so this is not yet the plain APPROVE the gate needs.

## 1. Conditions

| Condition | State | Evidence read |
|---|---|---|
| A-C1 (R2-1, linkage) | MET | README:20, 267-269, 443; final-report:23, 65, 80-100, 428; demo-script:10; data-lineage:305 |
| A-C2 (R2-2 and R2-3) | MET | final-report:294 separates scripts with and without records, matching scripts/README lines 68-246; final-report:124 limits the claim and names exceptions |
| A-C3 (R2-4, ranking caveat) | MET | README:205; demo-script:174, "Do not present either as a finding" |
| B-C1 (B4 wording) | MET | runbook:164; architecture:182, 204, 238; service-limits:58, 219; threat-model:190; data-lineage:316. All say the fix cannot be attributed to class or parallelism |
| R2-5 (catalog placeholders) | CLOSED | No placeholder left in the 18 rows. `ls` confirmed all seven work orders newly named there, and the hadoop one |
| R2-6 | CLOSED | evaluation section 9 item 14; README:65 |

## 2. DOI check
- `doi_overlap.py` is read-only and simple, and its method fits the claim: "by DOI", in the XML only.
- Output: A prefix 0 and B prefix 0 shared DOIs; committed sample 32 and 40; OpenAlex and Crossref share 32.
- The A hash `8fbededa…` is the staged A record. The B hash `2411bd77…` equals phase-15/run-status.md:224-225, and its leading bytes agree with combined B `inputChecksums`.
- This confirms R2-1 from raw input, so it no longer rests on arithmetic alone.
- final-report:98 is more careful than my round 2 wording. It does not claim which sources A's 983 identity pairs join. I agree with that correction.
- Phase 14 is correctly kept apart as a laptop-made sample loaded into AWS stores (deployment report sections 5 and 6).

## 3. Not verified by me
README:269 gives, for run `run-9e35908d…`: 40 work IDs in several sources, 8 of 30 authors joined, 6 of 8 mentions mapped, 50 affiliation edges, 120 topic links. My one lookup in the Phase 7 manifest was blocked. I dropped it and did not read the file another way. The figures rest on the WO-06d report. Only the 40 is supported by what I read: the WO-09a counts 158 and 86, and the DOI check. **Orchestrator: paste those five counters from `docs/agent-runs/phase-07/verification/p7-wo-02b/sample-run-manifests/_run-manifest.json`. If any differs, README:269 must be corrected first.**

## 4. Optional, not a condition
**R3-1. LOW.** final-report:124 reads as a complete list of AWS activity without a record. It omits the human's hand uploads of jars, samples, config and Spark runtime to the artifact bucket (scripts/README staging table, rows 3a and 7; run-status:224). "stage input" there covers only `stage-dblp-prefix.sh`. Adding "and hand uploads of the other pipeline inputs" would close it. Owner: documentation-engineer.

## 5. Still open
- **C4:** final WO-09 runs the printed README API block, `sbt clean check` and `scripts/check.sh` from a fresh clone of the documentation commit. Then README:89 and :203 drop the "not run again" labels.
- **C5:** WO-10 manifest, then D14, D17, D18 and README:435.
- **C6 (human):** Phase 14 key revoked at the provider; G1 (a) and the dataset shortfall, as corrected, recorded at the gate; tag, video, privacy, instructor access and repository URL.
- Accepted limitations are unchanged from round 2.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: `git diff HEAD` (README with evaluation; output truncated, so README was read directly; evaluation alone read in full); `git show HEAD:<path>` piped to grep or jq (deployment report, combined B, Phase 15 run-status); `ls` (four calls). Read on the changed parts of README, final-report, demo-script, data-lineage, runbook, threat-model; architecture and service-limits in full; doi-overlap.txt, doi_overlap.py; the WO-03d, -05d and -06d reports; review B round 2. One command blocked.
TEST RESULTS: not run (outside my allowlist).
VALIDATION RESULTS: link, anchor and leak checks are the agents' and orchestrator's, not rerun. I did not run doi_overlap.py; two agents report the same output on rerun.
ASSUMPTIONS:
1. The untracked A and B prefix files are the staged ones, which their sha256 values support.
2. Lines outside the listed changes are as I read them in rounds 1 and 2.
RISKS:
- Guard block, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: compound, substituting, redirecting, or escaping command for code-reviewer / Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things. / Instead: Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq." It was my own escaped quotes in a grep pattern. Dropped, not rephrased; section 3 is the result.
- The documents are uncommitted. Any edit after this reading needs its own check.
MANUAL ACTION REQUIRED: C6, by the human.
BLOCKED-ON OWNER: none for the commit. test-engineer (C4); deploy-engineer, then documentation-engineer (C5); documentation-engineer (R3-1, optional).
BLOCKED-ON EVIDENCE: the five Phase 7 counters for README:269; final WO-09 output; WO-10 manifest.
NEXT GATE: paste the counters, documentation commit, WO-09 and WO-10, a short re-read for a plain APPROVE, then the human Phase 17 gate.
