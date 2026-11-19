## Verdict: APPROVE WITH CONDITIONS

None of the repairs (B6-REPAIR-03, B6-REPAIR-04, B5-REPAIR-04, B8-REPAIR-01) needs to be redone. The docs passes DOCS-03, -04 and -05 are accurate where I spot-checked them. Professor condition 3 still holds. The drafts are mostly right, but parts are now out of date.

**Conditions:**
1. The B10 check of record (`scripts/check.sh`) and the package must pass on the final tree. **Still running:** `part-b/verification/` has no B10 log yet, so I have not reviewed it.
2. Before the human signs, the orchestrator updates `drafts/part-b-gate-record-proposal.md` (R13-03) and `drafts/part-b-commit-plan.md` (R13-04).
3. At the gate, the human accepts or routes R13-01. The gate record carries R13-05 and R13-06.

## The repairs

**B6-REPAIR-03 (R11-01): correct.**
- The rule: `EntityResolutionJob.scala:266-277` computes `needMs = b.callTimeoutMs.toLong + ErCallTimeout.ReserveMs`. A call is refused if `leftMs < needMs`. The deadline is taken once at `run` start (`:209-210`).
- The version is `services-er-job/3` (`:590`). `ErCallTimeout` changed only in its doc (`:34-37`). `minMaxSeconds` is still 495 (`:61-62`).
- Boundary test, `ErBatchJobSpec.scala:1057-1096`: `nanos` returns 0 for the deadline and then `atNanos`.
  - With 494999 ms left: 0 calls, 3 not started.
  - With exactly 495000 ms left: 3 calls.
- Fail-before (`r11-01-fail-before.log`): it got 3 calls where 0 were expected. The line number differs from today's file (`:1080` then, `:1086` now) because of the later 6-line comment in the 87 s test. That is consistent.
- The 87 s test (`:966-981`) now uses `() => 0L`, so exactly 27000 + 60000 ms are left at each call. Its assertions did not change. The switch is justified, but the test now passes only on a simulated clock; on the wall clock, no call starts at the floor (see R13-01).

**B6-REPAIR-04 (R12-03): correct.**
- `LanguageModelAdjudicator.scala:46` is now `s"${prompt.id}@${prompt.sha256}"`, and `RuleVersion` is `services-er-adjudicator/4` (`:43`).
- The new test (`ErAdjudicatorSpec.scala:101-118`) checks equality, exactly one `sha256:`, the absence of `sha256:sha256:`, and the 64-hex form.
- Fail-before (`r12-03-fail-before.log`) shows the doubled prefix.

**Condition 3 still holds.**
- `Adjudication.scala` (11:23:46), `AdjudicationFirewall.scala` (09:26:51) and the firewall artifact (09:15:35) have not changed since round 10.
- The adapter's `admission` (`LanguageModelAdjudicator.scala:132-175`) is still a time check only, run inside `complete`, after the firewall gate.

**B5-REPAIR-04 (models-v4 edited in place): acceptable.**
- The page's rule "a change of any value is a new file" protects committed pages. v4 was never committed.
- The change is disclosed in three places: the page's owner line, `docs/entity-resolution.md` 14.7 (which notes the old `a2e16c29…cd44` "no longer holds"), and the proposal (`e0399dcd…ab54`).
- Older reports and reviews that cite `a2e16c29` are history for their time. The gate record should say so in one line (R13-03).
- I checked the ER bullet (`models-v4.md:116`) against the code and it matches: 435000 ms; 495 s admission (`EntityResolutionJob.scala:272`); exit 2 below 495; `/3` and `/4`; one prefix; the script's 120 s margin, 435 and 495; 540 s, leaving 45 s.

**B8-REPAIR-01: correct.**
- **Exact allowlist:** `P13bSourceBoundarySpec.scala:196-210` checks both directions (unreviewed file, count too high, stale count). `ReviewedLiveLiterals` (`:254-307`) has 9 files. The spec's own hosts are built at run time (`:243-247`), and its own allowlist entry was removed.
- **Self-tests:**
  - `:408-439`: a new literal is caught, the B8 per-file check would have accepted it, and stale counts and case are handled.
  - `:441-487`: synthetic HOCON and JSON files, plus a real temporary tree; `.jsonl` and `target/` are skipped.
