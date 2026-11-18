package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.security.MessageDigest

import TestSupport.{author, root, work}

/** Review round 2 repairs in the review tooling: N2, N4, N5, N6. */
class RepairRound2ReviewSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def hex(t: String) =
    MessageDigest
      .getInstance("SHA-256")
      .digest(t.getBytes(StandardCharsets.UTF_8))
      .map("%02x".format(_))
      .mkString

  // ---- N2 -----------------------------------------------------------------------------------

  private val Verdicts = Vector(
    "POSITIVE_CANDIDATE",
    "HARD_NEGATIVE",
    "AMBIGUITY",
    "CONFLICTING_IDS",
    "EXACT_ID_AGREEMENT",
    "CROSS_SOURCE_DUPLICATE",
    "Different works",
    "same person",
    "different person",
    "same author",
    "LIKELY_MATCH",
    "LIKELY_NON_MATCH",
    "NO_SUGGESTION",
    "UNREVIEWED_AGENT_SUGGESTION"
  )

  // R3-1: tool-derived enum tokens (case-sensitive) must not appear in a human sheet
  private val EnumTokens =
    "\\b(EXACT|ORDER_VARIANT|INITIALS_COMPATIBLE|SAME_SURNAME_INITIAL|DIFFERENT|EQUAL|ONE_SIDED|NONE|BOTH_MISSING|ONE_MISSING|SAME_SURNAME_DIFFERENT_WORK|NAME_ORDER_VARIANT|INITIALS_ONLY_COMPATIBLE|NAME_DISAGREES_AT_POSITION|AUTHOR_COUNT_MISMATCH|TITLE_DISAGREES_WITH_DOI|NEAR_DUPLICATE_NO_SHARED_DOI|COMMON_NAME|CJK|DBLP_HOMONYM_SUFFIX)\\b".r

  // R4-1: wording removed from the evidence column
  private val RemovedWording = Vector(
    "surname tokens",
    "by itself an identity decision",
    "identity decision",
    "equal after case and accent"
  )

  private def assertNeutral(name: String, csv: String): Unit = {
    RemovedWording.foreach(w => assert(!csv.contains(w), s"$name contains '$w'"))
    // for NAME rows: no equal / not equal verdict in the Names line
    Csv.parse(csv).toOption.get.tail.filter(_(1) == "RESEARCHER_IDENTITY").foreach { r =>
      val names = r(4).split(" \\|\\| ").head
      assert(!names.contains("equal"), s"$name names line: $names")
      assert(names.contains("Name words after case and accent folding: ["), names)
    }
    assertEquals(EnumTokens.findAllIn(csv).toVector, Vector.empty[String], name)
    val low = csv.toLowerCase
    Verdicts.foreach(v => assert(!low.contains(v.toLowerCase), s"$name contains '$v'"))
    assert(
      !"\\b(MATCH|NON_MATCH|UNSURE)\\b".r.findFirstIn(csv).isDefined,
      s"$name holds a label word"
    )
  }

  test("N2: the human-facing sheets carry no category, verdict, label or suggestion words") {
    val dir = Files.createTempDirectory("er-n2")
    assertEquals(
      ReviewCli.exec(
        Vector("freeze-batch", "--queue", queuePath.toString, "--out-dir", dir.toString)
      ),
      0
    )
    val sheets = Map(
      "review-sheet.csv" -> TestSupport.samples.files("review-sheet.csv"),
      "batch-labeling-sheet.csv" -> Files.readString(dir.resolve("batch-labeling-sheet.csv"))
    )
    sheets.foreach { (n, csv) =>
      assertEquals(
        Csv.parse(csv).toOption.get.head,
        Vector("pairId", "task", "sideA", "sideB", "evidence"),
        n
      )
      assertNeutral(n, csv)
    }
    // templates: pair ids only, every other field empty
    for (
      t <- Seq(
        TestSupport.samples.files("labels-template.csv"),
        Files.readString(dir.resolve("batch-labels-template.csv"))
      )
    ) {
      val rows = Csv.parse(t).toOption.get
      assertEquals(rows.head, LabelFile.Header)
      assert(rows.tail.forall(_.tail.forall(_.isEmpty)))
    }
  }

  test("N2: different-DOI pairs with the same title and year get neutral evidence text") {
    val a = work(
      SourceKind.DBLP,
      "k1",
      Some("10.1/aaa"),
      "Graph methods for authors",
      Some(1999),
      Vector(author(1, "Ana Silva"))
    )
    val b = work(
      SourceKind.CROSSREF,
      "10.1/bbb",
      Some("10.1/bbb"),
      "Graph methods for authors",
      Some(1999),
      Vector(author(1, "Ana Silva"))
    )
    val ps = PairBuilder.build(Vector(a, b), withSuggestions = false)
    val ev = ps.filter(_.task == Task.RESEARCHER_IDENTITY).flatMap(_.evidence)
    assert(ev.exists(_.contains("Work keys are not equal")), ev.toString)
    assert(ev.exists(_.contains("equal after case, accent and punctuation folding")), ev.toString)
    ev.foreach(e => assert(!e.contains("Different works"), e))
    ps.flatMap(_.evidence).foreach(e => assert(!e.toLowerCase.contains("same person"), e))
  }

  test("N2: the machine queue marks categories as tool-generated and unreviewed") {
    val first = ujson.read(queueText.linesIterator.next())
    assert(first("categoriesStatus").str.contains("not a label"))
    assert(first("categoriesStatus").str.contains("unreviewed"))
  }

  // ---- N4 -----------------------------------------------------------------------------------

  private def frozenSplit(dir: Path): (Path, Path) = {
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    val split = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      0
    )
    (labels, split)
  }

  test(
    "N4: a hand-edited split manifest with a recomputed hash is refused by verify and by evaluate"
  ) {
    val dir = Files.createTempDirectory("er-n4")
    val (labels, split) = frozenSplit(dir)
    val m = ujson.read(Files.readString(split))
    val row = m("assignments").arr.head
    row("label") = if (row("label").str == "MATCH") "NON_MATCH" else "MATCH"
    val body = ujson.Obj.from(m.obj.toSeq.filterNot(_._1 == "manifestSha256"))
    m("manifestSha256") = hex(ujson.write(body))
    val edited = dir.resolve("edited-split.json")
    Files.writeString(edited, ujson.write(m, indent = 2) + "\n")
    // the hash is consistent, so only the label comparison can catch it
    assertEquals(
      TestSupport.cli(
        Vector(
          "check-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--manifest",
          edited.toString
        )
      ),
      1
    )
    val probs = SplitDesign.verify(
      ujson.read(Files.readString(edited)),
      LabelFile
        .validateWith(
          Files.readString(labels),
          queue,
          java.time.Instant.now(),
          TestSupport.AllowTestOnly
        )
        .toOption
        .get
        .accepted,
      queue,
      SourceRecords.sha256(Files.readString(labels).getBytes("UTF-8")),
      SourceRecords.sha256(queueText.getBytes("UTF-8"))
    )
    assert(probs.exists(_.contains("labels recorded in the manifest differ")), probs.toString)
    // P13B-A3a: the evaluation side is /7; the same hand edit of a FROZEN /7 manifest (one label
    // flipped, hash recomputed) is refused by the full verification, so evaluate-held-out refuses
    // it and the library cannot be given it (EvaluationTool.prepare takes only a VerifiedSplit)
    val s7 = V7TestFixtures.setup
    val m7 = ujson.read(Files.readString(s7.frozen))
    val row7 = m7("assignments").arr.head
    row7("label") = if (row7("label").str == "MATCH") "NON_MATCH" else "MATCH"
    val edited7 = dir.resolve("edited-split-v7.json")
    Files.writeString(edited7, StratifiedSplit.render(V7TestFixtures.rehash(m7)))
    val (c7, e7) = V7TestFixtures.heldOut(
      s7.copy(frozen = edited7),
      V7TestFixtures.runDir,
      dir.resolve("n4-v7-out")
    )
    assertEquals(c7, 1, e7)
    assert(e7.contains("split check failed"), e7)
    assert(!Files.exists(dir.resolve("n4-v7-out")))
    // unedited manifest passes the same check
    assertEquals(
      TestSupport.cli(
        Vector(
          "check-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--manifest",
          split.toString
        )
      ),
      0
    )
  }

  // ---- N6 -----------------------------------------------------------------------------------

  test(
    "N6: queue refuses to replace a queue bound by a batch or split manifest unless --force-regenerate"
  ) {
    val dir = Files.createTempDirectory("er-n6")
    val base = Vector("queue", "--repo-root", root.toString, "--out-dir", dir.toString)
    assertEquals(ReviewCli.exec(base), 0)
    val q0 = Files.readString(dir.resolve("review-queue.jsonl"))
    // a batch manifest binding the SAME queue does not block regeneration
    Files.writeString(
      dir.resolve("batch-manifest.json"),
      ujson.write(ujson.Obj("queueSha256" -> hex(q0)))
    )
    assertEquals(ReviewCli.exec(base), 0)
    // a manifest binding a DIFFERENT queue blocks it, and nothing is rewritten
    Files.writeString(dir.resolve("review-queue.jsonl"), "{}\n")
    Files.writeString(
      dir.resolve("batch-manifest.json"),
      ujson.write(ujson.Obj("queueSha256" -> "0" * 64))
    )
    assertEquals(ReviewCli.exec(base), 1)
    assertEquals(Files.readString(dir.resolve("review-queue.jsonl")), "{}\n")
    // an explicit, recorded force
    assertEquals(ReviewCli.exec(base :+ "--force-regenerate"), 0)
    assertEquals(Files.readString(dir.resolve("review-queue.jsonl")), q0)
    val log =
      ujson.read(Files.readString(dir.resolve("regeneration-log.jsonl")).linesIterator.next())
    assertEquals(log("forceRegenerate").bool, true)
    assertEquals(log("newSha256").str, hex(q0))
    assertEquals(log("overrodeBindings")(0)("file").str, "batch-manifest.json")
  }

  test("N6: a split manifest in the directory also binds the queue") {
    val dir = Files.createTempDirectory("er-n6b")
    Files.writeString(
      dir.resolve("split-manifest.json"),
      ujson.write(ujson.Obj("queueSha256" -> "1" * 64))
    )
    assertEquals(
      ReviewCli.exec(Vector("queue", "--repo-root", root.toString, "--out-dir", dir.toString)),
      1
    )
    assert(!Files.exists(dir.resolve("review-queue.jsonl")))
  }

  test("R3-1: researcher and work evidence hold no enum-name token, only plain facts") {
    val a = work(
      SourceKind.DBLP,
      "k1",
      Some("10.1/aaa"),
      "Graph methods",
      Some(1999),
      Vector(author(1, "Alberto L. Silva"), author(2, "Bo Chen", Some("0000-0002-1825-0097")))
    )
    val b = work(
      SourceKind.CROSSREF,
      "10.1/bbb",
      Some("10.1/bbb"),
      "Graph methods",
      Some(1999),
      Vector(author(1, "A. Silva"), author(2, "Bo Chen", Some("0000-0001-5109-3700")))
    )
    val ps = PairBuilder.build(Vector(a, b), withSuggestions = false)
    assert(
      ps.exists(_.task == Task.WORK_RESOLUTION) && ps.exists(_.task == Task.RESEARCHER_IDENTITY)
    )
    val ev = ps.flatMap(_.evidence).mkString("\n")
    assertEquals(EnumTokens.findAllIn(ev).toVector, Vector.empty[String])
    assert(ev.contains("Name words after case and accent folding"), ev)
    assert(
      ev.contains("ORCID: 0000-0001-5109-3700 vs 0000-0002-1825-0097") || ev.contains(
        "ORCID: 0000-0002-1825-0097 vs 0000-0001-5109-3700"
      ),
      ev
    )
    assert(ev.contains("DOI: 10.1/aaa vs 10.1/bbb") || ev.contains("DOI: 10.1/bbb vs 10.1/aaa"), ev)
    // the machine queue keeps its categories
    assert(ps.exists(_.categories.nonEmpty))
  }

  test(
    "R3-2: queue and freeze-batch refuse when a labels CSV beside them holds a label, even with force"
  ) {
    val dir = Files.createTempDirectory("er-r32")
    val base = Vector("queue", "--repo-root", root.toString, "--out-dir", dir.toString)
    assertEquals(ReviewCli.exec(base), 0)
    val qp = dir.resolve("review-queue.jsonl")
    val before = Files.readString(qp)
    val id = ujson.read(before.linesIterator.next())("pairId").str
    Files.writeString(
      dir.resolve("my-labels.csv"),
      "pairId,label,reviewer,reviewedAt,adjudicationStatus,notes\n" + id + ",MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,\n"
    )
    Files.writeString(
      dir.resolve("batch-manifest.json"),
      ujson.write(ujson.Obj("queueSha256" -> "0" * 64))
    )
    Files.writeString(qp, "{}\n") // not a byte-identical rerun any more
    assertEquals(ReviewCli.exec(base), 1)
    assertEquals(ReviewCli.exec(base :+ "--force-regenerate"), 1)
    assertEquals(Files.readString(qp), "{}\n")
    assert(!Files.exists(dir.resolve("regeneration-log.jsonl")))
    // the empty template alone does not block
    Files.delete(dir.resolve("my-labels.csv"))
    Files.writeString(
      dir.resolve("my-labels.csv"),
      "pairId,label,reviewer,reviewedAt,adjudicationStatus,notes\n" + id + ",,,,,\n"
    )
    assertEquals(ReviewCli.exec(base :+ "--force-regenerate"), 0)
    assertEquals(Files.readString(qp), before)
  }

  test("R3-2: freeze-batch --force-regenerate appends to the log; a filled labels file blocks it") {
    val dir = Files.createTempDirectory("er-r32b")
    val fb = Vector("freeze-batch", "--queue", queuePath.toString, "--out-dir", dir.toString)
    assertEquals(ReviewCli.exec(fb), 0)
    val q2 = dir.resolve("q2.jsonl")
    Files.writeString(q2, queueText.linesIterator.take(80).mkString("\n") + "\n")
    val fb2 = Vector("freeze-batch", "--queue", q2.toString, "--out-dir", dir.toString)
    assertEquals(ReviewCli.exec(fb2), 1)
    assertEquals(ReviewCli.exec(fb2 :+ "--force-regenerate"), 0)
    assertEquals(ReviewCli.exec(fb :+ "--force-regenerate"), 0)
    val lines = Files.readString(dir.resolve("regeneration-log.jsonl")).linesIterator.toVector
    assertEquals(lines.size, 2) // appended, not replaced
    assert(lines.forall(l => ujson.read(l)("command").str == "freeze-batch --force-regenerate"))
    Files.writeString(dir.resolve("x-labels.csv"), "pairId,label\np,MATCH\n")
    assertEquals(ReviewCli.exec(fb2 :+ "--force-regenerate"), 1)
    assertEquals(Files.readString(dir.resolve("regeneration-log.jsonl")).linesIterator.size, 2)
  }

  test(
    "R4-1: the Names line is data only: folded words in brackets, no verdict, no policy sentence"
  ) {
    val a = work(
      SourceKind.DBLP,
      "k1",
      Some("10.1/aaa"),
      "Graph methods",
      Some(1999),
      Vector(author(1, "Hugo De Man"))
    )
    val b = work(
      SourceKind.CROSSREF,
      "10.1/aaa",
      Some("10.1/aaa"),
      "Graph methods",
      Some(1999),
      Vector(author(1, "H. De Man"))
    )
    val c = work(
      SourceKind.OPENALEX,
      "W1",
      Some("10.1/ccc"),
      "Other",
      Some(2000),
      Vector(author(1, "Smith-Jones"), author(2, "\u041a\u0440\u0430\u0432\u0435\u0446"))
    )
    val ps = PairBuilder.build(Vector(a, b, c), withSuggestions = false)
    val ev = ps.filter(_.task == Task.RESEARCHER_IDENTITY).flatMap(_.evidence)
    assert(
      ev.exists(
        _.contains("[hugo de man] vs [h de man]") || ev.exists(
          _.contains("[h de man] vs [hugo de man]")
        )
      ),
      ev.toString
    )
    ev.foreach { e =>
      assert(!e.contains("surname tokens"), e)
      assert(!e.contains("identity decision"), e)
    }
    ev.filter(_.startsWith("Names:")).foreach(e => assert(!e.contains("equal"), e))
  }

  // ---- R4-3 ---------------------------------------------------------------------------------

  private def queueDir(): Path = {
    val dir = Files.createTempDirectory("er-r43")
    assertEquals(
      ReviewCli.exec(Vector("queue", "--repo-root", root.toString, "--out-dir", dir.toString)),
      0
    )
    Files.writeString(dir.resolve("review-queue.jsonl"), "{}\n") // so that a rerun is not a no-op
    dir
  }
  private val QArgs = (d: Path) =>
    Vector("queue", "--repo-root", root.toString, "--out-dir", d.toString)

  test(
    "R4-3: an unparseable or non-UTF-8 label file blocks (fail closed); odd headers and ';' are seen"
  ) {
    val d1 = queueDir()
    Files.writeString(d1.resolve("broken-labels.csv"), "pairId,label\n\"unterminated,MATCH\n")
    assertEquals(ReviewCli.exec(QArgs(d1) :+ "--force-regenerate"), 1)
    assert(QueueGuard.filledLabelFiles(d1).exists(_.contains("fail closed")))
    val d2 = queueDir()
    Files.write(d2.resolve("bytes-labels.csv"), Array[Byte](0x70, 0x0a, 0xff.toByte, 0xfe.toByte))
    assertEquals(ReviewCli.exec(QArgs(d2)), 1) // clean refusal, no exception
    val d3 = queueDir()
    Files.writeString(d3.resolve("semi-labels.csv"), "pairId;label;reviewer\np1;MATCH;Jane Doe\n")
    assertEquals(QueueGuard.filledLabelFiles(d3), Vector("semi-labels.csv"))
    val d4 = queueDir()
    Files.writeString(d4.resolve("upper-LABELS.csv"), "pairId,Label\np1,NON_MATCH\n")
    assertEquals(QueueGuard.filledLabelFiles(d4), Vector("upper-LABELS.csv"))
  }

  test("R4-3: a byte-identical rerun of queue is a no-op even when labels exist") {
    val d = queueDir()
    assertEquals(ReviewCli.exec(QArgs(d)), 0) // restores the real queue (no label file yet)
    val qp = d.resolve("review-queue.jsonl")
    val before = Files.readString(qp)
    val id = ujson.read(before.linesIterator.next())("pairId").str
    Files.writeString(
      d.resolve("my-labels.csv"),
      "pairId,label,reviewer,reviewedAt,adjudicationStatus,notes\n" + id + ",MATCH,Jane Doe,2026-11-05T10:00:00Z,SINGLE_REVIEWER,\n"
    )
    assertEquals(ReviewCli.exec(QArgs(d)), 0)
    assertEquals(Files.readString(qp), before)
    // a changed queue is still refused
    Files.writeString(qp, "{}\n")
    assertEquals(ReviewCli.exec(QArgs(d)), 1)
    assertEquals(Files.readString(qp), "{}\n")
  }

  // ---- R4-4 ---------------------------------------------------------------------------------

  test(
    "R4-4: coverage, unresolved and conflict rates count pairs without a decision in `overall`"
  ) {
    import org.scholarchain.entityresolution.eval.*
    val c = Confusion(
      tp = 3,
      fp = 1,
      tn = 2,
      fn = 0,
      unresolvedMatch = 1,
      unresolvedNonMatch = 1,
      conflictMatch = 1,
      conflictNonMatch = 1
    )
    val j = EvaluationTool.stratumJson(StratumMetrics(c), noDecisionMatch = 1, noDecisionAll = 4)
    assertEquals(c.total, 10)
    assertEquals(j("coverage")("numerator").num.toInt, 6)
    assertEquals(j("coverage")("denominator").num.toInt, 14)
    assertEquals(j("unresolvedRate")("denominator").num.toInt, 14)
    assertEquals(j("conflictRate")("denominator").num.toInt, 14)
    // without undecided pairs the denominators are the decided total (byPath)
    assertEquals(
      EvaluationTool.stratumJson(StratumMetrics(c))("coverage")("denominator").num.toInt,
      10
    )
  }

  // ---- item 5: TEST-ONLY reviewers never enter the real gold set ---------------------------

  test("item 5: the production validator and the CLIs reject the TEST-ONLY / synthetic reviewer") {
    for (
      who <- Seq(
        "TEST-ONLY Synthetic Fixture",
        "test only",
        "Synthetic Reviewer",
        "fixture-1",
        "Mock User",
        "dummy"
      )
    )
      assert(LabelFile.reviewerProblem(who).isDefined, who)
    val dir = Files.createTempDirectory("er-item5")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    // validate-labels: rejected rows -> exit 1
    assertEquals(
      ReviewCli.exec(
        Vector("validate-labels", "--queue", queuePath.toString, "--labels", labels.toString)
      ),
      1
    )
    // freeze-split: refuses (exit 2, rejected rows) and writes nothing
    val split = dir.resolve("split.json")
    assertEquals(
      ReviewCli.exec(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      2
    )
    assert(!Files.exists(split))
    // evaluate-held-out (P13B-A3a: the /7 evaluation command; the retired evaluate refuses every
    // call): refused (exit 1) FOR THE REVIEWER, not for a missing input. The split manifest is a
    // real TEST-ONLY frozen /7 one and the run directory is a real resolver run, so the only defect
    // left on the production entry is the TEST-ONLY reviewer (checked before the approval record).
    val s7 = V7TestFixtures.setup
    val out = dir.resolve("out")
    val args = V7TestFixtures.heldOutArgs(s7, V7TestFixtures.runDir, out)
    // control: the same inputs through the TEST-ONLY entry succeed, so the inputs are complete
    assertEquals(
      V7TestFixtures.heldOut(s7, V7TestFixtures.runDir, dir.resolve("out-control"))._1,
      0
    )
    // production evaluate-held-out: exit 1 with the rejected-rows message, and nothing written
    val err = new java.io.ByteArrayOutputStream()
    val oldErr = System.err
    val code =
      try {
        System.setErr(new java.io.PrintStream(err, true, "UTF-8"))
        ReviewCli.exec(args)
      } finally System.setErr(oldErr)
    assertEquals(code, 1, err.toString("UTF-8"))
    // the refusal is the rejected-rows refusal (every row names the TEST-ONLY reviewer), not an
    // input error and not the approval record
    assert(
      err.toString("UTF-8").contains("--labels") &&
        err.toString("UTF-8").contains("rejected row"),
      err.toString("UTF-8")
    )
    assert(!Files.exists(out))
    // the library-level test variant accepts it, and it is not reachable from a CLI flag
    val ok = LabelFile.validateWith(
      TestOnlySyntheticLabels.csv(queue),
      queue,
      java.time.Instant.now(),
      TestSupport.AllowTestOnly
    )
    assertEquals(ok.toOption.get.rejected.size, 0)
    assert(
      LabelFile
        .validate(TestOnlySyntheticLabels.csv(queue), queue, java.time.Instant.now())
        .toOption
        .get
        .rejected
        .nonEmpty
    )
  }
}
