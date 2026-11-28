# P17-WO-12 code-reviewer: final re-read (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P17-WO-12. Final re-read of the uncommitted tree on top of `b84f7ba`: conditions A C4 / B C3, A C5 / B C2, the P17-WO-11 edits, ownership, leaks, A C6, and the README Phase 17 final gate.

VERDICT: APPROVE

No BLOCKER and no HIGH. No condition on an agent. Findings F2 to F4 are LOW and optional. F1 is a human item. Paths are relative to <repository> unless absolute.

# 1. Conditions

| Condition | State | Evidence I read |
|---|---|---|
| A C4, B C3 | MET | Section 2 |
| A C5, B C2 | MET | Section 3. README:452 (D14) updated and linked. README:435 reworded and claims no approval. D17 and D18 (README:455-456) left unchanged on purpose; true as written (see F4) |
| A C6 | OPEN, human only | Section 6 |

# 2. Final test run (C4, C3)
- **Clone.** `01-git-before.txt` and `07-git-after.txt`: HEAD `b84f7bac…`, 0 status lines before and after.
- **Attempt 1.** I read the totals in the log itself (`03-…attempt-1.log:3302-3317`). Nine lines, sum 4,850, passed 4,847, failed 1, skipped 2, exit 1, 3,685 s. Failure at line 1834: `RepairR2Spec` F3, 75.774 s, "timed out after 30 seconds". `VersionLedgerSpec` has no line.
- **Attempt 2.** Read at `04-…:3298-3326`. Ten lines, sum 4,977, passed 4,975, failed 0, skipped 2, exit 0, 1,751 s.
- **`check.sh`.** 13 of 13 PASSED, exit 0, 2,408 s (`05-check.log`, `steps/summary.txt`). Its step 5 log (`05-sbt-check.log:3198-3214`) has the same ten totals, sum 4,977.
- **Totals.** `08-test-totals.txt` equals all three logs.
- **Attempt 1 beside attempt 2.** They are stated together at README:105, 251 and 442; demo-script:96; final-report:294 and 474; releases/README:16; manifest `tests.final`; run-status:29.
- **Cause.** Worded as likely and not proven at README:105, demo-script:96, final-report:294 and the manifest. The sleep windows in `02b` match: 14:49:36 to 15:22:37, then none until 16:42:00. Attempt 2 and the `sbt-check` step fall in that gap.
- **README API blocks.** `blocks/readme-api-block-1.sh` and `-2.sh` match README:174-179 and 185-198 (compared by reading). Six calls 200; neighbours and query without a token 401; `QUERY_ID` and `EVIDENCE_ID` filled.
- **Checksums.** 13 step logs archived. `EVIDENCE-SHA256SUMS` has 138 entries. Original sums are in `06-original-sha256.txt`; they differ from the archived copies only for masked files (steps 05, 06, 13 and the two sbt logs). I have no hash tool; "verified after the copy" is the orchestrator's check.
- **Smoke line.** `git show HEAD:scripts/check.sh` line 194 runs `smoke-local.sh --build`, so order item 6 is covered.
- **Rests on the report only:** the `rm -r` exit 0 (`cleanup-check.txt` shows the directory gone).

