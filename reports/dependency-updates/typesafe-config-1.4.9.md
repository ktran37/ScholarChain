# Dependency update report: Versions.typesafeConfig (NEW constant)

Date: 2026-11-05. Agent: dependency-updater. Amendment A, option 3, step 1.

## Change

| Constant | Old | New | Release notes source |
|---|---|---|---|
| `Versions.typesafeConfig` | new | 1.4.9 | https://github.com/lightbend/config/releases (not fetched in this run; version existence verified on Maven Central only) |

File changed: `project/Versions.scala` (one scaladoc plus `val typesafeConfig = "1.4.9"`). No coordinate declared, no other file edited.

## Approval record (quoted)

Path: `docs/agent-runs/phase-03/human-gate-library-typesafeConfig.md`

```text
# Library approval: typesafeConfig

Approved by: Kim Ngan Tran, Nov 5 2026

- Library: com.typesafe:config:1.4.9
- Version constant: Versions.typesafeConfig
- Scope: modules/core, Compile
- Purpose: parse HOCON configuration documents.
```

Record version (1.4.9) equals the constant value (exact x.y.z).

## Vulnerability review for com.typesafe:config:1.4.9

- Maven Central: `https://repo1.maven.org/maven2/com/typesafe/config/1.4.9/config-1.4.9.pom` returned HTTP 200; `maven-metadata.xml` lists latest and release as 1.4.9.
- Licence: Apache-2.0 (from the POM).
- Known CVEs: OSV.dev query (`api.osv.dev/v1/query`, Maven `com.typesafe:config` 1.4.9) returned `{}` (no advisories), 2026-11-05.
- Not verified: NVD, GitHub Advisory Database, and transitive dependencies directly (the library is understood to have no runtime dependencies, but that was not checked in the POM here). No OWASP dependency-check was run.

## Verification

`sbt check` exit 0: 464 core tests passed (0 failed), 76 VersionLedgerSpec tests passed; scalafmt check passed; gate marker recorded. A first run failed scalafmt because the scaladoc line was over the width limit; I shortened the comment and reran.

Caveat: the constant is unreferenced, so `sbt check` does not exercise it and cannot show the value is right. Correctness rests on the approval record match and the Maven Central check above. `VersionLedgerSpec` keeps a hand-written ledger map, so it does not yet see this constant.

## Risks

- build-engineer must declare the coordinate in `project/Dependencies.scala` and add `typesafeConfig` to the `VersionLedgerSpec` ledger map in the same change.
- Release notes were not reviewed.
