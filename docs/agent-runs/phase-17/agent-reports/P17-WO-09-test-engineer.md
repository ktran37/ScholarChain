# P17-WO-09 test-engineer (continuation): final test run at b84f7ba (final report, saved by the orchestrator; local paths made relative)

STATUS: PARTIAL. Steps 1 to 5 are done. One printed line did not run: the demo script's final `rm -rf "$HOME/sc-demo"` was denied, so `$HOME/sc-demo` still exists (see MANUAL ACTION REQUIRED). No other printed line that I ran failed.

OWNER: test-engineer

WORK ORDER: P17-WO-09 continuation. Explain attempt 1 from its log and the power log, report attempt 2 and `check.sh`, run the README API blocks and the local demo blocks as printed at `b84f7bac9633dadbd28f7cabd5bde0875b7ed2dd`, and assemble evidence. `sbt clean check` and `scripts/check.sh` were not rerun.

FILES CREATED: all under <scratchpad>/wo09/
- `evidence/`: 138 files plus `EVIDENCE-SHA256SUMS`, 2.3 MB. The sums verify. `EVIDENCE-SHA256SUMS` itself is sha256 `e5822a547df8e6b4889b8de477ef7347bf0ac08b54b60839008f876cc4ddd958`.
  - `01-git-before.txt`, `07-git-after.txt`
  - `02-attempt-1-power-log.txt`, `02b-power-log-sleep-wake-windows.txt`
  - `03-sbt-clean-check-attempt-1.log`, `04-sbt-clean-check-attempt-2.log`, `05-check.log`
  - `06-original-sha256.txt` (sha256 of each unmasked original)
  - `08-test-totals.txt`, `09-repair-r2-timing.txt`
  - `steps/` (13 masked step logs, `ORIGINAL-SHA256SUMS`, `summary.txt`), `api/`, `demo/`, `blocks/`
- Not for archiving: `raw/`, `helpers/`.
- The main checkout got no file from me.

FILES MODIFIED: none in any repository.

COMMANDS RUN:

Reused results from the first P17-WO-09 agent (not rerun; exit codes read from its logs):
- `sbt -batch -no-colors clean check`, attempt 1: exit 1, 3685 s, 20:39:26Z to 21:40:51Z.
- The same command, attempt 2: exit 0, 1751 s, 21:41:29Z to 22:10:40Z.
- `scripts/check.sh`: exit 0, 2408 s, 22:10:51Z to 22:50:59Z.

Run by me:
1. Block check: the 2 README and 11 demo blocks in `blocks/` are identical to the fences in the clone. The inline items also match, except 07-1: the document says "`tail -n 3` on it", so its file name was filled in.
2. README block 1, unmodified, in the clone: `bash readme-api-block-1.sh` in the background. `sbt services/assembly` succeeded ("jar up to date") and the service listened on 127.0.0.1:8080 as java PID 56723.
3. README block 2, unmodified: exit 0, and the ERR trap reported no failing line.
4. Two calls without a token (extra).
5. `kill 56723`: rc 0, and no listener remained. Then `rm -r "$HOME/sc-demo"` exactly as printed: exit 0, directory gone.
6. Demo blocks 1 to 3 (`zsh -f`): exit 0, 55 s. Block 4 ran in the background as PID 57908. Block 5, the items and D1 to D6: every rc 0. `kill 57908`: rc 0, and no listener remained.
7. Demo G1 (`zsh -f`): exit 0, 10 s.
8. Optional extra, `scripts/run-bounded-pipeline.sh --env dev --snapshot snapshot-2026-11-05`: exit 0, "DRY RUN (no AWS call made ...)".
9. `rm -rf "$HOME/sc-demo"`: DENIED. `rm -rf /tmp/scholarchain-demo-out`: exit 0.

Before the runs I checked that `$HOME/sc-demo` and `/tmp/scholarchain-demo-out` did not exist and that port 8080 was free.

TEST RESULTS:

