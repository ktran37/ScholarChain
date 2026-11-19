# Work order P13B-B2: AWS SDK coordinates, module graph, batch image (build-engineer)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part B. Amendment A, option 3, step 2 (`docs/agents.md`, "Approval record"), plus a module-graph change.

Basis: `docs/agent-runs/phase-13b/drafts/preparation.md` decisions 8, 9, 10, 11 (accepted by the human 2026-11-17, verbatim "accept all decisions, implement bedrock client"). Precondition: P13B-B1 is DONE and `Versions.awsSdk = "2.57.8"` exists in `project/Versions.scala`. If it does not, return `BLOCKED-ON OWNER: dependency-updater` (constant `awsSdk`, version `2.57.8`).

$0: no AWS, Anthropic or Voyage call. Maven Central dependency resolution by sbt and the pinned base image pull by `docker build` (if you run it) are the only network use.

Territory: `build.sbt`, `project/*` except `project/Versions.scala` and `project/dependency-ledger*`, `docker/**`, `.gitignore`. Nothing else. Do not edit `modules/**`, `tests/**`, `scripts/**`, `infra/**`, `CLAUDE.md` or `docs/**`.

## Approval records (read each; check each coordinate against its own record)

`docs/agent-runs/phase-13b/human-gate-library-awsSdk-<artifact>.md` for `s3`, `dynamodb`, `s3vectors`, `neptunedata`, `sqs`, `secretsmanager`, `url-connection-client`, `bedrockruntime`. Each names `software.amazon.awssdk:<artifact>:2.57.8`, scope Compile, a `Module:` line and `Conditions:` (url-connection-client the only HTTP client; Netty and Apache excluded). A missing record or a mismatch (group, artifact, version, scope, module) is `BLOCKED-ON EVIDENCE`. The Bash guard blocks commands containing "secret"; read the `secretsmanager` record with the Read tool.

## Changes

1. **Coordinates in `project/Dependencies.scala`**, one `val` per artifact, each `"software.amazon.awssdk" % "<artifact>" % Versions.awsSdk`, Compile scope, with a scaladoc citing its record path, in the style of the existing entries. Each service client artifact excludes `software.amazon.awssdk:netty-nio-client` and `software.amazon.awssdk:apache5-client`, and `software.amazon.awssdk:apache-client` if any path brings it in. B1 found (`reports/dependency-updates/aws-sdk-2.57.8.md`, "Default runtime dependencies") that the parent `services:2.57.8` POM pulls `apache5-client` and `netty-nio-client` at runtime scope, and that the default Apache client at 2.57.8 is `apache5-client`, not `apache-client`. B1 also found `org.mockito:mockito-junit-jupiter` in `s3-2.57.8.pom` with no `<scope>` (effective scope from `bom-internal`, not fetched): confirm from the resolved classpath that no Mockito artifact reaches Compile or Runtime of `storage` or `services`, and exclude it if it does.
2. **Wiring per the records' `Module:` lines.** `storage`: `s3`, `dynamodb`, `s3vectors`, `neptunedata`, `sqs`, `secretsmanager`, `url-connection-client`. `rag`: `bedrockruntime`, `url-connection-client`. No AWS SDK artifact anywhere else (`storageApi`, `core`, `entityResolution`, `hadoop`, `sparkAnalytics` stay free of it).
3. **Module graph (decision 11).** `services` becomes `.dependsOn(core, rag, storage, entityResolution)`. Unchanged: `rag -> core, storageApi` (rag must still not reach storage, directly or through any production module); `entityResolution -> core`; `storage -> core, storageApi`. Update the graph comment block at the top of `build.sbt`, citing decision 11 and `docs/agent-runs/phase-13b/drafts/preparation.md` (human acceptance 2026-11-17), in the style of the existing edge notes.
4. **HTTP-client fence, mechanical.** Add a check that fails when `io.netty:*`, `software.amazon.awssdk:netty-nio-client`, `software.amazon.awssdk:apache-client`, `software.amazon.awssdk:apache5-client`, `org.apache.httpcomponents*:*` or `org.mockito:*` is on the resolved Runtime classpath of `storage`, `rag` or `services`. Your call how (a task wired into `gateCommands`, or a test over a resolved report); it must run inside `sbt check` and have a negative test or a demonstrated failure. If wiring it into `gateCommands` changes the gate-list assertions in `VersionLedgerSpec`, update those assertions in the same change and say so.
5. **Assembly.** `services/assembly` must succeed with the AWS SDK on the classpath. Add merge rules only for conflicts you actually hit (for example `software/amazon/awssdk/global/handlers/execution.interceptors` concat, `META-INF/io.netty.versions.properties` should not appear at all once Netty is excluded). Run `sbt -batch services/assembly` once and list every rule you added with the conflict that caused it. Hadoop and Spark job jars must not gain the AWS SDK.
6. **`VersionLedgerSpec`** (`project/src/test/scala/VersionLedgerSpec.scala`), the same change:
   - add `awsSdk` to the `ledger` map (or derive the map from `Versions`; your call, stated);
   - the edge assertions: `services -> storage` and `services -> entityResolution` become expected edges; turn the negatives "services depending on storage is rejected" and "a production module depending on storage is rejected" into their correct new form (a production module other than `services` and the test-only `adversarial` depending on `storage` is rejected; `rag` reaching `storage` directly or through a production module is still rejected); keep every other negative;
   - a scope/wiring assertion that the eight AWS SDK coordinates are Compile, declared once, wired only into the modules above;
   - the AWS SDK pulls a shaded Jackson (`third-party-jackson-core`) transitively; the one-JSON-library rule is about declared coordinates, so confirm `jsonPattern` does not flag any declared AWS coordinate, and say so.
