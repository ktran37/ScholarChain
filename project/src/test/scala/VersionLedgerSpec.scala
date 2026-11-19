// Build contract test (owner: build-engineer). Runs with `sbt check` (reload plugins, then test).
// Parses each literal mirror exactly and compares it with project/Versions.scala. Needs no AWS.
import munit.FunSuite

import java.nio.file.{Files, Path, Paths}

class VersionLedgerSpec extends FunSuite {

  // The repository root (the parent of the meta-build base directory project/), set by
  // project/plugins.sbt as the scholarchain.root system property.
  private val root: Path = sys.props.get("scholarchain.root") match {
    case Some(p) => Paths.get(p)
    case None    => throw new IllegalStateException("scholarchain.root is not set; run via sbt")
  }

  private def read(relative: String): String = {
    val p = root.resolve(relative)
    assert(Files.isRegularFile(p), s"missing $relative under $root")
    new String(Files.readAllBytes(p), "UTF-8")
  }

  /** The single capture group of `pattern` in `text`. Fails unless the pattern matches exactly
    * once.
    */
  private def capture(text: String, pattern: String, what: String): String = {
    val hits = pattern.r.findAllMatchIn(text).map(_.group(1)).toList
    assertEquals(hits.size, 1, s"$what: expected exactly one match for /$pattern/")
    hits.head
  }

  private val exactVersion = """\d+\.\d+\.\d+"""

  private val ledger: Map[String, String] = Map(
    "scala3" -> Versions.scala3,
    "spark" -> Versions.spark,
    "hadoop" -> Versions.hadoop,
    "upickle" -> Versions.upickle,
    "munit" -> Versions.munit,
    "log4j" -> Versions.log4j,
    "typesafeConfig" -> Versions.typesafeConfig,
    "awsSdk" -> Versions.awsSdk,
    "sbtAssembly" -> Versions.sbtAssembly,
    "sbtScalafmt" -> Versions.sbtScalafmt,
    "scalafmtCore" -> Versions.scalafmtCore,
    "sbt" -> Versions.sbt
  )

  test("every ledger version is an exact x.y.z release with no floating marker") {
    ledger.foreach { case (name, v) =>
      assert(v.matches(exactVersion), s"$name = '$v' is not an exact x.y.z version")
      Seq("latest", "+", "[", "(", "SNAPSHOT", "RC", "-M", "x").foreach { f =>
        assert(!v.contains(f), s"$name = '$v' contains '$f'")
      }
    }
  }

  test("Scala is the Scala 3 LTS line and Spark is the Scala 2.13 line") {
    assert(Versions.scala3.matches("""3\.3\.\d+"""), Versions.scala3)
    assert(Versions.spark.matches("""3\.5\.\d+"""), Versions.spark)
  }

  test("sbt launcher literal in project/build.properties equals the ledger") {
    val text = read("project/build.properties")
    assertEquals(capture(text, """(?m)^sbt\.version=(\S+)\s*$""", "sbt.version"), Versions.sbt)
  }

  test("plugin literals in project/plugins.sbt equal the ledger") {
    val text = read("project/plugins.sbt")
    assertEquals(
      capture(
        text,
        """addSbtPlugin\("com\.eed3si9n" % "sbt-assembly" % "([^"]+)"\)""",
        "sbt-assembly"
      ),
      Versions.sbtAssembly
    )
    assertEquals(
      capture(
        text,
        """addSbtPlugin\("org\.scalameta" % "sbt-scalafmt" % "([^"]+)"\)""",
        "sbt-scalafmt"
      ),
      Versions.sbtScalafmt
    )
    assertEquals(
      capture(text, """"org\.scalameta" %% "munit" % "([^"]+)" % Test""", "munit (meta-build)"),
      Versions.munit
    )
  }

  test("scalafmt literal in .scalafmt.conf equals the ledger and the dialect is scala3") {
    val text = read(".scalafmt.conf")
    assertEquals(
      capture(text, """(?m)^version = (\S+)\s*$""", "scalafmt version"),
      Versions.scalafmtCore
    )
    assertEquals(capture(text, """(?m)^runner\.dialect = (\S+)\s*$""", "dialect"), "scala3")
  }

  // ---- Dockerfiles: the services image and the batch image ------------------------------------

  /** One Dockerfile under check: its path, its exact start instruction, and the java invocation
    * text that a mutation replaces to bypass JAVA_OPTS.
    */
  private case class DockerImage(path: String, start: String, javaCall: String)

  private val servicesStart =
    "ENTRYPOINT [\"sh\", \"-c\", \"exec java $JAVA_OPTS -jar /opt/scholarchain/services.jar\"]"

  /** The fixed dispatcher main class of the batch image (review P13B-R1-06; service-engineer). */
  private val batchMainClass = "org.scholarchain.services.batch.BatchMain"

  /** The batch entry point: java runs the fixed `batchMainClass`, and containerOverrides.command is
    * appended and reaches it as "$@", after the main class, so it cannot be read as a JVM option.
    * sh expands only $JAVA_OPTS.
    */
  private val batchStart =
    "ENTRYPOINT [\"sh\", \"-c\", " +
      "\"exec java $JAVA_OPTS -cp /opt/scholarchain/services.jar " + batchMainClass +
      " \\\"$@\\\"\", " +
      "\"scholarchain-batch\"]"

  private val servicesImage =
    DockerImage("docker/services/Dockerfile", servicesStart, "exec java $JAVA_OPTS -jar")
  private val batchImage =
    DockerImage("docker/batch/Dockerfile", batchStart, "exec java $JAVA_OPTS -cp")

  /** Every Dockerfile in the repository that the checks below cover. */
  private val dockerImages: Seq[DockerImage] = Seq(servicesImage, batchImage)

  /** Problems with the base image line: exactly one FROM eclipse-temurin, equal to the ledger. */
  private def baseImageProblems(text: String): List[String] = {
    val m = """(?m)^FROM eclipse-temurin:(\S+)@(sha256:[0-9a-f]{64})\s*$""".r
      .findAllMatchIn(text)
      .toList
    m match {
      case List(one) =>
        problemsWhen(
          Seq(
            (one.group(1) != Versions.temurinTag) ->
              s"base image tag ${one.group(1)} is not ${Versions.temurinTag}",
            (one.group(2) != Versions.temurinDigest) ->
              s"base image digest ${one.group(2)} is not ${Versions.temurinDigest}"
          )
        )
      case other => List(s"expected exactly one FROM eclipse-temurin line, found ${other.size}")
    }
  }

  test("Temurin base image literal in each Dockerfile equals the ledger tag and digest") {
    dockerImages.foreach(img => assertEquals(baseImageProblems(read(img.path)), Nil, img.path))
    assert(Versions.temurinTag.matches("""17\.0\.\d+_\d+-jre-[a-z]+"""), Versions.temurinTag)
    assert(Versions.temurinDigest.matches("""sha256:[0-9a-f]{64}"""), Versions.temurinDigest)
  }

  test("negative: a base image tag or digest that drifts from the ledger is rejected") {
    dockerImages.foreach { img =>
      val digest = mutate(read(img.path), Versions.temurinDigest, "sha256:" + "0" * 64)
      assert(baseImageProblems(digest).nonEmpty, s"${img.path}: a drifted digest was accepted")
      val tag = mutate(read(img.path), Versions.temurinTag + "@", "17.0.1_1-jre-noble@")
      assert(baseImageProblems(tag).nonEmpty, s"${img.path}: a drifted tag was accepted")
    }
  }

  // ---- Dockerfile: user and effective heap option ----------------------------------------------

  /** Problems in one Dockerfile. Every USER line is checked, not only the first match, and the heap
    * option is checked on the effective JAVA_OPTS value (the last ENV assignment wins).
    * `expectedStart` is the one ENTRYPOINT the image may have (no CMD).
    */
  private def dockerProblems(text: String, expectedStart: String = servicesStart): List[String] = {
    // A leading byte-order mark is not whitespace for trim(), so it is removed before any line is
    // read. Otherwise a BOM would hide a directive on the first line.
    val body = text.stripPrefix("﻿")
    val instructions = body.linesIterator
      .map(_.trim)
      .filter(l => l.nonEmpty && !l.startsWith("#"))
      .toList
    // Parser directives (# syntax=, # escape=, # check=) are comments to the instruction parser
    // but change how the file is read, so they are checked on the raw lines.
    val directives = body.linesIterator
      .map(_.trim)
      .filter(_.matches("(?i)#\\s*(syntax|escape|check)\\s*=.*"))
      .toList
    val args = instructions.filter(_.matches("(?i)ARG\\b.*")).toList
    val onbuild = instructions.filter(_.matches("(?i)ONBUILD\\b.*")).toList
    val users = instructions.filter(_.matches("(?i)USER\\b.*")).toList
    val froms = instructions.filter(_.matches("(?i)FROM\\b.*")).toList
    val starts = instructions.filter(_.matches("(?i)(ENTRYPOINT|CMD)\\b.*")).toList
    // This check constrains COPY and ADD only: exactly one, copying services.jar from the build
    // context to /opt/scholarchain/services.jar. It does not constrain RUN.
    val copies = instructions.filter(_.matches("(?i)(COPY|ADD)\\b.*")).toList
    val expectedCopy = "COPY --chown=10001:10001 services.jar /opt/scholarchain/services.jar"
    val envLines = instructions.filter(_.matches("(?i)ENV\\b.*")).toList
    val envAssignment = "ENV\\s+(\\w+)=\"([^\"]*)\"".r
    val parsed = envLines.map {
      case envAssignment(name, value) => Right(name -> value)
      case other                      => Left(other)
    }
    val unparsed = parsed.collect { case Left(line) => line }
    val effective: Map[String, String] = parsed.collect { case Right(kv) => kv }.toMap
    val javaOpts = effective.getOrElse("JAVA_OPTS", "")
    val percent = "-XX:MaxRAMPercentage=\\d+(\\.\\d+)?".r
    val maxRam = "MaxRAMPercentage".r
    // The image has one stage, so the USER, ENV, and ENTRYPOINT checks below apply to the final
    // stage, which is the whole file. A second FROM is rejected rather than checked per stage.
    problemsWhen(
      Seq(
        directives.nonEmpty ->
          s"parser directives change how the Dockerfile is read; remove: $directives",
        args.nonEmpty ->
          s"ARG is not allowed (it feeds values into the image build): $args",
        onbuild.nonEmpty ->
          s"ONBUILD is not allowed (it runs in any image built from this one): $onbuild",
        envLines.exists(_.contains("$")) ->
          "ENV values must not use $ expansion; write the literal value",
        (froms.size != 1) ->
          s"expected exactly one FROM (one stage), found ${froms.size}",
        (users != List("USER 10001:10001")) ->
          s"USER lines are $users, expected exactly one: USER 10001:10001",
        (starts != List(expectedStart)) ->
          s"ENTRYPOINT/CMD must be exactly the JAVA_OPTS exec form, found $starts",
        (copies != List(expectedCopy)) ->
          s"COPY/ADD must be only the services jar into /opt/scholarchain/services.jar: $copies",
        "MaxRAMFraction".r.findFirstIn(text).isDefined ->
          "-XX:MaxRAMFraction overrides the percentage heap limit; use MaxRAMPercentage only",
        "-XX:-UseContainerSupport".r.findFirstIn(text).isDefined ->
          "-XX:-UseContainerSupport disables the container memory limit the heap percentage uses",
        unparsed.nonEmpty ->
          s"ENV lines not in NAME=value form (effective values unknown): $unparsed",
        (percent.findAllIn(javaOpts).size != 1) ->
          s"effective JAVA_OPTS must set -XX:MaxRAMPercentage exactly once, is '$javaOpts'",
        (maxRam.findAllIn(text).size != 1) ->
          "MaxRAMPercentage must appear exactly once in the Dockerfile",
        effective.values.exists(v =>
          v.contains("-Xmx") || v.contains("MaxHeapSize") || v.contains("MaxRAM=")
        ) -> "an ENV value sets an absolute heap or RAM size that overrides the percentage limit"
      )
    )
  }

  test("each image runs as numeric non-root user with an effective percentage heap limit") {
    dockerImages.foreach { img =>
      assertEquals(dockerProblems(read(img.path), img.start), Nil, img.path)
    }
  }

  /** For each Dockerfile, applies `mutation` to its text and expects the checks to reject it. */
  private def rejectedForEach(what: String)(mutation: String => String): Unit =
    dockerImages.foreach { img =>
      val text = mutation(read(img.path))
      assert(dockerProblems(text, img.start).nonEmpty, s"${img.path}: $what was accepted")
    }

  test("negative: an appended USER root is rejected") {
    rejectedForEach("an appended USER root")(_ + "\nUSER root\n")
  }

  test("negative: a lowercase or numeric root USER is rejected") {
    rejectedForEach("a lowercase user root")(_ + "\nuser root\n")
    rejectedForEach("USER 0:0")(_ + "\nUSER 0:0\n")
  }

  test("negative: a later JAVA_OPTS that drops the percentage heap limit is rejected") {
    rejectedForEach("a later JAVA_OPTS without MaxRAMPercentage")(
      _ + "\nENV JAVA_OPTS=\"-Xmx512m\"\n"
    )
  }

  test("negative: removing the percentage heap limit from JAVA_OPTS is rejected") {
    rejectedForEach("JAVA_OPTS without the percentage limit")(
      mutate(_, "-XX:MaxRAMPercentage=75.0 ", "")
    )
  }

  test("negative: an appended second FROM stage is rejected") {
    rejectedForEach("an appended FROM stage")(_ + "\nFROM eclipse-temurin:17.0.20_8-jre-noble\n")
  }

  test("negative: an appended ENTRYPOINT that adds -Xmx is rejected") {
    rejectedForEach("an appended ENTRYPOINT with -Xmx")(
      _ + "\nENTRYPOINT [\"java\", \"-Xmx2g\", \"-jar\", \"/opt/scholarchain/services.jar\"]\n"
    )
  }

  test("negative: a replaced ENTRYPOINT that bypasses JAVA_OPTS is rejected") {
    dockerImages.foreach { img =>
      val bypass = img.javaCall.replace("$JAVA_OPTS", "-Xmx2g")
      val text = mutate(read(img.path), img.javaCall, bypass)
      assert(
        dockerProblems(text, img.start).nonEmpty,
        s"${img.path}: an ENTRYPOINT that bypasses JAVA_OPTS was accepted"
      )
    }
  }

  test("negative: an appended CMD is rejected") {
    rejectedForEach("an appended CMD")(_ + "\nCMD [\"-Xmx2g\"]\n")
    rejectedForEach("an appended CMD with a default main class")(
      _ + "\nCMD [\"org.example.Main\"]\n"
    )
  }

