package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.entityresolution.run.ResolveCli

/** TEST-ONLY synthetic labels. These are NOT human labels and NOT gold data: label, reviewer and
  * date are generated from the pair ID by a fixed rule, only to exercise the evaluation plumbing.
  * They are generated into a temporary directory and are never written to `review-queue/`.
  */
object TestOnlySyntheticLabels {
  val Reviewer = "TEST-ONLY Synthetic Fixture"

  /** TEST-ONLY rule: first hex digit of the pair ID below 8 is MATCH, else NON_MATCH; every 17th
    * pair is UNSURE.
    */
  def csv(queue: Vector[QueueEntry], forceMatch: Set[String] = Set.empty): String = {
    val rows = queue.filter(_.countsTowardTarget).zipWithIndex.map { (e, i) =>
      val v =
        if (forceMatch.contains(e.pairId)) "MATCH"
        else if (i % 17 == 16) "UNSURE"
        else if (Integer.parseInt(e.pairId.drop(5).take(1), 16) < 8) "MATCH"
        else "NON_MATCH"
      Vector(
        e.pairId,
        v,
        Reviewer,
        "2026-11-05T10:00:00Z",
        "SINGLE_REVIEWER",
        "TEST-ONLY synthetic"
      )
    }
    Csv.render(LabelFile.Header +: rows)
  }
}