# 3. Release manifest (C5, C2): more than 60 values sampled, no mismatch
- **Digests.** The 14 rows equal the TSV by reading. Every abbreviated value in the Phase 15 run log that I found agrees: lines 119 (`374e269`), 141 (`e11f9a9`), 159 (`9c58624`), 223 (`7adf538`), 234 (`a64c4ac`), 246 (`3bdbe31`), 435 (`0e4f441`), 482 (`c7886db`). The Phase 14 `54260c8` digests and plan sha256 equal `releases/course-54260c8.json`. Line 173 (`a5be899`) names no digest, as the manifest says.
- **Plans.** sha256 for `c7886db` (signed record and its counts), `a5be899` (plan record), `3bdbe31` (run log:244) and `dbd4633` (signed record) match.
- **Six records in `notInTheList`.** `02871ee`, `a65e9df`, `0f7a9e8`, `3b59a0c`, `8758b71` (phase-14) and `a41ad5c` (phase-15) exist as signed deploy records and have no TSV row. No other unlisted deploy record in phases 14 to 16: 12 in Phase 15 = 11 rows + `a41ad5c`.
- **Dataset pins.** DBLP MD5, range, DTD and sample; the A and B prefix objects, bytes and sha256; OpenAlex works and authors; Crossref sample and expansion; three ORCID files. All match `dataset-manifest.yaml` at the cited lines. The A and B `inputChecksums` carry the same inputs; I decoded only leading bytes of some.
- **Runs.** A and B run IDs, clusters, head SHAs and stage status equal combined A and B (B loader FAILED). Manifest sha256 and commit match the run records of A1-r5, A3-r5, B4-r3, C-r2, C-r3, D-r1, E-r2, F, held-out, p16-evaluation and p16-replay.
- **D-r1 and E-r2.** Their run records name approved commit `d13177e`. The manifest puts them under the revision deployed then (`a5be899`) and says this is by order. The deploy times support it.
- **Prompts and models.** Planner v2, synthesis v8, semantic v2 and models-v4 file pins (`PromptFilesSpec` 372-389); text hashes and rule versions, including coverage/9, in the live query audit; `claude-haiku-5-5`, API version, effort low; `voyage-4-lite`, 256, cosine; ER policies and UNCALIBRATED.
- **Checksums.** FROZEN lines 8, 18, 41, 115, 241 and 320; FROZEN sha256 and 320 lines (evaluation:21); derived SHA256SUMS lines 1-3; p17-wo-09a lines 14-15; p0 sums; human rating sheet; er-field-compare.
- **Local package.** All jar hashes, sizes and image IDs match; labelled never pushed.
- **Final state.** 242 destroyed, 92 = 75+12+2+1+2, 0 resources: match.
- **Code difference.** `git log c7886db..b84f7ba -- <code paths>` gives exactly the four commits listed.

# 4. P17-WO-11 edits
- README diff is 9 changed lines, all at or above line 452. The course text starts at 462 and is untouched.
- Demo D1 to D6 saved outputs match the expected lines. G1 has the same run ID. The jar sha256 is the same.
- final-report:124: run log 102, 125, 142 and 224 and the scripts/README staging table support it.
- No claim of an approval or gate that does not exist.

# 5. Findings

| # | Severity | Finding |
|---|---|---|
| F1 | MEDIUM, human item, pre-existing | `docs/agent-runs/phase-15/run-status.md:245`: the alert e-mail address is redacted in the tree (`6490764`), but stays in git history, part of it already on `origin/main`, "until the human decides whether to rewrite it". I found no later decision in the Phase 15 or 16 gates, and it is missing from the open items at phase-17/run-status.md:32. It matters before instructor access is granted. Orchestrator: add it to the open list. Human: decide. I did not read the address |
| F2 | LOW, documentation-engineer | README:203 says "both blocks as printed … and the `rm -r` line, with exit 0". Block 1 ended `rc=143` because the service was killed (`api/block-1.stderr:14`); exit 0 is recorded for block 2. "One deviation" also omits the `.curlrc` (`CURL_HOME`) and the ERR trap (`BASH_ENV`) in the report's RISKS; neither changed stdout. Suggested: "block 2 and the `rm -r` line with exit 0" and "Deviations: … ; HTTP codes came from a curl configuration file". demo-script:64 has the same shape (the service block has no exit 0). Not misleading, since the kill is stated next to it |
| F3 | LOW, deploy-engineer | `release-manifest.json:108` says the reason for the six missing records "was not checked". It is recorded: phase-14/run-status.md:29-30 (denied, nothing created), :52 (expired session), :53 and :87 (`8758b71` and `0f7a9e8` applied with abbreviated digests; `8758b71` stopped at smoke before `deployment.json`), phase-15/run-status.md:95 (`a41ad5c` apply failed). One cited sentence would complete it. The label "applies that have a local deployment record" stays true |
| F4 | LOW, optional | README:455 names P17-WO-08 as the final review; this re-read (P17-WO-12) completes it. final-report:124 now joins two items with "and … and" |

If only the F2 to F4 wording is changed as above, this verdict stands; the orchestrator pastes the diff. Any other edit needs its own check.

