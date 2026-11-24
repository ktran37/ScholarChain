# P17-WO-09a test-engineer: README command replays (review A finding 6)

Common rules: `P17-COMMON-rules.md`, except that this work order allows sbt, one run at a time. No production edit, no edit in the main checkout, no AWS call, no paid model call. Work only in throw-away clones under the session scratch directory, in your own new subdirectory `wo09a/`; clone from the local repository path (code at `ad262f3`). Other agents edit documents in the main checkout: do not touch it. Take the commands verbatim from `README.md` of the main checkout (working tree).

1. `sbt fmt` (then `git status --short`: no change expected) and `sbt Test/compile`.
2. The local Hadoop pipeline command as printed (change only the output root to a new scratch directory). Record the last line, the run ID, and whether rerunning into a second new root gives the same records.
3. `sbt services/assembly`, start the service by hand as the README says (port 8080 or another free port; stop it by its own PID, never `pkill -f`), then every curl line of "API query examples" with a throw-away token that you never print. Save the response bodies, plus one ranking question, one bridge question and one unsupported question, as JSON files.
4. The bounded replay exercise: the clone, branch and checkout lines as printed; then the `testOnly` line at `7399653` with `a909a40`'s tests (archived: 17 of 78 fail), then with `a909a40`'s main sources too (archived: 78 of 78 pass). The model step is not replayed.
5. `scripts/package.sh` in a clean clone, only if Docker is running; no push.
6. `scripts/check.sh` is not part of this order (P17-WO-09).

Report exact commands, exit codes, pass and fail counts, durations, and every deviation from the printed command. Say which README lines fail as printed and how. Put logs and response bodies under `wo09a/evidence/` (no token, no home path in the response bodies); the orchestrator copies them to `docs/agent-runs/phase-17/verification/p17-wo-09a/`. If a guard blocks a command, report it and do not rephrase it.
