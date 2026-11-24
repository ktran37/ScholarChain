# P17-WO-02b documentation-engineer (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE
OWNER: documentation-engineer
WORK ORDER: P17-WO-02b, write `docs/service-limits.md` from the infra-engineer limits evidence, with spot-checked citations
FILES CREATED: docs/service-limits.md (396 lines, sha256 dead187b478559fa4cb7abfcb087a4b31985a96f4649be04e7fe78cc274630ab)
FILES MODIFIED: none in the repository. Scratch helpers only, outside the repository: `cites.py`, `cites.txt` and `wo02b/check.py` in the session scratchpad.
COMMANDS RUN (Bash, read-only on the repository; per-command exit status not separately recorded):
 - ls, cat, sed -n, grep, head, tail, wc; git status --short, git log, git ls-files, git check-ignore; shasum -a 256.
 - python3 -I cites.py (prints every cited line); python3 -I wo02b/check.py (run twice; output below).
 - Failed calls: one `find` with unquoted parentheses, two greps with an unquoted `--include`, and two `*` globs ended in zsh "no matches found" (the greps were rerun quoted). Two compound calls exited 1 because a path in them did not exist; the rest of their output was used.
 - Read, Write and Edit tools for the page itself.
TEST RESULTS: not run (documentation only; common rule 4 forbids sbt, check.sh and Docker here). The page documents no command to replay.
VALIDATION RESULTS:
 - Link check on the final file: 121 reference definitions, 0 duplicates, 295 uses, 0 undefined, 0 unused; 0 missing files or anchors; 225 file:line references all within range and the file names match their link targets.
 - Every AWS URL appears in the evidence file (exact, or by page name where the evidence abbreviates). Table column counts are consistent.
 - No non-ASCII character, 12-digit number, e-mail address or home path.
 - Spot check: I printed and read the cited line for essentially all code, Terraform and script citations (well above ten), including all quoted in prose, and the cited lines of `docs/experiments.md`, `models-v4.md`, the Phase 14 and 15 records and `docs/storage.md` section 11.
 - Points where my reading differs from the evidence file. The file is unchanged. (1), (2), (3) and (5) are stated in section 7; (4) and (6) appear only as the corrected text:
   1. `LM:800` is line 801.
   2. Finding 3, "changed since the Phase 7 capture": that capture is dated 2026-11-12, after the 2026-09-30 rule, and it already lists the 100-filter ENHANCED limit.
   3. The record cited for B's input holds only "about 58 %". `docs/experiments.md` gives 1,249,222,210 (line 154) and 1,249,220,325 (line 241); both are stated.
   4. Fargate citation: api_max_tasks is `course.tfvars:36`, not 35.
   5. BatchGetItem: the 100 items are checked in code, but the 16 MB is not checked by the client (it bounds the response; only the fake and a scaladoc use the constant).
   6. `ServiceLimits.NeptuneQueuedLoads` (64) is declared but no main code reads it, so nothing enforces it.
 - Differences from `docs/storage.md` section 11 (not edited) are in section 7: FIFO, CLASSIC metadata values without the mode, missing filter-constraint, Top-K and page limits, and rows not in the 2026-11-24 evidence.
ASSUMPTIONS:
 1. The AWS values and read dates are those of the infra-engineer evidence. I did not re-read any AWS or provider page.
 2. "Ran on AWS" rests on `docs/experiments.md`, the Phase 14 deployment report and the Phase 14 plan log. Raw AWS output was not re-checked.
 3. Section 5 has eight items. The first three are the evidence file's manual action; the other five restate its "not verified" rows or findings, and the page says so.
RISKS:
 - Guard or permission blocks: none.
 - Several of my Bash calls were compound (common rule 6 prefers one plain command). They only read repository files; no repository file was written through Bash.
 - The page links to `docs/incidents/INC-2026-11-22-neptune-bulk-load-out-of-memory.md`, `docs/runbook.md`, the evidence file and the Phase 17 prompt, all still untracked. They must be committed together, or those links break in a clone.
 - Line numbers hold at `ad262f3` and move if code changes.
MANUAL ACTION REQUIRED: before any redeploy, the human reads the items in section 5 (first: applied EC2 Standard vCPU quota, applied Fargate On-Demand vCPU quota, AZ IDs of us-east-1a and us-east-1b). None for this work order.
BLOCKED-ON OWNER: none. Optional later corrections:
 - storage-engineer: `ServiceLimits.scala` (stale `GET /loader` comment at lines 94-98, S3 Vectors mode and filter limit, unused `NeptuneQueuedLoads`).
 - documentation-engineer, under another work order: `docs/storage.md` section 11.
BLOCKED-ON EVIDENCE: not available, so marked "not verified" or "not recorded" on the page: applied account quotas; AZ name-to-ID mapping; S3 Vectors index mode; Neptune class availability per Region from a page; CloudWatch alarm and dashboard counts; current Voyage and Anthropic rate limits.
NEXT GATE: code-reviewer (P17-WO-08), then the human