- **Resource scan:** `:70-118` reads `<modules|tests>/*/src/test/resources`, types `.conf .json .properties .yaml .yml .txt`. Its limits are in R13-06.
- **Gap note (R12-02):** `P13bDeployedQuerySpec.scala:81-95, 165-170, 367-377, 436-446`. The log (`p13b-b8-repair-01-sbt-check.txt:2735, 2739, 2742`) shows the baseline with no note, then the note in the summary (`true`) and not in explain (`false`) for both degradations. The `/v1/explain` gap is correctly INFO, and DOCS-05 documents it in `docs/rest-api.md` 21.9.
- **Single prefix:** `P13bErFirewallSpec.scala:338-355` checks equality with `Hashing.textHash(wire system)`, the anchored regex, one `sha256:`, and that the doubled form is rejected.
- **Check:** `p13b-b8-repair-01-sbt-check.txt` runs 19:03:32 to 19:27:59. Totals 977/69/101/399/299/814 (1 skipped)/215/323/1317, all Failed 0; meta-build 127; "Recorded passing gate". The edits were only under `tests/**`.

**Docs passes (spot checks): no defect.**
- DOCS-05 matches the logs: 18:42 log lines 3037, 3039, 3042 and 3049; B8-REPAIR-01 log lines 3048 and 3049; the `GapNote` at `CollaborationWorkflow.scala:542`; and "6:17:57 PM" at line 230.
- `docs/entity-resolution.md` 14.5 states that no Part B agent started the 18:42 run, and cites the 19:27:59 check.
- DOCS-04's sha replay is right. The DOCS-03 version and line replays match the code (`:590`, `:43`, `:272`, `:46`).

## Evidence for B6-REPAIR-04 and B5-REPAIR-04

**My answer:** the 18:42:02 run is acceptable as supporting evidence, but not as the evidence of record. Reasons:
- Neither a Part B agent nor the orchestrator started it. Its source is known only as "parent pid 1087".
- Its log was copied from another session's scratchpad, and no sha256 was taken when it was copied.
- Run-status does not rule out an overlap with rag-engineer's own check, PID 13229. That run started at 17:55:09, and a full check takes about 24 minutes, so it would end around 18:19. The 18:17:57 run started inside that window, and run-status does not say the restart killed 13229.

**The evidence to cite** for both repairs is B8-REPAIR-01's check, 19:03:32 to 19:27:59:
- it started after the last B6-REPAIR-04 edit (15:26:39), the last B5-REPAIR-04 edit (17:54:10) and B8's last edit (18:51:17);
- a Part B agent ran it, and `pgrep` showed no other sbt before it started;
- it gives the same totals, plus 2 adversarial tests.

B10 then becomes the check of record.

**The gate record should say:**
- B6-REPAIR-04's own check failed on ENOSPC (archived as `p13b-b6-repair-04-sbt-check-enospc-failed.txt`). 112 adversarial failures, all from the full disk; the p13b suites passed.
- B5-REPAIR-04's own check (13229) was cut off by the restart; its outcome is unknown and it is not cited.
- Both repairs are covered by B8-REPAIR-01 at 19:27:59 and by B10.
- The 18:42:02 pass by a non-Part-B process is archived as corroboration only, with the provenance above, and the gate record should give the archived log's sha256.

## Earlier findings
| Finding | Status |
|---|---|
| R11-01 | CLOSED (B6-REPAIR-03; covered by the 19:27:59 check) |
| R12-01 | CLOSED, with residuals (R13-06) |
| R12-02 | CLOSED for the summary. The `/v1/explain` gap is INFO, documented in `rest-api.md` 21.9 |
| R12-03 | CLOSED |
| R12-04 | INFO, no change |
| R12-05 (loopback-guard limits) | NOT carried in the proposal (R13-03) |
| R12-06 | Partly carried (R13-03) |
| R11-02 | CLOSED as written, but new items are now out of date (R13-03) |
| R11-03 | CLOSED (G2 lists the derived values and the revert constants; G6 names `--max-minutes` 11) |
| R11-04 | CLOSED (every item is in risks or follow-ups) |
| R11-05 | CLOSED. I re-checked the commands against `git status --short --untracked-files=all`: they stage every Part B path and nothing else, including the 5 p13b specs, the prompts, `docker/batch`, `project/ClasspathFence.scala`, `fail-before-terraform.sh`, the 8 human records, the library drafts and the evidence folders |
| R11-06 | Optional; it is in the follow-ups |
| R2-03 (check of record) | OPEN: B10 is pending |
| R1-01 / G1 and the other human-carried items (G2-G12) | Carried |