  test("negative: -XX:-UseContainerSupport in JAVA_OPTS is rejected") {
    rejectedForEach("-XX:-UseContainerSupport")(
      mutate(
        _,
        "-XX:+ExitOnOutOfMemoryError",
        "-XX:-UseContainerSupport -XX:+ExitOnOutOfMemoryError"
      )
    )
  }

  test("negative: an appended COPY to another destination is rejected") {
    rejectedForEach("a COPY to another destination")(_ + "\nCOPY services.jar /tmp/other.jar\n")
  }

  test("negative: an appended ADD that fetches a remote file into the jar path is rejected") {
    rejectedForEach("an ADD of a remote file")(
      _ + "\nADD https://example.com/evil.jar /opt/scholarchain/services.jar\n"
    )
  }

  test("negative: -XX:MaxRAMFraction in JAVA_OPTS is rejected") {
    rejectedForEach("-XX:MaxRAMFraction")(
      mutate(_, "-XX:+ExitOnOutOfMemoryError", "-XX:MaxRAMFraction=1 -XX:+ExitOnOutOfMemoryError")
    )
  }

  test("negative: a leading parser directive (# syntax=...) is rejected") {
    rejectedForEach("a # syntax= parser directive")("# syntax=example.invalid/frontend:1\n" + _)
  }

  test("negative: an ARG that feeds JAVA_OPTS through $ expansion is rejected") {
    rejectedForEach("ARG with $HEAP expansion in JAVA_OPTS")(t =>
      "ARG HEAP=-Xmx2g\n" + mutate(
        t,
        "JAVA_OPTS=\"-XX:MaxRAMPercentage=75.0 ",
        "JAVA_OPTS=\"$HEAP -XX:MaxRAMPercentage=75.0 "
      )
    )
  }

  test("negative: an ONBUILD ADD into the jar path is rejected") {
    rejectedForEach("an ONBUILD ADD")(
      _ + "\nONBUILD ADD https://example.invalid/x /opt/scholarchain/services.jar\n"
    )
  }

  test("negative: an ONBUILD USER root is rejected") {
    rejectedForEach("an ONBUILD USER root")(_ + "\nONBUILD USER root\n")
  }

  test("negative: a byte-order mark before a # syntax= directive is rejected") {
    val text = "﻿# syntax=example.invalid/frontend:1\n"
    rejectedForEach("a BOM-prefixed # syntax= directive")(text + _)
  }

  test("negative: an ARG line alone is rejected") {
    rejectedForEach("an ARG line alone")("ARG HEAP=2g\n" + _)
  }

  test("negative: $ in an ENV value alone is rejected") {
    rejectedForEach("a $ expansion in an ENV value alone")(
      mutate(
        _,
        "JAVA_OPTS=\"-XX:MaxRAMPercentage=75.0 ",
        "JAVA_OPTS=\"$HOME -XX:MaxRAMPercentage=75.0 "
      )
    )
  }

  test("negative: a # escape= parser directive is rejected") {
    rejectedForEach("a # escape= parser directive")("# escape=`\n" + _)
  }

  test("negative: a # check= parser directive is rejected") {
    rejectedForEach("a # check= parser directive")("# check=skip=all\n" + _)
  }

  // ---- Batch image: the run-time command contract ----------------------------------------------

  test("batch image runs the fixed BatchMain and passes the run-time command after it as $@") {
    val starts =
      read(batchImage.path).linesIterator.map(_.trim).filter(_.startsWith("ENTRYPOINT")).toList
    assertEquals(starts, List(batchStart))
    val tail = "-cp /opt/scholarchain/services.jar " + batchMainClass + " \\\"$@\\\"\""
    assert(batchStart.contains(tail), batchStart)
    // `tail` ends with the closing quote of the sh -c script, so the quoted "$@" is its last word
    // and the main class is the only word between the jar and it. "$@" occurs once.
    assertEquals("\\$@".r.findAllIn(batchStart).size, 1)
    assertEquals(batchMainClass.r.findAllIn(batchStart).size, 1)
    assert(!batchStart.contains("-jar"), "the batch image must not use -jar")
  }

  test(
    "negative: an unquoted $@, a $*, or an extra expansion in the batch ENTRYPOINT is rejected"
  ) {
    val quoted = "\\\"$@\\\""
    val batch = read(batchImage.path)
    Seq(
      "unquoted $@" -> mutate(batch, quoted, "$@"),
      "$*" -> mutate(batch, quoted, "$*"),
      "an extra $EXTRA expansion" -> mutate(batch, quoted, "$EXTRA " + quoted),
      "a dropped $0 name" -> mutate(batch, ", \"scholarchain-batch\"]", "]")
    ).foreach { case (what, text) =>
      assert(dockerProblems(text, batchStart).nonEmpty, s"batch ENTRYPOINT with $what was accepted")
    }
  }

  test("negative: a batch ENTRYPOINT that drops, moves or replaces the fixed BatchMain fails") {
    val batch = read(batchImage.path)
    val quoted = "\\\"$@\\\""
    Seq(
      // The pre-R1-06 form: "$@" right after the jar, so command[0] could be a JVM option.
      "a dropped main class" -> mutate(batch, batchMainClass + " ", ""),
      "$@ before the main class" ->
        mutate(batch, batchMainClass + " " + quoted, quoted + " " + batchMainClass),
      "another main class" -> mutate(batch, batchMainClass, "org.example.Main"),
      "a JVM option before the main class" ->
        mutate(batch, batchMainClass + " ", "-Xmx8g " + batchMainClass + " "),
      "a -jar launch" ->
        mutate(batch, "-cp /opt/scholarchain/services.jar " + batchMainClass, "-jar /opt/x.jar")
    ).foreach { case (what, text) =>
      assert(dockerProblems(text, batchStart).nonEmpty, s"batch ENTRYPOINT with $what was accepted")
    }
  }

  test("negative: the services ENTRYPOINT is not accepted for the batch image, nor the reverse") {
    assert(dockerProblems(read(servicesImage.path), batchStart).nonEmpty)
    assert(dockerProblems(read(batchImage.path), servicesStart).nonEmpty)
  }

  // ---- services Main-Class (the services image runs `java -jar`) -------------------------------

  /** The services jar's Main-Class: the HTTP service. sbt discovers two mains in services (this and
    * `batchMainClass`), so neither is chosen unless the build names one (P13B-B6, BLOCKED-ON
    * OWNER).
    */
  private val servicesMainClass = "org.scholarchain.services.Main"

  /** The two settings, each exactly once, inside the services project block. */
  private val mainClassSettings: Seq[String] = Seq(
    "Compile / mainClass := Some(\"" + servicesMainClass + "\")",
    "assembly / mainClass := Some(\"" + servicesMainClass + "\")"
  )

  /** Problems with the services Main-Class in build text: both settings in the services block, each
    * once, and no other live `mainClass` anywhere (no other module, no later override).
    */
  private def mainClassProblems(text: String): List[String] = {
    val live = liveText(text)
    val block = live.split("lazy val ").find(_.startsWith("services ")).getOrElse("")
    val stmts = block.linesIterator.map(statement).toList
    val total = "mainClass".r.findAllIn(live).size
    problemsWhen(
      Seq(
        mainClassSettings.exists(s => stmts.count(_ == s) != 1) ->
          s"the services block must contain each of $mainClassSettings exactly once",
        (total != mainClassSettings.size) ->
          s"build.sbt has $total live mainClass mentions; only the two services settings may"
      )
    )
  }

  test("services sets Compile and assembly mainClass to the HTTP service Main") {
    assertEquals(mainClassProblems(buildText), Nil)
    val src = read("modules/services/src/main/scala/org/scholarchain/services/Main.scala")
    assert(src.linesIterator.contains("package org.scholarchain.services"), "Main's package")
    assert("(?m)^object Main \\{".r.findFirstIn(src).isDefined, "object Main is not declared")
    assert(src.contains("def main(args: Array[String]): Unit"), "Main has no main method")
    val dockerfile = read(servicesImage.path)
    assert(!dockerfile.contains("no main class"), "the services Dockerfile comment is stale")
    assert(dockerfile.contains(servicesMainClass), "the services Dockerfile does not name its main")
    assert(servicesStart.contains(" -jar "), "the services image must start the jar's Main-Class")
  }

  test("negative: a dropped, changed, commented or overridden services mainClass is rejected") {
    val compile = mainClassSettings(0)
    val asm = mainClassSettings(1)
    val batch = "Some(\"" + batchMainClass + "\")"
    Seq(
      "a dropped Compile setting" -> mutate(buildText, compile + ",", ""),
      "a dropped assembly setting" -> mutate(buildText, ",\n    " + asm, ""),
      "a commented assembly setting" -> mutate(buildText, asm, "// " + asm),
      "BatchMain as the Main-Class" ->
        mutate(buildText, asm, asm.replace("Some(\"" + servicesMainClass + "\")", batch)),
      "a duplicate setting" -> mutate(buildText, asm, asm + ",\n    " + asm),
      "a later override" -> (buildText + "\nservices / assembly / mainClass := None\n"),
      "a mainClass on another module" ->
        mutate(
          buildText,
          "name := \"scholarchain-rag\",",
          "name := \"scholarchain-rag\",\n" + asm + ","
        )
    ).foreach { case (what, text) =>
      assert(mainClassProblems(text).nonEmpty, s"$what was accepted")
    }
  }

  // ---- Floating version scan over the mirror files ---------------------------------------------

  /** Problems with floating or non-exact versions in one build-literal file. The version of each
    * plugin is the last quoted value after `%` on its line; build.properties and .scalafmt.conf
    * have one version line each. build.sbt has its own test below.
    */
  private def floatingProblems(name: String, text: String): List[String] = {
    val live = liveText(text)
    val exact = "\\d+\\.\\d+\\.\\d+"
    val words = Seq("latest", "SNAPSHOT")
      .filter(w => live.contains(w))
      .map(w => s"$name contains '$w'")
    val versions: List[String] = name match {
      case "project/plugins.sbt" =>
        live.linesIterator
          .filter(l => l.contains("addSbtPlugin") || l.contains("libraryDependencies"))
          .toList
          .map(l =>
            "%\\s*\"([^\"]*)\"".r.findAllMatchIn(l).toList.lastOption.map(_.group(1)).getOrElse("")
          )
      case "project/build.properties" =>
        "(?m)^sbt\\.version=(\\S+)\\s*$".r.findAllMatchIn(live).map(_.group(1)).toList
      case ".scalafmt.conf" =>
        "(?m)^version = (\\S+)\\s*$".r.findAllMatchIn(live).map(_.group(1)).toList
      case other => List(s"no version rule for $other")
    }
    words.toList ++
      problemsWhen(Seq((versions.isEmpty) -> s"$name has no version literal to check")) ++
      versions
        .filterNot(_.matches(exact))
        .map(v => s"$name has version '$v', not an exact x.y.z")
  }

  test("plugins.sbt, build.properties, and .scalafmt.conf carry only exact versions") {
    assertEquals(floatingProblems("project/plugins.sbt", read("project/plugins.sbt")), Nil)
    assertEquals(
      floatingProblems("project/build.properties", read("project/build.properties")),
      Nil
    )
    assertEquals(floatingProblems(".scalafmt.conf", read(".scalafmt.conf")), Nil)
  }

  test("negative: a floating plugin version is rejected") {
    val text = mutate(read("project/plugins.sbt"), "\"2.5.0\")", "\"2.5.+\")")
    assert(floatingProblems("project/plugins.sbt", text).nonEmpty, "2.5.+ was accepted")
    val snap = mutate(read("project/plugins.sbt"), "\"1.3.6\" % Test", "\"1.3.6-SNAPSHOT\" % Test")
    assert(floatingProblems("project/plugins.sbt", snap).nonEmpty, "SNAPSHOT was accepted")
  }

  test("negative: a floating sbt launcher or scalafmt version is rejected") {
    val sbtText = mutate(read("project/build.properties"), "1.12.15", "1.12.latest")
    assert(floatingProblems("project/build.properties", sbtText).nonEmpty, "latest was accepted")
    val fmt = mutate(read(".scalafmt.conf"), "version = 3.9.10", "version = 3.9.+")
    assert(floatingProblems(".scalafmt.conf", fmt).nonEmpty, "3.9.+ was accepted")
  }

  // ---- Image reference for the local services image --------------------------------------------

  test("the image reference validator accepts registry ports and tagged references") {
    List(
      "scholarchain-services:local",
      "registry.example.com:5000/scholarchain/services:0.1.0",
      "localhost:5000/services:1.0"
    ).foreach(r => assert(ImageReference.check(r).isRight, s"rejected valid reference '$r'"))
  }

  test("the image reference validator rejects untagged, latest, and malformed references") {
    List(
      "scholarchain-services",
      "registry.example.com:5000/scholarchain/services",
      "scholarchain-services:latest",
      "registry.example.com:5000/services:latest",
      "registry.example.com:5000/services:LATEST",
      "Bad/Name:1",
      "x:",
      ""
    ).foreach(r => assert(ImageReference.check(r).isLeft, s"accepted invalid reference '$r'"))
  }

  test("build.sbt validates SCHOLARCHAIN_IMAGE_TAG through ImageReference.check") {
    assert(liveText(buildText).contains("ImageReference.check("), "build.sbt does not call it")
  }

  test("build.sbt contains no quoted literal dependency version and no floating marker") {
    val text = read("build.sbt")
    val literal = """"\d+\.\d+\.\d+"""".r.findAllIn(text).toList
    assertEquals(literal, Nil, "quoted x.y.z literal in build.sbt")
    assert(!text.contains("latest"), "build.sbt mentions latest")
    assert(
      !"\"\\d[^\"\\s]*\\+\"".r.findFirstIn(text).isDefined,
      "build.sbt has a floating '+' version literal"
    )
  }

  // ---- Textual guard over build.sbt ------------------------------------------------------------
  // Each check is a pure function of build text and returns the problems it finds. Each has a
  // negative self-test that mutates or extends the real build text, or uses synthetic text, and
  // expects the check to report it. These tests do not run the gate. A failing-step run of the
  // gate is not recorded.

  private lazy val buildText: String = read("build.sbt")

  private val moduleNames: Seq[String] = Seq(
    "core",
    "hadoop",
    "entityResolution",
    "sparkAnalytics",
    "storageApi",
    "storage",
    "rag",
    "services",
    "adversarial"
  )