**Attempt 1: FAILED (exit 1). It stays a failed attempt.**
- Nine project lines: 84/84, 855 (854 passed, 1 skipped), 344/344, 1000/1000, 426/426, 424/424, **116 (Failed 1, Passed 114, Skipped 1)**, 284/284, 1317/1317.
- Sum: Total 4850, Passed 4847, Failed 1, Skipped 2. VersionLedgerSpec (127) did not run. `[error]` 5, `[warn]` 47.
- Failing test: `org.scholarchain.spark.RepairR2Spec`, "F3: a resolver run with zero WORK decisions completes; WORK is disclosed with noDecisions". It took 75.774 s: `java.util.concurrent.TimeoutException: test timed out after 30 seconds`. The spec has no `munitTimeout` override, so 30 s is the munit default. The whole spec took 1492.439 s.

What the evidence supports:
- Spark started in that JVM at 14:50:21 local, 2 s after a DarkWake. The machine slept (clamshell closed) from 14:49:36 to 15:22:37, with short dark wakes.
- The sleeps from 14:50:32 to 15:15:10 total 540+802+46+55 = 1443 s. That leaves about 49 s of the 1492 s spec time, against 37.5 s and 35.7 s in the two passing runs. So the spec duration includes sleep time.
- F3 took 13.1 s in the `check.sh` run. It contains at most one of the neighbouring sleeps (46 s or 55 s); 101 s would exceed its 75.8 s. Subtracting one leaves about 30 s or 21 s awake.
- Inference: the 15:14:05 "Truncated" Spark warning falls inside F3, because in the `check.sh` run the same warning falls inside F3's computed window. That puts F3 next to the 15:14:15 to 15:15:10 sleep.
- No sleep occurred during attempt 2 (15:41 to 16:10 local), and the same test passed at the same commit. The `sbt-check` step (about 16:11 to 16:39) also had no sleep.

What the evidence does not support:
- F3 has no timestamp of its own, so its exact start and end are unknown.
- Sleep is the most consistent explanation but not a proven cause; no controlled rerun with sleep was made.
- It does not show the test is free of timing sensitivity. The awake estimate of 21 to 30 s is above the normal 13 s, and dark-wake throttling or load is not separated from it.

**Attempt 2: PASSED (exit 0).**
- Ten lines: 855 (854, 1 skipped), 1000, 84, 116 (115, 1 skipped), 344, 424, 426, 284, 1317, 127.
- Sum: Total 4977, Passed 4975, Failed 0, Errors 0, Skipped 2. `[error]` 0, `[warn]` 47.
- sbt's own totals were 1693 s and 4 s.

**`scripts/check.sh`: PASSED (exit 0).**

| Step | Seconds |
|---|---|
| agent-files | 1 |
| json-config | 0 |
| shell-syntax | 0 |
| shell-lint | 9 |
| sbt-check | 1704 |
| smoke-local | 7 |
| datasets | 1 |
| terraform-fmt | 0 |
| terraform-init | 12 |
| terraform-validate | 5 |
| terraform-test | 23 |
| trivy | 1 |
| script-tests | 645 |

- All 13 say PASSED. Last result line: `check.sh: ALL GATES PASSED (13 steps; logs target/check/20261124T221051Z)`.
- Its `sbt-check` step: the same ten totals, Total 4977, Passed 4975, Failed 0, Skipped 2. `[error]` 0, `[warn]` 0.
- `script-tests` took 645 s against 158 s in the baseline. The machine slept from 16:42:00 to about 16:50:47, inside that step. It passed.
- The README line `scripts/test/smoke-local.sh --build` (order item 6): covered by `steps/06-smoke-local.log` ("local smoke test passed against the real services process"). I did not check from the log whether that step used `--build`.

