# P17-WO-10c deploy-engineer: manifest wording after the final review (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE
OWNER: deploy-engineer
WORK ORDER: P17-WO-10c only. In `releases/release-manifest.json` line 108 (`recordedApplies.notInTheList`), replace "was not checked" by the recorded reasons with their sources. Nothing deployed, no AWS call.
FILES CREATED: none
FILES MODIFIED: releases/release-manifest.json (line 108 only; rewritten as a whole with Write because I have no Edit tool)

TEXT BEFORE (line 108 value):
"A signed deploy record without a row here (Phase 14: 02871ee, a65e9df, 0f7a9e8, 3b59a0c, 8758b71; Phase 15: a41ad5c) has no deployment record in the file. The reason was not checked for this manifest."

TEXT AFTER (first sentence unchanged):
"A signed deploy record without a row here (Phase 14: 02871ee, a65e9df, 0f7a9e8, 3b59a0c, 8758b71; Phase 15: a41ad5c) has no deployment record in the file. What the run logs say (docs/agent-runs/phase-14/run-status.md lines 29, 30, 52, 53 and 87; docs/agent-runs/phase-15/run-status.md line 95): a65e9df (:29) and 02871ee (:30): the bootstrap apply was denied by an organization policy, nothing was created; 3b59a0c (:52): the images were pushed, then the apply stopped with ExpiredToken because the exported session had expired; 8758b71 (:53): the apply completed and the revision was verified, the smoke query abstained because no data was loaded, deploy.sh stopped at the smoke failure and no deployment.json was written; 0f7a9e8 (:87): the apply completed and the revision was verified, the default smoke query abstained because there was no active run yet (the line does not say why there is no deployment record); a41ad5c (phase-15 :95): the images were pushed, the apply FAILED (exit 1) on the pipeline state machine definition, and deploy.sh stopped before services-stable and the revision check."

COMMANDS RUN:
- Read on the work order, `P17-COMMON-rules.md`, the manifest (all 674 lines), `releases/README.md`, the P17-WO-12 review, phase-14 `run-status.md` lines 24-91 and phase-15 `run-status.md` lines 90-99
- `ls -la` on `work-orders` and `releases`: exit 0
- Before the write, on the manifest: `wc` (exit 0); `grep` for trailing whitespace and for tabs or non-ASCII (no match); `grep -v notInTheList | wc` (exit 0); `grep -v notInTheList | grep -o . | sort | uniq -c` (exit 0); `grep -n notInTheList` (exit 0)
- BLOCKED by the guard, not retried: `shasum -a 256 ...`; `jq -c "del(...) | length" ...`
- After the write, on the manifest: the same `wc`, `grep -v | wc`, character count and `grep -n` (exit 0); `jq -r .recordedApplies.notInTheList` (exit 0)
TEST RESULTS: not run (common rule 4; a wording change in a JSON record, no code)
VALIDATION RESULTS:
- Valid JSON: jq parsed the file after the change.
- Line count 674 before and after; the changed line is still 108.
- Everything except line 108: 673 lines, 4593 words, 69983 bytes before and after, and the same count for every character. This strongly suggests the rest is unchanged but is not a byte-for-byte proof: swapped characters would not show.
- Total bytes 70207 before, 71110 after, so all the growth (903 bytes) is in line 108.
- Each cited run-log line was read before it was cited.
ASSUMPTIONS:
1. Phase-14 :29 and :30 are matched to a65e9df and 02871ee by the record file names in those rows, not by the record-commit column.
2. "Denied by an organization policy" restates "explicit deny in organization SCP" (:29) and "denied again, now by SCP" (:30). The policy IDs are left out.
RISKS:
1. No hash or diff against the old file: it is untracked in git and my shell has no hash command. A diff by the orchestrator against an earlier copy, if one exists, would settle it.
2. Line 87 gives no reason for the missing `0f7a9e8` deployment record. The manifest says so and does not infer one.
3. Lines 8 and 11 still name only P17-WO-10 and P17-WO-10b, and line 4 does not list 10c. I left them because the order says to rewrite nothing else.
4. Guard blocks, verbatim:
"BLOCKED by .claude/hooks/guard-dangerous.sh
  What: command not on the deploy-engineer allowlist: shasum -a 256 releases/release-manifest.json
  Why: deploy-engineer has execution authority only through approved source-controlled scripts (scripts/plan.sh, deploy.sh, rollback.sh, smoke-test.sh) and read-only inspection.
  Instead: Ask the orchestrator to route authoring to infra-engineer, or use an approved script."
"BLOCKED by .claude/hooks/guard-dangerous.sh
  What: piped command not allowed for deploy-engineer: length" releases/release-manifest.json
  Why: Pipes are limited to read-only filters.
  Instead: Pipe only to jq, head, tail, grep, wc, sort, cut, or uniq."
I did no hashing by another route. The character count before and after uses only the filters that the second message names. (The home path in the quotes is in this report only. If you save it, make the path relative, common rule 5.)
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the orchestrator pastes the diff of this line for the P17-WO-12 verdict (the review allows the F3 wording), then commit 2 and the human Phase 17 gate
