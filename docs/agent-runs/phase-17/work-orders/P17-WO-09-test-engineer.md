# P17-WO-09 test-engineer: final test run at the documentation commit

Commit under test: `b84f7bac9633dadbd28f7cabd5bde0875b7ed2dd`. Common rules: `P17-COMMON-rules.md`, except that this order allows sbt and `scripts/check.sh`, one at a time. No production edit, no edit in the main checkout, no AWS call, no paid model call, no push. Work in a new scratch subdirectory `wo09/`, in a fresh `git clone` of the local repository checked out at the commit under test. Close C3 and C4 of the reviews (`reviews/`).

1. `git rev-parse HEAD` and `git status --short` of the clone, before and after.
2. `sbt -batch -no-colors clean check`: exit code, duration, the per-project "Passed: Total" lines and their sum, `[error]` and `[warn]` counts.
3. `scripts/check.sh` (full): exit code, the 13 result lines, the last line; keep the 13 step logs and a SHA256SUMS over them.
4. The README "API query examples" blocks exactly as printed at the commit (`README.md` of the clone), in the order a reader would use, plus one no-token call and the "Afterwards" cleanup line. Two shells are needed: the service in the background of one is the only accepted deviation; stop it by its own PID. Never print the token. Save response bodies and HTTP codes. If a line fails as printed, record the exact error.
5. The demo script's command blocks (`docs/demo-script.md`) that are local (not AWS, not Docker), as printed, once; say which fail or differ.
6. The README "Bounded local sample" line `scripts/test/smoke-local.sh --build` is covered by step 3 (say so with its evidence).

Put evidence under `wo09/evidence/` (no token, no home path, no account ID); large logs only if under 2 MB each, otherwise the summary lines and the sha256 of the full log. Report exact commands, exit codes, counts and every deviation, in the report contract. If a guard blocks a command, report it and do not rephrase it.
