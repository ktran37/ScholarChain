package org.scholarchain.adversarial.erpipeline

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.Instant

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scholarchain.entityresolution.review.*
import org.scholarchain.entityresolution.run.ResolveCli
import org.scholarchain.hadoop.adversarial.AdvSuite

/** P5-WO-12 Part B (5): evaluation refusal and INVALID diagnostics, the gate predicate, strict
  * command lines and wrong-typed re-hashed split manifests. Black-box through the CLI entry points
  * where a command still has the capability, and through the library where it does not. Everything
  * is TEST-ONLY synthetic data in temp directories (reviewer "TEST-ONLY Synthetic Fixture": the
  * module's TEST-ONLY entry points are used because production CLIs refuse it).
  *
  * P13B-A3b (human decision D-C (b), P13B-A3a): `evaluate` and `candidate-recall` are retired and
  * refuse every call (exit 1, nothing written); this spec asserts that for every command line it
  * used to drive. The fixture split is a TEST-ONLY FROZEN `entity-work-grouped-split/7` split
  * (`ErpV7Kit`). Command rules (exit codes, refusal, nothing written, strict parsing, input errors)
  * are proved on `evaluate-held-out` and `check-split-v7`; report rules (INVALID marking, every
  * reason named, batch binding, the gate on real output) on the library (`EvaluationTool.prepare` /
  * `evaluate`, `CandidateRecallTool.report`); the `/6` history commands (`validate-labels`,
  * `check-split`, `freeze-split`, `freeze-batch`) are unchanged.
  */
class ErpRound15EvaluationSpec extends AdvSuite with ErpV7Asserts {
  // P13B-A3b: the first test builds the TEST-ONLY /7 fixture (dry run, freeze, resolver run)
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  import ErpKit.{captured, write as kitWrite, fakeRoot, line, mentionSide, workSide}
  import ErpV7Kit.{Fx, Split7, eho, ehoArgs}

  // ---- helpers -----------------------------------------------------------------------------------------

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(text: String) = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  private def snapshot(dir: Path): Map[String, String] = ErpV7Kit.snapshot(dir)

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

  /** The TEST-ONLY fixture: synthetic queue, TEST-ONLY labels, FROZEN /7 split, /6 history split of
    * the same queue and labels, and a resolver run.
    */
  private lazy val fx: Fx =
    ErpV7Kit.build("r15e", ((1 to N).map(rLine) ++ (1 to N).map(wLine)).mkString("\n") + "\n")

  private final case class Setup(
      dir: Path,
      queue: Path,
      queueText: String,
      labels: Path,
      split6: Path,
      run: Path
  )

  private lazy val s0: Setup =
    Setup(fx.root, fx.queue, fx.queueText, fx.labels, fx.split6, fx.run)

  private lazy val entries = QueueIO.read(s0.queueText).toOption.get
  private var counter = 0
  private def fresh(tag: String): Path = { counter += 1; s0.dir.resolve(s"$tag-$counter") }

  private def copyDir(from: Path, to: Path): Unit = ErpV7Kit.copyDir(from, to)

