package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.apache.hadoop.conf.Configuration

/** P15-WO-01: `PipelineDriver --export-jsonl-root` writes the Phase 4 JSON-lines export in the same
  * run (same step on EMR), through the Hadoop `FileSystem` API, into
  * `<root>/<snapshot>/<runId>/phase4-jsonl`. The export must be byte-identical to the standalone
  * `Phase4JsonlExport` over the same run directory and keep its safety (create-only target, a
  * partial run refused). Runs use the in-memory HARNESS executor unless a test says otherwise; the
  * `main` test uses the Hadoop LOCAL JOB RUNNER.
  */
class PipelineDriverExportSpec extends munit.FunSuite {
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

  private def conf(): Configuration = smallSplits(new Configuration(), 20000L)

  private val ExportFiles: Vector[String] =
    Phase4JsonlExport.Specs.map(_.file) :+ Phase4JsonlExport.ManifestName

  private def listNames(d: Path): Vector[String] =
    scala.util.Using
      .resource(Files.list(d))(_.iterator().asScala.map(_.getFileName.toString).toVector)
      .sorted

  private def bytes(p: Path): Vector[Byte] = Files.readAllBytes(p).toVector

  private def targetOf(root: Path, c: RunConfig): Path =
    root.resolve(c.datasetSnapshot).resolve(c.runId).resolve("phase4-jsonl")

  private def exportOk(
      c: RunConfig,
      root: String,
      executor: JobExecutor = HarnessExecutor
  ): (PipelineResult, PipelineDriver.ExportOutcome) =
    PipelineDriver
      .runAndExport(conf(), c, executor, Some(root))
      .fold(e => fail(e), (r, e) => (r, e.getOrElse(fail("no export outcome"))))

  private def assertSameBytesAsStandalone(runDir: Path, target: Path): Unit = {
    val standalone = TestSupport.tempDir("wo01-standalone").resolve("out")
    Phase4JsonlExport.exportRun(runDir, standalone).fold(e => fail(e), identity)
    assertEquals(listNames(standalone), ExportFiles.sorted)
    assertEquals(listNames(target), ExportFiles.sorted, "exactly the five files, no .crc")
    ExportFiles.foreach(n =>
      assertEquals(bytes(target.resolve(n)), bytes(standalone.resolve(n)), n)
    )
  }

  test("--export-jsonl-root: same files and bytes as the standalone export (committed samples)") {
    val c = rc(TestSupport.tempDir("wo01-run"), 1, 3, inputs)
    val root = TestSupport.tempDir("wo01-curated").resolve("curated").resolve("hadoop")
    val (r, e) = exportOk(c, root.toString)
    assert(!r.alreadyComplete)
    assert(!e.alreadyPresent)
    val target = targetOf(root, c)
    assertEquals(Paths.get(e.dir), target)
    assertSameBytesAsStandalone(Paths.get(r.runDir), target)
    assertEquals(
      e.result.files.map(f => f.file -> f.lines),
      Vector(
        "selected-works.jsonl" -> 86,
        "match-candidates.jsonl" -> 133,
        "pair-candidates.jsonl" -> 370,
        "works.jsonl" -> 158
      )
    )
    // Line counts equal the job counters (provenance check for the scale runs).
    def counter(job: String, k: String): Long =
      r.jobs.find(_.jobName == job).map(_.counters.getOrElse(k, 0L)).getOrElse(-1L)
    val lines = e.result.files.map(f => f.file -> f.lines.toLong).toMap
    assertEquals(lines("selected-works.jsonl"), counter("team-pair", "SELECTED_WORKS_EMITTED"))
    assertEquals(lines("match-candidates.jsonl"), counter("blocking", "MATCH_CANDIDATES_EMITTED"))
    assertEquals(lines("pair-candidates.jsonl"), counter("team-pair", "EMITTED_PAIRS"))
    assertEquals(
      lines("works.jsonl"),
      counter("dblp-extract", "WORKS_EMITTED") + counter("source-normalize", "WORKS_EMITTED")
    )
    val m = ujson.read(Files.readString(target.resolve(Phase4JsonlExport.ManifestName)))
    assertEquals(m("exportVersion").str, "hadoop-jsonl-export/2")
    assertEquals(m("exportManifestSchemaVersion").str, "jsonl-export-v1")
    assertEquals(m("inputRunId").str, c.runId)
    assertEquals(m("datasetSnapshot").str, c.datasetSnapshot)
    assertEquals(m("inputRunDirectory").str, Paths.get(r.runDir).toAbsolutePath.normalize.toString)
    // The export is written AFTER the run manifest and _SUCCESS, and does not change them.
    val runDir = Paths.get(r.runDir)
    assert(Files.isRegularFile(runDir.resolve("_SUCCESS")))
    assertEquals(
      m("inputRunManifestSha256").str,
      org.scholarchain.core.Hashing
        .hex(
          java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(Files.readAllBytes(runDir.resolve("_run-manifest.json")))
        )
    )
  }

