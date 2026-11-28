# P17-WO-13 documentation-engineer: wording after the final review (final report, saved by the orchestrator; local paths made relative)

STATUS: DONE (P17-WO-13 only; P17-WO-10c not touched)
OWNER: documentation-engineer
WORK ORDER: P17-WO-13, wording of `README.md` line 203 and `docs/demo-script.md` line 64 after review finding F2
FILES CREATED: none in the repository. In the scratchpad <scratchpad>: `README.md` and `demo-script.md` (copies from before the edit) and `wo13.py` (the edit script)
FILES MODIFIED: README.md (line 203), docs/demo-script.md (line 64)

**README.md:203** (changed part; the rest of the line is identical)
- BEFORE: "Final run: both blocks as printed, in bash, and the `rm -r` line, with exit 0; the same six calls answered 200, [... unchanged ...] One deviation: the service ran in the background and was stopped with `kill` on its own process ID, not Ctrl-C."
- AFTER: "Final run, in bash: both blocks ran as printed, block 2 and the `rm -r` line with exit 0; block 1 ended with 143 because its service was stopped by its own process ID ([log](docs/agent-runs/phase-17/verification/p17-wo-09/api/block-1.stderr)). The same six calls answered 200, [... unchanged ...] Deviations: the service ran in the background and was stopped with `kill`, not Ctrl-C; a [curl configuration file](docs/agent-runs/phase-17/verification/p17-wo-09/blocks/curlrc.txt) wrote the HTTP codes to stderr; an added ERR trap logged failing lines."

**docs/demo-script.md:64** (changed part; the rest of the line is identical)
- BEFORE: "all local blocks of sections 1 and 2, with D1 to D6 and G1, ran as printed in zsh with exit 0 and the same jar; the service ran in the background and was stopped with `kill` on its own process ID. Step 1 cloned"
- AFTER: "all local blocks of sections 1 and 2, with D1 to D6 and G1, ran as printed in zsh with exit 0 and the same jar; the exception is the service block (step 4), which has no exit 0 because its service ran in the background and was stopped with `kill` on its own process ID. Step 1 cloned"

COMMANDS RUN:
- Read-only `cat`, `sed -n`, `grep`, `ls`, `git diff -U0`: no errors.
- `cp` of both files to the scratchpad: no error.
- `python3 -I wo13.py`: rc 0. It asserted that each old string occurs exactly once in the file and on the named line.
- `wc -l`, `diff` against the copies, `test -e` on each link, `shasum -a 256`: no errors.
- `git check-ignore -v` on the two newly linked files: rc 1, so neither is ignored.

TEST RESULTS: not run. This is a wording change and the common rules forbid sbt here. No command was replayed; the text cites the archived P17-WO-09 run.
VALIDATION RESULTS:
- `diff` against the copies shows only README line 203 and demo-script line 64.
- Line counts are unchanged: 3825 and 239.
- All 7 relative links on the two lines resolve.
- Evidence read: `p17-wo-09/api/block-1.stderr` (last line `NONZERO rc=143 line=6`), `api/block-2.exit` (`exit 0`), `blocks/curlrc.txt`, `blocks/errtrap.bash`, `demo/item-results.txt`, and the P17-WO-09 report (runs 2 to 7, RISKS).
- sha256 after: README.md `460bb1c868958ad80a6d67a227456a3a06e06e1a3d096b710ac311794f34182a`; docs/demo-script.md `90d9f76027c3ada1b6aa03595a3cc3f848e2657b16a01eabca3b855d02549b37`

ASSUMPTIONS:
1. The ERR trap is named as a third deviation. The work order names only the curl file, but F2 lists both omissions, and the 143 was logged by that trap. To keep to the work order's words, drop "; an added ERR trap logged failing lines".
2. I wrote no number for the demo service block. Its exit code is not recorded; 143 is recorded only for README block 1.

RISKS:
- The two lines were read and edited with Bash and Python, not the Edit tool. No hook block.
- `docs/agent-runs/phase-17/test-report.md:18` says of the demo blocks "every line exit 0", the same shape as F2. It is not my file and I did not change it.
- The demo run also used the curl file (`blocks/run1b.zsh`) and ERR traps. Demo line 64 does not say so, and the work order did not ask for it.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none for P17-WO-13. P17-WO-10c stays with deploy-engineer. Optional: the orchestrator may add the same exception to `docs/agent-runs/phase-17/test-report.md:18`.
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator pastes this diff for code-reviewer (the P17-WO-12 verdict stands only for the F2 to F4 wording), then the Phase 17 human gate
