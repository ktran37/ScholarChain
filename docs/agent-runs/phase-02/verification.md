# Phase 02 verification

Deterministic command output for the Phase 02 build skeleton. Assembled by the orchestrator from terminal output. Not a human decision.

Repository state: working tree had uncommitted edits to `docs/agents.md` and `docs/agent-runs/phase-02/ratification.md` at the time of the run. Build files are from commit `e745c6b` and follow-ups through `315f423`.

## 1. `sbt Test/compile` (run by the human, Kim Ngan Tran, 3 Nov 2026)

```text
[info] welcome to sbt 1.12.15 (Homebrew Java 17.0.20.1)
[info] loading settings for project scholarchain1-build from plugins.sbt...
[info] loading project definition from /Users/ktran/Documents/GitHub/ScholarChain1/project
[info] loading settings for project root from build.sbt...
[info] set current project to scholarchain (in build file:/Users/ktran/Documents/GitHub/ScholarChain1/)
[success] Total time: 1 s, completed Nov 3, 2026, 4:33:03 PM
```

Result: PASS.

## 2. `sbt check` (run by the orchestrator, 3 Nov 2026, about 4:33:16 PM)

```text
[info] welcome to sbt 1.12.15 (Homebrew Java 17.0.20.1)
[info] loading settings for project scholarchain1-build from plugins.sbt...
[info] loading project definition from /Users/ktran/Documents/GitHub/ScholarChain1/project
[info] loading settings for project root from build.sbt...
[info] set current project to scholarchain (in build file:/Users/ktran/Documents/GitHub/ScholarChain1/)
[success] Total time: 0 s, completed Nov 3, 2026, 4:33:16 PM
[info] scalafmt: Checking 2 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
[info] scalafmt: Checking 2 Scala sources (/Users/ktran/Documents/GitHub/ScholarChain1)...
[success] Total time: 1 s, completed Nov 3, 2026, 4:33:17 PM
[success] Total time: 1 s, completed Nov 3, 2026, 4:33:18 PM
[success] Total time: 0 s, completed Nov 3, 2026, 4:33:18 PM
[info] welcome to sbt 1.12.15 (Homebrew Java 17.0.20.1)
[info] loading settings for project project from plugins.sbt...
[info] loading project definition from /Users/ktran/Documents/GitHub/ScholarChain1/project
Test run VersionLedgerSpec started
VersionLedgerSpec: finished 0.071s
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 33 total 0.079s
[info] Passed: Total 33, Failed 0, Errors 0, Passed 33
[success] Total time: 1 s, completed Nov 3, 2026, 4:33:19 PM
[info] welcome to sbt 1.12.15 (Homebrew Java 17.0.20.1)
[info] loading settings for project scholarchain1-build from plugins.sbt...
[info] loading project definition from /Users/ktran/Documents/GitHub/ScholarChain1/project
[info] loading settings for project root from build.sbt...
[info] set current project to scholarchain (in build file:/Users/ktran/Documents/GitHub/ScholarChain1/)
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```

Result: PASS. Format check passed, `VersionLedgerSpec` 33 of 33, marker recorded.

Note: scalafmt reported 2 Scala sources; the run did not list which files. The module source roots contain only `.gitkeep` files in this commit, so no application-module tests are exercised by this run.

## 3. `sbt check` on the final tree (run by the orchestrator, 3 Nov 2026, 8:57:53 PM)

This run supersedes section 2 as the current result. Its log tail, as observed by the orchestrator:

```text
[success] Total time: 1 s, completed Nov 3, 2026, 8:57:53 PM
...
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 67 total 0.125s
[info] Passed: Total 67, Failed 0, Errors 0, Passed 67
[success] Total time: 1 s, completed Nov 3, 2026, 8:57:53 PM
...
[info] Recorded passing gate: /Users/ktran/Documents/GitHub/ScholarChain1/.claude/.last-test-run
```

Result: PASS. 67 of 67 meta-build tests, marker recorded. The full run log is in the build-engineer's scratchpad, not in this folder; the head of the output was not captured by the orchestrator.

The 67 tests are all in `project/src/test/scala/VersionLedgerSpec.scala`. The module source roots contain no test sources yet, so the module test steps report success with no counts.

## 3a. `sbt check` on the tree after the last round (orchestrator run, 3 Nov 2026, 9:44 PM and 9:49 PM)

- 9:44 PM run: exit 0, 71 of 71, "Recorded passing gate" line present.
- Build-engineer's last round (9:49 PM, its log): 76 of 76, passing gate recorded, with its full output in its report.
- Orchestrator re-run after that round (about 9:52 PM): exit 0, `Passed: Total 76, Failed 0, Errors 0, Passed 76`, "Recorded passing gate" line present.
- Line length (awk, > 100 columns) over `build.sbt`, `project/ImageReference.scala`, `project/src/test/scala/VersionLedgerSpec.scala`: no lines.
- Byte check: the spec file does not begin with a byte-order mark; the two U+FEFF literals in the spec are the BOM strip and its test.
- Committed HEAD spec has no `dockerProblems` rule (grep count 0). The Dockerfile rules are uncommitted.

## 4. Final evidence (current; supersedes sections 2, 3, and 3a)

Logs are in `docs/agent-runs/phase-02/evidence/`. They were captured by the build-engineer into `project/target/format-evidence/` (its own territory) and copied here unchanged by the orchestrator. Each log records the command, the sha256 before the misformat, the misformat applied, the full sbt output, `EXIT`, the sha256 after restore, and `RESTORED_IDENTICAL`:
- `format-scalafmtCheckAll-ImageReference-misformat.log`: `EXIT=0`, `RESTORED_IDENTICAL=yes`. Reported success; did not report the file.
- `format-scalafmtSbtCheck-ImageReference-misformat.log`: `EXIT=1`, `RESTORED_IDENTICAL=yes`. Reported `project/ImageReference.scala` as not formatted.
- `format-scalafmtCheckAll-nested-misformat.log`: `EXIT=0`, `RESTORED_IDENTICAL=yes`. Reported success; did not report the file.
- `format-scalafmtSbtCheck-nested-misformat.log`: `EXIT=1`, `RESTORED_IDENTICAL=yes`. Reported `project/src/test/scala/VersionLedgerSpec.scala` as not formatted.

The orchestrator confirmed the current sha256 of both files after the copy: `project/ImageReference.scala` 77575b4d…, `project/src/test/scala/VersionLedgerSpec.scala` eb45791c…, matching the logs' before and after values.

Final gate run: `sbt-check-final-tree.log` (orchestrator, 3 Nov 2026, about 10:24 PM, exit code captured): `Passed: Total 76, Failed 0, Errors 0, Passed 76`, "Recorded passing gate", `EXIT=0`. This is the current result.

Line length: `line-length-scan.log` (orchestrator, awk over the three build sources, maxColumn 100): no lines listed, so no line is over 100 columns.

## 5. Status

- `code-reviewer` final verdict: **APPROVE**, no conditions (recorded in `review.md`).
- Human gate: pending, written by the human in `human-gate.md`.
- Accepted commit hash: pending, written to `commit.txt` after commit. The `evidence/` folder is untracked and must be committed with the phase.
