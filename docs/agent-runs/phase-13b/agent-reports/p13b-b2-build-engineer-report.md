STATUS: DONE

OWNER: build-engineer

WORK ORDER: P13B-B2 (docs/agent-runs/phase-13b/work-orders/P13B-B2-build-engineer.md). Declare the eight AWS SDK 2.57.8 coordinates in project/Dependencies.scala with Versions.awsSdk, exclude the Netty and Apache clients, wire them into storage and rag, add services -> storage and services -> entityResolution (decision 11), add a mechanical HTTP-client/Mockito classpath fence inside `sbt check`, add merge rules only for conflicts actually hit, update VersionLedgerSpec, and add docker/batch/Dockerfile with its checks.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/project/ClasspathFence.scala
- /Users/ktran/Downloads/cs441/ScholarChain/docker/batch/Dockerfile

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/build.sbt
- /Users/ktran/Downloads/cs441/ScholarChain/project/Dependencies.scala
- /Users/ktran/Downloads/cs441/ScholarChain/project/src/test/scala/VersionLedgerSpec.scala
- (project/Versions.scala shows as modified because of B1's change. I did not touch it.)

COMMANDS RUN:
1. `sbt -batch httpClientFence`: exit 0 (first resolution)
2. `sbt -batch httpClientFence`: exit 0 (after the logging change; this is the classpath evidence)
3. `sbt -batch "set storage / libraryDependencies ~= (_.map(_.withExclusions(Vector.empty)))" httpClientFence`: exit 1. This was the intended failure demonstration. The setting lasted for that session only and was not written to any file.
4. `sbt -batch services/assembly`: exit 0
5. `unzip -l <services assembly jar> ...` (3 calls) and `unzip -p ... META-INF/services/software.amazon.awssdk.http.SdkHttpService`: exit 0
6. `ls -l <jar>`: exit 0
7. `sbt -batch scalafmtSbt "reload plugins" test`: exit 1. A compile error in my spec: Scala 2.12 does not accept `\"` inside `s"..."`. Fixed.
8. `sbt -batch scalafmtSbt "reload plugins" test`: exit 0, 111 of 111 passed
9. `sbt -batch check`: exit 0. The harness moved it to the background after 180 s; I started no second copy.
10. `docker info --format "{{.ServerVersion}}"`: exit 0, printed 29.1.3
11. `git diff --stat`, `git diff build.sbt`, `git status --short`, plus grep and ls reads: exit 0

TEST RESULTS:
`sbt -batch check` ran from 00:08 to 00:31 on 2026-11-18 and exited 0. Real lines from the log:
```
[info] scalafmt: Checking 5 Scala sources (/Users/ktran/Downloads/cs441/ScholarChain)...
[info] scalafmt: Checking 2 Scala sources (/Users/ktran/Downloads/cs441/ScholarChain)...
[success] Total time: 1 s, completed Nov 18, 2026, 12:08:09 AM
[info] httpClientFence: passed
[success] Total time: 0 s, completed Nov 18, 2026, 12:08:12 AM
[info] Passed: Total 299, Failed 0, Errors 0, Passed 299
[info] Passed: Total 47, Failed 0, Errors 0, Passed 47
[info] Passed: Total 933, Failed 0, Errors 0, Passed 933
[info] Passed: Total 101, Failed 0, Errors 0, Passed 101
[info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1
[info] Passed: Total 145, Failed 0, Errors 0, Passed 145
[info] Passed: Total 319, Failed 0, Errors 0, Passed 319
[info] Passed: Total 209, Failed 0, Errors 0, Passed 209
[info] Passed: Total 1284, Failed 0, Errors 0, Passed 1284
[success] Total time: 1386 s (0:23:06.0), completed Nov 18, 2026, 12:31:17 AM
[info] Passed: Total 111, Failed 0, Errors 0, Passed 111
[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
[exited with code 0]
```
- **Module tests:** 4123 in total, 0 failed, 0 errors, 1 skipped. The skip is the same entity-resolution test that B1 reported. The output does not name the project for each "Passed: Total" line, so I can give only the nine counts above, not which project each belongs to.
- **Meta-build (VersionLedgerSpec):** 111 of 111 passed, up from 93. I added 19 tests and removed 1.
- **Formatting:** both scalafmt checks passed.
- **Spark:** no sparkDriver BindException.
- **Full log:** /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bi240mcpa.output

`sbt -batch services/assembly` exited 0:
```
[info] 85 file(s) merged using strategy 'Rename' ...
[info] 7 file(s) merged using strategy 'Concat' ...
[info] 137 file(s) merged using strategy 'Discard' ...
[info] Built: /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar
[info] Jar hash: 9646a965ead3def772851f581cc0c7bb7448df9c
```
The jar is 38,745,695 bytes.

VALIDATION RESULTS:

**Coordinates checked against the records.** Each record says group software.amazon.awssdk, version 2.57.8, scope Compile, and conditions "url-connection-client the only HTTP client; Netty and Apache excluded". Every coordinate uses `Versions.awsSdk` with Compile scope. All eight MATCH:

| Coordinate (val) | Wired into | Record |
|---|---|---|
| `s3` (`Dependencies.awsS3`) | storage | docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3.md (Module: storage) |
| `dynamodb` (`awsDynamoDb`) | storage | human-gate-library-awsSdk-dynamodb.md (Module: storage) |
| `s3vectors` (`awsS3Vectors`) | storage | human-gate-library-awsSdk-s3vectors.md (Module: storage) |
| `neptunedata` (`awsNeptuneData`) | storage | human-gate-library-awsSdk-neptunedata.md (Module: storage) |
| `sqs` (`awsSqs`) | storage | human-gate-library-awsSdk-sqs.md (Module: storage) |
| secretsmanager (`awsSecretsManager`) | storage | read with the Read tool; Module: storage |
| `url-connection-client` (`awsUrlConnectionClient`) | storage and rag | human-gate-library-awsSdk-url-connection-client.md (Module: storage, rag) |
| `bedrockruntime` (`awsBedrockRuntime`) | rag | human-gate-library-awsSdk-bedrockruntime.md (Module: rag) |

All record paths are under docs/agent-runs/phase-13b/.

**Exclusions.** `Dependencies.awsHttpClientExclusions` is attached to all eight coordinates through `.excludeAll(awsHttpClientExclusions: _*)`:
- `software.amazon.awssdk:netty-nio-client`
- `software.amazon.awssdk:apache5-client`
- `software.amazon.awssdk:apache-client`

Mockito needed no exclusion. No `org.mockito` artifact appears on the resolved Runtime classpath of storage, rag or services, even with the exclusions removed (command 3).

**Evidence for change 4 (resolved classpath), from command 2:**
- storage Runtime has 50 modules, services 51, rag 41. Their only third-party, non-AWS additions are `org.reactivestreams:reactive-streams` and the shaded `software.amazon.awssdk:third-party-jackson-core`.
- No `io.netty`, `apache-client`, `apache5-client`, `netty-nio-client`, `org.apache.httpcomponents*` or `org.mockito` artifact is present.
- core, storageApi, entityResolution, hadoop and sparkAnalytics each have 13 modules and no AWS SDK artifact. Job jars are built from the Runtime classpath, so the Hadoop and Spark job jars gain no AWS SDK.

**Demonstrated failure (command 3).** With the exclusions removed, the fence printed 30 `[error]` lines, for example:
- `[error] httpClientFence: storage: software.amazon.awssdk:apache5-client (AWS SDK Apache 5 client)`
- `[error] httpClientFence: storage: software.amazon.awssdk:netty-nio-client (AWS SDK Netty client)`
- `io.netty:*` and `org.apache.httpcomponents.client5/core5` lines for both storage and services

It ended with `httpClientFence failed with 30 problem(s)`, exit 1. This confirms B1's finding: the parent POM brings in apache5-client and netty-nio-client, and apache-client does not appear.

**Jar contents.**
- No `io/netty/*`, no `org/apache/hc/*`, no `org/mockito/*`, no `software/amazon/awssdk/http/apache*` and no `.../http/nio/*`.
- `UrlConnectionHttpClient.class` is present.
- `META-INF/services/software.amazon.awssdk.http.SdkHttpService` lists only `software.amazon.awssdk.http.urlconnection.UrlConnectionSdkHttpService` (three licence headers concatenated, one provider).
- No `META-INF/io.netty.versions.properties` and no `execution.interceptors` file.

**Merge rules added: none.** `services/assembly` hit no conflict. The existing rules (META-INF/services concat, signature discard, module-info discard) were enough.

**Gate list.** `httpClientFence` now runs inside `gateCommands`, after `Test/compile`. I updated `expectedGate` in VersionLedgerSpec in the same change.

**jsonPattern.** No declared AWS artifact matches it; a new test asserts this. `families(...)` still returns `Set("upickle")`. The SDK's shaded Jackson is transitive, not declared, so the one-JSON-library rule is not triggered.

**ledger map.** I added `"awsSdk" -> Versions.awsSdk`. The map stays hand-written. Deriving it from `Versions` would make dependency-updater's step 1 (adding a constant) fail `sbt check` until build-engineer acted.

**VersionLedgerSpec: assertions changed from rejecting to accepting.** These are the module-graph change for human review:
1. `expectedEdges`: services changed from {core, rag} to {core, rag, storage, entityResolution}.
2. `storageEdgeProblems`: modules allowed on storage changed from {adversarial} to {services, adversarial}. Also new: services must depend on storage exactly once, as a plain Compile edge, so `storage % Test` is rejected.
3. `ragEdgeProblems`: the "production module reaches storage" rule now excludes services. A new explicit rule says rag may not reach storage, directly or transitively.
4. The test "negative: services depending on storage is rejected" was removed. In its place:
   - a positive test: services depends on core, rag, storage and entityResolution, and entityResolution depends on core only;
   - "negative: services without storage or without entityResolution is rejected";
   - "negative: entityResolution depending on anything but core is rejected".
5. "storage is reached only by the test-only adversarial project" became "storage is reached only by services (Compile) and adversarial (test-helper scope)". The assertion `!services.contains(storage)` is now `services.contains(storage)`.
6. "negative: a production module depending on storage is rejected" became "...other than services...". It keeps the sparkAnalytics case, adds hadoop and entityResolution, and still rejects services -> `storage % Test`.
7. "rag is reached only by services and adversarial; no storage": `!reachable(services).contains(storage)` is now `reachable(services).contains(storage)`, plus an assertion that only services among production modules reaches storage.

All other negatives are kept. That includes rag -> storage directly, rag -> storage through storageApi, a chained `.dependsOn(storage)` on rag, sparkAnalytics -> rag, and the stray and root-block dependsOn cases. One negative was added: "a production module reaching storage through services is rejected".

**Other tests added to VersionLedgerSpec:**
- AWS wiring: exactly the eight artifacts, each declared once, Compile, `Versions.awsSdk`, each with the exclusions, none in build.sbt, wired only into storage (7) and rag (2), and 9 references in total. The eight artifacts were also added to `expectedScopes`.
- AWS negatives: an AWS coordinate wired into core, storageApi, entityResolution, hadoop, sparkAnalytics or services; bedrockruntime in storage; s3 in rag; Test scope; a literal version; a dropped exclusion; a dropped apache5 rule; an unapproved ninth artifact (kms, synthetic text only); an AWS coordinate in build.sbt.
- ClasspathFence pure-function tests: a clean classpath passes; Netty, the AWS Netty and Apache clients, httpcomponents (4 and 5) and Mockito are each rejected for storage, rag and services; a missing url-connection-client is rejected; an unchecked module is rejected; an AWS artifact in any of the five AWS-free modules is rejected.
- Fence wiring in build.sbt: reads all eight Runtime classpaths, calls `ClasspathFence.problems` once, and fails on a problem. Negatives cover a skipped module and ignored problems.

**Batch Dockerfile (change 7).**
- Same base image pin (tag and digest) as docker/services/Dockerfile.
- `USER 10001:10001` and `JAVA_OPTS` with `-XX:MaxRAMPercentage=75.0`.
- One `COPY --chown=10001:10001 services.jar /opt/scholarchain/services.jar`.
- No CMD.
- The ENTRYPOINT is exactly `["sh", "-c", "exec java $JAVA_OPTS -cp /opt/scholarchain/services.jar \"$@\"", "scholarchain-batch"]`. `containerOverrides.command` reaches java as quoted `"$@"`, so `command[0]` is the main class. Only `$JAVA_OPTS` is expanded.

Batch Dockerfile checks in VersionLedgerSpec:
- The base-image literal check is now a function, `baseImageProblems`, applied to both Dockerfiles, with a drift negative for tag and for digest.
- `dockerProblems` takes the expected ENTRYPOINT as a parameter. The positive check and all 21 earlier security negatives now loop over both Dockerfiles, plus a new negative for a CMD with a default main class.
- Batch-only tests: the "$@" contract; rejection of unquoted `$@`, `$*`, an extra `$EXTRA`, and a dropped `$0` name; and a cross-check that the services ENTRYPOINT is rejected for the batch image and the reverse.

I added no `dockerLocal`-style alias, so the alias assertions are unchanged.

**Docker.** The daemon was running (server 29.1.3), but I did not run `docker build`. The only context builder is `dockerLocalBuild`, and it builds the services image only. Building the batch image would need a new alias or a context outside my files; `scripts/package.sh` is infra-engineer's (P13B-B7).

ASSUMPTIONS:
1. I applied the exclusions to all eight coordinates, including url-connection-client and not only the service clients. It costs nothing, and it also holds if a later SDK version adds a default client.
2. The fence checks `Runtime / managedClasspath`, which holds the resolved external modules. Runtime extends Compile, so this also covers Compile-scope leaks such as Mockito in storage and services. Test classpaths are not fenced.
3. I extended the fence beyond the work order. It also requires url-connection-client on storage, rag and services, and requires no `software.amazon.awssdk` artifact on core, storageApi, entityResolution, hadoop and sparkAnalytics. This enforces change 2 and the job-jar requirement mechanically.
4. I took the eight records as human-written because they are at the guarded `human-gate*.md` paths and the orchestrator said so. I cannot verify who wrote them.
5. A batch task started with no command fails on purpose, because java runs with no main class. ECS always supplies `containerOverrides.command`.

RISKS:
- **Guard block, verbatim.** It happened when I tried to write a scratch file. I did not work around it; I edited the spec in place instead:
  ```
  PreToolUse:Write hook error: [command hook]: BLOCKED by .claude/hooks/guard-dangerous.sh
    What: build-engineer may not write /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/scratchpad/docker-tests.scala (outside its owned territory)
    Why: One artifact class has exactly one owning agent; build-engineer owns only: ^(build\.sbt|project/(?!(?i:Versions\.scala))(?!(?i:.*dependency-ledger)).*|\.scalafmt\.conf|\.gitignore|docker-compose[^/]*\.ya?ml|compose[^/]*\.ya?ml|packaging/.*|docker/.*)$
    Instead: Decline, report BLOCKED-ON OWNER with the owner named in docs/agents.md, and let the orchestrator route it.
  ```
- **Module-graph change for human review:** the services -> storage and services -> entityResolution edges, and the seven VersionLedgerSpec assertions listed above.
- **CLAUDE.md is now out of date.** Its "Module dependency boundaries" section still says `services -> core, rag`, and docs/agents.md does not mention the new edges. Both are constitutional files (factory-engineer, human ratification) and are not mine to edit.
- **Unreviewed third-party transitive dependency.** `org.reactivestreams:reactive-streams` arrives with the SDK. B1's vulnerability review did not cover it, and neither did the other SDK-core third-party transitives (B1 listed this gap).
- **Comment out of date.** The project/Versions.scala scaladoc names only docker/services/Dockerfile as the Temurin mirror; the batch Dockerfile now mirrors it too. That comment belongs to dependency-updater and is cosmetic only; the spec checks both files.
- **The services jar has no Main-Class yet.** The batch image needs main classes from service-engineer (P13B-B6). The batch image was not built or run.
- **The exclusion check reads text.** `awsProblems` in VersionLedgerSpec checks the coordinate form by matching text. The resolved-classpath fence is the check that reads the actual resolution.

MANUAL ACTION REQUIRED:
- The human reviews the module-graph change (decision 11 edges and the assertions that flipped from rejecting to accepting).
- If wanted, the human routes a CLAUDE.md "Module dependency boundaries" update to factory-engineer for ratification.
- Nothing is committed.

BLOCKED-ON OWNER:
- factory-engineer (with human ratification), optional and not blocking B2: CLAUDE.md "Module dependency boundaries" should read `services -> core, rag, storage, entity-resolution`.
- dependency-updater, cosmetic: the Versions.scala Temurin scaladoc could also name docker/batch/Dockerfile.

BLOCKED-ON EVIDENCE: none.

NEXT GATE: `sbt check` (passed, exit 0) plus a code-reviewer verdict on this change, then the human's review of the module-graph change. After that: P13B-B4 (storage-engineer), P13B-B5 (rag-engineer), P13B-B6 (service-engineer main classes for the batch image), and P13B-B7 (infra-engineer: package.sh builds docker/batch).
