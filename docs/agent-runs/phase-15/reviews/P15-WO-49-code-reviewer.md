# P15-WO-49 code-reviewer: loader failure events through the GatedLog (final report, condensed by the orchestrator)

STATUS: DONE. VERDICT: **APPROVE WITH CONDITIONS**. The code change and both tests are correct. The conditions are about labelling the evidence; no code needs to change.

## Correctness

- **The loader gets the gated log on every path.**
  - `execute` builds `gate = new GatedLog(log)` (`BatchMain.scala:619`) and always calls `family.run(config, parsed, p, gate, progress)` (`:654`).
  - So `loadEvents(log)` (`:812, 831-836`) is the gate on the normal, TIMEOUT, INTERNAL and NonFatal paths.
- **RunLoader is the only consumer of `LoadEvents`** (`RunLoader.scala:96, 104, 114`). Every branch of `failed()` calls `logFailure`. No other services file builds a RunLoader (by code reading of four files; the repository-wide search was blocked).
- **The "last line is ONE batch_run" contract holds** (`BatchMain.scala:334, 343-346`). On the normal path, events are written before `family.run` returns. A line written after `gate.close()` (`:684`) is dropped and counted (`:308-310`).
- **No other behaviour changed.** `LogSink.stderr` is `System.err.println(json)` (`Operations.scala:18`), the same as `LoadEvents.stderr`, so normal-path output is byte-identical.

## Findings

1. **LOW (condition C1): the fail-before and pass-after logs predate the final file text.** The pass-after run was 21:31:55Z to 21:32:11Z. BatchMain.scala was last changed at 21:32:36Z and BatchMainSpec.scala at 21:32:53Z, before `sbt check` started at 21:33:03Z (it recompiled 1 main and 1 test source). The sha256 values `cdd8967b…` and `70df3387…` are the texts `sbt check` tested, not the texts in the two short logs. By code reading, the final tests still fail at HEAD, with the same two failures the fail-before log records.
   - **Orchestrator annotation (closes C1):**
     - The edits after the pass-after run are, by the engineer's report, the `scalafmtOnly` reformatting of both files, line wrapping only: "Both files were reformatted by `scalafmtOnly`; the changes were line wrapping only", run after the format check failed.
     - The orchestrator did not diff the pre-format text, which was not kept.
     - The tested text is the one in `sbt-check-wo49.log` (BatchMainSpec 30/30).
2. **LOW (condition C2): the `wo49-fail-before.log` footer says `EXIT=0` (line 37), but sbt reported "Failed 2" and `TestsFailedException`.** The footer records another process's exit status, not sbt's.
   - **Orchestrator annotation (closes C2):** that footer is not cited as sbt's exit code. The fail-before result is the "Failed: Total 30, Failed 2" line. The capture method's exit value is unreliable for that log. The `sbt check` footer (`exit code: 0`) agrees with its own content.
3. **INFO: assumption 1 holds.** The `InterruptedException` branch (`:667-669`) and the `TimeoutException` branch (`:660-666`) both cancel, then go through `unfinished` (`stopFamily`, `shutdownNow`, `gate.close()`, the summary). No test sends a late event through the TIMEOUT branch itself, but that branch did not change.
4. **INFO: test 2 is unlikely to be flaky.** The gate is reached in about 0.5 s, and each interrupt is absorbed while the put is held. `droppedLines == 1` cannot race, because an already-recorded failure logs nothing.
5. **INFO: `HoldFailureStep` does not leak a thread for good.** It swallows interrupts without restoring the flag, so the daemon loader thread finishes about 0.5 s of work in the test's own World. Optional: restore the flag.
6. **INFO: cross-tree fixture read.** A closer precedent than DashboardEventsSpec is `tests/adversarial` P11StorageVersionSpec, which reads the same storage fixture. The fixture has been unchanged since `6ca2361`. Acceptable; no build declaration exists.
7. **INFO: no `CodeVersion` bump is needed.** Earlier Phase 15 wiring changes did not bump it, normal-path output is unchanged, and the event carries `ruleVersion storage-loader/13`.

## sbt check evidence

- Header: HEAD `50a41fd`, the two services files and the WO dirty, started 21:33:03Z. Footer: finished 21:59:03Z, exit code 0, `[success] Total time: 1551 s`.
- Nine module summaries, all Failed 0 (1000, 116, 84, 426, 825 with 1 skipped, 257, 399, 344, 1317); VersionLedgerSpec 127/127; "Recorded passing gate".
- Services grew by exactly 2 tests (255 to 257). BatchMainSpec 30/30, with both PROVENANCE lines (`dropped=0 exit=5` and `dropped=1 exit=8`).
- Source mtimes come before the start time.

## Guard blocks (quoted in the review, not worked around)

- Compound or escaping-command blocks on `git grep` and `git show | grep` patterns with `\|` or `\.`.
- "command not on the code-reviewer read-only allowlist" for `git grep -e ...` over several trees, and for `head -5` and `wc -l` on the sbt log.
