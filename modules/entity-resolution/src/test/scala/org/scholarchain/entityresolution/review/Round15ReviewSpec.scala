package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.entityresolution.run.ResolveCli

import TestSupport.root

/** P5-WO-09 round 15, items 3 and 4 (module tests): the gate predicate, strict command lines,
  * `freeze-split` against the batch's queue hash, wrong-typed fields of a re-hashed split manifest,
  * and a supplied batch manifest that binds another queue. TEST-ONLY synthetic labels in temporary
  * directories.
  */
class Round15ReviewSpec extends munit.FunSuite {

  // P5-WO-ADOPT-RULE2: the batch manifest binds the rule-1 queue it was frozen from, which is kept
  // byte for byte under review-queue-rule1/ (review-queue/ holds the adopted rule-2 queue, to which
  // no batch is bound). The binding tests here therefore run on the frozen rule-1 queue.
  private val queuePath =
    root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")
  private val batchPath = root.resolve("modules/entity-resolution/review-queue/batch-manifest.json")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(text: String) = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  private def withStderr[T](f: => T): (T, String) = {
    val old = System.err
    val buf = new ByteArrayOutputStream()
    System.setErr(new PrintStream(buf, true, "UTF-8"))
    try { val r = f; (r, buf.toString("UTF-8")) }
    finally System.setErr(old)
  }

  private lazy val dir = Files.createTempDirectory("er-r15")
  private lazy val labels: Path = {
    val p = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(p, TestOnlySyntheticLabels.csv(queue))
    p
  }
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

