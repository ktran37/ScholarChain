All four findings are fixed (R1-04, R1-05, R1-06, R1-08), and the final `sbt -batch check` exited 0. The meta-build spec now runs 119 tests (it was 111) and the fence passes on all 8 production modules. Every resolved module is logged as `org:name:revision`; the storage, rag and services lines are quoted in full below for dependency-updater.

**Findings**
- **R1-04 (FIXED).** The fence in `/Users/ktran/Downloads/cs441/ScholarChain/project/ClasspathFence.scala` now rejects any `software.amazon.awssdk` artifact whose name ends in `-client`, except `url-connection-client`. It also rejects the `software.amazon.awssdk.crt` organization and its sub-organizations, alongside the existing Netty, Apache HttpComponents and Mockito rules. url-connection-client is still required. One extension beyond the work order: on the five AWS-free modules the "no AWS SDK" rule now also covers sub-organizations, so a CRT artifact is caught there too. `software.amazon.awssdk:crt-core` is still allowed: it is not named `*-client` and is not in the `.crt` organization, and it is on the storage and services classpaths today.
- **R1-05 (FIXED).** A new spec check scans `build.sbt` plus every `*.scala` and `*.sbt` under `project/` at any depth, skipping `target/`. No file may contain `software.amazon` (any letter case) except `project/Dependencies.scala` and the spec itself. `project/ClasspathFence.scala` may name it only on the exact line `val awsOrg: String = "software.amazon.awssdk"`, and may not use `ModuleID`, `%`, `import sbt`, `sbt.`, `libraryDependencies` or `ExclusionRule`. The scan asserts that it really sees build.sbt, the five `project/` files and the spec.
  - The only such literal in `build.sbt` was the fence's AWS/other split in the log code. It went away with the new per-module log, so build.sbt no longer names the organization.
- **R1-06 (FIXED).** The ENTRYPOINT in `/Users/ktran/Downloads/cs441/ScholarChain/docker/batch/Dockerfile` is now `["sh", "-c", "exec java $JAVA_OPTS -cp /opt/scholarchain/services.jar org.scholarchain.services.batch.BatchMain \"$@\"", "scholarchain-batch"]`, and the header comment is rewritten to match. The spec's expected batch ENTRYPOINT and the `"$@"` test were updated. The services/batch cross-check still holds.
- **R1-08 (FIXED).** `build.sbt` now keeps one fence entry per classpath file. An entry without a moduleID is kept and reported as a problem, not dropped. The log is a count line plus one `org:name:revision` line per module. The spec also checks how the task is wired in `build.sbt`: every classpath goes through `runtimeEntries`, it uses `cp.map` with no filter or flatMap, the revision is recorded, and the log line is present.
  - On the real tree every module had a moduleID (entries equal distinct modules: 13 / 13 / 13 / 41 / 51 / 13 / 50 / 13).

**Before you route this on**
- **Contract change for B6:** `containerOverrides.command` now reaches `BatchMain` as its arguments, so `command[0]` is the family name, not a main class. Until service-engineer adds `BatchMain` (P13B-B6) the image cannot run, as before. It is worth checking that the Terraform task definitions in `infra/terraform/modules/runtime/main.tf` pass the family name as `command[0]` (infra-engineer).
- **R1-03 gap:** `third-party-jackson-core` shows revision 2.57.8, which is the SDK version. The fence log cannot show the shaded Jackson version, so dependency-updater still has to find that some other way.
- **Known limits:** the source scan is a text check. A coordinate built by obfuscation it does not model (character codes, reading the string from a file) would get past it. Bash can still edit files around it (Known gap 1A).

**Assembly (R1-07)**
- Run 1 at 02:29:22: exit 0, "Built: /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar", 38,851,540 bytes, Jar hash 18ef25ff932def4d70de5ae65dc332782bdabf2b.
  - Merge summary: "85 file(s) merged using strategy 'Rename'", "7 file(s) merged using strategy 'Concat'", "137 file(s) merged using strategy 'Discard'".
  - No merge rule was added.