# 6. Open human items (do not block this verdict)
1. Confirm the Anthropic key pasted in Phase 14 was deleted at the provider.
2. Record knowingly at the gate: unmet G1 (a), and the dataset shortfall as corrected (two real sources, 0 DOI links on AWS).
3. Note the post-gate edit of `docs/evaluation.md`; accept the failed attempt 1 with its unproven cause (RepairR2Spec keeps a 30 s limit).
4. Ratify or decline amendment B (PROPOSED).
5. F1: e-mail in git history.
6. Final commit, tag, `commit.txt`, video and demonstration, repository privacy, instructor access, repository URL.
7. Organization Region policy; when to delete `ScholarChainReadOnly`; stale rows in `docs/rest-api.md`, `infra/terraform/README.md`, `docs/entity-resolution.md`.
8. Remove `$HOME/sc-demo` (clone and throw-away token) and the two local Docker tags. Look at the Mermaid diagrams on GitHub.

# 7. README Phase 17 final gate

| Gate | State |
|---|---|
| `sbt clean check` from a clean checkout | MET at attempt 2, same clone, clean tree; attempt 1 FAILED and is reported |
| Terraform validates; plan matches documented final state | MET (validate PASSED at `b84f7ba`; 0 resources). No archived plan log for `c7886db`; its sha256 is in the signed record and the TSV |
| README commands replayed | MET for local commands. Labelled not run: whole Terraform, deploy, experiment and archive blocks, GitHub clone, model step, AWS commands |
| Bounded pipeline can be rerun | MET locally (same run ID at `b84f7ba`); no cloud rerun without a redeploy |
| Query and evidence examples work | MET locally, as printed |
| Final reviewer returns APPROVE | MET by this report |
| Cleanup rehearsed | MET, unchanged |
| Release manifest complete | MET: all nine required kinds present; 27 "not recorded" fields, commit and tag declared open |

Nothing I read contradicts this gate. The course names `reports/final-report.md`; the README states the different path.

# 8. Ownership, code and leaks
- Changed files: README, demo script, final report (documentation-engineer); `releases/**` (deploy-engineer); `docs/agent-runs/phase-17/**` (orchestrator). `releases/course-54260c8.json` is unchanged.
- `git diff` against `ad262f3` over code, tests, infra, scripts, experiments, datasets, prompts and constitutional paths is empty. That covers tracked files; `git status` shows no untracked file there.
- In what I read there was no account ID beyond the masked `********8009`, no secret, no home path, and no e-mail beyond the existing student line. I did not read the 600 KB logs in full; the full scan is the orchestrator's.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read on the files above. Bash: `git status --short` (two forms), `git diff` (several forms, with `--stat`, `--check`, `--name-only`), `git log` (three forms), many `git show HEAD:<path>`, some piped to grep, jq or head, and `ls`. All exit 0 or a grep with no match, except one `git show` of a path that does not exist (my wrong guess for B4-r3; reread at the right path). `.claude/hooks/validate-agent-files.sh --all` exit 0.
TEST RESULTS: not run (law 14). Read from the archived logs: attempt 1 exit 1, attempt 2 exit 0, `check.sh` exit 0.
VALIDATION RESULTS: agent files VALIDATION PASSED (18 agents). `git diff --check` clean. Sums recomputed by hand. File checksums, JSON validity, link check and the field diff are the orchestrator's, not rerun; I saw no JSON syntax error reading the manifest whole.
ASSUMPTIONS:
1. The TSV equals the gitignored deployment records; I cannot read `target/`.
2. Archived logs are masked copies of the originals.
3. Values outside the sample are as reviewed in earlier rounds or copied as stated.
RISKS: no guard block this session. The tree is uncommitted: commit `verification/p17-wo-09/`, the TSV, `releases/` and the reports with the documents, or links break. I had Read and Bash only (no Grep or Glob).
MANUAL ACTION REQUIRED: section 6, by the human.
BLOCKED-ON OWNER: none. Optional: documentation-engineer (F2, F4), deploy-engineer (F3), orchestrator (F1 entry).
BLOCKED-ON EVIDENCE: none
NEXT GATE: commit 2, then the human Phase 17 gate.

VERDICT: APPROVE
