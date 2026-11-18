package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.file.{Files, Path, Paths}
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.core.ResolutionTask

import V7TestFixtures.*

/** P13B-A3c: freeze-record privacy (human decision H2) and the round 4 cleanups. Every label file
  * is a TEST-ONLY synthetic fixture in a temporary directory; no fixture reads the human's approval
  * record or the real labels, and no metric is computed on real held-out labels.
  */
class P13bA3cSpec extends munit.FunSuite {
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  /** Runs `f`, returning its result, stdout (Scala `println` writes to Console.out) and stderr. */
  private def withIo[T](f: => T): (T, String, String) = {
    val oldErr = System.err
    val e = new ByteArrayOutputStream()
    val o = new ByteArrayOutputStream()
    System.setErr(new PrintStream(e, true, "UTF-8"))
    try {
      val r = scala.Console.withOut(new PrintStream(o, true, "UTF-8"))(f)
      (r, o.toString("UTF-8"), e.toString("UTF-8"))
    } finally System.setErr(oldErr)
  }

  // ---- H2 (findings 6 and 2) and finding 3: one temporary root holding every input and output ----

  private final case class H2(
      root: Path,
      base: Vector[String],
      rec: Path,
      dry: Path,
      frozen: Path,
      texts: Vector[(String, String)]
  )

  /** A whole /7 sequence through the TEST-ONLY entry in ONE temporary root: dry run, freeze, check,
    * apply-corrections and evaluate-held-out (plain and corrected). Returns every printed text and
    * every written file text.
    */
  private lazy val h2: H2 = {
    val root = Files.createTempDirectory("er-a3c-h2-root")
    val t = Files.createDirectories(root.resolve("TEST-ONLY"))
    val queue = t.resolve("queue.jsonl")
    Files.copy(queuePath, queue)
    val labels = t.resolve("labels.csv")
    Files.writeString(labels, Csv.render(LabelFile.Header +: fileLabelRows))
    val rule2 = t.resolve("rule2.csv")
    Files.writeString(rule2, Csv.render(LabelFile.Header +: fileRule2Rows))
    val base = Vector(
      "--queue",
      queue.toString,
      "--labels",
      labels.toString,
      "--rule2-labels",
      rule2.toString
    )
    val out = root.resolve("out")
    val dry = out.resolve("split-manifest-v7-dry-run.json")
    val texts = Vector.newBuilder[(String, String)]
    def run(name: String, a: Vector[String]): Unit = {
      val (c, o, e) = withIo(v7(a, root))
      assertEquals(c, 0, s"$name: $e")
      texts += s"$name stdout" -> o
      texts += s"$name stderr" -> e
    }
    run("dry-run", Vector("dry-run-split-v7") ++ base ++ Vector("--out", dry.toString))
    val rec = root.resolve(StratifiedSplit.ApprovalRecordPath)
    Files.createDirectories(rec.getParent)
    Files.writeString(rec, approvalText(ujson.read(read(dry))("manifestSha256").str))
    val frozen = out.resolve("split-manifest-v7.json")
    run(
      "freeze",
      Vector("freeze-split-v7") ++ base ++ Vector(
        "--dry-run-manifest",
        dry.toString,
        "--approval-record",
        rec.toString,
        "--out",
        frozen.toString
      )
    )
    run(
      "check",
      Vector("check-split-v7") ++ base ++ Vector(
        "--manifest",
        frozen.toString,
        "--approval-record",
        rec.toString
      )
    )
    // apply-corrections: one HELD_OUT MATCH row corrected; the provenance records paths relative
    // to the anchored root, and evaluate-held-out resolves them against the same root
    val split = StratifiedSplit.splitOf(ujson.read(read(frozen)))
    val r = fileLabelRows.find(x => split.get(x(0)).contains(Split.HELD_OUT) && x(1) == "MATCH").get
    val corr = t.resolve("corrections.csv")
    Files.writeString(
      corr,
      Csv.render(
        LabelCorrections.Header +: Vector(
          Vector(
            r(0),
            r(1),
            "NON_MATCH",
            "ORCID records of the two sides differ",
            "https://orcid.org/TEST-ONLY",
            "2026-11-16",
            Reviewer,
            "HELD_OUT"
          )
        )
      )
    )
    val v2 = out.resolve("labels-v2.csv")
    run(
      "apply-corrections",
      Vector("apply-corrections", "--queue", queue.toString, "--rule2-labels", rule2.toString) ++
        Vector(
          "--approval-record",
          rec.toString,
          "--labels",
          labels.toString,
          "--corrections",
          corr.toString,
          "--split-manifest",
          frozen.toString,
          "--out",
          v2.toString
        )
    )
    val prov = out.resolve("labels-v2.provenance.json")
    val eho = Vector("evaluate-held-out") ++ base ++ Vector(
      "--split-manifest",
      frozen.toString,
      "--approval-record",
      rec.toString,
      "--run-dir",
      runDir.toString
    )
    run("evaluate-held-out", eho ++ Vector("--out-dir", out.resolve("held").toString))
    run(
      "evaluate-held-out corrected",
      eho ++ Vector(
        "--out-dir",
        out.resolve("held-corrected").toString,
        "--corrected-labels",
        v2.toString,
        "--corrections-provenance",
        prov.toString
      )
    )
    val written = Using.resource(Files.walk(out))(
      _.iterator.asScala.filter(Files.isRegularFile(_)).toVector.sorted
    )
    written.foreach(p => texts += s"file ${root.relativize(p)}" -> read(p))
    H2(root, base, rec, dry, frozen, texts.result())
  }

