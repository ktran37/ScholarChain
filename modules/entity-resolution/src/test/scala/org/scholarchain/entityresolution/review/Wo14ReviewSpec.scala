package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.util.Try

import TestSupport.root

/** P5-WO-14 (defects D1 to D4 of the test-engineer round-15 report, plus the D5 decision).
  * TEST-ONLY synthetic labels in temporary directories.
  */
class Wo14ReviewSpec extends munit.FunSuite {

  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queue = QueueIO.read(Files.readString(queuePath)).toOption.get
  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(t: String) = SourceRecords.sha256(t.getBytes(StandardCharsets.UTF_8))

  private def withStderr[T](f: => T): (T, String) = {
    val old = System.err
    val buf = new ByteArrayOutputStream()
    System.setErr(new PrintStream(buf, true, "UTF-8"))
    try { val r = f; (r, buf.toString("UTF-8")) }
    finally System.setErr(old)
  }

  private lazy val dir = Files.createTempDirectory("er-wo14")
  private lazy val labels: Path = {
    val p = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(p, TestOnlySyntheticLabels.csv(queue))
    p
  }
  private lazy val split: Path = {
    val p = dir.resolve("TEST-ONLY-split.json")
    val args =
      Vector(
        "freeze-split",
        "--queue",
        queuePath.toString,
        "--labels",
        labels.toString,
        "--out",
        p.toString
      )
    assertEquals(TestSupport.cli(args), 0)
    p
  }

  private def rehashed(name: String)(f: ujson.Obj => Unit): Path = {
    val body = ujson.Obj.from(ujson.read(read(split)).obj.toSeq.filterNot(_._1 == "manifestSha256"))
    f(body)
    val h =
      ujson.Obj.from(body.value.toSeq :+ ("manifestSha256" -> ujson.Str(sha(ujson.write(body)))))
    val p = dir.resolve(name)
    Files.writeString(p, ujson.write(h, indent = 2) + "\n")
    p
  }

  // round 16 F8: the problems are printed on stdout and the refusal on stderr; both are returned
  private def check(m: Path): (Int, String) = {
    val out = new ByteArrayOutputStream()
    val (code, err) = scala.Console.withOut(new PrintStream(out, true, "UTF-8")) {
      withStderr(
        TestSupport.cli(
          Vector(
            "check-split",
            "--queue",
            queuePath.toString,
            "--labels",
            labels.toString,
            "--manifest",
            m.toString
          )
        )
      )
    }
    code -> (out.toString("UTF-8") + err)
  }

  // ---- D1 ---------------------------------------------------------------------------------------

  test("D1: passesGate fails closed unless heldOutValid is present and the JSON boolean true") {
    def g(h: Option[ujson.Value]) =
      EvaluationTool.passesGate(
        ujson.Obj.from(
          Seq[(String, ujson.Value)]("status" -> "VALID", "invalidReasons" -> ujson.Arr()) ++
            h.map("heldOutValid" -> _)
        )
      )
    for (
      v <- Seq[ujson.Value](
        ujson.Str("false"),
        ujson.Str("true"),
        ujson.Num(0),
        ujson.Num(1),
        ujson.Null,
        ujson.Arr(ujson.False),
        ujson.Arr(ujson.True),
        ujson.Obj(),
        ujson.False
      )
    )
      assert(!g(Some(v)), v.toString)
    assert(g(Some(ujson.True)))
    assert(!g(None)) // P5-WO-17: absent heldOutValid fails closed
  }

  // ---- D2 ---------------------------------------------------------------------------------------

  test("D2: unreadable input paths are exit 2 with a stderr message and nothing written") {
    val q = queuePath.toString
    val l = labels.toString
    val out = dir.resolve("d2-out.json")
    val outDir = dir.resolve("d2-outdir")
    val bad = Seq("/nonexistent/wo14/x", "", dir.toString)
    val cmds: Seq[(String, String => Vector[String])] = Seq(
      "validate-labels --queue" -> (b => Vector("validate-labels", "--queue", b, "--labels", l)),
      "validate-labels --labels" -> (b => Vector("validate-labels", "--queue", q, "--labels", b)),
      "check-split --queue" -> (b =>
        Vector("check-split", "--queue", b, "--labels", l, "--manifest", split.toString)
      ),
      "check-split --labels" -> (b =>
        Vector("check-split", "--queue", q, "--labels", b, "--manifest", split.toString)
      ),
      "freeze-split --queue" -> (b =>
        Vector("freeze-split", "--queue", b, "--labels", l, "--out", out.toString)
      ),
      "freeze-split --labels" -> (b =>
        Vector("freeze-split", "--queue", q, "--labels", b, "--out", out.toString)
      ),
      "freeze-batch --queue" -> (b =>
        Vector("freeze-batch", "--queue", b, "--out-dir", outDir.toString)
      )
    )
    for ((n, mk) <- cmds; b <- bad) {
      val r = Try(withStderr(TestSupport.cli(mk(b))))
      assert(r.isSuccess, s"$n '$b' threw ${r.failed.toOption}")
      assertEquals(r.get._1, 2, s"$n '$b'")
      assert(r.get._2.nonEmpty, s"$n '$b' printed no message")
      assert(!Files.exists(out) && !Files.exists(outDir), s"$n '$b' wrote output")
    }
  }

