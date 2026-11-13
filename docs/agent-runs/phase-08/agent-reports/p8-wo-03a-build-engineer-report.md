# P8-WO-03a build-engineer final report

Saved by the orchestrator on 2026-11-12 from the agent's hand-back. Evidence copies: `../verification/p8-wo-03a/` (from `target/p8-wo-03a/`).

Summary: the test-scope edge `tests/adversarial -> rag` is added and the build contract spec now pins it. The full `sbt check` passed (EXIT=0). rag's compile and test classpaths do not contain storage.

```text
STATUS: DONE
OWNER: build-engineer
WORK ORDER: P8-WO-03a. Add `rag % "compile->compile;test->test"` to the `adversarial` project's dependsOn, documented in the build.sbt module-graph header like the Phase 7 storage edge. Extend the build contract checks to pin the new edge and to keep proving that no production module depends on storage and that rag does not depend on storage. Verify with adversarial/Test/compile, a full `sbt check`, and classpath evidence.
FILES CREATED:
- target/p8-wo-03a/adversarial-test-compile.log, classpath.log, sbt-check.log (build output)
FILES MODIFIED:
- build.sbt: header comment lists `rag` on the adversarial line and cites docs/agent-runs/phase-08/run-status.md, section "Module-graph decision: tests/adversarial -> rag (test scope)"; adversarial `dependsOn` gains `rag % "compile->compile;test->test"`; no production project's `dependsOn` changed.
- project/src/test/scala/VersionLedgerSpec.scala: `expectedEdges("adversarial")` includes "rag" (comment cites the approval). New helpers `productionModules`, `reachable` (transitive dependsOn closure, stops on cycles), `ragEdgeProblems` (only services and adversarial may depend on rag; adversarial's rag entry must be exactly `rag % "compile->compile;test->test"`; no production module other than storage itself may reach storage, directly or transitively). The existing adversarial-block test also asserts the rag edge. 5 new tests: positive (rag and services do not reach storage; adversarial reaches rag); negative: unscoped or `test->test`-only rag edge rejected; removing the adversarial rag edge rejected; rag -> storage directly and via a mutated storageApi -> storage edge rejected; sparkAnalytics -> rag rejected. Existing storage-edge tests unchanged and passing.
COMMANDS RUN:
1. `sbt -batch adversarial/Test/compile` (log adversarial-test-compile.log): exit 0
2. `sbt -batch "show rag/internalDependencyClasspath" "show rag/Test/internalDependencyClasspath" "show adversarial/Test/internalDependencyClasspath" "show rag/Compile/fullClasspath"` (log classpath.log): exit 0
3. `sbt -batch check` in the background (log sbt-check.log, EXIT appended): EXIT=0
4. Read-only grep, sed, awk, git diff, git show HEAD:project/src/test/scala/VersionLedgerSpec.scala | grep -c, and a python3 line-wrap edit of VersionLedgerSpec.scala: all exit 0
TEST RESULTS:
- adversarial/Test/compile: `[success] Total time: 2 s, completed Nov 12, 2026, 9:42:47 PM`
- Full `sbt -batch check`, real tail (ANSI stripped):
  [info] Passed: Total 163, Failed 0, Errors 0, Passed 163
  [info] Passed: Total 25, Failed 0, Errors 0, Passed 25
  [info] Passed: Total 867, Failed 0, Errors 0, Passed 867
  [info] Passed: Total 682, Failed 0, Errors 0, Passed 681, Skipped 1
  [info] Passed: Total 62, Failed 0, Errors 0, Passed 62
  [info] Passed: Total 88, Failed 0, Errors 0, Passed 88
  [info] Passed: Total 292, Failed 0, Errors 0, Passed 292
  [info] Passed: Total 969, Failed 0, Errors 0, Passed 969
  [success] Total time: 941 s (0:15:41.0), completed Nov 12, 2026, 9:58:46 PM
  Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total 0.152s
  [info] Passed: Total 93, Failed 0, Errors 0, Passed 93
  [success] Total time: 3 s, completed Nov 12, 2026, 9:58:49 PM
  [info] Recorded passing gate: (the test marker under .claude/)
  EXIT=0
- 0 `[error]` lines. VersionLedgerSpec 93 tests (88 at HEAD + 5 new). Formatter steps ran first and passed.
VALIDATION RESULTS:
- `rag/internalDependencyClasspath`: core, storage-api classes; no modules/storage. `rag/Test/internalDependencyClasspath`: rag, core, storage-api; no modules/storage. `rag/Compile/fullClasspath`: rag, core, storage-api, scala3-library, log4j-core, log4j-slf4j2-impl, log4j-api, slf4j-api, upickle, ujson, upack, upickle-implicits, upickle-core, geny, config, scala-library 2.13; no modules/storage, no new library. `adversarial/Test/internalDependencyClasspath` now contains rag test-classes and classes alongside core, hadoop, entity-resolution, spark, storage, storage-api.
- Every new line at most 100 columns (one older 103-column string literal at VersionLedgerSpec.scala:1147 untouched). No new coordinate, plugin or version constant; project/Versions.scala and project/Dependencies.scala unchanged.
ASSUMPTIONS:
1. The rag edge uses exactly the storage edge's scope string; any other scope fails the spec.
2. "No production module depends on storage" is checked transitively; production = every project except adversarial; storage itself excluded.
3. The approval in docs/agent-runs/phase-08/run-status.md ("Yes, test scope only (Recommended)", 2026-11-12) is the authority; code-reviewer reviews, the human confirms at the Phase 8 gate.
RISKS:
- Module-graph change (test-only adversarial project reaches rag compile and test classes); needs human confirmation at the Phase 8 gate. No production edge changed.
- The Stop hook reported "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: build.sbt project/src/test/scala/VersionLedgerSpec.scala" while the gate ran; the passing gate then wrote the marker itself. Marker not edited by hand.
- The check ran on the combined working tree with other agents' uncommitted Phase 8 changes.
MANUAL ACTION REQUIRED: The human confirms the `tests/adversarial -> rag` (test scope) edge at the Phase 8 gate.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer verdict on build.sbt and VersionLedgerSpec.scala, then the human's Phase 8 gate confirmation of the edge.
```

Orchestrator note: the marker path in the "Recorded passing gate" line is abbreviated here; the exact line is in `../verification/p8-wo-03a/sbt-check.log`.
