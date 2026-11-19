# Work order P13B-B2-REPAIR-01: fence and batch-image repairs from review round 1 (build-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `docs/agent-runs/phase-13b/reviews/part-b-round-01-b1-b2-code-reviewer.md` (APPROVE WITH CONDITIONS), findings P13B-R1-04, -05, -06, -08. All limits and host rules of `work-orders/P13B-B2-build-engineer.md` apply ($0; territory `build.sbt`, `project/*` except `project/Versions.scala` and `project/dependency-ledger*`, `docker/**`, `.gitignore`; one plain Bash command per call; sbt in the foreground, one at a time; never `dangerouslyDisableSandbox`; no Bash command containing "secret", "credentials" or ".key").

## Changes

1. **R1-04 (MINOR): only `url-connection-client`.** `ClasspathFence` rejects, on every fenced module, any `software.amazon.awssdk` artifact whose name ends in `-client` other than `url-connection-client` (for example `aws-crt-client`, `netty-nio-client`, `apache-client`, `apache5-client`), and any artifact of the organization `software.amazon.awssdk.crt`. Pure-function negatives for each.
2. **R1-05 (MINOR): text scan beyond the two files.** A `VersionLedgerSpec` check that every `project/**/*.scala` and `project/**/*.sbt` file other than `project/Dependencies.scala` (and the spec itself, if it must name the string) contains no `software.amazon.awssdk` coordinate, with a negative (synthetic text, for example a `project/Libs.scala` with `kms`).
3. **R1-06 (MINOR): fixed dispatcher in the batch image.** Change the `docker/batch/Dockerfile` ENTRYPOINT to run the fixed main class `org.scholarchain.services.batch.BatchMain` before `"$@"` (for example `["sh", "-c", "exec java $JAVA_OPTS -cp /opt/scholarchain/services.jar org.scholarchain.services.batch.BatchMain \"$@\"", "scholarchain-batch"]`), so run-time arguments land after the main class and can no longer be read as JVM options. service-engineer implements `BatchMain` in P13B-B6 (its work order already says so); until then the image is not runnable, which is unchanged. Update the batch-only spec tests (the `"$@"` contract, the cross-check against the services ENTRYPOINT) and add a negative for an ENTRYPOINT that drops the fixed class.
4. **R1-08 (NIT): fence provenance.** Log each resolved module as `org:name:revision`, and count a classpath entry without a `moduleID` attribute as a problem (with a pure-function negative). The resolved revisions in the log are the input dependency-updater needs for R1-03; after your final `sbt check`, quote the `org:name:revision` lines for storage, rag and services in your report (all of them, verbatim), so the orchestrator can hand them over.

Do not change the module graph, the coordinates or the exclusions.

## Verification and report

`sbt -batch httpClientFence` (paste the log lines with revisions), then `sbt -batch services/assembly` on the final tree (review R1-07: exit code, jar path, size, merge summary), then one final `sbt -batch check`, each in the foreground, one at a time. Report contract (STATUS ... NEXT GATE), FIXED / NOT FIXED per finding, real counts and exit codes.