## New findings, most severe first

**P13B-R13-01 LOW. Owner: service-engineer (code) and infra-engineer (script constant). The human decides; the work order fixed 495.**
- **Where:** `ErCallTimeout.scala:61-62`, `EntityResolutionJob.scala:114-132, 266-277`, `scripts/run-batch-task.sh` (`ER_MIN_BATCH_MAX_SECONDS=495`), and the comment in `ErBatchJobSpec.scala:966-969`.
- **Problem:** the accepted floor (495 s) equals the time a call needs before it may start. `--max-seconds 495` passes the exit-2 check and the script, yet no call can start. The job then ends with exit 0, every pair is `LLM_UNAVAILABLE: not started`, and a manifest is written.
- At the script floor (`--max-minutes 11`, so 540 s), only 45 s is left for reading input; up to 4 objects of at most 64 MiB each are read and hashed. After one slow call, no further call fits.
- There is no model cost, but a run that adjudicates nothing reports success, and the only sign is `adjudicationCallsNotStarted`.
- **Fix (pick one):**
  - add an input-read allowance to `minMaxSeconds` and the script constant;
  - or return a non-zero exit (or a flag) when the time check refused every call;
  - or accept it in G6 with this wording.

**P13B-R13-02 NIT. Owner: service-engineer (optional).** `LanguageModelAdjudicator.scala:89-92`: the scaladoc still says the job refuses "when less than one call's timeout is left". It should add "plus `ErCallTimeout.ReserveMs`".

**P13B-R13-03 LOW (before the human signs). Owner: orchestrator.** `drafts/part-b-gate-record-proposal.md` (saved 18:44) is out of date:
- `:22-27`: the answers "Fix all three now" (R12-01..03) and "I'll free space now" are missing.
- `:56`: says `services-er-adjudicator/3` and `services-er-job/<n>`. It should say `/4` and `/3`.
- `:57`: should list B6-REPAIR-04 (one prefix, which changes the ER cache key, the configuration digest and the run ID).
- `:72-78`: says "31 tests". It should be 33 (B8-REPAIR-01), and should mention the exact (file, host, count) allowlist, the test-resource scan, and the gap note being visible in the summary but not in `/v1/explain`.
- `:79-83`: should add DOCS-03, -04 and -05.
- `:84` and `:96`: say "rounds 1-11". They should say 1-12 plus round 13.
- `:90-92`: "Two non-final runs failed" is incomplete. Add the B6-REPAIR-04 ENOSPC failure and the unknown outcome of rag's run 13229.
- `:176`: "No two sbt processes ran at once" is now false (17:48 to 18:42).
- G6 (`:143`): add that at exactly 495 no call starts, and that 540 s leaves 45 s (R13-01).
- Risks: add R12-05 (the loopback-guard limits), the residuals of R13-06, and one line on the in-place v4 edit (the old pin `a2e16c29…cd44` appears in older reports).
- Follow-ups: add R13-01 (if not fixed), R13-02, and the optional explain gap note (rag-engineer or service-engineer).

**P13B-R13-04 NIT (before the commit). Owner: orchestrator.** `drafts/part-b-commit-plan.md` (saved 14:57):
- The `git add` commands are complete (checked).
- `:50` and `:130` should name B8-REPAIR-01.
- `:132` "rounds 1-11 and final" should become "rounds 1-13".
- `:10` "final count filled in at B10" is still a placeholder.
- Optional: in `:127`, name the R11-01 admission rule and the single-prefix fix.