- The formatter then touched two meta-build files, so I reran after the final check. Run 2 at 02:55:56: exit 0, "Assembly jar up to date" (same jar). `build.sbt` (02:25:55) and the Dockerfile (02:28:06) did not change after run 1.
- Jar contents:
  - `unzip -l` for `io/netty/*`, `org/apache/hc/*`, `org/apache/http/*`, `software/amazon/awssdk/crt/*`, `software/amazon/awssdk/http/nio/*` and `software/amazon/awssdk/http/apache*` listed "0 files" (exit 11, meaning no match).
  - `META-INF/services/software.amazon.awssdk.http.SdkHttpService` names exactly one provider, `software.amazon.awssdk.http.urlconnection.UrlConnectionSdkHttpService`.

**Fence log lines (verbatim, from the final `sbt -batch check` log `/private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/beolzrlm1.output`; the standalone `httpClientFence` run printed the same lines)**

storage:
```
[info] httpClientFence: storage Runtime has 50 classpath entries, 50 distinct modules
[info] httpClientFence: storage module com.lihaoyi:geny_3:1.1.1
[info] httpClientFence: storage module com.lihaoyi:ujson_3:4.4.3
[info] httpClientFence: storage module com.lihaoyi:upack_3:4.4.3
[info] httpClientFence: storage module com.lihaoyi:upickle-core_3:4.4.3
[info] httpClientFence: storage module com.lihaoyi:upickle-implicits_3:4.4.3
[info] httpClientFence: storage module com.lihaoyi:upickle_3:4.4.3
[info] httpClientFence: storage module com.typesafe:config:1.4.9
[info] httpClientFence: storage module org.apache.logging.log4j:log4j-api:2.25.5
[info] httpClientFence: storage module org.apache.logging.log4j:log4j-core:2.25.5
[info] httpClientFence: storage module org.apache.logging.log4j:log4j-slf4j2-impl:2.25.5
[info] httpClientFence: storage module org.reactivestreams:reactive-streams:1.0.4
[info] httpClientFence: storage module org.scala-lang:scala-library:2.13.18
[info] httpClientFence: storage module org.scala-lang:scala3-library_3:3.3.9
[info] httpClientFence: storage module org.slf4j:slf4j-api:2.0.17
[info] httpClientFence: storage module software.amazon.awssdk:annotations:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:arns:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:auth:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:aws-core:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:aws-json-protocol:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:aws-query-protocol:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:aws-xml-protocol:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:checksums-spi:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:checksums:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:crt-core:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:dynamodb:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:endpoints-spi:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:eventstream:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:http-auth-aws-eventstream:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:http-auth-aws:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:http-auth-spi:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:http-auth:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:http-client-spi:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:identity-spi:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:json-utils:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:metrics-spi:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:neptunedata:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:profiles:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:protocol-core:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:regions:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:retries-spi:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:retries:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:s3:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:s3vectors:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:sdk-core:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:secretsmanager:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:sqs:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:third-party-jackson-core:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:url-connection-client:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:utils-lite:2.57.8
[info] httpClientFence: storage module software.amazon.awssdk:utils:2.57.8
```

rag:
```
[info] httpClientFence: rag Runtime has 41 classpath entries, 41 distinct modules
[info] httpClientFence: rag module com.lihaoyi:geny_3:1.1.1
[info] httpClientFence: rag module com.lihaoyi:ujson_3:4.4.3
[info] httpClientFence: rag module com.lihaoyi:upack_3:4.4.3
[info] httpClientFence: rag module com.lihaoyi:upickle-core_3:4.4.3
[info] httpClientFence: rag module com.lihaoyi:upickle-implicits_3:4.4.3
[info] httpClientFence: rag module com.lihaoyi:upickle_3:4.4.3
[info] httpClientFence: rag module com.typesafe:config:1.4.9
[info] httpClientFence: rag module org.apache.logging.log4j:log4j-api:2.25.5
[info] httpClientFence: rag module org.apache.logging.log4j:log4j-core:2.25.5
[info] httpClientFence: rag module org.apache.logging.log4j:log4j-slf4j2-impl:2.25.5
[info] httpClientFence: rag module org.reactivestreams:reactive-streams:1.0.4
[info] httpClientFence: rag module org.scala-lang:scala-library:2.13.18
[info] httpClientFence: rag module org.scala-lang:scala3-library_3:3.3.9
[info] httpClientFence: rag module org.slf4j:slf4j-api:2.0.17
[info] httpClientFence: rag module software.amazon.awssdk:annotations:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:auth:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:aws-core:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:aws-json-protocol:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:bedrockruntime:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:checksums-spi:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:checksums:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:endpoints-spi:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:eventstream:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:http-auth-aws-eventstream:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:http-auth-aws:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:http-auth-spi:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:http-auth:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:http-client-spi:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:identity-spi:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:json-utils:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:metrics-spi:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:profiles:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:protocol-core:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:regions:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:retries-spi:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:retries:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:sdk-core:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:third-party-jackson-core:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:url-connection-client:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:utils-lite:2.57.8
[info] httpClientFence: rag module software.amazon.awssdk:utils:2.57.8
```

