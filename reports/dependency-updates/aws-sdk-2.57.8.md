# Dependency update report: Versions.awsSdk (NEW constant)

Date: 2026-11-17. Agent: dependency-updater. Work order: `docs/agent-runs/phase-13b/work-orders/P13B-B1-dependency-updater.md`. Amendment A, option 3, step 1.

## Change

| Constant | Old | New | Release notes source |
|---|---|---|---|
| `Versions.awsSdk` | new | 2.57.8 | https://github.com/aws/aws-sdk-java-v2/blob/master/CHANGELOG.md (not fetched in this run; Maven Central was the only allowed source, so the version was checked there only) |

File changed: `project/Versions.scala`, one scaladoc line (98 columns, under `maxColumn = 100`) plus `val awsSdk = "2.57.8"`, placed after `typesafeConfig`. No coordinate declared. No other constant and no other file under `project/` edited.

```scala
  /** AWS SDK for Java v2; shared by the eight Phase 13b artifacts; url-connection-client only. */
  val awsSdk = "2.57.8"
```

## Approval records (quoted)

All eight sit at the exact path `docs/agent-runs/phase-13b/human-gate-library-awsSdk-<artifact>.md`, which is the shared-constant form with an `-<artifact>` suffix. All eight are signed `Approved by: Kim Ngan Tran`, dated 2026-11-17, scope Compile, and name version 2.57.8. Each record's version equals the constant value, an exact x.y.z. The lines below are verbatim. Lines 11 to 13 (Release, Conditions, Basis) are the same in all eight records and are quoted once after the table.

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3.md`

```text
# Library approval: software.amazon.awssdk:s3:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:s3:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage
Purpose: ObjectStore adapter for S3 (Phase 13b, P13B-B4)
```

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-dynamodb.md`

```text
# Library approval: software.amazon.awssdk:dynamodb:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:dynamodb:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage
Purpose: KeyValueStore adapter for DynamoDB (Phase 13b, P13B-B4)
```

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-s3vectors.md`

```text
# Library approval: software.amazon.awssdk:s3vectors:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:s3vectors:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage
Purpose: VectorIndex adapter for S3 Vectors (Phase 13b, P13B-B4)
```

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-neptunedata.md`

```text
# Library approval: software.amazon.awssdk:neptunedata:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:neptunedata:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage
Purpose: Graph adapter for Neptune openCypher over HTTPS with IAM SigV4 (Phase 13b, P13B-B4)
```

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-sqs.md`

```text
# Library approval: software.amazon.awssdk:sqs:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:sqs:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage
Purpose: MessageQueue adapter for the embedding queue (Phase 13b, P13B-B4)
```

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-secretsmanager.md`

