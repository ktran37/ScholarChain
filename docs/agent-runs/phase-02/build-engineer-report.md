# Phase 02 build-engineer report

Assembled by the orchestrator from the `build-engineer` final reports returned in the Phase 02 review session (3 November 2026). Content is taken from those reports and from the committed tree; it is not new agent output. The original skeleton report behind commit `e745c6b` came from an earlier session and is not available, so the work-order report items in section 2 are taken from the committed tree at `7e4fd00`.

## 1. Report contract

```text
STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: docs/agent-runs/phase-02/prompt.md, plus repair rounds routed by the orchestrator
  from the code-reviewer findings in docs/agent-runs/phase-02/review.md.
FILES CREATED: project/ImageReference.scala
FILES MODIFIED: build.sbt, project/src/test/scala/VersionLedgerSpec.scala
  (docker/services/Dockerfile, .scalafmt.conf, .gitignore, project/plugins.sbt,
  project/build.properties, project/Versions.scala not modified in the repair rounds)
COMMANDS RUN: sbt "reload plugins" "test" (red runs before each fix); sbt fmt;
  sbt scalafmtCheckAll and sbt scalafmtSbtCheck against deliberately misformatted files,
  restored byte-identical; sbt hadoop/Test/dependencyTree; sbt sparkAnalytics/Test/dependencyTree;
  awk line-length scans; sbt check after every round.
TEST RESULTS: final sbt check exit 0; VersionLedgerSpec 76 of 76 passed
  (docs/agent-runs/phase-02/evidence/sbt-check-final-tree.log). Module test steps report
  success with no counts because no module test sources exist yet.
VALIDATION RESULTS: four format-evidence logs with EXIT and sha256 restore checks
  (docs/agent-runs/phase-02/evidence/format-*-misformat.log); no line over 100 columns
  (evidence/line-length-scan.log).
ASSUMPTIONS: see section 4.
RISKS: see section 5.
MANUAL ACTION REQUIRED: none from build-engineer.
BLOCKED-ON OWNER: project/Versions.scala new entries (amendment A, human chose option 3;
  factory-engineer to draft); services Main-Class (service-engineer).
BLOCKED-ON EVIDENCE: failing-step run of the gate (not recorded); base-image digest
  check against the registry (not run).
NEXT GATE: passed. code-reviewer final verdict APPROVE; human gate ACCEPTED (human-gate.md).
```

## 2. Work-order report items (from the committed tree)

### Version ledger (`project/Versions.scala`)

| Name | Value | Notes |
|---|---|---|
| `scala3` | 3.3.9 | Scala 3 LTS; Spark consumed through Scala 2.13 artifacts (`CrossVersion.for3Use2_13`) |
| `spark` | 3.5.9 | `Provided` |
| `hadoop` | 3.4.1 | `Provided` |
| `upickle` | 4.4.3 | the one JSON library |
| `munit` | 1.3.6 | the one test framework, `Test` scope |
| `log4j` | 2.25.5 | `log4j-core` and `log4j-slf4j2-impl`, `Runtime` scope |
| `sbtAssembly` | 2.5.0 | plugin; mirrored in `project/plugins.sbt` |
| `sbtScalafmt` | 2.6.2 | plugin; mirrored in `project/plugins.sbt` |
| `scalafmtCore` | 3.9.10 | mirrored in `.scalafmt.conf` (`runner.dialect = scala3`, `maxColumn = 100`) |
| `sbt` | 1.12.15 | mirrored in `project/build.properties` |
| `temurinTag` / `temurinDigest` | 17.0.20_8-jre-noble / sha256:39d618b8… | mirrored in `docker/services/Dockerfile` |

`VersionLedgerSpec` fails if any mirror literal drifts, if any `%`/`%%` declaration in `build.sbt` uses a version other than a `Versions.*` reference, or if a floating version (`latest`, `+`, ranges, SNAPSHOT) appears in `build.sbt`, `project/plugins.sbt`, `project/build.properties`, or `.scalafmt.conf`.

The ledger header comment still says "owner: build-engineer"; the ratified matrix gives version values to `dependency-updater`. This is a stale comment, not a behavior problem.

### Module dependency graph (`build.sbt`)

```text
core                 (no project dependencies)
hadoop            -> core
entityResolution  -> core            (modules/entity-resolution)
sparkAnalytics    -> core            (modules/spark)
storageApi        -> core            (modules/storage-api)
storage           -> core, storageApi
rag               -> core, storageApi
services          -> core, rag
```

Matches `CLAUDE.md`. No cycles. `VersionLedgerSpec` pins the edges and rejects any extra `dependsOn` anywhere in `build.sbt`.

### Environment input surface

