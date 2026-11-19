VERDICT: APPROVE WITH CONDITIONS

P13B-B1 and P13B-B2 do what their work orders ask and stay inside their owners' territory. Each of the eight coordinates matches its own record. The classpath fence reads the real resolved Runtime classpaths and does not pass vacuously. The sbt check log matches the current working tree: every file in scope was last modified at or before 00:07:40, and the check ran from 00:08 to 00:31. Three conditions apply: R1-01 and R1-02 must be closed before the Part B commit or the B6 review, and R1-03 before the human signs off the vulnerability review. Nothing here blocks routing B3 to B6.

## Checklist results (work order items 1 to 7)

**1. Amendment A.**
- `Versions.awsSdk = "2.57.8"` (`project/Versions.scala:37`) is an exact x.y.z. It is the only change in that file (3 lines, 23:24).
- All eight records exist, are signed "Kim Ngan Tran", dated 2026-11-17, and say Compile and 2.57.8. I read each one with Read.
- Each coordinate matches its record's group, artifact, version, scope and Module line (`project/Dependencies.scala:39-94`, wiring at `build.sbt:215-234`):
  - storage gets s3, dynamodb, s3vectors, neptunedata, sqs, secretsmanager and url-connection-client.
  - rag gets bedrockruntime and url-connection-client. The url-connection-client record says "Module: storage, rag", so this is correct.
- There is no AWS coordinate in `build.sbt`, and no ninth artifact. `awsProblems` (`VersionLedgerSpec.scala:1298`) enforces this over `build.sbt` and `Dependencies.scala`; see R1-05 for the limit.
- The exclusions (netty-nio-client, apache5-client, apache-client) are on all eight coordinates.

**2. HTTP-client fence. It is real and not vacuous.**
- `httpClientFence` (`build.sbt:365-389`) reads `Runtime / managedClasspath` for all eight production modules. That is the same classpath the assembly ships.
- It is in `gateCommands` (`build.sbt:266`) and in `expectedGate` (`VersionLedgerSpec.scala:679`).
- The check log (`.../tasks/bi240mcpa.output` lines 11-35) shows the resolved lists:
  - storage: 50 modules; rag: 41; services: 51.
  - The five AWS-free modules: 13 each, with no `software.amazon.awssdk` artifact.
  - No `io.netty`, Apache client, httpcomponents or Mockito anywhere. Result: "httpClientFence: passed".
- Vacuous-pass cases:
  - An empty fenced classpath fails, because `url-connection-client` is required (`ClasspathFence.scala:46-48`).
  - A skipped module fails twice: once as "not checked" (`ClasspathFence.scala:66-67`) and once in the wiring test (`VersionLedgerSpec.scala:1488-1522`).
  - A renamed project fails to compile.
  - A new production module must be added to `moduleNames` (tied to `.aggregate` by `checkAggregate`). `awsFreeModules` is asserted equal to `productionModules -- fencedModules`, so a new module fails until it is fenced.
- The demonstrated failure in the B2 report matches the code:
  - The message format `httpClientFence: storage: <org:name> (<why>)` and the `sys.error` exit 1 are what the code produces.
  - Removing storage's exclusions should break storage and services but not rag, because rag keeps its own exclusions; that is what the report shows.
  - Limit: only 2 of the 30 error lines are quoted, and that run's log is not saved (R1-11).

**3. Module graph (decision 11).**
- `services -> core, rag, storage, entityResolution` (`build.sbt:238`).
- `rag -> core, storageApi`, `entityResolution -> core` and `storage -> core, storageApi` are unchanged and pinned by an exact `expectedEdges` equality (`VersionLedgerSpec.scala:525-544`, used in `checkEdges` at line 669).
- rag cannot reach storage directly or transitively. Two rules catch it: the explicit rule at line 582 and `productionOnStorage` at lines 573-575.

Assertions that flipped from rejecting to accepting, each with my verdict:
1. `expectedEdges` services `{core, rag}` becomes `{core, rag, storage, entityResolution}` (line 533). Exactly decision 11.
2. `storageEdgeProblems` (lines 604-628): the allowed set `{adversarial}` becomes `{services, adversarial}`. It also now requires services' storage edge to be exactly `storage` (plain Compile), which is stricter. Exactly decision 11; not wider.
3. `ragEdgeProblems` `productionOnStorage` now subtracts `compositionRoot` (lines 573-575), and a rag-reaches-storage rule is added (line 582). Exactly decision 11; the new rule only narrows.
4. The negative "services depending on storage is rejected" is removed. It is replaced by a positive (line 1552), a negative for "services without storage or without entityResolution" (1558), and a negative for "entityResolution beyond core" (1566). Correct.
5. Line 1592: `!edges("services").contains("storage")` becomes `edges("services").contains("storage")`. Correct.
6. The production-module negative (line 1613) now excludes services. It adds hadoop and entityResolution cases and keeps rejecting `storage % Test` on services. Correct.
7. Line 1656: `!reachable(services).contains(storage)` becomes `reachable(...)`, plus `reachStorage == Set("services")` at line 1658. Correct.