  /** The module graph from CLAUDE.md, with the Phase 13b composition-root edges. rag depends on
    * storageApi only, never on storage. services -> storage and services -> entityResolution are
    * decision 11 of docs/agent-runs/phase-13b/drafts/preparation.md, accepted by the human on
    * 2026-11-17 (services is the composition root for the HTTP service and the batch entry points).
    */
  private val expectedEdges: Map[String, Set[String]] = Map(
    "core" -> Set(),
    "hadoop" -> Set("core"),
    "entityResolution" -> Set("core"),
    "sparkAnalytics" -> Set("core"),
    "storageApi" -> Set("core"),
    "storage" -> Set("core", "storageApi"),
    "rag" -> Set("core", "storageApi"),
    "services" -> Set("core", "rag", "storage", "entityResolution"),
    // The sparkAnalytics edge is test-only; approved by the human on 2026-11-11
    // (docs/agent-runs/phase-06/run-status.md, Authorization). The storage edge is test-only;
    // approved by the human on 2026-11-12 (docs/agent-runs/phase-07/run-status.md, Module-graph
    // decision: tests/adversarial -> storage (test scope)). The rag edge is test-only; approved by
    // the human on 2026-11-12 (docs/agent-runs/phase-08/run-status.md, Module-graph decision:
    // tests/adversarial -> rag (test scope)). The services edge is test-only; approved by the
    // human on 2026-11-15 (docs/agent-runs/phase-11/run-status.md, Module-graph decision:
    // tests/adversarial -> services (test scope)).
    "adversarial" ->
      Set("core", "hadoop", "entityResolution", "sparkAnalytics", "storage", "rag", "services")
  )

  /** The projects that ship. Only the test-only adversarial project is left out. */
  private val productionModules: Set[String] = moduleNames.toSet - "adversarial"

  /** Every project that `module` reaches through dependsOn, directly or transitively. */
  private def reachable(edges: Map[String, Set[String]], module: String): Set[String] = {
    @annotation.tailrec
    def loop(frontier: Set[String], seen: Set[String]): Set[String] =
      if (frontier.isEmpty) seen
      else {
        val next = frontier.flatMap(m => edges.getOrElse(m, Set.empty[String])) -- seen
        loop(next, seen ++ next)
      }
    loop(Set(module), Set.empty)
  }

  /** The one production module that may reach storage: the composition root (decision 11). */
  private val compositionRoot = "services"

  /** Problems with the rag edges: only services (production) and adversarial (test-only, with the
    * test-helper scope) may depend on rag; rag never reaches storage, directly or transitively; and
    * no production module other than the composition root (services) reaches storage.
    */
  private def ragEdgeProblems(text: String): List[String] = {
    val edges = projectEdges(text)
    val onRag = edges.collect { case (m, deps) if deps("rag") => m }.toSet
    val adversarialRag =
      edgeEntries(text).getOrElse("adversarial", Nil).filter(_.split("%")(0).trim == "rag")
    val productionOnStorage =
      productionModules.filter(m => reachable(edges, m).contains("storage")) - "storage" -
        compositionRoot
    problemsWhen(
      Seq(
        (onRag != Set("services", "adversarial")) ->
          s"only services and adversarial may depend on rag; modules on rag: $onRag",
        (adversarialRag != List(s"rag % $testHelperScope")) ->
          s"adversarial must depend on rag once, as rag % $testHelperScope: $adversarialRag",
        reachable(edges, "rag").contains("storage") ->
          "rag reaches storage (directly or transitively); rag may use storageApi only",
        productionOnStorage.nonEmpty ->
          ("production modules other than services that reach storage (directly or " +
            s"transitively): $productionOnStorage")
      )
    )
  }

  /** The one scope with which the test-only adversarial project reaches a module's test helpers. */
  private val testHelperScope = "\"compile->compile;test->test\""

  /** Each module's dependsOn entries, trimmed, exactly as written (name plus any scope). */
  private def edgeEntries(text: String): Map[String, List[String]] =
    moduleBlocks(text).map { case (name, calls) =>
      name -> calls.flatMap(_.split(",").map(_.trim).filter(_.nonEmpty))
    }.toMap

  /** Problems with the storage edge: only services (the composition root, plain Compile edge) and
    * the test-only adversarial project (test-helper scope) may depend on storage, and adversarial
    * must stay a test-only, unpublished project.
    */
  private def storageEdgeProblems(text: String): List[String] = {
    val entries = edgeEntries(text)
    val onStorage = projectEdges(text).collect { case (m, deps) if deps("storage") => m }.toSet
    def storageEntries(m: String) =
      entries.getOrElse(m, Nil).filter(_.split("%")(0).trim == "storage")
    val adversarialStorage = storageEntries("adversarial")
    val servicesStorage = storageEntries(compositionRoot)
    val adversarialBlock =
      liveText(text).split("lazy val ").find(_.startsWith("adversarial ")).getOrElse("")
    val scopeMessage = s"adversarial must depend on storage once, as storage % $testHelperScope"
    problemsWhen(
      Seq(
        (onStorage != Set(compositionRoot, "adversarial")) ->
          s"only services and adversarial may depend on storage; modules on storage: $onStorage",
        (servicesStorage != List("storage")) ->
          s"services must depend on storage once, as a plain Compile edge: $servicesStorage",
        (adversarialStorage != List(s"storage % $testHelperScope")) ->
          s"$scopeMessage: $adversarialStorage",
        (!adversarialBlock.contains("publish / skip := true")) ->
          "the adversarial project must not be published",
        Files.exists(root.resolve("tests/adversarial/src/main")) ->
          "tests/adversarial has a src/main tree; it must stay a test-only project"
      )
    )
  }

  /** Each module's `lazy val` block, as (name, every `.dependsOn(...)` argument list in it). */
  private def moduleBlocks(text: String): List[(String, List[String])] =
    liveText(text)
      .split("lazy val ")
      .toList
      .drop(1)
      .flatMap { chunk =>
        val header =
          """^(\w+)\s*=\s*\(project in file\("(?:modules/[^"]+|tests/adversarial)"\)\)""".r
        header.findFirstMatchIn(chunk).map { h =>
          val calls = """\.dependsOn\(([^)]*)\)""".r
            .findAllMatchIn(chunk)
            .map(_.group(1))
            .toList
          h.group(1) -> calls
        }
      }

  /** Each module's dependsOn set: the union of every `.dependsOn(...)` in its block. */
  private def projectEdges(text: String): Map[String, Set[String]] =
    moduleBlocks(text).map { case (name, calls) =>
      name -> calls.flatMap(_.split(",").map(_.split("%")(0).trim).filter(_.nonEmpty)).toSet
    }.toMap

  private def checkEdges(text: String): List[String] = {
    val blocks = moduleBlocks(text)
    val names = blocks.map(_._1)
    val chained = blocks.filter(_._2.size > 1).map(_._1)
    // Every live `dependsOn` word in the build must sit inside a module block, so a stray call
    // after the root block, or anywhere else, is counted and rejected.
    val allCalls = "dependsOn".r.findAllIn(liveText(text)).size
    val blockCalls = blocks.map(_._2.size).sum
    problemsWhen(
      Seq(
        (names.distinct.size != names.size) -> s"a module name is declared more than once: $names",
        (chained.nonEmpty) ->
          s"these modules have more than one .dependsOn call (chained edges): $chained",
        (allCalls != blockCalls) ->
          s"$allCalls dependsOn occurrences in build.sbt, but only $blockCalls are module edges",
        (projectEdges(text) != expectedEdges) ->
          s"module graph is ${projectEdges(text)}, expected $expectedEdges"
      )
    )
  }

  private val expectedGate: Seq[String] = Seq(
    "\"scalafmtCheckAll\"",
    "\"scalafmtSbtCheck\"",
    "\"Test/compile\"",
    "\"httpClientFence\"",
    "\"test\"",
    "\"reload plugins\"",
    "\"test\"",
    "\"reload return\""
  )

  /** Removes a `//` line comment. Build code in this repository has no `//` inside strings here. */
  private def stripLineComment(line: String): String = {
    val i = line.indexOf("//")
    if (i >= 0) line.substring(0, i) else line
  }

  /** build.sbt as code: block comments removed, then line comments removed. */
  private def liveLines(text: String): List[String] =
    text.replaceAll("(?s)/\\*.*?\\*/", "").linesIterator.map(stripLineComment).toList

  private def liveText(text: String): String = liveLines(text).mkString("\n")

  /** A line as a statement: comment-free, trimmed, without a trailing comma. */
  private def statement(line: String): String = stripLineComment(line).trim.stripSuffix(",")

  private def headerIndex(lines: List[String], header: String): Int =
    lines.indexWhere(_.contains(header))

  private def occurrences(lines: List[String], needle: String): Int =
    lines.count(_.contains(needle))

  /** Lines from the line containing `header` through its closing brace. Empty if absent. */
  private def blockAt(lines: List[String], header: String): List[String] = {
    val i = headerIndex(lines, header)
    if (i < 0) Nil else braceBlock(lines.drop(i))
  }

  /** Lines from `lines.head` through the line where the brace depth returns to zero. */
  private def braceBlock(lines: List[String]): List[String] = {
    var depth = 0
    var opened = false
    val out = scala.collection.mutable.ListBuffer.empty[String]
    var done = false
    val it = lines.iterator
    while (!done && it.hasNext) {
      val line = it.next()
      out += line
      line.foreach {
        case '{' =>
          depth += 1
          opened = true
        case '}' => depth -= 1
        case _   => ()
      }
      if (opened && depth == 0) done = true
    }
    out.toList
  }

  /** Needles that are absent from the statements. */
  private def missing(stmts: List[String], required: Seq[String]): List[String] =
    required.filterNot(stmts.contains).toList

  /** True when each needle is a statement, occurs exactly once, and they appear in this order. */
  private def orderedOnce(stmts: List[String], needles: Seq[String]): Boolean = {
    val counts = needles.map(n => stmts.count(_ == n))
    val at = needles.map(n => stmts.indexOf(n))
    counts.forall(_ == 1) && at.zip(at.drop(1)).forall { case (a, b) => a < b }
  }

  /** Each (condition, message) whose condition holds contributes its message. */
  private def problemsWhen(checks: Seq[(Boolean, String)]): List[String] =
    checks.collect { case (true, msg) => msg }.toList

  /** Swaps the lines whose statements are `a` and `b`. The mutation keeps every other line. */
  private def swapLines(text: String, a: String, b: String): String = {
    val lines = text.linesIterator.toVector
    val ia = lines.indexWhere(l => statement(l) == a)
    val ib = lines.indexWhere(l => statement(l) == b)
    assert(ia >= 0 && ib >= 0, s"self-test setup: '$a' or '$b' is not a statement in build.sbt")
    lines.updated(ia, lines(ib)).updated(ib, lines(ia)).mkString("\n")
  }

  private def mutate(text: String, from: String, to: String): String = {
    assert(text.contains(from), s"self-test setup: '$from' is not in build.sbt")
    text.replace(from, to)
  }

  private def checkGateList(text: String): List[String] = {
    val lines = liveLines(text)
    val start = headerIndex(lines, "lazy val gateCommands")
    val items =
      if (start < 0) Nil
      else
        lines
          .drop(start + 1)
          .takeWhile(l => stripLineComment(l).trim != ")")
          .map(statement)
          .filter(_.nonEmpty)
    problemsWhen(
      Seq(
        (start < 0) -> "gateCommands is not defined",
        (start >= 0 && items != expectedGate) -> s"gateCommands is $items, expected $expectedGate"
      )
    )
  }

  // The three gate commands. Each header must occur once, as a live line.
  private val markHeader = "Command.command(\"markTestRun\")"
  private val gateHeader = "Command.single(\"markTestRunGatePassed\")"
  private val recordHeader = "Command.single(\"markTestRunRecord\")"

  // markTestRun: nonce first, then clear, then arm, then queue, then return.
  private val markNonce = "val nonce = java.util.UUID.randomUUID().toString"
  private val markReset = "val reset = state.remove(gateVerifiedKey).remove(gateNonceKey)"
  private val markArm = "val armed = reset.put(gateNonceKey, nonce)"
  private val markSteps =
    "val steps = gateCommands ++ " +
      "Seq(s\"markTestRunGatePassed $nonce\", s\"markTestRunRecord $nonce\")"
  private val markQueue = "val queued: List[Exec] = steps.map(cmd => Exec(cmd, None)).toList"
  private val markCopy = "armed.copy(remainingCommands = queued ++ state.remainingCommands)"

  // gatePassed: the nonce must be this run's, and the record must be queued next with it.
  private val gpStored = "val stored = state.get(gateNonceKey).contains(nonce)"
  private val gpNext = "val next = state.remainingCommands.headOption.map(_.commandLine)"
  private val gpCond = "stored && next.contains(s\"markTestRunRecord $nonce\")"
  private val gpPut = "state.put(gateVerifiedKey, nonce)"

  // record: verified first, then clear the nonce and the mark, then write, then log and return.
  private val rcVerified = "val verified = state.get(gateVerifiedKey).contains(nonce)"
  private val rcRequire =
    "require(verified, \"markTestRunRecord refused: run `markTestRun` (the full gate) instead\")"
  private val rcClear = "val cleared = state.remove(gateNonceKey).remove(gateVerifiedKey)"
  private val rcRepo = "val repo = Project.extract(cleared).get(LocalRootProject / repoRoot)"
  private val rcWrite = "IO.write("
  private val rcLog = "cleared.log.info(s\"Recorded passing gate: $marker\")"

  private def checkMarkTestRun(text: String): List[String] = {
    val lines = liveLines(text)
    val block = blockAt(lines, markHeader)
    val stmts = block.map(statement)
    val order = Seq(markNonce, markReset, markArm, markSteps, markQueue, markCopy)
    problemsWhen(
      Seq(
        (occurrences(lines, markHeader) != 1) -> "markTestRun must be defined exactly once",
        (occurrences(lines, "markTestRun :=") > 0) -> "markTestRun is still a task, not a command",
        (occurrences(lines, "if (false)") + occurrences(lines, "if(false)") > 0) ->
          "dead code: an `if (false)` branch is present",
        (block.exists(_.contains("Command.process"))) ->
          "markTestRun must not run steps inline; sbt's queue must run them",
        (!orderedOnce(stmts, order)) ->
          "markTestRun must create the nonce, clear, arm, queue, and return, once each, in order"
      )
    ) ++ missing(stmts, order).map(m => s"markTestRun lacks the live statement: $m")
  }

  private def checkGatePassed(text: String): List[String] = {
    val lines = liveLines(text)
    val stmts = blockAt(lines, gateHeader).map(statement)
    val order = Seq(gpStored, gpNext, gpCond, gpPut)
    problemsWhen(
      Seq(
        (occurrences(lines, gateHeader) != 1) -> "markTestRunGatePassed must be defined once",
        (!orderedOnce(stmts, order)) ->
          "markTestRunGatePassed must check the nonce and the queue, then set the mark, in order"
      )
    ) ++ missing(stmts, order).map(m => s"markTestRunGatePassed lacks the live statement: $m")
  }