services:
```
[info] httpClientFence: services Runtime has 51 classpath entries, 51 distinct modules
[info] httpClientFence: services module com.lihaoyi:geny_3:1.1.1
[info] httpClientFence: services module com.lihaoyi:ujson_3:4.4.3
[info] httpClientFence: services module com.lihaoyi:upack_3:4.4.3
[info] httpClientFence: services module com.lihaoyi:upickle-core_3:4.4.3
[info] httpClientFence: services module com.lihaoyi:upickle-implicits_3:4.4.3
[info] httpClientFence: services module com.lihaoyi:upickle_3:4.4.3
[info] httpClientFence: services module com.typesafe:config:1.4.9
[info] httpClientFence: services module org.apache.logging.log4j:log4j-api:2.25.5
[info] httpClientFence: services module org.apache.logging.log4j:log4j-core:2.25.5
[info] httpClientFence: services module org.apache.logging.log4j:log4j-slf4j2-impl:2.25.5
[info] httpClientFence: services module org.reactivestreams:reactive-streams:1.0.4
[info] httpClientFence: services module org.scala-lang:scala-library:2.13.18
[info] httpClientFence: services module org.scala-lang:scala3-library_3:3.3.9
[info] httpClientFence: services module org.slf4j:slf4j-api:2.0.17
[info] httpClientFence: services module software.amazon.awssdk:annotations:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:arns:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:auth:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:aws-core:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:aws-json-protocol:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:aws-query-protocol:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:aws-xml-protocol:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:bedrockruntime:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:checksums-spi:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:checksums:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:crt-core:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:dynamodb:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:endpoints-spi:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:eventstream:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:http-auth-aws-eventstream:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:http-auth-aws:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:http-auth-spi:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:http-auth:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:http-client-spi:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:identity-spi:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:json-utils:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:metrics-spi:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:neptunedata:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:profiles:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:protocol-core:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:regions:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:retries-spi:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:retries:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:s3:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:s3vectors:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:sdk-core:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:secretsmanager:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:sqs:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:third-party-jackson-core:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:url-connection-client:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:utils-lite:2.57.8
[info] httpClientFence: services module software.amazon.awssdk:utils:2.57.8
```

The five AWS-free modules (core, storageApi, entityResolution, hadoop, sparkAnalytics) each have 13 entries and 13 modules, with no AWS SDK artifact.

STATUS: DONE

OWNER: build-engineer

