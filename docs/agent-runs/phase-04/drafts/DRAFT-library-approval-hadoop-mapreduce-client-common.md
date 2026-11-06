# DRAFT, NOT A RECORD: library approval for hadoop-mapreduce-client-common

This file is a draft prepared by the orchestrator (Claude Code) for the human's review. It is NOT the approval record, approves nothing, is unsigned, and carries no authority. Under amendment A (`docs/agents.md`, "Approval record"), the record must be human-written, at exactly this path and name, so that the guard protects it:

`docs/agent-runs/phase-04/human-gate-library-hadoop-hadoop-mapreduce-client-common.md`

Draft first written 2026-11-05; evidence section updated 2026-11-05 (later session). To use it: review it, correct anything wrong, copy the text below the line into that path yourself, and sign it. Raw evidence is in `../verification/dependency-evidence/`. Labels: **ORCH-RAN** = the orchestrator ran it and saved output; **DOC** = read from a named public page; **NOT VERIFIED** = open.

---

# Library approval: hadoop-mapreduce-client-common

Approved by: <your name>, <date>   (UNSIGNED PLACEHOLDER)

- Library: org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1
- Version constant: Versions.hadoop (existing, 3.4.1; no new constant, so no dependency-updater step; only build-engineer declares the coordinate)
- Scope: modules/hadoop, Provided
- Purpose: provide Hadoop's local job runner (`LocalClientProtocolProvider` / `LocalJobRunner`) so the Phase 4 MapReduce jobs run through `Job.waitForCompletion` in local mode during `sbt check` and local sample runs. `hadoop-mapreduce-client-core` (already declared) does not contain it.
- Process deviation to acknowledge: the coordinate was added to `build.sbt` and `project/Dependencies.scala` (uncommitted) BEFORE any approval record existed.

## Evidence

### 1. Artifact identity (ORCH-RAN, Maven Central)
- POM and JAR fetched from `repo1.maven.org/maven2/org/apache/hadoop/hadoop-mapreduce-client-common/3.4.1/`. The POM sha1 (`e0147d88638e3ad71aede95bbe87923f885f3658`) and JAR sha1 (`fbfa07d78395e5c81a3c529ec9b98c1fb4bdb299`) each equal Maven Central's published `.sha1`. A sha1 match proves the download is intact; it is not a signature check (PGP `.asc` not verified).
- The JAR contains `org/apache/hadoop/mapred/LocalClientProtocolProvider.class` and `LocalJobRunner.class`, plus `META-INF/LICENSE.txt` and `NOTICE.txt`. This confirms the purpose above.

### 2. Licence (ORCH-RAN from the published POMs)
- The artifact's own POM and its parent chain (`hadoop-mapreduce-client` 3.4.1, `hadoop-project` 3.4.1) declare no `<licenses>`. The root parent `hadoop-main` 3.4.1 declares **Apache-2.0** (`https://www.apache.org/licenses/LICENSE-2.0.txt`), inherited by the artifact. The JAR's `META-INF/LICENSE.txt` is the Apache License 2.0 text.
- Uncertainty: the inherited declaration plus the bundled text support Apache-2.0 for the artifact itself; third-party licences of the transitive jars were NOT audited one by one (see 3).