  private def checkRecord(text: String): List[String] = {
    val lines = liveLines(text)
    val block = blockAt(lines, recordHeader)
    val stmts = block.map(statement)
    val order = Seq(rcVerified, rcRequire, rcClear, rcRepo, rcWrite, rcLog, "cleared")
    problemsWhen(
      Seq(
        (occurrences(lines, recordHeader) != 1) -> "markTestRunRecord must be defined once",
        (!orderedOnce(stmts, order)) ->
          "markTestRunRecord must check the mark, clear the key before the write, then write",
        (block.exists(_.contains("baseDirectory"))) ->
          "markTestRunRecord must take the marker path from the root project, not baseDirectory"
      )
    ) ++ missing(stmts, order).map(m => s"markTestRunRecord lacks the live statement: $m")
  }

  /** Every live writer of the gate keys (put or remove), counted over the whole build. */
  private val keyWriter = """\.(put|remove)\(gate(Nonce|Verified)Key""".r

  private def checkKeyWriters(text: String): List[String] = {
    val lines = liveLines(text)
    val total = keyWriter.findAllIn(liveText(text)).size
    val inGateBlocks = Seq(markHeader, gateHeader, recordHeader)
      .map(h => keyWriter.findAllIn(blockAt(lines, h).mkString("\n")).size)
      .sum
    val stmts = lines.map(statement)
    problemsWhen(
      Seq(
        (total != 6) -> s"expected exactly 6 gate-key writers, found $total",
        (inGateBlocks != total) -> "a gate-key writer exists outside the three gate commands"
      )
    ) ++ missing(stmts, Seq(markReset, markArm, gpPut, rcClear)).map(m =>
      s"expected gate-key writer is missing: $m"
    )
  }

  private def checkMarkerWriter(text: String): List[String] = {
    val lines = liveLines(text)
    val writers = lines.filter(_.contains(".last-test-run"))
    val inRecord = blockAt(lines, recordHeader).exists(_.contains(".last-test-run"))
    problemsWhen(
      Seq(
        (writers.size != 1) ->
          s"the marker path must appear on exactly one live line, found ${writers.size}",
        (writers.size == 1 && !inRecord) ->
          "the marker path must be written only by markTestRunRecord"
      )
    )
  }

  /** Every alias, by name. Each addCommandAlias call must be in the recognized form. */
  private val expectedAliases: Map[String, String] = Map(
    "fmt" -> "; scalafmtAll ; scalafmtSbt",
    "check" -> "markTestRun",
    "packageJobs" -> "; hadoop/assembly ; sparkAnalytics/assembly",
    "dockerLocal" -> "; services/assembly ; dockerLocalBuild"
  )

  private def checkAliases(text: String): List[String] = {
    val live = liveText(text)
    val raw = "addCommandAlias\\(".r.findAllIn(live).size
    val parsed = """addCommandAlias\(\s*"([^"]+)"\s*,\s*"([^"]*)"\s*\)""".r
      .findAllMatchIn(live)
      .map(m => m.group(1) -> m.group(2))
      .toList
    problemsWhen(
      Seq(
        (raw != parsed.size) ->
          (s"an addCommandAlias call is not in the recognized form " +
            s"($raw found, ${parsed.size} parsed)"),
        (parsed.map(_._1).sorted != expectedAliases.keys.toList.sorted) ->
          (s"aliases must be exactly ${expectedAliases.keys.toList.sorted}, " +
            s"found ${parsed.map(_._1)}"),
        (parsed.exists { case (n, t) => expectedAliases.get(n).exists(_ != t) }) ->
          s"an alias targets a different command: $parsed"
      )
    )
  }

  private def checkRegistration(text: String): List[String] = {
    val live = liveText(text)
    val commandsReg =
      ("""commands\s*\+\+=\s*Seq\(\s*markTestRunCommand\s*,\s*markTestRunGatePassedCommand\s*,""" +
        """\s*markTestRunRecordCommand\s*\)""").r
    val rootReg = """repoRoot\s*:=\s*baseDirectory\.value""".r
    problemsWhen(
      Seq(
        (commandsReg.findAllIn(live).size != 1) ->
          "the three markTestRun commands must be registered in one live commands line",
        (rootReg.findAllIn(live).size != 1) -> "repoRoot must be set from the root baseDirectory"
      )
    )
  }

  private def checkAggregate(text: String): List[String] = {
    val found = """\.aggregate\(([^)]*)\)""".r.findAllMatchIn(liveText(text)).map(_.group(1)).toList
    found match {
      case List(args) =>
        val names = args.split(",").map(_.trim).toList
        problemsWhen(
          Seq(
            (names.sorted != moduleNames.sorted) ->
              s"root .aggregate must list exactly the nine projects, found $names"
          )
        )
      case other =>
        List(s"expected exactly one root .aggregate(...), found ${other.size}")
    }
  }

  private def aggregateText(text: String): String =
    """\.aggregate\([^)]*\)""".r.findFirstIn(text).get

  private def mutateAggregate(from: String, to: String): String = {
    val aggregate = aggregateText(buildText)
    mutate(buildText, aggregate, mutate(aggregate, from, to))
  }

  // ---- Dependency scopes and the single JSON library and test framework -------------------------

  /** A dependency declared in build.sbt: organization, artifact, version text, and scope. */
  private case class Dep(org: String, artifact: String, version: String, scope: String)

  /** Every `"org" % "artifact" % <version>` with an optional `% <scope>`. The version is a quoted
    * literal or an identifier, so a literal such as "0.14" is parsed and then rejected.
    */
  private val depPattern: scala.util.matching.Regex =
    "\"([^\"]+)\"\\s*%%?\\s*\"([^\"]+)\"\\s*%\\s*(\"[^\"]*\"|[\\w.]+)(?:\\s*%\\s*(\\w+))?".r

  /** Every `"org" % "artifact"` pair, with or without a version. Must agree with depPattern. */
  private val pairPattern: scala.util.matching.Regex =
    "\"([^\"]+)\"\\s*%%?\\s*\"([^\"]+)\"".r

  private def dependencies(text: String): List[Dep] =
    depPattern
      .findAllMatchIn(liveText(text))
      .map { m =>
        Dep(m.group(1), m.group(2), m.group(3), Option(m.group(4)).getOrElse("Compile"))
      }
      .toList

  /** Required scope for each named artifact. */
  private val expectedScopes: Map[String, String] = Map(
    "hadoop-common" -> "Provided",
    "hadoop-mapreduce-client-core" -> "Provided",
    "hadoop-mapreduce-client-common" -> "Provided",
    "spark-core" -> "Provided",
    "spark-sql" -> "Provided",
    "log4j-core" -> "Runtime",
    "log4j-slf4j2-impl" -> "Runtime",
    "munit" -> "Test",
    "upickle" -> "Compile",
    "config" -> "Compile",
    // AWS SDK for Java v2, Phase 13b records docs/agent-runs/phase-13b/human-gate-library-awsSdk-*.md
    "s3" -> "Compile",
    "dynamodb" -> "Compile",
    "s3vectors" -> "Compile",
    "neptunedata" -> "Compile",
    "sqs" -> "Compile",
    "secretsmanager" -> "Compile",
    "url-connection-client" -> "Compile",
    "bedrockruntime" -> "Compile"
  )

  /** project/Dependencies.scala, the second coordinate file. Its declarations are checked together
    * with build.sbt by the scope, version, and family checks below.
    */
  private lazy val dependenciesText: String = read("project/Dependencies.scala")

  // A YAML artifact (for example jackson-dataformat-yaml) is not a second JSON library.
  private val jsonPattern: scala.util.matching.Regex = "(?i)json|pickle|circe|jackson|gson".r
  private def isJsonLibrary(artifact: String): Boolean =
    jsonPattern.findFirstIn(artifact).isDefined && !artifact.toLowerCase.contains("yaml")
  private val testFrameworkPattern: scala.util.matching.Regex =
    "(?i)scalatest|scalacheck|specs2|junit|munit|utest|weaver|minitest|zio-test".r

  /** The JSON library artifacts and the test framework artifacts declared in build.sbt. */
  private def families(
      text: String,
      depsFile: String = dependenciesText
  ): (Set[String], Set[String]) = {
    val names = dependencies(text + "\n" + depsFile).map(_.artifact)
    (
      names.filter(isJsonLibrary).toSet,
      names.filter(n => testFrameworkPattern.findFirstIn(n).isDefined).toSet
    )
  }

  /** Problems over the declarations in build.sbt text plus the Dependencies.scala text. */
  private def dependencyProblems(
      buildSbt: String,
      depsFile: String = dependenciesText
  ): List[String] = {
    val text = buildSbt + "\n" + depsFile
    val deps = dependencies(text)
    val pairs = pairPattern.findAllIn(liveText(text)).size
    // Every declaration of an expected artifact must carry the expected scope, and each expected
    // artifact is declared exactly once, so a later declaration cannot shadow an earlier one.
    val scopeProblems = expectedScopes.toList.flatMap { case (artifact, scope) =>
      val declared = deps.filter(_.artifact == artifact)
      if (declared.isEmpty) List(s"$artifact is not declared in build.sbt or Dependencies.scala")
      else
        problemsWhen(
          Seq(
            (declared.size > 1) ->
              s"$artifact is declared ${declared.size} times; it must be declared once"
          )
        ) ++ declared
          .filter(_.scope != scope)
          .map(d => s"$artifact has scope ${d.scope}, expected $scope")
    }
    val literalVersions = deps
      .filterNot(_.version.startsWith("Versions."))
      .map(d => s"${d.artifact} has version ${d.version}, not a Versions.* reference")
    val (json, tests) = families(text)
    val notProvided = deps
      .filter(d => d.org == "org.apache.hadoop" || d.org == "org.apache.spark")
      .filter(_.scope != "Provided")
      .map(_.artifact)
    scopeProblems ++ literalVersions ++ problemsWhen(
      Seq(
        (pairs != deps.size) ->
          s"$pairs artifact pairs but ${deps.size} declarations with a version were parsed",
        notProvided.nonEmpty ->
          s"Hadoop and Spark dependencies must be Provided, not: $notProvided",
        (json != Set("upickle")) -> s"the JSON library must be exactly upickle, found $json",
        (tests != Set("munit")) -> s"the test framework must be exactly munit, found $tests"
      )
    )
  }

  test("dependency scopes: Hadoop and Spark are Provided, log4j is Runtime, munit is Test") {
    assertEquals(dependencyProblems(buildText), Nil)
  }

  test("exactly one JSON library (upickle) and one test framework (munit) are declared") {
    assertEquals(families(buildText), (Set("upickle"), Set("munit")))
  }

  test("negative: a Hadoop dependency without Provided is rejected") {
    val text = mutate(
      buildText,
      "\"hadoop-common\" % Versions.hadoop % Provided",
      "\"hadoop-common\" % Versions.hadoop"
    )
    assert(dependencyProblems(text).nonEmpty, "a Compile-scoped Hadoop dependency was accepted")
  }

  test("negative: a Spark dependency without Provided is rejected") {
    val text = mutate(
      buildText,
      "\"spark-sql\" % Versions.spark % Provided",
      "\"spark-sql\" % Versions.spark"
    )
    assert(dependencyProblems(text).nonEmpty, "a Compile-scoped Spark dependency was accepted")
  }

  test("negative: log4j-core at Compile scope is rejected") {
    val text = mutate(
      buildText,
      "\"log4j-core\" % Versions.log4j % Runtime",
      "\"log4j-core\" % Versions.log4j"
    )
    assert(
      dependencyProblems(text).nonEmpty,
      "a Compile-scoped logging implementation was accepted"
    )
  }

  test("negative: munit at Compile scope is rejected") {
    val text = mutate(buildText, "\"munit\" % Versions.munit % Test", "\"munit\" % Versions.munit")
    assert(dependencyProblems(text).nonEmpty, "a Compile-scoped test framework was accepted")
  }

  test("negative: a second JSON library is rejected") {
    val text = buildText + "\nval circe = \"io.circe\" %% \"circe-core\" % Versions.upickle\n"
    assert(dependencyProblems(text).nonEmpty, "a second JSON library was accepted")
  }

  test("negative: a second test framework is rejected") {
    val text =
      buildText + "\nval scalatest = \"org.scalatest\" %% \"scalatest\" % Versions.munit % Test\n"
    assert(dependencyProblems(text).nonEmpty, "a second test framework was accepted")
  }

  test("negative: a Compile-scoped munit declared before the Test one is rejected") {
    val text = "val early = \"org.scalameta\" %% \"munit\" % Versions.munit\n" + buildText
    assert(dependencyProblems(text).nonEmpty, "an earlier Compile-scoped munit was accepted")
  }

  test("negative: a Compile-scoped log4j-core declared before the Runtime one is rejected") {
    val text = "val early = \"org.apache.logging.log4j\" % \"log4j-core\" % Versions.log4j\n" +
      buildText
    assert(dependencyProblems(text).nonEmpty, "an earlier Compile-scoped log4j-core was accepted")
  }

  test("negative: a Compile-scoped log4j-slf4j2-impl declared before the Runtime one is rejected") {
    val text =
      "val early = \"org.apache.logging.log4j\" % \"log4j-slf4j2-impl\" % Versions.log4j\n" +
        buildText
    assert(dependencyProblems(text).nonEmpty, "an earlier Compile-scoped binding was accepted")
  }

  test("negative: a duplicate declaration of an expected artifact is rejected") {
    val text = buildText + "\nval dup = \"org.scalameta\" %% \"munit\" % Versions.munit % Test\n"
    assert(dependencyProblems(text).nonEmpty, "a duplicate munit declaration was accepted")
  }

  test("negative: a dependency with a literal version is rejected") {
    val text = buildText + "\nval circe = \"io.circe\" %% \"circe-core\" % \"0.14\"\n"
    assert(dependencyProblems(text).nonEmpty, "a dependency with a literal version was accepted")
  }

  test("negative: scalacheck is counted as a second test framework") {
    val text =
      buildText + "\nval sc = \"org.scalacheck\" %% \"scalacheck\" % Versions.munit % Test\n"
    assert(dependencyProblems(text).nonEmpty, "scalacheck was not counted as a test framework")
  }

  test("rag depends on storageApi and not on storage") {
    val rag = projectEdges(buildText)("rag")
    assert(rag.contains("storageApi"), s"rag deps are $rag")
    assert(!rag.contains("storage"), s"rag must not depend on storage: $rag")
  }

  test("the module graph matches the expected edges") {
    assertEquals(checkEdges(buildText), Nil)
  }