  test("a file: URI export root works the same way (FileSystem API) and writes no .crc file") {
    val c = rc(TestSupport.tempDir("wo01-uri-run"), 2, 2, inputs)
    val root = TestSupport.tempDir("wo01-uri-root")
    val (r, e) = exportOk(c, root.toUri.toString)
    assert(e.dir.startsWith("file:"), e.dir)
    assertSameBytesAsStandalone(Paths.get(r.runDir), targetOf(root, c))
  }

  test("a pre-existing non-empty target is refused before any job runs; nothing is written") {
    val c = rc(TestSupport.tempDir("wo01-busy-run"), 3, 3, inputs)
    val root = TestSupport.tempDir("wo01-busy-root")
    val target = Files.createDirectories(targetOf(root, c))
    Files.writeString(target.resolve("keep.txt"), "x")
    val r = PipelineDriver.runAndExport(conf(), c, HarnessExecutor, Some(root.toString))
    assert(r.left.exists(_.contains("not empty")), r.toString)
    assert(r.left.exists(_.contains("before any job ran")), r.toString)
    assert(!Files.exists(Paths.get(PipelineDriver.runDir(c))), "no job may run")
    assertEquals(listNames(target), Vector("keep.txt"))
    assertEquals(Files.readString(target.resolve("keep.txt")), "x")
  }

  test("a target that is a regular file, or under a regular file, is refused before any job runs") {
    val c = rc(TestSupport.tempDir("wo01-file-run"), 4, 3, inputs)
    val root = TestSupport.tempDir("wo01-file-root")
    val target = targetOf(root, c)
    Files.createDirectories(target.getParent)
    Files.writeString(target, "keep")
    val r1 = PipelineDriver.runAndExport(conf(), c, HarnessExecutor, Some(root.toString))
    assert(r1.left.exists(_.contains("not a directory")), r1.toString)
    assertEquals(Files.readString(target), "keep")
    val root2 = TestSupport.tempDir("wo01-file-root2")
    Files.writeString(root2.resolve(c.datasetSnapshot), "keep")
    val r2 = PipelineDriver.runAndExport(conf(), c, HarnessExecutor, Some(root2.toString))
    assert(r2.left.exists(_.contains("has a parent that is not a directory")), r2.toString)
    assertEquals(Files.readString(root2.resolve(c.datasetSnapshot)), "keep")
    assert(!Files.exists(Paths.get(PipelineDriver.runDir(c))), "no job may run")
  }

  test("a run without _SUCCESS is refused: by the FileSystem export and by the driver") {
    // (1) the export the option runs, over a copy of a finished run without _SUCCESS
    val c = rc(TestSupport.tempDir("wo01-partial-run"), 5, 3, inputs)
    val done = PipelineDriver.run(conf(), c, HarnessExecutor).fold(e => fail(e), identity)
    val src = Paths.get(done.runDir)
    val copy = TestSupport.tempDir("wo01-partial-copy").resolve(src.getFileName.toString)
    scala.util.Using.resource(Files.walk(src)) { w =>
      w.iterator().asScala.foreach { p =>
        val t = copy.resolve(src.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t)
      }
    }
    Files.delete(copy.resolve("_SUCCESS"))
    val out = TestSupport.tempDir("wo01-partial-out").resolve("phase4-jsonl")
    val r1 = Phase4JsonlExport.exportRunFs(conf(), copy.toString, out.toString)
    assert(r1.left.exists(_.contains("no _SUCCESS")), r1.toString)
    assert(!Files.exists(out), "nothing may be written")
    // (2) the driver: a run directory without _SUCCESS (an earlier attempt) is refused, no export
    val c2 = rc(TestSupport.tempDir("wo01-partial-run2"), 6, 3, inputs)
    Files.createDirectories(Paths.get(PipelineDriver.runDir(c2)))
    val root = TestSupport.tempDir("wo01-partial-root")
    val r2 = PipelineDriver.runAndExport(conf(), c2, HarnessExecutor, Some(root.toString))
    assert(r2.left.exists(_.contains("exists without _SUCCESS")), r2.toString)
    assertEquals(listNames(root), Vector.empty[String])
  }

