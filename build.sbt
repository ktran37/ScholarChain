// ScholarChain build (owner: build-engineer).
//
// Module graph (enforced by dependsOn; sbt rejects cycles at load time):
//   core              -> nothing
//   hadoop            -> core
//   entityResolution  -> core
//   sparkAnalytics    -> core
//   storageApi        -> core          (storage interfaces; rag depends on this, not storage)
//   storage           -> core, storageApi
//   rag               -> core, storageApi
//   services          -> core, rag
//   adversarial       -> core, hadoop, entityResolution, sparkAnalytics, storage, rag, services
//                        (test-only project, including their test helpers).
//                        The sparkAnalytics edge was approved by the human on 2026-11-11,
//                        docs/agent-runs/phase-06/run-status.md.
//                        The storage edge (test scope only) was approved by the human on
//                        2026-11-12, docs/agent-runs/phase-07/run-status.md, section
//                        "Module-graph decision: tests/adversarial -> storage (test scope)".
//                        The rag edge (test scope only) was approved by the human on
//                        2026-11-12, docs/agent-runs/phase-08/run-status.md, section
//                        "Module-graph decision: tests/adversarial -> rag (test scope)".
//                        The services edge (test scope only) was approved by the human on
//                        2026-11-15, docs/agent-runs/phase-11/run-status.md, section
//                        "Module-graph decision: tests/adversarial -> services (test scope)".
//                        storageApi reaches adversarial through storage and rag. No production
//                        module depends on storage, and rag does not depend on storage.
//                        services still depends only on core and rag.
//
// Environment input read by build code: SCHOLARCHAIN_IMAGE_TAG (optional), the image reference for
// `dockerLocal`. Default: scholarchain-services:local. No other variable is read by build code.
// `dockerLocal` runs the `docker` CLI found on PATH and inherits the whole process environment, so
// any variable that the Docker CLI reads (for example DOCKER_HOST) also affects it.
// Paths are resolved from ThisBuild / baseDirectory, never from the working directory.
//
// Versions come only from project/Versions.scala.
// The build contract checks are in project/src/test/scala/VersionLedgerSpec.scala.

import sbt.*
import sbt.Keys.*
import sbtassembly.AssemblyPlugin.autoImport.*
import sbtassembly.{MergeStrategy, PathList}

// Validated by project/ImageReference.scala (tested in VersionLedgerSpec).
val scholarchainImageTag: String = {
  val tag = sys.env.getOrElse("SCHOLARCHAIN_IMAGE_TAG", "scholarchain-services:local")
  ImageReference.check(tag) match {
    case Right(valid) => valid
    case Left(why)    => sys.error(s"SCHOLARCHAIN_IMAGE_TAG is invalid: '$tag' ($why)")
  }
}

// ---- Shared settings -------------------------------------------------------------------------

// JVM options that Spark 3.5 needs on Java 17 when tests run in a forked JVM.
val sparkJavaOpens: Seq[String] = Seq(
  "java.base/java.lang",
  "java.base/java.lang.invoke",
  "java.base/java.lang.reflect",
  "java.base/java.io",
  "java.base/java.net",
  "java.base/java.nio",
  "java.base/java.util",
  "java.base/java.util.concurrent",
  "java.base/java.util.concurrent.atomic",
  "java.base/sun.nio.ch",
  "java.base/sun.nio.cs",
  "java.base/sun.security.action",
  "java.base/sun.util.calendar",
  "java.security.jgss/sun.security.krb5"
).map(p => s"--add-opens=$p=ALL-UNNAMED")

ThisBuild / organization := "org.scholarchain"
ThisBuild / version := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := Versions.scala3
// Warnings are reported but not fatal. -Werror is deliberately not set: Spark and Hadoop
// interop emits deprecation warnings that the team has not yet triaged. Revisit before release.
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked")
ThisBuild / javacOptions ++= Seq("--release", "17")
ThisBuild / Test / fork := true
ThisBuild / Test / javaOptions ++= sparkJavaOpens
// Tests that need AWS carry the MUnit tag "aws" and are excluded from `check`.
ThisBuild / Test / testOptions += Tests.Argument(TestFrameworks.MUnit, "--exclude-tags=aws")