  test("adversarial tests are aggregated with test helpers, Hadoop and Spark APIs, bounded heap") {
    val block = liveText(buildText).split("lazy val ").find(_.startsWith("adversarial ")).get
    assert(block.contains("core % \"compile->compile;test->test\""))
    assert(block.contains("hadoop % \"compile->compile;test->test\""))
    assert(block.contains("entityResolution % \"compile->compile;test->test\""))
    assert(block.contains("sparkAnalytics % \"compile->compile;test->test\""))
    assert(block.contains("storage % \"compile->compile;test->test\""))
    assert(block.contains("rag % \"compile->compile;test->test\""))
    assert(block.contains("services % \"compile->compile;test->test\""))
    val providedApis =
      "libraryDependencies ++= Seq(hadoopCommon, hadoopMapReduce, sparkCore, sparkSql)"
    assert(block.contains(providedApis), "adversarial must list the Provided Hadoop and Spark APIs")
    assert(block.contains("Test / javaOptions += \"-Xmx3g\""))
    assert(block.contains("Test / parallelExecution := false"))
    val removed = mutateAggregate("adversarial", "")
    assert(checkAggregate(removed).nonEmpty, "adversarial missing from aggregate was accepted")
  }

  test("the approved local runner uses the Hadoop version and is wired only into hadoop") {
    val declared =
      dependencies(dependenciesText).filter(_.artifact == "hadoop-mapreduce-client-common")
    assertEquals(
      declared.map(d => (d.org, d.version, d.scope)),
      List(("org.apache.hadoop", "Versions.hadoop", "Provided"))
    )
    val live = liveText(buildText)
    assertEquals("Dependencies\\.hadoopMapReduceClientCommon".r.findAllIn(live).size, 1)
    val block = live.split("lazy val ").find(_.startsWith("hadoop ")).get
    assert(block.contains("Dependencies.hadoopMapReduceClientCommon"))
    val removedScope = mutate(dependenciesText, "Versions.hadoop % Provided", "Versions.hadoop")
    assert(dependencyProblems(buildText, removedScope).nonEmpty)
  }

  // ---- project/Dependencies.scala (library coordinates only, Versions.* only) -----------------

  /** Problems in Dependencies.scala: no quoted version literal, no plugin, no floating marker. */
  private def dependenciesFileProblems(text: String): List[String] = {
    val live = liveText(text)
    problemsWhen(
      Seq(
        """"\d[^"\s]*"""".r.findFirstIn(live).isDefined ->
          "Dependencies.scala has a quoted version literal; use a Versions.* reference",
        live.contains("addSbtPlugin") -> "Dependencies.scala holds library coordinates only",
        live.contains("latest") -> "Dependencies.scala mentions latest",
        (dependencies(live).isEmpty) -> "Dependencies.scala declares no coordinate"
      )
    ) ++ dependencies(live)
      .filterNot(_.version.startsWith("Versions."))
      .map(d => s"${d.artifact} has version ${d.version}, not a Versions.* reference")
  }

  test("Dependencies.scala has only Versions.* references and no quoted version literal") {
    assertEquals(dependenciesFileProblems(dependenciesText), Nil)
  }

  test("negative: a quoted version literal in Dependencies.scala is rejected") {
    val text = mutate(dependenciesText, "Versions.typesafeConfig", "\"1.4.9\"")
    assert(dependenciesFileProblems(text).nonEmpty, "a literal version was accepted")
    assert(dependencyProblems(buildText, text).nonEmpty, "the dependency check missed a literal")
    val range = mutate(dependenciesText, "Versions.typesafeConfig", "\"1.4.+\"")
    assert(dependenciesFileProblems(range).nonEmpty, "a floating literal was accepted")
  }

  test("negative: a plugin coordinate in Dependencies.scala is rejected") {
    val text = dependenciesText + "\naddSbtPlugin(\"a\" % \"b\" % Versions.sbtAssembly)\n"
    assert(dependenciesFileProblems(text).nonEmpty, "a plugin in Dependencies.scala was accepted")
  }

  test("typesafe config is declared once, Compile scope, wired only into core") {
    val live = liveText(buildText)
    assertEquals("Dependencies\\.typesafeConfig".r.findAllIn(live).size, 1)
    val coreBlock = live.split("lazy val ").toList.filter(_.startsWith("core ")).mkString
    assert(coreBlock.contains("Dependencies.typesafeConfig"), "core does not use typesafeConfig")
    val declared = dependencies(dependenciesText).filter(_.artifact == "config")
    assertEquals(
      declared.map(d => (d.org, d.version, d.scope)),
      List(("com.typesafe", "Versions.typesafeConfig", "Compile"))
    )
  }

  // ---- AWS SDK for Java v2 (Phase 13b) ----------------------------------------------------------

  private val awsOrg = "software.amazon.awssdk"

  /** Each approved AWS SDK coordinate: Dependencies val name -> artifact (one record each,
    * docs/agent-runs/phase-13b/human-gate-library-awsSdk-<artifact>.md).
    */
  private val awsArtifacts: Map[String, String] = Map(
    "awsS3" -> "s3",
    "awsDynamoDb" -> "dynamodb",
    "awsS3Vectors" -> "s3vectors",
    "awsNeptuneData" -> "neptunedata",
    "awsSqs" -> "sqs",
    "awsSecretsManager" -> "secretsmanager",
    "awsUrlConnectionClient" -> "url-connection-client",
    "awsBedrockRuntime" -> "bedrockruntime"
  )

  /** The module each record's `Module:` line names, as Dependencies val names. */
  private val awsWiring: Map[String, Set[String]] = Map(
    "storage" -> Set(
      "awsS3",
      "awsDynamoDb",
      "awsS3Vectors",
      "awsNeptuneData",
      "awsSqs",
      "awsSecretsManager",
      "awsUrlConnectionClient"
    ),
    "rag" -> Set("awsBedrockRuntime", "awsUrlConnectionClient")
  )

  /** The exclusions that every AWS SDK coordinate carries. */
  private val awsExclusions: Seq[String] = Seq(
    "ExclusionRule(\"software.amazon.awssdk\", \"netty-nio-client\")",
    "ExclusionRule(\"software.amazon.awssdk\", \"apache5-client\")",
    "ExclusionRule(\"software.amazon.awssdk\", \"apache-client\")"
  )

  /** Problems with the AWS SDK coordinates and their wiring, over build.sbt and Dependencies.scala:
    * exactly the eight approved artifacts, each once, Compile, `Versions.awsSdk`, each with the
    * Netty and Apache exclusions; none declared in build.sbt; each wired only into the modules its
    * record names.
    */
  private def awsProblems(buildSbt: String, depsFile: String): List[String] = {
    val depsLive = liveText(depsFile)
    val declared = dependencies(depsLive).filter(_.org == awsOrg)
    val inBuild = dependencies(buildSbt).filter(_.org == awsOrg)
    val defn =
      ("""val (\w+): ModuleID =\s*\(\s*"software\.amazon\.awssdk" % "([^"]+)" % Versions\.awsSdk""" +
        """\s*\)\s*\.excludeAll\(awsHttpClientExclusions: _\*\)""").r
    val defined = defn.findAllMatchIn(depsLive).map(m => m.group(1) -> m.group(2)).toList
    val missingExclusions = awsExclusions.filterNot(depsLive.contains)
    val exclusionList =
      """awsHttpClientExclusions: Seq\[ExclusionRule\] = Seq\(([^)]*\)[^)]*\)[^)]*\))\s*\)""".r
    val live = liveText(buildSbt)
    val refs = """Dependencies\.(aws\w+)""".r
    val blocks = live.split("lazy val ").toList.flatMap { chunk =>
      """^(\w+)\s*=""".r.findFirstMatchIn(chunk).map(_.group(1) -> chunk)
    }
    val wired: Map[String, Set[String]] = blocks
      .map { case (name, chunk) => name -> refs.findAllMatchIn(chunk).map(_.group(1)).toSet }
      .filter(_._2.nonEmpty)
      .toMap
    val refCount = refs.findAllIn(live).size
    val expectedRefs = awsWiring.values.map(_.size).sum
    problemsWhen(
      Seq(
        (declared.map(_.artifact).sorted != awsArtifacts.values.toList.sorted) ->
          s"AWS SDK artifacts declared are ${declared.map(_.artifact)}, expected $awsArtifacts",
        declared.exists(d => d.version != "Versions.awsSdk" || d.scope != "Compile") ->
          s"every AWS SDK coordinate must be Versions.awsSdk, Compile: $declared",
        (defined.sorted != awsArtifacts.toList.sorted) ->
          ("each AWS SDK coordinate must be `val <name>: ModuleID = (\"" + awsOrg +
            "\" % <artifact> % Versions.awsSdk).excludeAll(awsHttpClientExclusions: _*)`; " +
            s"found $defined"),
        missingExclusions.nonEmpty -> s"missing HTTP client exclusions: $missingExclusions",
        (exclusionList.findAllIn(depsLive).size != 1) ->
          "awsHttpClientExclusions must be exactly the three ExclusionRule entries",
        inBuild.nonEmpty -> s"AWS SDK coordinates must be declared in Dependencies.scala: $inBuild",
        (wired != awsWiring) -> s"AWS SDK wiring is $wired, expected $awsWiring",
        (refCount != expectedRefs) ->
          s"$refCount Dependencies.aws* references in build.sbt, expected $expectedRefs"
      )
    )
  }

  test(
    "the eight AWS SDK coordinates are Compile, declared once, wired only into storage and rag"
  ) {
    assertEquals(awsProblems(buildText, dependenciesText), Nil)
    assertEquals(dependencyProblems(buildText), Nil)
  }

  test("no declared AWS SDK coordinate is counted as a JSON library") {
    // The SDK pulls a shaded Jackson (third-party-jackson-core) transitively; the one-JSON-library
    // rule is about declared coordinates, and no declared AWS artifact name matches jsonPattern.
    val aws = dependencies(dependenciesText).filter(_.org == awsOrg).map(_.artifact)
    assertEquals(aws.size, 8)
    assertEquals(aws.filter(isJsonLibrary), Nil)
    assertEquals(families(buildText)._1, Set("upickle"))
  }

  test("negative: an AWS SDK coordinate wired into another module is rejected") {
    Seq("core", "storageApi", "entityResolution", "hadoop", "sparkAnalytics", "services").foreach {
      m =>
        val name = "name := \"scholarchain-" + (m match {
          case "storageApi"       => "storage-api"
          case "entityResolution" => "entity-resolution"
          case "sparkAnalytics"   => "spark"
          case other              => other
        }) + "\""
        val text =
          mutate(buildText, name, name + ",\n    libraryDependencies += Dependencies.awsS3")
        assert(awsProblems(text, dependenciesText).nonEmpty, s"$m with awsS3 was accepted")
    }
  }

  test("negative: bedrockruntime in storage, or a storage client in rag, is rejected") {
    val inStorage = mutate(
      buildText,
      "Dependencies.awsSqs,",
      "Dependencies.awsSqs,\n      Dependencies.awsBedrockRuntime,"
    )
    assert(awsProblems(inStorage, dependenciesText).nonEmpty, "bedrockruntime in storage")
    val inRag = mutate(
      buildText,
      "Dependencies.awsBedrockRuntime,",
      "Dependencies.awsS3,\n      Dependencies.awsBedrockRuntime,"
    )
    assert(awsProblems(inRag, dependenciesText).nonEmpty, "s3 in rag was accepted")
  }

  test("negative: an AWS SDK coordinate that is Test scoped, literal, unexcluded or extra fails") {
    val sqs = "(\"software.amazon.awssdk\" % \"sqs\" % Versions.awsSdk)"
    val testScoped =
      mutate(
        dependenciesText,
        sqs,
        "(\"software.amazon.awssdk\" % \"sqs\" % Versions.awsSdk % Test)"
      )
    assert(awsProblems(buildText, testScoped).nonEmpty, "a Test-scoped sqs was accepted")
    assert(dependencyProblems(buildText, testScoped).nonEmpty, "the scope check missed sqs % Test")
    val literal =
      mutate(dependenciesText, sqs, "(\"software.amazon.awssdk\" % \"sqs\" % \"2.57.8\")")
    assert(awsProblems(buildText, literal).nonEmpty, "a literal AWS SDK version was accepted")
    assert(dependenciesFileProblems(literal).nonEmpty, "a literal AWS SDK version was accepted")
    val unexcluded = mutate(
      dependenciesText,
      sqs + ".excludeAll(awsHttpClientExclusions: _*)",
      sqs
    )
    assert(awsProblems(buildText, unexcluded).nonEmpty, "sqs without exclusions was accepted")
    val noApache5 = mutate(dependenciesText, awsExclusions(1) + ",\n", "")
    assert(awsProblems(buildText, noApache5).nonEmpty, "dropping the apache5 exclusion passed")
    val extra = dependenciesText.stripSuffix("}\n") +
      "  val awsKms: ModuleID =\n    (\"software.amazon.awssdk\" % \"kms\" % Versions.awsSdk)" +
      ".excludeAll(awsHttpClientExclusions: _*)\n}\n"
    assert(awsProblems(buildText, extra).nonEmpty, "an unapproved ninth AWS artifact was accepted")
    val inBuild = buildText + "\nval s3x = \"software.amazon.awssdk\" % \"s3\" % Versions.awsSdk\n"
    assert(awsProblems(inBuild, dependenciesText).nonEmpty, "an AWS coordinate in build.sbt passed")
    assert(dependencyProblems(inBuild).nonEmpty, "a second s3 declaration was accepted")
  }

  // ---- Resolved-classpath fence (project/ClasspathFence.scala, gate step httpClientFence) ------

  private def mod(org: String, name: String) = ClasspathFence.Module(org, name, "1.0.0")

  /** A classpath entry for `m`, as sbt attaches it (file name plus moduleID). url-connection-client
    * registers the synchronous AWS SDK HTTP service, as the real 2.57.8 jar does.
    */
  private def entry(m: ClasspathFence.Module) =
    ClasspathFence.Entry(
      s"${m.name}-${m.revision}.jar",
      Some(m),
      if (ClasspathFence.isRequiredHttpClient(m)) Seq(ClasspathFence.syncHttpService) else Nil
    )

  private val cleanAws: Seq[ClasspathFence.Entry] = Seq(
    mod(awsOrg, "s3"),
    mod(awsOrg, "url-connection-client"),
    mod(awsOrg, "http-client-spi"),
    mod(awsOrg, "crt-core"),
    mod(awsOrg, "third-party-jackson-core"),
    mod("org.reactivestreams", "reactive-streams"),
    mod("org.slf4j", "slf4j-api")
  ).map(entry)
  private val plain: Seq[ClasspathFence.Entry] = Seq(entry(mod("com.lihaoyi", "upickle_3")))

