# Work order P13B-B2-REPAIR-02: services Main-Class, build-file scan scope (build-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Sources: `agent-reports/p13b-b6-service-engineer-report.md` (BLOCKED-ON OWNER build-engineer, Main-Class) and `reviews/part-b-round-03-b2r-b7-code-reviewer.md` (P13B-R3-03, R3-09). All limits and host rules of `work-orders/P13B-B2-build-engineer.md` apply ($0; territory `build.sbt`, `project/*` except `project/Versions.scala` and `project/dependency-ledger*`, `docker/**`, `.gitignore`; one plain Bash command per call; sbt in the foreground, one at a time; never `dangerouslyDisableSandbox`; no Bash command containing "secret", "credentials" or ".key").

## Changes

1. **Main-Class.** sbt now discovers two mains in `services` (`org.scholarchain.services.Main`, `org.scholarchain.services.batch.BatchMain`) and `services/assembly/mainClass` is `None`, so `java -jar services.jar` (the services image) would not start. Set `Compile / mainClass` and `assembly / mainClass` to `org.scholarchain.services.Main` on the `services` project; a `VersionLedgerSpec` assertion pins it. Update the stale comment in `docker/services/Dockerfile` (lines 4-5: "services has no main class yet") and keep the spec's Dockerfile checks passing. Run `sbt -batch services/assembly` and show the jar manifest's `Main-Class` line (for example `unzip -p <jar> META-INF/MANIFEST.MF`).
2. **R3-03 (LOW).** Extend the build-source scan to every root `*.sbt` other than `build.sbt`, any `*.sbt` in a subproject base directory (for example `modules/storage/extra.sbt`), and `project/**/*.java`; fail on an AWS SDK coordinate there, or on any such `*.sbt` existing at all (your call, stated). Negatives with synthetic text.
3. **R3-09 (NIT, optional).** Reject on the fenced modules any artifact that provides an AWS SDK `SdkHttpService` from another organization, if you can do it without false positives (for example by name pattern `*-http-client*` outside `software.amazon.awssdk`); otherwise say why not.

## Verification and report

`sbt -batch services/assembly` (exit, path, size, the `Main-Class` manifest line), then one `sbt -batch check`. Report contract (STATUS ... NEXT GATE), FIXED / NOT FIXED per item, real counts and exit codes.
