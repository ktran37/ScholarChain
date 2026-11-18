package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import TestSupport.root
import V7TestFixtures.{
  fabricatedRun,
  files,
  full,
  fullOutput,
  fullVerified,
  heldOut,
  labelsBinding,
  libEvaluate,
  reportOf,
  runDir,
  splitBinding
}

/** P5-WO-09 round 11: R9-3 (policy calibration binding), R9-4 (split bound to the frozen batch;
  * labelled pairs outside the batch), R9-5 (strict queue reader). P13B-A3a (human decision D-C
  * (b)): the binding tests run on the `/7` path (`evaluate-held-out` for the refusal, the library
  * for the report contents); the `/6` `freeze-split` and `validate-labels` tests stay (history
  * verification). All label files here are TEST-ONLY synthetic fixtures in temporary directories.
  */
class Round11ReviewSpec extends munit.FunSuite {
  // P13B-A3a: the first test of a JVM builds the shared TEST-ONLY /7 fixtures (dry runs, freezes
  // and a resolver run), which can take longer than the 30 s default
  override val munitTimeout = scala.concurrent.duration.Duration(300, "s")

  // P5-WO-ADOPT-RULE2: the batch manifest binds the rule-1 queue it was frozen from, which is kept
  // byte for byte under review-queue-rule1/. The /6 freeze-split batch tests run on that queue.
  private val queuePath =
    root.resolve("modules/entity-resolution/review-queue-rule1/review-queue.jsonl")
  private val batchPath = root.resolve("modules/entity-resolution/review-queue/batch-manifest.json")
  private lazy val queueText = Files.readString(queuePath)
  private lazy val queue = QueueIO.read(queueText).toOption.get

  private def read(p: Path) = Files.readString(p, StandardCharsets.UTF_8)
  private def sha(text: String) = SourceRecords.sha256(text.getBytes(StandardCharsets.UTF_8))

  /** The `/6` history split of the rule-1 queue (freeze-split and validate-labels only). */
  private final case class Setup6(dir: Path, labels: Path, split: Path)

  private lazy val s6: Setup6 = {
    val dir = Files.createTempDirectory("er-r11")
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
    Setup6(dir, labels, split)
  }

  private def fabricated(
      name: String,
      status: String,
      labelsSha: Option[String],
      splitSha: Option[String]
  ): Path = fabricatedRun(runDir, full.dir.resolve(name), status, labelsSha, splitSha)

  private lazy val goodLabelsSha = labelsBinding(full)
  private lazy val goodSplitSha = splitBinding(full)
  private val other = "sha256:" + "b" * 64

  /** The library report for `run` (the INVALID name when the binding is not valid). */
  private def libReport(run: Path): ujson.Value =
    reportOf(libEvaluate(full, fullVerified, run).fold(e => fail(e), identity))

  // ---- R9-3 -----------------------------------------------------------------------------------

  test("R9-3: the report records the run's policy status and calibration binding") {
    val r = reportOf(fullOutput)
    val pc = r("policyCalibration")
    for (t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      assertEquals(pc(t)("status").str, "UNCALIBRATED")
      assertEquals(pc(t)("bindingMatchesInputs").bool, true)
    }
    assertEquals(r("heldOutValid").bool, true)
    assertEquals(r("results")("HELD_OUT")("WORK")("valid").bool, true)
    assertEquals(heldOut(full, runDir, full.dir.resolve("r11-plain"))._1, 0)
  }

  test("R9-3: a CALIBRATED policy bound to THESE labels and /7 split keeps HELD_OUT valid") {
    val run = fabricated("r11-run-good", "CALIBRATED", Some(goodLabelsSha), Some(goodSplitSha))
    val (code, err) = heldOut(full, run, full.dir.resolve("r11-good"))
    assertEquals(code, 0, err)
    val r = libReport(run)
    assertEquals(r("policyCalibration")("WORK")("status").str, "CALIBRATED")
    assertEquals(r("policyCalibration")("WORK")("bindingMatchesInputs").bool, true)
    assertEquals(r("heldOutValid").bool, true)
  }

