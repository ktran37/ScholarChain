STATUS: PARTIAL

All three items are implemented. `services/assembly` now carries `Main-Class: org.scholarchain.services.Main`. The meta-build spec passes 127/127 when run on its own. The one `sbt -batch check` exited 1, on one services test that reads an infra file the parallel infra-engineer changed while the gate was running. Nothing in my territory failed. The gate stopped at the module `test` step, so it did not re-run the meta-build tests and wrote no marker.

OWNER: build-engineer

WORK ORDER: P13B-B2-REPAIR-02, three items:
- (1) Set the services `Compile / mainClass` and `assembly / mainClass` to `org.scholarchain.services.Main`, pin it with a `VersionLedgerSpec` assertion, and fix the stale comment in `docker/services/Dockerfile`.
- (2) R3-03: extend the build-source scan to root `*.sbt`, subproject `*.sbt` and `project/**/*.java`.
- (3) R3-09 (optional): fence out third-party `SdkHttpService` providers.

$0, territory only.

Per item:
- **Item 1 (Main-Class): FIXED.**
  - `build.sbt`, services settings: `Compile / mainClass := Some("org.scholarchain.services.Main")` and `assembly / mainClass := Some("org.scholarchain.services.Main")`, with a comment.
  - `docker/services/Dockerfile` lines 4-6: the comment now says `java -jar` starts the manifest Main-Class `org.scholarchain.services.Main`, and that the batch image runs BatchMain with `-cp`. The comment does not mention the heap option, so the "appears exactly once" Dockerfile check still holds.
  - Spec, new test "services sets Compile and assembly mainClass to the HTTP service Main" checks four things:
    - each setting appears exactly once inside the services block;
    - build.sbt has exactly 2 live `mainClass` mentions;
    - `modules/services/.../Main.scala` declares `package org.scholarchain.services`, `object Main {` and `def main(args: Array[String]): Unit` (read only);
    - the services Dockerfile no longer says "no main class", names the main class, and the start line uses ` -jar `.
  - Spec, new negative test rejects 7 mutations: a dropped Compile setting, a dropped assembly setting, a commented-out setting, BatchMain as the Main-Class, a duplicate setting, a later `services / assembly / mainClass := None`, and a mainClass on rag.
- **Item 2 (R3-03): FIXED.** My call: both rules apply.
  - (a) The scan (`buildSourceFilesUnder`) reads:
    - every `*.sbt` directly in the root and in every base directory declared by `project in file("...")` in build.sbt;
    - every `*.scala`, `*.sbt` and `*.java` under `project/` at any depth, outside `target/`;
    - extensions match in any letter case.
  - (b) Any `*.sbt` other than `build.sbt` and `project/plugins.sbt` fails outright, whatever it contains (`extraSbtProblems`). This includes `project/extra.sbt` and `project/project/*.sbt`.
  - The existing AWS-organization text check runs over every scanned file, `.java` included.
  - Self-check against vacuous passes: the declared base directories must equal the 10 expected ones (`.`, the 8 modules, `tests/adversarial`), with no duplicate.
  - The negative test builds a synthetic repo in a temp directory.
    - Caught: `extra.sbt`, `Upper.SBT`, `modules/storage/extra.sbt`, `project/extra.sbt`, `project/project/plugins.sbt`, `project/Libs.java` naming the organization, and `project/src/main/java/Deep.JAVA` naming it in upper case.
    - Ignored: `project/target/**`, `project/project/target/**`, `modules/storage/src/extra.sbt`, a `.txt` file, and an `extra.sbt` in an undeclared directory.
    - All 5 extra sbt files are rejected; build.sbt is not.
