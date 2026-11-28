# P17-WO-11 documentation-engineer: final status update

Files you may edit: `README.md` (submission part only; the course text stays byte-identical), `reports/final/final-report.md`, `docs/demo-script.md`. Small line edits; keep line counts where you can. Rules: `P17-COMMON-rules.md`. Claims only from recorded evidence.

Evidence: `docs/agent-runs/phase-17/agent-reports/P17-WO-09-test-engineer.md`, `docs/agent-runs/phase-17/verification/p17-wo-09/` (start with `08-test-totals.txt`, `api/`, `demo/`, `steps/`), `releases/release-manifest.json` (being completed by P17-WO-10b at the same time; link it, do not copy its numbers), reviews in `docs/agent-runs/phase-17/reviews/` (conditions C4 and C5 of review A, C2 and C3 of review B).

1. README:89 and README:203: the API blocks and the check lines were run as printed at `b84f7ba` (two shells, own-PID stop, as the report says). Remove "not run again as a whole" only where the evidence covers it.
2. Final test result, where README, the final report and the demo script state the baseline: at `b84f7ba`, `sbt clean check` attempt 1 failed (exit 1; 1 of 4,850 tests ran into the 30 s limit in `RepairR2Spec` F3; the machine slept during the run; sleep is the likely cause and not proven; VersionLedgerSpec did not run), attempt 2 passed (4,977 total, 4,975 passed, 0 failed, 2 skipped), `scripts/check.sh` passed all 13 gates. State both attempts together. The code is the same as at `ad262f3` (the git diff check in `run-status.md`), which is what the baseline line may say.
3. README D14 (manifest written; a rollback was still only tested offline; the release itself was never deployed), D17, D18 and README:435. D17 and D18 stay "accepted only after the final review" unless you can word them to be true before and after that review; do not claim an approval that does not exist yet.
4. Demo script: which blocks ran as printed (all local blocks), which did not (item 4 hook probes; Neptune console; live AWS; the final removal line `rm -rf "$HOME/sc-demo"` was denied in the agent's session by the permission classifier, so it is not replayed). Keep the text short.
5. R3-1 (LOW): final-report line 124, "including the upload of the sample run" becomes "including the upload of the sample run, hand uploads of the other pipeline inputs" only if the evidence the reviewer cites supports it (`reviews/`); otherwise leave it.
6. Run your link check in scratch. No home path, account ID, secret, e-mail other than the existing student line.

Report contract: each changed line before and after, and anything you could not support. If a guard blocks a command, report it and do not rephrase it.
