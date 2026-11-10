package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration
import org.scholarchain.core.*

/** The local JSON-lines export of a Phase 4 run (`Phase4JsonlExport`) over the committed samples.
  * The run itself uses the HARNESS executor (not a MapReduce run); the export reads real
  * `SequenceFile` parts written by the real reducers.
  */
class Phase4JsonlExportSpec extends munit.FunSuite {
  import PipelineChecks.*

  private val inputs: Map[String, String] = Map(
    "dblp" -> TestSupport.dblpSample.toString,
    "openalex-works" -> TestSupport
      .dataset("samples/openalex/openalex-works-sample.jsonl")
      .toString,
    "openalex-authors" -> TestSupport
      .dataset("samples/openalex/openalex-authors-sample.jsonl")
      .toString,
    "crossref-works" -> TestSupport
      .dataset("samples/crossref/crossref-works-sample.jsonl")
      .toString,
    "orcid-xml" -> (TestSupport.dataset("samples/orcid").toString +
      "/orcid-synthetic-9999-0000-0000-00*.xml")
  )

  private lazy val run: Path = {
    val c = rc(TestSupport.tempDir("jsonl-run"), 1, 3, inputs)
    PipelineDriver
      .run(smallSplits(new Configuration(), 20000L), c, HarnessExecutor)
      .fold(e => throw new AssertionError(e), _ => Paths.get(PipelineDriver.runDir(c)))
  }

  private def sha(b: Array[Byte]) =
    MessageDigest.getInstance("SHA-256").digest(b).map("%02x".format(_)).mkString

  private def fresh(prefix: String): Path = TestSupport.tempDir(prefix).resolve("out")

  private def exported(): (Path, Phase4JsonlExport.ExportResult) = {
    val out = fresh("jsonl-out")
    (out, Phase4JsonlExport.exportRun(run, out).fold(e => fail(e), identity))
  }

  private def lines(p: Path): Vector[String] =
    Files.readAllLines(p, StandardCharsets.UTF_8).asScala.toVector

  test("golden: line counts and key digests over the committed samples") {
    val (out, r) = exported()
    assertEquals(
      r.files.map(f => f.file -> f.lines),
      Vector(
        "selected-works.jsonl" -> 86,
        "match-candidates.jsonl" -> 133,
        "pair-candidates.jsonl" -> 370,
        "works.jsonl" -> 158
      )
    )
    def ids(f: String, k: String) =
      lines(out.resolve(f)).map(l => ujson.read(l)(k).str)
    def digest(xs: Vector[String]) =
      sha((xs.mkString("\n") + "\n").getBytes(StandardCharsets.UTF_8))
    assertEquals(
      digest(ids("selected-works.jsonl", "workId")),
      "9af813b3bc915ed2b2cdc0c92810e296b79c7de2af181df9c3bf81bda25ff2dd"
    )
    assertEquals(
      digest(ids("match-candidates.jsonl", "candidateId")),
      "6d0326fae8143e36dab40f916832e1d4e0b990bd44266345f39ba7837f4e160d"
    )
    // The all-source stream: `workId|source`, so the digest does not depend on the local paths.
    assertEquals(
      digest(
        lines(out.resolve("works.jsonl")).map { l =>
          val v = ujson.read(l)
          s"${v("workId").str}|${v("source").str}"
        }
      ),
      "6f07e9489b94ee708ccb3755009be8dedc39f948f5a19b0133a790239a6ab70c"
    )
  }