All other negatives are kept, and one is added: reaching storage through services (line 1641). No flip is wider than decision 11. Decision 11 does have a consequence that is wider than the edge itself: see R1-02.

**4. `docker/batch/Dockerfile`.**
- The pin is identical to the services image (line 10 in both files).
- `USER 10001:10001`, `-XX:MaxRAMPercentage=75.0`, one COPY, no CMD.
- ENTRYPOINT is `sh -c "exec java $JAVA_OPTS -cp /opt/scholarchain/services.jar \"$@\"" scholarchain-batch`. `"$@"` is quoted, so the runtime arguments are not word-split, globbed or re-parsed. Only `$JAVA_OPTS` is expanded (the same as the services image).
- The spec covers it: `dockerProblems` requires the exact ENTRYPOINT string, so every ENTRYPOINT mutation is rejected. The 21 existing negatives loop over both files, plus batch-only negatives. Terraform `container_defaults` (`infra/terraform/modules/runtime/main.tf:376-381`) sets `readonlyRootFilesystem = true` and user 10001:10001, which agrees with the image.
- Residual: see R1-06.

**5. Assembly.**
- The hadoop and sparkAnalytics Runtime classpaths carry no AWS SDK (log lines 17-19 and 26-28). Job jars are built from that classpath, so they gain none.
- No merge rule was added. The existing `META-INF/services` concat is the right behaviour for ServiceLoader files. Under the default deduplicate strategy a real conflict would have failed the build.
- I could not inspect the jar myself (unzip is outside my allowlist). Its timestamp is 00:01:50, which is before the final edits (`build.sbt` 00:07:15, `Dependencies.scala` 00:07:28). See R1-07.

**6. B1 vulnerability review.** The claims are consistent with the commands B1 lists, but coverage is short of the resolved classpath. See R1-03.

**7. Constitutional drift.** See R1-01.

## Findings, ordered by severity

**P13B-R1-01. MAJOR (condition before the Part B commit). Constitutional drift.**
- Where: `CLAUDE.md` "Module dependency boundaries" says `services -> core, rag`. `build.sbt:11` and `build.sbt:238`, and `VersionLedgerSpec.scala:533`, now say `services -> core, rag, storage, entityResolution`.
- Consequences:
  - CLAUDE.md is loaded into every session as instructions that override defaults. Every agent, including future reviewers, is told a rule that the build now contradicts.
  - The spec's own comment (line 520) says the graph comes "from CLAUDE.md".
  - The authority for the change is the human's chat acceptance, quoted in an orchestrator-written draft (`drafts/preparation.md:5`). There is no human-written record of this specific change.
- Why it does not block B2: CLAUDE.md itself makes a graph change "a build-engineer change [that] needs human review", and that is what happened. The B6 work order cites decision 11 explicitly, which reduces the risk of misrouting.
- Fix, either one:
  - (a) factory-engineer drafts a PROPOSED CLAUDE.md amendment (`services -> core, rag, storage, entity-resolution`, with a decision 11 note). The human ratifies it, and the session restarts.
  - (b) The human's Part B gate record explicitly reviews the seven flipped assertions above and accepts the drift until (a) is done.
- Owner: factory-engineer (draft); the human (ratification and gate record).

**P13B-R1-02. MAJOR (condition before the B6 review or the Part B gate). "Only storage talks to S3, Neptune, DynamoDB, S3 Vectors" is no longer held by anything mechanical inside services.**
- Where: `build.sbt:238`; fence log line 24 (services Runtime holds s3, dynamodb, s3vectors, neptunedata, sqs, secretsmanager and bedrockruntime).
- Because `services -> storage` is a plain Compile edge, every storage AWS client, and bedrockruntime through rag, is on services' compile classpath. Services code could import `software.amazon.awssdk.services.s3` directly. The fence allows AWS artifacts on services by design.
- Fix: add a source-level boundary test.
  - `modules/services/src/main/**` has no `software.amazon.awssdk` import.
  - `modules/rag/src/main/**` imports only bedrockruntime, core SDK and url-connection-client packages.
  - Include a negative self-test.