  test("R9-3: a CALIBRATED policy bound to another split makes HELD_OUT invalid") {
    val run = fabricated("r11-run-bad-split", "CALIBRATED", Some(goodLabelsSha), Some(other))
    val out = full.dir.resolve("r11-bad-split")
    val (code, err) = heldOut(full, run, out)
    assertEquals(code, 1, err)
    assertEquals(files(out), Vector.empty[String])
    val r = libReport(run)
    assertEquals(r("heldOutValid").bool, false)
    assertEquals(r("policyCalibration")("WORK")("bindingMatchesInputs").bool, false)
    for (t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      val sec = r("results")("HELD_OUT")(t)
      assertEquals(sec("valid").bool, false)
      assert(sec("invalidReason").str.contains("splitManifestSha256"), sec("invalidReason").str)
    }
    assert(r("warnings").arr.exists(_.str.contains("HELD_OUT")), r("warnings").toString)
  }

  test("R9-3: a CALIBRATED policy bound to other labels is invalid the same way") {
    val run = fabricated("r11-run-bad-labels", "CALIBRATED", Some(other), Some(goodSplitSha))
    val (code, err) = heldOut(full, run, full.dir.resolve("r11-bad-labels"))
    assertEquals(code, 1, err)
    assert(err.contains("labelsSha256"), err)
    val r = libReport(run)
    assertEquals(r("heldOutValid").bool, false)
    assert(
      r("results")("HELD_OUT")("WORK")("invalidReason").str.contains("labelsSha256"),
      r("results")("HELD_OUT")("WORK")("invalidReason").str
    )
  }

  test("R9-3: a CALIBRATED policy with no recorded binding is invalid, not assumed valid") {
    val run = fabricated("r11-run-no-binding", "CALIBRATED", None, None)
    assertEquals(heldOut(full, run, full.dir.resolve("r11-no-binding"))._1, 1)
    assertEquals(libReport(run)("heldOutValid").bool, false)
  }

  test("R9-3: the candidate-recall report with a run reports the same binding (library)") {
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    val bad = fabricated("r11-run-cr-bad", "CALIBRATED", Some(goodLabelsSha), Some(other))
    val in = EvaluationTool
      .prepareLabelsOnly(
        read(full.queue),
        read(full.labels),
        fullVerified,
        java.time.Instant.now(),
        TestSupport.AllowTestOnly
      )
      .fold(e => fail(e), identity)
    val (j, reasons) = CandidateRecallTool
      .report(
        in,
        read(full.queue),
        read(d.resolve("selected-works.jsonl")),
        read(d.resolve("match-candidates.jsonl")),
        None,
        Some(read(bad.resolve("manifest.json"))),
        ujson.Obj()
      )
      .fold(e => fail(e), identity)
    assert(reasons.nonEmpty)
    assertEquals(j("policyCalibration")("WORK")("bindingMatchesInputs").bool, false)
    assertEquals(j("heldOutValid").bool, false)
  }

  // ---- R9-4 -----------------------------------------------------------------------------------