  test("re-run of a complete run: absent export written, identical export kept, other refused") {
    val c = rc(TestSupport.tempDir("wo01-rerun"), 7, 3, inputs)
    val root1 = TestSupport.tempDir("wo01-rerun-root1")
    val (_, e1) = exportOk(c, root1.toString)
    assert(!e1.alreadyPresent)
    val t1 = targetOf(root1, c)
    val before =
      ExportFiles.map(n => n -> (bytes(t1.resolve(n)), Files.getLastModifiedTime(t1.resolve(n))))
    // same root again: the run is complete and the export present; verified, nothing written
    val (r2, e2) = exportOk(c, root1.toString)
    assert(r2.alreadyComplete)
    assert(e2.alreadyPresent)
    assertEquals(e2.result.files, e1.result.files)
    assertEquals(
      ExportFiles.map(n => n -> (bytes(t1.resolve(n)), Files.getLastModifiedTime(t1.resolve(n)))),
      before
    )
    // a new root: the complete run gets its export (resume), with the same bytes (deterministic)
    val root2 = TestSupport.tempDir("wo01-rerun-root2")
    val (r3, e3) = exportOk(c, root2.toString)
    assert(r3.alreadyComplete)
    assert(!e3.alreadyPresent)
    val t2 = targetOf(root2, c)
    ExportFiles.foreach(n => assertEquals(bytes(t2.resolve(n)), bytes(t1.resolve(n)), n))
    // a present export that differs is refused and left as it is
    Files.writeString(t2.resolve("works.jsonl"), "{}\n")
    val r4 = PipelineDriver.runAndExport(conf(), c, HarnessExecutor, Some(root2.toString))
    assert(r4.left.exists(_.contains("differs from the export")), r4.toString)
    assert(r4.left.exists(_.contains("the run itself is complete")), r4.toString)
    assertEquals(Files.readString(t2.resolve("works.jsonl")), "{}\n")
    // an extra file is refused as well
    val root3 = TestSupport.tempDir("wo01-rerun-root3")
    Files.createDirectories(targetOf(root3, c))
    Files.writeString(targetOf(root3, c).resolve("other.txt"), "x")
    val r5 = PipelineDriver.runAndExport(conf(), c, HarnessExecutor, Some(root3.toString))
    assert(r5.left.exists(_.contains("expected exactly")), r5.toString)
    assertEquals(listNames(targetOf(root3, c)), Vector("other.txt"))
  }

  test("--export-jsonl-root needs a plain snapshot key segment; refused before any job runs") {
    val c = rc(TestSupport.tempDir("wo01-snap"), 8, 3, inputs).copy(datasetSnapshot = "snap:1")
    val root = TestSupport.tempDir("wo01-snap-root")
    val r = PipelineDriver.runAndExport(conf(), c, HarnessExecutor, Some(root.toString))
    assert(r.left.exists(_.contains("plain S3 key segment")), r.toString)
    assert(!Files.exists(Paths.get(c.outputRoot).resolve("snap:1")))
    val blank = PipelineDriver.runAndExport(conf(), c, HarnessExecutor, Some(" "))
    assert(blank.left.exists(_.contains("must not be blank")), blank.toString)
  }

  test("exportDir: <root>/<snapshot>/<runId>/phase4-jsonl, trailing slashes dropped") {
    val c = rc(TestSupport.tempDir("wo01-dir"), 9, 3, inputs)
    val want = s"s3://curated-bucket/curated/hadoop/${c.datasetSnapshot}/${c.runId}/phase4-jsonl"
    assertEquals(PipelineDriver.exportDir("s3://curated-bucket/curated/hadoop", c), want)
    assertEquals(PipelineDriver.exportDir("s3://curated-bucket/curated/hadoop/", c), want)
  }