- Build code reads one variable: `SCHOLARCHAIN_IMAGE_TAG` (optional; default `scholarchain-services:local`), validated by `ImageReference.check`. An invalid value fails every sbt load, including `sbt check`.
- `dockerLocal` runs the Docker CLI from `PATH` and inherits the whole process environment, so variables the Docker CLI reads (for example `DOCKER_HOST`) also affect it.
- No secrets, cloud endpoints, or deployment procedures in the build definition.

### Aliases and gate

- `fmt` = `scalafmtAll ; scalafmtSbt`
- `check` = `markTestRun` (the gate: `scalafmtCheckAll`, `scalafmtSbtCheck`, `Test/compile`, `test`, `reload plugins`, meta-build `test`, `reload return`; the marker is written only after every step passes)
- `packageJobs` = `hadoop/assembly ; sparkAnalytics/assembly`
- `dockerLocal` = `services/assembly ; dockerLocalBuild`

Format coverage, from the evidence logs: `scalafmtCheckAll` does not check `project/**` sources; `scalafmtSbtCheck` does (both `project/ImageReference.scala` and the nested spec were caught).

### Packaging choices

- Job jars via sbt-assembly with `Provided` Hadoop and Spark excluded from the jar.
- Services image (`docker/services/Dockerfile`): single stage, Temurin JRE 17 pinned by tag and digest, numeric non-root user `10001:10001`, one `COPY` of `services.jar`, heap as a percentage of the container limit (`-XX:MaxRAMPercentage=75.0`, `-XX:InitialRAMPercentage=25.0`, `-XX:+ExitOnOutOfMemoryError`).
- No local compose file: nothing needs an emulator or test dependency yet.

### Compatibility risks (Scala 3, Hadoop, Spark)

From `sbt hadoop/Test/dependencyTree` and `sbt sparkAnalytics/Test/dependencyTree` (versions unchanged):

- Hadoop test classpath carries `org.slf4j:slf4j-reload4j:1.7.36` (transitive from `hadoop-common`) next to `log4j-slf4j2-impl:2.25.5`, with `slf4j-api` evicted to 2.0.17. Two bindings, one of them SLF4J 1.x against a 2.x API.
- `sparkAnalytics` classpath keeps `org.apache.logging.log4j:log4j-1.2-api:2.20.0` against `log4j-api` 2.25.5.
- "Aligned with EMR 7.x" for Spark and Hadoop is stated in `Versions.scala` without a cited release note.

Both conflicts are recorded as risks in `human-gate.md` and routed to `dependency-updater` in a later phase.

## 3. Repair rounds

| Round | Trigger | Result |
|---|---|---|
| 1 | First review, CHANGES REQUIRED (findings 4, 5, 6, 12, 13, 14, 16; 15 evidence only) | Scope, single-library, edge, Dockerfile, floating-version, and image-reference checks added; 53 tests. A claim that root `scalafmtCheckAll` covers `project/*.scala` was later shown wrong and withdrawn. |
| 2 | Re-review 1, REJECT | Dockerfile final-stage checks, duplicate-scope checks, literal-version parsing, scalacheck in the framework family; 64 tests. The requested meta-build `scalafmtCheckAll` step does not exist ("Not a valid command"); coverage comes from `scalafmtSbtCheck`. |
| 3 | Re-review 2, APPROVE WITH CONDITIONS; bounded round accepted by the human | Nested-file format evidence, COPY/ADD and MaxRAMFraction checks, comment fixes, line length; 67 tests. |
| 4 | Final review, conditions | Parser directives, `ARG` and `$` in ENV, `ONBUILD`; 71 tests. |
| 5 | Final review, conditions | BOM strip, isolating tests for `ARG`, `$`, `# escape=`, `# check=`; 76 tests. A claim that these isolating tests "passed before the change" was withdrawn: the rules exist only in the uncommitted tree at that time, so there was no pre-change run. |
| 6 | Final review, evidence precision | Comment wording, then four format runs re-captured with command, EXIT, and sha256 restore checks into `project/target/format-evidence/` and copied into `evidence/` by the orchestrator. An attempt to write directly into `docs/agent-runs/` (orchestrator instruction) was correctly declined as outside build-engineer's territory. |

## 4. Assumptions

1. The Dockerfile is a single stage; the jar comes only from the build context.
2. `-XX:-UseContainerSupport` is rejected; the default `+UseContainerSupport` is not.
3. The edge check counts every live `dependsOn` in `build.sbt` and requires it to equal the module-block count.
4. Accepted by the human as known gaps (`human-gate.md`): string-matching evasions in the spec (gate-key writer matching, some dependency-declaration forms, comment stripping that is not string-aware) and the runtime `JAVA_OPTS` override.

## 5. Risks

- No failing-step run of the gate is recorded; the "marker only after every step passes" behavior is shown by design and tests.
- Services image cannot start: no Main-Class yet (service-engineer).
- Base-image digest not checked against the registry.
- Module test trees are empty; the 76 tests cover only the meta-build.
- Module `.gitkeep` placeholders were created in module owners' paths (accepted in `human-gate.md`).