  /** A copy of the run directory whose manifest is edited (`edit(taskName, policyObject)`). */
  private def fabricated(edit: (String, ujson.Value) => Unit): Path = {
    val to = fresh("fab")
    copyDir(s0.run, to)
    val m = ujson.read(read(to.resolve("manifest.json")))
    for ((t, p) <- m("policies").obj) edit(t, p)
    Files.writeString(to.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    to
  }

  private lazy val goodLabels = fx.labelsBinding
  private lazy val goodSplit = fx.splitBinding

  // ---- the independent reason families -----------------------------------------------------------------------------

  private sealed trait Reason { def tag: String; def marker: String; def policy: Boolean }
  private case object PartitionHeldOut extends Reason {
    val tag = "partition"; val marker = "calibration.partition is 'HELD_OUT'"; val policy = true
  }
  private case object HashAbsent extends Reason {
    val tag = "hash-absent"; val marker = "records no policy hash"; val policy = true
  }
  private case object HashNonString extends Reason {
    val tag = "hash-nonstring"; val marker = "records no policy hash"; val policy = true
  }
  private case object HashWrong extends Reason {
    val tag = "hash-wrong"; val marker = "not the policy bundled with this build"; val policy = true
  }
  private case object BatchNotBound extends Reason {
    val tag = "batch-not-bound"; val marker = "records no batchManifestSha256"; val policy = false
  }
  private case object BatchQueueMismatch extends Reason {
    val tag = "batch-queue"; val marker = "binds queue sha256"; val policy = false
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

  /** A scenario: the run directory, the supplied batch manifest text, and whether the evaluated
    * split records that batch. A `/7` manifest never records a batch (it is not a `/7` field, and a
    * FROZEN manifest carrying one does not verify), so `BatchQueueMismatch` (a batch recorded by
    * the split but bound to another queue) is realised on the library `Inputs` directly, like the
    * module's Round15ReviewSpec does.
    */
  private final case class Scenario(run: Path, batch: Option[String], recordBatch: Boolean)

  /** The scenario realising exactly the given reasons. */
  private def scenario(rs: Set[Reason]): Scenario = {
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
    if (rs.contains(BatchNotBound)) Scenario(run, Some(batchText(sha(s0.queueText))), false)
    else if (rs.contains(BatchQueueMismatch)) Scenario(run, Some(batchText("e" * 64)), true)
    else Scenario(run, None, false)
  }

  /** The library evaluation of a scenario. */
  private def libOf(sc: Scenario): EvaluationTool.Output = {
    val in =
      ErpV7Kit.prepare(fx, sc.run, sc.batch).fold(e => fail(s"preparation refused: $e"), identity)
    if (!sc.recordBatch) EvaluationTool.evaluate(in)
    else {
      val m = ujson.read(ujson.write(in.splitManifest))
      m("batchManifestSha256") = sha(sc.batch.get)
      EvaluationTool.evaluate(in.copy(splitManifest = m))
    }
  }

  private val families: Seq[Set[Reason]] = {
    val a = Seq[Set[Reason]](Set.empty, Set(PartitionHeldOut))
    val h = Seq[Set[Reason]](Set.empty, Set(HashAbsent), Set(HashNonString), Set(HashWrong))
    val b = Seq[Set[Reason]](Set.empty, Set(BatchNotBound), Set(BatchQueueMismatch))
    for (x <- a; y <- h; z <- b if (x ++ y ++ z).nonEmpty) yield x ++ y ++ z
  }

  /** The policy part of the families: what `evaluate-held-out` can be given (it takes no batch). */
  private val policyFamilies: Seq[Set[Reason]] =
    families.map(_.filter(_.policy)).filter(_.nonEmpty).distinct

  private def nameOf(rs: Set[Reason]) = rs.toSeq.map(_.tag).sorted.mkString(" + ")

  /** `evaluate-held-out` refuses (exit 1) into a missing, an empty and a non-empty output directory
    * and leaves each as it was. Returns the refusal text.
    */
  private def assertCommandRefuses(run: Path, extra: (String, String)*): String = {
    // the output directory does not exist beforehand and must not exist afterwards
    val out1 = fresh("ref")
    val (c1, t1) = eho(fx, run, out1, extra*)
    assertEquals(c1, 1, t1)
    assert(!Files.exists(out1), "refusal created the output directory")
    // refusal into a pre-existing, EMPTY directory leaves it empty
    val out2 = fresh("ref-pre")
    Files.createDirectories(out2)
    val (c2, t2) = eho(fx, run, out2, extra*)
    assertEquals(c2, 1, t2)
    assertEquals(snapshot(out2), Map.empty[String, String])
    // refusal into a pre-existing directory holding other files leaves them byte-identical
    val out3 = fresh("ref-keep")
    kitWrite(out3, "keep.txt", "unrelated")
    kitWrite(out3, SplitV7Cli.ReportFile, "{\"old\":true}")
    val before = snapshot(out3)
    val (c3, t3) = eho(fx, run, out3, extra*)
    assertEquals(c3, 1, t3)
    assertEquals(snapshot(out3), before)
    assertEquals(t2, t1, "the refusal depends on the output directory")
    t1
  }

  // ---- every INVALID reason alone and in combination -------------------------------------------------------

  test(
    "fixture: the clean scenario (no reason) is VALID: evaluate-held-out exit 0, library VALID"
  ) {
    val sc = scenario(Set.empty)
    val out = fresh("valid")
    val (c, t) = eho(fx, sc.run, out)
    assertEquals(c, 0, t)
    assertEquals(snapshot(out).keySet, Set(SplitV7Cli.ReportFile, SplitV7Cli.ReportMarkdown))
    val o = libOf(sc)
    assert(o.valid, o.invalidReasons.toString)
    val r = ujson.read(o.files(EvaluationTool.ReportFile))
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
    // the command can be given exactly the 7 non-empty policy combinations
    assertEquals(policyFamilies.size, 2 * 4 - 1)
  }

  for (ps <- policyFamilies) {
    test(
      s"policy reason(s) [${nameOf(ps)}]: evaluate-held-out refuses (exit 1) and writes nothing into a missing, empty or non-empty out-dir; the refusal names every reason"
    ) {
      val sc = scenario(ps)
      val t = assertCommandRefuses(sc.run)
      assert(t.contains("evaluate-held-out: HELD_OUT binding INVALID"), t)
      ps.foreach(x => assert(t.contains(x.marker), s"refusal text lacks '${x.marker}': $t"))
    }
  }

  for (rs <- families) {
    test(
      s"INVALID reason(s) [${nameOf(rs)}]: the library diagnostic names every reason, marks every line and never passes the gate; a batch cannot be given to the command (exit 2)"
    ) {
      val sc = scenario(rs)
      val o = libOf(sc)
      assert(!o.valid, "an INVALID scenario was evaluated as valid")
      assertEquals(
        o.files.keySet,
        Set(EvaluationTool.InvalidReportFile, EvaluationTool.InvalidPredictionsFile)
      )
      val r = ujson.read(o.files(EvaluationTool.InvalidReportFile))
      assertEquals(r("status").str, "INVALID")
      assertEquals(r("heldOutValid").bool, false)
      assert(!EvaluationTool.passesGate(r))
      val why = r("invalidReasons").arr.map(_.str).mkString("\n")
      rs.foreach(x =>
        assert(why.contains(x.marker), s"reason '${x.tag}' (${x.marker}) missing from: $why")
      )
      // the warnings repeat every reason (was: the command's stderr)
      rs.foreach(x =>
        assert(
          o.warnings.exists(_.contains(x.marker)),
          s"no warning names '${x.marker}': ${o.warnings}"
        )
      )
      // a batch recorded by the split but bound to another queue is not also "not recorded"
      if (sc.recordBatch) assert(!why.contains(BatchNotBound.marker), why)
      // every prediction line carries the marker and the reasons
      o.files(EvaluationTool.InvalidPredictionsFile).linesIterator.filter(_.nonEmpty).foreach { l =>
        val j = ujson.read(l)
        assertEquals(j("status").str, "INVALID")
        assert(j("invalidReasons").arr.nonEmpty)
      }
      // evaluate-held-out takes no batch manifest: the flag is a usage error and writes nothing
      sc.batch.foreach { text =>
        val bf = kitWrite(s0.dir, s"b/${fresh("x").getFileName}.json", text)
        for (pre <- Seq(false, true)) {
          val out = fresh("batch-flag")
          if (pre) Files.createDirectories(out)
          val (c, t) = eho(fx, sc.run, out, "--batch-manifest" -> bf.toString)
          assertEquals(c, 2, t)
          assert(t.contains("unknown argument '--batch-manifest'"), t)
          assertEquals(snapshot(out), Map.empty[String, String])
          assertEquals(Files.exists(out), pre)
        }
      }
    }
  }

  test(
    "the INVALID hash reasons are task-specific: editing only WORK's policy hash names WORK only (library and command)"
  ) {
    val run = fabricated((t, p) => if (t == "WORK") p("hash") = "sha256:" + "d" * 64)
    val o = ErpV7Kit.lib(fx, run).fold(e => fail(e), identity)
    val r = ujson.read(o.files(EvaluationTool.InvalidReportFile))
    val rs = r("invalidReasons").arr.map(_.str)
    assert(rs.nonEmpty && rs.forall(_.startsWith("WORK:")), rs.toString)
    assertEquals(r("results")("HELD_OUT")("RESEARCHER_IDENTITY")("valid").bool, true)
    assertEquals(r("results")("HELD_OUT")("WORK")("valid").bool, false)
    val t = assertCommandRefuses(run)
    assert(t.contains("WORK: HELD_OUT results are INVALID"), t)
    assert(!t.contains("RESEARCHER_IDENTITY: HELD_OUT results are INVALID"), t)
  }

  // ---- idempotence and overwrite protection --------------------------------------------------------------------

  test(
    "a refusal is repeatable into the same directory (exit 1 twice, nothing created); the library diagnostic is deterministic; a valid run re-run into its directory is idempotent"
  ) {
    val sc = scenario(Set(HashWrong))
    val out = fresh("idem")
    val (c1, t1) = eho(fx, sc.run, out)
    val (c2, t2) = eho(fx, sc.run, out)
    assertEquals((c1, c2), (1, 1), t2)
    assertEquals(t1, t2)
    assert(!Files.exists(out))
    assertEquals(libOf(sc).files, libOf(sc).files)
    val ok = fresh("idem-ok")
    assertEquals(eho(fx, s0.run, ok)._1, 0)
    val first = snapshot(ok)
    val (c3, t3) = eho(fx, s0.run, ok)
    assertEquals(c3, 0, t3)
    assertEquals(snapshot(ok), first)
  }

  test(
    "a different pre-existing report file is never overwritten: exit 1, both files untouched, no sibling written"
  ) {
    for (victim <- Seq(SplitV7Cli.ReportFile, SplitV7Cli.ReportMarkdown)) {
      val out = fresh("clash")
      kitWrite(out, victim, "{\"somebody\":\"else\"}\n")
      val before = snapshot(out)
      val (c, t) = eho(fx, s0.run, out)
      assertEquals(c, 1, t)
      assert(t.contains("refusing to write over an existing different file"), t)
      assertEquals(snapshot(out), before, s"$victim: directory changed")
    }
  }

  test(
    "a valid run never touches earlier INVALID diagnostic files in its directory; the INVALID and the ordinary names are disjoint and only the ordinary one passes the gate"
  ) {
    val out = fresh("mixed-out")
    val diagOut = libOf(scenario(Set(HashWrong)))
    diagOut.files.foreach((k, v) => kitWrite(out, k, v))
    val diag = snapshot(out)
    assertEquals(eho(fx, s0.run, out)._1, 0)
    val both = snapshot(out)
    diag.foreach((k, v) => assertEquals(both(k), v, s"$k changed"))
    assertEquals(
      both.keySet,
      Set(
        "evaluation-report.INVALID.json",
        "predictions.INVALID.jsonl",
        SplitV7Cli.ReportFile,
        SplitV7Cli.ReportMarkdown
      )
    )
    val valid = libOf(scenario(Set.empty))
    assertEquals(valid.files.keySet intersect diagOut.files.keySet, Set.empty[String])
    // names alone decide which gate sees what
    assert(EvaluationTool.passesGate(ujson.read(valid.files("evaluation-report.json"))))
    assert(!EvaluationTool.passesGate(ujson.read(both("evaluation-report.INVALID.json"))))
  }

  private def recallArgs(run: Path, out: Path, extra: Vector[String] = Vector.empty) = Vector(
    "--queue",
    s0.queue.toString,
    "--labels",
    s0.labels.toString,
    "--split-manifest",
    fx.frozen.toString,
    "--works",
    ErpV7Kit.phase4.resolve("selected-works.jsonl").toString,
    "--match-candidates",
    ErpV7Kit.phase4.resolve("match-candidates.jsonl").toString,
    "--run-dir",
    run.toString,
    "--out-dir",
    out.toString
  ) ++ extra

  test(
    "candidate-recall: the retired command refuses (exit 1) and leaves every out-dir as it was; the library report names every reason, never passes the gate and is deterministic"
  ) {
    val sc = scenario(Set(PartitionHeldOut, HashWrong))
    val o1 = fresh("cr-ref")
    Files.createDirectories(o1)
    assertRetired("candidate-recall", ErpV7Kit.retired("candidate-recall", recallArgs(sc.run, o1)))
    assertEquals(snapshot(o1), Map.empty[String, String])
    val o2 = fresh("cr-diag")
    assertRetired(
      "candidate-recall",
      ErpV7Kit
        .retired("candidate-recall", recallArgs(sc.run, o2, Vector("--allow-invalid-held-out"))),
      Some(o2)
    )
    val o3 = fresh("cr-clash")
    kitWrite(o3, "candidate-recall-report.INVALID.json", "{\"somebody\":\"else\"}")
    val before = snapshot(o3)
    assertRetired(
      "candidate-recall",
      ErpV7Kit.retired(
        "candidate-recall",
        recallArgs(sc.run, o3, Vector("--allow-invalid-held-out"))
      )
    )
    assertEquals(snapshot(o3), before)
    val text = Some(read(sc.run.resolve("manifest.json")))
    val (j, reasons) = ErpV7Kit.recall(fx, text).fold(e => fail(e), identity)
    assert(!EvaluationTool.passesGate(j))
    assertEquals(j("status").str, "INVALID")
    val why = j("invalidReasons").arr.map(_.str).mkString("\n")
    assert(why.contains(PartitionHeldOut.marker) && why.contains(HashWrong.marker), why)
    assertEquals(reasons.mkString("\n"), why)
    val (j2, _) = ErpV7Kit.recall(fx, text).fold(e => fail(e), identity)
    assertEquals(ujson.write(j2), ujson.write(j))
  }

  test(
    "candidate-recall: batch reasons are not part of it; a valid run gives a VALID library report; the retired command refuses it with and without the former flag"
  ) {
    for (extra <- Seq(Vector.empty[String], Vector("--allow-invalid-held-out"))) {
      val out = fresh("cr-v")
      assertRetired(
        "candidate-recall",
        ErpV7Kit.retired("candidate-recall", recallArgs(s0.run, out, extra)),
        Some(out)
      )
    }
    val (j, reasons) =
      ErpV7Kit.recall(fx, Some(read(s0.run.resolve("manifest.json")))).fold(e => fail(e), identity)
    assertEquals(reasons, Vector.empty[String])
    assertEquals(j("status").str, "VALID")
    assert(!ujson.write(j).contains("batchManifest"), "candidate-recall reports a batch")
    // P13B-A3d (round 5a finding 5): positive control: the same search finds the batch binding
    // in a batch-bearing library EVALUATION report of the same run
    val withBatch =
      ErpV7Kit.lib(fx, s0.run, batch = Some(batchText(sha(s0.queueText)))).fold(fail(_), identity)
    assert(
      ErpV7Kit.reportText(withBatch).contains("batchManifest"),
      "positive control: the search finds no batchManifest key in a batch-bearing evaluation report"
    )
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
    // returns false: passesGate requires heldOutValid to be the JSON boolean true, so a string
    // value fails closed. The test below asserts no wrong-typed value passes.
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
    "passesGate on real output (library report of the /7 fixture): tampering a VALID report (status, heldOutValid, reasons) makes it fail; the pristine one passes"
  ) {
    val o = libOf(scenario(Set.empty))
    val r = ujson.read(o.files(EvaluationTool.ReportFile))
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
  private lazy val spl = s0.split6.toString
  private lazy val r2 = fx.s.rule2.toString
  private lazy val frz = fx.frozen.toString
  private lazy val appr = fx.s.approval.toString

  private def viaCli(a: Vector[String]): (Int, String) = captured(TestSupport.cli(a))
  private def viaV7(a: Vector[String]): (Int, String) = ErpV7Kit.v7(fx, a)

  private final case class Cmd(
      name: String,
      args: Vector[String],
      product: Path,
      run: Vector[String] => (Int, String)
  )

  /** Full valid argument vectors (sub-command first), with the file/dir each writes and the entry
    * point it runs through (the /7 commands through the TEST-ONLY entry of the fixture's root).
    */
  private def validCommands(out: Path): Seq[Cmd] = {
    Files.createDirectories(out)
    Seq(
      Cmd(
        "validate-labels",
        Vector("validate-labels", "--queue", q, "--labels", lab),
        out.resolve("never"),
        viaCli
      ),
      Cmd(
        "check-split",
        Vector("check-split", "--queue", q, "--labels", lab, "--manifest", spl),
        out.resolve("never"),
        viaCli
      ),
      Cmd(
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
        out.resolve("TEST-ONLY-s.json"),
        viaCli
      ),
      Cmd(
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
        out.resolve("fb"),
        viaCli
      ),
      Cmd(
        "check-split-v7",
        Vector(
          "check-split-v7",
          "--queue",
          q,
          "--labels",
          lab,
          "--rule2-labels",
          r2,
          "--manifest",
          frz,
          "--approval-record",
          appr
        ),
        out.resolve("never"),
        viaV7
      ),
      Cmd(
        "evaluate-held-out",
        ehoArgs(fx, s0.run, out.resolve("ev")),
        out.resolve("ev"),
        viaV7
      )
    )
  }

  /** The command lines of the retired commands, each with its out-dir. */
  private def retiredLines(out: Path): Seq[(String, Vector[String], Path)] = Seq(
    (
      "evaluate",
      Vector(
        "evaluate",
        "--queue",
        q,
        "--labels",
        lab,
        "--split-manifest",
        frz,
        "--run-dir",
        s0.run.toString,
        "--out-dir",
        out.resolve("ev-retired").toString
      ),
      out.resolve("ev-retired")
    ),
    (
      "candidate-recall",
      "candidate-recall" +: recallArgs(s0.run, out.resolve("cr-retired")),
      out.resolve("cr-retired")
    )
  )

  /** Every variant of a retired command line is its refusal: exit 1, never a usage error, nothing
    * written (D-C (b): the retired commands parse no flag).
    */
  private def assertRetiredVariants(out: Path, variants: Vector[String] => Seq[Vector[String]]) =
    for ((name, args, product) <- retiredLines(out); v <- variants(args)) {
      assertRetired(name, viaCli(v))
      assert(!Files.exists(product), s"retired $name wrote $product for $v")
    }

  test("fixture: every full valid command line succeeds (exit 0) before it is made invalid") {
    val out = fresh("strict-base")
    for (c <- validCommands(out)) {
      val (code, t) = c.run(c.args)
      assertEquals(code, 0, s"${c.name}: $t")
    }
    // and the retired commands refuse even their full lines
    assertRetiredVariants(out, a => Seq(a))
  }

  test(
    "every review command: a stray positional argument is exit 2 and writes nothing (valid line + 'stray'); the retired commands are exit 1"
  ) {
    val before = cwdListing
    val out = fresh("strict-stray")
    def strays(args: Vector[String]) =
      Seq(args :+ "stray", args.patch(1, Vector("stray"), 0), args :+ "extra.json")
    for (c <- validCommands(out)) {
      for (stray <- strays(c.args)) {
        val (code, t) = c.run(stray)
        assertEquals(code, 2, s"${c.name} $stray: $t")
        assert(t.contains("usage error") || t.contains("unexpected"), t)
      }
      assert(!Files.exists(c.product), s"${c.name} wrote ${c.product}")
    }
    assertRetiredVariants(out, strays)
    assertNoNewFilesInCwd(before)
  }

  test(
    "every review command: --flag=value form is an unknown argument (exit 2), nothing written; the retired commands are exit 1"
  ) {
    val before = cwdListing
    val out = fresh("strict-eq")
    def eqForm(args: Vector[String]) = {
      val i = args.indexWhere(_.startsWith("--"))
      Seq(args.patch(i, Vector(args(i) + "=" + args(i + 1)), 2))
    }
    for (c <- validCommands(out)) {
      val eq = eqForm(c.args).head
      val (code, t) = c.run(eq)
      assertEquals(code, 2, s"${c.name} ${eq.mkString(" ")}: $t")
      assert(!Files.exists(c.product), s"${c.name} wrote ${c.product}")
    }
    assertRetiredVariants(out, eqForm)
    assertNoNewFilesInCwd(before)
  }

  test(
    "every review command: an unknown flag (with or without value) is exit 2, nothing written; the retired commands are exit 1"
  ) {
    val before = cwdListing
    val out = fresh("strict-unknown")
    def unknown(args: Vector[String]) = Seq(
      args :+ "--bogus",
      args ++ Vector("--bogus", "1"),
      args ++ Vector("-q", "x"),
      args ++ Vector("--QUEUE", q)
    )
    for (c <- validCommands(out)) {
      for (u <- unknown(c.args)) {
        val (code, t) = c.run(u)
        assertEquals(code, 2, s"${c.name} $u: $t")
      }
      assert(!Files.exists(c.product))
    }
    assertRetiredVariants(out, unknown)
    assertNoNewFilesInCwd(before)
  }

  test(
    "every review command: each value flag given without a value (before another flag, or last) is exit 2; the retired commands are exit 1"
  ) {
    val before = cwdListing
    val out = fresh("strict-valueless")
    def valueless(args: Vector[String]) =
      args.indices.filter(i => args(i).startsWith("--")).map(i => args.patch(i + 1, Nil, 1)) :+
        args.dropRight(1)
    for (c <- validCommands(out)) {
      for (dropped <- valueless(c.args)) {
        val (code, t) = c.run(dropped)
        assertEquals(code, 2, s"${c.name} $dropped: $t")
      }
      assert(!Files.exists(c.product))
    }
    assertRetiredVariants(out, valueless)
    assertNoNewFilesInCwd(before)
  }

  test(
    "a value that itself starts with '--' is refused (exit 2); a value starting with a single '-' is just a value (input error, clean exit)"
  ) {
    assertEquals(
      captured(TestSupport.cli(Vector("validate-labels", "--queue", "--labels", "x")))._1,
      2
    )
    val out = fresh("dash")
    val args = ehoArgs(fx, s0.run, out)
    val qi = args.indexOf("--queue")
    // single-dash value: read literally as a path (unreadable INPUT, exit 2), not parsed as a flag
    val (c, t) = viaV7(args.patch(qi + 1, Vector("-nope.jsonl"), 1))
    assertEquals(c, 2, t)
    assert(t.contains("evaluate-held-out: --queue: cannot read -nope.jsonl"), t)
    assert(!Files.exists(out))
    // '--queue-is-fine' starts with '--' -> valueless --queue
    val (c2, t2) = viaV7(args.patch(qi + 1, Vector("--queue-is-fine"), 1))
    assertEquals(c2, 2, t2)
    assert(t2.contains("usage error"), t2)
    assert(!Files.exists(out))
  }

  test(
    "an empty-string value is a value (clean nonzero, never a silent default) for every input flag of evaluate-held-out; the retired candidate-recall refuses it"
  ) {
    for (flag <- Seq("--queue", "--labels", "--rule2-labels", "--split-manifest", "--run-dir")) {
      val out = fresh("empty")
      val args = ehoArgs(fx, s0.run, out)
      val (c, t) = viaV7(args.patch(args.indexOf(flag) + 1, Vector(""), 1))
      // an unreadable input is an input error, exit 2
      assertEquals(c, 2, s"empty $flag: $t")
      // P13B-A3c (A3b RISK 6): an empty --run-dir is now refused by name before any walk
      assert(t.contains(flag), s"empty $flag: $t")
      if (flag == "--run-dir") assert(t.contains("--run-dir is empty"), t)
      assert(!Files.exists(out))
    }
    // the approval record is the human gate, not an input file: an empty path is not the
    // canonical record, a refusal (exit 1), never a default
    val out = fresh("empty-approval")
    val args = ehoArgs(fx, s0.run, out)
    val (ca, ta) = viaV7(args.patch(args.indexOf("--approval-record") + 1, Vector(""), 1))
    assertEquals(ca, 1, ta)
    assert(ta.contains("approval record"), ta)
    assert(!Files.exists(out))
    val outR = fresh("empty-cr")
    val ra = recallArgs(s0.run, outR)
    assertRetired(
      "candidate-recall",
      ErpV7Kit.retired("candidate-recall", ra.patch(1, Vector(""), 1)),
      Some(outR)
    )
  }

  test(
    "repeated flags: the later occurrence replaces the earlier one (documented), for evaluate-held-out"
  ) {
    val o1 = fresh("rep-first"); val o2 = fresh("rep-last")
    val (ce, te) = viaV7(ehoArgs(fx, s0.run, o1) ++ Vector("--out-dir", o2.toString))
    assertEquals(ce, 0, te)
    assert(!Files.exists(o1), "the replaced --out-dir was created")
    assert(Files.exists(o2.resolve(SplitV7Cli.ReportFile)))
    // bad first, good last -> good; good first, bad last -> bad
    val o3 = fresh("rep-q-good-last")
    assertEquals(
      viaV7(
        Vector("evaluate-held-out", "--queue", "/nonexistent/q.jsonl") ++ ehoArgs(
          fx,
          s0.run,
          o3
        ).tail
      )._1,
      0
    )
    val o4 = fresh("rep-q-bad-last")
    assertEquals(viaV7(ehoArgs(fx, s0.run, o4) ++ Vector("--queue", "/nonexistent/q.jsonl"))._1, 2)
    assert(!Files.exists(o4))
  }

  test(
    "the boolean-flag rules on the shared parser: a repeated boolean flag is harmless, a value after it or the '=' form is an error; evaluate-held-out has no boolean flag (every form of the former --allow-invalid-held-out is exit 2, nothing written)"
  ) {
    // P13B-A3a: no /7 command has a boolean flag (the only one went with the retired evaluate);
    // the rule stays on the parser the review commands share, and on `queue` and ResolveCli below
    val b = Set("--allow-invalid-held-out")
    assertEquals(
      CliArgs.parse(Vector("--allow-invalid-held-out", "--allow-invalid-held-out"), Set.empty, b),
      Right(Map("--allow-invalid-held-out" -> "true"))
    )
    assert(CliArgs.parse(Vector("--allow-invalid-held-out", "true"), Set.empty, b).isLeft)
    assert(CliArgs.parse(Vector("--allow-invalid-held-out=true"), Set.empty, b).isLeft)
    val sc = scenario(Set(HashWrong))
    for (
      extra <- Seq(
        Vector("--allow-invalid-held-out", "--allow-invalid-held-out"),
        Vector("--allow-invalid-held-out", "true"),
        Vector("--allow-invalid-held-out=true")
      )
    ) {
      val o = fresh("flag")
      val (c, t) = viaV7(ehoArgs(fx, sc.run, o) ++ extra)
      assertEquals(c, 2, s"$extra: $t")
      assert(!Files.exists(o))
    }
  }

  test(
    "candidate-recall: stray, unknown, '=' form, valueless flags and the unmodified line are all its refusal (exit 1, nothing written)"
  ) {
    val out = fresh("cr-strict")
    // the former full line without --run-dir (recallArgs ends with --run-dir R --out-dir O)
    val base = Vector("candidate-recall") ++ recallArgs(s0.run, out).dropRight(4) ++
      Vector("--out-dir", out.toString)
    for (
      v <- Seq(
        base :+ "stray",
        base ++ Vector("--bogus", "1"),
        base.patch(1, Vector("--queue=" + q), 2),
        base :+ "--run-dir",
        base ++ Vector("--allow-invalid-held-out", "x"),
        base :+ "--allow-invalid-held-out=1",
        base
      )
    ) assertRetired("candidate-recall", viaCli(v), Some(out))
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
    "evaluate-held-out, check-split, check-split-v7 and ResolveCli handle a missing input file cleanly (all exit 2, no exception); the retired commands are exit 1"
  ) {
    val outs = (1 to 3).map(i => fresh(s"missing-$i"))
    def patched(out: Path, flag: String) = {
      val a = ehoArgs(fx, s0.run, out)
      a.patch(a.indexOf(flag) + 1, Vector(missing), 1)
    }
    val cases: Seq[(Vector[String], Vector[String] => (Int, String))] = Seq(
      patched(outs(0), "--queue") -> viaV7,
      patched(outs(1), "--run-dir") -> viaV7,
      patched(outs(2), "--split-manifest") -> viaV7,
      Vector("check-split", "--queue", q, "--labels", lab, "--manifest", missing) -> viaCli,
      Vector(
        "check-split-v7",
        "--queue",
        q,
        "--labels",
        lab,
        "--rule2-labels",
        r2,
        "--manifest",
        missing,
        "--approval-record",
        appr
      ) -> viaV7
    )
    for ((a, run) <- cases) {
      val r = Try(run(a))
      assert(r.isSuccess, s"uncaught ${r.failed.toOption} for $a")
      assertEquals(r.get._1, 2, s"exit for $a: ${r.get._2.take(200)}")
    }
    outs.foreach(o => assert(!Files.exists(o)))
    val outR = fresh("missing-cr")
    val ra = recallArgs(s0.run, outR)
    assertRetired(
      "candidate-recall",
      ErpV7Kit.retired("candidate-recall", ra.patch(ra.indexOf("--works") + 1, Vector(missing), 1)),
      Some(outR)
    )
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
  //
  // P13B-A3b: the manifest is the FROZEN /7 manifest of the fixture. Each tampered copy is driven
  // through evaluate-held-out and check-split-v7 (exit 1, clean, nothing written) and through the
  // library gate `StratifiedSplit.verifiedFrozen` (the only way to the `VerifiedSplit` that
  // `EvaluationTool.prepare` and `CandidateRecallTool.report` need: Left). The retired
  // candidate-recall refuses each one too.

  private final case class Res(code: Int, text: String, wrote: Boolean)

  private def runEvaluate(split: Path): Try[Res] = {
    val out = fresh("rh-eval")
    Try(eho(fx.copy(s = fx.s.copy(frozen = split)), s0.run, out)).map((c, t) =>
      Res(c, t, snapshot(out).nonEmpty || Files.exists(out))
    )
  }
  private def runCheck(split: Path): Try[Res] =
    Try(
      viaV7(
        Vector(
          "check-split-v7",
          "--queue",
          q,
          "--labels",
          lab,
          "--rule2-labels",
          r2,
          "--manifest",
          split.toString,
          "--approval-record",
          appr
        )
      )
    ).map((c, t) => Res(c, t, false))

  /** The library gate: the tampered manifest cannot become a VerifiedSplit. It is driven through
    * the module's TEST-ONLY `V7TestFixtures.verifiedOf` (`StratifiedSplit.verifiedFrozen` with the
    * fixture's labels, rule-2 labels, queue and TEST-ONLY approval record), which reports a refusal
    * as `sys.error` with the problems. A text that is not JSON cannot even be given to it.
    */
  private def runLibraryGate(split: Path): Try[Res] =
    Try(ujson.read(read(split))) match {
      case scala.util.Failure(_) =>
        scala.util.Success(Res(1, "not JSON: cannot be given to verifiedFrozen", false))
      case scala.util.Success(_) =>
        Try(V7TestFixtures.verifiedOf(fx.s.copy(frozen = split))) match {
          case scala.util.Success(_) => scala.util.Success(Res(0, "", false))
          case scala.util.Failure(e) if e.getClass == classOf[RuntimeException] =>
            scala.util.Success(Res(1, e.getMessage, false))
          case scala.util.Failure(e) => scala.util.Failure(e)
        }
    }

  private def runRecall(split: Path): Try[Res] = {
    val out = fresh("rh-cr")
    val ra = recallArgs(s0.run, out)
    Try(
      ErpV7Kit.retired(
        "candidate-recall",
        ra.patch(ra.indexOf("--split-manifest") + 1, Vector(split.toString), 1)
      )
    )
      .map((c, t) => Res(c, t, Files.exists(out)))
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

  /** evaluate-held-out, the library gate and the retired candidate-recall refuse cleanly;
    * check-split-v7 is asserted separately where the case needs it (D3).
    */
  private def assertEvalAndRecallRefuse(name: String, split: Path): Unit = {
    assertCleanRefusal(name, "evaluate-held-out", runEvaluate(split))
    assertCleanRefusal(name, "library gate", runLibraryGate(split))
    val cr = runRecall(split)
    assert(cr.isSuccess, s"$name: candidate-recall threw")
    assertRetired("candidate-recall", (cr.get.code, cr.get.text))
    assert(!cr.get.wrote, s"$name: candidate-recall wrote output")
  }

  private def assertAllThreeRefuse(name: String, split: Path): Unit = {
    assertEvalAndRecallRefuse(name, split)
    assertCleanRefusal(name, "check-split-v7", runCheck(split))
  }

  private val wrongTypes: Seq[(String, ujson.Value)] = Seq(
    "number" -> ujson.Num(5),
    "string" -> ujson.Str("x"),
    "null" -> ujson.Null,
    "bool" -> ujson.True,
    "array" -> ujson.Arr(1),
    "object" -> ujson.Obj("a" -> 1)
  )

  private def origOf(field: String) = fx.manifest(field)

  /** A copy of the frozen /7 manifest with `f` applied and the manifest hash recomputed
    * (`StratifiedSplit.withHash`), so only the edited value (not the hash) can be the problem.
    */
  private def rehashed(name: String, from: Path = fx.frozen)(f: ujson.Obj => Unit): Path = {
    val m = ujson.read(read(from)).asInstanceOf[ujson.Obj]
    f(m)
    val p = fresh(name)
    Files.writeString(p, StratifiedSplit.render(V7TestFixtures.rehash(m)))
    p
  }

  /** A copy with `manifestSha256` itself replaced (no re-hash: that would overwrite it). */
  private def withManifestSha(name: String, v: ujson.Value): Path = {
    val m = ujson.read(read(fx.frozen)).asInstanceOf[ujson.Obj]
    m("manifestSha256") = v
    val p = fresh(name)
    Files.writeString(p, ujson.write(m, indent = 2) + "\n")
    p
  }

  for (
    field <- Seq(
      "seed",
      "calibrationPercent",
      "heldOutPercent",
      "algorithm",
      "assignments",
      "queueSha256",
      "labelsSha256",
      "rule2LabelsSha256",
      "status",
      "freeze",
      "manifestSha256"
    )
  ) {
    test(
      s"re-hashed /7 split with wrong-typed '$field' is a clean exit 1 in evaluate-held-out AND check-split-v7, is refused by the library gate, and the retired candidate-recall refuses it (never an exception)"
    ) {
      for ((tn, v) <- wrongTypes if v != origOf(field)) {
        val p =
          if (field == "manifestSha256") withManifestSha(s"rh-$field-$tn", v)
          else rehashed(s"rh-$field-$tn")(o => o(field) = v)
        assertAllThreeRefuse(s"$field as $tn", p)
      }
    }
  }

  test(
    "re-hashed /7 split missing seed / calibrationPercent / assignments / queueSha256 / labelsSha256 / rule2LabelsSha256 / freeze is a clean exit 1 in all commands and refused by the library gate"
  ) {
    for (
      field <- Seq(
        "seed",
        "calibrationPercent",
        "assignments",
        "queueSha256",
        "labelsSha256",
        "rule2LabelsSha256",
        "freeze"
      )
    )
      assertAllThreeRefuse(
        s"missing $field",
        rehashed(s"rh-missing-$field")(o => { o.value.remove(field); () })
      )
  }

  test(
    "re-hashed /7 split with a non-string / missing splitVersion is a clean exit 1 in evaluate-held-out and refused by the library gate"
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
    "check-split-v7 refuses a re-hashed /7 split with a non-string / missing splitVersion, like evaluate-held-out does (D3)"
  ) {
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
    "re-hashed /7 split with a wrong-typed or missing assignment.task is a clean exit 1 in evaluate-held-out and refused by the library gate"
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
    "check-split-v7 refuses a re-hashed /7 split whose assignment.task is wrong-typed or missing, like evaluate-held-out does (D3)"
  ) {
    val bad = for {
      (tn, v) <- wrongTypes
      r = runCheck(rehashed(s"rh-atc-$tn")(o => o("assignments").arr.head.obj("task") = v))
      if r.isFailure || r.get.code == 0
    } yield tn
    assertEquals(bad.toVector, Vector.empty[String])
  }

  test(
    "re-hashed /7 split with a wrong-typed / missing field of an assignment (pairId, split, label, componentKey, source, stratum, leakFree) or a non-object assignment is a clean exit 1 in all commands"
  ) {
    val keys = origOf("assignments").arr.head.obj.keys.toVector.filterNot(_ == "task")
    assertEquals(
      keys.toSet,
      Set("pairId", "split", "label", "source", "stratum", "componentKey", "leakFree")
    )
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
    "re-hashed /7 split with calibrationPercent / heldOutPercent -1, 0, 100, 101, 1e30 or a dropped / invented assignment is a clean exit 1 in all commands"
  ) {
    for (
      v <- Seq[Double](-1, 0, 100, 101, 1e30); field <- Seq("calibrationPercent", "heldOutPercent")
    )
      assertAllThreeRefuse(
        s"$field=$v",
        rehashed("rh-pct")(_(field) = v)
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
    "a split manifest that is not a JSON object (array, string, number, empty, null, truncated) is a clean exit 1 in all commands"
  ) {
    for (
      (n, text) <- Seq(
        "array" -> "[]",
        "string" -> "\"x\"",
        "number" -> "5",
        "empty" -> "",
        "null" -> "null",
        "truncated" -> read(fx.frozen).take(200)
      )
    ) {
      val p = fresh("rh-root")
      Files.writeString(p, text)
      assertAllThreeRefuse(s"root $n", p)
    }
  }

  test(
    "evaluate-held-out refuses a re-hashed /7 split with a DUPLICATED assignment entry instead of double counting it (D4)"
  ) {
    val dup = rehashed("rh-dup")(o => o("assignments").arr.append(o("assignments").arr.head))
    val r = runEvaluate(dup)
    assert(r.isSuccess)
    assertEquals(r.get.code, 1, "duplicated assignment accepted: " + r.get.text.take(200))
    assert(r.get.text.contains("duplicated assignments"), r.get.text.take(300))
    assertNotEquals(runCheck(dup).get.code, 0, "check-split-v7 verified a duplicated assignment")
    assertEquals(runLibraryGate(dup).get.code, 1, "the library gate verified a duplicate")
  }

  test(
    "DECISION MADE (D5) on /7: calibrationPercent 60.5 is rejected (exit 1) by evaluate-held-out and check-split-v7; an unknown splitVersion \"x\" is refused (exit 1) by both and by the library gate, naming splitVersion"
  ) {
    val frac = rehashed("rh-pct605")(_("calibrationPercent") = 60.5)
    assertEquals(runEvaluate(frac).get.code, 1)
    assertEquals(runCheck(frac).get.code, 1)
    assertEquals(runLibraryGate(frac).get.code, 1)
    val sv = rehashed("rh-sv-x")(_("splitVersion") = "x")
    val expected = s"split manifest splitVersion is not $Split7"
    val svEval = runEvaluate(sv).get
    assertEquals(svEval.code, 1, svEval.text)
    assert(svEval.text.contains(expected), svEval.text)
    val svCheck = runCheck(sv).get
    assertEquals(svCheck.code, 1, svCheck.text)
    assert(svCheck.text.contains(expected), svCheck.text)
    val svLib = runLibraryGate(sv).get
    assertEquals(svLib.code, 1, svLib.text)
    assert(svLib.text.contains(expected), svLib.text)
  }

  test(
    "the unmodified /7 split manifest, and a re-hashed identical copy, pass evaluate-held-out, check-split-v7 and the library gate (control for the wrong-typed cases); the retired candidate-recall refuses even them"
  ) {
    for (split <- Seq(fx.frozen, rehashed("rh-same")(_ => ()))) {
      assertEquals(runEvaluate(split).get.code, 0)
      assertEquals(runCheck(split).get.code, 0)
      assertEquals(runLibraryGate(split).get.code, 0)
      // P13B-A3d (round 5a finding 6): also "nothing written", as in assertEvalAndRecallRefuse
      val cr = runRecall(split).get
      assertRetired("candidate-recall", (cr.code, cr.text))
      assert(!cr.wrote, s"candidate-recall wrote output for $split")
    }
  }

  // ---- P5-WO-21 on /7: the split design, malformed run manifests, gate without a run, input matrix ---------

  /** A FROZEN /7 manifest built by the production writer for the same queue, labels and rule-2
    * labels, but with the assignments RECOMPUTED by `StratifiedSplit.assign` for the given seed
    * (and the `seed` field set to it), then frozen with the fixture's own freeze record: the
    * manifest hash is therefore genuine for its content. (`/7` has no calibration-percent
    * parameter: the percentages are design constants, so a different percentage is covered by the
    * re-hashed cases above.)
    */
  private def recomputedSplit(name: String, seed: String): Path = {
    val queue = QueueIO.read(s0.queueText).fold(e => sys.error(e.mkString), identity)
    val taskOf = queue.map(e => e.pairId -> e.task).toMap
    // the TEST-ONLY label rows as Label values (the rows are all complete; the control test below
    // shows the recomputation with the design seed reproduces the frozen manifest exactly)
    def labels(p: Path) = V7TestFixtures
      .rowsOf(read(p))
      .map(r =>
        Label(r(0), taskOf(r(0)), LabelValue.valueOf(r(1)), r(2), Instant.parse(r(3)), r(4), r(5))
      )
    val rule2 = labels(fx.s.rule2)
    val ps =
      StratifiedSplit.labelled(labels(s0.labels), queue, rule2).fold(e => sys.error(e), identity)
    val orig = fx.manifest
    def in(k: String) =
      StratifiedSplit.InputFile(orig("inputs")(k)("path").str, orig("inputs")(k)("sha256").str)
    val body = StratifiedSplit.dryRunBody(
      StratifiedSplit.assign(ps, seed),
      StratifiedSplit.InputFiles(in("queue"), in("labels"), in("rule2Labels")),
      rule2.size
    )
    body("seed") = seed
    val f = orig("freeze")
    val frozen = StratifiedSplit.frozenFromDryRun(
      StratifiedSplit.withHash(body),
      f("dryRunManifestSha256").str,
      f("approvalRecordPath").str,
      f("approvalRecordSha256").str,
      f("codeLocationRelativeToRoot").str,
      f("repositoryRootAnchor").str
    )
    val p = fresh(name)
    Files.writeString(p, StratifiedSplit.render(frozen))
    p
  }

  test(
    "control: a /7 manifest recomputed with the design seed equals the frozen manifest and verifies in every command"
  ) {
    val p = recomputedSplit("rc-genuine", StratifiedSplit.Seed)
    assertEquals(ujson.read(read(p)), fx.manifest, "the recomputation is not the production writer")
    assertEquals(runCheck(p).get.code, 0)
    assertEquals(runEvaluate(p).get.code, 0)
    assertEquals(runLibraryGate(p).get.code, 0)
  }

  /** Every object key anywhere in `v`. */
  private def keysOf(v: ujson.Value): Iterator[String] = v match {
    case o: ujson.Obj => o.value.iterator.flatMap((k, x) => Iterator(k) ++ keysOf(x))
    case a: ujson.Arr => a.value.iterator.flatMap(keysOf)
    case _            => Iterator.empty
  }

  /** The three forms of a temporary path (as created, absolute normalized, real). */
  private def pathForms(p: Path): Set[String] =
    Set(p.toString, p.toAbsolutePath.normalize.toString, p.toRealPath().toString)

  // P13B-A3d (P13B-A3c H2; review round 5a finding 1): the freeze record names no root.
  test(
    "P13B-A3d: a TEST-ONLY frozen /7 manifest (the fixture and its recomputation) has no repositoryRoot field anywhere and names no path of its temporary approval root; it records the TEST-ONLY anchor and code location"
  ) {
    val root = fx.s.approvalRoot
    val rootForms = pathForms(root)
    for (p <- Seq(fx.frozen, recomputedSplit("rc-noroot", StratifiedSplit.Seed))) {
      val text = read(p)
      val j = ujson.read(text)
      val keys = keysOf(j).toSet
      assert(!keys.contains("repositoryRoot"), s"$p: a repositoryRoot field: $keys")
      // positive control for the key walk: it does see the freeze record's own keys
      assert(keys.contains("repositoryRootAnchor") && keys.contains("codeLocationRelativeToRoot"))
      val f = j("freeze")
      assertEquals(f("repositoryRootAnchor").str, StratifiedSplit.ApprovalRoot.TestAnchor)
      assertEquals(
        f("codeLocationRelativeToRoot").str,
        StratifiedSplit.ApprovalRoot.TestCodeLocation
      )
      for (form <- rootForms)
        assert(!text.contains(form), s"$p names the temporary approval root $form")
      // the approval record path is recorded relative to that root and names the fixture record
      val rec = f("approvalRecordPath").str
      assert(!rec.startsWith("/") && !rec.split('/').contains(".."), rec)
      assertEquals(root.resolve(rec).toRealPath(), fx.s.approval.toRealPath())
      // positive control for the path search: inputs outside the approval root (the queue in the
      // fixture's own temporary directory) ARE recorded with an absolute temporary path, and the
      // same search finds it in the same text
      assert(
        pathForms(fx.root).exists(text.contains),
        s"positive control: no form of ${fx.root} in $p, so the absence check would prove nothing"
      )
    }
  }

  test(
    "a /7 split recomputed for another seed (genuine hash) is exit 1 and writes nothing in check-split-v7 and evaluate-held-out, and the library gate refuses it"
  ) {
    for (
      (n, seed) <- Seq(
        "other-seed" -> "scholarchain-er-split-seed/v1",
        "empty-seed" -> "",
        "x-seed" -> "x"
      )
    ) {
      val p = recomputedSplit(s"rc-$n", seed)
      assertAllThreeRefuse(n, p)
      assert(runEvaluate(p).get.text.contains("seed"), n)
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
    Try(eho(fx, run, out)).map((c, t) => Res(c, t, Files.exists(out)))
  }

  /** Library outcome of an evaluation over `run`: refused (`prepare` Left) or not valid. */
  private def libRefuses(run: Path): Boolean =
    ErpV7Kit.lib(fx, run).fold(_ => true, o => !o.valid)

  /** Library outcome of a candidate-recall report over `run`'s manifest: refused or with reasons.
    */
  private def recallRefuses(run: Path): Boolean =
    ErpV7Kit
      .recall(fx, Some(read(run.resolve("manifest.json"))))
      .fold(_ => true, (_, reasons) => reasons.nonEmpty)

  private lazy val origRunManifest = read(s0.run.resolve("manifest.json"))

  test(
    "a malformed run manifest.json is a clean exit 1 with nothing written for evaluate-held-out, and refused or INVALID in the library evaluation and candidate-recall report"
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
    for ((n, run) <- runs) {
      val r = evalOnRun(run)
      if (r.isFailure) bad += s"evaluate-held-out/$n threw ${r.failed.toOption}"
      else {
        val x = r.get
        if (x.code != 1) bad += s"evaluate-held-out/$n exit ${x.code}: ${x.text.take(120)}"
        if (x.text.contains("\n\tat ")) bad += s"evaluate-held-out/$n printed a stack trace"
        if (x.wrote) bad += s"evaluate-held-out/$n created the output directory"
      }
      Try(libRefuses(run)) match {
        case scala.util.Success(true)  => ()
        case scala.util.Success(false) => bad += s"library evaluation/$n accepted it"
        case scala.util.Failure(e)     => bad += s"library evaluation/$n threw $e"
      }
      Try(recallRefuses(run)) match {
        case scala.util.Success(true)  => ()
        case scala.util.Success(false) => bad += s"candidate-recall report/$n accepted it"
        case scala.util.Failure(e)     => bad += s"candidate-recall report/$n threw $e"
      }
    }
    assertEquals(bad.result(), Vector.empty[String])
  }

  test(
    "a run manifest whose labelsRead is not the boolean false is refused by evaluate-held-out (exit 1, nothing written) and by the candidate-recall library"
  ) {
    val bad = Vector.newBuilder[String]
    for (
      (n, f) <- Seq[(String, ujson.Obj => Unit)](
        "string" -> (o => o("labelsRead") = "false"),
        "true" -> (o => o("labelsRead") = true),
        "number" -> (o => o("labelsRead") = 0),
        "null" -> (o => o("labelsRead") = ujson.Null)
      )
    ) {
      val e = evalOnRun(runWithEdit(f)).get
      assertEquals(e.code, 1, s"evaluate-held-out labelsRead $n: ${e.text}")
      assert(e.text.contains("labels were read"), e.text)
      assert(!e.wrote)
      val r = ErpV7Kit.recall(fx, Some(read(runWithEdit(f).resolve("manifest.json"))))
      if (!r.left.toOption.exists(_.contains("labels were read")))
        bad += s"candidate-recall labelsRead $n: $r"
    }
    assertEquals(bad.result(), Vector.empty[String])
  }

  test("control: an unmodified copy of the run manifest still evaluates (exit 0; library VALID)") {
    val run = runWithManifest(origRunManifest)
    assertEquals(evalOnRun(run).get.code, 0)
    assert(!libRefuses(run))
    assert(!recallRefuses(run))
  }

  test(
    "a run directory without manifest.json is exit 2 for evaluate-held-out and writes nothing; the library cannot read its manifest"
  ) {
    val to = fresh("nomanifest")
    copyDir(s0.run, to)
    Files.delete(to.resolve("manifest.json"))
    val e = evalOnRun(to).get
    assertEquals(e.code, 2, e.text.take(200))
    assert(e.text.contains("has no manifest.json"), e.text)
    assert(!e.wrote)
    assert(EvaluateCli.runManifest(to).isLeft)
  }

  test(
    "a regular file given as --run-dir is exit 2 for evaluate-held-out and writes nothing; the library cannot read it"
  ) {
    val f = fresh("runfile")
    Files.writeString(f, "not a directory")
    val e = evalOnRun(f).get
    assertEquals(e.code, 2, e.text.take(200))
    assert(!e.wrote)
    assert(EvaluateCli.runManifest(f).isLeft)
  }

  test(
    "a run manifest with labelsRead absent or boolean false is still accepted (evaluate-held-out exit 0; library VALID)"
  ) {
    val bad = Vector.newBuilder[String]
    for (
      (n, f) <- Seq[(String, ujson.Obj => Unit)](
        "absent" -> (o => { o.value.remove("labelsRead"); () }),
        "false" -> (o => o("labelsRead") = false)
      )
    ) {
      val run = runWithEdit(f)
      val e = evalOnRun(run).get
      if (e.code != 0) bad += s"evaluate-held-out labelsRead $n: exit ${e.code}"
      if (libRefuses(run)) bad += s"library evaluation labelsRead $n refused"
      if (recallRefuses(run)) bad += s"candidate-recall report labelsRead $n refused"
    }
    assertEquals(bad.result(), Vector.empty[String])
  }

  // ---- (iii) the gate without a run -------------------------------------------------------------------------

  test(
    "a candidate-recall report made WITHOUT a run never passes the gate; with the run it does (library); the retired command refuses both"
  ) {
    val (rep, _) = ErpV7Kit.recall(fx, None).fold(e => fail(e), identity)
    assertEquals(rep("status").str, CandidateRecallTool.StatusUnbound)
    assert(
      !EvaluationTool.passesGate(rep),
      "report without a run passed the gate: heldOutValid=" + rep.obj.get("heldOutValid")
    )
    assert(!rep.obj.get("heldOutValid").contains(ujson.True), "heldOutValid true without a run")
    val (withRun, _) =
      ErpV7Kit.recall(fx, Some(origRunManifest)).fold(e => fail(e), identity)
    assert(EvaluationTool.passesGate(withRun))
    val out = fresh("cr-norun")
    val ra = recallArgs(s0.run, out)
    assertRetired(
      "candidate-recall",
      ErpV7Kit.retired("candidate-recall", ra.patch(ra.indexOf("--run-dir"), Nil, 2)),
      Some(out)
    )
    assertRetired("candidate-recall", ErpV7Kit.retired("candidate-recall", ra), Some(out))
  }

  // ---- (iv) every INPUT flag: unreadable path is exit 2 -----------------------------------------------------------

  test(
    "an unreadable INPUT path (missing, empty string, directory-for-file) is exit 2 for every input flag of evaluate-held-out (the approval record: exit 1); nothing written; the retired commands are exit 1"
  ) {
    val readFlags = Seq("--queue", "--labels", "--rule2-labels", "--split-manifest", "--run-dir")
    val before = cwdListing
    var n = 0
    for (
      flag <- readFlags :+ "--approval-record";
      bad <- Seq(missing, "") ++ (if (flag == "--run-dir") Nil
                                  else Seq(s0.dir.resolve("q").toString))
    ) {
      val out = fresh("iv")
      val full = ehoArgs(fx, s0.run, out)
      val i = full.indexOf(flag)
      assert(i >= 0, flag)
      val r = Try(viaV7(full.patch(i + 1, Vector(bad), 1)))
      assert(r.isSuccess, s"$flag='$bad' threw ${r.failed.toOption}")
      // the approval record is the human gate: a missing or non-canonical one is a refusal (1)
      val expected = if (flag == "--approval-record") 1 else 2
      assertEquals(r.get._1, expected, s"$flag='$bad': ${r.get._2.take(300)}")
      assert(!Files.exists(out), s"$flag='$bad' created the output directory")
      n += 1
    }
    assertEquals(n, 6 * 3 - 1)
    // the retired commands: every flag given an unreadable path is still their refusal (exit 1)
    val o = fresh("iv-retired")
    assertRetiredVariants(
      o,
      args =>
        for {
          i <- args.indices.filter(i => args(i).startsWith("--") && args(i) != "--out-dir")
          bad <- Seq(missing, "")
        } yield args.patch(i + 1, Vector(bad), 1)
    )
    // control: the unmodified line succeeds
    assertEquals(viaV7(ehoArgs(fx, s0.run, fresh("iv-ok")))._1, 0)
    assertNoNewFilesInCwd(before)
  }
}
