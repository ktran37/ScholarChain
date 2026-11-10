package org.scholarchain.entityresolution.review

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.entityresolution.run.ResolveCli

import TestSupport.root

/** P5-WO-26 (review round 12, part B): review-side findings B1 to B12. All label files are
  * TEST-ONLY synthetic fixtures in temporary directories; nothing is written under `review-queue/`.
  */
class Round12ReviewSpec extends munit.FunSuite {

  // P5-WO-ADOPT-RULE2: the batch manifest binds the rule-1 queue it was frozen from, which is kept
  // byte for byte under review-queue-rule1/ (review-queue/ holds the adopted rule-2 queue, to which
  // no batch is bound). The binding tests here therefore run on the frozen rule-1 queue and its
  // own label template.
  private val queuePath =
    root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")
  private val batchPath = root.resolve("modules/entity-resolution/review-queue/batch-manifest.json")
  private val templatePath =
    root.resolve("modules/entity-resolution/review-queue-rule1/labels-template.csv")
  private val phase4 = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(text: String) = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  private def withIo[T](f: => T): (T, String, String) = {
    val oldErr = System.err
    val e = new ByteArrayOutputStream()
    val o = new ByteArrayOutputStream()
    System.setErr(new PrintStream(e, true, "UTF-8"))
    try {
      // Scala's println writes to Console.out, which does not follow System.setOut
      val r = scala.Console.withOut(new PrintStream(o, true, "UTF-8"))(f)
      (r, e.toString("UTF-8"), o.toString("UTF-8"))
    } finally System.setErr(oldErr)
  }

  private def files(dir: Path): Vector[String] =
    if (!Files.exists(dir)) Vector.empty
    else
      Using.resource(Files.list(dir))(
        _.iterator.asScala.map(_.getFileName.toString).toVector.sorted
      )

  private def copyDir(from: Path, to: Path): Unit =
    Using.resource(Files.walk(from)) { st =>
      st.iterator.asScala.foreach { p =>
        val t = to.resolve(from.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t)
      }
    }

  private final case class Setup(dir: Path, labels: Path, split: Path, run: Path)

  private def freeze(
      dir: Path,
      labels: Path,
      name: String,
      extra: Vector[String] = Vector.empty
  ) = {
    val split = dir.resolve(name)
    val code = TestSupport.cli(
      Vector(
        "freeze-split",
        "--queue",
        queuePath.toString,
        "--labels",
        labels.toString,
        "--out",
        split.toString
      ) ++ extra
    )
    assertEquals(code, 0)
    split
  }