// ---- Dependencies (versions from the ledger only) --------------------------------------------

val upickle = "com.lihaoyi" %% "upickle" % Versions.upickle
val munit = "org.scalameta" %% "munit" % Versions.munit % Test
val log4jCore = "org.apache.logging.log4j" % "log4j-core" % Versions.log4j % Runtime
val log4jSlf4j = "org.apache.logging.log4j" % "log4j-slf4j2-impl" % Versions.log4j % Runtime

// Hadoop and Spark are supplied by the runtime (EMR or local cluster), hence Provided.
val hadoopCommon = "org.apache.hadoop" % "hadoop-common" % Versions.hadoop % Provided
val hadoopMapReduce =
  "org.apache.hadoop" % "hadoop-mapreduce-client-core" % Versions.hadoop % Provided

// Spark publishes only Scala 2.13 artifacts; Scala 3 consumes them through the 2.13 binary.
val sparkCore =
  ("org.apache.spark" %% "spark-core" % Versions.spark % Provided)
    .cross(CrossVersion.for3Use2_13)
val sparkSql =
  ("org.apache.spark" %% "spark-sql" % Versions.spark % Provided)
    .cross(CrossVersion.for3Use2_13)

// ---- Packaging -------------------------------------------------------------------------------

// Organizations whose jars the EMR or Spark runtime already supplies. Job jars leave them out.
val runtimeSuppliedOrgs = Set("org.apache.logging.log4j", "org.slf4j")

val assemblyMerge: Def.Setting[?] = assembly / assemblyMergeStrategy := {
  val previous = (assembly / assemblyMergeStrategy).value
  val rules: PartialFunction[String, MergeStrategy] = {
    case PathList("META-INF", "services", _*) => MergeStrategy.concat
    case PathList("META-INF", xs @ _*)
        if xs.lastOption.exists(_.matches("(?i).*\\.(sf|dsa|rsa|ec)")) =>
      MergeStrategy.discard
    case "module-info.class" => MergeStrategy.discard
  }
  (path: String) => if (rules.isDefinedAt(path)) rules(path) else previous(path)
}

val jobAssemblyExclusions: Def.Setting[?] = assembly / assemblyExcludedJars := {
  (assembly / fullClasspath).value.filter { f =>
    f.get(moduleID.key).exists(m => runtimeSuppliedOrgs.contains(m.organization))
  }
}

// ---- Modules ---------------------------------------------------------------------------------

lazy val commonSettings: Seq[Setting[?]] = Seq(
  libraryDependencies ++= Seq(munit, log4jCore, log4jSlf4j),
  assemblyMerge
)

lazy val core = (project in file("modules/core"))
  .settings(
    commonSettings,
    name := "scholarchain-core",
    libraryDependencies ++= Seq(upickle, Dependencies.typesafeConfig)
  )

lazy val hadoop = (project in file("modules/hadoop"))
  .dependsOn(core)
  .settings(
    commonSettings,
    name := "scholarchain-hadoop",
    libraryDependencies ++= Seq(
      hadoopCommon,
      hadoopMapReduce,
      Dependencies.hadoopMapReduceClientCommon
    ),
    jobAssemblyExclusions
  )

lazy val entityResolution = (project in file("modules/entity-resolution"))
  .dependsOn(core)
  .settings(
    commonSettings,
    name := "scholarchain-entity-resolution"
  )

lazy val adversarial = (project in file("tests/adversarial"))
  .dependsOn(
    core % "compile->compile;test->test",
    hadoop % "compile->compile;test->test",
    entityResolution % "compile->compile;test->test",
    sparkAnalytics % "compile->compile;test->test",
    storage % "compile->compile;test->test",
    rag % "compile->compile;test->test",
    services % "compile->compile;test->test"
  )
  .settings(
    commonSettings,
    name := "scholarchain-adversarial",
    publish / skip := true,
    // Provided jars are not inherited through dependsOn, so the Hadoop and Spark APIs that the
    // tested modules compile against are listed again here (same vals, no new coordinate). Fork and
    // the Spark --add-opens options come from ThisBuild / Test.
    libraryDependencies ++= Seq(hadoopCommon, hadoopMapReduce, sparkCore, sparkSql),
    Test / javaOptions += "-Xmx3g",
    Test / parallelExecution := false
  )