7. **Batch image `docker/batch/Dockerfile`.** The batch task definitions (`infra/terraform/modules/runtime/main.tf` around line 441, read only) use image `<batch repository>:<git sha>` and give the entry point at run time as `containerOverrides.command`. Contract: the image holds the services assembly jar (the composition root for the batch entry points, decision 11) and runs `java $JAVA_OPTS -cp /opt/scholarchain/services.jar <command...>`, where `command[0]` is a fully qualified main class (service-engineer defines them in P13B-B6) and the rest are its arguments. Same base image pin (tag and digest) and non-root UID/GID 10001 and percentage heap as `docker/services/Dockerfile`; no shell expansion of the run-time arguments beyond `$JAVA_OPTS`. Extend the Dockerfile checks in `VersionLedgerSpec` (base-image literal equality and the security negatives) to cover the batch Dockerfile too. If you add a `dockerLocal`-style alias for the batch image, update the alias assertions; otherwise do not add one (`scripts/package.sh` is infra-engineer's, P13B-B7).

## Verification

- `sbt -batch check` in the foreground, once at the end (and earlier runs as you need, one at a time). Paste real summary lines: per-project test counts, meta-build test count, scalafmt result, exit code.
- `sbt -batch services/assembly`: exit code, jar path and size; and the evidence for change 4 (the resolved classpath has no Netty or Apache client): show the command and its output.
- Do not run `docker build` unless Docker is already running; if you do not run it, say so.

## Report

Report contract (STATUS ... NEXT GATE). List each coordinate with its record path and the match result, every exclusion, every merge rule, every changed or added test, and any `VersionLedgerSpec` assertion you changed from rejecting to accepting (these are the module-graph change the human reviews). State the residual: CLAUDE.md "Module dependency boundaries" still says `services -> core, rag`; that text is constitutional (factory-engineer, human ratification) and is not yours to edit.

## Host rules

One plain Bash command per call: no `;`, `&&`, `|` or redirects. sbt in the foreground, one at a time. Never set `dangerouslyDisableSandbox`; if a sandboxed sbt hangs, kill only your own sbt and report. Bash commands containing "secret", "credentials" or ".key" are blocked by the guard; do not work around it. If a Spark spec fails with a `sparkDriver` BindException, rerun once and report both runs.
