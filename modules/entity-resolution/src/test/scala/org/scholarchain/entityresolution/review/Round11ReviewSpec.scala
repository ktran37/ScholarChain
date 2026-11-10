package org.scholarchain.entityresolution.review

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scholarchain.entityresolution.run.ResolveCli

import TestSupport.root

/** P5-WO-09 round 11: R9-3 (policy calibration binding in evaluate and candidate-recall), R9-4
  * (split bound to the frozen batch; labelled pairs outside the batch), R9-5 (strict queue reader).
  * All label files here are TEST-ONLY synthetic fixtures in temporary directories.
  */
class Round11ReviewSpec extends munit.FunSuite {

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

  private final case class Setup(dir: Path, labels: Path, split: Path, run: Path)

  private lazy val s0: Setup = {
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

  private def copyDir(from: Path, to: Path): Unit =
    Using.resource(Files.walk(from)) { st =>
      st.iterator.asScala.foreach { p =>
        val t = to.resolve(from.relativize(p).toString)
        if (Files.isDirectory(p)) Files.createDirectories(t)
        else Files.copy(p, t)
      }
    }

  /** A fabricated copy of the run directory whose manifest claims the given calibration binding for
    * both policies.
    */
  private def fabricatedRun(
      name: String,
      status: String,
      labelsSha: Option[String],
      splitSha: Option[String]
  ): Path = {
    val to = s0.dir.resolve(name)
    copyDir(s0.run, to)
    val m = ujson.read(read(to.resolve("manifest.json")))
    for ((_, p) <- m("policies").obj) {
      val cal = ujson.Obj("status" -> status, "partition" -> "CALIBRATION")
      labelsSha.foreach(h => cal("labelsSha256") = h)
      splitSha.foreach(h => cal("splitManifestSha256") = h)
      p("calibration") = cal
      p("status") = status
    }
    Files.writeString(to.resolve("manifest.json"), ujson.write(m, indent = 2) + "\n")
    to
  }

  private def evalArgs(run: Path, out: Path, extra: Vector[String] = Vector.empty) =
    Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      s0.split.toString,
      "--run-dir",
      run.toString,
      "--out-dir",
      out.toString
    ) ++ extra

  private def report(out: Path) = ujson.read(read(out.resolve("evaluation-report.json")))

  /** The INVALID diagnostic report of `--allow-invalid-held-out` (round 15: an invalid HELD_OUT
    * binding is refused by default, so these tests read the diagnostic, exit code 3).
    */
  private def diagnostic(out: Path) =
    ujson.read(read(out.resolve("evaluation-report.INVALID.json")))
  private val Allow = Vector("--allow-invalid-held-out")

  private lazy val goodLabelsSha = "sha256:" + sha(read(s0.labels))
  private lazy val goodSplitSha = "sha256:" + ujson.read(read(s0.split))("manifestSha256").str
  private val other = "sha256:" + "b" * 64

  // ---- R9-3 -----------------------------------------------------------------------------------

  test("R9-3: evaluate reports the run's policy status and calibration binding") {
    val out = s0.dir.resolve("eval-plain")
    assertEquals(TestSupport.evalCli(evalArgs(s0.run, out)), 0)
    val r = report(out)
    val pc = r("policyCalibration")
    for (t <- Seq("RESEARCHER_IDENTITY", "WORK")) {
      assertEquals(pc(t)("status").str, "UNCALIBRATED")
      assertEquals(pc(t)("bindingMatchesInputs").bool, true)
    }
    assertEquals(r("heldOutValid").bool, true)
    assertEquals(r("results")("HELD_OUT")("WORK")("valid").bool, true)
  }

  test("R9-3: a CALIBRATED policy bound to THESE labels and split keeps HELD_OUT valid") {
    val run = fabricatedRun("run-good", "CALIBRATED", Some(goodLabelsSha), Some(goodSplitSha))
    val out = s0.dir.resolve("eval-good")
    assertEquals(TestSupport.evalCli(evalArgs(run, out)), 0)
    val r = report(out)
    assertEquals(r("policyCalibration")("WORK")("status").str, "CALIBRATED")
    assertEquals(r("policyCalibration")("WORK")("bindingMatchesInputs").bool, true)
    assertEquals(r("heldOutValid").bool, true)
  }

