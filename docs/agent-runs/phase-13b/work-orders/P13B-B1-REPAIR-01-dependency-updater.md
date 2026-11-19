# Work order P13B-B1-REPAIR-01: complete the vulnerability review against the resolved classpath (dependency-updater)

Issued by: the orchestrator, 2026-11-18. Phase 13b Part B. Source: `docs/agent-runs/phase-13b/reviews/part-b-round-01-b1-b2-code-reviewer.md` finding P13B-R1-03 (MINOR; condition before the human signs off the vulnerability review). Input: the resolved Runtime classpath of storage, rag and services as `org:name:revision`, quoted verbatim in `docs/agent-runs/phase-13b/agent-reports/p13b-b2-repair-01-build-engineer-report.md` ("Fence log lines") and in `docs/agent-runs/phase-13b/part-b/verification/p13b-b2-repair-01-sbt-check.txt`.

**Report-only change.** Edit only `reports/dependency-updates/aws-sdk-2.57.8.md`. Do **not** edit `project/Versions.scala` in this order (the R1-10 scaladoc NIT is deferred, so no source file changes and no `sbt check` is needed). Do not run sbt: storage-engineer is running sbt.

Allowed network reads: Maven Central (`repo1.maven.org`) POMs and the OSV.dev API, as in B1. No AWS, Anthropic or Voyage call.

## Changes to the report

1. Query OSV (Maven ecosystem, exact resolved version) for every module on the three resolved lists that B1 did not query: at least `aws-query-protocol`, `eventstream`, `http-auth-aws-eventstream`, `retries`, `utils-lite`, `third-party-jackson-core`, `org.reactivestreams:reactive-streams:1.0.4`, and the non-AWS modules (`com.lihaoyi:*`, `com.typesafe:config`, `org.apache.logging.log4j:*`, `org.slf4j:slf4j-api`, `org.scala-lang:*`) for completeness. A positive control as in B1.
2. Identify the Jackson version shaded inside `software.amazon.awssdk:third-party-jackson-core:2.57.8` (for example from its POM, or the parent's `jackson.version` property) and query OSV for `com.fasterxml.jackson.core:jackson-core` at that version; say how you found it.
3. Correct the statement that `eventstream` is not a default dependency (it is on the storage and rag Runtime classpaths).
4. Save the raw OSV request and response bodies for every query under `reports/dependency-updates/aws-sdk-2.57.8-osv/` (JSON files; your territory) and list them with sha256 in the report, so the results can be replayed (CLAUDE.md rule 3).
5. Keep the earlier content; add a dated "Addendum (P13B-B1-REPAIR-01, 2026-11-18)" section.

The `secretsmanager` artifact name triggers the Bash guard: do not name it in any Bash command. Its OSV result stays the orchestrator-supplied list-page evidence from B1 unless you can query it without naming it in a Bash command line; do not encode or indirect around the guard. Say plainly which artifacts were not queried by the API.

## Report

Report contract (STATUS ... NEXT GATE) with a table: module, resolved version, OSV result, saved file.

Host rules: one plain Bash command per call (no `;`, `&&`, `|` or redirects); never `dangerouslyDisableSandbox`; no Bash command containing "secret", "credentials" or ".key".