- **Item 3 (R3-09): FIXED, by jar content instead of a name pattern.** A name pattern would miss an adapter whose name lacks `http-client`; reading what the jar registers cannot give that false negative.
  - `ClasspathFence.httpServices(file)` lists which of `<awsOrg>.http.SdkHttpService` and `<awsOrg>.http.async.SdkAsyncHttpService` a jar or class directory registers under `META-INF/services`.
  - A missing path or a non-zip file throws, so the fence fails closed.
  - `Entry` gains `httpServices: Seq[String]` (no default value). `runtimeEntries` in build.sbt fills it with `ClasspathFence.httpServices(a.data)`, and the wiring spec requires that line (negative: replace it with `Nil`).
  - On fenced modules: any jar other than url-connection-client that registers either interface is a problem, whatever its organization or name, unidentified jars included. url-connection-client must register exactly the sync interface; this guards against the scan silently returning nothing.
  - On AWS-free modules: any registration is a problem.
  - The report logs one line per registration.
  - Real run (`sbt -batch httpClientFence`, exit 0): only `url-connection-client-2.57.8.jar` registers `SdkHttpService`, in storage, rag and services. Nothing registers the async interface. "httpClientFence: passed", so no false positive on today's classpath.
  - New tests: the interface names; third-party providers (`com.example:aws-okhttp`, `io.github.someone:sdk-http-adapter`, `awsOrg:sdk-core`, each registering sync, async or both) rejected in every fenced and every AWS-free module, and an unidentified provider reported twice; url-connection-client registering nothing, only async, or both is rejected; the report line; `httpServices` on temp jars (sync, both, unrelated service, a near-miss `.class` entry), a class directory, a missing path and a non-zip file.

FILES CREATED: none (`project/ClasspathFence.scala` and `docker/batch/` were already untracked from B2)

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/build.sbt
- /Users/ktran/Downloads/cs441/ScholarChain/docker/services/Dockerfile
- /Users/ktran/Downloads/cs441/ScholarChain/project/ClasspathFence.scala
- /Users/ktran/Downloads/cs441/ScholarChain/project/src/test/scala/VersionLedgerSpec.scala

COMMANDS RUN:
- Read-only `ls`, `grep`, `find`, `unzip -l`/`-p`, `ls -lT`, `git diff`, `git status`, `pgrep`: exit 0. `unzip -l <jar> META-INF/services/*` exited 1 (zsh "no matches found"; nothing ran) and I reran it without the glob.
- One stray `python3 - <ClasspathFence.scala path>` with no script: exit 0, did nothing; the file is only an argument.
- `sbt -batch scalafmtSbtCheck`: exit 1 (ClasspathFence.scala and VersionLedgerSpec.scala needed formatting).
- `sbt -batch scalafmtSbt scalafmtSbtCheck`: exit 0. It reformatted those 2 sources; `project/Versions.scala` was not changed.
- `sbt -batch "reload plugins" test`: exit 0, "Passed: Total 127, Failed 0, Errors 0, Passed 127" (was 119; +8 tests).
- `sbt -batch services/assembly "show services/Compile/mainClass" "show services/assembly/mainClass"`: exit 0. Both show `Some(org.scholarchain.services.Main)`.
- `unzip -p <jar> META-INF/MANIFEST.MF`: exit 0, prints `Main-Class: org.scholarchain.services.Main`.
- `sbt -batch httpClientFence`: exit 0, "httpClientFence: passed".
- `sbt -batch check`: exit 1, 1453 s. It ran in the background because it takes about 24 min and a foreground call is capped at 10 min. It was the only sbt process; I waited with `caffeinate -w 50030` (exit 0).

TEST RESULTS:
- `sbt -batch services/assembly`: exit 0.
  - Jar: /Users/ktran/Downloads/cs441/ScholarChain/modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar, 39,848,855 bytes, 07:13:32. sbt jar hash 56b400b2ecc417361acebb0b648325cdf14cad68.
  - Merges: 85 Rename, 7 Concat, 137 Discard. No new merge rule.
  - Manifest: `Main-Class: org.scholarchain.services.Main`.
  - The merged `META-INF/services/software.amazon.awssdk.http.SdkHttpService` (1753 bytes, the same size as the url-connection-client original) lists only `software.amazon.awssdk.http.urlconnection.UrlConnectionSdkHttpService`. There is no async registration.