  test(
    "H2: no field of the frozen manifest or held-out report and no line of freeze/check/evaluate-held-out names the temporary root (whole text)"
  ) {
    val forms = Set(
      h2.root.toString,
      h2.root.toAbsolutePath.normalize.toString,
      h2.root.toRealPath().toString
    )
    val repo = TestSupport.root.toRealPath().toString
    assert(h2.texts.exists(_._1.startsWith("file out/held/")), h2.texts.map(_._1).toString)
    for ((name, text) <- h2.texts; f <- forms + repo)
      assert(!text.contains(f), s"$name contains $f:\n${text.take(2000)}")
    // positive controls: the same texts do hold the relative forms
    val f = ujson.read(read(h2.frozen))("freeze")
    assert(!f.obj.contains("repositoryRoot"), f.toString)
    assertEquals(f("repositoryRootAnchor").str, StratifiedSplit.ApprovalRoot.TestAnchor)
    assertEquals(
      f("codeLocationRelativeToRoot").str,
      StratifiedSplit.ApprovalRoot.TestCodeLocation
    )
    val freezeOut = h2.texts.find(_._1 == "freeze stdout").get._2.linesIterator.toVector
    assertEquals(freezeOut.head, "status FROZEN: wrote out/split-manifest-v7.json")
    assertEquals(
      freezeOut(3),
      s"code location ${StratifiedSplit.ApprovalRoot.TestCodeLocation} relative to the repository root (anchor: ${StratifiedSplit.ApprovalRoot.TestAnchor})"
    )
    val checkOut = h2.texts.find(_._1 == "check stdout").get._2
    assert(checkOut.contains("root anchored TEST-ONLY temporary root"), checkOut)
    val ehoOut = h2.texts.find(_._1 == "evaluate-held-out stdout").get._2.linesIterator.toVector
    assertEquals(ehoOut.head, "held-out evaluation written to out/held")
    val rep = ujson.read(read(h2.root.resolve("out/held").resolve(SplitV7Cli.ReportFile)))
    assert(!rep("inputs").obj.contains("repositoryRoot"), rep("inputs").toString)
    assertEquals(
      rep("inputs")("codeLocationRelativeToRoot").str,
      StratifiedSplit.ApprovalRoot.TestCodeLocation
    )
    assertEquals(rep("inputs")("repositoryRootAnchor").str, StratifiedSplit.ApprovalRoot.TestAnchor)
    val md = read(h2.root.resolve("out/held").resolve(SplitV7Cli.ReportMarkdown))
    assert(md.contains("codeLocationRelativeToRoot"), md.take(1200))
  }