  test("R9-4: freeze-split records batchManifestSha256 only when a batch manifest is supplied") {
    val plain = ujson.read(read(s6.split))
    assert(!plain.obj.contains("batchManifestSha256"))
    val out = s6.dir.resolve("TEST-ONLY-split-batch.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          s6.labels.toString,
          "--batch-manifest",
          batchPath.toString,
          "--out",
          out.toString
        )
      ),
      0
    )
    val m = ujson.read(read(out))
    assertEquals(m("batchManifestSha256").str, sha(read(batchPath)))
    assertEquals(m("splitVersion").str, SplitDesign.Version)
    assert(SplitDesign.Version.endsWith("/6"), SplitDesign.Version)
    // the manifest hash covers the new field
    assertNotEquals(m("manifestSha256").str, plain("manifestSha256").str)
  }

  test("R9-4: validate-labels and the evaluation report labelled pairs outside the batch") {
    val batchIds = ujson.read(read(batchPath))("pairs").arr.map(_("pairId").str).toSet
    val outside = queue.filter(e => e.countsTowardTarget && !batchIds.contains(e.pairId))
    assert(outside.nonEmpty)
    // validate-labels prints the count; exit code stays 0 (report only)
    val buf = new java.io.ByteArrayOutputStream()
    val code = scala.Console.withOut(buf) {
      TestSupport.cli(
        Vector(
          "validate-labels",
          "--queue",
          queuePath.toString,
          "--labels",
          s6.labels.toString,
          "--batch-manifest",
          batchPath.toString
        )
      )
    }
    assertEquals(code, 0)
    val text = buf.toString("UTF-8")
    assert(text.contains("labelledPairsOutsideBatch="), text)
    assert(!text.contains("labelledPairsOutsideBatch=0"), text)

    // the library on a /7 split: the pairs outside the batch are counted and listed (bare ids of
    // either partition, no score); a /7 manifest records no batch, so the binding is INVALID
    val o = libEvaluate(full, fullVerified, runDir, batch = Some(read(batchPath)))
      .fold(e => fail(e), identity)
    val b = reportOf(o)("batchBinding")
    assertEquals(b("recordedBatchManifestSha256"), ujson.Null)
    assertEquals(b("batchManifestSupplied").bool, true)
    assertEquals(b("suppliedBatchManifestMatches").bool, false)
    assert(b("labelledPairsOutsideBatch").num.toInt > 0, b.toString)
    val listed = b("outsideBatchPairIds").arr.map(_.str).toVector
    assertEquals(
      listed.size,
      math.min(EvaluationTool.ListCap, b("labelledPairsOutsideBatch").num.toInt)
    )
    assert(listed.forall(id => !batchIds.contains(id)))
    assert(!o.valid)
    // without a batch manifest nothing is listed
    assertEquals(reportOf(fullOutput)("batchBinding")("outsideBatchPairIds"), ujson.Null)
  }

  // ---- R9-5 -----------------------------------------------------------------------------------

  private def firstLine = queueText.linesIterator.find(_.trim.nonEmpty).get

  private def mutateFirst(f: ujson.Obj => Unit): String = {
    val j = ujson.read(firstLine).obj
    val o = ujson.Obj.from(j.toSeq)
    f(o)
    ujson.write(o)
  }

  // P5-WO-POST-ACCEPT-B (B2): queuePath is the frozen rule-1 copy; the strict read of the adopted
  // rule-2 queue under review-queue/ is in HistoricalFixturesSpec ("ADOPTED rule-2 queue: 651 pairs").
  test(
    "R9-5: the frozen rule-1 queue copy (review-queue-rule1/review-queue.jsonl) still reads strictly, every field present"
  ) {
    val r = QueueIO.read(queueText)
    assert(r.isRight, r.toString)
    assert(r.toOption.get.exists(_.groupKeys.nonEmpty))
  }

  test(
    "R9-5: a missing or malformed groupKeys, categories, synthetic or countsTowardTarget fails"
  ) {
    val cases: Seq[(String, ujson.Obj => Unit)] = Seq(
      "groupKeys" -> (o => o.value.remove("groupKeys")),
      "groupKeys" -> (o => o("groupKeys") = "work:x"),
      "groupKeys" -> (o => o("groupKeys") = ujson.Arr(1, 2)),
      "categories" -> (o => o.value.remove("categories")),
      "categories" -> (o => o("categories") = ujson.Arr(ujson.Null)),
      "synthetic" -> (o => o.value.remove("synthetic")),
      "synthetic" -> (o => o("synthetic") = "false"),
      "countsTowardTarget" -> (o => o.value.remove("countsTowardTarget")),
      "countsTowardTarget" -> (o => o("countsTowardTarget") = 1)
    )
    for ((key, f) <- cases) {
      val r = QueueIO.read(mutateFirst(f) + "\n")
      assert(r.isLeft, s"$key accepted")
      assert(r.left.toOption.get.exists(_.contains(s"'$key'")), r.toString)
    }
  }

  test("P5-WO-29 round 13 F3: a blank group key or category element fails the strict reader") {
    val blank: Seq[(String, ujson.Obj => Unit)] = Seq(
      "groupKeys" -> (o => o("groupKeys") = ujson.Arr(ujson.Str(""))),
      "groupKeys" -> (o => o("groupKeys") = ujson.Arr(ujson.Str("work:x"), ujson.Str("  "))),
      "categories" -> (o => o("categories") = ujson.Arr(ujson.Str(""))),
      "categories" -> (o => o("categories") = ujson.Arr(ujson.Str("\t")))
    )
    for ((key, f) <- blank) {
      val r = QueueIO.read(mutateFirst(f) + "\n")
      assert(r.isLeft, s"blank $key accepted")
      assert(
        r.left.toOption.get.exists(m => m.contains(s"'$key'") && m.contains("blank element")),
        r.toString
      )
    }
  }
}