```text
# Library approval: software.amazon.awssdk:secretsmanager:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:secretsmanager:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage
Purpose: SecretReader adapter for AWS Secrets Manager: the API token (services), the Anthropic key and the Voyage key (rag and the batch entry points), read at run time with the task role; never printed or logged (Phase 13b, P13B-B4)
```

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-url-connection-client.md`

```text
# Library approval: software.amazon.awssdk:url-connection-client:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:url-connection-client:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: storage, rag
Purpose: The single HTTP client for every AWS SDK client (Phase 13b, P13B-B2, P13B-B4, P13B-B5)
```

### `docs/agent-runs/phase-13b/human-gate-library-awsSdk-bedrockruntime.md`

```text
# Library approval: software.amazon.awssdk:bedrockruntime:2.57.8
Approved by: Kim Ngan Tran
Date: 2026-11-17
Coordinate: software.amazon.awssdk:bedrockruntime:2.57.8
Scope: Compile
Version constant: Versions.awsSdk = "2.57.8" (new; shared by every software.amazon.awssdk artifact approved for Phase 13b)
Module: rag
Purpose: BedrockLanguageModel behind the configurable model switch, offline-tested only (Phase 13b, P13B-B5; decision 10)
```

### Lines that are the same in all eight records

```text
Release: 2.57.8 published on Maven Central 2026-10-30 (checked 2026-11-17; the newest, 2.59.2, was 1 day old and not chosen).
Conditions: AWS SDK for Java v2 with url-connection-client as the only HTTP client (Netty and Apache clients excluded); dependency-updater runs the vulnerability review before adding the constant; build-engineer declares the coordinate in project/Dependencies.scala only after the constant exists.
Basis: Phase 13b preparation (docs/agent-runs/phase-13b/drafts/preparation.md, decisions 8-11, accepted 2026-11-17).
```

Note: all eight record files are untracked in git (git status at session start). They sit at the guarded `human-gate*.md` name. I take them as human-written on that basis and on the orchestrator's statement; I cannot verify authorship.

## Vulnerability review (public metadata only)

Sources: Maven Central (`repo1.maven.org`) and the OSV.dev API (`api.osv.dev/v1/querybatch`), 2026-11-17. No AWS, Anthropic or Voyage call was made.

### The eight approved artifacts at 2.57.8

| Artifact | POM HTTP | Licence | Parent | OSV result | Fetched by |
|---|---|---|---|---|---|
| `s3` | 200 | Apache-2.0 (header comment; no `<licenses>` element) | `services:2.57.8` | `{}` (no advisories) | dependency-updater |
| `dynamodb` | 200 | Apache-2.0 (header comment) | `services:2.57.8` | `{}` | dependency-updater |
| `s3vectors` | 200 | Apache-2.0 (header comment) | `services:2.57.8` | `{}` | dependency-updater |
| `neptunedata` | 200 | Apache-2.0 (header comment) | `services:2.57.8` | `{}` | dependency-updater |
| `sqs` | 200 | Apache-2.0 (header comment) | `services:2.57.8` | `{}` | dependency-updater |
| `url-connection-client` | 200 | Apache-2.0 (header comment) | `http-clients:2.57.8` | `{}` | dependency-updater |
| `bedrockruntime` | 200 | Apache-2.0 (header comment) | `services:2.57.8` | `{}` | dependency-updater |
| `secretsmanager` | 200 | Apache-2.0 (header comment; no `<licenses>` element) | `services:2.57.8` | OSV list page "No results" (POST query API not used) | the orchestrator's web-fetch agent (see below) |

Evidence for `secretsmanager`, supplied by the orchestrator in the work order. The orchestrator's web-fetch agent fetched it on 2026-11-17, not dependency-updater. Quoted from the work order:

> `https://repo1.maven.org/maven2/software/amazon/awssdk/secretsmanager/2.57.8/secretsmanager-2.57.8.pom`: HTTP 200, valid POM. No `<licenses>` element; a header XML comment states Apache License 2.0 (`http://aws.amazon.com/apache2.0`). Parent `software.amazon.awssdk:services:2.57.8`. Dependencies (no scope, not optional, version `${awsjavasdk.version}` from the parent, not fetched): `aws-json-protocol`, `protocol-core`, `http-auth-aws`.
>
> `https://osv.dev/list?ecosystem=Maven&q=software.amazon.awssdk%3Asecretsmanager`: HTTP 200, results table "No results". This is "no results shown", not proof of no advisories; the OSV POST query API was not used for this artifact.

Version existence: `https://repo1.maven.org/maven2/software/amazon/awssdk/s3/maven-metadata.xml` returned HTTP 200. Its `<latest>` and `<release>` read `2.59.3` on 2026-11-17. The approval records cite 2.59.2 as the newest on the date they were checked. A further release has followed since, which does not affect the 2.57.8 approval. I did not grep the metadata file for 2.57.8 (the guard blocked that command; see Risks). The HTTP 200 on each 2.57.8 POM shows the release exists.

OSV control: the same `querybatch` endpoint returned 8 GHSA advisories for `org.apache.logging.log4j:log4j-core` 2.14.1. That shows the endpoint reports Maven advisories, so `{}` above means "no OSV record", not a failed query.