**P13B-R13-05 INFO. The gate record should carry the evidence provenance** set out in the evidence section above.
- One optional wording change for documentation-engineer: `docs/entity-resolution.md` 14.5 and `docs/runtime-agents.md` 0B present the 18:42 run first, as "the check". They could lead with the 19:27:59 run, which a Part B agent ran. Both docs already say that neither run is the check of record.

**P13B-R13-06 INFO. Process items and residuals for the gate record:**
- Other Claude processes ran `sbt check` (PIDs 10026 from 17:48, 10816 from about 17:50, then the 18:17:57 run). These overlapped rag-engineer's fail-before, its `rag/test` and its check 13229. The 18:42:03 marker was written by a run that no Part B agent started.
- The disk filled (120 MiB free). No agent deleted anything; the human freed the space (1.9 GiB, then 10, then about 205 GiB).
- The auto-mode classifier denied rag's `kill 13229`; it was not retried. test-engineer stopped its own mistaken `caffeinate -w 1` with `pkill`. service-engineer edited three of its own specs with `sed -i` (a Bash write, known gap 1A, inside its own territory).
- Both fail-before logs were transcribed by hand from the console. Every check ran with `run_in_background`.
- In B8, test-engineer's greps named `SecretsManager` and `CredentialsProvider` with capital letters (R12-06).
- Residuals of R12-01:
  - The scan does not read `.jsonl`, `.csv`, `.xml`, `.sql`, `.sh`, `.md`, `.hcl`, files with no extension, or `src/main/resources`.
  - Only `<top>/<dir>/src/test/resources` is scanned.
  - A host split by string concatenation is not seen.
  - Because the check counts literals per file and host, a literal moved from a refused-input use to a live use in the same file, at the same count, passes.
  - The run-time guards cited in R12-01 still back the check.

STATUS: DONE
OWNER: code-reviewer
WORK ORDER: P13B-B9 round 13 (final): read-only review of B6-REPAIR-03/04, B5-REPAIR-04, B8-REPAIR-01, the evidence provenance for B6-REPAIR-04 and B5-REPAIR-04, DOCS-03/04/05, the Part B gate proposal and commit plan, and the process items; B10 only if finished.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN:
- `ls -la` on reviews, agent-reports and drafts: 0. `ls -la` on part-b and verification: 0.
- `grep -n ... run-status.md` (direct grep with a backslash): BLOCKED.
- `git -C ... status ...`: BLOCKED.
- `git status --short --untracked-files=all -- modules/services modules/rag prompts tests`: 0.
- `grep -n ... EntityResolutionJob.scala` (direct): BLOCKED.
- `wc -l ...` (direct): BLOCKED.
- `ls -lT` on the ER adjudicate, review and firewall folders and the services er and batch folders: 0.
- `ls -lT` on prompts/models, PromptFilesSpec, the p13b folder and the services tests: 0.
- `git diff -U0 ... | grep -n "a2e16c29\|e0399dcd"`: BLOCKED. Reissued with `-e`: 0.
- `git diff -U0 -- scripts/run-batch-task.sh | grep -n -e ...`: 0.
- `ls -lTt` on phase-13b and work-orders: 0. `ls -lTt` on agent-reports, part-b and drafts: 0.
- `git status --short --untracked-files=all | grep -v ...`: 0.
- `git status ... -- docs/agent-runs/phase-13b | grep -v ...`: 0.
- `git status ... -- modules | grep -v ...`: 0 (no output). `git status ... -- infra reports scripts/test/evidence | grep -v ...`: 0 (no output).
- `git diff -U0 -- docs/entity-resolution.md docs/runtime-agents.md docs/rest-api.md | grep -n -e ...`: 0. `git diff -U0 -- docs/entity-resolution.md | grep -n -A12 ...`: 0.
- `ls -lTt part-b/verification`: 0.
- Absolute-path `validate-agent-files.sh --all`: BLOCKED. Reissued as `.claude/hooks/validate-agent-files.sh --all`: 0.
- `git status --short --` the constitutional files, firewall, split verification folder and split record: 0.
- Read:
  - the R13 work order; reviews R11 and R12; run-status lines 1-60 and 230-373;
  - the reports for B6-REPAIR-03/04, B5-REPAIR-04, B8-REPAIR-01 and DOCS-03/04/05;
  - `EntityResolutionJob.scala` (1-319, 540-723), `ErCallTimeout.scala`, `LanguageModelAdjudicator.scala:1-199`, `ErBatchJobSpec.scala:960-1097`, `ErAdjudicatorSpec.scala:90-129`;
  - `P13bSourceBoundarySpec.scala:1-589`, `P13bDeployedQuerySpec.scala:20-451`, `P13bErFirewallSpec.scala:255-361`;
  - `models-v4.md:1-30, 100-129`; `CollaborationWorkflow.scala:536-545`;
  - both fail-before logs; the 18:42 log (1-25, 226-231, 3025-3057); the B8-REPAIR-01 log (1-10, 2733-2743, 3000-3066); the ENOSPC log (4560-4619);
  - both drafts.
