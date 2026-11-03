// Build contract test (owner: build-engineer). Runs with `sbt check` (reload plugins, then test).
// Parses each literal mirror exactly and compares it with project/Versions.scala. Needs no AWS.
import munit.FunSuite

import java.nio.file.{Files, Path, Paths}

class VersionLedgerSpec extends FunSuite {

  // Set by project/plugins.sbt from the meta-build base directory (the repository's project/ dir).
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

  test("Temurin base image literal in the Dockerfile equals the ledger tag and digest") {
    val text = read("docker/services/Dockerfile")
    val m = """(?m)^FROM eclipse-temurin:(\S+)@(sha256:[0-9a-f]{64})\s*$""".r
      .findAllMatchIn(text)
      .toList
    assertEquals(m.size, 1, "exactly one FROM eclipse-temurin line")
    assertEquals(m.head.group(1), Versions.temurinTag)
    assertEquals(m.head.group(2), Versions.temurinDigest)
    assert(Versions.temurinTag.matches("""17\.0\.\d+_\d+-jre-[a-z]+"""), Versions.temurinTag)
    assert(Versions.temurinDigest.matches("""sha256:[0-9a-f]{64}"""), Versions.temurinDigest)
  }

  test("services image runs as numeric non-root user with a percentage heap limit") {
    val text = read("docker/services/Dockerfile")
    assertEquals(capture(text, """(?m)^USER (\d+:\d+)\s*$""", "USER"), "10001:10001")
    assert(text.contains("MaxRAMPercentage"), "percentage-based heap limit")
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
  // negative self-test that mutates the real build text and expects the check to report it. The
  // guard does not run the gate; the behavioral proof is the throwaway-copy injection run.

  private lazy val buildText: String = read("build.sbt")

  private val moduleNames: Seq[String] = Seq(
    "core",
    "hadoop",
    "entityResolution",
    "sparkAnalytics",
    "storageApi",
    "storage",
    "rag",
    "services"
  )

  /** The module graph from CLAUDE.md. rag depends on storageApi only, never on storage. */
  private val expectedEdges: Map[String, Set[String]] = Map(
    "core" -> Set(),
    "hadoop" -> Set("core"),
    "entityResolution" -> Set("core"),
    "sparkAnalytics" -> Set("core"),
    "storageApi" -> Set("core"),
    "storage" -> Set("core", "storageApi"),
    "rag" -> Set("core", "storageApi"),
    "services" -> Set("core", "rag")
  )

  /** Each module's `lazy val` block, as (name, every `.dependsOn(...)` argument list in it). */
  private def moduleBlocks(text: String): List[(String, List[String])] =
    liveText(text)
      .split("lazy val ")
      .toList
      .drop(1)
      .flatMap { chunk =>
        val header = """^(\w+)\s*=\s*\(project in file\("modules/[^"]+"\)\)""".r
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
      name -> calls.flatMap(_.split(",").map(_.trim).filter(_.nonEmpty)).toSet
    }.toMap

  private def checkEdges(text: String): List[String] = {
    val blocks = moduleBlocks(text)
    val names = blocks.map(_._1)
    val chained = blocks.filter(_._2.size > 1).map(_._1)
    problemsWhen(
      Seq(
        (names.distinct.size != names.size) -> s"a module name is declared more than once: $names",
        (chained.nonEmpty) ->
          s"these modules have more than one .dependsOn call (chained edges): $chained",
        (projectEdges(text) != expectedEdges) ->
          s"module graph is ${projectEdges(text)}, expected $expectedEdges"
      )
    )
  }

  private val expectedGate: Seq[String] = Seq(
    "\"scalafmtCheckAll\"",
    "\"scalafmtSbtCheck\"",
    "\"Test/compile\"",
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
              s"root .aggregate must list exactly the eight modules, found $names"
          )
        )
      case other =>
        List(s"expected exactly one root .aggregate(...), found ${other.size}")
    }
  }

  test("gateCommands is exactly the ordered gate: format, compile, modules, meta-build, return") {
    assertEquals(checkGateList(buildText), Nil)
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

  test("the root aggregates exactly the eight modules, by identifier") {
    assertEquals(checkAggregate(buildText), Nil)
  }

  test("the module graph matches the expected edges") {
    assertEquals(checkEdges(buildText), Nil)
  }

  test("rag depends on storageApi and not on storage") {
    val rag = projectEdges(buildText)("rag")
    assert(rag.contains("storageApi"), s"rag deps are $rag")
    assert(!rag.contains("storage"), s"rag must not depend on storage: $rag")
  }

  test("negative: rag depending on storage is rejected") {
    val ragOnStorage = mutate(
      buildText,
      "lazy val rag = (project in file(\"modules/rag\"))\n  .dependsOn(core, storageApi)",
      "lazy val rag = (project in file(\"modules/rag\"))\n  .dependsOn(core, storage)"
    )
    assert(checkEdges(ragOnStorage).nonEmpty, "rag -> storage edge was accepted")
  }

  test("negative: services depending on storage is rejected") {
    val servicesOnStorage =
      mutate(buildText, ".dependsOn(core, rag)", ".dependsOn(core, rag, storage)")
    assert(checkEdges(servicesOnStorage).nonEmpty, "services -> storage edge was accepted")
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

  test("negative: a module missing from the aggregate is rejected") {
    val noStorageApi = mutate(buildText, "storageApi, storage, rag", "storage, rag")
    assert(checkAggregate(noStorageApi).nonEmpty, "storageApi missing from aggregate was accepted")
  }

  test("negative: gate list rejects a dropped step") {
    val synthetic =
      "lazy val gateCommands: Seq[String] = Seq(\n  \"scalafmtCheckAll\",\n  \"Test/compile\"\n)"
    assert(checkGateList(synthetic).nonEmpty)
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
    val missingRag = mutate(buildText, "storage, rag, services)", "storage, services)")
    assert(checkAggregate(missingRag).nonEmpty, "missing module was accepted")
    val nearMiss = mutate(buildText, "storage, rag, services)", "storage, ragx, services)")
    assert(checkAggregate(nearMiss).nonEmpty, "near-miss identifier was accepted")
  }
}