  /** A classpath entry sbt attached no moduleID to (for example an unmanaged jar). */
  private val unidentified = ClasspathFence.Entry("vendored.jar", None, Nil)

  private def fenceInput(
      fencedOverride: Map[String, Seq[ClasspathFence.Entry]] = Map.empty,
      freeOverride: Map[String, Seq[ClasspathFence.Entry]] = Map.empty
  ) = (
    ClasspathFence.fencedModules.map(_ -> cleanAws).toMap ++ fencedOverride,
    ClasspathFence.awsFreeModules.map(_ -> plain).toMap ++ freeOverride
  )

  test("the classpath fence passes a url-connection-client-only AWS classpath") {
    val (f, a) = fenceInput()
    assertEquals(ClasspathFence.problems(f, a), Nil)
    assertEquals(ClasspathFence.fencedModules, Seq("storage", "rag", "services"))
    assertEquals(
      ClasspathFence.awsFreeModules.toSet,
      productionModules -- ClasspathFence.fencedModules,
      "every other production module must be checked for AWS SDK artifacts"
    )
    assertEquals(ClasspathFence.awsOrg, awsOrg)
    assertEquals(ClasspathFence.crtOrg, awsOrg + ".crt")
    assertEquals(ClasspathFence.requiredHttpClientName, "url-connection-client")
  }

  test("negative: the classpath fence rejects Netty, CRT, any other HTTP client and Mockito") {
    Seq(
      mod("io.netty", "netty-codec-http"),
      mod(awsOrg, "netty-nio-client"),
      mod(awsOrg, "apache-client"),
      mod(awsOrg, "apache5-client"),
      mod(awsOrg, "aws-crt-client"),
      mod(awsOrg, "some-future-client"),
      mod(awsOrg + ".crt", "aws-crt"),
      mod(awsOrg + ".crt.native", "aws-crt-linux"),
      mod("org.apache.httpcomponents", "httpclient"),
      mod("org.apache.httpcomponents.client5", "httpclient5"),
      mod("org.apache.httpcomponents.core5", "httpcore5"),
      mod("org.mockito", "mockito-core"),
      mod("org.mockito", "mockito-junit-jupiter")
    ).foreach { bad =>
      assert(ClasspathFence.forbidden(bad).isDefined, s"$bad is not forbidden")
      ClasspathFence.fencedModules.foreach { p =>
        val (f, a) = fenceInput(fencedOverride = Map(p -> (cleanAws :+ entry(bad))))
        assert(ClasspathFence.problems(f, a).nonEmpty, s"$p with $bad was accepted")
      }
    }
  }

  test("the classpath fence allows url-connection-client and non-client SDK artifacts") {
    Seq("url-connection-client", "http-client-spi", "crt-core", "sdk-core", "s3").foreach { n =>
      assertEquals(ClasspathFence.forbidden(mod(awsOrg, n)), None, n)
    }
    // A *-client name outside the AWS SDK organization is not an AWS SDK HTTP client.
    assertEquals(ClasspathFence.forbidden(mod("org.example", "my-client")), None)
  }

  test(
    "negative: the classpath fence rejects a missing url-connection-client or an absent module"
  ) {
    val noClient = cleanAws.filterNot(_.module.exists(ClasspathFence.isRequiredHttpClient))
    assertEquals(noClient.size, cleanAws.size - 1)
    val (f, a) = fenceInput(fencedOverride = Map("rag" -> noClient))
    assert(ClasspathFence.problems(f, a).nonEmpty, "rag without url-connection-client passed")
    val wrongOrg = noClient :+ entry(mod("org.example", "url-connection-client"))
    val (fw, aw) = fenceInput(fencedOverride = Map("storage" -> wrongOrg))
    assert(ClasspathFence.problems(fw, aw).nonEmpty, "a non-AWS url-connection-client passed")
    val (f2, a2) = fenceInput()
    assert(ClasspathFence.problems(f2 - "services", a2).nonEmpty, "unchecked services passed")
    assert(ClasspathFence.problems(f2, a2 - "hadoop").nonEmpty, "unchecked hadoop passed")
  }

  test("negative: the classpath fence rejects an AWS SDK or CRT artifact in any other module") {
    Seq(mod(awsOrg, "sdk-core"), mod(awsOrg + ".crt", "aws-crt")).foreach { bad =>
      ClasspathFence.awsFreeModules.foreach { p =>
        val (f, a) = fenceInput(freeOverride = Map(p -> (plain :+ entry(bad))))
        assert(ClasspathFence.problems(f, a).nonEmpty, s"$p with $bad was accepted")
      }
    }
  }

  test("negative: a classpath entry without a moduleID is a problem in every module") {
    (ClasspathFence.fencedModules ++ ClasspathFence.awsFreeModules).foreach { p =>
      val fencedP = ClasspathFence.fencedModules.contains(p)
      val (f, a) =
        if (fencedP) fenceInput(fencedOverride = Map(p -> (cleanAws :+ unidentified)))
        else fenceInput(freeOverride = Map(p -> (plain :+ unidentified)))
      val problems = ClasspathFence.problems(f, a)
      assertEquals(
        problems,
        List(s"$p: classpath entry vendored.jar has no moduleID attribute"),
        s"$p with an unidentified entry"
      )
    }
  }

  test("the fence report logs organization:name:revision per module and unidentified entries") {
    val es = Seq(
      entry(ClasspathFence.Module(awsOrg, "s3", "2.57.8")),
      entry(ClasspathFence.Module("org.slf4j", "slf4j-api", "2.0.17")),
      entry(ClasspathFence.Module(awsOrg, "s3", "2.57.8")),
      unidentified
    )
    assertEquals(
      ClasspathFence.report("storage", es),
      List(
        "httpClientFence: storage Runtime has 4 classpath entries, 2 distinct modules",
        "httpClientFence: storage module org.slf4j:slf4j-api:2.0.17",
        "httpClientFence: storage module software.amazon.awssdk:s3:2.57.8",
        "httpClientFence: storage entry vendored.jar has no moduleID"
      )
    )
    assertEquals(ClasspathFence.Module(awsOrg, "s3", "2.57.8").toString, s"$awsOrg:s3:2.57.8")
  }

  // ---- AWS SDK HTTP service registrations (review P13B-R3-09) ----------------------------------

  private val syncService = ClasspathFence.syncHttpService
  private val asyncService = ClasspathFence.asyncHttpService

  test("the HTTP service interfaces are the AWS SDK sync and async service-loader interfaces") {
    assertEquals(syncService, awsOrg + ".http.SdkHttpService")
    assertEquals(asyncService, awsOrg + ".http.async.SdkAsyncHttpService")
    assertEquals(ClasspathFence.httpServiceInterfaces, Seq(syncService, asyncService))
  }

  test("negative: a jar of another organization that registers an AWS SDK HTTP service fails") {
    // Names that the organization and *-client rules do not catch.
    val thirdParty = Seq(
      mod("com.example", "aws-okhttp"),
      mod("io.github.someone", "sdk-http-adapter"),
      mod(awsOrg, "sdk-core")
    )
    thirdParty.foreach(m => assertEquals(ClasspathFence.forbidden(m), None, s"setup: $m"))
    for {
      m <- thirdParty
      services <- Seq(Seq(syncService), Seq(asyncService), Seq(syncService, asyncService))
    } {
      val provider = ClasspathFence.Entry(s"${m.name}.jar", Some(m), services)
      ClasspathFence.fencedModules.foreach { p =>
        val (f, a) = fenceInput(fencedOverride = Map(p -> (cleanAws :+ provider)))
        assert(ClasspathFence.problems(f, a).nonEmpty, s"$p with $m registering $services passed")
      }
      ClasspathFence.awsFreeModules.foreach { p =>
        val (f, a) = fenceInput(freeOverride = Map(p -> (plain :+ provider)))
        assert(ClasspathFence.problems(f, a).nonEmpty, s"$p with $m registering $services passed")
      }
    }
    val anonymous = ClasspathFence.Entry("vendored-http.jar", None, Seq(syncService))
    val (f, a) = fenceInput(fencedOverride = Map("rag" -> (cleanAws :+ anonymous)))
    assertEquals(
      ClasspathFence.problems(f, a).size,
      2,
      "an unidentified jar that registers an HTTP service must be reported for both"
    )
  }

  test("negative: url-connection-client registering no service, or the async one, fails") {
    val required = mod(awsOrg, "url-connection-client")
    Seq(Nil, Seq(asyncService), Seq(syncService, asyncService)).foreach { services =>
      val es = cleanAws.filterNot(_.module.contains(required)) :+
        ClasspathFence.Entry("url-connection-client-1.0.0.jar", Some(required), services)
      val (f, a) = fenceInput(fencedOverride = Map("storage" -> es))
      assert(ClasspathFence.problems(f, a).nonEmpty, s"url-connection-client with $services passed")
    }
  }

  test("the fence report logs each HTTP service registration") {
    val es = Seq(entry(mod(awsOrg, "url-connection-client")))
    assertEquals(
      ClasspathFence.report("rag", es).last,
      s"httpClientFence: rag entry url-connection-client-1.0.0.jar registers $syncService"
    )
  }

  /** Runs `body` with a fresh temporary directory and deletes it afterwards. */
  private def withTempDir[A](body: Path => A): A = {
    val dir = Files.createTempDirectory("scholarchain-ledger-spec")
    try body(dir)
    finally {
      val s = Files.walk(dir)
      try {
        val all = scala.collection.mutable.ListBuffer.empty[Path]
        val it = s.iterator()
        while (it.hasNext) all += it.next()
        all.sortBy(-_.getNameCount).foreach(p => Files.deleteIfExists(p))
      } finally s.close()
    }
  }

  /** Writes `text` to `root/relative`, creating the parent directories. */
  private def writeFile(root: Path, relative: String, text: String): Path = {
    val p = root.resolve(relative)
    Files.createDirectories(p.getParent)
    Files.write(p, text.getBytes("UTF-8"))
  }

  /** Writes a zip archive at `p` holding one empty entry per name. */
  private def writeJar(p: Path, names: Seq[String]): java.io.File = {
    Files.createDirectories(p.getParent)
    val out = new java.util.zip.ZipOutputStream(Files.newOutputStream(p))
    try
      names.foreach { n =>
        out.putNextEntry(new java.util.zip.ZipEntry(n))
        out.closeEntry()
      }
    finally out.close()
    p.toFile
  }

  test("httpServices reads META-INF/services from a jar and from a class directory") {
    withTempDir { dir =>
      val sync = writeJar(dir.resolve("a.jar"), Seq("META-INF/services/" + syncService))
      val both = writeJar(
        dir.resolve("b.jar"),
        Seq("META-INF/services/" + syncService, "META-INF/services/" + asyncService)
      )
      val none = writeJar(dir.resolve("c.jar"), Seq("META-INF/services/java.sql.Driver"))
      // A near miss: the interface name as a class file, not a service registration.
      val nearMiss = writeJar(dir.resolve("d.jar"), Seq(syncService.replace('.', '/') + ".class"))
      assertEquals(ClasspathFence.httpServices(sync), Seq(syncService))
      assertEquals(ClasspathFence.httpServices(both), Seq(syncService, asyncService))
      assertEquals(ClasspathFence.httpServices(none), Nil)
      assertEquals(ClasspathFence.httpServices(nearMiss), Nil)
      val classes = dir.resolve("classes")
      writeFile(classes, "META-INF/services/" + asyncService, "x.Y\n")
      assertEquals(ClasspathFence.httpServices(classes.toFile), Seq(asyncService))
      intercept[IllegalArgumentException](ClasspathFence.httpServices(dir.resolve("gone").toFile))
      val notZip = writeFile(dir, "e.jar", "not a zip").toFile
      intercept[java.io.IOException](ClasspathFence.httpServices(notZip))
    }
  }

  /** The body of `def runtimeEntries` in build.sbt, through its first blank line. */
  private def runtimeEntriesBlock(live: String): List[String] =
    live.linesIterator.toList
      .dropWhile(!_.startsWith("def runtimeEntries(cp: Classpath): Seq[ClasspathFence.Entry] ="))
      .takeWhile(_.trim.nonEmpty)

  /** Problems with the wiring of the httpClientFence task in build.sbt. */
  private def fenceWiringProblems(text: String): List[String] = {
    val live = liveText(text)
    val cp = """\((\w+) / Runtime / managedClasspath\)\.value""".r
    val checked = cp.findAllMatchIn(live).map(_.group(1)).toList
    val expected = ClasspathFence.fencedModules ++ ClasspathFence.awsFreeModules
    val entriesDef = runtimeEntriesBlock(live)
    val wrapped = """runtimeEntries\(\((\w+) / Runtime / managedClasspath\)\.value\)""".r
    val wrappedCount = wrapped.findAllIn(live).size
    problemsWhen(
      Seq(
        ("httpClientFence := \\{".r.findAllIn(live).size != 1) ->
          "httpClientFence must be defined once",
        ("ClasspathFence\\.problems\\(fenced, awsFree\\)".r.findAllIn(live).size != 1) ->
          "httpClientFence must call ClasspathFence.problems(fenced, awsFree) once",
        (!live.contains("if (problems.nonEmpty) sys.error(")) ->
          "httpClientFence must fail the task when the fence reports a problem",
        (checked.sorted != expected.toList.sorted) ->
          s"httpClientFence reads the Runtime classpaths of $checked, expected $expected",
        (wrappedCount != expected.size) ->
          s"every Runtime classpath must pass through runtimeEntries; $wrappedCount of $checked do",
        (entriesDef.isEmpty || !entriesDef.exists(_.trim == "cp.map { a =>")) ->
          "runtimeEntries must map every classpath entry (cp.map), not drop any",
        Seq("flatMap", "filter", "collect", "withFilter", "distinct", "take", "drop").exists(t =>
          entriesDef.exists(_.contains(t))
        ) -> "runtimeEntries must not drop classpath entries",
        (!entriesDef.exists(_.contains("m.revision"))) ->
          "runtimeEntries must record the resolved revision",
        (!entriesDef.exists(_.trim == "ClasspathFence.httpServices(a.data)")) ->
          "runtimeEntries must record each jar's AWS SDK HTTP service registrations",
        (!live.contains("ClasspathFence.report(p, es).foreach(line => log.info(line))")) ->
          "httpClientFence must log the organization:name:revision report for every project"
      )
    )
  }

  test("httpClientFence reads every production module's Runtime classpath and fails on a problem") {
    assertEquals(fenceWiringProblems(buildText), Nil)
    assert(gateCommandsText.contains("\"httpClientFence\""), "httpClientFence is not in the gate")
  }

