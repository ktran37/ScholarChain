/** Single version ledger for the ScholarChain build (owner: build-engineer).
  *
  * Every library version used by `build.sbt` is read from this object. The values below marked
  * "Mirror" or "Plugin" must also appear as literals in `project/build.properties` (sbt launcher),
  * `project/plugins.sbt` (sbt-assembly, sbt-scalafmt, meta-build munit), `.scalafmt.conf` (scalafmt
  * core), and `docker/services/Dockerfile` (Temurin image). Those files cannot read this object.
  * `project/src/test/scala/VersionLedgerSpec.scala` fails if any literal drifts.
  *
  * Rules: exact versions only. No `latest`, no ranges, no `+`, no SNAPSHOT.
  */
object Versions {

  /** Scala 3 LTS line. Scala 3 is used for every project; Spark is consumed through Scala 2.13
    * artifacts via `CrossVersion.for3Use2_13`.
    */
  val scala3 = "3.3.9"

  /** Apache Spark, Scala 2.13 artifacts, aligned with the EMR 7.x Spark runtime line. */
  val spark = "3.5.9"

  /** Apache Hadoop, aligned with the EMR 7.x Hadoop runtime line. */
  val hadoop = "3.4.1"

  /** The one JSON library for the codebase (uPickle, Scala 3 artifact `upickle_3`). */
  val upickle = "4.4.3"

  /** The one test framework for the codebase (MUnit, Scala 3 artifact `munit_3`). */
  val munit = "1.3.6"

  /** Logging implementation (Log4j 2 with the SLF4J 2 binding). Runtime scope only. */
  val log4j = "2.25.5"

  /** HOCON configuration parser (Typesafe Config). Library only; Compile scope, `modules/core`. */
  val typesafeConfig = "1.4.9"

  /** AWS SDK for Java v2; shared by the eight Phase 13b artifacts; url-connection-client only. */
  val awsSdk = "2.57.8"

  /** Build plugins. */
  val sbtAssembly = "2.5.0"
  val sbtScalafmt = "2.6.2"

  /** Mirror: `.scalafmt.conf` `version`. Scalafmt core is downloaded by sbt-scalafmt. */
  val scalafmtCore = "3.9.10"

  /** Mirror: `project/build.properties` `sbt.version`. */
  val sbt = "1.12.15"

  /** Mirror: `docker/services/Dockerfile` base image. Pinned Temurin JRE 17 by tag and digest. */
  val temurinTag = "17.0.20_8-jre-noble"
  val temurinDigest = "sha256:39d618b8fda3408cfe792db2b666c0e3db8ea4ae263ab4d0c3805933e5355f45"
}