- Owner: test-engineer (cross-module test under `tests/**`, P13B-B8).

**P13B-R1-03. MINOR (condition before the human signs off the vulnerability review). B1's coverage is short of the resolved classpath.**
- Where: `reports/dependency-updates/aws-sdk-2.57.8.md:174` and `:180-182`, against the fence log lines 21, 24 and 30.
- The resolved Runtime classpath includes these modules, which were not OSV-queried:
  - SDK modules: `aws-query-protocol`, `eventstream`, `http-auth-aws-eventstream`, `retries`, `utils-lite` and `third-party-jackson-core`. The last is a shaded Jackson, so an OSV query on its AWS coordinate will not surface Jackson CVEs; the version of the shaded jackson-core needs to be identified.
  - Third-party: `org.reactivestreams:reactive-streams`.
- B1's statement that "`eventstream` is not a default dependency" is contradicted by the resolved classpath: it is on storage and rag Runtime. B1 used that statement as the reason not to query it.
- The raw OSV request and response bodies are not saved, so the `{}` results cannot be replayed (CLAUDE.md rule 3).
- Fix: dependency-updater amends the report. Query OSV for those 7 modules at their resolved versions (taken from an orchestrator-supplied resolution report, or after R1-08), name the shaded Jackson version, correct the eventstream statement, and save the raw query and response.
- Owner: dependency-updater.

**P13B-R1-04. MINOR. The fence enforces "these clients are absent", not "url-connection-client is the only client".**
- Where: `project/ClasspathFence.scala:32-41`.
- `software.amazon.awssdk:aws-crt-client`, `software.amazon.awssdk.crt:aws-crt`, or any future SDK HTTP client would pass. The records say url-connection-client is the only HTTP client.
- Fix: reject any `software.amazon.awssdk` artifact named `*-client` other than `url-connection-client`, and the org `software.amazon.awssdk.crt`. Add negatives.
- Owner: build-engineer.

**P13B-R1-05. MINOR. The text checks cover only `build.sbt` and `project/Dependencies.scala`.**
- Where: `VersionLedgerSpec.scala:1298` (`awsProblems`), 1034 (`dependencyProblems`); `build.sbt:341`.
- An unapproved AWS artifact (for example `kms`) declared in another `project/*.scala` file passes both checks and the fence, if `build.sbt` references it under another name. The guard admits `project/Libs.scala` (docs/agents.md Known gaps, item (d)), and the fence allows any awssdk artifact on storage, rag and services.
- Fix: scan every `project/**/*.scala` and `project/*.sbt` file other than `Dependencies.scala` for `software.amazon.awssdk` and fail on a match. Add a negative.
- Owner: build-engineer.

**P13B-R1-06. MINOR. The batch command can carry JVM options.**
- Where: `docker/batch/Dockerfile:22`.
- `"$@"` follows `-cp jar`, so any leading `-` element of `containerOverrides.command` is read as a JVM option (for example `-Xmx8g`, `-javaagent:...`, or `-jar /tmp/x.jar`). That defeats the stated percentage-heap rule and the "command[0] is a main class" contract.
- It grants no new privilege: whoever can override `command` can already override the `JAVA_OPTS` environment variable. But neither contract is enforced by the image.
- Fix, either one:
  - Use a fixed dispatcher main class: `... -cp jar org.scholarchain.services.batch.BatchMain "$@"`, which allowlists the three families (loader, embedding, entity-resolution).
  - Or record this as an accepted limit.
- Owner: build-engineer (Dockerfile and spec), coordinated through the orchestrator with service-engineer (B6 dispatcher).

**P13B-R1-07. MINOR. The assembly evidence predates the final tree.**
- The services assembly jar is timestamped 00:01:50 (38,745,695 bytes, matching the report). `build.sbt`, `Dependencies.scala` and `ClasspathFence.scala` were changed at 00:07.
- The 00:08 fence run covers the jar's classpath, so the risk is low. But "services/assembly succeeded, no merge rule needed" is evidenced for an earlier tree.
- Fix: run `sbt -batch services/assembly` once on the final tree (for example in the B10 `scripts/package.sh` run) and paste the exit code, size and merge summary.
- Owner: orchestrator (evidence), or build-engineer.

**P13B-R1-08. NIT. Fence provenance.**
- Where: `build.sbt:341-342` and `:379-384`.
- The log prints `org:name` without the revision, so the resolved versions (needed for R1-03) are not recorded.
- `runtimeModules` silently drops classpath entries that have no `moduleID` attribute.
- Fix: log `org:name:revision`, and count entries without `moduleID` as a problem.
- Owner: build-engineer.