lazy val sparkAnalytics = (project in file("modules/spark"))
  .dependsOn(core)
  .settings(
    commonSettings,
    name := "scholarchain-spark",
    libraryDependencies ++= Seq(sparkCore, sparkSql),
    jobAssemblyExclusions
  )

lazy val storageApi = (project in file("modules/storage-api"))
  .dependsOn(core)
  .settings(
    commonSettings,
    name := "scholarchain-storage-api"
  )

lazy val storage = (project in file("modules/storage"))
  .dependsOn(core, storageApi)
  .settings(
    commonSettings,
    name := "scholarchain-storage"
  )

lazy val rag = (project in file("modules/rag"))
  .dependsOn(core, storageApi)
  .settings(
    commonSettings,
    name := "scholarchain-rag"
  )

lazy val services = (project in file("modules/services"))
  .dependsOn(core, rag)
  .settings(
    commonSettings,
    name := "scholarchain-services"
  )

// ---- The gate --------------------------------------------------------------------------------
// `gateCommands` is the one definition of "passed". Each step runs in order; the first failure
// stops the sequence and nothing after it runs.
// Format evidence, in the order the gate runs the steps. One sbt invocation and one misformatted
// file per log; each log records the command, the misformat, the full sbt output, EXIT, and the
// sha256 of the file before the misformat and after restore. Logs (captured in
// project/target/format-evidence/):
// docs/agent-runs/phase-02/evidence/format-<step>-<ImageReference|nested>-misformat.log
//   scalafmtCheckAll  EXIT=0 in both logs; reported success and did not report
//                     project/ImageReference.scala or
//                     project/src/test/scala/VersionLedgerSpec.scala.
//   scalafmtSbtCheck  EXIT=1 in both logs; reported "1 files must be formatted", naming
//                     project/ImageReference.scala in one log and
//                     project/src/test/scala/VersionLedgerSpec.scala in the other.
// All four logs show RESTORED_IDENTICAL=yes (same sha256 before the misformat and after restore).
// Not evidenced: whether scalafmtSbtCheck covers project/Versions.scala or build.sbt.
// The meta-build has no format command after `reload plugins`. `reload plugins` switches to the
// meta-build so its tests run, and `reload return` switches back.
lazy val gateCommands: Seq[String] = Seq(
  "scalafmtCheckAll",
  "scalafmtSbtCheck",
  "Test/compile",
  "test", // aggregated module tests, including the adversarial project
  "reload plugins",
  "test", // meta-build tests (project/src/test)
  "reload return"
)

// Per-run token. `markTestRun` creates a fresh random nonce, stores it here, and embeds it in the
// queued `markTestRunGatePassed <nonce>` and `markTestRunRecord <nonce>`. Only that queue has it.
lazy val gateNonceKey: AttributeKey[String] = AttributeKey[String]("scholarchainGateNonce")
// Set by `markTestRunGatePassed` with the nonce it verified. `markTestRunRecord` requires it.
lazy val gateVerifiedKey: AttributeKey[String] = AttributeKey[String]("scholarchainGateVerified")

// The repository root, captured from the root project's base directory (set in the root project).
lazy val repoRoot = settingKey[File]("Repository root directory, from the root project base")
// Read by a command through Project.extract, which the unused-key lint cannot see.
Global / excludeLintKeys += repoRoot

// `markTestRun` is a command, not a task. It clears the gate keys, creates the nonce, and queues
// every step of `gateCommands`, then `markTestRunGatePassed` and `markTestRunRecord`. No step runs
// inline: sbt runs the queue, and sbt drops the rest of the queue when one step fails. `check` is
// an alias for `markTestRun`.
lazy val markTestRunCommand: Command = Command.command("markTestRun") { state =>
  // Every step is queued, then the gate-passed command, then the writer. The design relies on a
  // failing step ending the queue, so the later steps and the writer do not run. Each queued
  // command carries this run's nonce. A batch or typed command has no nonce, so it is refused.
  val nonce = java.util.UUID.randomUUID().toString
  val reset = state.remove(gateVerifiedKey).remove(gateNonceKey)
  val armed = reset.put(gateNonceKey, nonce)
  val steps = gateCommands ++ Seq(s"markTestRunGatePassed $nonce", s"markTestRunRecord $nonce")
  val queued: List[Exec] = steps.map(cmd => Exec(cmd, None)).toList
  armed.copy(remainingCommands = queued ++ state.remainingCommands)
}

