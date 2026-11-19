I added `val awsSdk = "2.57.8"` to `project/Versions.scala`, and `sbt -batch check` passed (exit 0, 0 failures). The new artifact needs to exclude `apache5-client`, not `apache-client`. The `services` parent POM declares `apache5-client` and `netty-nio-client` at runtime scope, so an exclusion that names only `apache-client` would leave an Apache client on the classpath. This affects build-engineer's next step, B2.

STATUS: DONE
OWNER: dependency-updater
WORK ORDER: P13B-B1. Read and quote the eight `human-gate-library-awsSdk-*.md` records, add `val awsSdk = "2.57.8"` to `project/Versions.scala`, run the vulnerability review (Maven Central and OSV only), run `sbt -batch check` once, and write `reports/dependency-updates/aws-sdk-2.57.8.md`.
FILES CREATED: /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8.md
FILES MODIFIED: /Users/ktran/Downloads/cs441/ScholarChain/project/Versions.scala (3 lines added after `typesafeConfig`: a blank line, a 98-column scaladoc, and `val awsSdk = "2.57.8"`. `git diff --stat` shows only this file changed. No other constant and no other `project/` file touched.)
COMMANDS RUN:
- `cat .scalafmt.conf`: exit 0 (maxColumn = 100)
- `curl` POMs at 2.57.8 for s3, dynamodb, s3vectors, neptunedata, sqs, url-connection-client, bedrockruntime, and the parent `services`: each exit 0, HTTP 200
- `curl` s3 `maven-metadata.xml`: exit 0, HTTP 200 (latest and release are 2.59.3)
- `grep` of the saved metadata output (path under `~/.claude/`): blocked by the guard, see RISKS
- `curl` OSV querybatch for the 7 artifacts: HTTP 200, all results `{}`
- `curl` OSV querybatch for 23 SDK core modules: HTTP 200, all results `{}`
- `curl` OSV querybatch positive control (log4j-core 2.14.1): HTTP 200, 8 GHSA ids returned, so the endpoint does report Maven advisories
- `sbt -batch check`: exit 0. The harness moved it to the background after 180 s; it was one run with no second copy.
- Read-only progress checks while it ran (`tail`, `grep`, `wc`, `pgrep`, `date`), all exit 0; `git diff --stat`: exit 0
- I named no secretsmanager artifact in any Bash command and made no AWS, Anthropic or Voyage call.
TEST RESULTS: `sbt -batch check`, 23:31 to 23:56 CST, exit code 0. Real lines:
```
[info] scalafmt: Checking 4 Scala sources ...
[info] scalafmt: Checking 2 Scala sources ...
[info] Passed: Total 319, Failed 0, Errors 0, Passed 319
[info] Passed: Total 47, Failed 0, Errors 0, Passed 47
[info] Passed: Total 933, Failed 0, Errors 0, Passed 933
[info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1
[info] Passed: Total 299, Failed 0, Errors 0, Passed 299
[info] Passed: Total 145, Failed 0, Errors 0, Passed 145
[info] Passed: Total 101, Failed 0, Errors 0, Passed 101
[info] Passed: Total 209, Failed 0, Errors 0, Passed 209
[info] Passed: Total 1284, Failed 0, Errors 0, Passed 1284
[success] Total time: 1461 s (0:24:21.0), completed Nov 17, 2026, 11:56:06 PM
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93   (VersionLedgerSpec)
[info] Recorded passing gate: .../.claude/.last-test-run
[exited with code 0]
```
Module tests: 4123 total, 0 failed, 1 skipped (`QueueSplitSpec`, an entity-resolution test this change does not touch). `VersionLedgerSpec`: 93 of 93 passed. Both scalafmt checks passed.
Caveat: nothing references the constant until B2, so `sbt check` does not exercise it. The hand-written `ledger` map in `VersionLedgerSpec` does not see `awsSdk` yet.
VALIDATION RESULTS:
- All eight records exist at the exact path `docs/agent-runs/phase-13b/human-gate-library-awsSdk-<artifact>.md`. Each reads `Approved by: Kim Ngan Tran` and `Date: 2026-11-17`, and names `software.amazon.awssdk:<artifact>:2.57.8`, `Scope: Compile` and `Versions.awsSdk = "2.57.8"`. All eight are quoted in the report.
- The constant equals every record's version and is an exact x.y.z.
- All 7 POMs I fetched: HTTP 200; licence Apache-2.0 from the header comment (no `<licenses>` element); OSV `{}`. For secretsmanager I quoted the evidence the orchestrator's web-fetch agent supplied (HTTP 200, Apache-2.0, OSV list page "No results"). That agent fetched it, not me.
- Default runtime dependencies come from the service POMs and the `services` parent. I queried OSV for the 23 modules left after B2's planned exclusions (`sdk-core`, `aws-core`, `auth`, the `http-auth*` modules, `regions`, `utils`, the protocol modules, `checksums*` and others); all `{}`.
- Not queried: `netty-nio-client`, `apache5-client`, `apache-client`, `eventstream` (not a default dependency of any approved artifact; it is test scope in s3), `aws-crt` (optional), and all third-party transitive dependencies.
- Not checked: NVD, GHSA directly, the full transitive closure, OWASP dependency-check, release notes.
ASSUMPTIONS:
1. The eight untracked record files are human-written. I rely on the guarded `human-gate*.md` name and the orchestrator's statement; I cannot verify authorship.
2. Release notes source: https://github.com/aws/aws-sdk-java-v2/blob/master/CHANGELOG.md. I did not fetch it, because the work order allows Maven Central and OSV only.
3. HTTP 200 on each 2.57.8 POM is enough to show the release exists on Maven Central.
RISKS:
- Guard block, verbatim, from a read-only grep on the saved metadata file under `~/.claude/projects/...`. I did not take that path further:
  "BLOCKED by .claude/hooks/guard-dangerous.sh / What: shell command that may modify a constitutional file (CLAUDE.md, docs/agents.md, .claude/**, .mcp.json) / Why: Only factory-engineer may change constitutional files, and every change needs human ratification and a fresh session. / Instead: Return BLOCKED-ON OWNER: factory-engineer with the exact change you need."
- The default Apache client is `apache5-client`, as described at the top.
- `s3-2.57.8.pom` declares `org.mockito:mockito-junit-jupiter` with no scope. Its effective scope comes from `bom-internal`, which I did not fetch, so it could reach compile scope. B2 should check the resolved classpath.
- I did not review the third-party transitive dependencies of the SDK core modules.
- The secretsmanager evidence is an OSV list page fetched by the orchestrator's agent, not an OSV API query.
- The Stop hook fired repeatedly while the backgrounded sbt run was in progress. I did not touch the marker; sbt recorded it at the end of the passing run.
- A wait loop (pid 85558) polling the marker was running that I did not start. It ran no sbt.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: build-engineer, for P13B-B2 (a follow-up, not a block on this order):
- Declare the eight coordinates in `project/Dependencies.scala` with `Versions.awsSdk`.
- Exclude `software.amazon.awssdk:netty-nio-client` and `software.amazon.awssdk:apache5-client` (and `apache-client` if any path brings it in).
- Add `awsSdk` to the `VersionLedgerSpec` ledger map in the same change.
- Check the resolved classpath for Mockito.
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review of the `project/Versions.scala` diff and the report, plus the human's vulnerability review, then P13B-B2 (build-engineer), which runs `sbt check`.