  test("parseArgs: --export-jsonl-root takes one value and may not repeat") {
    val base = Seq("--output-root", "/o", "--snapshot", "s", "--dblp", "d.xml")
    val m = PipelineDriver
      .parseArgs(base ++ Seq("--export-jsonl-root", "s3://b/curated/hadoop"))
      .fold(e => fail(e), identity)
    assertEquals(m("export-jsonl-root"), Seq("s3://b/curated/hadoop"))
    val rep = PipelineDriver.parseArgs(
      base ++ Seq("--export-jsonl-root", "a", "--export-jsonl-root", "b")
    )
    assert(rep.left.exists(_.contains("given more than once")), rep.toString)
    val none = PipelineDriver.parseArgs(base :+ "--export-jsonl-root")
    assert(none.left.exists(_.contains("needs a value")), none.toString)
  }

  test("the export root does not change the run ID (not part of the run identity)") {
    val base = Seq(
      "--local",
      "--output-root",
      "/o",
      "--snapshot",
      "s",
      "--dblp",
      TestSupport.dblpSample.toString
    )
    def id(args: Seq[String]) =
      PipelineDriver
        .configFromArgs(conf(), PipelineDriver.parseArgs(args).fold(e => fail(e), identity))
        .fold(e => fail(e), _.runId)
    assertEquals(id(base ++ Seq("--export-jsonl-root", "/x")), id(base))
  }

  test("harness run manifest: frameworkCounters per job (empty), job counters unchanged") {
    val c = rc(TestSupport.tempDir("wo01-fc"), 10, 3, inputs)
    val r = PipelineDriver.run(conf(), c, HarnessExecutor).fold(e => fail(e), identity)
    val m = ujson.read(Files.readString(Paths.get(r.runDir).resolve("_run-manifest.json")))
    val fc = m("variable")("frameworkCounters").obj
    assertEquals(fc.keys.toVector.sorted, r.jobs.map(_.jobName).sorted)
    fc.values.foreach(v => assertEquals(v.obj.size, 0))
    assert(m("variable")("frameworkCountersNote").str.contains("empty for the in-memory harness"))
    // the ScholarChain counters stay where they were, without framework counters
    assert(!ujson.write(m("jobGraph")).contains("MAP_INPUT_RECORDS"))
  }

  // ---- object-store branch (fake s3:// over a local directory, no AWS) ----------------------

  private def fakeS3(
      prefix: String,
      failOn: Option[String] = None,
      raceOn: Option[String] = None
  ): (Configuration, Path) = {
    val base = TestSupport.tempDir(prefix)
    (FakeObjectStoreFs.configure(conf(), base.toFile, failOn, raceOn), base)
  }

  test("s3:// export root: no probe above curated/hadoop/, same bytes as the standalone export") {
    val (c3, base) = fakeS3("wo01-fake-s3")
    val c = rc(TestSupport.tempDir("wo01-s3-run"), 11, 3, inputs)
    // The run is local (artifact side), the export goes to the other file system (curated side).
    val (r, e) = PipelineDriver
      .runAndExport(c3, c, HarnessExecutor, Some("s3://wo01-bucket/curated/hadoop"))
      .fold(err => fail(err), (r, e) => (r, e.getOrElse(fail("no export outcome"))))
    assertEquals(
      e.dir,
      s"s3://wo01-bucket/curated/hadoop/${c.datasetSnapshot}/${c.runId}/phase4-jsonl"
    )
    assert(
      e.result.manifestPath.startsWith("s3://wo01-bucket/curated/hadoop/"),
      e.result.manifestPath
    )
    val local = base.resolve("curated/hadoop").resolve(c.datasetSnapshot).resolve(c.runId)
    assertSameBytesAsStandalone(Paths.get(r.runDir), local.resolve("phase4-jsonl"))
    // a re-run finds the export present and verifies it through the same file system
    val again =
      PipelineDriver.runAndExport(c3, c, HarnessExecutor, Some("s3://wo01-bucket/curated/hadoop"))
    assert(again.exists(_._2.exists(_.alreadyPresent)), again.toString)
  }

