# Work order P13B-B2-REPAIR-03: stale batch Dockerfile comment (build-engineer)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `reviews/part-b-round-08-repairs-code-reviewer.md` P13B-R8-05 (NIT). All limits and host rules of `work-orders/P13B-B2-build-engineer.md` apply.

## Change

`docker/batch/Dockerfile` line 12 says "Until BatchMain exists in the services jar the image is not runnable." BatchMain now exists (`org.scholarchain.services.batch.BatchMain`, families `loader`, `embedding` (worker service only), `entity-resolution`). Correct the comment; keep every check in `VersionLedgerSpec` that reads the Dockerfile passing (do not change any instruction line). Also update the stale `project/Versions.scala` scaladoc reference to the Temurin mirror files only if it is yours to edit (it is not: `Versions.scala` belongs to dependency-updater; leave it and say so).

## Verification and report

One `sbt -batch check`. Report contract (STATUS ... NEXT GATE), real counts and exit code.