**P13B-R1-09. NIT. Information for B4 and B5.**
- url-connection-client is synchronous only. With Netty and CRT excluded there is no async HTTP client, so `BedrockRuntimeAsyncClient` (needed for ConverseStream and InvokeModelWithResponseStream), `S3AsyncClient` and `SqsAsyncClient` cannot be built.
- B4 and B5 should use the sync clients only, and preferably set `UrlConnectionHttpClient` explicitly.
- Owner: orchestrator, to relay to storage-engineer and rag-engineer.

**P13B-R1-10. NIT. Two stale texts.**
- `Versions.scala` lines 6 and 49 name only `docker/services/Dockerfile` as the Temurin mirror. Owner: dependency-updater (already reported by B2).
- The decision 8 table (`drafts/preparation.md:76`) lists url-connection-client as storage only, while the human record says "storage, rag". The record governs, and B2 followed it. Owner: orchestrator, to note it in the gate.

**P13B-R1-11. NIT.** The full output of B2 command 3 (the demonstrated failure, 30 error lines) is not saved. Only 2 lines are quoted. The pure-function negatives in the spec (`VersionLedgerSpec.scala` around lines 1439-1484) already satisfy the negative-test requirement. Owner: orchestrator, to save the log if wanted.

## Report contract

STATUS: DONE

OWNER: code-reviewer

WORK ORDER: P13B-B9 round 1. A read-only review of P13B-B1 (`Versions.awsSdk`) and P13B-B2 (AWS SDK coordinates, HTTP-client classpath fence, services -> storage and services -> entityResolution, `VersionLedgerSpec`, `docker/batch/Dockerfile`), uncommitted on main at HEAD 208f607.

FILES CREATED: none

FILES MODIFIED: none

COMMANDS RUN:
- `git diff --stat`: exit 0
- `git diff project/Versions.scala project/Dependencies.scala`: exit 0
- `git diff build.sbt`: exit 0
- `git diff project/src/test/scala/VersionLedgerSpec.scala`: exit 0 (the harness saved the output to a file, which I read with Read)
- grep on `VersionLedgerSpec.scala`: BLOCKED (see RISKS)
- `ls docs/agent-runs/phase-13b/drafts`: exit 0
- `git status --short docs/agent-runs/phase-13b/drafts/preparation.md`: exit 0 (no output, so the file is tracked and clean)
- `git show HEAD:docs/agent-runs/phase-13b/drafts/preparation.md | grep -n -i "decision"`: exit 0
- `git grep ...`: BLOCKED (see RISKS)
- `git show HEAD:README.md | grep -n "core, rag"`: no match
- `git show HEAD:README.md | grep -n -i "services.*->"`: BLOCKED (see RISKS)
- `git show HEAD:README.md | grep -n -i "services -"`: no match
- `ls -R docker`: exit 0 (only `batch/Dockerfile` and `services/Dockerfile`)
- `.claude/hooks/validate-agent-files.sh --all`: exit 0
- `ls modules/storage modules/rag modules/services`: exit 0 (no unmanaged `lib/` directories)
- `git show HEAD:infra/terraform/modules/runtime/main.tf | grep -n -i -E ...`: BLOCKED (see RISKS)
- `git show HEAD:infra/terraform/modules/runtime/main.tf | grep -n -i -e container_defaults -e readonlyRoot -e entryPoint -e mountPoints`: exit 0
- `ls -la <session>/tasks`: exit 0
- `tail -n 25 <check log>`: BLOCKED (see RISKS)
- `ls -lT` on the 6 changed files and `.claude/.last-test-run`: exit 0
- `ls -lT <services assembly jar>`: exit 0

Read was also used on: both work orders and both agent reports, the 8 records, `preparation.md`, `ClasspathFence.scala`, both Dockerfiles, `Versions.scala`, `build.sbt`, the B1 report, `VersionLedgerSpec.scala` (sections), the B6 work order, `main.tf` lines 370-456, and the B2 check log `/private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bi240mcpa.output` (lines 1-80 and 2640-2678).

TEST RESULTS: not run (I did not run sbt, as the work order says). I read the B2 log `bi240mcpa.output` instead:
- Gate: "httpClientFence: passed" (line 35). Module totals 299/47/933/101/786 (1 skipped)/145/319/209/1284, all 0 failed. "[success] Total time: 1386 s ... 12:31:17 AM".
- Meta-build: "VersionLedgerSpec finished: 0 failed, 0 ignored, 111 total". "[info] Recorded passing gate" and "[exited with code 0]".
- Every file in scope was modified at or before 00:07:40, and the check started at 00:08, so the passing run covers the current tree.