  test("each line is a bare core-contract JSON object, sorted, and carries the new rule version") {
    val (out, _) = exported()
    val works = lines(out.resolve("selected-works.jsonl"))
    val cands = lines(out.resolve("match-candidates.jsonl"))
    val pairs = lines(out.resolve("pair-candidates.jsonl"))
    (works ++ cands ++ pairs).foreach { l =>
      assert(l.startsWith("{"), l.take(80))
    }
    works.foreach(l => assert(Contracts.read[WorkRecord](l).isRight))
    cands.foreach { l =>
      val c = Contracts.read[MatchCandidate](l).fold(e => fail(e.toString), identity)
      assertEquals(c.provenance.ruleVersion, BlockingLogic.RuleVersion)
      assertEquals(c.provenance.ruleVersion, "hadoop-blocking/2")
    }
    pairs.foreach(l => assert(Contracts.read[CoauthorPairCandidate](l).isRight))
    def keys(ls: Vector[String], f: ujson.Value => String) = ls.map(l => f(ujson.read(l)))
    val wk = keys(works, _("workId").str)
    assertEquals(wk, wk.sorted)
    val ck = keys(cands, _("candidateId").str)
    assertEquals(ck, ck.sorted)
    val pk = keys(pairs, v => s"${v("researcherA").str}|${v("researcherB").str}|${v("workId").str}")
    assertEquals(pk, pk.sorted)
    assertEquals(wk.distinct.size, wk.size)
  }

  test("running the export twice on one run gives identical bytes") {
    val (a, _) = exported()
    val (b, _) = exported()
    val names = Vector(
      "selected-works.jsonl",
      "match-candidates.jsonl",
      "pair-candidates.jsonl",
      "works.jsonl",
      Phase4JsonlExport.ManifestName
    )
    names.foreach { n =>
      assertEquals(
        Files.readAllBytes(a.resolve(n)).toVector,
        Files.readAllBytes(b.resolve(n)).toVector,
        n
      )
    }
  }

  test("export manifest records run id, rule version, line counts and sha256 of each file") {
    val (out, r) = exported()
    val m = ujson.read(Files.readString(out.resolve(Phase4JsonlExport.ManifestName)))
    assertEquals(m("exportManifestSchemaVersion").str, "jsonl-export-v1")
    assertEquals(m("inputRunId").str, r.runId)
    assertEquals(m("inputRunId").str, run.getFileName.toString)
    assertEquals(m("blockingRuleVersion").str, "hadoop-blocking/2")
    assertEquals(m("featureVersion").str, "blocking-features-v1")
    assertEquals(m("pipelineExecutor").str, "in-memory-harness")
    m("files").arr.foreach { f =>
      val p = out.resolve(f("file").str)
      assertEquals(f("sha256").str, sha(Files.readAllBytes(p)))
      assertEquals(f("lines").num.toInt, lines(p).size)
    }
    assertEquals(
      m("inputRunManifestSha256").str,
      sha(Files.readAllBytes(run.resolve("_run-manifest.json")))
    )
  }

  test("fails clearly on a missing, foreign, partial or non-empty-output case") {
    val missing = Phase4JsonlExport.exportRun(Paths.get("/nonexistent/run-x"), fresh("e1"))
    assert(missing.left.exists(_.contains("not a directory")), missing.toString)

    val foreign = TestSupport.tempDir("foreign")
    val noSuccess = Phase4JsonlExport.exportRun(foreign, fresh("e2"))
    assert(noSuccess.left.exists(_.contains("no _SUCCESS")), noSuccess.toString)

    Files.writeString(foreign.resolve("_SUCCESS"), "")
    val noManifest = Phase4JsonlExport.exportRun(foreign, fresh("e3"))
    assert(noManifest.left.exists(_.contains("no _run-manifest.json")), noManifest.toString)

    Files.writeString(
      foreign.resolve("_run-manifest.json"),
      """{"manifestSchemaVersion":"other-v9"}"""
    )
    val badSchema = Phase4JsonlExport.exportRun(foreign, fresh("e4"))
    assert(badSchema.left.exists(_.contains("foreign manifest")), badSchema.toString)

    Files.writeString(
      foreign.resolve("_run-manifest.json"),
      """{"manifestSchemaVersion":"run-manifest-v1","runId":"run-other"}"""
    )
    val wrongId = Phase4JsonlExport.exportRun(foreign, fresh("e5"))
    assert(wrongId.left.exists(_.contains("does not match")), wrongId.toString)

    val busy = TestSupport.tempDir("busy")
    Files.writeString(busy.resolve("keep.txt"), "x")
    val refused = Phase4JsonlExport.exportRun(run, busy)
    assert(refused.left.exists(_.contains("not empty")), refused.toString)
    assertEquals(lines(busy.resolve("keep.txt")), Vector("x"))
    assert(!Files.exists(busy.resolve("selected-works.jsonl")))
  }

