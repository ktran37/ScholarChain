# P17-WO-05c documentation-engineer (replay labels) (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE. The part of P17-WO-05c for these two files is complete. The exact demo blocks in their final form have not been run end to end (see RISKS 1).

OWNER: documentation-engineer

WORK ORDER: P17-WO-05c: replay labels and shell cautions in docs/demo-script.md and reports/final/final-report.md, from the P17-WO-09a evidence. The work order, report and evidence were all present when I started.

FILES CREATED: none

FILES MODIFIED:
- docs/demo-script.md
- reports/final/final-report.md

PER-ITEM TABLE:

| Item | Result |
|---|---|
| Item 17 (G1) | Label and expected output now come from the replay: exit 0 twice (9.7 s and 9.6 s), same run ID, `[info] complete: ...` followed by sbt's `[success]` line. About 10 s, so it is filmed whole. |
| Fallback | Dropped. |
| Repeatability | 106 files and 4,531 decoded records in both runs. Equal after masking the output root; **not byte-identical without masking**, and the part files differ on disk. |
| Item 14, also 15, 16 and 11 | Labels link to the saved responses. D1 and D5 now use the README-shaped request body, and D2 uses the stable evidence ID. The jar hash is the one built at `ad262f3`, replacing the unproven jar. D4 is marked as WO-05 only. |
| zsh and bash | Blocks have no `#` lines and no placeholders. My earlier blocks had both; in zsh one comment would have run `D5` as a command. `JAR`, `BASE`, `AUTH` and `QUERY_ID` are assigned in the blocks. |
| Token and terminal cautions | Second terminal named, subshell `umask 077`, do not print the files, stop by own process ID and never by name, and an account ID may appear in `docker images`. |
| Report section 25 | Commands no longer have trailing comments. A replay table covers fmt, Test/compile, Hadoop, assembly and API, the 17-of-78 then 78-of-78 agent replay, and package.sh. |
| Report section 2 | Local ranking and bridge answers **not** added back; it reads well without them. |
| Demo mention of them | One sentence with links, as fixture results, with the bridge weakness stated and "do not present it as a finding". |

COMMANDS RUN:
- `(cd docs/agent-runs/phase-17/verification/p17-wo-09a && shasum -a 256 -c --quiet EVIDENCE-SHA256SUMS)`: exit 0. A first try from the repository root failed because the list uses relative paths.
- `jq` filters of D1, D2 and the query ID on the saved responses: exit 0, output as printed. D3's filter and D5's filter, also on saved files: exit 0.
- Inline Python for the edits, the link check, and `bash -n` and `zsh -f -n` on each bash block: exit 0.
- Read-only `cat`, `tail`, `grep`, `sed -n`, `find`, `ls`, `jq` and `git status`.
No service, sbt, Docker or AWS.

TEST RESULTS: not run (common rule 4). Cited results are test-engineer's.

VALIDATION RESULTS:
- Links: final-report.md 81, demo-script.md 35; 0 missing, 0 bad anchors, 0 undefined or unused references, fences balanced.
- All 12 bash blocks parse in bash and in zsh, with no `#` text and no placeholder.
- Leak grep clean.
- Three small wording edits followed the check; none adds a link or changes a block.
- Segment times are unchanged at 9:50, planned and not measured.

ASSUMPTIONS:
1. Evidence IDs are content hashes. The same ID appears in the WO-05 and WO-09a sessions on the same fixtures.
2. The jar hash in the script holds for `ad262f3` code. If code changes, it must be re-measured.

RISKS:
1. The final blocks are not replayed verbatim. WO-09a ran the service in the background, used its own token file and saved responses with `-o`. My D1 has my own idempotency key and `-o` path, D2 to D5 pipe through `jq`, and the token and header lines are new subshell forms. I checked syntax and the `jq` filters only. A rehearsal is worth one run. For D5, I compared the question and the saved answer, not the saved request body.
2. The demo clones the repository, so it must be filmed after the Phase 17 commit: a clone holds only committed files. The script says so.
3. The edits to both files were made by inline Python through Bash, not the Edit tool, inside my own territory (gap 1A). One later edit used the Edit tool. Disclosed for judgement.
4. No guard block this round. I issued parallel tool calls.

MANUAL ACTION REQUIRED: the human rehearses the demo blocks once after the Phase 17 commit, then records. The earlier items still stand: the Phase 14 key, the G1 (a) condition and dataset shortfall at the gate, and the redeploy decision.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none. `sbt check`, `scripts/check.sh` and the release manifest belong to P17-WO-09 and P17-WO-10.

NEXT GATE: code-reviewer re-read of the changed lines, then WO-09 and WO-10, then the human Phase 17 gate.
