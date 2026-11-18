package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import org.scholarchain.core.*
import org.scholarchain.entityresolution.run.ResolveCli

import V7TestFixtures.{
  full,
  fullOutput,
  fullVerified,
  heldOut,
  idsIn,
  libEvaluate,
  predictionsOf,
  reportOf,
  resolve,
  rowsOf,
  runDir,
  setup
}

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

/** The gold-set evaluation rules (P5-WO-07 and later), migrated in P13B-A3a (human decision D-C
  * (b)) from the retired `/6` `evaluate` command onto the `/7` path: the report rules are proved at
  * LIBRARY level (`EvaluationTool.prepare` over a TEST-ONLY frozen `/7` split verified in full,
  * then `EvaluationTool.evaluate`), and the command rules on `evaluate-held-out`. Every split is a
  * TEST-ONLY fixture in a temporary directory with its own TEST-ONLY approval root.
  */
class EvaluationSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  import TestSupport.root

  private val queuePath = root.resolve("modules/entity-resolution/review-queue/review-queue.jsonl")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)

  private lazy val report = reportOf(fullOutput)
  private lazy val predictionsText = predictionsOf(fullOutput)

  test("a repeated evaluation is byte-identical (library and evaluate-held-out)") {
    val again = libEvaluate(full, fullVerified, runDir).fold(e => fail(e), identity)
    assertEquals(again.files, fullOutput.files)
    assertEquals(
      fullOutput.files.keySet,
      Set(EvaluationTool.ReportFile, EvaluationTool.PredictionsFile)
    )
    // the /7 command: two runs into two directories give the same bytes; a rerun into the same
    // directory changes nothing and is not an error
    val o1 = setup.dir.resolve("eval-spec-det-1")
    val o2 = setup.dir.resolve("eval-spec-det-2")
    assertEquals(heldOut(setup, runDir, o1)._1, 0)
    assertEquals(heldOut(setup, runDir, o2)._1, 0)
    for (f <- Seq(SplitV7Cli.ReportFile, SplitV7Cli.ReportMarkdown))
      assertEquals(read(o2.resolve(f)), read(o1.resolve(f)), f)
    assertEquals(heldOut(setup, runDir, o1)._1, 0)
  }

  test("every stratum has explicit denominators and an empty stratum is null, not 0") {
    var emptySeen = 0
    for (sp <- Seq("HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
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
    val ls = predictionsText.linesIterator.toVector
    val h = ujson.read(ls.head)
    assertEquals(h("kind").str, "header")
    assertEquals(h("tool").str, "er-evaluation/7")
    for (k <- Seq("queueSha256", "labelsSha256", "splitManifestSha256", "runManifestSha256"))
      assert(h(k).str.nonEmpty, k)
    assertEquals(h("splitManifestSha256").str, fullVerified.manifestSha256)
    assert(h("policyHashes")("WORK").str.startsWith("sha256:"))
    assertEquals(report("predictionsSha256").str, Hashing.textHash(predictionsText))
    assertEquals(report("joinKey").str.contains("sourceRecordId"), true)
    val preds = ls.tail.map(ujson.read(_))
    // the library reports the HELD_OUT partition only: no CALIBRATION line
    assert(preds.forall(p => p("partition").str == "HELD_OUT"))
    // module-independent bound (review round 3 finding 2): every prediction pairId is a HELD_OUT
    // pairId of the frozen manifest, read from the manifest file, not from the report
    val heldIds = idsIn(full, Split.HELD_OUT)
    assert(preds.map(_("pairId").str).toSet.subsetOf(heldIds))
    // UNSURE labels are never evaluated
    assertEquals(report("counts")("unsureExcluded").num.toInt > 0, true)
    val heldWithDecision = Seq("RESEARCHER_IDENTITY", "WORK")
      .map(t => report("results")("HELD_OUT")(t)("pairsWithDecision").num.toInt)
      .sum
    assertEquals(preds.size, heldWithDecision)
    assert(preds.size < report("counts")("pairsWithDecision").num.toInt)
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
    def decisions(run: Path): Iterator[ujson.Value] = Files
      .walk(run)
      .iterator
      .asScala
      .filter(p => Files.isRegularFile(p) && p.getFileName.toString == "decisions.jsonl")
      .flatMap(p => read(p).linesIterator.filter(_.trim.nonEmpty).map(ujson.read(_)))
    def guardedIn(run: Path): Set[String] = decisions(run)
      .filter(_("rulesFired").arr.exists(_.str == "RI-GUARD-CROSS-SCRIPT"))
      .map(_("provenance")("sourceRecordId").str)
      .toSet
    // TEST-ONLY mutation of a COPY of the queue (never written to review-queue/): the second name
    // of every baseline PROBABILISTIC UNRESOLVED identity pair is replaced by a Han name, which
    // makes it cross-script; those whose score leaves the band are guarded (real resolver output).
    // The labels (the TEST-ONLY rule, no forced value) and the group keys are those of `full`, so
    // the /7 split of the mutated queue assigns every pair as `full` does (asserted below).
    val base = decisions(runDir)
      .filter(d =>
        d("task").str == "RESEARCHER_IDENTITY" && d("path").str == "PROBABILISTIC" &&
          d("outcome").str == "UNRESOLVED"
      )
      .map(_("provenance")("sourceRecordId").str)
      .toVector
      .sorted
    assert(base.size >= 10, s"only ${base.size} PROBABILISTIC UNRESOLVED identity pairs")
    assertEquals(
      guardedIn(runDir),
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
    val s1 = V7TestFixtures.freezeFixture(
      "er-guard-v7",
      rowsOf(TestOnlySyntheticLabels.csv(mq)),
      mutated
    )
    assertEquals(read(s1.labels), read(full.labels), "the mutation changes no label")
    assertEquals(
      ujson.read(read(s1.frozen))("assignments"),
      ujson.read(read(full.frozen))("assignments")
    )
    val run1 = resolve(mutated, s1.dir)
    val guarded = guardedIn(run1)
    assert(guarded.nonEmpty && guarded.subsetOf(base.toSet), guarded.toString)
    // The /6 version forced HELD_OUT group keys on the mutated pairs. Under /7 a changed key or
    // label changes the assignment, and in this TEST-ONLY split every guarded pair is CALIBRATION
    // (no guard fires on the HELD_OUT probabilistic pairs of this queue). The rule under test is
    // the REPORT's breakout, so the library input is re-partitioned instead: the guarded pairs are
    // moved to HELD_OUT in the TEST-ONLY `Inputs` (never in a manifest), with their real decisions.
    val in = EvaluationTool
      .prepare(
        read(mutated),
        read(s1.labels),
        V7TestFixtures.verifiedOf(s1),
        V7TestFixtures.runFilesOf(run1),
        java.time.Instant.now(),
        TestSupport.AllowTestOnly
      )
      .fold(e => fail(e), identity)
    def moved(as: Vector[Assignment]) =
      as.map(a => if (guarded.contains(a.pairId)) a.copy(split = Split.HELD_OUT) else a)
    val o = EvaluationTool.evaluate(
      in.copy(assignments = moved(in.assignments), allAssignments = moved(in.allAssignments))
    )
    val rep = reportOf(o)
    val predicted = predictionsOf(o).linesIterator.toVector.tail
      .map(ujson.read(_))
      .map(_("pairId").str)
      .toSet
    var heldTotal = 0
    for (sp <- Seq("HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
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
    assert(heldTotal > 0, s"the guarded HELD_OUT stratum is empty (guarded: $guarded)")
    // without the re-partition the same report has an empty guarded HELD_OUT stratum: the
    // breakout is computed per reported partition
    val plain = reportOf(EvaluationTool.evaluate(in))
    assertEquals(
      Seq("RESEARCHER_IDENTITY", "WORK")
        .map(t => plain("results")("HELD_OUT")(t)("crossScriptGuardHeld")("n").num.toInt)
        .sum,
      0
    )
  }

  test("candidate-generation coverage is reported apart from classification recall") {
    val sec = report("results")("HELD_OUT")("RESEARCHER_IDENTITY")
    assert(sec("candidateGeneration")("recall").obj.contains("denominator"))
    assert(sec("overall")("recall").obj.contains("denominator"))
    assert(sec("candidateGeneration")("note").str.contains("candidate-recall"))
  }

  test("false positives and false negatives are listed (up to the cap) with their true counts") {
    for (sp <- Seq("HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val sec = report("results")(sp)(t)
      for (k <- Seq("falsePositives", "falseNegatives")) {
        val l = sec(k)
        assertEquals(l("items").arr.size, l("listed").num.toInt)
        assertEquals(l("listed").num.toInt, math.min(100, l("count").num.toInt))
        assertEquals(l("truncated").bool, l("count").num.toInt > 100)
      }
    }
    val fp = Seq("HELD_OUT")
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
    val preds = predictionsText.linesIterator.drop(1).map(ujson.read(_)).toVector
    for (sp <- Seq("HELD_OUT"); t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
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

  // P13B-A3a (replaces the /6 test of P13B-A1 repair finding 2; review round 2 finding 5 and round 3
  // finding 1): no CALIBRATION output of any kind, checked over the WHOLE text of the report and of
  // the predictions file, with a positive control that the same search finds HELD_OUT pair ids.
  test("/7 library: no CALIBRATION section, no sensitivity table, no CALIBRATION pair listed") {
    val split = ujson.read(read(full.frozen))
    assertEquals(split("splitVersion").str, StratifiedSplit.Version)
    assertEquals(split("status").str, StratifiedSplit.StatusFrozen)
    val cal = idsIn(full, Split.CALIBRATION)
    val held = idsIn(full, Split.HELD_OUT)
    assert(cal.nonEmpty && held.nonEmpty, "the TEST-ONLY /7 split has both partitions")
    assertEquals(report("tool").str, "er-evaluation/7")
    assertEquals(report("results").obj.keySet.toSet, Set("HELD_OUT"))
    val sens = report("calibrationThresholdSensitivity")
    assert(sens("withheld").bool, sens.toString)
    assertEquals(sens.obj.keySet.toSet, Set("withheld", "splitVersion", "note"))
    assert(!report.obj.contains("splitHistory"))
    val note = report("calibrationWithheld")("note").str
    assert(note.contains("no calibration or threshold feature is in scope"), note)
    assert(note.contains("committed Phase 5 reports"), note)
    val reportText = fullOutput.files(EvaluationTool.ReportFile)
    val leaked = cal.filter(id => reportText.contains(id) || predictionsText.contains(id))
    assertEquals(leaked.toVector, Vector.empty[String])
    // positive controls: the same text search finds HELD_OUT ids in both files (the report lists
    // pair ids only in its error lists, so this also shows those lists are not empty)
    assert(held.exists(reportText.contains), "the report text names no HELD_OUT pair at all")
    assert(held.exists(predictionsText.contains), "the predictions name no HELD_OUT pair at all")
    // no command takes a tuning partition any more; the library refusal names no flag value
    // (review round 3 finding 3)
    for (p <- Seq("CALIBRATION", "HELD_OUT", "", "calibration")) {
      val msg = EvaluationTool.sensitivityRefusal(p)
      assert(msg.startsWith("refused") || msg.startsWith("unknown partition"), s"$p: $msg")
      assert(!msg.contains("--sensitivity-partition"), s"$p: $msg")
      assert(!msg.contains("use --"), s"$p: $msg")
    }
    assert(EvaluationTool.sensitivityRefusal("CALIBRATION").contains("no command produces"))
  }

  test("tuning on HELD_OUT is refused; the typed calibration labels contain no held-out pair") {
    val h = EvaluationTool.CalibrationLabels.requirePartition("HELD_OUT")
    assert(h.left.exists(_.contains("HELD_OUT labels are never used")), h.toString)
    assert(EvaluationTool.CalibrationLabels.requirePartition("CALIBRATION").isRight)
    val u = EvaluationTool.CalibrationLabels.requirePartition("BOTH")
    assert(u.left.exists(_.contains("unknown partition 'BOTH'")), u.toString)
    for (m <- Seq(h, u).flatMap(_.left.toOption)) assert(!m.contains("--"), m)
    val assigns = ujson.read(read(full.frozen))("assignments").arr.toVector.map { r =>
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

  test("evaluate-held-out is refused for an output directory inside review-queue") {
    val bad = setup.dir.resolve("review-queue").resolve("eval")
    val (code, err) = heldOut(setup, runDir, bad)
    assertEquals(code, 1, err)
    assert(err.contains("review-queue"), err)
    assert(!Files.exists(bad))
    assert(EvaluateCli.insideReviewQueue(root.resolve("modules/entity-resolution/review-queue")))
  }

  test(
    "changed labels, a different queue run, and an overwrite of a different report are refused"
  ) {
    val s = setup
    // labels with invalid values
    val changed = s.dir.resolve("eval-spec-changed.csv")
    Files.writeString(changed, read(s.labels).replace("MATCH", "NON_MATCH_X"))
    val ch = s.copy(labels = changed)
    assertEquals(heldOut(ch, runDir, s.dir.resolve("eval-spec-c"))._1, 1)
    // labels that differ from the frozen split (one label flipped to a valid value)
    val flipped = s.dir.resolve("eval-spec-flipped.csv")
    val txt = read(s.labels)
    val i = txt.indexOf(",MATCH,")
    Files.writeString(flipped, txt.substring(0, i) + ",NON_MATCH," + txt.substring(i + 7))
    val (cf, ef) = heldOut(s.copy(labels = flipped), runDir, s.dir.resolve("eval-spec-f"))
    assertEquals(cf, 1, ef)
    assert(ef.contains("label file changed"), ef)
    assert(!Files.exists(s.dir.resolve("eval-spec-f")))
    // at library level the label file must be the one the verified split was made from
    val lib = libEvaluate(s, V7TestFixtures.setupVerified, runDir, Some(read(flipped)))
    assert(
      lib.left.exists(_.contains("not the one the verified split was made from")),
      lib.toString
    )
    // run made from another queue
    val sub = s.dir.resolve("eval-spec-sub-queue.jsonl")
    Files.writeString(sub, queueText.linesIterator.take(50).mkString("\n") + "\n")
    val subOut = s.dir.resolve("eval-spec-sub-run")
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
    val subRun =
      Files.list(subOut).iterator.asScala.filter(_.getFileName.toString.startsWith("run-")).next()
    val (cs, es) = heldOut(s, subRun, s.dir.resolve("eval-spec-s"))
    assertEquals(cs, 1, es)
    assert(es.contains("different queue"), es)
    // overwrite protection
    val o = s.dir.resolve("eval-spec-o")
    assertEquals(heldOut(s, runDir, o)._1, 0)
    Files.writeString(o.resolve(SplitV7Cli.ReportFile), "tampered")
    val (co, eo) = heldOut(s, runDir, o)
    assertEquals(co, 1, eo)
    assertEquals(read(o.resolve(SplitV7Cli.ReportFile)), "tampered")
  }

  test("a chain-converted conflict is attributed to its originating path") {
    val run = EvaluationTool.loadRun(V7TestFixtures.runFilesOf(runDir)).toOption.get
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
    // WO (P5 DISPUTED handling): the same synthetic labels as `full`, with ONE decisive row marked
    // DISPUTED, frozen as its own TEST-ONLY /7 split. It must be reported in
    // labelCounts.disputedExcluded, must not be scored (no prediction line), and must not be
    // counted in the decisive pairs of the split. The status does not change the stratum, so the
    // split assigns every pair as `full` does.
    val rows = rowsOf(TestOnlySyntheticLabels.csv(queue))
    val target = rows.find(_(1) != "UNSURE").get(0)
    val disputed = rows.map(r => if (r(0) == target) r.updated(4, "DISPUTED") else r)
    val s = V7TestFixtures.freezeFixture("er-disputed-v7", disputed)
    assertEquals(
      ujson.read(read(s.frozen))("assignments"),
      ujson.read(read(full.frozen))("assignments")
    )
    val o = libEvaluate(s, V7TestFixtures.verifiedOf(s), runDir).fold(e => fail(e), identity)
    val r = reportOf(o)
    assertEquals(r("labelCounts")("disputedExcluded").num.toInt, 1)
    val scored = predictionsOf(o).linesIterator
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

  // ---- P13B-A3a, review round 2 finding 5: the guarded in-band rule, restated --------------------

  test(
    "sensitivityScored: guarded in-band, non-PROBABILISTIC and CONFLICT rows are not re-thresholded"
  ) {
    val run = EvaluationTool.loadRun(V7TestFixtures.runFilesOf(runDir)).toOption.get
    val prob =
      run.decisions.filter(d => d.path == ResolutionPath.PROBABILISTIC && d.score.isDefined)
    assert(prob.size >= 3, "the committed-queue run has PROBABILISTIC decisions with a score")
    val det = run.decisions.find(_.path == ResolutionPath.DETERMINISTIC_BIBLIOGRAPHIC).get
    val Vector(a, b, c) = prob.take(3)
    val guarded = b.copy(reasonCodes = b.reasonCodes :+ "GUARD_CJK_LATIN")
    val conflict = c.copy(outcome = MatchOutcome.CONFLICT)
    assert(EvaluationTool.isGuardedInBand(guarded))
    assert(!EvaluationTool.isGuardedInBand(a))
    val rows = Vector("a" -> a, "b" -> guarded, "c" -> conflict, "d" -> det, "e" -> a)
    def as(id: String, sp: Split) =
      Assignment(id, Task.RESEARCHER_IDENTITY, sp, "k", Vector.empty, LabelValue.MATCH)
    // "e" is a HELD_OUT pair: CalibrationLabels cannot hold it
    val labels = EvaluationTool.CalibrationLabels.from(
      Vector(as("a", Split.CALIBRATION), as("b", Split.CALIBRATION), as("c", Split.CALIBRATION)) ++
        Vector(as("d", Split.CALIBRATION), as("e", Split.HELD_OUT))
    )
    val (scored, excludedInBand) = EvaluationTool.sensitivityScored(rows, labels)
    assertEquals(scored.map(_._1), Vector("a"))
    assertEquals(excludedInBand, 1)
    // a guarded row would change the table if it were kept: with it the accept grid counts it
    val withGuard = EvaluationTool.sensitivity(scored :+ ("b" -> guarded.score.get), labels)
    val without = EvaluationTool.sensitivity(scored, labels)
    assertNotEquals(withGuard.map(_.confusion), without.map(_.confusion))
  }
}