  // ---- D3 ---------------------------------------------------------------------------------------

  test(
    "D3: check-split refuses a re-hashed split with a bad or missing splitVersion / assignment.task"
  ) {
    val wrong = Seq[ujson.Value](ujson.Num(5), ujson.Null, ujson.True, ujson.Arr(), ujson.Obj())
    for (v <- wrong) {
      val (c1, m1) = check(rehashed("d3-sv")(_("splitVersion") = v))
      assertEquals(c1, 1, s"splitVersion $v")
      assert(m1.contains("'splitVersion' must be a string"), s"splitVersion $v: $m1")
      val (c2, m2) = check(rehashed("d3-at")(_("assignments").arr.head.obj("task") = v))
      assertEquals(c2, 1, s"task $v")
      assert(m2.contains("task must be strings"), s"task $v: $m2")
    }
    val (c3, m3) = check(rehashed("d3-svm")(o => { o.value.remove("splitVersion"); () }))
    assertEquals(c3, 1)
    assert(m3.contains("'splitVersion' must be a string"), m3)
    val (c4, m4) = check(
      rehashed("d3-atm")(o => { o("assignments").arr.head.obj.remove("task"); () })
    )
    assertEquals(c4, 1)
    assert(m4.contains("task must be strings"), m4)
    assertEquals(check(rehashed("d3-same")(_ => ()))._1, 0)
  }

  // ---- D4 ---------------------------------------------------------------------------------------

  test("D4: SplitDesign.verify rejects a duplicated assignments entry") {
    val p = rehashed("d4-dup")(o => o("assignments").arr.append(o("assignments").arr.head))
    // round 17 N1: exact exit code and the refusal message (exit 2 would be a usage error)
    val (c, m) = check(p)
    assertEquals(c, 1)
    assert(m.contains("duplicated assignments"), m)
    val rep = LabelFile
      .validateWith(read(labels), queue, java.time.Instant.now(), TestSupport.AllowTestOnly)
      .fold(e => fail(e), identity)
    val problems = SplitDesign.verify(
      ujson.read(read(p)),
      rep.accepted,
      queue,
      sha(read(labels)),
      sha(read(queuePath))
    )
    assert(problems.exists(_.contains("duplicated")), problems.toString)
    assertEquals(
      SplitDesign.verify(
        ujson.read(read(split)),
        rep.accepted,
        queue,
        sha(read(labels)),
        sha(read(queuePath))
      ),
      Vector.empty[String]
    )
  }

  // ---- D5 ---------------------------------------------------------------------------------------

  test("D5: a non-integral calibrationPercent (60.5) is rejected, not truncated; 60 still passes") {
    // round 17 N1: exact exit code and the refusal message, as D3 does
    val (c5, m5) = check(rehashed("d5-605")(_("calibrationPercent") = 60.5))
    assertEquals(c5, 1)
    assert(m5.contains("'calibrationPercent' must be an integer"), m5)
    assertEquals(check(rehashed("d5-60")(_("calibrationPercent") = 60))._1, 0)
  }

  test(
    "round 16 B-2: a non-string labelValidatorVersion on a /6 split is reported as not a string, not as missing"
  ) {
    val (c, m) = check(rehashed("b2-lvv")(_("labelValidatorVersion") = 5))
    assertEquals(c, 1)
    assert(m.contains("'labelValidatorVersion' must be a string"), m)
    assert(!m.contains("is required"), m)
    // round 19 F-3: exactly one problem, the type error (no descriptive-field mismatch on the same key)
    assertEquals(m.linesIterator.count(_.trim.nonEmpty), 1, m)
  }
}