// Verifies the nonce from `markTestRun` and that the record is the next queued command with the
// same nonce. Any other argument, or no queue from `markTestRun`, is refused.
lazy val markTestRunGatePassedCommand: Command =
  Command.single("markTestRunGatePassed") { (state, nonce) =>
    val stored = state.get(gateNonceKey).contains(nonce)
    val next = state.remainingCommands.headOption.map(_.commandLine)
    require(
      stored && next.contains(s"markTestRunRecord $nonce"),
      "markTestRunGatePassed refused: it runs only from markTestRun"
    )
    state.put(gateVerifiedKey, nonce)
  }

// Removes the nonce and the verified mark first, then writes the marker. If the write throws, the
// key is already gone. Refuses unless gatePassed verified this run's nonce.
lazy val markTestRunRecordCommand: Command =
  Command.single("markTestRunRecord") { (state, nonce) =>
    val verified = state.get(gateVerifiedKey).contains(nonce)
    require(verified, "markTestRunRecord refused: run `markTestRun` (the full gate) instead")
    val cleared = state.remove(gateNonceKey).remove(gateVerifiedKey)
    val repo = Project.extract(cleared).get(LocalRootProject / repoRoot)
    val marker = repo / ".claude" / ".last-test-run"
    IO.createDirectory(marker.getParentFile)
    IO.write(
      marker,
      s"sbt gate passed at ${java.time.Instant.now()} (scala ${Versions.scala3})\n" +
        s"  steps: ${gateCommands.mkString(" ; ")}\n" +
        "  module tests: aggregated over core, hadoop, entityResolution, sparkAnalytics, " +
        "storageApi, storage, rag, services, adversarial\n" +
        "  meta-build tests: project/src/test (VersionLedgerSpec)\n"
    )
    cleared.log.info(s"Recorded passing gate: $marker")
    cleared
  }

lazy val dockerLocalBuild = taskKey[Unit](
  "Builds the local services image from docker/services with the assembled services jar"
)

lazy val root = (project in file("."))
  .aggregate(
    core,
    hadoop,
    entityResolution,
    sparkAnalytics,
    storageApi,
    storage,
    rag,
    services,
    adversarial
  )
  .settings(
    name := "scholarchain",
    publish / skip := true,
    repoRoot := baseDirectory.value,
    commands ++= Seq(markTestRunCommand, markTestRunGatePassedCommand, markTestRunRecordCommand),
    dockerLocalBuild := {
      val jar = (services / assembly).value
      val context = (services / target).value / "docker-context"
      IO.createDirectory(context)
      IO.copyFile(jar, context / "services.jar")
      IO.copyFile(
        (ThisBuild / baseDirectory).value / "docker" / "services" / "Dockerfile",
        context / "Dockerfile"
      )
      val cmd = Seq("docker", "build", "-t", scholarchainImageTag, context.getAbsolutePath)
      streams.value.log.info(s"Running: ${cmd.mkString(" ")}")
      val exit = scala.sys.process.Process(cmd).!
      if (exit != 0) sys.error(s"docker build failed with exit code $exit")
    }
  )

// `fmt` formats sources and build files. `check` is the repository definition of done.
addCommandAlias("fmt", "; scalafmtAll ; scalafmtSbt")
// `check` is the repository definition of done. It is an alias for the marker command, which runs
// `gateCommands` and writes the marker only after all of them pass.
addCommandAlias("check", "markTestRun")
addCommandAlias("packageJobs", "; hadoop/assembly ; sparkAnalytics/assembly")
addCommandAlias("dockerLocal", "; services/assembly ; dockerLocalBuild")