  test(
    "finding 3: recorded input and output paths and the provenance chain use the anchored root, not the working directory"
  ) {
    // the dry run records its inputs relative to the anchored (temporary) root
    val m = ujson.read(read(h2.dry))
    assertEquals(m("inputs")("queue")("path").str, "TEST-ONLY/queue.jsonl")
    assertEquals(m("inputs")("labels")("path").str, "TEST-ONLY/labels.csv")
    assertEquals(m("inputs")("rule2Labels")("path").str, "TEST-ONLY/rule2.csv")
    // the provenance records root-relative paths, and the corrected evaluation replayed them
    // (it read TEST-ONLY/corrections.csv against the anchored root)
    val prov = ujson.read(read(h2.root.resolve("out/labels-v2.provenance.json")))
    assertEquals(prov("corrections")("path").str, "TEST-ONLY/corrections.csv")
    assertEquals(prov("inputLabels")("path").str, "TEST-ONLY/labels.csv")
    assertEquals(prov("splitManifest")("path").str, "out/split-manifest-v7.json")
    assertEquals(prov("output")("path").str, "out/labels-v2.csv")
    val corrected =
      ujson.read(read(h2.root.resolve("out/held-corrected").resolve(SplitV7Cli.ReportFile)))
    assertEquals(corrected("inputs")("correctionsReplayed").bool, true)
    assertEquals(corrected("beforeAndAfterCorrections")("correctionsApplied").num.toInt, 1)
  }

  test(
    "finding 3: the review-queue output check compares only the components below the anchored root"
  ) {
    // an anchored root that itself lies below a directory named review-queue
    val root = Files.createDirectories(
      Files.createTempDirectory("er-a3c-rq").resolve("review-queue").resolve("root")
    )
    def calib(out: Path) = withIo(
      v7(
        Vector(
          "calibration-inputs",
          "--queue",
          root.resolve("missing-queue.jsonl").toString,
          "--split-labels",
          root.resolve("missing.csv").toString,
          "--rule2-labels",
          root.resolve("missing.csv").toString,
          "--approval-record",
          root.resolve(StratifiedSplit.ApprovalRecordPath).toString,
          "--labels",
          root.resolve("missing.csv").toString,
          "--split-manifest",
          root.resolve("missing-split.json").toString,
          "--out",
          out.toString
        ),
        root
      )
    )
    // below the root: not a review-queue directory, so the command goes on (and stops at the
    // missing split manifest, an input error)
    val (c1, _, e1) = calib(root.resolve("out/calibration.json"))
    assertEquals(c1, 2, e1)
    assert(!e1.contains("refusing to write inside a review-queue"), e1)
    assert(e1.contains("--split-manifest: cannot read"), e1)
    // a review-queue directory below the anchored root is refused
    val (c2, _, e2) = calib(root.resolve("review-queue/calibration.json"))
    assertEquals(c2, 1, e2)
    assert(e2.contains("refusing to write inside a review-queue directory"), e2)
    assert(!Files.exists(root.resolve("out")) && !Files.exists(root.resolve("review-queue")))
  }

  // ---- finding 4: ambiguous joins are counted and reported ----------------------------------------

  /** The decision lines of a run: (file, line index, sourceRecordId, task). */
  private def decisionLines(run: Path): Vector[(Path, Int, String, String)] =
    Using
      .resource(Files.walk(run.resolve("decisions")))(
        _.iterator.asScala.filter(_.getFileName.toString == "decisions.jsonl").toVector.sorted
      )
      .flatMap { p =>
        read(p).linesIterator.toVector.zipWithIndex.filter(_._1.trim.nonEmpty).map { (l, i) =>
          val j = ujson.read(l)
          (p, i, j("provenance")("sourceRecordId").str, j("task").str)
        }
      }