### Default runtime dependencies (from the POMs)

Direct dependencies of the service artifacts (compile scope unless stated):

- From each service POM: `aws-json-protocol` (dynamodb, s3vectors, neptunedata, sqs, bedrockruntime, secretsmanager), `aws-xml-protocol` (s3), `protocol-core`, `http-auth-aws`. dynamodb also lists `profiles` and `retries-spi`. s3 also lists `arns`, `profiles`, `crt-core`, `http-auth`, `identity-spi`, `http-auth-spi`, `checksums`, `checksums-spi`, `retries-spi`, and `software.amazon.awssdk.crt:aws-crt` (optional, so not pulled by default).
- Inherited from the parent `software.amazon.awssdk:services:2.57.8` (`services-2.57.8.pom`, HTTP 200): `sdk-core`, `auth`, `http-auth-spi`, `http-auth`, `identity-spi`, `http-client-spi`, `regions`, `annotations`, `utils`, `aws-core`, `metrics-spi`, `json-utils`, `endpoints-spi`, `retries-spi`, plus, at runtime scope, `apache5-client` and `netty-nio-client`.
- `url-connection-client` (parent `http-clients:2.57.8`): `utils`, `annotations`, `http-client-spi`.

Two findings that differ from the work order's expectation:

1. The default Apache client in 2.57.8 is `software.amazon.awssdk:apache5-client`, not `apache-client`. An exclusion that names only `apache-client` would leave `apache5-client` (and whatever it brings in) on the runtime classpath.
2. `eventstream` is not a default dependency of any approved artifact's POM. It appears only in s3 at test scope, and bedrockruntime does not list it.

Also observed: in `s3-2.57.8.pom`, `org.mockito:mockito-junit-jupiter` is declared with no `<scope>`. Its effective scope comes from `bom-internal` dependencyManagement, which I did not fetch. If that BOM does not set it to test, s3 would pull Mockito in at compile scope. build-engineer should check this in the resolved classpath in B2.

Excluding Netty and Apache is a build-engineer action for P13B-B2, not mine. Per the records it means excluding `software.amazon.awssdk:netty-nio-client` and `software.amazon.awssdk:apache5-client`, and also `apache-client` if any path brings it in.

OSV queried (Maven, version 2.57.8; every result `{}`, no advisories): `sdk-core`, `aws-core`, `auth`, `http-auth-spi`, `http-auth`, `http-auth-aws`, `identity-spi`, `http-client-spi`, `regions`, `annotations`, `utils`, `metrics-spi`, `json-utils`, `endpoints-spi`, `retries-spi`, `aws-json-protocol`, `aws-xml-protocol`, `protocol-core`, `arns`, `profiles`, `crt-core`, `checksums`, `checksums-spi` (23 modules).

Not queried: `netty-nio-client`, `apache5-client`, `apache-client` (to be excluded in B2), `eventstream` (not a default dependency), `aws-crt` (optional), and every third-party transitive dependency of the core modules. For example, I did not read the POMs of `utils`, `sdk-core` and the others, so I have not enumerated libraries such as `slf4j-api` or `reactive-streams` and have not queried OSV for them.

### Not checked

NVD, the GitHub Advisory Database directly (OSV ingests GHSA, but I did not query GHSA separately), the full transitive closure (I read the POMs of the direct and parent modules only, not of the core modules, `bom-internal`, `aws-sdk-java-pom`, or `http-clients`), and OWASP dependency-check. I did not review release notes.

## Verification

`sbt -batch check`, run once in the foreground. The harness moved it to a background task after 180 s. I started no second copy. It ran 23:31 to 23:56 CST on 2026-11-17 and exited 0. Real summary lines:

```text
[info] scalafmt: Checking 4 Scala sources (/Users/ktran/Downloads/cs441/ScholarChain)...
[info] scalafmt: Checking 2 Scala sources (/Users/ktran/Downloads/cs441/ScholarChain)...
[success] Total time: 1 s, completed Nov 17, 2026, 11:31:44 PM
[info] Passed: Total 319, Failed 0, Errors 0, Passed 319
[info] Passed: Total 47, Failed 0, Errors 0, Passed 47
[info] Passed: Total 933, Failed 0, Errors 0, Passed 933
[info] Passed: Total 786, Failed 0, Errors 0, Passed 785, Skipped 1
[info] Passed: Total 299, Failed 0, Errors 0, Passed 299
[info] Passed: Total 145, Failed 0, Errors 0, Passed 145
[info] Passed: Total 101, Failed 0, Errors 0, Passed 101
[info] Passed: Total 209, Failed 0, Errors 0, Passed 209
[info] Passed: Total 1284, Failed 0, Errors 0, Passed 1284
[success] Total time: 1461 s (0:24:21.0), completed Nov 17, 2026, 11:56:06 PM
Test run VersionLedgerSpec finished: 0 failed, 0 ignored, 93 total
[info] Passed: Total 93, Failed 0, Errors 0, Passed 93
[info] Recorded passing gate: /Users/ktran/Downloads/cs441/ScholarChain/.claude/.last-test-run
[exited with code 0]
```

Module tests: 4123 total, 0 failed, 0 errors, 1 skipped (`QueueSplitSpec`, "queue-only partition reproduces every pair of the frozen split manifest". It is an entity-resolution test that this change does not touch. I did not check whether it was skipped before.). `VersionLedgerSpec`: 93 of 93 passed. Both scalafmt checks passed, including the new 98-column scaladoc line. sbt recompiled the meta-build (`project/`) with the new constant.

Caveat: the constant is unreferenced until B2, so `sbt check` does not exercise it and cannot show the value is right. Correctness rests on the eight records matching and on the Maven Central POM checks above. The hand-written 10-entry `ledger` map in `project/src/test/scala/VersionLedgerSpec.scala` does not see `awsSdk` yet.

## Risks

- B2, build-engineer: declare the eight coordinates in `project/Dependencies.scala` with `Versions.awsSdk`, add `awsSdk` to the `VersionLedgerSpec` ledger map in the same change, and exclude `netty-nio-client` and `apache5-client` (not only `apache-client`). Then confirm in the resolved classpath that no Netty, Apache, or compile-scope Mockito artifact remains.
- I did not review the transitive third-party dependencies of the SDK core modules for vulnerabilities.
- For `secretsmanager`, the vulnerability evidence comes from the orchestrator's web-fetch agent and an OSV list page, not from the OSV query API.
- I did not review release notes.
- A guard block on a read-only grep (path under `~/.claude/`) stopped one metadata check. The block text is in the agent report.

## Addendum (P13B-B1-REPAIR-01, 2026-11-18)

Agent: dependency-updater. Work order: `docs/agent-runs/phase-13b/work-orders/P13B-B1-REPAIR-01-dependency-updater.md`, answering review finding P13B-R1-03 (`docs/agent-runs/phase-13b/reviews/part-b-round-01-b1-b2-code-reviewer.md`). Report-only: no source file, no `project/` file, and no sbt run. The sections above are kept as written on 2026-11-17; where this addendum corrects them, this addendum wins.

### Input (provenance)

- Resolved Runtime classpaths, as `org:name:revision`: storage (50 modules), rag (41), services (51), quoted verbatim in `docs/agent-runs/phase-13b/agent-reports/p13b-b2-repair-01-build-engineer-report.md` ("Fence log lines"). The same lines are in `docs/agent-runs/phase-13b/part-b/verification/p13b-b2-repair-01-sbt-check.txt`; `grep -c` for the three modules' `module` lines there returned 142 (50 + 41 + 51).
- The services list is the union of the other two: storage is services minus `bedrockruntime`, and every rag module is on the services list. One query per services module therefore covers all three classpaths.
- Network reads, 2026-11-18 (around 09:30 UTC): `repo1.maven.org` and `api.osv.dev/v1/querybatch` only. No AWS, Anthropic or Voyage call.