  private def evalArgs(splitP: Path, out: Path, extra: Vector[String] = Vector.empty) =
    Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      splitP.toString,
      "--run-dir",
      run.toString,
      "--out-dir",
      out.toString
    ) ++ extra

  // ---- the gate predicate ---------------------------------------------------------------------

  test("passesGate: VALID passes; INVALID, missing status, heldOutValid=false and reasons fail") {
    val valid = ujson.read("""{"status":"VALID","heldOutValid":true,"invalidReasons":[]}""")
    assert(EvaluationTool.passesGate(valid))
    val noRunDir = ujson.read("""{"status":"VALID"}""")
    assert(!EvaluationTool.passesGate(noRunDir)) // P5-WO-17: absent heldOutValid fails closed
    for (
      bad <- Seq(
        """{"status":"INVALID","heldOutValid":false,"invalidReasons":["x"]}""",
        """{"status":"INVALID"}""",
        """{"heldOutValid":true}""",
        """{}""",
        """{"status":"VALID","heldOutValid":false}""",
        """{"status":"VALID","heldOutValid":true,"invalidReasons":["x"]}""",
        """{"status":"valid"}""",
        """{"status":true}""",
        """[]""",
        """"VALID""""
      )
    ) assert(!EvaluationTool.passesGate(ujson.read(bad)), bad)
  }

  test("passesGate on real output: the valid report passes, an INVALID diagnostic never does") {
    val ok = dir.resolve("gate-ok")
    assertEquals(TestSupport.evalCli(evalArgs(split, ok)), 0)
    assert(EvaluationTool.passesGate(ujson.read(read(ok.resolve("evaluation-report.json")))))
    // a policy hash that is not the bundled one makes the binding invalid
    val bad = dir.resolve("gate-run")
    Using.resource(Files.walk(run)) { st =>
      st.iterator.asScala.foreach { p =>
        val t = bad.resolve(run.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t)
      }
    }
    val m = ujson.read(read(bad.resolve("manifest.json")))
    for ((_, p) <- m("policies").obj) p("hash") = "sha256:" + "d" * 64
    Files.writeString(bad.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    val out = dir.resolve("gate-bad")
    val args = evalArgs(split, out, Vector("--allow-invalid-held-out")).patch(
      evalArgs(split, out).indexOf(run.toString),
      Vector(bad.toString),
      1
    )
    val (code, _) = withStderr(TestSupport.evalCli(args))
    assertEquals(code, 3)
    val r = ujson.read(read(out.resolve("evaluation-report.INVALID.json")))
    assert(!EvaluationTool.passesGate(r))
    assert(r("invalidReasons").arr.exists(_.str.contains("bundled")), r("invalidReasons").toString)
    assertEquals(r("policyCalibration")("WORK")("policyHashMatchesBundled").bool, false)
  }

  // ---- strict command lines ---------------------------------------------------------------------

  test("a valueless flag is a usage error (exit 2) in every command line, and writes nothing") {
    val q = queuePath.toString
    val out = dir.resolve("never")
    val cases: Seq[(String, Vector[String])] = Seq(
      "evaluate last flag" -> Vector("--queue", q, "--labels"),
      "evaluate flag followed by flag" -> Vector("--queue", "--labels", labels.toString),
      "evaluate unknown" -> Vector("--queue", q, "--frobnicate", "1"),
      "evaluate positional" -> Vector("stray")
    )
    for ((name, a) <- cases) {
      val (code, err) = withStderr(TestSupport.evalCli(a))
      assertEquals(code, 2, s"$name: $err")
    }
    val review: Seq[(String, Vector[String])] = Seq(
      "freeze-split valueless --labels" -> Vector(
        "freeze-split",
        "--queue",
        q,
        "--labels",
        "--out",
        out.toString
      ),
      "freeze-split valueless --out at end" -> Vector(
        "freeze-split",
        "--queue",
        q,
        "--labels",
        labels.toString,
        "--out"
      ),
      "freeze-split valueless --batch-manifest" -> Vector(
        "freeze-split",
        "--queue",
        q,
        "--labels",
        labels.toString,
        "--out",
        out.toString,
        "--batch-manifest"
      ),
      "validate-labels valueless" -> Vector("validate-labels", "--queue", q, "--labels"),
      "check-split valueless" -> Vector(
        "check-split",
        "--queue",
        q,
        "--labels",
        labels.toString,
        "--manifest"
      ),
      "freeze-batch valueless --size" -> Vector(
        "freeze-batch",
        "--queue",
        q,
        "--out-dir",
        out.toString,
        "--size"
      ),
      "queue valueless --out-dir" -> Vector("queue", "--out-dir"),
      "unknown flag" -> Vector("freeze-split", "--bogus", "1"),
      "candidate-recall valueless" -> Vector("candidate-recall", "--queue", q, "--labels"),
      "evaluate via ReviewCli" -> Vector("evaluate", "--queue")
    )
    for ((name, a) <- review) {
      val (code, err) = withStderr(TestSupport.cli(a))
      assertEquals(code, 2, s"$name: $err")
      assert(err.contains("usage error") || err.contains("needs a value"), s"$name: $err")
    }
    assert(!Files.exists(out), "no output directory or file may be created by a rejected command")
    val resolve = Seq(
      Array("--queue", "--out-dir", out.toString),
      Array("--repo-root"),
      Array("--decided-at", "--adjudicator", "none")
    )
    for (a <- resolve) {
      val (code, err) = withStderr(ResolveCli.exec(a))
      assertEquals(code, 2, a.toList.toString)
      assert(err.contains("needs a value"), err)
    }
    assert(!Files.exists(out))
  }

  test("a boolean flag takes no value and does not swallow the next flag") {
    val (code, _) = withStderr(
      TestSupport.evalCli(evalArgs(split, dir.resolve("bool"), Vector("--allow-invalid-held-out")))
    )
    assertEquals(code, 0)
  }

  // ---- freeze-split against the batch's queue -------------------------------------------------

  test("freeze-split refuses a batch manifest that binds another queue; the matching one is fine") {
    val j = ujson.read(read(batchPath))
    assertEquals(
      j("queueSha256").str,
      sha(queueText),
      "fixture: the committed batch binds the queue"
    )
    j("queueSha256") = "sha256:" + "e" * 64
    val wrong = dir.resolve("batch-other-queue.json")
    Files.writeString(wrong, ujson.write(j, indent = 2) + "\n")
    val out = dir.resolve("split-wrong-batch.json")
    val (code, err) = withStderr(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--batch-manifest",
          wrong.toString,
          "--out",
          out.toString
        )
      )
    )
    assertEquals(code, 2, err)
    assert(err.contains("binds queue sha256"), err)
    assert(!Files.exists(out), "nothing may be written")
    val ok = dir.resolve("split-right-batch.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--batch-manifest",
          batchPath.toString,
          "--out",
          ok.toString
        )
      ),
      0
    )
  }

  // ---- wrong-typed fields of a re-hashed split manifest -------------------------------------------

  /** A split manifest with `f` applied to the body and the manifest hash recomputed, so only the
    * wrong type (not the hash) can be the problem.
    */
  private def rehashed(name: String)(f: ujson.Obj => Unit): Path = {
    val m = ujson.read(read(split)).obj
    val body = ujson.Obj.from(m.toSeq.filterNot(_._1 == "manifestSha256"))
    f(body)
    val withHash =
      ujson.Obj.from(body.value.toSeq :+ ("manifestSha256" -> ujson.Str(sha(ujson.write(body)))))
    val p = dir.resolve(name)
    Files.writeString(p, ujson.write(withHash, indent = 2) + "\n")
    p
  }

  test(
    "a non-string batchManifestSha256 / splitVersion / task in a re-hashed split is a clean error"
  ) {
    val cases: Seq[(String, ujson.Obj => Unit, String)] = Seq(
      ("batch-number", o => o("batchManifestSha256") = 5, "batchManifestSha256"),
      ("batch-null", o => o("batchManifestSha256") = ujson.Null, "batchManifestSha256"),
      ("version-number", o => o("splitVersion") = 3, "splitVersion"),
      ("version-missing", o => { o.value.remove("splitVersion"); () }, "splitVersion"),
      (
        "task-bogus",
        o => o("assignments").arr.head.obj("task") = "NO_SUCH_TASK",
        "unreadable"
      )
    )
    for ((name, f, needle) <- cases) {
      val p = rehashed(s"split-$name.json")(f)
      val out = dir.resolve(s"out-$name")
      val (code, err) = withStderr(
        TestSupport.evalCli(
          evalArgs(p, out, Vector("--batch-manifest", batchPath.toString))
        )
      )
      assertEquals(code, 1, s"$name: $err")
      assert(err.contains(needle), s"$name: $err")
      assert(!Files.exists(out), name)
    }
  }

  // ---- a supplied batch manifest that binds another queue ------------------------------------------

  test(
    "suppliedBatchQueueMatchesQueue=false makes the binding INVALID (refused; diagnostic names it)"
  ) {
    val j = ujson.read(read(batchPath))
    j("queueSha256") = "sha256:" + "e" * 64
    val wrongText = ujson.write(j, indent = 2) + "\n"
    val wrong = dir.resolve("batch-wrong-queue-eval.json")
    Files.writeString(wrong, wrongText)
    // a split frozen against this batch (possible only with a tool that did not compare the queue)
    val rep = LabelFile
      .validateWith(read(labels), queue, Instant.now(), TestSupport.AllowTestOnly)
      .fold(e => fail(e), identity)
    val assigned = SplitDesign.assign(rep.accepted, queue)
    val body = ujson.write(
      SplitDesign.manifest(
        assigned,
        rep.accepted,
        sha(queueText),
        sha(read(labels)),
        queue = queue,
        batchManifestSha256 = Some(sha(wrongText))
      ),
      indent = 2
    ) + "\n"
    val frozen = dir.resolve("split-bound-to-wrong-batch.json")
    Files.writeString(frozen, body)
    val out = dir.resolve("out-wrong-queue-batch")
    val args = evalArgs(frozen, out, Vector("--batch-manifest", wrong.toString))
    val (code, err) = withStderr(TestSupport.evalCli(args))
    assertEquals(code, 1, err)
    assert(err.contains("binds queue sha256"), err)
    assert(!Files.exists(out))
    val (code2, _) = withStderr(TestSupport.evalCli(args :+ "--allow-invalid-held-out"))
    assertEquals(code2, 3)
    val r = ujson.read(read(out.resolve("evaluation-report.INVALID.json")))
    assertEquals(r("batchBinding")("suppliedBatchQueueMatchesQueue").bool, false)
    assert(r("invalidReasons").arr.exists(_.str.contains("binds queue sha256")))
  }
}