  test("negative: httpClientFence wiring that skips a module or ignores problems is rejected") {
    val skip = mutate(
      buildText,
      "\"rag\" -> runtimeEntries((rag / Runtime / managedClasspath).value),\n",
      ""
    )
    assert(fenceWiringProblems(skip).nonEmpty, "a fence that skips rag was accepted")
    val ignore =
      mutate(buildText, "if (problems.nonEmpty) sys.error(", "if (false) sys.error(")
    assert(fenceWiringProblems(ignore).nonEmpty, "a fence that ignores problems was accepted")
  }

  test("negative: runtimeEntries that drops entries without a moduleID, or the revision, fails") {
    val drop =
      mutate(buildText, "  cp.map { a =>", "  cp.filter(_.get(moduleID.key).nonEmpty).map { a =>")
    assert(fenceWiringProblems(drop).nonEmpty, "a runtimeEntries that filters was accepted")
    val noRev = mutate(buildText, "m.name, m.revision)", "m.name, \"\")")
    assert(fenceWiringProblems(noRev).nonEmpty, "a runtimeEntries without the revision passed")
    val noServices = mutate(buildText, "ClasspathFence.httpServices(a.data)", "Nil")
    assert(fenceWiringProblems(noServices).nonEmpty, "a runtimeEntries without services passed")
    val noLog = mutate(
      buildText,
      "ClasspathFence.report(p, es).foreach(line => log.info(line))",
      "()"
    )
    assert(fenceWiringProblems(noLog).nonEmpty, "a fence without the provenance log passed")
  }

  // ---- AWS SDK organization outside Dependencies.scala (review P13B-R1-05) --------------------

  /** Any mention of the software.amazon organization tree, in any letter case. */
  private val amazonOrgMention = "(?i)software\\.amazon".r

  /** The single line of project/ClasspathFence.scala that may name the AWS SDK organization. */
  private val fenceOrgLine = "val awsOrg: String = \"software.amazon.awssdk\""

  /** Files that may name the organization: the coordinate file and this spec. */
  private val amazonOrgExempt =
    Set("project/Dependencies.scala", "project/src/test/scala/VersionLedgerSpec.scala")

  /** Every project base directory declared in build text (`project in file("...")`), the root "."
    * included. sbt loads every *.sbt file directly in each of them.
    */
  private def projectDirs(text: String): List[String] =
    """\(project in file\("([^"]+)"\)\)""".r
      .findAllMatchIn(liveText(text))
      .map(_.group(1))
      .toList

  /** The base directories that the real build declares (review P13B-R3-03 self-check). */
  private val expectedProjectDirs: Set[String] = Set(
    ".",
    "modules/core",
    "modules/hadoop",
    "modules/entity-resolution",
    "tests/adversarial",
    "modules/spark",
    "modules/storage-api",
    "modules/storage",
    "modules/rag",
    "modules/services"
  )

  /** True when `name` ends with `ext`, in any letter case. */
  private def hasExt(name: String, ext: String): Boolean =
    name.toLowerCase(java.util.Locale.ROOT).endsWith(ext)

  /** The build source files that sbt can load under `base`, as paths relative to `base`:
    *   - every *.sbt directly in the root and in each of `dirs` (the project base directories);
    *   - every *.scala, *.sbt and *.java under project/, at any depth, outside target/.
    * Extensions match in any letter case (review P13B-R1-05 and P13B-R3-03).
    */
  private def buildSourceFilesUnder(base: Path, dirs: Seq[String]): List[String] = {
    val out = scala.collection.mutable.ListBuffer.empty[String]
    def rel(p: Path): String = base.relativize(p.normalize()).toString.replace('\\', '/')
    val bases = (dirs :+ ".").map(d => base.resolve(d).normalize()).distinct
    bases.filter(Files.isDirectory(_)).foreach { d =>
      val s = Files.list(d)
      try {
        val it = s.iterator()
        while (it.hasNext) {
          val p = it.next()
          if (Files.isRegularFile(p) && hasExt(p.getFileName.toString, ".sbt")) out += rel(p)
        }
      } finally s.close()
    }
    val meta = base.resolve("project")
    if (Files.isDirectory(meta)) {
      val s = Files.walk(meta)
      try {
        val it = s.iterator()
        while (it.hasNext) {
          val p = it.next()
          val r = rel(p)
          val isSource = Seq(".scala", ".sbt", ".java").exists(hasExt(r, _))
          if (Files.isRegularFile(p) && isSource && !r.split('/').contains("target")) out += r
        }
      } finally s.close()
    }
    out.toList.distinct.sorted
  }

  /** The repository's build source files (the scan of the tests below). */
  private def buildSourceFiles: List[String] = buildSourceFilesUnder(root, projectDirs(buildText))

  /** The only *.sbt files the build may have. Any other, at the root, in a project base directory
    * or under project/, is rejected outright, whatever it contains (review P13B-R3-03), so no build
    * file outside the checked ones can add a dependency, a plugin or a setting.
    */
  private val allowedSbtFiles: Set[String] = Set("build.sbt", "project/plugins.sbt")

  private def extraSbtProblems(files: Seq[String]): List[String] =
    files
      .filter(f => hasExt(f, ".sbt") && !allowedSbtFiles.contains(f))
      .map(f => s"$f is an sbt build file; only ${allowedSbtFiles.toList.sorted} are allowed")
      .toList

  /** Problems in one build source file: only Dependencies.scala declares AWS SDK coordinates, so no
    * other file names the organization. ClasspathFence.scala names it once, on `fenceOrgLine`, and
    * uses none of the dependency DSL.
    */
  private def amazonOrgProblems(path: String, text: String): List[String] =
    if (amazonOrgExempt.contains(path)) Nil
    else if (path == "project/ClasspathFence.scala") {
      val hits = text.linesIterator.filter(l => amazonOrgMention.findFirstIn(l).isDefined)
      val hitLines = hits.map(_.trim).toList
      val live = liveText(text)
      val dsl = Seq("ModuleID", "import sbt", "sbt.", "%", "libraryDependencies", "ExclusionRule")
      problemsWhen(
        Seq(
          (hitLines != List(fenceOrgLine)) ->
            s"$path may name the AWS SDK organization only as `$fenceOrgLine`; found $hitLines",
          (amazonOrgMention.findAllIn(text).size != 1) ->
            s"$path names the software.amazon organization more than once",
          dsl.exists(live.contains) ->
            s"$path must not use the dependency DSL (${dsl.filter(live.contains)})"
        )
      )
    } else {
      val n = amazonOrgMention.findAllIn(text).size
      if (n == 0) Nil
      else
        List(
          s"$path names the software.amazon organization $n time(s); AWS SDK coordinates are " +
            "declared only in project/Dependencies.scala"
        )
    }

  test("no build source file other than Dependencies.scala names the AWS SDK organization") {
    val files = buildSourceFiles
    Seq(
      "build.sbt",
      "project/ClasspathFence.scala",
      "project/Dependencies.scala",
      "project/ImageReference.scala",
      "project/Versions.scala",
      "project/plugins.sbt",
      "project/src/test/scala/VersionLedgerSpec.scala"
    ).foreach(f => assert(files.contains(f), s"the scan does not see $f; it found $files"))
    assert(!files.exists(_.split('/').contains("target")), s"the scan reads target/: $files")
    assertEquals(projectDirs(buildText).toSet, expectedProjectDirs, "the scanned base directories")
    assertEquals(
      projectDirs(buildText).size,
      expectedProjectDirs.size,
      "a duplicate base directory"
    )
    assertEquals(extraSbtProblems(files), Nil)
    val problems = files.flatMap(f => amazonOrgProblems(f, read(f)))
    assertEquals(problems, Nil)
    assert(
      amazonOrgMention.findFirstIn(dependenciesText).isDefined,
      "self-test: Dependencies.scala should name the organization"
    )
  }

  test("negative: an AWS SDK coordinate in another project file or in build.sbt is rejected") {
    val kms = "\"software.amazon.awssdk\" % \"kms\" % Versions.awsSdk"
    Seq(
      "project/Libs.scala" -> s"import sbt.*\n\nobject Libs {\n  val kms: ModuleID = $kms\n}\n",
      "project/extra.sbt" -> s"libraryDependencies += $kms\n",
      "project/project/plugins.sbt" ->
        "libraryDependencies += \"software.amazon.awssdk\" % \"kms\" % \"2.57.8\"\n",
      "project/src/main/scala/Split.scala" ->
        "object Split { val org = \"software.amazon\" + \".awssdk\" }\n",
      "project/Upper.scala" -> "object Upper { val org = \"SOFTWARE.AMAZON.AWSSDK\" }\n",
      "project/Versions.scala" -> (read("project/Versions.scala") + s"\n// $kms\n"),
      "build.sbt" -> (buildText + s"\nlazy val kms = $kms\n")
    ).foreach { case (path, text) =>
      assert(amazonOrgProblems(path, text).nonEmpty, s"$path naming the AWS SDK was accepted")
    }
  }

  test("negative: a root, subproject or meta-build *.sbt, or a project/ *.java, is caught") {
    val kms = "\"software.amazon.awssdk\" % \"kms\" % Versions.awsSdk"
    withTempDir { dir =>
      // A synthetic repository: the two allowed sbt files plus every file the scan must catch, and
      // files it must ignore (target/, a subproject's nested directory, a non-build extension).
      val build = "lazy val storage = (project in file(\"modules/storage\"))\n" +
        "lazy val root = (project in file(\".\"))\n"
      writeFile(dir, "build.sbt", build)
      writeFile(dir, "project/plugins.sbt", "// plugins\n")
      val caught = Map(
        "extra.sbt" -> s"libraryDependencies += $kms\n",
        "Upper.SBT" -> "ThisBuild / version := \"9.9.9\"\n",
        "modules/storage/extra.sbt" -> s"libraryDependencies += $kms\n",
        "project/extra.sbt" -> "// empty\n",
        "project/project/plugins.sbt" -> "// empty\n",
        "project/Libs.java" ->
          "public class Libs { static final String ORG = \"software.amazon.awssdk\"; }\n",
        "project/src/main/java/Deep.JAVA" -> "class Deep { String o = \"SOFTWARE.AMAZON\"; }\n"
      )
      caught.foreach { case (f, t) => writeFile(dir, f, t) }
      val ignored = Seq(
        "project/target/streams/x.sbt",
        "project/project/target/y.java",
        "modules/storage/src/extra.sbt",
        "modules/storage/notes.txt",
        "modules/rag/extra.sbt" // not a declared base directory in the synthetic build
      )
      ignored.foreach(f => writeFile(dir, f, s"libraryDependencies += $kms\n"))
      val files = buildSourceFilesUnder(dir, projectDirs(build))
      assertEquals(projectDirs(build), List("modules/storage", "."))
      caught.keys.foreach(f => assert(files.contains(f), s"the scan does not see $f: $files"))
      ignored.foreach(f => assert(!files.contains(f), s"the scan reads $f: $files"))
      assertEquals(
        extraSbtProblems(files).size,
        caught.keys.count(hasExt(_, ".sbt")),
        s"every extra sbt file is rejected: ${extraSbtProblems(files)}"
      )
      assert(!extraSbtProblems(files).exists(_.startsWith("build.sbt ")), "build.sbt was rejected")
      Seq(
        "modules/storage/extra.sbt",
        "extra.sbt",
        "project/Libs.java",
        "project/src/main/java/Deep.JAVA"
      )
        .foreach { f =>
          assert(amazonOrgProblems(f, caught(f)).nonEmpty, s"$f naming the AWS SDK was accepted")
        }
    }
  }

  test("negative: ClasspathFence.scala that declares a coordinate or names the org twice fails") {
    val fence = read("project/ClasspathFence.scala")
    val path = "project/ClasspathFence.scala"
    Seq(
      "a ModuleID" -> (fence.stripSuffix("}\n") +
        "  val kms = ModuleID(awsOrg, \"kms\", \"2.57.8\")\n}\n"),
      "a % coordinate" -> (fence.stripSuffix("}\n") + "  val kms = awsOrg % \"kms\"\n}\n"),
      "a second organization literal" -> (fence.stripSuffix("}\n") +
        "  val other = \"software.amazon.awssdk.crt\"\n}\n"),
      "an import of the sbt DSL" -> ("import sbt.*\n" + fence),
      "a changed organization line" ->
        mutate(fence, fenceOrgLine, "val awsOrg: String = \"software.amazon.awssdk.x\"")
    ).foreach { case (what, text) =>
      assert(amazonOrgProblems(path, text).nonEmpty, s"ClasspathFence.scala with $what passed")
    }
  }

  private def gateCommandsText: String = {
    val lines = liveLines(buildText)
    val start = headerIndex(lines, "lazy val gateCommands")
    lines.drop(start).takeWhile(l => stripLineComment(l).trim != ")").mkString("\n")
  }

  test("negative: a YAML artifact is not counted as a second JSON library") {
    val yaml = dependenciesText +
      "\nval y = \"com.fasterxml.jackson.dataformat\" % \"jackson-dataformat-yaml\" % Versions.log4j\n"
    assertEquals(families(buildText, yaml)._1, Set("upickle"))
    val json = dependenciesText + "\nval j = \"io.circe\" %% \"circe-core\" % Versions.log4j\n"
    assert(families(buildText, json)._1 != Set("upickle"), "circe was not counted")
  }

  test("negative: rag depending on storage is rejected") {
    val ragOnStorage = mutate(
      buildText,
      "lazy val rag = (project in file(\"modules/rag\"))\n  .dependsOn(core, storageApi)",
      "lazy val rag = (project in file(\"modules/rag\"))\n  .dependsOn(core, storage)"
    )
    assert(checkEdges(ragOnStorage).nonEmpty, "rag -> storage edge was accepted")
  }

  private val servicesEdges = ".dependsOn(core, rag, storage, entityResolution)"

  // Changed in Phase 13b (decision 11, human acceptance 2026-11-17): services -> storage was
  // rejected before; it is now an expected edge. Its removal, and the removal of
  // services -> entityResolution, are rejected instead.
  test("services depends on core, rag, storage and entityResolution (composition root)") {
    val services = projectEdges(buildText)("services")
    assertEquals(services, Set("core", "rag", "storage", "entityResolution"))
    assertEquals(projectEdges(buildText)("entityResolution"), Set("core"))
  }

  test("negative: services without storage or without entityResolution is rejected") {
    val noStorage = mutate(buildText, servicesEdges, ".dependsOn(core, rag, entityResolution)")
    assert(checkEdges(noStorage).nonEmpty, "services without storage was accepted")
    assert(storageEdgeProblems(noStorage).nonEmpty, "services without storage was accepted")
    val noEr = mutate(buildText, servicesEdges, ".dependsOn(core, rag, storage)")
    assert(checkEdges(noEr).nonEmpty, "services without entityResolution was accepted")
  }

