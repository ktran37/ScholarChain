# Code review round 12b: P7-WO-04a (build-engineer test-scope edge adversarial -> storage)

Saved by the orchestrator on 2026-11-12 from the code-reviewer hand-back (no write tools). Condensed in layout only.

**VERDICT: APPROVE.** One edge `adversarial -> storage`; no production dependsOn change; rag and services cannot reach storage; new VersionLedgerSpec checks correct and each forbidden graph caught. 4 LOW, 1 INFO, none blocking. The human confirms the edge at the Phase 7 gate.

## Checks

1. Test-only edge matches approval: build.sbt:160 `storage % "compile->compile;test->test"`, same form as the Phase 6 edge (:159); `publish / skip := true` (:165); tests/adversarial has only run-adversarial.sh, src/test, target.
2. No production dependsOn changed: diff touches only lines 12-20 (comment) and 159-160; lines 135, 148, 175, 184, 191, 198, 205 unchanged.
3. rag -> core, storageApi (:198); services -> core, rag (:205); storageApi -> core (:184); root only aggregates (:306-316); packageJobs and dockerLocal do not involve adversarial (:343-344).
4. No library or version change (diff stat; Versions.scala and Dependencies.scala untouched; no AWS SDK jar on the classpath).
5. Spec checks correct (VersionLedgerSpec.scala:455, 458-490, 1032, 1139-1178): only adversarial depends on storage; exactly one entry, exactly `storage % "compile->compile;test->test"` (storageApi not confused); publish skip present; no tests/adversarial/src/main; `expectedEdges("adversarial")` includes storage.
6. Negatives: unscoped or "test->test" (:1148-1153); removed (:1155-1159); sparkAnalytics -> storage or services -> storage % Test (:1161-1171); publish skip removed (:1173-1178); existing rag/services/chained negatives (:1112, :1121, :1127); `mutate` asserts each "from" string is present (:620-623).
7. Module-graph comment accurate (build.sbt:12-20; classpath log lines 16-18).
8. Evidence diffs identical to the current `git diff`; sbt-check.log:1427-1434 Failed 0, `[success]` 8:34:25; :1438-1444 meta-build 88 tests (83 + 5), 0 failed; :1450 gate recorded; :1451 EXIT=0; run 1 format failure honestly recorded.

## Findings (none blocking)

1. **LOW.** "Test scope only" comes from the project being test-only (no src/main, unpublished), not from the mapping: `compile->compile` puts storage on adversarial's Compile classpath, and the spec rejects the narrower `"test->test"` (build.sbt:16; VersionLedgerSpec.scala:458-459, 1151-1152). No practical effect today. Owner: **human confirms at the Phase 7 gate**; build-engineer if a narrower form is wanted.
2. **LOW.** The src/main check has no negative test (VersionLedgerSpec.scala:486-487), and sbt's default `sourcesInBase` would compile a `.scala` file placed directly in tests/adversarial/ into Compile. Owner: build-engineer (optional hardening).
3. **LOW.** The publish check is text-only (:484); a later `publish / skip := false` in the block would pass. Owner: build-engineer (optional).
4. **LOW.** The fence reads `.dependsOn(...)` text only (:493-514, existing limitation); a classpath edge added another way (e.g. `internalDependencyClasspath ++= ...`, a `ProjectRef`) passes. Owner: build-engineer (record or accept).
5. **INFO.** No adversarial source referenced the storage fakes at review time; proven once test-engineer's tests compile.

Recorded by the orchestrator: findings 2-4 are optional build-fence hardening, not routed in Phase 7; finding 1 goes to the human gate.

## Block (verbatim; Read used instead, not rephrased)

"PreToolUse:Bash hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh / What: command not on the code-reviewer read-only allowlist: grep -n "Module-graph decision" -A 40 docs/agent-runs/phase-07/run-status.md / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. / Instead: Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner."