  test("fake IAM delete policy: committer temporaries, markers and Spark part names only") {
    val ok = Vector(
      "curated/hadoop/S/R/x/_temporary/0/part-r-00000",
      "curated/hadoop/S/R/phase4-jsonl_$folder$",
      "curated/hadoop/S/R/t/part-00000",
      "curated/hadoop/S/R/t/part-00000-1b2c-3d4e-5f60-7a8b-9c0d.c000"
    )
    val denied = Vector(
      "curated/hadoop/S/R/phase4-jsonl/selected-works.jsonl",
      "curated/hadoop/S/R/phase4-jsonl/works.jsonl",
      "curated/hadoop/S/R/phase4-jsonl/export-manifest.json",
      "curated/hadoop/S/R/t/part-r-00000",
      "bounded-run/x/_temporary/0/a"
    )
    ok.foreach(k => assert(FakeObjectStoreFs.deleteAllowed(k), k))
    denied.foreach(k => assert(!FakeObjectStoreFs.deleteAllowed(k), k))
  }

  test("s3:// target: non-empty refused; after a failed write the partial objects REMAIN") {
    val (c3, base) = fakeS3("wo01-fake-s3-fail", failOn = Some("works.jsonl"))
    val c = rc(TestSupport.tempDir("wo01-s3-fail-run"), 12, 3, inputs)
    val done = PipelineDriver.run(c3, c, HarnessExecutor).fold(e => fail(e), identity)
    val busy = Files.createDirectories(base.resolve("curated/hadoop/busy/phase4-jsonl"))
    Files.writeString(busy.resolve("keep.txt"), "x")
    val r1 = Phase4JsonlExport.exportRunFs(
      c3,
      done.runDir,
      "s3://wo01-bucket/curated/hadoop/busy/phase4-jsonl"
    )
    assert(r1.left.exists(_.contains("not empty")), r1.toString)
    assertEquals(listNames(busy), Vector("keep.txt"))
    val target = "s3://wo01-bucket/curated/hadoop/fail/phase4-jsonl"
    val r2 = Phase4JsonlExport.exportRunFs(c3, done.runDir, target)
    assert(
      r2.left.exists(_.contains("write failed: injected write failure on works.jsonl")),
      r2.toString
    )
    // The role may not delete *.jsonl (as emr_delete): the three files written before the failure
    // stay, are reported by URI, and the folder is reported as PARTIAL OUTPUT REMAINS.
    assert(r2.left.exists(_.contains(s"PARTIAL OUTPUT REMAINS at $target")), r2.toString)
    Vector("selected-works.jsonl", "match-candidates.jsonl", "pair-candidates.jsonl").foreach { n =>
      assert(r2.left.exists(_.contains(s"$target/$n")), s"$n not reported: $r2")
    }
    assert(!r2.left.exists(_.contains("was removed")), r2.toString)
    val dir = base.resolve("curated/hadoop/fail/phase4-jsonl")
    assertEquals(
      listNames(dir),
      Vector("match-candidates.jsonl", "pair-candidates.jsonl", "selected-works.jsonl")
    )
  }

  test("s3:// driver: failed export says PARTIAL OUTPUT REMAINS; same attempt refused; new ok") {
    val root = "s3://wo01-bucket/curated/hadoop"
    val (failing, base) = fakeS3("wo01-fake-s3-attempt", failOn = Some("works.jsonl"))
    val healthy = FakeObjectStoreFs.configure(conf(), base.toFile)
    val out = TestSupport.tempDir("wo01-s3-attempt-run")
    val c1 = rc(out, 21, 3, inputs)
    val r1 = PipelineDriver.runAndExport(failing, c1, HarnessExecutor, Some(root))
    assert(r1.left.exists(_.contains("the run itself is complete")), r1.toString)
    assert(r1.left.exists(_.contains("PARTIAL OUTPUT REMAINS")), r1.toString)
    assert(r1.left.exists(_.contains("recovery: re-run with a new --attempt")), r1.toString)
    val t1 = base.resolve("curated/hadoop").resolve(c1.datasetSnapshot).resolve(c1.runId)
    val partial = listNames(t1.resolve("phase4-jsonl"))
    assertEquals(partial.size, 3)
    // the same attempt (same run ID, same folder) is refused, even with writes working again
    val again = PipelineDriver.runAndExport(healthy, c1, HarnessExecutor, Some(root))
    assert(again.left.exists(_.contains("expected exactly")), again.toString)
    assertEquals(listNames(t1.resolve("phase4-jsonl")), partial)
    // a new attempt is a new run ID and so a new folder: the export succeeds there
    val c2 = rc(out, 22, 3, inputs)
    assertNotEquals(c2.runId, c1.runId)
    val (_, e2) = PipelineDriver
      .runAndExport(healthy, c2, HarnessExecutor, Some(root))
      .fold(err => fail(err), (r, e) => (r, e.getOrElse(fail("no export outcome"))))
    assert(e2.dir.endsWith(s"/${c2.runId}/phase4-jsonl"), e2.dir)
    assertEquals(
      listNames(
        base
          .resolve("curated/hadoop")
          .resolve(c2.datasetSnapshot)
          .resolve(c2.runId)
          .resolve("phase4-jsonl")
      ),
      ExportFiles.sorted
    )
  }

