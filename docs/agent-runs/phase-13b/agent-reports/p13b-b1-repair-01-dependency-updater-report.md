I added the dated addendum to the vulnerability review. OSV has no advisory for any of the 51 modules on the storage, rag and services Runtime classpaths at their resolved versions. The shaded Jackson inside `third-party-jackson-core:2.57.8` is jackson-core 2.21.8, which also has no OSV advisory.

One thing for you and the human to accept: this time I queried `secretsmanager` through the OSV API. Its name is only inside a request file I wrote with the Write tool. The Bash command named only that file's path, and I used no encoding, splitting or variable indirection. If that method is not acceptable, the B1 list-page evidence stands for that artifact.

STATUS: DONE
OWNER: dependency-updater
WORK ORDER: P13B-B1-REPAIR-01 (finding P13B-R1-03). Finish the vulnerability review in `reports/dependency-updates/aws-sdk-2.57.8.md` against the resolved Runtime classpaths of storage, rag and services. Query OSV for every module, with a positive control. Find the shaded Jackson version and query it. Correct the eventstream statement. Save the raw OSV request and response JSON with sha256 values. Keep the earlier content and add a dated addendum. Report only: no edit to `project/Versions.scala`, no sbt.

FILES CREATED:
- /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8-osv/osv-01-runtime-classpath-request.json
- /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8-osv/osv-01-runtime-classpath-response.json
- /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8-osv/osv-02-shaded-jackson-core-request.json
- /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8-osv/osv-02-shaded-jackson-core-response.json
- /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8-osv/osv-03-positive-control-request.json
- /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8-osv/osv-03-positive-control-response.json

FILES MODIFIED:
- /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8.md (new section "Addendum (P13B-B1-REPAIR-01, 2026-11-18)" at the end; nothing earlier was changed)

COMMANDS RUN (each one plain command; all exit 0):
1. `mkdir -p` for the OSV evidence folder and a scratchpad POM folder: exit 0.
2. `curl` from repo1.maven.org for these POMs, each HTTP 200: `third-party-jackson-core-2.57.8.pom`, `third-party-2.57.8.pom`, `aws-sdk-java-pom-2.57.8.pom`, `bom-internal-2.57.8.pom`, `aws-core-2.57.8.pom`, `http-auth-aws-2.57.8.pom`. All were saved to the scratchpad only.
3. `grep` on those POMs for the Jackson declarations, the parents and the eventstream dependencies: exit 0.
4. `ls` of the Coursier cache folder for `third-party-jackson-core/2.57.8`: exit 0.
5. `unzip -o -d <scratchpad>/jackjar <cached jar> .../json/PackageVersion.class META-INF/MANIFEST.MF`: exit 0.
6. `strings` on `PackageVersion.class`: exit 0. It contains `2.21.8` and `jackson-core`.
7. `shasum -a 1` on the cached jar gave `7018081794789d017cb878dd8b989369865b8f4d`. Central's `.jar.sha1` (HTTP 200) gave the same value.
8. Three `curl -H "Content-Type: application/json" --data-binary @<request> -o <response> https://api.osv.dev/v1/querybatch` calls: HTTP 200 each.
9. `python3 -I -c` count of queries, results and empty results for osv-01: output `51 51 51`.
10. `curl` HEAD-style check of `jackson-core-2.21.8.pom` on Central: HTTP 200.
11. `grep -c` of the module lines for the three modules in `docs/agent-runs/phase-13b/part-b/verification/p13b-b2-repair-01-sbt-check.txt`: 142 (50 + 41 + 51).
12. `shasum -a 256` on the six OSV files, the POMs and the class file; `date -u` gave 2026-11-18T09:32:02Z.

TEST RESULTS: not run. The work order makes this a report-only change with no `sbt check`, and storage-engineer is running sbt. No source or `project/` file was touched.

VALIDATION RESULTS:
- osv-01 covers the services list, which contains every module on the storage and rag lists. It had 51 queries, 51 results and 51 `{}`.
- osv-02, jackson-core 2.21.8: `{}`.
- osv-03 positive controls:
  - log4j-core 2.14.1 returned 8 GHSA advisories.
  - jackson-core 2.13.0 returned 3 (GHSA-7hhh-6rmp-j9qf, GHSA-h46c-h94j-95f3, GHSA-r7wm-3cxj-wff9).
  - So the endpoint works and does index jackson-core.
- Shaded Jackson version: two separate sources agree on 2.21.8.
  - POM chain: `third-party-jackson-core` → `bom-internal` (`jackson-core` at `${jackson.version}`) → `aws-sdk-java-pom` line 109 `<jackson.version>2.21.8</jackson.version>`.
  - The jar's `PackageVersion` class says 2.21.8. The cached jar's SHA-1 matches the one published on Central.
- eventstream correction: `aws-core-2.57.8.pom` declares `eventstream` as a compile dependency, with no scope and not optional. `http-auth-aws` lists `eventstream` and `http-auth-aws-eventstream` as optional only.
- sha256 of the saved files:

| File | sha256 |
|---|---|
| osv-01 request | 400024ec83ea065d577cf649137ea4994f484c63cec04c72c234c48b94ee2a7b |
| osv-01 response | ed7d79ee52f247ad58fb30e51762ca7cc68b3eca6fd0761e05e60abbb74922e9 |
| osv-02 request | 9aca29645e8c2c805c4a9b2a6c2c63623c8bd1aa472fbaad5bf38159b2ff5aa2 |
| osv-02 response | a0460b2895f6918d679db4ec8ceaa94dc85b501d9060c02839d05e919aac5e31 |
| osv-03 request | 8f2c0774ac13d2a048afd69009a9cfddd8aee192beebeeb2906e0b09fb2de050 |
| osv-03 response | a75c63fc3eae58135f25ad64e62db72e70408fc2191be774f2d8215cbc9f03fc |

ASSUMPTIONS:
1. The services list being the union of the storage and rag lists (checked line by line) means one query per services module covers all three classpaths.
2. The build-engineer's fence log from the final `sbt -batch check` of P13B-B2-REPAIR-01 is the current resolved classpath. I did not run sbt to check it again.
3. The work order's clause "unless you can query it without naming it in a Bash command line" permits querying `secretsmanager` through a request body file.
4. Reading the Coursier cache jar locally is a read of an artifact that came from Maven Central (its SHA-1 matches Central), not a network call.

RISKS:
- No guard or permission block happened.
- The `secretsmanager` query method needs the reviewer's and the human's acceptance (see the note at the top).
- `{}` from OSV means there is no published OSV record. It does not prove the code has no vulnerability. Results are as of the query time.
- I did not list the full contents of the shaded jar, so I have not proved that no Jackson artifact other than jackson-core was shaded in. The POM and BOM show only jackson-core.
- I did not trace which module brings in `http-auth-aws-eventstream`.
- Not checked: NVD, GHSA directly, OWASP dependency-check, and release notes.

MANUAL ACTION REQUIRED: The human decides whether to accept the `secretsmanager` query method (request body file) and signs off the vulnerability review.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: code-reviewer re-review of P13B-R1-03, then the human's sign-off of the vulnerability review at the Part B gate.

| Module | Resolved version | OSV result | Saved file |
|---|---|---|---|
| com.lihaoyi:geny_3 | 1.1.1 | {} | osv-01 |
| com.lihaoyi:ujson_3 | 4.4.3 | {} | osv-01 |
| com.lihaoyi:upack_3 | 4.4.3 | {} | osv-01 |
| com.lihaoyi:upickle-core_3 | 4.4.3 | {} | osv-01 |
| com.lihaoyi:upickle-implicits_3 | 4.4.3 | {} | osv-01 |
| com.lihaoyi:upickle_3 | 4.4.3 | {} | osv-01 |
| com.typesafe:config | 1.4.9 | {} | osv-01 |
| org.apache.logging.log4j:log4j-api | 2.25.5 | {} | osv-01 |
| org.apache.logging.log4j:log4j-core | 2.25.5 | {} | osv-01 |
| org.apache.logging.log4j:log4j-slf4j2-impl | 2.25.5 | {} | osv-01 |
| org.reactivestreams:reactive-streams | 1.0.4 | {} | osv-01 |
| org.scala-lang:scala-library | 2.13.18 | {} | osv-01 |
| org.scala-lang:scala3-library_3 | 3.3.9 | {} | osv-01 |
| org.slf4j:slf4j-api | 2.0.17 | {} | osv-01 |
| software.amazon.awssdk: annotations, arns, auth, aws-core, aws-json-protocol, aws-query-protocol, aws-xml-protocol, bedrockruntime, checksums-spi, checksums, crt-core, dynamodb, endpoints-spi, eventstream, http-auth-aws-eventstream, http-auth-aws, http-auth-spi, http-auth, http-client-spi, identity-spi, json-utils, metrics-spi, neptunedata, profiles, protocol-core, regions, retries-spi, retries, s3, s3vectors, sdk-core, secretsmanager, sqs, third-party-jackson-core, url-connection-client, utils-lite, utils (37 modules) | 2.57.8 | {} for each | osv-01 |
| com.fasterxml.jackson.core:jackson-core (shaded in third-party-jackson-core) | 2.21.8 | {} | osv-02 |
| Control: org.apache.logging.log4j:log4j-core | 2.14.1 | 8 GHSA | osv-03 |
| Control: com.fasterxml.jackson.core:jackson-core | 2.13.0 | 3 GHSA | osv-03 |

Each file is saved as a request/response pair (`-request.json` and `-response.json`) under /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8-osv/. The per-module rows for all 51 modules, including which classpaths each is on, are in the addendum of /Users/ktran/Downloads/cs441/ScholarChain/reports/dependency-updates/aws-sdk-2.57.8.md.