  test(
    "finding 4: evaluate-held-out counts and lists a pair with two decisions and a pair with a decision of the wrong task (never noDecision)"
  ) {
    val s = setup
    val held = idsIn(s, Split.HELD_OUT)
    val decisive =
      fileLabelRows.filter(r => r(1) != "UNSURE" && held.contains(r(0))).map(r => r(0)).toSet
    val base = decisionLines(runDir)
    val once = base.groupBy(_._3).collect { case (k, Seq(d)) if decisive.contains(k) => k -> d }
    val ids = once.keys.toVector.sorted
    assert(ids.size >= 2, ids.toString)
    val a = ids(0)
    val run = s.dir.resolve("a3c-ambiguous-run")
    copyDir(runDir, run)
    def at(p: Path) = run.resolve(runDir.relativize(p).toString)
    def lines(p: Path) = read(at(p)).linesIterator.toVector
    def write(p: Path, ls: Vector[String]) = Files.writeString(at(p), ls.mkString("", "\n", "\n"))
    // a: the same decision twice
    val (pa, ia, _, _) = once(a)
    write(pa, lines(pa) :+ lines(pa)(ia))
    // b: its own decision removed, and one decision of ANOTHER task joined to it (a copy of the
    // decision of another pair y with its sourceRecordId set to b; y keeps its own decision)
    val b = ids.drop(1).find(id => base.exists(_._4 != once(id)._4)).get
    val (pb, ib, _, tb) = once(b)
    val (py, iy, _, _) = base.find(x => x._4 != tb && x._3 != a && x._3 != b).get
    val jy = ujson.read(lines(py)(iy))
    jy("provenance")("sourceRecordId") = b
    write(pb, lines(pb).patch(ib, Nil, 1))
    write(py, lines(py) :+ ujson.write(jy))
    assert(ResolutionTask.values.map(_.toString).contains(tb), tb)
    def eho(r: Path, name: String) = {
      val out = s.dir.resolve(name)
      val (c, o, e) = withIo(v7(heldOutArgs(s, r, out), s.approvalRoot))
      assertEquals(c, 0, e)
      (
        ujson.read(read(out.resolve(SplitV7Cli.ReportFile))),
        o,
        read(out.resolve(SplitV7Cli.ReportMarkdown))
      )
    }
    val (before, o0, _) = eho(runDir, "a3c-ambiguous-control")
    val (after, o1, md) = eho(run, "a3c-ambiguous")
    // the control run has none
    assert(
      o0.contains("HELD_OUT ambiguous joins: 0 (multipleDecisions 0, wrongTaskDecision 0)"),
      o0
    )
    assertEquals(before("ambiguousJoins")("heldOutPairs").arr.size, 0)
    // the modified run counts and lists both
    assert(
      o1.contains("HELD_OUT ambiguous joins: 2 (multipleDecisions 1, wrongTaskDecision 1)"),
      o1
    )
    val listed =
      after("ambiguousJoins")("heldOutPairs").arr.map(x => x("pairId").str -> x("kind").str)
    assertEquals(
      listed.toVector.sorted,
      Vector(a -> HeldOutReport.MultipleDecisions, b -> HeldOutReport.WrongTaskDecision).sorted
    )
    assertEquals(after("tool").str, HeldOutReport.Version)
    // per cell: the two pairs left the scored set and are under ambiguousJoin, not noDecision
    def sum(r: ujson.Value, f: ujson.Value => Int) =
      Seq("RESEARCHER_IDENTITY", "WORK_RESOLUTION").map(t => f(r("results")("HELD_OUT")(t))).sum
    def nd(c: ujson.Value) =
      c("noDecision")("MATCH").num.toInt + c("noDecision")("NON_MATCH").num.toInt
    def amb(c: ujson.Value) =
      c("ambiguousJoin")("MATCH").num.toInt + c("ambiguousJoin")("NON_MATCH").num.toInt
    assertEquals(sum(after, nd), sum(before, nd))
    assertEquals(sum(before, amb), 0)
    assertEquals(sum(after, amb), 2)
    assertEquals(
      sum(after, _("pairsWithDecision").num.toInt),
      sum(before, _("pairsWithDecision").num.toInt) - 2
    )
    assert(md.contains("## Ambiguous joins"), md.take(400))
    assert(md.contains(s"`$a`") && md.contains(s"`$b`"), md)
    // no CALIBRATION pairId is listed as an ambiguous join
    val cal = idsIn(s, Split.CALIBRATION)
    assert(listed.forall(x => !cal.contains(x._1)))
  }

