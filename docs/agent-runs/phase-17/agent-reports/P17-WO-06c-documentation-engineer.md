# P17-WO-06c documentation-engineer (replay labels) (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE. `README.md` now carries the measured replay results, and the five "as printed" items are fixed. The rewritten API block was syntax-checked, but not run as a whole.

OWNER: documentation-engineer

WORK ORDER: P17-WO-06c: replace the "not replayed" labels in `README.md` with the P17-WO-09a results, and fix the five items that fail or differ as printed.

FILES CREATED: none

FILES MODIFIED: README.md (sha256 a63004c52c19aafb5289311bdccb2d9e2ec6ffde3982db3dcc8db3ab45e8ef51, printed by `shasum` after the last edit). About 467 lines are added against HEAD and 0 deleted.

LABELS CHANGED. Each links to the file I read under `docs/agent-runs/phase-17/verification/p17-wo-09a/`.

| Item | README now says |
|---|---|
| `sbt fmt` | exit 0, 18.6 s, no file changed |
| `sbt Test/compile` | exit 0, 35.8 s, with compiler warnings |
| `scripts/package.sh` | exit 0, 41.3 s, 3 of 3 checksums OK, nothing pushed |
| Local Hadoop command | exit 0 twice, same run ID, 4,531 decoded records each; equal after masking the output root, and the files are not byte-identical |
| `sbt services/assembly`, hand-started service, every curl line | 200 for readiness, query, evidence, bundle, explain and neighbours; 401 without a token; jar sha256 equal to the packaged one |
| Replay exercise | 17 of 78 failed, then 78 of 78 passed; `sbt storage/test` 404 of 404 on the `a909a40` tree |
| Still not replayed | the GitHub clone, the model step, the review step and `sbt check` inside the exercise, the `run-experiment.sh` dry run |
| Weak bridge answer | one place, under API query examples: ten researchers tie at score 0, and the text says the ranking is incomplete. Local fixture only; the ranking and unsupported answers are cited beside it |

THE FIVE ITEMS
1. Expected last line: fixed. The `complete:` line comes first, then sbt's `[success]` line.
2. Placeholders: none left in any shell block. Values are named variables, or come from the answer through `jq`.
3. Second terminal and `AUTH`: fixed. There are two labelled blocks, and `AUTH` is assigned.
4. Trailing `#` comments: removed from every shell block; the explanations are in prose or a table.
5. Clone source: the text says a local clone was used and the GitHub clone was not tested.

The README states that the replay used `ad262f3` code and the README text of that hour.

COMMANDS RUN (exit 0 unless noted):
- Read-only `cat`, `tail`, `grep`, `sed -n`, `find` and `ls`, and `jq` on the archived answers.
- `shasum -a 256 -c --quiet EVIDENCE-SHA256SUMS`: all match.
- `jq -r ".queryId, .claims[0].evidenceIds[0], .claims[2].text"` on `api/02-query.json`: printed the two IDs and the claim text that the README excerpt shortens.
- An inline Python check: `bash -n` and `zsh -n` over all 14 shell blocks, plus links, anchors and course text.
- `git diff --check` and `git diff --numstat`; `shasum` on README.md.

TEST RESULTS: not run by me. The test figures are P17-WO-09a's, read from its logs.

VALIDATION RESULTS:
- All 14 shell blocks pass `bash -n` and `zsh -n`, and none holds a comment or a `<placeholder>`.
- 177 relative links, 0 broken.
- Course text identical to HEAD apart from the two dated notes; no old anchor missing, no collision; no home path in the inserted part.
- `git diff --check` is clean after the last edit.
- The links and blocks were checked before my last two one-sentence prose edits, which touch no link or block.

ASSUMPTIONS:
1. "6 warnings" is not a whole-build count (the log has two "warnings found" lines), so the README says "with compiler warnings".
2. The evidence logs are masked copies, as the test-engineer report says.

RISKS:
- The new token, `ANSWER` capture and `jq` ID lines of the API block were not run end to end. My fence covers scratch files (an earlier Write there was blocked), so I did not create the token and header files. The README says so. They follow the demo script's token steps, and only the `jq` filters were run, on the archived answer.
- The Terraform, deploy, experiment and archive blocks changed only in comments and variable names.
- No guard block in this round.

MANUAL ACTION REQUIRED: none new. The tag, video, privacy and access remain the human's. The two local Docker tags left by P17-WO-09a can be removed by the human.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: an end-to-end run of the two API blocks as now printed (test-engineer, in P17-WO-09, if wanted). D14, D17, D18, tag and video are left for P17-WO-10 and the human.

NEXT GATE: code-reviewer re-read of the changed README lines, then P17-WO-09 and P17-WO-10, then the human Phase 17 gate