### 1. OSV query of the full resolved classpath

Every one of the 51 distinct modules was queried at its exact resolved version, Maven ecosystem, in one `querybatch` request. That includes the modules B1 did not query (`aws-query-protocol`, `eventstream`, `http-auth-aws-eventstream`, `retries`, `utils-lite`, `third-party-jackson-core`, `org.reactivestreams:reactive-streams:1.0.4`, the `com.lihaoyi`, `com.typesafe`, `org.apache.logging.log4j`, `org.slf4j` and `org.scala-lang` modules) and re-queries the 30 that B1 did.

Result: HTTP 200; 51 queries, 51 results, 51 empty (`{}`), counted with `python3 -I` over the saved request and response. No OSV advisory for any module on the storage, rag or services Runtime classpath at its resolved version.

| Module | Resolved version | On classpath of | OSV result |
|---|---|---|---|
| `com.lihaoyi:geny_3` | 1.1.1 | storage, rag, services | `{}` |
| `com.lihaoyi:ujson_3` | 4.4.3 | storage, rag, services | `{}` |
| `com.lihaoyi:upack_3` | 4.4.3 | storage, rag, services | `{}` |
| `com.lihaoyi:upickle-core_3` | 4.4.3 | storage, rag, services | `{}` |
| `com.lihaoyi:upickle-implicits_3` | 4.4.3 | storage, rag, services | `{}` |
| `com.lihaoyi:upickle_3` | 4.4.3 | storage, rag, services | `{}` |
| `com.typesafe:config` | 1.4.9 | storage, rag, services | `{}` |
| `org.apache.logging.log4j:log4j-api` | 2.25.5 | storage, rag, services | `{}` |
| `org.apache.logging.log4j:log4j-core` | 2.25.5 | storage, rag, services | `{}` |
| `org.apache.logging.log4j:log4j-slf4j2-impl` | 2.25.5 | storage, rag, services | `{}` |
| `org.reactivestreams:reactive-streams` | 1.0.4 | storage, rag, services | `{}` |
| `org.scala-lang:scala-library` | 2.13.18 | storage, rag, services | `{}` |
| `org.scala-lang:scala3-library_3` | 3.3.9 | storage, rag, services | `{}` |
| `org.slf4j:slf4j-api` | 2.0.17 | storage, rag, services | `{}` |
| `software.amazon.awssdk:annotations` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:arns` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:auth` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:aws-core` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:aws-json-protocol` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:aws-query-protocol` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:aws-xml-protocol` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:bedrockruntime` | 2.57.8 | rag, services | `{}` |
| `software.amazon.awssdk:checksums-spi` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:checksums` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:crt-core` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:dynamodb` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:endpoints-spi` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:eventstream` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:http-auth-aws-eventstream` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:http-auth-aws` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:http-auth-spi` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:http-auth` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:http-client-spi` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:identity-spi` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:json-utils` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:metrics-spi` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:neptunedata` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:profiles` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:protocol-core` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:regions` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:retries-spi` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:retries` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:s3` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:s3vectors` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:sdk-core` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:secretsmanager` | 2.57.8 | storage, services | `{}` (see note) |
| `software.amazon.awssdk:sqs` | 2.57.8 | storage, services | `{}` |
| `software.amazon.awssdk:third-party-jackson-core` | 2.57.8 | storage, rag, services | `{}` (shaded content: see section 2) |
| `software.amazon.awssdk:url-connection-client` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:utils-lite` | 2.57.8 | storage, rag, services | `{}` |
| `software.amazon.awssdk:utils` | 2.57.8 | storage, rag, services | `{}` |

Saved: request `osv-01-runtime-classpath-request.json`, response `osv-01-runtime-classpath-response.json`. Results are in the same order as the queries.

Note on `secretsmanager`: this time it was queried through the OSV POST API. Its name sits only inside the request body file, which was written with the Write tool; the Bash command line named only the file path, which does not contain the artifact name. No encoding, splitting or variable indirection was used. Its API result (`{}`) replaces the B1 list-page evidence as the primary evidence; the B1 list-page quote above stays as history.

Positive controls (same endpoint, same run): `org.apache.logging.log4j:log4j-core` 2.14.1 returned 8 GHSA advisories (GHSA-3pxv-7cmr-fjr4, GHSA-6hg6-v5c8-fphq, GHSA-7rjr-3q55-vv33, GHSA-8489-44mv-ggj8, GHSA-h383-gmxw-35v2, GHSA-jfh8-c2jp-5v3q, GHSA-p6xc-xr62-6r2g, GHSA-vc5p-v9hr-52mj), and `com.fasterxml.jackson.core:jackson-core` 2.13.0 returned 3 (GHSA-7hhh-6rmp-j9qf, GHSA-h46c-h94j-95f3, GHSA-r7wm-3cxj-wff9). The endpoint reports Maven advisories, including for jackson-core, so `{}` means "no OSV record", not a failed query. Saved: `osv-03-positive-control-request.json`, `osv-03-positive-control-response.json`.

### 2. Shaded Jackson version inside `third-party-jackson-core:2.57.8`: 2.21.8

`third-party-jackson-core` relocates `com.fasterxml.jackson.core` into `software.amazon.awssdk.thirdparty.jackson.core`, so an advisory against `jackson-core` would not match the SDK artifact's name in OSV. I found the shaded version two independent ways, and they agree:

1. POM chain (Maven Central, each HTTP 200):
   - `third-party-jackson-core-2.57.8.pom` (sha256 `669271808bad77b72aeb101e411e5a6f88f8b07d263319ae0938226d6a88be2c`) is a dependency-reduced POM. Its `maven-shade-plugin` includes `com.fasterxml.jackson.core:*` with that relocation, and the jackson-core dependency itself has been removed. Its parent is `software.amazon.awssdk:third-party:2.57.8`, and it imports `bom-internal:${project.version}`.
   - `third-party-2.57.8.pom` (sha256 `e88fbe42f89e5b5026a53c6d63509c2e387857fcd54ed1d8f45c07aff8749c38`): parent `aws-sdk-java-pom`; no Jackson version of its own.
   - `bom-internal-2.57.8.pom` (sha256 `17ae62c885cbea73f1f562a7880462204f937598d736a9173bd03a74680ff6de`), parent `aws-sdk-java-pom:2.57.8`, no override: declares `com.fasterxml.jackson.core:jackson-core` at `${jackson.version}`.
   - `aws-sdk-java-pom-2.57.8.pom` (sha256 `e6f61395e25953e10d9ab9f2d53c584d2cd8a1f3c6af2ffa46f4546d9706e28b`), line 109: `<jackson.version>2.21.8</jackson.version>`.
2. The jar itself: the build's Coursier cache copy of `third-party-jackson-core-2.57.8.jar` has SHA-1 `7018081794789d017cb878dd8b989369865b8f4d`. That equals the `.jar.sha1` published on Maven Central (HTTP 200), so it is the Central artifact. Its class `software/amazon/awssdk/thirdparty/jackson/core/json/PackageVersion.class` (sha256 `10f429bdfa4b09be35fc99ab8c4992780c197de54ff12bfb7b4ea99105d32899`) contains the strings `2.21.8` and `jackson-core`, which is Jackson's own build-time version stamp.

`com.fasterxml.jackson.core:jackson-core:2.21.8` exists on Maven Central (POM HTTP 200). OSV `querybatch` for it, Maven ecosystem: HTTP 200, result `{}`, no advisories. The jackson-core 2.13.0 control above returned 3 advisories, so OSV does index this package. Saved: `osv-02-shaded-jackson-core-request.json`, `osv-02-shaded-jackson-core-response.json`.

Limit: the shade includes `com.fasterxml.jackson.core:*`. With the BOM above, that is jackson-core only; jackson-databind and jackson-annotations are not dependencies of this module (by the POM). I did not list the jar's full contents to prove that no other Jackson artifact was included.

### 3. Correction: `eventstream`

The B1 statement "`eventstream` is not a default dependency of any approved artifact's POM" is wrong for the resolved build. `software.amazon.awssdk:eventstream:2.57.8` and `software.amazon.awssdk:http-auth-aws-eventstream:2.57.8` are on the storage, rag and services Runtime classpaths (fence log lines above). One path, from the POMs: `aws-core-2.57.8.pom` (Maven Central, HTTP 200) declares `eventstream` with no scope and no `<optional>`, so it is a compile dependency of `aws-core`, which every service artifact pulls in through the `services` parent. `http-auth-aws-2.57.8.pom` declares both `eventstream` and `http-auth-aws-eventstream` as `<optional>true</optional>`, so that is not the path. I did not trace which module brings in `http-auth-aws-eventstream`. B1 read only the service POMs and their parent, not the core modules' POMs, which is why it missed this. Both modules return `{}` from OSV (section 1).

### What was not queried by the API

- Nothing on the three resolved lists was left out: all 51 modules went through the OSV POST API, including `secretsmanager`.
- Not on the resolved lists, so not queried: `netty-nio-client`, `apache5-client`, `apache-client` and `software.amazon.awssdk.crt:aws-crt` (excluded or optional; the fence and the assembly check in the build-engineer report show they are absent), and the test, Compile-only and meta-build classpaths.
- Not checked: NVD, GHSA directly, OWASP dependency-check, and release notes (unchanged from B1). OSV results are as of the query time; a later advisory would not appear here.

### Saved OSV evidence

Directory: `reports/dependency-updates/aws-sdk-2.57.8-osv/`. Endpoint for all three: `POST https://api.osv.dev/v1/querybatch`, header `Content-Type: application/json`, body sent with `curl --data-binary @<request file>`, response written with `curl -o`. Replay: send the same request file again and compare (the advisory `modified` timestamps in the control response can change over time).

