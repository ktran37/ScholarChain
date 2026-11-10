package org.scholarchain.adversarial.erpipeline

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scholarchain.entityresolution.review.*
import org.scholarchain.entityresolution.run.ResolveCli
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-12 Part B (5): `evaluate` / `candidate-recall` refusal and INVALID diagnostics
  * (`er-evaluation/4`, `er-candidate-recall/3`), the gate predicate, strict command lines and
  * wrong-typed re-hashed split manifests. Black-box through the CLI entry points. Everything is
  * TEST-ONLY synthetic data in temp directories (reviewer "TEST-ONLY Synthetic Fixture": the
  * module's `TestSupport.cli` / `evalCli` variants are used because production CLIs refuse it).
  */
class ErpRound15EvaluationSpec extends AdvSuite {
  import ErpKit.{captured, write as kitWrite, fakeRoot, line, mentionSide, workSide}

  // ---- helpers -----------------------------------------------------------------------------------------

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(text: String) = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  private def snapshot(dir: Path): Map[String, String] =
    if (!Files.exists(dir)) Map.empty
    else
      Using.resource(Files.walk(dir))(
        _.iterator.asScala
          .filter(Files.isRegularFile(_))
          .map(p => dir.relativize(p).toString -> read(p))
          .toMap
      )

  /** P5-WO-29 review round 12 item 7: a candidate-recall report names the path it is written to
    * (`reportPath`), so one run written to two out-dirs differs in that field and in nothing else.
    * Asserts that each report names its own out-dir, then compares the two snapshots with that
    * field removed. Every other byte of every file must still match.
    */
  private def sameExceptReportPath(a: Path, b: Path): Unit = {
    val sa = snapshot(a)
    val sb = snapshot(b)
    assertEquals(sa.keySet, sb.keySet, "different files written")
    for (k <- sa.keySet.toVector.sorted)
      if (k.startsWith("candidate-recall-report")) {
        val ja = ujson.read(sa(k))
        val jb = ujson.read(sb(k))
        val pa = a.resolve(k).toString
        val pb = b.resolve(k).toString
        assertEquals(ja("reportPath").str, pa, s"$k in a")
        assertEquals(jb("reportPath").str, pb, s"$k in b")
        // byte-for-byte outside reportPath: replace only its JSON-encoded value (the exact text the
        // writer emitted, key order and number spelling kept), then compare the strings
        def blank(text: String, p: String): String = {
          val enc = ujson.write(ujson.Str(p))
          assertEquals(
            text.split(java.util.regex.Pattern.quote(enc), -1).length - 1,
            1,
            s"$k: $enc"
          )
          text.replace(enc, "<REPORT_PATH>")
        }
        assertEquals(blank(sa(k), pa), blank(sb(k), pb), s"$k differs beyond reportPath")
      } else assertEquals(sa(k), sb(k), k)
  }

  private val N = 24

  private def rLine(i: Int): String = {
    val a =
      mentionSide("DBLP", s"conf/e/A$i", 1, s"Person Number$i", s"doi:10.7/e$i", Some(s"10.7/e$i"))
    val b =
      mentionSide("OPENALEX", s"W56000$i", 1, s"P. Number$i", s"doi:10.7/f$i", Some(s"10.7/f$i"))
    line(
      Task.RESEARCHER_IDENTITY,
      a,
      b,
      Map(
        "categories" -> ujson.Arr("HARD_NEGATIVE"),
        "groupKeys" -> ujson.Arr(s"researcher:e$i"),
        "evidence" -> ujson.Arr("TEST-ONLY synthetic evidence")
      )
    )
  }

  private def wLine(i: Int): String = {
    val a = workSide("DBLP", s"conf/ew/A$i", Some(s"10.8/e$i"), s"A synthetic work title $i")
    val b = workSide("CROSSREF", s"10.8/e$i", Some(s"10.8/e$i"), s"A synthetic work title $i")
    line(
      Task.WORK_RESOLUTION,
      a,
      b,
      Map(
        "categories" -> ujson.Arr("HARD_NEGATIVE"),
        "groupKeys" -> ujson.Arr(s"work:e$i"),
        "evidence" -> ujson.Arr("TEST-ONLY synthetic evidence")
      )
    )
  }

  private final case class Setup(
      dir: Path,
      queue: Path,
      queueText: String,
      labels: Path,
      split: Path,
      run: Path
  )

  private lazy val s0: Setup = {
    val root = fakeRoot("r15e")
    val queueText = ((1 to N).map(rLine) ++ (1 to N).map(wLine)).mkString("\n") + "\n"
    val queue = kitWrite(root, "q/queue.jsonl", queueText)
    val entries = QueueIO.read(queueText).fold(e => sys.error(e.mkString("; ")), identity)
    val labels = kitWrite(root, "q/TEST-ONLY-labels.csv", TestOnlySyntheticLabels.csv(entries))
    val split = root.resolve("q/TEST-ONLY-split.json")
    val (c, o) = captured(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queue.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      )
    )
    assertEquals(c, 0, o)
    val out = root.resolve("run-out")
    val (rc, ro) = captured(
      ResolveCli.exec(
        Array("--repo-root", root.toString, "--queue", "q/queue.jsonl", "--out-dir", out.toString)
      )
    )
    assertEquals(rc, 0, ro)
    val run = Using.resource(Files.list(out))(
      _.iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()
    )
    Setup(root, queue, queueText, labels, split, run)
  }

  private lazy val entries = QueueIO.read(s0.queueText).toOption.get
  private var counter = 0
  private def fresh(tag: String): Path = { counter += 1; s0.dir.resolve(s"$tag-$counter") }

  private def copyDir(from: Path, to: Path): Unit =
    Using.resource(Files.walk(from)) { st =>
      st.iterator.asScala.foreach { p =>
        val t = to.resolve(from.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t)
      }
    }

  /** A copy of the run directory whose manifest is edited (`edit(taskName, policyObject)`). */
  private def fabricated(edit: (String, ujson.Value) => Unit): Path = {
    val to = fresh("fab")
    copyDir(s0.run, to)
    val m = ujson.read(read(to.resolve("manifest.json")))
    for ((t, p) <- m("policies").obj) edit(t, p)
    Files.writeString(to.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    to
  }

  private lazy val goodLabels = "sha256:" + sha(read(s0.labels))
  private lazy val goodSplit = "sha256:" + ujson.read(read(s0.split))("manifestSha256").str

  // ---- the independent reason families -----------------------------------------------------------------------------

  private sealed trait Reason { def tag: String; def marker: String }
  private case object PartitionHeldOut extends Reason {
    val tag = "partition"; val marker = "calibration.partition is 'HELD_OUT'"
  }
  private case object HashAbsent extends Reason {
    val tag = "hash-absent"; val marker = "records no policy hash"
  }
  private case object HashNonString extends Reason {
    val tag = "hash-nonstring"; val marker = "records no policy hash"
  }
  private case object HashWrong extends Reason {
    val tag = "hash-wrong"; val marker = "not the policy bundled with this build"
  }
  private case object BatchNotBound extends Reason {
    val tag = "batch-not-bound"; val marker = "records no batchManifestSha256"
  }
  private case object BatchQueueMismatch extends Reason {
    val tag = "batch-queue"; val marker = "binds queue sha256"
  }

  private def batchText(queueSha: String): String =
    ujson.write(
      ujson.Obj(
        "queueSha256" -> queueSha,
        "pairs" -> ujson.Arr.from(
          entries.take(10).map(e => ujson.Obj("pairId" -> e.pairId): ujson.Value)
        )
      ),
      indent = 2
    ) + "\n"

  /** A split manifest whose body is edited and whose manifest hash is recomputed. */
  private def rehashed(name: String, from: Path = s0.split)(f: ujson.Obj => Unit): Path = {
    val m = ujson.read(read(from)).obj
    val body = ujson.Obj.from(m.toSeq.filterNot(_._1 == "manifestSha256"))
    f(body)
    val withHash =
      ujson.Obj.from(body.value.toSeq :+ ("manifestSha256" -> ujson.Str(sha(ujson.write(body)))))
    val p = fresh(name)
    Files.writeString(p, ujson.write(withHash, indent = 2) + "\n")
    p
  }

  /** (run dir, split manifest, extra args) realising exactly the given reasons. */
  private def scenario(rs: Set[Reason]): (Path, Path, Vector[String]) = {
    val calibratedBad = rs.contains(PartitionHeldOut)
    val hashEdit: Option[ujson.Value => Unit] =
      if (rs.contains(HashAbsent)) Some(p => { p.obj.remove("hash"); () })
      else if (rs.contains(HashNonString)) Some(p => p("hash") = 5)
      else if (rs.contains(HashWrong)) Some(p => p("hash") = "sha256:" + "d" * 64)
      else None
    val run =
      if (!calibratedBad && hashEdit.isEmpty) s0.run
      else
        fabricated { (_, p) =>
          if (calibratedBad) {
            p("calibration") = ujson.Obj(
              "status" -> "CALIBRATED",
              "partition" -> "HELD_OUT",
              "labelsSha256" -> goodLabels,
              "splitManifestSha256" -> goodSplit
            )
            p("status") = "CALIBRATED"
          }
          hashEdit.foreach(_(p))
        }
    if (rs.contains(BatchNotBound)) {
      val bf = kitWrite(
        s0.dir,
        s"b/not-bound-${fresh("x").getFileName}.json",
        batchText(sha(s0.queueText))
      )
      (run, s0.split, Vector("--batch-manifest", bf.toString))
    } else if (rs.contains(BatchQueueMismatch)) {
      val text = batchText("e" * 64)
      val bf = kitWrite(s0.dir, s"b/qmis-${fresh("x").getFileName}.json", text)
      val split = rehashed("split-qmis")(o => o("batchManifestSha256") = sha(text))
      (run, split, Vector("--batch-manifest", bf.toString))
    } else (run, s0.split, Vector.empty)
  }

  private def evalArgs(run: Path, split: Path, out: Path, extra: Vector[String]) =
    Vector(
      "--queue",
      s0.queue.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      split.toString,
      "--run-dir",
      run.toString,
      "--out-dir",
      out.toString
    ) ++ extra

  private val families: Seq[Set[Reason]] = {
    val a = Seq[Set[Reason]](Set.empty, Set(PartitionHeldOut))
    val h = Seq[Set[Reason]](Set.empty, Set(HashAbsent), Set(HashNonString), Set(HashWrong))
    val b = Seq[Set[Reason]](Set.empty, Set(BatchNotBound), Set(BatchQueueMismatch))
    for (x <- a; y <- h; z <- b if (x ++ y ++ z).nonEmpty) yield x ++ y ++ z
  }

  // ---- every INVALID reason alone and in combination -------------------------------------------------------

  test("fixture: the clean scenario (no reason) is VALID and exit 0") {
    val (run, split, extra) = scenario(Set.empty)
    val out = fresh("valid")
    val (c, t) = captured(TestSupport.evalCli(evalArgs(run, split, out, extra)))
    assertEquals(c, 0, t)
    val r = ujson.read(read(out.resolve("evaluation-report.json")))
    assertEquals(r("status").str, "VALID")
    assert(EvaluationTool.passesGate(r))
  }

  test("fixture: the scenario builder realises each reason (23 non-empty combinations)") {
    assertEquals(families.size, 2 * 4 * 3 - 1)
    assertEquals(families.toSet.size, families.size)
    assert(families.forall(_.nonEmpty), "a family with no reason")
    // every one of the six reasons is realised by at least one family
    assertEquals(
      families.flatten.toSet,
      Set[Reason](
        PartitionHeldOut,
        HashAbsent,
        HashNonString,
        HashWrong,
        BatchNotBound,
        BatchQueueMismatch
      )
    )
  }

  for (rs <- families) {
    val name = rs.toSeq.map(_.tag).sorted.mkString(" + ")
    test(
      s"INVALID reason(s) [$name]: refused (exit 1, nothing written); diagnostic exit 3 names every reason"
    ) {
      val (run, split, extra) = scenario(rs)
      // refusal: the output directory does not exist beforehand and must not exist afterwards
      val out1 = fresh("ref")
      val (c1, t1) = captured(TestSupport.evalCli(evalArgs(run, split, out1, extra)))
      assertEquals(c1, 1, t1)
      assert(!Files.exists(out1), "refusal created the output directory")
      // refusal into a pre-existing, EMPTY directory leaves it empty
      val out2 = fresh("ref-pre")
      Files.createDirectories(out2)
      val (c2, t2) = captured(TestSupport.evalCli(evalArgs(run, split, out2, extra)))
      assertEquals(c2, 1, t2)
      assertEquals(snapshot(out2), Map.empty[String, String])
      // refusal into a pre-existing directory holding other files leaves them byte-identical
      val out3 = fresh("ref-keep")
      kitWrite(out3, "keep.txt", "unrelated")
      kitWrite(out3, "evaluation-report.json", "{\"old\":true}")
      val before = snapshot(out3)
      val (c3, _) = captured(TestSupport.evalCli(evalArgs(run, split, out3, extra)))
      assertEquals(c3, 1)
      assertEquals(snapshot(out3), before)
      // diagnostic
      val out4 = fresh("diag")
      val (c4, t4) = captured(
        TestSupport.evalCli(evalArgs(run, split, out4, extra :+ "--allow-invalid-held-out"))
      )
      assertEquals(c4, 3, t4)
      assertEquals(
        snapshot(out4).keySet,
        Set("evaluation-report.INVALID.json", "predictions.INVALID.jsonl")
      )
      val r = ujson.read(read(out4.resolve("evaluation-report.INVALID.json")))
      assertEquals(r("status").str, "INVALID")
      assertEquals(r("heldOutValid").bool, false)
      assert(!EvaluationTool.passesGate(r))
      val why = r("invalidReasons").arr.map(_.str).mkString("\n")
      rs.foreach(x =>
        assert(why.contains(x.marker), s"reason '${x.tag}' (${x.marker}) missing from: $why")
      )
      // stderr repeats every reason
      rs.foreach(x => assert(t1.contains(x.marker), s"refusal text lacks '${x.marker}': $t1"))
      // every prediction line carries the marker and the reasons
      read(out4.resolve("predictions.INVALID.jsonl")).linesIterator.filter(_.nonEmpty).foreach {
        l =>
          val j = ujson.read(l)
          assertEquals(j("status").str, "INVALID")
          assert(j("invalidReasons").arr.nonEmpty)
      }
    }
  }

  test(
    "the INVALID hash reasons are task-specific: editing only WORK's policy hash names WORK only"
  ) {
    val run = fabricated((t, p) => if (t == "WORK") p("hash") = "sha256:" + "d" * 64)
    val out = fresh("work-only")
    val (c, t) = captured(
      TestSupport.evalCli(evalArgs(run, s0.split, out, Vector("--allow-invalid-held-out")))
    )
    assertEquals(c, 3, t)
    val r = ujson.read(read(out.resolve("evaluation-report.INVALID.json")))
    val rs = r("invalidReasons").arr.map(_.str)
    assert(rs.forall(_.startsWith("WORK:")), rs.toString)
    assertEquals(r("results")("HELD_OUT")("RESEARCHER_IDENTITY")("valid").bool, true)
    assertEquals(r("results")("HELD_OUT")("WORK")("valid").bool, false)
  }

  // ---- INVALID file idempotence and overwrite protection ------------------------------------------------------

  test(
    "re-running the diagnostic into the same directory is idempotent (exit 3 twice, bytes unchanged)"
  ) {
    val (run, split, extra) = scenario(Set(HashWrong))
    val out = fresh("idem")
    val args = evalArgs(run, split, out, extra :+ "--allow-invalid-held-out")
    val (c1, _) = captured(TestSupport.evalCli(args))
    val first = snapshot(out)
    val (c2, t2) = captured(TestSupport.evalCli(args))
    assertEquals((c1, c2), (3, 3), t2)
    assertEquals(snapshot(out), first)
  }

  test(
    "a different pre-existing INVALID file is never overwritten: exit nonzero, both files untouched, no sibling written"
  ) {
    val (run, split, extra) = scenario(Set(HashWrong))
    for (victim <- Seq("evaluation-report.INVALID.json", "predictions.INVALID.jsonl")) {
      val out = fresh("clash")
      kitWrite(out, victim, "{\"somebody\":\"else\"}\n")
      val before = snapshot(out)
      val (c, t) = captured(
        TestSupport.evalCli(evalArgs(run, split, out, extra :+ "--allow-invalid-held-out"))
      )
      assertEquals(c, 1, t)
      assert(t.contains("refusing to overwrite"), t)
      assertEquals(snapshot(out), before, s"$victim: directory changed")
    }
  }

  test(
    "a valid run does not collide with, and never touches, an earlier INVALID diagnostic (and vice versa)"
  ) {
    val out = fresh("mixed-out")
    val (rr, ss, ee) = scenario(Set(HashWrong))
    assertEquals(
      captured(TestSupport.evalCli(evalArgs(rr, ss, out, ee :+ "--allow-invalid-held-out")))._1,
      3
    )
    val diag = snapshot(out)
    assertEquals(captured(TestSupport.evalCli(evalArgs(s0.run, s0.split, out, Vector.empty)))._1, 0)
    val both = snapshot(out)
    diag.foreach((k, v) => assertEquals(both(k), v, s"$k changed"))
    assertEquals(
      both.keySet,
      Set(
        "evaluation-report.INVALID.json",
        "predictions.INVALID.jsonl",
        "evaluation-report.json",
        "predictions.jsonl"
      )
    )
    // the ordinary report is VALID, the INVALID one is not: names alone decide which gate sees what
    assert(EvaluationTool.passesGate(ujson.read(both("evaluation-report.json"))))
    assert(!EvaluationTool.passesGate(ujson.read(both("evaluation-report.INVALID.json"))))
  }

  test(
    "candidate-recall: refusal writes nothing, diagnostic exit 3, re-run idempotent, different INVALID file never overwritten"
  ) {
    val d = TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    def args(run: Path, out: Path, extra: Vector[String]) = Vector(
      "candidate-recall",
      "--queue",
      s0.queue.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      s0.split.toString,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--run-dir",
      run.toString,
      "--out-dir",
      out.toString
    ) ++ extra
    val (run, _, _) = scenario(Set(PartitionHeldOut, HashWrong))
    val o1 = fresh("cr-ref")
    Files.createDirectories(o1)
    val (c1, t1) = captured(TestSupport.cli(args(run, o1, Vector.empty)))
    assertEquals(c1, 1, t1)
    assertEquals(snapshot(o1), Map.empty[String, String])
    val o2 = fresh("cr-diag")
    val (c2, t2) = captured(TestSupport.cli(args(run, o2, Vector("--allow-invalid-held-out"))))
    assertEquals(c2, 3, t2)
    assertEquals(snapshot(o2).keySet, Set("candidate-recall-report.INVALID.json"))
    val first = snapshot(o2)
    assertEquals(captured(TestSupport.cli(args(run, o2, Vector("--allow-invalid-held-out"))))._1, 3)
    assertEquals(snapshot(o2), first)
    val j = ujson.read(first("candidate-recall-report.INVALID.json"))
    assert(!EvaluationTool.passesGate(j))
    val why = j("invalidReasons").arr.map(_.str).mkString("\n")
    assert(why.contains(PartitionHeldOut.marker) && why.contains(HashWrong.marker), why)
    val o3 = fresh("cr-clash")
    kitWrite(o3, "candidate-recall-report.INVALID.json", "{\"somebody\":\"else\"}")
    val before = snapshot(o3)
    val (c3, t3) = captured(TestSupport.cli(args(run, o3, Vector("--allow-invalid-held-out"))))
    assertNotEquals(c3, 0, t3)
    assertNotEquals(c3, 3, t3)
    assertEquals(snapshot(o3), before)
  }

  test(
    "candidate-recall: batch reasons are not part of it, but a valid run-dir with the flag changes nothing (exit 0, VALID)"
  ) {
    val d = TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    def args(out: Path, extra: Vector[String]) = Vector(
      "candidate-recall",
      "--queue",
      s0.queue.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      s0.split.toString,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--run-dir",
      s0.run.toString,
      "--out-dir",
      out.toString
    ) ++ extra
    val a = fresh("cr-v"); val b = fresh("cr-vf")
    assertEquals(captured(TestSupport.cli(args(a, Vector.empty)))._1, 0)
    assertEquals(captured(TestSupport.cli(args(b, Vector("--allow-invalid-held-out"))))._1, 0)
    // the flag changes nothing but the out-dir the report names (reportPath); no other byte differs
    sameExceptReportPath(a, b)
    assertEquals(ujson.read(snapshot(a)("candidate-recall-report.json"))("status").str, "VALID")
  }

  // ---- the gate predicate ---------------------------------------------------------------------------------------

  private val statusVals: Seq[(String, Option[ujson.Value])] = Seq(
    "absent" -> None,
    "VALID" -> Some(ujson.Str("VALID")),
    "INVALID" -> Some(ujson.Str("INVALID")),
    "valid(lower)" -> Some(ujson.Str("valid")),
    "VALID with space" -> Some(ujson.Str("VALID ")),
    "empty" -> Some(ujson.Str("")),
    "true" -> Some(ujson.True),
    "1" -> Some(ujson.Num(1)),
    "null" -> Some(ujson.Null),
    "[VALID]" -> Some(ujson.Arr("VALID")),
    "{VALID}" -> Some(ujson.Obj("v" -> "VALID"))
  )
  private val heldVals: Seq[(String, Option[ujson.Value])] = Seq(
    "absent" -> None,
    "true" -> Some(ujson.True),
    "false" -> Some(ujson.False),
    "\"false\"" -> Some(ujson.Str("false")),
    "\"true\"" -> Some(ujson.Str("true")),
    "0" -> Some(ujson.Num(0)),
    "null" -> Some(ujson.Null),
    "[false]" -> Some(ujson.Arr(false))
  )
  private val reasonVals: Seq[(String, Option[ujson.Value])] = Seq(
    "absent" -> None,
    "[]" -> Some(ujson.Arr()),
    "[x]" -> Some(ujson.Arr("x")),
    "[\"\"]" -> Some(ujson.Arr("")),
    "[[]]" -> Some(ujson.Arr(ujson.Arr())),
    "null" -> Some(ujson.Null),
    "\"\"" -> Some(ujson.Str("")),
    "\"x\"" -> Some(ujson.Str("x")),
    "{}" -> Some(ujson.Obj()),
    "false" -> Some(ujson.False)
  )

  private def report(
      s: Option[ujson.Value],
      h: Option[ujson.Value],
      r: Option[ujson.Value]
  ): ujson.Value = {
    val o = ujson.Obj()
    s.foreach(o("status") = _)
    h.foreach(o("heldOutValid") = _)
    r.foreach(o("invalidReasons") = _)
    o
  }

  /** The specified contract: VALID status, heldOutValid PRESENT and the JSON boolean true (absent
    * fails closed), invalidReasons absent or empty array.
    */
  private def expectedGate(
      s: Option[ujson.Value],
      h: Option[ujson.Value],
      r: Option[ujson.Value]
  ): Boolean =
    s.contains(ujson.Str("VALID")) &&
      h.contains(ujson.True) &&
      (r.isEmpty || r.contains(ujson.Arr()))

  private def isWellTyped(h: Option[ujson.Value], r: Option[ujson.Value]): Boolean =
    h.forall(v => v == ujson.True || v == ujson.False) && r.forall(_.isInstanceOf[ujson.Arr])

  test(
    "passesGate over status x heldOutValid x invalidReasons (880 combinations): never throws, never fail-open on status or reasons, exact on well-typed input"
  ) {
    var n = 0
    for ((sn, s) <- statusVals; (hn, h) <- heldVals; (rn, r) <- reasonVals) {
      n += 1
      val rep = report(s, h, r)
      val got = Try(EvaluationTool.passesGate(rep)).fold(e => fail(s"threw $e for $rep"), identity)
      if (isWellTyped(h, r))
        assertEquals(got, expectedGate(s, h, r), s"status=$sn held=$hn reasons=$rn")
      if (got) {
        assert(s.contains(ujson.Str("VALID")), s"passed with status=$sn")
        assert(r.forall(_ == ujson.Arr()), s"passed with invalidReasons=$rn")
        assert(h.contains(ujson.True), s"passed with heldOutValid=$hn")
      }
    }
    assertEquals(n, 11 * 8 * 10)
  }

  test(
    "passesGate fails closed on a wrong-typed heldOutValid (\"false\", 0, null, [false]) next to status VALID (D1)"
  ) {
    // Reproducer: EvaluationTool.passesGate(ujson.read("""{"status":"VALID","heldOutValid":"false"}"""))
    // returns false: passesGate (Evaluation.scala:69-77) requires heldOutValid to be the JSON boolean
    // true, so a string value fails closed. The test below asserts no wrong-typed value passes.
    val leaks = for {
      (hn, h) <- heldVals if h.exists(v => v != ujson.True && v != ujson.False)
      (rn, r) <- reasonVals if r.forall(_ == ujson.Arr())
      rep = report(Some(ujson.Str("VALID")), h, r)
      if EvaluationTool.passesGate(rep)
    } yield s"heldOutValid=$hn invalidReasons=$rn"
    assertEquals(leaks.toVector, Vector.empty[String], "wrong-typed heldOutValid passed the gate")
  }

  test("passesGate on non-object roots is false and does not throw") {
    for (
      j <- Seq[ujson.Value](
        ujson.Null,
        ujson.Str("VALID"),
        ujson.Num(1),
        ujson.True,
        ujson.Arr(),
        ujson.Arr(ujson.Obj("status" -> "VALID"))
      )
    )
      assert(!Try(EvaluationTool.passesGate(j)).fold(e => fail(s"threw $e"), identity), j.toString)
  }

  test(
    "passesGate on real output: tampering a VALID report (status, heldOutValid, reasons) makes it fail; the pristine one passes"
  ) {
    val out = fresh("gate")
    assertEquals(captured(TestSupport.evalCli(evalArgs(s0.run, s0.split, out, Vector.empty)))._1, 0)
    val r = ujson.read(read(out.resolve("evaluation-report.json")))
    assert(EvaluationTool.passesGate(r))
    def mut(f: ujson.Obj => Unit): ujson.Value = ujson.read(ujson.write(r)) match {
      case o: ujson.Obj => f(o); o
      case other        => fail("report is not an object: " + other)
    }
    assert(!EvaluationTool.passesGate(mut(_.value.remove("status"))))
    assert(!EvaluationTool.passesGate(mut(_("status") = "INVALID")))
    assert(!EvaluationTool.passesGate(mut(_("heldOutValid") = false)))
    assert(!EvaluationTool.passesGate(mut(_("invalidReasons") = ujson.Arr("x"))))
  }

  // ---- strict command lines ----------------------------------------------------------------------------------

  private def cwdListing: Set[String] =
    Using.resource(Files.list(java.nio.file.Paths.get(".").toAbsolutePath.normalize))(
      _.iterator.asScala.map(_.getFileName.toString).toSet
    )

  private def assertNoNewFilesInCwd(before: Set[String]): Unit =
    assertEquals(
      cwdListing -- before,
      Set.empty[String],
      "a command created files in the working directory"
    )

  private lazy val q = s0.queue.toString
  private lazy val lab = s0.labels.toString
  private lazy val spl = s0.split.toString

  /** Full valid argument vectors (sub-command first), with the file/dir each writes. */
  private def validCommands(out: Path): Seq[(String, Vector[String], Path)] = {
    Files.createDirectories(out)
    Seq(
      (
        "validate-labels",
        Vector("validate-labels", "--queue", q, "--labels", lab),
        out.resolve("never")
      ),
      (
        "check-split",
        Vector("check-split", "--queue", q, "--labels", lab, "--manifest", spl),
        out.resolve("never")
      ),
      (
        "freeze-split",
        Vector(
          "freeze-split",
          "--queue",
          q,
          "--labels",
          lab,
          "--out",
          out.resolve("TEST-ONLY-s.json").toString
        ),
        out.resolve("TEST-ONLY-s.json")
      ),
      (
        "freeze-batch",
        Vector(
          "freeze-batch",
          "--queue",
          q,
          "--out-dir",
          out.resolve("fb").toString,
          "--size",
          "10"
        ),
        out.resolve("fb")
      ),
      (
        "evaluate",
        Vector(
          "evaluate",
          "--queue",
          q,
          "--labels",
          lab,
          "--split-manifest",
          spl,
          "--run-dir",
          s0.run.toString,
          "--out-dir",
          out.resolve("ev").toString
        ),
        out.resolve("ev")
      )
    )
  }

  test("fixture: every full valid command line succeeds (exit 0) before it is made invalid") {
    val out = fresh("strict-base")
    for ((name, args, product) <- validCommands(out)) {
      val (c, t) = captured(TestSupport.cli(args))
      assertEquals(c, 0, s"$name: $t")
    }
  }

  test(
    "every review command: a stray positional argument is exit 2 and writes nothing (valid line + 'stray')"
  ) {
    val before = cwdListing
    val out = fresh("strict-stray")
    for ((name, args, product) <- validCommands(out)) {
      for (stray <- Seq(args :+ "stray", args.patch(1, Vector("stray"), 0), args :+ "extra.json")) {
        val (c, t) = captured(TestSupport.cli(stray))
        assertEquals(c, 2, s"$name $stray: $t")
        assert(t.contains("usage error") || t.contains("unexpected"), t)
      }
      assert(!Files.exists(product), s"$name wrote ${product}")
    }
    assertNoNewFilesInCwd(before)
  }

  test("every review command: --flag=value form is an unknown argument (exit 2), nothing written") {
    val before = cwdListing
    val out = fresh("strict-eq")
    for ((name, args, product) <- validCommands(out)) {
      val i = args.indexWhere(_.startsWith("--"))
      val eq = args.patch(i, Vector(args(i) + "=" + args(i + 1)), 2)
      val (c, t) = captured(TestSupport.cli(eq))
      assertEquals(c, 2, s"$name ${eq.mkString(" ")}: $t")
      assert(!Files.exists(product), s"$name wrote ${product}")
    }
    assertNoNewFilesInCwd(before)
  }

  test("every review command: an unknown flag (with or without value) is exit 2, nothing written") {
    val before = cwdListing
    val out = fresh("strict-unknown")
    for ((name, args, product) <- validCommands(out)) {
      for (
        extra <- Seq(
          Vector("--bogus"),
          Vector("--bogus", "1"),
          Vector("-q", "x"),
          Vector("--QUEUE", q)
        )
      ) {
        val (c, t) = captured(TestSupport.cli(args ++ extra))
        assertEquals(c, 2, s"$name +$extra: $t")
      }
      assert(!Files.exists(product))
    }
    assertNoNewFilesInCwd(before)
  }

  test(
    "every review command: each value flag given without a value (before another flag, or last) is exit 2"
  ) {
    val before = cwdListing
    val out = fresh("strict-valueless")
    for ((name, args, product) <- validCommands(out)) {
      for (i <- args.indices.filter(i => args(i).startsWith("--"))) {
        val dropped = args.patch(i + 1, Nil, 1)
        val (c, t) = captured(TestSupport.cli(dropped))
        assertEquals(c, 2, s"$name without value of ${args(i)}: $t")
      }
      val (c, t) = captured(TestSupport.cli(args.dropRight(1)))
      assertEquals(c, 2, s"$name truncated: $t")
      assert(!Files.exists(product))
    }
    assertNoNewFilesInCwd(before)
  }

  test(
    "a value that itself starts with '--' is refused (exit 2); a value starting with a single '-' is just a value (input error, clean exit)"
  ) {
    assertEquals(
      captured(TestSupport.cli(Vector("validate-labels", "--queue", "--labels", "x")))._1,
      2
    )
    val args = Vector(
      "--queue",
      "-nope.jsonl",
      "--labels",
      lab,
      "--split-manifest",
      spl,
      "--run-dir",
      s0.run.toString
    )
    val out = fresh("dash")
    val (c, t) = captured(TestSupport.evalCli(args ++ Vector("--out-dir", out.toString)))
    assertEquals(c, 2, t) // unreadable INPUT path
    assert(!Files.exists(out))
    // single-dash value for a flag whose file exists: the dash path is read literally, not parsed as a flag
    val (c2, t2) = captured(
      TestSupport.evalCli(
        args.patch(1, Vector("--queue-is-fine"), 1) ++ Vector("--out-dir", out.toString)
      )
    )
    assertEquals(c2, 2, t2) // '--queue-is-fine' starts with '--' -> valueless --queue
  }

  test(
    "an empty-string value is a value (input error, clean nonzero), never a silent default, for input-file flags of evaluate and candidate-recall"
  ) {
    val d = TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    for (flag <- Seq("--queue", "--labels", "--split-manifest", "--run-dir")) {
      val full =
        Vector("--queue", q, "--labels", lab, "--split-manifest", spl, "--run-dir", s0.run.toString)
      val i = full.indexOf(flag)
      val out = fresh("empty")
      val (c, t) = captured(
        TestSupport.evalCli(full.patch(i + 1, Vector(""), 1) ++ Vector("--out-dir", out.toString))
      )
      assertEquals(c, 2, s"empty $flag: $t")
      assert(!Files.exists(out))
    }
    val outR = fresh("empty-cr")
    val (c, t) = captured(
      TestSupport.cli(
        Vector(
          "candidate-recall",
          "--queue",
          "",
          "--labels",
          lab,
          "--split-manifest",
          spl,
          "--works",
          d.resolve("selected-works.jsonl").toString,
          "--match-candidates",
          d.resolve("match-candidates.jsonl").toString,
          "--out-dir",
          outR.toString
        )
      )
    )
    assertEquals(c, 2, t)
    assert(!Files.exists(outR))
  }

  test(
    "repeated flags: the later occurrence replaces the earlier one (documented), for evaluate and ResolveCli"
  ) {
    val o1 = fresh("rep-first"); val o2 = fresh("rep-last")
    val args = evalArgs(s0.run, s0.split, o1, Vector.empty) ++ Vector("--out-dir", o2.toString)
    val (ce, te) = captured(TestSupport.evalCli(args))
    assertEquals(ce, 0, te)
    assert(!Files.exists(o1), "the replaced --out-dir was created")
    assert(Files.exists(o2.resolve("evaluation-report.json")))
    // bad first, good last -> good; good first, bad last -> bad
    val full = Vector("--labels", lab, "--split-manifest", spl, "--run-dir", s0.run.toString)
    val o3 = fresh("rep-q-good-last")
    assertEquals(
      captured(
        TestSupport.evalCli(
          Vector("--queue", "/nonexistent/q.jsonl", "--queue", q) ++ full ++ Vector(
            "--out-dir",
            o3.toString
          )
        )
      )._1,
      0
    )
    val o4 = fresh("rep-q-bad-last")
    assertEquals(
      captured(
        TestSupport.evalCli(
          Vector("--queue", q, "--queue", "/nonexistent/q.jsonl") ++ full ++ Vector(
            "--out-dir",
            o4.toString
          )
        )
      )._1,
      2
    )
    assert(!Files.exists(o4))
  }

  test(
    "repeated --allow-invalid-held-out is harmless; a value after it, or the '=' form, is exit 2"
  ) {
    val (run, split, extra) = scenario(Set(HashWrong))
    val o1 = fresh("flag-rep")
    val (c1, t1) = captured(
      TestSupport.evalCli(
        evalArgs(
          run,
          split,
          o1,
          extra ++ Vector("--allow-invalid-held-out", "--allow-invalid-held-out")
        )
      )
    )
    assertEquals(c1, 3, t1)
    val o2 = fresh("flag-val")
    val (c2, t2) = captured(
      TestSupport.evalCli(
        evalArgs(run, split, o2, extra ++ Vector("--allow-invalid-held-out", "true"))
      )
    )
    assertEquals(c2, 2, t2)
    assert(!Files.exists(o2))
    val o3 = fresh("flag-eq")
    val (c3, t3) = captured(
      TestSupport.evalCli(evalArgs(run, split, o3, extra :+ "--allow-invalid-held-out=true"))
    )
    assertEquals(c3, 2, t3)
    assert(!Files.exists(o3))
  }

  test(
    "candidate-recall: stray, unknown, '=' form and valueless flags are exit 2 (nothing written); the unmodified line succeeds"
  ) {
    val d = TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val out = fresh("cr-strict")
    val base = Vector(
      "candidate-recall",
      "--queue",
      q,
      "--labels",
      lab,
      "--split-manifest",
      spl,
      "--works",
      d.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      d.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      out.toString
    )
    assertEquals(captured(TestSupport.cli(base :+ "stray"))._1, 2)
    assertEquals(captured(TestSupport.cli(base ++ Vector("--bogus", "1")))._1, 2)
    assertEquals(captured(TestSupport.cli(base.patch(2, Vector("--queue=" + q), 2)))._1, 2)
    assertEquals(captured(TestSupport.cli(base :+ "--run-dir"))._1, 2)
    assertEquals(captured(TestSupport.cli(base ++ Vector("--allow-invalid-held-out", "x")))._1, 2)
    assertEquals(captured(TestSupport.cli(base :+ "--allow-invalid-held-out=1"))._1, 2)
    assert(!Files.exists(out))
    assertEquals(captured(TestSupport.cli(base))._1, 0)
  }

  test(
    "queue: stray, unknown, '=' form, valueless flag and a value after a boolean flag are exit 2 and write nothing"
  ) {
    val before = cwdListing
    val out = fresh("queue-strict")
    val b = Vector("queue", "--out-dir", out.toString)
    assertEquals(captured(TestSupport.cli(b :+ "stray"))._1, 2)
    assertEquals(captured(TestSupport.cli(b ++ Vector("--bogus", "1")))._1, 2)
    assertEquals(captured(TestSupport.cli(Vector("queue", "--out-dir=" + out)))._1, 2)
    assertEquals(captured(TestSupport.cli(Vector("queue", "--out-dir")))._1, 2)
    assertEquals(captured(TestSupport.cli(b ++ Vector("--with-suggestions", "yes")))._1, 2)
    assert(!Files.exists(out))
    assertNoNewFilesInCwd(before)
  }

  test(
    "ResolveCli: stray, unknown, '=' form, valueless flag and a value after a boolean flag are exit 2 and write nothing; a repeated --out-dir is also exit 2"
  ) {
    val root = fakeRoot("r15-resolve")
    kitWrite(root, "q.jsonl", s0.queueText)
    val out = root.resolve("o")
    val base = Vector("--repo-root", root.toString, "--queue", "q.jsonl", "--out-dir", out.toString)
    val before = cwdListing
    def code(a: Vector[String]) = captured(ResolveCli.exec(a.toArray))._1
    assertEquals(code(base :+ "stray"), 2)
    assertEquals(code(base ++ Vector("--bogus", "1")), 2)
    assertEquals(code(base.patch(4, Vector("--queue=q.jsonl"), 2)), 2)
    assertEquals(code(base :+ "--decided-at"), 2)
    assertEquals(code(base ++ Vector("--llm-policy-override", "yes")), 2)
    assertEquals(code(base :+ "--llm-policy-override=true"), 2)
    assert(!Files.exists(out), "a rejected command line wrote output")
    assertNoNewFilesInCwd(before)
    val out2 = root.resolve("o2")
    // a repeated --out-dir is a usage error (exit 2): neither directory is created
    val (cDup, tDup) =
      captured(ResolveCli.exec((base ++ Vector("--out-dir", out2.toString)).toArray))
    assertEquals(cDup, 2, tDup)
    assert(!Files.exists(out) && !Files.exists(out2), "a repeated --out-dir wrote output")
    assertNoNewFilesInCwd(before)
    // the same command line with one --out-dir is accepted
    assertEquals(code(base), 0)
    assert(Files.exists(out) && !Files.exists(out2))
  }

  // ---- uncaught exceptions on unreadable input files (D2) --------------------------------------------------------------

  private val missing = "/nonexistent/p5-wo-12/x"

  for (
    (n, mk) <- Seq[(String, String => Vector[String])](
      "validate-labels --queue" -> (b => Vector("validate-labels", "--queue", b, "--labels", lab)),
      "validate-labels --labels" -> (b => Vector("validate-labels", "--queue", q, "--labels", b)),
      "check-split --queue" -> (b =>
        Vector("check-split", "--queue", b, "--labels", lab, "--manifest", spl)
      ),
      "check-split --labels" -> (b =>
        Vector("check-split", "--queue", q, "--labels", b, "--manifest", spl)
      ),
      "freeze-split --queue" -> (b =>
        Vector(
          "freeze-split",
          "--queue",
          b,
          "--labels",
          lab,
          "--out",
          "/nonexistent/p5-wo-12/s.json"
        )
      ),
      "freeze-split --labels" -> (b =>
        Vector("freeze-split", "--queue", q, "--labels", b, "--out", "/nonexistent/p5-wo-12/s.json")
      ),
      "freeze-batch --queue" -> (b =>
        Vector("freeze-batch", "--queue", b, "--out-dir", "/nonexistent/p5-wo-12/fb")
      )
    )
  ) {
    test(
      s"$n pointing at a missing or unreadable file is a clean usage/input error (exit 2), not an uncaught exception (D2)"
    ) {
      // Reproducer: ReviewCli validate-labels --queue /nonexistent/x --labels <file>  -> java.nio.file.NoSuchFileException
      for (b <- Seq(missing, "")) {
        val r = Try(captured(TestSupport.cli(mk(b))))
        assert(r.isSuccess, s"uncaught ${r.failed.toOption.map(_.getClass.getSimpleName)} for '$b'")
        assertEquals(r.get._1, 2, s"exit for '$b': ${r.get._2.take(200)}")
      }
    }
  }

  test(
    "evaluate, candidate-recall, check-split --manifest and ResolveCli handle a missing input file cleanly (all exit 2, no exception)"
  ) {
    val d = TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val outs = (1 to 4).map(i => fresh(s"missing-$i"))
    val cases: Seq[Vector[String]] = Seq(
      Vector(
        "evaluate",
        "--queue",
        missing,
        "--labels",
        lab,
        "--split-manifest",
        spl,
        "--run-dir",
        s0.run.toString,
        "--out-dir",
        outs(0).toString
      ),
      Vector(
        "evaluate",
        "--queue",
        q,
        "--labels",
        lab,
        "--split-manifest",
        spl,
        "--run-dir",
        missing,
        "--out-dir",
        outs(1).toString
      ),
      Vector(
        "candidate-recall",
        "--queue",
        q,
        "--labels",
        lab,
        "--split-manifest",
        spl,
        "--works",
        missing,
        "--match-candidates",
        d.resolve("match-candidates.jsonl").toString,
        "--out-dir",
        outs(2).toString
      ),
      Vector("check-split", "--queue", q, "--labels", lab, "--manifest", missing)
    )
    for (a <- cases) {
      val r = Try(captured(TestSupport.cli(a)))
      assert(r.isSuccess, s"uncaught ${r.failed.toOption} for $a")
      assertEquals(
        r.get._1,
        2,
        s"exit for $a: ${r.get._2.take(200)}"
      )
    }
    outs.foreach(o => assert(!Files.exists(o)))
    val root = fakeRoot("r15-missing")
    for (
      a <- Seq(
        Vector("--repo-root", root.toString, "--queue", missing),
        Vector("--repo-root", missing, "--queue", "q.jsonl")
      )
    ) {
      val r = Try(
        captured(ResolveCli.exec((a ++ Vector("--out-dir", root.resolve("o").toString)).toArray))
      )
      assert(r.isSuccess, s"uncaught ${r.failed.toOption} for $a")
      assertEquals(r.get._1, 2)
    }
  }

  // ---- re-hashed split manifests with wrong-typed fields -----------------------------------------------------------------

  private val phase4 =
    TestSupport.root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")

  private final case class Res(code: Int, text: String, wrote: Boolean)

  private def runEvaluate(split: Path): Try[Res] = {
    val out = fresh("rh-eval")
    Try(captured(TestSupport.evalCli(evalArgs(s0.run, split, out, Vector.empty)))).map((c, t) =>
      Res(c, t, snapshot(out).nonEmpty)
    )
  }
  private def runCheck(split: Path): Try[Res] =
    Try(
      captured(
        TestSupport.cli(
          Vector("check-split", "--queue", q, "--labels", lab, "--manifest", split.toString)
        )
      )
    ).map((c, t) => Res(c, t, false))
  private def runRecall(split: Path): Try[Res] = {
    val out = fresh("rh-cr")
    Try(
      captured(
        TestSupport.cli(
          Vector(
            "candidate-recall",
            "--queue",
            q,
            "--labels",
            lab,
            "--split-manifest",
            split.toString,
            "--works",
            phase4.resolve("selected-works.jsonl").toString,
            "--match-candidates",
            phase4.resolve("match-candidates.jsonl").toString,
            "--out-dir",
            out.toString
          )
        )
      )
    ).map((c, t) => Res(c, t, snapshot(out).nonEmpty))
  }

  private def assertCleanRefusal(name: String, label: String, r: Try[Res]): Unit = {
    assert(r.isSuccess, s"$name: $label threw ${r.failed.toOption}")
    val x = r.get
    assertEquals(x.code, 1, s"$name: $label exit ${x.code}: ${x.text.take(300)}")
    assert(
      !x.text.contains("Exception"),
      s"$name: $label printed a raw exception: ${x.text.take(300)}"
    )
    assert(!x.wrote, s"$name: $label wrote output")
  }

  /** evaluate and candidate-recall must refuse cleanly; check-split is asserted separately (D3). */
  private def assertEvalAndRecallRefuse(name: String, split: Path): Unit = {
    assertCleanRefusal(name, "evaluate", runEvaluate(split))
    assertCleanRefusal(name, "candidate-recall", runRecall(split))
  }

  private def assertAllThreeRefuse(name: String, split: Path): Unit = {
    assertEvalAndRecallRefuse(name, split)
    assertCleanRefusal(name, "check-split", runCheck(split))
  }

  private val wrongTypes: Seq[(String, ujson.Value)] = Seq(
    "number" -> ujson.Num(5),
    "string" -> ujson.Str("x"),
    "null" -> ujson.Null,
    "bool" -> ujson.True,
    "array" -> ujson.Arr(1),
    "object" -> ujson.Obj("a" -> 1)
  )

  private def origOf(field: String) = ujson.read(read(s0.split))(field)

  for (
    field <- Seq(
      "seed",
      "calibrationPercent",
      "assignments",
      "queueSha256",
      "labelsSha256",
      "manifestSha256"
    )
  ) {
    test(
      s"re-hashed split with wrong-typed '$field' is a clean exit 1 in evaluate, candidate-recall AND check-split (never an exception)"
    ) {
      for ((tn, v) <- wrongTypes if v != origOf(field))
        assertAllThreeRefuse(s"$field as $tn", rehashed(s"rh-$field-$tn")(o => o(field) = v))
    }
  }

  test(
    "re-hashed split missing seed / calibrationPercent / assignments / queueSha256 / labelsSha256 is a clean exit 1 in all three commands"
  ) {
    for (field <- Seq("seed", "calibrationPercent", "assignments", "queueSha256", "labelsSha256"))
      assertAllThreeRefuse(
        s"missing $field",
        rehashed(s"rh-missing-$field")(o => { o.value.remove(field); () })
      )
  }

  test(
    "re-hashed split with a non-string / missing splitVersion is a clean exit 1 in evaluate and candidate-recall"
  ) {
    for ((tn, v) <- wrongTypes if tn != "string")
      assertEvalAndRecallRefuse(
        s"splitVersion as $tn",
        rehashed(s"rh-sv-$tn")(_("splitVersion") = v)
      )
    assertEvalAndRecallRefuse(
      "missing splitVersion",
      rehashed("rh-sv-missing")(o => { o.value.remove("splitVersion"); () })
    )
  }

  test(
    "check-split refuses a re-hashed split with a non-string / missing splitVersion, like evaluate does (D3)"
  ) {
    // Reproducer: re-hash the frozen manifest with "splitVersion": 5, then
    //   ReviewCli check-split --queue Q --labels L --manifest <that>   -> "split verified" exit 0
    // while `evaluate` and `candidate-recall` refuse the same file with exit 1.
    val bad = for {
      (tn, v) <- wrongTypes if tn != "string"
      r = runCheck(rehashed(s"rh-svc-$tn")(_("splitVersion") = v))
      if r.isFailure || r.get.code == 0
    } yield tn
    val bad2 =
      runCheck(rehashed("rh-svc-missing")(o => { o.value.remove("splitVersion"); () })) match {
        case scala.util.Success(x) if x.code != 0 => Vector.empty
        case _                                    => Vector("missing")
      }
    assertEquals((bad.toVector ++ bad2), Vector.empty[String])
  }

  test(
    "re-hashed split with a wrong-typed or missing assignment.task is a clean exit 1 in evaluate and candidate-recall"
  ) {
    for ((tn, v) <- wrongTypes)
      assertEvalAndRecallRefuse(
        s"assignment.task as $tn",
        rehashed(s"rh-at-$tn")(o => o("assignments").arr.head.obj("task") = v)
      )
    assertEvalAndRecallRefuse(
      "assignment.task missing",
      rehashed("rh-at-missing")(o => { o("assignments").arr.head.obj.remove("task"); () })
    )
  }

  test(
    "check-split refuses a re-hashed split whose assignment.task is wrong-typed or missing, like evaluate does (D3)"
  ) {
    val bad = for {
      (tn, v) <- wrongTypes
      r = runCheck(rehashed(s"rh-atc-$tn")(o => o("assignments").arr.head.obj("task") = v))
      if r.isFailure || r.get.code == 0
    } yield tn
    assertEquals(bad.toVector, Vector.empty[String])
  }

  test(
    "re-hashed split with a wrong-typed / missing field of an assignment (pairId, split, label, componentKey) or a non-object assignment is a clean exit 1 in all three commands"
  ) {
    val keys = origOf("assignments").arr.head.obj.keys.toVector.filterNot(_ == "task")
    assert(keys.nonEmpty)
    for (k <- keys; (tn, v) <- wrongTypes if v != origOf("assignments").arr.head(k))
      assertAllThreeRefuse(
        s"assignment.$k as $tn",
        rehashed(s"rh-as-$k-$tn")(o => o("assignments").arr.head.obj(k) = v)
      )
    for (k <- keys)
      assertAllThreeRefuse(
        s"assignment.$k missing",
        rehashed(s"rh-asm-$k")(o => { o("assignments").arr.head.obj.remove(k); () })
      )
    for ((tn, v) <- wrongTypes)
      assertAllThreeRefuse(
        s"assignment[0] replaced by $tn",
        rehashed(s"rh-as0-$tn")(o => o("assignments").arr(0) = v)
      )
  }

  test(
    "re-hashed split with calibrationPercent -1, 0, 100, 101, 1e30 or a dropped / invented assignment is a clean exit 1 in all three commands"
  ) {
    for (v <- Seq[Double](-1, 0, 100, 101, 1e30))
      assertAllThreeRefuse(
        s"calibrationPercent=$v",
        rehashed("rh-pct")(_("calibrationPercent") = v)
      )
    assertAllThreeRefuse(
      "dropped assignment",
      rehashed("rh-drop")(o => o("assignments").arr.remove(0))
    )
    assertAllThreeRefuse(
      "invented assignment",
      rehashed("rh-inv") { o =>
        val x = ujson.read(ujson.write(o("assignments").arr.head)).obj
        x("pairId") = "pair-" + "0" * 32
        o("assignments").arr.append(x)
      }
    )
  }

  test(
    "a split manifest that is not a JSON object (array, string, number, empty, null, truncated) is a clean exit 1 in all three commands"
  ) {
    for (
      (n, text) <- Seq(
        "array" -> "[]",
        "string" -> "\"x\"",
        "number" -> "5",
        "empty" -> "",
        "null" -> "null",
        "truncated" -> read(s0.split).take(200)
      )
    ) {
      val p = fresh("rh-root")
      Files.writeString(p, text)
      assertAllThreeRefuse(s"root $n", p)
    }
  }

  test(
    "evaluate refuses a re-hashed split with a DUPLICATED assignment entry instead of double counting it (D4)"
  ) {
    // Reproducer: append a copy of assignments[0] to the frozen manifest, re-hash it. SplitDesign.verify
    // compares the assignments as a Map keyed by pairId, so the duplicate collapses and the manifest
    // verifies; evaluate / check-split / candidate-recall then accept it (exit 0).
    val dup = rehashed("rh-dup")(o => o("assignments").arr.append(o("assignments").arr.head))
    val r = runEvaluate(dup)
    assert(r.isSuccess)
    assertEquals(r.get.code, 1, "duplicated assignment accepted: " + r.get.text.take(200))
    assertNotEquals(runCheck(dup).get.code, 0, "check-split verified a duplicated assignment")
  }

  test(
    "DECISION MADE (D5): calibrationPercent 60.5 is rejected (exit 1) by evaluate, check-split and candidate-recall; an unknown splitVersion \"x\" is refused (exit 1) by all three, naming splitVersion"
  ) {
    val frac = rehashed("rh-pct605")(_("calibrationPercent") = 60.5)
    assertEquals(runEvaluate(frac).get.code, 1)
    assertEquals(runCheck(frac).get.code, 1)
    assertEquals(runRecall(frac).get.code, 1)
    val sv = rehashed("rh-sv-x")(_("splitVersion") = "x")
    // splitVersion "x" carries the /6 labelValidatorVersion field, which is not defined for "x", so
    // the frozen manifest is refused by every command (the printed texts were captured in the run)
    val svEval = runEvaluate(sv).get
    assertEquals(svEval.code, 1, svEval.text)
    assert(svEval.text.contains("not defined for splitVersion x"), svEval.text)
    val svCheck = runCheck(sv).get
    assertEquals(svCheck.code, 1, svCheck.text)
    assert(svCheck.text.contains("not defined for splitVersion x"), svCheck.text)
    val svRecall = runRecall(sv).get
    assertEquals(svRecall.code, 1, svRecall.text)
    assert(svRecall.text.contains("not defined for splitVersion x"), svRecall.text)
  }

  test(
    "the unmodified split manifest, and a re-hashed identical copy, pass all three commands (control for the wrong-typed cases)"
  ) {
    for (split <- Seq(s0.split, rehashed("rh-same")(_ => ()))) {
      assertEquals(runEvaluate(split).get.code, 0)
      assertEquals(runCheck(split).get.code, 0)
      assertEquals(runRecall(split).get.code, 0)
    }
  }

  // ---- P5-WO-21: frozen split design, malformed run manifests, gate without --run-dir, input matrix ---------

  /** A split manifest built by the production writer for the same queue and labels, but with the
    * assignments RECOMPUTED by `SplitDesign.assign` for the given seed and calibration percent (the
    * manifest hash is therefore genuine for its content).
    */
  private def recomputedSplit(name: String, seed: String, pct: Int): Path = {
    val orig = ujson.read(read(s0.split))
    // the genuine adjudicationStatus mix: SplitDesign.verify compares countsByAdjudicationStatus,
    // so the labels carry exactly the statuses the frozen manifest counted
    val statuses: Vector[String] = orig("countsByAdjudicationStatus").obj.toVector
      .sortBy(_._1)
      .flatMap((st, n) => Vector.fill(n.num.toInt)(st))
    val rows = orig("assignments").arr.toVector
    assertEquals(statuses.size, rows.size, "adjudication counts do not cover every reviewed label")
    val labels = rows.zip(statuses).map { (a, st) =>
      Label(
        a("pairId").str,
        Task.valueOf(a("task").str),
        LabelValue.valueOf(a("label").str),
        "TEST-ONLY",
        java.time.Instant.parse("2026-01-01T00:00:00Z"),
        st,
        ""
      )
    }
    val a = SplitDesign.assign(labels, entries, seed, pct)
    val m = SplitDesign.manifest(
      a,
      labels,
      orig("queueSha256").str,
      orig("labelsSha256").str,
      seed,
      pct,
      entries
    )
    val p = fresh(name)
    Files.writeString(p, ujson.write(m, indent = 2) + "\n")
    p
  }

  test(
    "control: a manifest recomputed with the frozen seed and 60 % verifies in all three commands"
  ) {
    val p = recomputedSplit("rc-genuine", SplitDesign.Seed, 60)
    assertEquals(runCheck(p).get.code, 0)
    assertEquals(runEvaluate(p).get.code, 0)
    assertEquals(runRecall(p).get.code, 0)
  }

  test(
    "a re-hashed split recomputed for another seed or calibrationPercent 50/0/100/101/-1 is exit 1 and writes nothing in check-split, evaluate and candidate-recall"
  ) {
    val variants: Seq[(String, String, Int)] =
      Seq(
        ("other-seed", "scholarchain-er-split-seed/v2", 60),
        ("empty-seed", "", 60),
        ("pct50", SplitDesign.Seed, 50),
        ("pct0", SplitDesign.Seed, 0),
        ("pct100", SplitDesign.Seed, 100),
        ("pct101", SplitDesign.Seed, 101),
        ("pct-1", SplitDesign.Seed, -1),
        ("other-seed-pct50", "x", 50)
      )
    for ((n, seed, pct) <- variants) {
      val p = recomputedSplit(s"rc-$n", seed, pct)
      assertAllThreeRefuse(n, p)
    }
  }

  // ---- (ii) malformed run manifests ---------------------------------------------------------------------------

  private def runWithManifest(text: String): Path = {
    val to = fresh("badrun")
    copyDir(s0.run, to)
    Files.writeString(to.resolve("manifest.json"), text)
    to
  }

  private def runWithEdit(edit: ujson.Obj => Unit): Path = {
    val m = ujson.read(read(s0.run.resolve("manifest.json"))) match {
      case o: ujson.Obj => o
      case other        => fail("run manifest is not an object: " + other)
    }
    edit(m)
    runWithManifest(ujson.write(m, indent = 2) + "\n")
  }

  private def evalOnRun(run: Path): Try[Res] = {
    val out = fresh("bm-eval")
    Try(captured(TestSupport.evalCli(evalArgs(run, s0.split, out, Vector.empty)))).map((c, t) =>
      Res(c, t, Files.exists(out))
    )
  }

  private def recallOnRun(run: Path): Try[Res] = {
    val out = fresh("bm-cr")
    Try(
      captured(
        TestSupport.cli(
          Vector(
            "candidate-recall",
            "--queue",
            q,
            "--labels",
            lab,
            "--split-manifest",
            spl,
            "--works",
            phase4.resolve("selected-works.jsonl").toString,
            "--match-candidates",
            phase4.resolve("match-candidates.jsonl").toString,
            "--run-dir",
            run.toString,
            "--out-dir",
            out.toString
          )
        )
      )
    ).map((c, t) => Res(c, t, Files.exists(out)))
  }

  private lazy val origRunManifest = read(s0.run.resolve("manifest.json"))

  test(
    "a malformed run manifest.json is a clean exit 1 with nothing written, for evaluate and candidate-recall"
  ) {
    val textCases: Seq[(String, String)] = Seq(
      "truncated" -> origRunManifest.take(origRunManifest.length / 2),
      "truncated-short" -> origRunManifest.take(7),
      "empty" -> "",
      "whitespace" -> "  \n",
      "non-json" -> "this is not json",
      "array" -> "[]",
      "string" -> "\"x\"",
      "number" -> "5",
      "null" -> "null"
    )
    val editCases: Seq[(String, ujson.Obj => Unit)] = Seq(
      "runId number" -> (o => o("runId") = 5),
      "runId null" -> (o => o("runId") = ujson.Null),
      "runId absent" -> (o => { o.value.remove("runId"); () }),
      "input string" -> (o => o("input") = "x"),
      "input array" -> (o => o("input") = ujson.Arr()),
      "input absent" -> (o => { o.value.remove("input"); () }),
      "input.sha256 number" -> (o => o("input")("sha256") = 5),
      "input.sha256 absent" -> (o => { o("input").obj.remove("sha256"); () }),
      "labelsRead string" -> (o => o("labelsRead") = "false"),
      "labelsRead true" -> (o => o("labelsRead") = true),
      "labelsRead number" -> (o => o("labelsRead") = 0),
      "labelsRead null" -> (o => o("labelsRead") = ujson.Null),
      "policies string" -> (o => o("policies") = "x"),
      "policies array" -> (o => o("policies") = ujson.Arr()),
      "policies null" -> (o => o("policies") = ujson.Null),
      "policy hash number" -> (o => o("policies").obj.values.foreach(_("hash") = 5)),
      "policy hash null" -> (o => o("policies").obj.values.foreach(_("hash") = ujson.Null)),
      "policy hash absent" -> (o => o("policies").obj.values.foreach(_.obj.remove("hash")))
    )
    val runs: Seq[(String, Path)] =
      textCases.map((n, t) => n -> runWithManifest(t)) ++
        editCases.map((n, f) => n -> runWithEdit(f))
    assertEquals(runs.size, 27)
    val bad = Vector.newBuilder[String]
    for (
      (tool, f) <- Seq[(String, Path => Try[Res])](
        ("evaluate", evalOnRun),
        ("candidate-recall", recallOnRun)
      ); (n, run) <- runs
    ) {
      val r = f(run)
      if (r.isFailure) bad += s"$tool/$n threw ${r.failed.toOption}"
      else {
        val x = r.get
        if (x.code != 1) bad += s"$tool/$n exit ${x.code}: ${x.text.take(120)}"
        if (x.text.contains("\n\tat ")) bad += s"$tool/$n printed a stack trace"
        if (x.wrote) bad += s"$tool/$n created the output directory"
      }
    }
    assertEquals(bad.result(), Vector.empty[String])
  }

  test(
    "candidate-recall --run-dir refuses a run manifest whose labelsRead is not the boolean false (exit 1, nothing written), like evaluate"
  ) {
    // Reproducer: set "labelsRead": "false" (or true) in a run manifest.json; `candidate-recall ... --run-dir <it>`
    // exits 0 and writes candidate-recall-report.json; `evaluate` refuses the same run (exit 1).
    val bad = Vector.newBuilder[String]
    for (
      (n, f) <- Seq[(String, ujson.Obj => Unit)](
        "string" -> (o => o("labelsRead") = "false"),
        "true" -> (o => o("labelsRead") = true),
        "number" -> (o => o("labelsRead") = 0),
        "null" -> (o => o("labelsRead") = ujson.Null)
      )
    ) {
      assertEquals(evalOnRun(runWithEdit(f)).get.code, 1, s"evaluate labelsRead $n")
      val r = recallOnRun(runWithEdit(f)).get
      if (r.code != 1 || r.wrote) bad += s"labelsRead $n: exit ${r.code} wrote=${r.wrote}"
    }
    assertEquals(bad.result(), Vector.empty[String])
  }

  test("control: an unmodified copy of the run manifest still evaluates (exit 0)") {
    assertEquals(evalOnRun(runWithManifest(origRunManifest)).get.code, 0)
    assertEquals(recallOnRun(runWithManifest(origRunManifest)).get.code, 0)
  }

  test(
    "a run directory without manifest.json is exit 2 for BOTH evaluate and candidate-recall and writes nothing"
  ) {
    val to = fresh("nomanifest")
    copyDir(s0.run, to)
    Files.delete(to.resolve("manifest.json"))
    val e = evalOnRun(to).get
    val r = recallOnRun(to).get
    assertEquals((e.code, r.code), (2, 2), e.text.take(200) + r.text.take(200))
    assert(!e.wrote && !r.wrote)
  }

  test(
    "a regular file given as --run-dir is exit 2 for both tools and writes nothing"
  ) {
    val f = fresh("runfile")
    Files.writeString(f, "not a directory")
    val e = evalOnRun(f).get
    val r = recallOnRun(f).get
    assertEquals((e.code, r.code), (2, 2), e.text.take(200) + r.text.take(200))
    assert(!e.wrote && !r.wrote)
  }

  test(
    "a run manifest with labelsRead absent or boolean false is still accepted by both tools (exit 0)"
  ) {
    val bad = Vector.newBuilder[String]
    for (
      (n, f) <- Seq[(String, ujson.Obj => Unit)](
        "absent" -> (o => { o.value.remove("labelsRead"); () }),
        "false" -> (o => o("labelsRead") = false)
      )
    ) {
      val e = evalOnRun(runWithEdit(f)).get
      val r = recallOnRun(runWithEdit(f)).get
      // no --allow-invalid-held-out is passed, so exit 3 (the INVALID diagnostic) cannot occur here
      if (e.code != 0) bad += s"evaluate labelsRead $n: exit ${e.code}"
      if (r.code != 0) bad += s"candidate-recall labelsRead $n: exit ${r.code}"
    }
    assertEquals(bad.result(), Vector.empty[String])
  }

  // ---- (iii) the gate without --run-dir -------------------------------------------------------------------------

  test(
    "a candidate-recall report made WITHOUT --run-dir never passes the gate; with --run-dir it does"
  ) {
    val out = fresh("cr-norun")
    val (c, t) = captured(
      TestSupport.cli(
        Vector(
          "candidate-recall",
          "--queue",
          q,
          "--labels",
          lab,
          "--split-manifest",
          spl,
          "--works",
          phase4.resolve("selected-works.jsonl").toString,
          "--match-candidates",
          phase4.resolve("match-candidates.jsonl").toString,
          "--out-dir",
          out.toString
        )
      )
    )
    assertEquals(c, 0, t)
    val rep = ujson.read(read(out.resolve("candidate-recall-report.json")))
    assert(
      !EvaluationTool.passesGate(rep),
      "report without --run-dir passed the gate: heldOutValid=" + rep.obj.get("heldOutValid")
    )
    assert(!rep.obj.get("heldOutValid").contains(ujson.True), "heldOutValid true without a run")
    // with a run directory the same command's report passes
    val out2 = fresh("cr-run")
    assertEquals(runRecallInto(s0.run, out2), 0)
    assert(
      EvaluationTool.passesGate(ujson.read(read(out2.resolve("candidate-recall-report.json"))))
    )
  }

  private def runRecallInto(run: Path, out: Path): Int =
    captured(
      TestSupport.cli(
        Vector(
          "candidate-recall",
          "--queue",
          q,
          "--labels",
          lab,
          "--split-manifest",
          spl,
          "--works",
          phase4.resolve("selected-works.jsonl").toString,
          "--match-candidates",
          phase4.resolve("match-candidates.jsonl").toString,
          "--run-dir",
          run.toString,
          "--out-dir",
          out.toString
        )
      )
    )._1

  // ---- (iv) every INPUT flag: unreadable path is exit 2 -----------------------------------------------------------

  test(
    "an unreadable INPUT path (missing, empty string, directory-for-file) is exit 2 for every input flag of evaluate and candidate-recall; nothing written"
  ) {
    val batch = kitWrite(s0.dir, "b/p5wo21-batch.json", batchText(sha(s0.queueText)))
    val works = phase4.resolve("selected-works.jsonl").toString
    val mc = phase4.resolve("match-candidates.jsonl").toString
    def evalBase(out: Path) = Vector(
      "evaluate",
      "--queue",
      q,
      "--labels",
      lab,
      "--split-manifest",
      spl,
      "--run-dir",
      s0.run.toString,
      "--batch-manifest",
      batch.toString,
      "--out-dir",
      out.toString
    )
    def recallBase(out: Path) = Vector(
      "candidate-recall",
      "--queue",
      q,
      "--labels",
      lab,
      "--split-manifest",
      spl,
      "--works",
      works,
      "--match-candidates",
      mc,
      "--run-dir",
      s0.run.toString,
      "--batch-manifest",
      batch.toString,
      "--out-dir",
      out.toString
    )
    val evalFlags = Seq("--queue", "--labels", "--split-manifest", "--run-dir", "--batch-manifest")
    val recallFlags = evalFlags ++ Seq("--works", "--match-candidates")
    val before = cwdListing
    var n = 0
    for (
      (tool, base, flags) <- Seq[(String, Path => Vector[String], Seq[String])](
        ("evaluate", evalBase, evalFlags),
        ("candidate-recall", recallBase, recallFlags)
      );
      flag <- flags;
      bad <- Seq(missing, "") ++ (if (flag == "--run-dir") Nil
                                  else Seq(s0.dir.resolve("q").toString))
    ) {
      val out = fresh("iv")
      val full = base(out)
      val i = full.indexOf(flag)
      assert(i >= 0, flag)
      val args = full.patch(i + 1, Vector(bad), 1)
      val r = Try(captured(TestSupport.cli(args)))
      assert(r.isSuccess, s"$tool $flag='$bad' threw ${r.failed.toOption}")
      assertEquals(r.get._1, 2, s"$tool $flag='$bad': ${r.get._2.take(300)}")
      assert(!Files.exists(out), s"$tool $flag='$bad' created the output directory")
      n += 1
    }
    assertEquals(n, (5 + 7) * 2 + 4 + 6)
    // control: the unmodified lines succeed
    val noBatch = (v: Vector[String]) => v.patch(v.indexOf("--batch-manifest"), Nil, 2)
    assertEquals(captured(TestSupport.cli(noBatch(evalBase(fresh("iv-ok")))))._1, 0)
    assertEquals(captured(TestSupport.cli(noBatch(recallBase(fresh("iv-ok")))))._1, 0)
    assertNoNewFilesInCwd(before)
  }
}