  test("s3:// a file created by another writer first is never deleted (finding 4)") {
    val (c3, base) = fakeS3("wo01-fake-s3-race", raceOn = Some("selected-works.jsonl"))
    val c = rc(TestSupport.tempDir("wo01-s3-race-run"), 13, 3, inputs)
    val done = PipelineDriver.run(c3, c, HarnessExecutor).fold(e => fail(e), identity)
    val target = "s3://wo01-bucket/curated/hadoop/race/phase4-jsonl"
    val r = Phase4JsonlExport.exportRunFs(c3, done.runDir, target)
    assert(r.left.exists(_.contains("write failed")), r.toString)
    assert(
      r.left.exists(_.contains("not created by this run, left alone: selected-works.jsonl")),
      r.toString
    )
    val f = base.resolve("curated/hadoop/race/phase4-jsonl/selected-works.jsonl")
    assertEquals(Files.readString(f), "written by another writer")
  }

  test("main exits 2 with PARTIAL OUTPUT REMAINS when the s3:// export write fails") {
    val dir = TestSupport.tempDir("wo01-main-partial")
    val base = Files.createDirectories(dir.resolve("bucket"))
    val args = Vector(
      "--local",
      "--output-root",
      dir.resolve("out").toString,
      "--snapshot",
      "snap-wo01a",
      "--dblp",
      inputs("dblp"),
      "--sv",
      "dblp=2026-11-01",
      "--dtd",
      TestSupport.dtdPath.toString,
      "--export-jsonl-root",
      "s3://wo01-bucket/curated/hadoop"
    )
    // The run is made complete in process (harness), so main only exports (no job runs).
    val local = new Configuration()
    local.set("mapreduce.framework.name", "local")
    local.set("fs.defaultFS", "file:///")
    val c = PipelineDriver
      .parseArgs(args)
      .flatMap(PipelineDriver.configFromArgs(local, _))
      .fold(e => fail(e), identity)
    PipelineDriver.run(local, c, HarnessExecutor).fold(e => fail(e), identity)
    // The child JVM finds the fake s3:// (failing on works.jsonl) through a core-site.xml.
    val site = Files.createDirectories(dir.resolve("site"))
    Files.writeString(
      site.resolve("core-site.xml"),
      s"""<?xml version="1.0"?>
         |<configuration>
         |  <property><name>fs.s3.impl</name><value>${classOf[
          FakeObjectStoreFs
        ].getName}</value></property>
         |  <property><name>fs.s3.impl.disable.cache</name><value>true</value></property>
         |  <property><name>${FakeObjectStoreFs.BaseKey}</name><value>$base</value></property>
         |  <property><name>${FakeObjectStoreFs.FailOnKey}</name><value>works.jsonl</value></property>
         |</configuration>
         |""".stripMargin
    )
    val javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    val cp = site.toString + java.io.File.pathSeparator + System.getProperty("java.class.path")
    val pb = new ProcessBuilder(
      (Seq(javaBin, "-cp", cp, "org.scholarchain.hadoop.PipelineDriver") ++ args)*
    )
    val errFile = dir.resolve("stderr.txt")
    pb.redirectError(errFile.toFile)
    pb.redirectOutput(dir.resolve("stdout.txt").toFile)
    val code = pb.start().waitFor()
    val err = Files.readString(errFile)
    assertEquals(code, 2, err.takeRight(4000))
    assert(err.contains("PARTIAL OUTPUT REMAINS"), err.takeRight(4000))
    assert(err.contains("recovery: re-run with a new --attempt"), err.takeRight(4000))
    val t = base.resolve("curated/hadoop/snap-wo01a").resolve(c.runId).resolve("phase4-jsonl")
    assertEquals(
      listNames(t),
      Vector("match-candidates.jsonl", "pair-candidates.jsonl", "selected-works.jsonl")
    )
  }

