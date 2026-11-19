# Work order P13B-B1: new version constant `Versions.awsSdk` (dependency-updater)

Issued by: the orchestrator, 2026-11-17. Phase 13b Part B. Amendment A, option 3, step 1 (`docs/agents.md`, "Approval record").

Basis: `docs/agent-runs/phase-13b/drafts/preparation.md` decision 8 (accepted by the human 2026-11-17).

## Approval records (cite and quote; all human-written, signed 2026-11-17)

One new constant shared by eight artifacts, every record naming the same version `2.57.8`, scope Compile, group `software.amazon.awssdk`:

- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3.md`
- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-dynamodb.md`
- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3vectors.md`
- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-neptunedata.md`
- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-sqs.md`
- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-secretsmanager.md`
- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-url-connection-client.md`
- `docs/agent-runs/phase-13b/human-gate-library-awsSdk-bedrockruntime.md`

Read all eight. If any is missing, unsigned, or names a version other than `2.57.8`, add nothing and return `BLOCKED-ON EVIDENCE` naming the file.

## Change

1. In `project/Versions.scala` only: add `val awsSdk = "2.57.8"` with a one-line scaladoc (AWS SDK for Java v2; shared by the eight Phase 13b artifacts; HTTP client `url-connection-client` only). Keep it within the scalafmt width (the Typesafe Config run failed scalafmt once on a long scaladoc line). Do not change any other constant or any other file under `project/`. Do not declare a coordinate (that is build-engineer, P13B-B2).

## Vulnerability review (public metadata only)

Allowed network reads: Maven Central (`repo1.maven.org`) POM and `maven-metadata.xml`, and the OSV.dev query API. Nothing else. No AWS, Anthropic or Voyage call of any kind ($0 rule).

- For each of the eight artifacts at 2.57.8: POM HTTP status, licence, OSV result.
- From the POMs, list the direct runtime dependencies the service artifacts pull in by default (expected: `netty-nio-client`, `apache-client`, plus shared core modules such as `sdk-core`, `aws-core`, `http-auth-*`, `regions`, `utils`, `eventstream`). Query OSV for those that will remain after build-engineer excludes Netty and Apache (and say plainly which ones you queried and which you did not). State the Netty and Apache exclusion as a build-engineer action for B2, not yours.
- Say what was not checked (NVD, GitHub Advisory Database, full transitive closure, OWASP dependency-check).

## Verification

- `sbt check` once, in the foreground (`sbt -batch check`), nothing else running. Paste the real summary lines (test counts, scalafmt result, exit code).
- Caveat to state: the constant is unreferenced until B2, so `sbt check` does not exercise it, and the hand-written `ledger` map in `VersionLedgerSpec` does not yet see it.

## Report

Write `reports/dependency-updates/aws-sdk-2.57.8.md` in the format of `reports/dependency-updates/typesafe-config-1.4.9.md`, quoting all eight records (at least the `Approved by`, `Date`, `Coordinate`, `Scope` and `Version constant` lines of each). End your final message with the standard report contract (STATUS ... NEXT GATE).

## Host rules

One plain Bash command per call: no `;`, `&&`, `|` or redirects. Run sbt in the foreground, one at a time. Do not set `dangerouslyDisableSandbox` on your own; if a sandboxed sbt hangs, stop and report. Bash commands that contain the words "secret", "credentials" or ".key" are blocked by the guard; use the Read tool to read the `secretsmanager` record. Do not run any Bash command naming the `secretsmanager` artifact and do not work around the guard (no body files, no encoding). Instead, quote the orchestrator-supplied evidence below for that artifact, labelled as fetched by the orchestrator's web-fetch agent, not by you.

## Orchestrator-supplied evidence for `secretsmanager` (web-fetch agent, 2026-11-17)

- `https://repo1.maven.org/maven2/software/amazon/awssdk/secretsmanager/2.57.8/secretsmanager-2.57.8.pom`: HTTP 200, valid POM. No `<licenses>` element; a header XML comment states Apache License 2.0 (`http://aws.amazon.com/apache2.0`). Parent `software.amazon.awssdk:services:2.57.8`. Dependencies (no scope, not optional, version `${awsjavasdk.version}` from the parent, not fetched): `aws-json-protocol`, `protocol-core`, `http-auth-aws`.
- `https://osv.dev/list?ecosystem=Maven&q=software.amazon.awssdk%3Asecretsmanager`: HTTP 200, results table "No results". This is "no results shown", not proof of no advisories; the OSV POST query API was not used for this artifact.
