package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scholarchain.entityresolution.run.ResolveCli

import TestSupport.root

/** P5-WO-17 (review round 11, module items 1 to 4). TEST-ONLY synthetic labels in temporary
  * directories.
  */
class Wo17ReviewSpec extends munit.FunSuite {

  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get
  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(t: String) = SourceRecords.sha256(t.getBytes(StandardCharsets.UTF_8))

  private def withStderr[T](f: => T): (T, String) = {
    val old = System.err
    val buf = new ByteArrayOutputStream()
    System.setErr(new PrintStream(buf, true, "UTF-8"))
    try { val r = f; (r, buf.toString("UTF-8")) }
    finally System.setErr(old)
  }

  private lazy val dir = Files.createTempDirectory("er-wo17")
  private lazy val labelsText = TestOnlySyntheticLabels.csv(queue)
  private lazy val labels: Path = {
    val p = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(p, labelsText)
    p
  }
  private lazy val accepted: Vector[Label] =
    LabelFile
      .validateWith(labelsText, queue, java.time.Instant.now(), TestSupport.AllowTestOnly)
      .fold(e => fail(e), _.accepted)
  private lazy val split: Path = {
    val p = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          p.toString
        )
      ),
      0
    )
    p
  }
  private lazy val run: Path = {
    val out = dir.resolve("run-out")
    assertEquals(
      ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--queue",
          root.relativize(queuePath).toString,
          "--out-dir",
          out.toString
        )
      ),
      0
    )
    Using.resource(Files.list(out))(
      _.iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()
    )
  }

  private def evalArgs(splitP: Path, out: Path, runDir: Path = run) =
    Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      splitP.toString,
      "--run-dir",
      runDir.toString,
      "--out-dir",
      out.toString
    )

  private val works = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
  private def crArgs(splitP: Path, out: Path, runDir: Option[Path] = None) =
    Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      splitP.toString,
      "--works",
      works.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      works.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      out.toString
    ) ++ runDir.toVector.flatMap(d => Vector("--run-dir", d.toString))

  /** A fully self-consistent manifest: assignments RECOMPUTED for (seed, pct) and re-hashed. */
  private def consistent(name: String, seed: String, pct: Int): Path = {
    val m = SplitDesign.manifest(
      SplitDesign.assign(accepted, queue, seed, pct),
      accepted,
      sha(queueText),
      sha(labelsText),
      seed,
      pct,
      queue
    )
    val p = dir.resolve(name)
    Files.writeString(p, ujson.write(m, indent = 2) + "\n")
    p
  }

  private def written(d: Path): Boolean = Files.exists(d) && Files.list(d).iterator.hasNext

  // ---- item 1 -----------------------------------------------------------------------------------

  test("1: a self-consistent re-hashed split with another seed or percent is refused everywhere") {
    val frozen = ujson.read(read(split))
    assertEquals(frozen("seed").str, SplitDesign.Seed)
    assertEquals(frozen("calibrationPercent").num.toInt, SplitDesign.CalibrationPercent)
    val cases = Seq(
      ("seed", "another-seed/v9", SplitDesign.CalibrationPercent),
      ("pct50", SplitDesign.Seed, 50),
      ("pct0", SplitDesign.Seed, 0),
      ("pct100", SplitDesign.Seed, 100),
      ("pct101", SplitDesign.Seed, 101),
      ("pctm1", SplitDesign.Seed, -1)
    )
    for ((n, seed, pct) <- cases) {
      val p = consistent(s"w17-$n.json", seed, pct)
      // check-split lists its problems on stdout and exits 1; nothing goes to stderr
      val stdout = new ByteArrayOutputStream()
      val (c, err) = withStderr(
        scala.Console.withOut(new PrintStream(stdout, true, "UTF-8"))(
          TestSupport.cli(
            Vector(
              "check-split",
              "--queue",
              queuePath.toString,
              "--labels",
              labels.toString,
              "--manifest",
              p.toString
            )
          )
        )
      )
      assertEquals(c, 1, n)
      assertEquals(err, "", n)
      val printed = stdout.toString("UTF-8")
      assert(printed.contains("seed") || printed.contains("calibrationPercent"), s"$n: $printed")
      val problems = SplitDesign.verify(
        ujson.read(read(p)),
        accepted,
        queue,
        sha(labelsText),
        sha(queueText)
      )
      assert(problems.exists(x => x.contains("seed") || x.contains("calibrationPercent")), n)
      val eo = dir.resolve(s"w17-eval-$n")
      assertEquals(withStderr(TestSupport.evalCli(evalArgs(p, eo)))._1, 1, n)
      assert(!written(eo), s"$n evaluate wrote output")
      val co = dir.resolve(s"w17-cr-$n")
      assertEquals(withStderr(TestSupport.cli(crArgs(p, co)))._1, 1, n)
      assert(!written(co), s"$n candidate-recall wrote output")
    }
    // the frozen 60/40 split itself still passes check-split
    val ok = consistent("w17-ok.json", SplitDesign.Seed, SplitDesign.CalibrationPercent)
    assertEquals(
      SplitDesign.verify(ujson.read(read(ok)), accepted, queue, sha(labelsText), sha(queueText)),
      Vector.empty[String]
    )
  }

  // ---- item 2 -----------------------------------------------------------------------------------

  private def badRun(name: String, manifest: Option[String]): Path = {
    val bad = dir.resolve(name)
    Using.resource(Files.walk(run)) { st =>
      st.iterator.asScala.foreach { p =>
        val t = bad.resolve(run.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t)
      }
    }
    manifest.foreach(t => Files.writeString(bad.resolve("manifest.json"), t))
    bad
  }

  test("2: a truncated, non-JSON or wrong-typed run manifest is a clean exit 1, nothing written") {
    val good = read(run.resolve("manifest.json"))
    def mut(f: ujson.Obj => Unit): String = {
      val m = ujson.read(good).asInstanceOf[ujson.Obj]
      f(m); ujson.write(m)
    }
    val variants = Seq[(String, String)](
      "truncated" -> good.take(good.length / 2),
      "nonjson" -> "this is not json",
      "empty" -> "",
      "array" -> "[]",
      "runId-num" -> mut(_("runId") = 5),
      "no-runId" -> mut(m => { m.value.remove("runId"); () }),
      "input-str" -> mut(_("input") = "x"),
      "input-sha-num" -> mut(_("input") = ujson.Obj("sha256" -> 7)),
      "no-input" -> mut(m => { m.value.remove("input"); () }),
      "labelsRead-str" -> mut(_("labelsRead") = "yes"),
      "policies-str" -> mut(_("policies") = "x"),
      "policy-hash-num" -> mut(m => m("policies").obj.values.foreach(_("hash") = 3))
    )
    for ((n, text) <- variants) {
      val bad = badRun(s"w17-run-$n", Some(text))
      val eo = dir.resolve(s"w17-run-eval-$n")
      val r = Try(withStderr(TestSupport.evalCli(evalArgs(split, eo, bad))))
      assert(r.isSuccess, s"evaluate $n threw ${r.failed.toOption}")
      assertEquals(r.get._1, 1, s"evaluate $n")
      assert(r.get._2.nonEmpty, s"evaluate $n printed no message")
      assert(!written(eo), s"evaluate $n wrote output")
      val co = dir.resolve(s"w17-run-cr-$n")
      val c = Try(withStderr(TestSupport.cli(crArgs(split, co, Some(bad)))))
      assert(c.isSuccess, s"candidate-recall $n threw ${c.failed.toOption}")
      // round 16 F6: no skip. Every bad run is refused by candidate-recall too (labelsRead is checked
      // by both tools since P5-WO-22; the policy hash is checked by candidate-recall through the
      // same run-manifest reader)
      assertEquals(c.get._1, 1, s"candidate-recall $n")
      assert(!written(co), s"candidate-recall $n wrote output")
    }
  }

  // ---- item 3 -----------------------------------------------------------------------------------

  test("3: passesGate requires heldOutValid to be PRESENT and the JSON boolean true") {
    def g(s: String) = EvaluationTool.passesGate(ujson.read(s))
    assert(g("""{"status":"VALID","heldOutValid":true,"invalidReasons":[]}"""))
    assert(g("""{"status":"VALID","heldOutValid":true}"""))
    assert(!g("""{"status":"VALID"}"""))
    assert(!g("""{"status":"VALID","invalidReasons":[]}"""))
    assert(!g("""{"status":"VALID","heldOutValid":null}"""))
  }

  // ---- item 4 -----------------------------------------------------------------------------------

  test(
    "4: an unreadable --queue/--labels/--split-manifest/--run-dir/--works is exit 2; refusal stays 1"
  ) {
    val out = dir.resolve("w17-unread")
    val nope = dir.resolve("does-not-exist")
    val ea = evalArgs(split, out)
    def swap(a: Vector[String], flag: String, v: String) = a.updated(a.indexOf(flag) + 1, v)
    for (flag <- Seq("--queue", "--labels", "--split-manifest", "--run-dir")) {
      val (c, err) = withStderr(TestSupport.evalCli(swap(ea, flag, nope.toString)))
      assertEquals(c, 2, s"evaluate $flag")
      assert(err.nonEmpty)
    }
    val ca = crArgs(split, out)
    for (flag <- Seq("--queue", "--labels", "--split-manifest", "--works", "--match-candidates")) {
      val (c, _) = withStderr(TestSupport.cli(swap(ca, flag, nope.toString)))
      assertEquals(c, 2, s"candidate-recall $flag")
    }
    val (c2, _) =
      withStderr(TestSupport.cli(crArgs(split, out, Some(nope))))
    assertEquals(c2, 2, "candidate-recall --run-dir")
    assert(!written(out))
    // refusal by validation or binding stays 1: label file that no longer matches the split
    val other = dir.resolve("w17-other-labels.csv")
    Files.writeString(other, labelsText.replace("MATCH", "NON_MATCH"))
    val (c3, _) = withStderr(
      TestSupport.evalCli(swap(ea, "--labels", other.toString))
    )
    assertEquals(c3, 1)
  }
}