TEST RESULTS: I ran none; sbt is outside my allowlist and the work order forbids it. From the saved logs:
- B8-REPAIR-01 `sbt -batch check`: exit 0, 1464 s, 19:03:32 to 19:27:59. Totals 977/69/101/399/299/814 (1 skipped)/215/323/1317, all Failed 0; meta-build 127/127; "Recorded passing gate".
- The 18:42 run (not started by a Part B agent): 1444 s, the same totals with adversarial 1315, all Failed 0; meta-build 127.
- The B6-REPAIR-03 check: exit 0 at 15:25:52 (per the report and run-status).
- The B6-REPAIR-04 check: exit 1, ENOSPC (log confirms "No space left on device").
- B10 `scripts/check.sh`: PENDING, no log yet.
VALIDATION RESULTS:
- `validate-agent-files.sh --all`: VALIDATION PASSED (18 agents).
- No change to `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`, the split record or the split verification folder. The firewall artifact is unchanged since 09:15:35.
- Every edit is inside its owner's territory. The commit plan commands cover every Part B path and nothing else.
ASSUMPTIONS:
1. No Scala test reads `docs/*.md` (orchestrator statement from earlier rounds, not re-verified), so the DOCS-05 edits at about 19:33 do not affect the 19:27:59 check.
2. Whether PID 13229 was still running at 18:17:57 is unknown. Run-status does not record when it ended.
3. Mutant behaviour for the new self-tests was judged by code reading; the self-tests themselves serve as the fail-before evidence.
4. I did not hash the archived logs.
RISKS:
- Guard blocks, quoted exactly; none was worked around, and each was my error:
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: compound, substituting, redirecting, or escaping command for code-reviewer Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things." This happened three times: the run-status grep, the EntityResolutionJob grep and the `\|` diff grep.
  - "BLOCKED by .claude/hooks/guard-dangerous.sh What: command not on the code-reviewer read-only allowlist: git -C /Users/ktran/Downloads/cs441/ScholarChain status --short --untracked-files=all -- modules/services Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all." The same message came for `wc -l ...` and for the absolute-path `validate-agent-files.sh --all`.
- No command contained "secret", "credentials" or ".key". I read no label file.
- B10 has not finished, so the check of record is not reviewed.
MANUAL ACTION REQUIRED: at the Part B gate, the human:
- accepts or routes R13-01;
- reads R13-05 and R13-06 into the record, and adopts the evidence wording for B6-REPAIR-04 and B5-REPAIR-04;
- handles G1-G12 as before.
BLOCKED-ON OWNER:
- orchestrator: R13-03 (gate proposal) and R13-04 (commit plan);
- service-engineer: R13-01 (if the human chooses a fix) and R13-02 (optional);
- infra-engineer: R13-01 script constant (if fixed);
- documentation-engineer: the optional R13-05 wording.
BLOCKED-ON EVIDENCE: the B10 `scripts/check.sh` log and the `package.sh` log on the final tree (pending), and the sha256 of the archived 18:42 log for the gate record.
NEXT GATE: B10 check of record and package on the final tree, then the orchestrator updates the drafts (R13-03, R13-04), then the Part B human gate.