WORK ORDER: P13B-B2-REPAIR-01. Fix review findings P13B-R1-04 (url-connection-client is the only AWS SDK HTTP client; reject the CRT organization), R1-05 (VersionLedgerSpec scan for AWS SDK coordinates in other project/** files), R1-06 (batch ENTRYPOINT runs the fixed BatchMain before "$@") and R1-08 (fence logs org:name:revision; an entry without a moduleID is a problem). Then run httpClientFence, services/assembly and one sbt check.

FILES CREATED: none

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/project/ClasspathFence.scala
- /Users/ktran/Downloads/cs441/ScholarChain/build.sbt
- /Users/ktran/Downloads/cs441/ScholarChain/project/src/test/scala/VersionLedgerSpec.scala
- /Users/ktran/Downloads/cs441/ScholarChain/docker/batch/Dockerfile

Not touched: `project/Dependencies.scala` (still 00:07:28), `project/Versions.scala`, the module graph, the coordinates and the exclusions.

COMMANDS RUN:
1. `sbt -batch httpClientFence`: exit 0. "httpClientFence: passed", 02:29:14.
2. `sbt -batch services/assembly`: exit 0, 02:29:22 (details above).
3. `unzip -l <jar> "io/netty/*" "org/apache/hc/*" "org/apache/http/*" "software/amazon/awssdk/crt/*" "software/amazon/awssdk/http/nio/*" "software/amazon/awssdk/http/apache*"`: exit 11, "0 files".
4. `unzip -p <jar> META-INF/services/software.amazon.awssdk.http.SdkHttpService`: exit 0, one provider (UrlConnectionSdkHttpService).
5. `sbt -batch check`: exit 1. scalafmtSbtCheck reported "2 files must be formatted" (VersionLedgerSpec.scala, ClasspathFence.scala).
6. `sbt -batch scalafmtSbt`: exit 0, "Reformatted 2 Scala sources". This only formats build.sbt and project sources, so no module files were touched.
7. `sbt -batch check`: exit 0. The harness moved it to the background after 180 s; no second sbt was started. I waited on its PID with `caffeinate -w 93823` (several calls, each exit 0).
8. `sbt -batch services/assembly`: exit 0, "Assembly jar up to date", 02:55:56.
9. Read-only inspection: grep, sed, tail, find, ls, pgrep, all exit 0 except one pgrep with no match (exit 1).

TEST RESULTS: `sbt -batch check` (log `/private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/beolzrlm1.output`), exit 0:
- Format check passed ("Checking 5 Scala sources", then "Checking 2"); "httpClientFence: passed" (line 228).
- Module totals, all with 0 failed and 0 errors: 977; 786 (785 passed, 1 skipped); 47; 101; 299; 209; 145; 319; 1284. "[success] Total time: 1520 s (0:25:20.0), completed Nov 18, 2026, 2:55:32 AM".
- Meta-build: "VersionLedgerSpec finished: 0 failed, 0 ignored, 119 total" and "Passed: Total 119, Failed 0".
- "[info] Recorded passing gate: .../.claude/.last-test-run" (marker 02:55:35), then "[exited with code 0]".
- The 8 new spec tests:
  1. the fence allows url-connection-client and non-client SDK artifacts
  2. an entry without a moduleID is a problem in every module
  3. the fence report logs org:name:revision
  4. runtimeEntries that drops entries or the revision fails
  5. no build source file other than Dependencies.scala names the AWS SDK organization
  6. an AWS SDK coordinate in another project file or in build.sbt is rejected
  7. ClasspathFence.scala that declares a coordinate or names the organization twice fails
  8. a batch ENTRYPOINT that drops, moves or replaces BatchMain fails
- 3 existing fence tests were extended:
  - The forbidden-artifact negative now also covers aws-crt-client, some-future-client, `.crt:aws-crt` and `.crt.native:aws-crt-linux`.
  - The missing-client negative now also covers a non-AWS url-connection-client.
  - The AWS-free negative now also covers a CRT artifact.

VALIDATION RESULTS:
- Fence on the real tree: 0 problems, 8 of 8 modules checked, 0 entries without a moduleID.
- Assembly jar: no Netty, Apache or CRT classes; one SdkHttpService provider.
- Format check passes after `scalafmtSbt`.
- During the work the new scan caught a `software.amazon.awssdk` mention I had written in a ClasspathFence scaladoc, and I reworded it.

ASSUMPTIONS:
1. Under sbt 1.12.15, `Runtime / managedClasspath` entries normally carry a moduleID. The real run confirmed this: entries equal modules for all 8 modules.
2. Extending the AWS-free rule to `software.amazon.awssdk.*` sub-organizations only narrows what is allowed and is inside R1-04.
3. A Bash command that is moved to the background by the harness counts as foreground with "one sbt at a time". Only one sbt ran at any time.
4. Assembly run 2 reported "up to date" on the final tree. Only meta-build formatting changed between the two runs, so the jar from run 1 is the jar for the final tree.

RISKS:
- No guard or permission block happened.
- The run-time contract of the batch image changed: `command[0]` is now the family name for BatchMain. Infra task definitions and B6 must agree with this.
- The source scan is text-based; see the known limits above.
- The fence log cannot show the shaded Jackson version inside `third-party-jackson-core` (R1-03).

MANUAL ACTION REQUIRED: none

BLOCKED-ON OWNER:
- service-engineer (P13B-B6): implement `org.scholarchain.services.batch.BatchMain`. The image cannot run until then.
- dependency-updater (R1-03): use the revision lines above. The shaded jackson-core version still needs a separate source.

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer P13B-B9 round 2 re-review of R1-04, R1-05, R1-06 and R1-08 (and R1-07's assembly evidence above), then the human's Part B gate.