  /** A copy of the finished run in which `stream` has the given part files (replaced). */
  private def runWithStream(stream: String, emptyParts: Int): Path = {
    val src = run
    val copy = Files.createDirectories(
      TestSupport.tempDir("jsonl-run-copy").resolve(src.getFileName.toString)
    )
    scala.util.Using.resource(Files.walk(src)) { w =>
      w.iterator().asScala.foreach { p =>
        val t = copy.resolve(src.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t)
      }
    }
    val dir = copy.resolve(stream)
    scala.util.Using
      .resource(Files.list(dir))(_.iterator().asScala.toVector)
      .foreach(Files.delete(_))
    val conf = new Configuration()
    conf.set("fs.defaultFS", "file:///")
    (0 until emptyParts).foreach { i =>
      val w = org.apache.hadoop.io.SequenceFile.createWriter(
        conf,
        org.apache.hadoop.io.SequenceFile.Writer.file(
          new org.apache.hadoop.fs.Path(dir.resolve(f"part-r-$i%05d").toUri)
        ),
        org.apache.hadoop.io.SequenceFile.Writer.keyClass(classOf[org.apache.hadoop.io.Text]),
        org.apache.hadoop.io.SequenceFile.Writer.valueClass(classOf[org.apache.hadoop.io.Text])
      )
      w.close()
    }
    copy
  }

  test("L3: a valid stream with part files but zero records exports as an empty file") {
    val copy = runWithStream("match-candidates", emptyParts = 2)
    val out = fresh("jsonl-empty-stream")
    val r = Phase4JsonlExport.exportRun(copy, out).fold(e => fail(e), identity)
    assertEquals(
      r.files.map(f => f.file -> f.lines),
      Vector(
        "selected-works.jsonl" -> 86,
        "match-candidates.jsonl" -> 0,
        "pair-candidates.jsonl" -> 370,
        "works.jsonl" -> 158
      )
    )
    assertEquals(Files.size(out.resolve("match-candidates.jsonl")), 0L)
  }

  test("L3: a stream directory with no part files at all is refused (a broken run, not empty)") {
    val copy = runWithStream("match-candidates", emptyParts = 0)
    val out = fresh("jsonl-no-parts")
    val r = Phase4JsonlExport.exportRun(copy, out)
    assert(r.left.exists(_.contains("no part files")), r.toString)
    assert(!Files.exists(out), "nothing may be written")
  }

  test("--output that is an existing regular file returns Left and leaves the file unchanged") {
    val dir = TestSupport.tempDir("out-is-file")
    val f = dir.resolve("out")
    Files.writeString(f, "keep")
    val r = Phase4JsonlExport.exportRun(run, f)
    assert(r.left.exists(_.contains("not a directory")), r.toString)
    assertEquals(Files.readString(f), "keep")
  }

  test("--output whose parent is a regular file returns Left and writes nothing") {
    val dir = TestSupport.tempDir("parent-is-file")
    val parent = dir.resolve("parent")
    Files.writeString(parent, "keep")
    val r = Phase4JsonlExport.exportRun(run, parent.resolve("out"))
    assert(r.isLeft, r.toString)
    assert(r.left.exists(_.contains("not a directory")), r.toString)
    assertEquals(Files.readString(parent), "keep")
    assert(Files.isRegularFile(parent))
  }

  test("a run directory that is a regular file, and an unreadable run directory, return Left") {
    val dir = TestSupport.tempDir("input-bad")
    val file = dir.resolve("run-file")
    Files.writeString(file, "x")
    val asFile = Phase4JsonlExport.exportRun(file, fresh("i1"))
    assert(asFile.left.exists(_.contains("not a directory")), asFile.toString)

    val locked = dir.resolve("run-locked")
    Files.createDirectory(locked)
    Files.writeString(locked.resolve("_SUCCESS"), "")
    Files.writeString(
      locked.resolve("_run-manifest.json"),
      """{"manifestSchemaVersion":"run-manifest-v1","runId":"run-locked"}"""
    )
    val perms = java.nio.file.attribute.PosixFilePermissions.fromString("---------")
    Files.setPosixFilePermissions(locked.resolve("_run-manifest.json"), perms)
    try {
      // Skip the check when the process can read it anyway (for example running as root).
      if (!Files.isReadable(locked.resolve("_run-manifest.json"))) {
        val r = Phase4JsonlExport.exportRun(locked, fresh("i2"))
        assert(r.isLeft, r.toString)
        assert(r.left.exists(_.contains("cannot read or write")), r.toString)
      }
    } finally
      Files.setPosixFilePermissions(
        locked.resolve("_run-manifest.json"),
        java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")
      )
  }