  /** Real Hadoop local job runner, through `main` as the EMR step calls it. */
  test("main --local --export-jsonl-root: exit 0, export written, framework counters recorded") {
    val dir = TestSupport.tempDir("wo01-main")
    val out = dir.resolve("out")
    val root = dir.resolve("curated")
    val args = Seq(
      "--local",
      "--output-root",
      out.toString,
      "--snapshot",
      "snap-wo01",
      "--dtd",
      TestSupport.dtdPath.toString,
      "--dblp",
      inputs("dblp"),
      "--openalex-works",
      inputs("openalex-works"),
      "--openalex-authors",
      inputs("openalex-authors"),
      "--crossref-works",
      inputs("crossref-works"),
      "--orcid-xml",
      inputs("orcid-xml"),
      "--sv",
      "dblp=2026-11-01",
      "--reducers",
      "2",
      "--export-jsonl-root",
      root.toString
    )
    val javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    val pb = new ProcessBuilder(
      (Seq(javaBin, "-cp", System.getProperty("java.class.path")) ++ Seq(
        "org.scholarchain.hadoop.PipelineDriver"
      ) ++ args)*
    )
    val errFile = dir.resolve("stderr.txt")
    val outFile = dir.resolve("stdout.txt")
    pb.redirectError(errFile.toFile)
    pb.redirectOutput(outFile.toFile)
    val code = pb.start().waitFor()
    val err = Files.readString(errFile)
    assertEquals(code, 0, err.takeRight(4000))
    val stdout =
      new String(Files.readAllBytes(outFile), StandardCharsets.UTF_8).linesIterator.toVector
    val last = stdout.last
    assert(last.startsWith("complete: ") && last.endsWith("/_run-manifest.json"), last)
    assert(stdout.exists(_.startsWith("jsonl export: ")), stdout.takeRight(10).mkString("\n"))
    val runDir = Paths.get(last.stripPrefix("complete: ").stripSuffix("/_run-manifest.json"))
    val target =
      root.resolve("snap-wo01").resolve(runDir.getFileName.toString).resolve("phase4-jsonl")
    assertSameBytesAsStandalone(runDir, target)
    val m = ujson.read(Files.readString(runDir.resolve("_run-manifest.json")))
    assertEquals(m("executor").str, "hadoop-job-runner")
    val fc = m("variable")("frameworkCounters")
    m("jobGraph").arr.foreach { j =>
      val job = j("job").str
      val c = fc(job).obj
      (JobSupport.FrameworkTaskCounters.map(_.name) ++ JobSupport.FrameworkJobCounters.map(_.name))
        .foreach(k => assert(c.contains(k), s"$job: $k"))
      assert(c("MAP_INPUT_RECORDS").num > 0, s"$job: ${ujson.write(fc(job))}")
      // framework counters never leak into the ScholarChain counter group
      assert(!j("counters").obj.contains("MAP_INPUT_RECORDS"), job)
    }
    assertEquals(
      fc("dblp-extract")("MAP_INPUT_RECORDS").num,
      j(m, "dblp-extract")("counters")("INPUT_RECORDS").num
    )
    val em = ujson.read(Files.readString(target.resolve(Phase4JsonlExport.ManifestName)))
    def lines(f: String) = em("files").arr.find(_("file").str == f).get("lines").num
    assertEquals(
      lines("selected-works.jsonl"),
      j(m, "team-pair")("counters")("SELECTED_WORKS_EMITTED").num
    )
    assertEquals(
      lines("match-candidates.jsonl"),
      j(m, "blocking")("counters")("MATCH_CANDIDATES_EMITTED").num
    )
    assertEquals(lines("pair-candidates.jsonl"), j(m, "team-pair")("counters")("EMITTED_PAIRS").num)
    println(s"WO01-LOCAL-RUNNER frameworkCounters: ${ujson.write(fc)}")
    println(s"WO01-LOCAL-RUNNER export files: ${ujson.write(em("files"))}")
  }

  private def j(m: ujson.Value, job: String): ujson.Value =
    m("jobGraph").arr.find(_("job").str == job).getOrElse(fail(s"no job $job"))
}
