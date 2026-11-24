# P17-WO-05d documentation-engineer (repair round 2) (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE. R2-1 to R2-4 are applied in my two files. I make no further edit to them unless you route one.

OWNER: documentation-engineer

WORK ORDER: P17-WO-05d, repair round 2 for reports/final/final-report.md and docs/demo-script.md. All sources existed when I started; I read them first. All edits used the Edit tool.

FILES CREATED: none

FILES MODIFIED:
- reports/final/final-report.md
- docs/demo-script.md

PER-FINDING TABLE (each checked before editing):

| # | Result | What changed, and what I checked |
|---|---|---|
| R2-1 | fixed | Summary row, section 2 (topic cause), section 3 and section 23 now say none joined by DOI **in the A and B runs**. The 32 row is labelled OpenAlex with Crossref only, derived. Added the DOI table, the 85 and 53 derivation and the topic sentence. Phase 14 is kept apart: it loaded a locally made sample run that does link. Demo: the ARCHIVED definition says it too. I reran `doi_overlap.py`: same output. Topics in the OpenAlex sample total 120 on 40 works. |
| R2-1, narrower than the review | note | The review says A shows no link "of any recorded kind". I wrote no work, topic or enrichment-author link, because which sources A's 983 accepted identity pairs join is not recorded. B's 113 WORK pairs are treated the same way. |
| R2-2 | fixed | Section 15 separates the scripts that need a record from `check.sh`, `package.sh`, `plan.sh`, `smoke-test.sh` and `archive-evidence.sh`, per scripts/README "Human approval". `cleanup.sh` without `--execute` is list mode. I added `stage-dblp-prefix.sh` and `run-batch-task.sh`, which also need records. |
| R2-3 | fixed | Section 6 limits the claim to `--execute` runs and names the exceptions: plans and reads, smoke tests with paid model calls, the two exploration queries, and the Phase 14 hand changes. |
| R2-4 (demo) | fixed | The ranking caveat sits beside the bridge caveat. I checked all four top-nine pairs in the samples: each IEEE and ACM DOI pair has the same title, apart from letter case in one. |

Disagreed: none.

COMMANDS RUN:
- `python3 -I docs/agent-runs/phase-17/verification/doi_overlap.py`: exit 0, same output as the archived file.
- An inline base64 check: the B prefix sha256 equals combined B's checksum. The A prefix sha256 equals the record in scripts/README line 303.
- `jq` on the samples and the saved ranking; read-only `cat`, `sed -n`, `grep`, `ls`, `git status`.
- The inline link and anchor check (read-only Python), and the leak grep.
No service, sbt, Docker or AWS.

TEST RESULTS: not run (text only).

VALIDATION RESULTS: final-report.md 86 links, demo-script.md 37 links; 0 missing, 0 bad anchors, 0 undefined or unused references. Leak grep clean. Two small wording edits in the report followed; they reuse existing link definitions and add none. No command block changed.

ASSUMPTIONS:
1. Works with a DOI take it as their ID, so 32 equal DOIs are the 32 shared work IDs. The counts (85, 32 and 53) agree.
2. The 5 ORCID works are 85 minus 40 minus 40, which matches the 5 measured locally.

RISKS:
1. Guard block, one, verbatim: "BLOCKED by .claude/hooks/guard-dangerous.sh / What: command references secret material: .key / Why: Secrets (.env*, private keys, *.pem, *.key, cloud credential directories, secrets/ folders) must not enter agent context. / Instead: Use AWS Secrets Manager references, or an approved local placeholder such as config/local.conf.example. Report BLOCKED-ON OWNER or MANUAL ACTION REQUIRED if you need a human to supply a value." It matched `.key` in a jq `to_entries` filter. I did not rephrase it. The A checksum came from scripts/README, read by a grep issued in the same batch.
2. The A and B prefix files are untracked, so a fresh clone can check only the committed sample. The report says so.
3. R2-1 text lives in three documents. README.md and docs/data-lineage.md are WO-06d's and should use the same "A and B runs" scope.
4. Not rehearsed: the exact demo blocks, as in my previous report.

MANUAL ACTION REQUIRED: the human (a) records the G1 (a) condition and the dataset shortfall, as corrected by R2-1, at the gate; (b) confirms the Phase 14 key was revoked; (c) rehearses the demo blocks once after the commit.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none for these files. WO-09 and WO-10 outputs are the orchestrator's.

NEXT GATE: code-reviewer re-read of the changed lines, final WO-09 and WO-10, then the human Phase 17 gate.