  test("main exits nonzero with a clear stderr message when --output is a regular file") {
    val dir = TestSupport.tempDir("main-out-file")
    val f = dir.resolve("out")
    Files.writeString(f, "keep")
    val cp = System.getProperty("java.class.path")
    val javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    val pb = new ProcessBuilder(
      javaBin,
      "-cp",
      cp,
      "org.scholarchain.hadoop.Phase4JsonlExport",
      "--run-dir",
      run.toString,
      "--output",
      f.toString
    )
    val errFile = dir.resolve("stderr.txt")
    pb.redirectError(errFile.toFile)
    pb.redirectOutput(java.lang.ProcessBuilder.Redirect.DISCARD)
    val code = pb.start().waitFor()
    val err = Files.readString(errFile)
    assertEquals(code, 2, err)
    assert(err.contains("export failed:"), err)
    assert(!err.contains("Exception"), err)
    assertEquals(Files.readString(f), "keep")
  }

  private def runMain(args: Seq[String]): (Int, String) = {
    val dir = TestSupport.tempDir("main-proc")
    val javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    val pb = new ProcessBuilder(
      (Seq(javaBin, "-cp", System.getProperty("java.class.path")) ++ Seq(
        "org.scholarchain.hadoop.Phase4JsonlExport"
      ) ++ args)*
    )
    val errFile = dir.resolve("stderr.txt")
    pb.redirectError(errFile.toFile)
    pb.redirectOutput(java.lang.ProcessBuilder.Redirect.DISCARD)
    val code = pb.start().waitFor()
    (code, Files.readString(errFile))
  }

  test("parseArgs is strict: unknown flag, = form, stray, valueless, repeated, missing") {
    assertEquals(
      Phase4JsonlExport.parseArgs(Seq("--run-dir", "r", "--output", "o")),
      Right(("r", "o"))
    )
    def bad(args: String*)(fragment: String): Unit = {
      val r = Phase4JsonlExport.parseArgs(args)
      assert(r.left.exists(_.contains(fragment)), s"${args.mkString(" ")} -> $r")
    }
    bad("--run-dir", "r", "--output", "o", "extra")("unexpected argument 'extra'")
    bad("--run-dir", "r", "--output", "o", "--force")("unknown argument '--force'")
    bad("--run-dir", "r", "--output=o")("unknown argument '--output=o'")
    bad("--run-dir=r", "--output", "o")("unknown argument '--run-dir=r'")
    bad("--run-dir", "r", "--output")("--output needs a value")
    bad("--run-dir", "--output", "o")("--run-dir needs a value")
    bad("--run-dir", "r", "--output", "o", "--output", "p")("--output given more than once")
    bad("--run-dir", "r")("missing --output")
    bad("--output", "o")("missing --run-dir")
    bad()("missing --run-dir")
  }

  test("main: a stray argument or --output=... is a usage error, exit 2, nothing written") {
    val out = fresh("main-strict")
    val (c1, e1) = runMain(Seq("--run-dir", run.toString, "--output", out.toString, "stray"))
    assertEquals(c1, 2, e1)
    assert(e1.contains("usage error:") && e1.contains("usage: Phase4JsonlExport"), e1)
    assert(!Files.exists(out), "output must not be created")
    val (c2, e2) = runMain(Seq("--run-dir", run.toString, s"--output=$out"))
    assertEquals(c2, 2, e2)
    assert(e2.contains("usage error:"), e2)
    assert(!Files.exists(out), "output must not be created")
  }

