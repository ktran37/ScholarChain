package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scholarchain.entityresolution.run.ResolveCli

import TestSupport.root

/** P5-WO-22 (shared labelsRead check; missing manifest and directory-as-file are exit 2). TEST-ONLY
  * synthetic labels in temporary directories.
  */
class Wo22ReviewSpec extends munit.FunSuite {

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

  private lazy val dir = Files.createTempDirectory("er-wo22")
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

  test("labelsRead that is not absent or boolean false is exit 1 in BOTH tools, nothing written") {
    val good = ujson.read(read(run.resolve("manifest.json"))).asInstanceOf[ujson.Obj]
    def withLR(v: ujson.Value): String = {
      val m = ujson.read(ujson.write(good)).asInstanceOf[ujson.Obj]
      m("labelsRead") = v; ujson.write(m)
    }
    val variants = Seq[(String, ujson.Value)](
      "str" -> ujson.Str("yes"),
      "str-false" -> ujson.Str("false"),
      "true" -> ujson.True,
      "num" -> ujson.Num(0),
      "null" -> ujson.Null,
      "arr" -> ujson.Arr()
    )
    for ((n, v) <- variants) {
      val bad = badRun(s"w22-run-$n", Some(withLR(v)))
      val eo = dir.resolve(s"w22-eval-$n")
      val e = withStderr(TestSupport.evalCli(evalArgs(split, eo, bad)))
      assertEquals(e._1, 1, s"evaluate $n")
      assert(!written(eo), s"evaluate $n wrote")
      val co = dir.resolve(s"w22-cr-$n")
      val c = withStderr(TestSupport.cli(crArgs(split, co, Some(bad))))
      assertEquals(c._1, 1, s"candidate-recall $n")
      assert(c._2.contains("labelsRead"), s"candidate-recall $n message: ${c._2}")
      assert(!written(co), s"candidate-recall $n wrote")
    }
    // boolean false and an absent key are still accepted by both
    val absent = {
      val m = ujson.read(ujson.write(good)).asInstanceOf[ujson.Obj]
      m.value.remove("labelsRead"); ujson.write(m)
    }
    for ((n, t) <- Seq("false" -> withLR(ujson.False), "absent" -> absent)) {
      val bad = badRun(s"w22-ok-$n", Some(t))
      val co = dir.resolve(s"w22-ok-cr-$n")
      val c = withStderr(TestSupport.cli(crArgs(split, co, Some(bad))))._1
      // round 16 F7: the labelsRead value does not refuse a valid run; the exit code is exact
      assertEquals(c, 0, s"candidate-recall $n")
      assert(written(co), s"candidate-recall $n wrote nothing")
    }
  }

  test("runManifestShape itself refuses a non-false labelsRead") {
    val ok =
      """{"runId":"r","manifestSchemaVersion":"resolution-manifest-v2","input":{"sha256":"x"}}"""
    assert(EvaluationTool.runManifestShape(ok).isRight)
    assert(
      EvaluationTool
        .runManifestShape(
          """{"runId":"r","manifestSchemaVersion":"resolution-manifest-v2","input":{"sha256":"x"},"labelsRead":false}"""
        )
        .isRight
    )
    for (v <- Seq("true", "\"no\"", "0", "null"))
      assert(
        EvaluationTool
          .runManifestShape(
            s"""{"runId":"r","manifestSchemaVersion":"resolution-manifest-v2","input":{"sha256":"x"},"labelsRead":$v}"""
          )
          .isLeft,
        v
      )
  }

  test("a --run-dir without manifest.json is exit 2 in both tools, nothing written") {
    val bad = badRun("w22-no-manifest", None)
    Files.delete(bad.resolve("manifest.json"))
    val eo = dir.resolve("w22-nm-eval")
    val e = withStderr(TestSupport.evalCli(evalArgs(split, eo, bad)))
    assertEquals(e._1, 2)
    assert(e._2.contains("manifest.json"), e._2)
    assert(!written(eo))
    val co = dir.resolve("w22-nm-cr")
    val c = withStderr(TestSupport.cli(crArgs(split, co, Some(bad))))
    assertEquals(c._1, 2)
    assert(!written(co))
  }

  test("a directory passed as a file input flag, or a file as --run-dir, is exit 2 in both tools") {
    val d = dir.resolve("w22-a-directory")
    Files.createDirectories(d)
    val out = dir.resolve("w22-dir-out")
    def swap(a: Vector[String], flag: String, v: String) = a.updated(a.indexOf(flag) + 1, v)
    for (flag <- Seq("--queue", "--labels", "--split-manifest"))
      assertEquals(
        withStderr(TestSupport.evalCli(swap(evalArgs(split, out), flag, d.toString)))._1,
        2,
        s"evaluate $flag"
      )
    assertEquals(
      withStderr(TestSupport.evalCli(swap(evalArgs(split, out), "--run-dir", labels.toString)))._1,
      2,
      "evaluate --run-dir is a file"
    )
    for (flag <- Seq("--queue", "--labels", "--split-manifest", "--works", "--match-candidates"))
      assertEquals(
        withStderr(TestSupport.cli(swap(crArgs(split, out), flag, d.toString)))._1,
        2,
        s"candidate-recall $flag"
      )
    assertEquals(
      withStderr(TestSupport.cli(crArgs(split, out, Some(labels))))._1,
      2,
      "candidate-recall --run-dir is a file"
    )
    assert(!written(out))
  }
}