| File | sha256 |
|---|---|
| `osv-01-runtime-classpath-request.json` | `400024ec83ea065d577cf649137ea4994f484c63cec04c72c234c48b94ee2a7b` |
| `osv-01-runtime-classpath-response.json` | `ed7d79ee52f247ad58fb30e51762ca7cc68b3eca6fd0761e05e60abbb74922e9` |
| `osv-02-shaded-jackson-core-request.json` | `9aca29645e8c2c805c4a9b2a6c2c63623c8bd1aa472fbaad5bf38159b2ff5aa2` |
| `osv-02-shaded-jackson-core-response.json` | `a0460b2895f6918d679db4ec8ceaa94dc85b501d9060c02839d05e919aac5e31` |
| `osv-03-positive-control-request.json` | `8f2c0774ac13d2a048afd69009a9cfddd8aee192beebeeb2906e0b09fb2de050` |
| `osv-03-positive-control-response.json` | `a75c63fc3eae58135f25ad64e62db72e70408fc2191be774f2d8215cbc9f03fc` |

The Maven Central POMs and the extracted class were kept only in the session scratchpad, not in the repository. Their sha256 values are listed in section 2 so they can be re-fetched and compared.

### Addendum risks

- The `secretsmanager` query depends on the request body file carrying the artifact name, which keeps it out of the Bash command line. The reviewer and the human should confirm they accept that method; if not, the B1 list-page evidence stands for that artifact.
- `{}` from OSV means no published OSV record. It does not show the code has no vulnerability.
- No sbt run, so this addendum does not re-verify the classpath. It relies on the build-engineer's fence log from the final `sbt -batch check` of P13B-B2-REPAIR-01.