  private def failing(afterWrites: Int): (Path, Array[Byte]) => Unit = {
    var n = 0
    (p, b) => {
      n += 1
      if (n > afterWrites) {
        Files.write(p, Array[Byte](1)) // a truncated file is left behind, as a real I/O error can
        throw new java.io.IOException("disk full (injected)")
      }
      Files.write(p, b); ()
    }
  }

  test("write failure: files and directories created by this run are removed, nothing else") {
    val base = TestSupport.tempDir("wf-new")
    Files.writeString(base.resolve("pre-existing.txt"), "keep")
    val out = base.resolve("a").resolve("b").resolve("out")
    val r = Phase4JsonlExport.exportRun(run, out, failing(2))
    assert(r.left.exists(_.contains("write failed: disk full (injected)")), r.toString)
    assert(r.left.exists(_.contains("removed")), r.toString)
    assert(!Files.exists(base.resolve("a")), "directories created by this run must be gone")
    assertEquals(Files.readString(base.resolve("pre-existing.txt")), "keep")
    assertEquals(listNames(base), Vector("pre-existing.txt"))
  }

  test("write failure into a pre-existing empty directory keeps the directory, removes files") {
    val out = TestSupport.tempDir("wf-empty")
    val r = Phase4JsonlExport.exportRun(run, out, failing(1))
    assert(r.isLeft, r.toString)
    assert(Files.isDirectory(out), "a directory that existed before must not be deleted")
    assertEquals(listNames(out), Vector.empty[String])
    // and the next run succeeds without a human cleaning anything
    assert(Phase4JsonlExport.exportRun(run, out).isRight)
  }

  test("write failure when removal is impossible reports the partial path and leaves it") {
    val out = TestSupport.tempDir("wf-stuck").resolve("out")
    // The writer also drops a foreign file the run did not create; the directory then cannot be
    // removed (non-recursive delete) and must be reported, with the foreign file untouched.
    val w: (Path, Array[Byte]) => Unit = (p, _) => {
      Files.write(p.getParent.resolve("foreign.txt"), Array[Byte](7))
      throw new java.io.IOException("boom")
    }
    val r = Phase4JsonlExport.exportRun(run, out, w)
    assert(r.left.exists(_.contains("PARTIAL OUTPUT REMAINS at")), r.toString)
    assert(r.left.exists(_.contains(out.toString)), r.toString)
    assert(Files.exists(out.resolve("foreign.txt")))
  }

  /** P5-WO-P3-EXPORT: the all-source `works` stream is the endpoint lookup for candidate recall. */
  test("works.jsonl holds every source's WorkRecord, including both sides of a same-DOI work") {
    val (out, r) = exported()
    val worksFile = out.resolve("works.jsonl")
    assert(Files.isRegularFile(worksFile), "works.jsonl must be written")
    assertEquals(
      r.files.find(_.file == "works.jsonl").map(_.lines),
      Some(lines(worksFile).size)
    )
    val all = lines(worksFile)
    assert(all.nonEmpty)
    val recs = all.map { l =>
      assert(l.startsWith("{"), l.take(80))
      Contracts.read[WorkRecord](l).fold(e => fail(s"$e\n$l"), identity)
    }
    // Sorted by the SequenceFile key (workId), then the JSON text; duplicates are expected.
    val keys = all.map(l => ujson.read(l)("workId").str)
    assertEquals(keys, keys.sorted)
    assertEquals(keys, recs.map(_.workId))

    // The case selected-works collapses: one work ID carried by more than one source.
    val bySource = recs.groupBy(_.workId).view.mapValues(_.map(_.source.id).distinct).toMap
    val crossSource = bySource.filter((_, srcs) => srcs.size > 1)
    assert(
      crossSource.nonEmpty,
      s"the committed samples must contain a cross-source work: ${bySource.take(3)}"
    )
    val doiCross = crossSource.keys.filter(_.startsWith("doi:"))
    assert(doiCross.nonEmpty, s"expected a shared-DOI work ID: ${crossSource.keys.take(5)}")

    // Both endpoints are present here and only one of them survives into selected-works.
    val winners = lines(out.resolve("selected-works.jsonl"))
      .map(l => ujson.read(l)("workId").str)
      .groupBy(identity)
      .view
      .mapValues(_.size)
      .toMap
    doiCross.foreach { id =>
      assertEquals(winners.get(id), Some(1), s"$id must be a single winner")
      assert(bySource(id).size >= 2, id)
    }
    // Every selected work ID is covered by the all-source lookup (no endpoint is missing).
    assert(winners.keySet.subsetOf(bySource.keySet))
  }