### 3. Transitive dependencies (ORCH-RAN: sbt `show hadoop/Test/fullClasspath`; POMs)
- Direct compile dependencies of the artifact's POM: `hadoop-yarn-common`, `hadoop-yarn-client`, `hadoop-mapreduce-client-core` (the rest are test scope).
- `hadoop-yarn-common` 3.4.1 brings (compile): hadoop-yarn-api, hadoop-hdfs-client, hadoop-auth, jersey-core/client/server/json (jersey 1.x), jersey-guice, guice, guice-servlet, jetty-util, jackson (core, databind, jaxrs, jaxb annotations), commons-compress/io/cli/codec, javax servlet and jaxb APIs, reload4j. (`hadoop-yarn-client`'s compile list did not parse from its POM; NOT VERIFIED what it adds, e.g. jetty-client.)
- The resolved `hadoop` module Test classpath has 153 jars (`resolved-test-classpath-jars.txt`). I did NOT diff the classpath with and without the artifact (that needs a build edit), so the exact set it adds is inferred from the POMs, not measured. Most libraries it touches (jersey, jackson-databind, hadoop-shaded-guava) are also declared by `hadoop-common`, which is already in the build.

### 4. Vulnerability findings (ORCH-RAN: OSV `querybatch` on 2026-11-05; `osv-findings.txt`)
- OSV returned no records (this is not proof of no vulnerabilities; OSV returns nothing for coordinates it does not index): hadoop-mapreduce-client-common 3.4.1, hadoop-yarn-common 3.4.1, hadoop-yarn-client 3.4.1, hadoop-common 3.4.1, jersey-server 1.19.4, jersey-json 1.22.0, guice 4.2.3, jetty-client 9.4.53, netty-all 4.1.100, jettison 1.5.4, reload4j 1.2.22.
- Findings on 5 resolved libraries (all in my sample of 16 queried versions, NOT the whole 153 jars): jackson-databind 2.12.7.1 (11, up to HIGH), guava 27.1-jre (3, up to HIGH), zookeeper 3.8.4 (2 HIGH), avro 1.9.2 (2, one CRITICAL: arbitrary code execution when reading Avro data), jetty-server 9.4.53 (3, one HIGH, marked unsupported when assigned).
- Attribution (ORCH-RAN from POMs): `hadoop-common` 3.4.1, already approved and in the build, directly declares jackson-databind, guava, zookeeper, avro and jetty-server. So these findings are reachable WITHOUT the new artifact; the new artifact does not introduce those five libraries (it re-declares jackson-databind through yarn-common, same resolved version). Inferred from POM reading, not measured by a classpath diff: they look like existing exposure rather than exposure created by this approval.
- Not run: the remaining ~137 jars, a full OSV scan of the lockfile, and exploitability analysis. OSV coverage and severities are the database's, not independently confirmed. Nothing here runs a network service or reads Avro/untrusted Jackson input in Phase 4 local runs (code-reading judgement, not tested).

### 5. Scope: Provided (ORCH-RAN)
- `Provided` puts the artifact and its transitives on the compile and test classpaths and keeps them off the runtime and assembly classpaths. Checked: `show hadoop/assembly/fullClasspath` lists 13 jars with no hadoop, jackson, guava, zookeeper, avro, jersey or jetty jar (`assembly-classpath-jars.txt`). So none of the 153-jar set is on the assembly classpath (a built job jar was not opened and inspected). (`runtimeSuppliedOrgs` in `build.sbt` lists only log4j and slf4j; the exclusion is by Provided scope, not by that set.)
- Implications: tests and `sbt hadoop/runMain` see the runner; the job assembly does not. On EMR the cluster supplies Hadoop. `Test`-only scope would also pass `sbt check` but would not serve a local `runMain`; `LocalJobRunnerSpec` needs only the Test classpath. Provided is the existing convention for `hadoop-common` and `hadoop-mapreduce-client-core`, so it keeps the three consistent.

### 6. EMR version compatibility (DOC: AWS EMR 7.5.0 release page; ORCH-RAN lookup)
- **Human decision, 2026-11-06 (relayed in the session, not part of any signed record): target EMR `emr-7.12.0` (Hadoop 3.4.1-amzn-4, AWS standard support until 2027-11-21) and keep the Hadoop build version 3.4.1. The coordinate in this draft therefore stays `org.apache.hadoop:hadoop-mapreduce-client-common:3.4.1`.** The script default was changed accordingly (infra-engineer); see `../proposals/PROPOSAL-emr-release-and-hadoop-version.md` and `../reviews/review-emr-change.md`. The bullets below describe the original 7.5.0 situation and remain as evidence.
- EMR 7.5.0 ships **Hadoop 3.4.0-amzn-1** (AWS-patched, not on Maven Central). The build compiles and tests against **3.4.1** (`Versions.hadoop`).
- Implication: the production jar is compiled against 3.4.1 and runs against 3.4.0-amzn-1 jars supplied by the cluster. A patch-level difference is usually source-compatible, but a 3.4.1-only API used by the code would fail on the cluster with `NoSuchMethodError`/`NoClassDefFoundError`. No test runs against 3.4.0, and no EMR run has been done. The local runner tests prove behaviour on 3.4.1 only. NOT VERIFIED: that no 3.4.1-only API is used; that EMR's Hadoop distribution carries the MapReduce client jars needed (expected, unverified).
- Options that were considered (superseded by the human's decision above): (a) accept the risk on 7.5.0; (b) align `Versions.hadoop` to 3.4.0; (c) choose a newer EMR release. The human chose (c) with `emr-7.12.0`.
- Lifecycle (DOC): the EMR page lists release 7.5.0 standard support until 2026-11-20 and end of support 2026-11-21 (14 days after 2026-11-06). The human chose `emr-7.12.0` (Hadoop 3.4.1-amzn-4, build version unchanged at 3.4.1); the script default now reads `emr-7.12.0` (infra-engineer; see `../proposals/PROPOSAL-emr-release-and-hadoop-version.md`). NOT VERIFIED on a cluster: 7.12.0 behaviour, the MapReduce client jars on the cluster, and acceptance of the release label in the region and account.

## Remaining uncertainties (not resolved by this draft)
1. Licences of the transitive jars (not audited); PGP signatures not verified.
2. The exact set of jars the artifact adds (inferred, not diffed); `hadoop-yarn-client` compile list not parsed.
3. Vulnerability coverage: 16 versions queried of 153 jars; no exploitability or reachability analysis.
4. Hadoop 3.4.1 compile vs the chosen EMR 7.12.0 runtime (3.4.1-amzn-4, same upstream line): untested on a cluster. (The original 7.5.0 / 3.4.0-amzn-1 mismatch no longer applies to the chosen release.)
5. Whether to accept the existing exposure in the five flagged libraries (it pre-exists this artifact via `hadoop-common`) or to track an upgrade separately.
6. The process deviation (dependency added before approval): the human decides whether to accept it.