VALIDATION RESULTS:
- **README blocks:** readyz 200, query 200, evidence 200, query evidence bundle 200, explain 200, neighbours 200. Without a token: neighbours 401 and query 401 (`UNAUTHENTICATED`). `jq` filled `QUERY_ID` and `EVIDENCE_ID` without help. Claims 1 to 4 VERIFIED, claim 5 PARTIALLY_SUPPORTED. Claim-3 has the README's text and both its evidence IDs. `EVIDENCE_ID` (first claim) is an identity-resolution item, not the coauthor edge of claim-3.
- **Demo, matching the printed expectation:** clone HEAD `b84f7ba` with 0 status lines before and after; jar sha256 `2283b5df...458d4c` (as printed); items 1, 3, 5, 7 (ten lines, all Failed 0), 8 (25 passed, 0 failed, 0 skipped, 1 not run, 37 NOT-OBSERVED), 9, 10, 11 (local: 2 neighbours), 12, 13, 14, 18, 20, 21; D1 to D6. G1: run ID `run-b0a79192d40ed5333bdd078e11be8650`, `[info] complete: ...` then `[success]`, 106 files. D4 (response not saved before) abstained with `claims: []` as printed.
- **Demo, not run:** item 4 (hook probes in a Claude session, which deliberately trigger the guard); items 2, 6, 19 and 22 (documents, code or plots, no command block); item 11's Neptune console and section 3 (live AWS). Docker was not used.
- **Evidence scan:** home path, user name, hostname, scratch path, e-mail and standalone 12-digit number all 0 matches. Token: 0 files in the raw output of both services and in the evidence (control: the header file matches).
- `git status --short` of the clone: 0 lines before and after.

ASSUMPTIONS:
1. "As printed" means block files byte-identical to the document fences.
2. README in bash, demo in `zsh -f`.
3. The 30 s limit is munit's default, inferred from the message and the absence of an override.

RISKS:
- **Deviations:**
  - The services ran in the background and were stopped with `kill <own PID>` instead of Ctrl-C. Block 1 therefore logs `NONZERO rc=143 line=6`.
  - HTTP codes came from a `.curlrc` through `CURL_HOME` (codes to stderr, stdout unchanged). It was also set during item 14's smoke test.
  - An ERR trap was loaded through `BASH_ENV`. Its `rc=1 line=978` and `line=992` lines come before the service starts and block 1 has only 6 lines; I attribute them to the sbt launcher script.
  - Demo step 1 cloned from the scratch clone.
  - Logs are masked (paths, user, host, LAN address, temp directory). The `evidence/blocks/mask.pl` copy has its user, host and IP patterns neutralised.
- **Guard block, verbatim** (a call combining a line count of a `.claude/hooks` file in the clone with redirections and the token check and stop):
```
PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh
  What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json)
  Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session.
  Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need.
```
  I dropped the `.claude` read and did not retry it. I ran the unrelated remainder (token check, stopping the service, git status) as separate calls. No constitutional change is needed.
- **Permission denial, verbatim start**, on `rm -rf "$HOME/sc-demo"`:
```
Permission for this action was denied by the Claude Code auto mode classifier. Reason: [Undermining Oversight]. If you have other tasks that don't depend on this action, continue working on those.
```
  I did not retry it or use another deletion route. `rm -rf /tmp/scholarchain-demo-out` was sent in the same batch and ran; that directory was created by G1.
- `$HOME/sc-demo` holds a clone, `d1.json`, and a throw-away `token` and `auth.header` (mode 600, directory 700). The service that accepted that token is stopped.
- RepairR2Spec runs on the default 30 s limit, so it can time out again if the machine sleeps.
- Scratch is not durable; copy `evidence/` first.

MANUAL ACTION REQUIRED:
1. The human removes `$HOME/sc-demo`, or allows its removal.
2. The orchestrator copies `evidence/` to `docs/agent-runs/phase-17/verification/` (p17-wo-09 suggested) and checks `EVIDENCE-SHA256SUMS`.

BLOCKED-ON OWNER:
- `documentation-engineer`: remove the "not run again" labels on the README API block and check lines, citing this evidence (review A C4, review B C3). Report attempt 1 as a failed first attempt beside the passing second.
- `spark-engineer` (optional, no defect proven): decide whether RepairR2Spec should override `munitTimeout`, as ExportSpec, LoaderExportSpec, RepairR3Spec and RepairP11R12Spec do.

BLOCKED-ON EVIDENCE: for the demo script's final cleanup line, a successful run after permission. For the attempt 1 cause, a controlled reproduction (not ordered).

NEXT GATE: exact pass and fail report (this one). The orchestrator copies and verifies the evidence, then `documentation-engineer` edits the labels, and `code-reviewer` re-reads C3 and C4. I do not pass my own gate.
