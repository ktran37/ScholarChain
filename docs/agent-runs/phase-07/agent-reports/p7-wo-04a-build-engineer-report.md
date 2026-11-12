# P7-WO-04a build-engineer final report (test-scope edge adversarial -> storage)

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Orchestrator checks:
- Logs copied from `project/target/p7-wo-04a/` to `verification/p7-wo-04a/`, plus `build.sbt.diff` and `VersionLedgerSpec.scala.diff` (git diff of the two changed files).
- `sbt-check.log`: 0 lines starting `[error]`; `[success] Total time: 871 s ... 8:34:25 AM`; `Recorded passing gate`; `EXIT=0`; no Scala file newer than the log.
- `git diff --stat`: only build.sbt (15 lines) and project/src/test/scala/VersionLedgerSpec.scala (82 lines) changed; no project/Versions.scala or project/Dependencies.scala change; no library declared.
- Human approval: run-status.md, "Module-graph decision: tests/adversarial -> storage (test scope)" ("yes, test scope only"); the human confirms it at the Phase 7 gate.

```text
STATUS: DONE
OWNER: build-engineer
WORK ORDER: P7-WO-04a. Add only the human-approved test-scope edge tests/adversarial -> storage in build.sbt with its approval reference; extend the build contract test to check the edge, its scope, and that rag and services do not depend on storage; verify adversarial test sources can see the storage test fakes. No SDK coordinates, no production dependsOn change.

FILES CREATED (build output logs under target/): project/target/p7-wo-04a/adversarial-test-compile.log; sbt-check-run1-fmt-fail.log (first gate run, failed formatting, kept as evidence); sbt-check.log (final, EXIT=0).

FILES MODIFIED:
- build.sbt: `storage % "compile->compile;test->test"` added as the last entry of adversarial's `.dependsOn(...)`; no other dependsOn changed. Module-graph comment lists `adversarial -> core, hadoop, entityResolution, sparkAnalytics, storage`, cites the human approval (2026-11-12, docs/agent-runs/phase-07/run-status.md "Module-graph decision: tests/adversarial -> storage (test scope)"), notes storageApi reaches adversarial through storage and no production module depends on storage.
- project/src/test/scala/VersionLedgerSpec.scala (83 -> 88 tests): `expectedEdges("adversarial")` includes "storage" (approval reference in a comment), so `checkEdges` requires it; new helpers `testHelperScope`, `edgeEntries`, `storageEdgeProblems` (problem if any module other than adversarial depends on storage; adversarial does not depend on storage exactly once as `storage % "compile->compile;test->test"`; the adversarial block lacks `publish / skip := true`; tests/adversarial/src/main exists); the adversarial-aggregation test also asserts the storage scope string; new positive test "storage is reached only by the test-only adversarial project, with test-helper scope" (also asserts rag and services do not depend on storage); new negative tests (edge unscoped; edge as "test->test"; edge removed, rejected by storageEdgeProblems and checkEdges; sparkAnalytics -> storage; services -> storage % Test; `publish / skip := true` removed). Existing rag -> storage and services -> storage negatives unchanged and passing.

COMMANDS RUN:
1. sbt -batch adversarial/Test/compile "show adversarial/Test/dependencyClasspath" > .../adversarial-test-compile.log: EXIT=0, 0 [error]
2. sbt -batch check (background): EXIT=1, scalafmtSbtCheck "[warn] scalafmt: .../VersionLedgerSpec.scala isn't formatted properly!" "[error] scalafmt: 1 files must be formatted" (a 101-column line); fixed with Edit; log kept as sbt-check-run1-fmt-fail.log
3. sbt -batch scalafmtSbtCheck scalafmtCheckAll: both [success]
4. sbt -batch check (background) > .../sbt-check.log: EXIT=0
5. read-only git diff, grep, awk, ls and polling loops: exit 0

TEST RESULTS (final sbt-check.log, 0 [error]):
- [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
- [info] Passed: Total 17, Failed 0, Errors 0, Passed 17
- [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
- [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
- [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
- [info] Passed: Total 130, Failed 0, Errors 0, Passed 130
- [info] Passed: Total 912, Failed 0, Errors 0, Passed 912
- [success] Total time: 871 s (0:14:31.0), completed Nov 12, 2026, 8:34:25 AM
- meta-build: "Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 88 total"; [success] Total time: 3 s, completed Nov 12, 2026, 8:34:28 AM
- [info] Recorded passing gate: .../.claude/.last-test-run
- EXIT=0

VALIDATION RESULTS: formatter checks are the first two gateCommands and passed in the final run (run 2 shows scalafmtSbtCheck failing the gate). Storage fakes on the classpath: `show adversarial/Test/dependencyClasspath` lists modules/storage/target/scala-3.3.9/test-classes, modules/storage/target/scala-3.3.9/classes and modules/storage-api/target/scala-3.3.9/classes; .../test-classes/org/scholarchain/storage/fake/InMemoryKeyValueStore.class exists; no adversarial source references it yet (no compiled reference proven). Graph: core -> nothing; hadoop, entityResolution, sparkAnalytics, storageApi -> core; storage -> core, storageApi; rag -> core, storageApi; services -> core, rag; adversarial (test-only, unpublished) -> core, hadoop, entityResolution, sparkAnalytics, storage, each "compile->compile;test->test"; no cycles.

ASSUMPTIONS:
1. No explicit storageApi edge (storageApi main classes come through storage; storageApi's test tree holds only StorageApiSpec).
2. "compile->compile;test->test" counts as test scope because adversarial has no src/main and is not published (Phase 6 precedent); the new check rejects a tests/adversarial/src/main tree by design.
3. Approval = the human's words "yes, test scope only" in run-status.md (read, not edited).

RISKS: module-graph change needing human review (law 11): new edge adversarial -> storage (test-helper scope); no production edge changed. No hook or permission block (Stop hook message during the gate resolved by the passing check; marker never edited). Untracked storage trees not the agent's; the gate compiled the tree as it stood 08:19-08:34.

MANUAL ACTION REQUIRED: the human confirms the edge at the Phase 7 gate.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: the AWS SDK coordinates of P7-WO-04 are not done (no human-gate-library-awsSdk-*.md records); outside 04a.
NEXT GATE: code-reviewer verdict on the build.sbt and VersionLedgerSpec.scala diffs; human confirmation at the Phase 7 gate.
```
