# P11-WO-01 build-engineer report

Saved by the orchestrator from the agent's final report (2026-11-15). Evidence copies: `../verification/p11-wo-01/` (`sbt-check.log`, `diff.patch`, `SHA256SUMS`).

```text
STATUS: DONE
OWNER: build-engineer
WORK ORDER: P11-WO-01. Add `services % "compile->compile;test->test"` to the `adversarial` project's dependsOn in build.sbt, after `rag`. Update the module-graph comment and add the approval sentence. Make the minimal build-contract spec update if one is needed. Run `sbt check` once.

FILES CREATED:
- target/p11-wo-01/sbt-check.log (gate log, 2332 lines)

FILES MODIFIED:
- build.sbt
- project/src/test/scala/VersionLedgerSpec.scala (the build contract spec, in my territory under project/src/test/**). It needed a change because it checks the exact adversarial edge set.

What the spec checks, and what I changed in it:
- `expectedEdges` in VersionLedgerSpec.scala (around line 442) pins every module's exact dependsOn set. The test "the module graph matches the expected edges" compares build.sbt against it, so it would have failed. I added "services" to the adversarial set and extended the approval comment there with the phase-11 citation. This was the required change.
- The test "adversarial tests are aggregated with test helpers..." (around line 1066) checks each adversarial edge's `compile->compile;test->test` scope by `block.contains(...)`. I added one line: `assert(block.contains("services % \"compile->compile;test->test\""))`. This is not strictly required. Without it, an unscoped services edge would still pass the edge-set check. I'm noting it as a small hardening.
- Checked and unchanged: `ragEdgeProblems` requires the modules on rag to be exactly {services, adversarial}, which still holds. `storageEdgeProblems` requires only adversarial to reach storage, which still holds: services reaches only core, rag and storageApi. The storage-edge and rag-edge removal mutations still find their strings and still pass.

git diff --stat:
 build.sbt                                      | 9 +++++++--
 project/src/test/scala/VersionLedgerSpec.scala | 8 ++++++--
 2 files changed, 13 insertions(+), 4 deletions(-)

(full diff: ../verification/p11-wo-01/diff.patch)

COMMANDS RUN:
- `git rev-parse --short HEAD` and a grep of the approval section in docs/agent-runs/phase-11/run-status.md: exit 0. HEAD was 134f8a3.
- greps of VersionLedgerSpec.scala for edge checks: exit 0.
- `awk` scan of build.sbt for lines over 100 columns: exit 0, none found.
- `which scalafmt coursier cs`: exit 1, none installed, so formatting was left to the gate.
- `mkdir -p target/p11-wo-01 && sbt -batch check > target/p11-wo-01/sbt-check.log 2>&1; echo "EXIT=$?"`: printed EXIT=0. Run once (about 16 min).
- `grep`/`tail` summaries of the log: exit 0.
- `git status --short`, `git diff --stat`, `git diff build.sbt`: exit 0.

TEST RESULTS: `sbt -batch check`, one run, exit 0. The log has 0 `[error]` lines and 0 `BindException`, so no rerun was needed. Tail of the real output (ANSI codes stripped):
[info] Passed: Total 886, Failed 0, Errors 0, Passed 886
[info] Passed: Total 43, Failed 0, Errors 0, Passed 43
[info] Passed: Total 267, Failed 0, Errors 0, Passed 267
[info] Passed: Total 88, Failed 0, Errors 0, Passed 88
[info] Passed: Total 168, Failed 0, Errors 0, Passed 168
[info] Passed: Total 118, Failed 0, Errors 0, Passed 118
[info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
[info] Passed: Total 292, Failed 0, Errors 0, Passed 292
[info] Passed: Total 1176, Failed 0, Errors 0, Passed 1176
[success] Total time: 958 s (0:15:58.0), completed Nov 15, 2026, 6:31:09 PM
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total 0.158s
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
[info] Recorded passing gate: .claude/.last-test-run
The marker line was written by the gate's own `markTestRunRecord` command. I did not touch `.claude/`.

VALIDATION RESULTS:
- Formatter: scalafmtCheckAll and scalafmtSbtCheck both passed inside the gate.
- Test/compile passed. The adversarial project compiled with the new services edge.
- Module graph checks in VersionLedgerSpec (93 tests) passed: exact edge set, no chained dependsOn, rag/storage reachability, adversarial unpublished.
- sbt loaded the build, which means no cycle.
- Resulting graph: core -> nothing; hadoop, entityResolution, sparkAnalytics, storageApi -> core; storage -> core, storageApi; rag -> core, storageApi; services -> core, rag; adversarial (test-only, publish / skip := true) -> core, hadoop, entityResolution, sparkAnalytics, storage, rag, services, all with "compile->compile;test->test".
- No new library, no version change, and no other project's settings changed.

ASSUMPTIONS:
1. The human approval in docs/agent-runs/phase-11/run-status.md, section "Module-graph decision: tests/adversarial -> services (test scope)" (answer "Yes, add services edge", 2026-11-15), covers this edge with this scope. I read it before editing.
2. The work order allowed edits to project/src/test/** when a contract check needed them.
3. I mapped the nine module "Passed: Total" lines to modules by order only.

RISKS:
- Module-graph change (adversarial gains a services edge, test scope only); needs human review, which the cited approval provides. code-reviewer should confirm it.
- One scope assertion added to VersionLedgerSpec beyond the strictly required expectedEdges update.
- No hook or permission block was hit. The Stop hook fired while the gate was running; it cleared once the gate recorded its pass.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer verdict on build.sbt and VersionLedgerSpec.scala, then the human Phase 11 gate.
```

Orchestrator verification: `git diff --stat` and `git diff` re-read independently and match; `grep -E '^\[error\]'` on the log returns nothing; no `Failed [1-9]` line.
