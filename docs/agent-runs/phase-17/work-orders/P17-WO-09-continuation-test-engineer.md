# P17-WO-09 continuation (test-engineer, fresh context)

The first P17-WO-09 agent ended on an API connection error after steps 1 to 3. Its files are in the scratch directory `wo09/`: `clone/` (at `b84f7ba`), `sbt-clean-check-attempt-1.log` (exit 1), `sbt-clean-check-attempt-2.log` (exit 0), `check.log` (exit 0, 13 gates), `sleep.txt`, `a1.txt`, `a2.txt`, `blocks/`, `evidence/`. Do not rerun `sbt clean check` or `scripts/check.sh`. Rules: `P17-COMMON-rules.md` and `P17-WO-09-test-engineer.md`.

1. Read the two attempt logs. State the failing test of attempt 1, its duration and limit, and when it ran against the sleep windows of the power log (`sleep.txt`; you may read `pmset -g log` again). Say what the evidence supports and what it does not: attempt 1 stays reported as a failed attempt.
2. Attempt 2 and `check.sh`: exit codes, per-project totals, their sum, skipped, durations, the 13 result lines.
3. Steps 4 and 5 of the order: the README API blocks and the local demo blocks exactly as printed at `b84f7ba`, in the clone (README blocks first). `blocks/` may hold extracted blocks; check them against the files before use.
4. Put evidence under `evidence/`: both attempt logs if under 2 MB each with home paths masked, `check.log`, the 13 step logs (same rule) with the sha256 of each original, the power log lines, API bodies and codes, demo block results, git status before and after, and EVIDENCE-SHA256SUMS. No token, home path, user name or account ID.
5. Report contract, with every deviation and any line that fails as printed.