  test(
    "R9-3: a CALIBRATED policy bound to another split makes HELD_OUT invalid (diagnostic only)"
  ) {
    val run = fabricatedRun("run-bad-split", "CALIBRATED", Some(goodLabelsSha), Some(other))
    val out = s0.dir.resolve("eval-bad-split")
    assertEquals(TestSupport.evalCli(evalArgs(run, out)), 1)
    assert(!Files.exists(out.resolve("evaluation-report.json")))
    assertEquals(TestSupport.evalCli(evalArgs(run, out, Allow)), 3)
    val r = diagnostic(out)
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
    val run = fabricatedRun("run-bad-labels", "CALIBRATED", Some(other), Some(goodSplitSha))
    val out = s0.dir.resolve("eval-bad-labels")
    assertEquals(TestSupport.evalCli(evalArgs(run, out)), 1)
    assertEquals(TestSupport.evalCli(evalArgs(run, out, Allow)), 3)
    val r = diagnostic(out)
    assertEquals(r("heldOutValid").bool, false)
    assert(
      r("results")("HELD_OUT")("WORK")("invalidReason").str.contains("labelsSha256"),
      r("results")("HELD_OUT")("WORK")("invalidReason").str
    )
  }

  test("R9-3: a CALIBRATED policy with no recorded binding is invalid, not assumed valid") {
    val run = fabricatedRun("run-no-binding", "CALIBRATED", None, None)
    val out = s0.dir.resolve("eval-no-binding")
    assertEquals(TestSupport.evalCli(evalArgs(run, out)), 1)
    assertEquals(TestSupport.evalCli(evalArgs(run, out, Allow)), 3)
    assertEquals(diagnostic(out)("heldOutValid").bool, false)
  }

  test("R9-3: candidate-recall with --run-dir reports the same binding") {
    val d = root.resolve("modules/entity-resolution/src/test/resources/phase4-sample")
    def args(run: Path, out: Path) = Vector(
      "candidate-recall",
      "--queue",
      queuePath.toString,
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
    )
    val bad = fabricatedRun("run-cr-bad", "CALIBRATED", Some(goodLabelsSha), Some(other))
    val out = s0.dir.resolve("cr-bad")
    assertEquals(TestSupport.cli(args(bad, out)), 1)
    assertEquals(TestSupport.cli(args(bad, out) :+ "--allow-invalid-held-out"), 3)
    val j = ujson.read(read(out.resolve("candidate-recall-report.INVALID.json")))
    assertEquals(j("policyCalibration")("WORK")("bindingMatchesInputs").bool, false)
    assertEquals(j("heldOutValid").bool, false)
  }

  // ---- R9-4 -----------------------------------------------------------------------------------

  test("R9-4: freeze-split records batchManifestSha256 only when a batch manifest is supplied") {
    val plain = ujson.read(read(s0.split))
    assert(!plain.obj.contains("batchManifestSha256"))
    val out = s0.dir.resolve("TEST-ONLY-split-batch.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          s0.labels.toString,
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

  test("R9-4: validate-labels and evaluate report labelled pairs outside the batch, not refuse") {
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
          s0.labels.toString,
          "--batch-manifest",
          batchPath.toString
        )
      )
    }
    assertEquals(code, 0)
    val text = buf.toString("UTF-8")
    assert(text.contains("labelledPairsOutsideBatch="), text)
    assert(!text.contains("labelledPairsOutsideBatch=0"), text)

    val splitOut = s0.dir.resolve("TEST-ONLY-split-batch2.json")
    assertEquals(
      TestSupport.cli(
        Vector(
          "freeze-split",
          "--queue",
          queuePath.toString,
          "--labels",
          s0.labels.toString,
          "--batch-manifest",
          batchPath.toString,
          "--out",
          splitOut.toString
        )
      ),
      0
    )
    val out = s0.dir.resolve("eval-batch")
    val args = Vector(
      "--queue",
      queuePath.toString,
      "--labels",
      s0.labels.toString,
      "--split-manifest",
      splitOut.toString,
      "--run-dir",
      s0.run.toString,
      "--out-dir",
      out.toString,
      "--batch-manifest",
      batchPath.toString
    )
    assertEquals(TestSupport.evalCli(args), 0)
    val b = report(out)("batchBinding")
    assertEquals(b("recordedBatchManifestSha256").str, sha(read(batchPath)))
    assertEquals(b("suppliedBatchManifestMatches").bool, true)
    assert(b("labelledPairsOutsideBatch").num.toInt > 0, b.toString)
    // a different batch manifest than the one the split was frozen with is refused
    val wrong = s0.dir.resolve("wrong-batch.json")
    Files.writeString(wrong, read(batchPath) + "\n")
    assertEquals(TestSupport.evalCli(args.dropRight(1) :+ wrong.toString), 1)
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