  private lazy val s0: Setup = {
    val dir = Files.createTempDirectory("er-r12-review")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queue))
    val split = freeze(dir, labels, "TEST-ONLY-split.json")
    val runOut = dir.resolve("run-out")
    assertEquals(
      ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--queue",
          root.relativize(queuePath).toString,
          "--out-dir",
          runOut.toString
        )
      ),
      0
    )
    val run = Using.resource(Files.list(runOut))(
      _.iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()
    )
    Setup(dir, labels, split, run)
  }

  private def evalArgs(
      run: Path,
      out: Path,
      split: Path = s0.split,
      extra: Vector[String] = Vector.empty
  ) =
    Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      split.toString,
      "--run-dir",
      run.toString,
      "--out-dir",
      out.toString
    ) ++ extra

  private def crArgs(out: Path, run: Option[Path], extra: Vector[String] = Vector.empty) =
    Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      s0.split.toString,
      "--works",
      phase4.resolve("selected-works.jsonl").toString,
      "--match-candidates",
      phase4.resolve("match-candidates.jsonl").toString,
      "--out-dir",
      out.toString
    ) ++ run.toVector.flatMap(r => Vector("--run-dir", r.toString)) ++ extra

  private def fabricatedBadSplitRun(name: String): Path = {
    val to = s0.dir.resolve(name)
    copyDir(s0.run, to)
    val m = ujson.read(read(to.resolve("manifest.json")))
    for ((_, p) <- m("policies").obj) {
      p("calibration") = ujson.Obj(
        "status" -> "CALIBRATED",
        "partition" -> "CALIBRATION",
        "labelsSha256" -> ("sha256:" + sha(read(s0.labels))),
        "splitManifestSha256" -> ("sha256:" + "b" * 64)
      )
      p("status") = "CALIBRATED"
    }
    Files.writeString(to.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    to
  }

  // ---- B1 ----

  test("B1: check-split with a missing --manifest file is an input error (exit 2)") {
    val (code, err, _) = withIo(
      TestSupport.cli(
        Vector(
          "check-split",
          "--queue",
          queuePath.toString,
          "--labels",
          s0.labels.toString,
          "--manifest",
          s0.dir.resolve("no-such-manifest.json").toString
        )
      )
    )
    assertEquals(code, 2, err)
  }

  test("B1: an unreadable input path is exit 2 in every ReviewCli command") {
    val gone = s0.dir.resolve("nope").toString
    val cases = Seq(
      Vector("validate-labels", "--queue", gone, "--labels", s0.labels.toString),
      Vector("freeze-split", "--queue", gone, "--labels", s0.labels.toString),
      Vector("check-split", "--queue", gone, "--labels", s0.labels.toString),
      Vector("freeze-batch", "--queue", gone, "--out-dir", s0.dir.resolve("fb").toString)
    )
    cases.foreach(c => assertEquals(withIo(TestSupport.cli(c))._1, 2, c.head))
  }

  // ---- B2 ----

  test("B2: a flag that belongs to another command is a usage error and nothing is written") {
    val marker = Paths.get("split-manifest.json").toAbsolutePath
    val existed = Files.exists(marker)
    try {
      val (code, err, _) = withIo(
        TestSupport.cli(
          Vector(
            "freeze-split",
            "--queue",
            queuePath.toString,
            "--labels",
            s0.labels.toString,
            "--manifest",
            s0.split.toString
          )
        )
      )
      assertEquals(code, 2, err)
      assertEquals(Files.exists(marker), existed, "freeze-split wrote ./split-manifest.json")
    } finally if (!existed) Files.deleteIfExists(marker)
    val q = queuePath.toString
    val l = s0.labels.toString
    val bad = Seq(
      Vector("validate-labels", "--queue", q, "--labels", l, "--with-suggestions"),
      Vector("validate-labels", "--queue", q, "--labels", l, "--force-regenerate"),
      Vector("check-split", "--queue", q, "--labels", l, "--force-regenerate"),
      Vector("check-split", "--queue", q, "--labels", l, "--out", "x"),
      Vector("freeze-split", "--queue", q, "--labels", l, "--with-suggestions"),
      Vector("freeze-batch", "--queue", q, "--out-dir", "x", "--with-suggestions"),
      Vector("freeze-batch", "--queue", q, "--out-dir", "x", "--labels", l),
      Vector("queue", "--labels", l),
      Vector("queue", "--queue", q)
    )
    bad.foreach(c => assertEquals(withIo(TestSupport.cli(c))._1, 2, c.mkString(" ")))
  }

  test("B2: check-split --batch-manifest must match the batch the split was frozen with") {
    // s0.split was frozen WITHOUT a batch manifest: supplying one is a mismatch
    def check(split: Path, batch: Path) = withIo(
      TestSupport.cli(
        Vector(
          "check-split",
          "--queue",
          queuePath.toString,
          "--labels",
          s0.labels.toString,
          "--manifest",
          split.toString,
          "--batch-manifest",
          batch.toString
        )
      )
    )
    val (c0, _, o0) = check(s0.split, batchPath)
    assertEquals(c0, 1, o0)
    assert(o0.contains("batch"), o0)
    val bound = freeze(
      s0.dir,
      s0.labels,
      "TEST-ONLY-split-batch.json",
      Vector("--batch-manifest", batchPath.toString)
    )
    assertEquals(check(bound, batchPath)._1, 0)
    // a different batch manifest of the same queue
    val other = s0.dir.resolve("other-batch")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-batch",
          "--queue",
          queuePath.toString,
          "--out-dir",
          other.toString,
          "--size",
          "150"
        )
      ),
      0
    )
    val (c2, _, o2) = check(bound, other.resolve("batch-manifest.json"))
    assertEquals(c2, 1, o2)
  }

  // ---- B3 ----

  private def objects(v: ujson.Value): Iterator[ujson.Obj] = v match {
    case o: ujson.Obj => Iterator(o) ++ o.value.valuesIterator.flatMap(objects)
    case a: ujson.Arr => a.value.iterator.flatMap(objects)
    case _            => Iterator.empty
  }

  test(
    "B3: in an INVALID evaluation report EVERY object under results and the sensitivity carries status"
  ) {
    val out = s0.dir.resolve("b3-eval")
    val (code, _, _) = withIo(
      TestSupport.evalCli(
        evalArgs(fabricatedBadSplitRun("b3-run"), out, extra = Vector("--allow-invalid-held-out"))
      )
    )
    assertEquals(code, 3)
    val r = ujson.read(read(out.resolve("evaluation-report.INVALID.json")))
    for (k <- Seq("results", "calibrationThresholdSensitivity")) {
      val unmarked = objects(r(k)).filterNot(o =>
        o.value.get("status").exists(_.strOpt.contains("INVALID")) && o.value.contains(
          "invalidReasons"
        )
      )
      assertEquals(unmarked.size, 0, s"$k has unmarked objects")
    }
  }

  test("B3: in an INVALID candidate-recall report every object under results carries status") {
    val out = s0.dir.resolve("b3-cr")
    val (code, _, _) =
      withIo(
        TestSupport.cli(
          crArgs(out, Some(fabricatedBadSplitRun("b3-cr-run")), Vector("--allow-invalid-held-out"))
        )
      )
    assertEquals(code, 3)
    val r = ujson.read(read(out.resolve("candidate-recall-report.INVALID.json")))
    val unmarked = objects(r("results")).filterNot(o =>
      o.value.get("status").exists(_.strOpt.contains("INVALID")) && o.value.contains(
        "invalidReasons"
      )
    )
    assertEquals(unmarked.size, 0)
  }

  // ---- B4 / B5 ----

  private def labelsWith(statusFor: Int => String): String = {
    val rows = Csv.parse(TestOnlySyntheticLabels.csv(queue)).toOption.get
    val body = rows.tail.zipWithIndex.map { (r, i) => r.updated(4, statusFor(i)) }
    Csv.render(rows.head +: body)
  }

  test("B4: adjudicationStatus counts are reported in labelCounts and in the split manifest") {
    val dir = Files.createTempDirectory("er-r12-b4")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(
      labels,
      labelsWith(i =>
        if (i % 5 == 0) "DISPUTED" else if (i % 5 == 1) "ADJUDICATED" else "SINGLE_REVIEWER"
      )
    )
    val split = freeze(dir, labels, "split.json")
    val m = ujson.read(read(split))
    val counts = m("countsByAdjudicationStatus")
    val total = counts.obj.values.map(_.num.toInt).sum
    assertEquals(total, m("reviewedPairs").num.toInt)
    assert(counts("DISPUTED").num.toInt > 0)
    assertEquals(m("splitVersion").str, SplitDesign.Version)
    val out = dir.resolve("out")
    val args = Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      labels.toString,
      "--split-manifest",
      split.toString,
      "--run-dir",
      s0.run.toString,
      "--out-dir",
      out.toString
    )
    assertEquals(withIo(TestSupport.evalCli(args))._1, 0)
    val rep = ujson.read(read(out.resolve("evaluation-report.json")))
    val lc = rep("labelCounts")("perAdjudicationStatus")
    assertEquals(lc("DISPUTED").num.toInt, counts("DISPUTED").num.toInt)
    assert(rep("labelCounts")("adjudicationNote").str.contains("DISPUTED"))
  }

  test("B5: a re-hashed split manifest with false descriptive fields is refused by verify") {
    val labelsText = read(s0.labels)
    val accepted = LabelFile
      .validateWith(labelsText, queue, java.time.Instant.now(), TestSupport.AllowTestOnly)
      .toOption
      .get
      .accepted
    def rehash(f: ujson.Obj => Unit): ujson.Value = {
      val body =
        ujson.Obj.from(ujson.read(read(s0.split)).obj.toSeq.filterNot(_._1 == "manifestSha256"))
      f(body)
      ujson.Obj.from(body.value.toSeq :+ ("manifestSha256" -> ujson.Str(sha(ujson.write(body)))))
    }
    def problems(m: ujson.Value) =
      SplitDesign.verify(m, accepted, queue, sha(labelsText), sha(queueText))
    assertEquals(problems(rehash(_ => ())), Vector.empty[String])
    val falsified: Seq[(String, ujson.Obj => Unit)] = Seq(
      "reviewedPairs" -> (o => o("reviewedPairs") = 7),
      "decisivePairs" -> (o => o("decisivePairs") = 7),
      "labelledPairsUsed" -> (o => o("labelledPairsUsed") = 7),
      "unsureExcluded" -> (o => o("unsureExcluded") = ujson.Arr()),
      "countsByTaskAndSplit" -> (o => o("countsByTaskAndSplit").arr.head.obj("pairs") = 999),
      "countsByTaskStratumSplit" -> (o =>
        o("countsByTaskStratumSplit").arr.head.obj("reviewed") = 999
      ),
      "labelCoverage" -> (o => o("labelCoverage").arr.head.obj("population") = 999),
      "bucketFunction" -> (o => o("bucketFunction") = "something else"),
      "unsurePolicy" -> (o => o("unsurePolicy") = "no problem")
    )
    for ((field, f) <- falsified) {
      val ps = problems(rehash(f))
      assert(ps.exists(_.contains(field)), s"$field: $ps")
    }
  }

  // ---- B6 ----

  test(
    "B6: freeze-split over a label file with no decisive label is refused (exit 2), nothing written"
  ) {
    val out = s0.dir.resolve("empty-split.json")
    val (code, err, _) = withIo(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          templatePath.toString,
          "--out",
          out.toString
        )
      )
    )
    assertEquals(code, 2, err)
    assert(err.contains("decisive"), err)
    assert(!Files.exists(out))
  }

  // ---- B7 ----

  test("B7: de-separated and joined forms of every blocked word are refused") {
    val refused = Vector(
      "Open AI",
      "O p e n A I",
      "open.ai",
      "c.l.a.u.d.e",
      "C L A U D E",
      "G P T",
      "g-p-t",
      "L L M",
      "L.L.M.",
      "Co-pilot",
      "Co pilot",
      "Chat G P T",
      "G P T 4",
      "A n t h r o p i c",
      "G e m i n i",
      "T B D",
      "B o t",
      "A s s i s t a n t"
    )
    refused.foreach(who => assert(LabelFile.reviewerProblem(who).isDefined, who))
  }

  test("B7: human names that pass today are still accepted") {
    val accepted = Vector(
      "Cláudia Moreau",
      "José García",
      "Zoë Kravitz",
      "Søren Kierkegaard",
      "王伟",
      "山田 太郎",
      "Иван Петров",
      "Γιώργος Παπαδόπουλος",
      "Ana Abbot",
      "Maria Toolson",
      "Li Wei",
      "Anna Rossi",
      "Opena Iyer",
      "Carlos Pilot"
    )
    accepted.foreach(who => assertEquals(LabelFile.reviewerProblem(who), None, who))
  }

  // ---- B8 ----

  test("B8: a label file with a reviewer or reviewedAt filled counts as filled") {
    val dir = Files.createTempDirectory("er-r12-b8")
    val header = LabelFile.Header.mkString(",")
    Files.writeString(dir.resolve("a-labels.csv"), s"$header\npair-1,,Some Person,,,\n")
    Files.writeString(dir.resolve("b-labels.csv"), s"$header\npair-1,,,2026-11-05T10:00:00Z,,\n")
    Files.writeString(dir.resolve("c-labels.csv"), s"$header\npair-1,,,,,\n")
    assertEquals(QueueGuard.filledLabelFiles(dir), Vector("a-labels.csv", "b-labels.csv"))
  }

  // ---- B9 ----

  test("B9: evaluate reads only the run files it needs and does not follow symlinks") {
    val run = s0.dir.resolve("b9-run")
    copyDir(s0.run, run)
    // an unrelated file that is not valid UTF-8 must not make the run unreadable
    Files.write(run.resolve("junk.bin"), Array[Byte](0xff.toByte, 0xfe.toByte, 0xfd.toByte))
    val (code, err, _) = withIo(TestSupport.evalCli(evalArgs(run, s0.dir.resolve("b9-out"))))
    assertEquals(code, 0, err)
    // a symlinked manifest.json is not followed: the run has no manifest
    val linked = s0.dir.resolve("b9-linked")
    copyDir(s0.run, linked)
    val real = s0.dir.resolve("b9-real-manifest.json")
    Files.move(linked.resolve("manifest.json"), real)
    Files.createSymbolicLink(linked.resolve("manifest.json"), real)
    val (c2, e2, _) = withIo(TestSupport.evalCli(evalArgs(linked, s0.dir.resolve("b9-out2"))))
    assertEquals(c2, 2, e2)
    assert(!Files.exists(s0.dir.resolve("b9-out2")))
  }

  test("B9: an invalid --out-dir path is exit 2 in evaluate and candidate-recall") {
    val bad = "out\u0000dir"
    val (c1, _, _) = withIo(
      TestSupport.evalCli(
        evalArgs(s0.run, Paths.get("x"), extra = Vector()).patch(9, Vector(bad), 1)
      )
    )
    assertEquals(c1, 2)
    val (c2, _, _) = withIo(
      TestSupport.cli(
        crArgs(Paths.get("x"), None)
          .patch(crArgs(Paths.get("x"), None).indexOf("--out-dir") + 1, Vector(bad), 1)
      )
    )
    assertEquals(c2, 2)
  }

  test("B9: a deeply nested queue or split manifest is a clean refusal") {
    val dir = Files.createTempDirectory("er-r12-b9")
    val deepQueue = dir.resolve("deep-queue.jsonl")
    Files.writeString(deepQueue, "[" * 500000 + "]" * 500000 + "\n")
    val args = evalArgs(s0.run, dir.resolve("o")).patch(1, Vector(deepQueue.toString), 1)
    val (c, err, _) = withIo(TestSupport.evalCli(args))
    assertEquals(c, 1, err)
    val deepSplit = dir.resolve("deep-split.json")
    Files.writeString(deepSplit, "[" * 500000 + "]" * 500000)
    val (c2, e2, _) =
      withIo(TestSupport.evalCli(evalArgs(s0.run, dir.resolve("o2"), split = deepSplit)))
    assertEquals(c2, 1, e2)
  }

  // ---- B10 ----

  test(
    "B10: the F1 denominator is documented in the report and the sensitivity skips in-band cross-script rows"
  ) {
    val out = s0.dir.resolve("b10-base")
    assertEquals(withIo(TestSupport.evalCli(evalArgs(s0.run, out)))._1, 0)
    val rep = ujson.read(read(out.resolve("evaluation-report.json")))
    assert(rep("denominators").obj.contains("f1"), rep("denominators").toString)
    val ov = rep("results")("CALIBRATION")("RESEARCHER_IDENTITY")("overall")
    assert(ov.obj.contains("f1Denominators"), ov.toString)
    val base =
      rep("calibrationThresholdSensitivity")("RESEARCHER_IDENTITY")("pairsScored").num.toInt
    assert(base > 0)
    // mark ONE CALIBRATION-labelled PROBABILISTIC decision as the resolver marks an in-band
    // cross-script decision (a GUARD_ reason code): the sensitivity table must stop re-thresholding it
    val labels = LabelFile
      .validateWith(read(s0.labels), queue, java.time.Instant.now(), TestSupport.AllowTestOnly)
      .toOption
      .get
      .accepted
    val cal = ujson
      .read(read(s0.split))("assignments")
      .arr
      .filter(a => a("split").str == "CALIBRATION" && a("label").str != "UNSURE")
      .map(_("pairId").str)
      .toSet
    val marked = s0.dir.resolve("b10-marked")
    copyDir(s0.run, marked)
    var done = false
    Using.resource(Files.walk(marked.resolve("decisions"))) { st =>
      st.iterator.asScala.filter(_.getFileName.toString == "decisions.jsonl").foreach { p =>
        val lines = read(p).linesIterator.filter(_.nonEmpty).toVector.map { l =>
          val j = ujson.read(l)
          if (
            !done && j("task").str == "RESEARCHER_IDENTITY" && j("path").str == "PROBABILISTIC" &&
            j("outcome").str != "CONFLICT" && !j("score").isNull && cal(
              j("provenance")("sourceRecordId").str
            )
          ) {
            done = true
            j("reasonCodes").arr.append("GUARD_DIFFERENT_SCRIPT_SETS")
            ujson.write(j)
          } else l
        }
        if (lines.nonEmpty) Files.writeString(p, lines.mkString("", "\n", "\n"))
      }
    }
    assert(done, "no suitable decision to mark")
    assert(labels.nonEmpty)
    val out2 = s0.dir.resolve("b10-marked-out")
    assertEquals(withIo(TestSupport.evalCli(evalArgs(marked, out2)))._1, 0)
    val rep2 = ujson.read(read(out2.resolve("evaluation-report.json")))
    assertEquals(
      rep2("calibrationThresholdSensitivity")("RESEARCHER_IDENTITY")("pairsScored").num.toInt,
      base - 1
    )
  }

  // ---- B11 ----

  test("B11: candidate-recall without --run-dir is UNBOUND and never passes the gate") {
    val out = s0.dir.resolve("b11-unbound")
    assertEquals(withIo(TestSupport.cli(crArgs(out, None)))._1, 0)
    val rep = ujson.read(read(out.resolve("candidate-recall-report.json")))
    assertEquals(rep("status").str, "UNBOUND")
    assertEquals(EvaluationTool.passesGate(rep), false)
  }

  test("B11: candidate-recall refuses a run made from a different queue") {
    val other = s0.dir.resolve("b11-run")
    copyDir(s0.run, other)
    val m = ujson.read(read(other.resolve("manifest.json")))
    m("input")("sha256") = "sha256:" + "d" * 64
    Files.writeString(other.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    val out = s0.dir.resolve("b11-refused")
    val (code, err, _) = withIo(TestSupport.cli(crArgs(out, Some(other))))
    assertEquals(code, 1, err)
    assert(err.contains("different queue"), err)
    assertEquals(files(out), Vector.empty[String])
  }

  // ---- B12 ----

  test("B12: an ambiguous join marks the HELD_OUT section with a warning but does not invalidate") {
    val run = s0.dir.resolve("b12-run")
    copyDir(s0.run, run)
    val p = Using.resource(Files.walk(run.resolve("decisions")))(
      _.iterator.asScala
        .find(x => x.getFileName.toString == "decisions.jsonl" && read(x).nonEmpty)
        .get
    )
    val first = read(p).linesIterator.next()
    Files.writeString(p, read(p) + first + "\n")
    val out = s0.dir.resolve("b12-out")
    assertEquals(withIo(TestSupport.evalCli(evalArgs(run, out)))._1, 0)
    val rep = ujson.read(read(out.resolve("evaluation-report.json")))
    assertEquals(rep("status").str, "VALID")
    assertEquals(rep("counts")("ambiguousJoinKeys").num.toInt, 1)
    for (t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val w = rep("results")("HELD_OUT")(t)("warnings").arr.map(_.str)
      assert(w.exists(_.contains("AMBIGUOUS_JOIN")), w.toString)
    }
  }

  test("B12: the candidate-recall missed list says when it is truncated") {
    val out = s0.dir.resolve("b12-cr")
    assertEquals(withIo(TestSupport.cli(crArgs(out, None)))._1, 0)
    val rep = ujson.read(read(out.resolve("candidate-recall-report.json")))
    for (sp <- rep("results").obj.values; sec <- sp.obj.values) {
      val missed = sec("evaluated").num.toInt - sec("recalled").num.toInt
      assertEquals(sec("missedPairIdsTruncated").bool, missed > sec("missedPairIds").arr.size)
      assertEquals(sec("missedPairIdsTotal").num.toInt, missed)
    }
  }
}