  // ---- finding 8: the retired stubs read only a bounded regular file ----------------------------

  test(
    "finding 8: the retired evaluate and candidate-recall read --split-manifest only if it is a regular file of at most 16 MiB"
  ) {
    val dir = Files.createTempDirectory("er-a3c-retired")
    val ok = dir.resolve("split.json")
    Files.writeString(ok, """{"splitVersion":"entity-work-grouped-split/6"}""")
    assert(EvaluateCli.retiredManifestText(Vector("--split-manifest", ok.toString)).isDefined)
    // a directory is never read
    assertEquals(EvaluateCli.retiredManifestText(Vector("--split-manifest", dir.toString)), None)
    // the cap, exactly: at the cap read, one byte over not read
    val small = dir.resolve("ten.json")
    Files.writeString(small, "0123456789")
    assert(
      EvaluateCli.retiredManifestText(Vector("--split-manifest", small.toString), 10).isDefined
    )
    assertEquals(
      EvaluateCli.retiredManifestText(Vector("--split-manifest", small.toString), 9),
      None
    )
    assertEquals(EvaluateCli.RetiredManifestMaxBytes, 16L * 1024 * 1024)
    // an oversize file (16 MiB + 1 byte) through both commands: exit 1, the no-readable message
    val big = dir.resolve("big.json")
    Using.resource(Files.newOutputStream(big)) { os =>
      val chunk = Array.fill[Byte](1024 * 1024)('x'.toByte)
      for (_ <- 0 until 16) os.write(chunk)
      os.write('x'.toInt)
    }
    assertEquals(Files.size(big), EvaluateCli.RetiredManifestMaxBytes + 1)
    for (cmd <- Seq("evaluate", "candidate-recall"); p <- Seq(dir, big)) {
      val (c, _, e) = withIo(TestSupport.cli(Vector(cmd, "--split-manifest", p.toString)))
      assertEquals(c, 1, s"$cmd $p: $e")
      assert(e.contains(s"$cmd is retired"), e)
      assert(e.contains("no readable --split-manifest"), e)
      assert(e.contains(s"${EvaluateCli.RetiredManifestMaxBytes} bytes"), e)
    }
    // control: a readable /6 manifest selects the /6 explanation
    val (c0, _, e0) = withIo(TestSupport.cli(Vector("evaluate", "--split-manifest", ok.toString)))
    assertEquals(c0, 1, e0)
    assert(e0.contains("pre-/7 history split"), e0)
    Files.delete(big)
  }

  // ---- test-engineer A3b RISK 4: a supplied batch with another sha than the recorded one --------