VALIDATION RESULTS: `.claude/hooks/validate-agent-files.sh --all` printed:
- "ok: JSON parses: .claude/settings.json"
- "ok: JSON parses: .mcp.json"
- "ok: agent names unique"
- "ok: agent frontmatter checked (18 agents)"
- "ok: hooks checked"
- "ok: commands checked"
- "VALIDATION PASSED"

Coordinate-against-record match: 8 of 8. Ownership: B1 touched only `project/Versions.scala` and its report. B2 touched only `build.sbt`, `project/*` (not `Versions.scala`), and `docker/**`. No privilege was widened outside a ratified rule; the graph change follows the CLAUDE.md "build-engineer plus human review" route, with the drift in R1-01.

ASSUMPTIONS:
1. The eight records are human-written. They sit at guarded `human-gate*.md` paths; I cannot verify who wrote them.
2. The "accept all decisions" quote in `preparation.md:5` faithfully records the human's chat acceptance of decision 11.
3. The check log `bi240mcpa.output` is the real output of the run B2 reports, judged by its timestamps and its consistency with the report.
4. The jar contents B2 reports (no `io/netty`, no `org/apache/hc`, a single SdkHttpService provider) are taken from B2's report. I could not run unzip.

RISKS: Guard blocks, verbatim. I did not take any of these paths further.
- "BLOCKED by .claude/hooks/guard-dangerous.sh / What: compound, substituting, redirecting, or escaping command for code-reviewer / Why: code-reviewer runs only read-only inspection; ; & backticks dollar-sign < > backslash and || can run or write other things. / Instead: Issue one plain read-only command (git status, git diff, git log, git show, ls, or validate-agent-files.sh --all), optionally piped to head, tail, grep, wc, cut, or jq." This happened twice: on the grep of `VersionLedgerSpec.scala` and on `grep -n -i "services.*->"`.
- "BLOCKED ... What: command not on the code-reviewer read-only allowlist: git grep -n "core, rag" -- README.md docs CLAUDE.md modules / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. / Instead: Report the needed command as BLOCKED-ON EVIDENCE. The orchestrator runs it or routes it to the owner."
- "BLOCKED ... What: piped command not allowed for code-reviewer: readonlyRoot / Why: Pipes are limited to read-only filters. / Instead: Pipe only to head, tail, grep, wc, cut, or jq."
- "BLOCKED ... What: command not on the code-reviewer read-only allowlist: tail -n 25 /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bi240mcpa.output / Why: code-reviewer may run only git status, git diff, git log, git show, ls, and validate-agent-files.sh --all. / Instead: Report the needed command as BLOCKED-ON EVIDENCE. ..."

Review risks: R1-01 (CLAUDE.md drift), R1-02 (services has every AWS client on its compile classpath), R1-03 (gaps in the vulnerability review), and R1-07 (assembly evidence from an earlier tree).

MANUAL ACTION REQUIRED:
- The human reviews the seven flipped `VersionLedgerSpec` assertions listed under item 3 and records that review in the Part B gate record.
- The human decides R1-01: either (a) route a CLAUDE.md amendment to factory-engineer for ratification and restart, or (b) accept the drift in the gate record.
- The human completes the vulnerability review after R1-03.

BLOCKED-ON OWNER:
- factory-engineer: R1-01 (draft the CLAUDE.md "Module dependency boundaries" amendment; the human ratifies it).
- test-engineer: R1-02 (source-import boundary test for services and rag).
- dependency-updater: R1-03 (amend `reports/dependency-updates/aws-sdk-2.57.8.md`); R1-10 (the `Versions.scala` scaladoc).
- build-engineer: R1-04, R1-05 and R1-08 (fence and spec), and R1-06 (with service-engineer through the orchestrator).
- orchestrator: R1-07, R1-09, R1-10 (the decision 8 table note) and R1-11.

BLOCKED-ON EVIDENCE: none for this verdict. For closing R1-07: an `sbt -batch services/assembly` run on the final tree. For R1-03: the resolved versions of reactive-streams and the shaded jackson-core.

NEXT GATE: The orchestrator routes the conditions: R1-01 to factory-engineer and the human, R1-02 to test-engineer (P13B-B8), R1-03 to dependency-updater. Then a P13B-B9 round 2 re-review of those changes. Then the human's Part B gate, which includes the module-graph review and the vulnerability review sign-off.