  test("works.jsonl is additive: the three earlier files keep their exact bytes") {
    val legacy = fresh("jsonl-legacy")
    val full = fresh("jsonl-full")
    val plain: (Path, Array[Byte]) => Unit = (p, b) => { Files.write(p, b); () }
    assert(
      Phase4JsonlExport.exportRun(run, legacy, plain, Phase4JsonlExport.Specs.take(3)).isRight
    )
    assert(Phase4JsonlExport.exportRun(run, full, plain).isRight)
    Vector("selected-works.jsonl", "match-candidates.jsonl", "pair-candidates.jsonl").foreach { n =>
      assertEquals(
        Files.readAllBytes(full.resolve(n)).toVector,
        Files.readAllBytes(legacy.resolve(n)).toVector,
        n
      )
    }
    assert(!Files.exists(legacy.resolve("works.jsonl")))
    assert(Files.isRegularFile(full.resolve("works.jsonl")))
    // The manifest keeps the three earlier entries, in order, with works appended last.
    def files(d: Path) =
      ujson
        .read(Files.readString(d.resolve(Phase4JsonlExport.ManifestName)))("files")
        .arr
        .map(f => f("file").str)
        .toVector
    assertEquals(
      files(full),
      Vector(
        "selected-works.jsonl",
        "match-candidates.jsonl",
        "pair-candidates.jsonl",
        "works.jsonl"
      )
    )
    assertEquals(files(legacy), files(full).take(3))
  }

  test("the export manifest declares the works stream, its contract and the bumped version") {
    val (out, _) = exported()
    val m = ujson.read(Files.readString(out.resolve(Phase4JsonlExport.ManifestName)))
    assertEquals(m("exportManifestSchemaVersion").str, "jsonl-export-v1")
    assertEquals(m("exportVersion").str, "hadoop-jsonl-export/2")
    val w = m("files").arr.find(f => f("file").str == "works.jsonl").getOrElse(fail("no entry"))
    assertEquals(w("sourceStream").str, "works")
    assertEquals(w("contract").str, "WorkRecord")
    assertEquals(w("lines").num.toInt, lines(out.resolve("works.jsonl")).size)
    assertEquals(w("sha256").str, sha(Files.readAllBytes(out.resolve("works.jsonl"))))
  }

  test("an invalid record in the works stream fails the whole export and writes nothing") {
    val copy = runWithStream("works", emptyParts = 1)
    val conf = new Configuration()
    conf.set("fs.defaultFS", "file:///")
    val part = copy.resolve("works").resolve("part-r-00000")
    Files.delete(part)
    val w = org.apache.hadoop.io.SequenceFile.createWriter(
      conf,
      org.apache.hadoop.io.SequenceFile.Writer.file(new org.apache.hadoop.fs.Path(part.toUri)),
      org.apache.hadoop.io.SequenceFile.Writer.keyClass(classOf[org.apache.hadoop.io.Text]),
      org.apache.hadoop.io.SequenceFile.Writer.valueClass(classOf[org.apache.hadoop.io.Text])
    )
    w.append(
      new org.apache.hadoop.io.Text("doi:10.1/bad"),
      new org.apache.hadoop.io.Text("""{"workId":"doi:10.1/bad"}""")
    )
    w.close()
    val out = fresh("jsonl-bad-works")
    val r = Phase4JsonlExport.exportRun(copy, out)
    assert(r.left.exists(_.contains("works: invalid WorkRecord")), r.toString)
    assert(!Files.exists(out), "nothing may be written")
  }

  private def listNames(d: Path): Vector[String] =
    scala.util.Using
      .resource(Files.list(d))(_.iterator().asScala.map(_.getFileName.toString).toVector)
      .sorted
}
