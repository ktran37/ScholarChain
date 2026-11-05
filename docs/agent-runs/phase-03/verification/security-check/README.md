# Dependency security evidence for `com.typesafe:config:1.4.9`

Recorded by the orchestrator on 2026-11-05. The human accepted the dated OSV result and the dependency evidence below as the **current security check** for this library, with the limitations listed here.

## Evidence (executed)

| Item | Result | Raw file |
|---|---|---|
| OSV query `POST https://api.osv.dev/v1/query` for Maven `com.typesafe:config` 1.4.9, run by the orchestrator at 2026-11-05T21:25:50Z | HTTP 200, body `{}` (no advisory returned) | `osv-query-com.typesafe-config-1.4.9.json` (sha256 `44136fa3...`) |
| The same query by `dependency-updater` earlier on 2026-11-05 | `{}`; **raw output was not saved** (deferred finding 7); the orchestrator's re-query above is the saved record | (report: `reports/dependency-updates/typesafe-config-1.4.9.md`) |
| POM `config-1.4.9.pom` from Maven Central | HTTP 200; declared dependencies: `config-test-lib_2.12`, `lift-json_2.12`, `junit-interface`, all `<scope>test</scope>`, so no runtime dependencies; licence element `Apache-2.0` | `config-1.4.9.pom` (sha256 `c19fb035...`) |
| `maven-metadata.xml` | `<latest>` and `<release>` are 1.4.9 | `maven-metadata.xml` (sha256 `8e21c033...`) |
| Capture times and hashes | | `capture-notes.txt` |

## What this evidence is, and is not

- **OSV `{}`** means OSV returned no advisory for that exact coordinate at that moment. It is **not** proof that the library has no vulnerability.
- **Apache-2.0 is licence evidence, not security evidence.** It says nothing about vulnerabilities.
- The POM shows **declared** dependencies of the library itself; it does not show what the project's own classpath or the Spark and services fat jars will pull in.

## Limitations (not checked)

- NVD and the GitHub Advisory Database were not queried.
- Release notes and the library's changelog were not reviewed; no source or signature verification of the jar (no `.asc` or checksum check of the jar itself) was done.
- Transitive and classpath conflicts in the `spark` and `services` assemblies were not checked (the dependency is wired into `core` only today).
- No OWASP dependency-check or equivalent scan was run.
- The result is dated 2026-11-05; advisories can appear later. Re-run the OSV query when versions change or before a release.