class EvaluationSpec extends munit.FunSuite {
  import TestSupport.root

  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)

  private final case class Setup(
      dir: Path,
      labels: Path,
      split: Path,
      run: Path,
      queue: Path
  )

  private def runDirOf(out: Path): Path =
    Files.list(out).iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()

  private def setup(
      queueArg: Path = queuePath,
      forceMatch: Set[String] = Set.empty,
      queueEntries: Vector[QueueEntry] = queue
  ): Setup = {
    val dir = Files.createTempDirectory("er-eval")
    val labels = dir.resolve("TEST-ONLY-labels.csv")
    Files.writeString(labels, TestOnlySyntheticLabels.csv(queueEntries, forceMatch))
    val split = dir.resolve("TEST-ONLY-split.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queueArg.toString,
          "--labels",
          labels.toString,
          "--out",
          split.toString
        )
      ),
      0
    )
    val runOut = dir.resolve("run-out")
    assertEquals(
      ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--queue",
          root.relativize(queueArg).toString,
          "--out-dir",
          runOut.toString
        )
      ),
      0
    )
    Setup(dir, labels, split, runDirOf(runOut), queueArg)
  }

  private lazy val s0 = setup()

  private def evalArgs(s: Setup, out: Path, extra: Vector[String] = Vector.empty) =
    Vector(
      "--queue",
      s.queue.toString,
      "--labels",
      s.labels.toString,
      "--split-manifest",
      s.split.toString,
      "--run-dir",
      s.run.toString,
      "--out-dir",
      out.toString
    ) ++ extra

  private lazy val out1: Path = {
    val o = s0.dir.resolve("eval-1")
    assertEquals(TestSupport.evalCli(evalArgs(s0, o)), 0)
    o
  }
  private lazy val report = ujson.read(read(out1.resolve("evaluation-report.json")))

  test("a repeated evaluation is byte-identical") {
    val o2 = s0.dir.resolve("eval-2")
    assertEquals(TestSupport.evalCli(evalArgs(s0, o2)), 0)
    for (f <- Seq("evaluation-report.json", "predictions.jsonl"))
      assertEquals(read(o2.resolve(f)), read(out1.resolve(f)), f)
    // re-running into the same directory changes nothing and is not an error
    assertEquals(TestSupport.evalCli(evalArgs(s0, out1)), 0)
  }

  test("every stratum has explicit denominators and an empty stratum is null, not 0") {
    var emptySeen = 0
    for (sp <- Seq("CALIBRATION", "HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val sec = report("results")(sp)(t)
      val all = Vector(sec("overall")) ++ sec("byPath").obj.values.toVector
      all.foreach { st =>
        val n = st("n").num.toInt
        val c = st("confusion")
        val sum = c.obj.values.map(_.num.toInt).sum
        assertEquals(sum, n, s"$sp $t confusion sums to n")
        for (
          k <- Seq(
            "precision",
            "recall",
            "recallAmongDecided",
            "coverage",
            "unresolvedRate",
            "conflictRate"
          )
        ) {
          val r = st(k)
          if (r("denominator").num == 0) {
            assertEquals(r("value"), ujson.Null, s"$sp $t $k")
            emptySeen += 1
          } else
            assertEquals(
              r("value").num,
              math.round(r("numerator").num / r("denominator").num * 1e6) / 1e6
            )
        }
        if (n == 0) assertEquals(st("empty").bool, true)
      }
    }
    assert(emptySeen > 0, "the LLM_ADJUDICATED stratum is empty in this run, so null must be seen")
    assertEquals(
      report("results")("HELD_OUT")("WORK")("byPath")("LLM_ADJUDICATED")("precision")("value"),
      ujson.Null
    )
  }

  test("predictions carry dataset, split, label and policy hashes; the report hashes the file") {
    val text = read(out1.resolve("predictions.jsonl"))
    val ls = text.linesIterator.toVector
    val h = ujson.read(ls.head)
    assertEquals(h("kind").str, "header")
    for (k <- Seq("queueSha256", "labelsSha256", "splitManifestSha256", "runManifestSha256"))
      assert(h(k).str.nonEmpty, k)
    assert(h("policyHashes")("WORK").str.startsWith("sha256:"))
    assertEquals(report("predictionsSha256").str, Hashing.textHash(text))
    assertEquals(report("joinKey").str.contains("sourceRecordId"), true)
    val preds = ls.tail.map(ujson.read(_))
    assert(preds.forall(p => Set("CALIBRATION", "HELD_OUT")(p("partition").str)))
    // UNSURE labels are never evaluated
    assertEquals(report("counts")("unsureExcluded").num.toInt > 0, true)
    assertEquals(preds.size, report("counts")("pairsWithDecision").num.toInt)
  }

  test(
    "F6: pairsInSplit counts every assigned pair including UNSURE; the decisive count is apart"
  ) {
    val c = report("counts")
    val lc = report("labelCounts")
    assertEquals(c("pairsInSplit").num.toInt, lc("totalReviewed").num.toInt)
    assertEquals(
      c("pairsInSplit").num.toInt,
      c("decisivePairsInSplit").num.toInt + c("unsureExcluded").num.toInt
    )
    assertEquals(c("decisivePairsInSplit").num.toInt, lc("decisive").num.toInt)
    assert(c("unsureExcluded").num.toInt > 0)
  }

  test("F5: RI-GUARD-CROSS-SCRIPT decisions are broken out of the per-path view") {
    def guardedIn(run: Path): Set[String] = Files
      .walk(run)
      .iterator
      .asScala
      .filter(p => Files.isRegularFile(p) && p.getFileName.toString == "decisions.jsonl")
      .flatMap(p => read(p).linesIterator.filter(_.trim.nonEmpty).map(ujson.read(_)))
      .filter(_("rulesFired").arr.exists(_.str == "RI-GUARD-CROSS-SCRIPT"))
      .map(_("provenance")("sourceRecordId").str)
      .toSet
    // TEST-ONLY mutation of a COPY of the queue (never written to review-queue/): the second name of
    // ten baseline PROBABILISTIC UNRESOLVED pairs is replaced by a Han name, which makes them cross-script; those whose score falls to the reject level are guarded
    val base = Files
      .walk(s0.run)
      .iterator
      .asScala
      .filter(p => Files.isRegularFile(p) && p.getFileName.toString == "decisions.jsonl")
      .flatMap(p => read(p).linesIterator.filter(_.trim.nonEmpty).map(ujson.read(_)))
      .filter(d =>
        d("task").str == "RESEARCHER_IDENTITY" && d("path").str == "PROBABILISTIC" &&
          d("outcome").str == "UNRESOLVED"
      )
      .map(_("provenance")("sourceRecordId").str)
      .toVector
      .sorted
      .take(10)
    assertEquals(base.size, 10)
    assertEquals(
      guardedIn(s0.run),
      Set.empty[String],
      "the committed queue has no guarded decision"
    )
    val dir = Files.createTempDirectory("er-guard-queue")
    val mutated = dir.resolve("queue.jsonl")
    Files.writeString(
      mutated,
      queueText.linesIterator
        .map { l =>
          val j = ujson.read(l)
          if (base.contains(j("pairId").str)) {
            j("sideB")("rawName") = "山田 太郎"
            ujson.write(j)
          } else l
        }
        .mkString("", "\n", "\n")
    )
    val mq = QueueIO.read(Files.readString(mutated)).fold(e => fail(e.toString), identity)
    val s1 = setup(queueArg = mutated, forceMatch = base.toSet, queueEntries = mq)
    val guarded = guardedIn(s1.run)
    assert(guarded.nonEmpty && guarded.subsetOf(base.toSet), guarded.toString)
    val o = s1.dir.resolve("eval-guard")
    assertEquals(TestSupport.evalCli(evalArgs(s1, o)), 0)
    val rep = ujson.read(read(o.resolve("evaluation-report.json")))
    val predicted = read(o.resolve("predictions.jsonl")).linesIterator.toVector.tail
      .map(ujson.read(_))
      .map(_("pairId").str)
      .toSet
    var heldTotal = 0
    for (sp <- Seq("CALIBRATION", "HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val sec = rep("results")(sp)(t)
      val held = sec("crossScriptGuardHeld")("n").num.toInt
      heldTotal += held
      val det = "DETERMINISTIC_BIBLIOGRAPHIC"
      assertEquals(
        sec("byPathExcludingCrossScriptGuard")(det)("n").num.toInt + held,
        sec("byPath")(det)("n").num.toInt,
        s"$sp $t"
      )
      for (pa <- Seq("EXACT_IDENTIFIER", "PROBABILISTIC", "LLM_ADJUDICATED"))
        assertEquals(
          sec("byPathExcludingCrossScriptGuard")(pa)("n").num.toInt,
          sec("byPath")(pa)("n").num.toInt
        )
      assert(sec("crossScriptGuardHeld")("note").str.nonEmpty)
    }
    assertEquals(heldTotal, guarded.intersect(predicted).size)
    assert(heldTotal > 0, "the guarded stratum is not empty")
  }

  test("candidate-generation coverage is reported apart from classification recall") {
    val sec = report("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assert(sec("candidateGeneration")("recall").obj.contains("denominator"))
    assert(sec("overall")("recall").obj.contains("denominator"))
    assert(sec("candidateGeneration")("note").str.contains("candidate-recall"))
  }

  test("false positives and false negatives are listed (up to the cap) with their true counts") {
    for (sp <- Seq("CALIBRATION", "HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val sec = report("results")(sp)(t)
      for (k <- Seq("falsePositives", "falseNegatives")) {
        val l = sec(k)
        assertEquals(l("items").arr.size, l("listed").num.toInt)
        assertEquals(l("listed").num.toInt, math.min(100, l("count").num.toInt))
        assertEquals(l("truncated").bool, l("count").num.toInt > 100)
      }
    }
    val fp = Seq("CALIBRATION", "HELD_OUT")
      .flatMap(sp =>
        Seq("RESEARCHER_IDENTITY", "WORK")
          .map(t => report("results")(sp)(t)("falsePositives")("count").num.toInt)
      )
      .sum
    assert(fp >= 10, s"TEST-ONLY labels were chosen to give many false positives; saw $fp")
  }

  test("N5: abstain/conflict misses are listed apart and the report states the metric scope") {
    assert(report("metricScope").str.contains("PAIRWISE DECISION METRICS"))
    assert(report("metricScope").str.contains("NOT cluster metrics"))
    val preds =
      read(out1.resolve("predictions.jsonl")).linesIterator.drop(1).map(ujson.read(_)).toVector
    for (sp <- Seq("CALIBRATION", "HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val expected = preds.count(p =>
        p("partition").str == sp && p("task").str == t && p("label").str == "MATCH" &&
          Set("UNRESOLVED", "CONFLICT").contains(p("outcome").str)
      )
      val l = report("results")(sp)(t)("abstainOrConflictMisses")
      assertEquals(l("count").num.toInt, expected, s"$sp/$t")
      assertEquals(l("items").arr.size, math.min(100, expected))
      l("items").arr.foreach(i => assert(Set("UNRESOLVED", "CONFLICT").contains(i("outcome").str)))
      // false negatives are REJECTED-vs-MATCH only
      report("results")(sp)(t)("falseNegatives")("items").arr.foreach(i =>
        assertEquals(i("outcome").str, "REJECTED")
      )
    }
  }

  test("threshold sensitivity uses the CALIBRATION partition only") {
    val preds =
      read(out1.resolve("predictions.jsonl")).linesIterator.toVector.tail.map(ujson.read(_))
    val calProb = preds.count(p =>
      p("partition").str == "CALIBRATION" && p("originPath").str == "PROBABILISTIC" &&
        p("outcome").str != "CONFLICT" && p("task").str == "RESEARCHER_IDENTITY"
    )
    val s = report("calibrationThresholdSensitivity")("RESEARCHER_IDENTITY")
    assertEquals(s("partition").str, "CALIBRATION")
    // in-band cross-script decisions (GUARD_ reason code) are held by the guard and are not
    // re-thresholded (er-evaluation/5); the report says how many it left out
    assertEquals(s("pairsScored").num.toInt + s("excludedCrossScriptInBand").num.toInt, calProb)
    assert(s("excludedCrossScriptInBand").num.toInt >= 0)
    assert(s("rows").arr.nonEmpty)
    // nothing in the sensitivity table can come from held-out labels
    val split = ujson.read(read(s0.split))
    val held =
      split("assignments").arr.filter(_("split").str == "HELD_OUT").map(_("pairId").str).toSet
    assert(held.nonEmpty)
    // recomputed from the split manifest, not from the prediction file's own partition column:
    // the scored pairs are exactly the non-held-out PROBABILISTIC researcher predictions
    val fromManifest = preds.count(p =>
      !held.contains(p("pairId").str) && p("originPath").str == "PROBABILISTIC" &&
        p("outcome").str != "CONFLICT" && p("task").str == "RESEARCHER_IDENTITY"
    )
    assert(calProb > 0, "the fixture has CALIBRATION PROBABILISTIC predictions")
    assertEquals(
      s("pairsScored").num.toInt + s("excludedCrossScriptInBand").num.toInt,
      fromManifest
    )
    assert(
      preds.filter(p => held.contains(p("pairId").str)).forall(_("partition").str == "HELD_OUT")
    )
  }

  test("tuning on HELD_OUT is refused; the typed calibration labels contain no held-out pair") {
    assertEquals(
      TestSupport.evalCli(
        evalArgs(s0, s0.dir.resolve("eval-h"), Vector("--sensitivity-partition", "HELD_OUT"))
      ),
      1
    )
    assert(EvaluationTool.CalibrationLabels.requirePartition("HELD_OUT").isLeft)
    assert(EvaluationTool.CalibrationLabels.requirePartition("CALIBRATION").isRight)
    val split = ujson.read(read(s0.split))
    val assigns = split("assignments").arr.toVector.map { r =>
      Assignment(
        r("pairId").str,
        Task.valueOf(r("task").str),
        Split.valueOf(r("split").str),
        "k",
        Vector.empty,
        LabelValue.valueOf(r("label").str)
      )
    }
    val cal = EvaluationTool.CalibrationLabels.from(assigns)
    val held = assigns.filter(_.split == Split.HELD_OUT).map(_.pairId).toSet
    assert(cal.gold.keySet.intersect(held).isEmpty)
    assertEquals(
      cal.size,
      assigns.count(a => a.split == Split.CALIBRATION && a.label != LabelValue.UNSURE)
    )
  }

  test("evaluation is refused for an output directory inside review-queue") {
    val bad = s0.dir.resolve("review-queue").resolve("eval")
    assertEquals(TestSupport.evalCli(evalArgs(s0, bad)), 1)
    assert(!Files.exists(bad))
    assert(EvaluateCli.insideReviewQueue(root.resolve("modules/entity-resolution/review-queue")))
  }

  test(
    "changed labels, a different queue run, and an overwrite of a different report are refused"
  ) {
    val changed = s0.dir.resolve("changed.csv")
    Files.writeString(changed, read(s0.labels).replace("MATCH", "NON_MATCH_X"))
    assertEquals(
      TestSupport.evalCli(
        evalArgs(s0, s0.dir.resolve("eval-c")).patch(3, Vector(changed.toString), 1)
      ),
      1
    )
    // labels that differ from the frozen split (one label flipped to a valid value)
    val flipped = s0.dir.resolve("flipped.csv")
    val txt = read(s0.labels)
    val i = txt.indexOf(",MATCH,")
    Files.writeString(flipped, txt.substring(0, i) + ",NON_MATCH," + txt.substring(i + 7))
    assertEquals(
      TestSupport.evalCli(
        evalArgs(s0, s0.dir.resolve("eval-f")).patch(3, Vector(flipped.toString), 1)
      ),
      1
    )
    // run made from another queue
    val sub = s0.dir.resolve("sub-queue.jsonl")
    Files.writeString(sub, queueText.linesIterator.take(50).mkString("\n") + "\n")
    val subOut = s0.dir.resolve("sub-run")
    assertEquals(
      ResolveCli.exec(
        Array(
          "--repo-root",
          root.toString,
          "--queue",
          root.relativize(sub).toString,
          "--out-dir",
          subOut.toString
        )
      ),
      0
    )
    assertEquals(
      TestSupport.evalCli(
        evalArgs(s0, s0.dir.resolve("eval-s")).patch(7, Vector(runDirOf(subOut).toString), 1)
      ),
      1
    )
    // overwrite protection
    val o = s0.dir.resolve("eval-o")
    assertEquals(TestSupport.evalCli(evalArgs(s0, o)), 0)
    Files.writeString(o.resolve("evaluation-report.json"), "tampered")
    assertEquals(TestSupport.evalCli(evalArgs(s0, o)), 1)
    assertEquals(read(o.resolve("evaluation-report.json")), "tampered")
  }

  test("a chain-converted conflict is attributed to its originating path") {
    val run = EvaluationTool
      .loadRun(
        Files
          .walk(s0.run)
          .iterator
          .asScala
          .filter(Files.isRegularFile(_))
          .map(p => s0.run.relativize(p).toString -> read(p))
          .toMap
      )
      .toOption
      .get
    val base = run.decisions.find(_.path == ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC).get
    assertEquals(
      EvaluationTool.originPath(base),
      (ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC, false)
    )
    // a run made before the path was preserved: reported path EXACT_IDENTIFIER, origin in rulesFired
    val legacy = base.copy(
      path = ResolutionPath.EXACT_IDENTIFIER,
      outcome = MatchOutcome.CONFLICT,
      rulesFired = base.rulesFired :+ "chain-conflict.from=PROBABILISTIC/ACCEPTED"
    )
    assertEquals(EvaluationTool.originPath(legacy), (ResolutionPath.PROBABILISTIC, true))
    // the current form keeps the path and still names the origin
    val current = base.copy(
      outcome = MatchOutcome.CONFLICT,
      rulesFired = base.rulesFired :+ "chain-conflict.from=DETERMINISTIC_BIBLIOGRAPHIC/ACCEPTED"
    )
    assertEquals(
      EvaluationTool.originPath(current),
      (ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC, true)
    )
  }

  test("the committed review-queue directory is not touched by the evaluation or the fixture") {
    val names = Files.list(queuePath.getParent).iterator.asScala.map(_.getFileName.toString).toSet
    assertEquals(
      names,
      Set(
        "labels-template.csv",
        "review-queue-manifest.json",
        "review-queue.jsonl",
        "review-queue-synthetic-excluded.jsonl",
        "review-sheet.csv",
        "regeneration-log.jsonl" // N6: appended only by an explicit --force-regenerate
      ) ++ Set(
        "batch-manifest.json",
        "batch-labeling-sheet.csv",
        "batch-labels-template.csv",
        "batch-labels-reviewed.csv" // human-labelled batch file, 2026-11-08
      ) // the exact frozen labeling batch files (F6)
    )
    assert(
      !read(queuePath.getParent.resolve("labels-template.csv"))
        .contains(TestOnlySyntheticLabels.Reviewer)
    )
  }

  test("a DISPUTED decisive label is counted apart and is excluded from every decisive metric") {
    // WO (P5 DISPUTED handling): the same synthetic labels as s0, with ONE decisive row marked
    // DISPUTED. It must be reported in labelCounts.disputedExcluded, must not be scored (no
    // prediction line), and must not be counted in the decisive pairs of the split.
    val lines = TestOnlySyntheticLabels.csv(queue).linesIterator.toVector
    val target = lines.drop(1).find(l => !l.contains(",UNSURE,")).get.takeWhile(_ != ',')
    val disputedCsv = lines
      .map(l => if (l.startsWith(target + ",")) l.replace(",SINGLE_REVIEWER,", ",DISPUTED,") else l)
      .mkString("", "\n", "\n")
    assert(disputedCsv.contains(s"$target,") && disputedCsv.contains(",DISPUTED,"))
    val dir = Files.createTempDirectory("er-disputed")
    val labels = dir.resolve("TEST-ONLY-disputed-labels.csv")
    Files.writeString(labels, disputedCsv)
    val split = dir.resolve("TEST-ONLY-disputed-split.json")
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
    val o = dir.resolve("eval")
    assertEquals(
      TestSupport.evalCli(evalArgs(Setup(dir, labels, split, s0.run, queuePath), o)),
      0
    )
    val r = ujson.read(read(o.resolve("evaluation-report.json")))
    assertEquals(r("labelCounts")("disputedExcluded").num.toInt, 1)
    val scored = read(o.resolve("predictions.jsonl")).linesIterator
      .map(ujson.read(_))
      .filter(_("kind").str == "prediction")
      .map(_("pairId").str)
      .toSet
    assert(!scored.contains(target), "a DISPUTED row must not be scored")
    assertEquals(
      r("counts")("decisivePairsInSplit").num.toInt,
      report("counts")("decisivePairsInSplit").num.toInt - 1
    )
    // the unchanged labels give the unchanged numbers: only the one DISPUTED pair left the metrics
    assertEquals(
      r("counts")("pairsWithDecision").num.toInt,
      report("counts")("pairsWithDecision").num.toInt - 1
    )
  }
}