  test("negative: entityResolution depending on anything but core is rejected") {
    val erBlock =
      "lazy val entityResolution = (project in file(\"modules/entity-resolution\"))\n" +
        "  .dependsOn(core)"
    Seq("storage", "rag", "storageApi", "sparkAnalytics").foreach { extra =>
      val text = mutate(buildText, erBlock, erBlock.replace("(core)", s"(core, $extra)"))
      assert(checkEdges(text).nonEmpty, s"entityResolution -> $extra was accepted")
    }
  }

  test("negative: a second chained .dependsOn(storage) on rag is rejected") {
    val chained = mutate(
      buildText,
      "lazy val rag = (project in file(\"modules/rag\"))\n  .dependsOn(core, storageApi)",
      "lazy val rag = (project in file(\"modules/rag\"))\n  .dependsOn(core, storageApi)\n" +
        "  .dependsOn(storage)"
    )
    val problems = checkEdges(chained)
    assert(problems.nonEmpty, "a chained .dependsOn(storage) on rag was accepted")
    assert(problems.exists(_.contains("rag")), s"the chained edge was not named: $problems")
  }

  test("storage is reached only by services (Compile) and adversarial (test-helper scope)") {
    assertEquals(storageEdgeProblems(buildText), Nil)
    val edges = projectEdges(buildText)
    assert(!edges("rag").contains("storage"), s"rag must not depend on storage: ${edges("rag")}")
    assert(edges("services").contains("storage"), "services must depend on storage (decision 11)")
  }

  private val adversarialStorageEdge = "storage % \"compile->compile;test->test\""

  test("negative: the adversarial storage edge without the test-helper scope is rejected") {
    val unscoped = mutate(buildText, adversarialStorageEdge, "storage")
    assert(storageEdgeProblems(unscoped).nonEmpty, "an unscoped storage edge was accepted")
    val testOnly = mutate(buildText, adversarialStorageEdge, "storage % \"test->test\"")
    assert(storageEdgeProblems(testOnly).nonEmpty, "a different storage scope was accepted")
  }

  test("negative: removing the adversarial storage edge is rejected") {
    val removed = mutate(buildText, ",\n    " + adversarialStorageEdge, "")
    assert(storageEdgeProblems(removed).nonEmpty, "a missing adversarial -> storage was accepted")
    assert(checkEdges(removed).nonEmpty, "the module graph without the storage edge was accepted")
  }

  // Changed in Phase 13b (decision 11): this negative used to reject services -> storage. It now
  // rejects every production module other than services (and the test-only adversarial project)
  // depending on storage, and a services -> storage edge with a scope other than plain Compile.
  test("negative: a production module other than services depending on storage is rejected") {
    val sparkOnStorage = mutate(
      buildText,
      "lazy val sparkAnalytics = (project in file(\"modules/spark\"))\n  .dependsOn(core)",
      "lazy val sparkAnalytics = (project in file(\"modules/spark\"))\n  .dependsOn(core, storage)"
    )
    assert(storageEdgeProblems(sparkOnStorage).nonEmpty, "sparkAnalytics -> storage was accepted")
    assert(ragEdgeProblems(sparkOnStorage).nonEmpty, "sparkAnalytics reaching storage was accepted")
    val hadoopBlock = "lazy val hadoop = (project in file(\"modules/hadoop\"))\n  .dependsOn(core)"
    val hadoopOnStorage =
      mutate(buildText, hadoopBlock, hadoopBlock.replace("(core)", "(core, storage)"))
    assert(storageEdgeProblems(hadoopOnStorage).nonEmpty, "hadoop -> storage was accepted")
    val erBlock =
      "lazy val entityResolution = (project in file(\"modules/entity-resolution\"))\n" +
        "  .dependsOn(core)"
    val erOnStorage = mutate(buildText, erBlock, erBlock.replace("(core)", "(core, storage)"))
    assert(storageEdgeProblems(erOnStorage).nonEmpty, "entityResolution -> storage was accepted")
    val servicesTestScope = mutate(
      buildText,
      servicesEdges,
      ".dependsOn(core, rag, storage % Test, entityResolution)"
    )
    assert(
      storageEdgeProblems(servicesTestScope).nonEmpty,
      "services -> storage % Test was accepted"
    )
  }

  test("negative: a production module reaching storage through services is rejected") {
    val sparkBlock =
      "lazy val sparkAnalytics = (project in file(\"modules/spark\"))\n  .dependsOn(core)"
    val sparkOnServices =
      mutate(buildText, sparkBlock, sparkBlock.replace("(core)", "(core, services)"))
    assert(ragEdgeProblems(sparkOnServices).nonEmpty, "sparkAnalytics -> services was accepted")
  }

  private val adversarialRagEdge = "rag % \"compile->compile;test->test\""

  test("rag is reached only by services and the test-only adversarial project; no storage") {
    assertEquals(ragEdgeProblems(buildText), Nil)
    val edges = projectEdges(buildText)
    assert(!reachable(edges, "rag").contains("storage"), s"rag reaches storage: $edges")
    // Changed in Phase 13b (decision 11): services now reaches storage directly.
    assert(reachable(edges, "services").contains("storage"), s"services lacks storage: $edges")
    val reachStorage = productionModules.filter(m => reachable(edges, m).contains("storage"))
    assertEquals(reachStorage, Set("services"), "only services may reach storage")
    assert(reachable(edges, "adversarial").contains("rag"), "adversarial does not reach rag")
  }

  test("negative: the adversarial rag edge without the test-helper scope is rejected") {
    val unscoped = mutate(buildText, adversarialRagEdge, "rag")
    assert(ragEdgeProblems(unscoped).nonEmpty, "an unscoped rag edge was accepted")
    val testOnly = mutate(buildText, adversarialRagEdge, "rag % \"test->test\"")
    assert(ragEdgeProblems(testOnly).nonEmpty, "a different rag scope was accepted")
  }

  test("negative: removing the adversarial rag edge is rejected") {
    val removed = mutate(buildText, ",\n    " + adversarialRagEdge, "")
    assert(ragEdgeProblems(removed).nonEmpty, "a missing adversarial -> rag was accepted")
    assert(checkEdges(removed).nonEmpty, "the module graph without the rag edge was accepted")
  }

  test("negative: rag reaching storage, directly or through a production module, is rejected") {
    val ragBlock =
      "lazy val rag = (project in file(\"modules/rag\"))\n  .dependsOn(core, storageApi)"
    val direct =
      mutate(buildText, ragBlock, ragBlock.replace("storageApi)", "storageApi, storage)"))
    assert(ragEdgeProblems(direct).nonEmpty, "rag -> storage was accepted")
    // Indirect: storageApi -> storage would make rag (and services) reach storage transitively.
    val apiBlock =
      "lazy val storageApi = (project in file(\"modules/storage-api\"))\n  .dependsOn(core)"
    val indirect = mutate(buildText, apiBlock, apiBlock.replace("(core)", "(core, storage)"))
    assert(ragEdgeProblems(indirect).nonEmpty, "rag reaching storage transitively was accepted")
  }

  test("negative: a production module other than services depending on rag is rejected") {
    val sparkBlock =
      "lazy val sparkAnalytics = (project in file(\"modules/spark\"))\n  .dependsOn(core)"
    val sparkOnRag = mutate(buildText, sparkBlock, sparkBlock.replace("(core)", "(core, rag)"))
    assert(ragEdgeProblems(sparkOnRag).nonEmpty, "sparkAnalytics -> rag was accepted")
  }

  test("negative: a published adversarial project is rejected") {
    val adversarialName = "name := \"scholarchain-adversarial\","
    val published =
      mutate(buildText, adversarialName + "\n    publish / skip := true,", adversarialName)
    assert(storageEdgeProblems(published).nonEmpty, "a published adversarial project was accepted")
  }

  test("negative: a dependsOn appended after the root block is rejected") {
    val stray = buildText + "\nlazy val stray = (project in file(\".\")).dependsOn(storage)\n"
    assert(checkEdges(stray).nonEmpty, "a dependsOn after the root block was accepted")
  }

  test("negative: a dependsOn inserted into the root block is rejected") {
    val aggregate = aggregateText(buildText)
    val inRoot = mutate(
      buildText,
      aggregate,
      aggregate + "\n  .dependsOn(storage)"
    )
    assert(checkEdges(inRoot).nonEmpty, "a dependsOn inside the root block was accepted")
  }

  test("negative: a module missing from the aggregate is rejected") {
    val noStorageApi = mutateAggregate("storageApi,", "")
    assert(checkAggregate(noStorageApi).nonEmpty, "storageApi missing from aggregate was accepted")
  }

  test("gateCommands is exactly the ordered gate: format, compile, modules, meta-build, return") {
    assertEquals(checkGateList(buildText), Nil)
  }

  test("negative: gate list rejects a dropped step") {
    val synthetic =
      "lazy val gateCommands: Seq[String] = Seq(\n  \"scalafmtCheckAll\",\n  \"Test/compile\"\n)"
    assert(checkGateList(synthetic).nonEmpty)
  }

  test("markTestRun creates the nonce, clears, arms, queues, and returns, in order") {
    assertEquals(checkMarkTestRun(buildText), Nil)
  }

  test("markTestRunGatePassed checks the nonce and the queue before it sets the mark") {
    assertEquals(checkGatePassed(buildText), Nil)
  }

  test("markTestRunRecord clears the key before the write, then writes from the root") {
    assertEquals(checkRecord(buildText), Nil)
  }

  test("every gate-key writer is inside the three gate commands, and there are six") {
    assertEquals(checkKeyWriters(buildText), Nil)
  }

  test("the marker path has exactly one writer, inside markTestRunRecord") {
    assertEquals(checkMarkerWriter(buildText), Nil)
  }

  test("aliases are exactly fmt, check (to markTestRun), packageJobs, and dockerLocal") {
    assertEquals(checkAliases(buildText), Nil)
  }

  test("the three commands are registered and repoRoot comes from the root base") {
    assertEquals(checkRegistration(buildText), Nil)
  }

  test("the root aggregates exactly the nine projects, by identifier") {
    assertEquals(checkAggregate(buildText), Nil)
  }

  test("negative: markTestRun rejects a commented header, a fixed nonce, a reorder, and a dup") {
    val commented = mutate(buildText, markHeader, "// " + markHeader)
    assert(checkMarkTestRun(commented).nonEmpty, "commented-out header was accepted")
    val fixed = mutate(buildText, markNonce, "val nonce = \"fixed\"")
    assert(checkMarkTestRun(fixed).nonEmpty, "fixed nonce was accepted")
    val reordered = swapLines(buildText, markReset, markArm)
    assert(checkMarkTestRun(reordered).nonEmpty, "reordered clear and arm was accepted")
    val dup = mutate(buildText, markArm, markReset + "\n  " + markArm)
    assert(checkMarkTestRun(dup).nonEmpty, "duplicate clear was accepted")
  }

  test("negative: markTestRun rejects an inline step and dead code") {
    val inline = mutate(buildText, markQueue, markQueue + "\n  Command.process(\"test\", state)")
    assert(checkMarkTestRun(inline).nonEmpty, "inline step was accepted")
    val dead = mutate(buildText, markSteps, "if (false) { () }\n  " + markSteps)
    assert(checkMarkTestRun(dead).nonEmpty, "dead branch was accepted")
  }

  test("negative: gatePassed rejects a commented set, a reorder, and a removed nonce check") {
    val commented = mutate(buildText, gpPut, "// " + gpPut)
    assert(checkGatePassed(commented).nonEmpty, "commented mark set was accepted")
    val reordered = swapLines(buildText, gpCond, gpPut)
    assert(checkGatePassed(reordered).nonEmpty, "mark set before the check was accepted")
    val noNonce = mutate(buildText, gpCond, "true")
    assert(checkGatePassed(noNonce).nonEmpty, "removed nonce check was accepted")
  }

  test("negative: record rejects a clear after the write, a removed clear, and no verify") {
    val clearAfterWrite = swapLines(buildText, rcClear, rcWrite)
    assert(checkRecord(clearAfterWrite).nonEmpty, "clear after the write was accepted")
    val removedClear = mutate(buildText, rcClear, "val cleared = state")
    assert(checkRecord(removedClear).nonEmpty, "removed clear was accepted")
    val noVerify = mutate(buildText, rcRequire, "require(true, \"no verify\")")
    assert(checkRecord(noVerify).nonEmpty, "removed verify was accepted")
    val base = mutate(buildText, "LocalRootProject / repoRoot", "ThisBuild / baseDirectory")
    assert(checkRecord(base).nonEmpty, "baseDirectory marker path was accepted")
  }

  test("negative: an extra gate-key writer, anywhere, is rejected") {
    val extra = buildText + "\nlazy val extra = state.put(gateVerifiedKey, \"x\")\n"
    assert(checkKeyWriters(extra).nonEmpty, "extra gate-key writer was accepted")
    val commentOnly = buildText + "\n// lazy val extra = state.put(gateVerifiedKey, \"x\")\n"
    assertEquals(checkKeyWriters(commentOnly), Nil, "a commented writer must not count")
  }

  test("negative: a second marker writer is rejected") {
    val second = buildText + "\nlazy val extra = \"x/.last-test-run\"\n"
    assert(checkMarkerWriter(second).nonEmpty, "second marker writer was accepted")
  }

  test("negative: a second check alias, a new alias, or an alias to another command is rejected") {
    val second = buildText + "\naddCommandAlias(\"check\", \"markTestRunRecord\")\n"
    assert(checkAliases(second).nonEmpty, "second check alias was accepted")
    val added = buildText + "\naddCommandAlias(\"extra\", \"test\")\n"
    assert(checkAliases(added).nonEmpty, "an extra alias was accepted")
    val other = mutate(buildText, "\"check\", \"markTestRun\"", "\"check\", \"test\"")
    assert(checkAliases(other).nonEmpty, "alias to another command was accepted")
  }

  test("negative: registration rejects a dropped command and a commented registration") {
    val dropped = mutate(buildText, "markTestRunGatePassedCommand, ", "")
    assert(checkRegistration(dropped).nonEmpty, "dropped command was accepted")
    val commented = mutate(buildText, "commands ++= Seq(", "// commands ++= Seq(")
    assert(checkRegistration(commented).nonEmpty, "commented registration was accepted")
  }

  test("negative: aggregate rejects a missing module and a near-miss identifier") {
    val missingRag = mutateAggregate("rag,", "")
    assert(checkAggregate(missingRag).nonEmpty, "missing module was accepted")
    val nearMiss = mutateAggregate("rag,", "ragx,")
    assert(checkAggregate(nearMiss).nonEmpty, "near-miss identifier was accepted")
  }
}