  test(
    "A3b RISK 4: BatchBinding.problems marks INVALID a supplied batch whose sha256 is not the batch the split recorded (library)"
  ) {
    val q = "sha256:" + "a" * 64
    val b = BatchBinding.Batch("sha256:" + "b" * 64, Some(q), Set("p1"))
    assertEquals(BatchBinding.problems(b, Some(b.sha256), q), Vector.empty[String])
    val other = BatchBinding.problems(b, Some("sha256:" + "c" * 64), q)
    assert(other.exists(_.contains("is not the batch the split was frozen with")), other.toString)
    // through the library report: the same split records another batch -> INVALID, never a match
    val text =
      ujson.write(
        ujson.Obj("queueSha256" -> "x", "pairs" -> ujson.Arr(ujson.Obj("pairId" -> "p1")))
      )
    val in0 = EvaluationTool
      .prepare(
        read(setup.queue),
        read(setup.labels),
        setupVerified,
        runFilesOf(runDir),
        Instant.now(),
        TestSupport.AllowTestOnly,
        Some(text)
      )
      .fold(e => fail(e), identity)
    val bound = in0.batch.get.copy(queueSha256 = Some(in0.queueSha256))
    def recording(sha256: String) = {
      val m = ujson.read(ujson.write(in0.splitManifest))
      m("batchManifestSha256") = sha256
      in0.copy(splitManifest = m, batch = Some(bound))
    }
    val same = EvaluationTool.evaluate(recording(bound.sha256))
    assert(same.valid, same.invalidReasons.toString)
    val diff = EvaluationTool.evaluate(recording("sha256:" + "d" * 64))
    assert(!diff.valid)
    assert(
      diff.invalidReasons.exists(_.contains("is not the batch the split was frozen with")),
      diff.invalidReasons.toString
    )
    val r = ujson.read(diff.files(EvaluationTool.InvalidReportFile))
    assertEquals(r("batchBinding")("suppliedBatchManifestMatches").bool, false)
  }

  // ---- test-engineer A3b RISK 6: exit codes of --approval-record and an empty --run-dir --------

  test(
    "A3b RISK 6: every --approval-record problem is a refusal, exit 1 (missing, unreadable, a directory, empty), as documented"
  ) {
    val s = setup
    def check(root: Path, rec: String) =
      withIo(
        v7(
          Vector("check-split-v7") ++ args(
            s,
            "--manifest" -> s.frozen.toString,
            "--approval-record" -> rec
          ),
          root
        )
      )
    // missing
    val (r1, p1) = approvalRoot(approvalText("ab" * 32))
    Files.delete(p1)
    val (c1, _, e1) = check(r1, p1.toString)
    assertEquals(c1, 1, e1)
    // a directory at the canonical path
    Files.createDirectories(p1)
    val (c2, _, e2) = check(r1, p1.toString)
    assertEquals(c2, 1, e2)
    assert(e2.contains("not a regular file"), e2)
    // unreadable (no read permission)
    val (r3, p3) = approvalRoot(approvalText("ab" * 32))
    Files.setPosixFilePermissions(p3, PosixFilePermissions.fromString("---------"))
    try {
      assume(!Files.isReadable(p3), "the test JVM can read a mode-000 file (root?)")
      val (c3, _, e3) = check(r3, p3.toString)
      assertEquals(c3, 1, e3)
      assert(e3.contains("cannot read the approval record"), e3)
    } finally Files.setPosixFilePermissions(p3, PosixFilePermissions.fromString("rw-------"))
    // empty
    val (c4, _, e4) = check(s.approvalRoot, "")
    assertEquals(c4, 1, e4)
    for ((c, e) <- Seq(c1 -> e1, c2 -> e2, c4 -> e4)) assert(e.contains("approval record"), e)
  }

  test(
    "A3b RISK 6: --run-dir \"\" is refused (exit 2) before any directory walk; nothing written"
  ) {
    val s = setup
    val out = s.dir.resolve("a3c-empty-run-dir")
    val (c, _, e) = withIo(v7(heldOutArgs(s, Paths.get(""), out), s.approvalRoot))
    assertEquals(c, 2, e)
    assert(e.contains("--run-dir is empty"), e)
    assert(!e.contains("manifest.json"), e)
    assert(!Files.exists(out))
    // the shared reader refuses the empty path itself, before Files.walk
    val r = EvaluateCli.runFiles(Paths.get(""))
    assert(r.left.exists(_.contains("--run-dir is empty")), r.toString)
  }
}
