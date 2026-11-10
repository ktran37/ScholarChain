package org.scholarchain.hadoop

import java.nio.file.{Files, Path, Paths}

/** M2 (P5-WO-24): `PipelineDriver` command-line parsing is strict, like `Phase4JsonlExport`: an
  * unknown flag, a stray argument, a flag without a value, a malformed or repeated `--sv`, and a
  * repeated flag are usage errors (exit 2, clear stderr, nothing written). Every documented valid
  * invocation still parses.
  */
class PipelineDriverArgsSpec extends munit.FunSuite {

  private val valid: Seq[String] = Seq(
    "--local",
    "--output-root",
    "/o",
    "--snapshot",
    "snapshot-2026-11-05",
    "--dtd",
    "../../datasets/schemas/dblp/dblp-2023-06-28.dtd",
    "--dblp",
    "../../datasets/samples/dblp/dblp-2026-11-01-sample.xml",
    "--openalex-works",
    "w.jsonl",
    "--openalex-authors",
    "a.jsonl",
    "--crossref-works",
    "c.jsonl",
    "--orcid-xml",
    "../../datasets/samples/orcid/orcid-synthetic-9999-0000-0000-00*.xml",
    "--sv",
    "dblp=2026-11-01",
    "--sv",
    "openalex=2026-11-04",
    "--sv",
    "crossref=2026-11-04",
    "--sv",
    "orcid=SYNTHETIC",
    "--reducers",
    "2",
    "--max-team-size",
    "100",
    "--max-block-size",
    "500",
    "--max-link-members",
    "50",
    "--code-version",
    "custom/1",
    "--attempt",
    "1"
  )

  private def bad(args: Seq[String])(fragment: String): Unit = {
    val r = PipelineDriver.parseArgs(args)
    assert(r.left.exists(_.contains(fragment)), s"${args.mkString(" ")} -> $r")
  }

  test("every documented flag in the README command still parses") {
    val m = PipelineDriver.parseArgs(valid).fold(e => fail(e), identity)
    assertEquals(m("local"), Seq("true"))
    assertEquals(
      m("sv"),
      Seq("dblp=2026-11-01", "openalex=2026-11-04", "crossref=2026-11-04", "orcid=SYNTHETIC")
    )
    assertEquals(m("attempt"), Seq("1"))
    assertEquals(m("orcid-xml").size, 1)
    assertEquals(m.size, 16)
    // a separator-free value containing '=' stays a value (not an --sv): fine for paths
    assert(PipelineDriver.parseArgs(Seq("--dblp", "a=b.xml")).isRight)
  }

  test("unknown flag, including the --name=value form, is a usage error") {
    bad(valid :+ "--bogus" :+ "1")("unknown argument '--bogus'")
    bad(valid :+ "--force")("unknown argument '--force'")
    bad(Seq("--output-root=/o", "--snapshot", "s"))("unknown argument '--output-root=/o'")
    bad(Seq("--local=true"))("unknown argument '--local=true'")
  }

  test("stray argument is a usage error") {
    bad(valid :+ "stray")("unexpected argument 'stray'")
    bad("stray" +: valid)("unexpected argument 'stray'")
    bad(Seq("--snapshot", "s", "extra", "more"))("unexpected argument 'extra'")
  }

  test("flag without a value (last, or followed by another flag) is a usage error") {
    bad(valid :+ "--reducers")("--reducers needs a value")
    bad(Seq("--snapshot", "--output-root", "/o"))("--snapshot needs a value")
    bad(Seq("--sv"))("--sv needs a value")
    bad(Seq("--dblp", "--local"))("--dblp needs a value")
  }

  test("malformed --sv is a usage error: no '=', empty key, empty value, repeated dataset") {
    bad(valid :+ "--sv" :+ "dblp")("malformed --sv 'dblp'")
    bad(Seq("--sv", "=1"))("malformed --sv '=1'")
    bad(Seq("--sv", "dblp="))("malformed --sv 'dblp='")
    bad(Seq("--sv", "dblp=1", "--sv", "dblp=2"))("--sv dblp given more than once")
    assert(PipelineDriver.parseArgs(Seq("--sv", "a=b=c")).isRight)
  }

  test("repeated flag is a usage error, --local included; --sv for different datasets may repeat") {
    bad(Seq("--snapshot", "a", "--snapshot", "b"))("--snapshot given more than once")
    bad(valid ++ Seq("--attempt", "2"))("--attempt given more than once")
    bad(valid ++ Seq("--dblp", "x.xml"))("--dblp given more than once")
    bad(Seq("--local", "--local"))("--local given more than once")
    assert(PipelineDriver.parseArgs(Seq("--sv", "a=1", "--sv", "b=2")).isRight)
  }

  private def runMain(args: Seq[String]): (Int, String) = {
    val dir = TestSupport.tempDir("driver-main-proc")
    val javaBin = Paths.get(System.getProperty("java.home"), "bin", "java").toString
    val pb = new ProcessBuilder(
      (Seq(javaBin, "-cp", System.getProperty("java.class.path")) ++ Seq(
        "org.scholarchain.hadoop.PipelineDriver"
      ) ++ args)*
    )
    val errFile = dir.resolve("stderr.txt")
    pb.redirectError(errFile.toFile)
    pb.redirectOutput(java.lang.ProcessBuilder.Redirect.DISCARD)
    val code = pb.start().waitFor()
    (code, Files.readString(errFile))
  }

  private def okArgs(out: Path): Seq[String] = Seq(
    "--local",
    "--output-root",
    out.toString,
    "--snapshot",
    "snap-strict",
    "--dtd",
    TestSupport.dtdPath.toString,
    "--dblp",
    TestSupport.dblpSample.toString,
    "--sv",
    "dblp=2026-11-01"
  )

  test("main: each kind of bad argument exits 2 with a usage message and writes nothing") {
    val cases: Vector[(String, Seq[String])] = Vector(
      "unknown flag" -> Seq("--bogus", "1"),
      "stray" -> Seq("stray"),
      "valueless" -> Seq("--attempt"),
      "malformed sv" -> Seq("--sv", "dblp"),
      "repeated" -> Seq("--reducers", "1", "--reducers", "2"),
      "repeated sv dataset" -> Seq("--sv", "dblp=2026-11-02")
    )
    cases.foreach { (name, extra) =>
      val out = TestSupport.tempDir("driver-strict").resolve("out")
      val (code, err) = runMain(okArgs(out) ++ extra)
      assertEquals(code, 2, s"$name: $err")
      assert(err.contains("usage error:"), s"$name: $err")
      assert(err.contains("usage: PipelineDriver"), s"$name: $err")
      assert(!Files.exists(out), s"$name: output root must not be created")
    }
  }

  test("main: a valid invocation still completes (exit 0) and writes the run") {
    val out = TestSupport.tempDir("driver-valid").resolve("out")
    val (code, err) = runMain(okArgs(out))
    assertEquals(code, 0, err)
    assert(Files.isDirectory(out.resolve("snap-strict")), "run directory expected")
  }
}