- `sbt -batch check` (log /private/tmp/claude-501/-Users-ktran-Downloads-cs441-ScholarChain/a87792e7-da08-45d0-93d6-0c6b338daa9b/tasks/bmlse5fh8.output), exit 1:
  - scalafmtCheckAll and scalafmtSbtCheck: success. Test/compile: success. `httpClientFence: passed`.
  - Module test counts:
    - Passed 977/977
    - Passed 393/393
    - Passed 321/321
    - Passed 785/786, Skipped 1
    - Passed 69/69
    - Passed 299/299
    - **Failed 1 of 180 (services)**
    - Passed 101/101
    - Passed 1284/1284
  - "[error] Failed tests: org.scholarchain.services.DashboardEventsSpec" and "(services / Test / test) sbt.TestsFailedException".
  - The meta-build `test`, `reload return` and the marker write did not run.
  - The failing test is "vector_call: one line per call with the dashboard fields; no vector, key or filter logged" at `DashboardEventsSpec.scala:24`, with message `event like /vector/`. The test looks for a dashboard query line containing `event like /vector/` in `infra/terraform/modules/observability/main.tf`. That file was modified at 07:16:49, after this gate started at 07:14, by P13B-B7-FOLLOW-02. Its query is now `... | filter event = 'vector_call' | ...` (line 222). My changes do not touch that test or that file.

VALIDATION RESULTS:
- Formatter check is part of `check` (gateCommands unchanged: scalafmtCheckAll, scalafmtSbtCheck, Test/compile, httpClientFence, test, reload plugins, test, reload return); both format steps passed.
- Meta-build spec 127/127 when run on its own, with the new code in place.
- Fail-before evidence for the new spec checks is the negative tests: 7 Main-Class mutations, 5 extra sbt files and 2 Java files in the synthetic repo, the third-party provider matrix, and `runtimeEntries` without `httpServices`. All are rejected.
- The module graph is unchanged: services -> core, rag, storage, entityResolution; rag -> core, storageApi.

ASSUMPTIONS:
1. Running the gate in the background is acceptable. It takes about 24 min, more than the 10-min foreground cap; it was still the only sbt process (B6 did the same).
2. sbt 1.12 loads `*.sbt` only directly in a project's base directory, not in its subdirectories, and only the root `project/` is a meta-build. So `modules/<m>/src/*.sbt` is not scanned.
3. Reading `modules/services/.../Main.scala` from the spec is a read of another owner's file, not an edit. It couples the spec to that object's name, which is the purpose of the pin.
4. Rejecting any extra `*.sbt` outright is stricter than an AWS-only check. A future legitimate `.sbt` needs a build-engineer change to `allowedSbtFiles`.

RISKS:
- Cross-owner conflict: the parallel infra-engineer edit (P13B-B7-FOLLOW-02) broke service-engineer's DashboardEventsSpec. Until one side changes, the repository gate fails for every agent.
- R3-09 residuals:
  - The fence reads `Runtime / managedClasspath` only. Internal project class directories (storage, rag, services resources) are not scanned for a `META-INF/services` registration.
  - A third-party client that application code builds programmatically, without registering a service, is caught only if its organization or name trips the existing rules.
- `fencedProblems` now ends with a formatter-wrapped `++ httpServiceProblems(project, entries)`; cosmetic only.
- Stop hook text, verbatim (repeated while the gate ran): "BLOCKED by verify-tests-ran.sh: the test marker is older than your source changes. Newer than last passing check: build.sbt project/src/test/scala/VersionLedgerSpec.scala project/ClasspathFence.scala Run: sbt check and fix failures before stopping. Do not edit .claude/.last-test-run." I did not touch the marker, and the marker is still stale because the gate failed.
- No guard or permission block occurred.

MANUAL ACTION REQUIRED: none from me. The orchestrator must route the DashboardEventsSpec conflict (below), then run one fresh `sbt -batch check`.

BLOCKED-ON OWNER:
- service-engineer (`modules/services/src/test/scala/org/scholarchain/services/DashboardEventsSpec.scala:80`): `queryWith("event like /vector/")` no longer matches the dashboard. Change the marker to the current query, for example `event = 'vector_call'` (observability `main.tf:222`). Also check that `fieldsOf` still picks out `resultCount`, `latencyMs`, `index`, `operation` and `outcome` from the new query. Alternatively, infra-engineer keeps the old marker. The orchestrator picks which side changes.

BLOCKED-ON EVIDENCE: a passing `sbt -batch check` on the combined tree, which needs the DashboardEventsSpec / observability alignment first. My meta-build count (127) is shown only from the standalone `reload plugins; test` run, not from inside a passing gate.

NEXT GATE: after the service-engineer (or infra-engineer) alignment, one fresh `sbt -batch check` (passing, marker written by the gate), then a code-reviewer re-review of P13B-B2-REPAIR-02 (Main-Class pin, R3-03 scan scope, R3-09 service-registration fence).
